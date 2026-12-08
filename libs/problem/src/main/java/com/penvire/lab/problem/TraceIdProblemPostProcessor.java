package com.penvire.lab.problem;

import com.penvire.lab.observability.trace.TraceContextProvider;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;
import jakarta.inject.Singleton;

/** Adds the active trace ID to every rendered problem response as {@code traceId}. */
@Singleton
final class TraceIdProblemPostProcessor implements ProblemPostProcessor {

  private static final String TRACE_ID_PROPERTY = "traceId";
  private static final int PRIORITY = 100;

  private final TraceContextProvider traceContext;

  TraceIdProblemPostProcessor(TraceContextProvider traceContext) {
    this.traceContext = traceContext;
  }

  @Override
  public HttpProblem apply(HttpProblem problem, ProblemContext context) {
    return traceContext
        .currentTraceId()
        .map(traceId -> HttpProblem.builder(problem).with(TRACE_ID_PROPERTY, traceId).build())
        .orElse(problem);
  }

  @Override
  public int priority() {
    return PRIORITY;
  }
}
