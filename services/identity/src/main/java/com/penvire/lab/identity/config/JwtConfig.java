package com.penvire.lab.identity.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;
import java.time.Period;

@ConfigMapping(prefix = "penvire.jwt")
public interface JwtConfig {
  AccessToken accessToken();

  IdToken idToken();

  RefreshToken refreshToken();

  interface AccessToken {
    Duration lifetime();
  }

  interface IdToken {
    @WithDefault("PT5M")
    Duration lifetime();
  }

  interface RefreshToken {
    Duration idleTimeout();

    Period absoluteLifetime();
  }
}
