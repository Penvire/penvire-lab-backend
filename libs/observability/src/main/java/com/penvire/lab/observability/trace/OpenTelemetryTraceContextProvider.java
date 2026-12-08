package com.penvire.lab.observability.trace;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.quarkus.arc.DefaultBean;
import jakarta.inject.Singleton;
import java.util.Optional;

@Singleton
@DefaultBean
final class OpenTelemetryTraceContextProvider implements TraceContextProvider {
  @Override
  public Optional<String> currentTraceId() {
    SpanContext spanContext = Span.current().getSpanContext();
    return spanContext.isValid() ? Optional.of(spanContext.getTraceId()) : Optional.empty();
  }
}
