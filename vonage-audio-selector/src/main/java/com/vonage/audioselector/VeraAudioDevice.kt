package com.vonage.audioselector

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresPermission
import com.opentok.android.BaseAudioDevice
import java.nio.ByteBuffer
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.withLock

// Kept out of the companion object, whose constants are part of the published binary API.
private const val NO_SAMPLES = -1

/**
 * Custom audio device implementation for Vonage Video SDK.
 *
 * Provides low-level audio capture and rendering with acoustic echo cancellation
 * and noise suppression. Manages separate threads for capturing (recording) and
 * rendering (playback) audio streams.
 *
 * Based on OpenTok Advanced Audio Driver sample but simplified to remove Bluetooth
 * and audio output routing management.
 *
 * Features:
 * - Acoustic echo cancellation when available
 * - Noise suppression when available
 * - Dual-thread architecture for capture and render
 * - Delay estimation for audio sync
 * - Dynamic buffer sizing based on device capabilities
 *
 * Audio errors never throw: BaseAudioDevice only reports failures through the boolean results of
 * its init/start/stop calls, and an exception on the capture or render thread crashes the app.
 * When the audio server dies (`ERROR_DEAD_OBJECT`) the stream is re-created a bounded number of
 * times; any other read/write error stops that stream's thread and is logged.
 *
 * @param context Android context for accessing AudioManager
 *
 * @see <a href="https://github.com/opentok/opentok-android-sdk-samples/blob/main/Advanced-Audio-Driver-Kotlin/app/src/main/java/com/tokbox/sample/advancedaudiodriver/AdvancedAudioDevice.java">Original implementation</a>
 */
