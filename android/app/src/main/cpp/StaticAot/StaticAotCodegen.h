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
//   state->CPSR reflects flags / T bit, state->InstrCount is incremented per
//   instruction stepped (including predicated-off ones), and state->Cycles holds
//   the block's per-instruction cycle delta. Every instruction calls the
//   CycleHelper; instructions that can raise exceptions/bus aborts route through
//   MemoryHelper/SpecialHelper and checkpoint state->Status after completion.
//
// `cpuNum` selects ARM9 (0) or ARM7 (1) semantics for the few instructions
// where melonDS's ARMv5 and ARMv4 cores differ (MUL carry handling on ARM7,
// Thumb BLX availability and POP {PC} interworking).
//
// Phase 7 adds per-instruction cycle accounting matching the interpreter/JIT
// AddCycles_C/CI/CDI/CD and ARM7MemTimings behaviour, intra-block IRQ/Halted/
// IdleLoop checkpoints, 5-arg memory helper calls with instruction PC and clean
// ARM9 data-abort block exit, plus JumpTo-based branches/exceptions. Every data
// access and every helper-dependent instruction calls back into the runtime;
// unsupported blocks (other Thumb-2 encodings, PC-loading transfers, ...)
// return supported=false so the caller falls back to the existing ARM64 JIT.
CompiledBlock CompileBlockArm(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                              uint32_t cpuNum);

// Thumb-1 counterpart. Entry state->R[15] = guestAddr + 2, CPSR.T set.
CompiledBlock CompileBlockThumb(const uint8_t* bytes, uint32_t maxBytes, uint32_t guestAddr,
                                uint32_t cpuNum);

} // namespace flip::staticaot
