#include <jni.h>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "FlipCoreEngine.h"
#include "FlipLogger.h"
#include "NdsRomAnalyzer.h"

namespace melonDS::Platform {
void SetFlipMicSource(int mode);
void SetFlipMicGain(float gain);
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
    jint romFd,
    jlong romSize,
    jstring jSavePath,
    jstring jDataDir,
    jstring jPlayerName,
    jint firmwareLanguage,
    jint firmwareColor,
    jint birthdayMonth,
    jint birthdayDay,
    jstring jFirmwareMessage,
    jboolean jitEnabled,
    jint jitMaxBlockSize,
    jboolean jitBranchOpt,
    jboolean jitLiteralOpt,
    jboolean jitFastMemory,
    jboolean threaded3D,
    jint audioInterp,
    jint audioBitDepth,
    jboolean useDsiMode,
    jboolean useUserBios,
    jboolean bootViaFirmware,
    jstring jBios9Path,
    jstring jBios7Path,
    jstring jFirmwarePath,
    jstring jDsiBios9Path,
    jstring jDsiBios7Path,
    jstring jDsiFirmwarePath,
    jstring jDsiNandPath,
    jint slot2Addon,
    jlong rtcOffsetSeconds,
    jboolean cheatsEnabled,
    jstring jCheatText,
    jint micSource,
    jfloat micGain
) {
    if (!gEngine) {
        gEngine = std::make_unique<flip::FlipCoreEngine>();
    }
    flip::CoreLaunchConfig cfg;
    cfg.romPath = JStringToStd(env, jRomPath);
    cfg.romFd = static_cast<int>(romFd);
    cfg.romSizeHint = static_cast<long long>(romSize);
    cfg.savePath = JStringToStd(env, jSavePath);
    cfg.dataDir = JStringToStd(env, jDataDir);
    cfg.playerName = JStringToStd(env, jPlayerName);
    cfg.firmwareLanguage = static_cast<int>(firmwareLanguage);
    cfg.firmwareColor = static_cast<int>(firmwareColor);
    cfg.birthdayMonth = static_cast<int>(birthdayMonth);
    cfg.birthdayDay = static_cast<int>(birthdayDay);
    cfg.firmwareMessage = JStringToStd(env, jFirmwareMessage);
    cfg.jitEnabled = jitEnabled == JNI_TRUE;
    cfg.jitMaxBlockSize = static_cast<int>(jitMaxBlockSize);
    cfg.jitBranchOpt = jitBranchOpt == JNI_TRUE;
    cfg.jitLiteralOpt = jitLiteralOpt == JNI_TRUE;
    cfg.jitFastMemory = jitFastMemory == JNI_TRUE;
    cfg.threaded3D = threaded3D == JNI_TRUE;
    cfg.audioInterpolation = static_cast<int>(audioInterp);
    cfg.audioBitDepth = static_cast<int>(audioBitDepth);
    cfg.useDsiMode = useDsiMode == JNI_TRUE;
    cfg.useUserBios = useUserBios == JNI_TRUE;
    cfg.bootViaFirmware = bootViaFirmware == JNI_TRUE;
    cfg.bios9Path = JStringToStd(env, jBios9Path);
    cfg.bios7Path = JStringToStd(env, jBios7Path);
    cfg.firmwarePath = JStringToStd(env, jFirmwarePath);
    cfg.dsiBios9Path = JStringToStd(env, jDsiBios9Path);
    cfg.dsiBios7Path = JStringToStd(env, jDsiBios7Path);
    cfg.dsiFirmwarePath = JStringToStd(env, jDsiFirmwarePath);
    cfg.dsiNandPath = JStringToStd(env, jDsiNandPath);
    cfg.slot2Addon = static_cast<int>(slot2Addon);
    cfg.rtcOffsetSeconds = static_cast<long long>(rtcOffsetSeconds);
    cfg.cheatsEnabled = cheatsEnabled == JNI_TRUE;
    cfg.cheatText = JStringToStd(env, jCheatText);
    cfg.micSource = static_cast<int>(micSource);
    cfg.micGain = static_cast<float>(micGain);
    return gEngine->LoadAndStart(cfg) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeResetGame(JNIEnv*, jobject) {
    if (!gEngine) return JNI_FALSE;
    return gEngine->Reset() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeStopGame(JNIEnv*, jobject) {
    if (gEngine) gEngine->Stop();
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetCheats(
    JNIEnv* env, jobject, jstring jCheatText, jboolean enabled) {
    if (gEngine) gEngine->ApplyCheats(JStringToStd(env, jCheatText), enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetThreaded3D(
    JNIEnv*, jobject, jboolean threaded) {
    if (gEngine) gEngine->SetThreaded3D(threaded == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetAudioSettings(
    JNIEnv*, jobject, jint interpolation, jint bitDepth) {
    if (gEngine) gEngine->SetAudioSettings(static_cast<int>(interpolation), static_cast<int>(bitDepth));
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetMicSource(JNIEnv*, jobject, jint mode) {
    melonDS::Platform::SetFlipMicSource(static_cast<int>(mode));
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSetMicGain(JNIEnv*, jobject, jfloat gain) {
    melonDS::Platform::SetFlipMicGain(static_cast<float>(gain));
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

JNIEXPORT jint JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativePollRumbleMs(JNIEnv*, jobject) {
    return gEngine ? static_cast<jint>(gEngine->PollRumbleMs()) : 0;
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

JNIEXPORT jbyteArray JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeSaveStateMemory(JNIEnv* env, jobject) {
    if (!gEngine) return nullptr;
    std::vector<uint8_t> bytes;
    if (!gEngine->SaveStateToMemory(bytes) || bytes.empty()) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (out) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(bytes.size()),
                                reinterpret_cast<const jbyte*>(bytes.data()));
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeLoadStateMemory(JNIEnv* env, jobject, jbyteArray jBytes) {
    if (!gEngine || !jBytes) return JNI_FALSE;
    jsize len = env->GetArrayLength(jBytes);
    if (len <= 0) return JNI_FALSE;
    jbyte* ptr = env->GetByteArrayElements(jBytes, nullptr);
    if (!ptr) return JNI_FALSE;
    bool ok = gEngine->LoadStateFromMemory(reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len));
    env->ReleaseByteArrayElements(jBytes, ptr, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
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
Java_com_flipnative_app_engine_FlipNativeBridge_nativeDumpLogs(JNIEnv* env, jobject) {
    return env->NewStringUTF(flip::FlipLogger::DumpLogs().c_str());
}

JNIEXPORT void JNICALL
Java_com_flipnative_app_engine_FlipNativeBridge_nativeClearLogs(JNIEnv*, jobject) {
    flip::FlipLogger::Clear();
}

} // extern "C"
