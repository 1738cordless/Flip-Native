#include "FlipCoreEngine.h"
#include "FlipLogger.h"

#include "Args.h"
#include "ARCodeFile.h"
#include "AREngine.h"
#include "DSi.h"
#include "DSi_NAND.h"
#include "GBACart.h"
#include "GPU.h"
#include "GPU_Soft.h"
#include "NDS.h"
#include "NDSCart.h"
#include "Platform.h"
#include "Savestate.h"
#include "SPU.h"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <fstream>
#include <sstream>
#include <unistd.h>

namespace melonDS::Platform {
void SetFlipLocalDataDir(const std::string& dir);
void SetFlipMicBlow(bool active);
void SetFlipMicSource(int mode);
void SetFlipMicGain(float gain);
}

namespace flip {

namespace {

bool ReadExactFile(const std::string& path, uint8_t* dst, size_t expectedSize) {
    if (path.empty()) return false;
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return false;
    if (static_cast<size_t>(in.tellg()) != expectedSize) return false;
    in.seekg(0, std::ios::beg);
    return static_cast<bool>(in.read(reinterpret_cast<char*>(dst), static_cast<std::streamsize>(expectedSize)));
}

bool ReadFileVector(const std::string& path, std::vector<uint8_t>& out, size_t minBytes, size_t maxBytes) {
    if (path.empty()) return false;
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return false;
    const auto sz = static_cast<size_t>(in.tellg());
    if (sz < minBytes || sz > maxBytes) return false;
    out.resize(sz);
    in.seekg(0, std::ios::beg);
    return static_cast<bool>(in.read(reinterpret_cast<char*>(out.data()), static_cast<std::streamsize>(sz)));
}

melonDS::AudioInterpolation MapAudioInterp(int interp) {
    switch (interp) {
        case 1: return melonDS::AudioInterpolation::Linear;
        case 2: return melonDS::AudioInterpolation::Cosine;
        case 3: return melonDS::AudioInterpolation::Cubic;
        case 4: return melonDS::AudioInterpolation::SNESGaussian;
        default: return melonDS::AudioInterpolation::None;
    }
}

melonDS::AudioBitDepth MapAudioBitDepth(int depth) {
    switch (depth) {
        case 1: return melonDS::AudioBitDepth::_10Bit;
        case 2: return melonDS::AudioBitDepth::_16Bit;
        default: return melonDS::AudioBitDepth::Auto;
    }
}

void ConfigureFirmwareUserData(melonDS::Firmware& firmware, const CoreLaunchConfig& config) {
    std::string nick = config.playerName.empty() ? "Player" : config.playerName;
    if (nick.size() > 10) nick.resize(10);

    std::string msg = config.firmwareMessage;
    if (msg.size() > 26) msg.resize(26);

    const int lang = std::clamp(config.firmwareLanguage, 0, 5);
    const int color = std::clamp(config.firmwareColor, 0, 15);
    const int month = std::clamp(config.birthdayMonth, 1, 12);
    const int day = std::clamp(config.birthdayDay, 1, 31);

    for (auto& ud : firmware.GetUserData()) {
        std::memset(ud.Nickname, 0, sizeof(ud.Nickname));
        for (size_t i = 0; i < nick.size(); ++i) {
            ud.Nickname[i] = static_cast<char16_t>(static_cast<unsigned char>(nick[i]));
        }
        ud.NameLength = static_cast<melonDS::u16>(nick.size());

        std::memset(ud.Message, 0, sizeof(ud.Message));
        for (size_t i = 0; i < msg.size(); ++i) {
            ud.Message[i] = static_cast<char16_t>(static_cast<unsigned char>(msg[i]));
        }
        ud.MessageLength = static_cast<melonDS::u16>(msg.size());

        ud.FavoriteColor = static_cast<melonDS::u8>(color);
        ud.BirthdayMonth = static_cast<melonDS::u8>(month);
        ud.BirthdayDay = static_cast<melonDS::u8>(day);
        ud.Settings = static_cast<melonDS::u16>((ud.Settings & ~0x7u) | static_cast<uint16_t>(lang));
        ud.UpdateChecksum();
    }
    firmware.UpdateChecksums();
}

std::vector<melonDS::ARCode> ParseActionReplayCheats(const std::string& text, bool enabled) {
    std::vector<melonDS::ARCode> result;
    std::vector<uint32_t> current;
    auto flush = [&]() {
        if (!current.empty()) {
            melonDS::ARCode code{};
            code.Parent = nullptr;
            code.Name = "Cheat";
            code.Description = "";
            code.Enabled = enabled;
            code.Code = current;
            result.push_back(std::move(code));
            current.clear();
        }
    };
    std::istringstream stream(text);
    std::string line;
    while (std::getline(stream, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        std::string trimmed = line;
        size_t a = trimmed.find_first_not_of(" \t");
        if (a == std::string::npos) { flush(); continue; }
        trimmed = trimmed.substr(a);
        if (trimmed[0] == '#' || trimmed[0] == ';' || trimmed[0] == '[') {
            flush();
            continue;
        }
        if (trimmed.rfind("0x", 0) == 0 || trimmed.rfind("0X", 0) == 0) trimmed = trimmed.substr(2);
        std::string cleaned;
        bool looksHex = true;
        for (char ch : trimmed) {
            if (std::isxdigit(static_cast<unsigned char>(ch))) cleaned.push_back(ch);
            else if (ch == ' ' || ch == '\t' || ch == '-') continue;
            else { looksHex = false; break; }
        }
        if (!looksHex || (cleaned.size() != 8 && cleaned.size() != 16)) {
            flush();
            continue;
        }
        for (size_t off = 0; off + 8 <= cleaned.size(); off += 8) {
            current.push_back(static_cast<uint32_t>(std::stoul(cleaned.substr(off, 8), nullptr, 16)));
        }
    }
    flush();
    return result;
}

} // namespace

FlipCoreEngine::FlipCoreEngine() = default;

FlipCoreEngine::~FlipCoreEngine() {
    Stop();
}

void FlipCoreEngine::ApplyCurrentRtcLocked() {
    if (!nds_) return;
    std::time_t now = std::time(nullptr);
    now += static_cast<std::time_t>(rtcOffsetSeconds_);
    std::tm tmBuf{};
    localtime_r(&now, &tmBuf);
    nds_->RTC.SetDateTime(
        tmBuf.tm_year + 1900,
        tmBuf.tm_mon + 1,
        tmBuf.tm_mday,
        tmBuf.tm_hour,
        tmBuf.tm_min,
        tmBuf.tm_sec
    );
}

bool FlipCoreEngine::LoadAndStart(const CoreLaunchConfig& config) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) {
        nds_->Stop();
        nds_.reset();
    }
    running_.store(false);
    pendingRumbleMs_.store(0);

