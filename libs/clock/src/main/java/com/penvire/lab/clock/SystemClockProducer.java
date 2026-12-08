package com.penvire.lab.clock;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Clock;
import java.time.Duration;

@ApplicationScoped
public class SystemClockProducer {

  private static final Duration MICROSECONDS = Duration.ofNanos(1_000);

  @Produces
  @DefaultBean
  @Singleton
  Clock systemClock() {
    return Clock.tick(Clock.systemUTC(), MICROSECONDS);
  }
}
