package com.penvire.lab.security.authorization;

import java.util.Objects;

/**
 * Names an OAuth or API-token scope that an operation requires (for example {@code account:read} or
 * {@code engagement:write}). Services implement this on scope enums so required scopes are checked
 * at compile time.
 */
@FunctionalInterface
public interface Scope {

  /** Returns the exact case-sensitive scope token value. */
  String value();

  /**
   * Wraps a validated scope token value.
   *
   * @throws IllegalArgumentException if {@code value} is blank or contains whitespace
   */
  static Scope of(String value) {
    String validated = requireValid(value);
    return () -> validated;
  }

  /** Validates that {@code value} is a non-blank token with no whitespace. */
  static String requireValid(String value) {
    Objects.requireNonNull(value, "scope");
    if (value.isBlank()) {
      throw new IllegalArgumentException("Scope must not be blank");
    }
    for (int i = 0; i < value.length(); i++) {
      if (Character.isWhitespace(value.charAt(i))) {
        throw new IllegalArgumentException("Scope must not contain whitespace: '" + value + "'");
      }
    }
    return value;
  }
}
