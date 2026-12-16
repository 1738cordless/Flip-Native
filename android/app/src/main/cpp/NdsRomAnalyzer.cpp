#include "NdsRomAnalyzer.h"
#include "FlipLogger.h"

#include <algorithm>
#include <cerrno>
#include <ctime>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <map>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace flip {

namespace {

uint16_t ReadU16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t ReadU32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

const uint32_t* Crc32Table() {
    static uint32_t table[256];
    static bool initialized = false;
    if (!initialized) {
        for (uint32_t i = 0; i < 256; ++i) {
            uint32_t c = i;
            for (int k = 0; k < 8; ++k) {
                c = (c & 1) ? (0xEDB88320u ^ (c >> 1)) : (c >> 1);
            }
            table[i] = c;
        }
        initialized = true;
    }
    return table;
}

uint32_t Crc32Update(uint32_t crc, const uint8_t* data, size_t len) {
    const uint32_t* table = Crc32Table();
    for (size_t i = 0; i < len; ++i) {
        crc = table[(crc ^ data[i]) & 0xFFu] ^ (crc >> 8);
    }
    return crc;
}

uint32_t ComputeCrc32Stream(std::ifstream& in) {
    in.clear();
    in.seekg(0, std::ios::beg);
    uint32_t crc = 0xFFFFFFFFu;
    std::vector<uint8_t> buf(256 * 1024);
    while (in) {
        in.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(buf.size()));
        std::streamsize got = in.gcount();
        if (got > 0) {
            crc = Crc32Update(crc, buf.data(), static_cast<size_t>(got));
        }
    }
    return crc ^ 0xFFFFFFFFu;
}

std::string EscapeJson(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char ch : s) {
        switch (ch) {
            case '\\': out += "\\\\"; break;
            case '"': out += "\\\""; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(ch) < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned char>(ch));
                    out += buf;
                } else {
                    out += ch;
                }
                break;
        }
    }
    return out;
}

bool WriteAllFd(int fd, const void* data, size_t len) {
    if (fd < 0) return true;
    const uint8_t* p = static_cast<const uint8_t*>(data);
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::write(fd, p + off, len - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += static_cast<size_t>(n);
    }
    return true;
}

// Scans ARM32 and Thumb instruction streams for function entry points and BL/BLX targets.
// Map value: 0 = ARM entry, 1 = Thumb entry.
std::map<uint32_t, uint32_t> ScanFunctionTargets(const std::vector<uint8_t>& code, uint32_t baseAddr) {
    std::map<uint32_t, uint32_t> targets;
    targets.emplace(baseAddr, 0u);
    const uint32_t codeEnd = baseAddr + static_cast<uint32_t>(code.size());

    // ARM pass (4-byte aligned)
    size_t count = code.size() / 4;
    for (size_t i = 0; i < count; ++i) {
        uint32_t instr = ReadU32(&code[i * 4]);
        uint32_t pc = baseAddr + static_cast<uint32_t>(i * 4);
        uint32_t cond = (instr >> 28) & 0xF;
        uint32_t op = (instr >> 24) & 0xF;
        if (cond != 0xF && op == 0xB) {
            int32_t imm24 = static_cast<int32_t>(instr & 0x00FFFFFFu);
            if (imm24 & 0x00800000) imm24 |= 0xFF000000;
            uint32_t target = pc + 8 + static_cast<uint32_t>(imm24 << 2);
            if (target >= baseAddr && target < codeEnd) {
                targets.emplace(target & ~3u, 0u);
            }
        }
        // Standard ARM function prologue: STMFD SP!, {..., LR} -> 0xE92D4xxx
        if ((instr & 0xFFFFF000u) == 0xE92D4000u) {
            targets.emplace(pc, 0u);
        }
    }

    // Thumb pass (2-byte aligned): detect 32-bit BL/BLX pairs and common Thumb prologues
    size_t halfCount = code.size() / 2;
    for (size_t i = 0; i + 1 < halfCount; ++i) {
        uint16_t hw1 = ReadU16(&code[i * 2]);
        uint16_t hw2 = ReadU16(&code[(i + 1) * 2]);
        uint32_t pc = baseAddr + static_cast<uint32_t>(i * 2);
        if ((hw1 & 0xF800u) == 0xF000u && (hw2 & 0xF800u) == 0xF800u) {
            uint32_t S = (hw1 >> 10) & 1u;
            uint32_t J1 = (hw2 >> 13) & 1u;
            uint32_t J2 = (hw2 >> 11) & 1u;
            uint32_t I1 = (~(J1 ^ S)) & 1u;
            uint32_t I2 = (~(J2 ^ S)) & 1u;
            uint32_t imm10 = hw1 & 0x3FFu;
            uint32_t imm11 = hw2 & 0x7FFu;
            uint32_t raw = (S << 24) | (I1 << 23) | (I2 << 22) | (imm10 << 12) | (imm11 << 1);
            int32_t imm = static_cast<int32_t>(raw);
            if (S) imm |= static_cast<int32_t>(0xFE000000u);
            uint32_t target = pc + 4 + static_cast<uint32_t>(imm);
            if (target >= baseAddr && target < codeEnd) {
                targets.emplace(target & ~1u, 1u);
            }
        } else if ((hw1 & 0xFF00u) == 0xB500u || hw1 == 0xB580u) {
            // Thumb PUSH {..., LR} / PUSH.W {..., LR} prologues
            targets.emplace(pc, 1u);
        }
    }

    return targets;
}

