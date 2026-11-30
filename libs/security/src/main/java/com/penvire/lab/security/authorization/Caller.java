package com.penvire.lab.security.authorization;

import com.penvire.lab.fga.model.FgaSubject;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Authenticated caller identity paired with its token-level restrictions (granted OAuth/API-token
 * scopes and optional single-tenant confinement per ADR 0010).
 */
public record Caller(FgaSubject subject, Set<String> scopes, @Nullable UUID tenantId) {

  public Caller {
    Objects.requireNonNull(subject, "subject");
    Objects.requireNonNull(scopes, "scopes");
    for (String scope : scopes) {
      Scope.requireValid(scope);
    }
    scopes = Set.copyOf(scopes);
  }

  /** Creates a human user caller with no tenant confinement and the given scopes. */
  public static Caller user(UUID accountId, Scope... scopes) {
    Objects.requireNonNull(accountId, "accountId");
    Objects.requireNonNull(scopes, "scopes");
    Set<String> scopeValues =
        Arrays.stream(scopes).map(s -> Scope.requireValid(s.value())).collect(Collectors.toSet());
    return new Caller(FgaSubject.user(accountId), scopeValues, null);
  }

  /** Creates a human user caller with no tenant confinement and the given raw scope strings. */
  public static Caller user(UUID accountId, Set<String> scopes) {
    Objects.requireNonNull(accountId, "accountId");
    return new Caller(FgaSubject.user(accountId), scopes, null);
  }

  /**
   * Creates a human user caller whose token (API token or custom app) is confined to {@code
   * tenantId}.
   */
  public static Caller tenantScopedUser(UUID accountId, UUID tenantId, Set<String> scopes) {
    Objects.requireNonNull(accountId, "accountId");
    Objects.requireNonNull(tenantId, "tenantId");
    return new Caller(FgaSubject.user(accountId), scopes, tenantId);
  }

  /** Returns {@code true} if the caller's token holds the exact {@code scope}. */
  public boolean hasScope(Scope scope) {
    String value = Scope.requireValid(Objects.requireNonNull(scope, "scope").value());
    return scopes.contains(value);
  }

  /** Returns {@code true} if the caller is the human user {@code accountId}. */
  public boolean isUser(UUID accountId) {
    Objects.requireNonNull(accountId, "accountId");
    return subject.equals(FgaSubject.user(accountId));
  }

  /** Returns {@code true} if the token is unconfined or confined to {@code targetTenantId}. */
  public boolean isAllowedInTenant(UUID targetTenantId) {
    Objects.requireNonNull(targetTenantId, "targetTenantId");
    return tenantId == null || tenantId.equals(targetTenantId);
  }
}
