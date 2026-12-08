---
status: accepted
date: 2026-12-08
---

# Multi-tenancy via X-Tenant-Id header and per-tenant auth policy

Baking a tenant ID into human access tokens forces either custom Keycloak plugins or a custom user OAuth server in production, and requires minting new tokens on every workspace switch. Instead, human IdP tokens stay standard and tenant-free, tenant context travels explicitly in the `X-Tenant-Id` request header, and each service enforces both data isolation and the tenant's live `TenantAuthPolicy` via OpenFGA and compacted Kafka state.

## Decision

- **Default-required `X-Tenant-Id` header:** A global filter in `libs/security` requires exactly one canonical lowercase UUID `X-Tenant-Id` header on every endpoint by default. Only explicitly annotated global endpoints (`@TenantOptional`, such as `/me`, `GET /tenants`, and health checks) may omit it. Duplicate headers, comma-combined headers, malformed UUIDs, or query-string tenant parameters fail with `400`.
- **Pinned machine tokens beat the header:** Machine JWTs from `credentials` ([ADR 0009](0009-thin-credentials-service-for-ci-oidc-and-api-tokens.md)) always carry a pinned `tid` claim (and optional `res` resource ceiling). If `X-Tenant-Id` is sent and differs from `token.tid`, the request fails with `403`; if omitted, `token.tid` is used.
- **Tenant-management routes match path and header:** Routes carrying `/v1/tenants/{id}` require `X-Tenant-Id == {id}` (`403` on mismatch).
- **Database isolation without existence oracles:** Every tenant query filters by `WHERE tenant_id = :tid AND id = :id`, returning `404` when absent. Sensitive responses emit `Cache-Control: no-store` (or `Vary: X-Tenant-Id, Authorization`), and `libs/security` copies the resolved `tenant_id` into OTel trace attributes and log MDC.
- **Zero-lag per-tenant auth policy (`TenantAuthPolicy`):** `tenant` owns versioned tenant policies (`min_acr`, `max_session_age_s`, `required_idp_aliases`, `sso_scope`, `allow_api_tokens`, `allow_edge_swap`, `max_api_token_ttl_s`) and publishes them to compacted Kafka topic `tenant.policy`. OpenFGA stores one active marker per tenant: `(tenant:<tid>, active, policy_revision:<tid>_v<rev>)`. Every domain request verifies the cached `policy_rev` inside its existing OpenFGA `BatchCheck` ([ADR 0010](0010-fine-grained-authorization-with-openfga.md)); a stale replica sees `false`, reloads the current revision from `tenant` (or fails closed `503`), and re-evaluates before allowing. Shortfalls return RFC 9470 `401` (`WWW-Authenticate: Bearer error="insufficient_user_authentication", acr_values=..., max_age=...` plus `required_idp_aliases` when SSO is required).

## Considered options

- **Single-tenant `tid` baked into every human JWT:** Rejected because stock Keycloak cannot enforce dynamic Penvire tenant membership and policy checks on token issuance/refresh without custom Java SPIs or a custom OAuth server in front of Keycloak.
- **`/v1/tenants/{tid}/...` in every URL path:** Rejected to keep API URLs clean and uniform across `GET`, `POST`, `DELETE`, and multipart uploads while preserving identical security (both path and header are untrusted client input validated against DB `tenant_id`, pinned `tid`, and OpenFGA).
- **Tenant ID in JSON request bodies or query parameters:** Rejected; breaks `GET`/`DELETE`/streaming uploads, leaks into URL logs/history, and prevents a single pre-handler security filter.
