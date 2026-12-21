package com.vonage.android.kotlin.internal

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ActiveSpeakerTrackerTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `given concurrent updates and removals from many threads THEN no error is raised and the loudest surviving stream wins`() {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> errors += e },
        )
        // A 1ms throttle keeps the speaker calculation iterating while the writers run.
        val tracker = ActiveSpeakerTracker(throttleTimeMs = 1L, coroutineScope = scope)
        val loudestStreamId = "stream-${THREADS / 2}-${UPDATES_PER_THREAD / 2}"
        val start = CountDownLatch(1)
        // Lets the sampler subscribe first, so calculations run while the writers do.
        runBlocking { withTimeout(SETTLE_TIMEOUT_MILLIS) { tracker.speakAndRemoveProbe() } }

        val writers = (0 until THREADS).map { threadIndex ->
            thread(name = "audio-level-$threadIndex") {
                start.await()
                runCatching {
                    runBlocking {
                        repeat(UPDATES_PER_THREAD) { updateIndex ->
                            val streamId = "stream-$threadIndex-$updateIndex"
                            val level = when {
                                updateIndex % REMOVE_EVERY == 0 -> REMOVED_LEVEL
                                streamId == loudestStreamId -> LOUDEST_LEVEL
                                else -> QUIET_LEVEL
                            }
                            tracker.onSubscriberAudioLevelUpdated(streamId, level)
                            if (updateIndex % REMOVE_EVERY == 0) {
                                tracker.onSubscriberDestroyed(streamId)
                            }
                        }
                    }
                }.onFailure { errors += it }
            }
        }
        start.countDown()
        writers.forEach { it.join() }

        val finalSpeaker = runBlocking {
            withTimeoutOrNull(SETTLE_TIMEOUT_MILLIS) {
                // The next speaker is computed from the writers' final state, so a lost removal
                // or a lost loudest write picks another stream.
                tracker.speakAndRemoveProbe()
                tracker.currentActiveSpeaker.first { it.streamId != null }
            }
        }
        scope.cancel()

        assertTrue(errors.isEmpty(), "Concurrent updates raised: $errors")
        assertEquals(loudestStreamId, finalSpeaker?.streamId)
    }

    /** Makes the probe the speaker, then removes it, which resets the speaker to null. */
    private suspend fun ActiveSpeakerTracker.speakAndRemoveProbe() {
        // Calculation triggers are dropped until the sampler subscribes, so repeat the update.
        while (currentActiveSpeaker.value.streamId != PROBE_STREAM_ID) {
            onSubscriberAudioLevelUpdated(PROBE_STREAM_ID, PROBE_LEVEL)
            delay(1L)
        }
        onSubscriberDestroyed(PROBE_STREAM_ID)
    }

    private companion object {
        const val THREADS = 8
        const val UPDATES_PER_THREAD = 2_000
        const val REMOVE_EVERY = 7
        const val QUIET_LEVEL = 0.2F
        const val LOUDEST_LEVEL = 0.9F
        const val REMOVED_LEVEL = 1F
        const val PROBE_LEVEL = 2F
        const val PROBE_STREAM_ID = "probe"
        const val SETTLE_TIMEOUT_MILLIS = 5_000L
    }
}
