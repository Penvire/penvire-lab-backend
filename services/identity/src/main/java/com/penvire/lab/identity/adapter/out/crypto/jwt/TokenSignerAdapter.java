package com.penvire.lab.identity.adapter.out.crypto.jwt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.penvire.lab.identity.application.port.out.jwt.TokenSignerPort;
import com.penvire.lab.identity.domain.jwt.AccessTokenClaims;
import com.penvire.lab.identity.domain.jwt.IdTokenClaims;
import com.penvire.lab.identity.domain.jwt.TokenClaims;
import com.penvire.lab.identity.domain.signingkey.ActiveSigningKey;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Base64;

@ApplicationScoped
public class TokenSignerAdapter implements TokenSignerPort {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

  private final Signer signer;

  public TokenSignerAdapter(Signer signer) {
    this.signer = signer;
  }

  @Override
  public String signAccessToken(AccessTokenClaims sealed, ActiveSigningKey key) {
    var header = getHeader(key, "at+jwt");

    var payload =
        getSharedPayload(sealed)
            .put("nbf", sealed.notBefore().getEpochSecond())
            .put("client_id", sealed.clientId())
            .put("jti", sealed.tokenId());

    return assembleToken(header, payload, key);
  }

  @Override
  public String signIdToken(IdTokenClaims claims, ActiveSigningKey key) {
    var header = getHeader(key, "JWT");

    var payload = getSharedPayload(claims);

    if (claims.nonce() != null) {
      payload.put("nonce", claims.nonce());
    }

    return assembleToken(header, payload, key);
  }

  private ObjectNode getHeader(ActiveSigningKey key, String type) {
    SigningKeyAlgorithm algorithm = key.key().algorithm();

    return JSON.createObjectNode()
        .put("alg", algorithm.joseName())
        .put("typ", type)
        .put("kid", key.key().kid());
  }

  private ObjectNode getSharedPayload(TokenClaims claims) {
    return JSON.createObjectNode()
        .put("iss", claims.issuer())
        .put("sub", claims.subject())
        .put("aud", claims.audience())
        .put("iat", claims.issuedAt().getEpochSecond())
        .put("exp", claims.expiresAt().getEpochSecond());
  }

  private String assembleToken(ObjectNode header, ObjectNode payload, ActiveSigningKey key) {
    try {
      var headerBytes = JSON.writeValueAsBytes(header);
      var payloadBytes = JSON.writeValueAsBytes(payload);

      if (headerBytes.length > 2 * 1024) {
        throw new IllegalArgumentException("JWS header exceeds 2 KiB");
      }
      if (payloadBytes.length > 16 * 1024) {
        throw new IllegalArgumentException("JWS payload exceeds 16 KiB");
      }

      var input =
          BASE64URL.encodeToString(headerBytes) + "." + BASE64URL.encodeToString(payloadBytes);
      return input + "." + BASE64URL.encodeToString(signer.sign(input, key));
    } catch (JsonProcessingException | IllegalStateException exception) {
      throw new IllegalStateException("Failed to sign token", exception);
    }
  }
}
