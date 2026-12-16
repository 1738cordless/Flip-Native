// Flip Native - Static AOT recompiler (Phase 4b foundation)
// Minimal AArch64 encoder primitives. See AArch64Emitter.h.
#include "AArch64Emitter.h"

#include <cassert>

namespace flip::staticaot {

void AArch64Emitter::Clear() { code_.clear(); }

void AArch64Emitter::Emit32(uint32_t insn) {
    code_.push_back(static_cast<uint8_t>(insn & 0xFFu));
    code_.push_back(static_cast<uint8_t>((insn >> 8) & 0xFFu));
    code_.push_back(static_cast<uint8_t>((insn >> 16) & 0xFFu));
    code_.push_back(static_cast<uint8_t>((insn >> 24) & 0xFFu));
}

std::vector<uint32_t> AArch64Emitter::Words() const {
    std::vector<uint32_t> out;
    out.reserve(code_.size() / 4u);
    for (size_t i = 0; i + 4u <= code_.size(); i += 4u) {
        out.push_back(static_cast<uint32_t>(code_[i]) |
                      (static_cast<uint32_t>(code_[i + 1u]) << 8) |
                      (static_cast<uint32_t>(code_[i + 2u]) << 16) |
                      (static_cast<uint32_t>(code_[i + 3u]) << 24));
    }
    return out;
}

void AArch64Emitter::EmitMovz(uint32_t rd, uint16_t imm16, uint32_t shift) {
    assert(rd < 32u);
    assert(shift <= 48u && (shift % 16u) == 0u);
    const uint32_t hw = (shift >> 4) & 0x3u;
    // MOVZ Xd, #imm16, LSL #shift
    Emit32(0xD2800000u | (hw << 21) | (static_cast<uint32_t>(imm16) << 5) | rd);
}

void AArch64Emitter::EmitMovk(uint32_t rd, uint16_t imm16, uint32_t shift) {
    assert(rd < 32u);
    assert(shift <= 48u && (shift % 16u) == 0u);
    const uint32_t hw = (shift >> 4) & 0x3u;
    // MOVK Xd, #imm16, LSL #shift
    Emit32(0xF2800000u | (hw << 21) | (static_cast<uint32_t>(imm16) << 5) | rd);
}

void AArch64Emitter::EmitAddImm(uint32_t rd, uint32_t rn, uint32_t imm12) {
    assert(rd < 32u && rn < 32u);
    assert(imm12 <= 0xFFFu);
    // ADD Xd, Xn, #imm12
    Emit32(0x91000000u | (imm12 << 10) | (rn << 5) | rd);
}

void AArch64Emitter::EmitSubImm(uint32_t rd, uint32_t rn, uint32_t imm12) {
    assert(rd < 32u && rn < 32u);
    assert(imm12 <= 0xFFFu);
    // SUB Xd, Xn, #imm12
    Emit32(0xD1000000u | (imm12 << 10) | (rn << 5) | rd);
}

void AArch64Emitter::EmitLdrImm(uint32_t rt, uint32_t rn, uint32_t byteOffset) {
    assert(rt < 32u && rn < 32u);
    assert((byteOffset % 8u) == 0u && byteOffset <= 32760u);
    const uint32_t imm12 = (byteOffset >> 3) & 0xFFFu;
    // LDR Xt, [Xn, #byteOffset] (unsigned immediate, scaled by 8)
    Emit32(0xF9400000u | (imm12 << 10) | (rn << 5) | rt);
}

void AArch64Emitter::EmitStrImm(uint32_t rt, uint32_t rn, uint32_t byteOffset) {
    assert(rt < 32u && rn < 32u);
    assert((byteOffset % 8u) == 0u && byteOffset <= 32760u);
    const uint32_t imm12 = (byteOffset >> 3) & 0xFFFu;
    // STR Xt, [Xn, #byteOffset] (unsigned immediate, scaled by 8)
    Emit32(0xF9000000u | (imm12 << 10) | (rn << 5) | rt);
}

void AArch64Emitter::EmitB(int32_t byteOffset) {
    assert((byteOffset % 4) == 0);
    const int32_t imm26 = byteOffset / 4;
    assert(imm26 >= -(1 << 25) && imm26 < (1 << 25));
    // B label
    Emit32(0x14000000u | (static_cast<uint32_t>(imm26) & 0x03FFFFFFu));
}

void AArch64Emitter::EmitB(uint32_t cond, int32_t byteOffset) {
    assert(cond <= 15u);
    assert((byteOffset % 4) == 0);
    const int32_t imm19 = byteOffset / 4;
    assert(imm19 >= -(1 << 18) && imm19 < (1 << 18));
    // B.cond label
    Emit32(0x54000000u | ((static_cast<uint32_t>(imm19) & 0x7FFFFu) << 5) | cond);
}

void AArch64Emitter::EmitBlr(uint32_t rn) {
    assert(rn < 32u);
    // BLR Xn
    Emit32(0xD63F0000u | (rn << 5) | 0u);
}

void AArch64Emitter::EmitBr(uint32_t rn) {
    assert(rn < 32u);
    // BR Xn
    Emit32(0xD61F0000u | (rn << 5) | 0u);
}

void AArch64Emitter::EmitRet(uint32_t rn) {
    assert(rn < 32u);
    // RET Xn (default X30 = LR)
    Emit32(0xD65F0000u | (rn << 5) | 0u);
}

} // namespace flip::staticaot
