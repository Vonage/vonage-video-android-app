package com.vonage.confighelper.editor

import com.intellij.json.JsonElementTypes
import com.intellij.json.psi.JsonElementGenerator
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ElementColorProvider
import com.intellij.psi.PsiElement
import com.vonage.confighelper.model.WatchedFile
import com.vonage.confighelper.service.ThemeColors
import com.vonage.confighelper.service.VonageConfigHelper
import java.awt.Color

/**
 * Shows a color swatch in the gutter next to each hex color in the configured `theme.json`.
 * Clicking the swatch opens the IDE color picker, which writes the new value back.
 */
class ThemeColorProvider : ElementColorProvider {

    override fun getColorFrom(element: PsiElement): Color? {
        val literal = themeStringLiteral(element) ?: return null
        return ThemeColors.parse(literal.value)
    }

    override fun setColorTo(element: PsiElement, color: Color) {
        val literal = themeStringLiteral(element) ?: return
        val project = element.project
        val newValue = ThemeColors.format(color, withAlpha = literal.value.length == HEX_WITH_ALPHA_LENGTH)
        WriteCommandAction.writeCommandAction(project, element.containingFile)
            .withName("Change Theme Color")
            .run<RuntimeException> {
                literal.replace(JsonElementGenerator(project).createStringLiteral(newValue))
            }
    }

    /** The string literal [element] belongs to, when [element] is its token and it is in the theme file. */
    private fun themeStringLiteral(element: PsiElement): JsonStringLiteral? {
        if (element.node?.elementType != JsonElementTypes.DOUBLE_QUOTED_STRING) return null
        val literal = element.parent as? JsonStringLiteral
        val themePath = VonageConfigHelper.getInstance(element.project).resolvedPath(WatchedFile.THEME)
        return literal?.takeIf { it.containingFile?.virtualFile?.path == themePath }
    }

    private companion object {
        const val HEX_WITH_ALPHA_LENGTH = 9
    }
}
