package com.vonage.android.kotlin.internal

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
    fun `given concurrent updates from many threads THEN no update is lost and no error is raised`() {
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> errors += e },
        )
        // A 1ms throttle keeps the speaker calculation iterating while the writers run.
        val tracker = ActiveSpeakerTracker(throttleTimeMs = 1L, coroutineScope = scope)
        val loudestStreamId = "stream-${THREADS / 2}-${UPDATES_PER_THREAD / 2}"
        val start = CountDownLatch(1)

        val writers = (0 until THREADS).map { threadIndex ->
            thread(name = "audio-level-$threadIndex") {
                start.await()
                runCatching {
                    runBlocking {
                        repeat(UPDATES_PER_THREAD) { updateIndex ->
                            val streamId = "stream-$threadIndex-$updateIndex"
                            val level = if (streamId == loudestStreamId) LOUDEST_LEVEL else QUIET_LEVEL
                            tracker.onSubscriberAudioLevelUpdated(streamId, level)
                            // Remove a share of the streams so removals race with inserts too.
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
            // One more update after all writers finished, so a calculation sees the final state.
            tracker.onSubscriberAudioLevelUpdated(loudestStreamId, LOUDEST_LEVEL)
            withTimeoutOrNull(SETTLE_TIMEOUT_MILLIS) {
                tracker.currentActiveSpeaker.first { it.streamId == loudestStreamId }
            }
        }
        scope.cancel()

        assertTrue(errors.isEmpty(), "Concurrent updates raised: $errors")
        assertEquals(loudestStreamId, finalSpeaker?.streamId)
    }

    private companion object {
        const val THREADS = 8
        const val UPDATES_PER_THREAD = 2_000
        const val REMOVE_EVERY = 7
        const val QUIET_LEVEL = 0.2F
        const val LOUDEST_LEVEL = 0.9F
        const val SETTLE_TIMEOUT_MILLIS = 5_000L
    }
}
