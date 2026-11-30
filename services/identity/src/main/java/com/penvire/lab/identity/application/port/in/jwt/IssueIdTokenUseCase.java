package com.penvire.lab.identity.application.port.in.jwt;

import com.penvire.lab.identity.domain.client.OAuthClient;
import org.jspecify.annotations.Nullable;

/**
 * Internal OIDC ID-token issuance (unauthenticated by itself). Only call from OAuth token-grant
 * flows; do not expose directly on a user-facing REST endpoint.
 */
public interface IssueIdTokenUseCase {
  /** Returns a signed compact JWS ID token without a nonce */
  default String issueIdToken(String subject, OAuthClient client) {
    return issueIdToken(subject, client, null);
  }

  String issueIdToken(String subject, OAuthClient client, @Nullable String nonce);
}
