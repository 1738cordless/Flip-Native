package com.flipnative.app.engine

import java.nio.ByteBuffer

object FlipNativeBridge {
    init {
        System.loadLibrary("flipnative")
    }

    external fun nativeStartGame(
        romPath: String,
        savePath: String,
        dataDir: String,
        playerName: String,
        jitEnabled: Boolean,
        jitMaxBlockSize: Int,
        jitBranchOpt: Boolean,
        jitLiteralOpt: Boolean,
        jitFastMemory: Boolean,
        threaded3D: Boolean,
        audioInterp: Int,
        useDsiMode: Boolean,
        cheatsEnabled: Boolean,
        cheatText: String,
        micSource: Int
    ): Boolean

    external fun nativeStartGameFd(
        romFd: Int,
        romSize: Long,
        aotFd: Int,
        aotSize: Long,
        savePath: String,
        dataDir: String,
        playerName: String,
        jitEnabled: Boolean,
        jitMaxBlockSize: Int,
        jitBranchOpt: Boolean,
        jitLiteralOpt: Boolean,
        jitFastMemory: Boolean,
        threaded3D: Boolean,
        audioInterp: Int,
        useDsiMode: Boolean,
        cheatsEnabled: Boolean,
        cheatText: String,
        micSource: Int
    ): Boolean

    external fun nativeSetStaticAotEnabled(enabled: Boolean)
    external fun nativeIsStaticAotEnabled(): Boolean
    external fun nativeGetStaticAotStats(): LongArray?
    external fun nativeResetStaticAotStats()

    external fun nativeSetCheats(cheatText: String, enabled: Boolean)
    external fun nativeSetMicSource(mode: Int)
    external fun nativePushMicPcm(samples: ShortArray, count: Int)

    external fun nativeStopGame()

    external fun nativeRunFrameDirect(
        topDirectBuf: ByteBuffer,
        bottomDirectBuf: ByteBuffer,
        audioPcm: ShortArray,
        skipVideoCopy: Boolean
    ): Int

    external fun nativeSetKeyMask(mask: Int)
    external fun nativeTouchScreen(x: Int, y: Int)
    external fun nativeReleaseScreen()
    external fun nativeSetLidClosed(closed: Boolean)
    external fun nativeSetMicBlow(active: Boolean)

    external fun nativeSaveState(path: String): Boolean
    external fun nativeLoadState(path: String): Boolean
    external fun nativeGetLastFrameMs(): Double
    external fun nativeGetAotCoverage(): IntArray?

    external fun nativeExtractIcon(romPath: String): IntArray?

    external fun nativeCompileBuild(
        romPath: String,
        buildDir: String,
        cleanTitle: String,
        shaderProfile: String,
        safRomFd: Int,
        safAotFd: Int,
        safManifestFd: Int
    ): String

    external fun nativeDumpLogs(): String
    external fun nativeClearLogs()
}
