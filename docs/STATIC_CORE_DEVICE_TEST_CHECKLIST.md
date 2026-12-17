# Static Core (Experimental) — Manual Device Test Checklist

The experimental hybrid static core (ARM64 native blocks for a verified ARM/Thumb
subset, with automatic fallback to the existing ARM64 JIT) is exercised on the
host by the Unicorn/codegen/cache/stats test suites, but **no Android device or
emulator is attached to the build machine**. Everything that depends on the real
melonDS runtime, the JIT fastmem protection hooks or Android UI behaviour must be
verified by hand on a device with this checklist. Record the app version (Settings
→ About or the Diagnostics report header) with every run.

Anything marked **[unverified by automated tests]** is exactly the part host tests
cannot cover — report failures honestly, do not mark a row pass without evidence.

## 0. Build under test

- [ ] Install the debug APK built for this release
      (`android/app/build/outputs/apk/debug/flip-native.<version>.apk`; aapt2
      badging reports the expected versionName/versionCode in CI logs).
- [ ] Confirm the app starts and reaches the library screen.
- [ ] Confirm Settings → System & Display → Experimental → "Static Core
      (Experimental)" is **OFF by default** on a fresh install/cleared data.

## 1. Default-off behaviour (JIT path unchanged)

- [ ] With Static Core OFF, launch a game (Direct ROM and, if available, a
      Native Build) and play for at least 2 minutes.
- [ ] Performance Lab → run the 10 s benchmark once. Expected:
      - "Static Core (EXPERIMENTAL)" row reads **OFF — default (ARM64 JIT)**;
      - "Static attempts this run" reads **0 — toggle off, ARM64 JIT only**;
      - FPS / frame time are comparable to the previous release on the same device.
- [ ] Quick menu → Share Diagnostics Logs (or copy report). The report includes
      an `--- Experimental Static Core (EXPERIMENTAL) ---` section showing
      `Status: OFF — default (ARM64 JIT)` and zero attempts.
- [ ] Save state, load state, pause/resume, fast-forward, close game: no new
      crashes or regressions compared to the previous release.

## 2. Enable the toggle: warning + safe disable paths

- [ ] Settings → System & Display → Experimental: turn "Static Core
      (Experimental)" ON. Expected:
      - a red **"EXPERIMENTAL STATIC CORE IS ON"** warning card appears with a
        **"Disable Static Core (return to ARM64 JIT)"** button;
      - the app does not crash; FlipLogger/app log records the toggle.
- [ ] In-game quick menu → Home: a red **"STATIC CORE (EXPERIMENTAL) IS ON"**
      banner with **TURN OFF STATIC CORE** is visible above the tiles.
- [ ] In-game quick menu → Benchmark: the same warning banner with
      **TURN OFF STATIC CORE** is visible above Performance Lab.
- [ ] Press **TURN OFF STATIC CORE** from the in-game banner. Expected: banner
      disappears, Settings toggle is OFF, gameplay continues (no restart needed).
- [ ] Turn it back ON, then use the Settings disable button. Expected: same
      result; preference persists across app restart (kill + relaunch → OFF).

## 3. Static core runtime on device [unverified by automated tests]

Use 2–3 games (one light, one heavier; at least one with ARM9 code copied to
RAM / self-modifying code if available, e.g. a game that loads ARM7/ARM9
overlays).

- [ ] With Static Core ON, boot and play for 5 minutes. Note any crash, hang,
      black screen, audio glitch, graphical corruption, save corruption or
      wrong timing/speed.
- [ ] Quick menu → Benchmark → run 10 s benchmark. Expected:
      - "Static Core (EXPERIMENTAL)" row reads **ON — experimental**;
      - "Static block executions" is non-zero and shown as a percentage of
        attempts;
      - "Static block compilations" is non-zero (first run) and grows little on
        re-runs once cached;
      - "Static fallback ratio" shows fallback % plus unsupported count/%;
      - "Static block cache" shows a non-zero block count and byte size;
      - no crash when the game runs with the toggle on.
- [ ] Compare the ON numbers with the preceding OFF run on the same scene
      (benchmark page keeps the previous result until replaced, or compare via
      the saved baseline / share report). Do not claim a speed-up or slow-down
      from a single run — note the delta and scene.
- [ ] Share Diagnostics Logs: the Experimental Static Core section shows
      `Status: ON — experimental`, consistent executions/compilations/fallback
      counters and cache blocks/bytes.
- [ ] Leave the game idle on a menu/title screen for 60 s (IRQ/halt
      checkpoints): no freeze, audio still runs.
- [ ] Save/load a save state while Static Core is ON: loads without crash and
      the game continues (JIT cache reset hook should flush static blocks).
- [ ] Toggle Static Core OFF mid-session (banner button) and keep playing for
      1 minute: game returns to JIT behaviour without crash/glitch.
- [ ] Remove/reinsert the game's ROM/overlay path if it can be triggered
      (e.g. enter a new area that loads code into RAM): no stale-code crash
      (page-generation invalidation / fallback).

## 4. In-app Static Core A/B smoke test

- [ ] Quick menu → Benchmark → **Static Core Diagnostic (EXPERIMENTAL)** →
      **RUN STATIC CORE A/B SMOKE TEST (20s)** with the game running (not
      paused/fast-forwarding).
- [ ] Expected sequence: status shows "1/2 — Static Core OFF (baseline
      capture)…" then "2/2 — Static Core ON (experimental capture)…"; both
      phases collect samples; progress bar reaches 100%.
- [ ] Result card shows:
      - OFF and ON average FPS and the ON − OFF deltas (FPS, frame time);
      - "Off-phase static dispatches" = **0 (expected 0)**;
      - ON static executions / compilations / fallback ratio / cache rows;
      - restored setting line matching the preference before the test;
      - both banners reflect the restored setting after the test.
- [ ] **SHARE SMOKE TEST REPORT** produces a text report with Method, Results,
      Static core counters (experimental) and Caveats sections.
- [ ] Run the smoke test starting from Static Core ON as well: the preference
      must be restored to ON afterwards, and both phases must still run.
- [ ] Cancel/leave the menu mid-test (navigate away): no crash; when you reopen
      Benchmark the setting is restored to what it was before the test and the
      game is paused.
- [ ] If the game is paused or fast-forwarding during a phase, the test stops
      with a clear "no samples collected" message rather than reporting garbage.

## 5. Failure report contents

When filing a problem, attach the Diagnostics report (Share Diagnostics Logs)
and include: game title/code, boot source (Direct ROM / NATIVE BUILD), device
model + Android version, the exact Static Core counters shown, whether the
problem reproduces with Static Core OFF, and the last action before the failure.
