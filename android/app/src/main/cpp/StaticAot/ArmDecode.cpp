// Flip Native - Static AOT recompiler (Phase 4b foundation)
// Shared ARMv4T/ARMv5TE + Thumb-1 decoder. See ArmDecode.h.
#include "ArmDecode.h"

namespace flip::staticaot {
namespace {

constexpr uint8_t kNoReg = 0xFF;

inline bool IsTestOp(uint32_t opcode) { return opcode >= 8u && opcode <= 11u; }

inline Mnemonic DpMnemonic(uint32_t opcode) {
    switch (opcode) {
        case 0x0: return Mnemonic::And;
        case 0x1: return Mnemonic::Eor;
        case 0x2: return Mnemonic::Sub;
        case 0x3: return Mnemonic::Rsb;
        case 0x4: return Mnemonic::Add;
        case 0x5: return Mnemonic::Adc;
        case 0x6: return Mnemonic::Sbc;
        case 0x7: return Mnemonic::Rsc;
        case 0x8: return Mnemonic::Tst;
        case 0x9: return Mnemonic::Teq;
        case 0xA: return Mnemonic::Cmp;
        case 0xB: return Mnemonic::Cmn;
        case 0xC: return Mnemonic::Orr;
        case 0xD: return Mnemonic::Mov;
        case 0xE: return Mnemonic::Bic;
        case 0xF: return Mnemonic::Mvn;
        default: return Mnemonic::Unsupported;
    }
}

inline uint32_t Ror32(uint32_t value, unsigned amount) {
    amount &= 31u;
    if (amount == 0u) return value;
    return (value >> amount) | (value << (32u - amount));
}

inline uint32_t ReadU16LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8);
}

inline uint32_t ReadU32LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) | (static_cast<uint32_t>(p[3]) << 24);
}

// Mirrors IsArmInstrStaticEligible() in NdsRomAnalyzer.cpp exactly (same conservative
// stage-1 subset). Kept as a private copy so the decoder has no link dependency on the
// analyzer translation unit.
bool ArmEligible(uint32_t instr) {
    const uint32_t cond = (instr >> 28) & 0xFu;
    const uint32_t op = (instr >> 24) & 0xFu;
    const uint32_t bits27_26 = (instr >> 26) & 0x3u;
    const uint32_t bits27_25 = (instr >> 25) & 0x7u;
    const uint32_t rd = (instr >> 12) & 0xFu;
    const uint32_t rn = (instr >> 16) & 0xFu;
    const uint32_t rm = instr & 0xFu;

    if (cond == 0xFu) {
        return op == 0xFu;
    }
    if (op == 0xAu || op == 0xBu) return true;
    if (op == 0xFu) return true;
    if ((instr & 0x0FFFFFF0u) == 0x012FFF10u || (instr & 0x0FFFFFF0u) == 0x012FFF30u) {
        return rm != 0xFu;
    }
    if (bits27_25 == 0x3u) {
        return false;
    }
    if (bits27_26 == 0x0u && bits27_25 == 0x0u) {
        if ((instr & 0x00000FF0u) == 0x00000000u) {
            const uint32_t opcode = (instr >> 21) & 0xFu;
            const bool sBit = (instr & 0x00100000u) != 0u;
            if (opcode == 0x7u) return false;
            const bool testOp = opcode >= 8u && opcode <= 11u;
            if (testOp && !sBit) return false;
            if (!testOp && rd == 0xFu) return false;
            const bool usesRn = !(opcode == 0xDu || opcode == 0xFu);
            if (usesRn && rn == 0xFu) return false;
            if (rm == 0xFu) return false;
            return true;
        }
        if ((instr & 0x00000090u) == 0x00000090u) {
            const uint32_t subOp = (instr >> 5) & 0x3u;
            if (subOp == 0x0u) {
                if ((instr & 0x0FE000F0u) != 0x00000090u) return false;
                const uint32_t rs = (instr >> 8) & 0xFu;
                return rd != 0xFu && rm != 0xFu && rs != 0xFu;
            }
            if (subOp != 0x1u) return false;
            if ((instr & 0x00400000u) == 0u) return false;
            const bool preIndex = (instr & 0x01000000u) != 0u;
            const bool writeback = (instr & 0x00200000u) != 0u;
            if (!preIndex && writeback) return false;
            if (rd == 0xFu) return false;
            if (!preIndex && rn == 0xFu) return false;
            return true;
        }
        return false;
    }
    if (bits27_26 == 0x0u) {
        const uint32_t opcode = (instr >> 21) & 0xFu;
        const bool sBit = (instr & 0x00100000u) != 0u;
        if (opcode == 0x7u) return false;
        const bool testOp = opcode >= 8u && opcode <= 11u;
        if (testOp && !sBit) return false;
        if (!testOp && rd == 0xFu) return false;
        const bool usesRn = !(opcode == 0xDu || opcode == 0xFu);
        if (usesRn && rn == 0xFu) return false;
        return true;
    }
    if (bits27_26 == 0x1u) {
        if (bits27_25 != 0x2u) return false;
        const bool isLoad = (instr & 0x00100000u) != 0u;
        const bool preIndex = (instr & 0x01000000u) != 0u;
        const bool writeback = (instr & 0x00200000u) != 0u;
        if (rd == 0xFu) return false;
        if (!preIndex && writeback) return false;
        if (rn == 0xFu) {
            if (!preIndex || writeback || !isLoad) return false;
        }
        return true;
    }
    if (bits27_25 == 0x4u) {
        const uint32_t regList = instr & 0xFFFFu;
        const bool writeback = (instr & 0x00200000u) != 0u;
        if ((instr & 0x00400000u) != 0u) return false;
        if (regList == 0u) return false;
        if ((regList & 0x8000u) != 0u) return false;
        if (rn == 0xFu) return false;
        if (writeback && (regList & (1u << rn)) != 0u) return false;
        return true;
    }
    return false;
}

