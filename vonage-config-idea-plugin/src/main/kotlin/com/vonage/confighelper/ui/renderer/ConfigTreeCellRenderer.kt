package com.vonage.confighelper.ui.renderer

import com.intellij.icons.AllIcons
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.vonage.confighelper.model.JsonNode
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode

/** Renders `app-config.json` nodes, with a checkbox icon on booleans that can be toggled. */
internal class ConfigTreeCellRenderer : ColoredTreeCellRenderer() {

    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ) {
        val item = (value as? DefaultMutableTreeNode)?.userObject as? JsonTreeItem
        if (item == null) {
            append(value?.toString().orEmpty())
            return
        }
        when (val node = item.node) {
            is JsonNode.ObjectNode, is JsonNode.ArrayNode ->
                append(node.key, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)

            is JsonNode.ValueNode -> {
                append("${node.key}: ")
                append(node.value, valueAttributes(node))
                if (item.isToggleable) {
                    icon = if (node.value == "true") {
                        AllIcons.Diff.GutterCheckBoxSelected
                    } else {
                        AllIcons.Diff.GutterCheckBox
                    }
                    toolTipText = "Double-click or press Enter to toggle"
                }
            }

            is JsonNode.ErrorNode -> append(item.toString(), SimpleTextAttributes.ERROR_ATTRIBUTES)
        }
    }

    private fun valueAttributes(node: JsonNode.ValueNode): SimpleTextAttributes =
        when (node.type) {
            JsonNode.ValueType.BOOLEAN ->
                if (node.value == "true") SimpleTextAttributes.REGULAR_ATTRIBUTES else SimpleTextAttributes.GRAYED_ATTRIBUTES
            JsonNode.ValueType.STRING, JsonNode.ValueType.NUMBER, JsonNode.ValueType.NULL ->
                SimpleTextAttributes.GRAY_ITALIC_ATTRIBUTES
        }
}
