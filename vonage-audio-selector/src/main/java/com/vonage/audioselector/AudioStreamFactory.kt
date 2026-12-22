package com.vonage.audioselector

import android.Manifest
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission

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
        // Voice-communication speech is what STREAM_VOICE_CALL maps to.
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(if (minBufferSize >= 6000) minBufferSize else minBufferSize * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }
}
