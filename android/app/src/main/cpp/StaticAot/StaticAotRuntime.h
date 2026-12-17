#pragma once

#include <cstddef>
#include <cstdint>

#include "StaticAotStats.h"
#include "StaticAotTiming.h"

namespace melonDS { class ARM; }

namespace flip::staticaot {

struct StaticCpuState;

// Stable generated-code -> runtime trampoline ABI. Parameters are passed in
// w0..w4 (little-endian AArch64 C calling convention) and reads return their
// value in w0.
//
// MemoryHelper(state, op, addr, value, instrAddr)
//   Performs exactly one data-bus access (MMIO side effects included) at the
//   guest instruction `instrAddr`. Unlike earlier phases it no longer completes
//   cycle accounting; CycleHelper(DataLoad/DataStore) does that with the real
//   AddCycles_CDI/AddCycles_CD path once the instruction's data accesses are
//   done. After every access the helper writes state->Status (see flags below)
//   so generated code can checkpoint pending IRQ/Halted/IdleLoop and detect
//   data aborts (ARM9 DataAbort changes CPSR/R15, which the helper copies back
//   into StaticCpuState before returning).
enum class StaticMemoryOp : uint32_t {
    Read8 = 0, Read16 = 1, Read32 = 2, Read32Sequential = 3,
    Write8 = 4, Write16 = 5, Write32 = 6, Write32Sequential = 7,
};
using StaticMemoryHelper = uint32_t (*)(StaticCpuState*, uint32_t, uint32_t, uint32_t,
                                        uint32_t);

// Runtime helper for register-shifted operands (ARM data processing and
// Thumb-1 shifts). The block passes state in x0, the encoded shift op (see
// StaticAotAlu.h) in w1, the value in w2 and the immediate/register amount in
// w3; the shifted operand is returned in w0 and CPSR.C is updated when the op
// requests it.
using StaticShiftHelper = uint32_t (*)(StaticCpuState*, uint32_t, uint32_t, uint32_t);

// Runtime helper for instructions that depend on full ARM core state:
//   Svc  -> A_SVC / T_SVC (exception entry, JumpTo pipeline refill cycles)
//   Mrs  -> A_MRS
//   Msr  -> A_MSR_REG / A_MSR_IMM (flags fields only; control fields rejected)
//   Mrc  -> A_MRC (CP15 on ARM9, CP14 debug no-op on ARM7, undefined otherwise)
//   Mcr  -> A_MCR (same)
//   Jump -> calls cpu->JumpTo(target) so pipeline refill cycles, RegionCodeCycles
//           / CodeRegion / CodeCycles updates, ARM9 prefetch-abort checks and
//           MonitorARM9Jump behave exactly like the interpreter/JIT.
// w1 = op, w2 = raw guest instruction (Svc/Mrs/Msr/Mrc/Mcr) or jump target
// (Jump), w3 = guest instruction address. Returns 1 in w0 when an exception was
// taken (Svc, undefined MRC/MCR) and 0 otherwise.
enum class StaticSpecialOp : uint32_t { Svc = 0, Mrs = 1, Msr = 2, Mrc = 3, Mcr = 4, Jump = 5 };
using StaticSpecialHelper = uint32_t (*)(StaticCpuState*, uint32_t, uint32_t, uint32_t);

// Per-instruction cycle accounting helper. Mirrors melonDS's AddCycles_C,
// AddCycles_CI(numI), AddCycles_CDI and AddCycles_CD for both ARMv5 (ARM9) and
// ARMv4 (ARM7 + ARM7MemTimings). Chosen over compile-time precomputed costs
// because region timings (MemTimings/PU remaps/ITCM enable/ARM7 32KB timing
// index) can change at runtime without the guest code bytes changing, which
// the static block cache's SMC snapshot would not detect; the tradeoff is one
// C++ call per guest instruction. The helper sets cpu->R[15] to the
// instruction's pipeline PC (instrAddr + 8 ARM / +4 Thumb), derives ARM9
// CodeCycles from the live RegionCodeCycles/ITCMSize/cache rules (or 0 for the
// second halfword of a Thumb word), leaves ARM7 CodeCycles untouched (it is the
// ARM7MemTimings index maintained by JumpTo), calls the core's virtual
// AddCycles_* method and folds the delta into state->Cycles.
//
// StaticCycleOp::Code          AddCycles_C()
// StaticCycleOp::Internal      AddCycles_CI(arg1)          (arg1 = internal cycles)
// StaticCycleOp::DataLoad      AddCycles_CDI()             (after data accesses)
// StaticCycleOp::DataStore     AddCycles_CD()
// StaticCycleOp::InternalArm7Mul  AddCycles_CI(var) for ARM7 multiplies:
//                              arg1 = StaticArm7MulKind, arg2 = rs (ARM) / a (Thumb)
// StaticCycleOp::DataLoadPostJump  AddCycles_CDI() using CPU state left by a
//                              preceding Jump helper (Thumb POP {pc}: melonDS
//                              T_POP calls JumpTo before AddCycles_CDI)
enum class StaticCycleOp : uint32_t {
    Code = 0,
    Internal = 1,
    DataLoad = 2,
    DataStore = 3,
    InternalArm7Mul = 4,
    DataLoadPostJump = 5,
};
using StaticCycleHelper = uint32_t (*)(StaticCpuState*, uint32_t, uint32_t, uint32_t,
                                       uint32_t);

// StaticCpuState::Status bits. Exit is set only for conditions the melonDS
// dispatch loop (ARM.cpp) acts on identically after a JIT block: pending
// unmasked IRQ (IRQ && !(CPSR & 0x80)), Halted, IdleLoop, or a data abort.
// A masked pending IRQ does not stop interpreter execution, so it does not set
// Exit either (avoiding a zero-progress loop with static blocks).
constexpr uint32_t kStaticStatusExit = 1u << 0;
constexpr uint32_t kStaticStatusDataAbort = 1u << 1;
constexpr uint32_t kStaticStatusHalted = 1u << 2;
constexpr uint32_t kStaticStatusIrq = 1u << 3;
constexpr uint32_t kStaticStatusIdleLoop = 1u << 4;

// Stable, ABI-simple guest CPU state passed to statically compiled ARM64 blocks.
// Generated blocks receive a pointer to this struct in x0 and address all guest
// fields via fixed byte offsets:
//   0..63   R[0..15]         64  CPSR
//   68      Cycles           per-block cycle delta accumulated by CycleHelper
//   72      CodeCycles       diagnostic code-side cycles of the last instruction
//   76      InstrCount       instructions stepped (incl. predicated-off)
//   80      CpuContext       melonDS::ARM*
//   88      MemoryHelper     96  ShiftHelper
//   104     SpecialHelper    112 CycleHelper
//   120     Status           124 DataCycles (last memory access, diagnostics)
// The block signature remains `void(StaticCpuState*)`.
struct StaticCpuState {
    uint32_t R[16];
    uint32_t CPSR;
    int32_t Cycles;
    int32_t CodeCycles;
    uint32_t InstrCount;
    void* CpuContext;
    StaticMemoryHelper MemoryHelper;
    StaticShiftHelper ShiftHelper;
    StaticSpecialHelper SpecialHelper;
    StaticCycleHelper CycleHelper;
    uint32_t Status;
    int32_t DataCycles;
};

static_assert(offsetof(StaticCpuState, CpuContext) == 80, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, MemoryHelper) == 88, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, ShiftHelper) == 96, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, SpecialHelper) == 104, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, CycleHelper) == 112, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, Status) == 120, "StaticCpuState ABI drift");
static_assert(offsetof(StaticCpuState, DataCycles) == 124, "StaticCpuState ABI drift");
static_assert(sizeof(StaticCpuState) == 128, "StaticCpuState ABI drift");

