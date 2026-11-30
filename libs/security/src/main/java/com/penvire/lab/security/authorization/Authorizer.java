package com.penvire.lab.security.authorization;

import com.penvire.lab.fga.model.FgaRelation;
import com.penvire.lab.fga.model.FgaResource;
import io.quarkus.security.ForbiddenException;
import java.util.UUID;

/**
 * Shared service authorization facade enforcing the intersection of token restrictions (granted
 * scopes and optional single-tenant confinement) and OpenFGA resource permissions (ADR 0010).
 *
 * <p>Denials throw Quarkus {@link io.quarkus.security.UnauthorizedException} (401) or {@link
 * ForbiddenException} (403), which {@code @Audited} use cases record as {@code DENIED}
 * automatically (ADR 0008). OpenFGA outages fail closed with {@link
 * com.penvire.lab.fga.FgaUnavailableException} (503).
 */
public interface Authorizer {

  /**
   * Enforces that the authenticated caller holds {@code scope} and has {@code permission} on {@code
   * resource} in OpenFGA.
   */
  void requirePermission(Scope scope, FgaRelation permission, FgaResource resource);

  /**
   * Enforces that the authenticated caller holds {@code scope}, is allowed to access {@code
   * tenantId} (for tenant-confined API tokens and custom apps), and has {@code permission} on
   * {@code resource} in OpenFGA.
   */
  void requireTenantPermission(
      UUID tenantId, Scope scope, FgaRelation permission, FgaResource resource);

  /**
   * Enforces that the authenticated caller holds {@code scope} and is the human user {@code
   * targetAccountId}, without calling OpenFGA (for self-service operations per ADR 0010).
   */
  void requireSelf(UUID targetAccountId, Scope scope);

  /**
   * Enforces that the authenticated caller holds {@code scope} and either is {@code
   * targetAccountId} or has {@code permission} on {@code resource} in OpenFGA.
   */
  void requireSelfOrPermission(
      UUID targetAccountId, Scope scope, FgaRelation permission, FgaResource resource);

  /** Enforces only that the authenticated caller holds {@code scope}, without calling OpenFGA. */
  void requireScope(Scope scope);

  /** Returns a no-op authorizer that permits every call, useful in unit tests outside CDI. */
  static Authorizer allowAll() {
    return new Authorizer() {
      @Override
      public void requirePermission(Scope scope, FgaRelation permission, FgaResource resource) {}

      @Override
      public void requireTenantPermission(
          UUID tenantId, Scope scope, FgaRelation permission, FgaResource resource) {}

      @Override
      public void requireSelf(UUID targetAccountId, Scope scope) {}

      @Override
      public void requireSelfOrPermission(
          UUID targetAccountId, Scope scope, FgaRelation permission, FgaResource resource) {}

      @Override
      public void requireScope(Scope scope) {}
    };
  }

  /**
   * Returns an authorizer that denies every call with {@link ForbiddenException}, useful in unit
   * tests outside CDI.
   */
  static Authorizer denyAll() {
    return new Authorizer() {
      @Override
      public void requirePermission(Scope scope, FgaRelation permission, FgaResource resource) {
        throw new ForbiddenException("Denied");
      }

      @Override
      public void requireTenantPermission(
          UUID tenantId, Scope scope, FgaRelation permission, FgaResource resource) {
        throw new ForbiddenException("Denied");
      }

      @Override
      public void requireSelf(UUID targetAccountId, Scope scope) {
        throw new ForbiddenException("Denied");
      }

      @Override
      public void requireSelfOrPermission(
          UUID targetAccountId, Scope scope, FgaRelation permission, FgaResource resource) {
        throw new ForbiddenException("Denied");
      }

      @Override
      public void requireScope(Scope scope) {
        throw new ForbiddenException("Denied");
      }
    };
  }
}
