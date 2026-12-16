#include "NdsRomAnalyzer.h"
#include "FlipLogger.h"

#include <algorithm>
#include <cerrno>
#include <ctime>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <map>
#include <set>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace flip {

namespace {

uint16_t ReadU16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t ReadU32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

const uint32_t* Crc32Table() {
    static uint32_t table[256];
    static bool initialized = false;
    if (!initialized) {
        for (uint32_t i = 0; i < 256; ++i) {
            uint32_t c = i;
            for (int k = 0; k < 8; ++k) {
                c = (c & 1) ? (0xEDB88320u ^ (c >> 1)) : (c >> 1);
            }
            table[i] = c;
        }
        initialized = true;
    }
    return table;
}

uint32_t Crc32Update(uint32_t crc, const uint8_t* data, size_t len) {
    const uint32_t* table = Crc32Table();
    for (size_t i = 0; i < len; ++i) {
        crc = table[(crc ^ data[i]) & 0xFFu] ^ (crc >> 8);
    }
    return crc;
}

uint32_t ComputeCrc32Stream(std::ifstream& in) {
    in.clear();
    in.seekg(0, std::ios::beg);
    uint32_t crc = 0xFFFFFFFFu;
    std::vector<uint8_t> buf(256 * 1024);
    while (in) {
        in.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(buf.size()));
        std::streamsize got = in.gcount();
        if (got > 0) {
            crc = Crc32Update(crc, buf.data(), static_cast<size_t>(got));
        }
    }
    return crc ^ 0xFFFFFFFFu;
}

std::string EscapeJson(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char ch : s) {
        switch (ch) {
            case '\\': out += "\\\\"; break;
            case '"': out += "\\\""; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(ch) < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned char>(ch));
                    out += buf;
                } else {
                    out += ch;
                }
                break;
        }
    }
    return out;
}

