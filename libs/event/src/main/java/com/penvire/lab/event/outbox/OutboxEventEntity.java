package com.penvire.lab.event.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Transactional outbox row holding CloudEvents metadata and Avro payload bytes. */
@Entity
@Table(name = "outbox_event")
@SuppressWarnings("NullAway.Init")
class OutboxEventEntity {

  @Id UUID id;

  String topic;

  String type;

  String source;

  String subject;

  Instant time;

  String dataschema;

  @Nullable String traceparent;

  @Column(name = "tenantid")
  @Nullable String tenantId;

  byte[] payload;

  @Column(name = "published_at")
  @Nullable Instant publishedAt;
}
