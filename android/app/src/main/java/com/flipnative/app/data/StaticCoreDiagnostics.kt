package com.flipnative.app.data

import com.flipnative.app.engine.FlipNativeBridge
import java.util.Locale

/**
 * Snapshot of the experimental static core counters and block cache, mirroring
 * StaticAotStatsSnapshot in StaticAot/StaticAotStats.h. Lifetime totals since
 * the last [StaticCoreDiagnostics.reset]; attempts are counted only while the
 * experimental toggle is enabled.
 */
data class StaticCoreStats(
    val enabled: Boolean = false,
    val executions: Long = 0L,
    val compilations: Long = 0L,
    val attempts: Long = 0L,
    val fallbacks: Long = 0L,
    val unsupported: Long = 0L,
    val checkpoints: Long = 0L,
    val memoryOperations: Long = 0L,
    val cacheBlocks: Long = 0L,
    val cacheBytes: Long = 0L,
    val cacheEvictions: Long = 0L,
    val cacheInvalidations: Long = 0L
) {
    /** Share of dispatches that ran a statically compiled block (0 when no attempts). */
    val executionPercent: Double get() = pct(executions, attempts)
    /** Share of dispatches that fell back to the JIT (unsupported + other fallbacks). */
    val fallbackPercent: Double get() = pct(fallbacks, attempts)
    /** Share of dispatches codegen rejected as unsupported (cached misses). */
    val unsupportedPercent: Double get() = pct(unsupported, attempts)
    /** Dispatches that were routed back to the ARM64 JIT. */
    val jitRoutedCount: Long get() = fallbacks + unsupported
    /** Combined JIT-routed fallback ratio shown in Performance Lab/reports. */
    val jitFallbackPercent: Double get() = pct(jitRoutedCount, attempts)

    companion object {
        fun pct(part: Long, total: Long): Double =
            if (total > 0L) part * 100.0 / total else 0.0
    }
}

/**
 * Kotlin view of the native experimental static-core diagnostics
 * (FlipNativeBridge.nativeGetStaticAotStats / nativeResetStaticAotStats).
 * Never throws: missing native symbols or an older native library degrade to a
 * zeroed snapshot.
 */
object StaticCoreDiagnostics {
    const val EXPERIMENTAL_LABEL = "Static Core (EXPERIMENTAL)"

    /**
     * Snapshot of the native counters, or null when the native library in this
     * build does not expose the 12-long stats array. Callers that surface
     * static-core metrics in reports use this to state "unavailable" instead of
     * showing zeros as measurements.
     */
    fun readOrNull(): StaticCoreStats? {
        val arr = runCatching { FlipNativeBridge.nativeGetStaticAotStats() }.getOrNull()
        if (arr == null || arr.size < 12) return null
        return StaticCoreStats(
            enabled = arr[0] != 0L,
            executions = arr[1].coerceAtLeast(0L),
            compilations = arr[2].coerceAtLeast(0L),
            attempts = arr[3].coerceAtLeast(0L),
            fallbacks = arr[4].coerceAtLeast(0L),
            unsupported = arr[5].coerceAtLeast(0L),
            checkpoints = arr[6].coerceAtLeast(0L),
            memoryOperations = arr[7].coerceAtLeast(0L),
            cacheBlocks = arr[8].coerceAtLeast(0L),
            cacheBytes = arr[9].coerceAtLeast(0L),
            cacheEvictions = arr[10].coerceAtLeast(0L),
            cacheInvalidations = arr[11].coerceAtLeast(0L)
        )
    }

    fun read(): StaticCoreStats = readOrNull() ?: StaticCoreStats(enabled = isEnabled())

    /** True when the native static-core counters are readable in this build. */
    fun isAvailable(): Boolean = readOrNull() != null

    fun isEnabled(): Boolean =
        runCatching { FlipNativeBridge.nativeIsStaticAotEnabled() }.getOrDefault(false)

    fun reset() {
        runCatching { FlipNativeBridge.nativeResetStaticAotStats() }
    }

