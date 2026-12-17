# Flip Native — Development Context (for Hermes Kanban workers)

## Project
- Repo: `D:/AI VIBE APP BUILDS/Flip Native` (`github.com/1738cordless/Flip-Native`), branch `main`.
- Android Jetpack Compose DS/DSi app built on a vendored C++ DS emulation core (`android/app/src/main/cpp/third_party/melonDS`) plus an ARM64 JIT.
- User: Phat (GitHub `1738cordless`). Do not put core-project branding, logos, or "melonDS" mentions in the app UI/README. Never ship Nintendo BIOS/firmware/NAND files; app supports user-provided dumps only. No "Peanuts"/"Pocket Native" references anywhere.

## Build environment
- JDK 17: `C:/Users/Orion/jdks/jdk-17.0.21.1+2`
- Gradle wrapper: `~/.gradle/wrapper/dists/gradle-8.14.3-bin/*/gradle-8.14.3/bin/gradle`
- Android SDK: `D:/MintAndroidSDK/sdk` (aapt2 at `build-tools/35.0.0/aapt2.exe`)
- Build:
  ```bash
  cd "D:/AI VIBE APP BUILDS/Flip Native/android"
  export JAVA_HOME="C:/Users/Orion/jdks/jdk-17.0.21.1+2"
  export PATH="$JAVA_HOME/bin:$PATH"
  GRADLE_BIN=$(ls -d ~/.gradle/wrapper/dists/gradle-8.14.3-bin/*/gradle-8.14.3/bin/gradle | head -1)
  "$GRADLE_BIN" :app:assembleDebug --no-daemon --console=plain
  ```
- APK: `android/app/build/outputs/apk/debug/flip-native.<version>.apk`
- No Android device/emulator is attached on this machine; validate codegen on host with Unicorn 2.1.4 (`E:/Hermes/profiles/designer/cache/scratch/aotvenv/Scripts/python.exe`), Kotlin/native compile, and CI. State unverified on-device behavior honestly.

## Release / git flow
- Kanban workers: coder/reviewer profiles are configured with `approvals.single_query_mode: approve` so one-shot worker runs can push to git; always verify push/CI/release asset and never print tokens.
1. Bump `versionCode`/`versionName` in `android/app/build.gradle.kts`, update `profiles/VERSION`, `README.md` version/changelog.
2. Build; verify with `aapt2 dump badging`.
3. Run `bash scripts/verify_toolchain.sh` and `bash scripts/verify_core_patch.sh`.
4. Commit with `git -c core.safecrlf=false commit -m ...`; annotated tag with notes file; push `HEAD:main` and tag.
5. Push auth (never print the token):
   ```bash
   export FLIP_TOKEN=$(printf 'protocol=https\nhost=github.com\nusername=1738cordless\n\n' | GIT_TERMINAL_PROMPT=0 timeout 15 git credential fill 2>/dev/null | awk -F= '/^password=/{print $2}')
   # create an executable GIT_ASKPASS script that echoes $FLIP_TOKEN, then:
   export GIT_ASKPASS=<askpass script> GIT_TERMINAL_PROMPT=0
   git push "https://1738cordless@github.com/1738cordless/Flip-Native.git" HEAD:main
   git push "https://1738cordless@github.com/1738cordless/Flip-Native.git" refs/tags/vX.Y.Z-alpha
   ```
6. GitHub CLI auth uses `GH_TOKEN=$FLIP_TOKEN`; workflow `android-build.yml` builds APK and publishes prerelease on tags. Check `gh run list` / `gh run watch` and verify release asset exists.

