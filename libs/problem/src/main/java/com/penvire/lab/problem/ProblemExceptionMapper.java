package com.penvire.lab.problem;

import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;
import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.net.URI;
import java.time.Duration;

/** Maps {@link ProblemException} instances to RFC 9457 problem responses. */
@Provider
@Priority(Priorities.USER)
public final class ProblemExceptionMapper extends ExceptionMapperBase<ProblemException>
    implements ExceptionMapper<ProblemException> {

  private static final String TYPE_PREFIX = "urn:penvire:problem:";

  ProblemExceptionMapper(PostProcessorsRegistry postProcessorsRegistry) {
    super(postProcessorsRegistry);
  }

  @Override
  protected HttpProblem toProblem(ProblemException exception) {
    ProblemType type = exception.type();
    ProblemOccurrence occurrence = exception.occurrence();

    HttpProblem.Builder builder =
        HttpProblem.builder()
            .withType(URI.create(TYPE_PREFIX + type.code()))
            .withStatus(type.kind().getStatus())
            .withTitle(type.title());

    String detail = occurrence.detail();
    if (detail != null) {
      builder.withDetail(detail);
    }

    occurrence.properties().forEach(builder::with);
    occurrence.headers().forEach(builder::withHeader);

    Duration retryAfter = occurrence.retryAfter();
    if (retryAfter != null) {
      builder.withHeader("Retry-After", Math.ceilDiv(retryAfter.toMillis(), 1000));
    }

    return builder.build();
  }
}
