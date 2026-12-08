package com.penvire.lab.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProblemOccurrenceTest {

  @Test
  void noneShowsNothingBeyondTheType() {
    var none = ProblemOccurrence.NONE;

    assertNull(none.detail());
    assertTrue(none.properties().isEmpty());
    assertNull(none.retryAfter());
    assertTrue(none.headers().isEmpty());
  }

  @Test
  void eachWitherKeepsWhatWasSetBefore() {
    var occurrence =
        ProblemOccurrence.NONE
            .withDetail("The order was already shipped.")
            .withProperty("currentVersion", 7)
            .withProperty("orderId", "42")
            .withRetryAfter(Duration.ofSeconds(30))
            .withHeader("Cache-Control", "no-store");

    assertEquals("The order was already shipped.", occurrence.detail());
    assertEquals(Map.of("currentVersion", 7, "orderId", "42"), occurrence.properties());
    assertEquals(Duration.ofSeconds(30), occurrence.retryAfter());
    assertEquals(Map.of("Cache-Control", "no-store"), occurrence.headers());
  }

  @Test
  void withPropertyReplacesAnEarlierValue() {
    var occurrence =
        ProblemOccurrence.NONE.withProperty("currentVersion", 6).withProperty("currentVersion", 7);

    assertEquals(Map.of("currentVersion", 7), occurrence.properties());
  }

  @Test
  void propertiesCannotChangeAfterConstruction() {
    var properties = new HashMap<String, Object>();
    properties.put("currentVersion", 7);
    var occurrence = new ProblemOccurrence(null, properties, null, Map.of());

    properties.put("leaked", "later");

    assertEquals(Map.of("currentVersion", 7), occurrence.properties());
    assertThrows(
        UnsupportedOperationException.class, () -> occurrence.properties().put("other", 1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"type", "title", "status", "detail", "instance", "traceId"})
  void rejectsPropertiesThatWouldShadowStandardOrTraceMembers(String name) {
    assertThrows(
        IllegalArgumentException.class, () -> ProblemOccurrence.NONE.withProperty(name, "x"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "CurrentVersion", "current-version", "current_version", "1st"})
  void rejectsPropertyNamesThatAreNotCamelCase(String name) {
    assertThrows(
        IllegalArgumentException.class, () -> ProblemOccurrence.NONE.withProperty(name, "x"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\t\n", "\u2003"})
  void aBlankDetailMeansNoDetail(String blank) {
    assertNull(ProblemOccurrence.NONE.withDetail(blank).detail());
  }

  @Test
  void stripsSurroundingWhitespaceFromTheDetail() {
    var occurrence = ProblemOccurrence.NONE.withDetail("\u2003 The order was already shipped.\n");

    assertEquals("The order was already shipped.", occurrence.detail());
  }

  @Test
  void rejectsANegativeRetryAfter() {
    assertThrows(
        IllegalArgumentException.class,
        () -> ProblemOccurrence.NONE.withRetryAfter(Duration.ofSeconds(-1)));
  }

  @Test
  void allowsRetryingImmediately() {
    assertEquals(Duration.ZERO, ProblemOccurrence.NONE.withRetryAfter(Duration.ZERO).retryAfter());
  }

  @Test
  void withHeaderReplacesEarlierValueCaseInsensitively() {
    var occurrence =
        ProblemOccurrence.NONE
            .withHeader("WWW-Authenticate", "Bearer")
            .withHeader("www-authenticate", "Bearer error=\"insufficient_user_authentication\"");

    assertEquals(
        Map.of("www-authenticate", "Bearer error=\"insufficient_user_authentication\""),
        occurrence.headers());
  }

  @Test
  void headersCannotChangeAfterConstruction() {
    var headers = new HashMap<String, String>();
    headers.put("Cache-Control", "no-store");
    var occurrence = new ProblemOccurrence(null, Map.of(), null, headers);

    headers.put("X-Other", "leaked");

    assertEquals(Map.of("Cache-Control", "no-store"), occurrence.headers());
    assertThrows(
        UnsupportedOperationException.class, () -> occurrence.headers().put("X-Other", "blocked"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Content-Type",
        "content-type",
        "Retry-After",
        "retry-after",
        "X-Trace-Id",
        "x-trace-id"
      })
  void rejectsReservedHeaders(String name) {
    assertThrows(
        IllegalArgumentException.class, () -> ProblemOccurrence.NONE.withHeader(name, "value"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "Bad Header", "1Header", "Header:Name"})
  void rejectsInvalidHeaderNames(String name) {
    assertThrows(
        IllegalArgumentException.class, () -> ProblemOccurrence.NONE.withHeader(name, "value"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "ok\r\nInjected: yes", "ok\nInjected: yes", "ok\rInjected: yes"})
  void rejectsBlankOrMultilineHeaderValues(String value) {
    assertThrows(
        IllegalArgumentException.class,
        () -> ProblemOccurrence.NONE.withHeader("Cache-Control", value));
  }

  @Test
  void rejectsDuplicateHeaderNamesIgnoringCase() {
    var headers = Map.of("Cache-Control", "no-store", "cache-control", "private");

    assertThrows(
        IllegalArgumentException.class, () -> new ProblemOccurrence(null, Map.of(), null, headers));
  }
}
