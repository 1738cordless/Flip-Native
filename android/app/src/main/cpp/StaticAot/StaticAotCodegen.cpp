// Flip Native - Static AOT recompiler (Phase 7)
// Conservative pure-AArch64 block codegen for the ARMv4T/ARMv5TE + Thumb-1
// subset. See StaticAotCodegen.h for the entry/exit convention and ABI.
//
// Every runtime-dependent guest operation goes through the documented
// StaticCpuState trampoline ABI:
//   MemoryHelper  (88)  - one data-bus load/store (+ data-abort status)
//   ShiftHelper   (96)  - register-shifted operands (LSL/LSR/ASR/ROR/RRX)
//   SpecialHelper (104) - SVC, MRS/MSR, MRC/MCR, JumpTo (branches/exceptions)
//   CycleHelper   (112) - per-instruction AddCycles_C/CI/CDI/CD accounting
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
constexpr uint32_t kOffCycles = 68;
constexpr uint32_t kOffCodeCycles = 72;
constexpr uint32_t kOffInstrCount = 76;
constexpr uint32_t kOffMemoryHelper = 88;
constexpr uint32_t kOffShiftHelper = 96;
constexpr uint32_t kOffSpecialHelper = 104;
constexpr uint32_t kOffCycleHelper = 112;
constexpr uint32_t kOffStatus = 120;
constexpr uint32_t kOffDataCycles = 124;

// StaticCpuState::Status bits (lock-step with StaticAotRuntime.h).
constexpr uint32_t kStatusExit = 1u << 0;
constexpr uint32_t kStatusDataAbort = 1u << 1;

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

// Epilogue for every block exit path. InstrCount is incremented per instruction
// at the start of its emission so early exits (IRQ/Halt checkpoints, data
// aborts) report the exact number of guest instructions stepped.
void EmitEpilogue(AArch64Emitter& e) {
    e.Emit32(0xA8C17BF3u); // LDP X19, X30, [SP], #16
    e.EmitRet(30);
}

void EmitCountInstr(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW5, kState, kOffInstrCount);
    e.EmitAddImm32(kW5, kW5, 1u);
    e.EmitStr32Imm(kW5, kState, kOffInstrCount);
}

// Intra-block checkpoint for pending IRQ / Halted / IdleLoop. The runtime
// helpers maintain state->Status with actionable StopExecution flags; when set,
// store the fall-through pipeline PC (matching the interpreter's R15 at the
// point where ARM.cpp/Execute would check StopExecution) and return to ARM.cpp,
// whose StopExecution handler is the same code the JIT path uses.
void EmitCheckpoint(AArch64Emitter& e, uint32_t nextPipelinePC) {
    e.EmitLdr32Imm(kW5, kState, kOffStatus);
    e.EmitSubImm32(kWZR, kW5, 0, true); // CMP W5, #0
    const size_t skip = e.EmitBCondPlaceholder(kCondEq);
    EmitStoreR15(e, nextPipelinePC);
    EmitEpilogue(e);
    e.PatchBranch(skip, static_cast<int32_t>(e.Offset() - skip));
}

// Data-abort checkpoint after each data-bus access: the MemoryHelper already
// copied the exception state (CPSR/R14/R15) into StaticCpuState and set the
// DataAbort bit; skip the rest of this instruction and the block.
void EmitCheckAbort(AArch64Emitter& e) {
    e.EmitLdr32Imm(kW5, kState, kOffStatus);
    EmitMovImm32(e, kW6, kStatusDataAbort);
    e.EmitAluReg32(AArch64Emitter::AluOp32::And, kW5, kW5, kW6, false);
    e.EmitSubImm32(kWZR, kW5, 0, true); // CMP W5, #0
    const size_t skip = e.EmitBCondPlaceholder(kCondEq);
    EmitEpilogue(e);
    e.PatchBranch(skip, static_cast<int32_t>(e.Offset() - skip));
}

