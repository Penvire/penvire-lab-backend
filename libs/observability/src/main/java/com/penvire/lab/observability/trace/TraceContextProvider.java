package com.penvire.lab.observability.trace;

import java.util.Optional;

/** Reads correlation identifiers from the active trace context. */
@FunctionalInterface
public interface TraceContextProvider {

  /** Returns the active W3C trace ID, or empty when no valid span is active. */
  Optional<String> currentTraceId();
}
