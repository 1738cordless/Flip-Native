#!/usr/bin/env python3
"""Host source-guard checks for the Performance Lab comparison polish.

No Android device/emulator is attached to the build machine, so this suite
verifies what can be checked on the host: Kotlin source wiring for the
static-core metric integration, the optional user-entered comparison note
persistence, the shareable report sections/methodology, compact/robustness
guards, and the project convention that the app UI never names the upstream
emulator core. It does not execute Compose UI or SharedPreferences.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "android/app/src/main/java/com/flipnative/app"
PLAY = (JAVA / "ui/screens/PlayScreen.kt").read_text(encoding="utf-8")
HISTORY = (JAVA / "data/BenchmarkHistory.kt").read_text(encoding="utf-8")
DIAG = (JAVA / "data/StaticCoreDiagnostics.kt").read_text(encoding="utf-8")
SESSION = (JAVA / "engine/FlipSessionController.kt").read_text(encoding="utf-8")
KEYBOARD = (JAVA / "ui/components/FlipKeyboard.kt").read_text(encoding="utf-8")

checks = []


def check(name, condition):
    checks.append((name, bool(condition)))


# --- Comparison note persistence -------------------------------------------
check("ComparisonNote data class exists with optional FPS + note",
      "data class ComparisonNote(" in HISTORY and "val referenceFps: Double? = null" in HISTORY and "val note: String = \"\"" in HISTORY)
check("comparison notes stored under their own SharedPreferences key prefix",
      "comparison_" in HISTORY and "COMPARISON_KEY_PREFIX" in HISTORY)
check("comparison note load/save/clear are crash-safe",
      "fun loadComparisonNote(" in HISTORY and "fun saveComparisonNote(" in HISTORY and "fun clearComparisonNote(" in HISTORY
      and HISTORY.count("runCatching") >= 6)
check("empty note clears stored entry",
      "if (cleanNote.isEmpty() && fps == null)" in HISTORY and "clearComparisonNote(context, gameCode)" in HISTORY)
check("baseline persistence behavior unchanged",
      "fun loadBaseline(" in HISTORY and "fun saveBaseline(" in HISTORY and "fun clearBaseline(" in HISTORY
      and "KEY_PREFIX = \"baseline_\"" in HISTORY)

# --- Static-core metrics availability + integration -------------------------
check("StaticCoreDiagnostics distinguishes unavailable native stats",
      "fun readOrNull(): StaticCoreStats?" in DIAG and "if (arr == null || arr.size < 12) return null" in DIAG
      and "fun isAvailable(): Boolean" in DIAG)
check("read() still degrades to zeroed snapshot",
      "fun read(): StaticCoreStats = readOrNull() ?: StaticCoreStats(enabled = isEnabled())" in DIAG)
check("session exposes nullable static stats",
      "fun staticCoreStatsOrNull(): StaticCoreStats?" in SESSION)
check("benchmark result captures whether native stats were available",
      "val staticStatsAvailable: Boolean" in PLAY
      and "staticStatsAvailable = staticBeforeRaw != null && staticAfterRaw != null" in PLAY)
check("results UI shows compiled/executed/fallback metrics and hint coverage",
      "Blocks compiled (this run)" in PLAY and "Blocks executed (this run)" in PLAY
      and "Fallback ratio (JIT-routed)" in PLAY and "Hint coverage (AOT index)" in PLAY)
check("results UI handles unavailable native stats without showing fake zeros",
      "native stats unavailable" in PLAY and "native counters unavailable in this build" in PLAY)
check("results UI keeps toggle-off wording",
      "0 — toggle off, ARM64 JIT only" in PLAY)

# --- Shareable report --------------------------------------------------------
check("report includes static core metrics section with hint coverage",
      "--- Static core metrics (EXPERIMENTAL — not full static recompilation) ---" in PLAY
      and "JIT hint coverage (AOT index)" in PLAY
      and "Static metrics summary: blocks compiled" in PLAY)
check("report states when native static-core counters are unavailable",
      "Native static-core counters unavailable in this build" in PLAY)
check("report includes user-entered comparison note section and delta",
      "--- Comparison note (user-entered, optional) ---" in PLAY
      and "User-entered reference FPS" in PLAY
      and "Delta average FPS vs user-entered reference" in PLAY)
check("report marks comparison note as user-entered, not measured",
      "NOT measured by Flip Native" in PLAY)
check("report includes consolidated methodology & caveats",
      "--- Methodology & caveats ---" in PLAY and "Benchmark capture:" in PLAY
      and "Scorecard (0-100):" in PLAY and "Host tests cover the pure codegen/cache/stats modules" in PLAY)
check("report receives the comparison note at the call site",
      "comparisonNote = comparisonNote" in PLAY)

# --- UI editor + controller focus + compact guards --------------------------
check("comparison editor wired via FlipKeyboard with focus restore",
      "FlipKeyboard(" in PLAY and "comparisonEditFocus.requestFocus()" in PLAY
      and "startSymbols = editingField == ComparisonField.REFERENCE_FPS" in PLAY)
check("reference FPS input validated before saving",
      "Enter a number between 0 and 240 FPS" in PLAY and "next.count { it == '.' } <= 1" in PLAY)
check("comparison note persists and reloads per game",
      "BenchmarkHistory.loadComparisonNote(context, game.gameCode)" in PLAY
      and "BenchmarkHistory.saveComparisonNote(context, game.gameCode, updated)" in PLAY)
check("FlipKeyboard supports initial symbol layout for numeric entry",
      "startSymbols: Boolean = false" in KEYBOARD and "remember(startSymbols)" in KEYBOARD)
check("compact layout guard retained",
      "val compact = LocalConfiguration.current.screenHeightDp < 480" in PLAY)
check("no-game/telemetry paths guarded",
      "if (fpsSamples.isEmpty() || msSamples.isEmpty())" in PLAY
      and "runCatching { session.getTelemetry() }.getOrNull() ?: continue" in PLAY)

# --- Convention: no upstream core branding in app UI -------------------------
check("app Kotlin sources do not mention upstream emulator branding",
      "melonDS" not in PLAY and "melonDS" not in HISTORY and "melonDS" not in DIAG)

failed = [name for name, ok in checks if not ok]
for name, ok in checks:
    print(("PASS " if ok else "FAIL ") + name)
print(f"\n{len(checks) - len(failed)}/{len(checks)} checks passed")
if failed:
    raise SystemExit(1)