void EmitMemoryCall(AArch64Emitter& e, StaticMemoryOp op, uint32_t addressReg,
                    uint32_t valueReg, uint32_t instrAddr) {
    EmitMovReg32(e, kW11, addressReg);
    if (valueReg != kWZR) EmitMovReg32(e, kW12, valueReg);
    e.EmitAddImm(0, kState, 0); // x0 = StaticCpuState*
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovReg32(e, 2, kW11);
    if (valueReg != kWZR) EmitMovReg32(e, 3, kW12); else e.EmitMovz32(3, 0);
    EmitMovImm32(e, 4, instrAddr);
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
// w2 = raw guest encoding (or jump target), w3 = guest instruction address.
void EmitSpecialCall(AArch64Emitter& e, StaticSpecialOp op, uint32_t raw,
                     uint32_t pcAddr) {
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovImm32(e, 2, raw);
    EmitMovImm32(e, 3, pcAddr);
    e.EmitLdrImm(kHelper, kState, kOffSpecialHelper);
    e.EmitBlr(kHelper);
}

// Same ABI but with a runtime jump target in `targetReg`.
void EmitSpecialCallReg(AArch64Emitter& e, StaticSpecialOp op, uint32_t targetReg,
                        uint32_t pcAddr) {
    EmitMovReg32(e, kW11, targetReg);
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovReg32(e, 2, kW11);
    EmitMovImm32(e, 3, pcAddr);
    e.EmitLdrImm(kHelper, kState, kOffSpecialHelper);
    e.EmitBlr(kHelper);
}

// Per-instruction cycle accounting helper calls. w0 = state, w1 = cycle op,
// w2 = arg1, w3 = arg2, w4 = guest instruction address.
void EmitCycleCallImm(AArch64Emitter& e, StaticCycleOp op, uint32_t arg1,
                      uint32_t instrAddr) {
    if (arg1 != 0u) EmitMovImm32(e, 2, arg1); else e.EmitMovz32(2, 0);
    e.EmitMovz32(3, 0);
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, static_cast<uint32_t>(op));
    EmitMovImm32(e, 4, instrAddr);
    e.EmitLdrImm(kHelper, kState, kOffCycleHelper);
    e.EmitBlr(kHelper);
}

// ARM7 variable multiply internal cycles: arg1 = StaticArm7MulKind, arg2 =
// operand register value (Rs for ARM forms, old Rd for T_MUL_REG).
void EmitCycleCallMul(AArch64Emitter& e, uint32_t mulKind, uint32_t operandReg,
                      uint32_t instrAddr) {
    EmitMovReg32(e, kW12, operandReg);
    e.EmitAddImm(0, kState, 0);
    EmitMovImm32(e, 1, static_cast<uint32_t>(StaticCycleOp::InternalArm7Mul));
    EmitMovImm32(e, 2, mulKind);
    EmitMovReg32(e, 3, kW12);
    EmitMovImm32(e, 4, instrAddr);
    e.EmitLdrImm(kHelper, kState, kOffCycleHelper);
    e.EmitBlr(kHelper);
}

// Per-instruction cycle helper helper: Code vs. internal cycles depending on a
// register-shifted operand (ARM data processing and Thumb format 4 shifts).
void EmitCycleForAlu(AArch64Emitter& e, bool extraInternal, uint32_t instrAddr) {
    if (extraInternal) EmitCycleCallImm(e, StaticCycleOp::Internal, 1u, instrAddr);
    else EmitCycleCallImm(e, StaticCycleOp::Code, 0u, instrAddr);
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
// ops call AddCycles_CI(c)/AddCycles_C (c = register-shifted operand) and then
// JumpTo(result & ~1). Conditional forms either JumpTo the computed target or
// fall through with AddCycles_C. Jump goes through the runtime helper so
// pipeline refill cycles and ARM9 prefetch-abort checks match the interpreter.
void EmitArmAluPc(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t addr) {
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
    const bool extraInternal = s.shifted && s.shiftByReg;

    size_t falseAt = kNoPatch;
    if (d.cond != 0xEu) {
        EmitCondEval(e, d.cond);
        e.EmitSubImm32(kWZR, kW10, 0, true);
        falseAt = e.EmitBCondPlaceholder(kCondEq);
    }

    EmitAlu(e, s);
    // JumpTo argument: result & ~1. Kept in kW9 (not touched by cycle helper).
    e.EmitLsrImm32(kW9, kW3, 1);
    e.EmitLslImm32(kW9, kW9, 1);
    EmitCycleForAlu(e, extraInternal, addr);
    EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);
    EmitEpilogue(e);

    if (falseAt != kNoPatch) {
        e.PatchBranch(falseAt, static_cast<int32_t>(e.Offset() - falseAt));
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitStoreR15(e, addr + 8u);
        EmitEpilogue(e);
    }
}

