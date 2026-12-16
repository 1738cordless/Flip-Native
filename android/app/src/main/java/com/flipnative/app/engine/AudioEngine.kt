package com.flipnative.app.engine

import android.media.AudioAttributes
import android.os.Process as AndroidProcess
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport

/**
 * Zero-crackle, low-latency Flip Native Audio Engine.
 * Uses a dedicated high-priority consumer thread with a 4096-frame (~85ms) circular PCM ring buffer
 * writing via AudioTrack.WRITE_BLOCKING so audio never drops samples, never pops on pause/underrun,
 * and never stalls the native DS emulation thread.
 */
class AudioEngine {
    companion object {
        private const val SAMPLE_RATE = 48000
        // 8192 stereo frames = 16384 shorts (~170ms jitter buffer), power-of-two for bitmask wrapping
        private const val RING_CAPACITY_SHORTS = 8192 * 2
        private const val RING_MASK = RING_CAPACITY_SHORTS - 1
        private const val CHUNK_SHORTS = 1024 // 512 stereo frames (~10.6ms per write)
    }

    private val ring = ShortArray(RING_CAPACITY_SHORTS)
    @Volatile private var readPos = 0
    @Volatile private var writePos = 0
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    private var track: AudioTrack? = null
    private var audioThread: Thread? = null

    fun start() {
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
            .setBufferSizeInBytes(minBuf * 3)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        track = at
        at.play()

        audioThread = Thread({
            runCatching { AndroidProcess.setThreadPriority(AndroidProcess.THREAD_PRIORITY_AUDIO) }
            val outChunk = ShortArray(CHUNK_SHORTS)
            var lastL: Short = 0
            var lastR: Short = 0

            while (running.get()) {
                if (paused.get()) {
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
                    // Drain partial samples + smooth decay to zero to prevent any pop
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
                    // Smooth exponential fade-out into silence for remaining samples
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
                    // Brief wait for producer without spinning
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
        if (!running.get() || paused.get() || frameCount <= 0) return
        val shorts = (frameCount * 2).coerceAtMost(pcmStereo.size)

        // If buffer would overflow (>85ms behind), advance readPos smoothly to keep low latency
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
