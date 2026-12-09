package com.penvire.lab.audit;

import io.quarkus.logging.Log;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Outer {@link Audited} interceptor (priority {@code PLATFORM_BEFORE + 100}) running outside
 * Quarkus security checks and {@code @Transactional} (ADR 0008). Opens the audit frame and records
 * listed {@code DENIED} / {@code FAILED} exceptions in a fresh transaction after rollback.
 */
@Audited
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 100)
class AuditInterceptor {

  private final AuditScope scope;
  private final AuditRecorder recorder;

  @Inject
  AuditInterceptor(AuditScope scope, AuditRecorder recorder) {
    this.scope = scope;
    this.recorder = recorder;
  }

  @AroundInvoke
  Object record(InvocationContext context) throws Exception {
    Audited audited = declared(context);
    AuditScope.Frame frame = scope.enter(audited);

    try {
      return context.proceed();
    } catch (Exception failure) {
      if (!frame.recordingFailed) {
        recordFailure(audited, frame, failure);
      }
      throw failure;
    } finally {
      scope.exit();
    }
  }

  private static Audited declared(InvocationContext context) {
    if (!context.getMethod().isAnnotationPresent(Audited.class)) {
      throw new IllegalStateException(
          context.getMethod() + " must declare @Audited itself, not inherit it from its class");
    }

    Audited audited = context.getInterceptorBinding(Audited.class);
    for (Class<? extends Exception> denied : audited.deniedOn()) {
      for (Class<? extends Exception> failed : audited.failedOn()) {
        if (denied.equals(failed)) {
          throw new IllegalStateException(
              context.getMethod() + " lists " + denied.getName() + " as both denied and failed");
        }
      }
    }

    requireKnownPaths(context, audited);
    return audited;
  }

  private static void requireKnownPaths(InvocationContext context, Audited audited) {
    Class<?> state = audited.state();
    boolean hasRules = audited.pathOnly().length > 0 || audited.ignore().length > 0;

    if (state == void.class) {
      if (hasRules) {
        throw new IllegalStateException(
            context.getMethod() + " lists audit paths but declares no state");
      }
      return;
    }

    if (!state.isRecord()) {
      throw new IllegalStateException(
          context.getMethod() + " declares " + state.getName() + " as state, which is no record");
    }

    Set<String> paths = StateChanges.paths(state);
    for (String[] rules : List.of(audited.pathOnly(), audited.ignore())) {
      for (String path : rules) {
        if (!paths.contains(path)) {
          throw new IllegalStateException(
              context.getMethod() + " lists " + path + ", which " + state.getName() + " has not");
        }
      }
    }
  }

  private void recordFailure(Audited audited, AuditScope.Frame frame, Exception failure) {
    Outcome outcome = outcomeOf(audited, failure);
    if (outcome == null) {
      return;
    }
    String reason = failure instanceof AuditReason known ? known.auditReason() : "error";

    try {
      QuarkusTransaction.requiringNew().run(() -> recorder.record(frame, outcome, reason));
    } catch (RuntimeException recording) {
      Log.errorf(recording, "Could not record %s of %s", outcome, frame.action);
      failure.addSuppressed(recording);
    }
  }

  private static @Nullable Outcome outcomeOf(Audited audited, Exception failure) {
    if (matches(audited.deniedOn(), failure)) {
      return Outcome.DENIED;
    }
    if (matches(audited.failedOn(), failure)) {
      return Outcome.FAILED;
    }
    return null;
  }

  private static boolean matches(Class<? extends Exception>[] types, Exception failure) {
    for (Class<? extends Exception> type : types) {
      if (type.isInstance(failure)) {
        return true;
      }
    }
    return false;
  }
}
