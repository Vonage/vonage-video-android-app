package com.vonage.confighelper.service

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectPathsTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `resolve joins a relative path to the base path and normalizes it`() {
        assertEquals("/repo/app-config.json", ProjectPaths.resolve("/repo", "app-config.json"))
        assertEquals("/repo/config/app.json", ProjectPaths.resolve("/repo", " ./config/../config/app.json "))
    }

    @Test
    fun `resolve keeps an absolute path`() {
        assertEquals("/elsewhere/theme.json", ProjectPaths.resolve("/repo", "/elsewhere/theme.json"))
    }

    @Test
    fun `relativize returns a path relative to the base when inside it`() {
        assertEquals("config/app.json", ProjectPaths.relativize("/repo", "/repo/config/app.json"))
        assertEquals("/other/app.json", ProjectPaths.relativize("/repo", "/other/app.json"))
    }

    @Test
    fun `validate rejects blank and non-json paths`() {
        assertEquals("Path is required", ProjectPaths.validate("  "))
        assertEquals("Must be a .json file", ProjectPaths.validate("app-config.yaml"))
        assertNull(ProjectPaths.validate("missing.json"))
    }

    @Test
    fun `missingFileWarning reports only files that do not exist`() {
        val base = tempFolder.root.path
        File(tempFolder.root, "app-config.json").writeText("{}")

        assertTrue(ProjectPaths.missingFileWarning(base, "theme.json")!!.startsWith("File not found"))
        assertNull(ProjectPaths.missingFileWarning(base, "app-config.json"))
        assertNull(ProjectPaths.missingFileWarning(null, "theme.json"))
    }
}
