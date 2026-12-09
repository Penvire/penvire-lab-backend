package com.penvire.lab.audit;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayDeque;
import java.util.Deque;
import org.jspecify.annotations.Nullable;

/**
 * Per-call context where an {@link Audited} method reports its target, tenant, explicit actor, and
 * before/after state. Nested audited calls each get their own frame on the calling thread.
 */
@ApplicationScoped
public class AuditScope {

  private final ThreadLocal<Deque<Frame>> frames = ThreadLocal.withInitial(ArrayDeque::new);

  /** Reports the resource ID acted on. */
  public void target(String targetId) {
    current().targetId = targetId;
  }

  /** Reports the owning tenant ID for {@code ce_tenantid}. */
  public void tenant(String tenantId) {
    if (tenantId.isBlank()) {
      throw new IllegalArgumentException("tenantId must not be blank");
    }
    current().tenantId = tenantId;
  }

  /** Sets an explicit actor (for example in token exchange or deferred worker execution). */
  public void actor(AuditActor actor) {
    current().actor = actor;
  }

  /**
   * Reports the before/after state of the change; {@code SUCCESS} records differing fields. Pass
   * {@code null} for {@code before} on create and for {@code after} on delete.
   */
  public void state(@Nullable Object before, @Nullable Object after) {
    Frame frame = current();
    Class<?> type = frame.audited.state();
    if (type == void.class) {
      throw new IllegalStateException(frame.action + " declares no state in @Audited");
    }

    requireType(type, before);
    requireType(type, after);
    frame.before = before;
    frame.after = after;
    frame.stateReported = true;
  }

  Frame enter(Audited audited) {
    Frame frame = new Frame(audited);
    frames.get().push(frame);
    return frame;
  }

  Frame current() {
    Frame frame = frames.get().peek();
    if (frame == null) {
      frames.remove();
      throw new IllegalStateException("No @Audited method is running on this thread");
    }
    return frame;
  }

  void exit() {
    Deque<Frame> stack = frames.get();
    stack.pop();
    if (stack.isEmpty()) {
      frames.remove();
    }
  }

  private static void requireType(Class<?> type, @Nullable Object side) {
    if (side != null && !type.isInstance(side)) {
      throw new IllegalStateException(
          side.getClass().getName()
              + " reported as state, but @Audited declares "
              + type.getName());
    }
  }

  static final class Frame {
    final Audited audited;
    final String action;
    boolean recordingFailed;
    @Nullable String targetId;
    @Nullable String tenantId;
    @Nullable AuditActor actor;
    boolean stateReported;
    @Nullable Object before;
    @Nullable Object after;

    private Frame(Audited audited) {
      this.audited = audited;
      this.action = audited.value();
    }
  }
}
