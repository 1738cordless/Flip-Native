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
    Mov, Mvn, Add, Sub, Adc, Sbc, Rsb, And, Orr, Eor, Bic,
    Cmp, Cmn, Tst, Teq, Mul,
    Ldr, Str, Ldrb, Strb, Ldrh, Strh, Ldm, Stm, Push, Pop,
    B, Bl, Bx, Blx, Swi, Unsupported
};

struct DecodedInstr {
    uint32_t addr = 0;       // address of this instruction
    uint32_t raw = 0;        // raw encoding (ARM 32-bit word / Thumb 16-bit halfword)
    uint8_t length = 0;      // 4 (ARM), 2 (Thumb-1), 4 (Thumb-2 rejected) bytes
    Isa isa = Isa::Arm;
    Mnemonic mnemonic = Mnemonic::Unsupported;
    Flow flow = Flow::Seq;
    uint8_t cond = 0xE;      // condition field (0xE = always for non-conditional encodings)
    uint8_t rd = 0, rn = 0, rm = 0, rs = 0;  // 0xFF = not applicable
    uint32_t imm = 0;        // branch target (absolute) or immediate/shift operand
    bool immediate = false;  // true when the operand is an immediate value or static target
    bool writesPc = false;   // instruction writes PC
    bool eligibleStage1 = false; // stage-1 conservative subset (NdsRomAnalyzer parity)
};

// Decode one ARM (A1) instruction at `addr`.
DecodedInstr DecodeArm(uint32_t instr, uint32_t addr);

// Decode one 16-bit Thumb-1 instruction at `addr`. A 32-bit Thumb-2 prefix
// (top 5 bits 11101/11110/11111) is reported as Unsupported with length 4 and
// eligibleStage1 == false.
DecodedInstr DecodeThumb16(uint16_t instr, uint32_t addr);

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
