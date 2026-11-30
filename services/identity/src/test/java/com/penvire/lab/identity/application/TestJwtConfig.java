package com.penvire.lab.identity.application;

import static org.junit.jupiter.api.Assertions.fail;

import com.penvire.lab.identity.config.JwtConfig;
import java.time.Duration;

record TestJwtConfig(Duration accessTokenLifetime, Duration idTokenLifetime) implements JwtConfig {
  TestJwtConfig(Duration lifetime) {
    this(lifetime, lifetime);
  }

  @Override
  public AccessToken accessToken() {
    return this::accessTokenLifetime;
  }

  @Override
  public IdToken idToken() {
    return this::idTokenLifetime;
  }

  @Override
  public RefreshToken refreshToken() {
    return fail("Token issuance must not read refresh-token settings");
  }
}
