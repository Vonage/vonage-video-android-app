package com.vonage.confighelper.editor

import com.intellij.json.JsonElementTypes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.vonage.confighelper.model.WatchedFile
import com.vonage.confighelper.service.ConfigEditor
import com.vonage.confighelper.service.VonageConfigHelper
import java.awt.Color

/** Light IDE tests for the PSI-backed features: boolean toggles, theme colors and schema mapping. */
class EditorFeaturesTest : BasePlatformTestCase() {

    private val settings: VonageConfigHelper
        get() = VonageConfigHelper.getInstance(project)

    override fun setUp() {
        super.setUp()
        // Light fixture files live at /src/<name>; point the settings at them.
        settings.state.configFilePath = "/src/app-config.json"
        settings.state.themeFilePath = "/src/theme.json"
    }

    fun `test toggleBoolean flips the value, keeps formatting and saves`() {
        val text = """
            {
              "meetingRoomSettings": {
                "allowChat": true,
                "allowEmojis": false
              }
            }
        """.trimIndent()
        val file = myFixture.configureByText("app-config.json", text).virtualFile

        assertTrue(ConfigEditor.toggleBoolean(project, file, listOf("meetingRoomSettings", "allowChat")))

        assertEquals(text.replace("\"allowChat\": true", "\"allowChat\": false"), myFixture.editor.document.text)
        assertFalse(FileDocumentManager.getInstance().isFileModified(file))
    }

    fun `test toggleBoolean refuses non-boolean and missing paths`() {
        val file = myFixture.configureByText(
            "app-config.json",
            """{"meetingRoomSettings": {"defaultLayoutMode": "grid"}}""",
        ).virtualFile

        assertFalse(ConfigEditor.toggleBoolean(project, file, listOf("meetingRoomSettings", "defaultLayoutMode")))
        assertFalse(ConfigEditor.toggleBoolean(project, file, listOf("meetingRoomSettings", "missing")))
    }

    fun `test color provider reads and writes hex colors in the theme file`() {
        myFixture.configureByText("theme.json", """{"colors": {"primary": "#9941FF", "scrim": "#00000080"}}""")
        val provider = ThemeColorProvider()

        assertEquals(Color(0x99, 0x41, 0xFF), provider.getColorFrom(stringToken("\"#9941FF\"")))
        assertEquals(Color(0, 0, 0, 0x80), provider.getColorFrom(stringToken("\"#00000080\"")))
        assertNull(provider.getColorFrom(stringToken("\"primary\"")))

        provider.setColorTo(stringToken("\"#9941FF\""), Color(0x12, 0x34, 0x56))
        provider.setColorTo(stringToken("\"#00000080\""), Color(0x12, 0x34, 0x56))

        assertEquals("""{"colors": {"primary": "#123456", "scrim": "#123456FF"}}""", myFixture.editor.document.text)
    }

    fun `test color provider ignores other json files`() {
        myFixture.configureByText("other.json", """{"primary": "#9941FF"}""")

        assertNull(ThemeColorProvider().getColorFrom(stringToken("\"#9941FF\"")))
    }

    fun `test schema providers only match the configured files`() {
        val config = myFixture.configureByText("app-config.json", "{}").virtualFile
        val theme = myFixture.configureByText("theme.json", "{}").virtualFile
        val other = myFixture.configureByText("other.json", "{}").virtualFile
        val providers = VonageJsonSchemaProviderFactory().getProviders(project)
            .associateBy { it.remoteSource }

        val configProvider = providers.getValue(WatchedFile.CONFIG.schemaUrl)
        val themeProvider = providers.getValue(WatchedFile.THEME.schemaUrl)

        assertTrue(configProvider.isAvailable(config))
        assertFalse(configProvider.isAvailable(theme))
        assertTrue(themeProvider.isAvailable(theme))
        assertFalse(themeProvider.isAvailable(other))
    }

    private fun stringToken(text: String): PsiElement =
        PsiTreeUtil.collectElements(myFixture.file) {
            it.node.elementType == JsonElementTypes.DOUBLE_QUOTED_STRING && it.text == text
        }.single()
}
