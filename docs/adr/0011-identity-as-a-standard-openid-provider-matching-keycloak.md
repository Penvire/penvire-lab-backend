---
status: accepted
date: 2026-12-08
---

# Identity as a hand-built OpenID provider in LAB matching stock Keycloak 26.x in PROD

Penvire Lab exists to teach OAuth 2.0 and OpenID Connect semantics by building them by hand, whereas maintaining a custom user OAuth server in production creates permanent protocol-correctness and security-patching liability (refresh races, redirect URI edge cases, MFA/passkey recovery, enterprise SAML/OIDC brokering). LAB therefore builds `services/identity` by hand on its own origin (`auth.penvire.localhost`), emitting the exact OIDC token and protocol contract that stock **Keycloak 26.x** emits in PROD so every other service stays 100% identical across LAB and PROD.

## Decision

- **Separate origin:** The Human IdP serves standard OpenID Connect endpoints (`/.well-known/openid-configuration`, `/jwks`, `/authorize`, `/token`, `/logout`) on its own host (`https://auth.penvire.<domain>`), isolated from API cookies and API origins.
- **Identical PROD token contract (RS256 + `typ: at+jwt`):** Both LAB `services/identity` and PROD stock Keycloak 26.x (`≥26.2`, zero custom Java auth SPIs, optional static Keycloakify Login/Account v3 theme JAR) emit access tokens with:
  - Header: `alg: RS256`, `typ: at+jwt` (RFC 9068; rejects ID tokens `JWT` and logout tokens `logout+jwt`).
  - Audiences: `penvire-api` for interactive clients (`ptyp=user`, requires `sid` + `auth_time`) and `penvire-internal` for grant-exclusive `client_credentials` workloads (`ptyp=service`, `private_key_jwt`, Standard Flow OFF; cryptographically rejected on external `/v1/...` routes).
  - Required claims: `iss`, `sub` (mapped via `external_identities`, [ADR 0007](0007-immutable-internal-user-id-and-external-identities.md)), `aud`, `azp`, `ptyp`, `scope`, `jti`, `exp`, `iat`, `acr`, `auth_time` (`AUTH_TIME` User Session Note in Keycloak), and optional `idp_alias` (`identity_provider` User Session Note). **No `tid` claim** in human tokens ([ADR 0003](0003-multi-tenancy-via-header-and-tenant-auth-policy.md)).
  - `nbf` is validated if present but not required (stock Keycloak omits `nbf` by default).
- **Isolated N-issuer verification in `libs/security`:** Services configure an isolated `TrustedIssuer` registry (never merging JWKS caches across issuers): Human IdP (`RS256`, `ptyp ∈ {user, service}`) and `credentials` (`ES256`, `ptyp ∈ {user, service_account}`, [ADR 0009](0009-thin-credentials-service-for-ci-oidc-and-api-tokens.md)). Reject `none`, `HS*`, `jwk`, `jku`, `x5u`, `x5c`, `crit`, and enforce `header.alg == jwk.alg`.
- **LAB learning scope:** `services/identity` implements password login, PKCE S256, opaque rotating refresh tokens with reuse detection, RFC 7009 revocation, `client_credentials` + `private_key_jwt`, step-up `acr`/`max_age`, and RP-initiated + Back-Channel Logout by hand. Before moving to PROD, a seam test points `HUMAN_IDP` configuration at stock Keycloak 26.x (verifying `manage-account-links` disabled, `First Broker Login` AutoLink / `Trust Email` OFF, blocked `/admin/*` & `/realms/master`, and live token claims).

## Considered options

- **Running a custom OAuth server in front of Keycloak in PROD:** Rejected; introduces two authorization servers, two-hop login/logout chaining, and lifelong OAuth protocol maintenance.
- **Supporting both Keycloak and Authentik interchangeably in PROD:** Rejected; doubles brokered step-up, session-note, and Back-Channel Logout edge cases for zero self-hoster benefit.
- **Skipping hand-built `services/identity` in LAB:** Rejected; defeats the learning purpose of Penvire Lab, and contract parity guarantees zero rewrite cost when PROD uses stock Keycloak.

## Consequences

- `libs/jwt` must support both `RS256` (Human IdP) and `ES256` (`credentials`), accept `azp` for client identification, and treat `nbf` as optional when absent.
- PROD never deploys `services/identity`; it deploys stock Keycloak 26.x managed declaratively (Terraform or `keycloak-config-cli`).
