// Flip Native - Static AOT runtime (experimental hybrid static core).
//
// Owns the cache of statically compiled AArch64 basic blocks (produced by
// StaticAotCodegen) and marshals guest CPU state between melonDS's ARM core
// and the generated block ABI (StaticCpuState, see StaticAotRuntime.h).
//
// Design rules:
//  - When disabled (default), ARM::Execute<JIT> takes the stock ARM64 JIT path.
//  - Every failure path is non-fatal: TryRunStaticBlock returns false so the
//    caller falls back to the existing JIT.
//  - Self-modifying-code safety uses the page-generation cache in
//    StaticAotCache.h: every block/miss records the generation of the logical
//    4 KiB code pages it was compiled from, and every core invalidation path
//    (CPU/DMA/CP15 writes via ARMJIT::CheckAndInvalidate, JIT InvalidateByAddr
//    / ResetBlockCache / ITCM+WVRAM bulk invalidation) bumps those generations
//    and drops dependent entries. There is no per-execution raw byte compare.
//  - Pages holding static blocks are pinned so the JIT's fastmem write
//    protection stays enabled on them; JIT fastmem stores that would bypass
//    the normal write path fault into the slow path and therefore reach the
//    same invalidation hook. Protection state is reconciled against the JIT's
//    own code index through ARMJIT::ReconcileCodeProtection.
//  - Generated blocks are keyed by (cpuNum, thumb mode, executable region,
//    localized physical offset, guest virtual address). Non-executable
//    regions, unmapped mirrors and empty/unfetchable code return false and
//    fall back to the JIT unchanged.
//  - Cycles are accounted per instruction by StaticCycleTrampoline, calling the
//    core's own AddCycles_* methods with live region timings.
//  - Guest fetches go through the CPU's CodeRead32/16 with a full snapshot of
//    the mutable ARM core fetch state saved and restored around the reads.
//  - Reentrancy: helpers invoked by a running block may write code memory,
//    trigger DMA or raise IRQs, which invalidates (or evicts) cache entries
//    from inside the block's execution. Entries are handed out as shared_ptr
//    and own their executable payload, so the block being executed is never
//    unmapped while it runs; the cache lock is never held across a call into
//    the core.

#include "StaticAotRuntime.h"
#include "StaticAotAlu.h"
#include "StaticAotCache.h"
#include "StaticAotStats.h"
#include "StaticAotCodegen.h"
#include "StaticAotHooks.h"

#include "ARM.h"
#include "NDS.h"
#include "Platform.h"

#if defined(JIT_ENABLED)
#include "ARMJIT.h"
#include "ARMJIT_Memory.h"
#include "ARMJIT_Internal.h"
#endif

#include <algorithm>
#include <atomic>
#include <climits>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

#include <sys/mman.h>
#include <unistd.h>

#ifndef MAP_ANONYMOUS
#define MAP_ANONYMOUS MAP_ANON
#endif

namespace flip::staticaot {
namespace {

constexpr size_t kMaxGuestBytes = 128;
constexpr size_t kMaxCodeBytesPerBlock = 1024u * 1024u;
constexpr size_t kMissSnapshotBytes = 16;

std::atomic<bool> gEnabled{false};
// Lifetime dispatch-outcome / compilation / memory-op counters (header-only so
// the host stats tests compile the same logic).
StaticAotCounters gCounters;

// Per-CPU mutex serialises static-AOT transitions for a given guest CPU and
// guarantees an entry's executable memory cannot be unmapped while that CPU is
// executing it. Lock order is always cpu mutex -> cache mutex, and the cache
// mutex is never held while calling into the core.
std::mutex gCpuMutex[2];
std::mutex gCacheMutex;
BlockCache gCache;
std::atomic<bool> gCacheActive{false};

// Concrete payload owned by each CacheEntry (released by ~CacheEntry).
struct BlockPayload {
    void* mem = nullptr;
    size_t memSize = 0;
    BlockFn fn = nullptr;
};

void ReleaseBlockPayload(void* raw) {
    auto* payload = static_cast<BlockPayload*>(raw);
    if (!payload) return;
    if (payload->mem) {
        munmap(payload->mem, payload->memSize);
        payload->mem = nullptr;
    }
    delete payload;
}

using CachePtr = std::shared_ptr<CacheEntry>;

size_t HostPageSize() {
    static const size_t page = []() -> size_t {
        long v = sysconf(_SC_PAGESIZE);
        return (v > 0) ? static_cast<size_t>(v) : 4096u;
    }();
    return page;
}

#ifdef JIT_ENABLED
// The JIT instance currently executing guest code on this thread. Hooks may
// fire while NDS::Current is not yet set (boot/reset); in that case the cache
// is empty (ResetBlockCache flushed it) and there is no protection to sync.
melonDS::ARMJIT* ActiveJit() {
    melonDS::NDS* nds = melonDS::NDS::Current;
    return nds ? &nds->JIT : nullptr;
}

void ApplyPageChanges(melonDS::ARMJIT* jit, const std::vector<PageChange>& changes) {
    if (!jit) return;
    for (const PageChange& change : changes) {
        jit->ReconcileCodeProtection(static_cast<int>(change.region),
                                     change.page << kCodePageShift);
    }
}
#endif

// Snapshot of the mutable ARM core state that code fetches can observe or
// mutate (CodeRead32 updates CodeCycles; SetupCodeMem updates CodeMem; bus reads
// may observe R[15]). Restored unconditionally on scope exit.
struct ArmFetchSnapshot {
    melonDS::ARM* cpu;
    uint32_t R[16];
    uint32_t CPSR;
    int32_t Cycles;
    uint32_t CodeRegion;
    int32_t CodeCycles;
    uint32_t DataRegion;
    int32_t DataCycles;
    uint32_t CurInstr;
    uint32_t NextInstr[2];
    uint8_t Halted;
    uint8_t IRQ;
    uint8_t IdleLoop;
    melonDS::MemRegion CodeMem;
    int32_t RegionCodeCycles;