// MUL / MLA / UMULL / UMLAL / SMULL / SMLAL.
// S-bit flag semantics mirror melonDS: N,Z from the result; C preserved on
// ARM9 (cpuNum 0) and cleared on ARM7 (cpuNum 1); V preserved.
// Cycle accounting: ARM9 AddCycles_CI(S ? 3 : 1); ARM7 AddCycles_CI(variable)
// based on Rs (old value, read before Rd is written). Predicated-off ARM
// instructions cost AddCycles_C instead.
void EmitArmMul(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw, uint32_t addr,
                uint32_t cpuNum) {
    const bool setFlags = (raw & (1u << 20)) != 0u;
    size_t guard = kNoPatch;
    if (d.cond != 0xEu) guard = EmitCondGuard(e, d.cond);

    // ARM7 dynamic multiply cycles depend on the pre-instruction Rs value. It
    // must be captured before the result store, since Rd may alias Rs.
    if (cpuNum == 1u) EmitLoadGuestReg(e, d.rs, kW9);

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

    if (cpuNum == 1u) {
        uint32_t kind = static_cast<uint32_t>(StaticArm7MulKind::Mul);
        if (d.longMul) {
            kind = static_cast<uint32_t>(d.signedMul ? StaticArm7MulKind::LongSigned
                                                      : StaticArm7MulKind::LongUnsigned);
        } else if (d.accumulate) {
            kind = static_cast<uint32_t>(StaticArm7MulKind::Mla);
        }
        EmitCycleCallMul(e, kind, kW9, addr);
    } else {
        EmitCycleCallImm(e, StaticCycleOp::Internal, setFlags ? 3u : 1u, addr);
    }

    if (guard != kNoPatch) {
        const size_t endAt = e.EmitBPlaceholder();
        e.PatchBranch(guard, static_cast<int32_t>(e.Offset() - guard));
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        e.PatchBranch(endAt, static_cast<int32_t>(e.Offset() - endAt));
    }
    EmitCheckpoint(e, addr + 8u);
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
// execution falls through to the next instruction with melonDS's
// AddCycles_CI(2) for MCR / AddCycles_CI(3) for MRC (A_MCR/A_MRC). Predicated
// forms that fail cost AddCycles_C and fall through.
void EmitArmCpTransfer(AArch64Emitter& e, const DecodedInstr& d, uint32_t raw,
                       uint32_t addr) {
    size_t falseAt = kNoPatch;
    if (d.cond != 0xEu) {
        EmitCondEval(e, d.cond);
        e.EmitSubImm32(kWZR, kW10, 0, true); // CMP W10, #0
        falseAt = e.EmitBCondPlaceholder(kCondEq);
    }
    EmitSpecialCall(e,
                    d.mnemonic == Mnemonic::Mrc ? StaticSpecialOp::Mrc : StaticSpecialOp::Mcr,
                    raw, addr);
    // w0 != 0 -> exception taken: keep the R15 written by the helper.
    e.EmitSubImm32(kWZR, 0, 0, true); // CMP W0, #0
    const size_t tookAt = e.EmitBCondPlaceholder(kCondNe);
    EmitCycleCallImm(e, StaticCycleOp::Internal,
                     d.mnemonic == Mnemonic::Mrc ? 3u : 2u, addr);
    EmitStoreR15(e, addr + 8u);
    EmitEpilogue(e);
    e.PatchBranch(tookAt, static_cast<int32_t>(e.Offset() - tookAt));
    EmitEpilogue(e);
    if (falseAt != kNoPatch) {
        e.PatchBranch(falseAt, static_cast<int32_t>(e.Offset() - falseAt));
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitStoreR15(e, addr + 8u);
        EmitEpilogue(e);
    }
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
        EmitMemoryCall(e, ReadOpFor(d.mnemonic), kW2, kWZR, addr);
        EmitCheckAbort(e);
        if (writeback) {
            EmitLoadGuestReg(e, d.rn, kW1);
            EmitAddSigned(e, kW2, kW1, offset);
            EmitStoreGuestReg(e, d.rn, kW2);
        }
        EmitStoreGuestReg(e, d.rd, 0);
    } else {
        EmitLoadGuestReg(e, d.rd, kW3);
        EmitMemoryCall(e, WriteOpFor(d.mnemonic), kW2, kW3, addr);
        EmitCheckAbort(e);
        if (writeback) {
            EmitLoadGuestReg(e, d.rn, kW1);
            EmitAddSigned(e, kW2, kW1, offset);
            EmitStoreGuestReg(e, d.rn, kW2);
        }
    }
}

