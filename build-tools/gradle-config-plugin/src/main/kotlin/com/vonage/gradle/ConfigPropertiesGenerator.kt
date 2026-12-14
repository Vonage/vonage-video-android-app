package com.vonage.gradle

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.io.File
import java.util.Properties

/**
 * Parses `app-config.json` and writes
 * `gradle/generated-config.properties`.
 *
 * Shared by [JsonConfigPlugin] and [com.vonage.gradle.tasks.GenerateConfigTask] so both callers
 * produce byte-identical output from the same logic:
 *
 * - [JsonConfigPlugin] calls this **eagerly**, during the configuration phase, right after the
 *   plugin is applied — before the rest of the build script (in particular `android { ... }`,
 *   which reads the generated properties file to pick product flavors and `BuildConfig` fields)
 *   has a chance to run. This is what makes config edits actually take effect in the *same*
 *   Gradle invocation that regenerates them.
 * - [com.vonage.gradle.tasks.GenerateConfigTask] calls this from its `@TaskAction` so the
 *   documented standalone `./gradlew generateVonageConfig` invocation, Gradle's incremental
 *   up-to-date checks, and CI still work exactly as before.
 */
internal object ConfigPropertiesGenerator {

    /** A nested settings object in the config, generated as a block of Gradle properties. */
    data class SettingsGroup(
        val jsonKey: String,
        val objectName: String,
        val propertyPrefix: String,
        val header: String,
    )

    /** A top-level scalar value in the config, generated as a single Gradle property. */
    data class ScalarKey(
        val jsonKey: String,
        val propertyName: String,
        val header: String,
    )

    /**
     * Every settings group the generator understands, in output order.
     *
     * This is the single source of truth for both generated outputs. Top-level keys in the
     * config that are not listed here or in [SCALAR_KEYS] are ignored: the config is shared with
     * the iOS and React apps, so it may carry groups Android does not use.
     */
    val SETTINGS_GROUPS = listOf(
        SettingsGroup("videoSettings", "VideoSettings", "vonage.video", "Video Settings"),
        SettingsGroup("audioSettings", "AudioSettings", "vonage.audio", "Audio Settings"),
        SettingsGroup("authSettings", "AuthSettings", "vonage.auth", "Authentication Settings"),
        SettingsGroup(
            "waitingRoomSettings",
            "WaitingRoomSettings",
            "vonage.waitingRoom",
            "Waiting Room Settings",
        ),
        SettingsGroup(
            "meetingRoomSettings",
            "MeetingRoomSettings",
            "vonage.meetingRoom",
            "Meeting Room Settings",
        ),
    )

    /** Top-level scalar values, in output order. */
    val SCALAR_KEYS = listOf(
        ScalarKey("baseApiUrl", "vonage.baseApiUrl", "Base API URL"),
    )

    /**
     * Parses [configFile], writes [gradlePropertiesFile], and returns the parsed
     * JSON so callers that also need to generate Kotlin source (like
     * [com.vonage.gradle.tasks.GenerateConfigTask]) don't have to re-parse it.
     */
    fun generate(
        configFile: File,
        localPropertiesFile: File?,
        baseApiUrlFromEnv: String?,
        gradlePropertiesFile: File,
        onWarning: (String) -> Unit = {},
    ): JsonObject {
        require(configFile.exists()) { "Config file not found: ${configFile.absolutePath}" }

        val props = loadProps(localPropertiesFile, baseApiUrlFromEnv)
        val jsonContent = resolvePlaceholders(configFile.readText(), props)

        val parsed = Gson().fromJson(jsonContent, JsonObject::class.java)
        val jsonObject = applyDefaults(parsed, loadDefaults(), onWarning)

        val gradlePropsContent = generateGradleProperties(jsonObject)
        gradlePropertiesFile.parentFile?.mkdirs()
        gradlePropertiesFile.writeText(gradlePropsContent)

        return jsonObject
    }

    /** Classpath resource holding every settings key Android reads, with its default value. */
    private const val DEFAULTS_RESOURCE = "/android-config-defaults.json"

    private fun loadDefaults(): JsonObject {
        val stream = checkNotNull(ConfigPropertiesGenerator::class.java.getResourceAsStream(DEFAULTS_RESOURCE)) {
            "Missing plugin resource $DEFAULTS_RESOURCE"
        }
        return stream.reader().use { Gson().fromJson(it, JsonObject::class.java) }
    }

