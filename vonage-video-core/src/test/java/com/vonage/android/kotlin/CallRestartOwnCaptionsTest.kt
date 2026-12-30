package com.vonage.android.kotlin

import app.cash.turbine.test
import com.vonage.android.kotlin.sdk.VonageConnection
import com.vonage.android.kotlin.sdk.VonagePublisherKitListener
import com.vonage.android.kotlin.sdk.VonageSubscriber
import com.vonage.android.kotlin.signal.ServerSignalPlugin
import com.vonage.android.kotlin.signal.SignalPlugin
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * Unit tests for [ServerSignalPlugin] dispatch and [Call.restartOwnCaptions].
 *
 * Extracted from [CallTest] to keep both classes within detekt's [LargeClass] threshold.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CallRestartOwnCaptionsTest : CallTestBase() {

    // region ServerSignalPlugin dispatch

    @Test
    fun `a signal without a connection should reach a ServerSignalPlugin`() = runTest(testDispatcher) {
        val serverPlugin = mockk<ServerSignalPlugin>(relaxed = true) {
            every { canHandle(any()) } returns true
        }
        val call = createCall(signalPlugins = listOf(serverPlugin))

        call.connect(mockContext).test {
            capturedSignalListener!!.onSignalReceived("captions", "{\"event\":\"restarted\"}", null)

            verify { serverPlugin.handleServerSignal("captions", "{\"event\":\"restarted\"}") }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a signal with a connection should not reach a ServerSignalPlugin`() = runTest(testDispatcher) {
        val serverPlugin = mockk<ServerSignalPlugin>(relaxed = true) {
            every { canHandle(any()) } returns true
        }
        val call = createCall(signalPlugins = listOf(serverPlugin))

        call.connect(mockContext).test {
            val remoteConnection = VonageConnection(connectionId = "conn-remote")
            capturedSignalListener!!.onSignalReceived("captions", "{\"event\":\"restarted\"}", remoteConnection)

            verify(exactly = 0) { serverPlugin.handleServerSignal(any(), any()) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a plain SignalPlugin should still receive handleSignal for a signal without a connection`() =
        runTest(testDispatcher) {
            val chatPlugin = mockk<SignalPlugin>(relaxed = true) {
                every { canHandle(any()) } returns true
            }
            val call = createCall(signalPlugins = listOf(chatPlugin))

            call.connect(mockContext).test {
                capturedSignalListener!!.onSignalReceived("chat", "hi", null)

                verify { chatPlugin.handleSignal("chat", "hi", "", true) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    // endregion

    // region restartOwnCaptions

    @Test
    fun `restartOwnCaptions with captions on and a stream should replace the own subscriber`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("pub-stream", "Me")
            every { mockVonagePublisher.stream } returns stream
            val firstSubscriber = mockk<VonageSubscriber>(relaxed = true)
            val secondSubscriber = mockk<VonageSubscriber>(relaxed = true)
            every { mockSession.subscribe(any(), stream) } returnsMany listOf(firstSubscriber, secondSubscriber)

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                call.enableCaptions()
                runCurrent()

                call.restartOwnCaptions()
                runCurrent()

                verify { mockSession.unsubscribe(firstSubscriber) }
                verify(exactly = 2) { mockSession.subscribe(mockContext, stream) }
                verify { secondSubscriber.setCaptionsListener(any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `restartOwnCaptions with captions off should not subscribe`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("pub-stream", "Me")
        every { mockVonagePublisher.stream } returns stream

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem() // Connected

            call.restartOwnCaptions()
            runCurrent()

            verify(exactly = 0) { mockSession.subscribe(mockContext, stream) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `two consecutive restarts should leave a single active subscriber`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("pub-stream", "Me")
        every { mockVonagePublisher.stream } returns stream
        val firstSubscriber = mockk<VonageSubscriber>(relaxed = true)
        val secondSubscriber = mockk<VonageSubscriber>(relaxed = true)
        val thirdSubscriber = mockk<VonageSubscriber>(relaxed = true)
        every { mockSession.subscribe(any(), stream) } returnsMany
            listOf(firstSubscriber, secondSubscriber, thirdSubscriber)

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem() // Connected

            call.enableCaptions()
            runCurrent()
            call.restartOwnCaptions()
            runCurrent()
            call.restartOwnCaptions()
            runCurrent()

            verify { mockSession.unsubscribe(firstSubscriber) }
            verify { mockSession.unsubscribe(secondSubscriber) }
            verify(exactly = 0) { mockSession.unsubscribe(thirdSubscriber) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `restartOwnCaptions without a stream yet should defer and resolve on onStreamCreated`() =
        runTest(testDispatcher) {
            val call = createCall()
            every { mockVonagePublisher.stream } returns null
            var capturedPublisherListener: VonagePublisherKitListener? = null
            every {
                mockVonagePublisher.setPublisherListener(any())
            } answers { capturedPublisherListener = firstArg() }
            val stream = createVonageStream("pub-stream", "Me")
            val subscriber = mockk<VonageSubscriber>(relaxed = true)
            every { mockSession.subscribe(any(), stream) } returns subscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                call.enableCaptions()
                runCurrent()
                call.restartOwnCaptions()
                runCurrent()

                verify(exactly = 0) { mockSession.subscribe(mockContext, stream) }

                capturedPublisherListener!!.onStreamCreated(stream)
                runCurrent()

                verify { mockSession.subscribe(mockContext, stream) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `restartOwnCaptions racing a disable should not leave the new subscriber active`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("pub-stream", "Me")
            every { mockVonagePublisher.stream } returns stream
            val subscriber = mockk<VonageSubscriber>(relaxed = true)
            // session.subscribe runs inside withContext(Dispatchers.Main); simulate the user
            // disabling captions while that call is in flight, before it resumes on the IO
            // dispatcher and would otherwise install the subscriber unconditionally.
            every { mockSession.subscribe(any(), stream) } answers {
                call.disableCaptions()
                callScheduler.runCurrent()
                subscriber
            }

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                call.enableCaptions()
                runCurrent()

                call.restartOwnCaptions()
                runCurrent()

                verify { mockSession.unsubscribe(subscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a failing unsubscribe should not prevent creating the new subscriber`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("pub-stream", "Me")
        every { mockVonagePublisher.stream } returns stream
        val firstSubscriber = mockk<VonageSubscriber>(relaxed = true)
        val secondSubscriber = mockk<VonageSubscriber>(relaxed = true)
        every { mockSession.subscribe(any(), stream) } returnsMany listOf(firstSubscriber, secondSubscriber)
        every { mockSession.unsubscribe(firstSubscriber) } throws RuntimeException("already destroyed")

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem() // Connected

            call.enableCaptions()
            runCurrent()

            call.restartOwnCaptions()
            runCurrent()

            verify(exactly = 2) { mockSession.subscribe(mockContext, stream) }
            verify { secondSubscriber.setCaptionsListener(any()) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Hidden self-subscriber audio

    @Test
    fun `createHiddenSelfSubscriber should stay subscribed to audio and mute via volume`() =
        runTest(testDispatcher) {
            // Confirmed on device: unsubscribing from audio stops caption delivery entirely.
            val call = createCall()
            val stream = createVonageStream("pub-stream", "Me")
            every { mockVonagePublisher.stream } returns stream
            val subscriber = mockk<VonageSubscriber>(relaxed = true)
            every { mockSession.subscribe(any(), stream) } returns subscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                call.enableCaptions()
                runCurrent()

                verify { subscriber.subscribeToAudio = true }
                verify { subscriber.audioVolume = 0.0 }
                verify { subscriber.subscribeToVideo = false }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a restart that overlaps another one should cancel the first and keep only the second`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("pub-stream", "Me")
            every { mockVonagePublisher.stream } returns stream
            val firstSubscriber = mockk<VonageSubscriber>(relaxed = true)
            val secondSubscriber = mockk<VonageSubscriber>(relaxed = true)

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                every { mockSession.subscribe(any(), stream) } returns firstSubscriber
                call.enableCaptions()
                runCurrent()

                // Force a second restart while the first one's subscribe is still in flight.
                every { mockSession.subscribe(any(), stream) } answers {
                    every { mockSession.subscribe(any(), stream) } returns secondSubscriber
                    call.restartOwnCaptions()
                    callScheduler.runCurrent()
                    firstSubscriber
                }
                call.restartOwnCaptions()
                runCurrent()

                verify { mockSession.unsubscribe(firstSubscriber) }
                verify(exactly = 0) { mockSession.unsubscribe(secondSubscriber) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    // endregion
}
