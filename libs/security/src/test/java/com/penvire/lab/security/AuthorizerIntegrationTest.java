package com.penvire.lab.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.clock.MutableClock;
import com.penvire.lab.fga.FgaClient;
import com.penvire.lab.fga.model.FgaSubject;
import com.penvire.lab.fga.model.FgaTuple;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import com.penvire.lab.jwt.validation.JwtType;
import com.penvire.lab.security.authorization.Authorizer;
import com.penvire.lab.security.authorization.Caller;
import com.penvire.lab.security.authorization.CurrentCaller;
import com.penvire.lab.security.authorization.Scope;
import io.quarkus.security.ForbiddenException;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.SecurityAttribute;
import io.quarkus.test.security.TestSecurity;
import jakarta.inject.Inject;
import java.security.KeyPair;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@QuarkusTestResource(value = OpenFgaTestResource.class, restrictToAnnotatedClass = true)
class AuthorizerIntegrationTest {

  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");
  private static final String TEST_USER_ID = "01960000-0000-7000-8000-000000000001";
  private static final String TEST_TENANT_ID = "01960000-0000-7000-8000-000000000099";

  private static KeyPair mlDsaKeyPair;

  @Inject TestKeyResolver keyResolver;
  @Inject Clock clock;
  @Inject FgaClient fga;
  @Inject CurrentCaller currentCaller;
  @Inject Authorizer authorizer;

  @BeforeAll
  static void generateKey() {
    mlDsaKeyPair = TestTokenBuilder.generateMlDsa65KeyPair();
  }

  @BeforeEach
  void resetAuthState() {
    ((MutableClock) clock).set(TestClockProducer.NOW);
    keyResolver.clear();
    keyResolver.register(
        TestTokenBuilder.ISSUER, "mldsa-1", "ML-DSA-65", JwtType.ACCESS, mlDsaKeyPair.getPublic());
  }

  @Test
  void enforcesBearerTokenScopesAndOpenFgaPermissionsEndToEnd() {
    UUID adminId = UUID.randomUUID();
    UUID targetAccountId = UUID.randomUUID();
    FgaTuple adminGrant =
        FgaTuple.of(FgaSubject.user(adminId), PlatformPermission.ADMIN, PLATFORM_GLOBAL);
    fga.write(adminGrant);

    try {
      String readOnlyAdminToken = signToken(adminId, "account:read");
      String writeAdminToken = signToken(adminId, "account:read account:write");
      String unprivilegedWriteToken = signToken(UUID.randomUUID(), "account:write");

      // Unauthenticated -> 401
      given()
          .when()
          .post("/test/authz/accounts/" + targetAccountId + "/status")
          .then()
          .statusCode(401);

      // Admin in OpenFGA, but token only has account:read scope -> 403
      given()
          .header("Authorization", "Bearer " + readOnlyAdminToken)
          .when()
          .post("/test/authz/accounts/" + targetAccountId + "/status")
          .then()
          .statusCode(403);

      // Token has account:write scope, but user lacks OpenFGA permission -> 403
      given()
          .header("Authorization", "Bearer " + unprivilegedWriteToken)
          .when()
          .post("/test/authz/accounts/" + targetAccountId + "/status")
          .then()
          .statusCode(403);

      // Both scope and OpenFGA permission hold -> 200
      given()
          .header("Authorization", "Bearer " + writeAdminToken)
          .when()
          .post("/test/authz/accounts/" + targetAccountId + "/status")
          .then()
          .statusCode(200)
          .body(equalTo("status:" + targetAccountId));
    } finally {
      fga.delete(adminGrant);
    }
  }

  @Test
  void enforcesSelfAccessAndPreventsUnderScopedTokenFromMutatingOwnAccount() {
    UUID aliceId = UUID.randomUUID();
    UUID bobId = UUID.randomUUID();

    String aliceReadOnly = signToken(aliceId, "account:read");
    String aliceReadWrite = signToken(aliceId, "account:read account:write");

    // Self read with account:read succeeds without any OpenFGA tuple
    given()
        .header("Authorization", "Bearer " + aliceReadOnly)
        .when()
        .get("/test/authz/accounts/" + aliceId)
        .then()
        .statusCode(200)
        .body(equalTo("read:" + aliceId));

    // Reading another user without OpenFGA permission fails with 403
    given()
        .header("Authorization", "Bearer " + aliceReadOnly)
        .when()
        .get("/test/authz/accounts/" + bobId)
        .then()
        .statusCode(403);

    // Narrow read-only token cannot change even its own owner's password
    given()
        .header("Authorization", "Bearer " + aliceReadOnly)
        .when()
        .post("/test/authz/accounts/" + aliceId + "/password")
        .then()
        .statusCode(403);

    // Own account with account:write succeeds
    given()
        .header("Authorization", "Bearer " + aliceReadWrite)
        .when()
        .post("/test/authz/accounts/" + aliceId + "/password")
        .then()
        .statusCode(200)
        .body(equalTo("password:" + aliceId));

    // Cannot change another account's password via self-service
    given()
        .header("Authorization", "Bearer " + aliceReadWrite)
        .when()
        .post("/test/authz/accounts/" + bobId + "/password")
        .then()
        .statusCode(403);
  }

  @Test
  @TestSecurity(
      user = TEST_USER_ID,
      attributes = {
        @SecurityAttribute(key = CurrentCaller.SCOPES_ATTRIBUTE, value = "account:read"),
        @SecurityAttribute(key = CurrentCaller.TENANT_ID_ATTRIBUTE, value = TEST_TENANT_ID)
      })
  void resolvesCallerScopesAndTenantConfinementFromTestSecurityAttributes() {
    Caller caller = currentCaller.require();
    assertEquals(FgaSubject.user(TEST_USER_ID), caller.subject());
    assertEquals(Set.of("account:read"), caller.scopes());
    assertEquals(UUID.fromString(TEST_TENANT_ID), caller.tenantId());
    assertTrue(caller.hasScope(Scope.of("account:read")));

    assertDoesNotThrow(() ->
        authorizer.requireSelfOrPermission(
            UUID.fromString(TEST_USER_ID),
            Scope.of("account:read"),
            PlatformPermission.ACCOUNT_READ,
            PLATFORM_GLOBAL));
    assertThrows(
        ForbiddenException.class,
        () -> authorizer.requireSelf(UUID.fromString(TEST_USER_ID), Scope.of("account:write")));
  }

  private String signToken(UUID subject, String scope) {
    return new TestTokenBuilder()
        .algorithm("ML-DSA-65")
        .keyId("mldsa-1")
        .subject(subject.toString())
        .clientId("bff-web")
        .tokenId(UUID.randomUUID().toString())
        .scope(scope)
        .sign(mlDsaKeyPair.getPrivate());
  }
}