    explicit ArmFetchSnapshot(melonDS::ARM* c) : cpu(c) {
        std::memcpy(R, cpu->R, sizeof(R));
        CPSR = cpu->CPSR;
        Cycles = static_cast<int32_t>(cpu->Cycles);
        CodeRegion = cpu->CodeRegion;
        CodeCycles = static_cast<int32_t>(cpu->CodeCycles);
        DataRegion = cpu->DataRegion;
        DataCycles = static_cast<int32_t>(cpu->DataCycles);
        CurInstr = cpu->CurInstr;
        NextInstr[0] = cpu->NextInstr[0];
        NextInstr[1] = cpu->NextInstr[1];
        Halted = cpu->Halted;
        IRQ = cpu->IRQ;
        IdleLoop = cpu->IdleLoop;
        CodeMem = cpu->CodeMem;
        RegionCodeCycles = 0;
        if (cpu->Num == 0) {
            RegionCodeCycles = static_cast<int32_t>(
                static_cast<melonDS::ARMv5*>(cpu)->RegionCodeCycles);
        }
    }

    ~ArmFetchSnapshot() {
        std::memcpy(cpu->R, R, sizeof(R));
        cpu->CPSR = CPSR;
        cpu->Cycles = Cycles;
        cpu->CodeRegion = CodeRegion;
        cpu->CodeCycles = CodeCycles;
        cpu->DataRegion = DataRegion;
        cpu->DataCycles = DataCycles;
        cpu->CurInstr = CurInstr;
        cpu->NextInstr[0] = NextInstr[0];
        cpu->NextInstr[1] = NextInstr[1];
        cpu->Halted = Halted;
        cpu->IRQ = IRQ;
        cpu->IdleLoop = IdleLoop;
        cpu->CodeMem = CodeMem;
        if (cpu->Num == 0) {
            static_cast<melonDS::ARMv5*>(cpu)->RegionCodeCycles = RegionCodeCycles;
        }
    }