## Core submodule patch (IMPORTANT)
`android/app/src/main/cpp/third_party/melonDS` is an upstream-pinned git submodule. Local changes inside it (currently `src/ARM.cpp`, `src/ARMJIT_Memory.cpp`) are **not** part of the parent repo commit. They are stored in `android/app/src/main/cpp/patches/melonDS-flipnative.patch` and applied by `.github/workflows/android-build.yml` before Gradle build.
- The submodule working tree is intentionally dirty locally (`git status` shows `m android/app/src/main/cpp/third_party/melonDS`). Never stage or commit the submodule pointer bump; commit only the regenerated patch file in the parent repo.
- After editing anything under `third_party/melonDS`, regenerate the patch and verify it:
  ```bash
  SUB=android/app/src/main/cpp/third_party/melonDS
  git -C "$SUB" diff HEAD --no-color > android/app/src/main/cpp/patches/melonDS-flipnative.patch
  bash scripts/verify_core_patch.sh
  ```
  Keep the local dirty submodule state matching the patch so local builds and CI match.
- `scripts/verify_core_patch.sh` (run it before every commit/push, and in CI):
  - checks the committed patch applies cleanly to the pristine pinned submodule commit using a temporary git index (`git apply --cached --check`), independent of local dirty state or CRLF settings;
  - applies the patch to that temporary index and asserts the required Static Core integration hooks are present in `src/ARM.cpp` and `src/ARMJIT_Memory.cpp` (guards against a truncated/empty patch silently dropping core edits);
  - in a local checkout, fails if the dirty submodule diff does not exactly match the committed patch (guards against forgetting to regenerate it).
- CI runs `scripts/verify_toolchain.sh` and `scripts/verify_core_patch.sh` before the "Apply Flip Native core patches" step, which fails with a clear error if the patch cannot be applied.

## Build integrity / toolchain consistency
- Toolchain versions are declared once in `.github/workflows/android-build.yml` env: `FLIP_COMPILE_SDK=35`, `FLIP_BUILD_TOOLS=35.0.0`, `FLIP_NDK_VERSION=28.2.13676358`, `FLIP_CMAKE_VERSION=3.22.1`, `FLIP_GRADLE_VERSION=8.14.3` (JDK 17).
- `scripts/verify_toolchain.sh` asserts those values match `android/app/build.gradle.kts` (`compileSdk`/`targetSdk`/`ndkVersion`), `CMakeLists.txt` (`cmake_minimum_required`), the Gradle wrapper properties, and the APK release asset naming `flip-native.<versionName>.apk` used by Gradle's `outputFileName`, the artifact upload, the release upload and the CI aapt2 check. Run it locally before releases; CI runs it before building.
- CI verifies the built APK exists at `android/app/build/outputs/apk/debug/flip-native.<versionName>.apk` and that `aapt2 dump badging` reports the expected `versionName` before upload/release.

