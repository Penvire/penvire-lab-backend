package com.penvire.lab.problem;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Client-visible details for a single {@link ProblemType} occurrence (RFC 9457). Never place
 * secrets, internal hosts, or raw exception messages here.
 */
public record ProblemOccurrence(
    @Nullable String detail,
    Map<String, Object> properties,
    @Nullable Duration retryAfter,
    Map<String, String> headers) {

  public static final ProblemOccurrence NONE =
      new ProblemOccurrence(null, Map.of(), null, Map.of());

  private static final Pattern PROPERTY_NAME = Pattern.compile("[a-z][a-zA-Z0-9]*");
  private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9-]*");
  private static final Set<String> RESERVED_PROPERTIES =
      Set.of("type", "title", "status", "detail", "instance", "traceId");
  private static final Set<String> RESERVED_HEADERS =
      Set.of("content-type", "retry-after", "x-trace-id");

  public ProblemOccurrence {
    detail = detail == null || detail.isBlank() ? null : detail.strip();

    properties = Map.copyOf(properties);
    headers = Map.copyOf(headers);

    for (var name : properties.keySet()) {
      if (!PROPERTY_NAME.matcher(name).matches() || RESERVED_PROPERTIES.contains(name)) {
        throw new IllegalArgumentException("Property name must be non-reserved camelCase: " + name);
      }
    }

    if (retryAfter != null && retryAfter.isNegative()) {
      throw new IllegalArgumentException("retryAfter must be non-negative: " + retryAfter);
    }

    Set<String> seenHeaders = new HashSet<>();
    for (Map.Entry<String, String> entry : headers.entrySet()) {
      String name = entry.getKey();
      String value = entry.getValue();
      String normalized = name.toLowerCase(Locale.ROOT);

      if (!HEADER_NAME.matcher(normalized).matches() || RESERVED_HEADERS.contains(normalized)) {
        throw new IllegalArgumentException("Invalid or reserved header name: " + name);
      }

      if (!seenHeaders.add(normalized)) {
        throw new IllegalArgumentException("Duplicate header name: " + name);
      }

      if (value.isBlank() || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
        throw new IllegalArgumentException(
            "Header value must be non-blank and single-line: " + normalized);
      }
    }
  }

  public ProblemOccurrence withDetail(String detail) {
    return new ProblemOccurrence(detail, properties, retryAfter, headers);
  }

  public ProblemOccurrence withProperty(String name, Object value) {
    Map<String, Object> merged = new HashMap<>(properties);
    merged.put(name, value);
    return new ProblemOccurrence(detail, merged, retryAfter, headers);
  }

  public ProblemOccurrence withRetryAfter(Duration retryAfter) {
    return new ProblemOccurrence(detail, properties, retryAfter, headers);
  }

  public ProblemOccurrence withHeader(String name, String value) {
    Map<String, String> merged = new HashMap<>(headers);
    merged.keySet().removeIf(existing -> existing.equalsIgnoreCase(name));
    merged.put(name, value);
    return new ProblemOccurrence(detail, properties, retryAfter, merged);
  }
}
