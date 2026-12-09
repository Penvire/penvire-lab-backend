package com.penvire.lab.audit;

import java.util.Optional;

/**
 * SPI supplying the active request's audit actor and tenant context (ADR 0006).
 *
 * <p>{@code libs/security} implements this bean so every {@link Audited} use case automatically
 * records internal actor IDs, credential metadata, and {@code ce_tenantid} without coupling {@code
 * libs/audit} to {@code libs/security}.
 */
public interface AuditCallerProvider {

  /** The active request's actor, or empty to fall back to Quarkus' {@code SecurityIdentity}. */
  Optional<AuditActor> currentActor();

  /** The active request's tenant ID for {@code ce_tenantid}, or empty if not tenant-scoped. */
  default Optional<String> currentTenantId() {
    return Optional.empty();
  }
}