## Static recompiler status (v0.1.49)
- `android/app/src/main/cpp/StaticAot/ArmDecode.{h,cpp}`: ARMv4T/ARMv5TE + Thumb-1 decoder, `Flow`/`Mnemonic` classification, Thumb-1 BL/BLX 32-bit pair decode (`DecodeThumb32`; every other Thumb-2 encoding decodes as Unsupported length 4), conservative stage-1 eligibility (kept in parity with the NdsRomAnalyzer scanner subset).
- `StaticAot/AArch64Emitter.{h,cpp}`: AArch64 little-endian encoding primitives (32- and 64-bit helpers, MADD/UMADDL/SMADDL/long LSR/ORR-shifted-64, branch placeholders with patching).
- `StaticAot/StaticAotAlu.h`: pure shifter-operand semantics (`ApplyShiftOperand`) for LSL/LSR/ASR/ROR/RRX immediate and register shifts, shared by the runtime shift trampoline and the host tests.
- `StaticAot/StaticAotTiming.h`: pure timing math shared by the runtime and host tests — ARM9 per-instruction code fetch cost (`RegionCodeCycles`/ITCM/cached-memory rules), ARM9 `AddCycles_CDI/CD` formula, ARM7 `ARM7MemTimings`-dependent load/store overlap formula, and ARM7 per-operand multiply internal cycle tables (`A_MUL/MLA/UMULL/UMLAL/SMULL/SMLAL`, `T_MUL_REG`).
- `StaticAot/StaticAotCodegen.{h,cpp}`: compiles ARM predicated ALU (all 16 condition codes) with immediate/register operands and shifted register operands, MUL/MLA/UMULL/UMLAL/SMULL/SMLAL, non-S ALU writes to PC, conservative word/byte/halfword loads/stores, literal loads, writeback, LDM/STM, PUSH/POP, MRS/MSR (flags fields), CP15 MRC/MCR (block-terminating, exception-aware), SVC, and the Thumb-1 formats: shifts (imm + register), NEG, MUL, ADR, ADD Rd,SP, LDMIA/STMIA, PUSH/POP with LR/PC, hi-register ops incl. PC-writing MOV/ADD, BX/BLX Rm, conditional/unconditional branches, BL/BLX 32-bit pairs. Every instruction increments InstrCount and calls the CycleHelper with the same per-instruction policy as the interpreter/JIT (Code, CI(numI), variable ARM7 multiply, CDI/CD; register-shifted ALU/Thumb shifts CI(1); conditional ARM false path AddCycles_C; multiply S-bit ARM9 CI(3/1)). Conditional branches/ALU-PC/BX/BLX/SVC/undefined paths go through the SpecialHelper's JumpTo op for refill cycles, region updates and ARM9 prefetch-abort checks. Unsupported forms return `supported=false` and the whole block falls back to the JIT.
- `StaticAot/StaticAotRuntime.{h,cpp}`: block cache keyed `(cpuNum, addr, thumb)`, guest-byte snapshot check for SMC, executable memory (mmap RW→RX, 16 MB / 8192 block caps), state sync, atomic enable flag/counters. `StaticCpuState` (128 bytes) carries four trampolines plus status/data-cycle fields: `MemoryHelper` (88; 5-arg ABI with instruction PC; one bus access, data abort detection/copy-back, Status flags), `ShiftHelper` (96), `SpecialHelper` (104; SVC/MRS/MSR/MRC/MCR/Jump, returns 1 when an exception changed PC; mirrors melonDS `A_SVC/T_SVC`, `A_MRS`, `A_MSR_REG/A_MSR_IMM`, `A_MRC/A_MCR`, `A_UNK/T_UNK` with corrected LR = R15-4 ARM / R15-2 Thumb) and `CycleHelper` (112; wraps the core's real `AddCycles_C/CI/CDI/CD` virtual methods with live CodeCycles/DataCycles/region state). `Status` (120) reports actionable StopExecution (unmasked pending IRQ, Halted, IdleLoop) or DataAbort; `DataCycles` (124) is diagnostic. Intra-block checkpoints after every instruction and a block-boundary check in `TryRunStaticBlock` exit to ARM.cpp's shared post-block StopExecution handling; `SyncFromState` adds only the accumulated per-instruction Cycles delta and never touches StopExecution/timing-region fields. Tradeoff: one C++ helper call per instruction for exact live region/timing semantics (compile-time precomputed costs would go stale on CP15/PU/ITCM/WRAM remaps without guest-byte changes, which the SMC snapshot cannot detect).
- Integration: `third_party/melonDS/src/ARM.cpp` calls `flip::staticaot::TryRunStaticBlock` before `LookUpBlock` in `ARMv5::Execute<JIT>` and `ARMv4::Execute<JIT>` when enabled; JNI `nativeSetStaticAotEnabled` toggles from Kotlin setting `static_core_experimental` (Settings → System & Display → Experimental → "Static Core (Experimental)", default **off**).
- Build-time analysis: `NdsRomAnalyzer.cpp` writes FLIPAOT3 CFG (`aotFormat:3`, `aotScanner:4`) and Phase 4a eligibility stats (`staticEligibleBlocks/staticTotalBlocks/staticEligibleBytes`), surfaced in Performance Lab and popup.
- Host tests (run with the Unicorn venv, see README/test headers): `tests/test_static_aot_memory.py` (memory-helper ABI model), `tests/test_static_aot_core.py` (17 tests, 1,539 block executions, ARM/Thumb ALU differential vs Unicorn), `tests/test_static_aot_diff.py` (19 tests, 16,596 block executions — predicated ALU, shifts, MUL/long-multiply, MRS/MSR differential, SVC/CP15 special-helper ABI, Thumb shifts/ADR/hi-regs/PUSH-POP LR-PC/BL-BLX pairs, rejection matrix), and Phase 7 `tests/test_static_aot_cycles.py` (10 tests: ARM9/ARM7 per-instruction cycle totals, conditional/register-shift/multiply/load-store/branch/JumpTo/POP-PC/SVC/undefined/CP15 cycles, halt/IRQ masked+unmasked checkpoints, ARM/Thumb data-abort handoff, normal-load completion). The Python model mirrors the runtime trampolines; the exact timing math (`Arm7MulInternalCycles`, `Arm9CodeFetchCycles`, `Arm9DataCycles`, `Arm7DataCycles`) is called from the real C++ header via the bridge, while the C++ trampolines themselves are compiled for Android only.
- **Not done yet**: other Thumb-2 encodings (rejected whole-block to JIT), ARM/Thumb LDM/STM/LDR with PC destinations, conditional BX/BLX register forms, control-field MSR writes (mode changes), full SMC invalidation, static idle-loop detection (JIT's `IdleLoop` fast-forward hint is not synthesized by static blocks; pending IRQs still wake via checkpoints), and device validation. MMIO memory accesses are supported conservatively through one real bus helper call per access; on an ARM9 data abort the block exits immediately with exception state (load/writeback and the aborting instruction's stale-DataCycles completion are skipped rather than reproducing the interpreter's undefined garbage write). Do not claim full static recompilation until the remaining items land and pass verification.

## Performance Lab
- In-game quick menu → Benchmark: 10s live capture, FPS/frame-time stats, AOT hint coverage, battery-life model estimate with 3500/4500/5000 mAh pills, Flip Native Scorecard, per-game saved baseline + delta comparison, shareable text report (`LogManager.shareText`).
- Benchmark history: `data/BenchmarkHistory.kt` (SharedPreferences).

## UI/controller nav
- UI navigation uses native Compose D-pad key events (physical D-pad passes through; `repeatCount > 0` swallowed so one press = one step); analog stick uses damped synthetic pulses (threshold 0.55, 2 frames, 340 ms hold delay, 130 ms repeat, release 0.42) and bypasses `dispatchKeyEvent`. Generic motion is gated to joystick/gamepad sources.
- Focus rings, L1/R1 tab switching, quick-menu popup gating, Benchmark focus retention are already in place. Preserve them.

## Signing material
- The keystore and passwords are NOT in the repository. Local builds read `C:/Users/Orion/.flipnative-signing/signing.properties` (or `FLIP_SIGNING_PROPERTIES`); if absent, Gradle falls back to the Android debug keystore so builds still succeed.
- CI workflow decodes `FLIP_NATIVE_KEYSTORE_B64` / `FLIP_KS_PASS` / `FLIP_KEY_PASS` / `FLIP_KEY_ALIAS` GitHub Actions secrets into a temp signing.properties and passes `FLIP_SIGNING_PROPERTIES`. Never commit a keystore, `.p12`/`.jks`, password, or token.
- Old exposed keystore moved outside the repo to `C:/Users/Orion/.flipnative-signing/OLD-EXPOSED-flip-native.keystore`; it is dead and must not be reused. Existing installs signed with the old key require a one-time uninstall/reinstall under the new key.

## Team conventions
- Working profile for implementation tasks: `coder`; review/QA tasks: `reviewer`; UI/design: `designer`.
- Never echo credentials/tokens in chat, logs, or commits. Do not read `.env`/credential files unless explicitly needed for push via `git credential fill`.
- Keep changes focused; run build and aapt2 verification before every release; watch both main and tag CI runs to green; report unverified items honestly.
