---
status: accepted
date: 2026-12-08
---

# Event library: one relay per service, SmallRye consumers, and migrations shipped by the library

[ADR 0004](0004-events-written-with-the-latest-revision-of-their-package.md) defines how events travel. A shared `libs/event` library implements the relay, consumer inbox, Avro decoding, and schema migrations once for every service.

## Decision

- **One active relay per service, ordered delivery:** Each poll run acquires a PostgreSQL transaction advisory lock (`pg_try_advisory_xact_lock`) and skips if another replica holds it. Rows publish in ID order (batch of 100), awaiting broker acknowledgement and stopping on the first failure so later events for an aggregate never overtake failed earlier ones.
- **Trace context in both headers:** Produced records carry both `ce_traceparent` (CloudEvents) and plain `traceparent` (W3C, read natively by SmallRye/OpenTelemetry).
- **SmallRye Kafka consumers + claim-first inbox:** Services declare `@Incoming` `@Blocking` channels delegating to `EventConsumer`. SmallRye owns polling, rebalancing, offset commits, and dead-letter routing (`<topic>.<consumer>.dlt`). `EventConsumer` claims each event via `INSERT INTO inbox_event ... ON CONFLICT DO NOTHING` inside a fresh transaction before running the handler.
- **Bounded retries for handler failures; immediate DLT for decode errors:** Handler exceptions retry `penvire.event.consumer.attempts` times (default 3) with exponential backoff (default `1 s`) before dead-lettering. Deterministic decoding failures (unknown schema revision, malformed payload, missing CloudEvents headers) dead-letter immediately without retry.
- **Unknown event types on shared topics are skipped:** An event whose Avro class is not on the consumer's classpath is skipped at debug level without entering the inbox; a known type with an unknown revision still fails to DLT.
- **Avro trusted package allow-list:** Configures Avro 1.12's trusted packages allow-list (`CVE-2024-47561`) strictly to `dev.penvire.lab.<service>.events.v<major>`.
- **Library-shipped Flyway migrations:** `libs/event` ships `V0_1__create_outbox_event.sql` and `V0_2__create_inbox_event.sql` under `db/event` with Flyway `out-of-order` enabled; service migrations start at `V1`. Retention sweeps delete published outbox rows after 7 days and inbox rows after 14 days.

## Considered options

- **Custom Kafka consumer threads:** Rejected; duplicates SmallRye's rebalancing, graceful shutdown, health, and tracing integration.
- **Service-owned copies of outbox/inbox SQL:** Rejected; drifts from the library's JPA entities across services.
