package com.vonage.confighelper.ui.tab

import com.intellij.ide.util.treeView.TreeState
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import com.vonage.confighelper.model.JsonNode
import com.vonage.confighelper.model.LogEntry
import com.vonage.confighelper.model.WatchedFile
import com.vonage.confighelper.service.ConfigEditor
import com.vonage.confighelper.service.VonageConfigEvents
import com.vonage.confighelper.service.VonageConfigHelper
import com.vonage.confighelper.service.VonageConfigService
import com.vonage.confighelper.ui.UiConfig
import com.vonage.confighelper.ui.renderer.JsonTreeItem
import com.vonage.confighelper.ui.renderer.toTreeNode
import java.awt.BorderLayout
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.JPanel
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeCellRenderer

/**
 * Shows [file] as a tree and reloads it whenever the file or its configured path changes.
 * With [editable], booleans can be toggled with a double-click or Enter.
 */
internal class JsonFileTab(
    private val project: Project,
    private val file: WatchedFile,
    renderer: TreeCellRenderer,
    parentDisposable: Disposable,
    private val editable: Boolean = false,
) {
    private val service = VonageConfigService.getInstance(project)
    private val tree = Tree(DefaultTreeModel(DefaultMutableTreeNode("Loading…")))
    private var loaded = false

    val component: JPanel = JPanel(BorderLayout()).apply {
        add(JBScrollPane(tree), BorderLayout.CENTER)
        border = UiConfig.defaultBorder
    }

    init {
        tree.font = UiConfig.jsonViewFont
        tree.cellRenderer = renderer
        if (editable) installToggleHandlers()

        project.messageBus.connect(parentDisposable).subscribe(
            VonageConfigEvents.TOPIC,
            object : VonageConfigEvents {
                override fun fileChanged(file: WatchedFile) {
                    if (file == this@JsonFileTab.file) reload()
                }
            },
        )
        reload()
    }

    fun reload() {
        service.loadTree(file, ::showTree)
    }

    private fun showTree(node: JsonNode) {
        // Keep expansion and selection across reloads; expand everything on first load.
        val state = if (loaded) TreeState.createOn(tree) else null
        tree.model = DefaultTreeModel(node.toTreeNode())
        if (state != null) state.applyTo(tree) else TreeUtil.expandAll(tree)
        loaded = true
    }

    private fun installToggleHandlers() {
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean = toggleSelected()
        }.installOn(tree)

        tree.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_ENTER && toggleSelected()) e.consume()
            }
        })
    }

    private fun toggleSelected(): Boolean {
        val item = (tree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject as? JsonTreeItem
        val path = item?.path
        if (item == null || path == null || !item.isToggleable) return false

        val virtualFile = VonageConfigHelper.getInstance(project).resolvedPath(file)
            ?.let { LocalFileSystem.getInstance().refreshAndFindFileByPath(it) }
        if (virtualFile == null || !ConfigEditor.toggleBoolean(project, virtualFile, path)) {
            service.log("Could not update ${path.joinToString(".")}", LogEntry.LogLevel.ERROR)
        }
        return true
    }
}
