# Penvire — authentication and authorization architecture

Simplified, self-hostable auth architecture for Penvire.
Hard constraint: **everything must be self-hostable with a small operational footprint (Docker Compose or standard Kubernetes); no bought services, no enterprise platform stack.**

This document is a greenfield production design proposal, not an accepted decision. Turning parts of it into ADRs is a separate step.

## Stack

Only seven building blocks (no Redis/Valkey required):

| Component | Role |
| --- | --- |
| **Microservices** | `bff`, `tenant`, `engagement`, `evidence`, `audit`, `reports`, plus a thin `credentials` service (in LAB, `services/identity` can optionally run behind the same OIDC JWKS contract) |
| **Keycloak 26.x (+ optional Keycloakify)** (PROD) | Stock Keycloak (pinned `≥26.2`, zero custom Java auth SPIs, single realm `penvire`, one permanent auth origin). Start with stock Keycloak UI; add a presentation-only **Keycloakify** theme JAR later when branding is needed (Login + stock Account or Account v3 single-page; **no Account v1 multi-page**). Owns human login, MFA, passkeys, recovery, enterprise OIDC/SAML SSO brokering, interactive OAuth (BFF/CLI/desktop), and autonomous service `client_credentials` |
| **Traefik** | TLS, routing, rate limits, header sanitization, rejecting duplicate security headers, blocking Keycloak `/admin/*` & `/realms/master` publicly, and private `ForwardAuth` swap *only* for `pnv_*` API tokens |
| **OpenFGA** | Live relationship authorization, tenant isolation, instant revocation (stateless `≥2` replicas on PostgreSQL in PROD; 1 SQLite instance in local `devenv`) |
| **PostgreSQL** | Authoritative service databases, OpenFGA store, Keycloak database, BFF sessions, `external_identities`, `fga_sync_outbox`, audit outbox, API-token/revocation state, and OIDC `(iss, jti)` replay table |
| **Kafka** | Domain and audit events via transactional outbox, async jobs (facts and internal actor attribution only, never tokens), compacted `tenant.policy` state, optional `tenant.identity-map` warm-up, and `credentials.jwks.rotated` emergency cache-flush signal |
| **S3 bucket** | Bring-your-own S3-compatible storage (AWS S3, MinIO, Garage, Ceph RGW, R2, etc.) for evidence blobs (SSE enabled) |

## At a glance

1. **No custom user OAuth server in PROD.** Stock **Keycloak 26.x** (branded with a static **Keycloakify** Login + Account v3 theme JAR, zero Java auth SPIs) handles human login, MFA, passkeys, refresh rotation, RP-initiated & Back-Channel Logout, enterprise SSO brokering, and `client_credentials`. Penvire builds only a thin `credentials` service (~2 exchange/JWKS endpoints + management APIs) for GitHub OIDC exchange and `pnv_*` API tokens.
2. **Services trust isolated per-issuer JWKS configs locally:** the Human IdP (Keycloak) and Penvire's `credentials` service — never merged. Both emit `typ: at+jwt`. Autonomous internal services use a separate audience (`penvire-internal`) and non-public routes.
3. **Immutable internal `user_id` (UUIDv7) everywhere.** OpenFGA, DB foreign keys, Kafka events, and audit logs never store raw IdP `sub` as a business key. `tenant` owns append-only `external_identities(iss, sub) -> user_id`, cached locally in `libs/security` with cold-miss lookup.
4. **Tenant context travels in `X-Tenant-Id` + per-tenant auth policy.** Human IdP tokens stay tenant-free. Every tenant endpoint requires one canonical `X-Tenant-Id` UUID by default, enforces the tenant's live `TenantAuthPolicy` (`min_acr`, `max_session_age_s`, `required_idp_aliases`), filters SQL by `tenant_id`, and checks live OpenFGA state. Machine/API tokens additionally pin `tid` (and for CI, an explicit engagement/resource ceiling).
5. **Authorization = valid per-issuer JWT ∩ `X-Tenant-Id` (and pinned `tid`/resource ceiling) ∩ uniform `@RequiresScope` ∩ live `TenantAuthPolicy` ∩ `HIGHER_CONSISTENCY` OpenFGA `BatchCheck` (resource + `policy_revision` + `credential#holder`) ∩ domain state.**
6. **Tenant admin ≠ evidence custody; engagement lead ≠ automatic restricted-evidence clearance.** Administering a tenant never implies reading raw evidence, customer guests can never hold evidence custody even if misassigned, and restricted evidence requires an explicit named-user `cleared` grant.
7. **CI uses OIDC federation, not static secrets.** GitHub Actions exchanges its OIDC token for a `≤5 min` upload-only service-account JWT bound to one tenant, one engagement ceiling, and one versioned trust registration.
8. **Revocation honesty (no Redis/Valkey needed):** New requests fail **immediately** via synchronous OpenFGA deletion (`tenant#member` 1-tuple kill switch, `tenant#suspended` 3-tuple kill switch, `credential#holder` for individual tokens/trust rules). In-flight streaming downloads re-check OpenFGA on a bounded interval (`≤30 s` or `32 MiB`) and abort immediately on denial.
9. **Everything runs in Docker Compose or standard Kubernetes** without Vault/OpenBao, SPIRE, Envoy, Coraza, or Redis/Valkey.

## Principles

1. **Default deny, fail closed.** Unknown tokens, duplicate security headers, missing `X-Tenant-Id`, wrong audience, missing scope, unrecognized `ptyp`, or an unavailable OpenFGA/policy revision yield `400`/`401`/`403`/`503`, never an allow.
2. **A token says who and how; OpenFGA decides what.** Tokens carry subject, explicit `ptyp`, audience, expiry, mandatory scopes, and (where applicable) pinned tenant/resource ceiling, credential id, authentication strength (`acr`, `auth_time`), and login-source context. Never roles or permission lists.
3. **Distinguish subject, credential, and principal type.** Interactive humans (`user`), personal API tokens (`user` + `cred.typ=api`), tenant CI service accounts (`service_account`), and autonomous internal services (`internal_service`) are strictly separated in token profiles, OpenFGA types, and audit.
4. **Authorize where data leaves or changes.** Include list endpoints, streaming downloads (and mid-stream chunks), range requests, report generation, and async export workers (always re-checking as the original user).
5. **Postgres is authoritative; OpenFGA is a derived index; dual-write ordering always fails closed.**
   - **Grants:** Commit DB state (`active` + `fga_sync_outbox` row) **first**, then write OpenFGA idempotently (`on_duplicate: ignore`). Outbox retries post-commit failures.
   - **Revocations / suspensions:** Commit DB state (`revoking` + `fga_sync_outbox` row) **first**, delete the OpenFGA tuple (or write suspension/revision swap) **synchronously**, then mark `revoked`. Return success only after OpenFGA confirms; on OpenFGA failure return `503` while the durable outbox keeps retrying.
   - **No resurrection:** Relays and periodic reconcilers apply **current DB desired state** under row lock (never replaying historical grant events) and use irreversible credential/generation IDs so timed-out in-flight grants can never restore acknowledged revocations.
6. **Prefer no stored secrets.** OIDC federation first; prefixed, hashed, immutable expiring static tokens (`pnv_api_`, `pnv_sa_`) only as fallback.
7. **Everything security-relevant is an audit event**, linked by internal `actor_id`, `actor_type` (`ptyp`), `tenant_id`, `cred_type`, `cred_id`, `prov`, `jti`, `idp_alias`, and `trace_id`. Never log token values or pre-signed URLs.

## Architecture

