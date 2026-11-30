package com.penvire.lab.fga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.penvire.lab.fga.model.FgaObject;
import com.penvire.lab.fga.schema.FgaModelType;
import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GeneratedFgaSchemaTest {

  @Test
  void generatedEnumsMatchBundledFgaModelSchema() {
    FgaModelSchema schema = FgaModelSchema.bundled();

    schema.assertTypesExist(FgaModelType.class);
    assertEquals(schema.types().size(), FgaModelType.values().length);
    schema.assertExactRelations(FgaModelType.PLATFORM, PlatformPermission.class);
  }

  @Test
  void generatedPlatformResourceProducesValidatedFgaObjects() {
    PlatformResource global = PlatformResource.of("global");
    assertEquals("global", global.id());
    assertEquals(new FgaObject("platform", "global"), global.toFgaObject());
    assertEquals("platform:global", global.toFgaObject().formatted());

    UUID id = UUID.randomUUID();
    PlatformResource byUuid = PlatformResource.of(id);
    assertEquals(id.toString(), byUuid.id());
    assertEquals(FgaObject.of(FgaModelType.PLATFORM, id), byUuid.toFgaObject());

    assertThrows(IllegalArgumentException.class, () -> PlatformResource.of("*"));
    assertThrows(IllegalArgumentException.class, () -> PlatformResource.of("bad:id"));
    assertThrows(IllegalArgumentException.class, () -> PlatformResource.of(""));
  }
}
