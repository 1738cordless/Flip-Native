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
//  - Guest code bytes are re-fetched and compared against the compile-time
//    snapshot on every execution (basic self-modifying-code safety); a mismatch
//    invalidates and recompiles the block.
//  - Guest fetches go through the CPU's CodeRead32/16 with a full snapshot of
//    the mutable ARM core fetch state saved and restored around the reads.

#include "StaticAotRuntime.h"
#include "StaticAotAlu.h"
#include "StaticAotCodegen.h"

#include "ARM.h"
#include "NDS.h"
#include "Platform.h"

#include <algorithm>
#include <atomic>
#include <climits>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

#include <sys/mman.h>
#include <unistd.h>

#ifndef MAP_ANONYMOUS
#define MAP_ANONYMOUS MAP_ANON
#endif

namespace flip::staticaot {
namespace {

constexpr size_t kMaxGuestBytes = 128;
constexpr size_t kMaxCacheBlocks = 8192;
constexpr size_t kMaxExecutableBytes = 16u * 1024u * 1024u;
constexpr size_t kMaxCodeBytesPerBlock = 1024u * 1024u;
constexpr size_t kMaxMissEntries = 4096;
constexpr size_t kMissSnapshotBytes = 16;

std::atomic<bool> gEnabled{false};
std::atomic<uint64_t> gExecutions{0};
std::atomic<uint64_t> gCompilations{0};
std::atomic<uint64_t> gMemoryOperations{0};

// Per-CPU mutex serialises static-AOT transitions for a given guest CPU and
// guarantees an entry's executable memory cannot be unmapped while that CPU is
// executing it. Cache maps have their own mutex; lock order is always
// cpu mutex -> cache mutex.
std::mutex gCpuMutex[2];
std::mutex gCacheMutex;

struct CacheEntry {
    // Guest code snapshot verified before every execution / negative rejection.
    std::vector<uint8_t> snapshot;
    uint32_t bytesConsumed = 0;
    uint32_t instrCount = 0;
    void* mem = nullptr;
    size_t memSize = 0;
    BlockFn fn = nullptr;
    bool supported = false;
};

using CachePtr = std::shared_ptr<CacheEntry>;

// Supported blocks (executable memory + guest byte snapshot).
std::unordered_map<uint64_t, CachePtr> gBlocks;
// Blocks the codegen rejected; avoids re-fetching/recompiling on every JIT
// dispatch until the guest bytes change.
std::unordered_map<uint64_t, CachePtr> gMisses;
size_t gExecutableBytes = 0;

uint64_t MakeKey(uint32_t cpuNum, uint32_t addr, bool thumb) {
    return (static_cast<uint64_t>(cpuNum & 1u) << 33) |
           (static_cast<uint64_t>(thumb ? 1u : 0u) << 32) |
           static_cast<uint64_t>(addr);
}

size_t HostPageSize() {
    static const size_t page = []() -> size_t {
        long v = sysconf(_SC_PAGESIZE);
        return (v > 0) ? static_cast<size_t>(v) : 4096u;
    }();
    return page;
}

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
    if (allocSize == 0 || allocSize > kMaxExecutableBytes) return false;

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

void FreeExecutable(CacheEntry& entry) {
    if (entry.mem) {
        munmap(entry.mem, entry.memSize);
        entry.mem = nullptr;
        entry.memSize = 0;
        entry.fn = nullptr;
    }
}

CachePtr FindEntry(uint64_t key, bool& isMiss) {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    isMiss = false;
    auto it = gBlocks.find(key);
    if (it != gBlocks.end()) return it->second;
    it = gMisses.find(key);
    if (it != gMisses.end()) {
        isMiss = true;
        return it->second;
    }
    return nullptr;
}

void InvalidateKey(uint64_t key) {
    CachePtr retired;
    {
        std::lock_guard<std::mutex> lock(gCacheMutex);
        auto it = gBlocks.find(key);
        if (it != gBlocks.end()) {
            retired = it->second;
            if (retired->mem && gExecutableBytes >= retired->memSize) {
                gExecutableBytes -= retired->memSize;
            }
            gBlocks.erase(it);
        }
        gMisses.erase(key);
    }
    if (retired) FreeExecutable(*retired);
}

bool HasBlockCapacity(size_t memNeed) {
    std::lock_guard<std::mutex> lock(gCacheMutex);
    if (gBlocks.size() >= kMaxCacheBlocks) return false;
    if (memNeed > kMaxExecutableBytes) return false;
    if (gExecutableBytes > kMaxExecutableBytes - memNeed) return false;
    return true;
}

bool InsertBlock(uint64_t key, const CachePtr& entry) {
    CachePtr old;
    {
        std::lock_guard<std::mutex> lock(gCacheMutex);
        auto it = gBlocks.find(key);
        size_t oldMem = 0;
        if (it != gBlocks.end()) {
            old = it->second;
            oldMem = old->memSize;
        }
        const size_t baseBlocks = gBlocks.size() - (old ? 1u : 0u);
        const size_t baseBytes = gExecutableBytes - std::min(oldMem, gExecutableBytes);
        if (baseBlocks >= kMaxCacheBlocks) return false;
        if (!entry->mem || entry->memSize > kMaxExecutableBytes) return false;
        if (baseBytes > kMaxExecutableBytes - entry->memSize) return false;

        if (old) gBlocks.erase(it);
        gMisses.erase(key);
        gExecutableBytes = baseBytes + entry->memSize;
        gBlocks.emplace(key, entry);
    }
    if (old) FreeExecutable(*old);
    return true;
}

void InsertMiss(uint64_t key, const CachePtr& entry) {
    CachePtr old;
    {
        std::lock_guard<std::mutex> lock(gCacheMutex);
        if (gBlocks.find(key) != gBlocks.end()) return;
        auto it = gMisses.find(key);
        if (it != gMisses.end()) {
            if (gMisses.size() >= kMaxMissEntries) return;
            old = it->second;
            gMisses.erase(it);
        } else if (gMisses.size() >= kMaxMissEntries) {
            return;
        }
        gMisses.emplace(key, entry);
    }
    if (old) FreeExecutable(*old);
}

} // namespace

uint32_t StaticMemoryTrampoline(StaticCpuState* state, uint32_t rawOp,
                                uint32_t addr, uint32_t value) {
    if (!state || !state->CpuContext ||
        rawOp > static_cast<uint32_t>(StaticMemoryOp::CompleteStore)) {
        return 0;
    }
    auto* cpu = static_cast<melonDS::ARM*>(state->CpuContext);
    for (int i = 0; i < 16; ++i) cpu->R[i] = state->R[i];
    cpu->CPSR = state->CPSR;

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
        case StaticMemoryOp::CompleteLoad:
        case StaticMemoryOp::CompleteStore: {
            const int32_t before = static_cast<int32_t>(cpu->Cycles);
            if (op == StaticMemoryOp::CompleteLoad) cpu->AddCycles_CDI();
            else cpu->AddCycles_CD();
            const int64_t delta = static_cast<int64_t>(cpu->Cycles) - before;
            cpu->Cycles = before;
            int64_t total = static_cast<int64_t>(state->Cycles) + delta;
            if (total > INT32_MAX) total = INT32_MAX;
            if (total < INT32_MIN) total = INT32_MIN;
            state->Cycles = static_cast<int32_t>(total);
            return 0;
        }
    }

