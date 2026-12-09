package com.penvire.lab.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.penvire.lab.widget.events.v1.AuditActorType;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class AuditActorTest {

  @Test
  void buildsUserWithFullAttribution() {
    AuditActor actor =
        AuditActor.user("usr_01", "penvire-bff")
            .withCredential("idp", "sess_01")
            .withIdpAlias("acme-okta")
            .withJti("jti_01")
            .withExecutor("reports-worker");

    assertEquals(AuditActor.Type.USER, actor.type());
    assertEquals("usr_01", actor.id());
    assertEquals("penvire-bff", actor.clientId());
    assertEquals("idp", actor.credType());
    assertEquals("sess_01", actor.credId());
    assertNull(actor.prov());
    assertEquals("acme-okta", actor.idpAlias());
    assertEquals("jti_01", actor.jti());
    assertEquals("reports-worker", actor.executorId());
  }

  @Test
  void buildsFederatedServiceAccountWithProvenance() {
    AuditActor actor =
        AuditActor.serviceAccount("sa_01")
            .withCredential("federated", "tr_01_v2")
            .withProvenance("prov_99")
            .withJti("jti_sa");

    assertEquals(AuditActor.Type.SERVICE_ACCOUNT, actor.type());
    assertEquals("sa_01", actor.id());
    assertNull(actor.clientId());
    assertEquals("federated", actor.credType());
    assertEquals("tr_01_v2", actor.credId());
    assertEquals("prov_99", actor.prov());
    assertNull(actor.idpAlias());
    assertEquals("jti_sa", actor.jti());
  }

  @Test
  void buildsInternalService() {
    AuditActor actor =
        AuditActor.internalService("penvire-reports")
            .withCredential("idp", null)
            .withJti("jti_svc");

    assertEquals(AuditActor.Type.INTERNAL_SERVICE, actor.type());
    assertEquals("penvire-reports", actor.id());
    assertNull(actor.clientId());
    assertEquals("idp", actor.credType());
    assertNull(actor.credId());
    assertNull(actor.prov());
    assertNull(actor.idpAlias());
    assertEquals("jti_svc", actor.jti());
  }

  @Test
  void systemAndAnonymousHaveNoAttributionFields() {
    AuditActor system = AuditActor.system();
    AuditActor anonymous = AuditActor.anonymous();

    assertEquals(AuditActor.Type.SYSTEM, system.type());
    assertNull(system.id());
    assertNull(system.clientId());
    assertNull(system.credType());
    assertNull(system.executorId());

    assertEquals(AuditActor.Type.ANONYMOUS, anonymous.type());
    assertNull(anonymous.id());
    assertNull(anonymous.clientId());
  }

  @Test
  void rejectsInvalidPrincipalFieldCombinations() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new AuditActor(AuditActor.Type.USER, null, null, null, null, null, null, null, null));
    assertThrows(
        IllegalArgumentException.class, () -> AuditActor.user("usr_01").withProvenance("prov_01"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new AuditActor(
                AuditActor.Type.SERVICE_ACCOUNT,
                "sa_01",
                "penvire-bff",
                null,
                null,
                null,
                null,
                null,
                null));
    assertThrows(
        IllegalArgumentException.class,
        () -> AuditActor.serviceAccount("sa_01").withIdpAlias("acme-okta"));
    assertThrows(
        IllegalArgumentException.class,
        () -> AuditActor.internalService("svc").withProvenance("prov_01"));
    assertThrows(
        IllegalArgumentException.class,
        () -> AuditActor.internalService("svc").withIdpAlias("acme-okta"));
    assertThrows(IllegalArgumentException.class, () -> AuditActor.system().withJti("jti_1"));
    assertThrows(
        IllegalArgumentException.class, () -> AuditActor.anonymous().withExecutor("reports"));
  }

  @Test
  void rejectsBlankStrings() {
    assertThrows(IllegalArgumentException.class, () -> AuditActor.user(" "));
    assertThrows(IllegalArgumentException.class, () -> AuditActor.user("usr_01", " "));
    assertThrows(IllegalArgumentException.class, () -> AuditActor.user("usr_01").withJti(" "));
  }

  @Test
  void matchesContractAuditActorTypeSymbols() {
    assertEquals(
        Arrays.stream(AuditActorType.values()).map(Enum::name).toList(),
        Arrays.stream(AuditActor.Type.values()).map(Enum::name).toList());
  }
}