@Suppress("MagicNumber", "SwallowedException")
class VeraAudioDevice internal constructor(
    context: Context,
    private val streamFactory: AudioStreamFactory,
    recoveryBackoffMs: Long,
) : BaseAudioDevice() {

    private var audioTrack: AudioTrack? = null
    private var audioRecord: AudioRecord? = null

    /** Capture and render buffers */
    private var playBuffer: ByteBuffer? = null
    private var recBuffer: ByteBuffer? = null
    private var tempBufPlay: ByteArray
    private var tempBufRec: ByteArray

    private val rendererLock = ReentrantLock(true)
    private val renderEvent: Condition = rendererLock.newCondition()

    @Volatile
    private var isRendering = false

    @Volatile
    private var shutdownRenderThread = false

    private val captureLock = ReentrantLock(true)
    private val captureEvent: Condition = captureLock.newCondition()

    @Volatile
    private var isCapturing = false

    @Volatile
    private var shutdownCaptureThread = false

    private val captureSettings: AudioSettings
    private val rendererSettings: AudioSettings
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    /** Capturing delay estimation in milliseconds */
    private var estimatedCaptureDelay = 0

    /** Rendering delay estimation - tracks buffered samples */
    private var bufferedPlaySamples = 0
    private var playPosition = 0
    private var estimatedRenderDelay = 0

    private val audioManager: AudioManager

    private var outputSamplingRate: Int = DEFAULT_SAMPLE_RATE
    private val captureSamplingRate: Int = DEFAULT_SAMPLE_RATE
    private var samplesPerBuffer: Int = DEFAULT_SAMPLES_PER_BUFFER

    private var isPaused: Boolean

    private val captureRecovery = DeadObjectRecovery("AudioRecord", recoveryBackoffMs)
    private val renderRecovery = DeadObjectRecovery("AudioTrack", recoveryBackoffMs)

    private val captureThread = Runnable { runAudioLoop("Capture", ::captureLoop) }

    private val renderThread = Runnable { runAudioLoop("Render", ::renderLoop) }

    /**
     * Uses the default platform audio streams.
     *
     * @param context Android context for accessing AudioManager
     */
    constructor(context: Context) : this(context, PlatformAudioStreamFactory, DeadObjectRecovery.DEFAULT_BACKOFF_MS)

    init {
        recBuffer = ByteBuffer.allocateDirect(DEFAULT_BUFFER_SIZE.coerceAtLeast(0))
        tempBufRec = ByteArray(DEFAULT_BUFFER_SIZE)
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        var outputBufferSize: Int = DEFAULT_BUFFER_SIZE

        try {
            outputSamplingRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE).toInt()
        } finally {
            if (outputSamplingRate == 0) {
                outputSamplingRate = DEFAULT_SAMPLE_RATE
            }
        }
        try {
            samplesPerBuffer = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER).toInt()
            outputBufferSize = (SAMPLE_SIZE_IN_BYTES * samplesPerBuffer * NUM_CHANNELS_RENDERING)
        } catch (numberFormatException: NumberFormatException) {
            Log.e(TAG, "VeraAudioDevice(): " + numberFormatException.message)
        } finally {
            if (outputBufferSize == 0) {
                outputBufferSize = DEFAULT_BUFFER_SIZE
                samplesPerBuffer = DEFAULT_SAMPLES_PER_BUFFER
            }
        }

        playBuffer = ByteBuffer.allocateDirect(outputBufferSize.coerceAtLeast(0))

        tempBufPlay = ByteArray(outputBufferSize)

        captureSettings = AudioSettings(captureSamplingRate, NUM_CHANNELS_CAPTURING)
        rendererSettings = AudioSettings(outputSamplingRate, NUM_CHANNELS_RENDERING)

        isPaused = false
    }

    /**
     * Initializes the audio capturer (microphone).
     *
     * Creates AudioRecord instance with noise suppression and echo cancellation
     * if available on the device. Starts the capture thread for processing audio.
     *
     * @return True if initialization succeeded, false if AudioRecord cannot be initialized
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun initCapturer(): Boolean {
        Log.d(TAG, "Init capturer")
        if (!captureLock.withLock { createAudioRecord() }) {
            return false
        }
        shutdownCaptureThread = false
        Thread(captureThread).start()
        return true
    }

    //region Capturer
    /**
     * Starts audio capture from the microphone.
     *
     * @return True if capture started successfully
     */
    override fun startCapturer(): Boolean {
        Log.d(TAG, "Start capturer")
        captureLock.withLock {
            val record = audioRecord
            if (record == null) {
                Log.e(TAG, "startCapturer(): AudioRecord is not initialized")
                return false
            }
            try {
                record.startRecording()
            } catch (e: IllegalStateException) {
                Log.e(TAG, "startCapturer(): startRecording() failed", e)
                return false
            }
            isCapturing = true
            captureEvent.signal()
        }
        return true
    }

    /**
     * Stops audio capture from the microphone.
     *
     * @return True if capture stopped successfully
     */
    override fun stopCapturer(): Boolean {
        Log.d(TAG, "Stop capturer")
        captureLock.withLock {
            isCapturing = false
            try {
                if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord?.stop()
                }
            } catch (e: IllegalStateException) {
                Log.w(TAG, "stopCapturer(): stop() failed", e)
            }
        }
        return true
    }

    /**
     * Destroys the audio capturer and releases all resources.
     *
     * Releases echo canceler, noise suppressor, and AudioRecord instance.
     *
     * @return True if destruction succeeded
     */
    override fun destroyCapturer(): Boolean {
        Log.d(TAG, "Destroy capturer")
        captureLock.withLock {
            releaseAudioRecord()
            shutdownCaptureThread = true
            captureEvent.signal()
        }
        return true
    }

    /** Must be called holding [captureLock]. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun createAudioRecord(): Boolean {
        releaseAudioRecord()
        val record = try {
            streamFactory.createAudioRecord(captureSettings.getSampleRate())
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Audio capture could not be created", e)
            return false
        }
        audioRecord = record
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "Audio capture could not be initialized")
            releaseAudioRecord()
            return false
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)
        }
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)
        }
        return true
    }

    /** Must be called holding [captureLock]. */
    private fun releaseAudioRecord() {
        echoCanceler?.release()
        echoCanceler = null
        noiseSuppressor?.release()
        noiseSuppressor = null
        audioRecord?.release()
        audioRecord = null
    }

    private fun captureLoop() {
        val lengthInBytes: Int = ((captureSamplingRate / 100) shl 1) * NUM_CHANNELS_CAPTURING
        while (!shutdownCaptureThread) {
            var samplesRead = NO_SAMPLES
            captureLock.withLock {
                val record = audioRecord
                if (!isCapturing || record == null) {
                    captureEvent.await()
                } else {
                    val readBytes = record.read(tempBufRec, 0, lengthInBytes)
                    if (readBytes >= 0) {
                        captureRecovery.reset()
                        recBuffer!!.rewind()
                        recBuffer!!.put(tempBufRec)
                        samplesRead = (readBytes shr 1) / NUM_CHANNELS_CAPTURING
                    } else if (!handleCaptureError(readBytes)) {
                        return
                    }
                }
            }
            if (samplesRead != NO_SAMPLES) {
                audioBus.writeCaptureData(recBuffer, samplesRead)
                estimatedCaptureDelay = samplesRead * 1000 / captureSamplingRate
            }
        }
    }

    /** Must be called holding [captureLock]. Returns false when capturing has to stop. */
    private fun handleCaptureError(errorCode: Int): Boolean {
        if (errorCode != AudioRecord.ERROR_DEAD_OBJECT) {
            Log.e(TAG, "AudioRecord.read() failed with error $errorCode, stopping capture")
            return false
        }
        return captureRecovery.recover(captureEvent, { shutdownCaptureThread }, ::recreateAudioRecord)
    }

    // Only reachable once initCapturer(), which requires the permission, has succeeded.
    @SuppressLint("MissingPermission")
    private fun recreateAudioRecord(): Boolean {
        if (!createAudioRecord()) {
            return false
        }
        if (!isCapturing) {
            return true
        }
        return try {
            audioRecord?.startRecording()
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Re-created AudioRecord could not start recording", e)
            false
        }
    }
    //endregion

    //region Renderer
    /**
     * Initializes the audio renderer (speaker).
     *
     * Creates AudioTrack instance and starts the render thread for audio playback.
     *
     * @return True if initialization succeeded, false if AudioTrack cannot be initialized
     */
    override fun initRenderer(): Boolean {
        Log.d(TAG, "Init Renderer")
        if (!rendererLock.withLock { createAudioTrack() }) {
            return false
        }
        shutdownRenderThread = false
        Thread(renderThread).start()
        return true
    }

    /**
     * Starts audio rendering to the speaker.
     *
     * @return True if rendering started successfully
     */
    override fun startRenderer(): Boolean {
        Log.d(TAG, "Start Renderer")
        rendererLock.withLock {
            val track = audioTrack
            if (track == null) {
                Log.e(TAG, "startRenderer(): AudioTrack is not initialized")
                return false
            }
            try {
                track.play()
            } catch (e: IllegalStateException) {
                Log.e(TAG, "startRenderer(): play() failed", e)
                return false
            }
            isRendering = true
            renderEvent.signal()
        }
        return true
    }

    /**
     * Stops audio rendering to the speaker.
     *
     * @return True if rendering stopped successfully
     */
    override fun stopRenderer(): Boolean {
        Log.d(TAG, "Stop Renderer")
        rendererLock.withLock {
            isRendering = false
            try {
                if (audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    audioTrack?.stop()
                }
                audioTrack?.flush()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "stopRenderer(): stop() failed", e)
            }
        }
        return true
    }

    /**
     * Destroys the audio renderer and releases all resources.
     *
     * @return True if destruction succeeded
     */
    override fun destroyRenderer(): Boolean {
        Log.d(TAG, "Destroy Renderer")
        destroyAudioTrack()
        return true
    }

    private fun renderLoop() {
        val samplesToPlay = samplesPerBuffer
        while (!shutdownRenderThread) {
            val canRender = rendererLock.withLock {
                val ready = isRendering && audioTrack != null
                if (!ready) {
                    renderEvent.await()
                }
                ready
            }
            if (!canRender) {
                continue
            }
            // Don't lock during audioBus calls
            playBuffer?.clear()
            val samplesRead = audioBus.readRenderData(playBuffer, samplesToPlay)
            rendererLock.withLock {
                // Check if still playing after reacquiring lock
                val track = audioTrack
                if (track != null && isRendering && !writeRenderData(track, samplesRead)) {
                    return
                }
            }
        }
    }

    /** Must be called holding [rendererLock]. Returns false when rendering has to stop. */
    private fun writeRenderData(track: AudioTrack, samplesRead: Int): Boolean {
        val bytesRead: Int = (samplesRead shl 1) * NUM_CHANNELS_RENDERING
        playBuffer?.get(tempBufPlay, 0, bytesRead)

        val bytesWritten = track.write(tempBufPlay, 0, bytesRead)
        if (bytesWritten < 0) {
            return handleRenderError(bytesWritten)
        }
        renderRecovery.reset()
        if (bytesWritten > 0) {
            // Increase by number of written samples
            bufferedPlaySamples += (bytesWritten shr 1) / NUM_CHANNELS_RENDERING

            // Decrease by number of played samples
            val pos = track.playbackHeadPosition

            if (pos < playPosition) {
                // Wrap or reset by driver
                playPosition = 0
            }

            bufferedPlaySamples -= (pos - playPosition)
            playPosition = pos

            // Calculate estimated delay based on buffered samples
            estimatedRenderDelay = bufferedPlaySamples * 1000 / outputSamplingRate
        }
        return true
    }

    /** Must be called holding [rendererLock]. Returns false when rendering has to stop. */
    private fun handleRenderError(errorCode: Int): Boolean {
        if (errorCode != AudioTrack.ERROR_DEAD_OBJECT) {
            Log.e(TAG, "AudioTrack.write() failed with error $errorCode, stopping rendering")
            return false
        }
        return renderRecovery.recover(renderEvent, { shutdownRenderThread }, ::recreateAudioTrack)
    }

    private fun recreateAudioTrack(): Boolean {
        if (!createAudioTrack()) {
            return false
        }
        if (!isRendering) {
            return true
        }
        return try {
            audioTrack?.play()
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Re-created AudioTrack could not start playing", e)
            false
        }
    }
    //endregion

    /**
     * Gets the estimated capture delay in milliseconds.
     *
     * @return Estimated delay for audio capture
     */
    override fun getEstimatedCaptureDelay(): Int = estimatedCaptureDelay

    /**
     * Gets the estimated render delay in milliseconds.
     *
     * @return Estimated delay for audio rendering
     */
    override fun getEstimatedRenderDelay(): Int = estimatedRenderDelay

    /**
     * Gets the audio settings for capture.
     *
     * @return AudioSettings containing sample rate and channel configuration
     */
    override fun getCaptureSettings(): AudioSettings = captureSettings

    /**
     * Gets the audio settings for rendering.
     *
     * @return AudioSettings containing sample rate and channel configuration
     */
    override fun getRenderSettings(): AudioSettings = rendererSettings

    /**
     * Called when the app is paused.
     */
    override fun onPause() {
        Log.d(TAG, "onPause() called")
        isPaused = true
    }

    /**
     * Called when the app is resumed.
     */
    override fun onResume() {
        Log.d(TAG, "onResume() called")
        if (!isPaused) {
            return
        }
        isPaused = false
    }

    /** Must be called holding [rendererLock]. */
    private fun createAudioTrack(): Boolean {
        audioTrack?.release()
        audioTrack = null

        val track = try {
            streamFactory.createAudioTrack(rendererSettings.getSampleRate())
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Audio renderer could not be created", e)
            return false
        }
        audioTrack = track
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "Audio renderer not initialized " + rendererSettings.getSampleRate())
            track.release()
            audioTrack = null
            return false
        }
        bufferedPlaySamples = 0
        playPosition = 0
        return true
    }

    private fun destroyAudioTrack() {
        rendererLock.withLock {
            audioTrack?.release()
            audioTrack = null
            shutdownRenderThread = true
            renderEvent.signal()
        }
    }

    /** Anything escaping an audio thread crashes the app, so failures end only that thread. */
    @Suppress("TooGenericExceptionCaught")
    private fun runAudioLoop(name: String, loop: () -> Unit) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (e: SecurityException) {
            Log.e(TAG, "Process.setThreadPriority(): " + e.message)
        }
        try {
            loop()
        } catch (e: InterruptedException) {
            Log.w(TAG, "$name thread interrupted", e)
        } catch (e: RuntimeException) {
            Log.e(TAG, "$name thread stopped after an unexpected error", e)
        }
    }

    private companion object {
        const val TAG = "VeraAudioDevice"

        const val NUM_CHANNELS_CAPTURING = 1
        const val NUM_CHANNELS_RENDERING = 1
        const val STEREO_CHANNELS = 2
        const val DEFAULT_SAMPLE_RATE = 44100
        const val SAMPLE_SIZE_IN_BYTES = 2
        const val DEFAULT_SAMPLES_PER_BUFFER: Int = (DEFAULT_SAMPLE_RATE / 1000) * 10 // 10ms
        const val DEFAULT_BUFFER_SIZE: Int = SAMPLE_SIZE_IN_BYTES * DEFAULT_SAMPLES_PER_BUFFER * STEREO_CHANNELS
    }
}