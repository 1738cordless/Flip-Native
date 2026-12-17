#include <cstdint>
#include <cstring>
#include "StaticAot/StaticAotCodegen.h"

extern "C" int aot_compile(const uint8_t* bytes, uint32_t size, uint32_t addr, int thumb,
                           uint8_t* out, uint32_t cap, uint32_t* outSize,
                           uint32_t* consumed, uint32_t* instrs, uint32_t* memoryOps) {
    const auto block = thumb ? flip::staticaot::CompileBlockThumb(bytes, size, addr)
                             : flip::staticaot::CompileBlockArm(bytes, size, addr);
    *outSize = 0;
    *consumed = block.bytesConsumed;
    *instrs = block.instrCount;
    *memoryOps = block.memoryOpCount;
    if (!block.supported) return 0;
    if (block.code.size() > cap) return -1;
    std::memcpy(out, block.code.data(), block.code.size());
    *outSize = static_cast<uint32_t>(block.code.size());
    return 1;
}
