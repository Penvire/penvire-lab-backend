package com.penvire.lab.security;

import com.penvire.lab.problem.ProblemException;
import com.penvire.lab.problem.ProblemKind;
import com.penvire.lab.problem.ProblemType;

public class JwksUnavailableException extends ProblemException {

  static final ProblemType UNAVAILABLE =
      new ProblemType(
          "security.jwks-unavailable",
          ProblemKind.UNAVAILABLE,
          "Authentication service unavailable");

  public JwksUnavailableException(String message) {
    super(UNAVAILABLE, message);
  }

  public JwksUnavailableException(String message, Throwable cause) {
    super(UNAVAILABLE, message, cause);
  }
}