    /**
     * Counters accumulated between two snapshots. Monotonic counters are
     * subtracted (clamped at 0); cache blocks/bytes are gauges and take the
     * latest snapshot's value.
     */
    fun delta(before: StaticCoreStats, after: StaticCoreStats): StaticCoreStats =
        StaticCoreStats(
            enabled = after.enabled,
            executions = (after.executions - before.executions).coerceAtLeast(0L),
            compilations = (after.compilations - before.compilations).coerceAtLeast(0L),
            attempts = (after.attempts - before.attempts).coerceAtLeast(0L),
            fallbacks = (after.fallbacks - before.fallbacks).coerceAtLeast(0L),
            unsupported = (after.unsupported - before.unsupported).coerceAtLeast(0L),
            checkpoints = (after.checkpoints - before.checkpoints).coerceAtLeast(0L),
            memoryOperations = (after.memoryOperations - before.memoryOperations).coerceAtLeast(0L),
            cacheBlocks = after.cacheBlocks,
            cacheBytes = after.cacheBytes,
            cacheEvictions = (after.cacheEvictions - before.cacheEvictions).coerceAtLeast(0L),
            cacheInvalidations = (after.cacheInvalidations - before.cacheInvalidations).coerceAtLeast(0L)
        )

    fun fmtPercent(value: Double): String = String.format(Locale.US, "%.1f%%", value)

    fun fmtBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MiB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    fun stateLabel(enabled: Boolean): String =
        if (enabled) "ON — experimental" else "OFF — default (ARM64 JIT)"

    /** Compact one-line summary for logs and report headers. */
    fun summaryLine(stats: StaticCoreStats): String =
        "${stateLabel(stats.enabled)} • executed ${stats.executions} " +
            "(${fmtPercent(stats.executionPercent)}) • compiled ${stats.compilations} • " +
            "JIT fallback ${fmtPercent(stats.jitFallbackPercent)} (unsupported ${stats.unsupported}, " +
            "${fmtPercent(stats.unsupportedPercent)}) • cache ${stats.cacheBlocks} blocks / ${fmtBytes(stats.cacheBytes)}"

    fun formatLines(stats: StaticCoreStats, indent: String = ""): List<String> = listOf(
        "${indent}Status: ${stateLabel(stats.enabled)}",
        "${indent}Guest block dispatches offered: ${stats.attempts}",
        "${indent}Static blocks executed: ${stats.executions} (${fmtPercent(stats.executionPercent)} of attempts)",
        "${indent}Block compilations: ${stats.compilations}",
        "${indent}JIT fallbacks: ${stats.jitRoutedCount} (${fmtPercent(StaticCoreStats.pct(stats.jitRoutedCount, stats.attempts))} of attempts)",
        "${indent}  - Unsupported blocks (codegen rejected): ${stats.unsupported} (${fmtPercent(stats.unsupportedPercent)})",
        "${indent}  - Other fallbacks (non-executable region/error): ${stats.fallbacks}",
        "${indent}  - Boundary checkpoints (IRQ/halt/idle pending): ${stats.checkpoints}",
        "${indent}Static memory helper calls: ${stats.memoryOperations}",
        "${indent}Block cache: ${stats.cacheBlocks} blocks, ${fmtBytes(stats.cacheBytes)} " +
            "(evictions ${stats.cacheEvictions}, invalidations ${stats.cacheInvalidations})"
    )

    /** Diagnostics report section; clearly labeled experimental. */
    fun buildReportSection(
        stats: StaticCoreStats = read(),
        title: String = "--- $EXPERIMENTAL_LABEL ---"
    ): String = buildString {
        appendLine(title)
        formatLines(stats).forEach { appendLine(it) }
        appendLine(
            "Note: experimental hybrid static core with automatic ARM64 JIT fallback; not full static " +
                "recompilation. Counters reset only on request/session change and record dispatches only while " +
                "the toggle is enabled. Host tests cover the pure codegen/cache/stats modules; on-device " +
                "behavior is not verified by automated tests — report glitches with the diagnostics log."
        )
    }

    /** Benchmark/report lines for a run, using counters accumulated during the run. */
    fun formatRunLines(delta: StaticCoreStats, indent: String = "  "): List<String> = listOf(
        "${indent}State: ${stateLabel(delta.enabled)}",
        "${indent}Static block executions: ${delta.executions}",
        "${indent}Static block compilations: ${delta.compilations}",
        "${indent}Dispatcher attempts: ${delta.attempts}",
        "${indent}Fallback ratio (JIT-routed): ${fmtPercent(delta.jitFallbackPercent)} — unsupported ${delta.unsupported} " +
            "(${fmtPercent(delta.unsupportedPercent)}), other fallbacks ${delta.fallbacks}",
        "${indent}Boundary checkpoints (IRQ/halt/idle pending): ${delta.checkpoints}",
        "${indent}Block cache now: ${delta.cacheBlocks} blocks / ${fmtBytes(delta.cacheBytes)} " +
            "(run evictions ${delta.cacheEvictions}, invalidations ${delta.cacheInvalidations})"
    )
}