    melonDS::Platform::SetFlipLocalDataDir(config.dataDir);
    savePath_ = config.savePath;
    rtcOffsetSeconds_ = config.rtcOffsetSeconds;
    cheatsEnabled_ = config.cheatsEnabled;
    cheatText_ = config.cheatText;

    const bool fromFd = config.romFd >= 0;
    FlipLogger::Log(LogSeverity::Info, "FlipCore",
                    "Booting ROM: %s (JIT=%d, block=%d, threaded3D=%d, dsi=%d, userBios=%d, slot2=%d)",
                    fromFd ? "<SAF-FD>" : config.romPath.c_str(),
                    config.jitEnabled ? 1 : 0, config.jitMaxBlockSize,
                    config.threaded3D ? 1 : 0, config.useDsiMode ? 1 : 0,
                    config.useUserBios ? 1 : 0, config.slot2Addon);

    std::streamsize romSize = 0;
    std::unique_ptr<melonDS::u8[]> romBuffer;

    if (fromFd) {
        long long sizeHint = config.romSizeHint;
        if (sizeHint <= 512) {
            const off_t endPos = lseek(config.romFd, 0, SEEK_END);
            if (endPos > 0) sizeHint = static_cast<long long>(endPos);
        }
        if (sizeHint <= 512) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "SAF ROM descriptor too small (%lld bytes)", sizeHint);
            return false;
        }
        romSize = static_cast<std::streamsize>(sizeHint);
        romBuffer = std::make_unique<melonDS::u8[]>(static_cast<size_t>(romSize));
        size_t total = 0;
        bool sequential = false;
        const size_t wanted = static_cast<size_t>(romSize);
        while (total < wanted) {
            ssize_t got = 0;
            if (!sequential) {
                got = pread(config.romFd, romBuffer.get() + total, wanted - total, static_cast<off_t>(total));
                if (got < 0 && errno == ESPIPE) {
                    sequential = true;
                    lseek(config.romFd, 0, SEEK_SET);
                    total = 0;
                    continue;
                }
            } else {
                got = read(config.romFd, romBuffer.get() + total, wanted - total);
            }
            if (got < 0) {
                if (errno == EINTR) continue;
                FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed reading ROM from SAF FD (%s)", strerror(errno));
                return false;
            }
            if (got == 0) break;
            total += static_cast<size_t>(got);
        }
        if (total != wanted) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Short read from SAF ROM FD (%zu of %zu)", total, wanted);
            return false;
        }
    } else {
        std::ifstream romFile(config.romPath, std::ios::binary | std::ios::ate);
        if (!romFile.is_open()) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed to open ROM file: %s", config.romPath.c_str());
            return false;
        }
        romSize = romFile.tellg();
        if (romSize <= 512) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "ROM file too small (%lld bytes)", static_cast<long long>(romSize));
            return false;
        }
        romFile.seekg(0, std::ios::beg);
        romBuffer = std::make_unique<melonDS::u8[]>(static_cast<size_t>(romSize));
        if (!romFile.read(reinterpret_cast<char*>(romBuffer.get()), romSize)) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed reading ROM bytes");
            return false;
        }
        romFile.close();
    }

    // Load existing SRAM save file if present
    melonDS::NDSCart::NDSCartArgs cartArgs;
    if (!savePath_.empty()) {
        std::ifstream savIn(savePath_, std::ios::binary | std::ios::ate);
        if (savIn.is_open()) {
            std::streamsize savSize = savIn.tellg();
            if (savSize > 0) {
                savIn.seekg(0, std::ios::beg);
                cartArgs.SRAM = std::make_unique<melonDS::u8[]>(static_cast<size_t>(savSize));
                savIn.read(reinterpret_cast<char*>(cartArgs.SRAM.get()), savSize);
                cartArgs.SRAMLength = static_cast<melonDS::u32>(savSize);
                FlipLogger::Log(LogSeverity::Info, "FlipCore", "Loaded SRAM save (%lld bytes)", static_cast<long long>(savSize));
            }
        }
    }

    auto cart = melonDS::NDSCart::ParseROM(std::move(romBuffer), static_cast<melonDS::u32>(romSize), this, std::move(cartArgs));
    if (!cart) {
        FlipLogger::Log(LogSeverity::Error, "FlipCore", "NDSCart::ParseROM failed");
        return false;
    }

    // Prepare base NDS/DSi args
    auto applyCommonArgs = [&](melonDS::NDSArgs& args, bool isDsi) {
        if (config.jitEnabled) {
            melonDS::JITArgs jit;
            jit.MaxBlockSize = static_cast<unsigned>(std::clamp(config.jitMaxBlockSize, 1, 32));
            jit.BranchOptimizations = config.jitBranchOpt;
            jit.LiteralOptimizations = config.jitLiteralOpt;
            jit.FastMemory = config.jitFastMemory;
            args.JIT = jit;
        } else {
            args.JIT = std::nullopt;
        }

        args.OutputSampleRate = 48000.0;
        args.Interpolation = MapAudioInterp(config.audioInterpolation);
        args.BitDepth = MapAudioBitDepth(config.audioBitDepth);
        args.Renderer = nullptr;

        if (config.useUserBios) {
            auto b9 = std::make_unique<melonDS::ARM9BIOSImage>();
            auto b7 = std::make_unique<melonDS::ARM7BIOSImage>();
            if (ReadExactFile(config.bios9Path, b9->data(), b9->size()) &&
                ReadExactFile(config.bios7Path, b7->data(), b7->size())) {
                args.ARM9BIOS = std::move(b9);
                args.ARM7BIOS = std::move(b7);
                FlipLogger::Log(LogSeverity::Info, "FlipCore", "Loaded user-provided DS BIOS9/BIOS7");
            }
            const std::string& fwPath = (isDsi && !config.dsiFirmwarePath.empty()) ? config.dsiFirmwarePath : config.firmwarePath;
            std::vector<uint8_t> fwBytes;
            if (ReadFileVector(fwPath, fwBytes, 0x20000, 0x80000)) {
                args.Firmware = melonDS::Firmware(fwBytes.data(), static_cast<melonDS::u32>(fwBytes.size()));
                FlipLogger::Log(LogSeverity::Info, "FlipCore", "Loaded user-provided firmware (%zu bytes)", fwBytes.size());
            } else {
                args.Firmware = melonDS::Firmware(isDsi ? 1 : 0);
            }
        } else {
            args.Firmware = melonDS::Firmware(isDsi ? 1 : 0);
        }
        ConfigureFirmwareUserData(args.Firmware, config);
    };

    bool launchedDsi = false;
    if (config.useDsiMode && config.useUserBios &&
        !config.dsiBios9Path.empty() && !config.dsiBios7Path.empty() && !config.dsiNandPath.empty()) {
        auto b9i = std::make_unique<melonDS::DSiBIOSImage>();
        auto b7i = std::make_unique<melonDS::DSiBIOSImage>();
        if (ReadExactFile(config.dsiBios9Path, b9i->data(), b9i->size()) &&
            ReadExactFile(config.dsiBios7Path, b7i->data(), b7i->size())) {
            auto* nandFh = melonDS::Platform::OpenFile(
                config.dsiNandPath,
                melonDS::Platform::FileMode::ReadWriteExisting
            );
            if (nandFh) {
                melonDS::DSi_NAND::NANDImage nandImg(nandFh, b7i->data() + 0x8308);
                if (nandImg) {
                    melonDS::DSiArgs dsiArgs;
                    applyCommonArgs(dsiArgs, true);
                    dsiArgs.ARM9iBIOS = std::move(b9i);
                    dsiArgs.ARM7iBIOS = std::move(b7i);
                    dsiArgs.NANDImage = std::move(nandImg);
                    dsiArgs.DSPHLE = true;
                    nds_ = std::make_unique<melonDS::DSi>(std::move(dsiArgs), this);
                    launchedDsi = true;
                    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Initialized full DSi hardware mode");
                }
            }
        }
        if (!launchedDsi) {
            FlipLogger::Log(LogSeverity::Warn, "FlipCore",
                            "DSi BIOS/NAND files incomplete or unreadable; falling back to standard DS mode");
        }
    }

    if (!launchedDsi) {
        melonDS::NDSArgs args;
        applyCommonArgs(args, false);
        nds_ = std::make_unique<melonDS::NDS>(std::move(args), this);
    }

    melonDS::RendererSettings rSettings{};
    rSettings.ScaleFactor = 1;
    rSettings.Threaded = config.threaded3D;
    rSettings.HiresCoordinates = false;
    rSettings.BetterPolygons = false;
    nds_->GetRenderer().SetRenderSettings(rSettings);

    // Optional Slot-2 GBA accessory (DS mode only)
    if (!launchedDsi && config.slot2Addon > 0) {
        int addonId = 0;
        switch (config.slot2Addon) {
            case 1: addonId = melonDS::GBAAddon_RAMExpansion; break;
            case 2: addonId = melonDS::GBAAddon_RumblePak; break;
            case 3: addonId = melonDS::GBAAddon_SolarSensorBoktai1; break;
            case 4: addonId = melonDS::GBAAddon_MotionPakRetail; break;
            case 5: addonId = melonDS::GBAAddon_MotionPakHomebrew; break;
            default: break;
        }
        if (addonId != 0) {
            auto addon = melonDS::GBACart::LoadAddon(addonId, this);
            if (addon) {
                nds_->SetGBACart(std::move(addon));
                FlipLogger::Log(LogSeverity::Info, "FlipCore", "Inserted Slot-2 addon id=%d", addonId);
            }
        }
    }

    nds_->SetNDSCart(std::move(cart));
    nds_->Reset();
    ApplyCurrentRtcLocked();

    bootName_ = config.romPath;
    const auto lastSlash = bootName_.find_last_of("/\\");
    if (lastSlash != std::string::npos) bootName_ = bootName_.substr(lastSlash + 1);
    if (fromFd || bootName_.empty()) bootName_ = "game.nds";

    melonDS::Platform::SetFlipMicSource(config.micSource);
    melonDS::Platform::SetFlipMicGain(config.micGain);
    nds_->AREngine.Cheats = ParseActionReplayCheats(config.cheatText, config.cheatsEnabled);

    const bool canBootFirmware = config.useUserBios && config.bootViaFirmware &&
        nds_->GetFirmware().IsBootable() &&
        nds_->IsLoadedARM9BIOSKnownNative() &&
        nds_->IsLoadedARM7BIOSKnownNative();
    bootedViaFirmware_ = canBootFirmware;
    if (!canBootFirmware) {
        nds_->SetupDirectBoot(bootName_);
    } else {
        FlipLogger::Log(LogSeverity::Info, "FlipCore", "Booting through native DS Firmware menu");
    }

    nds_->Start();

    running_.store(true, std::memory_order_release);
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Core started (mode=%s, JIT=%d, firmwareBoot=%d)",
                    launchedDsi ? "DSi" : "NDS", nds_->IsJITEnabled() ? 1 : 0, bootedViaFirmware_ ? 1 : 0);
    return true;
}

