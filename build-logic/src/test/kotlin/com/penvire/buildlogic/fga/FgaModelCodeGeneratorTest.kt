package com.penvire.buildlogic.fga

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

class FgaModelCodeGeneratorTest {

    @TempDir
    lateinit var tempDir: Path

    private val generator = FgaModelCodeGenerator("com.penvire.lab.fga.schema")

    @Test
    fun generatesTypesRelationsAndResourcesSkippingSubjectOnlyTypes() {
        val modelJson =
            """
            {
              "schema_version": "1.2",
              "type_definitions": [
                { "type": "user" },
                { "type": "client" },
                {
                  "type": "platform",
                  "relations": {
                    "manage_platform_grants": {},
                    "admin": {},
                    "account_read": {}
                  }
                }
              ]
            }
            """.trimIndent()

        val files = generator.generate(modelJson)

        assertEquals(
            setOf(
                "com/penvire/lab/fga/schema/package-info.java",
                "com/penvire/lab/fga/schema/FgaModelType.java",
                "com/penvire/lab/fga/schema/PlatformPermission.java",
                "com/penvire/lab/fga/schema/PlatformResource.java",
            ),
            files.keys,
        )

        val modelType = files.getValue("com/penvire/lab/fga/schema/FgaModelType.java")
        assertTrue(
            modelType.contains(
                """
                |public enum FgaModelType implements FgaType {
                |  CLIENT("client"),
                |  PLATFORM("platform"),
                |  USER("user");
                """.trimMargin(),
            ),
        )

        val permissions = files.getValue("com/penvire/lab/fga/schema/PlatformPermission.java")
        assertTrue(
            permissions.contains(
                """
                |public enum PlatformPermission implements FgaRelation {
                |  ACCOUNT_READ("account_read"),
                |  ADMIN("admin"),
                |  MANAGE_PLATFORM_GRANTS("manage_platform_grants");
                """.trimMargin(),
            ),
        )

        val resource = files.getValue("com/penvire/lab/fga/schema/PlatformResource.java")
        assertTrue(resource.contains("public record PlatformResource(String id) implements FgaResource"))
        assertTrue(resource.contains("FgaValidation.requireId(id);"))
        assertTrue(resource.contains("return FgaObject.of(FgaModelType.PLATFORM, id);"))
    }

    @Test
    fun convertsSnakeCaseTypesToPascalCaseClasses() {
        val modelJson =
            """
            {
              "schema_version": "1.2",
              "type_definitions": [
                {
                  "type": "custom_app",
                  "relations": {
                    "can_manage": {}
                  }
                }
              ]
            }
            """.trimIndent()

        val files = generator.generate(modelJson)

        assertTrue(files.containsKey("com/penvire/lab/fga/schema/CustomAppPermission.java"))
        assertTrue(files.containsKey("com/penvire/lab/fga/schema/CustomAppResource.java"))
        assertTrue(
            files
                .getValue("com/penvire/lab/fga/schema/CustomAppResource.java")
                .contains("FgaObject.of(FgaModelType.CUSTOM_APP, id)"),
        )
    }

    @Test
    fun writeToClearsStaleGeneratedFilesOnRegeneration() {
        val stale = tempDir.resolve("com/penvire/lab/fga/schema/OldResource.java")
        Files.createDirectories(stale.parent)
        Files.writeString(stale, "stale")

        val modelJson =
            """
            {
              "schema_version": "1.2",
              "type_definitions": [
                { "type": "user" }
              ]
            }
            """.trimIndent()

        generator.writeTo(modelJson, tempDir)

        assertFalse(Files.exists(stale))
        assertTrue(Files.exists(tempDir.resolve("com/penvire/lab/fga/schema/FgaModelType.java")))
        assertTrue(Files.exists(tempDir.resolve("com/penvire/lab/fga/schema/package-info.java")))
    }

    @Test
    fun rejectsInvalidModelJsonAndUnsafeIdentifiers() {
        assertThrows<IllegalArgumentException> { FgaModelCodeGenerator("Invalid.Pkg") }
        assertThrows<IllegalArgumentException> { generator.generate("   ") }
        assertThrows<IllegalArgumentException> { generator.generate("{not json") }
        assertThrows<IllegalArgumentException> {
            generator.generate("""{"type_definitions":[{"type":"user"}]}""")
        }
        assertThrows<IllegalArgumentException> {
            generator.generate("""{"schema_version":"1.2","type_definitions":[]}""")
        }
        assertThrows<IllegalArgumentException> {
            generator.generate("""{"schema_version":"1.2","type_definitions":[{"type":"bad-type"}]}""")
        }
        assertThrows<IllegalArgumentException> {
            generator.generate(
                """{"schema_version":"1.2","type_definitions":[{"type":"platform","relations":{"bad:rel":{}}}]}""",
            )
        }
        assertThrows<IllegalArgumentException> {
            generator.generate(
                """{"schema_version":"1.2","type_definitions":[{"type":"foo_bar","relations":{"a":{}}},{"type":"foobar","relations":{"a":{}}}]}""",
            )
        }
    }
}
