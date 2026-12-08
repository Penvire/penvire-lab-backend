package com.penvire.lab.problem;

/**
 * Failure category independent of HTTP. {@link ProblemExceptionMapper} maps each kind to a status.
 *
 * <p>Security refusals are excluded: throw Quarkus {@code UnauthorizedException} or {@code
 * ForbiddenException} subclasses so {@code @Audited} records {@code DENIED} (ADR 0008).
 */
public enum ProblemKind {

  /** The request is malformed or violates protocol constraints (400). */
  BAD_REQUEST(400),

  /** The request is well-formed but violates a domain or validation rule (422). */
  INVALID(422),

  /** The referenced resource does not exist (404). */
  NOT_FOUND(404),

  /** The request conflicts with current state (409). */
  CONFLICT(409),

  /** A downstream dependency is temporarily unavailable (503). */
  UNAVAILABLE(503),

  /** An unexpected failure the caller cannot fix (500). */
  INTERNAL(500);

  private final int status;

  ProblemKind(int status) {
    this.status = status;
  }

  public int getStatus() {
    return status;
  }
}
