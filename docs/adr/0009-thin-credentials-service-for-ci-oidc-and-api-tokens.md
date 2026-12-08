---
status: accepted
date: 2026-12-08
---

# Thin Credentials service for GitHub OIDC exchange and immutable API tokens

Stock Keycloak cannot natively enforce Penvire's tenant-scoped GitHub Actions OIDC claim rules (`repository_owner_id`, `repository_id`, `job_workflow_sha`, single-use `jti`, resource ceilings) or immutable prefixed `pnv_api_` / `pnv_sa_` tokens without custom Java SPIs. At the same time, building a full custom user OAuth server for PROD adds massive protocol maintenance risk. Penvire therefore keeps user OAuth in the standard IdP ([ADR 0011](0011-identity-as-a-standard-openid-provider-matching-keycloak.md)) and introduces a thin `credentials` service solely for machine token exchange and static fallback tokens.

## Decision

- **Strictly scoped thin STS (not a user OAuth server):** `credentials` owns immutable API tokens (`pnv_api_`), tenant service accounts, service-account tokens (`pnv_sa_`), and versioned CI trust registrations (`tr_id_vRev`). It exposes `POST /token/exchange`, `GET /.well-known/jwks.json`, a private Traefik `ForwardAuth` swap endpoint, and `@InteractiveOnly` management APIs.
- **GitHub Actions OIDC exchange (preferred for CI):**
  - Trust registrations require immutable `repository_owner_id` and `repository_id`, an explicit execution context (protected environment or allowlisted `event_name` + `ref` + `ref_protected`), `workflow_ref`, SHA-pinned `job_workflow_sha`, and `runner_environment: github-hosted` by default (never matching mutable names or customizable `sub` strings).
  - Each trust registration gets a unique inbound audience (`https://<host>/auth/trust/<reg_id>`).
  - Single-use replay protection uses an unpartitioned PostgreSQL table `oidc_jti_replay(iss, jti, expires_at)` with `UNIQUE (iss, jti)` and atomic `INSERT ... ON CONFLICT DO NOTHING`, cleaned up in batches after `exp + skew`.
  - Minted Machine JWTs live `≤ min(5 min, remaining assertion life)`, carry `typ: at+jwt`, `aud=penvire-api`, `ptyp=service_account`, pinned `tid`, mandatory engagement `res` ceiling, narrowed `scope`, `cred={typ: federated, id: tr_id_vRev}`, and a fresh `prov` provenance ID stored alongside uploaded evidence digests.
- **Immutable `pnv_api_` and `pnv_sa_` fallback tokens:** Formatted as `pnv_api_<id>_<256-bit base62>_<crc32>` (or `pnv_sa_`) for secret scanning and offline checksum validation, shown once, stored as SHA-256 hashes, immutable (rotate to change scope/IP allow-list), and expiring (`≤90 d`). CLI/SDKs exchange them at `POST /token/exchange`; fixed-header tools (`curl`, Burp, Nuclei) may use a private Traefik `ForwardAuth` route matching only a single `(?i)^bearer\s+pnv_` header (toggleable per tenant). `libs/security` hard-rejects raw `Bearer pnv_*` with `401` without logging.
- **Zero-Vault ES256 signing & automatic rotation (KEK-encrypted in PostgreSQL):** `credentials` stores its ES256 signing keys in its PostgreSQL database behind `TokenSignerPort`, encrypting private key material with AES-256-GCM using a Key Encryption Key (KEK, mounted as a `0400` secret file, never committed, with a `kek_id` column for KEK rotation). Keys follow an automatic lifecycle (pre-published in JWKS for longer than JWKS cache TTL -> active for signing -> verification grace window -> retired; rotated every 30 days) so all replicas stay synchronized with zero manual file swaps. On key compromise, mark the key `REVOKED` (never reuse `kid`, keep in issuer denylist until expiry) and emit Kafka `credentials.jwks.rotated` to accelerate verifier cache flush (bounded by hard verifier JWKS cache TTL `≤5 min`).
- **Instant per-credential revocation without hot-path RPCs:** Issuing a token or trust-rule generation writes `(subject, holder, credential:<id>)` in OpenFGA; revoking a token or editing a rule increments generation and deletes that tuple synchronously before returning `200`. Domain services check `credential:<cred.id>#holder` inside their existing OpenFGA `BatchCheck` ([ADR 0010](0010-fine-grained-authorization-with-openfga.md)).

## Considered options

- **Custom Keycloak Java SPIs for GitHub OIDC and `pnv_*` tokens:** Rejected; couples Penvire security logic to internal Keycloak APIs that break across major/minor upgrades.
- **OpenBao / Vault Transit or HSM as a mandatory Day-1 dependency:** Rejected for self-hoster operational simplicity; `TokenSignerPort` preserves a clean seam to plug in KMS/OpenBao/PKCS#11 later without rewriting `credentials`.
- **Manually mounted `not_before` key files per replica:** Rejected; forces operators to coordinate file mounts and kubelet skew across replicas on every rotation when KEK-encrypted keys in PostgreSQL rotate automatically with the same in-process memory threat model.
- **Hot-path HTTP introspection calls to `credentials` on every API request:** Rejected; turns `credentials` into a latency and availability bottleneck when OpenFGA `BatchCheck` already runs on every protected call.