bool FlipCoreEngine::Reset() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return false;
    nds_->Reset();
    ApplyCurrentRtcLocked();
    if (!bootedViaFirmware_) {
        nds_->SetupDirectBoot(bootName_);
    }
    nds_->AREngine.Cheats = ParseActionReplayCheats(cheatText_, cheatsEnabled_);
    nds_->Start();
    running_.store(true, std::memory_order_release);
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Console reset cleanly");
    return true;
}

void FlipCoreEngine::Stop() {
    std::lock_guard<std::mutex> lock(mutex_);
    running_.store(false, std::memory_order_release);
    pendingRumbleMs_.store(0);
    if (nds_) {
        nds_->Stop();
        nds_.reset();
        FlipLogger::Log(LogSeverity::Info, "FlipCore", "Core stopped cleanly");
    }
}

bool FlipCoreEngine::RunFrame(
    uint32_t* outTop256x192,
    uint32_t* outBottom256x192,
    int16_t* outAudioStereo,
    int maxAudioFrames,
    int& outAudioFrames,
    bool skipVideoCopy
) {
    outAudioFrames = 0;
    if (!running_.load(std::memory_order_acquire)) return false;

    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_ || !running_.load(std::memory_order_relaxed)) return false;

    auto t0 = std::chrono::steady_clock::now();
    nds_->RunFrame();
    auto t1 = std::chrono::steady_clock::now();
    lastFrameMs_.store(std::chrono::duration<double, std::milli>(t1 - t0).count(), std::memory_order_relaxed);

    if (!skipVideoCopy) {
        void* topPtr = nullptr;
        void* botPtr = nullptr;
        if (nds_->GPU.GetFramebuffers(&topPtr, &botPtr)) {
            constexpr size_t kBytes = 256 * 192 * sizeof(uint32_t);
            if (topPtr && outTop256x192) {
                std::memcpy(outTop256x192, topPtr, kBytes);
            }
            if (botPtr && outBottom256x192) {
                std::memcpy(outBottom256x192, botPtr, kBytes);
            }
        }
    }

    if (outAudioStereo && maxAudioFrames > 0) {
        outAudioFrames = nds_->SPU.ReadOutput(outAudioStereo, maxAudioFrames);
    }
    return true;
}

