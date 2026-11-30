package com.penvire.lab.jwt.validation;

public enum JwtType {
  ACCESS("at+jwt"),
  ID("JWT");

  private final String headerValue;

  JwtType(String headerValue) {
    this.headerValue = headerValue;
  }

  public String headerValue() {
    return headerValue;
  }
}