    ArmFetchSnapshot(const ArmFetchSnapshot&) = delete;
    ArmFetchSnapshot& operator=(const ArmFetchSnapshot&) = delete;
};

// Reads nbytes of guest instruction bytes starting at addr through the CPU's
// CodeRead32/16 primitives. Restores all mutable CPU state before returning.
bool FetchGuestBytes(melonDS::ARM* cpu, uint32_t addr, bool thumb,
                     uint8_t* dst, uint32_t nbytes) {
    if (!cpu || !dst || nbytes == 0 || nbytes > kMaxGuestBytes) return false;

    ArmFetchSnapshot snapshot(cpu);

    if (cpu->Num == 0) {
        auto* c = static_cast<melonDS::ARMv5*>(cpu);
        if (thumb) {
            uint32_t i = 0;
            while (i + 2 <= nbytes) {
                const uint32_t a = (addr + i) & ~1u;
                const uint32_t wordAddr = a & ~3u;
                c->SetupCodeMem(wordAddr);
                const uint32_t w = c->CodeRead32(wordAddr, false);
                const uint16_t h = (a & 2u) ? static_cast<uint16_t>(w >> 16)
                                            : static_cast<uint16_t>(w);
                dst[i] = static_cast<uint8_t>(h & 0xFFu);
                dst[i + 1] = static_cast<uint8_t>((h >> 8) & 0xFFu);
                i += 2;
            }
            return i == nbytes;
        }
        uint32_t i = 0;
        while (i + 4 <= nbytes) {
            const uint32_t a = (addr + i) & ~3u;
            c->SetupCodeMem(a);
            const uint32_t w = c->CodeRead32(a, false);
            dst[i] = static_cast<uint8_t>(w & 0xFFu);
            dst[i + 1] = static_cast<uint8_t>((w >> 8) & 0xFFu);
            dst[i + 2] = static_cast<uint8_t>((w >> 16) & 0xFFu);
            dst[i + 3] = static_cast<uint8_t>((w >> 24) & 0xFFu);
            i += 4;
        }
        return i == nbytes;
    }

    if (cpu->Num == 1) {
        auto* c = static_cast<melonDS::ARMv4*>(cpu);
        if (thumb) {
            uint32_t i = 0;
            while (i + 2 <= nbytes) {
                const uint32_t a = (addr + i) & ~1u;
                const uint16_t h = c->CodeRead16(a);
                dst[i] = static_cast<uint8_t>(h & 0xFFu);
                dst[i + 1] = static_cast<uint8_t>((h >> 8) & 0xFFu);
                i += 2;
            }
            return i == nbytes;
        }
        uint32_t i = 0;
        while (i + 4 <= nbytes) {
            const uint32_t a = (addr + i) & ~3u;
            const uint32_t w = c->CodeRead32(a);
            dst[i] = static_cast<uint8_t>(w & 0xFFu);
            dst[i + 1] = static_cast<uint8_t>((w >> 8) & 0xFFu);
            dst[i + 2] = static_cast<uint8_t>((w >> 16) & 0xFFu);
            dst[i + 3] = static_cast<uint8_t>((w >> 24) & 0xFFu);
            i += 4;
        }
        return i == nbytes;
    }

    return false;
}

bool AllocateExecutable(const std::vector<uint8_t>& code, BlockFn& outFn,
                        void*& outMem, size_t& outAlloc) {
    outFn = nullptr;
    outMem = nullptr;
    outAlloc = 0;

    const size_t codeSize = code.size();
    if (codeSize == 0 || (codeSize & 3u) != 0 || codeSize > kMaxCodeBytesPerBlock) {
        return false;
    }

    const size_t page = HostPageSize();
    if (codeSize > SIZE_MAX - (page - 1)) return false;
    const size_t allocSize = (codeSize + page - 1) & ~(page - 1);
    if (allocSize == 0 || allocSize > kDefaultCacheLimits.maxBytes) return false;

    void* mem = mmap(nullptr, allocSize, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem == MAP_FAILED) return false;

    std::memcpy(mem, code.data(), codeSize);
    __builtin___clear_cache(static_cast<char*>(mem),
                            static_cast<char*>(mem) + codeSize);

    if (mprotect(mem, allocSize, PROT_READ | PROT_EXEC) != 0) {
        munmap(mem, allocSize);
        return false;
    }

    // Clearing before and after the protection change covers both I-cache and
    // any stale instruction prefetch on the transition.
    __builtin___clear_cache(static_cast<char*>(mem),
                            static_cast<char*>(mem) + codeSize);

    outMem = mem;
    outAlloc = allocSize;
    outFn = reinterpret_cast<BlockFn>(mem);
    return true;
}

#if defined(JIT_ENABLED)
// Collect the distinct logical code pages touched by the guest byte range
// [instrAddr, instrAddr + nbytes). Addresses are sampled at instruction
// granularity with the same classify/localise rules the fetch uses, so
// region-end wrap (MainRAM/SharedWRAM/ITCM mask wrapping) maps to the pages
// that actually supplied the bytes. Returns false when the range leaves the
// executable region, hits an unmapped mirror, or spans too many pages; the
// caller then leaves the block to the JIT.
bool ComputeCodePages(melonDS::ARMJIT* jit, uint32_t cpuNum, int baseRegion,
                      uint32_t instrAddr, uint32_t nbytes, bool thumb, BlockPages& out) {
    out.count = 0;
    if (!jit || nbytes == 0) return false;
    const uint32_t step = thumb ? 2u : 4u;
    melonDS::ARMJIT_Memory& memory = jit->Memory;

    for (uint32_t off = 0; off < nbytes; off += step) {
        const uint32_t a = instrAddr + off;
        const int region = (cpuNum == 0) ? memory.ClassifyAddress9(a)
                                         : memory.ClassifyAddress7(a);
        if (region != baseRegion || region <= 0 ||
            region >= melonDS::ARMJIT_Memory::memregions_Count) {
            return false;
        }
        if (!jit->CodeMemRegions[region]) return false;
        uint32_t mirrorOffset = 0, mirrorStart = 0, mirrorSize = 0;
        if (!memory.GetMirrorLocation(region, cpuNum, a, mirrorOffset, mirrorStart, mirrorSize)) {
            return false;
        }
        const uint32_t localAddr = memory.LocaliseAddress(region, cpuNum, a);
        if ((localAddr >> 27) != static_cast<uint32_t>(region)) return false;
        const PageId pid{static_cast<uint32_t>(region),
                         (localAddr & 0x7FFFFFFu) >> kCodePageShift};
        bool seen = false;
        for (uint32_t i = 0; i < out.count; ++i) {
            if (out.pages[i] == pid) {
                seen = true;
                break;
            }
        }
        if (!seen) {
            if (out.count >= kMaxBlockPages) return false;
            out.pages[out.count++] = pid;
        }
    }
    return out.count > 0;
}
#endif

} // namespace

// ---------------------------------------------------------------------------
// Core <-> static cache hooks (see StaticAotHooks.h).
// ---------------------------------------------------------------------------

void NotifyCodeWrite(uint32_t cpuNum, uint32_t region, uint32_t localAddr) noexcept {
    (void)cpuNum;
    if (!gCacheActive.load(std::memory_order_relaxed)) return;
    try {
        std::vector<PageChange> changes;
        {
            std::lock_guard<std::mutex> lock(gCacheMutex);
            if ((localAddr >> 27) == region) {
                gCache.InvalidateBytes(region, localAddr & 0x7FFFFFFu, 1u);
            } else {
                // LocaliseAddress can resolve to the zero-filled "Other"
                // region (unmapped NWRAM slot); invalidate the whole region
                // to stay conservative.
                gCache.InvalidateRegion(region);
            }
            changes = gCache.TakePageChanges();
            gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                               std::memory_order_relaxed);
        }
#if defined(JIT_ENABLED)
        ApplyPageChanges(ActiveJit(), changes);
#endif
    } catch (...) {
    }
}

void NotifyJitInvalidateByAddr(uint32_t localAddr) noexcept {
    if (!gCacheActive.load(std::memory_order_relaxed)) return;
    try {
        const uint32_t region = localAddr >> 27;
        const uint32_t offset = localAddr & 0x7FFFFFFu;
        std::vector<PageChange> changes;
        {
            std::lock_guard<std::mutex> lock(gCacheMutex);
            // The JIT invalidates a 512-byte range; bumping the containing
            // logical page drops every static block that could alias it.
            gCache.InvalidateBytes(region, offset, 1u);
            changes = gCache.TakePageChanges();
            gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                               std::memory_order_relaxed);
        }
#if defined(JIT_ENABLED)
        ApplyPageChanges(ActiveJit(), changes);
#endif
    } catch (...) {
    }
}

void NotifyJitInvalidateRegion(uint32_t region) noexcept {
    if (!gCacheActive.load(std::memory_order_relaxed)) return;
    try {
        std::vector<PageChange> changes;
        {
            std::lock_guard<std::mutex> lock(gCacheMutex);
            gCache.InvalidateRegion(region);
            changes = gCache.TakePageChanges();
            gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                               std::memory_order_relaxed);
        }
#if defined(JIT_ENABLED)
        ApplyPageChanges(ActiveJit(), changes);
#endif
    } catch (...) {
    }
}

