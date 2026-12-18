package com.vonage.android.kotlin.model

import android.view.View
import androidx.compose.runtime.Stable
import com.vonage.android.kotlin.sdk.VonageCameraFacing
import com.vonage.android.kotlin.sdk.VonageSession
import kotlinx.coroutines.flow.StateFlow

/**
 * Base interface for all participants in a video call.
 *
 * Represents both publishers (local user) and subscribers (remote users).
 * Provides reactive state flows for audio/video state and audio levels.
 */
@Stable
interface Participant {
    /** Unique identifier (stream ID for subscribers, constant for publisher) */
    val id: String

    /** True if this is the local publisher, false if remote subscriber */
    val isPublisher: Boolean

    /** Stream connection id identifier */
    val connectionId: String

    /** Timestamp when the participant joined (milliseconds since epoch) */
    val creationTime: Long

    /** True if VideoSource equals SCREEN */
    val isScreenShare: Boolean

    /** Source of the video stream (camera or screen share) */
    val videoSource: VideoSource

    /** Display name of the participant */
    val name: String

    /** StateFlow indicating if microphone is enabled */
    val isMicEnabled: StateFlow<Boolean>

    /** StateFlow indicating if camera is enabled */
    val isCameraEnabled: StateFlow<Boolean>

    /** StateFlow indicating if participant is currently talking */
    val isTalking: StateFlow<Boolean>

    /** StateFlow of audio level (0.0 to 1.0) */
    val audioLevel: StateFlow<Float>

    /** Android View for rendering the video stream */
    val view: View

    /**
     * Changes the visibility state for bandwidth optimization.
     *
     * @param visible True to enable video, false to disable
     */
    fun changeVisibility(visible: Boolean) {}

    /**
     * Reinitializes the video renderer to fix layout issues when container size changes.
     * This forces the OpenTok renderer to remeasure and apply correct scaling/cropping.
     */
    fun reinitializeRenderer() {}

    /**
     * Reports the size in px of the view this participant's video is rendered in, so the
     * received video quality can follow it. See `docs/VIDEO_QUALITY_POLICY.md`.
     */
    fun onRenderedSizeChanged(width: Int, height: Int) {}

    /**
     * Cleans up resources when removing the participant.
     *
     * @param session The session to unsubscribe from
     */
    fun clean(session: VonageSession) {}
}

/**
 * Extended interface for publisher participants with camera controls.
 */
@Stable
interface PublisherParticipant : Participant {
    override val isPublisher: Boolean
        get() = true

    /** Human-readable label for the capture resolution and frame rate (e.g. "720p / 15 FPS") */
    val captureInfoLabel: String
        get() = ""

    /** StateFlow of current camera type (front/back) */
    val camera: StateFlow<CameraType>

    /** StateFlow of the currently applied video effect */
    val videoEffect: StateFlow<VideoEffect>

    /** StateFlow of current noise suppression state */
    val noiseSuppression: StateFlow<NoiseSuppression>

    /** Toggles video on/off */
    fun toggleVideo()

    /** Toggles audio on/off */
    fun toggleAudio()

    fun toggleNoiseSuppression()

    /** Switches between front and back camera */
    fun cycleCamera()

    /** Applies a video effect (blur level or background image) */
    fun applyVideoEffect(effect: VideoEffect)

    /** Cleans up publisher resources */
    fun clean()
}

/**
 * Which way the publisher's camera faces.
 */
enum class CameraType {
    UNKNOWN,
    BACK,
    FRONT,
}

internal fun CameraType.toVonageCameraFacing(): VonageCameraFacing = when (this) {
    CameraType.BACK -> VonageCameraFacing.BACK
    CameraType.FRONT, CameraType.UNKNOWN -> VonageCameraFacing.FRONT
}

internal fun VonageCameraFacing.toCameraType(): CameraType = when (this) {
    VonageCameraFacing.BACK -> CameraType.BACK
    VonageCameraFacing.FRONT -> CameraType.FRONT
}

enum class VideoSource {
    CAMERA,
    SCREEN
}
