package com.penvire.lab.identity.domain.jwt;

import java.time.Instant;

public sealed interface TokenClaims permits AccessTokenClaims, IdTokenClaims {
  String issuer();

  String subject();

  String audience();

  Instant issuedAt();

  Instant expiresAt();
}
