// Flip Native - Static AOT recompiler (Phase 6)
// Conservative pure-AArch64 block codegen for the ARMv4T/ARMv5TE + Thumb-1
// subset. See StaticAotCodegen.h for the entry/exit convention and ABI.
//
// Every runtime-dependent guest operation goes through the documented
// StaticCpuState trampoline ABI:
//   MemoryHelper  (88)  - data-bus loads/stores and cycle completion
//   ShiftHelper   (96)  - register-shifted operands (LSL/LSR/ASR/ROR/RRX)
//   SpecialHelper (104) - SVC, MRS/MSR, MRC/MCR (CP15 / coprocessor)
// Unsupported encodings reject the whole block so the caller falls back to the
// existing ARM64 JIT.
#include "StaticAotCodegen.h"
#include "StaticAotRuntime.h"

#include "AArch64Emitter.h"
#include "ArmDecode.h"
#include "StaticAotAlu.h"

namespace flip::staticaot {
namespace {

constexpr uint32_t kOffR14 = 56;         // LR, byte offset in StaticCpuState
constexpr uint32_t kOffR15 = 60;         // PC, byte offset in StaticCpuState
constexpr uint32_t kOffCpsr = 64;
constexpr uint32_t kOffInstrCount = 76;
constexpr uint32_t kOffMemoryHelper = 88;
constexpr uint32_t kOffShiftHelper = 96;
constexpr uint32_t kOffSpecialHelper = 104;

constexpr uint32_t kMaxBlockInstrs = 32;
constexpr uint32_t kMaxBlockBytes = 128;
constexpr size_t kNoPatch = static_cast<size_t>(-1);

// x19 is callee-saved and owns the state pointer across runtime helper calls.
// w5..w12 are caller-saved scratch and must never hold live guest state across
// a helper call (the helper is compiled C++ and may clobber them).
constexpr uint32_t kState = 19;
constexpr uint32_t kW1 = 1;      // guest Rn / Rd
constexpr uint32_t kW2 = 2;      // guest operand (Rm or immediate)
constexpr uint32_t kW3 = 3;      // guest result
constexpr uint32_t kW4 = 4;      // scratch (CPSR during flag updates)
constexpr uint32_t kW5 = 5;      // scratch / condition flag bit
constexpr uint32_t kW6 = 6;      // scratch
constexpr uint32_t kW7 = 7;      // scratch
constexpr uint32_t kW8 = 8;      // scratch
constexpr uint32_t kW9 = 9;
constexpr uint32_t kW10 = 10;
constexpr uint32_t kW11 = 11;
constexpr uint32_t kW12 = 12;
constexpr uint32_t kHelper = 16;
constexpr uint32_t kWZR = 31;

// AArch64 condition codes (identical numeric values to ARM condition codes).
constexpr uint32_t kCondEq = 0;
constexpr uint32_t kCondNe = 1;
constexpr uint32_t kCondCs = 2;
constexpr uint32_t kCondCc = 3;
constexpr uint32_t kCondMi = 4;
constexpr uint32_t kCondPl = 5;
constexpr uint32_t kCondVs = 6;
constexpr uint32_t kCondVc = 7;
constexpr uint32_t kCondHi = 8;
constexpr uint32_t kCondLs = 9;
constexpr uint32_t kCondGe = 10;
constexpr uint32_t kCondLt = 11;
constexpr uint32_t kCondGt = 12;
constexpr uint32_t kCondLe = 13;

inline uint32_t ReadU32LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) | (static_cast<uint32_t>(p[3]) << 24);
}

inline uint32_t ReadU16LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8);
}

void EmitLoadGuestReg(AArch64Emitter& e, uint32_t guest, uint32_t host) {
    e.EmitLdr32Imm(host, kState, guest * 4u);
}

void EmitStoreGuestReg(AArch64Emitter& e, uint32_t guest, uint32_t host) {
    e.EmitStr32Imm(host, kState, guest * 4u);
}

void EmitMovImm32(AArch64Emitter& e, uint32_t rd, uint32_t value) {
    e.EmitMovz32(rd, static_cast<uint16_t>(value & 0xFFFFu), 0);
    const uint16_t hi = static_cast<uint16_t>((value >> 16) & 0xFFFFu);
    if (hi != 0) e.EmitMovk32(rd, hi, 16);
}

void EmitMovReg32(AArch64Emitter& e, uint32_t rd, uint32_t rm) {
    // ORR Wd, WZR, Wm
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, rd, kWZR, rm, false);
}

void EmitStoreR15(AArch64Emitter& e, uint32_t value) {
    EmitMovImm32(e, kW5, value);
    e.EmitStr32Imm(kW5, kState, kOffR15);
}

void EmitStoreR14(AArch64Emitter& e, uint32_t value) {
    EmitMovImm32(e, kW5, value);
    e.EmitStr32Imm(kW5, kState, kOffR14);
}

// Clear/set CPSR.T (bit 5) without touching any other CPSR bit.
void EmitClearTBit(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    EmitMovImm32(e, kW5, 0x20u);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Bic, kW4, kW4, kW5, false);
    e.EmitStr32Imm(kW4, kState, kOffCpsr);
}

void EmitSetTBit(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    EmitMovImm32(e, kW5, 0x20u);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    e.EmitStr32Imm(kW4, kState, kOffCpsr);
}

void EmitPrologue(AArch64Emitter& e) {
    e.Emit32(0xA9BF7BF3u); // STP X19, X30, [SP, #-16]!
    e.EmitAddImm(kState, 0, 0); // MOV X19, X0
}

void EmitEpilogue(AArch64Emitter& e, uint32_t totalInstr) {
    e.EmitLdr32Imm(kW5, kState, kOffInstrCount);
    e.EmitAddImm32(kW5, kW5, totalInstr);
    e.EmitStr32Imm(kW5, kState, kOffInstrCount);
    e.Emit32(0xA8C17BF3u); // LDP X19, X30, [SP], #16
    e.EmitRet(30);
}

void EmitMemoryCall(AArch64Emitter& e, StaticMemoryOp op, uint32_t addressReg,
                    uint32_t valueReg = kWZR) {
    e.EmitAddImm(0, kState, 0); // x0 = StaticCpuState*
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovReg32(e, 2, addressReg);
    EmitMovReg32(e, 3, valueReg);
    e.EmitLdrImm(kHelper, kState, kOffMemoryHelper);
    e.EmitBlr(kHelper);
}

// Calls the runtime shifter trampoline: w0 = state, w1 = shift op, w2 = value,
// w3 = amount (immediate or raw register). Result returns in w0.
void EmitShiftCall(AArch64Emitter& e, uint32_t shiftOp, uint32_t valueReg,
                   uint32_t amountReg) {
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, shiftOp);
    EmitMovReg32(e, 2, valueReg);
    EmitMovReg32(e, 3, amountReg);
    e.EmitLdrImm(kHelper, kState, kOffShiftHelper);
    e.EmitBlr(kHelper);
}

// Calls the runtime special-instruction trampoline: w0 = state, w1 = op,
// w2 = raw guest encoding, w3 = guest instruction address.
void EmitSpecialCall(AArch64Emitter& e, StaticSpecialOp op, uint32_t raw,
                     uint32_t pcAddr) {
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovImm32(e, 2, raw);
    EmitMovImm32(e, 3, pcAddr);
    e.EmitLdrImm(kHelper, kState, kOffSpecialHelper);
    e.EmitBlr(kHelper);
}

// Export AArch64 NZCV flags into the guest CPSR (preserving all other bits).
void EmitExportFlagsFromA64(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    e.EmitLslImm32(kW4, kW4, 4);
    e.EmitLsrImm32(kW4, kW4, 4); // clear N,Z,C,V
    // N
    e.EmitCset32(kW5, kCondMi);
    e.EmitLslImm32(kW5, kW5, 31);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    // Z
    e.EmitCset32(kW5, kCondEq);
    e.EmitLslImm32(kW5, kW5, 30);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    // C
    e.EmitCset32(kW5, kCondCs);
    e.EmitLslImm32(kW5, kW5, 29);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    // V
    e.EmitCset32(kW5, kCondVs);
    e.EmitLslImm32(kW5, kW5, 28);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    e.EmitStr32Imm(kW4, kState, kOffCpsr);
}

// Update guest CPSR for a logical guest instruction whose result is in kW3.
// carryOverride: -1 preserve old C, 0/1 force C (rotated immediate operand).
// V is always preserved, N/Z come from kW3.
void EmitLogicalFlags(AArch64Emitter& e, int carryOverride) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    e.EmitLslImm32(kW4, kW4, 2);
    e.EmitLsrImm32(kW4, kW4, 2); // clear N,Z; keep C,V
    if (carryOverride >= 0) {
        e.EmitLslImm32(kW4, kW4, 3);
        e.EmitLsrImm32(kW4, kW4, 3); // clear N,Z,C; keep V
        if (carryOverride != 0) {
            // C bit = 29 -> 0x20000000 = 0x2000 << 16
            e.EmitMovz32(kW5, 0x2000u, 16);
            e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
        }
    }
    // N from result bit 31
    e.EmitLsrImm32(kW5, kW3, 31);
    e.EmitLslImm32(kW5, kW5, 31);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    // Z from result == 0
    e.EmitSubImm32(kWZR, kW3, 0, true); // CMP W3, #0
    e.EmitCset32(kW5, kCondEq);
    e.EmitLslImm32(kW5, kW5, 30);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    e.EmitStr32Imm(kW4, kState, kOffCpsr);
}

