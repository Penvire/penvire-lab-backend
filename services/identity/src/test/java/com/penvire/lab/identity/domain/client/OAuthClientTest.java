package com.penvire.lab.identity.domain.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OAuthClientTest {

  private static final String CALLBACK = "https://app.example.com/callback";
  private static final String LOOPBACK = "http://127.0.0.1:8765/callback";

  @Test
  void keepsRegisteredSettings() {
    OAuthClient client = client(Set.of(CALLBACK, LOOPBACK));

    assertEquals("penvire-web", client.clientId());
    assertEquals(Set.of(CALLBACK, LOOPBACK), client.redirectUris());
    assertEquals(Set.of("account:read", "engagement:read"), client.allowedScopes());
    assertEquals(Set.of("engagement", "evidence"), client.allowedAudiences());
    assertEquals(SigningKeyAlgorithm.RS256, client.idTokenAlgorithm());
    assertEquals(SigningKeyAlgorithm.ML_DSA_65, client.accessTokenAlgorithm());
  }

  @Test
  void allowsOnlyRegisteredRedirectUris() {
    OAuthClient client = client(Set.of(CALLBACK, LOOPBACK));

    assertTrue(client.allowsRedirectUri(CALLBACK));
    assertTrue(client.allowsRedirectUri(LOOPBACK));
    assertFalse(client.allowsRedirectUri("https://other.example.com/callback"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://app.example.com/callback/",
        "https://app.example.com/callback/evil",
        "https://app.example.com/callbackevil",
        "https://app.example.com/callback?next=/admin",
        "https://app.example.com/callback#fragment",
        "https://app.example.com/Callback",
        "https://APP.example.com/callback",
        "HTTPS://app.example.com/callback",
        "https://app.example.com:443/callback",
        "http://app.example.com/callback",
        "https://evil.app.example.com/callback",
        "https://app.example.com.evil.com/callback",
        "https://app.example.com/%63allback",
        "https://app.example.com/./callback",
        " https://app.example.com/callback",
        "https://app.example.com/callback ",
        ""
      })
  void rejectsRedirectUrisThatAreNotAnExactMatch(String candidate) {
    OAuthClient client = client(Set.of(CALLBACK));

    assertFalse(client.allowsRedirectUri(candidate));
  }

  @Test
  void matchesLoopbackRedirectUrisExactlyIncludingPort() {
    OAuthClient client = client(Set.of(LOOPBACK));

    assertFalse(client.allowsRedirectUri("http://127.0.0.1:9999/callback"));
    assertFalse(client.allowsRedirectUri("http://127.0.0.1/callback"));
    assertFalse(client.allowsRedirectUri("http://localhost:8765/callback"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://*.example.com/callback",
        "https://app.example.com/*",
        "https://app.example.com/callback*",
        "/callback",
        "app.example.com/callback",
        "https://app.example.com/callback#fragment",
        "",
        "   "
      })
  void refusesToRegisterWildcardRelativeOrFragmentRedirectUris(String redirectUri) {
    assertThrows(IllegalArgumentException.class, () -> client(Set.of(CALLBACK, redirectUri)));
  }

  @Test
  void requiresAtLeastOneRedirectUri() {
    assertThrows(IllegalArgumentException.class, () -> client(Set.of()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  void requiresClientId(String clientId) {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new OAuthClient(
                clientId,
                Set.of(CALLBACK),
                Set.of("account:read"),
                Set.of("engagement"),
                SigningKeyAlgorithm.RS256,
                SigningKeyAlgorithm.ML_DSA_65));
  }

  @Test
  void requiresAtLeastOneAudience() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new OAuthClient(
                "penvire-web",
                Set.of(CALLBACK),
                Set.of("account:read"),
                Set.of(),
                SigningKeyAlgorithm.RS256,
                SigningKeyAlgorithm.ML_DSA_65));
  }

  @Test
  void allowsOnlyRegisteredScopes() {
    OAuthClient client = client(Set.of(CALLBACK));

    assertTrue(client.allowsScopes(Set.of("account:read")));
    assertTrue(client.allowsScopes(Set.of("account:read", "engagement:read")));
    assertFalse(client.allowsScopes(Set.of("account:read", "account:write")));
    assertFalse(client.allowsScopes(Set.of("Account:Read")));
    assertFalse(client.allowsScopes(Set.of("account")));
  }

  @Test
  void allowsOnlyRegisteredAudiences() {
    OAuthClient client = client(Set.of(CALLBACK));

    assertTrue(client.allowsAudience("engagement"));
    assertTrue(client.allowsAudience("evidence"));
    assertFalse(client.allowsAudience("identity"));
    assertFalse(client.allowsAudience("Engagement"));
    assertFalse(client.allowsAudience("engagement "));
  }

  @Test
  void copiesSettingsSoLaterChangesToTheInputDoNotLeakIn() {
    Set<String> redirectUris = new HashSet<>(Set.of(CALLBACK));
    Set<String> scopes = new HashSet<>(Set.of("account:read"));
    Set<String> audiences = new HashSet<>(Set.of("engagement"));
    OAuthClient client =
        new OAuthClient(
            "penvire-web",
            redirectUris,
            scopes,
            audiences,
            SigningKeyAlgorithm.RS256,
            SigningKeyAlgorithm.ML_DSA_65);

    redirectUris.add("https://evil.example.com/callback");
    scopes.add("account:write");
    audiences.add("identity");

    assertFalse(client.allowsRedirectUri("https://evil.example.com/callback"));
    assertFalse(client.allowsScopes(Set.of("account:write")));
    assertFalse(client.allowsAudience("identity"));
  }

  @Test
  void exposesSettingsAsUnmodifiableSets() {
    OAuthClient client = client(Set.of(CALLBACK));

    assertThrows(
        UnsupportedOperationException.class,
        () -> client.redirectUris().add("https://evil.example.com/callback"));
    assertThrows(
        UnsupportedOperationException.class, () -> client.allowedScopes().add("account:write"));
    assertThrows(
        UnsupportedOperationException.class, () -> client.allowedAudiences().add("identity"));
  }

  private static OAuthClient client(Set<String> redirectUris) {
    return new OAuthClient(
        "penvire-web",
        redirectUris,
        Set.of("account:read", "engagement:read"),
        Set.of("engagement", "evidence"),
        SigningKeyAlgorithm.RS256,
        SigningKeyAlgorithm.ML_DSA_65);
  }
}