void FlipCoreEngine::SetKeyMask(uint32_t mask) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) nds_->SetKeyMask(mask);
}

void FlipCoreEngine::TouchScreen(int x, int y) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) {
        x = std::clamp(x, 0, 255);
        y = std::clamp(y, 0, 191);
        nds_->TouchScreen(static_cast<melonDS::u16>(x), static_cast<melonDS::u16>(y));
    }
}

void FlipCoreEngine::ReleaseScreen() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) nds_->ReleaseScreen();
}

void FlipCoreEngine::SetLidClosed(bool closed) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) nds_->SetLidClosed(closed);
}

void FlipCoreEngine::SetMicBlow(bool active) {
    melonDS::Platform::SetFlipMicBlow(active);
}

void FlipCoreEngine::SetThreaded3D(bool threaded) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return;
    melonDS::RendererSettings rSettings{};
    rSettings.ScaleFactor = 1;
    rSettings.Threaded = threaded;
    rSettings.HiresCoordinates = false;
    rSettings.BetterPolygons = false;
    nds_->GetRenderer().SetRenderSettings(rSettings);
}

void FlipCoreEngine::SetAudioSettings(int interpolation, int bitDepth) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return;
    nds_->SPU.SetInterpolation(MapAudioInterp(interpolation));
    nds_->SPU.SetDegrade10Bit(MapAudioBitDepth(bitDepth));
}

