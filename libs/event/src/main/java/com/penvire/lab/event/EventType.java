package com.penvire.lab.event;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.avro.Schema;
import org.apache.avro.util.ClassSecurityValidator;

/**
 * CloudEvents {@code type} and {@code source} derived from Avro namespace {@code
 * dev.penvire.lab.<service>.events.v<major>.<RecordName>} (ADR 0004).
 */
public record EventType(String service, String event, int major) {

  private static final Pattern NAMESPACE =
      Pattern.compile("dev\\.penvire\\.lab\\.([a-z][a-z0-9-]*)\\.events\\.v([1-9][0-9]*)");
  private static final Pattern ACRONYM_BOUNDARY = Pattern.compile("([A-Z]+)([A-Z][a-z])");
  private static final Pattern WORD_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

  static {
    // Allow Avro 1.12 to instantiate only generated Penvire Lab event classes (CVE-2024-47561).
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.getGlobal(), type -> isEventNamespace(type.getPackageName())));
  }

  /** Triggers static initialization so Avro trusts Penvire Lab event packages before decoding. */
  public static void ensureTrusted() {}

  public static EventType of(Schema schema) {
    String namespace = schema.getNamespace();
    if (namespace == null) {
      throw new IllegalArgumentException(schema.getFullName() + " has no namespace");
    }

    Matcher matcher = NAMESPACE.matcher(namespace);
    if (!matcher.matches()) {
      throw new IllegalArgumentException(
          schema.getFullName() + " is not in dev.penvire.lab.<service>.events.v<major>");
    }

    return new EventType(
        matcher.group(1), kebab(schema.getName()), Integer.parseInt(matcher.group(2)));
  }

  public static boolean isEventNamespace(String namespace) {
    return NAMESPACE.matcher(namespace).matches();
  }

  public String type() {
    return "dev.penvire.lab." + service + "." + event + ".v" + major;
  }

  public String source() {
    return "/penvire-lab/" + service;
  }

  static String kebab(String recordName) {
    String splitAcronyms = ACRONYM_BOUNDARY.matcher(recordName).replaceAll("$1-$2");
    return WORD_BOUNDARY.matcher(splitAcronyms).replaceAll("$1-$2").toLowerCase(Locale.ROOT);
  }
}