bool WriteAllFd(int fd, const void* data, size_t len) {
    if (fd < 0) return true;
    const uint8_t* p = static_cast<const uint8_t*>(data);
    size_t off = 0;
    while (off < len) {
        ssize_t n = ::write(fd, p + off, len - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += static_cast<size_t>(n);
    }
    return true;
}

// Hint table used while scanning. Each entry remembers whether the mode came from an
// authoritative branch/BLX decode or from a heuristic prologue pattern so that branch-derived
// mode switches (ARM <-> Thumb) always take precedence over heuristic guesses.
struct HintEntry {
    uint32_t mode = 0;          // 0 = ARM entry, 1 = Thumb entry
    bool branchDerived = false; // true when discovered from B/BL/BLX
};

class HintTable {
public:
    explicit HintTable(uint32_t baseAddr) : baseAddr_(baseAddr) {
        // Entry point is always recorded as ARM.
        entries_[baseAddr] = HintEntry{0u, false};
    }

    // Authoritative branch target (ARM B/BL, ARM BLX imm, Thumb-2 BL/BLX).
    // Overrides any heuristic guess at the same address; branch-vs-branch conflicts keep the
    // first authoritative hint. The base entry is never re-typed.
    void AddBranch(uint32_t addr, uint32_t mode) {
        if (addr == baseAddr_) return;
        auto it = entries_.find(addr);
        if (it == entries_.end()) {
            entries_.emplace(addr, HintEntry{mode, true});
        } else if (!it->second.branchDerived) {
            it->second.mode = mode;
            it->second.branchDerived = true;
        }
    }

    // Heuristic prologue guess: fills gaps only, never overrides an existing entry.
    void AddHeuristic(uint32_t addr, uint32_t mode) {
        if (addr == baseAddr_) return;
        entries_.emplace(addr, HintEntry{mode, false});
    }

    std::map<uint32_t, uint32_t> Materialize() const {
        std::map<uint32_t, uint32_t> out;
        for (const auto& kv : entries_) {
            out.emplace(kv.first, kv.second.mode);
        }
        return out;
    }

private:
    uint32_t baseAddr_;
    std::map<uint32_t, HintEntry> entries_;
};

// Decodes the absolute target of a 32-bit Thumb-2 BL/BLX immediate pair (PC + 4 + offset).
uint32_t DecodeThumb2BranchTarget(uint32_t pc, uint16_t hw1, uint16_t hw2) {
    const uint32_t S = (hw1 >> 10) & 1u;
    const uint32_t J1 = (hw2 >> 13) & 1u;
    const uint32_t J2 = (hw2 >> 11) & 1u;
    const uint32_t I1 = (~(J1 ^ S)) & 1u;
    const uint32_t I2 = (~(J2 ^ S)) & 1u;
    const uint32_t imm10 = hw1 & 0x3FFu;
    const uint32_t imm11 = hw2 & 0x7FFu;
    uint32_t off = (S << 24) | (I1 << 23) | (I2 << 22) | (imm10 << 12) | (imm11 << 1);
    if (S) off |= 0xFE000000u; // sign-extend 25-bit offset
    return pc + 4u + off;
}

// Scans ARM32 and Thumb instruction streams for function entry points and branch targets
// (Phase 1 seeds). Map value: 0 = ARM entry, 1 = Thumb entry.
//
// ARM pass (cond != 0xF):
//   B   : op (bits 27-24) == 0xA -> ARM target (word aligned)
//   BL  : op (bits 27-24) == 0xB -> ARM target (word aligned)
// ARM pass (cond == 0xF, bits 27-25 == 101 => mask 0xFE000000 == 0xFA000000):
//   BLX (immediate): H = bit24, offset = (imm24 << 2) | (H << 1) -> Thumb flag (1), target
//   kept halfword aligned (the H bit is part of the offset).
// Thumb pass (2-byte aligned):
//   BL  immediate : hw1 (mask F800) == F000, hw2 (mask D000) == D000 -> Thumb flag (1)
//   BLX immediate : hw1 (mask F800) == F000, hw2 (mask D000) == C000, hw2 bit0 == 0
//                   -> ARM flag (0), target aligned ~3
//   (hw2 mask 0xD000 checks bits 15-14 == 11 plus bit12 = 1 for BL / 0 for BLX; J1/J2 at bits
//    13 and 11 are don't-care, so every BL/BLX is matched regardless of its jump bits.)
// Prologue heuristics (ARM STMFD SP!,{...,LR}; Thumb PUSH {...,LR} / PUSH.W {...,LR}) only fill
// gaps and never override a branch-derived mode. The base entry always stays ARM.
//
// skipBytes > 0 excludes the first skipBytes of the code buffer from both passes (used for the
// encrypted secure-area prefix of ARM9 binaries) and drops any hint landing below
// baseAddr + skipBytes.
//
// entrySeeds holds the header entry point addresses (ARM9EntryAddress / ARM7EntryAddress).
// Any seed inside the scanned range is recorded as an authoritative ARM entry (word aligned).
std::map<uint32_t, uint32_t> ScanFunctionTargets(const std::vector<uint8_t>& code,
                                                 uint32_t baseAddr,
                                                 uint32_t skipBytes,
                                                 const std::vector<uint32_t>& entrySeeds) {
    HintTable hints(baseAddr);
    const uint32_t codeSize = static_cast<uint32_t>(code.size());
    if (codeSize == 0) return hints.Materialize();

    const uint32_t skip = std::min(skipBytes, codeSize);
    const uint32_t scanStartAddr = baseAddr + skip;
    const uint32_t codeEnd = baseAddr + codeSize;
    auto inScannedRange = [&](uint32_t target) {
        return target >= scanStartAddr && target < codeEnd;
    };
    for (uint32_t entry : entrySeeds) {
        const uint32_t aligned = entry & ~3u;
        if (inScannedRange(aligned)) {
            hints.AddBranch(aligned, 0u);
        }
    }

    // ARM pass (4-byte aligned)
    const size_t armFirst = (static_cast<size_t>(skip) + 3u) / 4u;
    const size_t armCount = code.size() / 4u;
    for (size_t i = armFirst; i < armCount; ++i) {
        const uint32_t instr = ReadU32(&code[i * 4u]);
        const uint32_t pc = baseAddr + static_cast<uint32_t>(i * 4u);
        const uint32_t cond = (instr >> 28) & 0xFu;
        const uint32_t op = (instr >> 24) & 0xFu;

        if (cond != 0xFu && (op == 0xAu || op == 0xBu)) {
            // B (op 0xA) / BL (op 0xB): signed 24-bit word offset relative to PC+8
            uint32_t off = (instr & 0x00FFFFFFu) << 2;
            if (off & 0x02000000u) off |= 0xFC000000u; // sign-extend
            const uint32_t target = (pc + 8u + off) & ~3u;
            if (inScannedRange(target)) {
                hints.AddBranch(target, 0u);
            }
        } else if (cond == 0xFu && (instr & 0xFE000000u) == 0xFA000000u) {
            // BLX (immediate): cond=1111, bits27-25=101, H=bit24, imm24
            const uint32_t h = (instr >> 24) & 1u;
            uint32_t off = ((instr & 0x00FFFFFFu) << 2) | (h << 1);
            if (off & 0x02000000u) off |= 0xFC000000u; // sign-extend
            const uint32_t target = (pc + 8u + off) & ~1u;
            if (inScannedRange(target)) {
                hints.AddBranch(target, 1u); // BLX switches the core to Thumb state
            }
        }

        // ARM prologue heuristic: STMFD SP!, {..., LR} (0xE92D4xxx family)
        if ((instr & 0xFFFF4000u) == 0xE92D4000u) {
            hints.AddHeuristic(pc, 0u);
        }
    }

    // Thumb pass (2-byte aligned): 32-bit BL/BLX pairs and common Thumb prologues
    const size_t thumbFirst = (static_cast<size_t>(skip) + 1u) / 2u;
    const size_t halfCount = code.size() / 2u;
    for (size_t i = thumbFirst; i + 1u < halfCount; ++i) {
        const uint16_t hw1 = ReadU16(&code[i * 2u]);
        const uint16_t hw2 = ReadU16(&code[(i + 1u) * 2u]);
        const uint32_t pc = baseAddr + static_cast<uint32_t>(i * 2u);

        bool is32BitBranch = false;
        if ((hw1 & 0xF800u) == 0xF000u && (hw2 & 0xD000u) == 0xD000u) {
            // BL (immediate) T1: hw1 = 11110 S imm10, hw2 = 11 J1 1 J2 imm11 -> Thumb target
            const uint32_t target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~1u;
            if (inScannedRange(target)) {
                hints.AddBranch(target, 1u);
            }
            is32BitBranch = true;
        } else if ((hw1 & 0xF800u) == 0xF000u && (hw2 & 0xD000u) == 0xC000u &&
                   (hw2 & 0x0001u) == 0u) {
            // BLX (immediate) T1: hw1 = 11110 S imm10, hw2 = 11 J1 0 J2 imm10L 0
            // -> ARM target, word aligned
            const uint32_t target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~3u;
            if (inScannedRange(target)) {
                hints.AddBranch(target, 0u);
            }
            is32BitBranch = true;
        }
        if (is32BitBranch) {
            ++i; // hw2 is the branch suffix, not a new 32-bit instruction prefix
            continue;
        }

        // Thumb prologue heuristics: PUSH {..., LR} (0xB5xx) and PUSH.W {..., LR}
        // (32-bit 0xE92D prefix with the LR bit set in hw2) -> Thumb entry
        if ((hw1 & 0xFF00u) == 0xB500u ||
            (hw1 == 0xE92Du && (hw2 & 0x4000u) != 0u)) {
            hints.AddHeuristic(pc, 1u);
        }
    }

    return hints.Materialize();
}

// ---------------------------------------------------------------------------------------------
// Phase 3: decode-driven basic-block CFG extraction
// ---------------------------------------------------------------------------------------------
// A basic block is a maximal straight-line run of decoded instructions that ends at the first
// control-flow terminator (or at the configured instruction/byte cap, whichever comes first).
// The recorded size is the decoded byte length of the block, always a multiple of 4 (ARM) or
// 2 (Thumb). Blocks are discovered from the Phase 1 seeds by a recursive worklist per CPU:
//
//   ARM terminator rules (cond = instr[31:28], op = instr[27:24]):
//     B<cond> (op 0xA, cond != 0xE)      : end; enqueue target (ARM) + fallthrough
//     B       (op 0xA, cond == 0xE)      : end; enqueue target (ARM)
//     BL      (op 0xB)                   : end; enqueue target (ARM) + fallthrough
//     BLX imm (cond 0xF, 0xFA/0xFB......): end; enqueue target (Thumb) + fallthrough
//     BX/BLX reg (0x012FFF1x/0x012FFF3x) : end; indirect, no static target
//     DP writes PC (bits27-26=00, Rd=15, not TST/TEQ/CMP/CMN, not mul/ext-load-store)
//                                        : end; indirect
//     LDR/LDRB/... Rd=15 with L bit      : end; indirect
//     LDM/POP with PC in reg list        : end; indirect
//     SVC (op 0xF, cond != 0xF; or 0xFF..): end; enqueue fallthrough
//     Undefined (cond 0xF bits27-25=011/110/111 non-SVC, or 011 with bit4)
//                                        : end; no fallthrough
//   Thumb-1 (16-bit) terminator rules:
//     B<cond> (0xD0xx, cond < 0xE)       : end; enqueue target + fallthrough
//     UDF     (0xDExx)                   : end; no fallthrough
//     SVC     (0xDFxx)                   : end; enqueue fallthrough
//     B       (0xE000-0xE7FF)            : end; enqueue target
//     BX/BLX reg (0x47xx, bits2-0=000)   : end; indirect
//     POP {..., pc} (0xBDxx)             : end; indirect
//     MOV/ADD pc, Rm (0x46xx/0x44xx, Rd=15): end; indirect
//   Thumb-2 (32-bit, prefix 11101/11110/11111 consumed as one instruction) terminator rules:
//     BL  (11110, hw2 & 0xD000 == 0xD000): end; enqueue target + fallthrough
//     BLX (11110, hw2 & 0xD000 == 0xC000): end; enqueue ARM target + fallthrough
//     B.W (11110, hw2 & 0xD000 == 0x9000): end; enqueue target
//     B<cond>.W (hw2 & 0xD000 == 0x8000): end; enqueue target + fallthrough (cond 0xE/0xF = UDF)
//     DP imm / DP shifted-reg Rd==15     : end; indirect (MOV.W pc, ...)
//     LDR.W pc (L bit, Rt==15)           : end; indirect
//     LDM.W/POP.W with PC in list        : end; indirect
//     TBB/TBH (0xE8Dx / hw2 0xF00x)      : end; indirect
//
// Non-terminator runs stop at 64 instructions, 256 bytes, or the end of the scanned range; the
// fallthrough address is enqueued as a new block start so discovery keeps covering the code.
// Targets are never followed into the skipped secure-area prefix or outside
// [baseAddr + skipBytes, baseAddr + code.size()). A visited set keyed by (addr, thumb) and a
// per-CPU block cap keep loops bounded.
struct AotBlockEntry {
    uint32_t addr;
    uint32_t size;
    uint32_t flags; // 0 = ARM, 1 = Thumb
};

struct InstrFlow {
    uint32_t size = 0;           // decoded instruction length in bytes (2/4 Thumb, 4 ARM)
    bool terminator = false;     // ends the current basic block
    bool enqueueTarget = false;  // has a static branch target that should become a block start
    uint32_t target = 0;
    bool targetThumb = false;
    bool enqueueFallthrough = false; // next sequential instruction is reachable code
};

InstrFlow DecodeArm(uint32_t pc, uint32_t instr) {
    InstrFlow f;
    f.size = 4u;
    const uint32_t cond = (instr >> 28) & 0xFu;
    const uint32_t op = (instr >> 24) & 0xFu;
    const uint32_t bits27_26 = (instr >> 26) & 0x3u;
    const uint32_t bits27_25 = (instr >> 25) & 0x7u;
    const uint32_t rd = (instr >> 12) & 0xFu;

    if (cond == 0xFu) {
        if ((instr & 0xFE000000u) == 0xFA000000u) {
            // BLX (immediate): H = bit24; switches to Thumb state, returns via fallthrough.
            uint32_t off = ((instr & 0x00FFFFFFu) << 2) | (((instr >> 24) & 1u) << 1);
            if (off & 0x02000000u) off |= 0xFC000000u;
            f.terminator = true;
            f.enqueueTarget = true;
            f.target = (pc + 8u + off) & ~1u;
            f.targetThumb = true;
            f.enqueueFallthrough = true;
            return f;
        }
        if (op == 0xFu) {
            // SVC (unconditional space): returns to the next instruction.
            f.terminator = true;
            f.enqueueFallthrough = true;
            return f;
        }
        if (bits27_25 == 0x3u || bits27_25 == 0x6u || bits27_25 == 0x7u) {
            // Undefined / permanently undefined space.
            f.terminator = true;
            return f;
        }
        // PLD/PLI and other unconditional-space instructions: not terminators.
        return f;
    }

    if (op == 0xAu || op == 0xBu) {
        uint32_t off = (instr & 0x00FFFFFFu) << 2;
        if (off & 0x02000000u) off |= 0xFC000000u;
        f.terminator = true;
        f.enqueueTarget = true;
        f.target = (pc + 8u + off) & ~3u;
        f.targetThumb = false;
        // BL always continues after the call; B does so only when conditional (cond != 0xE).
        f.enqueueFallthrough = (op == 0xBu) || (cond != 0xEu);
        return f;
    }
    if (op == 0xFu) {
        // SVC (conditional space).
        f.terminator = true;
        f.enqueueFallthrough = true;
        return f;
    }
    if ((instr & 0x0FFFFFF0u) == 0x012FFF10u || (instr & 0x0FFFFFF0u) == 0x012FFF30u) {
        // BX Rn / BLX Rn: indirect branch, no static target.
        f.terminator = true;
        return f;
    }

    if (bits27_25 == 0x3u && (instr & 0x10u) != 0u) {
        // Undefined instruction space (bits27-25 = 011 with bit4 = 1). Checked before the
        // load/store classification because bits27-26 of 011 are 01.
        f.terminator = true;
        return f;
    }
    if (bits27_26 == 0x0u) {
        // Data processing (register/immediate), multiplies, extra load/store.
        // Multiply and extra load/store share bits27-25 == 000 with bit7 = bit4 = 1.
        const bool isMulOrExtra = ((instr & 0x0E000090u) == 0x00000090u);
        if (!isMulOrExtra && rd == 0xFu) {
            const uint32_t dpOpcode = (instr >> 21) & 0xFu;
            if (dpOpcode >= 8u && dpOpcode <= 11u) {
                // TST/TEQ/CMP/CMN never write PC.
                return f;
            }
            f.terminator = true; // writes PC (MOV pc, lr / ADD pc, pc, r0 / ...)
            return f;
        }
    } else if (bits27_26 == 0x1u) {
        // Single data transfer (bit25 = 0: LDR/STR/LDRB/...) loading PC.
        const bool singleTransfer = (instr & 0x02000000u) == 0u;
        const bool loadBit = (instr & 0x00100000u) != 0u;
        if (singleTransfer && loadBit && rd == 0xFu) {
            f.terminator = true; // LDR pc, [...]
            return f;
        }
    } else if (bits27_25 == 0x4u) {
        // Block data transfer: LDM/POP loading PC.
        const bool loadBit = (instr & 0x00100000u) != 0u;
        if (loadBit && (instr & 0x8000u) != 0u) {
            f.terminator = true;
            return f;
        }
    }
    return f;
}

InstrFlow DecodeThumb16(uint32_t pc, uint16_t hw) {
    InstrFlow f;
    f.size = 2u;

    if ((hw & 0xF000u) == 0xD000u) {
        const uint32_t cond = (hw >> 8) & 0xFu;
        if (cond == 0xEu) {
            f.terminator = true; // UDF
            return f;
        }
        if (cond == 0xFu) {
            f.terminator = true; // SVC
            f.enqueueFallthrough = true;
            return f;
        }
        uint32_t off = (hw & 0xFFu) << 1;
        if (off & 0x100u) off |= 0xFFFFFE00u; // sign-extend 9-bit offset (imm8 << 1)
        f.terminator = true;
        f.enqueueTarget = true;
        f.target = (pc + 4u + off) & ~1u;
        f.targetThumb = true;
        f.enqueueFallthrough = true;
        return f;
    }
    if ((hw & 0xF800u) == 0xE000u) {
        // B (T2) unconditional.
        uint32_t off = (hw & 0x7FFu) << 1;
        if (off & 0x800u) off |= 0xFFFFF000u;
        f.terminator = true;
        f.enqueueTarget = true;
        f.target = (pc + 4u + off) & ~1u;
        f.targetThumb = true;
        return f;
    }
    if ((hw & 0xFF07u) == 0x4700u) {
        // BX Rm / BLX Rm (bits 6-3 = Rm, bit7 = L, bits2-0 = 000).
        f.terminator = true;
        return f;
    }
    if ((hw & 0xFF00u) == 0xBD00u) {
        // POP {..., pc}.
        f.terminator = true;
        return f;
    }
    if ((hw & 0xFF00u) == 0xDF00u) {
        // SVC.
        f.terminator = true;
        f.enqueueFallthrough = true;
        return f;
    }
    if ((hw & 0xFF00u) == 0xDE00u) {
        // UDF.
        f.terminator = true;
        return f;
    }
    if ((hw & 0xFC00u) == 0x4400u) {
        // High register operations: op = bits 9-8 (0 ADD, 1 CMP, 2 MOV, 3 BX/BLX handled above).
        const uint32_t op = (hw >> 8) & 0x3u;
        const uint32_t rd = ((hw >> 4) & 0x8u) | (hw & 0x7u);
        if (rd == 0xFu && (op == 0x0u || op == 0x2u)) {
            f.terminator = true; // ADD pc, Rm / MOV pc, Rm
            return f;
        }
    }
    return f;
}

InstrFlow DecodeThumb32(uint32_t pc, uint16_t hw1, uint16_t hw2) {
    InstrFlow f;
    f.size = 4u;
    const uint32_t top = (hw1 >> 11) & 0x1Fu;

    if (top == 0x1Eu) {
        // 11110 prefix: branches and data-processing (modified immediate).
        const uint32_t kind = hw2 & 0xD000u;
        if (kind == 0xD000u) {
            // BL (T1): Thumb target, links via LR -> fallthrough continues.
            f.terminator = true;
            f.enqueueTarget = true;
            f.target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~1u;
            f.targetThumb = true;
            f.enqueueFallthrough = true;
            return f;
        }
        if (kind == 0xC000u) {
            if ((hw2 & 1u) == 0u) {
                // BLX (T1): ARM target.
                f.terminator = true;
                f.enqueueTarget = true;
                f.target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~3u;
                f.targetThumb = false;
                f.enqueueFallthrough = true;
            } else {
                f.terminator = true; // undefined BLX encoding (bit0 must be 0)
            }
            return f;
        }
        if (kind == 0x9000u) {
            // B.W (T4) unconditional.
            f.terminator = true;
            f.enqueueTarget = true;
            f.target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~1u;
            f.targetThumb = true;
            return f;
        }
        if (kind == 0x8000u) {
            // B<cond>.W (T3); cond = hw1[9:6]. cond 0xE/0xF are undefined.
            const uint32_t cond = (hw1 >> 6) & 0xFu;
            f.terminator = true;
            if (cond == 0xEu || cond == 0xFu) return f;
            f.enqueueTarget = true;
            f.target = DecodeThumb2BranchTarget(pc, hw1, hw2) & ~1u;
            f.targetThumb = true;
            f.enqueueFallthrough = true;
            return f;
        }
        // Data-processing (modified immediate): 11110 i 0 op S Rn | imm3 Rd imm8.
        if ((hw1 & 0xFA00u) == 0xF000u && ((hw2 >> 8) & 0xFu) == 0xFu) {
            f.terminator = true; // MOV.W pc, #imm and friends
            return f;
        }
        return f;
    }
    if (top == 0x1Fu) {
        // 11111 prefix: load/store single. bit4 = L, Rt = hw2[15:12].
        if ((hw1 & 0xFE00u) == 0xF800u && (hw1 & 0x0010u) != 0u &&
            ((hw2 >> 12) & 0xFu) == 0xFu) {
            f.terminator = true; // LDR.W pc, [...]
            return f;
        }
        return f;
    }
    if (top == 0x1Du) {
        // 11101 prefix.
        if ((hw1 & 0xFFD0u) == 0xE890u && (hw2 & 0x8000u) != 0u) {
            f.terminator = true; // LDM.W / POP.W loading PC
            return f;
        }
        if ((hw1 & 0xFFF0u) == 0xE8D0u && (hw2 & 0xFFE0u) == 0xF000u) {
            f.terminator = true; // TBB/TBH table branch
            return f;
        }
        // Data-processing (shifted register): 1110 1010 op S Rn | imm3 Rd imm2 type Rm.
        if ((hw1 & 0xFE00u) == 0xEA00u && (hw2 & 0xFu) == 0xFu) {
            f.terminator = true; // MOV.W pc, Rm and friends
            return f;
        }
        return f;
    }
    return f;
}

std::vector<AotBlockEntry> BuildBasicBlocks(const std::vector<uint8_t>& code,
                                            uint32_t baseAddr,
                                            uint32_t skipBytes,
                                            const std::map<uint32_t, uint32_t>& seeds,
                                            uint32_t maxBlocks) {
    std::vector<AotBlockEntry> blocks;
    const uint32_t codeSize = static_cast<uint32_t>(code.size());
    if (codeSize == 0 || maxBlocks == 0) return blocks;

    const uint32_t kMaxBlockInstrs = 64u;
    const uint32_t kMaxBlockBytes = 256u;

    const uint32_t skip = std::min(skipBytes, codeSize);
    const uint32_t scanStart = baseAddr + skip;
    const uint32_t codeEnd = baseAddr + codeSize;
    auto inRange = [&](uint32_t addr) { return addr >= scanStart && addr < codeEnd; };

    struct BlockSeed {
        uint32_t addr;
        uint8_t thumb;
    };
    std::set<uint64_t> visited; // key = (uint64_t(addr) << 1) | thumb
    std::vector<BlockSeed> work;
    auto enqueue = [&](uint32_t addr, bool thumb) {
        if (!inRange(addr)) return;
        addr &= thumb ? ~1u : ~3u;
        if (addr < scanStart) return;
        const uint64_t key = (static_cast<uint64_t>(addr) << 1) | (thumb ? 1u : 0u);
        if (!visited.insert(key).second) return;
        work.push_back(BlockSeed{addr, static_cast<uint8_t>(thumb ? 1u : 0u)});
    };

    for (const auto& kv : seeds) {
        enqueue(kv.first, kv.second != 0u);
    }

    size_t cursor = 0;
    while (cursor < work.size() && blocks.size() < maxBlocks) {
        const BlockSeed seed = work[cursor++];
        const bool thumb = seed.thumb != 0u;
        const uint32_t blockStart = seed.addr;
        uint32_t pc = blockStart;
        uint32_t instrCount = 0;
        bool terminated = false;
        bool haveFallthrough = false;
        uint32_t fallthroughAddr = 0;

        auto handleFlow = [&](const InstrFlow& fl) {
            if (!fl.terminator) return false;
            if (fl.enqueueTarget) enqueue(fl.target, fl.targetThumb);
            if (fl.enqueueFallthrough && inRange(pc)) {
                fallthroughAddr = pc;
                haveFallthrough = true;
            }
            terminated = true;
            return true;
        };

        while (pc < codeEnd) {
            const uint32_t bytesDone = pc - blockStart;
            if (bytesDone >= kMaxBlockBytes || instrCount >= kMaxBlockInstrs) break;
            const size_t off = static_cast<size_t>(pc - baseAddr);
            if (thumb) {
                if (off + 2u > code.size()) break;
                const uint16_t hw1 = ReadU16(&code[off]);
                const bool is32 = (hw1 & 0xF800u) >= 0xE800u;
                InstrFlow fl;
                if (is32) {
                    if (off + 4u > code.size() || bytesDone + 4u > kMaxBlockBytes) break;
                    const uint16_t hw2 = ReadU16(&code[off + 2u]);
                    fl = DecodeThumb32(pc, hw1, hw2);
                } else {
                    fl = DecodeThumb16(pc, hw1);
                }
                pc += fl.size;
                ++instrCount;
                if (handleFlow(fl)) break;
            } else {
                if (off + 4u > code.size()) break;
                const uint32_t instr = ReadU32(&code[off]);
                const InstrFlow fl = DecodeArm(pc, instr);
                pc += 4u;
                ++instrCount;
                if (handleFlow(fl)) break;
            }
        }

        if (!terminated && pc < codeEnd) {
            // Block hit the instruction/byte cap (or an incomplete trailing instruction):
            // continue CFG discovery at the next instruction.
            fallthroughAddr = pc;
            haveFallthrough = true;
        }
        if (haveFallthrough) {
            enqueue(fallthroughAddr, thumb);
        }
        const uint32_t size = pc - blockStart;
        if (size > 0) {
            blocks.push_back(AotBlockEntry{blockStart, size, thumb ? 1u : 0u});
        }
    }

    std::sort(blocks.begin(), blocks.end(), [](const AotBlockEntry& a, const AotBlockEntry& b) {
        if (a.addr != b.addr) return a.addr < b.addr;
        return a.flags < b.flags;
    });
    return blocks;
}

} // namespace

