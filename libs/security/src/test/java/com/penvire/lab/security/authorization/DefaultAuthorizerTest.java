package com.penvire.lab.security.authorization;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.FgaUnavailableException;
import com.penvire.lab.fga.model.FgaObject;
import com.penvire.lab.fga.model.FgaPrincipal;
import com.penvire.lab.fga.model.FgaRelation;
import com.penvire.lab.fga.model.FgaResource;
import com.penvire.lab.fga.model.FgaTuple;
import com.penvire.lab.fga.model.FgaType;
import com.penvire.lab.fga.query.FgaTupleFilter;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DefaultAuthorizerTest {

  private static final Scope ACCOUNT_READ = Scope.of("account:read");
  private static final Scope ACCOUNT_WRITE = Scope.of("account:write");
  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");

  @Test
  void validatesScopeTokensAndMatchesExactScopeValuesOnly() {
    assertThrows(IllegalArgumentException.class, () -> Scope.of(""));
    assertThrows(IllegalArgumentException.class, () -> Scope.of("   "));
    assertThrows(IllegalArgumentException.class, () -> Scope.of("account read"));
    assertThrows(IllegalArgumentException.class, () -> Scope.of("account\tread"));

    UUID userId = UUID.randomUUID();
    Caller caller = Caller.user(userId, Set.of("account"));
    assertTrue(caller.hasScope(Scope.of("account")));
    assertFalse(caller.hasScope(ACCOUNT_READ));
  }

  @Test
  void unauthenticatedCallerIsRejectedWithUnauthorizedWithoutCallingOpenFga() {
    FakeFgaClient fga = new FakeFgaClient();
    DefaultAuthorizer authorizer = new DefaultAuthorizer(CurrentCaller.anonymous(), fga);
    UUID id = UUID.randomUUID();

    assertThrows(
        UnauthorizedException.class,
        () ->
            authorizer.requirePermission(
                ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertThrows(
        UnauthorizedException.class,
        () ->
            authorizer.requireTenantPermission(
                id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertThrows(UnauthorizedException.class, () -> authorizer.requireSelf(id, ACCOUNT_WRITE));
    assertThrows(
        UnauthorizedException.class,
        () ->
            authorizer.requireSelfOrPermission(
                id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertThrows(UnauthorizedException.class, () -> authorizer.requireScope(ACCOUNT_READ));

    assertEquals(0, fga.checks.size());
  }

  @Test
  void missingScopeFailsBeforeCallingOpenFgaEvenWhenFgaPermissionExists() {
    UUID adminId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    fga.grant(
        FgaTuple.of(Caller.user(adminId).subject(), PlatformPermission.ADMIN, PLATFORM_GLOBAL));
    fga.grant(
        FgaTuple.of(
            Caller.user(adminId).subject(),
            PlatformPermission.ACCOUNT_SET_STATUS,
            PLATFORM_GLOBAL));

    DefaultAuthorizer authorizer =
        new DefaultAuthorizer(CurrentCaller.fixed(Caller.user(adminId, ACCOUNT_READ)), fga);

    assertThrows(
        ForbiddenException.class,
        () ->
            authorizer.requirePermission(
                ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertThrows(ForbiddenException.class, () -> authorizer.requireSelf(adminId, ACCOUNT_WRITE));
    assertThrows(
        ForbiddenException.class,
        () ->
            authorizer.requireSelfOrPermission(
                adminId, ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertThrows(ForbiddenException.class, () -> authorizer.requireScope(ACCOUNT_WRITE));

    assertEquals(0, fga.checks.size());
  }

  @Test
  void requirePermissionEnforcesBothScopeAndOpenFgaPermission() {
    UUID operatorId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    DefaultAuthorizer authorizer =
        new DefaultAuthorizer(CurrentCaller.fixed(Caller.user(operatorId, ACCOUNT_WRITE)), fga);

    assertThrows(
        ForbiddenException.class,
        () ->
            authorizer.requirePermission(
                ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertEquals(1, fga.checks.size());

    fga.grant(
        FgaTuple.of(
            Caller.user(operatorId).subject(),
            PlatformPermission.ACCOUNT_SET_STATUS,
            PLATFORM_GLOBAL));

    assertDoesNotThrow(() ->
        authorizer.requirePermission(
            ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertEquals(2, fga.checks.size());
  }

  @Test
  void requireTenantPermissionEnforcesTenantConfinementBeforeOpenFga() {
    UUID userId = UUID.randomUUID();
    UUID allowedTenant = UUID.randomUUID();
    UUID otherTenant = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    fga.grant(
        FgaTuple.of(
            Caller.user(userId).subject(), PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));

    Caller confined = Caller.tenantScopedUser(userId, allowedTenant, Set.of(ACCOUNT_READ.value()));
    DefaultAuthorizer confinedAuthorizer =
        new DefaultAuthorizer(CurrentCaller.fixed(confined), fga);

    assertThrows(
        ForbiddenException.class,
        () ->
            confinedAuthorizer.requireTenantPermission(
                otherTenant, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(0, fga.checks.size());

    assertDoesNotThrow(() ->
        confinedAuthorizer.requireTenantPermission(
            allowedTenant, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(1, fga.checks.size());

    DefaultAuthorizer unconfinedAuthorizer =
        new DefaultAuthorizer(CurrentCaller.fixed(Caller.user(userId, ACCOUNT_READ)), fga);
    assertDoesNotThrow(() ->
        unconfinedAuthorizer.requireTenantPermission(
            otherTenant, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(2, fga.checks.size());
  }

  @Test
  void selfChecksSkipOpenFgaForOwnAccountAndRequirePermissionForOthers() {
    UUID aliceId = UUID.randomUUID();
    UUID bobId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    DefaultAuthorizer authorizer =
        new DefaultAuthorizer(
            CurrentCaller.fixed(Caller.user(aliceId, ACCOUNT_READ, ACCOUNT_WRITE)), fga);

    assertDoesNotThrow(() -> authorizer.requireSelf(aliceId, ACCOUNT_WRITE));
    assertThrows(ForbiddenException.class, () -> authorizer.requireSelf(bobId, ACCOUNT_WRITE));
    assertDoesNotThrow(() ->
        authorizer.requireSelfOrPermission(
            aliceId, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(0, fga.checks.size());

    assertThrows(
        ForbiddenException.class,
        () ->
            authorizer.requireSelfOrPermission(
                bobId, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(1, fga.checks.size());

    fga.grant(
        FgaTuple.of(
            Caller.user(aliceId).subject(), PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertDoesNotThrow(() ->
        authorizer.requireSelfOrPermission(
            bobId, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(2, fga.checks.size());
  }

  @Test
  void failsClosedWhenOpenFgaIsUnavailable() {
    UUID userId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    fga.unavailable = true;
    DefaultAuthorizer authorizer =
        new DefaultAuthorizer(CurrentCaller.fixed(Caller.user(userId, ACCOUNT_WRITE)), fga);

    assertThrows(
        FgaUnavailableException.class,
        () ->
            authorizer.requirePermission(
                ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
  }

  @Test
  void allowAllAndDenyAllHelpersBehaveAsExpected() {
    UUID id = UUID.randomUUID();
    Authorizer allow = Authorizer.allowAll();
    assertDoesNotThrow(() ->
        allow.requirePermission(
            ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertDoesNotThrow(() ->
        allow.requireTenantPermission(
            id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertDoesNotThrow(() -> allow.requireSelf(id, ACCOUNT_WRITE));
    assertDoesNotThrow(() ->
        allow.requireSelfOrPermission(
            id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertDoesNotThrow(() -> allow.requireScope(ACCOUNT_READ));

    Authorizer deny = Authorizer.denyAll();
    assertThrows(
        ForbiddenException.class,
        () ->
            deny.requirePermission(
                ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    assertThrows(
        ForbiddenException.class,
        () ->
            deny.requireTenantPermission(
                id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertThrows(ForbiddenException.class, () -> deny.requireSelf(id, ACCOUNT_WRITE));
    assertThrows(
        ForbiddenException.class,
        () ->
            deny.requireSelfOrPermission(
                id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertThrows(ForbiddenException.class, () -> deny.requireScope(ACCOUNT_READ));
  }

  private static final class FakeFgaClient implements FgaClient {
    private final Set<FgaTuple> tuples = new HashSet<>();
    private final List<FgaTuple> checks = new ArrayList<>();
    private boolean unavailable;

    void grant(FgaTuple tuple) {
      tuples.add(tuple);
    }

    @Override
    public boolean check(FgaPrincipal subject, FgaRelation relation, FgaResource object) {
      if (unavailable) {
        throw new FgaUnavailableException("OpenFGA down");
      }
      FgaTuple tuple = FgaTuple.of(subject, relation, object);
      checks.add(tuple);
      return tuples.contains(tuple);
    }

    @Override
    public void writeAndDelete(List<FgaTuple> writes, List<FgaTuple> deletes) {
      tuples.addAll(writes);
      tuples.removeAll(deletes);
    }

    @Override
    public List<FgaTuple> read(FgaTupleFilter filter) {
      return List.copyOf(tuples);
    }

    @Override
    public List<FgaObject> listObjects(
        FgaPrincipal subject, FgaRelation relation, FgaType objectType) {
      return List.of();
    }
  }
}
