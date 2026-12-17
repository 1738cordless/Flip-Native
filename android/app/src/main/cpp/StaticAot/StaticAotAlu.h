// Flip Native - Static AOT recompiler (Phase 6)
// Pure shifter-operand semantics shared by the runtime shift trampoline and
// the host differential tests. Mirrors the LSL/LSR/ASR/ROR/RRX macros in
// melonDS's ARMInterpreter_ALU.cpp (ARM data-processing shifted register
// operands and Thumb-1 shifts) exactly, including carry-out behavior.
#pragma once

#include <cstdint>

namespace flip::staticaot {

// Op encoding passed from generated code to StaticShiftHelper (w1):
//   bits 1:0  shift type (0 LSL, 1 LSR, 2 ASR, 3 ROR)
//   bit 4     amount comes from a register (low 8 bits are used, per ARM)
//   bit 5     write the shifter carry-out into CPSR.C (S-bit logical ops and
//             Thumb shifts only; arithmetic flag updates come from the adder)
constexpr uint32_t kShiftOpKindMask = 0x3u;
constexpr uint32_t kShiftOpByReg = 0x10u;
constexpr uint32_t kShiftOpUpdateCarry = 0x20u;

inline uint32_t Ror32Value(uint32_t value, uint32_t amount) {
    amount &= 31u;
    if (amount == 0u) return value;
    return (value >> amount) | (value << (32u - amount));
}

// Applies one ARM/Thumb shift operand. `value` is the register being shifted;
// `amount` is either the 5-bit immediate shift field (immediate form: LSR #0
// and ASR #0 mean shift by 32, ROR #0 means RRX using the incoming carry) or
// the raw shift-register value (masked to its low 8 bits). `cpsrIn` supplies
// the incoming C flag for RRX and for carry-preserving cases; `cpsrOut`
// receives C updated when kShiftOpUpdateCarry is set (other bits preserved).
inline uint32_t ApplyShiftOperand(uint32_t cpsrIn, uint32_t op, uint32_t value,
                                  uint32_t amount, uint32_t& cpsrOut) {
    const uint32_t type = op & kShiftOpKindMask;
    const bool byReg = (op & kShiftOpByReg) != 0u;
    const bool updateCarry = (op & kShiftOpUpdateCarry) != 0u;
    const bool oldC = ((cpsrIn >> 29) & 1u) != 0u;

    uint32_t x = value;
    bool newC = oldC;

    if (!byReg) {
        const uint32_t s = amount & 31u;
        switch (type) {
            case 0: // LSL #s (s == 0 leaves value and carry unchanged)
                if (s > 0u) {
                    newC = ((x >> (32u - s)) & 1u) != 0u;
                    x <<= s;
                }
                break;
            case 1: // LSR #s (s == 0 encodes LSR #32)
                if (s == 0u) {
                    newC = ((x >> 31) & 1u) != 0u;
                    x = 0u;
                } else {
                    newC = ((x >> (s - 1u)) & 1u) != 0u;
                    x >>= s;
                }
                break;
            case 2: // ASR #s (s == 0 encodes ASR #32)
                if (s == 0u) {
                    newC = ((x >> 31) & 1u) != 0u;
                    x = static_cast<uint32_t>(static_cast<int32_t>(x) >> 31);
                } else {
                    newC = ((x >> (s - 1u)) & 1u) != 0u;
                    x = static_cast<uint32_t>(static_cast<int32_t>(x) >> s);
                }
                break;
            default: // ROR #s (s == 0 encodes RRX)
                if (s == 0u) {
                    newC = (x & 1u) != 0u;
                    x = (x >> 1) | (oldC ? 0x80000000u : 0u);
                } else {
                    newC = ((x >> (s - 1u)) & 1u) != 0u;
                    x = Ror32Value(x, s);
                }
                break;
        }
    } else {
        const uint32_t s = amount & 0xFFu;
        switch (type) {
            case 0: // LSL by register
                if (s > 31u) {
                    newC = (s > 32u) ? false : ((x & 1u) != 0u);
                    x = 0u;
                } else if (s > 0u) {
                    newC = ((x >> (32u - s)) & 1u) != 0u;
                    x <<= s;
                }
                break;
            case 1: // LSR by register
                if (s > 31u) {
                    newC = (s > 32u) ? false : ((x >> 31) & 1u) != 0u;
                    x = 0u;
                } else if (s > 0u) {
                    newC = ((x >> (s - 1u)) & 1u) != 0u;
                    x >>= s;
                }
                break;
            case 2: // ASR by register
                if (s > 31u) {
                    newC = ((x >> 31) & 1u) != 0u;
                    x = static_cast<uint32_t>(static_cast<int32_t>(x) >> 31);
                } else if (s > 0u) {
                    newC = ((x >> (s - 1u)) & 1u) != 0u;
                    x = static_cast<uint32_t>(static_cast<int32_t>(x) >> s);
                }
                break;
            default: // ROR by register (amount 0: no shift, carry unchanged)
                if (s > 0u) {
                    newC = ((x >> ((s - 1u) & 31u)) & 1u) != 0u;
                }
                x = Ror32Value(x, s);
                break;
        }
    }

    cpsrOut = updateCarry ? ((cpsrIn & ~0x20000000u) | (newC ? 0x20000000u : 0u))
                          : cpsrIn;
    return x;
}

} // namespace flip::staticaot