NdsHeaderInfo NdsRomAnalyzer::ParseHeader(const std::string& romPath) {
    NdsHeaderInfo info;
    std::ifstream in(romPath, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return info;

    std::streamsize sz = in.tellg();
    if (sz < 512) return info;
    info.fileSize = static_cast<uint64_t>(sz);

    in.seekg(0, std::ios::beg);
    uint8_t hdr[512];
    in.read(reinterpret_cast<char*>(hdr), 512);
    if (in.gcount() < 512) return info;

    info.headerTitle.assign(reinterpret_cast<const char*>(hdr), 12);
    while (!info.headerTitle.empty() && (info.headerTitle.back() == '\0' || info.headerTitle.back() == ' ')) {
        info.headerTitle.pop_back();
    }
    info.gameCode.assign(reinterpret_cast<const char*>(hdr + 0x0C), 4);
    info.makerCode.assign(reinterpret_cast<const char*>(hdr + 0x10), 2);
    info.unitCode = hdr[0x12];
    info.romVersion = hdr[0x1E];
    info.arm9Offset = ReadU32(hdr + 0x20);
    info.arm9Entry = ReadU32(hdr + 0x24);
    info.arm9RamAddr = ReadU32(hdr + 0x28);
    info.arm9Size = ReadU32(hdr + 0x2C);
    info.arm7Offset = ReadU32(hdr + 0x30);
    info.arm7Entry = ReadU32(hdr + 0x34);
    info.arm7Size = ReadU32(hdr + 0x3C);
    info.bannerOffset = ReadU32(hdr + 0x68);
    info.headerCrc16 = ReadU16(hdr + 0x15E);
    info.valid = true;
    return info;
}

bool NdsRomAnalyzer::ExtractIconARGB(const std::string& romPath, std::vector<uint32_t>& outPixels) {
    NdsHeaderInfo info = ParseHeader(romPath);
    if (!info.valid || info.bannerOffset == 0 || info.bannerOffset + 0x240 > info.fileSize) {
        return false;
    }

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) return false;

    in.seekg(static_cast<std::streamoff>(info.bannerOffset + 0x20), std::ios::beg);
    uint8_t tiles[512];
    uint8_t palRaw[32];
    in.read(reinterpret_cast<char*>(tiles), sizeof(tiles));
    in.read(reinterpret_cast<char*>(palRaw), sizeof(palRaw));
    if (in.gcount() < 32) return false;

    uint32_t palette[16];
    palette[0] = 0x00000000u; // Transparent index 0
    for (int i = 1; i < 16; ++i) {
        uint16_t c = ReadU16(&palRaw[i * 2]);
        uint32_t r = ((c & 0x1Fu) * 255u) / 31u;
        uint32_t g = (((c >> 5) & 0x1Fu) * 255u) / 31u;
        uint32_t b = (((c >> 10) & 0x1Fu) * 255u) / 31u;
        palette[i] = 0xFF000000u | (r << 16) | (g << 8) | b;
    }

    outPixels.assign(32 * 32, 0);
    for (int ty = 0; ty < 4; ++ty) {
        for (int tx = 0; tx < 4; ++tx) {
            int tileIdx = ty * 4 + tx;
            const uint8_t* tile = &tiles[tileIdx * 32];
            for (int py = 0; py < 8; ++py) {
                for (int px = 0; px < 8; px += 2) {
                    uint8_t b = tile[py * 4 + (px / 2)];
                    uint8_t lo = b & 0x0F;
                    uint8_t hi = (b >> 4) & 0x0F;
                    int gx = tx * 8 + px;
                    int gy = ty * 8 + py;
                    outPixels[gy * 32 + gx] = palette[lo];
                    outPixels[gy * 32 + gx + 1] = palette[hi];
                }
            }
        }
    }
    return true;
}

