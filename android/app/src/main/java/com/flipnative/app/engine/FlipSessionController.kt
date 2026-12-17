package com.flipnative.app.engine

import android.graphics.Bitmap
import com.flipnative.app.data.LogManager
import com.flipnative.app.data.StaticCoreDiagnostics
import com.flipnative.app.data.StaticCoreStats
import com.flipnative.app.model.BatteryPerfMode
import com.flipnative.app.model.GameEntry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

data class SessionTelemetry(
    val fps: Float = 0f,
    val frameMs: Double = 0.0,
    val fastForward: Boolean = false,
    val paused: Boolean = false
)

/**
 * High-efficiency Flip Native execution loop:
 * - Zero-copy Direct ByteBuffers (eliminates ~24 MB/s JNI array copies & CPU swizzle loops)
 * - Exact DS 59.8261 Hz sub-millisecond LockSupport.parkNanos pacing (zero busy-spin battery drain)
 * - On-demand frame-ready notifications driving GLSurfaceView RENDERMODE_WHEN_DIRTY (50%+ GPU savings on 120Hz OLEDs)
 * - Smart Fast-Forward frame skipping (3x-4x speed without saturating GPU)
 */
class FlipSessionController {
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val fastForward = AtomicBoolean(false)
    @Volatile private var ffSpeedCap = 0
    private val telemetryRef = AtomicReference(SessionTelemetry())

    private val frameLock = Any()
    private val frameBytes = 256 * 192 * 4
    private var topFront: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var botFront: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var topBack: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var botBack: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private val audioPcm = ShortArray(4096 * 2)

    private val frameListeners = CopyOnWriteArrayList<() -> Unit>()
    private val audioEngine = AudioEngine()
    @Volatile private var frameSequence: Long = 0L
    private var workerThread: Thread? = null

    fun addFrameListener(listener: () -> Unit) {
        frameListeners.addIfAbsent(listener)
    }

    fun removeFrameListener(listener: () -> Unit) {
        frameListeners.remove(listener)
    }

    fun getTelemetry(): SessionTelemetry = telemetryRef.get()
    fun isRunning(): Boolean = running.get()
    fun isPaused(): Boolean = paused.get()
    fun isFastForward(): Boolean = fastForward.get()
    fun currentFrameSequence(): Long = frameSequence
    fun aotCoverage(): IntArray = runCatching { FlipNativeBridge.nativeGetAotCoverage() }.getOrNull() ?: intArrayOf(0, 0, 0)

    /** Experimental static core diagnostics snapshot (never throws). */
    fun staticCoreStats(): StaticCoreStats = StaticCoreDiagnostics.read()
    /** Null when the packaged native library does not expose static-core stats. */
    fun staticCoreStatsOrNull(): StaticCoreStats? = StaticCoreDiagnostics.readOrNull()
    fun resetStaticCoreStats() = StaticCoreDiagnostics.reset()

    fun setPaused(p: Boolean) {
        paused.set(p)
        audioEngine.setPaused(p)
        telemetryRef.set(telemetryRef.get().copy(paused = p))
    }

    fun toggleFastForward(): Boolean {
        val next = !fastForward.get()
        setFastForward(next)
        return next
    }

    fun setFastForwardCap(cap: Int) {
        ffSpeedCap = cap.coerceAtLeast(0)
    }

    fun setCheats(text: String, enabled: Boolean) {
        FlipNativeBridge.nativeSetCheats(text, enabled)
    }

    fun setFastForward(enabled: Boolean) {
        val prev = fastForward.getAndSet(enabled)
        if (enabled && !prev) audioEngine.clearBuffer()
        telemetryRef.set(telemetryRef.get().copy(fastForward = enabled))
    }

