package com.penvire.lab.security.authorization;

import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.model.FgaRelation;
import com.penvire.lab.fga.model.FgaResource;
import io.quarkus.security.ForbiddenException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.Objects;
import java.util.UUID;

/**
 * Default CDI {@link Authorizer} enforcing local token restrictions (scope and optional tenant
 * confinement) before delegating resource permission checks to {@link FgaClient}.
 */
@ApplicationScoped
public class DefaultAuthorizer implements Authorizer {

  private final CurrentCaller currentCaller;
  private final FgaClient fga;

  @Inject
  public DefaultAuthorizer(CurrentCaller currentCaller, FgaClient fga) {
    this.currentCaller = Objects.requireNonNull(currentCaller, "currentCaller");
    this.fga = Objects.requireNonNull(fga, "fga");
  }

  @Override
  public void requirePermission(Scope scope, FgaRelation permission, FgaResource resource) {
    Objects.requireNonNull(permission, "permission");
    Objects.requireNonNull(resource, "resource");
    Caller caller = requireAuthenticatedWithScope(scope);
    fga.require(caller.subject(), permission, resource);
  }

  @Override
  public void requireTenantPermission(
      UUID tenantId, Scope scope, FgaRelation permission, FgaResource resource) {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(permission, "permission");
    Objects.requireNonNull(resource, "resource");
    Caller caller = requireAuthenticatedWithScope(scope);
    if (!caller.isAllowedInTenant(tenantId)) {
      throw new ForbiddenException("Caller token is confined to a different tenant");
    }
    fga.require(caller.subject(), permission, resource);
  }

  @Override
  public void requireSelf(UUID targetAccountId, Scope scope) {
    Objects.requireNonNull(targetAccountId, "targetAccountId");
    Caller caller = requireAuthenticatedWithScope(scope);
    if (!caller.isUser(targetAccountId)) {
      throw new ForbiddenException("Caller cannot act on another account");
    }
  }

  @Override
  public void requireSelfOrPermission(
      UUID targetAccountId, Scope scope, FgaRelation permission, FgaResource resource) {
    Objects.requireNonNull(targetAccountId, "targetAccountId");
    Objects.requireNonNull(permission, "permission");
    Objects.requireNonNull(resource, "resource");
    Caller caller = requireAuthenticatedWithScope(scope);
    if (caller.isUser(targetAccountId)) {
      return;
    }
    fga.require(caller.subject(), permission, resource);
  }

  @Override
  public void requireScope(Scope scope) {
    requireAuthenticatedWithScope(scope);
  }

  private Caller requireAuthenticatedWithScope(Scope scope) {
    Objects.requireNonNull(scope, "scope");
    Caller caller = currentCaller.require();
    if (!caller.hasScope(scope)) {
      throw new ForbiddenException("Caller token lacks required scope: " + scope.value());
    }
    return caller;
  }
}
