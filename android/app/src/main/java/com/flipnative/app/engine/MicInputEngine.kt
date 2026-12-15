package com.flipnative.app.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * Captures the handheld/phone microphone and pushes 16 kHz mono PCM into the DS mic ring buffer.
 * Only runs while a game selects the "Device Microphone" mic source and permission is granted.
 */
class MicInputEngine {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (running.getAndSet(true)) return
        thread = Thread({
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull()
            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                running.set(false)
                return@Thread
            }
            val buf = ShortArray(1600) // 100 ms at 16 kHz
            runCatching { recorder.startRecording() }
            while (running.get()) {
                val n = runCatching { recorder.read(buf, 0, buf.size) }.getOrDefault(0)
                if (n > 0) {
                    runCatching { FlipNativeBridge.nativePushMicPcm(buf, n) }
                } else {
                    LockSupport.parkNanos(20_000_000L)
                }
            }
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }, "FlipNativeMic").apply {
            priority = Thread.NORM_PRIORITY + 1
            start()
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { thread?.join(400) }
        thread = null
    }
}
