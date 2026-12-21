package com.vonage.confighelper.model

/**
 * A file the plugin watches, the Gradle task that regenerates code from it, and the shared
 * cross-platform JSON schema it follows (the same URLs `tools/config-tui-py` validates against).
 */
enum class WatchedFile(
    val displayName: String,
    val gradleTask: String,
    val schemaUrl: String,
) {
    CONFIG(
        displayName = "app config",
        gradleTask = "generateVonageConfig",
        schemaUrl = "$SCHEMA_BASE_URL/app-config.schema.json",
    ),
    THEME(
        displayName = "theme",
        gradleTask = "updateTheme",
        schemaUrl = "$SCHEMA_BASE_URL/theme.schema.json",
    ),
}

private const val SCHEMA_BASE_URL =
    "https://raw.githubusercontent.com/Vonage/vonage-video-react-app/develop/specs"