```text
  Browser        CLI / Desktop      CI (GitHub Actions)      Script / Scanner (curl, Burp)
     │ __Host-       │ KC JWT              │ GitHub OIDC JWT         │ Bearer pnv_api_…
     ▼ cookie        │ (at+jwt)            │                         │
  ┌──────┐           │                     ▼                         │ (exchange at /token/exchange
  │ BFF  │──KC JWT───┤             ┌───────────────────────┐         │  OR private ForwardAuth swap)
  └──────┘           │             │ Credentials service   │◀────────┘
     ▲ back-channel  ▼             │  POST /token/exchange │
     │ logout  ┌──────────────┐    │  GET  /.well-known/   │ (KEK-encrypted ES256 keys in Postgres;
     │         │   Traefik    │◀──▶│       jwks.json       │  Postgres trust rules, tokens, jti replay)
     │         │  TLS, route, │    └───────────────────────┘
     │         │  strip/dedup │      ▲
     │         │  block /admin│      │ (private ForwardAuth ONLY for single Bearer pnv_*)
     │         └──────┬───────┘
     │                │ Keycloak JWT (pass-through) OR Penvire Machine JWT (≤5 min)
     │                │ + single canonical X-Tenant-Id header
     │                ▼
     │  ┌────────┬────────────┬──────────┬───────┬─────────┐   local libs/security (isolated per-iss JWKS,
     │  │ Tenant │ Engagement │ Evidence │ Audit │ Reports │   external_identities cache, tenant.policy)
     │  └───┬────┴─────┬──────┴────┬─────┴───────┴────┬────┘
     │      │          │           │                  │
     │      ▼          ▼           ▼                  ▼
     │  ┌──────────┐ ┌────────┐ ┌─────────┐   ┌─────────────────────────────────┐
     └──│ OpenFGA  │ │Postgres│ │ User S3 │   │ Stock Keycloak 26.x +           │
        │(BatchChk │ │(auth   │ │ bucket  │   │ Keycloakify theme JAR           │
        │ HIGH_CON)│ │ state) │ │ (SSE)   │   │ (1 realm, 1 origin, zero SPIs:  │
        └──────────┘ └────┬───┘ └─────────┘   │  login, MFA, passkeys, SSO,     │
                          │ outbox + compact  │  human OAuth, svc client_creds) │
                          ▼                   └─────────────────────────────────┘
                     ┌─────────┐
                     │  Kafka  │  domain/audit events, jobs (facts only), tenant.policy, jwks.rotated
                     └─────────┘
```

