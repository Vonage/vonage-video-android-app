package com.vonage.android.kotlin.model

import com.vonage.android.kotlin.ext.SPEAKING_TIME_THRESHOLD
import com.vonage.android.kotlin.sdk.VonageAudioLevelListener
import com.vonage.android.kotlin.sdk.VonageBlurLevel
import com.vonage.android.kotlin.sdk.VonageNetworkCondition
import com.vonage.android.kotlin.sdk.VonageNetworkConditionListener
import com.vonage.android.kotlin.sdk.VonagePublisher
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Unit tests for [PublisherState.changeVisibility] and [PublisherState.toggleVideo].
 *
 * Key invariant under test: [PublisherState.changeVisibility] must not permanently corrupt
 * the publisher's video state. Specifically, calling changeVisibility(false) followed by
 * changeVisibility(true) must restore publishVideo to the user's intended value — it must
 * NOT read stream.hasVideo, which the OpenTok SDK sets to false when publishVideo is false.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PublisherStateTest {

    /**
     * Backing store for the mocked publishVideo property.
     * Initialised to true (publisher created with video on).
     */
    private var publishVideoState: Boolean = true

    private lateinit var mockPublisher: VonagePublisher
    private lateinit var publisherState: PublisherState

    @BeforeEach
    fun setUp() {
        publishVideoState = true
        mockPublisher = mockk(relaxed = true) {
            every { publishVideo } answers { publishVideoState }
            every { publishVideo = any() } answers { publishVideoState = firstArg() }
        }
        publisherState = PublisherState(
            publisherId = "publisher",
            vonagePublisher = mockPublisher,
        )
    }

    // region Network condition

    @Test
    fun `setup exposes the network condition reported by the SDK`() = runTest(UnconfinedTestDispatcher()) {
        var listener: VonageNetworkConditionListener? = null
        every { mockPublisher.setNetworkConditionListener(any()) } answers { listener = firstArg() }
        backgroundScope.launch { publisherState.setup() }

        listener!!.onNetworkCondition(VonageNetworkCondition(score = 4, reason = "none"))

        assertEquals(NetworkCondition(score = 4, reason = "none"), publisherState.networkCondition.value)
    }

    // endregion

    // region changeVisibility round-trip

    @Test
    fun `changeVisibility false then true restores publishVideo to user intent`() {
        // Precondition: video is on
        assertTrue(publishVideoState)

        // System hides the publisher tile (bandwidth optimisation)
        publisherState.changeVisibility(false)
        assertFalse(publishVideoState)

        // In the real OpenTok SDK, stream.hasVideo would now be false too.
        // The fix must NOT read stream.hasVideo here — it uses userIntendedVideoOn instead.

        // System reveals the publisher tile again
        publisherState.changeVisibility(true)

        // Video must be restored to the original user-intended value (true)
        assertTrue(publishVideoState)
    }

    @Test
    fun `multiple changeVisibility false calls followed by true restores publishVideo`() {
        publisherState.changeVisibility(false)
        publisherState.changeVisibility(false)
        publisherState.changeVisibility(false)

        publisherState.changeVisibility(true)

        assertTrue(publishVideoState)
    }

    @Test
    fun `changeVisibility true does not override an explicit user mute`() {
        // User deliberately turns off their camera
        publisherState.toggleVideo()
        assertFalse(publishVideoState)

        // Visibility system calls changeVisibility(true) — must not re-enable the camera
        publisherState.changeVisibility(true)

        assertFalse(publishVideoState)
    }

    // endregion

    // region toggleVideo intent tracking

    @Test
    fun `toggleVideo turns camera off then back on`() {
        // Initially on
        assertTrue(publishVideoState)

        publisherState.toggleVideo()
        assertFalse(publishVideoState)

        publisherState.toggleVideo()
        assertTrue(publishVideoState)
    }

    @Test
    fun `toggleVideo tracks user intent independently of visibility state`() {
        // Visibility system hides publisher (publishVideo = false, userIntendedVideoOn stays true)
        publisherState.changeVisibility(false)
        assertFalse(publishVideoState)

        // User explicitly turns off (toggles from intent=true → intent=false)
        publisherState.toggleVideo()

        // Camera should remain off and intent is now false
        assertFalse(publishVideoState)

        // changeVisibility(true) must NOT re-enable because user's intent is off
        publisherState.changeVisibility(true)
        assertFalse(publishVideoState)

        // User turns camera back on
        publisherState.toggleVideo()
        assertTrue(publishVideoState)
    }

    // endregion

    // region toggleVideo — effect reapplication

    @Test
    fun `toggleVideo reapplies background image effect when camera is turned back on`() {
        val effect = VideoEffect.BackgroundImage(id = "bg1", imagePath = "/path/to/image.jpg")
        publisherState.applyVideoEffect(effect)

        // Turn off
        publisherState.toggleVideo()
        assertFalse(publishVideoState)

        // Turn back on — SDK must receive applyBackgroundImage again
        publisherState.toggleVideo()
        assertTrue(publishVideoState)

        verify(exactly = 2) { mockPublisher.applyBackgroundImage("/path/to/image.jpg") }
    }

    @Test
    fun `toggleVideo does not reapply effect when camera is turned off`() {
        val effect = VideoEffect.BackgroundImage(id = "bg1", imagePath = "/path/to/image.jpg")
        publisherState.applyVideoEffect(effect)

        // Turn off — no additional applyBackgroundImage call expected
        publisherState.toggleVideo()
        assertFalse(publishVideoState)

        verify(exactly = 1) { mockPublisher.applyBackgroundImage("/path/to/image.jpg") }
    }

    @Test
    fun `toggleVideo reapplies blur effect when camera is turned back on`() {
        publisherState.applyVideoEffect(VideoEffect.BlurHigh)

        publisherState.toggleVideo() // off
        publisherState.toggleVideo() // on

        // Called once on applyVideoEffect, once on re-enable
        verify(exactly = 2) { mockPublisher.applyBlur(VonageBlurLevel.HIGH) }
    }

    @Test
    fun `toggleVideo with no effect does not call unnecessary SDK methods on re-enable`() {
        // Default effect is None — re-enabling should call applyBlur(NONE) once
        publisherState.toggleVideo() // off
        publisherState.toggleVideo() // on

        verify(exactly = 1) { mockPublisher.applyBlur(VonageBlurLevel.NONE) }
    }

    // endregion
    // region Talking

    @Test
    fun `given_loudAudioWithMicOn_THEN_isTalking`() = runTest {
        val (emit, state) = startTalkingState(micEnabled = true)

        emitLoudAudio(emit)

        assertTrue(state.isTalking.value)
    }

    @Test
    fun `given_loudAudioWithMicOff_THEN_isNotTalking`() = runTest {
        val (emit, state) = startTalkingState(micEnabled = false)

        emitLoudAudio(emit)

        assertFalse(state.isTalking.value)
    }

    @Test
    fun `given_talking_WHEN_micMuted_THEN_isNotTalking`() = runTest {
        val (emit, state) = startTalkingState(micEnabled = true)
        emitLoudAudio(emit)
        assertTrue(state.isTalking.value)

        state.toggleAudio()
        runCurrent()

        assertFalse(state.isTalking.value)
    }

    /**
     * Talking detection uses wall-clock hysteresis, so real time has to pass before a loud
     * level counts. The debounce afterwards runs on virtual time.
     */
    private fun TestScope.emitLoudAudio(emit: (Float) -> Unit) {
        Thread.sleep(SPEAKING_TIME_THRESHOLD + 50)
        emit(0.8f)
        emit(0.8f)
        advanceTimeBy(200.milliseconds)
        runCurrent()
    }

    private fun TestScope.startTalkingState(micEnabled: Boolean): Pair<(Float) -> Unit, PublisherState> {
        var publishAudio = micEnabled
        var listener: VonageAudioLevelListener? = null
        val publisher = mockk<VonagePublisher>(relaxed = true) {
            every { this@mockk.publishAudio } answers { publishAudio }
            every { this@mockk.publishAudio = any() } answers { publishAudio = firstArg() }
            every { setAudioLevelListener(any()) } answers { listener = firstArg() }
        }
        val state = PublisherState(publisherId = "publisher", vonagePublisher = publisher)
        backgroundScope.launch { state.setup() }
        runCurrent()
        return { level: Float -> listener!!.onAudioLevelUpdated(level) } to state
    }

    // endregion
}
