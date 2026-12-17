#pragma once

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace melonDS {
class NDS;
}

namespace flip {

struct CoreLaunchConfig {
    std::string romPath;
    int romFd = -1;               // >=0: read ROM directly from a SAF file descriptor (no local copy)
    long long romSizeHint = 0;    // payload size from the SAF document
    int aotFd = -1;               // >=0: FLIPAOT2 aot_index.bin descriptor from the selected Builds folder
    long long aotSizeHint = 0;    // size of the AOT hint index when supplied via aotFd
    std::string savePath;
    std::string dataDir;
    std::string playerName = "Player";
    bool jitEnabled = true;
    int jitMaxBlockSize = 32;
    bool jitBranchOpt = true;
    bool jitLiteralOpt = true;
    bool jitFastMemory = true;
    bool threaded3D = true;
    int audioInterpolation = 2; // 0=None, 1=Linear, 2=Cosine, 3=Cubic
    bool useDsiMode = false;
    bool cheatsEnabled = false;
    std::string cheatText;
    int micSource = 1; // 0=off, 1=blow, 2=device microphone
};

class FlipCoreEngine {
public:
    FlipCoreEngine();
    ~FlipCoreEngine();

    bool LoadAndStart(const CoreLaunchConfig& config);
    void Stop();
    bool IsRunning() const { return running_.load(std::memory_order_relaxed); }

    // Runs one DS frame (59.83 Hz) and performs zero-swizzle memcpy into direct buffers
    bool RunFrame(uint32_t* outTop256x192, uint32_t* outBottom256x192,
                  int16_t* outAudioStereo, int maxAudioFrames, int& outAudioFrames,
                  bool skipVideoCopy = false);

    void SetKeyMask(uint32_t mask);
    void TouchScreen(int x, int y);
    void ReleaseScreen();
    void SetLidClosed(bool closed);
    void SetMicBlow(bool active);
    void ApplyCheats(const std::string& cheatText, bool enabled);

    bool SaveState(const std::string& statePath);
    bool LoadState(const std::string& statePath);

    // Callbacks from PlatformAndroid
    void OnCoreStop(int reason);
    void OnSaveWrite(const uint8_t* data, uint32_t len, uint32_t offset, uint32_t writeLen);

    double GetLastFrameMs() const { return lastFrameMs_.load(std::memory_order_relaxed); }
    // Returns [hintedCachedBlocks, totalCachedBlocks, validRegisteredHints]
    std::vector<int> GetAotCoverage();

private:
    std::mutex mutex_;
    std::unique_ptr<melonDS::NDS> nds_;
    std::string savePath_;
    std::atomic<bool> running_{false};
    std::atomic<double> lastFrameMs_{0.0};
};

// Global experimental static-AOT toggle; forwarded to the static AOT runtime
// (see StaticAot/StaticAotRuntime.h). Safe to call with or without a loaded core.
void SetStaticAotEnabled(bool enabled);

} // namespace flip

