#pragma once

#include <cstdint>

namespace melonDS { class ARM; }

namespace flip::staticaot {

// Stable, ABI-simple guest CPU state passed to statically compiled ARM64 blocks.
// Generated blocks receive a pointer to this struct in x0 and address all guest
// registers/flags via fixed byte offsets (0..63 = R[0..15], 64 = CPSR,
// 68 = Cycles, 72 = CodeCycles, 76 = InstrCount).
struct StaticCpuState {
    uint32_t R[16];
    uint32_t CPSR;
    int32_t Cycles;
    int32_t CodeCycles;
    uint32_t InstrCount;
};

using BlockFn = void (*)(StaticCpuState*);

// Copy state out of / back into the melonDS ARM core. SyncToState sets up the
// block-boundary convention: R[15] already holds currentAddr + (thumb?2:4) in
// the core, InstrCount starts at 0.
void SyncToState(StaticCpuState& out, melonDS::ARM* cpu, bool thumb);
void SyncFromState(const StaticCpuState& in, melonDS::ARM* cpu);

// Experimental hybrid static core control. When disabled (default), the core
// takes the existing ARM64 JIT path unchanged.
void SetStaticAotEnabled(bool enabled);
bool IsStaticAotEnabled();

// Runtime hook called from ARM::Execute<JIT> before looking up a JIT block.
// Returns true only when a statically compiled block ran (or a supported block
// was compiled and executed this call). Returns false if unsupported, disabled,
// or an internal error occurred; caller then uses the normal JIT path.
bool TryRunStaticBlock(melonDS::ARM* cpu, uint32_t instrAddr, bool thumb);

// Diagnostics: number of statically compiled block executions and compilations
// since the last ResetStaticAotStats() call.
void ResetStaticAotStats();
uint64_t StaticBlockExecutions();
uint64_t StaticBlockCompilations();

} // namespace flip::staticaot
