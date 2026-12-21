package com.vonage.confighelper.editor

import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.jetbrains.jsonSchema.extension.JsonSchemaFileProvider
import com.jetbrains.jsonSchema.extension.JsonSchemaProviderFactory
import com.jetbrains.jsonSchema.extension.SchemaType
import com.jetbrains.jsonSchema.impl.JsonSchemaVersion
import com.jetbrains.jsonSchema.remote.JsonFileResolver
import com.vonage.confighelper.model.WatchedFile
import com.vonage.confighelper.service.VonageConfigHelper

/**
 * Maps the configured `app-config.json` and `theme.json` to the shared cross-platform schemas,
 * giving completion, documentation and validation in the editor. The IDE downloads and caches
 * the schemas (Settings > Languages & Frameworks > Schemas and DTDs > Remote JSON Schemas).
 */
class VonageJsonSchemaProviderFactory : JsonSchemaProviderFactory, DumbAware {

    override fun getProviders(project: Project): List<JsonSchemaFileProvider> =
        WatchedFile.entries.map { VonageSchemaProvider(project, it) }
}

internal class VonageSchemaProvider(
    private val project: Project,
    private val watchedFile: WatchedFile,
) : JsonSchemaFileProvider {

    override fun isAvailable(file: VirtualFile): Boolean =
        file.path == VonageConfigHelper.getInstance(project).resolvedPath(watchedFile)

    override fun getName(): String = "Vonage Video ${watchedFile.displayName}"

    override fun getSchemaFile(): VirtualFile? = JsonFileResolver.urlToFile(watchedFile.schemaUrl)

    override fun getSchemaType(): SchemaType = SchemaType.remoteSchema

    override fun getSchemaVersion(): JsonSchemaVersion = JsonSchemaVersion.SCHEMA_2020_12

    override fun getRemoteSource(): String = watchedFile.schemaUrl
}
