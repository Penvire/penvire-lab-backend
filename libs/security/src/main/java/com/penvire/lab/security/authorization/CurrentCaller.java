package com.penvire.lab.security.authorization;

import io.quarkus.security.UnauthorizedException;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves the authenticated {@link Caller} (subject, granted scopes, and optional tenant
 * confinement) for the current request.
 */
@FunctionalInterface
public interface CurrentCaller {

  /**
   * {@code SecurityIdentity} attribute carrying granted scopes when not backed by {@code
   * BearerPrincipal} (for example Quarkus {@code @TestSecurity} tests). Accepts a {@code
   * Collection<String>} or space-separated {@code String}.
   */
  String SCOPES_ATTRIBUTE = "penvire.scopes";

  /**
   * {@code SecurityIdentity} attribute carrying an optional single-tenant confinement UUID (as a
   * {@code UUID} or canonical UUID {@code String}).
   */
  String TENANT_ID_ATTRIBUTE = "penvire.tenant_id";

  /** Returns the authenticated caller, or empty when unauthenticated or outside a request. */
  Optional<Caller> current();

  /**
   * Returns the authenticated caller.
   *
   * @throws UnauthorizedException when unauthenticated or outside a request context
   */
  default Caller require() {
    return current().orElseThrow(() -> new UnauthorizedException("Authentication required"));
  }

  /** Returns a fixed caller provider, useful in unit tests outside CDI. */
  static CurrentCaller fixed(Caller caller) {
    Objects.requireNonNull(caller, "caller");
    return () -> Optional.of(caller);
  }

  /** Returns an unauthenticated caller provider, useful in unit tests outside CDI. */
  static CurrentCaller anonymous() {
    return Optional::empty;
  }
}