uint32_t PopCount16(uint32_t value) {
    uint32_t count = 0;
    for (uint32_t i = 0; i < 16u; ++i) count += (value >> i) & 1u;
    return count;
}

void EmitMultipleMemory(AArch64Emitter& e, bool load, uint32_t rn, uint32_t regList,
                        bool pre, bool up, bool writeback, bool thumbList, uint32_t addr) {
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
            EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2, kWZR, addr);
            EmitCheckAbort(e);
            EmitStoreGuestReg(e, guestReg, 0);
        } else {
            EmitLoadGuestReg(e, guestReg, kW3);
            EmitMemoryCall(e, WriteOpFor(Mnemonic::Str, ordinal != 0), kW2, kW3, addr);
            EmitCheckAbort(e);
        }
        ++ordinal;
    }
    if (writeback) {
        EmitLoadGuestReg(e, rn, kW1);
        EmitAddSigned(e, kW2, kW1, up ? static_cast<int32_t>(4u * count)
                                      : -static_cast<int32_t>(4u * count));
        EmitStoreGuestReg(e, rn, kW2);
    }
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
    const bool load = IsLoadMemory(d.mnemonic);
    size_t guard = kNoPatch;
    if (d.cond != 0xEu) guard = EmitCondGuard(e, d.cond);
    if (IsSingleMemory(d.mnemonic)) {
        EmitArmSingleMemory(e, d, raw, addr);
    } else {
        EmitMultipleMemory(e, load, d.rn, raw & 0xFFFFu,
                           (raw & (1u << 24)) != 0u, (raw & (1u << 23)) != 0u,
                           (raw & (1u << 21)) != 0u, false, addr);
    }
    EmitCycleCallImm(e, load ? StaticCycleOp::DataLoad : StaticCycleOp::DataStore, 0u, addr);
    if (guard != kNoPatch) {
        const size_t endAt = e.EmitBPlaceholder();
        e.PatchBranch(guard, static_cast<int32_t>(e.Offset() - guard));
        // Predicated-off ARM instruction: interpreter/JIT costs AddCycles_C.
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        e.PatchBranch(endAt, static_cast<int32_t>(e.Offset() - endAt));
    }
    EmitCheckpoint(e, addr + 8u);
}

void EmitArmBranch(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr) {
    const bool link = d.mnemonic == Mnemonic::Bl;
    const uint32_t target = d.imm & ~3u;
    if (d.cond == 0xEu) {
        if (link) EmitStoreR14(e, addr + 4u);
        EmitSpecialCall(e, StaticSpecialOp::Jump, target, addr);
        EmitEpilogue(e);
        return;
    }
    EmitCondEval(e, d.cond); // kW10 = taken
    e.EmitSubImm32(kWZR, kW10, 0, true);
    const size_t falseAt = e.EmitBCondPlaceholder(kCondEq);
    if (link) EmitStoreR14(e, addr + 4u);
    EmitSpecialCall(e, StaticSpecialOp::Jump, target, addr);
    EmitEpilogue(e);
    e.PatchBranch(falseAt, static_cast<int32_t>(e.Offset() - falseAt));
    // Not taken: interpreter's conditional false path is AddCycles_C, fall through.
    EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
    EmitStoreR15(e, addr + 8u);
    EmitEpilogue(e);
}

