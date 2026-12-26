package com.flipnative.app.engine

import android.graphics.Bitmap
import com.flipnative.app.data.LogManager
import com.flipnative.app.model.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

data class SessionTelemetry(
    val fps: Float = 0f,
    val frameMs: Double = 0.0,
    val fastForward: Boolean = false,
    val slowMotion: Boolean = false,
    val paused: Boolean = false,
    val rewindDepth: Int = 0
)

/**
 * Pure Nintendo DS / DSi Emulation Session Controller:
 * - Zero-copy Direct ByteBuffers (256x192 top + bottom)
 * - Exact DS 59.8261 Hz sub-millisecond pacing with Battery Smart / Balanced / Max Perf modes
 * - Frameskip (Off / Auto / Manual), Fast-Forward speed caps, Slow Motion (0.5x)
 * - Rolling in-memory Rewind buffer (snapshots every ~1.5s, up to 20 steps)
 * - Live audio volume, mute, interpolation, bit depth, and latency controls
 * - Slot-2 Rumble Pak pulse polling callback
 */
class FlipSessionController {
    companion object {
        private const val MAX_REWIND_SNAPSHOTS = 20
        private const val REWIND_CAPTURE_INTERVAL_MS = 1500L
    }

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val fastForward = AtomicBoolean(false)
    private val slowMotion = AtomicBoolean(false)
    private val hasFirstNonBlackFrame = AtomicBoolean(false)

    @Volatile private var ffSpeedCap = 3
    @Volatile private var frameskipMode = FrameskipMode.OFF
    @Volatile private var frameskipValue = 1
    @Volatile private var rewindEnabled = true
    @Volatile private var onRumblePulse: ((Int) -> Unit)? = null

    private val telemetryRef = AtomicReference(SessionTelemetry())

