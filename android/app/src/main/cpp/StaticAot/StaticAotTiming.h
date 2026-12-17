// Flip Native - Static AOT cycle-accounting helpers (Phase 7).
//
// Pure, dependency-free timing math shared by the Android runtime trampolines
// (StaticAotRuntime.cpp) and the host Unicorn tests (via tests/static_aot_bridge.cpp).
// Kept in lock-step with melonDS's ARMv5 (ARM9) / ARMv4 (ARM7) AddCycles_*
// implementations in third_party/melonDS/src/ARM.h, ARM.cpp and CP15.cpp.
#pragma once

#include <cstdint>

namespace flip::staticaot {

// Variable internal-cycle kinds used by ARM7 multiply instructions.
enum class StaticArm7MulKind : uint32_t {
    Mul = 0, Mla = 1, LongUnsigned = 2, LongSigned = 3, ThumbMul = 4,
};

// ARM7 multiply internal cycle tables (A_MUL/A_MLA/A_UMULL/A_UMLAL/A_SMULL/
// A_SMLAL and T_MUL_REG). `value` is Rs for the ARM forms and the old Rd value
// (a) for T_MUL_REG.
inline int32_t Arm7MulInternalCycles(StaticArm7MulKind kind, uint32_t value) {
    switch (kind) {
        case StaticArm7MulKind::Mul:
            if ((value & 0xFFFFFF00u) == 0u || (value & 0xFFFFFF00u) == 0xFFFFFF00u) return 1;
            if ((value & 0xFFFF0000u) == 0u || (value & 0xFFFF0000u) == 0xFFFF0000u) return 2;
            if ((value & 0xFF000000u) == 0u || (value & 0xFF000000u) == 0xFF000000u) return 3;
            return 4;
        case StaticArm7MulKind::Mla:
        case StaticArm7MulKind::LongSigned:
            if ((value & 0xFFFFFF00u) == 0u || (value & 0xFFFFFF00u) == 0xFFFFFF00u) return 2;
            if ((value & 0xFFFF0000u) == 0u || (value & 0xFFFF0000u) == 0xFFFF0000u) return 3;
            if ((value & 0xFF000000u) == 0u || (value & 0xFF000000u) == 0xFF000000u) return 4;
            return 5;
        case StaticArm7MulKind::LongUnsigned:
            if ((value & 0xFFFFFF00u) == 0u) return 2;
            if ((value & 0xFFFF0000u) == 0u) return 3;
            if ((value & 0xFF000000u) == 0u) return 4;
            return 5;
        case StaticArm7MulKind::ThumbMul:
            if (value & 0xFF000000u) return 4;
            if (value & 0x00FF0000u) return 3;
            if (value & 0x0000FF00u) return 2;
            return 1;
    }
    return 1;
}

// ARM9 per-instruction code-side fetch cost, mirroring what melonDS's
// prefetch CodeRead32() would leave in cpu->CodeCycles for the instruction at
// `instrAddr`:
//   - second halfword of a Thumb word (instrAddr & 2): 0, no fetch
//   - fetch address below ITCMSize: 1
//   - cached memory hax (RegionCodeCycles == 0xFF): 3 when the prefetch address
//     is 32-byte aligned, otherwise 1 (prefetch branch == false)
//   - otherwise the live RegionCodeCycles value.
inline int32_t Arm9CodeFetchCycles(int32_t regionCodeCycles, uint32_t itcmSize,
                                   uint32_t instrAddr, bool thumb) {
    if (thumb && (instrAddr & 2u)) return 0;
    const uint32_t fetchAddr = instrAddr + (thumb ? 4u : 8u);
    if (fetchAddr < itcmSize) return 1;
    if (regionCodeCycles == 0xFF) return (fetchAddr & 0x1Fu) ? 1 : 3;
    return regionCodeCycles;
}

inline int32_t Max32(int32_t a, int32_t b) { return a > b ? a : b; }

// ARMv5 ARMv5::AddCycles_CDI / AddCycles_CD body (identical in ARM.h).
inline int32_t Arm9DataCycles(int32_t numC, int32_t numD) {
    return Max32(numC + numD - 6, Max32(numC, numD));
}

// ARMv4 ARMv4::AddCycles_CDI (isLoad = true) / AddCycles_CD (isLoad = false).
// codeRegion/dataRegion are the region bytes (address >> 24).
inline int32_t Arm7DataCycles(int32_t numC, int32_t numD, uint8_t codeRegion,
                              uint8_t dataRegion, bool isLoad) {
    const bool dataMain = dataRegion == 0x02;
    const bool codeMain = codeRegion == 0x02;
    if (dataMain) {
        if (codeMain) return numC + numD;
        if (isLoad) {
            const int32_t nC = numC + 1;
            return Max32(nC + numD - 3, Max32(nC, numD));
        }
        return Max32(numC + numD - 3, Max32(numC, numD));
    }
    if (codeMain) {
        if (!isLoad) return Max32(numC + numD - 3, Max32(numC, numD));
        const int32_t nD = numD + 1;
        return Max32(numC + nD - 3, Max32(numC, nD));
    }
    return isLoad ? (numC + numD + 1) : (numC + numD);
}

} // namespace flip::staticaot
