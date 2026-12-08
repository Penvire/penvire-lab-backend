package com.penvire.lab.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class MutableClockTest {

  private static final Instant START = Instant.parse("2026-12-08T12:00:00Z");

  @Test
  void defaultsToUtcAtInitialInstant() {
    MutableClock clock = new MutableClock(START);

    assertEquals(START, clock.instant());
    assertEquals(ZoneOffset.UTC, clock.getZone());
  }

  @Test
  void supportsCustomZone() {
    ZoneId zurich = ZoneId.of("Europe/Zurich");
    MutableClock clock = new MutableClock(START, zurich);

    assertEquals(START, clock.instant());
    assertEquals(zurich, clock.getZone());
  }

  @Test
  void advancesByDuration() {
    MutableClock clock = new MutableClock(START);

    clock.advance(Duration.ofMinutes(5));
    assertEquals(START.plus(Duration.ofMinutes(5)), clock.instant());

    clock.advance(Duration.ZERO);
    assertEquals(START.plus(Duration.ofMinutes(5)), clock.instant());

    clock.advance(Duration.ofMinutes(-2));
    assertEquals(START.plus(Duration.ofMinutes(3)), clock.instant());
  }

  @Test
  void setsExplicitInstant() {
    MutableClock clock = new MutableClock(START);
    Instant target = Instant.parse("2027-01-01T00:00:00Z");

    clock.set(target);

    assertEquals(target, clock.instant());
  }

  @Test
  void withZoneSharesMutableInstant() {
    MutableClock utcClock = new MutableClock(START);
    ZoneId zurich = ZoneId.of("Europe/Zurich");
    Clock zurichView = utcClock.withZone(zurich);

    assertEquals(zurich, zurichView.getZone());
    assertEquals(START, zurichView.instant());

    utcClock.advance(Duration.ofSeconds(30));

    assertEquals(START.plusSeconds(30), zurichView.instant());
    assertEquals(ZoneOffset.UTC, utcClock.getZone());
  }

  @Test
  @SuppressWarnings("NullAway")
  void rejectsNullArguments() {
    MutableClock clock = new MutableClock(START);

    assertThrows(NullPointerException.class, () -> new MutableClock(null));
    assertThrows(NullPointerException.class, () -> new MutableClock(null, ZoneOffset.UTC));
    assertThrows(NullPointerException.class, () -> new MutableClock(START, null));
    assertThrows(NullPointerException.class, () -> clock.advance(null));
    assertThrows(NullPointerException.class, () -> clock.set(null));
    assertThrows(NullPointerException.class, () -> clock.withZone(null));
  }

  @Test
  void concurrentAdvancesDoNotLoseUpdates() throws Exception {
    MutableClock clock = new MutableClock(START);
    int threads = 8;
    int incrementsPerThread = 250;

    try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
      List<Callable<Void>> tasks = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        tasks.add(() -> {
          for (int j = 0; j < incrementsPerThread; j++) {
            clock.advance(Duration.ofMillis(1));
          }
          return null;
        });
      }
      pool.invokeAll(tasks);
    }

    assertEquals(START.plusMillis((long) threads * incrementsPerThread), clock.instant());
  }
}
