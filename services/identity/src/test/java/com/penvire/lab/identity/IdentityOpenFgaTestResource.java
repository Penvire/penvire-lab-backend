package com.penvire.lab.identity;

import com.penvire.lab.fga.OpenFgaTestServer;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public final class IdentityOpenFgaTestResource implements QuarkusTestResourceLifecycleManager {

  private @Nullable OpenFgaTestServer server;

  @Override
  public Map<String, String> start() {
    server = OpenFgaTestServer.start();
    return Map.of(
        "penvire.fga.api-url", server.apiUrl().toString(),
        "penvire.fga.store-id", server.storeId(),
        "penvire.fga.authorization-model-id", server.authorizationModelId(),
        "penvire.fga.max-retries", "0");
  }

  @Override
  public void stop() {
    if (server != null) {
      server.close();
      server = null;
    }
  }
}