void EmitArmTerminator(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr) {
    if (d.mnemonic == Mnemonic::B || d.mnemonic == Mnemonic::Bl) {
        EmitArmBranch(e, d, addr);
    } else {
        const bool link = d.mnemonic == Mnemonic::Blx;
        EmitLoadGuestReg(e, d.rm, kW9);
        EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);
        // A_BLX_REG writes LR *after* JumpTo; BX leaves LR untouched.
        if (link) EmitStoreR14(e, addr + 4u);
        EmitEpilogue(e);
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
            EmitMemoryCall(e, ReadOpFor(d.mnemonic), kW2, kWZR, addr);
            EmitCheckAbort(e);
            EmitStoreGuestReg(e, d.rd, 0);
        } else {
            EmitLoadGuestReg(e, d.rd, kW3);
            EmitMemoryCall(e, WriteOpFor(d.mnemonic), kW2, kW3, addr);
            EmitCheckAbort(e);
        }
        EmitCycleCallImm(e, load ? StaticCycleOp::DataLoad : StaticCycleOp::DataStore, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
        return;
    }

    bool load = true;
    if (d.mnemonic == Mnemonic::Push) {
        EmitMultipleMemory(e, false, 13u, d.imm, true, false, true, true, addr);
        load = false;
    } else if (d.mnemonic == Mnemonic::Pop) {
        EmitMultipleMemory(e, true, 13u, d.imm, false, true, true, true, addr);
        load = true;
    } else {
        load = d.mnemonic == Mnemonic::Ldm;
        EmitMultipleMemory(e, load, d.rn, d.imm, false, true, true, false, addr);
    }
    EmitCycleCallImm(e, load ? StaticCycleOp::DataLoad : StaticCycleOp::DataStore, 0u, addr);
    EmitCheckpoint(e, addr + 4u);
}

// Thumb format 1 (immediate shift) and format 4 register shifts
// (LSL/LSR/ASR/ROR): result -> Rd, flags N/Z from result and C from the
// shifter (V preserved), matching T_LSL_IMM / T_LSL_REG and friends.
void EmitThumbShift(AArch64Emitter& e, const DecodedInstr& d, uint16_t hw, uint32_t addr) {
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
    // T_*_REG shift-by-register costs AddCycles_CI(1); immediate shifts cost
    // AddCycles_C.
    EmitCycleCallImm(e, immForm ? StaticCycleOp::Code : StaticCycleOp::Internal,
                     immForm ? 0u : 1u, addr);
    EmitCheckpoint(e, addr + 4u);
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
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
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
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
        return;
    }
    if ((hw & 0xFC00u) == 0x4000u) {
        // Format 4: ALU operations
        if (d.mnemonic == Mnemonic::Mul) {
            // T_MUL_REG: Rd = Rd * Rm; N,Z from result; C preserved on ARM9,
            // cleared on ARM7. ARM9 costs AddCycles_CI(3); ARM7 varies with
            // the old Rd value.
            EmitLoadGuestReg(e, d.rd, kW1);
            if (cpuNum == 1u) EmitMovReg32(e, kW9, kW1); // old Rd for cycle count
            EmitLoadGuestReg(e, d.rm, kW2);
            e.EmitMadd32(kW3, kW1, kW2, kWZR);
            EmitLogicalFlags(e, cpuNum == 1u ? 0 : -1);
            EmitStoreGuestReg(e, d.rd, kW3);
            if (cpuNum == 1u) {
                EmitCycleCallMul(e, static_cast<uint32_t>(StaticArm7MulKind::ThumbMul), kW9, addr);
            } else {
                EmitCycleCallImm(e, StaticCycleOp::Internal, 3u, addr);
            }
            EmitCheckpoint(e, addr + 4u);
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
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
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
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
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
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitCheckpoint(e, addr + 4u);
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
    EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
    EmitCheckpoint(e, addr + 4u);
}

// Thumb POP that includes PC: loads the low register list and PC through the
// data-bus helper, then mirrors T_POP exactly: ARM7 forces pc |= 1; JumpTo(pc)
// happens *before* the SP update and AddCycles_CDI, so CycleHelper uses the
// DataLoadPostJump form (CPU CodeCycles/CPSR/Region state left by JumpTo, while
// DataCycles/DataRegion come from the pop).
void EmitThumbPopPc(AArch64Emitter& e, const DecodedInstr& d, uint32_t cpuNum,
                    uint32_t addr) {
    const uint32_t regList = d.imm & 0xFFu;
    uint32_t ordinal = 0;
    for (uint32_t r = 0; r < 8u; ++r) {
        if ((regList & (1u << r)) == 0u) continue;
        EmitLoadGuestReg(e, 13, kW1);
        EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(ordinal * 4u));
        EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2, kWZR, addr);
        EmitCheckAbort(e);
        EmitStoreGuestReg(e, r, 0);
        ++ordinal;
    }
    // PC slot read; park the value in R15's state slot across helper calls.
    EmitLoadGuestReg(e, 13, kW1);
    EmitAddSigned(e, kW2, kW1, static_cast<int32_t>(ordinal * 4u));
    EmitMemoryCall(e, ReadOpFor(Mnemonic::Ldr, ordinal != 0), kW2, kWZR, addr);
    EmitCheckAbort(e);
    EmitStoreGuestReg(e, 15, 0);

    EmitLoadGuestReg(e, 15, kW9);
    if (cpuNum == 1u) {
        EmitMovImm32(e, kW6, 1u);
        e.EmitAluReg32(AArch64Emitter::AluOp32::Orr, kW9, kW9, kW6, false);
    }
    EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);

    // SP update and AddCycles_CDI after the jump (melonDS T_POP order).
    EmitLoadGuestReg(e, 13, kW1);
    EmitAddSigned(e, kW2, kW1, static_cast<int32_t>((ordinal + 1u) * 4u));
    EmitStoreGuestReg(e, 13, kW2);
    EmitCycleCallImm(e, StaticCycleOp::DataLoadPostJump, 0u, addr);
    EmitEpilogue(e);
}

