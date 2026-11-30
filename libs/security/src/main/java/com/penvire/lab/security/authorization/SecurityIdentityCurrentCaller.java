package com.penvire.lab.security.authorization;

import com.penvire.lab.fga.model.FgaSubject;
import com.penvire.lab.security.BearerPrincipal;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ArcContainer;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.security.Principal;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Default {@link CurrentCaller} backed by Quarkus {@link SecurityIdentity}. Extracts exact scopes
 * from {@link BearerPrincipal} when present, or from the {@value CurrentCaller#SCOPES_ATTRIBUTE}
 * identity attribute in test setups (never conflating OAuth scopes with Quarkus roles).
 */
@Singleton
class SecurityIdentityCurrentCaller implements CurrentCaller {

  private final Instance<SecurityIdentity> identity;

  @Inject
  SecurityIdentityCurrentCaller(Instance<SecurityIdentity> identity) {
    this.identity = identity;
  }

  @Override
  public Optional<Caller> current() {
    ArcContainer container = Arc.container();
    if (container == null || !container.requestContext().isActive()) {
      return Optional.empty();
    }

    SecurityIdentity securityIdentity = identity.get();
    if (securityIdentity.isAnonymous()) {
      return Optional.empty();
    }

    Principal principal = securityIdentity.getPrincipal();
    @Nullable UUID tenantId =
        parseTenantId(securityIdentity.getAttribute(CurrentCaller.TENANT_ID_ATTRIBUTE));

    if (principal instanceof BearerPrincipal bearer) {
      return Optional.of(new Caller(FgaSubject.user(bearer.subject()), bearer.scopes(), tenantId));
    }

    String name = principal.getName();
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }

    Set<String> scopes = parseScopes(securityIdentity.getAttribute(CurrentCaller.SCOPES_ATTRIBUTE));
    return Optional.of(new Caller(FgaSubject.user(name), scopes, tenantId));
  }

  private static Set<String> parseScopes(@Nullable Object attribute) {
    if (attribute == null) {
      return Set.of();
    }
    if (attribute instanceof String raw) {
      String trimmed = raw.trim();
      if (trimmed.isEmpty()) {
        return Set.of();
      }
      return Arrays.stream(trimmed.split("\\s+"))
          .filter(token -> !token.isBlank())
          .collect(Collectors.toUnmodifiableSet());
    }
    if (attribute instanceof Collection<?> collection) {
      Set<String> scopes = new LinkedHashSet<>();
      for (Object item : collection) {
        if (!(item instanceof String text)) {
          throw new IllegalArgumentException(
              "Attribute '" + CurrentCaller.SCOPES_ATTRIBUTE + "' must contain only strings");
        }
        scopes.add(Scope.requireValid(text));
      }
      return Set.copyOf(scopes);
    }
    throw new IllegalArgumentException(
        "Unsupported type for attribute '"
            + CurrentCaller.SCOPES_ATTRIBUTE
            + "': "
            + attribute.getClass().getName());
  }

  private static @Nullable UUID parseTenantId(@Nullable Object attribute) {
    if (attribute == null) {
      return null;
    }
    if (attribute instanceof UUID uuid) {
      return uuid;
    }
    if (attribute instanceof String raw) {
      String trimmed = raw.trim();
      return trimmed.isEmpty() ? null : UUID.fromString(trimmed);
    }
    throw new IllegalArgumentException(
        "Unsupported type for attribute '"
            + CurrentCaller.TENANT_ID_ATTRIBUTE
            + "': "
            + attribute.getClass().getName());
  }
}
