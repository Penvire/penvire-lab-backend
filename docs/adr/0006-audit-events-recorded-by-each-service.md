---
status: accepted
date: 2026-12-08
---

# Audit events recorded by each service through its outbox, beside its domain events

Domain events cannot serve as a security audit trail: denied actions and sensitive reads change no state and emit no domain events, and domain events omit caller credentials and authentication context. Every service therefore records immutable **audit events** through its own transactional outbox ([ADR 0004](0004-events-written-with-the-latest-revision-of-their-package.md)), declared via `@Audited` in `libs/audit` and summarized in a committed `audit-manifest.yaml`.

## Decision

- **Shared `AuditRecorded` Avro shape (`asyncapi/audit-recorded.avsc`):** Every service publishes `dev.penvire.lab.<service>.events.v1.AuditRecorded` exclusively on `<service>.audit` (keyed by `targetId`, else `actorId`, else `ce_id`; tenant-scoped actions set `ce_tenantid`). Contracts CI rejects drift from the shared definition.
  - **Outcome:** `SUCCESS`, `DENIED`, `FAILED`.
  - **Actor attribution:** `actorType` (`USER`, `SERVICE_ACCOUNT`, `INTERNAL_SERVICE`, `SYSTEM`, `ANONYMOUS`), immutable internal `actorId` ([ADR 0007](0007-immutable-internal-user-id-and-external-identities.md)), `clientId` (`azp`), `credType` (`idp`, `api`, `sa`, `federated`), `credId`, `prov` (CI provenance), `idpAlias`, `jti`, and `executorId` (for deferred worker execution on behalf of a user).
  - **Target & changes:** `targetType`, `targetId`, `reason` (machine-readable code, never raw exception messages), and `changes` (`fieldPath`, `oldValue`, `newValue`).
- **Record changed values by default; exclude private data explicitly:** Every changed field records old and new values unless marked `pathOnly`, `ignore`, `ignoreTypes`, or `@AuditIgnored`. Secrets, tokens, pre-signed URLs, and evidence contents are never recorded.
- **Transactional guarantees:** `SUCCESS` commits in the action's own database transaction; `DENIED` and `FAILED` record in a fresh transaction after the business transaction rolls back ([ADR 0008](0008-audited-actions-choose-recorded-failures.md)). For streaming evidence downloads, authorization is audited before streaming starts and completion or mid-stream revocation (`interrupted_revoked`) is recorded separately.
- **Committed `audit-manifest.yaml`:** `./gradlew build` inspects compiled `@Audited` methods via Jandex (`build-logic`) and writes `services/<service>/audit-manifest.yaml`. CI fails if the committed file is stale and posts a diff comment on PRs touching audit manifests so reviewers see every newly audited field.

## Considered options

- **Synchronous RPCs to the Audit service:** Rejected; breaks atomicity with the business write and turns Audit downtime into a platform-wide outage.
- **Structured logs to Loki as the audit trail:** Rejected; logs are sampled, lack delivery guarantees, and have no schema contract.
- **Allowlisting every audited field instead of excluding sensitive ones:** Rejected; forgetting a field silently blinds the audit trail, while `audit-manifest.yaml` makes accidental PII additions obvious in PR review.