void NotifyJitCacheReset() noexcept {
    try {
        std::vector<PageChange> changes;
        {
            std::lock_guard<std::mutex> lock(gCacheMutex);
            gCache.FlushAll();
            changes = gCache.TakePageChanges();
            gCacheActive.store(false, std::memory_order_relaxed);
        }
#if defined(JIT_ENABLED)
        ApplyPageChanges(ActiveJit(), changes);
#endif
    } catch (...) {
    }
}

bool IsCodePagePinned(uint32_t region, uint32_t offset, uint32_t size) noexcept {
    if (!gCacheActive.load(std::memory_order_relaxed)) return false;
    try {
        std::lock_guard<std::mutex> lock(gCacheMutex);
        return gCache.IsPagePinned(region, offset, size);
    } catch (...) {
        return false;
    }
}

namespace {

void AddStateCycles(StaticCpuState* state, int64_t delta) {
    int64_t total = static_cast<int64_t>(state->Cycles) + delta;
    if (total > INT32_MAX) total = INT32_MAX;
    if (total < INT32_MIN) total = INT32_MIN;
    state->Cycles = static_cast<int32_t>(total);
}

// Actionable StopExecution state, matching what ARM.cpp's post-block handler can
// act on: Halted, IdleLoop, or a pending IRQ that is not masked by CPSR.I.
// melonDS's TriggerIRQ returns immediately when CPSR.I is set, and the
// interpreter/JIT keep executing instructions in that case, so a masked IRQ
// must not terminate a static block either.
uint32_t ComputeStatusFlags(const melonDS::ARM* cpu) {
    uint32_t status = 0;
    if (cpu->Halted) status |= kStaticStatusHalted | kStaticStatusExit;
    if (cpu->IdleLoop) status |= kStaticStatusIdleLoop | kStaticStatusExit;
    if (cpu->IRQ && !(cpu->CPSR & 0x80u)) status |= kStaticStatusIrq | kStaticStatusExit;
    return status;
}

} // namespace

uint32_t StaticMemoryTrampoline(StaticCpuState* state, uint32_t rawOp,
                                uint32_t addr, uint32_t value, uint32_t instrAddr) {
    if (!state || !state->CpuContext ||
        rawOp > static_cast<uint32_t>(StaticMemoryOp::Write32Sequential)) {
        return 0;
    }
    auto* cpu = static_cast<melonDS::ARM*>(state->CpuContext);
    for (int i = 0; i < 16; ++i) cpu->R[i] = state->R[i];
    cpu->CPSR = state->CPSR;
    const bool thumb = (state->CPSR & 0x20u) != 0u;
    const uint32_t pipelinePC = instrAddr + (thumb ? 4u : 8u);
    // DataAbort (ARM9) builds LR from R[15]; mirror the interpreter pipeline PC.
    cpu->R[15] = pipelinePC;
    const uint32_t entryCpsr = cpu->CPSR;

    const auto op = static_cast<StaticMemoryOp>(rawOp);
    uint32_t result = 0;
    switch (op) {
        case StaticMemoryOp::Read8: cpu->DataRead8(addr, &result); break;
        case StaticMemoryOp::Read16: cpu->DataRead16(addr, &result); break;
        case StaticMemoryOp::Read32: cpu->DataRead32(addr, &result); break;
        case StaticMemoryOp::Read32Sequential: cpu->DataRead32S(addr, &result); break;
        case StaticMemoryOp::Write8: cpu->DataWrite8(addr, value); break;
        case StaticMemoryOp::Write16: cpu->DataWrite16(addr, value); break;
        case StaticMemoryOp::Write32: cpu->DataWrite32(addr, value); break;
        case StaticMemoryOp::Write32Sequential: cpu->DataWrite32S(addr, value); break;
    }

    gCounters.RecordMemoryOperation();
    if (op == StaticMemoryOp::Read32 || op == StaticMemoryOp::Read32Sequential) {
        const uint32_t rotate = (addr & 3u) * 8u;
        if (rotate != 0u) result = (result >> rotate) | (result << (32u - rotate));
    }

    // An ARM9 data abort runs DataAbort() -> JumpTo(vector), which changes CPSR
    // (mode/T) and R[15] (and R[14]/SPSR). A normal bus access never does.
    const bool exceptionTaken = (cpu->CPSR != entryCpsr) || (cpu->R[15] != pipelinePC);
    for (int i = 0; i < 15; ++i) state->R[i] = cpu->R[i];
    state->CPSR = cpu->CPSR;
    if (exceptionTaken) state->R[15] = cpu->R[15];
    state->DataCycles = cpu->DataCycles;
    uint32_t status = ComputeStatusFlags(cpu);
    if (exceptionTaken) status |= kStaticStatusDataAbort | kStaticStatusExit;
    state->Status = status;
    return result;
}

uint32_t StaticShiftTrampoline(StaticCpuState* state, uint32_t rawOp, uint32_t value,
                               uint32_t amount) {
    if (!state) return 0;
    uint32_t cpsrOut = state->CPSR;
    const uint32_t result = ApplyShiftOperand(state->CPSR, rawOp, value, amount, cpsrOut);
    state->CPSR = cpsrOut;
    return result;
}

