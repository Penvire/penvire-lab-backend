package com.penvire.lab.observability.trace;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;
import java.io.IOException;

/** Attaches the active trace ID to every HTTP response as {@code X-Trace-Id}. */
@Provider
@Singleton
@Priority(Priorities.HEADER_DECORATOR)
final class TraceIdResponseFilter implements ContainerResponseFilter {

  static final String TRACE_ID_HEADER = "X-Trace-Id";

  private final TraceContextProvider traceContext;

  TraceIdResponseFilter(TraceContextProvider traceContext) {
    this.traceContext = traceContext;
  }

  @Override
  public void filter(
      ContainerRequestContext requestContext, ContainerResponseContext responseContext)
      throws IOException {
    traceContext
        .currentTraceId()
        .ifPresent(traceId -> responseContext.getHeaders().putSingle(TRACE_ID_HEADER, traceId));
  }
}