// Update guest CPSR for a 64-bit long-multiply result (hi:lo in two W regs).
// N = bit 63 (hi bit 31), Z = full 64-bit result == 0, V preserved,
// C preserved on ARM9 or cleared on ARM7 (melonDS SetC(0) on ARM7).
void EmitLongMulFlags(AArch64Emitter& e, uint32_t hiReg, uint32_t loReg, bool clearC) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    e.EmitLslImm32(kW4, kW4, 2);
    e.EmitLsrImm32(kW4, kW4, 2); // clear N,Z; keep C,V
    if (clearC) {
        e.EmitLslImm32(kW4, kW4, 3);
        e.EmitLsrImm32(kW4, kW4, 3);
    }
    // N from hi bit 31
    e.EmitLsrImm32(kW5, hiReg, 31);
    e.EmitLslImm32(kW5, kW5, 31);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    // Z from (hi | lo) == 0
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW5, hiReg, loReg, false);
    e.EmitSubImm32(kWZR, kW5, 0, true);
    e.EmitCset32(kW5, kCondEq);
    e.EmitLslImm32(kW5, kW5, 30);
    e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW4, kW4, kW5, false);
    e.EmitStr32Imm(kW4, kState, kOffCpsr);
}

// Load the guest carry flag (CPSR bit 29) into the AArch64 C flag.
void EmitImportCarry(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    e.EmitLsrImm32(kW5, kW4, 29);
    e.EmitLslImm32(kW5, kW5, 31);
    e.EmitLsrImm32(kW5, kW5, 31); // bit0 = guest C
    // SUBS WZR, W5, #1 -> AArch64 C = (W5 >= 1) = guest C
    e.EmitSubImm32(kWZR, kW5, 1, true);
}

enum class AluKind : uint8_t {
    Add, Sub, Adc, Sbc, Rsb, Rsc, And, Orr, Eor, Bic, Mov, Mvn, Cmp, Cmn, Tst, Teq, Neg
};

struct AluSpec {
    AluKind kind = AluKind::Mov;
    bool isImm = false;
    uint32_t imm = 0;
    int carryOverride = -1; // logical ops: -1 preserve C, else 0/1 (rotated imm)
    uint32_t rn = 0;
    uint32_t rm = 0;
    uint32_t rd = 0;
    bool writeRd = false;
    bool writeFlags = false;
    // Shifted register operand (value = Rm shifted by shiftType).
    bool shifted = false;
    uint8_t shiftType = 0;
    bool shiftByReg = false;
    uint32_t rs = 0;
    uint32_t shiftImm = 0;
};

bool MapMnemonic(Mnemonic m, AluKind& out) {
    switch (m) {
        case Mnemonic::Add: out = AluKind::Add; return true;
        case Mnemonic::Sub: out = AluKind::Sub; return true;
        case Mnemonic::Adc: out = AluKind::Adc; return true;
        case Mnemonic::Sbc: out = AluKind::Sbc; return true;
        case Mnemonic::Rsb: out = AluKind::Rsb; return true;
        case Mnemonic::Rsc: out = AluKind::Rsc; return true;
        case Mnemonic::And: out = AluKind::And; return true;
        case Mnemonic::Orr: out = AluKind::Orr; return true;
        case Mnemonic::Eor: out = AluKind::Eor; return true;
        case Mnemonic::Bic: out = AluKind::Bic; return true;
        case Mnemonic::Mov: out = AluKind::Mov; return true;
        case Mnemonic::Mvn: out = AluKind::Mvn; return true;
        case Mnemonic::Cmp: out = AluKind::Cmp; return true;
        case Mnemonic::Cmn: out = AluKind::Cmn; return true;
        case Mnemonic::Tst: out = AluKind::Tst; return true;
        case Mnemonic::Teq: out = AluKind::Teq; return true;
        case Mnemonic::Neg: out = AluKind::Neg; return true;
        default: return false;
    }
}

bool IsLogicalKind(AluKind k) {
    switch (k) {
        case AluKind::And:
        case AluKind::Orr:
        case AluKind::Eor:
        case AluKind::Bic:
        case AluKind::Mov:
        case AluKind::Mvn:
        case AluKind::Tst:
        case AluKind::Teq:
            return true;
        default:
            return false;
    }
}

void EmitAlu(AArch64Emitter& e, const AluSpec& s) {
    using Op = AArch64Emitter::AluOp32;
    const bool usesRn = !(s.kind == AluKind::Mov || s.kind == AluKind::Mvn ||
                          s.kind == AluKind::Neg);
    const bool logical = IsLogicalKind(s.kind);

    // Operand 2 first (the shifter helper call may clobber w0-w3, so guest
    // register values are loaded only after it returns).
    if (s.isImm) {
        EmitMovImm32(e, kW2, s.imm);
    } else {
        EmitLoadGuestReg(e, s.rm, kW2);
        if (s.shifted) {
            uint32_t shiftOp = static_cast<uint32_t>(s.shiftType & 3u);
            if (s.shiftByReg) shiftOp |= kShiftOpByReg;
            if (s.writeFlags && logical) shiftOp |= kShiftOpUpdateCarry;
            if (s.shiftByReg) {
                EmitLoadGuestReg(e, s.rs, kW12);
                EmitShiftCall(e, shiftOp, kW2, kW12);
            } else {
                EmitMovImm32(e, kW12, s.shiftImm & 0x1Fu);
                EmitShiftCall(e, shiftOp, kW2, kW12);
            }
            EmitMovReg32(e, kW2, 0); // shifted operand in w0 -> w2
        }
    }
    if (usesRn) EmitLoadGuestReg(e, s.rn, kW1);

    switch (s.kind) {
        case AluKind::Add:
            e.EmitAluReg32(Op::Add, kW3, kW1, kW2, s.writeFlags);
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Sub:
            e.EmitAluReg32(Op::Sub, kW3, kW1, kW2, s.writeFlags);
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Rsb:
            e.EmitAluReg32(Op::Sub, kW3, kW2, kW1, s.writeFlags); // Op2 - Rn
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Adc:
            EmitImportCarry(e);
            e.EmitAluReg32(Op::Adc, kW3, kW1, kW2, s.writeFlags);
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Sbc:
            EmitImportCarry(e);
            e.EmitAluReg32(Op::Sbc, kW3, kW1, kW2, s.writeFlags);
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Rsc:
            EmitImportCarry(e);
            e.EmitAluReg32(Op::Sbc, kW3, kW2, kW1, s.writeFlags); // Op2 - Rn - !C
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Cmp:
            e.EmitAluReg32(Op::Sub, kWZR, kW1, kW2, true);
            EmitExportFlagsFromA64(e);
            break;
        case AluKind::Cmn:
            e.EmitAluReg32(Op::Add, kWZR, kW1, kW2, true);
            EmitExportFlagsFromA64(e);
            break;
        case AluKind::Neg:
            e.EmitAluReg32(Op::Sub, kW3, kWZR, kW2, s.writeFlags); // 0 - Op2
            if (s.writeFlags) EmitExportFlagsFromA64(e);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::And:
            e.EmitAluReg32(Op::And, kW3, kW1, kW2, false);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Tst:
            e.EmitAluReg32(Op::And, kW3, kW1, kW2, false);
            EmitLogicalFlags(e, s.carryOverride);
            break;
        case AluKind::Orr:
            e.EmitAluReg32(Op::Orr, kW3, kW1, kW2, false);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Eor:
            e.EmitAluReg32(Op::Eor, kW3, kW1, kW2, false);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Teq:
            e.EmitAluReg32(Op::Eor, kW3, kW1, kW2, false);
            EmitLogicalFlags(e, s.carryOverride);
            break;
        case AluKind::Bic:
            e.EmitAluReg32(Op::Bic, kW3, kW1, kW2, false);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Mov:
            EmitMovReg32(e, kW3, kW2);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
        case AluKind::Mvn:
            e.EmitAluReg32(Op::Orn, kW3, kWZR, kW2, false);
            if (s.writeFlags) EmitLogicalFlags(e, s.carryOverride);
            if (s.writeRd) EmitStoreGuestReg(e, s.rd, kW3);
            break;
    }
}

void EmitExtractBit(AArch64Emitter& e, uint32_t dst, uint32_t src, uint32_t bit) {
    e.EmitLsrImm32(dst, src, bit);
    e.EmitLslImm32(dst, dst, 31);
    e.EmitLsrImm32(dst, dst, 31);
}

