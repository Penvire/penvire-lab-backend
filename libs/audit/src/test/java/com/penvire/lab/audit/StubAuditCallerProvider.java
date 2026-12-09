package com.penvire.lab.audit;

import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;

/** Controllable {@link AuditCallerProvider} for tests; defaults to empty so fallback runs. */
@Singleton
public class StubAuditCallerProvider implements AuditCallerProvider {

  private final AtomicReference<@Nullable AuditActor> actor = new AtomicReference<>();
  private final AtomicReference<@Nullable String> tenantId = new AtomicReference<>();

  void set(@Nullable AuditActor actor, @Nullable String tenantId) {
    this.actor.set(actor);
    this.tenantId.set(tenantId);
  }

  void clear() {
    this.actor.set(null);
    this.tenantId.set(null);
  }

  @Override
  public Optional<AuditActor> currentActor() {
    return Optional.ofNullable(actor.get());
  }

  @Override
  public Optional<String> currentTenantId() {
    return Optional.ofNullable(tenantId.get());
  }
}