// Thumb BL/BLX 32-bit pair. Mirrors T_BL_LONG_1 / T_BL_LONG_2:
//   first halfword: AddCycles_C
//   LR = (addr + 4) | 1 (always a Thumb return address)
//   BL:  target | 1 -> stays Thumb (R15 = (target & ~1) + 2, T = 1)
//   BLX: switches to ARM (R15 = (target & ~3) + 4, T = 0); on ARM7 the pair
//        always behaves as BL. JumpTo adds the pipeline refill cycles.
void EmitThumbBlPair(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                     uint32_t cpuNum) {
    const uint32_t target = d.imm;
    const bool isBl = d.mnemonic == Mnemonic::Bl;
    const bool armTarget = !isBl && cpuNum != 1u;
    EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr); // T_BL_LONG_1
    EmitStoreR14(e, (addr + 4u) | 1u);
    const uint32_t jumpTarget = armTarget ? (target & ~1u) : ((target & ~1u) | 1u);
    // T_BL_LONG_2 executes at the second halfword (addr + 2): pipeline PC = addr + 6.
    EmitSpecialCall(e, StaticSpecialOp::Jump, jumpTarget, addr + 2u);
    EmitEpilogue(e);
}

void EmitThumbTerminator(AArch64Emitter& e, const DecodedInstr& d, uint32_t addr,
                         uint32_t cpuNum) {
    using Op = AArch64Emitter::AluOp32;
    if (d.mnemonic == Mnemonic::Swi) {
        EmitSpecialCall(e, StaticSpecialOp::Svc, d.raw & 0xFFFFu, addr);
        EmitEpilogue(e);
        return;
    }
    if (d.mnemonic == Mnemonic::Pop) {
        EmitThumbPopPc(e, d, cpuNum, addr);
        return;
    }
    if (d.mnemonic == Mnemonic::Bx) {
        EmitLoadGuestReg(e, d.rm, kW9);
        EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);
        EmitEpilogue(e);
        return;
    }
    if (d.mnemonic == Mnemonic::Blx) {
        // T_BLX_REG: LR = (addr + 4) - 1 = addr + 3 written after JumpTo(Rm).
        EmitLoadGuestReg(e, d.rm, kW9);
        EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);
        EmitStoreR14(e, addr + 3u);
        EmitEpilogue(e);
        return;
    }
    if (d.mnemonic == Mnemonic::Mov || d.mnemonic == Mnemonic::Add) {
        // Format 5: T_MOV_HIREG / T_ADD_HIREG: AddCycles_C then JumpTo(value | 1).
        if (d.mnemonic == Mnemonic::Mov) {
            EmitLoadGuestReg(e, d.rm, kW9);
        } else {
            EmitLoadGuestReg(e, d.rm, kW9);
            EmitMovImm32(e, kW6, addr + 4u); // pipeline PC
            e.EmitAluReg32(Op::Add, kW9, kW9, kW6, false);
        }
        EmitMovImm32(e, kW6, 1u);
        e.EmitAluReg32(Op::Orr, kW9, kW9, kW6, false);
        EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
        EmitSpecialCallReg(e, StaticSpecialOp::Jump, kW9, addr);
        EmitEpilogue(e);
        return;
    }
    // Conditional / unconditional branch: T_BCOND taken -> JumpTo no AddCycles_C;
    // not taken -> AddCycles_C + fall through. T_B always JumpTo.
    if (d.cond == 0xEu) {
        EmitSpecialCall(e, StaticSpecialOp::Jump, d.imm | 1u, addr);
        EmitEpilogue(e);
        return;
    }
    EmitCondEval(e, d.cond); // kW10 = taken
    e.EmitSubImm32(kWZR, kW10, 0, true);
    const size_t falseAt = e.EmitBCondPlaceholder(kCondEq);
    EmitSpecialCall(e, StaticSpecialOp::Jump, d.imm | 1u, addr);
    EmitEpilogue(e);
    e.PatchBranch(falseAt, static_cast<int32_t>(e.Offset() - falseAt));
    EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
    EmitStoreR15(e, addr + 4u);
    EmitEpilogue(e);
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
        EmitCountInstr(e);

        if (IsMulMnemonic(d.mnemonic)) {
            EmitArmMul(e, d, raw, addr, cpuNum);
            continue;
        }
        if (IsDpMnemonic(d.mnemonic)) {
            if (isTerm) {
                EmitArmAluPc(e, d, raw, addr);
                terminated = true;
                break;
            }
            const bool extraInternal = d.shifted && d.shiftByReg && !d.immediate;
            if (extraInternal && d.cond != 0xEu) {
                const size_t guard = EmitCondGuard(e, d.cond);
                EmitArmAlu(e, d, raw);
                EmitCycleCallImm(e, StaticCycleOp::Internal, 1u, addr);
                const size_t endAt = e.EmitBPlaceholder();
                e.PatchBranch(guard, static_cast<int32_t>(e.Offset() - guard));
                // Predicated-off: AddCycles_C only (no internal shift cycle).
                EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
                e.PatchBranch(endAt, static_cast<int32_t>(e.Offset() - endAt));
            } else {
                const size_t guard = EmitCondGuard(e, d.cond);
                EmitArmAlu(e, d, raw);
                FinishCondGuard(e, guard);
                EmitCycleForAlu(e, extraInternal, addr);
            }
            EmitCheckpoint(e, addr + 8u);
            continue;
        }
        if (d.mnemonic == Mnemonic::Mrs || d.mnemonic == Mnemonic::Msr) {
            const size_t guard = EmitCondGuard(e, d.cond);
            EmitArmSpecial(e, d, raw, addr);
            FinishCondGuard(e, guard);
            EmitCycleCallImm(e, StaticCycleOp::Code, 0u, addr);
            EmitCheckpoint(e, addr + 8u);
            continue;
        }
        if (d.mnemonic == Mnemonic::Mrc || d.mnemonic == Mnemonic::Mcr) {
            EmitArmCpTransfer(e, d, raw, addr);
            terminated = true;
            break;
        }
        if (d.mnemonic == Mnemonic::Swi) {
            EmitSpecialCall(e, StaticSpecialOp::Svc, raw, addr);
            EmitEpilogue(e);
            terminated = true;
            break;
        }
        if (isTerm) {
            EmitArmTerminator(e, d, addr);
            terminated = true;
            break;
        }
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
    }

    if (instrCount == 0u) return result;
    if (!terminated) {
        EmitStoreR15(e, guestAddr + offset + 4u);
        EmitEpilogue(e);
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
        EmitCountInstr(e);

        if (isPair) {
            EmitThumbBlPair(e, d, addr, cpuNum);
            terminated = true;
            break;
        }
        if (isTerm) {
            if (d.mnemonic == Mnemonic::Pop) memoryOpCount += PopCount16(d.imm);
            EmitThumbTerminator(e, d, addr, cpuNum);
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
            EmitThumbShift(e, d, hw, addr);
            continue;
        }
        EmitThumbAlu(e, d, hw, addr, cpuNum);
    }

    if (instrCount == 0u) return result;
    if (!terminated) {
        EmitStoreR15(e, guestAddr + offset + 2u);
        EmitEpilogue(e);
    }

    result.supported = true;
    result.bytesConsumed = offset;
    result.instrCount = instrCount;
    result.memoryOpCount = memoryOpCount;
    result.code = e.Code();
    return result;
}

} // namespace flip::staticaot
