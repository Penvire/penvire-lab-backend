---
status: accepted
date: 2026-12-08
---

# Events through a transactional outbox, written with the latest schema revision of their package

Services publish state changes and audit records asynchronously over Kafka so other services can react without synchronous coupling. Writing to PostgreSQL and Kafka directly in one use case is not atomic, so each service writes events to an `outbox_event` table inside its database transaction and a relay publishes them as CloudEvents with Avro payloads from published contract packages.

## Decision

- **Transactional outbox:** Use cases append rows to `outbox_event` inside the same database transaction as the state change; they never produce to Kafka directly. A polling relay publishes rows and marks them published; published rows are deleted after 7 days.
- **At-least-once delivery, idempotent consumers:** Consumers maintain an `inbox_event` table keyed by `(consumer_name, event_id)` and record handling inside the same transaction. Failed handlers retry a bounded number of times before moving to `<topic>.<consumer>.dlt`.
- **CloudEvents 1.0 in Kafka binary content mode:** Metadata travels as `ce_` headers (`ce_specversion`, `ce_id`, `ce_source` = `/penvire-lab/<service>`, `ce_type` = `dev.penvire.lab.<service>.<event>.v<major>`, `ce_subject`, `ce_time`, `ce_dataschema`, `content-type` = `application/avro`, plus `ce_traceparent` and `ce_tenantid` where applicable). The record value is the Avro payload alone. Events carry facts and internal actor attribution, **never bearer tokens**.
- **Versioned Avro packages, no schema registry:** Schemas live in `penvire-lab-contracts` under `asyncapi/<service>/avro/<full-name>/<revision>.avsc` and ship inside `<service>-events` ([ADR 0001](0001-versioned-contracts-through-published-packages.md)). Every historical revision stays in the package so consumers resolve the writer schema from `ce_dataschema` alone.
- **Latest revision per package & backward-transitive compatibility:** Producers write the latest revision in their pinned `<service>-events` version. Consumers upgrade first before producers raise their dependency. Contracts CI enforces backward-transitive compatibility and unchanged logical types (`timestamp-millis`, decimal scale). Incompatible changes introduce a new major (`v2`) on a new topic.
- **One topic per aggregate type:** Topics are named `<service>.<aggregate>` keyed by aggregate ID, keeping events for one aggregate ordered.

## Considered options

- **Direct dual-write (Postgres then Kafka):** Rejected; crashes between writes silently drop or duplicate events.
- **Debezium CDC:** Rejected for operational simplicity; requires Kafka Connect in every self-hosted deployment. Because the outbox schema is unchanged, CDC can still replace the relay later.
- **Apicurio Schema Registry:** Rejected to keep the stack at seven components with contract packages as the single source of truth.
- **Structured CloudEvents mode:** Rejected because every consumer would have to decode payloads just to read routing/tracing headers.

## Consequences

- Consumers must deploy a new `<service>-events` version containing a new schema revision before the producer bumps its dependency to emit that revision.
