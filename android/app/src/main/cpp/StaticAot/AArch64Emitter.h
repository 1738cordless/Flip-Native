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

private:
    std::vector<uint8_t> code_;
};

} // namespace flip::staticaot
