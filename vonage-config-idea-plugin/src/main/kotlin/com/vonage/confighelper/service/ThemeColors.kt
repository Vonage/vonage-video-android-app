package com.vonage.confighelper.service

import java.awt.Color

/**
 * Hex colors as `theme.json` writes them: `#RRGGBB` (opaque) or `#RRGGBBAA` (alpha last), the
 * format the theme generator in `build-tools` reads.
 */
object ThemeColors {

    private val hexColor = Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")

    fun parse(text: String): Color? {
        if (!hexColor.matches(text)) return null
        val channels = text.drop(1).chunked(2).map { it.toInt(HEX) }
        val (r, g, b) = channels
        return Color(r, g, b, channels.getOrNull(ALPHA_INDEX) ?: OPAQUE)
    }

    /** Formats [color] in uppercase hex, adding the alpha byte when [withAlpha] or the color is not opaque. */
    fun format(color: Color, withAlpha: Boolean): String {
        val rgb = "#%02X%02X%02X".format(color.red, color.green, color.blue)
        return if (withAlpha || color.alpha != OPAQUE) rgb + "%02X".format(color.alpha) else rgb
    }

    private const val HEX = 16
    private const val OPAQUE = 255
    private const val ALPHA_INDEX = 3
}
