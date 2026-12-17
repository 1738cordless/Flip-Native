#pragma once

#include <cstddef>
#include <cstdint>

namespace melonDS { class ARM; }

namespace flip::staticaot {

struct StaticCpuState;

// Stable generated-code -> runtime trampoline ABI. The block passes its state
// pointer in x0, operation in w1, address in w2, and store value in w3; reads
// return their value in w0. The trampoline is called once per bus access, plus
// once with CompleteLoad/CompleteStore per guest memory instruction so melonDS's
// matching AddCycles_CDI/AddCycles_CD path runs exactly once.
enum class StaticMemoryOp : uint32_t {
    Read8, Read16, Read32, Read32Sequential,
    Write8, Write16, Write32, Write32Sequential,
    CompleteLoad, CompleteStore,
};
using StaticMemoryHelper = uint32_t (*)(StaticCpuState*, uint32_t, uint32_t, uint32_t);

// Stable, ABI-simple guest CPU state passed to statically compiled ARM64 blocks.
// Generated blocks receive a pointer to this struct in x0 and address all guest
// registers/flags via fixed byte offsets (0..63 = R[0..15], 64 = CPSR,
// 68 = Cycles, 72 = CodeCycles, 76 = InstrCount, 80 = CpuContext,
// 88 = MemoryHelper). The block signature remains `void(StaticCpuState*)`.
struct StaticCpuState {
    uint32_t R[16];
    uint32_t CPSR;
    int32_t Cycles;
    int32_t CodeCycles;
    uint32_t InstrCount;
    void* CpuContext;
    StaticMemoryHelper MemoryHelper;
};

static_assert(offsetof(StaticCpuState, CpuContext) == 80, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, MemoryHelper) == 88, "StaticCpuState ABI drift");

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
uint64_t StaticMemoryOperations();

} // namespace flip::staticaot
