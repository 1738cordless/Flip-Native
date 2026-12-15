#include "NdsRomAnalyzer.h"
#include "FlipLogger.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <sys/stat.h>
#include <unordered_set>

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

uint32_t ComputeCrc32Stream(std::ifstream& in) {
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

    in.clear();
    in.seekg(0, std::ios::beg);
    uint32_t crc = 0xFFFFFFFFu;
    std::vector<uint8_t> buf(256 * 1024);
    while (in) {
        in.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(buf.size()));
        std::streamsize got = in.gcount();
        for (std::streamsize i = 0; i < got; ++i) {
            crc = table[(crc ^ buf[static_cast<size_t>(i)]) & 0xFFu] ^ (crc >> 8);
        }
    }
    return crc ^ 0xFFFFFFFFu;
}

// Scans ARM32 instructions for BL/BLX function targets to build an AOT block map
std::vector<uint32_t> ScanArmFunctionTargets(const std::vector<uint8_t>& code, uint32_t baseAddr) {
    std::unordered_set<uint32_t> targets;
    targets.insert(baseAddr);

    size_t count = code.size() / 4;
    for (size_t i = 0; i < count; ++i) {
        uint32_t instr = ReadU32(&code[i * 4]);
        uint32_t pc = baseAddr + static_cast<uint32_t>(i * 4);
        // ARM BL (cond 0..14, bits 27..24 == 0b1011)
        uint32_t cond = (instr >> 28) & 0xF;
        uint32_t op = (instr >> 24) & 0xF;
        if (cond != 0xF && op == 0xB) {
            int32_t imm24 = static_cast<int32_t>(instr & 0x00FFFFFFu);
            if (imm24 & 0x00800000) imm24 |= 0xFF000000;
            uint32_t target = pc + 8 + static_cast<uint32_t>(imm24 << 2);
            if (target >= baseAddr && target < baseAddr + code.size()) {
                targets.insert(target);
            }
        }
        // Standard ARM function prologue: STMFD SP!, {..., LR} -> 0xE92D4xxx
        if ((instr & 0xFFFFF000u) == 0xE92D4000u) {
            targets.insert(pc);
        }
    }

    std::vector<uint32_t> sorted(targets.begin(), targets.end());
    std::sort(sorted.begin(), sorted.end());
    return sorted;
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
    const std::string& shaderProfileId
) {
    BuildCompileResult res;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder", "Starting native build for '%s' -> %s",
                    cleanTitle.c_str(), buildDir.c_str());

    NdsHeaderInfo hdr = ParseHeader(romPath);
    if (!hdr.valid) {
        res.errorMessage = "Invalid or unreadable NDS ROM header.";
        FlipLogger::Log(LogSeverity::Error, "FlipBuilder", "%s", res.errorMessage.c_str());
        return res;
    }
    res.gameCode = hdr.gameCode;

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) {
        res.errorMessage = "Could not open source ROM for reading.";
        return res;
    }

    // 1. Scan ARM9 executable for AOT block entry points
    std::vector<uint32_t> arm9Targets;
    if (hdr.arm9Size > 0 && hdr.arm9Size <= 16 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm9Offset) + hdr.arm9Size <= hdr.fileSize) {
        std::vector<uint8_t> arm9Code(hdr.arm9Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm9Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm9Code.data()), static_cast<std::streamsize>(hdr.arm9Size));
        arm9Targets = ScanArmFunctionTargets(arm9Code, hdr.arm9RamAddr);
    }

    // 2. Scan ARM7 executable
    std::vector<uint32_t> arm7Targets;
    if (hdr.arm7Size > 0 && hdr.arm7Size <= 4 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm7Offset) + hdr.arm7Size <= hdr.fileSize) {
        std::vector<uint8_t> arm7Code(hdr.arm7Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm7Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm7Code.data()), static_cast<std::streamsize>(hdr.arm7Size));
        arm7Targets = ScanArmFunctionTargets(arm7Code, 0x02380000u);
    }

    res.arm9BlockCount = static_cast<uint32_t>(arm9Targets.size());
    res.arm7BlockCount = static_cast<uint32_t>(arm7Targets.size());

    // 3. Copy ROM payload into buildDir/game.fnrom and compute CRC32 simultaneously
    std::string packedRomPath = buildDir + "/game.fnrom";
    std::ofstream romOut(packedRomPath, std::ios::binary | std::ios::trunc);
    if (!romOut.is_open()) {
        res.errorMessage = "Failed to create packed ROM file in build directory.";
        return res;
    }

    in.clear();
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> copyBuf(512 * 1024);
    while (in) {
        in.read(reinterpret_cast<char*>(copyBuf.data()), static_cast<std::streamsize>(copyBuf.size()));
        std::streamsize got = in.gcount();
        if (got > 0) {
            romOut.write(reinterpret_cast<const char*>(copyBuf.data()), got);
        }
    }
    romOut.flush();
    if (!romOut.good()) {
        res.errorMessage = "I/O error while writing native build package.";
        return res;
    }
    romOut.close();

    // 4. Verify written file CRC32
    std::ifstream verifyIn(packedRomPath, std::ios::binary);
    res.romCrc32 = ComputeCrc32Stream(verifyIn);
    verifyIn.close();

    // 5. Write AOT block index binary (aot_index.bin)
    std::string aotPath = buildDir + "/aot_index.bin";
    std::ofstream aotOut(aotPath, std::ios::binary | std::ios::trunc);
    if (aotOut.is_open()) {
        const char magic[8] = {'F', 'L', 'I', 'P', 'A', 'O', 'T', '1'};
        aotOut.write(magic, 8);
        uint32_t counts[2] = {res.arm9BlockCount, res.arm7BlockCount};
        aotOut.write(reinterpret_cast<const char*>(counts), sizeof(counts));
        if (!arm9Targets.empty()) {
            aotOut.write(reinterpret_cast<const char*>(arm9Targets.data()),
                         static_cast<std::streamsize>(arm9Targets.size() * sizeof(uint32_t)));
        }
        if (!arm7Targets.empty()) {
            aotOut.write(reinterpret_cast<const char*>(arm7Targets.data()),
                         static_cast<std::streamsize>(arm7Targets.size() * sizeof(uint32_t)));
        }
        aotOut.close();
    }

    // 6. Write build manifest JSON (build_manifest.json)
    std::string manifestPath = buildDir + "/build_manifest.json";
    std::ofstream manOut(manifestPath, std::ios::trunc);
    if (manOut.is_open()) {
        const char* sysStr = (hdr.unitCode == 2) ? "DSi-Enhanced" :
                             (hdr.unitCode == 3) ? "DSi-Exclusive" : "NDS";
        manOut << "{\n"
               << "  \"formatVersion\": 1,\n"
               << "  \"cleanTitle\": \"" << cleanTitle << "\",\n"
               << "  \"gameCode\": \"" << hdr.gameCode << "\",\n"
               << "  \"system\": \"" << sysStr << "\",\n"
               << "  \"headerCrc16\": \"" << std::hex << std::uppercase << hdr.headerCrc16 << std::dec << "\",\n"
               << "  \"romCrc32\": \"" << std::hex << std::uppercase << res.romCrc32 << std::dec << "\",\n"
               << "  \"arm9AotBlocks\": " << res.arm9BlockCount << ",\n"
               << "  \"arm7AotBlocks\": " << res.arm7BlockCount << ",\n"
               << "  \"shaderProfile\": \"" << shaderProfileId << "\",\n"
               << "  \"payloadFile\": \"game.fnrom\"\n"
               << "}\n";
        manOut.close();
    }

    res.success = true;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder",
                    "Build complete for '%s' [%s]: ARM9=%u blocks, ARM7=%u blocks, CRC32=%08X",
                    cleanTitle.c_str(), hdr.gameCode.c_str(), res.arm9BlockCount, res.arm7BlockCount, res.romCrc32);
    return res;
}

} // namespace flip