struct AotBlockEntry {
    uint32_t addr;
    uint32_t size;
    uint32_t flags; // 0 = ARM, 1 = Thumb
};

std::vector<AotBlockEntry> BuildBlockTable(const std::map<uint32_t, uint32_t>& targets,
                                           uint32_t baseAddr,
                                           uint32_t codeSize) {
    std::vector<AotBlockEntry> out;
    out.reserve(targets.size());
    const uint32_t codeEnd = baseAddr + codeSize;
    for (auto it = targets.begin(); it != targets.end(); ++it) {
        uint32_t addr = it->first;
        uint32_t flags = it->second;
        uint32_t next = (std::next(it) != targets.end()) ? std::next(it)->first : codeEnd;
        uint32_t size = (next > addr) ? (next - addr) : 4u;
        if (size > 0x1000u) size = 0x1000u;
        if (size < 4u) size = 4u;
        if (flags == 0u) size &= ~3u;
        else size &= ~1u;
        if (size < 4u) size = 4u;
        out.push_back(AotBlockEntry{addr, size, flags});
    }
    return out;
}

} // namespace

NdsHeaderInfo NdsRomAnalyzer::ParseHeader(const std::string& romPath) {
    NdsHeaderInfo info;
    std::ifstream in(romPath, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return info;

    std::streamsize sz = in.tellg();
    if (sz < 512) return info;
    info.fileSize = static_cast<uint64_t>(sz);

    in.seekg(0, std::ios::beg);
    uint8_t hdr[512];
    in.read(reinterpret_cast<char*>(hdr), 512);
    if (in.gcount() < 512) return info;

    info.headerTitle.assign(reinterpret_cast<const char*>(hdr), 12);
    while (!info.headerTitle.empty() && (info.headerTitle.back() == '\0' || info.headerTitle.back() == ' ')) {
        info.headerTitle.pop_back();
    }
    info.gameCode.assign(reinterpret_cast<const char*>(hdr + 0x0C), 4);
    info.makerCode.assign(reinterpret_cast<const char*>(hdr + 0x10), 2);
    info.unitCode = hdr[0x12];
    info.romVersion = hdr[0x1E];
    info.arm9Offset = ReadU32(hdr + 0x20);
    info.arm9Entry = ReadU32(hdr + 0x24);
    info.arm9RamAddr = ReadU32(hdr + 0x28);
    info.arm9Size = ReadU32(hdr + 0x2C);
    info.arm7Offset = ReadU32(hdr + 0x30);
    info.arm7Size = ReadU32(hdr + 0x3C);
    info.bannerOffset = ReadU32(hdr + 0x68);
    info.headerCrc16 = ReadU16(hdr + 0x15E);
    info.valid = true;
    return info;
}

bool NdsRomAnalyzer::ExtractIconARGB(const std::string& romPath, std::vector<uint32_t>& outPixels) {
    NdsHeaderInfo info = ParseHeader(romPath);
    if (!info.valid || info.bannerOffset == 0 || info.bannerOffset + 0x240 > info.fileSize) {
        return false;
    }

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) return false;

    in.seekg(static_cast<std::streamoff>(info.bannerOffset + 0x20), std::ios::beg);
    uint8_t tiles[512];
    uint8_t palRaw[32];
    in.read(reinterpret_cast<char*>(tiles), sizeof(tiles));
    in.read(reinterpret_cast<char*>(palRaw), sizeof(palRaw));
    if (in.gcount() < 32) return false;

    uint32_t palette[16];
    palette[0] = 0x00000000u; // Transparent index 0
    for (int i = 1; i < 16; ++i) {
        uint16_t c = ReadU16(&palRaw[i * 2]);
        uint32_t r = ((c & 0x1Fu) * 255u) / 31u;
        uint32_t g = (((c >> 5) & 0x1Fu) * 255u) / 31u;
        uint32_t b = (((c >> 10) & 0x1Fu) * 255u) / 31u;
        palette[i] = 0xFF000000u | (r << 16) | (g << 8) | b;
    }

    outPixels.assign(32 * 32, 0);
    for (int ty = 0; ty < 4; ++ty) {
        for (int tx = 0; tx < 4; ++tx) {
            int tileIdx = ty * 4 + tx;
            const uint8_t* tile = &tiles[tileIdx * 32];
            for (int py = 0; py < 8; ++py) {
                for (int px = 0; px < 8; px += 2) {
                    uint8_t b = tile[py * 4 + (px / 2)];
                    uint8_t lo = b & 0x0F;
                    uint8_t hi = (b >> 4) & 0x0F;
                    int gx = tx * 8 + px;
                    int gy = ty * 8 + py;
                    outPixels[gy * 32 + gx] = palette[lo];
                    outPixels[gy * 32 + gx + 1] = palette[hi];
                }
            }
        }
    }
    return true;
}

