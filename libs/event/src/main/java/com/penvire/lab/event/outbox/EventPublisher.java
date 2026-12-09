package com.penvire.lab.event.outbox;

import com.penvire.lab.event.EventType;
import com.penvire.lab.event.SchemaCatalog;
import com.penvire.lab.persistence.IdGenerator;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumWriter;
import org.apache.avro.specific.SpecificRecordBase;
import org.jspecify.annotations.Nullable;

/** Appends domain and audit events to the transactional outbox in the caller's transaction. */
@ApplicationScoped
public class EventPublisher {

  private final OutboxEventRepository outbox;
  private final SchemaCatalog schemas;
  private final IdGenerator ids;
  private final Clock clock;

  public EventPublisher(
      OutboxEventRepository outbox, SchemaCatalog schemas, IdGenerator ids, Clock clock) {
    this.outbox = outbox;
    this.schemas = schemas;
    this.ids = ids;
    this.clock = clock;
  }

  @Transactional(Transactional.TxType.MANDATORY)
  public UUID publish(String topic, String subject, SpecificRecordBase payload) {
    return append(topic, subject, null, payload);
  }

  @Transactional(Transactional.TxType.MANDATORY)
  public UUID publish(String topic, String subject, String tenantId, SpecificRecordBase payload) {
    return append(topic, subject, tenantId, payload);
  }

  @Transactional(Transactional.TxType.MANDATORY)
  public UUID publishKeyedById(
      String topic, @Nullable String tenantId, SpecificRecordBase payload) {
    return append(topic, null, tenantId, payload);
  }

  private UUID append(
      String topic,
      @Nullable String subject,
      @Nullable String tenantId,
      SpecificRecordBase payload) {
    EventType eventType = EventType.of(payload.getSchema());
    if (!topic.startsWith(eventType.service() + ".")) {
      throw new IllegalArgumentException(
          eventType.type() + " belongs to " + eventType.service() + ", not topic " + topic);
    }

    OutboxEventEntity row = new OutboxEventEntity();
    row.id = ids.next();
    row.topic = topic;
    row.type = eventType.type();
    row.source = eventType.source();
    row.subject = subject != null ? subject : row.id.toString();
    row.time = clock.instant();
    row.dataschema = schemas.latestOf(payload).dataSchema().urn();
    row.traceparent = currentTraceParent();
    row.tenantId = tenantId;
    row.payload = encode(payload);
    outbox.persist(row);
    return row.id;
  }

  private static byte[] encode(SpecificRecordBase payload) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().directBinaryEncoder(out, null);
    try {
      new SpecificDatumWriter<SpecificRecordBase>(payload.getSchema(), payload.getSpecificData())
          .write(payload, encoder);
      encoder.flush();
    } catch (IOException e) {
      throw new UncheckedIOException("Could not encode " + payload.getSchema().getFullName(), e);
    }

    return out.toByteArray();
  }

  private static @Nullable String currentTraceParent() {
    Map<String, String> carrier = new HashMap<>();
    W3CTraceContextPropagator.getInstance()
        .inject(
            Context.current(),
            carrier,
            (map, key, value) -> {
              if (map != null) {
                map.put(key, value);
              }
            });

    return carrier.get("traceparent");
  }
}
