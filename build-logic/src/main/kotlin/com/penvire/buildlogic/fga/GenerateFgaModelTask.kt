package com.penvire.buildlogic.fga

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Generates typed Java OpenFGA schema classes (`FgaModelType`, `<Type>Permission`, and
 * `<Type>Resource`) from the pinned `dev.penvire.lab:fga-model` JSON artifact (ADR 0010).
 */
@CacheableTask
abstract class GenerateFgaModelTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val modelFile: RegularFileProperty

    @get:Input
    abstract val packageName: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val modelJson = modelFile.get().asFile.readText()
        FgaModelCodeGenerator(packageName.get()).writeTo(modelJson, outputDir.get().asFile.toPath())
    }
}
