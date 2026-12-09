package com.penvire.lab.audit;

import org.jspecify.annotations.Nullable;

/**
 * Attribution of who performed an audited action (ADR 0006, ADR 0007). Matches the actor fields of
 * {@code audit-recorded.avsc} and enforces per-principal invariants.
 */
public record AuditActor(
    Type type,
    @Nullable String id,
    @Nullable String clientId,
    @Nullable String credType,
    @Nullable String credId,
    @Nullable String prov,
    @Nullable String idpAlias,
    @Nullable String jti,
    @Nullable String executorId) {

  public AuditActor {
    rejectBlank("id", id);
    rejectBlank("clientId", clientId);
    rejectBlank("credType", credType);
    rejectBlank("credId", credId);
    rejectBlank("prov", prov);
    rejectBlank("idpAlias", idpAlias);
    rejectBlank("jti", jti);
    rejectBlank("executorId", executorId);

    switch (type) {
      case USER -> {
        requirePresent("id", id, type);
        rejectPresent("prov", prov, type);
      }
      case SERVICE_ACCOUNT -> {
        requirePresent("id", id, type);
        rejectPresent("clientId", clientId, type);
        rejectPresent("idpAlias", idpAlias, type);
      }
      case INTERNAL_SERVICE -> {
        requirePresent("id", id, type);
        rejectPresent("clientId", clientId, type);
        rejectPresent("idpAlias", idpAlias, type);
        rejectPresent("prov", prov, type);
      }
      case SYSTEM, ANONYMOUS -> {
        rejectPresent("id", id, type);
        rejectPresent("clientId", clientId, type);
        rejectPresent("credType", credType, type);
        rejectPresent("credId", credId, type);
        rejectPresent("prov", prov, type);
        rejectPresent("idpAlias", idpAlias, type);
        rejectPresent("jti", jti, type);
        rejectPresent("executorId", executorId, type);
      }
    }
  }

  /** Human user identified by immutable internal {@code user_id}. */
  public static AuditActor user(String userId) {
    return user(userId, null);
  }

  /**
   * Human user identified by immutable internal {@code user_id} and optional issuing client {@code
   * azp}.
   */
  public static AuditActor user(String userId, @Nullable String clientId) {
    return new AuditActor(Type.USER, userId, clientId, null, null, null, null, null, null);
  }

  /** Tenant-owned service account identified by {@code sa_id}. */
  public static AuditActor serviceAccount(String serviceAccountId) {
    return new AuditActor(
        Type.SERVICE_ACCOUNT, serviceAccountId, null, null, null, null, null, null, null);
  }

  /** Autonomous internal workload identified by its registered client {@code azp}. */
  public static AuditActor internalService(String serviceClientId) {
    return new AuditActor(
        Type.INTERNAL_SERVICE, serviceClientId, null, null, null, null, null, null, null);
  }

  /** Background task running without an external caller. */
  public static AuditActor system() {
    return new AuditActor(Type.SYSTEM, null, null, null, null, null, null, null, null);
  }

  /** Unauthenticated external caller. */
  public static AuditActor anonymous() {
    return new AuditActor(Type.ANONYMOUS, null, null, null, null, null, null, null, null);
  }

  public AuditActor withCredential(String credType, @Nullable String credId) {
    return new AuditActor(type, id, clientId, credType, credId, prov, idpAlias, jti, executorId);
  }

  public AuditActor withProvenance(String prov) {
    return new AuditActor(type, id, clientId, credType, credId, prov, idpAlias, jti, executorId);
  }

  public AuditActor withIdpAlias(String idpAlias) {
    return new AuditActor(type, id, clientId, credType, credId, prov, idpAlias, jti, executorId);
  }

  public AuditActor withJti(String jti) {
    return new AuditActor(type, id, clientId, credType, credId, prov, idpAlias, jti, executorId);
  }

  public AuditActor withExecutor(String executorId) {
    return new AuditActor(type, id, clientId, credType, credId, prov, idpAlias, jti, executorId);
  }

  private static void rejectBlank(String field, @Nullable String value) {
    if (value != null && value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
  }

  private static void requirePresent(String field, @Nullable String value, Type type) {
    if (value == null) {
      throw new IllegalArgumentException(field + " is required for " + type);
    }
  }

  private static void rejectPresent(String field, @Nullable String value, Type type) {
    if (value != null) {
      throw new IllegalArgumentException(field + " cannot be set for " + type);
    }
  }

  /** Principal class; matches {@code AuditActorType} in {@code audit-recorded.avsc}. */
  public enum Type {
    USER,
    SERVICE_ACCOUNT,
    INTERNAL_SERVICE,
    SYSTEM,
    ANONYMOUS
  }
}
