package com.flipnative.app.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process as AndroidProcess
import com.flipnative.app.model.AudioLatencyLevel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * Low-latency Flip Native Audio Engine with live volume, mute, and configurable latency.
 */
class AudioEngine {
    companion object {
        private const val SAMPLE_RATE = 48000
        private const val RING_CAPACITY_SHORTS = 16384 * 2 // 16384 stereo frames (~340ms max)
        private const val RING_MASK = RING_CAPACITY_SHORTS - 1
        private const val CHUNK_SHORTS = 1024
    }

    private val ring = ShortArray(RING_CAPACITY_SHORTS)
    @Volatile private var readPos = 0
    @Volatile private var writePos = 0
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    @Volatile private var muted = false
    @Volatile private var masterVolume = 1.0f

    private var track: AudioTrack? = null
    private var audioThread: Thread? = null

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
        if (isMuted) clearBuffer()
        applyTrackGain()
    }

    fun setVolume(vol: Float) {
        masterVolume = vol.coerceIn(0f, 1f)
        applyTrackGain()
    }

    private fun applyTrackGain() {
        val gain = if (muted) 0f else masterVolume
        runCatching { track?.setVolume(gain) }
    }

    fun start(latency: AudioLatencyLevel = AudioLatencyLevel.MEDIUM) {
        if (running.getAndSet(true)) return
        readPos = 0
        writePos = 0
        paused.set(false)

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val at = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * latency.bufferMultiplier.coerceIn(2, 6))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(
                if (latency == AudioLatencyLevel.LOW) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                else AudioTrack.PERFORMANCE_MODE_NONE
            )
            .build()

        track = at
        applyTrackGain()
        at.play()

        audioThread = Thread({
            runCatching { AndroidProcess.setThreadPriority(AndroidProcess.THREAD_PRIORITY_AUDIO) }
            val outChunk = ShortArray(CHUNK_SHORTS)
            var lastL: Short = 0
            var lastR: Short = 0

            while (running.get()) {
                if (paused.get() || muted) {
                    LockSupport.parkNanos(8_000_000L)
                    continue
                }

                val avail = availableShorts()
                if (avail >= CHUNK_SHORTS) {
                    var r = readPos
                    for (i in 0 until CHUNK_SHORTS) {
                        outChunk[i] = ring[r]
                        r = (r + 1) and RING_MASK
                    }
                    readPos = r
                    lastL = outChunk[CHUNK_SHORTS - 2]
                    lastR = outChunk[CHUNK_SHORTS - 1]
                    at.write(outChunk, 0, CHUNK_SHORTS, AudioTrack.WRITE_BLOCKING)
                } else if (avail >= 2) {
                    val toRead = (avail and 1.inv()).coerceAtMost(CHUNK_SHORTS)
                    var r = readPos
                    for (i in 0 until toRead) {
                        outChunk[i] = ring[r]
                        r = (r + 1) and RING_MASK
                    }
                    readPos = r
                    if (toRead >= 2) {
                        lastL = outChunk[toRead - 2]
                        lastR = outChunk[toRead - 1]
                    }
                    var curL = lastL.toInt()
                    var curR = lastR.toInt()
                    for (i in toRead until CHUNK_SHORTS step 2) {
                        curL = (curL * 7) / 8
                        curR = (curR * 7) / 8
                        outChunk[i] = curL.toShort()
                        outChunk[i + 1] = curR.toShort()
                    }
                    lastL = curL.toShort()
                    lastR = curR.toShort()
                    at.write(outChunk, 0, CHUNK_SHORTS, AudioTrack.WRITE_BLOCKING)
                } else {
                    LockSupport.parkNanos(2_000_000L)
                }
            }
        }, "FlipNativeAudioThread").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun setPaused(isPaused: Boolean) {
        paused.set(isPaused)
        if (isPaused) {
            clearBuffer()
            runCatching { track?.pause() }
        } else {
            runCatching { track?.play() }
        }
    }

    fun clearBuffer() {
        readPos = writePos
    }

    fun writePcm(pcmStereo: ShortArray, frameCount: Int) {
        if (!running.get() || paused.get() || muted || frameCount <= 0) return
        val shorts = (frameCount * 2).coerceAtMost(pcmStereo.size)

        val free = (RING_CAPACITY_SHORTS - 2) - availableShorts()
        if (shorts > free) {
            val drop = ((shorts - free) + 1) and 1.inv()
            readPos = (readPos + drop) and RING_MASK
        }

        var w = writePos
        for (i in 0 until shorts) {
            ring[w] = pcmStereo[i]
            w = (w + 1) and RING_MASK
        }
        writePos = w
    }

    private fun availableShorts(): Int {
        val w = writePos
        val r = readPos
        return if (w >= r) w - r else (RING_CAPACITY_SHORTS - r + w)
    }

    fun stop() {
        running.set(false)
        audioThread?.join(300)
        audioThread = null
        runCatching {
            track?.pause()
            track?.flush()
            track?.release()
        }
        track = null
    }
}
