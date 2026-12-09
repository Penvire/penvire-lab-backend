package com.penvire.lab.event;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CloudEvents {@code dataschema} attribute identifying an Avro schema revision as {@code
 * urn:penvire-lab:schema:<fullName>:<revision>} (ADR 0004).
 */
public record DataSchema(String fullName, int revision) {

  private static final String PREFIX = "urn:penvire-lab:schema:";
  private static final Pattern FULL_NAME =
      Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*");
  private static final Pattern URN =
      Pattern.compile(Pattern.quote(PREFIX) + "(" + FULL_NAME.pattern() + "):([1-9][0-9]*)");

  public DataSchema {
    if (!FULL_NAME.matcher(fullName).matches()) {
      throw new IllegalArgumentException("Invalid Avro schema full name: " + fullName);
    }

    if (revision < 1) {
      throw new IllegalArgumentException("Invalid Avro schema revision: " + revision);
    }
  }

  /** Parses a Penvire Lab schema URN from an incoming CloudEvent */
  public static DataSchema parse(String urn) {
    Matcher matcher = URN.matcher(urn);
    if (!matcher.matches()) {
      throw new IllegalArgumentException("Invalid Penvire Lab schema URN: " + urn);
    }

    return new DataSchema(matcher.group(1), Integer.parseInt(matcher.group(2)));
  }

  public String urn() {
    return PREFIX + fullName + ":" + revision;
  }
}
