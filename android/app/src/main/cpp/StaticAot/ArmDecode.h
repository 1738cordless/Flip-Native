// Flip Native - Static AOT recompiler (Phase 4b foundation)
// Shared ARMv4T/ARMv5TE + Thumb-1 decoder.
//
// Decode-only, host-testable, no runtime dependencies on the emulator layer.
// The stage-1 eligibility predicate mirrors exactly the conservative subset used
// by the block scanner in NdsRomAnalyzer.cpp (IsArmInstrStaticEligible /
// IsThumb16InstrStaticEligible): any unsupported, shifted, register-shift,
// coprocessor, Thumb-2, PC-writing or otherwise unpredictable form is reported
// with eligibleStage1 == false. The flow classification mirrors DecodeArm /
// DecodeThumb16 of that scanner so block extraction stays consistent.
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace flip::staticaot {

enum class Isa : uint8_t { Arm, Thumb };

enum class Flow : uint8_t {
    Seq,       // continues to the next instruction
    Branch,    // static target, no link, no fallthrough
    Call,      // static target, link register written, falls through
    Return,    // indirect branch through LR/stack (no static target)
    Indirect,  // indirect jump / pop pc / ldr pc (terminator, no static target)
    Swi,       // software interrupt
    Trap,      // undefined / permanently undefined encoding
};

enum class Mnemonic : uint8_t {
    Mov, Mvn, Add, Sub, Adc, Sbc, Rsb, Rsc, And, Orr, Eor, Bic,
    Cmp, Cmn, Tst, Teq, Mul, Mla, Umull, Umlal, Smull, Smlal,
    Lsl, Lsr, Asr, Ror, Neg,
    Mrs, Msr, Mrc, Mcr,
    Ldr, Str, Ldrb, Strb, Ldrh, Strh, Ldm, Stm, Push, Pop,
    B, Bl, Bx, Blx, Swi, Unsupported
};

// ARM/Thumb shift types for register-shifted operands (bits 6:5 of the ARM
// encoding, shared with the runtime shift helper's op field).
enum ShiftType : uint8_t { kShiftLsl = 0, kShiftLsr = 1, kShiftAsr = 2, kShiftRor = 3 };

struct DecodedInstr {
    uint32_t addr = 0;       // address of this instruction
    uint32_t raw = 0;        // raw encoding (ARM 32-bit word / Thumb 16-bit halfword;
                             // Thumb-2 pair: hw1 | (hw2 << 16))
    uint8_t length = 0;      // 4 (ARM), 2 (Thumb-1), 4 (Thumb-2 / BL pair) bytes
    Isa isa = Isa::Arm;
    Mnemonic mnemonic = Mnemonic::Unsupported;
    Flow flow = Flow::Seq;
    uint8_t cond = 0xE;      // condition field (0xE = always for non-conditional encodings)
    uint8_t rd = 0, rn = 0, rm = 0, rs = 0;  // 0xFF = not applicable
    uint32_t imm = 0;        // branch target (absolute) or immediate/shift operand
    bool immediate = false;  // true when the operand is an immediate value or static target
    bool writesPc = false;   // instruction writes PC
    bool eligibleStage1 = false; // stage-1 conservative subset (NdsRomAnalyzer parity)

    // Shifted register operands (ARM data processing, Thumb format 1/4 shifts).
    uint8_t shiftType = 0;   // ShiftType
    uint8_t shiftAmount = 0; // immediate shift amount (5-bit field)
    bool shifted = false;    // register operand carries an explicit shift encoding
    bool shiftByReg = false; // shift amount comes from register `rs` (low 8 bits)

    // Multiply variants. For Mla: rd = Rd (19:16), rn = Ra (15:12), rm, rs.
    // For long multiplies: rd = RdHi (19:16), rn = RdLo (15:12), rm, rs.
    bool longMul = false;    // UMULL/UMLAL/SMULL/SMLAL (64-bit result)
    bool signedMul = false;  // SMULL/SMLAL (otherwise unsigned)
    bool accumulate = false; // MLA/UMLAL/SMLAL
};

// Decode one ARM (A1) instruction at `addr`.
DecodedInstr DecodeArm(uint32_t instr, uint32_t addr);

// Decode one 16-bit Thumb-1 instruction at `addr`. A 32-bit Thumb-2 prefix
// (top 5 bits 11101/11110/11111) is reported as Unsupported with length 4 and
// eligibleStage1 == false.
DecodedInstr DecodeThumb16(uint16_t instr, uint32_t addr);

// Decode a 32-bit Thumb encoding from its two halfwords. Only the Thumb-1
// BL/BLX pair (prefix 11110, suffix 11111) is decoded; every other Thumb-2
// encoding is reported as Unsupported with length 4.
DecodedInstr DecodeThumb32(uint16_t hw1, uint16_t hw2, uint32_t addr);

// Convenience predicate: equivalent to d.eligibleStage1 (kept for callers).
bool IsStage1Eligible(const DecodedInstr& d);

// Linearly decode a code block. `thumb` selects Thumb-1 (2-byte) or ARM
// (4-byte) decoding. Decoding stops after the first control-flow instruction
// (any flow other than Seq, including Call), or when the remaining bytes are
// too short for a complete instruction. Returns each decoded instruction in
// order. Lengths: an ARM instruction is decoded only when 4 bytes remain; in
// Thumb a trailing single byte is ignored. A Thumb-2 prefix is emitted as a
// single length-4 Unsupported instruction and stops the block (never stage-1
// code).
std::vector<DecodedInstr> DecodeBlock(const uint8_t* bytes, size_t size, bool thumb,
                                      uint32_t baseAddr);

} // namespace flip::staticaot
