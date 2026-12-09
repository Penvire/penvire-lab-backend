package com.penvire.lab.event.inbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.util.UUID;

@ApplicationScoped
public class InboxEventRepository
    implements PanacheRepositoryBase<InboxEventEntity, InboxEventEntity.Key> {

  /** Claims the event for this consumer; returns false if already processed. */
  boolean claim(String consumer, UUID eventId, Instant now) {
    return getEntityManager()
            .createNativeQuery(
                """
                INSERT INTO inbox_event (consumer, event_id, processed_at)
                VALUES (:consumer, :eventId, :now)
                ON CONFLICT DO NOTHING
                """)
            .setParameter("consumer", consumer)
            .setParameter("eventId", eventId)
            .setParameter("now", now)
            .executeUpdate()
        == 1;
  }

  long deleteProcessedBefore(Instant cutoff) {
    return delete("processedAt < ?1", cutoff);
  }
}
