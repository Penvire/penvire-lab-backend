package com.penvire.buildlogic.fga

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path

/**
 * Generates typed Java `FgaType`, `FgaRelation` (`*Permission`), and `FgaResource` definitions from
 * a compiled OpenFGA authorization model JSON (`dev.penvire.lab:fga-model`, ADR 0010).
 */
class FgaModelCodeGenerator(private val packageName: String) {

    init {
        require(PACKAGE_PATTERN.matches(packageName)) {
            "Invalid Java package name: '$packageName'"
        }
    }

    /** Parses [modelJson] and returns generated relative Java file paths mapped to their source. */
    fun generate(modelJson: String): Map<String, String> {
        val types = parseModel(modelJson)
        val packageDir = packageName.replace('.', '/')
        val files = linkedMapOf<String, String>()

        files["$packageDir/package-info.java"] = renderPackageInfo()
        files["$packageDir/FgaModelType.java"] = renderModelTypes(types)

        for (type in types) {
            if (type.relations.isEmpty()) {
                continue
            }
            val pascal = toPascalCase(type.name)
            files["$packageDir/${pascal}Permission.java"] = renderPermissions(type, pascal)
            files["$packageDir/${pascal}Resource.java"] = renderResource(type, pascal)
        }

        return files
    }

    /** Clears [outputDir] and writes all generated Java sources into it. */
    fun writeTo(modelJson: String, outputDir: Path) {
        val files = generate(modelJson)
        if (Files.exists(outputDir)) {
            Files.walk(outputDir).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { path ->
                    if (path != outputDir) {
                        Files.delete(path)
                    }
                }
            }
        }
        Files.createDirectories(outputDir)

