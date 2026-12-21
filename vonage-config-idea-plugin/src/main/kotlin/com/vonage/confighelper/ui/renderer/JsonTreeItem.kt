package com.vonage.confighelper.ui.renderer

import com.vonage.confighelper.model.JsonNode
import javax.swing.tree.DefaultMutableTreeNode

/**
 * Tree user object for a [JsonNode]. [path] holds the object keys from the root, or null for
 * nodes inside arrays, which cannot be edited from the tree.
 */
internal data class JsonTreeItem(
    val node: JsonNode,
    val path: List<String>?,
) {
    val isToggleable: Boolean
        get() = path != null && node is JsonNode.ValueNode && node.type == JsonNode.ValueType.BOOLEAN

    override fun toString(): String =
        when (node) {
            is JsonNode.ObjectNode, is JsonNode.ArrayNode -> node.key
            is JsonNode.ValueNode -> "${node.key}: ${node.value}"
            is JsonNode.ErrorNode -> "${node.key}: ${node.error}"
        }
}

internal fun JsonNode.toTreeNode(path: List<String>? = emptyList()): DefaultMutableTreeNode {
    val treeNode = DefaultMutableTreeNode(JsonTreeItem(this, path))
    when (this) {
        is JsonNode.ObjectNode -> children.forEach { child -> treeNode.add(child.toTreeNode(path?.plus(child.key))) }
        is JsonNode.ArrayNode -> children.forEach { child -> treeNode.add(child.toTreeNode(null)) }
        is JsonNode.ValueNode, is JsonNode.ErrorNode -> Unit
    }
    return treeNode
}
