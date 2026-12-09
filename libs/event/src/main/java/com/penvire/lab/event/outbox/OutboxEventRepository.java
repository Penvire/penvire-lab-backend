package com.penvire.lab.event.outbox;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class OutboxEventRepository implements PanacheRepositoryBase<OutboxEventEntity, UUID> {

  private static final long RELAY_LOCK_KEY = 0x5045_4e56_4f42_4f58L; // "PENVOBOX

  /** Acquires the transaction-scoped relay lock; returns false if another replica holds it. */
  boolean tryBecomeRelay() {
    return Boolean.TRUE.equals(
        getEntityManager()
            .createNativeQuery("SELECT pg_try_advisory_xact_lock(:key)")
            .setParameter("key", RELAY_LOCK_KEY)
            .getSingleResult());
  }

  @SuppressWarnings("unchecked")
  List<OutboxEventEntity> lockUnpublished(int limit) {
    return getEntityManager()
        .createNativeQuery(
            """
            SELECT * FROM outbox_event
            WHERE published_at IS NULL
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """,
            OutboxEventEntity.class)
        .setParameter("limit", limit)
        .getResultList();
  }

  long deletePublishedBefore(Instant cutoff) {
    return delete("publishedAt < ?1", cutoff);
  }
}
