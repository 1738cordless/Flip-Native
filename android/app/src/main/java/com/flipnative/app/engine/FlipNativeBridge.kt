package com.flipnative.app.engine

import java.nio.ByteBuffer

object FlipNativeBridge {
    init {
        System.loadLibrary("flipnative")
    }

    external fun nativeStartGame(
        romPath: String,
        romFd: Int,
        romSize: Long,
        savePath: String,
        dataDir: String,
        playerName: String,
        firmwareLanguage: Int,
        firmwareColor: Int,
        birthdayMonth: Int,
        birthdayDay: Int,
        firmwareMessage: String,
        jitEnabled: Boolean,
        jitMaxBlockSize: Int,
        jitBranchOpt: Boolean,
        jitLiteralOpt: Boolean,
        jitFastMemory: Boolean,
        threaded3D: Boolean,
        audioInterp: Int,
        audioBitDepth: Int,
        useDsiMode: Boolean,
        useUserBios: Boolean,
        bootViaFirmware: Boolean,
        bios9Path: String,
        bios7Path: String,
        firmwarePath: String,
        dsiBios9Path: String,
        dsiBios7Path: String,
        dsiFirmwarePath: String,
        dsiNandPath: String,
        slot2Addon: Int,
        rtcOffsetSeconds: Long,
        cheatsEnabled: Boolean,
        cheatText: String,
        micSource: Int,
        micGain: Float
    ): Boolean

    external fun nativeResetGame(): Boolean
    external fun nativeStopGame()

    external fun nativeSetCheats(cheatText: String, enabled: Boolean)
    external fun nativeSetThreaded3D(threaded: Boolean)
    external fun nativeSetAudioSettings(interpolation: Int, bitDepth: Int)
    external fun nativeSetMicSource(mode: Int)
    external fun nativeSetMicGain(gain: Float)
    external fun nativePushMicPcm(samples: ShortArray, count: Int)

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
    external fun nativePollRumbleMs(): Int

    external fun nativeSaveState(path: String): Boolean
    external fun nativeLoadState(path: String): Boolean
    external fun nativeSaveStateMemory(): ByteArray?
    external fun nativeLoadStateMemory(data: ByteArray): Boolean
    external fun nativeGetLastFrameMs(): Double

    external fun nativeExtractIcon(romPath: String): IntArray?

    external fun nativeDumpLogs(): String
    external fun nativeClearLogs()
}
