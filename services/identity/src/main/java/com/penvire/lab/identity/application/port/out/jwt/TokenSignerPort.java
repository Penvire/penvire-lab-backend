package com.penvire.lab.identity.application.port.out.jwt;

import com.penvire.lab.identity.domain.jwt.AccessTokenClaims;
import com.penvire.lab.identity.domain.jwt.IdTokenClaims;
import com.penvire.lab.identity.domain.signingkey.ActiveSigningKey;

public interface TokenSignerPort {
  /** Returns the compact JWS of {@code claims}, signed with {@code key}. */
  String signAccessToken(AccessTokenClaims claims, ActiveSigningKey key);

  /** Returns the compact JWS of {@code claims}, signed with {@code key}. */
  String signIdToken(IdTokenClaims claims, ActiveSigningKey key);
}
