package com.penvire.lab.event;

import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.avro.Schema;
import org.apache.avro.SchemaNormalization;
import org.apache.avro.specific.SpecificRecordBase;
import org.jspecify.annotations.Nullable;

/** Resolves Avro schema revisions shipped under {@code avro/<fullName>/<n>.avsc} (ADR 0004). */
@Singleton
public final class SchemaCatalog {

  private final Map<Class<?>, SchemaRevision> latestByClass = new ConcurrentHashMap<>();
  private final Map<DataSchema, SchemaRevision> writersBySchema = new ConcurrentHashMap<>();

  public SchemaRevision latestOf(SpecificRecordBase record) {
    return latestByClass.computeIfAbsent(
        record.getClass(), type -> findLatest(type, record.getSchema()));
  }

  public SchemaRevision writerOf(
      DataSchema dataSchema, Class<? extends SpecificRecordBase> readerClass) {
    return writersBySchema.computeIfAbsent(
        dataSchema,
        key -> {
          String resource = resourcePath(key.fullName(), key.revision());
          Schema schema = read(classLoaderOf(readerClass), resource);
          if (schema == null) {
            throw new IllegalStateException(
                key.urn() + " is not on the classpath; upgrade the contract package");
          }

          return new SchemaRevision(schema, key.revision());
        });
  }

  private static SchemaRevision findLatest(Class<?> type, Schema generated) {
    String fullName = generated.getFullName();
    ClassLoader loader = classLoaderOf(type);
    SchemaRevision latest = null;

    for (int revision = 1; ; revision++) {
      Schema schema = read(loader, resourcePath(fullName, revision));
      if (schema == null) {
        break;
      }
      latest = new SchemaRevision(schema, revision);
    }

    if (latest == null) {
      throw new IllegalStateException("No schema revisions on the classpath for " + fullName);
    }

    if (SchemaNormalization.parsingFingerprint64(latest.schema())
        != SchemaNormalization.parsingFingerprint64(generated)) {
      throw new IllegalStateException(
          fullName
              + " does not match its latest revision "
              + latest.revision()
              + "; ensure generated classes match shipped schemas");
    }

    return latest;
  }

  private static String resourcePath(String fullName, int revision) {
    return "avro/" + fullName + "/" + revision + ".avsc";
  }

  private static ClassLoader classLoaderOf(Class<?> type) {
    return Objects.requireNonNullElseGet(type.getClassLoader(), ClassLoader::getSystemClassLoader);
  }

  private static @Nullable Schema read(ClassLoader loader, String resource) {
    try (InputStream in = loader.getResourceAsStream(resource)) {
      return in == null ? null : new Schema.Parser().parse(in);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + resource, e);
    }
  }
}
