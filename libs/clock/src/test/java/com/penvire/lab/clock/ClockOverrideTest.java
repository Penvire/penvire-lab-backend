package com.penvire.lab.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(ClockOverrideTest.OverrideProfile.class)
class ClockOverrideTest {

  static final String PROFILE = "custom-clock";
  static final Instant FIXED_START = Instant.parse("2026-12-08T00:00:00Z");

  @Inject Clock clock;

  @Test
  void customProducerReplacesDefaultBeanWithoutAmbiguity() {
    MutableClock mutable = assertInstanceOf(MutableClock.class, clock);
    assertEquals(FIXED_START, clock.instant());

    mutable.advance(Duration.ofHours(2));
    assertEquals(FIXED_START.plus(Duration.ofHours(2)), clock.instant());
  }

  public static class OverrideProfile implements QuarkusTestProfile {
    @Override
    public String getConfigProfile() {
      return PROFILE;
    }
  }

  @ApplicationScoped
  @IfBuildProfile(PROFILE)
  static class CustomClockProducer {
    @Produces
    @Singleton
    Clock customClock() {
      return new MutableClock(FIXED_START);
    }
  }
}
