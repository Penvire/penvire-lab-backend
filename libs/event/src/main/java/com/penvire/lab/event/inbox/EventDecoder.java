package com.penvire.lab.event.inbox;

import com.penvire.lab.event.DataSchema;
import com.penvire.lab.event.EventType;
import com.penvire.lab.event.SchemaCatalog;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.avro.Schema;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificRecordBase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.jspecify.annotations.Nullable;

@Singleton
public class EventDecoder {

  static {
    EventType.ensureTrusted();
  }

  private final SchemaCatalog schemas;
  private final Map<String, Optional<Class<? extends SpecificRecordBase>>> readerClasses =
      new ConcurrentHashMap<>();

  EventDecoder(SchemaCatalog schemas) {
    this.schemas = schemas;
  }

  Optional<IncomingEvent> decode(ConsumerRecord<String, byte[]> record) {
    DataSchema dataSchema = DataSchema.parse(requireHeader(record, "ce_dataschema"));

    Optional<Class<? extends SpecificRecordBase>> readerClass =
        readerClasses.computeIfAbsent(dataSchema.fullName(), EventDecoder::findReaderClass);

    if (readerClass.isEmpty()) {
      return Optional.empty();
    }

    byte[] payload = record.value();
    if (payload == null) {
      throw new IllegalArgumentException("Missing Avro payload for " + dataSchema.urn());
    }

    Schema writer = schemas.writerOf(dataSchema, readerClass.get()).schema();
    return Optional.of(
        new IncomingEvent(
            UUID.fromString(requireHeader(record, "ce_id")),
            requireHeader(record, "ce_source"),
            requireHeader(record, "ce_type"),
            requireHeader(record, "ce_subject"),
            Instant.parse(requireHeader(record, "ce_time")),
            dataSchema,
            header(record, "ce_tenantid"),
            header(record, "ce_traceparent"),
            readAvro(payload, writer, readerClass.get())));
  }

  private static Optional<Class<? extends SpecificRecordBase>> findReaderClass(String fullName) {
    int lastDot = fullName.lastIndexOf('.');
    if (lastDot <= 0 || !EventType.isEventNamespace(fullName.substring(0, lastDot))) {
      throw new IllegalArgumentException("Schema is outside Penvire event namespaces: " + fullName);
    }

    try {
      Class<?> type = Class.forName(fullName, false, applicationClassLoader());
      if (!SpecificRecordBase.class.isAssignableFrom(type)) {
        throw new IllegalStateException(fullName + " is not a generated Avro class");
      }
      return Optional.of(type.asSubclass(SpecificRecordBase.class));
    } catch (ClassNotFoundException e) {
      return Optional.empty();
    }
  }

  private static ClassLoader applicationClassLoader() {
    ClassLoader context = Thread.currentThread().getContextClassLoader();
    return context != null ? context : EventDecoder.class.getClassLoader();
  }

  private static SpecificRecordBase readAvro(
      byte[] value, Schema writer, Class<? extends SpecificRecordBase> readerClass) {
    SpecificData data = SpecificData.getForClass(readerClass);
    Schema reader = data.getSchema(readerClass);

    try {
      return new SpecificDatumReader<SpecificRecordBase>(writer, reader, data)
          .read(null, DecoderFactory.get().binaryDecoder(value, null));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not decode " + writer.getFullName(), e);
    }
  }

  private static String requireHeader(ConsumerRecord<String, byte[]> record, String headerName) {
    String value = header(record, headerName);
    if (value == null) {
      throw new IllegalArgumentException("Missing header: " + headerName);
    }
    return value;
  }

  private static @Nullable String header(ConsumerRecord<String, byte[]> record, String headerName) {
    Header header = record.headers().lastHeader(headerName);
    return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
  }
}
