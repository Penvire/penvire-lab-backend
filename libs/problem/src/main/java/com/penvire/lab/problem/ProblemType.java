package com.penvire.lab.problem;

import java.util.regex.Pattern;

/**
 * Stable problem definition rendered as {@code urn:penvire:problem:<code>}. Declare one constant
 * per failure type in the owning module.
 */
public record ProblemType(String code, ProblemKind kind, String title) {
  private static final Pattern CODE_PATTERN = Pattern.compile("[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*");

  public ProblemType {
    if (!CODE_PATTERN.matcher(code).matches()) {
      throw new IllegalArgumentException(
          "Problem code must be <module>.<name> in lowercase kebab-case: " + code);
    }
    if (title.isBlank()) {
      throw new IllegalArgumentException("Problem title must not be blank");
    }
  }
}
