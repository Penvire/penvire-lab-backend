package com.penvire.lab.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.model.FgaSubject;
import com.penvire.lab.fga.model.FgaTuple;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import com.penvire.lab.identity.adapter.out.persistence.entity.account.AccountEntityRepository;
import com.penvire.lab.identity.adapter.out.persistence.entity.account.PasswordCredentialEntity;
import com.penvire.lab.identity.adapter.out.persistence.entity.account.PasswordCredentialEntityRepository;
import com.penvire.lab.identity.application.port.in.account.AuthenticateAccountUseCase;
import com.penvire.lab.identity.application.port.in.account.ChangeAccountStatusUseCase;
import com.penvire.lab.identity.application.port.in.account.ChangePasswordUseCase;
import com.penvire.lab.identity.application.port.in.account.CreateAccountUseCase;
import com.penvire.lab.identity.application.port.in.account.GetAccountUseCase;
import com.penvire.lab.identity.domain.account.Account;
import com.penvire.lab.identity.domain.account.Email;
import com.penvire.lab.identity.domain.account.LoginIdentifier;
import com.penvire.lab.identity.domain.account.Username;
import com.penvire.lab.security.authorization.CurrentCaller;
import dev.penvire.lab.identity.events.v1.AuditChange;
import dev.penvire.lab.identity.events.v1.AuditOutcome;
import dev.penvire.lab.identity.events.v1.AuditRecorded;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.security.identity.CurrentIdentityAssociation;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * End-to-end account lifecycle through Quarkus CDI, transactions, real Argon2id hashing, OpenFGA +
 * scope authorization, audit outbox recording, and PostgreSQL constraints.
 */
@QuarkusTest
@QuarkusTestResource(value = IdentityOpenFgaTestResource.class, restrictToAnnotatedClass = true)
class AccountEndToEndTest {

  private static final Email ALICE_EMAIL = new Email("alice@example.com");
  private static final Username ALICE_USERNAME = new Username("alice");
  private static final String PASSWORD_1 = "correct-horse-battery-staple";
  private static final String PASSWORD_2 = "tr0ub4dor-and-three-more";
  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");

  private final List<FgaTuple> grantedTuples = new ArrayList<>();

  @Inject CreateAccountUseCase createAccount;
  @Inject AuthenticateAccountUseCase authenticateAccount;
  @Inject GetAccountUseCase getAccount;
  @Inject ChangePasswordUseCase changePassword;
  @Inject ChangeAccountStatusUseCase changeAccountStatus;
  @Inject AccountEntityRepository accountEntities;
  @Inject PasswordCredentialEntityRepository credentialEntities;
  @Inject RecordedIdentityAudits audits;
  @Inject FgaClient fga;
  @Inject CurrentIdentityAssociation identityAssociation;

  @BeforeEach
  @AfterEach
  void resetState() {
    if (!grantedTuples.isEmpty()) {
      fga.delete(List.copyOf(grantedTuples));
      grantedTuples.clear();
    }
    audits.clear();
    QuarkusTransaction.requiringNew()
        .run(() -> {
          credentialEntities.deleteAll();
          accountEntities.deleteAll();
        });
  }

  @Test
  @ActivateRequestContext
  void createsAccountStoresArgon2idHashAuthenticatesAndRecordsAudit() {
    Account created = createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    asUser(created.id(), "account:read");
    assertEquals(Optional.of(created), getAccount.getById(created.id()));

    List<PasswordCredentialEntity> stored =
        QuarkusTransaction.requiringNew().call(() -> credentialEntities.listAll());
    assertEquals(1, stored.size());
    assertTrue(stored.getFirst().getPasswordHash().startsWith("$argon2id$v=19$"));
    assertNotEquals(PASSWORD_1, stored.getFirst().getPasswordHash());

    assertEquals(
        Optional.of(created),
        authenticateAccount.authenticate(LoginIdentifier.parse("alice@example.com"), PASSWORD_1));
    assertEquals(
        Optional.of(created),
        authenticateAccount.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1));
    assertTrue(
        authenticateAccount
            .authenticate(LoginIdentifier.parse("alice"), "wrong-password-123")
            .isEmpty());

    List<RecordedIdentityAudits.Row> createdAudits = audits.ofAction("identity.account.create");
    assertEquals(1, createdAudits.size());
    AuditRecorded event = createdAudits.getFirst().event();
    assertEquals(AuditOutcome.SUCCESS, event.getOutcome());
    assertEquals("account", event.getTargetType().toString());
    assertEquals(created.id().toString(), event.getTargetId().toString());

