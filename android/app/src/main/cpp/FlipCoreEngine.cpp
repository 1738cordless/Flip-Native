#include "FlipCoreEngine.h"
#include "FlipLogger.h"
#include "StaticAot/StaticAotRuntime.h"

#include "Args.h"
#include "GPU.h"
#include "GPU_Soft.h"
#include "NDS.h"
#include "NDSCart.h"
#include "AREngine.h"
#include "ARMJIT.h"
#include "ARCodeFile.h"
#include "SPU.h"
#include "Savestate.h"

#include <cerrno>
#include <algorithm>
#include <chrono>
#include <atomic>
#include <unordered_set>
#include <cctype>
#include <cstring>
#include <fcntl.h>
#include <sstream>
#include <fstream>
#include <unistd.h>

namespace melonDS::Platform {
void SetFlipLocalDataDir(const std::string& dir);
void SetFlipMicBlow(bool active);
void SetFlipMicSource(int mode);
}

namespace flip {

namespace {

struct AotHintEntry {
    uint32_t addr = 0;
    uint32_t size = 0;
    uint32_t flags = 0; // 0 = ARM, 1 = Thumb
};

// Reads a FLIPAOT2 aot_index.bin from an open descriptor, or from a local file path.
// Returns false if no valid index is available. Never throws or reads unbounded data.
bool LoadAotIndex(int fd, const std::string& path, uint32_t& outArm9, uint32_t& outArm7,
                  std::vector<AotHintEntry>& outHints) {
    std::vector<uint8_t> blob;
    if (fd >= 0) {
        // Validate and read at most the maximum supported index size (8 + 12 + 65536*12).
        constexpr size_t kMaxHints = 65536;
        constexpr size_t kMaxBytes = 8 + 12 + kMaxHints * 12;
        uint8_t magic[8] = {0};
        ssize_t gotMagic = pread(fd, magic, sizeof(magic), 0);
        if (gotMagic != static_cast<ssize_t>(sizeof(magic))) return false;
        if (std::memcmp(magic, "FLIPAOT", 7) != 0 || (magic[7] != '2' && magic[7] != '3')) return false;
        uint32_t header[3] = {0, 0, 0};
        if (pread(fd, header, sizeof(header), 8) != static_cast<ssize_t>(sizeof(header))) return false;
        const uint32_t version = header[0];
        const uint32_t count9 = header[1];
        const uint32_t count7 = header[2];
        const uint32_t expectedVersion = (magic[7] == '3') ? 3u : 2u;
        if (version != expectedVersion || count9 > kMaxHints || count7 > kMaxHints || count9 + count7 > kMaxHints) return false;
        const size_t want = 20 + static_cast<size_t>(count9 + count7) * 12;
        if (want > kMaxBytes) return false;
        blob.resize(want);
        size_t total = 0;
        while (total < want) {
            ssize_t n = pread(fd, blob.data() + total, want - total, static_cast<off_t>(total));
            if (n < 0) {
                if (errno == EINTR) continue;
                // Some content providers do not support pread on every offset; fall back to sequential read.
                lseek(fd, 0, SEEK_SET);
                total = 0;
                while (total < want) {
                    ssize_t r = read(fd, blob.data() + total, want - total);
                    if (r < 0) {
                        if (errno == EINTR) continue;
                        return false;
                    }
                    if (r == 0) break;
                    total += static_cast<size_t>(r);
                }
                break;
            }
            if (n == 0) break;
            total += static_cast<size_t>(n);
        }
        if (total != want) return false;
    } else if (!path.empty()) {
        std::ifstream in(path, std::ios::binary | std::ios::ate);
        if (!in.is_open()) return false;
        std::streamsize sz = in.tellg();
        if (sz < 20 || sz > static_cast<std::streamsize>(8 + 12 + 65536 * 12)) return false;
        in.seekg(0, std::ios::beg);
        blob.resize(static_cast<size_t>(sz));
        if (!in.read(reinterpret_cast<char*>(blob.data()), sz)) return false;
    } else {
        return false;
    }

    auto rd32 = [&](size_t off) -> uint32_t {
        return static_cast<uint32_t>(blob[off]) |
               (static_cast<uint32_t>(blob[off + 1]) << 8) |
               (static_cast<uint32_t>(blob[off + 2]) << 16) |
               (static_cast<uint32_t>(blob[off + 3]) << 24);
    };
    if (blob.size() < 20 || std::memcmp(blob.data(), "FLIPAOT", 7) != 0 || (blob[7] != '2' && blob[7] != '3')) return false;
    const uint32_t version = rd32(8);
    const uint32_t count9 = rd32(12);
    const uint32_t count7 = rd32(16);
    const uint32_t expectedVersion = (blob[7] == '3') ? 3u : 2u;
    if (version != expectedVersion || count9 > 65536 || count7 > 65536 || count9 + count7 > 65536) return false;
    if (blob.size() != 20 + static_cast<size_t>(count9 + count7) * 12) return false;
    outArm9 = count9;
    outArm7 = count7;
    outHints.clear();
    outHints.reserve(count9 + count7);
    size_t off = 20;
    for (uint32_t i = 0; i < count9 + count7; ++i, off += 12) {
        AotHintEntry h{};
        h.addr = rd32(off);
        h.size = rd32(off + 4);
        h.flags = rd32(off + 8);
        outHints.push_back(h);
    }
    return true;
}

// AOT hint registry for runtime coverage measurement.
std::unordered_set<uint64_t> gAotHintKeys;
bool gAotCoverageActive = false;
int gAotRegisteredHints = 0;

// Validates FLIPAOT2 hints against the cartridge's ARM9/ARM7 load ranges and registers them
// for runtime coverage accounting. Returns the number of valid hints registered.
int RegisterAotHints(melonDS::NDS& nds, const std::vector<AotHintEntry>& hints,
                     uint32_t count9, uint32_t count7) {
    gAotHintKeys.clear();
    gAotCoverageActive = false;
    gAotRegisteredHints = 0;
    auto* cart = nds.GetNDSCart();
    if (!cart) return 0;
    const auto& hdr = cart->GetHeader();
    auto inRange = [](uint32_t addr, uint32_t base, uint32_t size) -> bool {
        if (size == 0 || base > 0xFFFFFFFFu - size) return false;
        return addr >= base && addr < base + size;
    };
    int registered = 0;
    const size_t total = std::min<size_t>(hints.size(), static_cast<size_t>(count9) + count7);
    for (size_t i = 0; i < total; ++i) {
        const auto& h = hints[i];
        if (h.flags > 1u) continue;
        const bool arm9 = i < count9;
        const uint32_t base = arm9 ? hdr.ARM9RAMAddress : hdr.ARM7RAMAddress;
        const uint32_t size = arm9 ? hdr.ARM9Size : hdr.ARM7Size;
        const uint32_t align = h.flags == 1u ? 2u : 4u;
        if ((h.addr & (align - 1u)) != 0 || !inRange(h.addr, base, size)) continue;
        gAotHintKeys.insert((static_cast<uint64_t>(arm9 ? 0u : 1u) << 32) | h.addr);
        registered++;
    }
    gAotRegisteredHints = registered;
    gAotCoverageActive = true;
    return registered;
}

void LogAotCoverageFromJitCache(const melonDS::NDS& nds) {
#ifdef JIT_ENABLED
    if (!gAotCoverageActive) return;
    uint64_t total = 0, hinted = 0;
    auto scan = [&](const auto& cache, int cpuNum) {
        for (const auto& entry : cache) {
            total++;
            const uint64_t key = (static_cast<uint64_t>(static_cast<uint32_t>(cpuNum)) << 32) | entry.first;
            if (gAotHintKeys.find(key) != gAotHintKeys.end()) hinted++;
        }
    };
    scan(nds.JIT.JitBlocks9, 0);
    scan(nds.JIT.JitBlocks7, 1);
    const double pct = total > 0 ? (100.0 * static_cast<double>(hinted) / static_cast<double>(total)) : 0.0;
    FlipLogger::Log(LogSeverity::Info, "FlipCore",
                    "AOT coverage at exit: %llu of %llu cached JIT blocks were hinted (%.1f%%)",
                    static_cast<unsigned long long>(hinted), static_cast<unsigned long long>(total), pct);
    gAotCoverageActive = false;
    gAotHintKeys.clear();
#else
    (void)nds;
#endif
}

std::string AotIndexPathForBuild(const std::string& romPath) {
    if (romPath.empty() || romPath == "game.nds") return {};
    const auto slash = romPath.find_last_of("/\\");
    if (slash == std::string::npos) return {};
    return romPath.substr(0, slash + 1) + "aot_index.bin";
}

} // namespace

namespace {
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
        std::string hex;
        for (char ch : line) {
            if (std::isxdigit(static_cast<unsigned char>(ch))) hex.push_back(ch);
            else if (!hex.empty() && (ch == ' ' || ch == '\t')) continue;
        }
        // Accept only pure code lines (8 or 16 hex digits, optionally 0x-prefixed)
        std::string trimmed = line;
        size_t a = trimmed.find_first_not_of(" \t");
        if (a == std::string::npos) { flush(); continue; }
        trimmed = trimmed.substr(a);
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

bool FlipCoreEngine::LoadAndStart(const CoreLaunchConfig& config) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (nds_) {
        nds_->Stop();
        nds_.reset();
    }
    running_.store(false);