// Per-instruction cycle accounting. See StaticAotRuntime.h for the semantics and
// why this is a runtime helper instead of a compile-time precomputed cost.
uint32_t StaticCycleTrampoline(StaticCpuState* state, uint32_t rawOp, uint32_t arg1,
                               uint32_t arg2, uint32_t instrAddr) {
    if (!state || !state->CpuContext) return 0;
    if (rawOp > static_cast<uint32_t>(StaticCycleOp::DataLoadPostJump)) return 0;
    auto* cpu = static_cast<melonDS::ARM*>(state->CpuContext);
    const auto op = static_cast<StaticCycleOp>(rawOp);
    const bool thumb = (state->CPSR & 0x20u) != 0u;

    const int32_t before = cpu->Cycles;

    if (op == StaticCycleOp::DataLoadPostJump) {
        // Thumb POP {pc}: melonDS's T_POP calls JumpTo(pc) *before*
        // AddCycles_CDI(), so CodeCycles/RegionCodeCycles/CodeRegion/CPSR/R[15]
        // are the jump target's values and only DataCycles/DataRegion come from
        // the pop. The Jump helper already left CPU state in that shape.
        cpu->CPSR = state->CPSR;
        cpu->AddCycles_CDI();
        AddStateCycles(state, static_cast<int64_t>(cpu->Cycles) - before);
        cpu->Cycles = before;
        return 0;
    }

    const uint32_t pipelinePC = instrAddr + (thumb ? 4u : 8u);
    cpu->R[15] = pipelinePC;
    cpu->CPSR = state->CPSR;

    int32_t codeSide = 0;
    if (cpu->Num == 0) {
        auto* v5 = static_cast<melonDS::ARMv5*>(cpu);
        const int32_t cc = Arm9CodeFetchCycles(v5->RegionCodeCycles, v5->ITCMSize,
                                               instrAddr, thumb);
        cpu->CodeCycles = cc;
        codeSide = cc;
    } else {
        const int32_t idx = static_cast<int32_t>(cpu->CodeCycles); // ARM7MemTimings index (addr >> 15)
        const bool seq = (op == StaticCycleOp::Code);
        if (idx >= 0 && idx < 0x20000) {
            codeSide = cpu->NDS.ARM7MemTimings[idx][thumb ? (seq ? 1 : 0) : (seq ? 3 : 2)];
        }
    }
    state->CodeCycles = codeSide;

    switch (op) {
        case StaticCycleOp::Code:
            cpu->AddCycles_C();
            break;
        case StaticCycleOp::Internal:
            cpu->AddCycles_CI(static_cast<int32_t>(arg1));
            break;
        case StaticCycleOp::DataLoad:
            cpu->AddCycles_CDI();
            break;
        case StaticCycleOp::DataStore:
            cpu->AddCycles_CD();
            break;
        case StaticCycleOp::InternalArm7Mul:
            cpu->AddCycles_CI(Arm7MulInternalCycles(static_cast<StaticArm7MulKind>(arg1), arg2));
            break;
        case StaticCycleOp::DataLoadPostJump:
            break;
    }
    AddStateCycles(state, static_cast<int64_t>(cpu->Cycles) - before);
    cpu->Cycles = before;
    return 0;
}

namespace {

// Mirrors A_UNK / T_UNK in melonDS's ARMInterpreter.cpp: enter the
// undefined-instruction exception vector with LR = R[15] - 4 (ARM) or
// R[15] - 2 (Thumb). The trampoline sets cpu->R[15] to the instruction's
// pipeline PC (pcAddr + 8 ARM / +4 Thumb) before calling this.
void EnterUndefinedException(melonDS::ARM* cpu, bool thumb) {
    const uint32_t oldcpsr = cpu->CPSR;
    cpu->CPSR &= ~0xBFu;
    cpu->CPSR |= 0x9Bu;
    cpu->UpdateMode(oldcpsr, cpu->CPSR);

    cpu->R_UND[2] = oldcpsr;
    cpu->R[14] = cpu->R[15] - (thumb ? 2u : 4u);
    cpu->JumpTo(cpu->ExceptionBase + 0x04u);
}

} // namespace

