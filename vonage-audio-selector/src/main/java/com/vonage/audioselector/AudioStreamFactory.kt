package com.vonage.audioselector

import android.Manifest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission

/**
 * Creates the platform audio streams used by [VeraAudioDevice].
 *
 * Exists so tests can replace the streams and simulate failures such as a dead audio server.
 */
internal interface AudioStreamFactory {

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun createAudioRecord(sampleRate: Int): AudioRecord

    fun createAudioTrack(sampleRate: Int): AudioTrack
}

internal object PlatformAudioStreamFactory : AudioStreamFactory {

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun createAudioRecord(sampleRate: Int): AudioRecord {
        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            // Double size for safety margin
            minBufferSize * 2
        )
    }

    @Suppress("MagicNumber")
    override fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBufferSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioTrack(
            AudioManager.STREAM_VOICE_CALL,
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            if (minBufferSize >= 6000) minBufferSize else minBufferSize * 2,
            AudioTrack.MODE_STREAM
        )
    }
}
