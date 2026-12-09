package com.penvire.lab.audit;

/** Outcome of an audited action; matches {@code AuditOutcome} in {@code audit-recorded.avsc}. */
enum Outcome {
  SUCCESS,
  DENIED,
  FAILED
}