        for ((relativePath, content) in files) {
            val target = outputDir.resolve(relativePath)
            Files.createDirectories(target.parent)
            Files.writeString(target, content)
        }
    }

    private fun parseModel(modelJson: String): List<TypeDefinition> {
        require(modelJson.isNotBlank()) { "OpenFGA model JSON must not be blank" }

        val root =
            try {
                OBJECT_MAPPER.readTree(modelJson)
            } catch (e: JsonProcessingException) {
                throw IllegalArgumentException("Invalid OpenFGA model JSON", e)
            }

        require(root != null && root.isObject) { "OpenFGA model JSON must be an object" }

        val schemaVersion = root.path("schema_version").asText("")
        require(schemaVersion.isNotBlank()) { "OpenFGA model JSON missing 'schema_version'" }

        val typeDefs = root.get("type_definitions")
        require(typeDefs != null && typeDefs.isArray && !typeDefs.isEmpty) {
            "OpenFGA model JSON missing non-empty 'type_definitions' array"
        }

        val seenTypes = linkedMapOf<String, TypeDefinition>()
        val seenUpper = mutableSetOf<String>()
        val seenPascal = mutableSetOf<String>()

        for (typeNode in typeDefs) {
            val typeName = typeNode.path("type").asText("")
            require(IDENTIFIER_PATTERN.matches(typeName)) {
                "Invalid OpenFGA type identifier: '$typeName'"
            }
            require(!seenTypes.containsKey(typeName)) {
                "Duplicate OpenFGA type definition: '$typeName'"
            }

            val upper = typeName.uppercase()
            require(seenUpper.add(upper)) {
                "OpenFGA type '$typeName' collides with enum constant '$upper'"
            }
            val pascal = toPascalCase(typeName)
            require(seenPascal.add(pascal.lowercase())) {
                "OpenFGA type '$typeName' collides with generated class prefix '$pascal'"
            }

            val relations = parseRelations(typeName, typeNode)
            seenTypes[typeName] = TypeDefinition(typeName, relations)
        }

        return seenTypes.values.sortedBy { it.name }
    }

    private fun parseRelations(typeName: String, typeNode: JsonNode): List<String> {
        val relationsNode = typeNode.get("relations") ?: return emptyList()
        require(relationsNode.isObject) {
            "OpenFGA type '$typeName' has non-object 'relations'"
        }

        val names = mutableListOf<String>()
        val seenUpper = mutableSetOf<String>()
        val fields = relationsNode.fieldNames()
        while (fields.hasNext()) {
            val relation = fields.next()
            require(IDENTIFIER_PATTERN.matches(relation)) {
                "Invalid OpenFGA relation identifier '$relation' on type '$typeName'"
            }
            val upper = relation.uppercase()
            require(seenUpper.add(upper)) {
                "OpenFGA relation '$relation' on type '$typeName' collides with constant '$upper'"
            }
            names.add(relation)
        }
        return names.sorted()
    }

    private fun renderPackageInfo(): String =
        """
        /** Generated OpenFGA types, permissions, and resources from {@code dev.penvire.lab:fga-model}. */
        @NullMarked
        package $packageName;

        import org.jspecify.annotations.NullMarked;
        """
            .trimIndent() + "\n"

    private fun renderModelTypes(types: List<TypeDefinition>): String {
        val constants =
            types.joinToString(",\n") { type ->
                "  ${type.name.uppercase()}(\"${type.name}\")"
            }
        return """
        |package $packageName;
        |
        |import com.penvire.lab.fga.model.FgaType;
        |import javax.annotation.processing.Generated;
        |
        |/** Generated OpenFGA type definitions from {@code dev.penvire.lab:fga-model}. */
        |@Generated("$GENERATOR_NAME")
        |public enum FgaModelType implements FgaType {
        |$constants;
        |
        |  private final String fgaType;
        |
        |  FgaModelType(String fgaType) {
        |    this.fgaType = fgaType;
        |  }
        |
        |  @Override
        |  public String fgaType() {
        |    return fgaType;
        |  }
        |}
        """
            .trimMargin() + "\n"
    }

    private fun renderPermissions(type: TypeDefinition, pascal: String): String {
        val constants =
            type.relations.joinToString(",\n") { relation ->
                "  ${relation.uppercase()}(\"$relation\")"
            }
        return """
        |package $packageName;
        |
        |import com.penvire.lab.fga.model.FgaRelation;
        |import javax.annotation.processing.Generated;
        |
        |/** Generated OpenFGA permissions for type {@code ${type.name}}. */
        |@Generated("$GENERATOR_NAME")
        |public enum ${pascal}Permission implements FgaRelation {
        |$constants;
        |
        |  private final String fgaRelation;
        |
        |  ${pascal}Permission(String fgaRelation) {
        |    this.fgaRelation = fgaRelation;
        |  }
        |
        |  @Override
        |  public String fgaRelation() {
        |    return fgaRelation;
        |  }
        |}
        """
            .trimMargin() + "\n"
    }

    private fun renderResource(type: TypeDefinition, pascal: String): String {
        val typeConstant = type.name.uppercase()
        return """
        package $packageName;

        import com.penvire.lab.fga.model.FgaObject;
        import com.penvire.lab.fga.model.FgaResource;
        import com.penvire.lab.fga.model.FgaValidation;
        import java.util.Objects;
        import java.util.UUID;
        import javax.annotation.processing.Generated;

        /** Generated OpenFGA resource reference for type {@code ${type.name}}. */
        @Generated("$GENERATOR_NAME")
        public record ${pascal}Resource(String id) implements FgaResource {

          public ${pascal}Resource {
            FgaValidation.requireId(id);
          }

          /** Creates a {@code ${type.name}} resource reference from an ID string. */
          public static ${pascal}Resource of(String id) {
            return new ${pascal}Resource(id);
          }

          /** Creates a {@code ${type.name}} resource reference from a UUID. */
          public static ${pascal}Resource of(UUID id) {
            return new ${pascal}Resource(Objects.requireNonNull(id, "id").toString());
          }

          @Override
          public FgaObject toFgaObject() {
            return FgaObject.of(FgaModelType.$typeConstant, id);
          }
        }
        """
            .trimIndent() + "\n"
    }

    private fun toPascalCase(snakeCase: String): String =
        snakeCase
            .split('_')
            .filter { it.isNotEmpty() }
            .joinToString("") { part ->
                part.replaceFirstChar { it.uppercaseChar() }
            }

    private data class TypeDefinition(val name: String, val relations: List<String>)

    companion object {
        const val GENERATOR_NAME = "com.penvire.buildlogic.fga.FgaModelCodeGenerator"
        private val OBJECT_MAPPER = ObjectMapper()
        private val IDENTIFIER_PATTERN = Regex("^[a-z][a-z0-9_]*$")
        private val PACKAGE_PATTERN = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$")
    }
}
