package com.vonage.android.kotlin

import app.cash.turbine.test
import com.vonage.android.kotlin.sdk.VonageStream
import com.vonage.android.kotlin.sdk.VonageSubscriber
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Subscriber lifecycle tests for [Call]: a stream dropped while its subscriber is still
 * being created must not leave a participant behind or leak the subscriber.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CallSubscriberLifecycleTest : CallTestBase() {

    private fun subscriberFor(stream: VonageStream): VonageSubscriber =
        mockk(relaxed = true) { every { this@mockk.stream } returns stream }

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
                // The drop arrives after the SDK created the subscriber but before Call registered it.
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
    fun `given stream dropped after subscriber is added THEN participant is removed and subscriber released once`() =
        runTest(testDispatcher) {
            val stream = createVonageStream("sub-1", "Alice")
            val subscriber = subscriberFor(stream)
            every { mockSession.subscribe(any(), any()) } returns subscriber
            val call = createCall()

            call.connect(mockContext).test {
                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                assertEquals(1, call.participantsCount.value)

                capturedSessionListener!!.onStreamDropped(stream)
                capturedSessionListener!!.onStreamDropped(stream)
                runCurrent()

                assertEquals(0, call.participantsCount.value)
                verify(exactly = 1) { mockSession.unsubscribe(subscriber) }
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
                verify(exactly = 1) { mockSession.unsubscribe(firstSubscriber) }
                verify(exactly = 0) { mockSession.unsubscribe(secondSubscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }
}
