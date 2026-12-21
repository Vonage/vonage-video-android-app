package com.vonage.confighelper.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.ui.CollectionListModel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.vonage.confighelper.model.LogEntry
import com.vonage.confighelper.service.VonageConfigEvents
import com.vonage.confighelper.service.VonageConfigService
import com.vonage.confighelper.ui.renderer.LogEntryRenderer
import javax.swing.JComponent

/** The plugin log, newest first. Rebuilt from the service on every change (on the EDT). */
internal class LogPanel(
    project: Project,
    parentDisposable: Disposable,
) {
    private val service = VonageConfigService.getInstance(project)
    private val model = CollectionListModel<LogEntry>()
    private val list = JBList(model).apply {
        cellRenderer = LogEntryRenderer()
        emptyText.text = "Waiting for config or theme changes…"
    }

    val component: JComponent = JBScrollPane(list)

    init {
        project.messageBus.connect(parentDisposable).subscribe(
            VonageConfigEvents.TOPIC,
            object : VonageConfigEvents {
                override fun logsChanged() = refresh()
            },
        )
        refresh()
    }

    private fun refresh() {
        model.replaceAll(service.logs())
    }
}
