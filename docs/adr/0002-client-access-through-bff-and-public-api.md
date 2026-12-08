---
status: accepted
date: 2026-12-08
---

# Client access through the BFF and the public API

Clients reach backend services through two entry points: a Backend for Frontend (BFF) for browser sessions and Traefik's public API gateway for everything else. Domain services and Keycloak's `/admin/*` or `/realms/master` routes are never exposed publicly. Services trust nothing at the edge and validate every token locally.

## Decision

- **Web browsers use the BFF:** `bff` is a confidential OIDC client (Authorization Code + PKCE) of the Human IdP ([ADR 0011](0011-identity-as-a-standard-openid-provider-matching-keycloak.md)). It stores sessions and one active token set per browser session in PostgreSQL, issues a `__Host-` cookie (`Secure`, `HttpOnly`, `SameSite=Lax`), enforces CSRF checks (`Origin` + custom header), handles OIDC RP-initiated and Back-Channel Logout, and binds tenant selection explicitly per request/tab. Bare cookie-authenticated `<a href>` download links are disallowed for sensitive evidence.
- **Non-browser clients use the public API via Traefik:** CLI, desktop, mobile, custom apps, partner apps, CI pipelines, and scripts call `https://api.<domain>` through Traefik.
- **Traefik normalizes transport without making authorization decisions:**
  - Terminates TLS, applies rate limits, strips spoofed inbound identity headers (`X-User-*`, `X-Penvire-*`, `X-Caller-*`, untrusted `X-Forwarded-*`), and rejects duplicate `Authorization` or `X-Tenant-Id` headers (`400`).
  - Passes human IdP JWTs (`aud=penvire-api`) straight through untouched — no per-request Edge token translation.
  - Routes a single `(?i)^bearer\s+pnv_` header through a private `ForwardAuth` endpoint on `credentials` ([ADR 0009](0009-thin-credentials-service-for-ci-oidc-and-api-tokens.md)) as a compatibility path for fixed-header tools (`curl`, scanners), forwarding only `Authorization`, `X-Tenant-Id`, and sanitized client IP.
  - Blocks Keycloak `/admin/*` and `/realms/master` publicly.
- **Autonomous service-to-service calls use `penvire-internal`:** Cross-service workflows prefer Kafka events ([ADR 0004](0004-events-written-with-the-latest-revision-of-their-package.md)) and direct OpenFGA checks ([ADR 0010](0010-fine-grained-authorization-with-openfga.md)). When synchronous internal calls are needed, services authenticate with grant-exclusive `client_credentials` (`private_key_jwt`, `aud=penvire-internal`, `ptyp=service`) against non-public `/internal/...` routes.

## Considered options

- **Per-request Edge token translation (`aud=api` -> `urn:penvire:svc:<X>`) + per-hop RFC 8693 `act` exchanges:** Rejected for the self-hosted stack; adds a central signing bottleneck, token-translation cache, and Envoy/SPIRE operational weight for marginal defense-in-depth on a private network.
- **Routing CLI, mobile, and third-party apps through the BFF:** Rejected because a token-based public API is needed for integrations and scripts anyway, and routing non-browser clients through a cookie BFF turns it into a second gateway.
- **Services trusting gateway headers (`X-User-Id`):** Rejected; a single routing misconfiguration becomes full impersonation. Every service validates JWTs locally via `libs/security`.
