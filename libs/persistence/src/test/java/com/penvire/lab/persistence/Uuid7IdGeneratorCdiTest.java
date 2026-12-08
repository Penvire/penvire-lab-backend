package com.penvire.lab.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

@QuarkusTest
class Uuid7IdGeneratorCdiTest {

  @Inject IdGenerator idGenerator;

  @Test
  void injectsWorkingUuid7Generator() {
    assertNotNull(idGenerator);

    UUID id = idGenerator.next();

    assertEquals(7, id.version());
    assertEquals(2, id.variant());
  }
}
