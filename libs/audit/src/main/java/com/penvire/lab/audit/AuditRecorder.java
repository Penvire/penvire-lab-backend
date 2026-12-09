package com.penvire.lab.audit;

import com.penvire.lab.event.EventType;
import com.penvire.lab.event.outbox.EventPublisher;
import io.quarkus.runtime.Startup;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.avro.Schema;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificRecordBase;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jspecify.annotations.Nullable;

/**
 * Builds the service's generated {@code AuditRecorded} record and publishes it to {@code
 * <service>.audit} through the transactional outbox (ADR 0006). Loaded at startup so a missing
 * contract package fails fast at boot.
 */
@Startup
@Singleton
class AuditRecorder {

  private static final Pattern ACTION =
      Pattern.compile("([a-z][a-z0-9-]*)\\.([a-z][a-z0-9-]*)\\.([a-z][a-z0-9-]*)");

  private final EventPublisher publisher;
  private final CallerResolver callers;
  private final StateChanges states;
  private final SpecificData data;
  private final Schema schema;
  private final Schema changeSchema;
  private final String service;
  private final String topic;

  AuditRecorder(
      EventPublisher publisher,
      CallerResolver callers,
      StateChanges states,
      @ConfigProperty(name = "penvire.audit.service") String service) {
    Class<? extends SpecificRecordBase> type = recordClass(service);
    this.publisher = publisher;
    this.callers = callers;
    this.states = states;
    this.data = SpecificData.getForClass(type);
    this.schema = data.getSchema(type);
    this.service = EventType.of(schema).service();
    this.topic = this.service + ".audit";
    this.changeSchema = schema.getField("changes").schema().getElementType();
  }

  void record(AuditScope.Frame frame, Outcome outcome, @Nullable String reason) {
    String targetType = targetTypeOf(frame.action);
    AuditActor actor = frame.actor != null ? frame.actor : callers.caller();
    String tenantId = frame.tenantId != null ? frame.tenantId : callers.tenantId();
    String targetId = frame.targetId;

    SpecificRecordBase event = buildRecord(frame, outcome, reason, targetType, actor, targetId);
    publishEvent(targetId, actor.id(), tenantId, event);
  }

  private SpecificRecordBase buildRecord(
      AuditScope.Frame frame,
      Outcome outcome,
      @Nullable String reason,
      String targetType,
      AuditActor actor,
      @Nullable String targetId) {
    SpecificRecordBase event = (SpecificRecordBase) data.newRecord(null, schema);
    event.put("action", frame.action);
    event.put("outcome", symbol("outcome", outcome.name()));
    event.put("actorType", symbol("actorType", actor.type().name()));
    event.put("actorId", actor.id());
    event.put("clientId", actor.clientId());
    event.put("credType", actor.credType());
    event.put("credId", actor.credId());
    event.put("prov", actor.prov());
    event.put("idpAlias", actor.idpAlias());
    event.put("jti", actor.jti());
    event.put("executorId", actor.executorId());
    event.put("targetType", targetType);
    event.put("targetId", targetId);
    event.put("reason", reason);
    event.put("changes", outcome == Outcome.SUCCESS ? changes(frame) : List.of());
    return event;
  }

  private void publishEvent(
      @Nullable String targetId,
      @Nullable String actorId,
      @Nullable String tenantId,
      SpecificRecordBase event) {
    String subject = targetId != null ? targetId : actorId;
    if (subject == null) {
      publisher.publishKeyedById(topic, tenantId, event);
    } else if (tenantId != null) {
      publisher.publish(topic, subject, tenantId, event);
    } else {
      publisher.publish(topic, subject, event);
    }
  }

  private List<Object> changes(AuditScope.Frame frame) {
    if (!frame.stateReported) {
      return List.of();
    }
    List<Object> changes = new ArrayList<>();
    for (StateChanges.Change change : states.between(frame.audited, frame.before, frame.after)) {
      SpecificRecordBase record = (SpecificRecordBase) data.newRecord(null, changeSchema);
      record.put("fieldPath", change.path());
      record.put("oldValue", change.oldValue());
      record.put("newValue", change.newValue());
      changes.add(record);
    }
    return changes;
  }

  private String targetTypeOf(String action) {
    Matcher matcher = ACTION.matcher(action);
    if (!matcher.matches()) {
      throw new IllegalArgumentException(action + " is not <service>.<resource>.<verb>");
    }
    if (!matcher.group(1).equals(service)) {
      throw new IllegalArgumentException(
          action + " belongs to " + matcher.group(1) + ", not " + service);
    }
    return matcher.group(2);
  }

  private Object symbol(String field, String name) {
    return data.createEnum(name, schema.getField(field).schema());
  }

  private static Class<? extends SpecificRecordBase> recordClass(String service) {
    String name = "dev.penvire.lab." + service + ".events.v1.AuditRecorded";
    try {
      ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
      ClassLoader loader =
          contextLoader != null ? contextLoader : AuditRecorder.class.getClassLoader();
      return Class.forName(name, false, loader).asSubclass(SpecificRecordBase.class);
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException(
          name + " is not on the classpath; add the " + service + " events contract package", e);
    }
  }
}