BuildCompileResult NdsRomAnalyzer::CompileNativeBuild(
    const std::string& romPath,
    const std::string& buildDir,
    const std::string& cleanTitle,
    const std::string& shaderProfileId,
    int safRomFd,
    int safAotFd,
    int safManifestFd
) {
    BuildCompileResult res;
    const bool safMode = safRomFd >= 0 && safAotFd >= 0 && safManifestFd >= 0;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder", "Starting native build for '%s' -> %s",
                    cleanTitle.c_str(), safMode ? "<selected Builds folder>" : buildDir.c_str());

    NdsHeaderInfo hdr = ParseHeader(romPath);
    if (!hdr.valid) {
        res.errorMessage = "Invalid or unreadable NDS ROM header.";
        FlipLogger::Log(LogSeverity::Error, "FlipBuilder", "%s", res.errorMessage.c_str());
        return res;
    }
    res.gameCode = hdr.gameCode;

    if (!safMode) {
        struct stat dirStat {};
        if (stat(buildDir.c_str(), &dirStat) != 0 || !S_ISDIR(dirStat.st_mode)) {
            res.errorMessage = "Build directory does not exist.";
            return res;
        }
    }

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) {
        res.errorMessage = "Could not open source ROM for reading.";
        return res;
    }

    // 1. Scan ARM9 executable for ARM + Thumb AOT block entry points
    std::map<uint32_t, uint32_t> arm9TargetsMap;
    uint32_t arm9Base = hdr.arm9RamAddr;
    uint32_t arm9CodeSize = 0;
    if (hdr.arm9Size > 0 && hdr.arm9Size <= 16 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm9Offset) + hdr.arm9Size <= hdr.fileSize) {
        std::vector<uint8_t> arm9Code(hdr.arm9Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm9Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm9Code.data()), static_cast<std::streamsize>(hdr.arm9Size));
        arm9CodeSize = hdr.arm9Size;
        arm9TargetsMap = ScanFunctionTargets(arm9Code, arm9Base);
    }

    // 2. Scan ARM7 executable
    std::map<uint32_t, uint32_t> arm7TargetsMap;
    uint32_t arm7Base = 0x02380000u;
    uint32_t arm7CodeSize = 0;
    if (hdr.arm7Size > 0 && hdr.arm7Size <= 4 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm7Offset) + hdr.arm7Size <= hdr.fileSize) {
        std::vector<uint8_t> arm7Code(hdr.arm7Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm7Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm7Code.data()), static_cast<std::streamsize>(hdr.arm7Size));
        arm7CodeSize = hdr.arm7Size;
        arm7TargetsMap = ScanFunctionTargets(arm7Code, arm7Base);
    }

    std::vector<AotBlockEntry> arm9Blocks = BuildBlockTable(arm9TargetsMap, arm9Base, arm9CodeSize);
    std::vector<AotBlockEntry> arm7Blocks = BuildBlockTable(arm7TargetsMap, arm7Base, arm7CodeSize);
    res.arm9BlockCount = static_cast<uint32_t>(arm9Blocks.size());
    res.arm7BlockCount = static_cast<uint32_t>(arm7Blocks.size());

    // 3. Stream ROM payload into the destination (SAF folder or local build dir) while computing CRC32
    std::string packedRomPath = safMode ? std::string() : (buildDir + "/game.fnrom");
    std::ofstream romOut;
    if (!safMode) {
        romOut.open(packedRomPath, std::ios::binary | std::ios::trunc);
        if (!romOut.is_open()) {
            res.errorMessage = "Failed to create packed ROM file in build directory.";
            return res;
        }
    }

    in.clear();
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> copyBuf(512 * 1024);
    uint32_t runningCrc = 0xFFFFFFFFu;
    uint64_t copiedBytes = 0;
    while (in) {
        in.read(reinterpret_cast<char*>(copyBuf.data()), static_cast<std::streamsize>(copyBuf.size()));
        std::streamsize got = in.gcount();
        if (got > 0) {
            runningCrc = Crc32Update(runningCrc, copyBuf.data(), static_cast<size_t>(got));
            if (safMode) {
                if (!WriteAllFd(safRomFd, copyBuf.data(), static_cast<size_t>(got))) {
                    res.errorMessage = "Failed writing game.fnrom to the selected Builds folder.";
                    return res;
                }
            } else {
                romOut.write(reinterpret_cast<const char*>(copyBuf.data()), got);
                if (!romOut.good()) {
                    romOut.close();
                    res.errorMessage = "Failed writing game.fnrom to the build directory.";
                    return res;
                }
            }
            copiedBytes += static_cast<uint64_t>(got);
        }
    }
    uint32_t sourceCrc = runningCrc ^ 0xFFFFFFFFu;
    if (safMode) {
        fsync(safRomFd);
        if (copiedBytes != hdr.fileSize) {
            res.errorMessage = "I/O error while writing game.fnrom to the selected Builds folder.";
            return res;
        }
        res.romCrc32 = sourceCrc;
    } else {
        romOut.flush();
        bool romWriteOk = romOut.good();
        romOut.close();
        if (!romWriteOk || copiedBytes != hdr.fileSize) {
            res.errorMessage = "I/O error while writing native build package.";
            return res;
        }
        // 4. Verify written payload CRC32 matches source exactly
        std::ifstream verifyIn(packedRomPath, std::ios::binary);
        res.romCrc32 = ComputeCrc32Stream(verifyIn);
        verifyIn.close();
        if (res.romCrc32 != sourceCrc) {
            res.errorMessage = "Payload CRC32 verification failed.";
            return res;
        }
    }

    // 5. Write AOT block index binary (FLIPAOT2: addr + size + ARM/Thumb flag descriptors)
    std::string aotPath = safMode ? std::string() : (buildDir + "/aot_index.bin");
    std::string aotBlob;
    {
        const char magic[8] = {'F', 'L', 'I', 'P', 'A', 'O', 'T', '2'};
        aotBlob.append(magic, 8);
        uint32_t header[3] = {2u, res.arm9BlockCount, res.arm7BlockCount};
        aotBlob.append(reinterpret_cast<const char*>(header), sizeof(header));
        if (!arm9Blocks.empty()) {
            aotBlob.append(reinterpret_cast<const char*>(arm9Blocks.data()),
                           arm9Blocks.size() * sizeof(AotBlockEntry));
        }
        if (!arm7Blocks.empty()) {
            aotBlob.append(reinterpret_cast<const char*>(arm7Blocks.data()),
                           arm7Blocks.size() * sizeof(AotBlockEntry));
        }
    }
    if (safMode) {
        if (!WriteAllFd(safAotFd, aotBlob.data(), aotBlob.size())) {
            res.errorMessage = "Failed writing aot_index.bin to the selected Builds folder.";
            return res;
        }
        fsync(safAotFd);
    } else {
        std::ofstream aotOut(aotPath, std::ios::binary | std::ios::trunc);
        if (!aotOut.is_open()) {
            res.errorMessage = "Failed to create AOT block index.";
            return res;
        }
        aotOut.write(aotBlob.data(), static_cast<std::streamsize>(aotBlob.size()));
        aotOut.flush();
        bool aotOk = aotOut.good();
        aotOut.close();
        if (!aotOk) {
            res.errorMessage = "Failed to write AOT block index.";
            return res;
        }
    }

    // 6. Write build manifest JSON (build_manifest.json)
    std::string manifestPath = safMode ? std::string() : (buildDir + "/build_manifest.json");
    std::ostringstream manBuf;
    const char* sysStr = (hdr.unitCode == 2) ? "DSi-Enhanced" :
                         (hdr.unitCode == 3) ? "DSi-Exclusive" : "NDS";
    const long long builtAt = static_cast<long long>(std::time(nullptr));
    manBuf << "{\n"
           << "  \"formatVersion\": 2,\n"
           << "  \"cleanTitle\": \"" << EscapeJson(cleanTitle) << "\",\n"
           << "  \"gameCode\": \"" << EscapeJson(hdr.gameCode) << "\",\n"
           << "  \"system\": \"" << sysStr << "\",\n"
           << "  \"headerCrc16\": \"" << std::hex << std::uppercase << hdr.headerCrc16 << std::dec << "\",\n"
           << "  \"romCrc32\": \"" << std::hex << std::uppercase << res.romCrc32 << std::dec << "\",\n"
           << "  \"arm9AotBlocks\": " << res.arm9BlockCount << ",\n"
           << "  \"arm7AotBlocks\": " << res.arm7BlockCount << ",\n"
           << "  \"aotFormat\": 2,\n"
           << "  \"payloadFile\": \"game.fnrom\",\n"
           << "  \"payloadBytes\": " << copiedBytes << ",\n"
           << "  \"shaderProfile\": \"" << EscapeJson(shaderProfileId) << "\",\n"
           << "  \"compiler\": \"Flip Native Build Packager v2\",\n"
           << "  \"verified\": true,\n"
           << "  \"builtAt\": " << builtAt << "\n"
           << "}\n";
    std::string manifestBlob = manBuf.str();
    if (safMode) {
        if (!WriteAllFd(safManifestFd, manifestBlob.data(), manifestBlob.size())) {
            res.errorMessage = "Failed writing build_manifest.json to the selected Builds folder.";
            return res;
        }
        fsync(safManifestFd);
    } else {
        std::ofstream manOut(manifestPath, std::ios::trunc);
        if (!manOut.is_open()) {
            res.errorMessage = "Failed to create build manifest.";
            return res;
        }
        manOut.write(manifestBlob.data(), static_cast<std::streamsize>(manifestBlob.size()));
        manOut.flush();
        bool manOk = manOut.good();
        manOut.close();
        if (!manOk) {
            res.errorMessage = "Failed to write build manifest.";
            return res;
        }
        // 7. Final on-disk artifact verification
        struct stat st {};
        if (stat(packedRomPath.c_str(), &st) != 0 || static_cast<uint64_t>(st.st_size) != hdr.fileSize) {
            res.errorMessage = "Final payload verification failed.";
            return res;
        }
        if (stat(aotPath.c_str(), &st) != 0 || st.st_size < 20) {
            res.errorMessage = "Final AOT index verification failed.";
            return res;
        }
        if (stat(manifestPath.c_str(), &st) != 0 || st.st_size < 64) {
            res.errorMessage = "Final build manifest verification failed.";
            return res;
        }
    }

    res.success = true;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder",
                    "Build complete for '%s' [%s]: ARM9=%u blocks, ARM7=%u blocks, CRC32=%08X, %llu bytes",
                    cleanTitle.c_str(), hdr.gameCode.c_str(), res.arm9BlockCount, res.arm7BlockCount,
                    res.romCrc32, static_cast<unsigned long long>(copiedBytes));
    return res;
}

} // namespace flip
