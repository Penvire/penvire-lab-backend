package com.penvire.lab.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import jakarta.inject.Singleton;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Computes field-level diffs between before and after state records (ADR 0006). Nested records are
 * flattened to dotted paths; collections and leaf values serialize whole via {@link ObjectMapper}.
 */
@Singleton
class StateChanges {

  record Change(String path, @Nullable String oldValue, @Nullable String newValue) {}

  private final ObjectMapper mapper;

  StateChanges(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  static Set<String> paths(Class<?> type) {
    Set<String> paths = new TreeSet<>();
    collectPaths("", type, paths);
    return paths;
  }

  private static void collectPaths(String prefix, Class<?> type, Set<String> paths) {
    for (RecordComponent component : type.getRecordComponents()) {
      String path = prefix + component.getName();
      paths.add(path);
      if (component.getType().isRecord()) {
        collectPaths(path + ".", component.getType(), paths);
      }
    }
  }

  List<Change> between(Audited audited, @Nullable Object before, @Nullable Object after) {
    Class<?> type = audited.state();
    if (ignoredType(audited, type)) {
      return List.of();
    }

    SortedMap<String, JsonNode> oldValues = flatten(audited, type, before);
    SortedMap<String, JsonNode> newValues = flatten(audited, type, after);

    List<Change> changes = new ArrayList<>();
    for (Map.Entry<String, JsonNode> entry : oldValues.entrySet()) {
      String path = entry.getKey();
      JsonNode oldValue = entry.getValue();
      JsonNode newValue = newValues.getOrDefault(path, NullNode.getInstance());
      if (oldValue.equals(newValue)) {
        continue;
      }

      changes.add(
          covers(audited.pathOnly(), path)
              ? new Change(path, null, null)
              : new Change(path, writeJson(oldValue), writeJson(newValue)));
    }

    return changes;
  }

  private SortedMap<String, JsonNode> flatten(
      Audited audited, Class<?> type, @Nullable Object value) {
    SortedMap<String, JsonNode> values = new TreeMap<>();
    flatten("", audited, type, value, values);
    return values;
  }

  private void flatten(
      String prefix,
      Audited audited,
      Class<?> type,
      @Nullable Object value,
      SortedMap<String, JsonNode> values) {
    for (RecordComponent component : type.getRecordComponents()) {
      String path = prefix + component.getName();
      Class<?> fieldType = component.getType();
      if (component.isAnnotationPresent(AuditIgnored.class)
          || ignoredType(audited, fieldType)
          || covers(audited.ignore(), path)) {
        continue;
      }
      Object fieldValue = value == null ? null : read(component, value);
      if (fieldType.isRecord()) {
        flatten(path + ".", audited, fieldType, fieldValue, values);
      } else {
        values.put(
            path, fieldValue == null ? NullNode.getInstance() : mapper.valueToTree(fieldValue));
      }
    }
  }

  private static boolean ignoredType(Audited audited, Class<?> type) {
    if (type.isAnnotationPresent(AuditIgnored.class)) {
      return true;
    }
    for (Class<?> ignored : audited.ignoreTypes()) {
      if (ignored.isAssignableFrom(type)) {
        return true;
      }
    }
    return false;
  }

  private static boolean covers(String[] paths, String path) {
    for (String covering : paths) {
      if (path.equals(covering) || path.startsWith(covering + ".")) {
        return true;
      }
    }
    return false;
  }

  private static @Nullable Object read(RecordComponent component, Object value) {
    Method accessor = component.getAccessor();
    try {
      accessor.setAccessible(true);
      return accessor.invoke(value);
    } catch (IllegalAccessException | InvocationTargetException e) {
      throw new IllegalStateException("Cannot read " + accessor + " for audit changes", e);
    }
  }

  private String writeJson(JsonNode value) {
    try {
      return mapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot write an audit value as JSON", e);
    }
  }
}
