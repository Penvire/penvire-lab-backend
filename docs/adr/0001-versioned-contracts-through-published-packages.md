---
status: accepted
date: 2026-12-08
---

# Versioned contracts through published packages

All API, event, and authorization contracts live in [penvire-lab-contracts](https://github.com/Penvire/penvire-lab-contracts). Services and clients consume them only as versioned packages published to the maintainer's Forgejo package registry: Maven group `dev.penvire.lab` and npm scope `@penvire-lab`. Nothing reads contract files from another repository directly. Each service owns one OpenAPI document, and Release Please versions each component independently.

## Decision

- **One release component per contract:** `openapi/<service>/openapi.yaml`, `asyncapi/<service>/asyncapi.yaml`, and `fga` (`fga-model`). Release Please updates versions; nobody bumps them by hand.
- **Breaking changes require `!`:** CI compares every OpenAPI and AsyncAPI document against the pull request base (`openapi-changes` plus Penvire extension checks) and fails when a breaking change lacks `!` in the PR title.
- **Operation metadata (enforced by Redocly):**
  - Every operation declares `x-penvire-audience`: `api` (external), `service` (internal `/internal/v1/...`), or `protocol` (OIDC and protocol endpoints).
  - `api` operations declare `x-penvire-scopes` from `openapi/scopes.yaml`.
  - `service` operations declare `x-penvire-callers` from `openapi/workloads.yaml`, enforced by the receiving service.
- **Published artifacts:**
  - `<service>-openapi` (bundled YAML) for server interface generation (`penvire.openapi-server`).
  - `<service>-client` (Java MicroProfile REST client) for internal service and BFF callers.
  - `<service>-events` (Java Avro classes + every historical `.avsc` revision).
  - `fga-model` (compiled modular OpenFGA JSON).
  - `public-api` (merged external YAML) and `@penvire-lab/api-client` (TypeScript client), versioned from the diff against the previous published `public-api`.
- **Pre-1.0 rules:** Everything starts at `0.x` with paths fixed at `/v1`. Below `1.0.0`, `feat`/`fix` bump the patch and `!` bumps the minor (`0.3.2` -> `0.4.0`). Leaving `0.x` requires an explicit `Release-As: 1.0.0` footer. After `1.0.0`, contract version, path major (`/v<major>/`), and service implementation version evolve independently.

## Considered options

- **Consumers generating clients directly from YAML:** Rejected for Java and TypeScript because every consumer would pin its own generator version and drift. Native apps and third parties can still consume the published `public-api` YAML.
- **Maven Central / npmjs / GitHub Packages:** Rejected; the lab keeps its packages on self-hosted Forgejo, readable without authentication.
- **Comparing breaking changes against the last release tag:** Rejected because unreleased breaking changes on `main` would fail every subsequent PR. Comparing against the PR base checks only that PR's delta.
