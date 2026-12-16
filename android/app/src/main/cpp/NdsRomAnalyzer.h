#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace flip {

struct NdsHeaderInfo {
    bool valid = false;
    std::string headerTitle;
    std::string gameCode;
    std::string makerCode;
    uint8_t unitCode = 0; // 0=NDS, 2=DSi-Enhanced, 3=DSi-Exclusive
    uint8_t romVersion = 0;
    uint16_t headerCrc16 = 0;
    uint32_t arm9Offset = 0;
    uint32_t arm9Entry = 0;
    uint32_t arm9RamAddr = 0;
    uint32_t arm9Size = 0;
    uint32_t arm7Offset = 0;
    uint32_t arm7Entry = 0;
    uint32_t arm7Size = 0;
    uint32_t bannerOffset = 0;
    uint64_t fileSize = 0;
    uint32_t aotBlockCount = 0;
};

struct BuildCompileResult {
    bool success = false;
    std::string errorMessage;
    std::string gameCode;
    uint32_t arm9BlockCount = 0;
    uint32_t arm7BlockCount = 0;
    uint32_t romCrc32 = 0;
    // Phase 4a static-codegen eligibility profile (reported in build_manifest.json; does not
    // alter the FLIPAOT3 binary layout or block records).
    uint32_t arm9StaticTotalBlocks = 0;
    uint32_t arm9StaticEligibleBlocks = 0;
    uint64_t arm9StaticEligibleBytes = 0;
    uint32_t arm7StaticTotalBlocks = 0;
    uint32_t arm7StaticEligibleBlocks = 0;
    uint64_t arm7StaticEligibleBytes = 0;
};

class NdsRomAnalyzer {
public:
    static NdsHeaderInfo ParseHeader(const std::string& romPath);
    // Decodes 32x32 NDS cartridge icon into ARGB8888 (1024 uint32_t entries)
    static bool ExtractIconARGB(const std::string& romPath, std::vector<uint32_t>& outPixels);
    // Scans ARM9/ARM7 code segments to build the AOT basic-block CFG
    // (aotScanner v4: Phase 3 decode-driven basic-block extraction; seeds come from
    // ARM B/BL/BLX(imm), Thumb-2 BL/BLX, prologue heuristics and the header entry addresses
    // ARM9EntryAddress/ARM7EntryAddress; blocks are discovered by a worklist CFG walk that
    // decodes ARM/Thumb-1/Thumb-2 instructions up to each block terminator or the 64-inst /
    // 256-byte cap; the encrypted secure-area prefix is skipped when arm9Offset is in
    // [0x4000, 0x8000)).
    // Phase 4a (aotScanner v4, no format change): while emitting each FLIPAOT3 block every
    // decoded instruction is checked against the first static-codegen subset (ARMv4T/ARMv5TE
    // and 16-bit Thumb-1); a block counts as statically eligible only when all its instructions
    // are eligible. Per-CPU totals are logged and written to build_manifest.json as
    // staticTotalBlocks / staticEligibleBlocks / staticEligibleBytes (plus per-CPU variants).
    // Writes a FLIPAOT3 aot_index.bin (magic 'FLIPAOT3', u32 version=3, arm9BlockCount,
    // arm7BlockCount, then per-CPU {u32 addr, u32 size, u32 flags} blocks sorted by addr)
    // and a Flip Native .fnbuild package into buildDir.
    static BuildCompileResult CompileNativeBuild(
        const std::string& romPath,
        const std::string& buildDir,
        const std::string& cleanTitle,
        const std::string& shaderProfileId,
        int safRomFd = -1,
        int safAotFd = -1,
        int safManifestFd = -1
    );
};

} // namespace flip
