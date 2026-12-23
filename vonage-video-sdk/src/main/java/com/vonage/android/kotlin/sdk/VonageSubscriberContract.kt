package com.vonage.android.kotlin.sdk

import android.view.View

/**
 * Abstraction over a Vonage Video subscriber (remote participant's stream).
 *
 * Encapsulates all subscriber operations and listener management without
 * exposing the underlying SDK types. Designed to be easily mockable for testing.
 */
interface VonageSubscriber {

    val stream: VonageStream
    val view: View

    var subscribeToVideo: Boolean
    var subscribeToAudio: Boolean
    var subscribeToCaptions: Boolean

    /**
     * Playback volume for this subscriber, from 0 (muted) to 100 (full).
     *
     * Prefer this to silence a subscriber instead of setting [subscribeToAudio] to `false`:
     * unsubscribing from audio also stops caption delivery for that stream on this SDK.
     */
    var audioVolume: Double

    fun reinitializeRenderer()
    fun setStreamListener(listener: VonageSubscriberStreamListener?)
    fun setVideoListener(listener: VonageSubscriberVideoListener?)
    fun setAudioLevelListener(listener: VonageAudioLevelListener?)
    fun setVideoStatsListener(listener: VonageSubscriberVideoStatsListener?)
    fun setAudioStatsListener(listener: VonageSubscriberAudioStatsListener?)
    fun setNetworkConditionListener(listener: VonageNetworkConditionListener?)
    fun setCaptionsListener(listener: VonageCaptionsListener?)

    /**
     * Translates the captions received from this subscriber into [languageCode]
     * (BCP-47, e.g. `es-ES`), or restores the original language when `null`.
     *
     * @throws IllegalArgumentException if the SDK does not support [languageCode].
     */
    fun setCaptionsTranslationLanguage(languageCode: String?)

    /**
     * Asks the media router to forward the simulcast layer closest to [size], or the
     * highest layer when `null`. Only effective in routed sessions with simulcast publishers.
     */
    fun setPreferredResolution(size: VonageVideoSize?)

    /**
     * Asks the media router to forward at most [fps] frames per second, or the
     * publisher's full frame rate when `null`. Only effective in routed sessions.
     */
    fun setPreferredFrameRate(fps: Float?)
}

/** A video size in pixels. */
data class VonageVideoSize(val width: Int, val height: Int)

// region Subscriber listener interfaces

interface VonageSubscriberStreamListener {
    fun onReconnected()
    fun onDisconnected()
}

interface VonageSubscriberVideoListener {
    fun onVideoEnabled(reason: String)
    fun onVideoDisabled(reason: String)
    fun onVideoDataReceived()
    fun onVideoDisableWarning()
    fun onVideoDisableWarningLifted()
}

fun interface VonageCaptionsListener {
    fun onCaption(name: String, streamId: String, text: String, isFinal: Boolean)
}

// endregion

// region Subscriber stats

fun interface VonageSubscriberVideoStatsListener {
    fun onVideoStats(stats: VonageSubscriberVideoStatsEntry)
}

data class VonageSubscriberVideoStatsEntry(
    val videoPacketsReceived: Int,
    val videoPacketsLost: Int,
    val videoBytesReceived: Int,
    val width: Int,
    val height: Int,
    val codec: String,
    val decodedFrameRate: Double,
    val bitrate: Long,
    val freezeCount: Long,
    val totalFreezesDuration: Long,
    val estimatedBandwidthInBps: Long?,
)

fun interface VonageSubscriberAudioStatsListener {
    fun onAudioStats(stats: VonageSubscriberAudioStatsEntry)
}

data class VonageSubscriberAudioStatsEntry(
    val audioPacketsReceived: Int,
    val audioPacketsLost: Int,
    val audioBytesReceived: Int,
    val estimatedBandwidthInBps: Long?,
)

// endregion