    melonDS::Platform::SetFlipLocalDataDir(config.dataDir);
    savePath_ = config.savePath;

    const bool fromFd = config.romFd >= 0;
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "Loading ROM: %s (JIT=%d, block=%d, threaded3D=%d, safFd=%d)",
                    fromFd ? "selected-builds-folder/game.fnrom" : config.romPath.c_str(),
                    config.jitEnabled ? 1 : 0, config.jitMaxBlockSize,
                    config.threaded3D ? 1 : 0, config.romFd);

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
                    continue;
                }
            } else {
                got = read(config.romFd, romBuffer.get() + total, wanted - total);
            }
            if (got < 0) {
                if (errno == EINTR) continue;
                FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed to read ROM from SAF descriptor (%s)", strerror(errno));
                return false;
            }
            if (got == 0) break;
            total += static_cast<size_t>(got);
        }
        if (total != wanted) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Short read from SAF ROM descriptor (%zu of %zu bytes)", total, wanted);
            return false;
        }
        FlipLogger::Log(LogSeverity::Info, "FlipCore",
                        "Native build payload streamed directly from the selected Builds folder (%lld bytes)",
                        static_cast<long long>(wanted));
    } else {
        std::ifstream romFile(config.romPath, std::ios::binary | std::ios::ate);
        if (!romFile.is_open()) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed to open ROM file: %s", config.romPath.c_str());
            return false;
        }
        // Validate precompiled native build metadata when booting a local build package
        {
            std::string buildDir;
            const auto slashPos = config.romPath.find_last_of("/\\");
            if (slashPos != std::string::npos) buildDir = config.romPath.substr(0, slashPos);
            if (!buildDir.empty()) {
                std::ifstream aotIn(buildDir + "/aot_index.bin", std::ios::binary);
                if (aotIn.is_open()) {
                    char magic[8] = {0};
                    aotIn.read(magic, 8);
                    if (aotIn.gcount() == 8 && std::memcmp(magic, "FLIPAOT", 7) == 0) {
                        uint32_t version = 0, a9 = 0, a7 = 0;
                        if (magic[7] == '2') {
                            aotIn.read(reinterpret_cast<char*>(&version), 4);
                            aotIn.read(reinterpret_cast<char*>(&a9), 4);
                            aotIn.read(reinterpret_cast<char*>(&a7), 4);
                        } else {
                            aotIn.read(reinterpret_cast<char*>(&a9), 4);
                            aotIn.read(reinterpret_cast<char*>(&a7), 4);
                            version = 1;
                        }
                        FlipLogger::Log(LogSeverity::Info, "FlipCore",
                                        "Native build package detected: AOT index v%u (ARM9=%u blocks, ARM7=%u blocks)",
                                        version, a9, a7);
                    }
                } else if (config.romPath.size() >= 6 &&
                           config.romPath.compare(config.romPath.size() - 6, 6, ".fnrom") == 0) {
                    FlipLogger::Log(LogSeverity::Warn, "FlipCore",
                                    "Build payload has no aot_index.bin; booting with runtime JIT only");
                }
            }
        }

        romSize = romFile.tellg();
        if (romSize <= 512) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "ROM file too small (%lld bytes)", static_cast<long long>(romSize));
            return false;
        }
        romFile.seekg(0, std::ios::beg);

        romBuffer = std::make_unique<melonDS::u8[]>(static_cast<size_t>(romSize));
        if (!romFile.read(reinterpret_cast<char*>(romBuffer.get()), romSize)) {
            FlipLogger::Log(LogSeverity::Error, "FlipCore", "Failed to read ROM bytes");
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
        FlipLogger::Log(LogSeverity::Error, "FlipCore", "NDSCart::ParseROM failed for %s",
                        fromFd ? "selected-builds-folder/game.fnrom" : config.romPath.c_str());
        return false;
    }

    melonDS::NDSArgs args;
    if (config.jitEnabled) {
        melonDS::JITArgs jit;
        jit.MaxBlockSize = static_cast<unsigned>(config.jitMaxBlockSize);
        jit.BranchOptimizations = config.jitBranchOpt;
        jit.LiteralOptimizations = config.jitLiteralOpt;
        jit.FastMemory = config.jitFastMemory;
        args.JIT = jit;
    } else {
        args.JIT = std::nullopt;
    }

    args.OutputSampleRate = 48000.0;
    switch (config.audioInterpolation) {
        case 1: args.Interpolation = melonDS::AudioInterpolation::Linear; break;
        case 2: args.Interpolation = melonDS::AudioInterpolation::Cosine; break;
        case 3: args.Interpolation = melonDS::AudioInterpolation::Cubic; break;
        default: args.Interpolation = melonDS::AudioInterpolation::None; break;
    }

    // Configure Flip Native DS Firmware player identity (replaces default upstream nickname)
    std::string nick = config.playerName.empty() ? "Player" : config.playerName;
    if (nick.size() > 10) nick.resize(10);
    for (auto& ud : args.Firmware.GetUserData()) {
        memset(ud.Nickname, 0, sizeof(ud.Nickname));
        for (size_t i = 0; i < nick.size(); ++i) {
            ud.Nickname[i] = static_cast<char16_t>(static_cast<unsigned char>(nick[i]));
        }
        ud.NameLength = static_cast<melonDS::u16>(nick.size());
        ud.FavoriteColor = 4; // Sky Blue
        ud.UpdateChecksum();
    }
    args.Firmware.UpdateChecksums();

    // Construct NDS with default SoftwareRenderer, then configure threading cleanly
    args.Renderer = nullptr;
    nds_ = std::make_unique<melonDS::NDS>(std::move(args), this);
    melonDS::RendererSettings rSettings{};
    rSettings.ScaleFactor = 1;
    rSettings.Threaded = config.threaded3D;
    rSettings.HiresCoordinates = false;
    rSettings.BetterPolygons = false;
    nds_->GetRenderer().SetRenderSettings(rSettings);

    nds_->SetNDSCart(std::move(cart));
    nds_->Reset();
    // Pass a clean .nds title to direct boot (build payloads live in game.fnrom files;
    // homebrew/DLDI boot paths expect an .nds name, retail carts ignore this string).
    std::string bootName = config.romPath;
    const auto lastSlash = bootName.find_last_of("/\\");
    if (lastSlash != std::string::npos) bootName = bootName.substr(lastSlash + 1);
    if (fromFd || (bootName.size() >= 6 && bootName.compare(bootName.size() - 6, 6, ".fnrom") == 0)) {
        bootName = "game.nds";
    }
    melonDS::Platform::SetFlipMicSource(config.micSource);
    nds_->AREngine.Cheats = ParseActionReplayCheats(config.cheatText, config.cheatsEnabled);
    if (!nds_->AREngine.Cheats.empty()) {
        FlipLogger::Log(LogSeverity::Info, "FlipCore", "Loaded %zu Action Replay cheat(s), enabled=%d",
                        nds_->AREngine.Cheats.size(), config.cheatsEnabled ? 1 : 0);
    }
    nds_->SetupDirectBoot(bootName);

    // If this is a Flip Native build launch, validate the build's AOT hint index and register it
    // for runtime coverage accounting. No blocks are executed ahead of time (CompileBlock can trace
    // side effects); Normal runtime JIT compiles blocks on demand and reports how many were hinted.
    {
        uint32_t aotCount9 = 0, aotCount7 = 0;
        std::vector<AotHintEntry> hints;
        bool loaded = false;
        if (config.aotFd >= 0) {
            loaded = LoadAotIndex(config.aotFd, {}, aotCount9, aotCount7, hints);
            if (!loaded) {
                FlipLogger::Log(LogSeverity::Warn, "FlipCore", "AOT index descriptor could not be parsed; using runtime JIT only");
            }
        } else {
            const std::string aotPath = AotIndexPathForBuild(config.romPath);
            if (!aotPath.empty()) {
                loaded = LoadAotIndex(-1, aotPath, aotCount9, aotCount7, hints);
            }
        }
        if (loaded) {
            const int registered = RegisterAotHints(*nds_, hints, aotCount9, aotCount7);
            FlipLogger::Log(LogSeverity::Info, "FlipCore",
                            "AOT index loaded: source=%s ARM9=%u ARM7=%u, validHints=%d (runtime coverage tracking enabled, execution stays on ARM64 JIT)",
                            config.aotFd >= 0 ? "Builds-folder-FD" : "build-package-dir",
                            aotCount9, aotCount7, registered);
        } else {
            FlipLogger::Log(LogSeverity::Info, "FlipCore", "No AOT hint index for this launch; runtime JIT only");
        }
    }

    nds_->Start();

    running_.store(true, std::memory_order_release);
    FlipLogger::Log(LogSeverity::Info, "FlipCore", "DS core booted successfully (DirectBoot + FreeBIOS + ARM64 JIT=%d)",
                    nds_->IsJITEnabled() ? 1 : 0);
    return true;
}

