#include <jni.h>
#include <memory>
#include <string>
#include <vector>

#include "FlipCoreEngine.h"
#include "FlipLogger.h"
#include "NdsRomAnalyzer.h"
#include "StaticAot/StaticAotRuntime.h"

#include <cstdint>

namespace melonDS::Platform {
void SetFlipMicSource(int mode);
void PushFlipMicPcm(const int16_t* samples, int count);
}

namespace {
std::unique_ptr<flip::FlipCoreEngine> gEngine;

std::string JStringToStd(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* c = env->GetStringUTFChars(s, nullptr);
    if (!c) return "";
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeStartGame(
    JNIEnv* env, jobject,
    jstring jRomPath,
    jstring jSavePath,
    jstring jDataDir,
    jstring jPlayerName,
    jboolean jitEnabled,
    jint jitMaxBlockSize,
    jboolean jitBranchOpt,
    jboolean jitLiteralOpt,
    jboolean jitFastMemory,
    jboolean threaded3D,
    jint audioInterp,
    jboolean useDsiMode,
    jboolean cheatsEnabled,
    jstring jCheatText,
    jint micSource
) {
    if (!gEngine) {
        gEngine = std::make_unique<flip::FlipCoreEngine>();
    }
    flip::CoreLaunchConfig cfg;
    cfg.romPath = JStringToStd(env, jRomPath);
    cfg.savePath = JStringToStd(env, jSavePath);
    cfg.dataDir = JStringToStd(env, jDataDir);
    cfg.playerName = JStringToStd(env, jPlayerName);
    cfg.jitEnabled = jitEnabled == JNI_TRUE;
    cfg.jitMaxBlockSize = jitMaxBlockSize;
    cfg.jitBranchOpt = jitBranchOpt == JNI_TRUE;
    cfg.jitLiteralOpt = jitLiteralOpt == JNI_TRUE;
    cfg.jitFastMemory = jitFastMemory == JNI_TRUE;
    cfg.threaded3D = threaded3D == JNI_TRUE;
    cfg.audioInterpolation = audioInterp;
    cfg.useDsiMode = useDsiMode == JNI_TRUE;
    cfg.cheatsEnabled = cheatsEnabled == JNI_TRUE;
    cfg.cheatText = JStringToStd(env, jCheatText);
    cfg.micSource = micSource;
    return gEngine->LoadAndStart(cfg) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeStartGameFd(
    JNIEnv* env, jobject,
    jint romFd,
    jlong romSize,
    jint aotFd,
    jlong aotSize,
    jstring jSavePath,
    jstring jDataDir,
    jstring jPlayerName,
    jboolean jitEnabled,
    jint jitMaxBlockSize,
    jboolean jitBranchOpt,
    jboolean jitLiteralOpt,
    jboolean jitFastMemory,
    jboolean threaded3D,
    jint audioInterp,
    jboolean useDsiMode,
    jboolean cheatsEnabled,
    jstring jCheatText,
    jint micSource
) {
    if (!gEngine) {
        gEngine = std::make_unique<flip::FlipCoreEngine>();
    }
    flip::CoreLaunchConfig cfg;
    cfg.romPath = "game.nds";
    cfg.romFd = romFd;
    cfg.romSizeHint = romSize;
    cfg.aotFd = aotFd;
    cfg.aotSizeHint = aotSize;
    cfg.savePath = JStringToStd(env, jSavePath);
    cfg.dataDir = JStringToStd(env, jDataDir);
    cfg.playerName = JStringToStd(env, jPlayerName);
    cfg.jitEnabled = jitEnabled == JNI_TRUE;
    cfg.jitMaxBlockSize = jitMaxBlockSize;
    cfg.jitBranchOpt = jitBranchOpt == JNI_TRUE;
    cfg.jitLiteralOpt = jitLiteralOpt == JNI_TRUE;
    cfg.jitFastMemory = jitFastMemory == JNI_TRUE;
    cfg.threaded3D = threaded3D == JNI_TRUE;
    cfg.audioInterpolation = audioInterp;
    cfg.useDsiMode = useDsiMode == JNI_TRUE;
    cfg.cheatsEnabled = cheatsEnabled == JNI_TRUE;
    cfg.cheatText = JStringToStd(env, jCheatText);
    cfg.micSource = micSource;
    return gEngine->LoadAndStart(cfg) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetCheats(
    JNIEnv* env, jobject, jstring jCheatText, jboolean enabled) {
    if (gEngine) gEngine->ApplyCheats(JStringToStd(env, jCheatText), enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetMicSource(JNIEnv*, jobject, jint mode) {
    melonDS::Platform::SetFlipMicSource(static_cast<int>(mode));
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativePushMicPcm(JNIEnv* env, jobject, jshortArray jSamples, jint count) {
    if (!jSamples || count <= 0) return;
    jsize len = env->GetArrayLength(jSamples);
    if (count > len) count = len;
    jshort* ptr = env->GetShortArrayElements(jSamples, nullptr);
    if (ptr) {
        melonDS::Platform::PushFlipMicPcm(reinterpret_cast<const int16_t*>(ptr), static_cast<int>(count));
        env->ReleaseShortArrayElements(jSamples, ptr, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeStopGame(JNIEnv*, jobject) {
    if (gEngine) {
        gEngine->Stop();
    }
}

JNIEXPORT jint JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeRunFrameDirect(
    JNIEnv* env, jobject,
    jobject jTopDirectBuf,
    jobject jBottomDirectBuf,
    jshortArray jAudioPcm,
    jboolean skipVideoCopy
) {
    if (!gEngine || !gEngine->IsRunning()) return -1;

    auto* topPtr = jTopDirectBuf ? static_cast<uint32_t*>(env->GetDirectBufferAddress(jTopDirectBuf)) : nullptr;
    auto* botPtr = jBottomDirectBuf ? static_cast<uint32_t*>(env->GetDirectBufferAddress(jBottomDirectBuf)) : nullptr;
    const jsize audShorts = jAudioPcm ? env->GetArrayLength(jAudioPcm) : 0;
    const jsize audCap = audShorts / 2;
    // Small stack scratch avoids pinning/copying the full 16 KB Java array every frame; only the
    // valid stereo frames produced this tick are copied back via SetShortArrayRegion.
    int16_t audioScratch[4096 * 2];
    int16_t* audPtr = (jAudioPcm && audCap > 0) ? audioScratch : nullptr;
    const int scratchCap = (audPtr != nullptr) ? (audCap < 4096 ? audCap : 4096) : 0;

    int framesRead = 0;
    bool ok = gEngine->RunFrame(
        topPtr,
        botPtr,
        audPtr,
        scratchCap,
        framesRead,
        skipVideoCopy == JNI_TRUE
    );

    if (ok && audPtr && framesRead > 0) {
        const jsize count = static_cast<jsize>(framesRead * 2);
        const jsize clamped = count < audShorts ? count : audShorts;
        env->SetShortArrayRegion(jAudioPcm, 0, clamped, audioScratch);
    }
    return ok ? framesRead : -1;
}

JNIEXPORT jintArray JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeGetAotCoverage(JNIEnv* env, jobject) {
    jint vals[3] = {0, 0, 0};
    if (gEngine) {
        auto v = gEngine->GetAotCoverage();
        if (v.size() >= 3) {
            vals[0] = v[0];
            vals[1] = v[1];
            vals[2] = v[2];
        }
    }
    jintArray out = env->NewIntArray(3);
    if (out) env->SetIntArrayRegion(out, 0, 3, vals);
    return out;
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetKeyMask(JNIEnv*, jobject, jint mask) {
    if (gEngine) gEngine->SetKeyMask(static_cast<uint32_t>(mask));
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeTouchScreen(JNIEnv*, jobject, jint x, jint y) {
    if (gEngine) gEngine->TouchScreen(x, y);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeReleaseScreen(JNIEnv*, jobject) {
    if (gEngine) gEngine->ReleaseScreen();
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetLidClosed(JNIEnv*, jobject, jboolean closed) {
    if (gEngine) gEngine->SetLidClosed(closed == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetMicBlow(JNIEnv*, jobject, jboolean active) {
    if (gEngine) gEngine->SetMicBlow(active == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetStaticAotEnabled(JNIEnv*, jobject, jboolean enabled) {
    flip::SetStaticAotEnabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeIsStaticAotEnabled(JNIEnv*, jobject) {
    return flip::staticaot::IsStaticAotEnabled() ? JNI_TRUE : JNI_FALSE;
}

// Experimental static core diagnostics. Returns 12 longs:
//   0 enabled (0/1), 1 executions, 2 compilations, 3 attempts,
//   4 fallbacks, 5 unsupported, 6 boundary checkpoints, 7 memory operations,
//   8 cache blocks, 9 cache bytes, 10 cache evictions, 11 cache invalidations.
JNIEXPORT jlongArray JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeGetStaticAotStats(JNIEnv* env, jobject) {
    const flip::staticaot::StaticAotStatsSnapshot s = flip::staticaot::StaticGetStats();
    jlong vals[12] = {
        s.enabled ? 1 : 0,
        static_cast<jlong>(s.executions),
        static_cast<jlong>(s.compilations),
        static_cast<jlong>(s.attempts),
        static_cast<jlong>(s.fallbacks),
        static_cast<jlong>(s.unsupported),
        static_cast<jlong>(s.checkpoints),
        static_cast<jlong>(s.memoryOperations),
        static_cast<jlong>(s.cacheBlocks),
        static_cast<jlong>(s.cacheBytes),
        static_cast<jlong>(s.cacheEvictions),
        static_cast<jlong>(s.cacheInvalidations),
    };
    jlongArray out = env->NewLongArray(12);
    if (out) env->SetLongArrayRegion(out, 0, 12, vals);
    return out;
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeResetStaticAotStats(JNIEnv*, jobject) {
    flip::staticaot::ResetStaticAotStats();
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSaveState(JNIEnv* env, jobject, jstring jPath) {
    if (!gEngine) return JNI_FALSE;
    return gEngine->SaveState(JStringToStd(env, jPath)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeLoadState(JNIEnv* env, jobject, jstring jPath) {
    if (!gEngine) return JNI_FALSE;
    return gEngine->LoadState(JStringToStd(env, jPath)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jdouble JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeGetLastFrameMs(JNIEnv*, jobject) {
    return gEngine ? gEngine->GetLastFrameMs() : 0.0;
}

JNIEXPORT jintArray JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeExtractIcon(JNIEnv* env, jobject, jstring jRomPath) {
    std::vector<uint32_t> pixels;
    if (!flip::NdsRomAnalyzer::ExtractIconARGB(JStringToStd(env, jRomPath), pixels)) {
        return nullptr;
    }
    jintArray out = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (out) {
        env->SetIntArrayRegion(out, 0, static_cast<jsize>(pixels.size()),
                               reinterpret_cast<const jint*>(pixels.data()));
    }
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeCompileBuild(
    JNIEnv* env, jobject,
    jstring jRomPath,
    jstring jBuildDir,
    jstring jCleanTitle,
    jstring jShaderProfile,
    jint jSafRomFd,
    jint jSafAotFd,
    jint jSafManifestFd
) {
    auto res = flip::NdsRomAnalyzer::CompileNativeBuild(
        JStringToStd(env, jRomPath),
        JStringToStd(env, jBuildDir),
        JStringToStd(env, jCleanTitle),
        JStringToStd(env, jShaderProfile),
        static_cast<int>(jSafRomFd),
        static_cast<int>(jSafAotFd),
        static_cast<int>(jSafManifestFd)
    );
    std::string summary;
    if (res.success) {
        char buf[256];
        snprintf(buf, sizeof(buf), "OK|%s|%u|%u|%08X",
                 res.gameCode.c_str(), res.arm9BlockCount, res.arm7BlockCount, res.romCrc32);
        summary = buf;
    } else {
        summary = "ERR|" + res.errorMessage;
    }
    return env->NewStringUTF(summary.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeDumpLogs(JNIEnv* env, jobject) {
    return env->NewStringUTF(flip::FlipLogger::DumpLogs().c_str());
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeClearLogs(JNIEnv*, jobject) {
    flip::FlipLogger::Clear();
}

} // extern "C"