// Evaluates a 4-bit ARM condition against guest CPSR into kW10 (0 or 1).
// Clobbers kW4..kW10.
void EmitCondEval(AArch64Emitter& e, uint32_t cond) {
    using Op = AArch64Emitter::AluOp32;
    if (cond == 0xE) {
        EmitMovImm32(e, kW10, 1u);
        return;
    }
    e.EmitLdr32Imm(kW4, kState, kOffCpsr);
    EmitExtractBit(e, kW5, kW4, 31); // N
    EmitExtractBit(e, kW6, kW4, 30); // Z
    EmitExtractBit(e, kW7, kW4, 29); // C
    EmitExtractBit(e, kW8, kW4, 28); // V
    e.EmitMovz32(kW9, 1);
    switch (cond) {
        case kCondEq: // Z
            EmitMovReg32(e, kW10, kW6);
            break;
        case kCondNe: // !Z
            e.EmitAluReg32(Op::Eor, kW10, kW6, kW9, false);
            break;
        case kCondCs: // HS: C
            EmitMovReg32(e, kW10, kW7);
            break;
        case kCondCc: // LO: !C
            e.EmitAluReg32(Op::Eor, kW10, kW7, kW9, false);
            break;
        case kCondMi: // N
            EmitMovReg32(e, kW10, kW5);
            break;
        case kCondPl: // !N
            e.EmitAluReg32(Op::Eor, kW10, kW5, kW9, false);
            break;
        case kCondVs: // V
            EmitMovReg32(e, kW10, kW8);
            break;
        case kCondVc: // !V
            e.EmitAluReg32(Op::Eor, kW10, kW8, kW9, false);
            break;
        case kCondHi: // C && !Z
            e.EmitAluReg32(Op::Bic, kW10, kW7, kW6, false);
            break;
        case kCondLs: // !(C && !Z)
            e.EmitAluReg32(Op::Bic, kW10, kW7, kW6, false);
            e.EmitAluReg32(Op::Eor, kW10, kW10, kW9, false);
            break;
        case kCondGe: // N == V
            e.EmitAluReg32(Op::Eor, kW10, kW5, kW8, false);
            e.EmitAluReg32(Op::Eor, kW10, kW10, kW9, false);
            break;
        case kCondLt: // N != V
            e.EmitAluReg32(Op::Eor, kW10, kW5, kW8, false);
            break;
        case kCondGt: // !Z && N == V
            e.EmitAluReg32(Op::Eor, kW10, kW5, kW8, false);
            e.EmitAluReg32(Op::Eor, kW10, kW10, kW9, false);
            e.EmitAluReg32(Op::Bic, kW10, kW10, kW6, false);
            break;
        case kCondLe: // Z || N != V
            e.EmitAluReg32(Op::Eor, kW10, kW5, kW8, false);
            e.EmitAluReg32(Op::Orr, kW10, kW10, kW6, false);
            break;
        default:
            e.EmitMovz32(kW10, 1);
            break;
    }
}

// dst = condBool ? a : b  (condBool must be 0 or 1). No register aliasing
// between dst, cond, a, b, t1, t2.
void EmitSelectFromBool(AArch64Emitter& e, uint32_t dst, uint32_t cond, uint32_t a, uint32_t b,
                        uint32_t t1, uint32_t t2) {
    using Op = AArch64Emitter::AluOp32;
    e.EmitAluReg32(Op::Eor, t1, a, b, false);         // diff = a ^ b
    e.EmitAluReg32(Op::Sub, t2, kWZR, cond, false);   // mask = 0 - cond
    e.EmitAluReg32(Op::And, t1, t1, t2, false);       // diff & mask
    e.EmitAluReg32(Op::Eor, dst, b, t1, false);       // b ^ (diff & mask)
}

// Predicated instruction guard. For cond != 0xE, evaluates the condition into
// kW10 and emits a conditional branch that skips the instruction body when the
// condition is false. Returns the branch placeholder offset (kNoPatch for
// unconditional encodings) for FinishCondGuard.
size_t EmitCondGuard(AArch64Emitter& e, uint32_t cond) {
    if (cond == 0xEu) return kNoPatch;
    EmitCondEval(e, cond);                 // kW10 = 0/1
    e.EmitSubImm32(kWZR, kW10, 0, true);   // CMP W10, #0 -> A64 Z = (cond == 0)
    return e.EmitBCondPlaceholder(kCondEq); // skip body when false
}

void FinishCondGuard(AArch64Emitter& e, size_t at) {
    if (at == kNoPatch) return;
    e.PatchBranch(at, static_cast<int32_t>(e.Offset() - at));
}

void EmitArmAlu(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw) {
    AluSpec s;
    MapMnemonic(d.mnemonic, s.kind);
    if (d.rn != 0xFF) s.rn = d.rn;
    if (d.rd != 0xFF) s.rd = d.rd;
    const bool isImm = (raw & 0x02000000u) != 0u;
    s.isImm = isImm;
    if (isImm) {
        s.imm = d.imm;
        const uint32_t rot = (raw >> 8) & 0xFu;
        if (rot != 0u) s.carryOverride = static_cast<int>((d.imm >> 31) & 1u);
    } else {
        s.rm = d.rm;
        if (d.shifted) {
            s.shifted = true;
            s.shiftType = d.shiftType;
            s.shiftByReg = d.shiftByReg;
            s.shiftImm = d.shiftAmount;
            if (d.shiftByReg) s.rs = d.rs;
        }
    }
    const bool testOp = d.mnemonic == Mnemonic::Cmp || d.mnemonic == Mnemonic::Cmn ||
                        d.mnemonic == Mnemonic::Tst || d.mnemonic == Mnemonic::Teq;
    s.writeRd = !testOp;
    s.writeFlags = testOp || ((raw & 0x00100000u) != 0u);
    EmitAlu(e, s);
}

// ARM data-processing write to PC with S = 0: melonDS's non-S R15-writing ALU
// ops call JumpTo(result & ~1), which always enters ARM state. Conditional
// forms select between the computed target and the fall-through address.
void EmitArmAluPc(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t addr,
                  uint32_t totalInstr) {
    AluSpec s;
    MapMnemonic(d.mnemonic, s.kind);
    if (d.rn != 0xFF) s.rn = d.rn;
    const bool isImm = (raw & 0x02000000u) != 0u;
    s.isImm = isImm;
    if (isImm) {
        s.imm = d.imm;
    } else {
        s.rm = d.rm;
        if (d.shifted) {
            s.shifted = true;
            s.shiftType = d.shiftType;
            s.shiftByReg = d.shiftByReg;
            s.shiftImm = d.shiftAmount;
            if (d.shiftByReg) s.rs = d.rs;
        }
    }
    // S = 0 enforced by the support gate: no register or flag writes, result
    // lands in kW3 (and the shifter helper never updates CPSR.C here).
    s.writeRd = false;
    s.writeFlags = false;
    EmitAlu(e, s);

    // ARM target: R15 = (result & ~3) + 4. Kept in kW11 because EmitCondEval
    // clobbers kW4..kW10.
    e.EmitLsrImm32(kW11, kW3, 2);
    e.EmitLslImm32(kW11, kW11, 2);
    e.EmitAddImm32(kW11, kW11, 4u);

    if (d.cond != 0xEu) {
        EmitCondEval(e, d.cond); // kW10 = taken (clobbers kW4..kW10, keeps kW11)
        EmitMovImm32(e, kW7, addr + 8u); // not taken: nextInstr + 4
        EmitSelectFromBool(e, kW8, kW10, kW11, kW7, kW6, kW12);
        e.EmitStr32Imm(kW8, kState, kOffR15);
    } else {
        e.EmitStr32Imm(kW11, kState, kOffR15);
    }
    EmitClearTBit(e);
    EmitEpilogue(e, totalInstr);
}

// MUL / MLA / UMULL / UMLAL / SMULL / SMLAL.
// S-bit flag semantics mirror melonDS: N,Z from the result; C preserved on
// ARM9 (cpuNum 0) and cleared on ARM7 (cpuNum 1); V preserved.
void EmitArmMul(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t cpuNum) {
    const bool setFlags = (raw & (1u << 20)) != 0u;
    if (!d.longMul) {
        EmitLoadGuestReg(e, d.rm, kW1);
        EmitLoadGuestReg(e, d.rs, kW2);
        if (d.accumulate) {
            EmitLoadGuestReg(e, d.rn, kW3);
            e.EmitMadd32(kW3, kW1, kW2, kW3); // MADD W3, W1, W2, W3
        } else {
            e.EmitMadd32(kW3, kW1, kW2, kWZR); // Rd = Rm * Rs
        }
        if (setFlags) EmitLogicalFlags(e, cpuNum == 1u ? 0 : -1);
        EmitStoreGuestReg(e, d.rd, kW3);
    } else {
        EmitLoadGuestReg(e, d.rm, kW1); // Wn
        EmitLoadGuestReg(e, d.rs, kW2); // Wm
        uint32_t accReg = kWZR;
        if (d.accumulate) {
            // Xa = RdHi:RdLo
            EmitLoadGuestReg(e, d.rn, kW4); // RdLo
            EmitLoadGuestReg(e, d.rd, kW5); // RdHi
            e.EmitOrrShifted64(kW4, kW4, kW5, 32);
            accReg = kW4;
        }
        if (d.signedMul) {
            e.EmitSmaddl64(kW6, kW1, kW2, accReg);
        } else {
            e.EmitUmaddl64(kW6, kW1, kW2, accReg);
        }
        e.EmitLsrImm64(kW7, kW6, 32); // hi word
        EmitStoreGuestReg(e, d.rn, kW6); // RdLo
        EmitStoreGuestReg(e, d.rd, kW7); // RdHi
        if (setFlags) EmitLongMulFlags(e, kW7, kW6, cpuNum == 1u);
    }
}

