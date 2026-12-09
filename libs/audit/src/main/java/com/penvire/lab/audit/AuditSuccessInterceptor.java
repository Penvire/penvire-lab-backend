package com.penvire.lab.audit;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;

/**
 * Inner {@link Audited} interceptor (priority {@code LIBRARY_BEFORE}) running inside the use case's
 * {@code @Transactional} boundary so {@code SUCCESS} commits atomically with business state (ADR
 * 0008).
 */
@Audited
@Interceptor
@Priority(Interceptor.Priority.LIBRARY_BEFORE)
class AuditSuccessInterceptor {

  private final AuditScope scope;
  private final AuditRecorder recorder;

  AuditSuccessInterceptor(AuditScope scope, AuditRecorder recorder) {
    this.scope = scope;
    this.recorder = recorder;
  }

  @AroundInvoke
  Object record(InvocationContext context) throws Exception {
    Object result = context.proceed();
    AuditScope.Frame frame = scope.current();

    try {
      recorder.record(frame, Outcome.SUCCESS, null);
    } catch (RuntimeException recording) {
      frame.recordingFailed = true;
      throw recording;
    }
    return result;
  }
}
