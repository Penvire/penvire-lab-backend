package com.penvire.lab.audit;

import io.quarkus.arc.Arc;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Singleton;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Resolves the actor and tenant for an audited call when the use case does not set them. */
@Singleton
class CallerResolver {

  private final Instance<AuditCallerProvider> providers;
  private final Instance<SecurityIdentity> identity;
  private final Instance<CurrentVertxRequest> request;

  CallerResolver(
      Instance<AuditCallerProvider> providers,
      Instance<SecurityIdentity> identity,
      Instance<CurrentVertxRequest> request) {
    this.providers = providers;
    this.identity = identity;
    this.request = request;
  }

  AuditActor caller() {
    if (!Arc.container().requestContext().isActive()) {
      return AuditActor.system();
    }

    if (providers.isResolvable()) {
      Optional<AuditActor> provided = providers.get().currentActor();
      if (provided.isPresent()) {
        return provided.get();
      }
    }

    SecurityIdentity caller = identity.get();
    if (!caller.isAnonymous()) {
      return AuditActor.user(caller.getPrincipal().getName());
    }

    return request.get().getCurrent() != null ? AuditActor.anonymous() : AuditActor.system();
  }

  @Nullable String tenantId() {
    if (!Arc.container().requestContext().isActive() || !providers.isResolvable()) {
      return null;
    }
    return providers.get().currentTenantId().orElse(null);
  }
}
