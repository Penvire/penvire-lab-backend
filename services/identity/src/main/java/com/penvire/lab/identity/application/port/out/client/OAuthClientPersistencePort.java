package com.penvire.lab.identity.application.port.out.client;

import com.penvire.lab.identity.domain.client.OAuthClient;
import java.util.Optional;

/** Stores registered OAuth clients. */
public interface OAuthClientPersistencePort {

  /** Stores a new client. A duplicate {@code client_id} fails at flush or commit. */
  OAuthClient insert(OAuthClient client);

  /** The client registered under exactly {@code clientId}, compared case-sensitively. */
  Optional<OAuthClient> findByClientId(String clientId);
}
