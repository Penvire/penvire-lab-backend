package com.penvire.lab.audit;

import dev.penvire.lab.widget.events.v1.AuditRecorded;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.specific.SpecificDatumReader;
import org.jspecify.annotations.Nullable;

/** Reads audit events written to {@code outbox_event} and committed widget rows. */
@ApplicationScoped
public class RecordedAudits {

  /** One outbox row on {@code widget.audit}, with its Avro payload decoded. */
  public record Row(
      UUID id,
      String topic,
      String type,
      String subject,
      @Nullable String tenantId,
      AuditRecorded event) {}

  private final EntityManager entityManager;

  RecordedAudits(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  public List<Row> withSubject(String subject) {
    return rows(() ->
        entityManager
            .createNativeQuery(SELECT_ROWS + " AND subject = :subject ORDER BY id")
            .setParameter("subject", subject));
  }

  public List<Row> ofAction(String action) {
    return rows(() -> entityManager.createNativeQuery(SELECT_ROWS + " ORDER BY id")).stream()
        .filter(row -> row.event().getAction().toString().equals(action))
        .toList();
  }

  public boolean widgetExists(UUID id) {
    Number count =
        QuarkusTransaction.requiringNew()
            .call(() ->
                (Number)
                    entityManager
                        .createNativeQuery("SELECT count(*) FROM widget WHERE id = :id")
                        .setParameter("id", id)
                        .getSingleResult());
    return count.longValue() > 0;
  }

  private static final String SELECT_ROWS =
      "SELECT id, topic, type, subject, tenantid, payload FROM outbox_event"
          + " WHERE topic = 'widget.audit'";

  private static List<Row> rows(Supplier<Query> query) {
    List<?> results = QuarkusTransaction.requiringNew().call(() -> query.get().getResultList());
    return results.stream().map(RecordedAudits::row).toList();
  }

  private static Row row(Object result) {
    Object[] columns = (Object[]) result;
    return new Row(
        (UUID) columns[0],
        (String) columns[1],
        (String) columns[2],
        (String) columns[3],
        (String) columns[4],
        decode((byte[]) columns[5]));
  }

  private static AuditRecorded decode(byte[] payload) {
    try {
      return new SpecificDatumReader<>(AuditRecorded.class)
          .read(null, DecoderFactory.get().binaryDecoder(payload, null));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