    /**
     * Returns [config] with every key from [defaults] present in each of the [SETTINGS_GROUPS].
     *
     * The config is shared with the iOS and React apps, so it may omit keys Android reads.
     * Without this, the missing key's `AppConfig` constant would not be generated and the app
     * would fail to compile with an unresolved reference. A missing key falls back to its
     * default and is reported through [onWarning]; a key whose JSON type differs from its
     * default fails the build. Keys absent from [defaults] are kept as they are.
     */
    internal fun applyDefaults(
        config: JsonObject,
        defaults: JsonObject,
        onWarning: (String) -> Unit,
    ): JsonObject {
        val merged = config.deepCopy()
        SETTINGS_GROUPS.forEach { group ->
            val groupDefaults = defaults.getAsJsonObject(group.jsonKey) ?: return@forEach
            val groupElement = merged.get(group.jsonKey)
            check(groupElement == null || groupElement.isJsonObject) {
                "app-config.json: '${group.jsonKey}' must be an object"
            }
            val settings = groupElement?.asJsonObject ?: JsonObject().also { merged.add(group.jsonKey, it) }

            groupDefaults.entrySet().forEach { (key, default) ->
                val path = "${group.jsonKey}.$key"
                val value = settings.get(key)
                if (value == null || value.isJsonNull) {
                    onWarning("app-config.json: '$path' is missing, using default $default")
                    settings.add(key, default)
                } else {
                    check(sameType(value, default)) {
                        "app-config.json: '$path' must be a ${typeName(default)}, but is $value"
                    }
                }
            }
        }
        return merged
    }

    private fun sameType(value: JsonElement, default: JsonElement): Boolean {
        if (!value.isJsonPrimitive || !default.isJsonPrimitive) return false
        val a = value.asJsonPrimitive
        val b = default.asJsonPrimitive
        return a.isBoolean == b.isBoolean && a.isNumber == b.isNumber && a.isString == b.isString
    }

    private fun typeName(element: JsonElement): String {
        val primitive = element.asJsonPrimitive
        return when {
            primitive.isBoolean -> "boolean"
            primitive.isNumber -> "number"
            else -> "string"
        }
    }

    /** Load properties from environment variables and local.properties. */
    private fun loadProps(localPropertiesFile: File?, baseApiUrlFromEnv: String?): Map<String, String> {
        val properties = mutableMapOf<String, String>()

        if (localPropertiesFile != null && localPropertiesFile.exists()) {
            val loaded = Properties()
            localPropertiesFile.inputStream().use { loaded.load(it) }
            loaded.forEach { (key, value) ->
                properties[key.toString()] = value.toString()
            }
        }

        baseApiUrlFromEnv?.let { properties["API_URL"] = it }

        if (!properties.containsKey("API_URL")) {
            throw IllegalStateException(
                """
                API_URL is not configured!

                For local development, add to local.properties:
                    API_URL=https://your-backend-url.com

                For CI/CD, set environment variable:
                    export API_URL=https://your-backend-url.com
                """.trimIndent()
            )
        }

        return properties
    }

    /** Replace ${VARIABLE} placeholders with actual values. */
    private fun resolvePlaceholders(text: String, properties: Map<String, String>): String {
        var result = text
        properties.forEach { (key, value) ->
            result = result.replace("\${$key}", value)
        }
        return result
    }

    /** Generate Gradle properties file content for build configuration. */
    private fun generateGradleProperties(jsonObject: JsonObject): String {
        val sb = StringBuilder()
        sb.appendLine("# Generated Gradle properties from JSON config")
        sb.appendLine("# Do not modify this file manually")
        sb.appendLine()

        SCALAR_KEYS.forEach { scalar ->
            jsonObject.get(scalar.jsonKey)?.let { value ->
                sb.appendLine("# ${scalar.header}")
                sb.appendProp(scalar.propertyName, value)
                sb.appendLine()
            }
        }

        SETTINGS_GROUPS.forEach { group ->
            jsonObject.getAsJsonObject(group.jsonKey)?.let { settings ->
                sb.appendLine("# ${group.header}")
                settings.entrySet().forEach { (key, value) ->
                    sb.appendProp("${group.propertyPrefix}.${key.toSnakeCase()}", value)
                }
                sb.appendLine()
            }
        }

        return sb.toString()
    }

    private fun StringBuilder.appendProp(propName: String, value: JsonElement) {
        appendLine("$propName=${value.asString}")
    }

    /** Convert camelCase to snake_case for property names. */
    private fun String.toSnakeCase(): String =
        replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase()
}
