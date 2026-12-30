package com.vonage.confighelper.service

import com.intellij.mock.MockVirtualFile
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import com.intellij.util.execution.ParametersListUtil
import com.vonage.confighelper.model.WatchedFile
import org.junit.Test
import kotlin.test.assertEquals

class VonageConfigServiceTest {

    @Test
    fun `delete event returns deleted path`() {
        val file = MockVirtualFile.file("app-config.json")
        MockVirtualFile.dir("repo", file)
        val event = VFileDeleteEvent(this, file)

        assertEquals(listOf(event.path), changedPaths(event))
    }

    @Test
    fun `move event returns old and new paths`() {
        val file = MockVirtualFile.file("theme.json")
        MockVirtualFile.dir("old", file)
        val newParent = MockVirtualFile.dir("new")
        val event = VFileMoveEvent(this, file, newParent)

        assertEquals(listOf(event.oldPath, event.newPath), changedPaths(event))
    }

    @Test
    fun `rename event returns old and new paths`() {
        val file = MockVirtualFile.file("app-config.json")
        MockVirtualFile.dir("repo", file)
        val event = VFilePropertyChangeEvent(
            this,
            file,
            VirtualFile.PROP_NAME,
            "app-config.json",
            "custom-config.json",
        )

        assertEquals(listOf(event.oldPath, event.newPath), changedPaths(event))
    }

    @Test
    fun `Gradle script parameters preserve each argument`() {
        val arguments = listOf(
            "-Dconfig.file=/repo/config/custom-config.json",
            "-Dtheme.file=/repo/themes/custom theme.json",
        )

        assertEquals(arguments, ParametersListUtil.parse(gradleScriptParameters(arguments)))
    }

    @Test
    fun `Gradle arguments include absolute paths for a config and theme batch`() {
        val paths = mapOf(
            WatchedFile.CONFIG to "/repo/config/custom-config.json",
            WatchedFile.THEME to "/repo/themes/custom theme.json",
        )

        assertEquals(
            listOf(
                "-Dconfig.file=/repo/config/custom-config.json",
                "-Dtheme.file=/repo/themes/custom theme.json",
            ),
            gradleArguments(WatchedFile.entries.toSet(), paths::get),
        )
    }
}