// MRS / MSR / MRC / MCR: executed by the runtime special helper using the raw
// guest encoding, so mode banking, SPSR selection and CP15 registers behave
// exactly like the melonDS interpreter paths.
void EmitArmSpecial(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t addr) {
    StaticSpecialOp op = StaticSpecialOp::Mrs;
    switch (d.mnemonic) {
        case Mnemonic::Mrs: op = StaticSpecialOp::Mrs; break;
        case Mnemonic::Msr: op = StaticSpecialOp::Msr; break;
        case Mnemonic::Mrc: op = StaticSpecialOp::Mrc; break;
        case Mnemonic::Mcr: op = StaticSpecialOp::Mcr; break;
        default: break;
    }
    EmitSpecialCall(e, op, raw, addr);
}

// MRC / MCR end the block: the helper returns non-zero when it raised the
// undefined-instruction exception (leaving R15 at the vector), otherwise
// execution falls through to the next instruction (R15 = addr + 8).
// Predicated forms that fail skip the helper and simply fall through.
void EmitArmCpTransfer(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw,
                       uint32_t addr, uint32_t totalInstr) {
    size_t skipBody = kNoPatch;
    if (d.cond != 0xEu) {
        EmitCondEval(e, d.cond);
        e.EmitSubImm32(kWZR, kW10, 0, true); // CMP W10, #0
        skipBody = e.EmitBCondPlaceholder(kCondEq);
    }
    EmitSpecialCall(e,
                    d.mnemonic == Mnemonic::Mrc ? StaticSpecialOp::Mrc : StaticSpecialOp::Mcr,
                    raw, addr);
    // w0 != 0 -> exception taken: keep the R15 written by the helper.
    e.EmitSubImm32(kWZR, 0, 0, true); // CMP W0, #0
    const size_t leavePc = e.EmitBCondPlaceholder(kCondNe);
    EmitStoreR15(e, addr + 8u);
    const size_t end = e.Offset();
    e.PatchBranch(leavePc, static_cast<int32_t>(end - leavePc));
    if (skipBody != kNoPatch) {
        e.PatchBranch(skipBody, static_cast<int32_t>(end - skipBody));
    }
    EmitEpilogue(e, totalInstr);
}

bool IsSingleMemory(Mnemonic m) {
    return m == Mnemonic::Ldr || m == Mnemonic::Str || m == Mnemonic::Ldrb ||
           m == Mnemonic::Strb || m == Mnemonic::Ldrh || m == Mnemonic::Strh;
}

bool IsLoadMemory(Mnemonic m) {
    return m == Mnemonic::Ldr || m == Mnemonic::Ldrb || m == Mnemonic::Ldrh ||
           m == Mnemonic::Ldm || m == Mnemonic::Pop;
}

StaticMemoryOp ReadOpFor(Mnemonic m, bool sequential = false) {
    if (m == Mnemonic::Ldrb) return StaticMemoryOp::Read8;
    if (m == Mnemonic::Ldrh) return StaticMemoryOp::Read16;
    return sequential ? StaticMemoryOp::Read32Sequential : StaticMemoryOp::Read32;
}

StaticMemoryOp WriteOpFor(Mnemonic m, bool sequential = false) {
    if (m == Mnemonic::Strb) return StaticMemoryOp::Write8;
    if (m == Mnemonic::Strh) return StaticMemoryOp::Write16;
    return sequential ? StaticMemoryOp::Write32Sequential : StaticMemoryOp::Write32;
}

void EmitAddSigned(AArch64Emitter& e, uint32_t dst, uint32_t base, int32_t offset) {
    EmitMovImm32(e, kW12, static_cast<uint32_t>(offset));
    e.EmitAluReg32(AArch64Emitter::AluOp32::Add, dst, base, kW12, false);
}

void EmitArmSingleMemory(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw,
                         uint32_t addr) {
    const bool load = IsLoadMemory(d.mnemonic);
    const bool pre = (raw & (1u << 24)) != 0;
    const bool writeback = !pre || (raw & (1u << 21)) != 0;
    const int32_t offset = static_cast<int32_t>(d.imm);

    if (d.rn == 15u) EmitMovImm32(e, kW1, addr + 8u);
    else EmitLoadGuestReg(e, d.rn, kW1);
    if (pre) EmitAddSigned(e, kW2, kW1, offset);
    else EmitMovReg32(e, kW2, kW1);

    if (load) {
        EmitMemoryCall(e, ReadOpFor(d.mnemonic), kW2);
        if (writeback) {
            EmitLoadGuestReg(e, d.rn, kW1);
            EmitAddSigned(e, kW2, kW1, offset);
            EmitStoreGuestReg(e, d.rn, kW2);
        }
        EmitStoreGuestReg(e, d.rd, 0);
        EmitMemoryCall(e, StaticMemoryOp::CompleteLoad, kWZR);
    } else {
        EmitLoadGuestReg(e, d.rd, kW3);
        EmitMemoryCall(e, WriteOpFor(d.mnemonic), kW2, kW3);
        if (writeback) {
            EmitLoadGuestReg(e, d.rn, kW1);
            EmitAddSigned(e, kW2, kW1, offset);
            EmitStoreGuestReg(e, d.rn, kW2);
        }
        EmitMemoryCall(e, StaticMemoryOp::CompleteStore, kWZR);
    }
}

uint32_t PopCount16(uint32_t value) {
    uint32_t count = 0;
    for (uint32_t i = 0; i < 16u; ++i) count += (value >> i) & 1u;
    return count;
}

void EmitMultipleMemory(AArch64Emitter& e, bool load, uint32_t rn, uint32_t regList,
                        bool pre, bool up, bool writeback, bool thumbList) {
    const uint32_t count = PopCount16(regList);
    const int32_t firstOffset = up ? (pre ? 4 : 0)
                                   : (pre ? -static_cast<int32_t>(4u * count)
                                          : -static_cast<int32_t>(4u * count) + 4);
    uint32_t ordinal = 0;
    for (uint32_t encoded = 0; encoded < 16u; ++encoded) {
        if ((regList & (1u << encoded)) == 0) continue;
        const uint32_t guestReg = (thumbList && encoded == 8u) ? 14u : encoded;
        EmitLoadGuestReg(e, rn, kW1);
        EmitAddSigned(e, kW2, kW1, firstOffset + static_cast<int32_t>(ordinal * 4u));
        if (load) {
            EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2);
            EmitStoreGuestReg(e, guestReg, 0);
        } else {
            EmitLoadGuestReg(e, guestReg, kW3);
            EmitMemoryCall(e, WriteOpFor(Mnemonic::Str, ordinal != 0), kW2, kW3);
        }
        ++ordinal;
    }
    if (writeback) {
        EmitLoadGuestReg(e, rn, kW1);
        EmitAddSigned(e, kW2, kW1, up ? static_cast<int32_t>(4u * count)
                                      : -static_cast<int32_t>(4u * count));
        EmitStoreGuestReg(e, rn, kW2);
    }
    EmitMemoryCall(e, load ? StaticMemoryOp::CompleteLoad : StaticMemoryOp::CompleteStore,
                   kWZR);
}

bool IsDpMnemonic(Mnemonic m) {
    AluKind k;
    return MapMnemonic(m, k);
}

bool IsMulMnemonic(Mnemonic m) {
    switch (m) {
        case Mnemonic::Mul:
        case Mnemonic::Mla:
        case Mnemonic::Umull:
        case Mnemonic::Umlal:
        case Mnemonic::Smull:
        case Mnemonic::Smlal:
            return true;
        default:
            return false;
    }
}

