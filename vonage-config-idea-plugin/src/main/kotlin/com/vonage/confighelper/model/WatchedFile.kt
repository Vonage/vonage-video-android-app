package com.vonage.confighelper.model

enum class WatchedFile(
    val displayName: String,
    val gradleTask: String,
    val gradleFileProperty: String,
    val schemaUrl: String,
) {
    CONFIG(
        displayName = "app config",
        gradleTask = "generateVonageConfig",
        gradleFileProperty = "config.file",
        schemaUrl = "$SCHEMA_BASE_URL/app-config.schema.json",
    ),
    THEME(
        displayName = "theme",
        gradleTask = "updateTheme",
        gradleFileProperty = "theme.file",
        schemaUrl = "$SCHEMA_BASE_URL/theme.schema.json",
    ),
}

private const val SCHEMA_BASE_URL =
    "https://raw.githubusercontent.com/Vonage/vonage-video-react-app/develop/specs"
