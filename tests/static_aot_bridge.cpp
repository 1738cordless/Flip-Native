#include <cstdint>
#include <cstring>
#include "StaticAot/StaticAotCodegen.h"
#include "StaticAot/StaticAotRuntime.h"
#include "StaticAot/StaticAotAlu.h"
#include "StaticAot/StaticAotTiming.h"

extern "C" {

int aot_compile(const uint8_t* bytes, uint32_t size, uint32_t addr, int thumb,
                uint8_t* out, uint32_t cap, uint32_t* outSize,
                uint32_t* consumed, uint32_t* instrs, uint32_t* memoryOps) {
    const auto block = thumb ? flip::staticaot::CompileBlockThumb(bytes, size, addr, 0)
                             : flip::staticaot::CompileBlockArm(bytes, size, addr, 0);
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

int aot_compile_cpu(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr, int thumb,
                    uint32_t cpuNum, uint8_t* out, uint32_t cap, uint32_t* outSize,
                    uint32_t* consumed, uint32_t* instrs, uint32_t* memoryOps) {
    const auto block = thumb
        ? flip::staticaot::CompileBlockThumb(bytes, maxBytes, guestAddr, cpuNum)
        : flip::staticaot::CompileBlockArm(bytes, maxBytes, guestAddr, cpuNum);
    *outSize = 0;
    *consumed = block.bytesConsumed;
    *instrs = block.instrCount;
    *memoryOps = block.memoryOpCount;
    if (!block.supported) return 0;
    if (block.code.size() > cap) return -2;
    std::memcpy(out, block.code.data(), block.code.size());
    *outSize = static_cast<uint32_t>(block.code.size());
    return 1;
}

int aot_compile_arm(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                    uint8_t* outCode, uint32_t outCap, uint32_t* outCodeSize,
                    uint32_t* outBytesConsumed, uint32_t* outInstrCount) {
    uint32_t memOps = 0;
    return aot_compile_cpu(bytes, maxBytes, guestAddr, 0, 0, outCode, outCap, outCodeSize,
                           outBytesConsumed, outInstrCount, &memOps);
}

int aot_compile_thumb(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                      uint8_t* outCode, uint32_t outCap, uint32_t* outCodeSize,
                      uint32_t* outBytesConsumed, uint32_t* outInstrCount) {
    uint32_t memOps = 0;
    return aot_compile_cpu(bytes, maxBytes, guestAddr, 1, 0, outCode, outCap, outCodeSize,
                           outBytesConsumed, outInstrCount, &memOps);
}

uint32_t aot_state_size() {
    return static_cast<uint32_t>(sizeof(flip::staticaot::StaticCpuState));
}

// Direct access to the runtime shifter semantics used by the shift trampoline,
// so the host test harness can exercise the real C++ code from Python.
uint32_t aot_shift_operand(uint32_t cpsrIn, uint32_t op, uint32_t value, uint32_t amount,
                           uint32_t* cpsrOut) {
    uint32_t outCpsr = cpsrIn;
    const uint32_t r = flip::staticaot::ApplyShiftOperand(cpsrIn, op, value, amount, outCpsr);
    *cpsrOut = outCpsr;
    return r;
}

int32_t aot_arm7_mul_internal(uint32_t kind, uint32_t value) {
    return flip::staticaot::Arm7MulInternalCycles(
        static_cast<flip::staticaot::StaticArm7MulKind>(kind), value);
}

int32_t aot_arm9_code_fetch(int32_t regionCodeCycles, uint32_t itcmSize,
                            uint32_t instrAddr, int thumb) {
    return flip::staticaot::Arm9CodeFetchCycles(regionCodeCycles, itcmSize,
                                                instrAddr, thumb != 0);
}

int32_t aot_arm9_data_cycles(int32_t numC, int32_t numD) {
    return flip::staticaot::Arm9DataCycles(numC, numD);
}

int32_t aot_arm7_data_cycles(int32_t numC, int32_t numD, uint32_t codeRegion,
                             uint32_t dataRegion, int isLoad) {
    return flip::staticaot::Arm7DataCycles(numC, numD,
                                           static_cast<uint8_t>(codeRegion),
                                           static_cast<uint8_t>(dataRegion),
                                           isLoad != 0);
}

} // extern "C"
