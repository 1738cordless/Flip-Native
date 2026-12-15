package com.flipnative.app.engine

import com.flipnative.app.data.LogManager
import com.flipnative.app.model.BatteryPerfMode
import com.flipnative.app.model.GameEntry
import java.nio.IntBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class SessionTelemetry(
    val fps: Float = 0f,
    val frameMs: Double = 0.0,
    val fastForward: Boolean = false,
    val paused: Boolean = false
)

/**
 * Manages the active Nintendo DS / DSi gameplay loop on a high-priority thread,
 * handling smart battery frame pacing, fast-forward, audio output, and double-buffered frames.
 */
class FlipSessionController {
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val fastForward = AtomicBoolean(false)
    private val telemetryRef = AtomicReference(SessionTelemetry())

    private val frameLock = Any()
    private val topPixelsFront = IntArray(256 * 192)
    private val botPixelsFront = IntArray(256 * 192)
    private val topPixelsBack = IntArray(256 * 192)
    private val botPixelsBack = IntArray(256 * 192)
    private val audioPcm = ShortArray(4096 * 2)

    private val audioEngine = AudioEngine()
    private var workerThread: Thread? = null

    fun getTelemetry(): SessionTelemetry = telemetryRef.get()
    fun isPaused(): Boolean = paused.get()
    fun isFastForward(): Boolean = fastForward.get()

    fun setPaused(p: Boolean) {
        paused.set(p)
        telemetryRef.set(telemetryRef.get().copy(paused = p))
    }

    fun toggleFastForward(): Boolean {
        val next = !fastForward.get()
        fastForward.set(next)
        telemetryRef.set(telemetryRef.get().copy(fastForward = next))
        return next
    }

    fun setFastForward(enabled: Boolean) {
        fastForward.set(enabled)
        telemetryRef.set(telemetryRef.get().copy(fastForward = enabled))
    }

    fun start(
        entry: GameEntry,
        romPath: String,
        savePath: String,
        dataDir: String
    ): Boolean {
        stop()
        val p = entry.profile
        val ok = FlipNativeBridge.nativeStartGame(
            romPath = romPath,
            savePath = savePath,
            dataDir = dataDir,
            jitEnabled = p.jitEnabled,
            jitMaxBlockSize = p.jitMaxBlockSize,
            jitBranchOpt = p.jitBranchOpt,
            jitLiteralOpt = p.jitLiteralOpt,
            jitFastMemory = p.jitFastMemory,
            threaded3D = p.threaded3D,
            audioInterp = p.audioInterpolation,
            useDsiMode = p.preferDsiMode
        )
        if (!ok) {
            LogManager.e("Session", "Failed starting native core for ${entry.cleanTitle}")
            return false
        }

        audioEngine.start()
        running.set(true)
        paused.set(false)
        fastForward.set(false)

        val targetFrameNs = (1_000_000_000L / p.frameLimitFps.coerceIn(30, 120))
        val batteryMode = p.batteryMode

        workerThread = Thread({
            var frameCount = 0
            var fpsWindowStart = System.nanoTime()
            var nextDeadline = System.nanoTime()

            while (running.get()) {
                if (paused.get()) {
                    Thread.sleep(16)
                    nextDeadline = System.nanoTime()
                    continue
                }

                val samples = FlipNativeBridge.nativeRunFrame(topPixelsBack, botPixelsBack, audioPcm)
                if (samples < 0) {
                    LogManager.w("Session", "Core stopped running")
                    running.set(false)
                    break
                }

                // Convert XRGB8888 (BGRA byte order on little-endian) -> ABGR8888 (GL_RGBA)
                synchronized(frameLock) {
                    for (i in topPixelsBack.indices) {
                        val c = topPixelsBack[i]
                        topPixelsFront[i] = (c and 0xFF00FF00.toInt()) or
                            ((c and 0x00FF0000) ushr 16) or
                            ((c and 0x000000FF) shl 16)
                    }
                    for (i in botPixelsBack.indices) {
                        val c = botPixelsBack[i]
                        botPixelsFront[i] = (c and 0xFF00FF00.toInt()) or
                            ((c and 0x00FF0000) ushr 16) or
                            ((c and 0x000000FF) shl 16)
                    }
                }

                if (samples > 0 && !fastForward.get()) {
                    audioEngine.writePcm(audioPcm, samples)
                }

                frameCount++
                val now = System.nanoTime()
                val elapsed = now - fpsWindowStart
                if (elapsed >= 500_000_000L) {
                    val fps = frameCount * 1_000_000_000f / elapsed
                    val frameMs = FlipNativeBridge.nativeGetLastFrameMs()
                    telemetryRef.set(
                        SessionTelemetry(
                            fps = fps,
                            frameMs = frameMs,
                            fastForward = fastForward.get(),
                            paused = paused.get()
                        )
                    )
                    frameCount = 0
                    fpsWindowStart = now
                }

                // Battery-smart frame pacing
                if (!fastForward.get()) {
                    nextDeadline += targetFrameNs
                    val remainingNs = nextDeadline - System.nanoTime()
                    if (remainingNs > 1_000_000L) {
                        val sleepMs = remainingNs / 1_000_000L
                        if (batteryMode == BatteryPerfMode.BATTERY_SMART) {
                            Thread.sleep(sleepMs)
                        } else if (sleepMs > 1) {
                            Thread.sleep(sleepMs - 1)
                        }
                    } else if (remainingNs < -targetFrameNs * 3) {
                        nextDeadline = System.nanoTime()
                    }
                } else {
                    nextDeadline = System.nanoTime()
                }
            }
        }, "FlipNativeCoreThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }

        LogManager.i("Session", "Started gameplay session for ${entry.cleanTitle} (${p.batteryMode.label})")
        return true
    }

    fun copyLatestFrames(dstTop: IntBuffer, dstBot: IntBuffer) {
        synchronized(frameLock) {
            dstTop.position(0)
            dstTop.put(topPixelsFront)
            dstTop.position(0)

            dstBot.position(0)
            dstBot.put(botPixelsFront)
            dstBot.position(0)
        }
    }

    fun stop() {
        running.set(false)
        workerThread?.join(500)
        workerThread = null
        audioEngine.stop()
        FlipNativeBridge.nativeStopGame()
    }
}