// Mirror of the melonDS interpreter paths that need full core state:
//   Svc  -> A_SVC / T_SVC (ARMInterpreter.cpp)
//   Mrs  -> A_MRS, Msr -> A_MSR_REG / A_MSR_IMM
//   Mrc  -> A_MRC, Mcr -> A_MCR (CP15 on ARM9, CP14 debug no-op on ARM7,
//           undefined-instruction exception otherwise)
//   Jump -> cpu->JumpTo(target): pipeline refill cycles, RegionCodeCycles /
//           CodeRegion / CodeCycles updates, ARM9 prefetch abort, MonitorARM9Jump
uint32_t StaticSpecialTrampoline(StaticCpuState* state, uint32_t rawOp, uint32_t raw,
                                 uint32_t pcAddr) {
    if (!state || !state->CpuContext) return 0;
    if (rawOp > static_cast<uint32_t>(StaticSpecialOp::Jump)) return 0;

    auto* cpu = static_cast<melonDS::ARM*>(state->CpuContext);
    for (int i = 0; i < 16; ++i) cpu->R[i] = state->R[i];
    cpu->CPSR = state->CPSR;
    const bool thumb = (state->CPSR & 0x20u) != 0u;
    const auto op = static_cast<StaticSpecialOp>(rawOp);
    // Interpreter/JIT pipeline PC at execute time; JumpTo/A_SVC/A_UNK use it.
    cpu->R[15] = pcAddr + (thumb ? 4u : 8u);

    const int32_t beforeCycles = cpu->Cycles;
    // Return value: 1 when the helper changed PC (SVC, or an undefined
    // instruction exception raised by MRC/MCR); 0 for plain register/CP15
    // updates and Jump (the block terminates either way).
    uint32_t tookException = 0;
    switch (op) {
        case StaticSpecialOp::Svc: {
            const uint32_t oldcpsr = cpu->CPSR;
            cpu->CPSR &= ~0xBFu;
            cpu->CPSR |= 0x93u;
            cpu->UpdateMode(oldcpsr, cpu->CPSR);

            cpu->R_SVC[2] = oldcpsr;
            cpu->R[14] = cpu->R[15] - (thumb ? 2u : 4u);
            cpu->JumpTo(cpu->ExceptionBase + 0x08u);
            tookException = 1;
            break;
        }
        case StaticSpecialOp::Jump:
            cpu->JumpTo(raw);
            break;
        case StaticSpecialOp::Mrs: {
            uint32_t psr;
            if (raw & (1u << 22)) {
                switch (cpu->CPSR & 0x1Fu) {
                    case 0x11: psr = cpu->R_FIQ[7]; break;
                    case 0x12: psr = cpu->R_IRQ[2]; break;
                    case 0x13: psr = cpu->R_SVC[2]; break;
                    case 0x14:
                    case 0x15:
                    case 0x16:
                    case 0x17: psr = cpu->R_ABT[2]; break;
                    case 0x18:
                    case 0x19:
                    case 0x1A:
                    case 0x1B: psr = cpu->R_UND[2]; break;
                    default: psr = cpu->CPSR; break;
                }
            } else {
                psr = cpu->CPSR;
            }
            cpu->R[(raw >> 12) & 0xFu] = psr;
            break;
        }
        case StaticSpecialOp::Msr: {
            uint32_t* psr = nullptr;
            if (raw & (1u << 22)) {
                switch (cpu->CPSR & 0x1Fu) {
                    case 0x11: psr = &cpu->R_FIQ[7]; break;
                    case 0x12: psr = &cpu->R_IRQ[2]; break;
                    case 0x13: psr = &cpu->R_SVC[2]; break;
                    case 0x14:
                    case 0x15:
                    case 0x16:
                    case 0x17: psr = &cpu->R_ABT[2]; break;
                    case 0x18:
                    case 0x19:
                    case 0x1A:
                    case 0x1B: psr = &cpu->R_UND[2]; break;
                    default: psr = nullptr; break;
                }
                if (psr == nullptr) break; // melonDS: AddCycles_C(); return;
            } else {
                psr = &cpu->CPSR;
            }

            const uint32_t oldpsr = *psr;
            uint32_t mask = 0;
            if (raw & (1u << 16)) mask |= 0x000000FFu;
            if (raw & (1u << 17)) mask |= 0x0000FF00u;
            if (raw & (1u << 18)) mask |= 0x00FF0000u;
            if (raw & (1u << 19)) mask |= 0xFF000000u;
            if (!(raw & (1u << 22))) mask &= 0xFFFFFFDFu; // MSR CPSR cannot change T
            if ((cpu->CPSR & 0x1Fu) == 0x10u) mask &= 0xFFFFFF00u;

            uint32_t val;
            if (raw & (1u << 25)) {
                const uint32_t imm8 = raw & 0xFFu;
                const uint32_t rot = ((raw >> 7) & 0x1Eu);
                val = rot ? ((imm8 >> rot) | (imm8 << (32u - rot))) : imm8;
            } else {
                val = cpu->R[raw & 0xFu];
            }
            val |= 0x00000010u; // bit4 is forced to 1

            *psr &= ~mask;
            *psr |= (val & mask);
            if (!(raw & (1u << 22))) cpu->UpdateMode(oldpsr, cpu->CPSR);
            break;
        }
        case StaticSpecialOp::Mrc:
        case StaticSpecialOp::Mcr: {
            if ((cpu->CPSR & 0x1Fu) == 0x10u) {
                EnterUndefinedException(cpu, thumb);
                tookException = 1;
                break;
            }
            const uint32_t cp = (raw >> 8) & 0xFu;
            const uint32_t cn = (raw >> 16) & 0xFu;
            const uint32_t cm = raw & 0xFu;
            const uint32_t cpinfo = (raw >> 5) & 0x7u;
            const uint32_t rt = (raw >> 12) & 0xFu;
            if (cpu->Num == 0 && cp == 15u) {
                auto* v5 = static_cast<melonDS::ARMv5*>(cpu);
                if (op == StaticSpecialOp::Mrc) {
                    cpu->R[rt] = v5->CP15Read((cn << 8) | (cm << 4) | cpinfo);
                } else {
                    v5->CP15Write((cn << 8) | (cm << 4) | cpinfo, cpu->R[rt]);
                }
            } else if (cpu->Num == 1 && cp == 14u) {
                // melonDS logs and continues for ARM7 CP14 debug accesses.
            } else {
                EnterUndefinedException(cpu, thumb);
                tookException = 1;
            }
            break;
        }
    }

    // SVC / undefined instructions / Jump call JumpTo, which adds pipeline
    // refill fetch cycles to cpu->Cycles. Fold that delta into state->Cycles.
    AddStateCycles(state, static_cast<int64_t>(cpu->Cycles) - beforeCycles);
    cpu->Cycles = beforeCycles;

    for (int i = 0; i < 16; ++i) state->R[i] = cpu->R[i];
    state->CPSR = cpu->CPSR;
    state->Status = ComputeStatusFlags(cpu);
    return tookException;
}

void SyncToState(StaticCpuState& out, melonDS::ARM* cpu, bool thumb) {
    (void)thumb;
    if (!cpu) {
        std::memset(&out, 0, sizeof(out));
        return;
    }
    for (int i = 0; i < 16; ++i) out.R[i] = cpu->R[i];
    out.CPSR = cpu->CPSR;
    out.Cycles = 0;
    out.CodeCycles = static_cast<int32_t>(cpu->CodeCycles);
    out.InstrCount = 0;
    out.CpuContext = cpu;
    out.MemoryHelper = &StaticMemoryTrampoline;
    out.ShiftHelper = &StaticShiftTrampoline;
    out.SpecialHelper = &StaticSpecialTrampoline;
    out.CycleHelper = &StaticCycleTrampoline;
    out.Status = 0;
    out.DataCycles = static_cast<int32_t>(cpu->DataCycles);
}

