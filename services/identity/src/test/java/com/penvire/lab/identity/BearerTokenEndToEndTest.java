package com.penvire.lab.identity;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import com.penvire.lab.identity.adapter.out.persistence.entity.signingkey.SigningKeyEntityRepository;
import com.penvire.lab.identity.application.port.in.jwt.IssueAccessTokenUseCase;
import com.penvire.lab.identity.application.port.in.jwt.IssueIdTokenUseCase;
import com.penvire.lab.identity.application.port.in.signingkey.RotateSigningKeyUseCase;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import com.penvire.lab.security.BearerPrincipal;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.security.Authenticated;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.SecurityContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * End-to-end verification of tokens issued by Identity against {@code libs/security} Bearer
 * authentication resolving public keys from Identity's live {@code /.well-known/jwks.json}.
 */
@QuarkusTest
@TestProfile(BearerTokenEndToEndTest.LiveJwksProfile.class)
class BearerTokenEndToEndTest {

  private static final String SUBJECT = "test-user:alice";
  private static final String CLIENT_ID = "lab-bff";
  private static final String IDENTITY_AUDIENCE = "identity";

  @Inject RotateSigningKeyUseCase rotateSigningKey;
  @Inject IssueAccessTokenUseCase issueAccessToken;
  @Inject IssueIdTokenUseCase issueIdToken;
  @Inject SigningKeyEntityRepository entities;

  @BeforeEach
  void prepareSigningKeys() {
    QuarkusTransaction.requiringNew().run(() -> entities.deleteAll());
    rotateSigningKey.rotate();
  }

  @AfterEach
  void clearSigningKeys() {
    QuarkusTransaction.requiringNew().run(() -> entities.deleteAll());
  }

  @Test
  void acceptsMlDsaAccessTokenIssuedByIdentityViaLiveJwks() {
    String token =
        issueAccessToken.issueAccessToken(
            SUBJECT, CLIENT_ID, IDENTITY_AUDIENCE, SigningKeyAlgorithm.ML_DSA_65);

    given()
        .header("Authorization", "Bearer " + token)
        .when()
        .get("/test/bearer-probe")
        .then()
        .statusCode(200)
        .body(equalTo(SUBJECT + "|" + CLIENT_ID));
  }

  @Test
  void acceptsRs256AccessTokenIssuedByIdentityViaLiveJwks() {
    String token =
        issueAccessToken.issueAccessToken(
            SUBJECT, CLIENT_ID, IDENTITY_AUDIENCE, SigningKeyAlgorithm.RS256);

    given()
        .header("Authorization", "Bearer " + token)
        .when()
        .get("/test/bearer-probe")
        .then()
        .statusCode(200)
        .body(equalTo(SUBJECT + "|" + CLIENT_ID));
  }

  @Test
  void rejectsIdTokenIssuedByIdentityAtBearerProtectedEndpoint() {
    var clientWithMatchingAud =
        new OAuthClient(
            IDENTITY_AUDIENCE,
            Set.of("https://client.lab.test/callback"),
            Set.of("openid"),
            Set.of(IDENTITY_AUDIENCE),
            SigningKeyAlgorithm.ML_DSA_65,
            SigningKeyAlgorithm.ML_DSA_65);
    String idToken = issueIdToken.issueIdToken(SUBJECT, clientWithMatchingAud, "nonce-1");

    given()
        .header("Authorization", "Bearer " + idToken)
        .when()
        .get("/test/bearer-probe")
        .then()
        .statusCode(401);
  }

  @Test
  void rejectsAccessTokenForDifferentAudience() {
    String token = issueAccessToken.issueAccessToken(SUBJECT, CLIENT_ID, "evidence-api");

    given()
        .header("Authorization", "Bearer " + token)
        .when()
        .get("/test/bearer-probe")
        .then()
        .statusCode(401);
  }

  @Path("/test/bearer-probe")
  public static class BearerProbeResource {
    @GET
    @Authenticated
    @Produces(MediaType.TEXT_PLAIN)
    public String whoAmI(@Context SecurityContext securityContext) {
      BearerPrincipal principal = (BearerPrincipal) securityContext.getUserPrincipal();
      return principal.subject() + "|" + principal.clientId();
    }
  }

  public static class LiveJwksProfile implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
      int port = freePort();
      return Map.of(
          "quarkus.http.test-port",
          Integer.toString(port),
          "penvire.security.jwks-uri",
          "http://127.0.0.1:" + port + "/.well-known/jwks.json",
          "penvire.security.jwks-refresh-cooldown",
          "PT0S");
    }

    private static int freePort() {
      try (var socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
        return socket.getLocalPort();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
