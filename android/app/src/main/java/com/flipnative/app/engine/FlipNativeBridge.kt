package com.flipnative.app.engine

object FlipNativeBridge {
    init {
        System.loadLibrary("flipnative")
    }

    external fun nativeStartGame(
        romPath: String,
        savePath: String,
        dataDir: String,
        jitEnabled: Boolean,
        jitMaxBlockSize: Int,
        jitBranchOpt: Boolean,
        jitLiteralOpt: Boolean,
        jitFastMemory: Boolean,
        threaded3D: Boolean,
        audioInterp: Int,
        useDsiMode: Boolean
    ): Boolean

    external fun nativeStopGame()

    external fun nativeRunFrame(
        topPixels: IntArray,
        bottomPixels: IntArray,
        audioPcm: ShortArray
    ): Int

    external fun nativeSetKeyMask(mask: Int)
    external fun nativeTouchScreen(x: Int, y: Int)
    external fun nativeReleaseScreen()
    external fun nativeSetLidClosed(closed: Boolean)
    external fun nativeSetMicBlow(active: Boolean)

    external fun nativeSaveState(path: String): Boolean
    external fun nativeLoadState(path: String): Boolean
    external fun nativeGetLastFrameMs(): Double

    external fun nativeExtractIcon(romPath: String): IntArray?

    external fun nativeCompileBuild(
        romPath: String,
        buildDir: String,
        cleanTitle: String,
        shaderProfile: String
    ): String

    external fun nativeDumpLogs(): String
    external fun nativeClearLogs()
}
