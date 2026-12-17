// Host test bridge for StaticAotStats.h (Phase 9 static-core diagnostics
// counters, outcome buckets and fallback/unsupported ratios). Exposes the same
// header-only counter/ratio logic the Android runtime compiles so
// tests/test_static_aot_stats.py can exercise it via ctypes.

#include <cstdint>

#include "StaticAot/StaticAotStats.h"

using flip::staticaot::StaticAotCounters;
using flip::staticaot::StaticAotStatsSnapshot;
using flip::staticaot::StaticRunOutcome;

namespace {
StaticAotCounters gCounters;

StaticAotStatsSnapshot SnapshotFromCounters() {
    StaticAotStatsSnapshot s;
    s.enabled = true;
    s.executions = gCounters.Executions();
    s.compilations = gCounters.Compilations();
    s.checkpoints = gCounters.BoundaryCheckpoints();
    s.fallbacks = gCounters.Fallbacks();
    s.unsupported = gCounters.Unsupported();
    s.memoryOperations = gCounters.MemoryOperations();
    s.attempts = s.executions + s.checkpoints + s.fallbacks + s.unsupported;
    return s;
}

StaticAotStatsSnapshot MakeSnapshot(uint64_t executions, uint64_t fallbacks,
                                    uint64_t unsupported, uint64_t checkpoints) {
    StaticAotStatsSnapshot s;
    s.executions = executions;
    s.fallbacks = fallbacks;
    s.unsupported = unsupported;
    s.checkpoints = checkpoints;
    s.attempts = executions + fallbacks + unsupported + checkpoints;
    return s;
}
} // namespace

extern "C" {

void aot_stats_reset() {
    gCounters.Reset();
}

void aot_stats_record_outcome(uint32_t outcome) {
    // Cast raw: unknown values must land in the Fallback bucket (default case).
    gCounters.RecordOutcome(static_cast<StaticRunOutcome>(outcome));
}

void aot_stats_record_compilation() {
    gCounters.RecordCompilation();
}

void aot_stats_record_memory_op() {
    gCounters.RecordMemoryOperation();
}

uint64_t aot_stats_executions() { return gCounters.Executions(); }
uint64_t aot_stats_compilations() { return gCounters.Compilations(); }
uint64_t aot_stats_attempts() { return gCounters.Attempts(); }
uint64_t aot_stats_fallbacks() { return gCounters.Fallbacks(); }
uint64_t aot_stats_unsupported() { return gCounters.Unsupported(); }
uint64_t aot_stats_checkpoints() { return gCounters.BoundaryCheckpoints(); }
uint64_t aot_stats_memory_ops() { return gCounters.MemoryOperations(); }

double aot_stats_counter_execution_percent() {
    return flip::staticaot::StaticExecutionPercent(SnapshotFromCounters());
}

double aot_stats_counter_fallback_percent() {
    return flip::staticaot::StaticFallbackPercent(SnapshotFromCounters());
}

double aot_stats_counter_unsupported_percent() {
    return flip::staticaot::StaticUnsupportedPercent(SnapshotFromCounters());
}

double aot_stats_execution_percent(uint64_t executions, uint64_t fallbacks,
                                   uint64_t unsupported, uint64_t checkpoints) {
    return flip::staticaot::StaticExecutionPercent(
        MakeSnapshot(executions, fallbacks, unsupported, checkpoints));
}

double aot_stats_fallback_percent(uint64_t executions, uint64_t fallbacks,
                                  uint64_t unsupported, uint64_t checkpoints) {
    return flip::staticaot::StaticFallbackPercent(
        MakeSnapshot(executions, fallbacks, unsupported, checkpoints));
}

double aot_stats_unsupported_percent(uint64_t executions, uint64_t fallbacks,
                                     uint64_t unsupported, uint64_t checkpoints) {
    return flip::staticaot::StaticUnsupportedPercent(
        MakeSnapshot(executions, fallbacks, unsupported, checkpoints));
}

double aot_stats_jit_fallback_percent(uint64_t executions, uint64_t fallbacks,
                                      uint64_t unsupported, uint64_t checkpoints) {
    return flip::staticaot::StaticJitFallbackPercent(
        MakeSnapshot(executions, fallbacks, unsupported, checkpoints));
}

} // extern "C"