using BlockFn = void (*)(StaticCpuState*);

// Copy state out of / back into the melonDS ARM core. SyncToState sets up the
// block-boundary convention: R[15] already holds currentAddr + (thumb?2:4) in
// the core, Cycles/InstrCount/Status start at 0. SyncFromState adds the block's
// accumulated cycle delta to cpu->Cycles; it never touches the core's
// StopExecution union (Halted/IRQ/IdleLoop), CodeRegion/RegionCodeCycles or the
// ARM7 CodeCycles timing index, so ARM.cpp's post-block StopExecution handling
// behaves identically to the JIT path.
void SyncToState(StaticCpuState& out, melonDS::ARM* cpu, bool thumb);
void SyncFromState(const StaticCpuState& in, melonDS::ARM* cpu);

// Experimental hybrid static core control. When disabled (default), the core
// takes the existing ARM64 JIT path unchanged.
void SetStaticAotEnabled(bool enabled);
bool IsStaticAotEnabled();

// Runtime hook called from ARM::Execute<JIT> before looking up a JIT block.
// The guest PC is classified to an executable region and localized physical
// identity first; non-executable regions, wrong-CPU mirrors and unmapped
// ranges return false so the caller takes the unchanged JIT path.
// Returns true when a statically compiled block ran, or when an actionable
// StopExecution condition (unmasked pending IRQ / Halted / IdleLoop) is already
// pending at the block boundary so ARM.cpp's shared post-block StopExecution
// handling runs without executing stale instructions. Returns false if
// unsupported, disabled, or an internal error occurred; caller then uses the
// normal JIT path.
//
// Self-modifying code safety comes from the page-generation cache in
// StaticAotCache.h: blocks are keyed by (cpuNum, thumb mode, region, localized
// offset, guest virtual address) and record the generations of the logical
// 4 KiB code pages they were compiled from. CPU/DMA/MMIO writes, CP15 TCM
// writes, JIT InvalidateByAddr/ResetBlockCache and ITCM/WVRAM bulk
// invalidation bump those generations and drop dependent entries, so a lookup
// fails immediately once the code bytes may have changed (no per-execution
// byte compare). Pages holding static blocks stay write-protected through the
// core hooks so JIT fastmem stores reach the same invalidation path.
bool TryRunStaticBlock(melonDS::ARM* cpu, uint32_t instrAddr, bool thumb);

// Diagnostics: number of statically compiled block executions and compilations
// since the last ResetStaticAotStats() call.
void ResetStaticAotStats();
uint64_t StaticBlockExecutions();
uint64_t StaticBlockCompilations();
uint64_t StaticMemoryOperations();

// Diagnostics: dispatch outcomes offered to the static core while enabled.
// attempts = executions + checkpoints + unsupported + fallbacks. Unsupported
// counts blocks codegen rejected (cached misses); fallbacks covers every other
// decline (non-executable region, error). The caller runs the JIT for both
// unsupported and fallback outcomes.
uint64_t StaticAttemptCount();
uint64_t StaticFallbackCount();
uint64_t StaticUnsupportedCount();
uint64_t StaticCheckpointCount();

// Combined snapshot of the toggle state, counters and bounded block cache for
// the Diagnostics report and Performance Lab (JNI nativeGetStaticAotStats).
StaticAotStatsSnapshot StaticGetStats();

// Diagnostics: bounded static block cache state (see StaticAotCache.h).
uint64_t StaticCacheBlockCount();
uint64_t StaticCacheByteCount();
uint64_t StaticCacheEvictions();
uint64_t StaticCacheInvalidations();

} // namespace flip::staticaot
