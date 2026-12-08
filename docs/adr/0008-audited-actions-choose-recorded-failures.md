---
status: accepted
date: 2026-12-08
---

# Audited actions choose which failures they record, through two interceptors

Recording every thrown exception in the immutable audit log pollutes it with operational errors and routine input validation mistakes, while a single interceptor inside `@Transactional` misses security refusals (`ForbiddenException`, `UnauthorizedException`) thrown outside the transaction boundary. Each `@Audited` method therefore declares which exception types record `DENIED` or `FAILED`, enforced by two ordered interceptors in `libs/audit`.

## Decision

- **Explicit failure classification on `@Audited`:**
  - `deniedOn`: defaults to `{ForbiddenException.class, UnauthorizedException.class}`. Matching exceptions (including subclasses) record `DENIED`; `deniedOn` takes precedence over `failedOn`.
  - `failedOn`: defaults to `{}`. Services opt in only for security-relevant operational failures (for example key-rotation failure).
  - Listing an exception type in both `deniedOn` and `failedOn` fails fast as a programming error. Unlisted exceptions are rethrown without writing an audit event.
  - Exceptions implementing `AuditReason` supply a machine-readable reason code; others record `error`. Raw exception messages are never logged to the audit trail.
- **Two interceptors around security and transaction boundaries:**

  ```text
  AuditInterceptor        (PLATFORM_BEFORE + 100)  opens frame; records DENIED / FAILED in a new tx
    Quarkus security checks                (150)
      @Transactional                       (200)
        AuditSuccessInterceptor (LIBRARY_BEFORE)   records SUCCESS inside the business tx
          use case
  ```

  If `AuditSuccessInterceptor` itself fails (for example called outside a transaction), it marks the frame so the outer interceptor rethrows the real error rather than masking it with a bogus `FAILED` record.
- **Visible in review:** `audit-manifest.yaml` lists both `deniedOn` and `failedOn` for every audited action.

## Considered options

- **Recording every exception as `FAILED`:** Rejected; database outages and 400 validation errors belong in logs and traces, not an immutable security log.
- **A single interceptor inside `@Transactional`:** Rejected; Quarkus security interceptors (priority 150) throw before `@Transactional` (200) runs, silently losing authorization refusals.

## Consequences

- Custom authorization exceptions must extend `ForbiddenException` (or be listed in `deniedOn`) to be audited as `DENIED`.
- `libs/audit` tests verify Quarkus interceptor priority ordering on every Quarkus upgrade.
