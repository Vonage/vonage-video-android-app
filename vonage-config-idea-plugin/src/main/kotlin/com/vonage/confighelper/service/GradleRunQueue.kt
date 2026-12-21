package com.vonage.confighelper.service

import com.vonage.confighelper.model.WatchedFile

/** Each method returns the batch the caller must start now, or null. */
class GradleRunQueue {

    private var running = false
    private val pending = sortedSetOf<WatchedFile>()

    @Synchronized
    fun request(files: Set<WatchedFile>): Set<WatchedFile>? {
        pending += files
        return if (running) null else nextBatch()
    }

    @Synchronized
    fun finished(): Set<WatchedFile>? {
        running = false
        return nextBatch()
    }

    @get:Synchronized
    val isRunning: Boolean
        get() = running

    private fun nextBatch(): Set<WatchedFile>? {
        if (pending.isEmpty()) return null
        running = true
        return pending.toSet().also { pending.clear() }
    }
}
