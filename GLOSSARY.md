# Penvire Lab

Penvire Lab is the learning sandbox for the Penvire pentest consultancy platform. These terms are shared across the backend, contracts, and clients repositories.

## Principals and clients

**User**:
A human person with an immutable Penvire identity who may belong to zero, one, or many tenants.
_Avoid_: account holder, profile, subject

**Service account**:
A tenant-owned non-human identity used by CI pipelines or automated tools, inheriting no rights from the user who created it.
_Avoid_: bot, machine user, system account

**Internal service**:
An autonomous Penvire backend workload acting under its own identity rather than on behalf of a user.
_Avoid_: worker, backend client, superuser

**First-party app**:
An application built and registered by Penvire, such as the web BFF, desktop app, mobile app, or CLI.
_Avoid_: official app, internal app

**Custom app**:
A third-party application registered by a tenant admin for that tenant's own use, confined to that tenant.
_Avoid_: private app, tenant app, integration

**Partner app**:
A third-party application registered by Penvire that can access a tenant only after a tenant admin installs it there.
_Avoid_: external app, marketplace app

**API token**:
A long-lived, immutable personal secret a user creates so a script can act within one tenant under a narrowed set of scopes.
_Avoid_: API key, personal access token, PAT

**Service-account token**:
A long-lived, immutable fallback secret for a service account when OIDC federation is unavailable.
_Avoid_: bot key, CI secret

**Trust registration**:
A tenant-owned rule defining the exact external OIDC issuer, repository, workflow, and execution context permitted to exchange an OIDC assertion for a service account's short-lived token.
_Avoid_: federation rule, OIDC policy

**Scope**:
A coarse `<resource>:<verb>` capability cap an operation requires and a token must hold, such as `evidence:upload`.
_Avoid_: permission, right, role

## Tenancy and authorization

**Tenant**:
An isolated consultancy organization that owns its memberships, roles, teams, policies, service accounts, and engagements.
_Avoid_: workspace, organization, customer account

**Member**:
A staff user belonging to a tenant who is eligible for internal roles and evidence custody.
_Avoid_: employee, internal user

**Guest**:
An external customer-side stakeholder invited to a tenant with visibility limited to shared metadata and released outputs, never raw evidence.
_Avoid_: external user, client user

**Team**:
A named group of staff members within one tenant used to assign roles collectively.
_Avoid_: group, squad, department

**Role**:
A tenant-scoped bundle of capabilities assigned to users, teams, all staff, or service accounts.
_Avoid_: permission set, profile

**Tenant auth policy**:
A tenant's security requirements for accessing its resources, such as minimum authentication strength, maximum session age, required corporate SSO provider, and API-token rules.
_Avoid_: login rules, security config

## Events and auditing

**Domain event**:
A fact about a state change a service committed to its own data, published so other services can react asynchronously.
_Avoid_: notification, message

**Audit event**:
An immutable record of who attempted a security-relevant action, on which resource, with which credential, and whether it succeeded, was denied, or failed.
_Avoid_: audit log entry, log event

**Audit manifest**:
A generated, committed summary of every audited action in a service and which fields are recorded by value, by path, or ignored.
_Avoid_: audit schema, audit config