BuildCompileResult NdsRomAnalyzer::CompileNativeBuild(
    const std::string& romPath,
    const std::string& buildDir,
    const std::string& cleanTitle,
    const std::string& shaderProfileId,
    int safRomFd,
    int safAotFd,
    int safManifestFd
) {
    BuildCompileResult res;
    const bool safMode = safRomFd >= 0 && safAotFd >= 0 && safManifestFd >= 0;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder", "Starting native build for '%s' -> %s",
                    cleanTitle.c_str(), safMode ? "<selected Builds folder>" : buildDir.c_str());

    NdsHeaderInfo hdr = ParseHeader(romPath);
    if (!hdr.valid) {
        res.errorMessage = "Invalid or unreadable NDS ROM header.";
        FlipLogger::Log(LogSeverity::Error, "FlipBuilder", "%s", res.errorMessage.c_str());
        return res;
    }
    res.gameCode = hdr.gameCode;

    if (!safMode) {
        struct stat dirStat {};
        if (stat(buildDir.c_str(), &dirStat) != 0 || !S_ISDIR(dirStat.st_mode)) {
            res.errorMessage = "Build directory does not exist.";
            return res;
        }
    }

    std::ifstream in(romPath, std::ios::binary);
    if (!in.is_open()) {
        res.errorMessage = "Could not open source ROM for reading.";
        return res;
    }

    // 1. Scan ARM9 executable for ARM + Thumb AOT entry seeds.
    //    When arm9Offset lands inside the secure area [0x4000, 0x8000) the ARM9 binary stored on
    //    the cartridge is encrypted (SetupDirectBoot decrypts 0x800 bytes starting at
    //    arm9Offset into RAM at boot), so the raw byte image of that prefix is garbage to the
    //    scanner. Skip the first min(0x800, arm9Size) bytes of the ARM9 code buffer in that case;
    //    seeds and CFG targets are RAM addresses, so anything landing in the skipped range is
    //    dropped too.
    std::vector<uint8_t> arm9Code;
    std::map<uint32_t, uint32_t> arm9Seeds;
    uint32_t arm9Base = hdr.arm9RamAddr;
    uint32_t arm9SkipBytes = 0;
    if (hdr.arm9Size > 0 && hdr.arm9Size <= 16 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm9Offset) + hdr.arm9Size <= hdr.fileSize) {
        arm9Code.resize(hdr.arm9Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm9Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm9Code.data()), static_cast<std::streamsize>(hdr.arm9Size));
        if (hdr.arm9Offset >= 0x4000u && hdr.arm9Offset < 0x8000u) {
            arm9SkipBytes = std::min<uint32_t>(0x800u, hdr.arm9Size);
        }
        std::vector<uint32_t> arm9EntrySeeds;
        arm9EntrySeeds.push_back(hdr.arm9Entry); // header ARM9EntryAddress (RAM address)
        arm9Seeds = ScanFunctionTargets(arm9Code, arm9Base, arm9SkipBytes, arm9EntrySeeds);
    }

    // 2. Scan ARM7 executable
    std::vector<uint8_t> arm7Code;
    std::map<uint32_t, uint32_t> arm7Seeds;
    uint32_t arm7Base = 0x02380000u;
    if (hdr.arm7Size > 0 && hdr.arm7Size <= 4 * 1024 * 1024 &&
        static_cast<uint64_t>(hdr.arm7Offset) + hdr.arm7Size <= hdr.fileSize) {
        arm7Code.resize(hdr.arm7Size);
        in.seekg(static_cast<std::streamoff>(hdr.arm7Offset), std::ios::beg);
        in.read(reinterpret_cast<char*>(arm7Code.data()), static_cast<std::streamsize>(hdr.arm7Size));
        // ARM7 binaries are never stored inside the secure area, so no prefix is skipped.
        std::vector<uint32_t> arm7EntrySeeds;
        arm7EntrySeeds.push_back(hdr.arm7Entry); // header ARM7EntryAddress (RAM address)
        arm7Seeds = ScanFunctionTargets(arm7Code, arm7Base, 0u, arm7EntrySeeds);
    }

    // Phase 3: decode-driven basic-block CFG extraction from the seed sets (per-CPU worklist).
    std::vector<AotBlockEntry> arm9Blocks =
        BuildBasicBlocks(arm9Code, arm9Base, arm9SkipBytes, arm9Seeds, 20000u);
    std::vector<AotBlockEntry> arm7Blocks =
        BuildBasicBlocks(arm7Code, arm7Base, 0u, arm7Seeds, 12000u);
    res.arm9BlockCount = static_cast<uint32_t>(arm9Blocks.size());
    res.arm7BlockCount = static_cast<uint32_t>(arm7Blocks.size());

    // 3. Stream ROM payload into the destination (SAF folder or local build dir) while computing CRC32
    std::string packedRomPath = safMode ? std::string() : (buildDir + "/game.fnrom");
    std::ofstream romOut;
    if (!safMode) {
        romOut.open(packedRomPath, std::ios::binary | std::ios::trunc);
        if (!romOut.is_open()) {
            res.errorMessage = "Failed to create packed ROM file in build directory.";
            return res;
        }
    }

    in.clear();
    in.seekg(0, std::ios::beg);
    std::vector<uint8_t> copyBuf(512 * 1024);
    uint32_t runningCrc = 0xFFFFFFFFu;
    uint64_t copiedBytes = 0;
    while (in) {
        in.read(reinterpret_cast<char*>(copyBuf.data()), static_cast<std::streamsize>(copyBuf.size()));
        std::streamsize got = in.gcount();
        if (got > 0) {
            runningCrc = Crc32Update(runningCrc, copyBuf.data(), static_cast<size_t>(got));
            if (safMode) {
                if (!WriteAllFd(safRomFd, copyBuf.data(), static_cast<size_t>(got))) {
                    res.errorMessage = "Failed writing game.fnrom to the selected Builds folder.";
                    return res;
                }
            } else {
                romOut.write(reinterpret_cast<const char*>(copyBuf.data()), got);
                if (!romOut.good()) {
                    romOut.close();
                    res.errorMessage = "Failed writing game.fnrom to the build directory.";
                    return res;
                }
            }
            copiedBytes += static_cast<uint64_t>(got);
        }
    }
    uint32_t sourceCrc = runningCrc ^ 0xFFFFFFFFu;
    if (safMode) {
        fsync(safRomFd);
        if (copiedBytes != hdr.fileSize) {
            res.errorMessage = "I/O error while writing game.fnrom to the selected Builds folder.";
            return res;
        }
        res.romCrc32 = sourceCrc;
    } else {
        romOut.flush();
        bool romWriteOk = romOut.good();
        romOut.close();
        if (!romWriteOk || copiedBytes != hdr.fileSize) {
            res.errorMessage = "I/O error while writing native build package.";
            return res;
        }
        // 4. Verify written payload CRC32 matches source exactly
        std::ifstream verifyIn(packedRomPath, std::ios::binary);
        res.romCrc32 = ComputeCrc32Stream(verifyIn);
        verifyIn.close();
        if (res.romCrc32 != sourceCrc) {
            res.errorMessage = "Payload CRC32 verification failed.";
            return res;
        }
    }

    // 5. Write AOT basic-block index binary
    //    FLIPAOT3 layout (little-endian):
    //      [0..7]   magic bytes 'F','L','I','P','A','O','T','3'
    //      [8..11]  u32 version = 3
    //      [12..15] u32 arm9BlockCount
    //      [16..19] u32 arm7BlockCount
    //      then arm9BlockCount entries {u32 addr, u32 size (decoded byte length), u32 flags
    //      (0 = ARM, 1 = Thumb)} sorted by addr, followed by arm7BlockCount entries likewise.
    std::string aotPath = safMode ? std::string() : (buildDir + "/aot_index.bin");
    std::string aotBlob;
    {
        const char magic[8] = {'F', 'L', 'I', 'P', 'A', 'O', 'T', '3'};
        aotBlob.append(magic, 8);
        uint32_t header[3] = {3u, res.arm9BlockCount, res.arm7BlockCount};
        aotBlob.append(reinterpret_cast<const char*>(header), sizeof(header));
        if (!arm9Blocks.empty()) {
            aotBlob.append(reinterpret_cast<const char*>(arm9Blocks.data()),
                           arm9Blocks.size() * sizeof(AotBlockEntry));
        }
        if (!arm7Blocks.empty()) {
            aotBlob.append(reinterpret_cast<const char*>(arm7Blocks.data()),
                           arm7Blocks.size() * sizeof(AotBlockEntry));
        }
    }
    if (safMode) {
        if (!WriteAllFd(safAotFd, aotBlob.data(), aotBlob.size())) {
            res.errorMessage = "Failed writing aot_index.bin to the selected Builds folder.";
            return res;
        }
        fsync(safAotFd);
    } else {
        std::ofstream aotOut(aotPath, std::ios::binary | std::ios::trunc);
        if (!aotOut.is_open()) {
            res.errorMessage = "Failed to create AOT block index.";
            return res;
        }
        aotOut.write(aotBlob.data(), static_cast<std::streamsize>(aotBlob.size()));
        aotOut.flush();
        bool aotOk = aotOut.good();
        aotOut.close();
        if (!aotOk) {
            res.errorMessage = "Failed to write AOT block index.";
            return res;
        }
    }

    // 6. Write build manifest JSON (build_manifest.json)
    std::string manifestPath = safMode ? std::string() : (buildDir + "/build_manifest.json");
    std::ostringstream manBuf;
    const char* sysStr = (hdr.unitCode == 2) ? "DSi-Enhanced" :
                         (hdr.unitCode == 3) ? "DSi-Exclusive" : "NDS";
    const long long builtAt = static_cast<long long>(std::time(nullptr));
    manBuf << "{\n"
           << "  \"formatVersion\": 2,\n"
           << "  \"cleanTitle\": \"" << EscapeJson(cleanTitle) << "\",\n"
           << "  \"gameCode\": \"" << EscapeJson(hdr.gameCode) << "\",\n"
           << "  \"system\": \"" << sysStr << "\",\n"
           << "  \"headerCrc16\": \"" << std::hex << std::uppercase << hdr.headerCrc16 << std::dec << "\",\n"
           << "  \"romCrc32\": \"" << std::hex << std::uppercase << res.romCrc32 << std::dec << "\",\n"
           << "  \"arm9AotBlocks\": " << res.arm9BlockCount << ",\n"
           << "  \"arm7AotBlocks\": " << res.arm7BlockCount << ",\n"
           << "  \"aotFormat\": 3,\n"
           << "  \"aotScanner\": 4,\n"
           << "  \"payloadFile\": \"game.fnrom\",\n"
           << "  \"payloadBytes\": " << copiedBytes << ",\n"
           << "  \"shaderProfile\": \"" << EscapeJson(shaderProfileId) << "\",\n"
           << "  \"compiler\": \"Flip Native Build Packager v2\",\n"
           << "  \"verified\": true,\n"
           << "  \"builtAt\": " << builtAt << "\n"
           << "}\n";
    std::string manifestBlob = manBuf.str();
    if (safMode) {
        if (!WriteAllFd(safManifestFd, manifestBlob.data(), manifestBlob.size())) {
            res.errorMessage = "Failed writing build_manifest.json to the selected Builds folder.";
            return res;
        }
        fsync(safManifestFd);
    } else {
        std::ofstream manOut(manifestPath, std::ios::trunc);
        if (!manOut.is_open()) {
            res.errorMessage = "Failed to create build manifest.";
            return res;
        }
        manOut.write(manifestBlob.data(), static_cast<std::streamsize>(manifestBlob.size()));
        manOut.flush();
        bool manOk = manOut.good();
        manOut.close();
        if (!manOk) {
            res.errorMessage = "Failed to write build manifest.";
            return res;
        }
        // 7. Final on-disk artifact verification
        struct stat st {};
        if (stat(packedRomPath.c_str(), &st) != 0 || static_cast<uint64_t>(st.st_size) != hdr.fileSize) {
            res.errorMessage = "Final payload verification failed.";
            return res;
        }
        if (stat(aotPath.c_str(), &st) != 0 || st.st_size < 20) {
            res.errorMessage = "Final AOT index verification failed.";
            return res;
        }
        if (stat(manifestPath.c_str(), &st) != 0 || st.st_size < 64) {
            res.errorMessage = "Final build manifest verification failed.";
            return res;
        }
    }

    res.success = true;
    FlipLogger::Log(LogSeverity::Info, "FlipBuilder",
                    "Build complete for '%s' [%s]: ARM9=%u blocks, ARM7=%u blocks, CRC32=%08X, %llu bytes",
                    cleanTitle.c_str(), hdr.gameCode.c_str(), res.arm9BlockCount, res.arm7BlockCount,
                    res.romCrc32, static_cast<unsigned long long>(copiedBytes));
    return res;
}

} // namespace flip