// Thumb-1 stage-1 eligibility. Mirrors IsThumb16InstrStaticEligible() in
// NdsRomAnalyzer.cpp exactly: the stage-1 subset excludes format-1 shifts,
// register shifts/NEG in format 4, format 12 (ADR/ADD Rd,SP), format 15
// (LDMIA/STMIA), BL/BLX pairs and Thumb-2 encodings. The decoder now names
// those instructions, so eligibility is keyed off the encoding directly.
bool Thumb16Eligible(uint16_t hw, Mnemonic mnemonic, uint32_t length) {
    if (length != 2u) return false;
    if (mnemonic == Mnemonic::Unsupported) return false;
    if ((hw & 0xE000u) == 0x0000u) {
        // Format 1 (shift by immediate) is excluded; format 2 ADD/SUB is eligible.
        return ((hw >> 11) & 0x3u) == 0x3u;
    }
    if ((hw & 0xE000u) == 0x2000u) return true; // MOV/CMP/ADD/SUB imm8
    if ((hw & 0xFC00u) == 0x4000u) {
        const uint32_t aluOp = (hw >> 6) & 0xFu;
        return aluOp == 0x0u || aluOp == 0x1u || aluOp == 0xAu || aluOp == 0xCu;
    }
    if ((hw & 0xFC00u) == 0x4400u) {
        const uint32_t hiOp = (hw >> 8) & 0x3u;
        if (hiOp == 0x3u) {
            if ((hw & 0x0007u) != 0u) return false;
            const uint32_t reg = (hw >> 3) & 0xFu;
            return reg != 0xFu;
        }
        const uint32_t rdHi = ((hw >> 4) & 0x8u) | (hw & 0x7u);
        const uint32_t rmHi = (hw >> 3) & 0xFu;
        return rdHi != 0xFu && rmHi != 0xFu;
    }
    if ((hw & 0xF800u) == 0x4800u) return true; // LDR literal
    if ((hw & 0xF200u) == 0x5000u) return true; // STR/STRB/LDR/LDRB register offset
    if ((hw & 0xF600u) == 0x5200u) return true; // STRH/LDRH register offset
    if ((hw & 0xE000u) == 0x6000u) return true; // STR/STRB/LDR/LDRB immediate
    if ((hw & 0xF000u) == 0x8000u) return true; // STRH/LDRH immediate
    if ((hw & 0xF000u) == 0x9000u) return true; // SP-relative LDR/STR
    if ((hw & 0xFF00u) == 0xB000u) return true; // ADD/SUB SP, #imm7*4
    if ((hw & 0xF600u) == 0xB400u) {
        const uint32_t regList = hw & 0xFFu;
        if (regList == 0u) return false;
        const bool isPop = (hw & 0x0800u) != 0u;
        if (isPop && (hw & 0x0100u) != 0u) return false;
        return true;
    }
    if ((hw & 0xF000u) == 0xD000u) {
        const uint32_t cond = (hw >> 8) & 0xFu;
        if (cond == 0xEu) return false; // UDF
        return true;                    // B<cond> or SWI
    }
    if ((hw & 0xF800u) == 0xE000u) return true; // unconditional B
    return false; // 0xE800-0xFFFF (Thumb-2/BL), 0xC000 LDMIA/STMIA, 0xA000 ADR
}

} // namespace

