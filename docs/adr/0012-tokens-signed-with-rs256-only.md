---
status: accepted
date: 2026-12-01
---

# Tokens signed with RS256 only

[ADR 0007](0007-signing-keys-encrypted-in-identity-database.md) has Identity sign tokens with ML-DSA-65 and, where a client or API requires it, RS256 ([#14](https://github.com/Penvire/penvire-lab-backend/issues/14)). [ADR 0011](0011-identity-as-a-standard-openid-provider-on-its-own-origin.md) makes Identity a standard OpenID provider that clients could swap for Keycloak. ML-DSA-65 works against that and buys little: even though RFC 9964 standardized ML-DSA in JOSE, most libraries, gateways and providers cannot verify it yet; each signature is 3,309 bytes (about 4.4 KB in base64url on its own), so every access token sent with every request grows to about 5 KB; and a token's signature only has to hold until the token expires, minutes for an access token, while quantum computers threaten recorded ciphertext, not the signatures of expired tokens. So Identity signs every JWT with RS256, the algorithm OpenID Connect requires every provider to support.

## Decision

- **Every JWT (access and ID tokens) is signed with RS256.** Access tokens and ID tokens use RSA keys of 2048 bits with RSASSA-PKCS1-v1_5 and SHA-256; refresh tokens remain opaque (ADR 0009). Keys rotate every 30 days (ADR 0007).
- **ML-DSA-65 is gone.** Identity creates no ML-DSA-65 keys, and the JWKS lists only RSA keys.
- **Clients do not choose an algorithm.** A registered client's ID token and access token algorithms disappear; discovery advertises `RS256` alone in `id_token_signing_alg_values_supported`.
- **Everything else in ADR 0007 and ADR 0009 stays:** keys stored encrypted in Identity's database, rotation by time, revoked keys kept until they expire.

## Considered options

- **Keep ML-DSA-65 as the default, with RS256 on request** (ADR 0007). Rejected for the reasons above, and because two algorithms double the keys, the JWKS and the per-client configuration.
- **ES256.** Signatures of 64 bytes instead of 256 and widely supported. Rejected for now: OpenID Connect requires RS256 support anyway, and one algorithm keeps keys and configuration simple. Adding ES256 later requires per-client opt-in: OpenID Connect defaults `id_token_signed_response_alg` to `RS256` and many verifiers reject other algorithms even when `kid` matches, so existing clients would keep receiving RS256 until they opt in.
- **RSA keys of 3072 bits.** Longer-lived security, but larger signatures; with 30-day keys and tokens that live minutes, 2048 bits is enough.

## Consequences

- ADR 0007 is partly superseded: its choice of ML-DSA-65 with optional RS256 and its estimate of an 8 KB JWKS no longer apply. The ML-DSA-65 and per-client algorithm requirements in [#14](https://github.com/Penvire/penvire-lab-backend/issues/14) no longer apply either.
- The `signing_keys` and `oauth_clients` tables lose their `ML_DSA_65` values, `oauth_clients` loses its `id_token_algorithm` and `access_token_algorithm` columns, and `V1__create_signing_keys.sql`'s per-algorithm check and `signing_keys_one_signer_per_algorithm` constraint simplify to a single algorithm.
- `libs/jwt` removes `MLDSA65JwsVerifier` and the `AKP` key handling in `PublicJwkCodec` and `JwksParser`.
- Post-quantum signatures can return through a new ADR once common libraries, gateways and verifiers support RFC 9964; tokens name their algorithm and key, so the change needs no new token format, though existing clients will keep receiving RS256 until they opt in.
