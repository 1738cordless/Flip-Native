#pragma once

#include <atomic>
#include <cstdint>

namespace flip::staticaot {

// Outcome of one guest-block dispatch offered to the experimental static core
// while the toggle is enabled (see TryRunStaticBlock). Used for the fallback /
// unsupported ratios surfaced in Performance Lab and the Diagnostics report.
enum class StaticRunOutcome : uint32_t {
    Executed = 0,           // a statically compiled block ran
    BoundaryCheckpoint = 1, // StopExecution already pending; block skipped, JIT not run
    Unsupported = 2,        // codegen rejected the block (cached miss); JIT handled it
    Fallback = 3,           // any other decline (non-executable region, error); JIT handled it
};

// Lock-free lifetime counters for the experimental static core. Header-only and
// core-independent so host tests exercise the same counter/ratio logic the
// Android runtime uses. Attempts are derived from the outcome buckets, so the
// sum can never drift from the recorded outcomes.
class StaticAotCounters {
public:
    void Reset() {
        executions_.store(0, std::memory_order_relaxed);
        checkpoints_.store(0, std::memory_order_relaxed);
        unsupported_.store(0, std::memory_order_relaxed);
        fallbacks_.store(0, std::memory_order_relaxed);
        compilations_.store(0, std::memory_order_relaxed);
        memoryOperations_.store(0, std::memory_order_relaxed);
    }

    void RecordOutcome(StaticRunOutcome outcome) {
        switch (outcome) {
            case StaticRunOutcome::Executed:
                executions_.fetch_add(1, std::memory_order_relaxed);
                break;
            case StaticRunOutcome::BoundaryCheckpoint:
                checkpoints_.fetch_add(1, std::memory_order_relaxed);
                break;
            case StaticRunOutcome::Unsupported:
                unsupported_.fetch_add(1, std::memory_order_relaxed);
                break;
            case StaticRunOutcome::Fallback:
            default:
                fallbacks_.fetch_add(1, std::memory_order_relaxed);
                break;
        }
    }

    void RecordCompilation() { compilations_.fetch_add(1, std::memory_order_relaxed); }
    void RecordMemoryOperation() { memoryOperations_.fetch_add(1, std::memory_order_relaxed); }

    uint64_t Executions() const { return executions_.load(std::memory_order_relaxed); }
    uint64_t BoundaryCheckpoints() const { return checkpoints_.load(std::memory_order_relaxed); }
    uint64_t Unsupported() const { return unsupported_.load(std::memory_order_relaxed); }
    uint64_t Fallbacks() const { return fallbacks_.load(std::memory_order_relaxed); }
    uint64_t Compilations() const { return compilations_.load(std::memory_order_relaxed); }
    uint64_t MemoryOperations() const { return memoryOperations_.load(std::memory_order_relaxed); }

    // Every dispatch offered to the static core while enabled ends in exactly
    // one outcome bucket.
    uint64_t Attempts() const {
        return Executions() + BoundaryCheckpoints() + Unsupported() + Fallbacks();
    }

private:
    std::atomic<uint64_t> executions_{0};
    std::atomic<uint64_t> checkpoints_{0};
    std::atomic<uint64_t> unsupported_{0};
    std::atomic<uint64_t> fallbacks_{0};
    std::atomic<uint64_t> compilations_{0};
    std::atomic<uint64_t> memoryOperations_{0};
};

// Point-in-time snapshot of the static core counters and block cache state.
struct StaticAotStatsSnapshot {
    bool enabled = false;
    uint64_t executions = 0;
    uint64_t compilations = 0;
    uint64_t attempts = 0;
    uint64_t fallbacks = 0;
    uint64_t unsupported = 0;
    uint64_t checkpoints = 0;
    uint64_t memoryOperations = 0;
    uint64_t cacheBlocks = 0;
    uint64_t cacheBytes = 0;
    uint64_t cacheEvictions = 0;
    uint64_t cacheInvalidations = 0;
};

// Ratios are percentages of attempts (guest dispatches offered to the static
// core while it was enabled). Zero attempts yields 0.0, never NaN.
inline double StaticExecutionPercent(const StaticAotStatsSnapshot& s) {
    return s.attempts > 0
        ? static_cast<double>(s.executions) * 100.0 / static_cast<double>(s.attempts)
        : 0.0;
}

inline double StaticFallbackPercent(const StaticAotStatsSnapshot& s) {
    return s.attempts > 0
        ? static_cast<double>(s.fallbacks) * 100.0 / static_cast<double>(s.attempts)
        : 0.0;
}

inline double StaticUnsupportedPercent(const StaticAotStatsSnapshot& s) {
    return s.attempts > 0
        ? static_cast<double>(s.unsupported) * 100.0 / static_cast<double>(s.attempts)
        : 0.0;
}

// Combined share of dispatches routed back to the ARM64 JIT (unsupported
// rejections + every other fallback). What Performance Lab shows as the
// "fallback ratio".
inline double StaticJitFallbackPercent(const StaticAotStatsSnapshot& s) {
    return s.attempts > 0
        ? static_cast<double>(s.fallbacks + s.unsupported) * 100.0 / static_cast<double>(s.attempts)
        : 0.0;
}

} // namespace flip::staticaot
