package com.vonage.android.kotlin

import app.cash.turbine.test
import com.vonage.android.kotlin.model.DegradationPreference
import com.vonage.android.kotlin.model.ParticipantState
import com.vonage.android.kotlin.model.PublisherState
import com.vonage.android.kotlin.model.SessionEvent
import com.vonage.android.kotlin.model.VideoEffect
import com.vonage.android.kotlin.sdk.VonageCaptionsListener
import com.vonage.android.kotlin.sdk.VonageConnection
import com.vonage.android.kotlin.sdk.VonageError
import com.vonage.android.kotlin.sdk.VonagePublisher
import com.vonage.android.kotlin.sdk.VonageSubscriber
import com.vonage.android.kotlin.signal.ChatSignalPlugin
import com.vonage.android.kotlin.signal.RawSignal
import com.vonage.android.kotlin.signal.SignalPlugin
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit tests for [Call] — session lifecycle, signals, publisher, captions, subscribers,
 * pinning, archiving, and degradation preference.
 *
 * Active-speaker tests live in [CallActiveSpeakerTest].
 * Shared test infrastructure is in [CallTestBase].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CallTest : CallTestBase() {

    // region Session lifecycle

    @Test
    fun `connect should emit Connected event when session connects`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            capturedSessionListener!!.onConnected()
            assertEquals(SessionEvent.Connected, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should call session connect with token`() = runTest(testDispatcher) {
        val call = createCall(token = "my-token")

        call.connect(mockContext).test {
            verify { mockSession.connect("my-token") }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should emit Disconnected event when session disconnects`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            capturedSessionListener!!.onDisconnected()
            assertEquals(SessionEvent.Disconnected, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should emit Error event on session error`() = runTest(testDispatcher) {
        val call = createCall()
        val error = VonageError(code = 1006, message = "Connection failed")

        call.connect(mockContext).test {
            capturedSessionListener!!.onError(error)
            val event = awaitItem()
            assertTrue(event is SessionEvent.Error)
            assertEquals(error, (event as SessionEvent.Error).error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should emit StreamReceived when remote stream arrives`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-1", "Remote User")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            assertEquals(SessionEvent.StreamReceived("stream-1"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should emit StreamDropped when remote stream is removed`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-2", "User 2")

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamDropped(stream)
            runCurrent()
            assertEquals(SessionEvent.StreamDropped("stream-2"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `connect should publish to session on Connected`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            verify { mockPublisherFactory.createPublisherState(mockContext) }
            verify { mockSession.publish(mockVonagePublisher) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `pauseSession should delegate to session pause`() = runTest(testDispatcher) {
        val call = createCall()
        call.pauseSession()
        verify { mockSession.pause() }
    }

    @Test
    fun `resumeSession should delegate to session resume`() = runTest(testDispatcher) {
        val call = createCall()
        call.resumeSession()
        verify { mockSession.resume() }
    }

    @Test
    fun `endSession should unpublish, destroy publisher, disconnect, and clear listeners`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem() // Connected

            call.endSession()

            verify { mockSession.unpublish(mockVonagePublisher) }
            verify { mockVonagePublisher.destroy() }
            verify { mockSession.setSessionListener(null) }
            verify { mockSession.setSignalListener(null) }
            verify { mockSession.disconnect() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Signals

    @Test
    fun `sendChatMessage should route through chat signal plugin`() = runTest(testDispatcher) {
        val chatPlugin = mockk<SignalPlugin>(relaxed = true) {
            every { canHandle("chat") } returns true
            every { sendSignal(any(), any()) } returns RawSignal("chat", "Hello!")
        }
        val call = createCall(signalPlugins = listOf(chatPlugin))

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.sendChatMessage("Hello!")

            verify { chatPlugin.sendSignal(any(), "Hello!") }
            verify { mockSession.sendSignal("chat", "Hello!") }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sendEmoji should route through reaction signal plugin`() = runTest(testDispatcher) {
        val reactionPlugin = mockk<SignalPlugin>(relaxed = true) {
            every { canHandle("emoji") } returns true
            every { sendSignal(any(), any()) } returns RawSignal("emoji", "👍")
        }
        val call = createCall(signalPlugins = listOf(reactionPlugin))

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.sendEmoji("👍")

            verify { reactionPlugin.sendSignal(any(), "👍") }
            verify { mockSession.sendSignal("emoji", "👍") }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `incoming signals should be dispatched to matching plugins`() = runTest(testDispatcher) {
        val chatPlugin = mockk<SignalPlugin>(relaxed = true) {
            every { canHandle(any()) } returns true
        }
        val call = createCall(signalPlugins = listOf(chatPlugin))

        call.connect(mockContext).test {
            val remoteConnection = VonageConnection(connectionId = "conn-remote")
            capturedSignalListener!!.onSignalReceived("chat", "Hi there", remoteConnection)

            verify {
                chatPlugin.handleSignal("chat", "Hi there", any(), false)
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `incoming signal from self should set isYou to true`() = runTest(testDispatcher) {
        val chatPlugin = mockk<SignalPlugin>(relaxed = true) {
            every { canHandle(any()) } returns true
        }
        val call = createCall(signalPlugins = listOf(chatPlugin))

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            val localConnection = VonageConnection(connectionId = "conn-local")
            capturedSignalListener!!.onSignalReceived("chat", "my message", localConnection)

            verify {
                chatPlugin.handleSignal("chat", "my message", "", true)
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `listenUnreadChatMessages should delegate to ChatSignalPlugin`() = runTest(testDispatcher) {
        val chatPlugin = mockk<ChatSignalPlugin>(relaxed = true) {
            every { canHandle(any()) } returns true
        }
        val call = createCall(signalPlugins = listOf(chatPlugin))

        call.listenUnreadChatMessages(true)

        verify { chatPlugin.listenUnread(true) }
    }

    // endregion

    // region Publisher

    @Test
    fun `toggleLocalVideo should delegate to publisher`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.toggleLocalVideo()

            verify { mockPublisherState.toggleVideo() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleLocalCamera should delegate to publisher`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.toggleLocalCamera()

            verify { mockPublisherState.cycleCamera() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleLocalAudio should delegate to publisher`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.toggleLocalAudio()

            verify { mockPublisherState.toggleAudio() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `applyLocalVideoEffect should delegate to publisher`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.applyLocalVideoEffect(VideoEffect.BlurLow)

            verify { mockPublisherState.applyVideoEffect(VideoEffect.BlurLow) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleLocalVideo without publisher should be no-op`() = runTest(testDispatcher) {
        val call = createCall()

        call.toggleLocalVideo()

        verify(exactly = 0) { mockPublisherState.toggleVideo() }
    }

    // endregion

    // region Pinning

    @Test
    fun `togglePinParticipant twice should unpin`() = runTest(testDispatcher) {
        val call = createCall()

        call.togglePinParticipant("participant-1")
        call.togglePinParticipant("participant-1")

        call.pinnedParticipantIds.test {
            assertTrue(awaitItem().isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Force mute

    @Test
    fun `forceMuteParticipant with unknown id should be no-op`() = runTest(testDispatcher) {
        val call = createCall()
        call.forceMuteParticipant("unknown-id")
        verify(exactly = 0) { mockSession.forceMuteStream(any()) }
    }

    // endregion

    // region Archiving

    @Test
    fun `active archives should be empty initially`() = runTest(testDispatcher) {
        val call = createCall()
        assertEquals(emptyMap<String, String?>(), call.activeArchives.value)
    }

    @Test
    fun `archive started should add the archive with its name`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            capturedArchiveListener!!.onArchiveStarted("archive-1", "MyArchive")

            assertEquals(mapOf("archive-1" to "MyArchive"), call.activeArchives.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `archive stopped should remove only that archive`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            capturedArchiveListener!!.onArchiveStarted("recording-id", "recording")
            capturedArchiveListener!!.onArchiveStarted("transcription-id", "transcription")
            capturedArchiveListener!!.onArchiveStopped("recording-id")

            assertEquals(mapOf("transcription-id" to "transcription"), call.activeArchives.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `archive stopped of an unknown archive should keep the active archives`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            capturedArchiveListener!!.onArchiveStarted("archive-1", null)
            capturedArchiveListener!!.onArchiveStopped("unknown")

            assertEquals(mapOf("archive-1" to null), call.activeArchives.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Captions

    @Test
    fun `captions state flow should be empty initially`() = runTest(testDispatcher) {
        val call = createCall()
        assertTrue(call.captionsStateFlow.value.isEmpty())
    }

    @Test
    fun `captionsDelegate should keep line visible immediately after isFinal`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("stream-1", "Alice")
            var capturedCaptionsListener: VonageCaptionsListener? = null
            val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
                every { this@mockk.stream } returns stream
                every { setCaptionsListener(any()) } answers { capturedCaptionsListener = firstArg() }
            }
            every { mockSession.subscribe(any(), any()) } returns mockSubscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                awaitItem() // StreamReceived

                capturedCaptionsListener!!.onCaption("Alice", "stream-1", "Hello!", isFinal = true)
                runCurrent()

                // Cooldown not elapsed — line must still be visible
                assertEquals(1, call.captionsStateFlow.value.size)
                assertEquals("Hello!", call.captionsStateFlow.value.first().text)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `captionsDelegate should hide line after 2s cooldown`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-1", "Alice")
        var capturedCaptionsListener: VonageCaptionsListener? = null
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
            every { setCaptionsListener(any()) } answers { capturedCaptionsListener = firstArg() }
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem() // Connected

            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            awaitItem() // StreamReceived

            capturedCaptionsListener!!.onCaption("Alice", "stream-1", "Hello!", isFinal = true)
            runCurrent()

            assertEquals(1, call.captionsStateFlow.value.size)

            // Advance past the 2-second cooldown
            callScheduler.advanceTimeBy(2_001.milliseconds)

            assertTrue(call.captionsStateFlow.value.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `captionsDelegate should cancel cooldown when new caption arrives for same stream`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("stream-1", "Alice")
            var capturedCaptionsListener: VonageCaptionsListener? = null
            val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
                every { this@mockk.stream } returns stream
                every { setCaptionsListener(any()) } answers { capturedCaptionsListener = firstArg() }
            }
            every { mockSession.subscribe(any(), any()) } returns mockSubscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                awaitItem() // StreamReceived

                // Final caption starts cooldown
                capturedCaptionsListener!!.onCaption("Alice", "stream-1", "Hello!", isFinal = true)
                runCurrent()

                // New caption arrives before 2s — cancels timer
                capturedCaptionsListener!!.onCaption("Alice", "stream-1", "World!", isFinal = false)
                runCurrent()

                // Advance past the original 2-second window
                callScheduler.advanceTimeBy(2_001.milliseconds)

                // Line still visible — hide timer was cancelled by the new caption
                assertEquals(1, call.captionsStateFlow.value.size)
                assertEquals("World!", call.captionsStateFlow.value.first().text)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `disableCaptions should cancel all pending timers and clear state immediately`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("stream-1", "Alice")
            var capturedCaptionsListener: VonageCaptionsListener? = null
            val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
                every { this@mockk.stream } returns stream
                every { setCaptionsListener(any()) } answers { capturedCaptionsListener = firstArg() }
            }
            every { mockSession.subscribe(any(), any()) } returns mockSubscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                capturedSessionListener!!.onStreamReceived(stream)
                runCurrent()
                awaitItem() // StreamReceived

                capturedCaptionsListener!!.onCaption("Alice", "stream-1", "Hello!", isFinal = true)
                runCurrent()

                assertEquals(1, call.captionsStateFlow.value.size)

                // Disable clears state immediately without waiting for timers
                call.disableCaptions()
                runCurrent()

                assertTrue(call.captionsStateFlow.value.isEmpty())

                // Advance past cooldown — state must remain empty (timer was cancelled)
                callScheduler.advanceTimeBy(2_001.milliseconds)

                assertTrue(call.captionsStateFlow.value.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `new subscriber without translation language should not call the SDK`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-1", "Alice")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            awaitItem() // StreamReceived

            call.setCaptionsTranslationLanguage(null)
            runCurrent()

            verify(exactly = 0) { mockSubscriber.setCaptionsTranslationLanguage(any()) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `new subscriber should receive the selected translation language`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-1", "Alice")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber
        call.setCaptionsTranslationLanguage("es-ES")
        runCurrent()

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            awaitItem() // StreamReceived

            verify(exactly = 1) { mockSubscriber.setCaptionsTranslationLanguage("es-ES") }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `clearing the translation language should restore the spoken language`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("stream-1", "Alice")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            awaitItem() // StreamReceived

            call.setCaptionsTranslationLanguage("es-ES")
            runCurrent()
            call.setCaptionsTranslationLanguage(null)
            runCurrent()

            verifyOrder {
                mockSubscriber.setCaptionsTranslationLanguage("es-ES")
                mockSubscriber.setCaptionsTranslationLanguage(null)
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Subscribers

    @Test
    fun `onStreamReceived should subscribe and add participant`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("sub-1", "Bob")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()

            assertEquals(SessionEvent.StreamReceived("sub-1"), awaitItem())
            verify { mockSession.subscribe(mockContext, stream) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `onStreamDropped should remove participant`() = runTest(testDispatcher) {
        val call = createCall()
        val stream = createVonageStream("sub-2", "Alice")
        val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
            every { this@mockk.stream } returns stream
        }
        every { mockSession.subscribe(any(), any()) } returns mockSubscriber

        call.connect(mockContext).test {
            capturedSessionListener!!.onStreamReceived(stream)
            runCurrent()
            awaitItem() // StreamReceived

            capturedSessionListener!!.onStreamDropped(stream)
            runCurrent()

            assertEquals(SessionEvent.StreamDropped("sub-2"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion

    // region Initial state

    @Test
    fun `initial participantsStateFlow should be empty`() = runTest(testDispatcher) {
        val call = createCall()
        assertTrue(call.participantsStateFlow.value.isEmpty())
    }

    // endregion

    // region Visibility

    @Test
    fun `updateParticipantVisibilityFlow should never call changeVisibility on publisher`() =
        runTest(testDispatcher) {
            val call = createCall()

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                // Snapshot flow that does NOT include PUBLISHER_ID — simulates the publisher
                // tile being off-screen (e.g. scrolled off thumbnail strip in SPEAKER_LAYOUT).
                val visibilityFlow = MutableStateFlow(listOf("some-remote-id"))
                call.updateParticipantVisibilityFlow(visibilityFlow)
                runCurrent()

                // Publisher's changeVisibility must never be called by the visibility system.
                verify(exactly = 0) { mockPublisherState.changeVisibility(any()) }
                cancelAndIgnoreRemainingEvents()
            }
        }

    // endregion

    // region Stream property changes (Bug A)

    @Test
    fun `onStreamPropertyChanged with unknown streamId should be a no-op`() =
        runTest(testDispatcher) {
            val call = createCall()

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                // Firing a property change for a stream that was never subscribed must not throw
                // and must not change any observable state.
                capturedSessionListener!!.onStreamPropertyChanged(
                    streamId = "unknown-stream",
                    hasVideo = false,
                    hasAudio = false,
                )
                runCurrent()

                // Participant count must remain 1 (only the publisher)
                assertEquals(1, call.participantsCount.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `onStreamPropertyChanged with known streamId should update participant mic state`() =
        runTest(testDispatcher) {
            val call = createCall()
            val stream = createVonageStream("sub-1", "Bob")
            val mockSubscriber = mockk<VonageSubscriber>(relaxed = true) {
                every { this@mockk.stream } returns stream
            }
            every { mockSession.subscribe(any(), any()) } returns mockSubscriber

            call.connect(mockContext).test {
                triggerConnectedAndWaitForPublisher()
                awaitItem() // Connected

                // Subscribe to participantsStateFlow so its upstream (sample) becomes active.
                val participantsCollectorJob = launch {
                    call.participantsStateFlow.collect { }
                }

                capturedSessionListener!!.onStreamReceived(stream)
                Thread.sleep(200)
                callScheduler.runCurrent()
                awaitItem() // StreamReceived

                // Advance past the 100ms sample on participantsStateFlow so the subscriber
                // appears in the emitted list.
                callScheduler.advanceTimeBy(200.milliseconds)
                runCurrent()

                val participant = call.participantsStateFlow.value
                    .filterIsInstance<ParticipantState>()
                    .firstOrNull { it.id == "sub-1" }
                assertNotNull(participant, "Subscriber must appear in participantsStateFlow")
                assertTrue(participant!!.isMicEnabled.value, "Mic should initially be enabled")

                // Simulate remote publisher muting their mic.
                capturedSessionListener!!.onStreamPropertyChanged("sub-1", hasVideo = true, hasAudio = false)

                assertFalse(
                    participant.isMicEnabled.value,
                    "isMicEnabled must be false after onStreamPropertyChanged(hasAudio=false)",
                )

                participantsCollectorJob.cancel()
                cancelAndIgnoreRemainingEvents()
            }
        }

    // endregion

    // region Degradation Preference

    @Test
    fun `setDegradationPreference should apply preference and cycle video`() = runTest(testDispatcher) {
        val call = createCall()
        every { mockVonagePublisher.publishVideo } returns true

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.setDegradationPreference(DegradationPreference.MAINTAIN_FRAME_RATE)
            callScheduler.runCurrent()
            testScheduler.advanceTimeBy(200.milliseconds)
            testScheduler.runCurrent()

            verify { mockPublisherState.applyDegradationPreference(DegradationPreference.MAINTAIN_FRAME_RATE) }
            verify { mockVonagePublisher.publishVideo = false }
            verify { mockVonagePublisher.publishVideo = true }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `setDegradationPreference should not cycle video when video is off`() = runTest(testDispatcher) {
        val call = createCall()
        every { mockVonagePublisher.publishVideo } returns false

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            awaitItem()

            call.setDegradationPreference(DegradationPreference.BALANCED)

            verify { mockPublisherState.applyDegradationPreference(DegradationPreference.BALANCED) }
            verify(exactly = 0) { mockVonagePublisher.publishVideo = false }
            verify(exactly = 0) { mockVonagePublisher.publishVideo = true }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `setDegradationPreference without publisher should be no-op`() = runTest(testDispatcher) {
        val call = createCall()

        call.setDegradationPreference(DegradationPreference.MAINTAIN_RESOLUTION)

        verify(exactly = 0) { mockPublisherState.applyDegradationPreference(any()) }
    }

    // endregion

    // region Screen sharing

    @Test
    fun `stopCapturingScreen without an active share should be a no-op`() = runTest(testDispatcher) {
        val call = createCall()

        call.stopCapturingScreen()

        verify(exactly = 0) { mockSession.unpublish(any()) }
    }

    @Test
    fun `stopCapturingScreen should unpublish the screen publisher`() = runTest(testDispatcher) {
        val screenPublisher = mockk<VonagePublisher>(relaxed = true)
        every { mockPublisherFactory.createScreenSharePublisherState(any(), any(), any()) } returns
            PublisherState(publisherId = Call.PUBLISHER_SCREEN_ID, vonagePublisher = screenPublisher)
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            call.startCapturingScreen(mockk(relaxed = true))
            runCurrent()
            verify { mockSession.publish(screenPublisher) }

            call.stopCapturingScreen()
            call.stopCapturingScreen()

            verify(exactly = 1) { mockSession.unpublish(screenPublisher) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `stopCapturingScreen before the share publishes should cancel it`() = runTest(testDispatcher) {
        val call = createCall()

        call.connect(mockContext).test {
            triggerConnectedAndWaitForPublisher()
            call.startCapturingScreen(mockk(relaxed = true))
            call.stopCapturingScreen()
            runCurrent()

            verify(exactly = 0) { mockPublisherFactory.createScreenSharePublisherState(any(), any(), any()) }
            verify(exactly = 0) { mockSession.unpublish(any()) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion
}
