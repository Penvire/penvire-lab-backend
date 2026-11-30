package com.penvire.lab.identity.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.audit.TestAuditScope;
import com.penvire.lab.clock.MutableClock;
import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.FgaUnavailableException;
import com.penvire.lab.fga.model.FgaObject;
import com.penvire.lab.fga.model.FgaPrincipal;
import com.penvire.lab.fga.model.FgaRelation;
import com.penvire.lab.fga.model.FgaResource;
import com.penvire.lab.fga.model.FgaSubject;
import com.penvire.lab.fga.model.FgaTuple;
import com.penvire.lab.fga.model.FgaType;
import com.penvire.lab.fga.query.FgaTupleFilter;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import com.penvire.lab.identity.application.port.out.account.AccountPersistencePort;
import com.penvire.lab.identity.application.port.out.account.PasswordCredentialPersistencePort;
import com.penvire.lab.identity.application.port.out.account.PasswordHasherPort;
import com.penvire.lab.identity.domain.account.Account;
import com.penvire.lab.identity.domain.account.Email;
import com.penvire.lab.identity.domain.account.LoginIdentifier;
import com.penvire.lab.identity.domain.account.PasswordCredential;
import com.penvire.lab.identity.domain.account.PasswordHash;
import com.penvire.lab.identity.domain.account.Username;
import com.penvire.lab.security.authorization.Authorizer;
import com.penvire.lab.security.authorization.Caller;
import com.penvire.lab.security.authorization.CurrentCaller;
import com.penvire.lab.security.authorization.DefaultAuthorizer;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountServiceTest {

  private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
  private static final Email ALICE_EMAIL = new Email("alice@example.com");
  private static final Username ALICE_USERNAME = new Username("alice");
  private static final String PASSWORD_1 = "correct-horse-battery-staple";
  private static final String PASSWORD_2 = "tr0ub4dor-and-three-more";
  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");

  private final MutableClock clock = MutableClock.at(NOW);
  private final InMemoryAccounts accounts = new InMemoryAccounts();
  private final InMemoryPasswordCredentials credentials = new InMemoryPasswordCredentials();
  private final CountingFakeHasher hasher = new CountingFakeHasher();
  private final AccountService service =
      new AccountService(
          UUID::randomUUID,
          accounts,
          credentials,
          hasher,
          clock,
          new TestAuditScope(),
          Authorizer.allowAll());

  @Test
  void createsEnabledAccountWithActiveHashedCredential() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertEquals(ALICE_EMAIL, created.email());
    assertEquals(ALICE_USERNAME, created.username());
    assertTrue(created.enabled());
    assertEquals(NOW, created.createdAt());

    Optional<PasswordCredential> active = credentials.findActiveByAccountId(created.id());
    assertTrue(active.isPresent());
    assertTrue(hasher.verify(PASSWORD_1, active.get().passwordHash()));
  }

  @Test
  void rejectsDuplicateEmailOrUsername() {
    service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertThrows(
        IllegalArgumentException.class,
        () -> service.create(ALICE_EMAIL, new Username("bob"), PASSWORD_1));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.create(new Email("bob@example.com"), ALICE_USERNAME, PASSWORD_1));
  }

  @Test
  void rejectsPasswordsOutsideLengthBounds() {
    assertThrows(
        IllegalArgumentException.class, () -> service.create(ALICE_EMAIL, ALICE_USERNAME, "short"));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.create(ALICE_EMAIL, ALICE_USERNAME, "a".repeat(129)));
  }

  @Test
  void getsAccountByIdOrEmptyWhenMissing() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertEquals(Optional.of(created), service.getById(created.id()));
    assertTrue(service.getById(UUID.randomUUID()).isEmpty());
  }

  @Test
  void authenticatesByEmailOrUsername() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertEquals(
        Optional.of(created),
        service.authenticate(LoginIdentifier.parse("alice@example.com"), PASSWORD_1));
    assertEquals(
        Optional.of(created), service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1));
  }

  @Test
  void rejectsWrongPassword() {
    service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertTrue(
        service.authenticate(LoginIdentifier.parse("alice"), "wrong-password-123").isEmpty());
  }

  @Test
  void rejectsMissingOrDisabledAccountWithTimingEqualization() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    int beforeMissing = hasher.verifyCalls;
    assertTrue(service.authenticate(LoginIdentifier.parse("nobody"), PASSWORD_1).isEmpty());
    assertEquals(beforeMissing + 1, hasher.verifyCalls);

    service.disable(created.id());
    int beforeDisabled = hasher.verifyCalls;
    assertTrue(service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1).isEmpty());
    assertEquals(beforeDisabled + 1, hasher.verifyCalls);
  }

  @Test
  void disablesAndReEnablesAccount() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    Account disabled = service.disable(created.id());
    assertFalse(disabled.enabled());
    assertFalse(service.getById(created.id()).orElseThrow().enabled());

    Account enabled = service.enable(created.id());
    assertTrue(enabled.enabled());
    assertTrue(service.getById(created.id()).orElseThrow().enabled());
  }

  @Test
  void statusChangeRejectsUnknownAccount() {
    UUID unknown = UUID.randomUUID();

    assertThrows(IllegalArgumentException.class, () -> service.disable(unknown));
    assertThrows(IllegalArgumentException.class, () -> service.enable(unknown));
  }

  @Test
  void changesPasswordRevokesPreviousAndBlocksReuse() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    clock.advance(Duration.ofMinutes(5));

    service.changePassword(created.id(), PASSWORD_1, PASSWORD_2);

    assertTrue(service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1).isEmpty());
    assertEquals(
        Optional.of(created), service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_2));

    List<PasswordCredential> recent = credentials.findRecentByAccountId(created.id(), 5);
    assertEquals(2, recent.size());
    assertTrue(recent.get(0).isActive());
    assertFalse(recent.get(1).isActive());

    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), PASSWORD_2, PASSWORD_1));
  }

  @Test
  void changePasswordRejectsWrongCurrentPasswordDisabledOrUnknownAccount() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), "wrong-current-password", PASSWORD_2));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), PASSWORD_1, "short"));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(UUID.randomUUID(), PASSWORD_1, PASSWORD_2));

    service.disable(created.id());
    assertThrows(
        IllegalStateException.class,
        () -> service.changePassword(created.id(), PASSWORD_1, PASSWORD_2));
  }

  @Test
  void rejectsReuseOfLastFivePasswordsAndAllowsSixthOldest() {
    Account created = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    String[] passwords = {
      PASSWORD_1,
      PASSWORD_2,
      "third-password-value",
      "fourth-password-value",
      "fifth-password-value",
      "sixth-password-value"
    };

    for (int i = 1; i <= 4; i++) {
      clock.advance(Duration.ofMinutes(1));
      service.changePassword(created.id(), passwords[i - 1], passwords[i]);
    }

    // Active credential is passwords[4]; last 5 are passwords[0..4].
    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), passwords[4], passwords[0]));
    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), passwords[4], passwords[4]));

    clock.advance(Duration.ofMinutes(1));
    service.changePassword(created.id(), passwords[4], passwords[5]);

    // Last 5 are now passwords[1..5], so passwords[1] is rejected and passwords[0] is allowed.
    assertThrows(
        IllegalArgumentException.class,
        () -> service.changePassword(created.id(), passwords[5], passwords[1]));

    clock.advance(Duration.ofMinutes(1));
    service.changePassword(created.id(), passwords[5], passwords[0]);
    assertEquals(
        Optional.of(created), service.authenticate(LoginIdentifier.parse("alice"), passwords[0]));
  }

  @Test
  void missingActiveCredentialIsRejectedInChangePasswordAndTimingEqualizedInAuthenticate() {
    Account noPassword =
        accounts.insert(new Account(UUID.randomUUID(), ALICE_EMAIL, ALICE_USERNAME, true, NOW));

    int beforeAuth = hasher.verifyCalls;
    assertTrue(service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1).isEmpty());
    assertEquals(beforeAuth + 1, hasher.verifyCalls);

    assertThrows(
        IllegalStateException.class,
        () -> service.changePassword(noPassword.id(), PASSWORD_1, PASSWORD_2));
    assertTrue(credentials.findActiveByAccountId(noPassword.id()).isEmpty());
  }

  @Test
  void createAndAuthenticateDoNotRequireAuthorization() {
    AccountService deniedService = serviceWith(Authorizer.denyAll());

    Account created = deniedService.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    assertEquals(
        Optional.of(created),
        deniedService.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1));
  }

  @Test
  void getByIdAllowsSelfWithoutOpenFgaAndRequiresReadScopeAndPermissionForOthers() {
    Account alice = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID operatorId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();

    AccountService asAliceRead =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(alice.id(), IdentityScope.ACCOUNT_READ)), fga));
    assertEquals(Optional.of(alice), asAliceRead.getById(alice.id()));
    assertEquals(0, fga.checks.size());

    AccountService asAnonymous = serviceWith(new DefaultAuthorizer(CurrentCaller.anonymous(), fga));
    assertThrows(UnauthorizedException.class, () -> asAnonymous.getById(alice.id()));

    AccountService asOperatorNoScope =
        serviceWith(new DefaultAuthorizer(CurrentCaller.fixed(Caller.user(operatorId)), fga));
    assertThrows(ForbiddenException.class, () -> asOperatorNoScope.getById(alice.id()));
    assertEquals(0, fga.checks.size());

    AccountService asOperatorReadScope =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(operatorId, IdentityScope.ACCOUNT_READ)), fga));
    assertThrows(ForbiddenException.class, () -> asOperatorReadScope.getById(alice.id()));
    assertEquals(1, fga.checks.size());

    fga.grant(
        FgaTuple.of(FgaSubject.user(operatorId), PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL));
    assertEquals(Optional.of(alice), asOperatorReadScope.getById(alice.id()));
    assertEquals(2, fga.checks.size());
  }

  @Test
  void enableAndDisableRequireWriteScopeAndSetStatusPermissionBeforeAccountLookup() {
    Account alice = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID operatorId = UUID.randomUUID();
    UUID unknownAccountId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();

    // Anonymous fails with 401 before touching persistence or OpenFGA.
    AccountService asAnonymous = serviceWith(new DefaultAuthorizer(CurrentCaller.anonymous(), fga));
    assertThrows(UnauthorizedException.class, () -> asAnonymous.disable(unknownAccountId));
    assertThrows(UnauthorizedException.class, () -> asAnonymous.enable(unknownAccountId));
    assertEquals(0, fga.checks.size());

    // OpenFGA permission alone without account:write scope fails with 403 before DB or OpenFGA.
    fga.grant(
        FgaTuple.of(
            FgaSubject.user(operatorId), PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL));
    AccountService asReadOnlyOperator =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(operatorId, IdentityScope.ACCOUNT_READ)), fga));
    assertThrows(ForbiddenException.class, () -> asReadOnlyOperator.disable(alice.id()));
    assertThrows(ForbiddenException.class, () -> asReadOnlyOperator.enable(unknownAccountId));
    assertTrue(accounts.findById(alice.id()).orElseThrow().enabled());
    assertEquals(0, fga.checks.size());

    // Scope alone without OpenFGA permission fails with 403 even for an unknown account ID.
    UUID unprivilegedId = UUID.randomUUID();
    AccountService asUnprivilegedWrite =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(unprivilegedId, IdentityScope.ACCOUNT_WRITE)),
                fga));
    assertThrows(ForbiddenException.class, () -> asUnprivilegedWrite.disable(unknownAccountId));
    assertThrows(ForbiddenException.class, () -> asUnprivilegedWrite.enable(unknownAccountId));
    assertTrue(accounts.findById(alice.id()).orElseThrow().enabled());

    // Both scope and permission allow disable and enable.
    AccountService asOperatorWrite =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(operatorId, IdentityScope.ACCOUNT_WRITE)), fga));
    assertFalse(asOperatorWrite.disable(alice.id()).enabled());
    assertTrue(asOperatorWrite.enable(alice.id()).enabled());
  }

  @Test
  void changePasswordRequiresSelfAndWriteScopeBeforeValidationAndWithoutCallingOpenFga() {
    Account alice = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID otherUserId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();

    // Anonymous caller rejected with 401 even if newPassword violates length rules.
    AccountService asAnonymous = serviceWith(new DefaultAuthorizer(CurrentCaller.anonymous(), fga));
    assertThrows(
        UnauthorizedException.class,
        () -> asAnonymous.changePassword(alice.id(), PASSWORD_1, "short"));

    // Read-only token cannot change even its own owner's password.
    AccountService asAliceReadOnly =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(alice.id(), IdentityScope.ACCOUNT_READ)), fga));
    assertThrows(
        ForbiddenException.class,
        () -> asAliceReadOnly.changePassword(alice.id(), PASSWORD_1, PASSWORD_2));

    // Another user with write scope cannot change Alice's password (even with short newPassword).
    AccountService asOtherWrite =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(otherUserId, IdentityScope.ACCOUNT_WRITE)), fga));
    assertThrows(
        ForbiddenException.class,
        () -> asOtherWrite.changePassword(alice.id(), PASSWORD_1, "short"));

    // Alice with account:write succeeds without touching OpenFGA.
    AccountService asAliceWrite =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(Caller.user(alice.id(), IdentityScope.ACCOUNT_WRITE)), fga));
    asAliceWrite.changePassword(alice.id(), PASSWORD_1, PASSWORD_2);
    assertEquals(
        Optional.of(alice), service.authenticate(LoginIdentifier.parse("alice"), PASSWORD_2));
    assertEquals(0, fga.checks.size());
  }

  @Test
  void failsClosedWhenOpenFgaIsUnavailable() {
    Account alice = service.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID operatorId = UUID.randomUUID();
    FakeFgaClient fga = new FakeFgaClient();
    fga.unavailable = true;

    AccountService asOperator =
        serviceWith(
            new DefaultAuthorizer(
                CurrentCaller.fixed(
                    Caller.user(
                        operatorId, IdentityScope.ACCOUNT_READ, IdentityScope.ACCOUNT_WRITE)),
                fga));

    assertThrows(FgaUnavailableException.class, () -> asOperator.getById(alice.id()));
    assertThrows(FgaUnavailableException.class, () -> asOperator.disable(alice.id()));
    assertThrows(FgaUnavailableException.class, () -> asOperator.enable(alice.id()));
    assertTrue(accounts.findById(alice.id()).orElseThrow().enabled());
  }

  private AccountService serviceWith(Authorizer authorizer) {
    return new AccountService(
        UUID::randomUUID, accounts, credentials, hasher, clock, new TestAuditScope(), authorizer);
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

  private static final class InMemoryAccounts implements AccountPersistencePort {
    private final Map<UUID, Account> byId = new LinkedHashMap<>();

    @Override
    public Account insert(Account account) {
      byId.put(account.id(), account);
      return account;
    }

    @Override
    public Account update(Account account) {
      byId.put(account.id(), account);
      return account;
    }

    @Override
    public Optional<Account> findById(UUID id) {
      return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Optional<Account> findByUsername(Username username) {
      return byId.values().stream().filter(a -> a.username().equals(username)).findFirst();
    }

    @Override
    public Optional<Account> findByEmail(Email email) {
      return byId.values().stream().filter(a -> a.email().equals(email)).findFirst();
    }
  }

  private static final class InMemoryPasswordCredentials
      implements PasswordCredentialPersistencePort {
    private final Map<UUID, PasswordCredential> byId = new LinkedHashMap<>();

    @Override
    public PasswordCredential insert(PasswordCredential credential) {
      byId.put(credential.id(), credential);
      return credential;
    }

    @Override
    public PasswordCredential update(PasswordCredential credential) {
      if (!byId.containsKey(credential.id())) {
        throw new IllegalStateException("No stored credential with ID " + credential.id());
      }
      byId.put(credential.id(), credential);
      return credential;
    }

    @Override
    public Optional<PasswordCredential> findActiveByAccountId(UUID accountId) {
      return byId.values().stream()
          .filter(c -> c.accountId().equals(accountId) && c.isActive())
          .findFirst();
    }

    @Override
    public List<PasswordCredential> findRecentByAccountId(UUID accountId, int limit) {
      List<PasswordCredential> matching = new ArrayList<>();
      for (PasswordCredential c : byId.values()) {
        if (c.accountId().equals(accountId)) {
          matching.add(c);
        }
      }
      matching.sort(Comparator.comparing(PasswordCredential::createdAt).reversed());
      return matching.stream().limit(limit).toList();
    }
  }

  private static final class CountingFakeHasher implements PasswordHasherPort {
    int verifyCalls;

    @Override
    public PasswordHash hash(String password) {
      return new PasswordHash("fake-hash:" + password);
    }

    @Override
    public boolean verify(String password, PasswordHash hash) {
      verifyCalls++;
      return hash.value().equals("fake-hash:" + password);
    }
  }
}
