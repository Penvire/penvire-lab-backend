package com.penvire.lab.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;

@QuarkusTest
class SystemClockProducerTest {

  @Inject Clock clock;

  @Test
  void injectsSystemUtcClockByDefault() {
    assertNotNull(clock);
    assertEquals(ZoneOffset.UTC, clock.getZone());

    Instant before = Instant.now();
    Instant actual = clock.instant();
    Instant after = Instant.now();

    assertEquals(
        actual.truncatedTo(ChronoUnit.MICROS),
        actual,
        () -> "Expected microsecond precision, got " + actual);
    assertTrue(
        !actual.isBefore(before.minus(Duration.ofSeconds(1)))
            && !actual.isAfter(after.plus(Duration.ofSeconds(1))),
        () -> "Expected clock instant close to system UTC, got " + actual);
  }
}
