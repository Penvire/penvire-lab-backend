package com.penvire.lab.identity.domain.client;

import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

/**
 * A registered OAuth client (ADR 0002). Tokens for it are signed with one algorithm per token type;
 * clients that need another algorithm are registered separately.
 */
public record OAuthClient(
    String clientId,
    Set<String> redirectUris,
    Set<String> allowedScopes,
    Set<String> allowedAudiences,
    SigningKeyAlgorithm idTokenAlgorithm,
    SigningKeyAlgorithm accessTokenAlgorithm) {

  public OAuthClient {
    if (clientId.isBlank()) {
      throw new IllegalArgumentException("clientId cannot be blank");
    }
    if (redirectUris.isEmpty()) {
      throw new IllegalArgumentException("redirectUris cannot be empty");
    }
    if (allowedScopes.isEmpty()) {
      throw new IllegalArgumentException("allowedScopes cannot be empty");
    }
    if (allowedAudiences.isEmpty()) {
      throw new IllegalArgumentException("allowedAudiences cannot be empty");
    }
    redirectUris.forEach(OAuthClient::requireRegistrableRedirectUri);

    redirectUris = Set.copyOf(redirectUris);
    allowedScopes = Set.copyOf(allowedScopes);
    allowedAudiences = Set.copyOf(allowedAudiences);
  }

  /** Exact string comparison (RFC 9700 §2.1): no normalization, prefix or wildcard matching. */
  public boolean allowsRedirectUri(String redirectUri) {
    return redirectUris.contains(redirectUri);
  }

  public boolean allowsScopes(Set<String> scopes) {
    return allowedScopes.containsAll(scopes);
  }

  public boolean allowsAudience(String audience) {
    return allowedAudiences.contains(audience);
  }

  /** Absolute, without fragment (RFC 6749 §3.1.2) and without wildcards. */
  private static void requireRegistrableRedirectUri(String redirectUri) {
    if (redirectUri.contains("*")) {
      throw new IllegalArgumentException("Redirect URI must not contain wildcards");
    }
    URI uri;
    try {
      uri = new URI(redirectUri);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("Redirect URI is not a valid URI", e);
    }
    if (!uri.isAbsolute() || uri.getHost() == null) {
      throw new IllegalArgumentException("Redirect URI must be absolute");
    }
    if (uri.getRawFragment() != null) {
      throw new IllegalArgumentException("Redirect URI must not contain a fragment");
    }
  }
}