bool ArmSupported(const DecodedInstr& d, uint32_t raw, uint32_t cpuNum) {
    (void)cpuNum;
    switch (d.mnemonic) {
        case Mnemonic::Mov:
        case Mnemonic::Mvn:
        case Mnemonic::Add:
        case Mnemonic::Sub:
        case Mnemonic::Adc:
        case Mnemonic::Sbc:
        case Mnemonic::Rsb:
        case Mnemonic::Rsc:
        case Mnemonic::And:
        case Mnemonic::Orr:
        case Mnemonic::Eor:
        case Mnemonic::Bic:
        case Mnemonic::Cmp:
        case Mnemonic::Cmn:
        case Mnemonic::Tst:
        case Mnemonic::Teq: {
            if (d.cond > 0xEu) return false;
            const uint32_t rdField = (raw >> 12) & 0xFu;
            const uint32_t rnField = (raw >> 16) & 0xFu;
            const bool isImm = (raw & 0x02000000u) != 0u;
            const bool testOp = d.mnemonic == Mnemonic::Cmp || d.mnemonic == Mnemonic::Cmn ||
                                d.mnemonic == Mnemonic::Tst || d.mnemonic == Mnemonic::Teq;
            const bool isMove = d.mnemonic == Mnemonic::Mov || d.mnemonic == Mnemonic::Mvn;
            const bool sBit = (raw & 0x00100000u) != 0u;
            if (testOp && !sBit) return false; // S must be set
            if (testOp && rdField != 0u) return false; // SBZ field must be zero
            if (isMove) {
                if (rnField != 0u) return false; // SBZ field must be zero
            } else if (rnField == 15u) {
                return false; // PC as first operand rejected
            }
            if (d.writesPc) {
                // Rd == 15: only non-S data-processing writes to PC (taken as
                // ARM state by melonDS's JumpTo(res & ~1)). S=1 would restore
                // PC from SPSR and is rejected conservatively.
                if (sBit) return false;
                if (isImm) return true;
                if (d.rm == 0xFFu || d.rm == 15u) return false;
                if (d.shifted && d.shiftByReg && (d.rs == 0xFFu || d.rs == 15u)) return false;
                return true;
            }
            if (rdField == 15u) return false;
            if (isImm) return true;
            if (d.rm == 0xFFu || d.rm == 15u) return false;
            if (d.shifted && d.shiftByReg) {
                if (d.rs == 0xFFu || d.rs == 15u) return false;
            }
            return true;
        }
        case Mnemonic::Mul:
        case Mnemonic::Mla: {
            if (d.cond > 0xEu) return false;
            if (d.rd == 0xFFu || d.rd == 15u) return false;
            if (d.rm == 0xFFu || d.rm == 15u) return false;
            if (d.rs == 0xFFu || d.rs == 15u) return false;
            if (d.accumulate) {
                if (d.rn == 0xFFu || d.rn == 15u) return false;
            } else if ((raw & 0x0000F000u) != 0u) {
                return false; // MUL bits 15:12 are SBZ
            }
            return true;
        }
        case Mnemonic::Umull:
        case Mnemonic::Umlal:
        case Mnemonic::Smull:
        case Mnemonic::Smlal: {
            if (d.cond > 0xEu) return false;
            if (d.rd == 0xFFu || d.rd == 15u) return false; // RdHi
            if (d.rn == 0xFFu || d.rn == 15u) return false; // RdLo
            if (d.rd == d.rn) return false;                 // RdHi != RdLo
            if (d.rm == 0xFFu || d.rm == 15u) return false;
            if (d.rs == 0xFFu || d.rs == 15u) return false;
            return true;
        }
        case Mnemonic::Mrs: {
            if (d.cond > 0xEu) return false;
            return d.rd != 0xFFu && d.rd != 15u;
        }
        case Mnemonic::Msr: {
            if (d.cond > 0xEu) return false;
            // Control-field writes can change the mode (and would switch
            // register banks mid-block); keep those on the JIT path.
            if ((raw & (1u << 16)) != 0u) return false;
            if (!d.immediate && (d.rm == 0xFFu || d.rm == 15u)) return false;
            return true;
        }
        case Mnemonic::Mrc:
        case Mnemonic::Mcr: {
            if (d.cond > 0xEu) return false;
            return d.rd != 0xFFu && d.rd != 15u;
        }
        case Mnemonic::Swi:
            return d.cond == 0xEu;
        case Mnemonic::Ldr:
        case Mnemonic::Str:
        case Mnemonic::Ldrb:
        case Mnemonic::Strb:
        case Mnemonic::Ldrh:
        case Mnemonic::Strh: {
            if (d.cond > 0xEu || !d.eligibleStage1 || d.writesPc) return false;
            if (!d.immediate || d.rd == 0xFFu || d.rn == 0xFFu) return false;
            return true;
        }
        case Mnemonic::Ldm:
        case Mnemonic::Stm:
        case Mnemonic::Push:
        case Mnemonic::Pop: {
            if (d.cond > 0xEu || !d.eligibleStage1 || d.writesPc) return false;
            const uint32_t list = raw & 0xFFFFu;
            if (list == 0u || (raw & (1u << 22)) != 0u || d.rn >= 15u) return false;
            if (IsLoadMemory(d.mnemonic) && (list & (1u << d.rn)) != 0u) return false;
            if ((raw & (1u << 21)) != 0u && (list & (1u << d.rn)) != 0u) return false;
            return true;
        }
        case Mnemonic::B:
        case Mnemonic::Bl:
            return d.cond <= 0xEu;
        case Mnemonic::Bx:
            if (d.cond != 0xEu) return false; // only unconditional BX in subset
            return d.rm != 0xFFu && d.rm != 15u;
        case Mnemonic::Blx:
            if (d.cond != 0xEu) return false;
            return d.rm != 0xFFu && d.rm != 15u;
        default:
            return false;
    }
}

void EmitArmMemory(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t addr) {
    if (IsSingleMemory(d.mnemonic)) {
        EmitArmSingleMemory(e, d, raw, addr);
        return;
    }
    EmitMultipleMemory(e, IsLoadMemory(d.mnemonic), d.rn, raw & 0xFFFFu,
                       (raw & (1u << 24)) != 0u, (raw & (1u << 23)) != 0u,
                       (raw & (1u << 21)) != 0u, false);
}

void EmitArmBranch(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                   uint32_t totalInstr) {
    const bool link = d.mnemonic == Mnemonic::Bl;
    const uint32_t target = d.imm & ~3u;
    const uint32_t takenR15 = target + 4u;
    if (d.cond == 0xEu) {
        if (link) EmitStoreR14(e, addr + 4u);
        EmitStoreR15(e, takenR15);
        EmitEpilogue(e, totalInstr);
        return;
    }
    EmitCondEval(e, d.cond); // kW10 = taken
    EmitMovImm32(e, kW5, takenR15);
    EmitMovImm32(e, kW6, addr + 8u); // not taken: nextInstr (=addr+4) + 4
    EmitSelectFromBool(e, kW7, kW10, kW5, kW6, kW8, kW9);
    e.EmitStr32Imm(kW7, kState, kOffR15);
    if (link) {
        e.EmitLdr32Imm(kW5, kState, kOffR14); // old LR
        EmitMovImm32(e, kW6, addr + 4u);
        EmitSelectFromBool(e, kW7, kW10, kW6, kW5, kW8, kW9);
        e.EmitStr32Imm(kW7, kState, kOffR14);
    }
    EmitEpilogue(e, totalInstr);
}

// Applies JumpTo's interworking for a computed branch target in `targetReg`
// (must not be one of kW5..kW12): bit0 set enters Thumb state (R15 =
// (target & ~1) + 2, T = 1), otherwise ARM state (R15 = (target & ~3) + 4,
// T = 0). Clobbers kW4..kW12.
void EmitInterworkingFromReg(AArch64Emitter& e, uint32_t targetReg) {
    using Op = AArch64Emitter::AluOp32;
    e.EmitLslImm32(kW7, targetReg, 31);
    e.EmitLsrImm32(kW7, kW7, 31); // bit0 = target state (1=Thumb, 0=ARM)
    // Update CPSR.T (bit 5).
    e.EmitLdr32Imm(kW8, kState, kOffCpsr);
    EmitMovImm32(e, kW9, 0x20u);
    e.EmitAluReg32(Op::Bic, kW8, kW8, kW9, false);
    e.EmitLslImm32(kW9, kW7, 5);
    e.EmitAluReg32(Op::Orr, kW8, kW8, kW9, false);
    e.EmitStr32Imm(kW8, kState, kOffCpsr);
    // Candidate exit PCs.
    e.EmitLsrImm32(kW9, targetReg, 1);
    e.EmitLslImm32(kW9, kW9, 1);
    e.EmitAddImm32(kW9, kW9, 2u); // Thumb: (target & ~1) + 2
    e.EmitLsrImm32(kW10, targetReg, 2);
    e.EmitLslImm32(kW10, kW10, 2);
    e.EmitAddImm32(kW10, kW10, 4u); // ARM: (target & ~3) + 4
    EmitSelectFromBool(e, kW5, kW7, kW9, kW10, kW11, kW12);
    e.EmitStr32Imm(kW5, kState, kOffR15);
}

void EmitIndirectBranch(AArch64Emitter& e, bool link, uint32_t rm, uint32_t lrValue,
                        uint32_t totalInstr) {
    if (link) EmitStoreR14(e, lrValue);
    EmitLoadGuestReg(e, rm, kW6);
    EmitInterworkingFromReg(e, kW6);
    EmitEpilogue(e, totalInstr);
}

