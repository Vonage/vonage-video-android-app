package com.vonage.android.kotlin

import app.cash.turbine.test
import com.vonage.android.kotlin.internal.ActiveSpeakerChangedPayload
import com.vonage.android.kotlin.internal.ActiveSpeakerInfo
import com.vonage.android.kotlin.internal.ActiveSpeakerTracker
import com.vonage.android.kotlin.model.ParticipantState
import com.vonage.android.kotlin.sdk.VonageAudioLevelListener
import com.vonage.android.kotlin.sdk.VonageStream
import com.vonage.android.kotlin.sdk.VonageSubscriber
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallSubscriberLifecycleTest : CallTestBase() {

    private fun subscriberFor(stream: VonageStream): VonageSubscriber =
        mockk(relaxed = true) { every { this@mockk.stream } returns stream }

    private fun relaxedTracker(): ActiveSpeakerTracker = mockk(relaxed = true) {
        every { activeSpeakerChanges } returns MutableSharedFlow<ActiveSpeakerChangedPayload>()
        every { currentActiveSpeaker } returns MutableStateFlow(ActiveSpeakerInfo(null, 0F))
    }

    @Test
    fun `given stream dropped before subscriber creation runs THEN no participant is added and nothing leaks`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                capturedSessionListener!!.onStreamDropped(stream)
                runCurrent()

                assertEquals(0, call.participantsCount.value)
                verify(exactly = 0) { mockSession.subscribe(any(), any()) }
                verify(exactly = 0) { mockSession.unsubscribe(any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given stream dropped while subscriber is being created THEN participant is removed and subscriber released once`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } answers {
                capturedSessionListener!!.onStreamDropped(stream)
                subscriber
            }
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()

                assertEquals(0, call.participantsCount.value)
                verify(exactly = 1) { mockSession.unsubscribe(subscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given stream dropped twice after subscriber is added THEN participant is removed and subscriber released once`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            var audioLevelListener: VonageAudioLevelListener? = null
            every { subscriber.setAudioLevelListener(any()) } answers {
                firstArg<VonageAudioLevelListener?>()?.let { audioLevelListener = it }
            }
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val tracker = relaxedTracker()
            val call = createCallWithTracker(tracker)

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                assertEquals(1, call.participantsCount.value)

                capturedSessionListener!!.onStreamDropped(stream)
                capturedSessionListener!!.onStreamDropped(stream)
                runCurrent()
                audioLevelListener!!.onAudioLevelUpdated(1F)
                callScheduler.advanceTimeBy(AUDIO_LEVEL_SETTLE_MILLIS)
                runCurrent()

                assertEquals(0, call.participantsCount.value)
                verify(exactly = 1) { mockSession.unsubscribe(subscriber) }
                coVerify(exactly = 0) { tracker.onSubscriberAudioLevelUpdated("sub-1", more(0F)) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given stream received twice without a drop THEN the second subscriber replaces the first`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val firstSubscriber = subscriberFor(stream)
            val secondSubscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returnsMany listOf(firstSubscriber, secondSubscriber)
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()

                assertEquals(1, call.participantsCount.value)
                assertSame(secondSubscriber, awaitSingleSubscriber(call))
                verify(exactly = 1) { mockSession.unsubscribe(firstSubscriber) }
                verify(exactly = 0) { mockSession.unsubscribe(secondSubscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given stream received twice without a drop THEN the old subscriber is released before the new one subscribes`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val firstSubscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returnsMany listOf(firstSubscriber, subscriberFor(stream))
            val tracker = relaxedTracker()
            val call = createCallWithTracker(tracker)

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()

                assertEquals(1, call.participantsCount.value)
                verifyOrder {
                    mockSession.subscribe(any(), stream)
                    mockSession.unsubscribe(firstSubscriber)
                    mockSession.subscribe(any(), stream)
                }
                coVerify(exactly = 1) { tracker.onSubscriberDestroyed("sub-1") }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given subscriber configuration fails after subscribe THEN subscriber is unsubscribed and no participant is added`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { subscriber.setCaptionsListener(any()) } throws IllegalStateException("captions unavailable")
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()

                assertEquals(0, call.participantsCount.value)
                verify(exactly = 1) { mockSession.unsubscribe(subscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given endSession with a live subscriber THEN Call does not unsubscribe it`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                assertEquals(1, call.participantsCount.value)

                call.endSession()
                runCurrent()

                verify(exactly = 1) { mockSession.disconnect() }
                verify(exactly = 0) { mockSession.unsubscribe(subscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given endSession starts while subscriber cleanup waits for Main THEN Call does not unsubscribe after disconnect`() =
        runTest(testDispatcher) {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                testScheduler.runCurrent()
                runCurrent()
                assertEquals(1, call.participantsCount.value)

                capturedSessionListener!!.onStreamDropped(stream)
                runCurrent()
                call.endSession()
                testScheduler.runCurrent()

                verify(exactly = 1) { mockSession.disconnect() }
                verify(exactly = 0) { mockSession.unsubscribe(subscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `given stream re-added with the same id after a mid-creation drop THEN only the new subscriber is kept`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val firstSubscriber = subscriberFor(stream)
            val secondSubscriber = subscriberFor(stream)
            var subscribeCalls = 0
            every { mockSession.subscribe(any(), any()) } answers {
                subscribeCalls++
                if (subscribeCalls == 1) {
                    capturedSessionListener!!.onStreamDropped(stream)
                    firstSubscriber
                } else {
                    secondSubscriber
                }
            }
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()

                assertEquals(1, call.participantsCount.value)
                assertSame(secondSubscriber, awaitSingleSubscriber(call))
                verifyOrder {
                    mockSession.unsubscribe(firstSubscriber)
                    mockSession.subscribe(any(), stream)
                }
                verify(exactly = 1) { mockSession.unsubscribe(firstSubscriber) }
                verify(exactly = 0) { mockSession.unsubscribe(secondSubscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun TestScope.awaitSingleSubscriber(call: Call): VonageSubscriber {
        backgroundScope.launch { call.participantsStateFlow.collect {} }
        callScheduler.advanceTimeBy(PARTICIPANTS_SETTLE_MILLIS)
        callScheduler.runCurrent()
        return (call.participantsStateFlow.value.single() as ParticipantState).vonageSubscriber
    }

    private companion object {
        // Past the 100ms audio-level sample period.
        const val AUDIO_LEVEL_SETTLE_MILLIS = 500L

        // Past the 100ms participants sample period.
        const val PARTICIPANTS_SETTLE_MILLIS = 500L
    }
}
