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
    uint32_t bannerOffset = 0;
    uint64_t fileSize = 0;
};

class NdsRomAnalyzer {
public:
    static NdsHeaderInfo ParseHeader(const std::string& romPath);
    // Decodes 32x32 NDS cartridge icon into ARGB8888 (1024 uint32_t entries)
    static bool ExtractIconARGB(const std::string& romPath, std::vector<uint32_t>& outPixels);
};

} // namespace flip
