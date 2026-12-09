package com.penvire.lab.event.inbox;

import com.penvire.lab.event.DataSchema;
import java.time.Instant;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecordBase;
import org.jspecify.annotations.Nullable;

/** Decoded CloudEvent attributes and Avro payload handed to consumer handlers (ADR 0004). */
public record IncomingEvent(
    UUID id,
    String source,
    String type,
    String subject,
    Instant time,
    DataSchema dataSchema,
    @Nullable String tenantId,
    @Nullable String traceparent,
    SpecificRecordBase payload) {}