    gMemoryOperations.fetch_add(1, std::memory_order_relaxed);
    if (op == StaticMemoryOp::Read32 || op == StaticMemoryOp::Read32Sequential) {
        const uint32_t rotate = (addr & 3u) * 8u;
        if (rotate != 0u) result = (result >> rotate) | (result << (32u - rotate));
    }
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

namespace {

// Mirrors A_UNK / T_UNK in melonDS's ARMInterpreter.cpp: enter the
// undefined-instruction exception vector with LR pointing at the offending
// instruction. `pcAddr` is the guest address of the faulting instruction.
void EnterUndefinedException(melonDS::ARM* cpu, bool thumb, uint32_t pcAddr) {
    const uint32_t oldcpsr = cpu->CPSR;
    cpu->CPSR &= ~0xBFu;
    cpu->CPSR |= 0x9Bu;
    cpu->UpdateMode(oldcpsr, cpu->CPSR);

    cpu->R_UND[2] = oldcpsr;
    cpu->R[14] = thumb ? (pcAddr + 2u) : pcAddr;
    cpu->JumpTo(cpu->ExceptionBase + 0x04u);
}

} // namespace

// Mirror of the melonDS interpreter paths that need full core state:
//   Svc -> A_SVC / T_SVC (ARMInterpreter.cpp)
//   Mrs -> A_MRS, Msr -> A_MSR_REG / A_MSR_IMM
//   Mrc -> A_MRC, Mcr -> A_MCR (CP15 on ARM9, CP14 debug no-op on ARM7,
//          undefined-instruction exception otherwise)
uint32_t StaticSpecialTrampoline(StaticCpuState* state, uint32_t rawOp, uint32_t raw,
                                 uint32_t pcAddr) {
    if (!state || !state->CpuContext) return 0;
    if (rawOp > static_cast<uint32_t>(StaticSpecialOp::Mcr)) return 0;

    auto* cpu = static_cast<melonDS::ARM*>(state->CpuContext);
    for (int i = 0; i < 16; ++i) cpu->R[i] = state->R[i];
    cpu->CPSR = state->CPSR;
    const bool thumb = (state->CPSR & 0x20u) != 0u;
    const auto op = static_cast<StaticSpecialOp>(rawOp);

    // Return value: 1 when the helper changed PC (SVC, or an undefined
    // instruction exception raised by MRC/MCR); 0 for plain register/CP15
    // updates where execution falls through to the next instruction.
    uint32_t tookException = 0;
    switch (op) {
        case StaticSpecialOp::Svc: {
            const uint32_t oldcpsr = cpu->CPSR;
            cpu->CPSR &= ~0xBFu;
            cpu->CPSR |= 0x93u;
            cpu->UpdateMode(oldcpsr, cpu->CPSR);

            cpu->R_SVC[2] = oldcpsr;
            cpu->R[14] = thumb ? (pcAddr + 2u) : pcAddr;
            cpu->JumpTo(cpu->ExceptionBase + 0x08u);
            tookException = 1;
            break;
        }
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
                EnterUndefinedException(cpu, thumb, pcAddr);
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
                EnterUndefinedException(cpu, thumb, pcAddr);
                tookException = 1;
            }
            break;
        }
    }

    for (int i = 0; i < 16; ++i) state->R[i] = cpu->R[i];
    state->CPSR = cpu->CPSR;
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
}

