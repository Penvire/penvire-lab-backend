package com.penvire.lab.audit;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.audit.RecordedAudits.Row;
import dev.penvire.lab.widget.events.v1.AuditActorType;
import dev.penvire.lab.widget.events.v1.AuditOutcome;
import dev.penvire.lab.widget.events.v1.AuditRecorded;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class AuditedTest {

  @Inject WidgetService widgets;

  @Inject AuditScope audit;

  @Inject RecordedAudits recorded;

  @Inject StubAuditCallerProvider callerProvider;

  @AfterEach
  void resetCallerProvider() {
    callerProvider.clear();
  }

  @Test
  void recordsASuccessWithTheWidgetsTopicTypeAndTarget() {
    UUID id = UUID.randomUUID();

    widgets.create(id);

    Row row = single(id.toString());
    assertEquals("widget.audit", row.topic());
    assertEquals("dev.penvire.lab.widget.audit-recorded.v1", row.type());
    assertNull(row.tenantId());
    AuditRecorded event = row.event();
    assertEquals("widget.widget.create", event.getAction().toString());
    assertEquals(AuditOutcome.SUCCESS, event.getOutcome());
    assertEquals("widget", event.getTargetType().toString());
    assertEquals(id.toString(), String.valueOf(event.getTargetId()));
    assertNull(event.getReason());
    assertTrue(event.getChanges().isEmpty());
    assertTrue(recorded.widgetExists(id));
  }

  @Test
  void recordsASuccessInTheActionsTransaction() {
    UUID id = UUID.randomUUID();

    assertThrows(
        IllegalStateException.class,
        () ->
            QuarkusTransaction.requiringNew()
                .run(() -> {
                  widgets.create(id);
                  throw new IllegalStateException("caller failed after return");
                }));

    assertFalse(recorded.widgetExists(id));
    assertTrue(recorded.withSubject(id.toString()).isEmpty());
  }

  @Test
  void recordsAFailureAfterTheChangeRolledBack() {
    UUID id = UUID.randomUUID();
    IllegalStateException failure = new IllegalStateException("database password is hunter2");

    IllegalStateException thrown =
        assertThrows(IllegalStateException.class, () -> widgets.createAndFail(id, failure));

    assertSame(failure, thrown);
    assertFalse(recorded.widgetExists(id));
    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditOutcome.FAILED, event.getOutcome());
    assertEquals("error", String.valueOf(event.getReason()));
    assertFalse(event.toString().contains("hunter2"));
  }

  @Test
  void recordsARefusalWithItsReasonButNotItsMessage() {
    UUID id = UUID.randomUUID();

    assertThrows(
        WidgetRefusedException.class,
        () -> widgets.createAndFail(id, new WidgetRefusedException("widget_limit_reached")));

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditOutcome.DENIED, event.getOutcome());
    assertEquals("widget_limit_reached", String.valueOf(event.getReason()));
    assertFalse(event.toString().contains("s3cr3t"));
  }

  @Test
  void recordsAFailureWithItsReason() {
    UUID id = UUID.randomUUID();

    assertThrows(
        WidgetUnavailableException.class,
        () -> widgets.createAndFail(id, new WidgetUnavailableException()));

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditOutcome.FAILED, event.getOutcome());
    assertEquals("widget_store_unavailable", String.valueOf(event.getReason()));
  }

  @Test
  void failsAnActionThatCannotRecordWithoutATransaction() {
    UUID id = UUID.randomUUID();

    assertThrows(RuntimeException.class, () -> widgets.readWithoutTransaction(id));
  }

  @Test
  void failsAndRollsBackAnActionOfAnotherService() {
    UUID id = UUID.randomUUID();

    assertThrows(RuntimeException.class, () -> widgets.createWithForeignAction(id));

    assertFalse(recorded.widgetExists(id));
  }

  @Test
  void failsAndRollsBackAnActionNotNamedServiceResourceVerb() {
    UUID id = UUID.randomUUID();

    assertThrows(RuntimeException.class, () -> widgets.createWithMalformedAction(id));

    assertFalse(recorded.widgetExists(id));
  }

  @Test
  void recordsTheServiceItselfOutsideAnHttpRequest() {
    UUID id = UUID.randomUUID();

    widgets.create(id);

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditActorType.SYSTEM, event.getActorType());
    assertNull(event.getActorId());
    assertNull(event.getClientId());
  }

  @Test
  @TestSecurity(user = "alice")
  void recordsTheAuthenticatedCallerAsUser() {
    UUID id = UUID.randomUUID();

    widgets.create(id);

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditActorType.USER, event.getActorType());
    assertEquals("alice", String.valueOf(event.getActorId()));
  }

  @Test
  void recordsAnUnauthenticatedHttpCallerAsAnonymous() {
    UUID id = UUID.randomUUID();

    given().post("/widgets/{id}", id).then().statusCode(204);

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditActorType.ANONYMOUS, event.getActorType());
    assertNull(event.getActorId());
  }

  @Test
  @TestSecurity(user = "alice")
  void recordsFullActorAttributionAndTenantScope() {
    UUID asServiceAccount = UUID.randomUUID();
    UUID asUser = UUID.randomUUID();
    UUID asInternalService = UUID.randomUUID();

    widgets.createAs(
        asServiceAccount,
        AuditActor.serviceAccount("sa_01")
            .withCredential("federated", "tr_01_v2")
            .withProvenance("prov_abc")
            .withJti("jti_sa"),
        "tenant-acme");
    widgets.createAs(
        asUser,
        AuditActor.user("usr_01", "penvire-bff")
            .withCredential("idp", "sess_42")
            .withIdpAlias("acme-okta")
            .withJti("jti_usr")
            .withExecutor("reports-worker"),
        "tenant-acme");
    widgets.createAs(
        asInternalService,
        AuditActor.internalService("penvire-engagement").withCredential("idp", null));

    Row saRow = single(asServiceAccount.toString());
    assertEquals("tenant-acme", saRow.tenantId());
    AuditRecorded sa = saRow.event();
    assertEquals(AuditActorType.SERVICE_ACCOUNT, sa.getActorType());
    assertEquals("sa_01", String.valueOf(sa.getActorId()));
    assertNull(sa.getClientId());
    assertEquals("federated", String.valueOf(sa.getCredType()));
    assertEquals("tr_01_v2", String.valueOf(sa.getCredId()));
    assertEquals("prov_abc", String.valueOf(sa.getProv()));
    assertNull(sa.getIdpAlias());
    assertEquals("jti_sa", String.valueOf(sa.getJti()));

    Row userRow = single(asUser.toString());
    assertEquals("tenant-acme", userRow.tenantId());
    AuditRecorded user = userRow.event();
    assertEquals(AuditActorType.USER, user.getActorType());
    assertEquals("usr_01", String.valueOf(user.getActorId()));
    assertEquals("penvire-bff", String.valueOf(user.getClientId()));
    assertEquals("idp", String.valueOf(user.getCredType()));
    assertEquals("sess_42", String.valueOf(user.getCredId()));
    assertNull(user.getProv());
    assertEquals("acme-okta", String.valueOf(user.getIdpAlias()));
    assertEquals("jti_usr", String.valueOf(user.getJti()));
    assertEquals("reports-worker", String.valueOf(user.getExecutorId()));

    Row svcRow = single(asInternalService.toString());
    assertNull(svcRow.tenantId());
    assertEquals(AuditActorType.INTERNAL_SERVICE, svcRow.event().getActorType());
    assertEquals("penvire-engagement", String.valueOf(svcRow.event().getActorId()));
  }

  @Test
  void usesAuditCallerProviderWhenPresentAndAllowsPerCallOverride() {
    AuditActor providedActor =
        AuditActor.user("usr_99", "penvire-cli").withCredential("api", "tok_01").withJti("jti_cli");
    callerProvider.set(providedActor, "tenant-provided");

    UUID defaultId = UUID.randomUUID();
    UUID overriddenId = UUID.randomUUID();

    given().post("/widgets/{id}", defaultId).then().statusCode(204);
    widgets.createInTenant(overriddenId, "tenant-explicit");

    Row providedRow = single(defaultId.toString());
    assertEquals("tenant-provided", providedRow.tenantId());
    assertEquals(AuditActorType.USER, providedRow.event().getActorType());
    assertEquals("usr_99", String.valueOf(providedRow.event().getActorId()));
    assertEquals("penvire-cli", String.valueOf(providedRow.event().getClientId()));
    assertEquals("api", String.valueOf(providedRow.event().getCredType()));
    assertEquals("tok_01", String.valueOf(providedRow.event().getCredId()));
    assertEquals("jti_cli", String.valueOf(providedRow.event().getJti()));

    Row overriddenRow = single(overriddenId.toString());
    assertEquals("tenant-explicit", overriddenRow.tenantId());
  }

  @Test
  void preservesTenantIdEvenWhenKeyedByEventId() {
    assertThrows(
        WidgetRefusedException.class,
        () ->
            widgets.refuseBeforeCreatingInTenant(
                "tenant-isolated", new WidgetRefusedException("tenant_suspended")));

    Row row = recorded.ofAction("widget.widget.create").getLast();
    assertEquals(row.id().toString(), row.subject());
    assertEquals("tenant-isolated", row.tenantId());
    assertEquals("tenant_suspended", String.valueOf(row.event().getReason()));
  }

  @Test
  void recordsANestedActionWithItsOwnTarget() {
    UUID id = UUID.randomUUID();
    UUID partId = UUID.randomUUID();

    widgets.createWithPart(id, partId);

    AuditRecorded widget = single(id.toString()).event();
    assertEquals("widget.widget.create", widget.getAction().toString());
    AuditRecorded part = single(partId.toString()).event();
    assertEquals("widget.part.attach", part.getAction().toString());
    assertEquals("part", part.getTargetType().toString());
  }

  @Test
  @TestSecurity(user = "alice")
  void keysAnEventWithoutTargetByItsActor() {
    assertThrows(
        WidgetRefusedException.class,
        () -> widgets.refuseBeforeCreating(new WidgetRefusedException("widget_limit_reached")));

    List<Row> rows = recorded.withSubject("alice");
    assertFalse(rows.isEmpty());
    assertNull(rows.getLast().event().getTargetId());
  }

  @Test
  void keysAnEventWithoutTargetOrActorByItsOwnId() {
    given().post("/widgets/refused").then().statusCode(500);

    Row row = recorded.ofAction("widget.widget.create").getLast();
    assertEquals(AuditOutcome.DENIED, row.event().getOutcome());
    assertEquals(AuditActorType.ANONYMOUS, row.event().getActorType());
    assertEquals("invalid_client", String.valueOf(row.event().getReason()));
    assertEquals(row.id().toString(), row.subject());
  }

  @Test
  void recordsARefusalOfASubclassOfAListedException() {
    UUID id = UUID.randomUUID();

    assertThrows(
        WidgetLimitReachedException.class,
        () -> widgets.createAndFail(id, new WidgetLimitReachedException()));

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditOutcome.DENIED, event.getOutcome());
    assertEquals("widget_limit_reached", String.valueOf(event.getReason()));
  }

  @Test
  void recordsNoErrorWhenTheActionListsNoExceptions() {
    UUID id = UUID.randomUUID();
    IllegalStateException failure = new IllegalStateException("left to logs and traces");

    IllegalStateException thrown =
        assertThrows(
            IllegalStateException.class, () -> widgets.createAndFailWithDefaults(id, failure));

    assertSame(failure, thrown);
    assertFalse(recorded.widgetExists(id));
    assertTrue(recorded.withSubject(id.toString()).isEmpty());
  }

  @Test
  void recordsNoUnlistedRefusalWhenTheActionListsNoExceptions() {
    UUID id = UUID.randomUUID();

    assertThrows(
        WidgetRefusedException.class,
        () -> widgets.createAndFailWithDefaults(id, new WidgetRefusedException("widget_locked")));

    assertTrue(recorded.withSubject(id.toString()).isEmpty());
  }

  @Test
  @TestSecurity(user = "alice", roles = "member")
  void recordsACallerWithoutPermissionAsDeniedByDefault() {
    UUID id = UUID.randomUUID();

    assertThrows(ForbiddenException.class, () -> widgets.deleteAsAdminWithDefaults(id));

    AuditRecorded event = recorded.withSubject("alice").getLast().event();
    assertEquals("widget.widget.delete", event.getAction().toString());
    assertEquals(AuditOutcome.DENIED, event.getOutcome());
  }

  @Test
  void recordsAnUnauthenticatedCallerAsDeniedByDefault() {
    UUID id = UUID.randomUUID();

    assertThrows(UnauthorizedException.class, () -> widgets.deleteAsAdminWithDefaults(id));

    List<Row> rows = recorded.ofAction("widget.widget.delete");
    assertFalse(rows.isEmpty());
    assertEquals(AuditOutcome.DENIED, rows.getLast().event().getOutcome());
  }

  @Test
  void recordsAFailureListedInFailedOn() {
    UUID id = UUID.randomUUID();

    assertThrows(
        WidgetUnavailableException.class,
        () -> widgets.updateAndFail(id, new WidgetUnavailableException()));

    AuditRecorded event = single(id.toString()).event();
    assertEquals(AuditOutcome.FAILED, event.getOutcome());
    assertEquals("widget_store_unavailable", String.valueOf(event.getReason()));
  }

  @Test
  void recordsNothingForAFailureInNeitherList() {
    UUID id = UUID.randomUUID();
    IllegalStateException failure = new IllegalStateException("not worth an audit event");

    IllegalStateException thrown =
        assertThrows(IllegalStateException.class, () -> widgets.updateAndFail(id, failure));

    assertSame(failure, thrown);
    assertFalse(recorded.widgetExists(id));
    assertTrue(recorded.withSubject(id.toString()).isEmpty());
  }

  @Test
  void recordsOnlyRefusalsWhenFailedOnIsEmpty() {
    UUID failed = UUID.randomUUID();
    UUID refused = UUID.randomUUID();

    assertThrows(
        WidgetUnavailableException.class,
        () -> widgets.updateAndFailRecordingRefusalsOnly(failed, new WidgetUnavailableException()));
    assertThrows(
        WidgetRefusedException.class,
        () ->
            widgets.updateAndFailRecordingRefusalsOnly(
                refused, new WidgetRefusedException("widget_locked")));

    assertTrue(recorded.withSubject(failed.toString()).isEmpty());
    assertEquals(AuditOutcome.DENIED, single(refused.toString()).event().getOutcome());
  }

  @Test
  void prefersDeniedOnWhenBothListsMatch() {
    UUID refused = UUID.randomUUID();
    UUID failed = UUID.randomUUID();

    assertThrows(
        WidgetRefusedException.class,
        () ->
            widgets.updateAndFailWithOverlappingLists(
                refused, new WidgetRefusedException("widget_locked")));
    assertThrows(
        IllegalStateException.class,
        () -> widgets.updateAndFailWithOverlappingLists(failed, new IllegalStateException()));

    assertEquals(AuditOutcome.DENIED, single(refused.toString()).event().getOutcome());
    assertEquals(AuditOutcome.FAILED, single(failed.toString()).event().getOutcome());
  }

  @Test
  void rejectsAnExceptionListedAsBothDeniedAndFailed() {
    UUID id = UUID.randomUUID();

    assertThrows(IllegalStateException.class, () -> widgets.updateWithConflictingLists(id));

    assertFalse(recorded.widgetExists(id));
    assertTrue(recorded.withSubject(id.toString()).isEmpty());
  }

  @Test
  @TestSecurity(user = "alice", roles = "member")
  void recordsARefusalByQuarkusSecurityListedInDeniedOn() {
    UUID id = UUID.randomUUID();

    assertThrows(ForbiddenException.class, () -> widgets.deleteAsAdmin(id));

    List<Row> rows = recorded.ofAction("widget.widget.delete");
    assertFalse(
        rows.isEmpty(),
        "no audit event: Quarkus' @RolesAllowed check ran outside the audit interceptor");
    AuditRecorded event = rows.getLast().event();
    assertEquals(AuditOutcome.DENIED, event.getOutcome());
    assertEquals("error", String.valueOf(event.getReason()));
  }

  @Test
  void rejectsCallsOutsideAnAuditedMethod() {
    assertThrows(IllegalStateException.class, () -> audit.target("w-1"));
    assertThrows(IllegalStateException.class, () -> audit.tenant("t-1"));
    assertThrows(IllegalArgumentException.class, () -> audit.tenant(" "));
  }

  private Row single(String subject) {
    List<Row> rows = recorded.withSubject(subject);
    assertEquals(1, rows.size(), () -> "audit events with subject " + subject + ": " + rows);
    return rows.getFirst();
  }
}
