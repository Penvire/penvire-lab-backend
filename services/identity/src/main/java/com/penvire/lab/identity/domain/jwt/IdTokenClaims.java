package com.penvire.lab.identity.domain.jwt;

import static com.penvire.lab.identity.domain.jwt.ClaimRules.requireIdentifier;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record IdTokenClaims(
    String issuer,
    String subject,
    String audience,
    Instant issuedAt,
    Instant expiresAt,
    @Nullable String nonce)
    implements TokenClaims {

  public IdTokenClaims {
    requireIdentifier("iss", issuer);
    requireIdentifier("sub", subject);
    requireIdentifier("aud", audience);

    if (nonce != null) {
      requireIdentifier("nonce", nonce);
    }

    if (!expiresAt.isAfter(issuedAt)) {
      throw new IllegalArgumentException("ID Token expiration must be after issuance");
    }
  }
}
