package com.vonage.confighelper.service

import com.vonage.confighelper.model.WatchedFile
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchedFileMatcherTest {

    private val targets = mapOf(
        WatchedFile.CONFIG to "/repo/app-config.json",
        WatchedFile.THEME to "/repo/theme.json",
    )

    @Test
    fun `matches files by their full resolved path`() {
        val changed = WatchedFileMatcher.match(
            listOf("/repo/theme.json", "/repo/app-config.json", "/repo/README.md"),
            targets,
        )

        assertEquals(setOf(WatchedFile.CONFIG, WatchedFile.THEME), changed)
    }

    @Test
    fun `ignores files with the same name elsewhere, such as build outputs`() {
        val changed = WatchedFileMatcher.match(
            listOf("/repo/app/build/intermediates/app-config.json", "/repo/other/theme.json"),
            targets,
        )

        assertTrue(changed.isEmpty())
    }
}
