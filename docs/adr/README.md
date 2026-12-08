# Architecture decision records

Decisions for all Penvire Lab repositories (backend, contracts, clients) are recorded here.
Record a decision only when it is hard to reverse, surprising without context, and the result of a real trade-off.

## Lifecycle

Each ADR carries a `status` in its frontmatter:

- `accepted`: the decision applies. Write it in the pull request itself: merging is acceptance, and a rejected ADR's pull request is closed.
- `proposed`: only for an ADR merged intentionally before final decision; rare.
- `deprecated`: no longer applies and has no replacement.
- `superseded by ADR-NNNN`: replaced by a later ADR.
- `accepted, partly superseded by ADR-NNNN`: a later ADR replaces some of its points and names them; the rest still applies.

Do not rewrite an accepted ADR. To change a decision, write a new ADR and mark the old one superseded (or partly superseded). Fixing typos and broken links is fine.

## Numbering

Files are named `NNNN-short-slug.md` with four-digit sequential numbers. Take the highest existing number and add one. Numbers are never reused.

## Template

```md
---
status: accepted
date: YYYY-MM-DD
---

# Short title of the decision

1-3 sentences: the context, the decision, and why.
```

Add `## Considered options` only when the rejected alternatives are worth remembering, and `## Consequences` only for downstream effects that are not obvious.

## Index

| ADR | Title | Status |
| --- | --- | --- |
| [0001](0001-versioned-contracts-through-published-packages.md) | Versioned contracts through published packages | accepted |
| [0002](0002-client-access-through-bff-and-public-api.md) | Client access through the BFF and the public API | accepted |
| [0003](0003-multi-tenancy-via-header-and-tenant-auth-policy.md) | Multi-tenancy via X-Tenant-Id header and per-tenant auth policy | accepted |
| [0004](0004-events-written-with-the-latest-revision-of-their-package.md) | Events through a transactional outbox, written with the latest schema revision of their package | accepted |
| [0005](0005-event-library-relay-consumer-and-migrations.md) | Event library: one relay per service, SmallRye consumers, and migrations shipped by the library | accepted |
| [0006](0006-audit-events-recorded-by-each-service.md) | Audit events recorded by each service through its outbox, beside its domain events | accepted |
| [0007](0007-immutable-internal-user-id-and-external-identities.md) | Immutable internal user IDs and external identity mapping | accepted |
| [0008](0008-audited-actions-choose-recorded-failures.md) | Audited actions choose which failures they record, through two interceptors | accepted |
| [0009](0009-thin-credentials-service-for-ci-oidc-and-api-tokens.md) | Thin Credentials service for GitHub OIDC exchange and immutable API tokens | accepted |
| [0010](0010-fine-grained-authorization-with-openfga.md) | Fine-grained authorization with modular OpenFGA | accepted |
| [0011](0011-identity-as-a-standard-openid-provider-matching-keycloak.md) | Identity as a hand-built OpenID provider in LAB matching stock Keycloak 26.x in PROD | accepted |

Add every new ADR to this index in the same pull request.