void EmitArmTerminator(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                       uint32_t totalInstr) {
    if (d.mnemonic == Mnemonic::B || d.mnemonic == Mnemonic::Bl) {
        EmitArmBranch(e, d, addr, totalInstr);
    } else {
        const bool link = d.mnemonic == Mnemonic::Blx;
        EmitIndirectBranch(e, link, d.rm, addr + 4u, totalInstr);
    }
}

bool ThumbSupported(const DecodedInstr& d, uint16_t hw, uint32_t cpuNum, bool isPair) {
    if (isPair) {
        if (d.mnemonic == Mnemonic::Bl) return true;
        if (d.mnemonic == Mnemonic::Blx) {
            if (cpuNum == 1u) return true; // melonDS ARM7 executes it as BL
            return (d.raw & (1u << 16)) == 0u; // immediate bit0 set raises undefined
        }
        return false;
    }
    if (d.length != 2u) return false;
    if (d.mnemonic == Mnemonic::Unsupported) return false;
    if ((hw & 0xE000u) == 0x0000u) {
        if (((hw >> 11) & 0x3u) != 0x3u) {
            // Format 1: LSL/LSR/ASR immediate
            return d.mnemonic == Mnemonic::Lsl || d.mnemonic == Mnemonic::Lsr ||
                   d.mnemonic == Mnemonic::Asr;
        }
        if (d.mnemonic == Mnemonic::Add || d.mnemonic == Mnemonic::Sub) return true;
        return false;
    }
    if ((hw & 0xE000u) == 0x2000u) {
        // Format 3: MOV/CMP/ADD/SUB imm8
        return d.mnemonic == Mnemonic::Mov || d.mnemonic == Mnemonic::Cmp ||
               d.mnemonic == Mnemonic::Add || d.mnemonic == Mnemonic::Sub;
    }
    if ((hw & 0xFC00u) == 0x4000u) {
        // Format 4: ALU operations (including shifts, NEG and MUL)
        switch (d.mnemonic) {
            case Mnemonic::And:
            case Mnemonic::Eor:
            case Mnemonic::Adc:
            case Mnemonic::Sbc:
            case Mnemonic::Tst:
            case Mnemonic::Cmp:
            case Mnemonic::Cmn:
            case Mnemonic::Orr:
            case Mnemonic::Bic:
            case Mnemonic::Mvn:
            case Mnemonic::Mul:
            case Mnemonic::Lsl:
            case Mnemonic::Lsr:
            case Mnemonic::Asr:
            case Mnemonic::Ror:
            case Mnemonic::Neg:
                return true;
            default:
                return false;
        }
    }
    if ((hw & 0xFC00u) == 0x4400u) {
        // Format 5: high-register ops and BX/BLX
        const uint32_t hiOp = (hw >> 8) & 0x3u;
        if (hiOp == 0x3u) {
            if (d.mnemonic == Mnemonic::Bx) {
                return d.rm != 0xFFu && d.rm != 15u;
            }
            if (d.mnemonic == Mnemonic::Blx) {
                if (cpuNum == 1u) return false; // ARM7 core has no Thumb BLX
                return d.rm != 0xFFu && d.rm != 15u;
            }
            return false;
        }
        if (d.rd == 0xFFu || d.rm == 0xFFu || d.rm == 15u) return false;
        if (d.mnemonic != Mnemonic::Add && d.mnemonic != Mnemonic::Cmp &&
            d.mnemonic != Mnemonic::Mov) {
            return false;
        }
        // Both registers low in the high-register encoding is unpredictable.
        if (d.rd < 8u && d.rm < 8u) return false;
        if (d.writesPc) {
            // ADD/MOV with Rd == PC are supported terminators (forced Thumb).
            return hiOp != 1u;
        }
        return true;
    }
    if ((hw & 0xF800u) == 0x4800u) {
        // Format 6: PC-relative load
        return d.mnemonic == Mnemonic::Ldr && d.rd != 0xFFu && d.rn == 15u;
    }
    if ((hw & 0xF200u) == 0x5000u) {
        // Format 7: STR/STRB/LDR/LDRB register offset
        return IsSingleMemory(d.mnemonic) && d.rd != 0xFFu && d.rn != 0xFFu;
    }
    if ((hw & 0xF600u) == 0x5200u) {
        // Format 8: LDRH/STRH register offset
        return IsSingleMemory(d.mnemonic) && d.rd != 0xFFu && d.rn != 0xFFu;
    }
    if ((hw & 0xE000u) == 0x6000u || (hw & 0xF000u) == 0x8000u ||
        (hw & 0xF000u) == 0x9000u) {
        // Formats 9, 10, 11: immediate-offset loads/stores
        return IsSingleMemory(d.mnemonic) && !d.writesPc && d.rd != 0xFFu && d.rn != 0xFFu;
    }
    if ((hw & 0xF000u) == 0xA000u) {
        // Format 12: ADR (rn == 15) / ADD Rd, SP, #imm
        return d.mnemonic == Mnemonic::Add && (d.rn == 15u || d.rn == 13u) &&
               d.rd != 0xFFu;
    }
    if ((hw & 0xFF00u) == 0xB000u) {
        // Format 13: ADD/SUB SP, #imm7*4
        return (d.mnemonic == Mnemonic::Add || d.mnemonic == Mnemonic::Sub) &&
               d.rd == 13u && d.rn == 13u;
    }
    if ((hw & 0xF600u) == 0xB400u) {
        // Format 14: PUSH/POP (PUSH may include LR; POP may include PC)
        if (d.mnemonic == Mnemonic::Push) return d.imm != 0u && !d.writesPc;
        if (d.mnemonic == Mnemonic::Pop) return d.imm != 0u;
        return false;
    }
    if ((hw & 0xF000u) == 0xC000u) {
        // Format 15: LDMIA/STMIA
        return (d.mnemonic == Mnemonic::Ldm || d.mnemonic == Mnemonic::Stm) &&
               d.imm != 0u && d.rn < 8u && (d.imm & (1u << d.rn)) == 0u;
    }
    if ((hw & 0xF000u) == 0xD000u) {
        // Format 16: conditional branch, SWI, UDF
        const uint32_t cond = (hw >> 8) & 0xFu;
        if (cond == 0xFu) return d.mnemonic == Mnemonic::Swi;
        return cond <= 0xDu && d.mnemonic == Mnemonic::B;
    }
    if ((hw & 0xF800u) == 0xE000u) {
        // Format 18: unconditional branch
        return d.mnemonic == Mnemonic::B;
    }
    return false;
}

void EmitThumbMemory(AArch64Emitter& e, const DecodedInstr& d, uint16_t hw, uint32_t addr) {
    if (IsSingleMemory(d.mnemonic)) {
        const bool load = IsLoadMemory(d.mnemonic);
        if ((hw & 0xF800u) == 0x4800u) {
            EmitMovImm32(e, kW2, ((addr + 4u) & ~3u) + d.imm);
        } else {
            EmitLoadGuestReg(e, d.rn, kW1);
            if (d.immediate) {
                EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(d.imm));
            } else {
                EmitLoadGuestReg(e, d.rm, kW12);
                e.EmitAluReg32(AArch64Emitter::AluOp32::Add, kW2, kW1, kW12, false);
            }
        }
        if (load) {
            EmitMemoryCall(e, ReadOpFor(d.mnemonic), kW2);
            EmitStoreGuestReg(e, d.rd, 0);
            EmitMemoryCall(e, StaticMemoryOp::CompleteLoad, kWZR);
        } else {
            EmitLoadGuestReg(e, d.rd, kW3);
            EmitMemoryCall(e, WriteOpFor(d.mnemonic), kW2, kW3);
            EmitMemoryCall(e, StaticMemoryOp::CompleteStore, kWZR);
        }
        return;
    }

    if (d.mnemonic == Mnemonic::Push) {
        EmitMultipleMemory(e, false, 13u, d.imm, true, false, true, true);
    } else if (d.mnemonic == Mnemonic::Pop) {
        EmitMultipleMemory(e, true, 13u, d.imm, false, true, true, true);
    } else {
        EmitMultipleMemory(e, d.mnemonic == Mnemonic::Ldm, d.rn, d.imm,
                           false, true, true, false);
    }
}

// Thumb format 1 (immediate shift) and format 4 register shifts
// (LSL/LSR/ASR/ROR): result -> Rd, flags N/Z from result and C from the
// shifter (V preserved), matching T_LSL_IMM / T_LSL_REG and friends.
void EmitThumbShift(AArch64Emitter& e, const DecodedInstr& d, uint16_t hw) {
    const bool immForm = (hw & 0xE000u) == 0x0000u;
    const uint32_t srcGuest = immForm ? d.rm : d.rd;
    uint32_t shiftOp = static_cast<uint32_t>(d.shiftType & 3u) | kShiftOpUpdateCarry;
    EmitLoadGuestReg(e, srcGuest, kW2);
    if (immForm) {
        EmitMovImm32(e, kW12, d.imm & 0x1Fu);
        EmitShiftCall(e, shiftOp, kW2, kW12);
    } else {
        EmitLoadGuestReg(e, d.rm, kW12);
        EmitShiftCall(e, shiftOp | kShiftOpByReg, kW2, kW12);
    }
    EmitMovReg32(e, kW3, 0);
    EmitLogicalFlags(e, -1); // C already written by the shifter
    EmitStoreGuestReg(e, d.rd, kW3);
}