    private val frameLock = Any()
    private val frameBytes = 256 * 192 * 4
    private var topFront: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var botFront: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var topBack: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private var botBack: ByteBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.nativeOrder())
    private val audioPcm = ShortArray(4096 * 2)

    private val rewindLock = Any()
    private val rewindBuffer = ArrayDeque<ByteArray>(MAX_REWIND_SNAPSHOTS + 2)
    private val rewindPendingRequest = AtomicBoolean(false)

    private val frameListeners = CopyOnWriteArrayList<() -> Unit>()
    private val audioEngine = AudioEngine()
    @Volatile private var frameSequence: Long = 0L
    @Volatile private var sessionStartedAtMs: Long = 0L
    private var workerThread: Thread? = null

    fun setRumbleListener(listener: ((Int) -> Unit)?) {
        onRumblePulse = listener
    }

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
    fun isSlowMotion(): Boolean = slowMotion.get()
    fun hasReceivedVideoFrame(): Boolean = hasFirstNonBlackFrame.get()
    fun currentFrameSequence(): Long = frameSequence
    fun sessionElapsedSeconds(): Long =
        if (sessionStartedAtMs > 0L) ((System.currentTimeMillis() - sessionStartedAtMs) / 1000L).coerceAtLeast(0L) else 0L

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

    fun setFastForward(enabled: Boolean) {
        if (enabled) slowMotion.set(false)
        val prev = fastForward.getAndSet(enabled)
        if (enabled && !prev) audioEngine.clearBuffer()
        telemetryRef.set(telemetryRef.get().copy(fastForward = enabled, slowMotion = slowMotion.get()))
    }

    fun toggleSlowMotion(): Boolean {
        val next = !slowMotion.get()
        if (next) fastForward.set(false)
        slowMotion.set(next)
        telemetryRef.set(telemetryRef.get().copy(slowMotion = next, fastForward = fastForward.get()))
        return next
    }

    fun setFastForwardCap(cap: Int) {
        ffSpeedCap = cap.coerceAtLeast(0)
    }

    fun setFrameskip(mode: FrameskipMode, value: Int) {
        frameskipMode = mode
        frameskipValue = value.coerceIn(1, 9)
    }

    fun setRewindEnabled(enabled: Boolean) {
        rewindEnabled = enabled
        if (!enabled) {
            synchronized(rewindLock) { rewindBuffer.clear() }
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        audioEngine.setMuted(!enabled)
    }

    fun setVolume(volume: Float) {
        audioEngine.setVolume(volume)
    }

    fun setAudioCoreSettings(interpolation: Int, bitDepth: AudioBitDepthMode) {
        FlipNativeBridge.nativeSetAudioSettings(interpolation, bitDepth.id)
    }

    fun setThreaded3D(threaded: Boolean) {
        FlipNativeBridge.nativeSetThreaded3D(threaded)
    }

    fun setCheats(text: String, enabled: Boolean) {
        FlipNativeBridge.nativeSetCheats(text, enabled)
    }

    fun reset(): Boolean {
        val ok = FlipNativeBridge.nativeResetGame()
        if (ok) {
            audioEngine.clearBuffer()
            synchronized(rewindLock) { rewindBuffer.clear() }
        }
        return ok
    }

    /** Steps back ~1.5 seconds in gameplay using the rolling in-memory savestate ring buffer. */
    fun rewindStep(): Boolean {
        val snap = synchronized(rewindLock) {
            if (rewindBuffer.isEmpty()) null else rewindBuffer.removeLast()
        } ?: return false
        val ok = FlipNativeBridge.nativeLoadStateMemory(snap)
        if (ok) {
            audioEngine.clearBuffer()
            telemetryRef.set(telemetryRef.get().copy(rewindDepth = synchronized(rewindLock) { rewindBuffer.size }))
        }
        return ok
    }

    fun rewindAvailableSteps(): Int = synchronized(rewindLock) { rewindBuffer.size }

    fun start(
        entry: GameEntry,
        settings: AppSettings,
        romPath: String? = null,
        romFd: Int = -1,
        romSize: Long = 0L,
        savePath: String,
        dataDir: String
    ): Boolean {
        stop()
        val p = entry.profile
        val effectiveCheatsEnabled = settings.cheatsEnabledGlobally && p.cheatsEnabled
        val activeCheatCode = p.activeCheatText()

        val ok = FlipNativeBridge.nativeStartGame(
            romPath = romPath ?: "",
            romFd = romFd,
            romSize = romSize,
            savePath = savePath,
            dataDir = dataDir,
            playerName = settings.playerName.ifBlank { "Player" },
            firmwareLanguage = settings.firmwareLanguage,
            firmwareColor = settings.firmwareColor,
            birthdayMonth = settings.birthdayMonth,
            birthdayDay = settings.birthdayDay,
            firmwareMessage = settings.firmwareMessage,
            jitEnabled = p.jitEnabled,
            jitMaxBlockSize = p.jitMaxBlockSize,
            jitBranchOpt = p.jitBranchOpt,
            jitLiteralOpt = p.jitLiteralOpt,
            jitFastMemory = p.jitFastMemory,
            threaded3D = p.threaded3D,
            audioInterp = p.audioInterpolation,
            audioBitDepth = p.audioBitDepth.id,
            useDsiMode = p.preferDsiMode,
            useUserBios = settings.useUserBiosFirmware,
            bootViaFirmware = settings.bootViaFirmware,
            bios9Path = settings.dsBios9Path.orEmpty(),
            bios7Path = settings.dsBios7Path.orEmpty(),
            firmwarePath = settings.dsFirmwarePath.orEmpty(),
            dsiBios9Path = settings.dsiBios9Path.orEmpty(),
            dsiBios7Path = settings.dsiBios7Path.orEmpty(),
            dsiFirmwarePath = settings.dsiFirmwarePath.orEmpty(),
            dsiNandPath = settings.dsiNandPath.orEmpty(),
            slot2Addon = p.slot2Addon.id,
            rtcOffsetSeconds = if (settings.useSystemRtc) 0L else settings.customRtcOffsetSeconds,
            cheatsEnabled = effectiveCheatsEnabled,
            cheatText = activeCheatCode,
            micSource = when (p.micSource) { "off" -> 0; "device" -> 2; else -> 1 },
            micGain = p.micGain
        )
        if (!ok) {
            LogManager.e("Session", "Failed starting DS core for ${entry.cleanTitle}")
            return false
        }

        audioEngine.setMuted(!p.soundEnabled)
        audioEngine.setVolume(p.volume)
        audioEngine.start(settings.audioLatency)

        frameSequence = 0L
        hasFirstNonBlackFrame.set(false)
        sessionStartedAtMs = System.currentTimeMillis()
        running.set(true)
        paused.set(false)
        fastForward.set(false)
        slowMotion.set(false)
        ffSpeedCap = p.fastForwardSpeedCap.coerceAtLeast(0)
        frameskipMode = p.frameskipMode
        frameskipValue = p.frameskipValue.coerceIn(1, 9)
        rewindEnabled = settings.rewindEnabled
        synchronized(rewindLock) { rewindBuffer.clear() }

        FlipNativeBridge.nativeSetMicSource(when (p.micSource) { "off" -> 0; "device" -> 2; else -> 1 })
        FlipNativeBridge.nativeSetMicGain(p.micGain)

        val baseFrameNs = 16_715_112L // Exact DS 59.8261 Hz
        val batteryMode = p.batteryMode

        workerThread = Thread({
            var frameCount = 0
            var ffSkipCounter = 0
            var manualSkipCounter = 0
            var autoSkipDebt = 0
            var fpsWindowStart = System.nanoTime()
            var nextDeadline = System.nanoTime()
            var lastRewindCaptureMs = System.currentTimeMillis()

            while (running.get()) {
                if (paused.get()) {
                    LockSupport.parkNanos(16_000_000L)
                    nextDeadline = System.nanoTime()
                    fpsWindowStart = System.nanoTime()
                    frameCount = 0
                    continue
                }

                val isFf = fastForward.get()
                val isSlow = slowMotion.get()

                val skipVideo = when {
                    isFf -> (ffSkipCounter++ % 3 != 0)
                    frameskipMode == FrameskipMode.MANUAL -> {
                        val step = frameskipValue + 1
                        (manualSkipCounter++ % step != 0)
                    }
                    frameskipMode == FrameskipMode.AUTO -> {
                        if (autoSkipDebt > 0) {
                            autoSkipDebt--
                            true
                        } else false
                    }
                    else -> false
                }

                val samples = FlipNativeBridge.nativeRunFrameDirect(topBack, botBack, audioPcm, skipVideo)
                if (samples < 0) {
                    LogManager.w("Session", "Core stopped running")
                    running.set(false)
                    break
                }

                // Poll Slot-2 Rumble Pak pulse
                val rumbleMs = FlipNativeBridge.nativePollRumbleMs()
                if (rumbleMs > 0) {
                    runCatching { onRumblePulse?.invoke(rumbleMs) }
                }

                if (!skipVideo) {
                    if (!hasFirstNonBlackFrame.get()) {
                        for (i in 0 until 256 * 192 step 127) {
                            if ((topBack.getInt(i * 4) and 0x00FFFFFF) != 0 ||
                                (botBack.getInt(i * 4) and 0x00FFFFFF) != 0
                            ) {
                                hasFirstNonBlackFrame.set(true)
                                break
                            }
                        }
                    }
                    synchronized(frameLock) {
                        val tmpTop = topFront; topFront = topBack; topBack = tmpTop
                        val tmpBot = botFront; botFront = botBack; botBack = tmpBot
                    }
                    frameSequence++
                    for (listener in frameListeners) {
                        listener()
                    }
                }

                if (samples > 0 && !isFf) {
                    audioEngine.writePcm(audioPcm, samples)
                }

                // Periodic in-memory Rewind snapshot capture
                if (rewindEnabled && !isFf && hasFirstNonBlackFrame.get()) {
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastRewindCaptureMs >= REWIND_CAPTURE_INTERVAL_MS) {
                        lastRewindCaptureMs = nowMs
                        val snap = FlipNativeBridge.nativeSaveStateMemory()
                        if (snap != null && snap.isNotEmpty()) {
                            synchronized(rewindLock) {
                                if (rewindBuffer.size >= MAX_REWIND_SNAPSHOTS) rewindBuffer.removeFirst()
                                rewindBuffer.addLast(snap)
                            }
                        }
                    }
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
                            slowMotion = isSlow,
                            paused = paused.get(),
                            rewindDepth = synchronized(rewindLock) { rewindBuffer.size }
                        )
                    )
                    frameCount = 0
                    fpsWindowStart = now
                }

                // Frame pacing
                val targetFrameNs = if (isSlow) baseFrameNs * 2L else baseFrameNs
                if (!isFf) {
                    nextDeadline += targetFrameNs
                    val remainingNs = nextDeadline - System.nanoTime()
                    if (remainingNs > 500_000L) {
                        val parkNs = if (batteryMode == BatteryPerfMode.BATTERY_SMART) remainingNs
                        else remainingNs - 300_000L
                        if (parkNs > 0L) LockSupport.parkNanos(parkNs)
                    } else if (remainingNs < -targetFrameNs) {
                        if (frameskipMode == FrameskipMode.AUTO && autoSkipDebt == 0) {
                            autoSkipDebt = 1
                        }
                        if (remainingNs < -targetFrameNs * 3) {
                            nextDeadline = System.nanoTime()
                        }
                    }
                } else {
                    val cap = ffSpeedCap
                    if (cap > 1) {
                        nextDeadline += (baseFrameNs / cap).coerceAtLeast(2_000_000L)
                        val remainingNs = nextDeadline - System.nanoTime()
                        if (remainingNs > 500_000L) LockSupport.parkNanos(remainingNs)
                        else if (remainingNs < -baseFrameNs * 3) nextDeadline = System.nanoTime()
                    } else {
                        nextDeadline = System.nanoTime()
                    }
                }
            }
        }, "FlipNativeCoreThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }

        LogManager.i("Session", "Started DS session for ${entry.cleanTitle} (player=${settings.playerName})")
        return true
    }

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
        return Bitmap.createScaledBitmap(bmp, 160, 120, true)
    }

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
        synchronized(rewindLock) { rewindBuffer.clear() }
        FlipNativeBridge.nativeStopGame()
    }
}
