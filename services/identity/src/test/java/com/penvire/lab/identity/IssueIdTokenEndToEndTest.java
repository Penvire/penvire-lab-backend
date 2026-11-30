package com.penvire.lab.identity;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.penvire.lab.identity.adapter.out.persistence.entity.signingkey.SigningKeyEntityRepository;
import com.penvire.lab.identity.application.port.in.jwt.IssueIdTokenUseCase;
import com.penvire.lab.identity.application.port.out.signingkey.SigningKeyPersistencePort;
import com.penvire.lab.identity.config.IdentityConfig;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.identity.domain.signingkey.SigningKey;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import com.penvire.lab.identity.domain.signingkey.SigningKeyLifetime;
import com.penvire.lab.jwt.jws.MLDSA65JwsVerifier;
import com.penvire.lab.jwt.jws.Rs256JwsVerifier;
import com.penvire.lab.jwt.validation.JwtType;
import com.penvire.lab.jwt.validation.JwtValidationPolicy;
import com.penvire.lab.jwt.validation.JwtValidator;
import com.penvire.lab.jwt.validation.JwtVerificationException;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Identity issues an ID token with the active key matching the client's configured algorithm, and
 * the client verifies it with nothing but the public key from the JWKS endpoint.
 */
@QuarkusTest
class IssueIdTokenEndToEndTest {

  private static final String SUBJECT = "test-user:alice";
  private static final String CLIENT_ID = "lab-bff";
  private static final String NONCE = "e2e-login-nonce";
  private static final int ML_DSA_65_PUBLIC_KEY_BYTES = 1952;

  @Inject IssueIdTokenUseCase issueIdToken;
  @Inject SigningKeyPersistencePort keys;
  @Inject SigningKeyEntityRepository entities;
  @Inject IdentityConfig identityConfig;
  @Inject Clock clock;

  @BeforeEach
  @AfterEach
  void emptyTheTable() {
    QuarkusTransaction.requiringNew().run(() -> entities.deleteAll());
  }

  @Test
  void aClientVerifiesAnMlDsaIdTokenWithTheKeyFromTheJwks() {
    var now = clock.instant();
    var signer =
        store(
            SigningKeyAlgorithm.ML_DSA_65,
            generate(SigningKeyAlgorithm.ML_DSA_65),
            signingAround(now));
    store(
        SigningKeyAlgorithm.ML_DSA_65, generate(SigningKeyAlgorithm.ML_DSA_65), pendingAfter(now));

    var token = issueIdToken.issueIdToken(SUBJECT, client(SigningKeyAlgorithm.ML_DSA_65), NONCE);
    var claims =
        consumer(SigningKeyAlgorithm.ML_DSA_65, JwtType.ID)
            .validate(token, idPolicy("ML-DSA-65"))
            .claims();

    assertEquals(identityConfig.issuer().toString(), claims.path("iss").textValue());
    assertEquals(SUBJECT, claims.path("sub").textValue());
    assertEquals(CLIENT_ID, claims.path("aud").textValue());
    assertEquals(NONCE, claims.path("nonce").textValue());
    assertEquals(300L, claims.path("exp").longValue() - claims.path("iat").longValue());
    assertEquals("JWT", header(token).get("typ"));
    assertEquals("ML-DSA-65", header(token).get("alg"));
    assertEquals(signer.kid(), header(token).get("kid"));
  }

  @Test
  void aClientVerifiesAnRs256IdTokenWithTheKeyFromTheJwks() {
    var now = clock.instant();
    store(
        SigningKeyAlgorithm.ML_DSA_65, generate(SigningKeyAlgorithm.ML_DSA_65), signingAround(now));
    var rsaSigner =
        store(SigningKeyAlgorithm.RS256, generate(SigningKeyAlgorithm.RS256), signingAround(now));

    var token = issueIdToken.issueIdToken(SUBJECT, client(SigningKeyAlgorithm.RS256));
    var claims =
        consumer(SigningKeyAlgorithm.RS256, JwtType.ID).validate(token, idPolicy("RS256")).claims();

    assertEquals(identityConfig.issuer().toString(), claims.path("iss").textValue());
    assertEquals(SUBJECT, claims.path("sub").textValue());
    assertEquals(CLIENT_ID, claims.path("aud").textValue());
    assertEquals(300L, claims.path("exp").longValue() - claims.path("iat").longValue());
    assertEquals("JWT", header(token).get("typ"));
    assertEquals("RS256", header(token).get("alg"));
    assertEquals(rsaSigner.kid(), header(token).get("kid"));
  }

  @Test
  void anIssuedIdTokenIsRejectedByTheAccessTokenValidationProfile() {
    var now = clock.instant();
    store(
        SigningKeyAlgorithm.ML_DSA_65, generate(SigningKeyAlgorithm.ML_DSA_65), signingAround(now));

    var token = issueIdToken.issueIdToken(SUBJECT, client(SigningKeyAlgorithm.ML_DSA_65), NONCE);
    var accessPolicy =
        new JwtValidationPolicy(
            identityConfig.issuer().toString(),
            Set.of(CLIENT_ID),
            Set.of(JwtType.ACCESS),
            Set.of("ML-DSA-65"),
            Duration.ofSeconds(30));

    assertThrows(
        JwtVerificationException.class,
        () ->
            consumer(SigningKeyAlgorithm.ML_DSA_65, JwtType.ACCESS).validate(token, accessPolicy));
  }

