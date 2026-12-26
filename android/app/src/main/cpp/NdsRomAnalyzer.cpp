#include "NdsRomAnalyzer.h"

#include <cstring>
#include <fstream>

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

} // namespace

NdsHeaderInfo NdsRomAnalyzer::ParseHeader(const std::string& romPath) {
    NdsHeaderInfo info{};
    std::ifstream in(romPath, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return info;

    std::streamsize fileSize = in.tellg();
    if (fileSize < 0x160) return info;
    info.fileSize = static_cast<uint64_t>(fileSize);

    in.seekg(0, std::ios::beg);
    uint8_t hdr[0x160] = {0};
    if (!in.read(reinterpret_cast<char*>(hdr), sizeof(hdr))) return info;

    char titleBuf[13] = {0};
    std::memcpy(titleBuf, hdr, 12);
    info.headerTitle = std::string(titleBuf);

    char codeBuf[5] = {0};
    std::memcpy(codeBuf, hdr + 0x0C, 4);
    info.gameCode = std::string(codeBuf);

    char makerBuf[3] = {0};
    std::memcpy(makerBuf, hdr + 0x10, 2);
    info.makerCode = std::string(makerBuf);

    info.unitCode = hdr[0x12];
    info.romVersion = hdr[0x1E];
    info.bannerOffset = ReadU32(hdr + 0x68);
    info.headerCrc16 = ReadU16(hdr + 0x15E);
    info.valid = true;
    return info;
}

bool NdsRomAnalyzer::ExtractIconARGB(const std::string& romPath, std::vector<uint32_t>& outPixels) {
    NdsHeaderInfo hdr = ParseHeader(romPath);
    if (!hdr.valid || hdr.bannerOffset == 0 || hdr.bannerOffset + 0x240 > hdr.fileSize) {
        return false;
    }

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) return false;

    in.seekg(static_cast<std::streamoff>(hdr.bannerOffset + 0x20), std::ios::beg);
    uint8_t tileData[512];
    uint16_t paletteRaw[16];
    if (!in.read(reinterpret_cast<char*>(tileData), sizeof(tileData))) return false;
    if (!in.read(reinterpret_cast<char*>(paletteRaw), sizeof(paletteRaw))) return false;

    uint32_t palette[16];
    palette[0] = 0x00000000u;
    for (int i = 1; i < 16; ++i) {
        uint16_t c = paletteRaw[i];
        uint32_t r = ((c & 0x1Fu) * 255u) / 31u;
        uint32_t g = (((c >> 5) & 0x1Fu) * 255u) / 31u;
        uint32_t b = (((c >> 10) & 0x1Fu) * 255u) / 31u;
        palette[i] = 0xFF000000u | (r << 16) | (g << 8) | b;
    }

    outPixels.assign(32 * 32, 0u);
    for (int ty = 0; ty < 4; ++ty) {
        for (int tx = 0; tx < 4; ++tx) {
            const uint8_t* tile = tileData + (ty * 4 + tx) * 32;
            for (int py = 0; py < 8; ++py) {
                for (int px = 0; px < 8; px += 2) {
                    uint8_t byteVal = tile[py * 4 + (px / 2)];
                    int gx = tx * 8 + px;
                    int gy = ty * 8 + py;
                    outPixels[gy * 32 + gx] = palette[byteVal & 0x0Fu];
                    outPixels[gy * 32 + gx + 1] = palette[(byteVal >> 4) & 0x0Fu];
                }
            }
        }
    }
    return true;
}

} // namespace flip
