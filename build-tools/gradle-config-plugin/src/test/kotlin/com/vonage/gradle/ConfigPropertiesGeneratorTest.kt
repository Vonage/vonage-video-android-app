package com.vonage.gradle

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ConfigPropertiesGeneratorTest {

    private val defaults = json(
        """{"meetingRoomSettings": {"allowCaptions": true, "allowCaptionTranslation": true, "defaultLayoutMode": "grid"}}""",
    )

    @Test
    fun `missing key falls back to its default and warns`() {
        val warnings = mutableListOf<String>()
        val config = json("""{"meetingRoomSettings": {"allowCaptions": false, "defaultLayoutMode": "speaker"}}""")

        val merged = ConfigPropertiesGenerator.applyDefaults(config, defaults) { warnings += it }

        val settings = merged.getAsJsonObject("meetingRoomSettings")
        assertEquals(false, settings.get("allowCaptions").asBoolean)
        assertEquals(true, settings.get("allowCaptionTranslation").asBoolean)
        assertEquals("speaker", settings.get("defaultLayoutMode").asString)
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("meetingRoomSettings.allowCaptionTranslation"))
    }

    @Test
    fun `missing group is created from defaults`() {
        val merged = ConfigPropertiesGenerator.applyDefaults(JsonObject(), defaults) {}

        assertEquals(defaults.getAsJsonObject("meetingRoomSettings"), merged.getAsJsonObject("meetingRoomSettings"))
    }

    @Test
    fun `wrong type fails with the key path`() {
        val config = json("""{"meetingRoomSettings": {"allowCaptions": "yes"}}""")

        val error = assertThrows<IllegalStateException> {
            ConfigPropertiesGenerator.applyDefaults(config, defaults) {}
        }

        assertTrue(error.message!!.contains("meetingRoomSettings.allowCaptions"))
    }

    @Test
    fun `keys without a default are kept and input is not mutated`() {
        val config = json(
            """{"meetingRoomSettings": {"allowCaptions": true, "allowCaptionTranslation": true,
                "defaultLayoutMode": "grid", "iosOnly": true}}""",
        )
        val original = config.deepCopy()

        val merged = ConfigPropertiesGenerator.applyDefaults(config, defaults) {}

        assertTrue(merged.getAsJsonObject("meetingRoomSettings").get("iosOnly").asBoolean)
        assertEquals(original, config)
    }

    @Test
    fun `generate writes defaulted keys to the properties file`(@TempDir dir: File) {
        val configFile = File(dir, "app-config.json").apply {
            writeText("""{"baseApiUrl": "${'$'}{API_URL}", "meetingRoomSettings": {"allowCaptions": false}}""")
        }
        val propsFile = File(dir, "generated.properties")

        ConfigPropertiesGenerator.generate(configFile, null, "https://example.com", propsFile)

        val output = propsFile.readText()
        assertTrue(output.contains("vonage.baseApiUrl=https://example.com"))
        assertTrue(output.contains("vonage.meetingRoom.allow_captions=false"))
        assertTrue(output.contains("vonage.meetingRoom.allow_caption_translation=false"))
        assertTrue(output.contains("vonage.meetingRoom.allow_post_call_transcription=false"))
    }

    private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
}
