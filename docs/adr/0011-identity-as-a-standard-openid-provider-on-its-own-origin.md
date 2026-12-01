---
status: accepted
date: 2026-12-01
---

# Identity as a standard OpenID provider on its own origin

Identity is meant to be an ordinary OpenID Connect provider that a client could swap for Keycloak by changing its issuer, so clients must depend on nothing but standard OpenID Connect. OAuth 2.0 and OpenID Connect deliberately leave the sign-in itself to the provider (RFC 6749 §3.1, OpenID Connect Core §3.1.2.3), and Keycloak and authentik both keep their login and account pages inside the provider. So Identity runs on its own origin, renders its login and account pages itself, and the contracts describe only the standard protocol.

## Decision

- **Identity has its own origin, and that origin is the issuer.** Browsers and clients reach it directly, not through the public API gateway: `https://auth.penvire.dev` in the lab's NetBird network, `https://identity` locally. The authorization endpoint, the token endpoint, discovery and the JWKS live there.
- **Login and account pages are server-rendered inside Identity**, in Quarkus. The login covers the password, second factors (TOTP, WebAuthn security keys, recovery codes) and passkeys; the account pages cover changing the password, enrolling and removing authenticators, recovery codes and active sessions. They use Identity's own session cookie, not OAuth tokens, and need JavaScript only where WebAuthn requires it.
- **The contracts describe only standard OpenID Connect.** `openapi/identity/openapi.yaml` holds the authorization endpoint (GET and POST), the token endpoint, discovery and the JWKS, with only the parameters OpenID Connect Core, RFC 6749 and RFC 7636 define. The login and account pages are not part of any contract and change without a contract release.
- **Clients use discovery.** They configure the issuer and read every endpoint from `/.well-known/openid-configuration`; they never hardcode paths.
- **Clients use PKCE and are public unless registered otherwise.** Identity requires PKCE with `S256` for every authorization request (RFC 9700 §2.1.1).
- **There is no `audience` parameter.** Identity derives the access token's `aud` from the requested scopes, as RFC 9068 §3 recommends when a request has no `resource` parameter. Every scope of an `api` operation (ADR 0001) maps to the public API, so those tokens carry the public API's URL as their only audience: `https://api.penvire.dev` in NetBird. A request whose scopes map to different audiences is rejected with `invalid_scope` (RFC 9068 §3). The ID token's `aud` is the client ID, as OpenID Connect requires.

## Considered options

- **Login pages behind the gateway, documented as `protocol` operations.** One public host for everything. Rejected: the gateway routes each path to the service that owns it in the contracts (ADRs 0001 and 0002), so every page and form would become contract, and a switch to Keycloak would change them all.
- **A JSON login API driven by a JavaScript page**, as authentik's flow executor. The page asks which step comes next and posts the answer. Rejected: it adds an API that only Identity's own page uses, and it would have to be versioned and secured like any other.
- **The `audience` authorization parameter**, as Auth0 uses. Rejected: it is not part of OAuth 2.0 or OpenID Connect, Keycloak does not accept it, and clients would depend on it.
- **One audience per service, derived from the scopes**, so `engagement:read tenant:read` yields `aud: ["engagement", "tenant"]`, as Keycloak's audience mappers allow. Rejected: RFC 9068 asks the provider to reject scopes that map to different resources. Per-service tokens remain available through token exchange (ADR 0002).
- **One audience per service, chosen with the `resource` parameter (RFC 8707).** Standard and the strictest separation, but every client would need one token per service it calls. Worth reconsidering if the public API ever splits into separately secured APIs.

## Consequences

- ADR 0002 is partly superseded: its statements that "the services themselves are never reachable from outside" and that the gateway on one public host routes every path no longer hold for Identity's protocol endpoints and pages, which are reachable on Identity's origin. The rest of ADR 0002, including token exchange between services, still applies.
- The public API's discovery URL is Identity's: `generator/public-api/config.yaml` in the contracts points `openIdConnectUrl` at `https://auth.penvire.dev/.well-known/openid-configuration` and `serverUrl` at `https://api.penvire.dev`.
- Services that check `aud` expect the public API's URL, not their own name. A registered client's allowed audiences become the scopes it may request.
- [#62](https://github.com/Penvire/penvire-lab-backend/issues/62)'s "access token for the target audience" means the audience derived from the scopes.
- `penvire.dev` is a separate domain from the product's, so lab cookies and the product's never share a site, and it is reachable only through NetBird. Its hosts need certificates from a DNS challenge, since `.dev` requires HTTPS and Cloudflare cannot proxy NetBird addresses.
