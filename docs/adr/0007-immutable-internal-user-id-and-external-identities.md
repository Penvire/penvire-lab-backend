---
status: accepted
date: 2026-12-08
---

# Immutable internal user IDs and external identity mapping

Storing an identity provider's raw `sub` directly in OpenFGA tuples, database foreign keys, Kafka events, and immutable audit logs couples the entire platform to one IdP realm forever and creates collision risks across multiple issuers. Every service therefore identifies human users solely by an immutable internal **`user_id` (UUIDv7)**, mapped from external IdP `(iss, sub)` pairs in `tenant`.

## Decision

- **Immutable internal `user_id` (UUIDv7) everywhere:** OpenFGA subjects (`user:<user_id>`), service database foreign keys, Kafka actor attribution, Machine JWT `sub` for personal API tokens, and `AuditRecorded.actorId` ([ADR 0006](0006-audit-events-recorded-by-each-service.md)) always use Penvire's internal `user_id`, never a raw IdP `sub`.
- **Append-only identity link table:** `tenant` owns `external_identities(iss, sub) -> user_id` with a unique constraint on `(iss, sub)`. Accounts are never merged automatically by email, and retired bindings are never reused. Migrating IdPs or rebuilding a Keycloak realm adds verified `(new_iss, new_sub) -> existing user_id` mappings without rewriting OpenFGA tuples, foreign keys, or audit history.
- **Read-only resolution on domain services:** `libs/security` resolves Human IdP `(iss, sub) -> user_id` via `PrincipalResolver`: a bounded in-process positive cache backed by a **read-only** cold-miss lookup to `tenant` (`/internal/v1/identities/resolve`, authenticated with `penvire-internal`). Unknown `(iss, sub)` fails closed with `403`; unreachable `tenant` fails closed with `503`. Optional compacted Kafka topic `tenant.identity-map` warms caches without being a correctness dependency.
- **Explicit provisioning only:** Only login/onboarding flows (`bff` login callback, `GET /me`, or `tenant` invite/onboarding) perform idempotent resolve-or-create so random read endpoints can never auto-provision rows from uninvited IdP accounts.

## Considered options

- **Using Keycloak's `sub` directly across OpenFGA and all services:** Rejected; migrating from LAB `identity` to Keycloak, migrating between Keycloak realms, or adopting another IdP would require rewriting every OpenFGA tuple, database foreign key, and audit record.
- **Auto-creating `user_id` rows on cold cache misses from any domain service:** Rejected; turns read-only endpoints into database writers and lets uninvited IdP accounts create user records outside onboarding.

## Consequences

- `libs/security` requires an internal `penvire-internal` client credential (or service-to-service trust) to perform cold-miss `(iss, sub)` lookups against `tenant`. Machine JWTs from `credentials` already carry `sub = user_id` (or `sa_id`) and skip this lookup.
