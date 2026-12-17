#pragma once

#include <cstdint>
#include <vector>

namespace flip::staticaot {

// Result of statically compiling one basic block to native ARM64 code.
struct CompiledBlock {
    bool supported = false;       // true only if the whole block was emitted
    uint32_t bytesConsumed = 0;   // guest bytes covered by this block (multiple of 2/4)
    uint32_t instrCount = 0;      // guest instructions covered
    uint32_t memoryOpCount = 0;   // dynamic data-bus accesses in one execution
    std::vector<uint8_t> code;    // raw AArch64 machine code, little endian
};

// Compiles a straight-line/branch-terminated ARM basic block. The emitted function
// has signature `void block(StaticCpuState*)` and operates on the stable StaticCpuState
// ABI declared in StaticAotRuntime.h.
//
// Entry convention:
//   state->R[15] = guestAddr + 4 (ARM pipeline convention at block boundary)
//   state->CPSR bit 5 (T) is expected clear.
// Exit convention:
//   state->R[15] = nextBlockAddr + 4 (or target + 2 if switching to Thumb)
//   state->CPSR reflects flags / T bit, and state->InstrCount is incremented per
//   executed guest instruction.
//
// `cpuNum` selects ARM9 (0) or ARM7 (1) semantics for the few instructions
// where melonDS's ARMv5 and ARMv4 cores differ (MUL carry handling on ARM7,
// Thumb BLX availability and POP {PC} interworking).
//
// Phase 6 covers predicated ARM ALU, shifted register operands, MUL/MLA and
// long multiplies, MRS/MSR/MRC/MCR and SVC through the runtime special helper,
// Thumb-1 shifts/ADR/LDMIA/STMIA/PUSH/POP with LR and PC, hi-register ops and
// BL/BLX pairs, plus the Phase-5 conservative data transfers. Every data
// access and every helper-dependent instruction calls back into the runtime;
// unsupported blocks (other Thumb-2 encodings, PC-loading transfers, ...)
// return supported=false so the caller falls back to the existing ARM64 JIT.
CompiledBlock CompileBlockArm(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                              uint32_t cpuNum);

// Thumb-1 counterpart. Entry state->R[15] = guestAddr + 2, CPSR.T set.
CompiledBlock CompileBlockThumb(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                                uint32_t cpuNum);

} // namespace flip::staticaot
