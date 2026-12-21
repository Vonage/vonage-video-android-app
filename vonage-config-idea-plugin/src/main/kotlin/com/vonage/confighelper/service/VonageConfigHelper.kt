package com.vonage.confighelper.service

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.vonage.confighelper.model.WatchedFile
import java.io.File

@Service(Service.Level.PROJECT)
@State(
    name = "VonageConfigHelper",
    storages = [Storage("VonageConfigHelper.xml")]
)
class VonageConfigHelper(
    private val project: Project,
) : PersistentStateComponent<VonageConfigHelper.State> {

    private var state = State()

    data class State(
        var configFilePath: String = DEFAULT_CONFIG_PATH,
        var themeFilePath: String = DEFAULT_THEME_PATH,
        var autoRunGradleTasks: Boolean = true
    )

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    fun settingPath(file: WatchedFile): String =
        when (file) {
            WatchedFile.CONFIG -> state.configFilePath
            WatchedFile.THEME -> state.themeFilePath
        }

    /** Absolute, system-independent path of [file], or null when the project has no base path. */
    fun resolvedPath(file: WatchedFile): String? =
        project.basePath?.let { ProjectPaths.resolve(it, settingPath(file)) }

    /** The project contains at least one of the Vonage config files at its configured path. */
    fun isVonageProject(): Boolean =
        WatchedFile.entries.any { file -> resolvedPath(file)?.let { File(it).isFile } == true }

    companion object {
        const val DEFAULT_CONFIG_PATH = "app-config.json"
        const val DEFAULT_THEME_PATH = "theme.json"

        fun getInstance(project: Project): VonageConfigHelper =
            project.service<VonageConfigHelper>()
    }
}
