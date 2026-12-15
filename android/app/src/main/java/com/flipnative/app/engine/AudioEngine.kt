package com.flipnative.app.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

class AudioEngine {
    private var track: AudioTrack? = null

    fun start() {
        if (track != null) return
        val sampleRate = 48000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)

        track = builder.build().apply { play() }
    }

    fun writePcm(pcmStereo: ShortArray, frameCount: Int) {
        if (frameCount <= 0) return
        track?.write(pcmStereo, 0, frameCount * 2, AudioTrack.WRITE_NON_BLOCKING)
    }

    fun stop() {
        runCatching {
            track?.pause()
            track?.flush()
            track?.release()
        }
        track = null
    }
}
