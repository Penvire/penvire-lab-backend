---
status: accepted
date: 2026-12-08
---

# Fine-grained authorization with modular OpenFGA

Services require live relationship-based authorization across tenants, custom roles, teams, third-party app installations, credentials, and future domain resources (engagements, findings, evidence, reports). Baking roles into JWTs leaves revocations stale until expiry, while duplicating SQL role tables and caches across services drifts. Penvire therefore adopts **OpenFGA** (backed by PostgreSQL in PROD and SQLite in local `devenv`) as its shared fine-grained authorization engine, owned as a modular contract (`schema: '1.2'`) in `penvire-lab-contracts`.

## Decision

- **Modular contract-owned model (`dev.penvire.lab:fga-model`):** Maintained in `penvire-lab-contracts/fga/` using OpenFGA modular models (`fga.mod`, `schema: '1.2'`), tested with `fga model test` in CI, and published as compiled JSON ([ADR 0001](0001-versioned-contracts-through-published-packages.md)). `build-logic` (`FgaModelCodeGenerator`) generates typed Java `FgaModelType`, `*Permission`, and `*Resource` classes for `libs/fga`. Changes follow expand-and-contract.
- **Minimal baseline Day-1 modules (`core`, `credentials`, `tenant`):**
  - `core.fga`: isolated principal types `user`, `service_account`, `internal_service`, and `app` (third-party OAuth clients).
  - `credentials.fga`: subject-bound `credential#holder` for instant per-token and per-trust-rule revocation ([ADR 0009](0009-thin-credentials-service-for-ci-oidc-and-api-tokens.md)).
  - `tenant.fga`: `policy_revision#active` ([ADR 0003](0003-multi-tenancy-via-header-and-tenant-auth-policy.md)), tenant-scoped `team` and custom `role` (`assignee: [user, team#member, tenant#member, service_account]`), direct-only single-tuple kill switches (`member`, `guest`, `machine`, `installed_app`, `internal_reader`), `owner: owner_role and member`, 4-tuple atomic `suspended` (`user:*`, `service_account:*`, `internal_service:*`, `app:*`), and reusable `active_*` principal-class gates (`active_member`, `active_participant`, `active_machine`, `active_non_guest`, `active_any`, `active_app`).
  - Domain service modules (`engagement`, `finding`, `evidence`, `report`) are added incrementally as each service is designed, binding custom `[role#assignee]` capabilities and intersecting with `active_* from tenant` so guests never touch raw evidence and tenant admins hold no implicit evidence custody.
- **First-party vs third-party app confinement:** `libs/security` holds a static allow-list of first-party OAuth client IDs (`azp`). Any other `azp` is treated as a third-party app (blocked on `@InteractiveOnly` routes) and must satisfy `(app:<azp>, active_app, tenant:<tid>)` in the request's `BatchCheck`. Uninstalling the app deletes one tuple and cuts off access immediately.
- **Single `HIGHER_CONSISTENCY` `BatchCheck`, stateless HA, and fail closed:** OpenFGA is stateless and runs `≥2` replicas behind load balancing against PostgreSQL in PROD (one SQLite instance in local `devenv`), placing it on the same availability tier as PostgreSQL rather than a single-process SPOF. Every protected operation runs one `HIGHER_CONSISTENCY` `BatchCheck` checking resource permission, `policy_revision#active`, `credential#holder` (for Machine JWTs), and `active_app` (for third-party apps). OpenFGA outages, timeouts, or 429/5xx errors fail closed with `503 Service Unavailable`. Low-risk metadata reads may opt into OpenFGA's built-in `MINIMIZE_LATENCY` later only if measured load demands it; sensitive endpoints (evidence, clearance, admin, `credential#holder`, `policy_revision#active`) always use `HIGHER_CONSISTENCY`. Plain `ListObjects` is disallowed for exhaustive pagination because OpenFGA silently truncates around 1000 results / 3 s; list endpoints use tenant-filtered SQL keyset pagination + `BatchCheck` (with an active-admin metadata fast path where appropriate).
- **Postgres-authoritative fail-closed dual-write:**
  - **Grants:** Commit authoritative DB state (`active` + `fga_sync_outbox`) first, then write OpenFGA idempotently (`on_duplicate: ignore`); outbox retries post-commit failures.
  - **Revocations / suspensions:** Commit DB state (`revoking` + `fga_sync_outbox`) first, delete/swap OpenFGA tuples synchronously, then mark `revoked`. Return `200` only after OpenFGA confirms (else `503` while the durable outbox retries). Relays and reconcilers apply current DB desired state under row lock and never reuse retired credential IDs so timed-out grants cannot resurrect revocations.
- **Bounded mid-stream revocation:** Long-running streaming downloads re-check OpenFGA every `≤30 s` or `32 MiB` and on every Range request, immediately aborting on denial. Async Kafka workers re-check OpenFGA as the original user before reading S3 and before publishing delivery.

## Considered options

- **Redis/Valkey revocation cache alongside OpenFGA:** Rejected; adds another stateful infrastructure component and cache-invalidation drift when live `HIGHER_CONSISTENCY` `BatchCheck` on PostgreSQL-backed OpenFGA already gives instant revocation.
- **Hardcoded job-title roles only (`tester`, `auditor`, `lead`) instead of `role#assignee`:** Rejected; prevents consultancy tenants from defining custom roles (such as Junior Tester or QA Reviewer) without schema changes.
- **Mirroring every evidence or finding row into OpenFGA:** Rejected; normal items check engagement-level relations using the DB row's `engagement_id`, while per-item tuples exist only for restricted items requiring explicit named-user clearance.

## Consequences

- OpenFGA is an intentional fail-closed dependency: if all OpenFGA replicas or PostgreSQL are unreachable, protected endpoints return `503` rather than serving stale-cached allows. Running `≥2` stateless OpenFGA replicas on PostgreSQL avoids single-container downtime.