std::vector<int> FlipCoreEngine::GetAotCoverage() {
    std::lock_guard<std::mutex> lock(mutex_);
    int total = 0, hinted = 0, registered = gAotRegisteredHints;
#ifdef JIT_ENABLED
    if (nds_) {
        auto scan = [&](const auto& cache, int cpuNum) {
            for (const auto& entry : cache) {
                total++;
                const uint64_t key = (static_cast<uint64_t>(static_cast<uint32_t>(cpuNum)) << 32) | entry.first;
                if (gAotHintKeys.find(key) != gAotHintKeys.end()) hinted++;
            }
        };
        scan(nds_->JIT.JitBlocks9, 0);
        scan(nds_->JIT.JitBlocks7, 1);
    }
#endif
    return {hinted, total, registered};
}

void FlipCoreEngine::Stop() {
    std::lock_guard<std::mutex> lock(mutex_);
    running_.store(false, std::memory_order_release);
    if (nds_) {
        LogAotCoverageFromJitCache(*nds_);
        nds_->Stop();
        nds_.reset();
        FlipLogger::Log(LogSeverity::Info, "FlipCore", "DS core stopped cleanly");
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
                memcpy(outTop256x192, topPtr, kBytes);
            }
            if (botPtr && outBottom256x192) {
                memcpy(outBottom256x192, botPtr, kBytes);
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
        if (x < 0) x = 0;
        if (x > 255) x = 255;
        if (y < 0) y = 0;
        if (y > 191) y = 191;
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

void FlipCoreEngine::ApplyCheats(const std::string& cheatText, bool enabled) {
    std::lock_guard<std::mutex> lock(mutex_);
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

void FlipCoreEngine::OnCoreStop(int reason) {
    running_.store(false, std::memory_order_release);
}

void FlipCoreEngine::OnSaveWrite(const uint8_t* data, uint32_t len, uint32_t, uint32_t) {
    if (savePath_.empty() || !data || len == 0) return;
    std::ofstream out(savePath_, std::ios::binary | std::ios::trunc);
    if (out.is_open()) {
        out.write(reinterpret_cast<const char*>(data), static_cast<std::streamsize>(len));
    }
}

void SetStaticAotEnabled(bool enabled) {
    staticaot::SetStaticAotEnabled(enabled);
    FlipLogger::Log(LogSeverity::Info, "StaticAot", "Static AOT core %s",
                    enabled ? "ENABLED" : "DISABLED");
}

} // namespace flip
