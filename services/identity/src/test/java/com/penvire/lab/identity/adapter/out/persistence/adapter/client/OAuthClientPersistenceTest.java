package com.penvire.lab.identity.adapter.out.persistence.adapter.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.identity.adapter.out.persistence.entity.client.OAuthClientEntityRepository;
import com.penvire.lab.identity.application.port.out.client.OAuthClientPersistencePort;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class OAuthClientPersistenceTest {

  @Inject OAuthClientPersistencePort clients;
  @Inject OAuthClientEntityRepository clientEntities;

  @BeforeEach
  @AfterEach
  void emptyTable() {
    QuarkusTransaction.requiringNew().run(() -> clientEntities.deleteAll());
  }

  @Test
  void storesAndFindsClientWithAllSettings() {
    OAuthClient web =
        new OAuthClient(
            "penvire-web",
            Set.of("https://app.example.com/callback", "https://app.example.com/silent-renew"),
            Set.of("account:read", "engagement:read", "evidence:write"),
            Set.of("engagement", "evidence"),
            SigningKeyAlgorithm.RS256,
            SigningKeyAlgorithm.ML_DSA_65);

    QuarkusTransaction.requiringNew().run(() -> clients.insert(web));

    assertEquals(
        Optional.of(web),
        QuarkusTransaction.requiringNew().call(() -> clients.findByClientId("penvire-web")));
  }

  @Test
  void keepsClientsApart() {
    OAuthClient web = client("penvire-web", "https://app.example.com/callback");
    OAuthClient cli = client("penvire-cli", "http://127.0.0.1:8765/callback");

    QuarkusTransaction.requiringNew()
        .run(() -> {
          clients.insert(web);
          clients.insert(cli);
        });

    assertEquals(
        Optional.of(web),
        QuarkusTransaction.requiringNew().call(() -> clients.findByClientId("penvire-web")));
    assertEquals(
        Optional.of(cli),
        QuarkusTransaction.requiringNew().call(() -> clients.findByClientId("penvire-cli")));
  }

  @Test
  void findsNothingForUnknownClient() {
    QuarkusTransaction.requiringNew()
        .run(() -> clients.insert(client("penvire-web", "https://app.example.com/callback")));

    assertTrue(
        QuarkusTransaction.requiringNew()
            .call(() -> clients.findByClientId("penvire-unknown"))
            .isEmpty());
  }

  @Test
  void matchesClientIdExactly() {
    QuarkusTransaction.requiringNew()
        .run(() -> clients.insert(client("penvire-web", "https://app.example.com/callback")));

    for (String lookalike :
        new String[] {"Penvire-Web", "penvire-web ", " penvire-web", "penvire"}) {
      assertTrue(
          QuarkusTransaction.requiringNew().call(() -> clients.findByClientId(lookalike)).isEmpty(),
          lookalike);
    }
  }

  @Test
  void databaseRejectsDuplicateClientId() {
    QuarkusTransaction.requiringNew()
        .run(() -> clients.insert(client("penvire-web", "https://app.example.com/callback")));

    OAuthClient sameId = client("penvire-web", "https://other.example.com/callback");
    assertThrows(
        PersistenceException.class,
        () ->
            QuarkusTransaction.requiringNew()
                .run(() -> {
                  clients.insert(sameId);
                  clientEntities.flush();
                }));
  }

  private static OAuthClient client(String clientId, String redirectUri) {
    return new OAuthClient(
        clientId,
        Set.of(redirectUri),
        Set.of("account:read"),
        Set.of("engagement"),
        SigningKeyAlgorithm.ML_DSA_65,
        SigningKeyAlgorithm.ML_DSA_65);
  }
}
