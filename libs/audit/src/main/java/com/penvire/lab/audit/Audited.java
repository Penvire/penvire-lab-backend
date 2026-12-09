package com.penvire.lab.audit;

import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.util.Nonbinding;
import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Records an audit event for every call of the annotated use case method (ADR 0006, ADR 0008).
 *
 * <p>Declare it on each method. Type-level placement exists solely so the library's interceptors
 * can bind it; placing it on a use case class fails every call.
 */
@InterceptorBinding
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface Audited {

  /**
   * Action name formatted as {@code <service>.<resource>.<verb>}, for example {@code
   * evidence.item.download}. The service prefix must match this service; the resource becomes
   * {@code targetType}.
   */
  @Nonbinding
  String value() default "";

  /**
   * Exceptions recorded as {@code DENIED} (subclasses match; takes precedence over {@link
   * #failedOn}). Defaults to Quarkus security refusals.
   */
  @Nonbinding
  Class<? extends Exception>[] deniedOn() default {
    ForbiddenException.class, UnauthorizedException.class
  };

  /**
   * Security-relevant failure exceptions recorded as {@code FAILED} (subclasses match). Empty by
   * default so routine operational errors stay in logs and traces.
   */
  @Nonbinding
  Class<? extends Exception>[] failedOn() default {};

  /**
   * Record type of the state reported via {@link AuditScope#state}. Nested records are walked into
   * with dotted paths; all other fields are serialized whole as JSON.
   */
  @Nonbinding
  Class<?> state() default void.class;

  /** Paths of {@link #state} recorded by path only, without old/new values. */
  @Nonbinding
  String[] pathOnly() default {};

  /**
   * Paths of {@link #state} excluded from {@code changes}; takes precedence over {@link #pathOnly}.
   */
  @Nonbinding
  String[] ignore() default {};

  /**
   * Types (and their subtypes) excluded from {@code changes} wherever they appear in {@link
   * #state}.
   */
  @Nonbinding
  Class<?>[] ignoreTypes() default {};
}
