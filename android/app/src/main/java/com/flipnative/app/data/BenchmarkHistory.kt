package com.flipnative.app.data

import android.content.Context
import org.json.JSONObject

/**
 * A single saved Performance Lab benchmark run, stored per game code as a baseline
 * so later runs can be compared against it.
 */
data class BenchmarkSnapshot(
    val timestamp: Long,
    val appVersion: String,
    val gameTitle: String,
    val gameCode: String,
    val bootSource: String,
    val avgFps: Float,
    val minFps: Float,
    val maxFps: Float,
    val avgFrameMs: Double,
    val maxFrameMs: Double,
    val estimatedPowerW: Double,
    val estimatedBatteryHours: Double,
    val capacityMah: Int,
    val hintCoveragePct: Double,
    val overallScore: Int
)

/**
 * Optional user-entered comparison note for a game, e.g. a reference FPS the user
 * measured on the same device in another emulator or via a Direct ROM launch in
 * Flip Native. Stored separately from the Flip Native baseline because Flip Native
 * never measures these values — they are context typed in by the user for the
 * shareable report.
 */
data class ComparisonNote(
    val referenceFps: Double? = null,
    val note: String = "",
    val updatedAt: Long = 0L
) {
    val isEmpty: Boolean get() = referenceFps == null && note.isBlank()
}

/**
 * Persists benchmark baselines and optional user comparison notes in
 * SharedPreferences as JSON, keyed by game code.
 */
object BenchmarkHistory {
    private const val PREFS_NAME = "flip_native_benchmark_history"
    private const val KEY_PREFIX = "baseline_"
    private const val COMPARISON_KEY_PREFIX = "comparison_"
    const val COMPARISON_NOTE_MAX_CHARS = 240

    private fun keyFor(gameCode: String): String =
        KEY_PREFIX + gameCode.uppercase().trim()

    private fun comparisonKeyFor(gameCode: String): String =
        COMPARISON_KEY_PREFIX + gameCode.uppercase().trim()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadBaseline(context: Context, gameCode: String): BenchmarkSnapshot? {
        val raw = runCatching { prefs(context).getString(keyFor(gameCode), null) }.getOrNull() ?: return null
        return runCatching {
            val o = JSONObject(raw)
            BenchmarkSnapshot(
                timestamp = o.optLong("timestamp", 0L),
                appVersion = o.optString("appVersion", ""),
                gameTitle = o.optString("gameTitle", ""),
                gameCode = o.optString("gameCode", gameCode),
                bootSource = o.optString("bootSource", ""),
                avgFps = o.optDouble("avgFps", 0.0).toFloat(),
                minFps = o.optDouble("minFps", 0.0).toFloat(),
                maxFps = o.optDouble("maxFps", 0.0).toFloat(),
                avgFrameMs = o.optDouble("avgFrameMs", 0.0),
                maxFrameMs = o.optDouble("maxFrameMs", 0.0),
                estimatedPowerW = o.optDouble("estimatedPowerW", 0.0),
                estimatedBatteryHours = o.optDouble("estimatedBatteryHours", 0.0),
                capacityMah = o.optInt("capacityMah", 0),
                hintCoveragePct = o.optDouble("hintCoveragePct", 0.0),
                overallScore = o.optInt("overallScore", 0)
            )
        }.getOrNull()
    }

    fun saveBaseline(context: Context, snapshot: BenchmarkSnapshot) {
        val json = JSONObject()
            .put("timestamp", snapshot.timestamp)
            .put("appVersion", snapshot.appVersion)
            .put("gameTitle", snapshot.gameTitle)
            .put("gameCode", snapshot.gameCode)
            .put("bootSource", snapshot.bootSource)
            .put("avgFps", snapshot.avgFps.toDouble())
            .put("minFps", snapshot.minFps.toDouble())
            .put("maxFps", snapshot.maxFps.toDouble())
            .put("avgFrameMs", snapshot.avgFrameMs)
            .put("maxFrameMs", snapshot.maxFrameMs)
            .put("estimatedPowerW", snapshot.estimatedPowerW)
            .put("estimatedBatteryHours", snapshot.estimatedBatteryHours)
            .put("capacityMah", snapshot.capacityMah)
            .put("hintCoveragePct", snapshot.hintCoveragePct)
            .put("overallScore", snapshot.overallScore)
            .toString()
        runCatching {
            prefs(context).edit().putString(keyFor(snapshot.gameCode), json).apply()
        }
    }

    fun clearBaseline(context: Context, gameCode: String) {
        runCatching {
            prefs(context).edit().remove(keyFor(gameCode)).apply()
        }
    }

    /** Never throws: malformed or missing entries degrade to an empty note. */
    fun loadComparisonNote(context: Context, gameCode: String): ComparisonNote {
        val raw = runCatching { prefs(context).getString(comparisonKeyFor(gameCode), null) }.getOrNull()
            ?: return ComparisonNote()
        return runCatching {
            val o = JSONObject(raw)
            val fpsRaw = if (o.has("referenceFps") && !o.isNull("referenceFps")) {
                o.optDouble("referenceFps", Double.NaN)
            } else Double.NaN
            val fps = if (fpsRaw.isFinite() && fpsRaw > 0.0) fpsRaw else null
            ComparisonNote(
                referenceFps = fps,
                note = o.optString("note", "").take(COMPARISON_NOTE_MAX_CHARS),
                updatedAt = o.optLong("updatedAt", 0L)
            )
        }.getOrDefault(ComparisonNote())
    }

    /** Saves the note; a note with no FPS and no text clears the stored entry. */
    fun saveComparisonNote(context: Context, gameCode: String, comparison: ComparisonNote) {
        val cleanNote = comparison.note.trim().take(COMPARISON_NOTE_MAX_CHARS)
        val fps = comparison.referenceFps?.takeIf { it.isFinite() && it > 0.0 }
        if (cleanNote.isEmpty() && fps == null) {
            clearComparisonNote(context, gameCode)
            return
        }
        val json = JSONObject()
            .put("note", cleanNote)
            .put("updatedAt", if (comparison.updatedAt > 0L) comparison.updatedAt else System.currentTimeMillis())
            .put("referenceFps", fps ?: JSONObject.NULL)
            .toString()
        runCatching {
            prefs(context).edit().putString(comparisonKeyFor(gameCode), json).apply()
        }
    }

    fun clearComparisonNote(context: Context, gameCode: String) {
        runCatching {
            prefs(context).edit().remove(comparisonKeyFor(gameCode)).apply()
        }
    }
}