void SyncFromState(const StaticCpuState& in, melonDS::ARM* cpu) {
    if (!cpu) return;
    for (int i = 0; i < 16; ++i) cpu->R[i] = in.R[i];
    cpu->CPSR = in.CPSR;

    int64_t cycles = 0;
    if (in.Cycles != 0) {
        cycles = in.Cycles;
    } else if (in.InstrCount != 0) {
        int64_t perInstr = 0;
        if (cpu->Num == 0) {
            perInstr = std::max<int64_t>(static_cast<int64_t>(in.CodeCycles), 0);
        } else {
            // On ARM7, CodeCycles is an index into ARM7MemTimings, not a raw
            // per-instruction cycle count.
            int64_t idx = static_cast<int64_t>(in.CodeCycles);
            if (idx < 0) idx = 0;
            const uint32_t uidx = static_cast<uint32_t>(idx) & 0x1FFFFu;
            perInstr = std::max<int64_t>(
                static_cast<int64_t>(cpu->NDS.ARM7MemTimings[uidx][(in.CPSR & 0x20) ? 1 : 3]),
                0);
        }
        cycles = static_cast<int64_t>(in.InstrCount) * perInstr;
    }

    int64_t total = static_cast<int64_t>(cpu->Cycles) + cycles;
    if (total > INT32_MAX) total = INT32_MAX;
    if (total < INT32_MIN) total = INT32_MIN;
    cpu->Cycles = static_cast<int32_t>(total);
}

void SetStaticAotEnabled(bool enabled) {
    gEnabled.store(enabled, std::memory_order_release);
}

