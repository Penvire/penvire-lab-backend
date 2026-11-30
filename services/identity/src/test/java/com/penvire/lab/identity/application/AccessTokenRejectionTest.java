package com.penvire.lab.identity.application;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import com.penvire.lab.identity.adapter.out.crypto.jwt.Signer;
import com.penvire.lab.identity.adapter.out.crypto.jwt.TokenSignerAdapter;
import com.penvire.lab.identity.application.port.out.jwt.TokenSignerPort;
import com.penvire.lab.identity.domain.jwt.AccessTokenClaims;
import com.penvire.lab.identity.domain.jwt.IdTokenClaims;
import com.penvire.lab.identity.domain.signingkey.ActiveSigningKey;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AccessTokenRejectionTest {

  private static final String ISSUER = "https://identity.lab.test";
  private static final String SUBJECT = "test-user:alice";
  private static final String CLIENT = "test-client";
  private static final String AUDIENCE = "evidence-api";
  private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final TestJwtConfig JWT_CONFIG = new TestJwtConfig(Duration.ofMinutes(5));
  private static final int MAX_CLAIM_CHARS = 4_096;
  private static final ActiveSigningKey SIGNER =
      TestSigningKeys.active(
          SigningKeyAlgorithm.ML_DSA_65, TestSigningKeys.pair(SigningKeyAlgorithm.ML_DSA_65), NOW);
  private static final ActiveSigningKey RSA_SIGNER =
      TestSigningKeys.active(
          SigningKeyAlgorithm.RS256, TestSigningKeys.pair(SigningKeyAlgorithm.RS256), NOW);

  @ParameterizedTest
  @CsvSource({
    "' ',test-client,evidence-api",
    "test-user:alice,' ',evidence-api",
    "test-user:alice,test-client,' '"
  })
  void rejectsBlankIssuanceInputsBeforeCallingTheSigner(
      String subject, String client, String audience) {
    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueAccessToken(subject, client, audience));
  }

  @Test
  void rejectsAnOversizedClaimBeforeCallingTheSigner() {
    var subject = "a".repeat(MAX_CLAIM_CHARS + 1);

    assertThrows(
        IllegalArgumentException.class,
        () -> issuerWithUnreachableSigner().issueAccessToken(subject, CLIENT, AUDIENCE));
  }

  @Test
  void rejectsACombinedPayloadThatExceedsTheVerifierByteLimit() {
    // Each claim fits the character limit, but together they exceed 16 KiB of UTF-8.
    var claim = "é".repeat(MAX_CLAIM_CHARS);
    var issuer = issuer(new TokenSignerAdapter(new Signer()));

    assertThrows(
        IllegalArgumentException.class, () -> issuer.issueAccessToken(claim, claim, claim));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RSA", "ML-DSA-44"})
  void refusesToSignWithAPrivateKeyThatDoesNotMatchTheKeysAlgorithm(String algorithm)
      throws Exception {
    var wrongPrivateKey = KeyPairGenerator.getInstance(algorithm).generateKeyPair().getPrivate();
    var mismatched = new ActiveSigningKey(SIGNER.key(), wrongPrivateKey);
    var signer = new TokenSignerAdapter(new Signer());
    var claims = claimsWithTimes(NOW, NOW, NOW.plusSeconds(300));

    assertThrows(IllegalStateException.class, () -> signer.signAccessToken(claims, mismatched));
  }

  @Test
  void refusesToSignAnRs256KeyWithAnMlDsaPrivateKey() throws Exception {
    var wrongPrivateKey = KeyPairGenerator.getInstance("ML-DSA-65").generateKeyPair().getPrivate();
    var mismatched = new ActiveSigningKey(RSA_SIGNER.key(), wrongPrivateKey);
    var signer = new TokenSignerAdapter(new Signer());
    var claims = claimsWithTimes(NOW, NOW, NOW.plusSeconds(300));

    assertThrows(IllegalStateException.class, () -> signer.signAccessToken(claims, mismatched));
  }

  @Test
  void refusesToIssueRs256WhenOnlyAnMlDsaKeySigns() {
    var issuer = issuer(new TokenSignerAdapter(new Signer()), SIGNER);

    assertThrows(
        IllegalStateException.class,
        () -> issuer.issueAccessToken(SUBJECT, CLIENT, AUDIENCE, SigningKeyAlgorithm.RS256));
  }

  @Test
  void refusesToIssueMlDsaWhenOnlyAnRs256KeySigns() {
    var issuer = issuer(new TokenSignerAdapter(new Signer()), RSA_SIGNER);

    assertThrows(
        IllegalStateException.class,
        () -> issuer.issueAccessToken(SUBJECT, CLIENT, AUDIENCE, SigningKeyAlgorithm.ML_DSA_65));
  }

  @Test
  void rejectsExpiryAtIssuanceEvenWhenNotBeforeIsEarlier() {
    assertThrows(
        IllegalArgumentException.class, () -> claimsWithTimes(NOW, NOW.minusSeconds(1), NOW));
  }

  @Test
  void rejectsExpiryAtNotBeforeEvenWhenIssuedEarlier() {
    assertThrows(
        IllegalArgumentException.class, () -> claimsWithTimes(NOW.minusSeconds(1), NOW, NOW));
  }

  private static TokenService issuerWithUnreachableSigner() {
    return issuer(
        new TokenSignerPort() {
          @Override
          public String signAccessToken(AccessTokenClaims claims, ActiveSigningKey key) {
            return fail("Invalid claims reached the signer");
          }

          @Override
          public String signIdToken(IdTokenClaims claims, ActiveSigningKey key) {
            return fail("Invalid claims reached the signer");
          }
        });
  }

  private static TokenService issuer(TokenSignerPort signer) {
    return issuer(signer, SIGNER);
  }

  private static TokenService issuer(TokenSignerPort signer, ActiveSigningKey key) {
    return new TokenService(
        JWT_CONFIG, new TestIdentityConfig(ISSUER), CLOCK, signer, TestSigningKeys.onlySigner(key));
  }

  private static AccessTokenClaims claimsWithTimes(
      Instant issuedAt, Instant notBefore, Instant expiresAt) {
    return new AccessTokenClaims(
        ISSUER, SUBJECT, CLIENT, AUDIENCE, "test-token", issuedAt, notBefore, expiresAt);
  }
}