    AuditChange enabledChange = requireChange(event, "enabled");
    assertEquals("true", enabledChange.getNewValue().toString());
    AuditChange emailChange = requireChange(event, "email.value");
    assertNull(emailChange.getOldValue());
    assertNull(emailChange.getNewValue());
    AuditChange usernameChange = requireChange(event, "username.value");
    assertNull(usernameChange.getOldValue());
    assertNull(usernameChange.getNewValue());
  }

  @Test
  void enforcesUniqueEmailAndUsername() {
    createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);

    assertThrows(
        IllegalArgumentException.class,
        () -> createAccount.create(ALICE_EMAIL, new Username("bob"), PASSWORD_1));
    assertThrows(
        IllegalArgumentException.class,
        () -> createAccount.create(new Email("bob@example.com"), ALICE_USERNAME, PASSWORD_1));

    long count = QuarkusTransaction.requiringNew().call(() -> accountEntities.count());
    assertEquals(1, count);
    assertEquals(1, audits.ofAction("identity.account.create").size());
  }

  @Test
  @ActivateRequestContext
  void disablingAccountPersistsBlocksAuthRecordsAuditUntilReEnabled() {
    Account created = createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID operatorId = UUID.randomUUID();
    grant(operatorId, PlatformPermission.ACCOUNT_SET_STATUS);
    grant(operatorId, PlatformPermission.ACCOUNT_READ);
    asUser(operatorId, "account:read account:write");

    Account disabled = changeAccountStatus.disable(created.id());
    assertFalse(disabled.enabled());
    assertFalse(getAccount.getById(created.id()).orElseThrow().enabled());
    assertTrue(
        authenticateAccount.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1).isEmpty());

    AuditRecorded disableEvent = audits.ofAction("identity.account.disable").getFirst().event();
    assertEquals(AuditOutcome.SUCCESS, disableEvent.getOutcome());
    assertEquals(created.id().toString(), disableEvent.getTargetId().toString());
    AuditChange disableEnabled = requireChange(disableEvent, "enabled");
    assertEquals("true", disableEnabled.getOldValue().toString());
    assertEquals("false", disableEnabled.getNewValue().toString());

    Account enabled = changeAccountStatus.enable(created.id());
    assertTrue(enabled.enabled());
    assertTrue(getAccount.getById(created.id()).orElseThrow().enabled());
    assertEquals(
        Optional.of(enabled),
        authenticateAccount.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1));

    AuditRecorded enableEvent = audits.ofAction("identity.account.enable").getFirst().event();
    assertEquals(AuditOutcome.SUCCESS, enableEvent.getOutcome());
    assertEquals(created.id().toString(), enableEvent.getTargetId().toString());
    AuditChange enableEnabled = requireChange(enableEvent, "enabled");
    assertEquals("false", enableEnabled.getOldValue().toString());
    assertEquals("true", enableEnabled.getNewValue().toString());
  }

  @Test
  @ActivateRequestContext
  void changingPasswordRevokesPreviousRecordsAuditAndBlocksReuse() {
    Account created = createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    asUser(created.id(), "account:write");

    changePassword.changePassword(created.id(), PASSWORD_1, PASSWORD_2);

    assertTrue(
        authenticateAccount.authenticate(LoginIdentifier.parse("alice"), PASSWORD_1).isEmpty());
    assertEquals(
        Optional.of(created),
        authenticateAccount.authenticate(LoginIdentifier.parse("alice"), PASSWORD_2));

    List<PasswordCredentialEntity> stored =
        QuarkusTransaction.requiringNew()
            .call(() ->
                credentialEntities
                    .find("accountId = ?1 order by createdAt desc", created.id())
                    .list());
    assertEquals(2, stored.size());
    assertEquals(1, stored.stream().filter(c -> c.getRevokedAt() == null).count());
    assertEquals(1, stored.stream().filter(c -> c.getRevokedAt() != null).count());

    List<RecordedIdentityAudits.Row> passwordAudits =
        audits.ofAction("identity.account.change-password");
    assertEquals(1, passwordAudits.size());
    AuditRecorded passwordEvent = passwordAudits.getFirst().event();
    assertEquals(AuditOutcome.SUCCESS, passwordEvent.getOutcome());
    assertEquals("account", passwordEvent.getTargetType().toString());
    assertEquals(created.id().toString(), passwordEvent.getTargetId().toString());
    assertTrue(passwordEvent.getChanges().isEmpty());

    assertThrows(
        IllegalArgumentException.class,
        () -> changePassword.changePassword(created.id(), PASSWORD_2, PASSWORD_1));
  }

  @Test
  @ActivateRequestContext
  void enforcesOpenFgaPermissionsAndScopesAndAuditsDeniedStatusChanges() {
    Account alice = createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID adminId = UUID.randomUUID();
    UUID unprivilegedId = UUID.randomUUID();
    grant(adminId, PlatformPermission.ADMIN);

    // Anonymous caller -> 401 and DENIED audit with targetId.
    asAnonymous();
    assertThrows(UnauthorizedException.class, () -> changeAccountStatus.disable(alice.id()));

    // OpenFGA admin with read-only token scope -> 403 and DENIED audit with targetId.
    asUser(adminId, "account:read");
    assertThrows(ForbiddenException.class, () -> changeAccountStatus.disable(alice.id()));

    // Caller with account:write scope but no OpenFGA grant -> 403 and DENIED audit with targetId.
    asUser(unprivilegedId, "account:write");
    assertThrows(ForbiddenException.class, () -> changeAccountStatus.disable(alice.id()));
    assertThrows(ForbiddenException.class, () -> changeAccountStatus.enable(alice.id()));

    List<RecordedIdentityAudits.Row> disableAudits = audits.ofAction("identity.account.disable");
    assertEquals(3, disableAudits.size());
    for (RecordedIdentityAudits.Row row : disableAudits) {
      assertEquals(AuditOutcome.DENIED, row.event().getOutcome());
      assertEquals(alice.id().toString(), row.event().getTargetId().toString());
    }

    List<RecordedIdentityAudits.Row> enableAudits = audits.ofAction("identity.account.enable");
    assertEquals(1, enableAudits.size());
    assertEquals(AuditOutcome.DENIED, enableAudits.getFirst().event().getOutcome());
    assertEquals(alice.id().toString(), enableAudits.getFirst().event().getTargetId().toString());

    // Account stayed enabled throughout.
    asUser(adminId, "account:read");
    assertTrue(getAccount.getById(alice.id()).orElseThrow().enabled());
  }

  @Test
  @ActivateRequestContext
  void enforcesReadPermissionAndSelfPasswordChangeScopesEndToEnd() {
    Account alice = createAccount.create(ALICE_EMAIL, ALICE_USERNAME, PASSWORD_1);
    UUID strangerId = UUID.randomUUID();
    UUID readerId = UUID.randomUUID();
    grant(readerId, PlatformPermission.ACCOUNT_READ);

    // Stranger with account:read cannot read Alice's account.
    asUser(strangerId, "account:read");
    assertThrows(ForbiddenException.class, () -> getAccount.getById(alice.id()));

    // Operator with account:read scope AND OpenFGA account_read permission can read Alice.
    asUser(readerId, "account:read");
    assertEquals(Optional.of(alice), getAccount.getById(alice.id()));

    // Alice with read-only token cannot change her own password.
    asUser(alice.id(), "account:read");
    assertThrows(
        ForbiddenException.class,
        () -> changePassword.changePassword(alice.id(), PASSWORD_1, PASSWORD_2));

    // Another user with account:write cannot change Alice's password.
    asUser(strangerId, "account:write");
    assertThrows(
        ForbiddenException.class,
        () -> changePassword.changePassword(alice.id(), PASSWORD_1, PASSWORD_2));

    List<RecordedIdentityAudits.Row> passwordAudits =
        audits.ofAction("identity.account.change-password");
    assertEquals(2, passwordAudits.size());
    for (RecordedIdentityAudits.Row row : passwordAudits) {
      assertEquals(AuditOutcome.DENIED, row.event().getOutcome());
      assertEquals(alice.id().toString(), row.event().getTargetId().toString());
    }
  }

  private void grant(UUID userId, PlatformPermission permission) {
    FgaTuple tuple = FgaTuple.of(FgaSubject.user(userId), permission, PLATFORM_GLOBAL);
    fga.write(tuple);
    grantedTuples.add(tuple);
  }

  private void asUser(UUID userId, String scopes) {
    identityAssociation.setIdentity(
        QuarkusSecurityIdentity.builder()
            .setPrincipal(() -> userId.toString())
            .addAttribute(CurrentCaller.SCOPES_ATTRIBUTE, scopes)
            .build());
  }

  private void asAnonymous() {
    identityAssociation.setIdentity(QuarkusSecurityIdentity.builder().setAnonymous(true).build());
  }

  private static AuditChange requireChange(AuditRecorded event, String path) {
    AuditChange found =
        event.getChanges().stream()
            .filter(c -> c.getFieldPath().toString().equals(path))
            .findFirst()
            .orElse(null);
    assertNotNull(found, () -> "Missing audit change for path " + path);
    return found;
  }
}