void FlipCoreEngine::ApplyCheats(const std::string& cheatText, bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
    cheatText_ = cheatText;
    cheatsEnabled_ = enabled;
    if (!nds_) return;
    nds_->AREngine.Cheats = ParseActionReplayCheats(cheatText, enabled);
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Cheats updated: %zu code(s), enabled=%d",
                    nds_->AREngine.Cheats.size(), enabled ? 1 : 0);
}

bool FlipCoreEngine::SaveState(const std::string& statePath) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return false;
    melonDS::Savestate state;
    if (!nds_->DoSavestate(&state)) return false;

    std::ofstream out(statePath, std::ios::binary | std::ios::trunc);
    if (!out.is_open()) return false;
    out.write(reinterpret_cast<const char*>(state.Buffer()), static_cast<std::streamsize>(state.Length()));
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Saved state -> %s (%u bytes)", statePath.c_str(), state.Length());
    return out.good();
}

bool FlipCoreEngine::LoadState(const std::string& statePath) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return false;
    std::ifstream in(statePath, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return false;
    std::streamsize sz = in.tellg();
    if (sz <= 0) return false;
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> buf(static_cast<size_t>(sz));
    if (!in.read(reinterpret_cast<char*>(buf.data()), sz)) return false;

    melonDS::Savestate state(buf.data(), static_cast<melonDS::u32>(buf.size()), false);
    bool ok = nds_->DoSavestate(&state);
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Load state %s: %s", statePath.c_str(), ok ? "OK" : "FAILED");
    return ok;
}

