package com.vonage.confighelper.ui

import com.vonage.confighelper.service.JsonParserService
import com.vonage.confighelper.ui.renderer.JsonTreeItem
import com.vonage.confighelper.ui.renderer.toTreeNode
import org.junit.Test
import javax.swing.tree.DefaultMutableTreeNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonTreeItemTest {

    private val root = JsonParserService().parseJson(
        """{"meetingRoomSettings": {"allowChat": true, "defaultLayoutMode": "grid"}, "list": [true]}""",
        "app-config.json",
    ).toTreeNode()

    private fun item(vararg indexes: Int): JsonTreeItem =
        indexes.fold(root) { node, index -> node.getChildAt(index) as DefaultMutableTreeNode }
            .userObject as JsonTreeItem

    @Test
    fun `object values carry their key path from the root`() {
        val allowChat = item(0, 0)

        assertEquals(listOf("meetingRoomSettings", "allowChat"), allowChat.path)
        assertEquals("allowChat: true", allowChat.toString())
        assertTrue(allowChat.isToggleable)
    }

    @Test
    fun `only booleans outside arrays are toggleable`() {
        assertFalse(item(0, 1).isToggleable)
        assertNull(item(1, 0).path)
        assertFalse(item(1, 0).isToggleable)
    }
}
