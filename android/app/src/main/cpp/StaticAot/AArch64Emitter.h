// Flip Native - Static AOT recompiler (Phase 4b foundation)
// Minimal little-endian AArch64 instruction emitter.
//
// Only the handful of primitives needed to bootstrap static codegen are provided.
// All register operands are 64-bit (X registers, 0-30; 31 is XZR/SP as encoded).
// Branch offsets are signed byte offsets relative to the emitted instruction.
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace flip::staticaot {

class AArch64Emitter {
public:
    AArch64Emitter() = default;

    void Clear();
    size_t Size() const { return code_.size(); }
    uint32_t Offset() const { return static_cast<uint32_t>(code_.size()); }
    const std::vector<uint8_t>& Code() const { return code_; }
    std::vector<uint32_t> Words() const;

    // Raw 32-bit instruction word, emitted little-endian.
    void Emit32(uint32_t insn);

    // 64-bit wide moves. shift must be 0, 16, 32 or 48.
    void EmitMovz(uint32_t rd, uint16_t imm16, uint32_t shift = 0);
    void EmitMovk(uint32_t rd, uint16_t imm16, uint32_t shift = 0);

    // 64-bit add/sub immediate, no shift. imm12 must fit in 12 bits.
    void EmitAddImm(uint32_t rd, uint32_t rn, uint32_t imm12);
    void EmitSubImm(uint32_t rd, uint32_t rn, uint32_t imm12);

    // 64-bit unsigned-offset load/store, byteOffset must be a multiple of 8 and
    // fit in the 12-bit unsigned scaled field (0..32760).
    void EmitLdrImm(uint32_t rt, uint32_t rn, uint32_t byteOffset);
    void EmitStrImm(uint32_t rt, uint32_t rn, uint32_t byteOffset);

    // Unconditional B: signed byte offset relative to this instruction.
    void EmitB(int32_t byteOffset);
    // Conditional B.cond: cond is the 4-bit condition code (0=EQ .. 14=AL).
    void EmitB(uint32_t cond, int32_t byteOffset);
    void EmitBlr(uint32_t rn);
    void EmitBr(uint32_t rn);
    void EmitRet(uint32_t rn = 30);

    // ---- 32-bit (W register) helpers used by StaticAotCodegen ----
    // All operate on the lower 32 bits of the guest register set.
    void EmitMovz32(uint32_t rd, uint16_t imm16, uint32_t shift = 0);
    void EmitMovk32(uint32_t rd, uint16_t imm16, uint32_t shift = 0);
    // 32-bit add/sub immediate. imm12 must fit in 12 bits.
    void EmitAddImm32(uint32_t rd, uint32_t rn, uint32_t imm12, bool setFlags = false);
    void EmitSubImm32(uint32_t rd, uint32_t rn, uint32_t imm12, bool setFlags = false);
    // 32-bit unsigned-offset load/store, byteOffset multiple of 4, 0..16380.
    void EmitLdr32Imm(uint32_t rt, uint32_t rn, uint32_t byteOffset);
    void EmitStr32Imm(uint32_t rt, uint32_t rn, uint32_t byteOffset);

    enum class AluOp32 : uint8_t { Add, Sub, Adc, Sbc, And, Orr, Eor, Bic, Orn };
    // 32-bit register-register ALU op (shifted-register form with LSL #0).
    // setFlags emits the flag-setting variant (ADDS/SUBS/ADCS/SBCS/ANDS/...).
    void EmitAluReg32(AluOp32 op, uint32_t rd, uint32_t rn, uint32_t rm, bool setFlags = false);

    // 32-bit logical/bitfield shifts by immediate (shift 1..31).
    void EmitLslImm32(uint32_t rd, uint32_t rn, uint32_t shift);
    void EmitLsrImm32(uint32_t rd, uint32_t rn, uint32_t shift);

    // CSET Wd, cond (cond 0..14). Does not modify flags.
    void EmitCset32(uint32_t rd, uint32_t cond);

    // ---- Phase 6 multiply / long-shift helpers ----
    // MADD Wd, Wn, Wm, Wa  (Rd = Rn * Rm + Ra)
    void EmitMadd32(uint32_t rd, uint32_t rn, uint32_t rm, uint32_t ra);
    // UMADDL Xd, Wn, Wm, Xa  (unsigned 32x32+64 -> 64)
    void EmitUmaddl64(uint32_t rd, uint32_t rn, uint32_t rm, uint32_t ra);
    // SMADDL Xd, Wn, Wm, Xa  (signed 32x32+64 -> 64)
    void EmitSmaddl64(uint32_t rd, uint32_t rn, uint32_t rm, uint32_t ra);
    // LSR Xd, Xn, #shift (shift 1..63)
    void EmitLsrImm64(uint32_t rd, uint32_t rn, uint32_t shift);
    // ORR Xd, Xn, Xm, LSL #shift (shift 0..63)
    void EmitOrrShifted64(uint32_t rd, uint32_t rn, uint32_t rm, uint32_t shift);

    // Branch placeholders for forward/backward patching. Both emit a branch
    // with a zero displacement and return its byte offset; PatchBranch writes
    // the displacement (relative to the returned offset) once the target is
    // known.
    size_t EmitBPlaceholder();
    size_t EmitBCondPlaceholder(uint32_t cond);
    void PatchBranch(size_t at, int32_t byteOffset);

private:
    std::vector<uint8_t> code_;
};

} // namespace flip::staticaot