bool FlipCoreEngine::SaveStateToMemory(std::vector<uint8_t>& outBytes) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_) return false;
    melonDS::Savestate state;
    if (!nds_->DoSavestate(&state) || state.Length() == 0) return false;
    const auto* ptr = static_cast<const uint8_t*>(state.Buffer());
    outBytes.assign(ptr, ptr + state.Length());
    return true;
}

bool FlipCoreEngine::LoadStateFromMemory(const uint8_t* data, size_t size) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!nds_ || !data || size == 0) return false;
    std::vector<uint8_t> copy(data, data + size);
    melonDS::Savestate state(copy.data(), static_cast<melonDS::u32>(copy.size()), false);
    return nds_->DoSavestate(&state);
}

void FlipCoreEngine::OnCoreStop(int) {
    running_.store(false, std::memory_order_release);
}

void FlipCoreEngine::OnSaveWrite(const uint8_t* data, uint32_t len, uint32_t, uint32_t) {
    if (savePath_.empty() || !data || len == 0) return;
    std::ofstream out(savePath_, std::ios::binary | std::ios::trunc);
    if (out.is_open()) {
        out.write(reinterpret_cast<const char*>(data), static_cast<std::streamsize>(len));
    }
}

void FlipCoreEngine::OnRumbleStart(uint32_t durationMs) {
    const int ms = static_cast<int>(std::clamp<uint32_t>(durationMs > 0 ? durationMs : 45u, 15u, 400u));
    pendingRumbleMs_.store(ms, std::memory_order_relaxed);
}

void FlipCoreEngine::OnRumbleStop() {
    pendingRumbleMs_.store(0, std::memory_order_relaxed);
}

int FlipCoreEngine::PollRumbleMs() {
    return pendingRumbleMs_.exchange(0, std::memory_order_relaxed);
}

} // namespace flip