void SyncFromState(const StaticCpuState& in, melonDS::ARM* cpu) {
    if (!cpu) return;
    for (int i = 0; i < 16; ++i) cpu->R[i] = in.R[i];
    cpu->CPSR = in.CPSR;

    // Cycles is accumulated per instruction by StaticCycleTrampoline; no
    // InstrCount/CodeCycles estimate remains. StopExecution (Halted/IRQ/
    // IdleLoop), CodeRegion and the core timing fields are owned by the CPU
    // object and left untouched, so ARM.cpp's post-block handling is identical
    // to the JIT path.
    const int64_t total = static_cast<int64_t>(cpu->Cycles) + in.Cycles;
    if (total > INT32_MAX) cpu->Cycles = INT32_MAX;
    else if (total < INT32_MIN) cpu->Cycles = INT32_MIN;
    else cpu->Cycles = static_cast<int32_t>(total);
}

void SetStaticAotEnabled(bool enabled) {
    gEnabled.store(enabled, std::memory_order_release);
}

bool IsStaticAotEnabled() {
    return gEnabled.load(std::memory_order_acquire);
}

void ResetStaticAotStats() {
    gCounters.Reset();
    std::lock_guard<std::mutex> lock(gCacheMutex);
    gCache.ResetStats();
}

uint64_t StaticBlockExecutions() {
    return gCounters.Executions();
}

uint64_t StaticBlockCompilations() {
    return gCounters.Compilations();
}

uint64_t StaticMemoryOperations() {
    return gCounters.MemoryOperations();
}

uint64_t StaticAttemptCount() {
    return gCounters.Attempts();
}

uint64_t StaticFallbackCount() {
    return gCounters.Fallbacks();
}

uint64_t StaticUnsupportedCount() {
    return gCounters.Unsupported();
}

uint64_t StaticCheckpointCount() {
    return gCounters.BoundaryCheckpoints();
}

StaticAotStatsSnapshot StaticGetStats() {
    StaticAotStatsSnapshot s;
    s.enabled = gEnabled.load(std::memory_order_acquire);
    s.executions = gCounters.Executions();
    s.compilations = gCounters.Compilations();
    s.checkpoints = gCounters.BoundaryCheckpoints();
    s.fallbacks = gCounters.Fallbacks();
    s.unsupported = gCounters.Unsupported();
    s.memoryOperations = gCounters.MemoryOperations();
    s.attempts = s.executions + s.checkpoints + s.fallbacks + s.unsupported;
    {
        std::lock_guard<std::mutex> lock(gCacheMutex);
        s.cacheBlocks = gCache.BlockCount();
        s.cacheBytes = gCache.ByteCount();
        const BlockCache::Stats& cs = gCache.GetStats();
        s.cacheEvictions = cs.evictions + cs.missEvictions;
        s.cacheInvalidations = cs.invalidations;
    }
    return s;
}

uint64_t StaticCacheBlockCount() {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    return gCache.BlockCount();
}

uint64_t StaticCacheByteCount() {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    return gCache.ByteCount();
}

uint64_t StaticCacheEvictions() {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    const BlockCache::Stats& s = gCache.GetStats();
    return s.evictions + s.missEvictions;
}

uint64_t StaticCacheInvalidations() {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    return gCache.GetStats().invalidations;
}

