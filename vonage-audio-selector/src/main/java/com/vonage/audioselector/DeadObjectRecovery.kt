package com.vonage.audioselector

import android.util.Log
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.Condition

/**
 * Bounded re-creation of an audio stream after its audio server died (`ERROR_DEAD_OBJECT`).
 *
 * Attempts accumulate until [reset] is called after a successful read or write, so a stream that
 * dies again right after being re-created still gives up after [MAX_ATTEMPTS].
 */
internal class DeadObjectRecovery(
    private val streamName: String,
    private val backoffMs: Long,
) {
    private var attempts = 0

    fun reset() {
        attempts = 0
    }

    /**
     * Must be called holding the lock that owns [condition]. Waiting on it releases the lock, so
     * stop/destroy calls are not blocked by the back-off and their signal ends it early.
     *
     * @return true if the stream loop can go on, false if it should stop.
     */
    fun recover(condition: Condition, isShutdown: () -> Boolean, recreate: () -> Boolean): Boolean {
        while (attempts < MAX_ATTEMPTS) {
            attempts++
            Log.w(TAG, "$streamName died, re-creating it (attempt $attempts/$MAX_ATTEMPTS)")
            condition.await(backoffMs * attempts, TimeUnit.MILLISECONDS)
            if (isShutdown()) return false
            if (recreate()) return true
        }
        Log.e(TAG, "$streamName could not be re-created after $MAX_ATTEMPTS attempts")
        return false
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        const val DEFAULT_BACKOFF_MS = 200L
        private const val TAG = "VeraAudioDevice"
    }
}
