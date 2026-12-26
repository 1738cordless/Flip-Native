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
    int romFd = -1;               // >=0: read ROM directly from a SAF file descriptor
    long long romSizeHint = 0;    // payload size from the SAF document
    std::string savePath;
    std::string dataDir;

    // Firmware user identity
    std::string playerName = "Player";
    int firmwareLanguage = 1;     // 0=JP, 1=EN, 2=FR, 3=DE, 4=IT, 5=ES
    int firmwareColor = 4;        // 0..15 DS favorite color
    int birthdayMonth = 1;        // 1..12
    int birthdayDay = 1;          // 1..31
    std::string firmwareMessage;  // up to 26 chars

    // Execution & graphics
    bool jitEnabled = true;
    int jitMaxBlockSize = 32;
    bool jitBranchOpt = true;
    bool jitLiteralOpt = true;
    bool jitFastMemory = true;
    bool threaded3D = true;

    // Audio & mic
    int audioInterpolation = 2;   // 0=None, 1=Linear, 2=Cosine, 3=Cubic, 4=SNESGaussian
    int audioBitDepth = 0;        // 0=Auto, 1=10Bit, 2=16Bit
    int micSource = 1;            // 0=off, 1=blow, 2=device mic
    float micGain = 1.0f;

    // System, BIOS, DSi, RTC & Slot-2
    bool useDsiMode = false;
    bool useUserBios = false;
    bool bootViaFirmware = false;
    std::string bios9Path;
    std::string bios7Path;
    std::string firmwarePath;
    std::string dsiBios9Path;
    std::string dsiBios7Path;
    std::string dsiFirmwarePath;
    std::string dsiNandPath;
    int slot2Addon = 0;           // 0=None, 1=RAM Expansion, 2=Rumble Pak, 3=Solar Sensor, 4=Motion Pak
    long long rtcOffsetSeconds = 0; // offset from device system clock in seconds

    // Cheats
    bool cheatsEnabled = false;
    std::string cheatText;
};

class FlipCoreEngine {
public:
    FlipCoreEngine();
    ~FlipCoreEngine();

    bool LoadAndStart(const CoreLaunchConfig& config);
    bool Reset();
    void Stop();
    bool IsRunning() const { return running_.load(std::memory_order_relaxed); }

    // Runs one DS frame (59.83 Hz) and copies RGBA framebuffers into direct buffers
    bool RunFrame(uint32_t* outTop256x192, uint32_t* outBottom256x192,
                  int16_t* outAudioStereo, int maxAudioFrames, int& outAudioFrames,
                  bool skipVideoCopy = false);

    void SetKeyMask(uint32_t mask);
    void TouchScreen(int x, int y);
    void ReleaseScreen();
    void SetLidClosed(bool closed);
    void SetMicBlow(bool active);
    void SetThreaded3D(bool threaded);
    void SetAudioSettings(int interpolation, int bitDepth);
    void ApplyCheats(const std::string& cheatText, bool enabled);

    bool SaveState(const std::string& statePath);
    bool LoadState(const std::string& statePath);
    bool SaveStateToMemory(std::vector<uint8_t>& outBytes);
    bool LoadStateFromMemory(const uint8_t* data, size_t size);

    // Callbacks from PlatformAndroid
    void OnCoreStop(int reason);
    void OnSaveWrite(const uint8_t* data, uint32_t len, uint32_t offset, uint32_t writeLen);
    void OnRumbleStart(uint32_t durationMs);
    void OnRumbleStop();
    int PollRumbleMs();

    double GetLastFrameMs() const { return lastFrameMs_.load(std::memory_order_relaxed); }

private:
    void ApplyCurrentRtcLocked();

    std::mutex mutex_;
    std::unique_ptr<melonDS::NDS> nds_;
    std::string savePath_;
    std::string bootName_ = "game.nds";
    bool bootedViaFirmware_ = false;
    bool cheatsEnabled_ = false;
    std::string cheatText_;
    long long rtcOffsetSeconds_ = 0;
    std::atomic<bool> running_{false};
    std::atomic<double> lastFrameMs_{0.0};
    std::atomic<int> pendingRumbleMs_{0};
};

} // namespace flip