  @Test
  void refusesToIssueWithoutAKeySigningForTheClientsAlgorithm() {
    store(
        SigningKeyAlgorithm.ML_DSA_65,
        generate(SigningKeyAlgorithm.ML_DSA_65),
        signingAround(clock.instant()));

    assertThrows(
        IllegalStateException.class,
        () -> issueIdToken.issueIdToken(SUBJECT, client(SigningKeyAlgorithm.RS256)));
  }

  private static OAuthClient client(SigningKeyAlgorithm idTokenAlgorithm) {
    return new OAuthClient(
        CLIENT_ID,
        Set.of("https://client.lab.test/callback"),
        Set.of("openid"),
        Set.of("evidence-api"),
        idTokenAlgorithm,
        SigningKeyAlgorithm.ML_DSA_65);
  }

  private JwtValidator consumer(SigningKeyAlgorithm algorithm, JwtType expectedType) {
    var jwks = jwks();
    var joseName = algorithm.joseName();
    return new JwtValidator(
        Map.of("ML-DSA-65", new MLDSA65JwsVerifier(), "RS256", new Rs256JwsVerifier()),
        clock,
        (issuer, keyId, resolvedAlgorithm, type) -> {
          assertEquals(joseName, resolvedAlgorithm);
          assertEquals(expectedType, type);
          return switch (algorithm) {
            case ML_DSA_65 -> publicKey(jwks, keyId);
            case RS256 -> rsaPublicKey(jwks, keyId);
          };
        });
  }

  private JwtValidationPolicy idPolicy(String algorithm) {
    return new JwtValidationPolicy(
        identityConfig.issuer().toString(),
        Set.of(CLIENT_ID),
        Set.of(JwtType.ID),
        Set.of(algorithm),
        Duration.ofSeconds(30));
  }

  private static JsonPath jwks() {
    return given().when().get("/.well-known/jwks.json").then().statusCode(200).extract().jsonPath();
  }

  private static PublicKey publicKey(JsonPath jwks, String kid) {
    Map<String, Object> jwk = jwks.getMap("keys.find { it.kid == '" + kid + "' }");
    if (jwk == null) {
      throw new JwtVerificationException("The JWKS has no key " + kid);
    }
    assertEquals("AKP", jwk.get("kty"));
    assertEquals("ML-DSA-65", jwk.get("alg"));

    var raw = Base64.getUrlDecoder().decode((String) jwk.get("pub"));
    var template = generate(SigningKeyAlgorithm.ML_DSA_65).getPublic().getEncoded();
    var spki = Arrays.copyOf(template, template.length);
    System.arraycopy(raw, 0, spki, template.length - ML_DSA_65_PUBLIC_KEY_BYTES, raw.length);
    try {
      return KeyFactory.getInstance("ML-DSA").generatePublic(new X509EncodedKeySpec(spki));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static PublicKey rsaPublicKey(JsonPath jwks, String kid) {
    Map<String, Object> jwk = jwks.getMap("keys.find { it.kid == '" + kid + "' }");
    if (jwk == null) {
      throw new JwtVerificationException("The JWKS has no key " + kid);
    }
    assertEquals("RSA", jwk.get("kty"));
    assertEquals("RS256", jwk.get("alg"));

    var modulus = new BigInteger(1, Base64.getUrlDecoder().decode((String) jwk.get("n")));
    var exponent = new BigInteger(1, Base64.getUrlDecoder().decode((String) jwk.get("e")));
    try {
      return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, Object> header(String token) {
    var json =
        new String(
            Base64.getUrlDecoder().decode(token.split("[.]", -1)[0]), StandardCharsets.UTF_8);
    return JsonPath.from(json).getMap("");
  }

  private SigningKey store(
      SigningKeyAlgorithm algorithm, KeyPair pair, SigningKeyLifetime lifetime) {
    var key = new SigningKey(UUID.randomUUID(), algorithm, pair.getPublic(), lifetime);
    QuarkusTransaction.requiringNew().run(() -> keys.insert(key, pair.getPrivate()));
    return key;
  }

  private static SigningKeyLifetime signingAround(Instant now) {
    return new SigningKeyLifetime(
        now.minus(Duration.ofHours(1)),
        now.minus(Duration.ofMinutes(30)),
        now.plus(Duration.ofHours(1)),
        now.plus(Duration.ofHours(2)));
  }

  private static SigningKeyLifetime pendingAfter(Instant now) {
    return new SigningKeyLifetime(
        now.minus(Duration.ofMinutes(1)),
        now.plus(Duration.ofHours(1)),
        now.plus(Duration.ofDays(30)),
        now.plus(Duration.ofDays(31)));
  }

  private static KeyPair generate(SigningKeyAlgorithm algorithm) {
    try {
      var generator =
          KeyPairGenerator.getInstance(
              switch (algorithm) {
                case ML_DSA_65 -> "ML-DSA-65";
                case RS256 -> "RSA";
              });
      if (algorithm == SigningKeyAlgorithm.RS256) {
        generator.initialize(2048);
      }
      return generator.generateKeyPair();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }
}
