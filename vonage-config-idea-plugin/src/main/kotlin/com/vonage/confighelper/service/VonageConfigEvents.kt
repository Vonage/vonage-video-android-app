package com.vonage.confighelper.service

import com.intellij.util.messages.Topic
import com.vonage.confighelper.model.WatchedFile

/** Always published on the EDT. */
interface VonageConfigEvents {

    fun logsChanged() {}

    fun fileChanged(file: WatchedFile) {}

    companion object {
        @Topic.ProjectLevel
        val TOPIC: Topic<VonageConfigEvents> =
            Topic.create("Vonage config events", VonageConfigEvents::class.java)
    }
}