void EmitThumbAlu(AArch64Emitter& e, const DecodedInstr& d, uint16_t hw, uint32_t addr,
                  uint32_t cpuNum) {
    using Op = AArch64Emitter::AluOp32;
    if ((hw & 0xE000u) == 0x2000u) {
        // Format 3: MOV/CMP/ADD/SUB imm8
        AluSpec s;
        s.isImm = true;
        s.imm = d.imm;
        s.rd = d.rd;
        s.rn = d.rd;
        s.writeRd = true;
        s.writeFlags = true;
        s.kind = AluKind::Mov;
        switch (d.mnemonic) {
            case Mnemonic::Mov: s.kind = AluKind::Mov; break;
            case Mnemonic::Cmp: s.kind = AluKind::Cmp; s.writeRd = false; break;
            case Mnemonic::Add: s.kind = AluKind::Add; break;
            case Mnemonic::Sub: s.kind = AluKind::Sub; break;
            default: break;
        }
        EmitAlu(e, s);
        return;
    }
    if ((hw & 0xE000u) == 0x0000u) {
        // Format 2: ADD/SUB register/imm3 (format 1 shifts handled by caller)
        AluSpec s;
        s.kind = (d.mnemonic == Mnemonic::Sub) ? AluKind::Sub : AluKind::Add;
        s.rn = d.rn;
        s.rd = d.rd;
        s.writeRd = true;
        s.writeFlags = true;
        if (d.immediate) {
            s.isImm = true;
            s.imm = d.imm;
        } else {
            s.rm = d.rm;
        }
        EmitAlu(e, s);
        return;
    }
    if ((hw & 0xFC00u) == 0x4000u) {
        // Format 4: ALU operations
        if (d.mnemonic == Mnemonic::Mul) {
            // T_MUL_REG: Rd = Rd * Rm; N,Z from result; C preserved on ARM9,
            // cleared on ARM7.
            EmitLoadGuestReg(e, d.rd, kW1);
            EmitLoadGuestReg(e, d.rm, kW2);
            e.EmitMadd32(kW3, kW1, kW2, kWZR);
            EmitLogicalFlags(e, cpuNum == 1u ? 0 : -1);
            EmitStoreGuestReg(e, d.rd, kW3);
            return;
        }
        AluSpec s;
        MapMnemonic(d.mnemonic, s.kind);
        s.rm = d.rm;
        s.writeFlags = true;
        if (d.mnemonic == Mnemonic::Neg) {
            // T_NEG_REG: Rd = 0 - Rm with NZCV.
            s.rd = d.rd;
            s.writeRd = true;
        } else if (d.mnemonic == Mnemonic::Mvn) {
            s.rd = d.rd;
            s.writeRd = true;
        } else if (d.mnemonic == Mnemonic::Tst || d.mnemonic == Mnemonic::Cmp ||
                   d.mnemonic == Mnemonic::Cmn) {
            s.rn = d.rd;
            s.writeRd = false;
        } else {
            s.rn = d.rd;
            s.rd = d.rd;
            s.writeRd = true;
        }
        EmitAlu(e, s);
        return;
    }
    if ((hw & 0xFC00u) == 0x4400u) {
        // Format 5: high-register ALU (PC-writing MOV/ADD are terminators).
        const uint32_t hiOp = (hw >> 8) & 0x3u;
        auto loadHi = [&](uint32_t guest, uint32_t host) {
            if (guest == 15u) EmitMovImm32(e, host, addr + 4u); // pipeline PC
            else EmitLoadGuestReg(e, guest, host);
        };
        if (hiOp == 0x0u) {
            loadHi(d.rd, kW1);
            loadHi(d.rm, kW2);
            e.EmitAluReg32(Op::Add, kW3, kW1, kW2, false);
            EmitStoreGuestReg(e, d.rd, kW3);
        } else if (hiOp == 0x1u) {
            loadHi(d.rd, kW1);
            loadHi(d.rm, kW2);
            e.EmitAluReg32(Op::Sub, kWZR, kW1, kW2, true);
            EmitExportFlagsFromA64(e);
        } else {
            loadHi(d.rm, kW2);
            EmitMovReg32(e, kW3, kW2);
            EmitStoreGuestReg(e, d.rd, kW3);
        }
        return;
    }
    if ((hw & 0xF000u) == 0xA000u) {
        // Format 12: ADR (rn == 15) / ADD Rd, SP, #imm8*4
        if (d.rn == 15u) {
            EmitMovImm32(e, kW2, ((addr + 4u) & ~3u) + d.imm);
            EmitStoreGuestReg(e, d.rd, kW2);
        } else {
            EmitLoadGuestReg(e, 13, kW1);
            EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(d.imm));
            EmitStoreGuestReg(e, d.rd, kW2);
        }
        return;
    }
    // Format 13: ADD/SUB SP, #imm7*4
    AluSpec s;
    s.kind = (d.mnemonic == Mnemonic::Sub) ? AluKind::Sub : AluKind::Add;
    s.isImm = true;
    s.imm = d.imm;
    s.rn = 13;
    s.rd = 13;
    s.writeRd = true;
    s.writeFlags = false;
    EmitAlu(e, s);
}

// Thumb POP that includes PC: loads the low register list and PC through the
// data-bus helper, updates SP, then applies melonDS's T_POP branch semantics
// (ARM9: JumpTo(pc) interworking; ARM7: pc |= 1 always stays Thumb).
void EmitThumbPopPc(AArch64Emitter& e, const DecodedInstr& d, uint32_t cpuNum,
                    uint32_t totalInstr) {
    const uint32_t regList = d.imm & 0xFFu;
    uint32_t ordinal = 0;
    for (uint32_t r = 0; r < 8u; ++r) {
        if ((regList & (1u << r)) == 0u) continue;
        EmitLoadGuestReg(e, 13, kW1);
        EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(ordinal * 4u));
        EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2);
        EmitStoreGuestReg(e, r, 0);
        ++ordinal;
    }
    // PC slot read; park the value in R15's state slot across the remaining
    // helper calls, then reload it once the calls are done.
    EmitLoadGuestReg(e, 13, kW1);
    EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(ordinal * 4u));
    EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2);
    EmitStoreGuestReg(e, 15, 0);
    // SP = SP + (ordinal + 1) * 4
    EmitLoadGuestReg(e, 13, kW1);
    EmitAddSigned(e, kW2, kW1, static_cast<int32_t>((ordinal + 1u) * 4u));
    EmitStoreGuestReg(e, 13, kW2);
    EmitMemoryCall(e, StaticMemoryOp::CompleteLoad, kWZR);

    EmitLoadGuestReg(e, 15, kW6);
    if (cpuNum == 1u) {
        // pc |= 1; JumpTo -> Thumb state forced.
        e.EmitLsrImm32(kW7, kW6, 1);
        e.EmitLslImm32(kW7, kW7, 1);
        e.EmitAddImm32(kW7, kW7, 2u);
        e.EmitStr32Imm(kW7, kState, kOffR15);
        EmitSetTBit(e);
    } else {
        EmitInterworkingFromReg(e, kW6);
    }
    EmitEpilogue(e, totalInstr);
}

// Thumb BL/BLX 32-bit pair. Mirrors T_BL_LONG_1 / T_BL_LONG_2:
//   LR = (addr + 4) | 1 (always a Thumb return address)
//   BL:  target | 1 -> stays Thumb (R15 = (target & ~1) + 2, T = 1)
//   BLX: switches to ARM (R15 = (target & ~3) + 4, T = 0); on ARM7 the pair
//        always behaves as BL.
void EmitThumbBlPair(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                     uint32_t cpuNum, uint32_t totalInstr) {
    const uint32_t target = d.imm;
    const bool isBl = d.mnemonic == Mnemonic::Bl;
    const bool armTarget = !isBl && cpuNum != 1u;
    EmitStoreR14(e, (addr + 4u) | 1u);
    if (armTarget) {
        EmitMovImm32(e, kW5, (target & ~3u) + 4u);
        e.EmitStr32Imm(kW5, kState, kOffR15);
        EmitClearTBit(e);
    } else {
        EmitMovImm32(e, kW5, (target & ~1u) + 2u);
        e.EmitStr32Imm(kW5, kState, kOffR15);
        EmitSetTBit(e);
    }
    EmitEpilogue(e, totalInstr);
}

