package com.vonage.confighelper.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.content.ContentFactory
import com.vonage.confighelper.VonageConfigurable
import com.vonage.confighelper.model.WatchedFile
import com.vonage.confighelper.service.VonageConfigHelper
import com.vonage.confighelper.service.VonageConfigService
import com.vonage.confighelper.ui.renderer.ColorPreviewTreeCellRenderer
import com.vonage.confighelper.ui.renderer.ConfigTreeCellRenderer
import com.vonage.confighelper.ui.tab.JsonFileTab
import java.awt.BorderLayout
import javax.swing.JPanel

class MainPanel(
    private val project: Project,
    parentDisposable: Disposable,
) {
    private val panel = JPanel(BorderLayout())
    private val service = VonageConfigService.getInstance(project)

    private val configTab = JsonFileTab(
        project = project,
        file = WatchedFile.CONFIG,
        renderer = ConfigTreeCellRenderer(),
        parentDisposable = parentDisposable,
        editable = true,
    )
    private val themeTab = JsonFileTab(
        project = project,
        file = WatchedFile.THEME,
        renderer = ColorPreviewTreeCellRenderer(),
        parentDisposable = parentDisposable,
    )
    private val logPanel = LogPanel(project, parentDisposable)

    val content: JPanel
        get() = panel

    init {
        val tabbedPane = JBTabbedPane().apply {
            addTab("Config", configTab.component)
            addTab("Theme", themeTab.component)
        }
        val splitter = OnePixelSplitter(true, SPLIT_PROPORTION).apply {
            firstComponent = tabbedPane
            secondComponent = logPanel.component
        }

        panel.add(createToolbar().component, BorderLayout.NORTH)
        panel.add(splitter, BorderLayout.CENTER)
    }

    private fun createToolbar(): ActionToolbar {
        val actionGroup = DefaultActionGroup(
            DumbAwareAction.create("Reload Files", AllIcons.Actions.Refresh) {
                configTab.reload()
                themeTab.reload()
            },
            DumbAwareAction.create("Run ${WatchedFile.CONFIG.gradleTask}", AllIcons.Actions.Execute) {
                service.runTasks(setOf(WatchedFile.CONFIG))
            },
            DumbAwareAction.create("Run ${WatchedFile.THEME.gradleTask}", AllIcons.Actions.Colors) {
                service.runTasks(setOf(WatchedFile.THEME))
            },
            DumbAwareAction.create("Clear Log", AllIcons.Actions.GC) {
                service.clearLogs()
            },
            Separator.getInstance(),
            DumbAwareAction.create("Settings", AllIcons.General.Settings) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, VonageConfigurable::class.java)
            },
            DumbAwareAction.create("GitHub Repository", AllIcons.Vcs.Vendors.Github) {
                BrowserUtil.browse("https://github.com/Vonage/vonage-video-android-app")
            },
        )
        val toolbar = ActionManager.getInstance()
            .createActionToolbar("VonageConfigToolbar", actionGroup, true)
        toolbar.targetComponent = panel
        return toolbar
    }

    private companion object {
        const val SPLIT_PROPORTION = 0.65f
    }
}

class MainPanelToolWindowFactory : ToolWindowFactory, DumbAware {

    /** Hidden in projects without the Vonage config files; settings changes re-evaluate this. */
    override fun shouldBeAvailable(project: Project): Boolean =
        VonageConfigHelper.getInstance(project).isVonageProject()

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val mainPanel = MainPanel(project, toolWindow.disposable)
        val content = ContentFactory.getInstance().createContent(mainPanel.content, "", false)
        toolWindow.contentManager.addContent(content)
    }
}