- **Stock Keycloak 26.x (+ optional Keycloakify) (PROD):** Single realm (`penvire`), one permanent public auth origin (WebAuthn RP ID frozen before enrolling passkeys). Start with stock Keycloak UI; when UI branding is needed, drop in a **Keycloakify** static frontend theme JAR (Login + stock Account or single-page Account v3; **never Account v1 multi-page**, which bundles a Java extension on Keycloak 26.2+). Pin Keycloak, Keycloakify, and theme JAR together; inspect the built JAR for zero Java classes/SPIs; ship local assets only (no third-party JS/analytics). Realm config is managed declaratively (Terraform / `keycloak-config-cli`), never startup `--import-realm` as reconciliation.
- **BFF (web only):** Confidential OIDC client (Code + PKCE) talking to Keycloak. Stores sessions and one active token set per browser session in PostgreSQL (serializing refresh per session, rotating session ID on login/elevation), issues a `__Host-` cookie (`Secure`, `HttpOnly`, `SameSite=Lax`) with CSRF protection (`Origin` + custom header), handles **OIDC Back-Channel Logout** (internal endpoint reachable from Keycloak, clearing sessions by `iss` + `sid`/`sub`), discards any browser-supplied `Authorization` or internal identity headers, and binds tenant selection explicitly to each request/tab (never a mutable global workspace that lets another tab retarget a mutation).
- **Traefik:** TLS termination, routing, rate limits, stripping spoofed inbound headers (`X-User-*`, `X-Penvire-*`, `X-Caller-*`, untrusted `X-Forwarded-*`), strict `forwardedHeaders.trustedIPs` (empty when Traefik is the edge) and `forwardAuth.trustForwardHeader=false`, rejecting duplicate `Authorization` / `X-Tenant-Id` headers, and **blocking Keycloak `/admin/*` and `/realms/master` on the public router** (Keycloak's `hostname-admin` alone does not block the Admin REST API on the public hostname). Human JWTs pass straight through untouched. Dedicated private `ForwardAuth` route matches only a single `(?i)^bearer\s+pnv_` header, forwards only `Authorization`, `X-Tenant-Id`, and sanitized client IP (no cookies/body), and overwrites only `Authorization` on success.
- **Credentials service (thin STS):** Not an OAuth server. Owns immutable API tokens (`pnv_api_`, `pnv_sa_`), tenant service accounts, and CI trust registrations. Exposes `POST /token/exchange`, `GET /.well-known/jwks.json`, and management endpoints. Signs `≤5 min` ES256 Machine JWTs through `TokenSignerPort` using KEK-encrypted keys stored in PostgreSQL (auto-rotated every 30 days).
- **Domain services (`Tenant`, `Engagement`, `Evidence`, `Audit`, `Reports`):** Validate every JWT themselves via `libs/security`, resolve `(iss, sub) -> user_id`, enforce `X-Tenant-Id`, `TenantAuthPolicy`, and `@RequiresScope`, run live `HIGHER_CONSISTENCY` OpenFGA `BatchCheck`, and enforce domain state. Never trust Traefik to have validated anything. Internal endpoints (`/internal/...`) are never routed on public Traefik.
- **Tenant service & OpenFGA:** Tenant owns authoritative membership, immutable `external_identities(iss, sub) -> user_id`, suspension, and `TenantAuthPolicy`. Publishes versioned policies to compacted Kafka `tenant.policy` and updates OpenFGA (`tenant#member`, `tenant#suspended`, `policy_revision#active`) under the fail-closed dual-write contract.

## Principals and credentials

| Principal / client | Credential and flow | Lifetime | Binding / protection | Revocation |
| --- | --- | --- | --- | --- |
| **User, web** | BFF `__Host-` cookie; BFF uses OIDC Code + PKCE against Keycloak | AT `5 min`; refresh per IdP policy (e.g. idle `12 h`, max `7 d`) | Tokens never reach browser; CSRF + explicit tab/request tenant | BFF + Keycloak RP-initiated & Back-Channel Logout; OpenFGA `tenant#member` delete kills tenant access immediately |
| **User, CLI / desktop** | Public OIDC client against Keycloak (loopback + PKCE S256; refresh rotation reuse=0; separate client for Device flow) | AT `5 min`; refresh in OS keychain | PKCE S256; IdP session | Revoke IdP session; OpenFGA `tenant#member` delete kills tenant access immediately |
| **User, script** | Immutable **API token** `pnv_api_…` pinned to 1 tenant + scope subset. Exchanged at `/token/exchange` (or private Traefik `ForwardAuth` swap) | Default `30 d`, max `90 d` (tenant may lower/disable); exchanged JWT `≤ min(5 min, token exp)` | Optional IP allow-list (enforced at exchange/`ForwardAuth`, `≤5 min` JWT window); cannot create credentials | Delete `credential:<id>#holder` in OpenFGA + mark revoked in Postgres (immediate); user leaving tenant or global disablement also blocks immediately |
| **Tenant service account (CI / scanner)** | GitHub OIDC JWT exchanged at `/token/exchange` (preferred); fallback immutable `pnv_sa_…` token | Exchanged JWT `≤ min(5 min, assertion/token exp)`; no refresh token | Exact claim rules + single-use `(iss, jti)` in Postgres + pinned `tid` & engagement `res` ceiling | Delete versioned `credential:<tr_id>_v<rev>#holder` or `tenant#machine` in OpenFGA (immediate); rule edit retires previous generation |
| **Internal service (autonomous)** | Stock Keycloak grant-exclusive `client_credentials` client (`private_key_jwt`, Standard Flow OFF) | AT `5 min` | `aud=penvire-internal` + hardcoded `ptyp=service` + registered `azp` + private network + explicit narrow OpenFGA grants (`internal_service:<azp>`) | Disable Keycloak client / remove `tenant#internal_reader` or `tenant#suspended` |

**Interactive-only operations (`@InteractiveOnly`):** Creating/revoking API tokens or service accounts, editing CI trust rules, managing members/roles, changing tenant policy, granting restricted-evidence clearance, bulk exports, and report publishing require an approved first-party interactive human IdP token (`issuer == HUMAN_IDP && ptyp == user && cred.typ == idp && sid != null`) plus step-up MFA where configured.

## Tokens and audiences

### Two isolated trusted issuers

`libs/security` maintains a per-issuer `TrustedIssuer` registry (designed for N issuers, configured with 2 on Day 1). **Never merge JWKS caches across issuers.** Select the trusted issuer profile from unverified `iss`, verify signature against that issuer's static HTTPS JWKS URL and fixed algorithm allow-list (reject `none`, `HS*`, `jwk`, `jku`, `x5u`, `x5c`, `crit`; enforce `header.alg == jwk.alg`), then re-verify exact `iss`, `typ`, `aud`, `exp`, `iat`, `nbf` (if present), and bounded lifetime. Unknown-`kid` JWKS refetches are single-flight and rate-limited (e.g. max once per 30 s per issuer); never evict a valid snapshot on refresh error, but do not accept expired keys past the hard cache TTL.

| Issuer | Token format & `alg` | Allowed `ptyp` | `typ` header | Validated by |
| --- | --- | --- | --- | --- |
| **Keycloak (Human IdP)** | OIDC JWT (**RS256** only) | `user` (interactive clients) or `service` (`client_credentials` clients) | **`at+jwt`** (enable Keycloak 26.2+ per-client RFC 9068 `at+jwt` toggle; rejects ID tokens `JWT` and logout tokens `logout+jwt`) | Every service locally via Keycloak JWKS |
| **Penvire Credentials service** | Machine JWT (**ES256** only) | `user` (`pnv_api_`) or `service_account` (CI / `pnv_sa_`) | **`at+jwt`** | Every service locally via Credentials JWKS |
| **Opaque secrets** (`pnv_api_…`, `pnv_sa_…`) | 256-bit random, stored as SHA-256 | — | — | Only `credentials`; `libs/security` hard-rejects raw `Bearer pnv_*` with `401` (without logging) |

### Audiences (and how callers get them)

| Audience | Where it comes from | Accepted by |
| --- | --- | --- |
| `https://api.<host>` (or custom `penvire-api`; **never a client ID**) | Access-token-only Audience mapper on Keycloak's `penvire-api` client scope (and set automatically by `credentials` on Machine JWTs). Lightweight access tokens OFF for this scope. | Public `/v1/...` domain APIs + `credentials` management APIs (`ptyp ∈ {user, service_account}`) |
| `penvire-internal` | Access-token-only Audience mapper on Keycloak's `penvire-internal` client scope, attached *only* to grant-exclusive `client_credentials` service clients. | Non-public `/internal/...` (or explicitly `@WorkloadAllowed`) endpoints only (`ptyp == service` + registered `azp`). Cryptographically rejected on all external `/v1/...` routes. |
| `https://<host>/auth/trust/<registration_id>` | Requested by GitHub Actions via `$ACTIONS_ID_TOKEN_REQUEST_URL&audience=…` | Only `POST /token/exchange` on `credentials` |

### Claims & principal isolation

Never infer `ptyp` by defaulting unknown clients to `user`, and never let a Keycloak client enable both interactive grants and `client_credentials`. Attach an administrator-controlled, access-token-only **Hardcoded Claim** mapper per client class (`ptyp = "user"` on `penvire-human`, `ptyp = "service"` on `penvire-service`); missing or unknown `ptyp` fails closed (`401`).

| Claim | Human IdP JWT (Keycloak) | Penvire Machine JWT (`credentials`) | Purpose |
| --- | --- | --- | --- |
| `iss`, `sub`, `aud`, `exp`, `iat`, `jti` | Standard Keycloak values (`sub` = Keycloak UUID; mapped locally via `external_identities(iss, sub) -> user_id`) | Credentials issuer + immutable internal `user_id` (`pnv_api_`) or `sa_id` (CI/`pnv_sa_`) | Identity, lifetime, and `sub` isolation |
| `azp` | Issuing Keycloak client ID (validated against first-party/service registry) | Optional client/caller ref | Distinguishes approved first-party interactive clients and registered internal workloads (`internal_service:<azp>`) |
| `ptyp` | Explicit hardcoded mapper: `user` (requires `sid` + `auth_time`) or `service` (requires `aud=penvire-internal` + registered `azp`) | Explicit: `user` (`pnv_api_`) or `service_account` (CI / `pnv_sa_`) | Closed principal type mapping to typed OpenFGA subject |
| `tid` | Omitted (human spans tenants; tenant selected via `X-Tenant-Id`) | **Always present** (pinned UUID for one tenant) | Confines API tokens and service accounts to one tenant |
| `res` | Omitted | Optional immutable resource ceiling (e.g. `engagement:E17`; **mandatory** for engagement-scoped CI trust rules) | Prevents a CI token for E17 from touching E18 even if the SA holds both grants |
| `scope` | **Always present** (first-party BFF/CLI carry standard interactive scopes; future partner apps carry narrower scopes) | **Always present** (`⊆` credential scope ceiling) | Uniform `@RequiresScope` enforcement on every caller; missing scope grants nothing |
| `cred` | `{typ: idp, id: <sid or azp>}` | `{typ: api \| sa \| federated, id: <token_id or tr_id_vRev>}` | Subject-bound OpenFGA `credential#holder` check and audit |
| `prov` | — | Opaque per-exchange provenance id (federated CI only) | Chain of custody stored on uploaded evidence |
| `acr`, `auth_time` | Keycloak ACR mapper + built-in `User Session Note` mapper (`AUTH_TIME -> auth_time`, `long`, Add to Access Token = ON) | — | Step-up & tenant session-freshness enforcement (`now - auth_time <= max_age`) |
| `idp_alias` | Built-in `User Session Note` mapper (`identity_provider -> idp_alias`, `String`, Add to Access Token = ON; absent on local login) | — | Corroborating login-source context for per-tenant SSO policy (see below) |

### Internal `user_id` resolution (zero Keycloak Admin API writes)

- Every stored reference (OpenFGA `user:<user_id>`, service DB foreign keys, Kafka `actor_id`, audit logs) uses an immutable Penvire **`user_id` (UUIDv7)**.
- `tenant` owns the unique, append-only table `external_identities(iss, sub) -> user_id`. Never merge accounts by email and never reuse a retired binding.
- `libs/security` resolves `(iss, sub) -> user_id` via `PrincipalResolver`: a bounded local in-process positive cache backed by a **read-only** cold-miss lookup to `tenant` (`/internal/identities/resolve`, authenticated with `penvire-internal`; unknown `(iss, sub)` fails closed `403`, unreachable `tenant` fails closed `503`). Only explicit login/onboarding flows (`bff` login callback, `GET /me`, or `tenant` invite/onboarding) perform idempotent resolve-or-create (concurrent first logins return the same committed `user_id`). Compacted Kafka topic `tenant.identity-map` is optional cache warm-up, never a correctness dependency.
- Machine JWTs carry `sub = user_id` (or `sa_id`) directly and need no lookup. Migrating IdPs or rebuilding a Keycloak realm adds new `(new_iss, new_sub) -> existing user_id` rows without rewriting OpenFGA tuples, DB rows, or audit history.

## Multi-tenancy via `X-Tenant-Id` and per-tenant auth policy

Human tokens from stock Keycloak do not carry a tenant claim. Tenant context travels explicitly via `X-Tenant-Id: <canonical-uuid>`:

1. **Default-require, strict header hygiene:** A global filter in `libs/security` requires exactly one `Authorization` header and (unless `@TenantOptional`, e.g. `/me`, `GET /tenants`, health checks) exactly one canonical lowercase UUID `X-Tenant-Id` header. Duplicate headers, comma-combined headers, malformed UUIDs, or query-string tokens fail with `400`. `@TenantOptional` never grants a pinned machine token cross-tenant discovery.
2. **Pin beats header:** When a Machine JWT carries a pinned `tid`:
   - If `X-Tenant-Id` is sent and differs from `token.tid` -> `403`.
   - If `X-Tenant-Id` is omitted -> fall back to `token.tid`.
3. **Tenant-management routes (`/v1/tenants/{id}`):** Require `X-Tenant-Id == {id}` (`403` on mismatch).
4. **Database isolation:** Every query filters by `WHERE tenant_id = :tid AND id = :id`. Missing rows return `404` (no cross-tenant existence oracle). Optional PostgreSQL RLS (`SET LOCAL app.tenant_id`) can be added later without changing APIs.
5. **Caching, downloads, and logs:**
   - Sensitive API responses return `Cache-Control: no-store` (or `Vary: X-Tenant-Id, Authorization` where explicitly cacheable).
   - Browsers must not use bare cookie-authenticated `<a href>` links for evidence downloads (vulnerable to `SameSite=Lax` cross-site top-level GETs); use JS `fetch` or a CSRF-protected `POST` returning a single-use `≤30 s` session-bound download ticket.
   - `libs/security` copies resolved `tenant_id`, internal `actor_id`, `ptyp`, and `cred.id` into OTel trace attributes and log MDC.

### Per-tenant authentication policy (shared human tokens, zero IdP plugins)

Each tenant configures a versioned `TenantAuthPolicy` in `tenant` Postgres: `min_acr`, `max_session_age_s`, `required_idp_aliases` (empty for tenants allowing password login; specific broker aliases for SSO-mandated tenants), `sso_scope` (`ALL | MEMBERS_ONLY`, so external guests can optionally remain exempt from corporate IdP lock while still meeting `min_acr`), `allow_api_tokens`, `allow_edge_swap`, and `max_api_token_ttl_s`.

- **Zero-lag distribution without a `tenant` hot-path SPOF:**
  - `tenant` publishes versioned policy payloads (`policy_rev`) to compacted Kafka topic `tenant.policy` (consumed to end before service readiness; cold-miss fallback to `tenant`, fail closed `503`).
  - OpenFGA stores ONE active marker per tenant: `(tenant:<tid>, active, policy_revision:<tid>_v<rev>)`. On policy tightening, `tenant` atomically swaps the marker (`delete v(N-1)` + `write v(N)` in one OpenFGA `Write`) before returning `200`.
  - Every domain request validates the cached `policy_rev` inside its **existing** OpenFGA `BatchCheck`. A stale/partitioned replica sees `false`, immediately reloads the current revision from `tenant` (or fails closed `503`), and can never authorize under a relaxed policy.
- **Evaluating Tenant A (strict SSO + MFA) vs Tenant B (password allowed):**
  - Example denial: Alice logs in via password for Tenant B (`acr = pwd`, no broker proof), then sends `X-Tenant-Id: <tenant-A>`. Even if Alice is a member of Tenant A with a linked corporate identity, Tenant A's policy rejects the request on **every** Tenant A endpoint (reads, lists, downloads, jobs, CLI) with RFC 9470 `401`:
    ```http
    HTTP/1.1 401 Unauthorized
    WWW-Authenticate: Bearer error="insufficient_user_authentication",
      acr_values="urn:penvire:acr:mfa", max_age=28800
    ```
    plus a `problem+json` extension `{"required_idp_aliases": ["acme-okta"]}` when corporate SSO is required.
  - BFF starts a fresh server-bound authorization transaction (`state`, nonce, PKCE, target tenant, expected internal `user_id`) using `kc_idp_hint=<alias>&prompt=login` (or clean RP logout + fresh broker login if Milestone 0 shows Keycloak retains stale session notes on `prompt=login`). BFF keeps one token set per browser session (multiple token sets on one shared Keycloak SSO cookie do not isolate session notes).
- **Hardening Keycloak brokering against account takeover and session-note spoofing:**
  - **Disable self-service IdP linking server-side:** Remove `manage-account-links` from default realm roles (closes both Account Console and application-initiated `idp_link` — Keycloak's `IdentityBrokerService` writes the `identity_provider` session note during linking, so self-linking must be disabled server-side, not just hidden in the theme).
  - **Harden `First Broker Login`:** Disable AutoLink / "Automatically set existing user" and set `Trust Email` OFF on every tenant IdP. Existing-account linking requires `Verify Existing Account by Re-authentication`. Domain-verify ownership (DNS TXT in Penvire) before binding a domain to a Keycloak Organization. Use unmanaged Organization membership for shared multi-tenant users, and never authorize on the `organization` claim.
  - **Prove corporate-SSO freshness in Milestone 0:** `identity_provider` is corroboration, not standalone proof. Combine disabled self-linking + `required_idp_aliases` + `max_session_age_s` + OIDC broker **Pass Max Age** (and dedicated post-broker execution `amr` where proven). Never combine a stale remembered broker `amr` with a newer local password `auth_time`. Do not advertise strict corporate-SSO freshness modes until Milestone 0 proves linking, `prompt=login` password downgrade, refresh, and broker switching on the pinned Keycloak image.

## Authorization

### Four gates on every protected operation, in order

1. **Token & identity gate** (`libs/security`, local, no I/O on cache hit): verify signature against the issuer-isolated JWKS, exact `iss`, `typ == at+jwt`, `aud` (`penvire-api` on external routes; `penvire-internal` only on `/internal/...` or `@WorkloadAllowed`), algorithm allow-list, explicit `ptyp` + `azp` invariants, and expiry; resolve Human IdP `(iss, sub) -> user_id` via `PrincipalResolver`.
2. **Tenant, scope & policy gate** (`libs/security`): enforce single canonical `X-Tenant-Id` (and pinned `tid` + optional `res` ceiling); enforce `@RequiresScope(...)` uniformly on **every** caller (including humans; missing scope -> `403 insufficient_scope`); reject machine/API/service tokens on `@InteractiveOnly`; evaluate cached `TenantAuthPolicy` (`min_acr`, `now - auth_time <= max_session_age_s`, `required_idp_aliases`, `allow_api_tokens`), returning RFC 9470 `401` on shortfall.
3. **Data + relationship gate** (use case): load the resource with `WHERE tenant_id = :tid AND id = :id` (`404` if absent) and run **one** `HIGHER_CONSISTENCY` OpenFGA `BatchCheck` verifying:
   - `(subject, permission, resource)` (for restricted evidence, `evidence:<id>#can_read`, never falling back to `engagement`),
   - `(tenant:<tid>, active, policy_revision:<tid>_v<cached_rev>)` (on false, reload revision from `tenant` and re-evaluate Gate 2 or return `503`), and
   - for all Machine JWTs (`api`, `sa`, `federated`): `(subject, holder, credential:<cred.id>)`, and
   - for any non-first-party OAuth client (`azp` not in the static first-party allow-list): `(app:<azp>, active_app, tenant:<tid>)` (and reject on `@InteractiveOnly`).
   If OpenFGA is unavailable, return `503`, never allow.
   - **Lists (never use plain `ListObjects`, which silently truncates at ~1000 results / ~3 s):** For engagement metadata lists *only*, check `tenant:<tid>#can_manage_members` (active admin) first to allow a direct SQL-paginated `WHERE tenant_id = :tid` fast path (after Gates 1–2); for non-admins (and all other resources), use tenant-filtered SQL keyset pagination + OpenFGA `BatchCheck` (bounded scan per page + continuation cursor), or `StreamedListObjects` failing closed `503` on deadline if supported by the pinned SDK.
4. **Business state & step-up gate** (domain): enforce business rules (e.g. closed engagement rejects uploads; legal hold blocks deletion; report release state gates stakeholder reads) and operation-specific step-up `acr` + `now - auth_time <= max_age`.

**Scopes** (coarse `resource:verb`, enforced uniformly on all callers): `engagement:read|write`, `evidence:read|upload|delete`, `report:read|publish`, `tenant:read|admin`, `audit:read`, `credential:manage`. First-party BFF/CLI tokens receive the standard interactive scopes via Keycloak default client scopes; management operations additionally require `@InteractiveOnly` and step-up.

### OpenFGA model

Validated with `fga model validate` (`openfga-cli 0.9.0`, `is_valid: true`) and `fga model test` (schema 1.1, including wildcard `suspended from tenant`, single-tuple `member` kill switch, guest exclusion, and restricted evidence):

```text
model
  schema 1.1

type user
type service_account
type internal_service
type app

type credential
  relations
    define holder: [user, service_account]                # subject-bound revocation for API/SA/CI creds

type policy_revision
  relations
    define active: [tenant]                               # zero-lag policy-tightening validity marker

type group
  relations
    define tenant: [tenant]                               # groups belong to exactly one tenant
    define member: [user]

type tenant
  relations
    define member: [user]                                 # direct-only staff kill switch (1 tuple)
    define guest: [user]                                  # direct-only customer stakeholder kill switch
    define machine: [service_account]                     # direct-only tenant service-account kill switch
    define internal_reader: [internal_service]            # explicit narrow grant for autonomous services
    define installed_app: [app]                           # third-party (custom/partner) apps installed here
    define suspended: [user:*, service_account:*, internal_service:*, app:*]  # 4-tuple atomic suspension

    define owner_role: [user]
    define admin_role: [user]
    define owner: owner_role and member                   # cannot outlive direct member removal
    define admin: (admin_role or owner) and member        # cannot outlive direct member removal
    define auditor: [user, group#member]
    define engagement_creator: [user, group#member, service_account] or admin

    define active_member: member but not suspended
    define active_participant: (member or guest) but not suspended
    define active_machine: machine but not suspended
    define active_non_guest: (member or machine) but not suspended
    define active_app: installed_app but not suspended

    define can_manage_members: admin and active_member
    define can_grant_admin: owner and active_member       # last-owner removal blocked in Postgres
    define can_view_audit: (auditor or admin) and active_member
    define can_create_engagement: engagement_creator and active_non_guest

type engagement
  relations
    define tenant: [tenant]
    define lead: [user]
    define tester: [user, group#member] or lead
    define stakeholder: [user]
    define evidence_uploader: [service_account]           # upload only, no read-back
    define report_reader: [service_account]

    define admin_from_tenant: admin from tenant
    define internal_reader_from_tenant: internal_reader from tenant
    define active_member_from_tenant: active_member from tenant
    define active_participant_from_tenant: active_participant from tenant
    define active_machine_from_tenant: active_machine from tenant
    define suspended_from_tenant: suspended from tenant

    define staff_viewer: tester or admin_from_tenant
    define can_view_staff: staff_viewer and active_member_from_tenant
    define can_view_stakeholder: stakeholder and active_participant_from_tenant
    define can_view_internal: internal_reader_from_tenant but not suspended_from_tenant
    define can_view: can_view_staff or can_view_stakeholder or can_view_internal

    define engagement_manager: lead or admin_from_tenant
    define can_manage: engagement_manager and active_member_from_tenant

    define can_upload_staff: tester and active_member_from_tenant
    define can_upload_machine: evidence_uploader and active_machine_from_tenant
    define can_upload_evidence: can_upload_staff or can_upload_machine

    define can_read_evidence: tester and active_member_from_tenant

    define can_read_report_staff: tester and active_member_from_tenant
    define can_read_report_stakeholder: stakeholder and active_participant_from_tenant
    define can_read_report_machine: report_reader and active_machine_from_tenant
    define can_read_report: can_read_report_staff or can_read_report_stakeholder or can_read_report_machine

    define can_publish_report: lead and active_member_from_tenant
    define can_delete_evidence: lead and active_member_from_tenant
    define can_manage_clearance: lead and active_member_from_tenant

type evidence                                             # restricted items only
  relations
    define engagement: [engagement]
    define cleared: [user]                                # explicit named-user grant only (no auto-lead)
    define parent_can_read: can_read_evidence from engagement
    define can_read: cleared and parent_can_read
    define can_manage_clearance: can_manage_clearance from engagement
    define can_delete: can_delete_evidence from engagement
```

- **Single-tuple kill switches:** Removing a staff member deletes `tenant:<tid>#member@user:<uid>` in one O(1) call, immediately severing `owner`, `admin`, `auditor`, `engagement_creator`, group-inherited roles, `can_manage`, and evidence access even before background cleanup sweeps residual tuples. **Re-invitation invariant:** re-adding a removed user requires the prior tenant-A role/group/engagement tuple sweep to have completed so stale assignments never revive automatically.
- **Guests excluded from raw evidence:** Even if a customer `guest` is mistakenly assigned `tester`, `can_read_evidence` and `can_upload_evidence` require `active_member_from_tenant` (staff only), so guests only ever reach `can_view` and released `can_read_report`.
- **Restricted evidence:** Normal evidence checks `engagement:<id>#can_read_evidence` via the DB row's `engagement_id`. Items marked `restricted = true` in authoritative evidence metadata **always** check `evidence:<id>#can_read` (never falling back to `engagement`). `cleared` is explicit `[user]` only; engagement leads hold `can_manage_clearance` and must grant themselves explicit, step-up-gated, audited clearance.
- **Tenant-scoped groups & service accounts:** Services enforce `group.tenant_id == engagement.tenant_id` and `service_account.tenant_id == engagement.tenant_id` in Postgres before writing tuples; OpenFGA also enforces `active_machine_from_tenant` so cross-tenant service accounts cannot upload.
- **Atomic tenant suspension:** Writing the 3 wildcard tuples (`user:*`, `service_account:*`, `internal_service:*`) to `tenant:<tid>#suspended` halts every principal type in one atomic write without destroying membership history.

### Step-up authentication (RFC 9470)

High-risk operations (bulk evidence export, report publishing, engagement deletion, API-token or service-account creation, CI trust-rule edits, admin grants, evidence self-assignment, restricted-evidence clearance) declare a required `acr` and `max_age`.

- Configure realm-wide `acr.loa.map` (e.g. `{"urn:penvire:acr:pwd": 1, "urn:penvire:acr:mfa": 2}`) and `Conditional - Level of Authentication` browser subflows in Keycloak, plus the `AUTH_TIME` User Session Note mapper on access tokens.
- Services **always** enforce both `acr >= required` AND `now - auth_time <= max_age` (Keycloak LoA expiry can silently drop or preserve stale `auth_time` on refresh). When the human JWT falls short, return:
  ```http
  HTTP/1.1 401 Unauthorized
  WWW-Authenticate: Bearer error="insufficient_user_authentication",
    acr_values="urn:penvire:acr:mfa", max_age=300
  ```
- BFF/CLI initiates a fresh authorization code flow with `acr_values`, `max_age`, and essential OIDC `claims` (`{"id_token":{"acr":{"essential":true,...}}}`). Machine/API tokens have no `acr`/`auth_time` and fail closed.
- **Brokered IdP step-up:** External SAML/OIDC brokers frequently drop upstream MFA context or ignore `max_age`. Enable OIDC **Pass Max Age** on brokers; for deterministic step-up guarantees across heterogeneous customer IdPs, require Penvire-enrolled WebAuthn/TOTP via a Keycloak `Post Login Flow` (or treat upstream IdP MFA as a separate policy mode validated in Milestone 0).

### Revocation contract (no Redis/Valkey needed)

- **User removal / tenant suspension:** Commit `revoking` + outbox in Postgres -> delete `tenant#member`/`tenant#guest` (or write 3 `tenant#suspended` tuples) synchronously in OpenFGA -> mark `revoked` -> return `200`. New requests fail **immediately** even with an unexpired `5 min` Keycloak JWT. Global account disablement also deletes all of the user's `credential#holder` tuples and fires Back-Channel Logout.
- **API tokens, SA tokens & CI trust rules:** Credentials are immutable except for revocation. Creating a token or trust-rule generation (`tr_id_vRev`) writes `(subject, holder, credential:<id>)` in OpenFGA; revoking a token or editing/disabling a trust rule deletes that generation's tuple synchronously before returning `200`. Every Machine JWT request checks `credential:<cred.id>#holder` inside the **same** `HIGHER_CONSISTENCY` OpenFGA `BatchCheck` — instant fail-closed revocation with **zero** hot-path RPCs to `credentials`. Never reuse a retired credential/generation ID; an hourly sweeper removes expired credential tuples.
- **Streaming downloads and async jobs:** Active downloads cannot recall bytes already sent; re-check OpenFGA (and `credential#holder`) every **≤30 s or 32 MiB** inside the streaming loop and on every Range request, immediately aborting the S3 stream on denial and auditing `interrupted_revoked`. Kafka export workers store actor/credential/policy/resource IDs (never tokens), re-check OpenFGA **as the original user** per file/batch before reading S3 and again before publishing delivery, delete partial S3 artifacts on denial, and **never** emit pre-signed S3 download URLs.

## Tool access: GitHub Actions

Each CI purpose gets its own tenant-owned service account (e.g. "upload to E17", "pull reports"). The job exchanges its GitHub OIDC JWT at `POST /token/exchange` on `credentials`.

### Trust registration (created by tenant admin, step-up protected)

```yaml
registration: tr_01JF…                    # versioned in FGA as credential:tr_01JF…_v1
service_account: sa_01JF…                 # tenant acme
issuer: https://token.actions.githubusercontent.com
audience: https://penvire.example/auth/trust/tr_01JF…     # unique per registration
match:                                    # all exact, all required
  repository_owner_id: "1234567"          # immutable; breaks on transfer (intended)
  repository_id: "89101112"               # immutable; breaks on delete-and-recreate
  event_name: [push, workflow_dispatch]   # allowlist; never pull_request(_target) or workflow_run
  ref: refs/heads/main
  ref_protected: "true"                   # string "true" in GitHub OIDC
  environment: penvire-upload             # protected environment
  workflow_ref: acme/app/.github/workflows/scan.yml@refs/heads/main
  job_workflow_ref: acme/penvire-uploader/.github/workflows/upload.yml@4f2c…   # matches pinned SHA
  job_workflow_sha: "4f2c…"               # approved reusable uploader, pinned by full SHA
  runner_environment: github-hosted       # required by default; self-hosted needs explicit opt-in
scope_ceiling: [evidence:upload]
resource_ceiling: engagement:E17          # pinned in minted JWT `res` claim AND enforced w/ FGA
fga: engagement:E17#evidence_uploader
max_token_ttl: 5m
```

Rules pinning only repository IDs are rejected: an execution context (protected environment, or `event_name` + `ref` + `ref_protected`) and `runner_environment: github-hosted` are mandatory by default (self-hosted runners require explicit admin opt-in). Never match the customizable `sub` string or mutable names. No wildcards on owner or repository. Editing or disabling a trust rule increments its generation (`v2`) and synchronously deletes the prior `credential:<tr_id>_v1#holder` tuple.

### Server steps on `POST /token/exchange`

1. Verify signature against the issuer's cached JWKS (single-flight rate-limited refetch on unknown `kid`; fail closed; custom issuers must be platform-admin allowlisted HTTPS endpoints with connect-time DNS-rebinding SSRF blocking against loopback/RFC1918/link-local/metadata/ULA and `followRedirects=NEVER`).
2. Check exact `iss`, exact `aud` (`https://<host>/auth/trust/<reg_id>`), `exp`/`nbf`/`iat` within small skew, reject assertions with missing `jti` or lifetime `exp - iat > 15 min` (10 min for GitHub).
3. Validate every rule condition, tenant status, and active service-account / trust-rule state. Reject missing claims, scopes above ceiling, or disabled accounts/rules.
4. Atomically record single-use replay protection: `INSERT INTO oidc_jti_replay(iss, jti, expires_at) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING RETURNING 1` (0 rows -> reject replay). Table stays unpartitioned (expiry-range partitioning cannot preserve `UNIQUE (iss, jti)` without including the partition key) with an index on `expires_at` and batched deletes after `exp + skew`.
5. Commit provenance + audit, then mint a Machine JWT (`sub=<sa_id>`, `ptyp=service_account`, `tid`, `res=engagement:E17`, narrowed `scope`, `cred={typ: federated, id: tr_…_v<rev>}`, fresh `prov`, TTL = `min(5 min, remaining assertion life)`). No refresh token.
6. Evidence stores `prov` + independently computed SHA-256 artifact digest for chain of custody. Never execute uploaded artifacts.

### Reference two-job workflow

The scan job never gets an OIDC token. Only the SHA-pinned uploader job does, and it requests the token right before upload so long scans do not expire it.

```yaml
# acme/app/.github/workflows/scan.yml
name: scan
on:
  push: { branches: [main] }
permissions: { contents: read }
jobs:
  scan:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@<full-sha>
      - run: ./scan.sh --out results.sarif
      - uses: actions/upload-artifact@<full-sha>
        with: { name: scan-results, path: results.sarif }
  upload:
    needs: scan
    permissions: { contents: read, id-token: write }
    uses: acme/penvire-uploader/.github/workflows/upload.yml@4f2c…
    with: { engagement: E17, registration: tr_01JF…, artifact: scan-results }
```

```yaml
# acme/penvire-uploader/.github/workflows/upload.yml  (reviewed, pinned by SHA)
on:
  workflow_call:
    inputs:
      engagement: { type: string, required: true }
      registration: { type: string, required: true }
      artifact: { type: string, required: true }
jobs:
  upload:
    runs-on: ubuntu-latest
    environment: penvire-upload
    steps:
      - uses: actions/download-artifact@<full-sha>
        with: { name: "${{ inputs.artifact }}" }
      - name: Exchange OIDC token and upload
        env:
          REG: ${{ inputs.registration }}
          ENG: ${{ inputs.engagement }}
        run: |
          GH_JWT=$(curl -sSf -H "Authorization: bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" \
            "$ACTIONS_ID_TOKEN_REQUEST_URL&audience=https://penvire.example/auth/trust/$REG" | jq -r .value)
          PV=$(curl -sSf https://penvire.example/auth/token/exchange \
            -d grant_type=urn:ietf:params:oauth:grant-type:token-exchange \
            -d subject_token_type=urn:ietf:params:oauth:token-type:jwt \
            --data-urlencode "subject_token=$GH_JWT" \
            -d scope=evidence:upload | jq -r .access_token)
          echo "::add-mask::$PV"
          curl -sSf -H "Authorization: Bearer $PV" \
            -H "Idempotency-Key: $GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT" \
            -F file=@results.sarif "https://penvire.example/v1/engagements/$ENG/evidence"
```

Note: `X-Tenant-Id` is optional here because the exchanged Machine JWT already pins `tid`.

### CI failure modes

| Case | Handling |
| --- | --- |
| Fork `pull_request` | Never assume GitHub blocks assertions; event allowlist + `ref_protected` + environment reject it server-side |
| `pull_request_target`, `workflow_run` | Excluded by event allowlist |
| Contributor edits workflow on a branch | Blocked by `ref` + `ref_protected` + protected environment + `workflow_ref` |
| Untrusted repo calls public reusable uploader | Owner + repo IDs are mandatory; `job_workflow_ref` alone never matches |
| Repo renamed / transferred / recreated | Path or immutable ID changes -> trust breaks until re-approved |
| SA has grants on E17 and E18; E17 workflow targets E18 | Blocked by pinned `res=engagement:E17` claim in Machine JWT |
| Stolen assertion replayed | `(iss, jti)` unique constraint in Postgres; result `≤5 min` and upload-only |
| Shared self-hosted runner leaks token | `runner_environment: github-hosted` required by default; self-hosted requires explicit opt-in |
| Tools without OIDC (Jenkins, Burp, Nuclei, cron) | Fallback to immutable service-account token `pnv_sa_…` (`≤90 d`, optional IP allow-list, scope ceiling); never use a human's API token for team pipelines |

## API tokens on the wire

- **Format:** `pnv_api_<id>_<256-bit base62>_<crc32>` (users) and `pnv_sa_<id>_…` (service accounts). Prefix enables secret scanning (Gitleaks/TruffleHog); checksum rejects malformed tokens offline. Store `<id>` + SHA-256 hash; show secret once; credentials are **immutable** (rotate/recreate to change scope, tenant, ceiling, or IP allow-list); record `last_used_at` and `last_used_ip` at exchange time.
- **Primary path:** CLI and SDKs exchange the token at `POST /token/exchange` for a `≤ min(5 min, token exp)` Machine JWT.
- **Compatibility path (fixed-header tools like `curl`, Burp, Nuclei):** Dedicated Traefik router matches a single `(?i)^bearer\s+pnv_` `Authorization` header and calls a **private** `ForwardAuth` endpoint on `credentials`:
  - Forwards only `Authorization`, `X-Tenant-Id`, and sanitized client IP (from Traefik's trusted-IP chain; no cookies or request body).
  - `ForwardAuth` rejects duplicate headers (`400`), checks `X-Tenant-Id == token.tid` (if present), enforces `tenantPolicy.allow_edge_swap` and IP allow-list (honestly documenting the `≤5 min` JWT replay window), and overwrites only `Authorization` with `Bearer <Machine JWT>`.
  - Human Keycloak JWTs bypass `ForwardAuth`. Downstream `libs/security` immediately rejects any raw `Bearer pnv_*` with `401` without logging it.
  - Traefik redacts `Authorization` in access logs.

## Service-to-service, Kafka, and S3

- **Prefer async events and direct OpenFGA checks:** Services query OpenFGA directly instead of calling each other for authorization. Cross-service workflows flow over **Kafka** via the transactional outbox.
- **Kafka carries facts, never tokens:** Event envelopes carry `tenant_id`, internal `actor_id`, `actor_type` (`ptyp`), `cred_type`, `cred_id`, `prov`, `idp_alias`, `event_id`, `correlation_id`, and `traceparent` (distinguishing delegated actor vs executing workload). Integrity comes from Kafka per-topic producer ACLs (one producer per topic).
- **Synchronous S2S calls (when truly needed):**
  - Autonomous work uses a grant-exclusive Keycloak `client_credentials` client (`private_key_jwt`, `aud=penvire-internal`, `ptyp=service`) against non-public `/internal/...` (or `@WorkloadAllowed`) endpoints over authenticated, encrypted internal transport, authorized via explicit narrow OpenFGA grants (`internal_service:<azp>`, never evidence custody, never superuser).
  - Avoid user-triggered S2S calls by using Kafka + direct OpenFGA checks. If a rare user-triggered S2S call is ever required, forward the short-lived incoming Bearer JWT and `X-Tenant-Id` to a standard `penvire-api`-audience endpoint on the private internal network (never to a `/internal/...` endpoint, which only accepts `aud=penvire-internal`).
- **Deferred privileged work (report generation, bulk exports):** Persist actor, credential, policy context, and resource IDs (never bearer tokens). Authorize at request time, then re-check OpenFGA **as the original user** (and `policy_revision` + `credential#holder`) per file/batch before reading evidence from S3 and again before publishing delivery. Keep output private until publication commits; revocation cancels the job, cleans partial S3 objects, and writes an audit event.
- **Bring-your-own S3 bucket:** Configure any S3-compatible endpoint, bucket, region, and credentials (AWS S3, MinIO, Garage, Ceph RGW, R2, etc.) behind `BlobStorePort`. Enable S3 server-side encryption (SSE-S3 or provider equivalent; SSE-KMS optional). No public final URLs.
  - **Downloads:** Always stream through `evidence` after verifying Gates 1–4. Re-check OpenFGA every `≤30 s` or `32 MiB` mid-stream and on every Range request (capping concurrent ranges); abort immediately on denial. Set `Content-Disposition: attachment`, `X-Content-Type-Options: nosniff`, `Content-Security-Policy: default-src 'none'; sandbox`, and `Cache-Control: no-store`.
  - **Uploads (Day-1 portable default):** Stream all uploads through `evidence`. `evidence` enforces tenant quotas and max size, computes SHA-256 while streaming (never trusting S3 `ETag` as a portable digest), uses server-side multipart into private `staging/<tenant_id>/<upload_id>`, promotes to immutable `tenant/<tid>/evidence/<id>` (copy + DB state publish + staging delete), and runs a background sweeper (`ListMultipartUploads` + staging prefix) aborting/deleting objects older than `24 h` (never relying solely on BYO bucket lifecycle rules). Hardened direct pre-signed PUTs stay deferred behind `BlobStorePort`.

## Lifecycle

- **Keycloak + Keycloakify upgrades:** Pin Keycloak image, Keycloakify version, and theme JAR together as one tested release. Test in-flight login pages across rollouts; a theme rollback must never roll back tenant policy or identity data.
- **Human sessions and logout:** Owned by Keycloak (plus BFF Postgres session for web). BFF executes standard OIDC RP-initiated logout AND implements an internal **OIDC Back-Channel Logout** receiver (validating signature, `iss`, RP `aud`, logout event, timestamp, and replay `jti`; terminating matching sessions by `iss` + `sid`/`sub`). Web logout does not revoke personal API tokens.
- **Machine signing key rotation (ES256, zero Vault/OpenBao):** Store ES256 signing keys in `credentials` PostgreSQL behind `TokenSignerPort`, encrypted at rest with AES-256-GCM using a Key Encryption Key (KEK mounted as a `0400` secret file, never committed, with `kek_id` for KEK rotation). Automatic lifecycle: pre-publish next public key in JWKS for longer than the JWKS cache TTL -> activate for signing (30-day cadence) -> keep in verification grace window past `max_ttl + skew` -> retire. On key compromise: mark the key `REVOKED` in Postgres (never reuse `kid`, keep in issuer denylist until expiry) and publish `credentials.jwks.rotated` on Kafka to accelerate verifier cache flush (enforceable fallback bound = hard verifier JWKS cache TTL `≤5 min`, with no stale-key acceptance on refresh failure).
- **IdP migration:** Add verified `(new_iss, new_sub) -> existing user_id` mappings in `external_identities`; OpenFGA tuples, service DB foreign keys, and immutable audit logs require zero rewriting.
- **User deprovisioning:**
  - *Tenant removal:* Delete `tenant:<tid>#member` (or `#guest`) synchronously -> revoke tenant-A personal API tokens (`credential#holder`) and cancel queued tenant-A jobs -> sweep residual tenant-A role/group/engagement/clearance tuples before allowing re-invitation. Keycloak account and other tenant memberships stay intact. Service accounts belong to the tenant and survive their creator (flag for review when creator leaves).
  - *Global offboarding:* Disable Keycloak user -> Back-Channel Logout -> remove `tenant#member` across tenants -> delete all user `credential#holder` tuples. Note: upstream corporate IdP disablement alone cannot promise immediate Penvire offboarding without an inbound SCIM/webhook signal.
- **Tenant offboarding:** Write 3-tuple `tenant#suspended` kill switch -> revoke tenant API tokens, service accounts, and trust rules -> sweep tuples -> export under legal hold -> delete tenant S3 prefix and DB rows after retention (audit records follow their own retention).

## Audit and observability

- **Record:** logins/step-up (Keycloak events forwarded or logged at BFF), API-token and service-account creation/revocation/first-use-per-day, CI federation exchange successes and denials (with rule generation and reason), every evidence read/download/upload/delete/export (start, completion, and `interrupted_revoked` separately), every denial on evidence, every OpenFGA tuple mutation and reconciler repair, and requested vs effective authorization changes.
- **Transaction rules:** Successful mutations commit with their audit outbox row in the same Postgres transaction. Denials write outside rolled-back business transactions.
- **Actor fields on every audit event:** internal `actor_id`, `actor_type` (`ptyp`), `tenant_id`, `cred_type`, `cred_id`, `prov`, `idp_alias`, `jti`, `trace_id`, plus separate `executor_id` when a workload executes deferred user work.
- **Redaction:** Never log `Authorization`, `Cookie`, `refresh_token`, `subject_token`, `pnv_*` raw values, evidence contents, or pre-signed S3 URLs.

## Day-1 contracts to freeze vs safe to defer

| Freeze Day 1 (changing later forces a rewrite) | Safe to defer cleanly (incremental behind frozen ports/schemas) |
| --- | --- |
| Immutable internal `user_id` (UUIDv7) + unique append-only `external_identities(iss, sub)` everywhere in OpenFGA, FKs, Kafka, and audit | Customer self-service SSO UI & automated Keycloak Organization/IdP provisioning via `IdpAdminPort` |
| Closed `ptyp` (`user`, `service_account`, `service`), isolated N-issuer `TrustedIssuer` registry, `typ: at+jwt`, separate `penvire-api` & `penvire-internal` audiences, uniform `@RequiresScope` | Inbound SCIM 2.0 endpoints (writes into `tenant` membership, `external_identities`, and tenant-scoped OpenFGA groups) |
| Hardened OpenFGA schema (direct-only `tenant#member`/`#guest`/`#machine`, `suspended` 3-tuple wildcard, tenant-scoped `group`, `internal_service`, subject-bound `credential#holder`, `policy_revision#active`, `member` vs `guest` split, explicit `evidence.cleared`) | Partner / custom OAuth apps (reuses `cred.typ = oauth_app`, pinned `tid`, `@RequiresScope`, and `credential#holder`) |
| Fail-closed dual-write state machine (`active`/`revoking`/`revoked`, desired-state relay/reconciler, irreversible credential/generation IDs) | DPoP (RFC 9449) sender-constrained tokens (reserve nullable `cnf_jkt` slot on `Caller`; reject unknown sender-bound tokens until implemented) |
| Single canonical `X-Tenant-Id` semantics, `TenantAuthPolicy` schema + `policy_revision#active`, and `evidence` storage key layout (`tenant/<tid>/evidence/<id>` + `restricted` flag + SHA-256 + `prov`) | Hardened direct pre-signed PUT/multipart uploads (behind `BlobStorePort`), Cloud KMS / OpenBao / PKCS#11 HSM signing (behind `TokenSignerPort`), PostgreSQL RLS, per-tenant custom domains, Redis/Valkey |
| Hexagonal ports (`IssuerRegistry`, `PrincipalResolver`, `TenantPolicySource`, `Authorizer`, `TokenSignerPort`, `IdpAdminPort`, `BlobStorePort`) and immutable audit actor envelope | — |

## What was intentionally cut (and why)

| Cut from an enterprise auth stack | Replaced with | Why |
| --- | --- | --- |
| Custom user OAuth/OIDC server in PROD + IdP behind it | Stock **Keycloak 26.x + Keycloakify** directly | Eliminates maintaining OAuth protocol correctness, refresh races, consent, and dual auth servers while keeping full UI branding |
| Tenant claim baked into user JWTs | **`X-Tenant-Id` header** + DB `tenant_id` filter + `TenantAuthPolicy` + live OpenFGA `BatchCheck` | Zero IdP plugins; instant tenant removal and policy tightening |
| Edge per-service token translation (`aud=api` -> `urn:penvire:svc:<X>`) + RFC 8693 `act` S2S hops | Direct local per-issuer JWKS verification + `penvire-internal` audience + Kafka events | Cuts central signing bottleneck, token-translation cache, and S2S exchange machinery |
| OpenBao / PKCS#11 HSM + per-tenant DEKs | KEK-encrypted ES256 keys in Postgres behind `TokenSignerPort` + S3 SSE | Removes Vault HA/unseal operations and manual file-mount key rotation for self-hosters |
| SPIRE + Istio/Cilium + Envoy + Coraza WAF | **Traefik** + private Docker/K8s network + Keycloak `client_credentials` (`private_key_jwt`) | Dramatically simpler self-hosting |
| Redis/Valkey revocation cache | **OpenFGA** (`HIGHER_CONSISTENCY` `BatchCheck` on Postgres) | Zero cache-invalidation drift and one fewer stateful system |
| Mandatory Ceph/Garage + CloudNativePG + Strimzi | Bring-your-own **S3**, standard **Postgres**, **Kafka** | Runs anywhere from `docker compose up` to existing customer clusters |

## Roadmap (greenfield)

| # | Build | Proof before moving on |
| --- | --- | --- |
| 0 | **Keycloak 26.x live proof & `libs/security` contract:** pin stock Keycloak `≥26.2` (stock UI first; defer optional Keycloakify theme JAR until branding), verify `typ: at+jwt`, `auth_time`, `idp_alias`, `acr`/LoA step-up, `private_key_jwt` `penvire-internal`, disabled `manage-account-links`, `First Broker Login` anti-ATO, Back-Channel Logout, and `libs/security` (`TrustedIssuer`, read-only `PrincipalResolver`, `X-Tenant-Id`, `@RequiresScope`, `@InteractiveOnly`, `@WorkloadAllowed`) | Live access tokens inspected at a real endpoint confirm: ID tokens rejected, `client_credentials` rejected on `/v1`, unknown `(iss, sub)` rejected `403` on domain routes, duplicate headers `400`, missing `X-Tenant-Id`/scope rejected, self-linking blocked, and `prompt=login`/refresh/broker-switch behavior verified |
| 1 | **Tenant service + OpenFGA model + policy revision:** `external_identities`, fail-closed dual-write (`active`/`revoking`/`revoked`), `TenantAuthPolicy` (`tenant.policy` + `policy_revision#active`), 3-tuple suspension, reconciler, FGA model tests | Removing a user from Tenant A kills admin/lead/group/evidence access immediately while Tenant B works; crash between FGA delete and DB commit never resurrects access; stale Kafka replica reloads tightened policy before allowing |
| 2 | **Vertical slice (`Engagement` + `Evidence` + S3 + `Audit`):** stream-through upload (SHA-256, `staging/`, sweeper), SQL-paginated `BatchCheck` lists (+ admin metadata fast path), chunked streaming download, restricted evidence clearance, outbox audit | Cross-tenant read returns `404`; admin and misassigned guest cannot read evidence; lead cannot read restricted evidence without audited step-up clearance; admin engagement list >1000 items is complete; revoked user's in-flight stream aborts within `≤30 s` |
| 3 | **`Credentials` service — GitHub OIDC:** service accounts, versioned trust registrations (`tr_id_vRev`), `POST /token/exchange`, pinned `res` ceiling, unpartitioned `(iss, jti)` replay table, KEK-encrypted ES256 keys in Postgres + JWKS + `credentials.jwks.rotated` | Approved E17 upload succeeds; E18 target, wrong event/branch/audience/SHA/repo ID/runner, missing `jti`, read-back, replay, and edited/disabled rule all fail immediately |
| 4 | **`Credentials` service — API tokens + private Traefik `ForwardAuth`:** immutable `pnv_api_`, `pnv_sa_`, `credential#holder`, private `ForwardAuth` for single `Bearer pnv_*`, raw `pnv_*` rejection in `libs/security` | Deleting a single `pnv_api_` token kills its active JWT immediately without affecting the user's human session; human JWTs bypass `ForwardAuth`; duplicate `Authorization` headers return `400` |
| 5 | **BFF + step-up + deferred export (`Reports`):** Postgres-backed sessions, CSRF, Back-Channel + RP-initiated logout, explicit tab/request tenant, safe download headers/tickets, RFC 9470 step-up, Kafka export worker re-checking OpenFGA as original user | Logout/Back-Channel Logout kills session; two browser tabs on Tenants A & B never cross-target; B-password session denied on strict-SSO Tenant A; revoked user's queued export cancels, cleans partial S3 files, and audits denial |

## Acceptance tests that matter most

1. **CI confinement & instant rule kill:** An approved CI job uploads evidence into E17 via GitHub OIDC. It cannot read E17 back, cannot reach E18 (even if the SA also holds an E18 grant), and loses upload access immediately when its rule is edited or disabled.
2. **Bounded revocation across all paths:** A removed user (including former admin/lead or group member), a revoked `pnv_api_` token, a queued Kafka export, and a newly resumed Range request fail immediately; an already-streaming download aborts within `≤30 s` / `32 MiB`; a crash between OpenFGA delete and DB commit never resurrects access.
3. **Tenant isolation & policy enforcement:** One user in Tenant A (requires MFA + corporate SSO) and Tenant B (password allowed): a Tenant B password token cannot access Tenant A (even with a linked corporate account); a malicious Tenant C IdP asserting a Tenant B user's email cannot auto-link or enter Tenant B; sending `X-Tenant-Id: B` returns `404` on Tenant A IDs; removing the user from Tenant A leaves Tenant B intact.
4. **Custody separation & scale:** A tenant admin and a customer `guest` (even if erroneously assigned `tester`) cannot read raw evidence; an engagement lead cannot read a `restricted` evidence item until explicitly cleared; a tenant admin listing >1000 engagements sees the complete list.
5. **Self-host drill:** Bring up Postgres, Kafka, OpenFGA, Traefik, stock Keycloak + Keycloakify theme JAR, an S3 bucket, and Penvire microservices with outbound internet blocked — log in locally, upload evidence, download, and revoke access. (Live GitHub OIDC and external corporate SSO are verified separately with their issuers reachable.)