    fun start(
        entry: GameEntry,
        romPath: String? = null,
        romFd: Int = -1,
        romSize: Long = 0L,
        aotFd: Int = -1,
        aotSize: Long = 0L,
        savePath: String,
        dataDir: String,
        playerName: String
    ): Boolean {
        stop()
        val p = entry.profile
        val ok = if (romFd >= 0) {
            FlipNativeBridge.nativeStartGameFd(
                romFd = romFd,
                romSize = romSize,
                aotFd = aotFd,
                aotSize = aotSize,
                savePath = savePath,
                dataDir = dataDir,
                playerName = playerName.ifBlank { "Player" },
                jitEnabled = p.jitEnabled,
                jitMaxBlockSize = p.jitMaxBlockSize,
                jitBranchOpt = p.jitBranchOpt,
                jitLiteralOpt = p.jitLiteralOpt,
                jitFastMemory = p.jitFastMemory,
                threaded3D = p.threaded3D,
                audioInterp = p.audioInterpolation,
                useDsiMode = p.preferDsiMode,
                cheatsEnabled = p.cheatsEnabled,
                cheatText = p.cheatText,
                micSource = when (p.micSource) { "off" -> 0; "device" -> 2; else -> 1 }
            )
        } else {
            FlipNativeBridge.nativeStartGame(
                romPath = romPath ?: "",
                savePath = savePath,
                dataDir = dataDir,
                playerName = playerName.ifBlank { "Player" },
                jitEnabled = p.jitEnabled,
                jitMaxBlockSize = p.jitMaxBlockSize,
                jitBranchOpt = p.jitBranchOpt,
                jitLiteralOpt = p.jitLiteralOpt,
                jitFastMemory = p.jitFastMemory,
                threaded3D = p.threaded3D,
                audioInterp = p.audioInterpolation,
                useDsiMode = p.preferDsiMode,
                cheatsEnabled = p.cheatsEnabled,
                cheatText = p.cheatText,
                micSource = when (p.micSource) { "off" -> 0; "device" -> 2; else -> 1 }
            )
        }
        if (!ok) {
            LogManager.e("Session", "Failed starting native core for ${entry.cleanTitle}")
            return false
        }

        audioEngine.start()
        frameSequence = 0L
        running.set(true)
        paused.set(false)
        fastForward.set(false)
        ffSpeedCap = p.fastForwardSpeedCap.coerceAtLeast(0)
        FlipNativeBridge.nativeSetMicSource(when (p.micSource) { "off" -> 0; "device" -> 2; else -> 1 })

        // Exact Nintendo DS native refresh period (59.8261 Hz = 16,715,112 ns)
        val targetFrameNs = if (p.frameLimitFps == 60) 16_715_112L else (1_000_000_000L / p.frameLimitFps.coerceIn(30, 120))
        val batteryMode = p.batteryMode

        workerThread = Thread({
            var frameCount = 0
            var ffSkipCounter = 0
            var fpsWindowStart = System.nanoTime()
            var nextDeadline = System.nanoTime()

            while (running.get()) {
                if (paused.get()) {
                    LockSupport.parkNanos(16_000_000L)
                    nextDeadline = System.nanoTime()
                    // Keep the telemetry window fresh across pause gaps so the first frame
                    // after resume never reports a near-zero FPS sample.
                    fpsWindowStart = System.nanoTime()
                    frameCount = 0
                    continue
                }

                val isFf = fastForward.get()
                val skipVideo = isFf && (ffSkipCounter++ % 3 != 0)

                val samples = FlipNativeBridge.nativeRunFrameDirect(topBack, botBack, audioPcm, skipVideo)
                if (samples < 0) {
                    LogManager.w("Session", "Core stopped running")
                    running.set(false)
                    break
                }

                if (!skipVideo) {
                    // O(1) pointer swap — zero buffer copies!
                    synchronized(frameLock) {
                        val tmpTop = topFront
                        topFront = topBack
                        topBack = tmpTop

                        val tmpBot = botFront
                        botFront = botBack
                        botBack = tmpBot
                    }
                    frameSequence++
                    // Wake the TextureView GL host only when a genuinely new frame exists
                    for (listener in frameListeners) {
                        listener()
                    }
                }

                if (samples > 0 && !isFf) {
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
                            fastForward = isFf,
                            paused = paused.get()
                        )
                    )
                    frameCount = 0
                    fpsWindowStart = now
                }

                // Precision low-power frame pacing (LockSupport.parkNanos lets ARM cores sleep cleanly)
                if (!isFf) {
                    nextDeadline += targetFrameNs
                    val remainingNs = nextDeadline - System.nanoTime()
                    if (remainingNs > 500_000L) {
                        val parkNs = if (batteryMode == BatteryPerfMode.BATTERY_SMART) {
                            remainingNs
                        } else {
                            remainingNs - 300_000L
                        }
                        if (parkNs > 0L) LockSupport.parkNanos(parkNs)
                    } else if (remainingNs < -targetFrameNs * 3) {
                        nextDeadline = System.nanoTime()
                    }
                } else {
                    val cap = ffSpeedCap
                    if (cap > 1) {
                        nextDeadline += (targetFrameNs / cap).coerceAtLeast(2_000_000L)
                        val remainingNs = nextDeadline - System.nanoTime()
                        if (remainingNs > 0) {
                            if (remainingNs > 500_000L) LockSupport.parkNanos(remainingNs)
                        } else if (remainingNs < -targetFrameNs * 3) {
                            nextDeadline = System.nanoTime()
                        }
                    } else {
                        nextDeadline = System.nanoTime()
                    }
                }
            }
        }, "FlipNativeCoreThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }

        LogManager.i("Session", "Started native session for ${entry.cleanTitle} (player=$playerName, mode=${p.batteryMode.label})")
        return true
    }

    /** Snapshot of both screens stacked vertically (256x384) for screenshots. */
    fun captureScreenshotBitmap(scale: Int = 2): Bitmap? {
        val top = IntArray(256 * 192)
        val bottom = IntArray(256 * 192)
        synchronized(frameLock) {
            topFront.position(0)
            botFront.position(0)
            for (i in top.indices) top[i] = topFront.getInt(i * 4)
            for (i in bottom.indices) bottom[i] = botFront.getInt(i * 4)
        }
        val combined = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
        combined.setPixels(top, 0, 256, 0, 0, 256, 192)
        combined.setPixels(bottom, 0, 256, 0, 192, 256, 192)
        val s = scale.coerceIn(1, 4)
        return if (s == 1) combined else Bitmap.createScaledBitmap(combined, 256 * s, 384 * s, false)
    }

    /** Compact 4:3 thumbnail used in the save-slot grid. Picks whichever screen has content. */
    fun captureSaveThumbnailBitmap(): Bitmap? {
        val top = IntArray(256 * 192)
        val bottom = IntArray(256 * 192)
        synchronized(frameLock) {
            topFront.position(0)
            botFront.position(0)
            for (i in top.indices) top[i] = topFront.getInt(i * 4)
            for (i in bottom.indices) bottom[i] = botFront.getInt(i * 4)
        }
        val useTop = top.any { (it and 0x00FFFFFF) != 0 }
        val pixels = if (useTop) top else bottom
        val bmp = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, 256, 0, 0, 256, 192)
        return Bitmap.createScaledBitmap(bmp, 128, 96, true)
    }

    /**
     * Provides direct zero-copy read access to the latest top & bottom ByteBuffers inside the frame lock.
     */
    fun withLatestFrameBuffers(block: (top: ByteBuffer, bottom: ByteBuffer) -> Unit) {
        synchronized(frameLock) {
            topFront.position(0)
            botFront.position(0)
            block(topFront, botFront)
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