// Inner dispatch: runs one guest block (or declines). `outcome` classifies the
// result for the diagnostics counters; the public TryRunStaticBlock wrapper
// records the attempt and returns whether the caller must skip the JIT.
static bool RunStaticBlockInternal(melonDS::ARM* cpu, uint32_t instrAddr, bool thumb,
                                   StaticRunOutcome& outcome) {
#if !defined(__aarch64__) || !defined(JIT_ENABLED)
    // Emitted blocks are AArch64 machine code; never try to execute them on
    // another host architecture, and never without the JIT's memory model.
    (void)cpu;
    (void)instrAddr;
    (void)thumb;
    outcome = StaticRunOutcome::Unsupported;
    return false;
#else
    if (!cpu) return false;
    const uint32_t cpuNum = cpu->Num;
    if (cpuNum > 1) return false;

    // Block-boundary checkpoint: if an actionable StopExecution condition is
    // already pending (unmasked IRQ, Halted, IdleLoop), skip block execution and
    // let ARM.cpp's shared post-block StopExecution handler act exactly as it
    // would after a JIT block. A masked pending IRQ is not actionable (melonDS's
    // TriggerIRQ returns immediately and execution continues), so it must not
    // spin here with zero cycles consumed.
    if (cpu->Halted || cpu->IdleLoop || (cpu->IRQ && !(cpu->CPSR & 0x80u))) {
        outcome = StaticRunOutcome::BoundaryCheckpoint;
        return true;
    }

    instrAddr &= thumb ? ~1u : ~3u;

    melonDS::ARMJIT& jit = cpu->NDS.JIT;
    melonDS::ARMJIT_Memory& memory = jit.Memory;

    // Resolve the guest PC to a physical executable identity. Non-executable
    // regions (DTCM, IO, unmapped ranges) and wrong-CPU mirrors return false
    // so ARM.cpp keeps using the JIT path unchanged.
    const int region = (cpuNum == 0) ? memory.ClassifyAddress9(instrAddr)
                                     : memory.ClassifyAddress7(instrAddr);
    if (region <= 0 || region >= melonDS::ARMJIT_Memory::memregions_Count) return false;
    if (!jit.CodeMemRegions[region]) return false;
    uint32_t mirrorOffset = 0, mirrorStart = 0, mirrorSize = 0;
    if (!memory.GetMirrorLocation(region, cpuNum, instrAddr, mirrorOffset, mirrorStart, mirrorSize)) {
        return false;
    }
    const uint32_t localAddr = memory.LocaliseAddress(region, cpuNum, instrAddr);
    if ((localAddr >> 27) != static_cast<uint32_t>(region)) return false;

    BlockKey key;
    key.cpuNum = cpuNum;
    key.region = static_cast<uint32_t>(region);
    key.offset = localAddr & 0x7FFFFFFu;
    key.addr = instrAddr;
    key.thumb = thumb ? 1u : 0u;

    std::lock_guard<std::mutex> cpuLock(gCpuMutex[cpuNum]);

    CachePtr entry;
    bool isMiss = false;
    {
        std::vector<PageChange> changes;
        {
            std::lock_guard<std::mutex> lock(gCacheMutex);
            entry = gCache.Find(key);
            if (!entry) isMiss = gCache.IsMiss(key);
            changes = gCache.TakePageChanges();
            gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                               std::memory_order_relaxed);
        }
        ApplyPageChanges(&jit, changes);
    }

    if (!entry && isMiss) {
        // Guest bytes are unchanged and codegen rejected this block.
        outcome = StaticRunOutcome::Unsupported;
        return false;
    }

    if (!entry) {
      try {
        uint8_t bytes[kMaxGuestBytes];
        if (!FetchGuestBytes(cpu, instrAddr, thumb, bytes,
                             static_cast<uint32_t>(kMaxGuestBytes))) {
            return false;
        }

        CompiledBlock compiled;
        bool compileThrew = false;
        try {
            if (thumb) {
                compiled = CompileBlockThumb(bytes, static_cast<uint32_t>(kMaxGuestBytes),
                                             instrAddr, cpuNum);
            } else {
                compiled = CompileBlockArm(bytes, static_cast<uint32_t>(kMaxGuestBytes),
                                           instrAddr, cpuNum);
            }
        } catch (...) {
            compileThrew = true;
        }

        const uint32_t align = thumb ? 2u : 4u;
        const bool valid = !compileThrew && compiled.supported &&
                           compiled.bytesConsumed > 0 &&
                           compiled.bytesConsumed <= kMaxGuestBytes &&
                           (compiled.bytesConsumed % align) == 0 &&
                           !compiled.code.empty() &&
                           (compiled.code.size() % 4u) == 0 &&
                           compiled.code.size() <= kMaxCodeBytesPerBlock;

        if (!valid) {
            if (!compileThrew) {
                BlockPages missPages;
                if (!ComputeCodePages(&jit, cpuNum, region, instrAddr,
                                      static_cast<uint32_t>(kMissSnapshotBytes), thumb, missPages)) {
                    missPages.count = 1;
                    missPages.pages[0] = PageId{static_cast<uint32_t>(region),
                                                key.offset >> kCodePageShift};
                }
                std::vector<PageChange> changes;
                {
                    std::lock_guard<std::mutex> lock(gCacheMutex);
                    gCache.InsertMiss(key, missPages);
                    changes = gCache.TakePageChanges();
                    gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                                       std::memory_order_relaxed);
                }
                ApplyPageChanges(&jit, changes);
                outcome = StaticRunOutcome::Unsupported;
            }
            return false;
        }

        BlockPages blockPages;
        if (!ComputeCodePages(&jit, cpuNum, region, instrAddr, compiled.bytesConsumed,
                              thumb, blockPages)) {
            return false;
        }

        // Own the payload through a guard before allocating executable memory so
        // every rejection/exception path unmaps it exactly once.
        std::unique_ptr<BlockPayload, void (*)(void*)> payload(
            new BlockPayload(), &ReleaseBlockPayload);

        BlockFn fn = nullptr;
        void* mem = nullptr;
        size_t memSize = 0;
        if (!AllocateExecutable(compiled.code, fn, mem, memSize)) {
            return false;
        }
        payload->mem = mem;
        payload->memSize = memSize;
        payload->fn = fn;

        auto fresh = std::make_shared<CacheEntry>();
        fresh->key = key;
        fresh->pages = blockPages;
        fresh->bytesConsumed = compiled.bytesConsumed;
        fresh->instrCount = compiled.instrCount;
        fresh->cost = memSize;
        fresh->payload = payload.get();
        fresh->release = &ReleaseBlockPayload;
        payload.release(); // ownership moved into the CacheEntry

        bool inserted = false;
        {
            std::vector<PageChange> changes;
            {
                std::lock_guard<std::mutex> lock(gCacheMutex);
                inserted = gCache.Insert(fresh);
                changes = gCache.TakePageChanges();
                gCacheActive.store(gCache.BlockCount() != 0 || gCache.MissCount() != 0,
                                   std::memory_order_relaxed);
            }
            ApplyPageChanges(&jit, changes);
        }
        if (!inserted) {
            fresh.reset(); // releases the executable payload
            return false;
        }
        gCounters.RecordCompilation();
        entry = fresh;
      } catch (...) {
        return false;
      }
    }

    if (!entry || !entry->payload) return false;
    auto* payload = static_cast<BlockPayload*>(entry->payload);
    if (!payload->fn) return false;

    StaticCpuState state;
    SyncToState(state, cpu, thumb);
    try {
        payload->fn(&state);
    } catch (...) {
        return false;
    }
    SyncFromState(state, cpu);

    outcome = StaticRunOutcome::Executed;
    return true;
#endif
}

bool TryRunStaticBlock(melonDS::ARM* cpu, uint32_t instrAddr, bool thumb) {
    if (!gEnabled.load(std::memory_order_acquire)) return false;
    StaticRunOutcome outcome = StaticRunOutcome::Fallback;
    const bool skipJit = RunStaticBlockInternal(cpu, instrAddr, thumb, outcome);
    gCounters.RecordOutcome(outcome);
    return skipJit;
}

} // namespace flip::staticaot
