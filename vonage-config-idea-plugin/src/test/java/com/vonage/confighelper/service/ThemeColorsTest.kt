package com.vonage.confighelper.service

import org.junit.Test
import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ThemeColorsTest {

    @Test
    fun `parse reads opaque and alpha-last colors`() {
        assertEquals(Color(0x99, 0x41, 0xFF, 0xFF), ThemeColors.parse("#9941FF"))
        assertEquals(Color(0x99, 0x41, 0xFF, 0x80), ThemeColors.parse("#9941ff80"))
    }

    @Test
    fun `parse rejects anything that is not a full hex color`() {
        listOf("9941FF", "#FFF", "#9941FF8", "#GG41FF", "primary", "").forEach {
            assertNull(ThemeColors.parse(it), it)
        }
    }

    @Test
    fun `format writes uppercase hex and keeps alpha when needed`() {
        assertEquals("#9941FF", ThemeColors.format(Color(0x99, 0x41, 0xFF), withAlpha = false))
        assertEquals("#9941FFFF", ThemeColors.format(Color(0x99, 0x41, 0xFF), withAlpha = true))
        assertEquals("#9941FF80", ThemeColors.format(Color(0x99, 0x41, 0xFF, 0x80), withAlpha = false))
    }
}
