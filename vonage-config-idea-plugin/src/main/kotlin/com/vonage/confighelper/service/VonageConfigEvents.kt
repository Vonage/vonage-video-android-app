package com.vonage.confighelper.service

import com.intellij.util.messages.Topic
import com.vonage.confighelper.model.WatchedFile

/** Project-level events from [VonageConfigService]. Always published on the EDT. */
interface VonageConfigEvents {

    /** The log changed; read the current entries with [VonageConfigService.logs]. */
    fun logsChanged() {}

    /** [file] changed on disk, or its configured path changed. */
    fun fileChanged(file: WatchedFile) {}

    companion object {
        @Topic.ProjectLevel
        val TOPIC: Topic<VonageConfigEvents> =
            Topic.create("Vonage config events", VonageConfigEvents::class.java)
    }
}
