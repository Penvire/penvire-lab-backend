package com.penvire.lab.audit;

/**
 * Implemented by exceptions supplying a machine-readable reason code for {@code DENIED} or {@code
 * FAILED} audit events (ADR 0008). Raw exception messages are never written to the audit log.
 */
@FunctionalInterface
public interface AuditReason {

  /** Machine-readable reason code, for example {@code insufficient_scope}. */
  String auditReason();
}