DecodedInstr DecodeArm(uint32_t instr, uint32_t addr) {
    DecodedInstr d;
    d.addr = addr;
    d.raw = instr;
    d.length = 4;
    d.isa = Isa::Arm;
    d.cond = static_cast<uint8_t>((instr >> 28) & 0xFu);
    d.rd = kNoReg;
    d.rn = kNoReg;
    d.rm = kNoReg;
    d.rs = kNoReg;

    const uint32_t cond = d.cond;
    const uint32_t op = (instr >> 24) & 0xFu;
    const uint32_t bits27_26 = (instr >> 26) & 0x3u;
    const uint32_t bits27_25 = (instr >> 25) & 0x7u;
    const uint32_t rdField = (instr >> 12) & 0xFu;

    if (cond == 0xFu) {
        if ((instr & 0xFE000000u) == 0xFA000000u) {
            // BLX (immediate): switches to Thumb state, excluded from stage 1.
            uint32_t off = ((instr & 0x00FFFFFFu) << 2) | (((instr >> 24) & 1u) << 1);
            if (off & 0x02000000u) off |= 0xFC000000u;
            d.mnemonic = Mnemonic::Blx;
            d.flow = Flow::Call;
            d.imm = (addr + 8u + off) & ~1u;
            d.immediate = true;
            d.writesPc = true;
            d.eligibleStage1 = false;
            return d;
        }
        if (op == 0xFu) {
            // SVC (unconditional space).
            d.mnemonic = Mnemonic::Swi;
            d.flow = Flow::Swi;
            d.imm = instr & 0x00FFFFFFu;
            d.immediate = true;
            d.eligibleStage1 = ArmEligible(instr);
            return d;
        }
        if (bits27_25 == 0x3u || bits27_25 == 0x6u || bits27_25 == 0x7u) {
            d.mnemonic = Mnemonic::Unsupported;
            d.flow = Flow::Trap;
            d.eligibleStage1 = false;
            return d;
        }
        // PLD/PLI and other unconditional-space instructions.
        d.mnemonic = Mnemonic::Unsupported;
        d.eligibleStage1 = false;
        return d;
    }

    // B / BL (conditional and unconditional).
    if (op == 0xAu || op == 0xBu) {
        uint32_t off = (instr & 0x00FFFFFFu) << 2;
        if (off & 0x02000000u) off |= 0xFC000000u;
        d.mnemonic = (op == 0xBu) ? Mnemonic::Bl : Mnemonic::B;
        d.flow = (op == 0xBu) ? Flow::Call : Flow::Branch;
        d.imm = (addr + 8u + off) & ~3u;
        d.immediate = true;
        d.writesPc = true;
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    // SVC (conditional space).
    if (op == 0xFu) {
        d.mnemonic = Mnemonic::Swi;
        d.flow = Flow::Swi;
        d.imm = instr & 0x00FFFFFFu;
        d.immediate = true;
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    // BX Rm / BLX Rm (register forms).
    if ((instr & 0x0FFFFFF0u) == 0x012FFF10u || (instr & 0x0FFFFFF0u) == 0x012FFF30u) {
        const bool link = (instr & 0x20u) != 0u;
        const uint32_t rm = instr & 0xFu;
        d.mnemonic = link ? Mnemonic::Blx : Mnemonic::Bx;
        d.rm = static_cast<uint8_t>(rm);
        d.writesPc = true;
        if (!link && rm == 14u) {
            d.flow = Flow::Return;
        } else {
            d.flow = Flow::Indirect;
        }
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    // MRS / MSR (register and immediate). These share the data-processing
    // encoding space (impossible TST/TEQ forms with S=0), so match them first.
    if ((instr & 0x0FBF0FFFu) == 0x010F0000u) {
        d.mnemonic = Mnemonic::Mrs;
        d.rd = static_cast<uint8_t>(rdField);
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }
    if ((instr & 0x0FB0FFF0u) == 0x0120F000u) {
        d.mnemonic = Mnemonic::Msr;
        d.rm = static_cast<uint8_t>(instr & 0xFu);
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }
    if ((instr & 0x0FB0F000u) == 0x0320F000u) {
        d.mnemonic = Mnemonic::Msr;
        d.immediate = true;
        d.imm = Ror32(instr & 0xFFu, ((instr >> 8) & 0xFu) * 2u);
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    // MRC / MCR (coprocessor register transfer, bit 4 set). CDP / LDC / STC
    // stay Unsupported.
    if (op == 0xEu && (instr & 0x10u) != 0u) {
        d.mnemonic = ((instr & 0x00100000u) != 0u) ? Mnemonic::Mrc : Mnemonic::Mcr;
        d.rd = static_cast<uint8_t>(rdField);
        d.eligibleStage1 = false;
        return d;
    }

    if (bits27_26 == 0x0u) {
        const bool isMulOrExtra = ((instr & 0x0E000090u) == 0x00000090u);
        if (isMulOrExtra) {
            const uint32_t subOp = (instr >> 5) & 0x3u;
            if (subOp == 0x0u) {
                if ((instr & 0x0FE000F0u) == 0x00000090u) {
                    // MUL Rd, Rm, Rs.
                    d.mnemonic = Mnemonic::Mul;
                    d.rd = static_cast<uint8_t>((instr >> 16) & 0xFu);
                    d.rs = static_cast<uint8_t>((instr >> 8) & 0xFu);
                    d.rm = static_cast<uint8_t>(instr & 0xFu);
                } else if ((instr & 0x0FE000F0u) == 0x00200090u) {
                    // MLA Rd, Rm, Rs, Rn.
                    d.mnemonic = Mnemonic::Mla;
                    d.accumulate = true;
                    d.rd = static_cast<uint8_t>((instr >> 16) & 0xFu);
                    d.rn = static_cast<uint8_t>(rdField);
                    d.rs = static_cast<uint8_t>((instr >> 8) & 0xFu);
                    d.rm = static_cast<uint8_t>(instr & 0xFu);
                } else if ((instr & 0x0F8000F0u) == 0x00800090u) {
                    // UMULL/UMLAL/SMULL/SMLAL RdHi, RdLo, Rm, Rs.
                    const uint32_t kind = (instr >> 21) & 0x7u;
                    d.mnemonic = (kind == 0x4u) ? Mnemonic::Umull
                               : (kind == 0x5u) ? Mnemonic::Umlal
                               : (kind == 0x6u) ? Mnemonic::Smull
                                                : Mnemonic::Smlal;
                    d.longMul = true;
                    d.signedMul = kind >= 0x6u;
                    d.accumulate = (kind & 1u) != 0u;
                    d.rd = static_cast<uint8_t>((instr >> 16) & 0xFu); // RdHi
                    d.rn = static_cast<uint8_t>(rdField);              // RdLo
                    d.rs = static_cast<uint8_t>((instr >> 8) & 0xFu);
                    d.rm = static_cast<uint8_t>(instr & 0xFu);
                } else {
                    // SWP and other extra-space encodings remain unsupported.
                    d.mnemonic = Mnemonic::Unsupported;
                }
                d.eligibleStage1 = ArmEligible(instr);
                return d;
            }
            if (subOp == 0x1u) {
                // Extra load/store space: only LDRH/STRH immediate offset are stage-1.
                const bool immediate = (instr & 0x00400000u) != 0u; // I (bit22)
                const bool up = (instr & 0x00800000u) != 0u;
                const bool load = (instr & 0x00100000u) != 0u;
                const bool sBit = (instr & 0x40u) != 0u; // S: LDRSB/LDRSH/LDRD/STRD
                const uint32_t off = ((instr >> 4) & 0xF0u) | (instr & 0xFu);
                d.rn = static_cast<uint8_t>((instr >> 16) & 0xFu);
                d.rd = static_cast<uint8_t>(rdField);
                if (immediate && !sBit) {
                    d.mnemonic = load ? Mnemonic::Ldrh : Mnemonic::Strh;
                    d.immediate = true;
                    d.imm = up ? off : static_cast<uint32_t>(-static_cast<int32_t>(off));
                    d.eligibleStage1 = ArmEligible(instr);
                } else {
                    d.mnemonic = Mnemonic::Unsupported;
                    d.rn = kNoReg;
                    d.rd = kNoReg;
                    d.eligibleStage1 = false;
                }
                return d;
            }
            // subOp 2/3: LDRSB/LDRSH, LDRD/STRD.
            d.mnemonic = Mnemonic::Unsupported;
            d.eligibleStage1 = false;
            return d;
        }

        // Data processing (immediate or register operand).
        const uint32_t opcode = (instr >> 21) & 0xFu;
        const bool testOp = IsTestOp(opcode);
        d.rd = testOp ? kNoReg : static_cast<uint8_t>(rdField);
        d.rn = (opcode == 0xDu || opcode == 0xFu)
                   ? kNoReg
                   : static_cast<uint8_t>((instr >> 16) & 0xFu);
        const bool isImm = (instr & 0x02000000u) != 0u;
        const bool unshiftedReg = !isImm && ((instr & 0x00000FF0u) == 0u);
        if (isImm) {
            d.mnemonic = DpMnemonic(opcode);
            d.immediate = true;
            d.imm = Ror32(instr & 0xFFu, ((instr >> 8) & 0xFu) * 2u);
            d.eligibleStage1 = ArmEligible(instr);
        } else if (unshiftedReg) {
            d.mnemonic = DpMnemonic(opcode);
            d.rm = static_cast<uint8_t>(instr & 0xFu);
            d.eligibleStage1 = ArmEligible(instr);
        } else {
            // Register operand with an explicit shift (immediate amount, or by register).
            d.mnemonic = DpMnemonic(opcode);
            d.rm = static_cast<uint8_t>(instr & 0xFu);
            d.shifted = true;
            d.shiftType = static_cast<uint8_t>((instr >> 5) & 0x3u);
            if ((instr & 0x10u) != 0u) {
                d.shiftByReg = true;
                d.rs = static_cast<uint8_t>((instr >> 8) & 0xFu);
            } else {
                d.shiftAmount = static_cast<uint8_t>((instr >> 7) & 0x1Fu);
            }
            d.eligibleStage1 = ArmEligible(instr);
        }
        if (!testOp && rdField == 0xFu) {
            d.writesPc = true;
            if (opcode == 0xDu && unshiftedReg && d.rm == 14u) {
                d.flow = Flow::Return;
            } else {
                d.flow = Flow::Indirect;
            }
            d.eligibleStage1 = false;
        }
        return d;
    }

    if (bits27_26 == 0x1u) {
        if (bits27_25 == 0x3u) {
            // Register-offset single data transfer (bit4 = 0) / undefined space (bit4 = 1).
            if ((instr & 0x10u) != 0u) {
                d.mnemonic = Mnemonic::Unsupported;
                d.flow = Flow::Trap;
            } else {
                d.mnemonic = Mnemonic::Unsupported;
                d.rn = static_cast<uint8_t>((instr >> 16) & 0xFu);
                d.rd = static_cast<uint8_t>(rdField);
                d.rm = static_cast<uint8_t>(instr & 0xFu);
            }
            d.eligibleStage1 = false;
            return d;
        }
        // Single data transfer, immediate offset (bits27:25 = 010).
        const bool isLoad = (instr & 0x00100000u) != 0u;
        const bool isByte = (instr & 0x00400000u) != 0u;
        const bool up = (instr & 0x00800000u) != 0u;
        const uint32_t off = instr & 0xFFFu;
        d.rn = static_cast<uint8_t>((instr >> 16) & 0xFu);
        d.rd = static_cast<uint8_t>(rdField);
        d.immediate = true;
        d.imm = up ? off : static_cast<uint32_t>(-static_cast<int32_t>(off));
        if (isLoad) {
            d.mnemonic = isByte ? Mnemonic::Ldrb : Mnemonic::Ldr;
        } else {
            d.mnemonic = isByte ? Mnemonic::Strb : Mnemonic::Str;
        }
        if (isLoad && rdField == 0xFu) {
            d.writesPc = true;
            d.flow = Flow::Indirect;
        }
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    if (bits27_25 == 0x4u) {
        // LDM / STM / PUSH / POP.
        const bool pre = (instr & 0x01000000u) != 0u;
        const bool up = (instr & 0x00800000u) != 0u;
        const bool wb = (instr & 0x00200000u) != 0u;
        const bool load = (instr & 0x00100000u) != 0u;
        const uint32_t regList = instr & 0xFFFFu;
        const uint32_t rn = (instr >> 16) & 0xFu;
        d.rn = static_cast<uint8_t>(rn);
        d.imm = regList;
        d.immediate = true;
        const bool isPush = !load && pre && !up && wb && rn == 13u;
        const bool isPop = load && !pre && up && wb && rn == 13u;
        if (isPush) {
            d.mnemonic = Mnemonic::Push;
        } else if (isPop) {
            d.mnemonic = Mnemonic::Pop;
        } else {
            d.mnemonic = load ? Mnemonic::Ldm : Mnemonic::Stm;
        }
        if (load && (regList & 0x8000u) != 0u) {
            d.writesPc = true;
            d.flow = Flow::Return;
        }
        d.eligibleStage1 = ArmEligible(instr);
        return d;
    }

    // Coprocessor space and anything else.
    d.mnemonic = Mnemonic::Unsupported;
    d.eligibleStage1 = false;
    return d;
}

DecodedInstr DecodeThumb16(uint16_t instr, uint32_t addr) {
    DecodedInstr d;
    d.addr = addr;
    d.raw = instr;
    d.length = 2;
    d.isa = Isa::Thumb;
    d.cond = 0xE;
    d.rd = kNoReg;
    d.rn = kNoReg;
    d.rm = kNoReg;
    d.rs = kNoReg;

    // 32-bit Thumb-2 encodings (prefix 11101/11110/11111) are never stage-1 code.
    if ((instr & 0xF800u) >= 0xE800u) {
        d.length = 4;
        d.mnemonic = Mnemonic::Unsupported;
        d.eligibleStage1 = false;
        return d;
    }

    auto finish = [&](Mnemonic m, Flow f) -> DecodedInstr {
        d.mnemonic = m;
        d.flow = f;
        d.eligibleStage1 = Thumb16Eligible(instr, m, d.length);
        return d;
    };

    // Formats 1 and 2: shift by immediate, ADD/SUB register/imm3.
    if ((instr & 0xE000u) == 0x0000u) {
        const uint32_t fmt = (instr >> 11) & 0x3u;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        if (fmt != 0x3u) {
            // Format 1: LSL/LSR/ASR immediate.
            d.rm = static_cast<uint8_t>((instr >> 3) & 0x7u);
            d.imm = (instr >> 6) & 0x1Fu;
            d.immediate = true;
            d.shifted = true;
            d.shiftType = static_cast<uint8_t>(fmt);
            const Mnemonic sm = (fmt == 0u) ? Mnemonic::Lsl
                               : (fmt == 1u) ? Mnemonic::Lsr
                                             : Mnemonic::Asr;
            return finish(sm, Flow::Seq);
        }
        const bool isSub = (instr & 0x0200u) != 0u;
        const bool isImm = (instr & 0x0400u) != 0u;
        const uint32_t operand = (instr >> 6) & 0x7u;
        d.rn = static_cast<uint8_t>((instr >> 3) & 0x7u);
        if (isImm) {
            d.imm = operand;
            d.immediate = true;
        } else {
            d.rm = static_cast<uint8_t>(operand);
        }
        return finish(isSub ? Mnemonic::Sub : Mnemonic::Add, Flow::Seq);
    }

    // Format 3: MOV / CMP / ADD / SUB with 8-bit immediate.
    if ((instr & 0xE000u) == 0x2000u) {
        const uint32_t op = (instr >> 11) & 0x3u;
        d.rd = static_cast<uint8_t>((instr >> 8) & 0x7u);
        d.imm = instr & 0xFFu;
        d.immediate = true;
        Mnemonic m = Mnemonic::Mov;
        switch (op) {
            case 0: m = Mnemonic::Mov; break;
            case 1: m = Mnemonic::Cmp; break;
            case 2: m = Mnemonic::Add; break;
            default: m = Mnemonic::Sub; break;
        }
        return finish(m, Flow::Seq);
    }

    // Format 4: ALU operations.
    if ((instr & 0xFC00u) == 0x4000u) {
        const uint32_t alu = (instr >> 6) & 0xFu;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        d.rm = static_cast<uint8_t>((instr >> 3) & 0x7u);
        Mnemonic m = Mnemonic::Unsupported;
        switch (alu) {
            case 0x0: m = Mnemonic::And; break;
            case 0x1: m = Mnemonic::Eor; break;
            case 0x2: m = Mnemonic::Lsl; d.shiftType = kShiftLsl; d.shifted = true; d.shiftByReg = true; break;
            case 0x3: m = Mnemonic::Lsr; d.shiftType = kShiftLsr; d.shifted = true; d.shiftByReg = true; break;
            case 0x4: m = Mnemonic::Asr; d.shiftType = kShiftAsr; d.shifted = true; d.shiftByReg = true; break;
            case 0x5: m = Mnemonic::Adc; break;
            case 0x6: m = Mnemonic::Sbc; break;
            case 0x7: m = Mnemonic::Ror; d.shiftType = kShiftRor; d.shifted = true; d.shiftByReg = true; break;
            case 0x8: m = Mnemonic::Tst; break;
            case 0x9: m = Mnemonic::Neg; break;
            case 0xA: m = Mnemonic::Cmp; break;
            case 0xB: m = Mnemonic::Cmn; break;
            case 0xC: m = Mnemonic::Orr; break;
            case 0xD: m = Mnemonic::Mul; break;
            case 0xE: m = Mnemonic::Bic; break;
            case 0xF: m = Mnemonic::Mvn; break;
        }
        return finish(m, Flow::Seq);
    }

    // Format 5: high-register operations and BX/BLX.
    if ((instr & 0xFC00u) == 0x4400u) {
        const uint32_t hiOp = (instr >> 8) & 0x3u;
        const uint32_t rdHi = ((instr >> 4) & 0x8u) | (instr & 0x7u);
        const uint32_t rmHi = (instr >> 3) & 0xFu;
        if (hiOp == 0x3u) {
            if ((instr & 0x0007u) != 0u) {
                return finish(Mnemonic::Unsupported, Flow::Seq);
            }
            const bool link = (instr & 0x0080u) != 0u;
            d.rm = static_cast<uint8_t>(rmHi);
            d.writesPc = true;
            const Flow f = (!link && rmHi == 14u) ? Flow::Return : Flow::Indirect;
            return finish(link ? Mnemonic::Blx : Mnemonic::Bx, f);
        }
        d.rd = static_cast<uint8_t>(rdHi);
        d.rm = static_cast<uint8_t>(rmHi);
        Mnemonic m = Mnemonic::Mov;
        if (hiOp == 0x0u) m = Mnemonic::Add;
        else if (hiOp == 0x1u) m = Mnemonic::Cmp;
        else m = Mnemonic::Mov;
        if (hiOp != 0x1u && rdHi == 15u) {
            d.writesPc = true;
            d.flow = (hiOp == 0x2u && rmHi == 14u) ? Flow::Return : Flow::Indirect;
        }
        return finish(m, d.flow);
    }

    // Format 6: PC-relative load.
    if ((instr & 0xF800u) == 0x4800u) {
        d.rd = static_cast<uint8_t>((instr >> 8) & 0x7u);
        d.rn = 15;
        d.imm = (instr & 0xFFu) * 4u;
        d.immediate = true;
        return finish(Mnemonic::Ldr, Flow::Seq);
    }

    // Format 7: load/store with register offset (STR/STRB/LDR/LDRB).
    if ((instr & 0xF200u) == 0x5000u) {
        const bool load = (instr & 0x0800u) != 0u;
        const bool byte = (instr & 0x0400u) != 0u;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        d.rn = static_cast<uint8_t>((instr >> 3) & 0x7u);
        d.rm = static_cast<uint8_t>((instr >> 6) & 0x7u);
        Mnemonic m = load ? (byte ? Mnemonic::Ldrb : Mnemonic::Ldr)
                          : (byte ? Mnemonic::Strb : Mnemonic::Str);
        return finish(m, Flow::Seq);
    }

    // Format 8: halfword load/store with register offset (STRH/LDRH).
    if ((instr & 0xF600u) == 0x5200u) {
        const bool load = (instr & 0x0800u) != 0u;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        d.rn = static_cast<uint8_t>((instr >> 3) & 0x7u);
        d.rm = static_cast<uint8_t>((instr >> 6) & 0x7u);
        return finish(load ? Mnemonic::Ldrh : Mnemonic::Strh, Flow::Seq);
    }

    // Format 9: load/store with immediate offset.
    if ((instr & 0xE000u) == 0x6000u) {
        const bool byte = (instr & 0x1000u) != 0u;
        const bool load = (instr & 0x0800u) != 0u;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        d.rn = static_cast<uint8_t>((instr >> 3) & 0x7u);
        d.imm = ((instr >> 6) & 0x1Fu) * (byte ? 1u : 4u);
        d.immediate = true;
        Mnemonic m = load ? (byte ? Mnemonic::Ldrb : Mnemonic::Ldr)
                          : (byte ? Mnemonic::Strb : Mnemonic::Str);
        return finish(m, Flow::Seq);
    }

    // Format 10: halfword load/store with immediate offset.
    if ((instr & 0xF000u) == 0x8000u) {
        const bool load = (instr & 0x0800u) != 0u;
        d.rd = static_cast<uint8_t>(instr & 0x7u);
        d.rn = static_cast<uint8_t>((instr >> 3) & 0x7u);
        d.imm = ((instr >> 6) & 0x1Fu) * 2u;
        d.immediate = true;
        return finish(load ? Mnemonic::Ldrh : Mnemonic::Strh, Flow::Seq);
    }

    // Format 11: SP-relative load/store.
    if ((instr & 0xF000u) == 0x9000u) {
        const bool load = (instr & 0x0800u) != 0u;
        d.rd = static_cast<uint8_t>((instr >> 8) & 0x7u);
        d.rn = 13;
        d.imm = (instr & 0xFFu) * 4u;
        d.immediate = true;
        return finish(load ? Mnemonic::Ldr : Mnemonic::Str, Flow::Seq);
    }

    // Format 12: load address (ADR Rd, PC-relative / ADD Rd, SP, #imm).
    if ((instr & 0xF000u) == 0xA000u) {
        d.rd = static_cast<uint8_t>((instr >> 8) & 0x7u);
        d.rn = ((instr & 0x0800u) != 0u) ? 13u : 15u;
        d.imm = (instr & 0xFFu) * 4u;
        d.immediate = true;
        return finish(Mnemonic::Add, Flow::Seq);
    }

    // Format 13: add offset to SP.
    if ((instr & 0xFF00u) == 0xB000u) {
        const bool sub = (instr & 0x0080u) != 0u;
        d.rd = 13;
        d.rn = 13;
        d.imm = (instr & 0x7Fu) * 4u;
        d.immediate = true;
        return finish(sub ? Mnemonic::Sub : Mnemonic::Add, Flow::Seq);
    }

    // Format 14: PUSH/POP.
    if ((instr & 0xF600u) == 0xB400u) {
        const bool isPop = (instr & 0x0800u) != 0u;
        const bool extra = (instr & 0x0100u) != 0u; // LR (PUSH) / PC (POP)
        uint32_t regList = instr & 0xFFu;
        if (extra) regList |= 0x100u;
        d.rn = 13;
        d.imm = regList;
        d.immediate = true;
        if (isPop && extra) {
            d.writesPc = true;
            d.flow = Flow::Return;
        }
        return finish(isPop ? Mnemonic::Pop : Mnemonic::Push, d.flow);
    }

    // Format 16: conditional branch, SWI, UDF.
    if ((instr & 0xF000u) == 0xD000u) {
        const uint32_t cond = (instr >> 8) & 0xFu;
        d.cond = static_cast<uint8_t>(cond);
        if (cond == 0xEu) {
            return finish(Mnemonic::Unsupported, Flow::Trap);
        }
        if (cond == 0xFu) {
            d.imm = instr & 0xFFu;
            d.immediate = true;
            return finish(Mnemonic::Swi, Flow::Swi);
        }
        uint32_t off = static_cast<uint32_t>(static_cast<int32_t>(static_cast<int8_t>(instr & 0xFFu)) * 2);
        d.imm = (addr + 4u + off) & ~1u;
        d.immediate = true;
        d.writesPc = true;
        return finish(Mnemonic::B, Flow::Branch);
    }

    // Format 18: unconditional branch.
    if ((instr & 0xF800u) == 0xE000u) {
        uint32_t off = (instr & 0x7FFu) << 1;
        if (off & 0x800u) off |= 0xFFFFF000u;
        d.imm = (addr + 4u + off) & ~1u;
        d.immediate = true;
        d.writesPc = true;
        return finish(Mnemonic::B, Flow::Branch);
    }

    // Format 15: LDMIA/STMIA (excluded from stage 1).
    if ((instr & 0xF000u) == 0xC000u) {
        const bool load = (instr & 0x0800u) != 0u;
        d.rn = static_cast<uint8_t>((instr >> 8) & 0x7u);
        d.imm = instr & 0xFFu;
        d.immediate = true;
        return finish(load ? Mnemonic::Ldm : Mnemonic::Stm, Flow::Seq);
    }

    return finish(Mnemonic::Unsupported, Flow::Seq);
}

DecodedInstr DecodeThumb32(uint16_t hw1, uint16_t hw2, uint32_t addr) {
    DecodedInstr d;
    d.addr = addr;
    d.raw = static_cast<uint32_t>(hw1) | (static_cast<uint32_t>(hw2) << 16);
    d.length = 4;
    d.isa = Isa::Thumb;
    d.cond = 0xE;
    d.rd = kNoReg;
    d.rn = kNoReg;
    d.rm = kNoReg;
    d.rs = kNoReg;

    // Thumb-1 BL/BLX pair: prefix 11110 (hw1 bits 15:11), suffix in the
    // 11101..11111 space (melonDS's THUMBInstrTable maps 0xE800-0xFFFF to
    // T_BL_LONG_2; bit 12 of the suffix selects BL (1) / BLX (0)). Everything
    // else in the 32-bit Thumb space is rejected conservatively (whole block
    // falls back to the JIT).
    if ((hw1 & 0xF800u) == 0xF000u && (hw2 & 0xF800u) >= 0xE800u) {
        // Mirrors T_BL_LONG_1 / T_BL_LONG_2 in melonDS's ARMInterpreter_Branch:
        // offset_hi is a sign-extended 11-bit value shifted left by 12, added
        // to the pipeline PC (addr + 4); offset_lo is an 11-bit value shifted
        // left by 1. Bit 12 of the suffix selects BL (1) / BLX (0).
        const int32_t offHi =
            static_cast<int32_t>(static_cast<int32_t>((hw1 & 0x7FFu) << 21) >> 9);
        const uint32_t lrMid = addr + 4u + static_cast<uint32_t>(offHi);
        const uint32_t offLo = static_cast<uint32_t>(hw2 & 0x7FFu) << 1;
        const uint32_t target = lrMid + offLo;
        const bool isBl = (hw2 & 0x1000u) != 0u;
        d.mnemonic = isBl ? Mnemonic::Bl : Mnemonic::Blx;
        d.flow = Flow::Call;
        d.imm = target;
        d.immediate = true;
        d.writesPc = true;
        d.eligibleStage1 = false;
        return d;
    }

    d.mnemonic = Mnemonic::Unsupported;
    d.eligibleStage1 = false;
    return d;
}

bool IsStage1Eligible(const DecodedInstr& d) { return d.eligibleStage1; }

std::vector<DecodedInstr> DecodeBlock(const uint8_t* bytes, size_t size, bool thumb,
                                      uint32_t baseAddr) {
    std::vector<DecodedInstr> out;
    if (bytes == nullptr) return out;
    size_t off = 0;
    while (off < size) {
        DecodedInstr d;
        if (thumb) {
            if (off + 2u > size) break;
            const uint16_t hw = static_cast<uint16_t>(ReadU16LE(&bytes[off]));
            if ((hw & 0xF800u) == 0xF000u && off + 4u <= size) {
                // Thumb-1 BL/BLX pair (or a Thumb-2 encoder that mimics it).
                const uint16_t hw2 = static_cast<uint16_t>(ReadU16LE(&bytes[off + 2u]));
                d = DecodeThumb32(hw, hw2, baseAddr + static_cast<uint32_t>(off));
                if (d.mnemonic == Mnemonic::Unsupported) {
                    out.push_back(d);
                    break;
                }
                d.length = 4;
            } else {
                d = DecodeThumb16(hw, baseAddr + static_cast<uint32_t>(off));
                if (d.length == 4u) {
                    // Thumb-2 encoding: never stage-1 code; stop the block here.
                    out.push_back(d);
                    break;
                }
                d.length = 2;
            }
        } else {
            if (off + 4u > size) break;
            const uint32_t w = ReadU32LE(&bytes[off]);
            d = DecodeArm(w, baseAddr + static_cast<uint32_t>(off));
            d.length = 4;
        }
        out.push_back(d);
        if (d.flow != Flow::Seq) break;
        off += d.length;
    }
    return out;
}

} // namespace flip::staticaot