void EmitThumbTerminator(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                         uint32_t cpuNum, uint32_t totalInstr) {
    using Op = AArch64Emitter::AluOp32;
    if (d.mnemonic == Mnemonic::Swi) {
        EmitSpecialCall(e, StaticSpecialOp::Svc, d.raw & 0xFFFFu, addr);
        EmitEpilogue(e, totalInstr);
        return;
    }
    if (d.mnemonic == Mnemonic::Pop) {
        EmitThumbPopPc(e, d, cpuNum, totalInstr);
        return;
    }
    if (d.mnemonic == Mnemonic::Bx) {
        EmitIndirectBranch(e, false, d.rm, 0u, totalInstr);
        return;
    }
    if (d.mnemonic == Mnemonic::Blx) {
        // T_BLX_REG: LR = (addr + 4) - 1 = addr + 3; interworking JumpTo(Rm).
        EmitIndirectBranch(e, true, d.rm, addr + 3u, totalInstr);
        return;
    }
    if (d.mnemonic == Mnemonic::Mov || d.mnemonic == Mnemonic::Add) {
        // Format 5: MOV PC, Rm / ADD PC, Rm -> JumpTo(value | 1): forced Thumb.
        if (d.mnemonic == Mnemonic::Mov) {
            EmitLoadGuestReg(e, d.rm, kW6);
        } else {
            EmitLoadGuestReg(e, d.rm, kW6);
            EmitMovImm32(e, kW7, addr + 4u); // pipeline PC
            e.EmitAluReg32(Op::Add, kW6, kW6, kW7, false);
        }
        e.EmitLsrImm32(kW7, kW6, 1);
        e.EmitLslImm32(kW7, kW7, 1);
        e.EmitAddImm32(kW7, kW7, 2u);
        e.EmitStr32Imm(kW7, kState, kOffR15);
        EmitSetTBit(e);
        EmitEpilogue(e, totalInstr);
        return;
    }
    const uint32_t target = d.imm & ~1u;
    const uint32_t takenR15 = target + 2u;
    if (d.cond == 0xEu) {
        EmitStoreR15(e, takenR15);
        EmitEpilogue(e, totalInstr);
        return;
    }
    EmitCondEval(e, d.cond); // kW10 = taken
    EmitMovImm32(e, kW5, takenR15);
    EmitMovImm32(e, kW6, addr + 4u); // not taken: nextInstr (=addr+2) + 2
    EmitSelectFromBool(e, kW7, kW10, kW5, kW6, kW8, kW9);
    e.EmitStr32Imm(kW7, kState, kOffR15);
    EmitEpilogue(e, totalInstr);
}

} // namespace

CompiledBlock CompileBlockArm(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                              uint32_t cpuNum) {
    CompiledBlock result;
    if (bytes == nullptr) return result;

    AArch64Emitter e;
    EmitPrologue(e);
    const uint32_t limitBytes = maxBytes < kMaxBlockBytes ? maxBytes : kMaxBlockBytes;
    uint32_t offset = 0;
    uint32_t instrCount = 0;
    uint32_t memoryOpCount = 0;
    bool terminated = false;

    while (offset + 4u <= limitBytes && instrCount < kMaxBlockInstrs) {
        const uint32_t raw = ReadU32LE(bytes + offset);
        const uint32_t addr = guestAddr + offset;
        const DecodedInstr d = DecodeArm(raw, addr);
        if (!ArmSupported(d, raw, cpuNum)) return CompiledBlock{};
        const bool isTerm = d.flow != Flow::Seq;
        offset += 4u;
        instrCount++;

        if (IsMulMnemonic(d.mnemonic)) {
            const size_t guard = EmitCondGuard(e, d.cond);
            EmitArmMul(e, d, raw, cpuNum);
            FinishCondGuard(e, guard);
            continue;
        }
        if (IsDpMnemonic(d.mnemonic)) {
            if (isTerm) {
                EmitArmAluPc(e, d, raw, addr, instrCount);
                terminated = true;
                break;
            }
            const size_t guard = EmitCondGuard(e, d.cond);
            EmitArmAlu(e, d, raw);
            FinishCondGuard(e, guard);
            continue;
        }
        if (d.mnemonic == Mnemonic::Mrs || d.mnemonic == Mnemonic::Msr) {
            const size_t guard = EmitCondGuard(e, d.cond);
            EmitArmSpecial(e, d, raw, addr);
            FinishCondGuard(e, guard);
            continue;
        }
        if (d.mnemonic == Mnemonic::Mrc || d.mnemonic == Mnemonic::Mcr) {
            EmitArmCpTransfer(e, d, raw, addr, instrCount);
            terminated = true;
            break;
        }
        if (d.mnemonic == Mnemonic::Swi) {
            EmitSpecialCall(e, StaticSpecialOp::Svc, raw, addr);
            EmitEpilogue(e, instrCount);
            terminated = true;
            break;
        }
        if (isTerm) {
            EmitArmTerminator(e, d, addr, instrCount);
            terminated = true;
            break;
        }
        {
            const size_t guard = EmitCondGuard(e, d.cond);
            if (IsSingleMemory(d.mnemonic)) {
                EmitArmMemory(e, d, raw, addr);
                ++memoryOpCount;
            } else if (d.mnemonic == Mnemonic::Ldm || d.mnemonic == Mnemonic::Stm ||
                       d.mnemonic == Mnemonic::Push || d.mnemonic == Mnemonic::Pop) {
                EmitArmMemory(e, d, raw, addr);
                memoryOpCount += PopCount16(raw & 0xFFFFu);
            } else {
                return CompiledBlock{}; // unreachable for supported mnemonics
            }
            FinishCondGuard(e, guard);
        }
    }

    if (instrCount == 0u) return result;
    if (!terminated) {
        EmitStoreR15(e, guestAddr + offset + 4u);
        EmitEpilogue(e, instrCount);
    }

    result.supported = true;
    result.bytesConsumed = offset;
    result.instrCount = instrCount;
    result.memoryOpCount = memoryOpCount;
    result.code = e.Code();
    return result;
}

CompiledBlock CompileBlockThumb(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                                uint32_t cpuNum) {
    CompiledBlock result;
    if (bytes == nullptr) return result;

    AArch64Emitter e;
    EmitPrologue(e);
    const uint32_t limitBytes = maxBytes < kMaxBlockBytes ? maxBytes : kMaxBlockBytes;
    uint32_t offset = 0;
    uint32_t instrCount = 0;
    uint32_t memoryOpCount = 0;
    bool terminated = false;

    while (offset + 2u <= limitBytes && instrCount < kMaxBlockInstrs) {
        const uint16_t hw = static_cast<uint16_t>(ReadU16LE(bytes + offset));
        const uint32_t addr = guestAddr + offset;
        DecodedInstr d;
        bool isPair = false;
        if ((hw & 0xF800u) == 0xF000u && offset + 4u <= limitBytes) {
            const uint16_t hw2 = static_cast<uint16_t>(ReadU16LE(bytes + offset + 2u));
            if ((hw2 & 0xF800u) >= 0xE800u) {
                d = DecodeThumb32(hw, hw2, addr);
                isPair = true;
            }
        }
        if (!isPair) d = DecodeThumb16(hw, addr);
        if (!ThumbSupported(d, hw, cpuNum, isPair)) return CompiledBlock{};
        const uint32_t len = isPair ? 4u : 2u;
        const bool isTerm = d.flow != Flow::Seq;
        offset += len;
        instrCount++;

        if (isPair) {
            EmitThumbBlPair(e, d, addr, cpuNum, instrCount);
            terminated = true;
            break;
        }
        if (isTerm) {
            if (d.mnemonic == Mnemonic::Pop) memoryOpCount += PopCount16(d.imm);
            EmitThumbTerminator(e, d, addr, cpuNum, instrCount);
            terminated = true;
            break;
        }
        if (IsSingleMemory(d.mnemonic)) {
            EmitThumbMemory(e, d, hw, addr);
            ++memoryOpCount;
            continue;
        }
        if (d.mnemonic == Mnemonic::Ldm || d.mnemonic == Mnemonic::Stm ||
            d.mnemonic == Mnemonic::Push || d.mnemonic == Mnemonic::Pop) {
            EmitThumbMemory(e, d, hw, addr);
            memoryOpCount += PopCount16(d.imm);
            continue;
        }
        if (d.mnemonic == Mnemonic::Lsl || d.mnemonic == Mnemonic::Lsr ||
            d.mnemonic == Mnemonic::Asr || d.mnemonic == Mnemonic::Ror) {
            EmitThumbShift(e, d, hw);
            continue;
        }
        EmitThumbAlu(e, d, hw, addr, cpuNum);
    }

    if (instrCount == 0u) return result;
    if (!terminated) {
        EmitStoreR15(e, guestAddr + offset + 2u);
        EmitEpilogue(e, instrCount);
    }

    result.supported = true;
    result.bytesConsumed = offset;
    result.instrCount = instrCount;
    result.memoryOpCount = memoryOpCount;
    result.code = e.Code();
    return result;
}

} // namespace flip::staticaot
