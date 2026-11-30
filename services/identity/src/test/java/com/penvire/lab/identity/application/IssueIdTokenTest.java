package com.penvire.lab.identity.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import com.penvire.lab.clock.MutableClock;
import com.penvire.lab.identity.adapter.out.crypto.jwt.Signer;
import com.penvire.lab.identity.adapter.out.crypto.jwt.TokenSignerAdapter;
import com.penvire.lab.identity.application.port.out.jwt.TokenSignerPort;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.identity.domain.jwt.AccessTokenClaims;
import com.penvire.lab.identity.domain.jwt.IdTokenClaims;
import com.penvire.lab.identity.domain.signingkey.ActiveSigningKey;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import com.penvire.lab.jwt.jws.JwsVerifier;
import com.penvire.lab.jwt.jws.MLDSA65JwsVerifier;
import com.penvire.lab.jwt.jws.Rs256JwsVerifier;
import com.penvire.lab.jwt.validation.JwtType;
import com.penvire.lab.jwt.validation.JwtValidationPolicy;
import com.penvire.lab.jwt.validation.JwtValidator;
import com.penvire.lab.jwt.validation.JwtVerificationException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class IssueIdTokenTest {

  private static final String ISSUER = "https://identity.lab.test";
  private static final String SUBJECT = "test-user:alice";
  private static final String CLIENT_ID = "lab-bff";
  private static final String NONCE = "client-login-nonce";
  private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final int MAX_CLAIM_CHARS = 4_096;

  @ParameterizedTest
  @CsvSource({"PT5M,300", "PT10M,600"})
  void issuesAnIdTokenWithTheConfiguredLifetimeAndNoNonce(String lifetime, long expectedSeconds) {
    var client = client(SigningKeyAlgorithm.ML_DSA_65);
    var fixture = fixture(SigningKeyAlgorithm.ML_DSA_65, Duration.parse(lifetime), CLOCK);
    var token = fixture.useCase().issueIdToken(SUBJECT, client);
    var claims =
        fixture.validator().validate(token, idPolicy(SigningKeyAlgorithm.ML_DSA_65)).claims();

    assertEquals(ISSUER, claims.path("iss").textValue());
    assertEquals(SUBJECT, claims.path("sub").textValue());
    assertEquals(CLIENT_ID, claims.path("aud").textValue());
    assertEquals(NOW.getEpochSecond(), claims.path("iat").longValue());
    assertEquals(NOW.plusSeconds(expectedSeconds).getEpochSecond(), claims.path("exp").longValue());
    assertFalse(claims.has("nonce"));
    assertFalse(claims.has("jti"));
    assertFalse(claims.has("nbf"));
    assertFalse(claims.has("client_id"));
  }

  @ParameterizedTest
  @EnumSource(SigningKeyAlgorithm.class)
  void issuesAnIdTokenWithNonceUsingTheClientsConfiguredAlgorithm(SigningKeyAlgorithm algorithm) {
    var client = client(algorithm);
    var fixture = fixture(algorithm, Duration.ofMinutes(5), CLOCK);
    var token = fixture.useCase().issueIdToken(SUBJECT, client, NONCE);
    var claims = fixture.validator().validate(token, idPolicy(algorithm)).claims();

    assertEquals(ISSUER, claims.path("iss").textValue());
    assertEquals(SUBJECT, claims.path("sub").textValue());
    assertEquals(CLIENT_ID, claims.path("aud").textValue());
    assertEquals(NONCE, claims.path("nonce").textValue());
    assertEquals(NOW.getEpochSecond(), claims.path("iat").longValue());
    assertEquals(NOW.plusSeconds(300).getEpochSecond(), claims.path("exp").longValue());
  }

  @ParameterizedTest
  @EnumSource(SigningKeyAlgorithm.class)
  void emittedIdTokensAreRejectedByTheAccessTokenValidationProfile(SigningKeyAlgorithm algorithm) {
    var client = client(algorithm);
    var fixture = fixture(algorithm, Duration.ofMinutes(5), CLOCK);
    var token = fixture.useCase().issueIdToken(SUBJECT, client, NONCE);
    var accessPolicy =
        new JwtValidationPolicy(
            ISSUER,
            Set.of(CLIENT_ID),
            Set.of(JwtType.ACCESS),
            Set.of(algorithm.joseName()),
            Duration.ofSeconds(30));

    assertThrows(
        JwtVerificationException.class, () -> fixture.validator().validate(token, accessPolicy));
  }

  @Test
  void theIssuedIdTokenIsRejectedOnceItsLifetimeAndSkewHavePassed() {
    var lifetime = Duration.ofMinutes(5);
    var clock = MutableClock.at(NOW);
    var client = client(SigningKeyAlgorithm.ML_DSA_65);
    var fixture = fixture(SigningKeyAlgorithm.ML_DSA_65, lifetime, clock);
    var policy = idPolicy(SigningKeyAlgorithm.ML_DSA_65);
    var token = fixture.useCase().issueIdToken(SUBJECT, client);

    clock.advance(lifetime.plus(policy.clockSkew()).minusSeconds(1));
    fixture.validator().validate(token, policy);

    clock.advance(Duration.ofSeconds(1));
    assertThrows(JwtVerificationException.class, () -> fixture.validator().validate(token, policy));
  }

  @Test
  void rejectsBlankSubjectBeforeCallingTheSigner() {
    var client = client(SigningKeyAlgorithm.ML_DSA_65);

    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueIdToken(" ", client));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " "})
  void rejectsBlankNonceBeforeCallingTheSigner(String nonce) {
    var client = client(SigningKeyAlgorithm.ML_DSA_65);

    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueIdToken(SUBJECT, client, nonce));
  }

  @Test
  void rejectsOversizedClaimsBeforeCallingTheSigner() {
    var client = client(SigningKeyAlgorithm.ML_DSA_65);
    var oversized = "a".repeat(MAX_CLAIM_CHARS + 1);

    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueIdToken(oversized, client));
    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueIdToken(SUBJECT, client, oversized));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, -1})
  void rejectsIdTokenExpiryAtOrBeforeIssuance(long offset) {
    assertThrows(
        IllegalArgumentException.class,
        () -> new IdTokenClaims(ISSUER, SUBJECT, CLIENT_ID, NOW, NOW.plusSeconds(offset), null));
  }

  @Test
  void rejectsACombinedPayloadThatExceedsTheVerifierByteLimit() {
    var claim = "é".repeat(MAX_CLAIM_CHARS);
    var client =
        new OAuthClient(
            claim,
            Set.of("https://client.lab.test/callback"),
            Set.of("openid"),
            Set.of("evidence-api"),
            SigningKeyAlgorithm.ML_DSA_65,
            SigningKeyAlgorithm.ML_DSA_65);
    var fixture = fixture(SigningKeyAlgorithm.ML_DSA_65, Duration.ofMinutes(5), CLOCK);

    assertThrows(
        IllegalArgumentException.class, () -> fixture.useCase().issueIdToken(claim, client, claim));
  }

  @Test
  void refusesToIssueRs256IdTokenWhenOnlyAnMlDsaKeySigns() {
    var fixture = fixture(SigningKeyAlgorithm.ML_DSA_65, Duration.ofMinutes(5), CLOCK);

    assertThrows(
        IllegalStateException.class,
        () -> fixture.useCase().issueIdToken(SUBJECT, client(SigningKeyAlgorithm.RS256)));
  }

  @Test
  void refusesToIssueMlDsaIdTokenWhenOnlyAnRs256KeySigns() {
    var fixture = fixture(SigningKeyAlgorithm.RS256, Duration.ofMinutes(5), CLOCK);

    assertThrows(
        IllegalStateException.class,
        () -> fixture.useCase().issueIdToken(SUBJECT, client(SigningKeyAlgorithm.ML_DSA_65)));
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

  private static JwtValidationPolicy idPolicy(SigningKeyAlgorithm algorithm) {
    return new JwtValidationPolicy(
        ISSUER,
        Set.of(CLIENT_ID),
        Set.of(JwtType.ID),
        Set.of(algorithm.joseName()),
        Duration.ofSeconds(30));
  }

  private static TokenService issuerWithUnreachableSigner() {
    var key =
        TestSigningKeys.active(
            SigningKeyAlgorithm.ML_DSA_65,
            TestSigningKeys.pair(SigningKeyAlgorithm.ML_DSA_65),
            NOW);
    return new TokenService(
        new TestJwtConfig(Duration.ofMinutes(5)),
        new TestIdentityConfig(ISSUER),
        CLOCK,
        new TokenSignerPort() {
          @Override
          public String signAccessToken(AccessTokenClaims claims, ActiveSigningKey signingKey) {
            return fail("Invalid claims reached the signer");
          }

          @Override
          public String signIdToken(IdTokenClaims claims, ActiveSigningKey signingKey) {
            return fail("Invalid claims reached the signer");
          }
        },
        TestSigningKeys.onlySigner(key));
  }

  private static Fixture fixture(SigningKeyAlgorithm algorithm, Duration lifetime, Clock clock) {
    var keys = TestSigningKeys.pair(algorithm);
    var signingKey = TestSigningKeys.active(algorithm, keys, NOW);
    var useCase =
        new TokenService(
            new TestJwtConfig(lifetime),
            new TestIdentityConfig(ISSUER),
            clock,
            new TokenSignerAdapter(new Signer()),
            TestSigningKeys.onlySigner(signingKey));
    JwsVerifier verifier =
        switch (algorithm) {
          case ML_DSA_65 -> new MLDSA65JwsVerifier();
          case RS256 -> new Rs256JwsVerifier();
        };
    var joseName = algorithm.joseName();
    var validator =
        new JwtValidator(
            Map.of(joseName, verifier),
            clock,
            (issuer, keyId, resolvedAlgorithm, type) -> {
              assertEquals(ISSUER, issuer);
              assertEquals(signingKey.key().kid(), keyId);
              assertEquals(joseName, resolvedAlgorithm);
              assertEquals(JwtType.ID, type);
              return keys.getPublic();
            });
    return new Fixture(useCase, validator);
  }

  private record Fixture(TokenService useCase, JwtValidator validator) {}
}
