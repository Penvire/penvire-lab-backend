package com.penvire.lab.identity;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.model.FgaSubject;
import com.penvire.lab.fga.model.FgaTuple;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import com.penvire.lab.identity.adapter.out.persistence.entity.signingkey.SigningKeyEntityRepository;
import com.penvire.lab.identity.application.IdentityScope;
import com.penvire.lab.identity.application.port.in.signingkey.RevokeSigningKeyUseCase;
import com.penvire.lab.identity.application.port.in.signingkey.RotateSigningKeyUseCase;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import com.penvire.lab.security.authorization.CurrentCaller;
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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * End-to-end signing-key revocation through OpenFGA + scope authorization, immediate removal from
 * JWKS, replacement key rotation, and audit outbox recording.
 */
@QuarkusTest
@QuarkusTestResource(value = IdentityOpenFgaTestResource.class, restrictToAnnotatedClass = true)
class SigningKeyRevocationEndToEndTest {

  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");

  private final List<FgaTuple> grantedTuples = new ArrayList<>();

  @Inject RotateSigningKeyUseCase rotateSigningKey;
  @Inject RevokeSigningKeyUseCase revokeSigningKey;
  @Inject SigningKeyEntityRepository entities;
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
    QuarkusTransaction.requiringNew().run(() -> entities.deleteAll());
  }

  @Test
  @ActivateRequestContext
  void revokingActiveSigningKeyRemovesItFromJwksRotatesReplacementAndRecordsAudit() {
    rotateSigningKey.rotate();
    List<String> initialMlDsaKids = publishedKids("ML-DSA-65");
    assertEquals(1, initialMlDsaKids.size());
    String revokedKid = initialMlDsaKids.getFirst();

    UUID operatorId = UUID.randomUUID();
    grant(operatorId, PlatformPermission.REVOKE_SIGNING_KEY);
    asUser(operatorId, IdentityScope.SIGNING_KEY_REVOKE.value());

    revokeSigningKey.revoke(SigningKeyAlgorithm.ML_DSA_65);

    List<String> afterKids = publishedKids("ML-DSA-65");
    assertEquals(1, afterKids.size());
    assertFalse(afterKids.contains(revokedKid));
    assertNotEquals(revokedKid, afterKids.getFirst());

    List<RecordedIdentityAudits.Row> revokeAudits = audits.ofAction("identity.signing-key.revoke");
    assertEquals(1, revokeAudits.size());
    AuditRecorded event = revokeAudits.getFirst().event();
    assertEquals(AuditOutcome.SUCCESS, event.getOutcome());
    assertEquals(revokedKid, event.getTargetId().toString());
  }

  @Test
  @ActivateRequestContext
  void rejectsUnauthorizedSigningKeyRevocationWithoutModifyingJwks() {
    rotateSigningKey.rotate();
    List<String> initialKids = publishedKids("ML-DSA-65");
    assertEquals(1, initialKids.size());

    UUID operatorId = UUID.randomUUID();
    UUID unprivilegedId = UUID.randomUUID();
    grant(operatorId, PlatformPermission.REVOKE_SIGNING_KEY);

    asAnonymous();
    assertThrows(
        UnauthorizedException.class, () -> revokeSigningKey.revoke(SigningKeyAlgorithm.ML_DSA_65));

    asUser(operatorId, IdentityScope.ACCOUNT_READ.value());
    assertThrows(
        ForbiddenException.class, () -> revokeSigningKey.revoke(SigningKeyAlgorithm.ML_DSA_65));

    asUser(unprivilegedId, IdentityScope.SIGNING_KEY_REVOKE.value());
    assertThrows(
        ForbiddenException.class, () -> revokeSigningKey.revoke(SigningKeyAlgorithm.ML_DSA_65));

    assertEquals(initialKids, publishedKids("ML-DSA-65"));
    assertTrue(audits.ofAction("identity.signing-key.revoke").isEmpty());
  }

  private static List<String> publishedKids(String joseAlgorithm) {
    return given()
        .when()
        .get("/.well-known/jwks.json")
        .then()
        .statusCode(200)
        .extract()
        .jsonPath()
        .getList("keys.findAll { it.alg == '" + joseAlgorithm + "' }.kid", String.class);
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
}
