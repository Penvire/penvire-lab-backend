package com.penvire.lab.clock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableClock extends Clock {

  private final AtomicReference<Instant> current;
  private final ZoneId zone;

  public MutableClock(Instant initial) {
    this(initial, ZoneOffset.UTC);
  }

  public MutableClock(Instant initial, ZoneId zone) {
    this(new AtomicReference<>(Objects.requireNonNull(initial, "initial")), zone);
  }

  private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
    this.current = current;
    this.zone = Objects.requireNonNull(zone, "zone");
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return new MutableClock(current, zone);
  }

  @Override
  public Instant instant() {
    return current.get();
  }

  public void advance(Duration duration) {
    Objects.requireNonNull(duration, "duration");
    current.updateAndGet(now -> now.plus(duration));
  }

  public void set(Instant instant) {
    current.set(Objects.requireNonNull(instant, "instant"));
  }
}