bool IsStaticAotEnabled() {
    return gEnabled.load(std::memory_order_acquire);
}

void ResetStaticAotStats() {
    gExecutions.store(0, std::memory_order_relaxed);
    gCompilations.store(0, std::memory_order_relaxed);
    gMemoryOperations.store(0, std::memory_order_relaxed);
}

uint64_t StaticBlockExecutions() {
    return gExecutions.load(std::memory_order_relaxed);
}

uint64_t StaticBlockCompilations() {
    return gCompilations.load(std::memory_order_relaxed);
}

uint64_t StaticMemoryOperations() {
    return gMemoryOperations.load(std::memory_order_relaxed);
}

bool TryRunStaticBlock(melonDS::ARM* cpu, uint32_t instrAddr, bool thumb) {
    if (!gEnabled.load(std::memory_order_acquire)) return false;
#if !defined(__aarch64__)
    // Emitted blocks are AArch64 machine code; never try to execute them on
    // another host architecture.
    (void)cpu;
    (void)instrAddr;
    (void)thumb;
    return false;
#else
    if (!cpu) return false;
    const uint32_t cpuNum = cpu->Num;
    if (cpuNum > 1) return false;

    instrAddr &= thumb ? ~1u : ~3u;

    std::lock_guard<std::mutex> cpuLock(gCpuMutex[cpuNum]);
    const uint64_t key = MakeKey(cpuNum, instrAddr, thumb);

    bool isMiss = false;
    CachePtr entry = FindEntry(key, isMiss);

    if (entry) {
        const uint32_t checkLen = static_cast<uint32_t>(entry->snapshot.size());
        bool changed = false;
        if (checkLen == 0 || checkLen > kMaxGuestBytes) {
            changed = true;
        } else {
            uint8_t current[kMaxGuestBytes];
            if (!FetchGuestBytes(cpu, instrAddr, thumb, current, checkLen)) {
                return false;
            }
            if (std::memcmp(current, entry->snapshot.data(), checkLen) != 0) {
                changed = true;
            }
        }
        if (changed) {
            InvalidateKey(key);
            entry.reset();
            isMiss = false;
        }
    }

    if (isMiss && entry) {
        // Guest bytes are unchanged and codegen rejected this block.
        return false;
    }

    if (!entry) {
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
                auto miss = std::make_shared<CacheEntry>();
                miss->supported = false;
                const uint32_t snapLen = static_cast<uint32_t>(
                    std::min<size_t>(kMissSnapshotBytes, kMaxGuestBytes));
                miss->snapshot.assign(bytes, bytes + snapLen);
                InsertMiss(key, miss);
            }
            return false;
        }

        const size_t page = HostPageSize();
        const size_t codeSize = compiled.code.size();
        if (codeSize > SIZE_MAX - (page - 1)) return false;
        const size_t allocSize = (codeSize + page - 1) & ~(page - 1);
        if (!HasBlockCapacity(allocSize)) return false;

        BlockFn fn = nullptr;
        void* mem = nullptr;
        size_t memSize = 0;
        if (!AllocateExecutable(compiled.code, fn, mem, memSize)) {
            return false;
        }

        auto fresh = std::make_shared<CacheEntry>();
        fresh->supported = true;
        fresh->fn = fn;
        fresh->mem = mem;
        fresh->memSize = memSize;
        fresh->bytesConsumed = compiled.bytesConsumed;
        fresh->instrCount = compiled.instrCount;
        fresh->snapshot.assign(bytes, bytes + compiled.bytesConsumed);

        if (!InsertBlock(key, fresh)) {
            FreeExecutable(*fresh);
            return false;
        }
        gCompilations.fetch_add(1, std::memory_order_relaxed);
        entry = fresh;
    }

    if (!entry || !entry->supported || !entry->fn) return false;

    StaticCpuState state;
    SyncToState(state, cpu, thumb);
    try {
        entry->fn(&state);
    } catch (...) {
        return false;
    }
    SyncFromState(state, cpu);

    gExecutions.fetch_add(1, std::memory_order_relaxed);
    return true;
#endif
}

} // namespace flip::staticaot
