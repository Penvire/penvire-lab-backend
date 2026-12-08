package com.penvire.lab.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.penvire.lab.clock.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Uuid7IdGeneratorTest {

  private static final Instant START = Instant.parse("2026-12-08T12:00:00Z");

  @Test
  void generatesRfc9562Version7UuidWithClockTimestamp() {
    MutableClock clock = new MutableClock(START);
    Uuid7IdGenerator generator = new Uuid7IdGenerator(clock);

    UUID id = generator.next();

    assertEquals(7, id.version());
    assertEquals(2, id.variant());
    assertEquals(START.toEpochMilli(), id.getMostSignificantBits() >>> 16);
  }

  @Test
  void ordersIdsChronologicallyAsClockAdvances() {
    MutableClock clock = new MutableClock(START);
    Uuid7IdGenerator generator = new Uuid7IdGenerator(clock);

    UUID first = generator.next();
    clock.advance(Duration.ofMillis(1));
    UUID second = generator.next();
    clock.advance(Duration.ofSeconds(10));
    UUID third = generator.next();

    assertTrue(first.toString().compareTo(second.toString()) < 0);
    assertTrue(second.toString().compareTo(third.toString()) < 0);
  }

  @Test
  void generatesUniqueIdsWithinSameMillisecond() {
    MutableClock clock = new MutableClock(START);
    Uuid7IdGenerator generator = new Uuid7IdGenerator(clock);

    Set<UUID> generated = new HashSet<>();
    for (int i = 0; i < 1_000; i++) {
      generated.add(generator.next());
    }

    assertEquals(1_000, generated.size());
  }

  @Test
  void staysMonotonicWhenClockStepsBackward() {
    MutableClock clock = new MutableClock(START);
    Uuid7IdGenerator generator = new Uuid7IdGenerator(clock);

    UUID first = generator.next();
    clock.advance(Duration.ofSeconds(-5));
    UUID second = generator.next();

    assertTrue(first.toString().compareTo(second.toString()) < 0);
  }
}
