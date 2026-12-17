<div align="center">

<h1>Flip Native</h1>

<p>
  <strong>High-performance Nintendo DS &amp; DSi runner and native build packager for Android dual-screen &amp; single-screen handhelds.</strong>
</p>

<p>
  <img alt="Release" src="https://img.shields.io/badge/release-0.1.50--alpha-FFFFFF?style=for-the-badge">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B%20(ARM64)-34D399?style=for-the-badge">
  <img alt="Systems" src="https://img.shields.io/badge/systems-DS%20%7C%20DSi--Enhanced-818CF8?style=for-the-badge">
  <img alt="License" src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue?style=for-the-badge">
</p>

<p>
  <img alt="Roadmap" src="https://img.shields.io/badge/v0.1--0.49-Alpha-38BDF8?style=flat-square">
  <img alt="Beta" src="https://img.shields.io/badge/v0.50--0.98-Beta-FBBF24?style=flat-square">
  <img alt="Release" src="https://img.shields.io/badge/v0.99--1.00-Official%20Release-34D399?style=flat-square">
  <img alt="Future" src="https://img.shields.io/badge/Roadmap-3DS%20Core%20Planned-A78BFA?style=flat-square">
</p>

</div>

> [!NOTE]
> **Flip Native `0.1.50-alpha`** is in active alpha development. It is not affiliated with Nintendo. You must supply your own legally dumped `.nds` game files.

## Contents

[What it is](#what-it-is) | [Key Features](#key-features) | [Two Ways to Play](#two-ways-to-play) | [Dual-Screen & Controls](#dual-screen--controls) | [DSi Support](#dsi-support) | [Supported Games](#supported-games) | [Roadmap](#roadmap) | [Building from Source](#building-from-source) | [Credits & License](#credits--license)

---

## What it is

**Flip Native** is a native Android handheld experience built for **maximum performance, crisp visuals, and long battery life** on Nintendo DS and DSi-Enhanced games — built around clean, profile-driven workflows and a console-like library experience.

Powered by an ARM64 JIT C++ core, pre-warmed OpenGL ES 3.0 shader profiles, and curated per-game optimization profiles, Flip Native lets you either **Direct Play** any `.nds` file immediately or create a **Native Build** package in a clean named folder (`Builds/<Game Name>/`) containing a verified `game.fnrom` payload, ARM9/ARM7 AOT basic-block index (`aot_index.bin`, FLIPAOT3), build manifest and optional cleanup of the original `.nds` file. With Direct ROM off, launching a built game boots its build payload; Direct ROM boots the original `.nds`. Both paths use the same core. Normal execution remains ARM64 JIT; the default-off **Static Core (Experimental)** setting can execute a verified ARM/Thumb subset as native ARM64 blocks—including predicated conditional ALU, register-shifted operands, MUL/MLA and long multiplies, Thumb-1 shifts/ADR/STMIA/LDMIA/PUSH/POP-with-LR/PC/hi-register ops and BL/BLX pairs, data-bus loads/stores and stack/multiple transfers, plus runtime-helper SVC, MRS/MSR and CP15 MRC/MCR. Static blocks now account cycles per instruction through the core's own AddCycles/ARM7MemTimings policies and checkpoint pending IRQ/Halted/IdleLoop state plus ARM9 data aborts at instruction boundaries, returning to the shared dispatch path with automatic JIT fallback for everything else. The block cache uses page-generation self-modifying-code invalidation with JIT cache interop, executable-region validation and bounded LRU eviction; non-executable regions and unmapped mirrors fall back to the JIT. This is a hybrid experimental path, not full static recompilation; on-device behavior is not yet verified.

---

## Key Features

- **Direct Play + Native Build Packager** — Play `.nds` files immediately with zero setup, or compile a dedicated native build package (`Builds/<Clean Game Name>/` — never numeric ID folders) and optionally remove the original `.nds` after CRC32 verification.
- **5-Across Cartridge Library** — Fixed 5-column library grid with generous clearance below the search/filter bar so focused cartridge outlines and scale animations never clip; opening a game menu with Y and pressing Back returns focus to the exact cartridge you came from.
- **Build a Library Workbench** — Select games in a clean cartridge-thumbnail list, choose globally or per game whether original `.nds` files are kept or deleted after verification, and follow cartridge-preview build progress with per-game queue status.
- **Clean Library Titles** — Automatically strips `(USA)`, `(Rev 1)`, `(En,Fr,Es)`, `(NDSi Enhanced)`, and `[...]` tags in-app and in build folder names.
- **Dual-Screen & Single-Screen Handheld First** — Automatic Android `Presentation` secondary display support for dual-screen handhelds (AYN Thor, Ayaneo Pocket DS, Surface Duo, LG Dual Screen) plus single-screen multi-layout presets (**Stacked**, **Side-by-Side**, **Hybrid Large Top**, **Hybrid Large Touch**, **Single Focus**, **Book Mode**).
- **Native Build Direct-to-Folder Output & Verification** — The native compiler writes build artifacts directly into both app storage and the Builds folder selected in Settings at the same time (streaming `game.fnrom`, `aot_index.bin` and `build_manifest.json` into a subfolder titled with the game's name inside the selected folder — no post-build copy and no extra wrapper folder). Builds are verified (payload size, CRC32, manifest) in both destinations. Direct Play can create a build package in the background. The `FLIPAOT3` index is validated for coverage instrumentation and the default-off Static Core experiment; unsupported blocks always fall back to the ARM64 JIT.
- **Smooth Controller Navigation Everywhere** — A central D-pad / left-stick navigation engine with controlled hold-to-repeat (instant single steps, gentle 320ms initial delay, steady 96ms cadence) now drives the library grid, Settings, dialogs, in-game quick menu and on-screen keyboard with no runaway jumps or dead holds. Quick menu gets Resume, Close Game and X pinned top-right, redesigned stacked save-slot rows, and vertical shader/layout lists instead of horizontal scrolling.
- **v0.1.22 — Video Renderer Fix, Page-Based Quick Menu, 8 Save Slots, User Profile & Backups** — Game viewport now renders continuously with explicit GLES 3.0 state and diagnostics so video never starves behind audio; integer scaling, keep-aspect ratio, output resolution options and HD scanline shaders added; in-game quick menu rebuilt as page-based sections (Save States 4×2 grid, Video & Shaders, Screen Layout, Audio & System, Controls & Buttons, Cheats); 8 save slots with thumbnails and timestamps, auto-save on exit, per-game mic source, fast-forward speed cap, vibration/haptics, per-game button remapping, Action Replay cheat import, one-tap screenshots; new User Profile screen with avatar, username, and portable Export/Import User backups (saves, states, per-game configs); Settings hub with sections and search.
- **v0.1.23 — TextureView Game Output, Grid Quick Menu, Working Controller Navigation & Batch Library Delete** — Game video now renders through a TextureView-backed GLES 3.0 host so the game frame is always composited beneath Compose overlays (fixing the persistent black screen while audio played, with a 1920×1080 GL surface receiving non-black frames and zero GL errors). Quick menu Home uses a clean 2-column tile grid with larger cartridge/title banner, larger Resume/Close/X, top Screenshot button and refreshed icons. Save state slots fill with the captured frame thumbnail. Native D-pad navigation works across every screen (Library, Settings, Profile, save slots, shaders, all quick-menu pages) with held-repeat suppression; L1/R1 cycle Library → Settings → Profile. Library gains batch select-and-delete with per-item choices for native builds, original .nds files and saves/states, plus a subtle lift/tilt cartridge animation on focus or hover. Optional user-provided BIOS & Firmware toggle added with an in-app notice that Flip Native never ships Nintendo BIOS, firmware or NAND files.
- **v0.1.25 — Sweeping UI, Controller & Appearance Overhaul** — Stronger subtle 3D cartridge lift/tilt with shadow; paged Nintendo DS & 3DS profile icon picker (212 icons from the VGMuseum galleries) opened by tapping the profile picture; controller navigation repaired app-wide with initial focus on every screen/page, A-confirm on Button Mapping rows, per-tab Profile access with L1/R1, focus outline persistence across page transitions, and calmer repeat pacing; on-screen keyboard redesigned with predictable D-pad column tracking and clearer selected-key highlighting; quick-menu header now shows larger cover/title with Resume & Close side by side, a camera icon box matching the X right beside it, smoother animated page transitions, and grid home tiles; Appearance gains theme presets including Ice Blue, Midnight and Aurora, plus High-Contrast Borders and Reduce Motion.
- **v0.1.26 — Bento Category Game Menu & Library Polish** — The per-game menu is now a bento category layout: a slowly spinning 3D cartridge on the left with the primary Play/Build category to its right, two category tiles beneath, then two more beneath those (Native Build, Storage & Saves, Game Config, Launch Options) each opening a clean subpage with Back returning home. Cartridges slightly shrunk with edge padding and focused items now render above neighbours (z-order) so the 3D tilt never tucks behind the cartridge to the right. Direct ROM launch preference now truly skips native builds when the original .nds is available.
- **v0.1.27 — Refined Themes, Check for Updates & Profile Picture Studio** — Added Check for Updates to the About tab in Settings with live status and update sheet; all four themes (Monochrome, Ice Blue, Midnight, Aurora) rebuilt with refined layered palettes and dynamic theme tokens that now follow the active theme everywhere including in-game menus; Appearance shows miniature UI previews in a 2-column preset grid; Profile Picture page redesigned with a live preview card, All/DS/3DS filters, page progress bar, clean 4×4 icon tiles and a current-icon check badge.
- **v0.1.28 — Profile Picture Studio Layout & Emulator Comfort Pack** — Profile Picture page is now a clean two-pane studio: live demo with active/candidate icon and profile name on the left, icon browser on the right with fixed 96dp square tiles (exact 3×32 / 2×48 pixel scaling), 4×3 pages, All/DS/3DS filters and controller focus restored on open. Added Jump Back In recently played shelf with tracking, random-game shuffle button, Recently Played Shelf setting, DS lid-close Sleep Mode toggle with on-screen sleep pill, hold-to-blow MIC pill for touch players, and touch control sizing (Compact/Standard/Large) plus Left-Handed layout.
- **v0.1.29 — Real 3D Spinning Cartridge** — The bento game-menu cartridge is now an actual 3D model rendered on-device with OpenGL ES 3.0 through a TextureView EGL host: authentic DS shell, bevel, thickness, back shell with contacts, gentle lighting and a slow full 360° spin. The front face is replaced at runtime with each game's existing 517×564 cartridge cover (rounded shell silhouette, or a clean generated label for unknown titles), inset inside the 3D bevel so it never floats or clips. Uses the LittleNGVFX template credited in README.
- **v0.1.30 — Clean 3D Cartridge & Refined Game Menu** — 3D cartridge now uses the template's own single shell silhouette with the game label mapped inside its real front window (no overlaid cover, doubled edges or stacked curves), back-face culling for clean side/back views, an expanded label quad tucked under the frame/header (no parallax hairline seam, footer fully visible), neutralised shell header print (no white sliver at near-edge angles), and true 3×3 box-filter supersampled anti-aliasing with mipmapped textures. Game menu refined: compact 38dp Build/Play pill with visible controller focus ring and working A-confirm, cleaner bento tiles, unified copy, tighter spacing, single status chip, tinted emphasis, card-styled config toggles, modal-safe scrim, and hardened EGL/FBO/cover-upload lifecycle.
- **v0.1.31 — Solid One-Piece 3D Cartridge & App-Wide UI Overhaul** — 3D cartridge rebuilt as a watertight, beveled solid body (front cover cap, template back shell, continuous side walls and bevels) so sides are never hollow, missing or stacked. Seven audit subagents informed a broad UI pass: higher-contrast dim text across all palettes, app-wide themed snackbar visible on every screen, library empty/loading/no-match polish with ghost cartridges and controller-focusable CTAs, aligned header rails, animated recent-shelf focus, readable Settings controls and theme cards, flexible profile icon tiles, cleaner Profile caption, 4:3 save-state thumbnails with guided empty state and overwrite labeling, clearer Exit vs Close, Touch control pressed states with larger keys, clearer keyboard selection, and Build Library/dialog focus fixes.
- **v0.1.32 — Precise Stick Navigation, Profile Studio v2 & Focus Polish** — Cartridge spin now always starts front-facing each time the menu opens; Direct ROM toggles update profiles in place without flashing the library; launch shows a clean loading line instead of placeholder cartridges; profile main page redesigned (gradient hero, identity stats, cleaner backup card, hint removed); picture picker grid uses exact fitted square tiles (no overlap/clipping) and L1/R1 page switching; controller focus restores automatically on returning from Profile and modals never leak L1/R1; damped joystick navigation with high arming threshold, neutral-center lock and slower repeat; smoother cartridge springs, animated nav pills and slide-fade tab transitions; dialog/update-sheet polish; visible core branding removed from README/comments.
- **v0.1.33 — Two-Pane Settings, Ember & Orchid Themes, Continue Playing Shelf & Full Polish Swarm** — Settings rebuilt as a permanent left-rail tab layout (focusing a tab switches the right options pane, with search in the rail and crossfade transitions); added Ember and Orchid themes plus OLED Pure Black mode; Jump Back In rebuilt into a cinematic Continue Playing shelf with larger gradient cards, accent glow, cover art, CONTINUE pill and focus lift; in-game quick menu compact layout fits 731×411 with bring-into-view focus; Setup and Floating Game Popup refined for controller-first focus and styling; L1/R1 gated while popups/launch/setup are active.
- **v0.1.34 — Boot Source Transparency** — The game menu now always shows whether a build exists and the quick menu shows whether the active session booted from the NATIVE BUILD package (`game.fnrom`) or the original .nds (DIRECT ROM). Launch logs record the exact boot source and confirm boot; build manifests are labeled as Flip Native Build Packager v2. README now accurately describes the ARM64 JIT core, build packaging and the fact that AOT hints are not yet precompiled native code. Jump Back In now lives inside the cartridge grid itself: the two most recent games are pinned first (with a compact JUMP BACK IN tag), duplicates are removed, no extra shelf height is used, and focus bounds no longer animate with the card lift so left/right navigation never nudges the screen.
- **v0.1.35 — AOT Hint Pipeline Phase 1** — SAF build launches now open the sibling `aot_index.bin` and pass its descriptor into the core; the core parses `FLIPAOT2`, validates hinted addresses/flags against the cartridge's ARM9/ARM7 ranges, registers valid hints, and tracks what share of the cached JIT block set at session exit was hinted, logging the coverage percentage on game exit. This is instrumentation toward a future static recompiler (no precompilation is performed at boot because block compilation traces side effects; no speed claim yet).
- **v0.1.36 — AOT Scanner v3 & Battery Hot-Path Optimizations** — Build-time hint scanning now decodes ARM B/BL/BLX and Thumb-2 BL/BLX correctly, skips the encrypted secure-area prefix of ARM9, and resolves branch-derived ARM/Thumb modes over heuristic prologues (manifest `aotScanner: 3`; FLIPAOT2 format unchanged). Engine hot paths tightened: the TextureView GL host is event-driven and only draws/uploads when a new frame exists (no GPU work while paused), uniform locations are cached, JNI audio copies only valid frames, audio ring uses bitmask wrapping with THREAD_PRIORITY_AUDIO. Still ARM64 JIT execution; no static recompiler claim.
- **v0.1.37 — Optimized ARM64 Core Build & Single-Screen Upload Savings** — Enabled ThinLTO link-time optimization and NDEBUG across the ARM64 C++ core/engine on Android, allowing cross-translation-unit inlining between CPU/GPU/SPU/JIT and the Flip Native layer; single-display roles now upload only the screen texture they draw instead of both screens. No behavioral changes.
- **v0.1.38 — Precision Joystick Navigation & Cleaner Jump Back In Icon** — Rewrote UI navigation so one stick push fires exactly one discrete focus step (0.72 arming threshold held 3 frames), direction stays locked until neutral, releases fire immediately, and holding gives a clean 190 ms pulse repeat (520 ms initial) with 440/160 ms physical D-pad pacing; raw stick/DPAD noise can no longer machine-gun focus. Jump Back In cartridges now show a compact play-icon badge instead of the text ribbon, and the Appearance toggle is renamed Jump Back In Picks.
- **v0.1.39 — Static-Recompiler Phase 3 (Basic-Block CFG) & Performance Lab** — Build-time AOT analysis is now decode-driven: it walks ARM/Thumb CFG from entry/branch seeds, decodes instruction lengths and terminators (including Thumb-2 BL/BLX, MOV/LDR/LDM/POP to PC, SVC/UDF, indirect branches), tracks fallthrough/targets with visited sets and block caps, and writes verified basic-block records as FLIPAOT3 (`aotFormat: 3`, `aotScanner: 4`); the core parses both FLIPAOT3 and legacy FLIPAOT2. Added an in-game Benchmark page: run a 10-second capture, see avg/min/max FPS and frame times live, JIT cached block and hint-coverage stats, then share a plain-text report with device/game/profile info. Execution remains ARM64 JIT; native codegen for the static blocks is the next phase.
- **v0.1.40 — Performance Lab Battery Estimate & Flip Native Scorecard** — Benchmark results now include frame-budget utilization, headroom, missed-frame estimate, a transparent power/battery-life model (power draw in W and estimated hours with selectable 3500/4500/5000 mAh capacity, clearly labeled as a model estimate), a Flip Native 0–100 Scorecard (Smoothness, Stability, Efficiency, AOT Readiness, Overall), a Native Build vs Direct ROM comparison note, and all new fields in the shared report. Phase 4 static-codegen design documented for the next implementation step.
- **v0.1.41 — Performance Lab Baseline Compare, Static Eligibility Profiler (Phase 4a) & Navigation/Benchmark Hardening** — Benchmark page can now save a per-game baseline and shows deltas vs baseline (avg/min FPS, avg frame time, estimated battery life, overall score) with clear-baseline action, included in the share report. Build-time FLIPAOT3 analysis now classifies every basic block against the Phase-4 ARMv4T/Thumb-1 codegen subset and writes staticEligibleBlocks/staticTotalBlocks/staticEligibleBytes manifest stats. Fixed benchmark warmup sampling and focus loss while running, mouse/pointer no longer triggers joystick nav, stick drift no longer blocks physical D-pad, and navigation repeats stop cleanly on focus loss/menu close.
- **v0.1.42 — Static Codegen Readiness Surface & Phase 4b Decoder/Encoder Foundation** — Build manifests now surface staticEligibleBlocks/staticTotalBlocks/staticEligibleBytes into the app; Performance Lab shows a Static codegen stat row and report lines (with explicit 'planned subset, execution still ARM64 JIT' caveat), and the game popup build page shows compact eligibility info. Added StaticAot/ArmDecode (ARMv4T/ARMv5TE/Thumb-1 decode + stage-1 eligibility) and StaticAot/AArch64Emitter (AArch64 encoding primitives) with host tests (452 checks) compiled into the native library; runtime codegen dispatch remains the next step.
- **v0.1.43 — Experimental Hybrid Static Core (Native ARM64 Block Codegen)** — Added StaticAotCodegen (ARM/Thumb pure ALU + branch subset inline AArch64, host-verified on Unicorn: 1539 block executions) and StaticAotRuntime (executable block cache, guest-byte SMC check, mmap W^X toggling, cycle estimate sync) integrated into ARMv5/ARMv4 Execute<JIT> before JIT lookup with automatic JIT fallback for unsupported blocks. New Settings > System & Display > Experimental toggle 'Static Core (Experimental)' (default off). CI now applies the local melonDS core patch file so release builds include the integration. This is a working hybrid static-codegen path for the verified subset, not yet full static recompilation of all DS code.
- **v0.1.44 — Responsive D-pad/Stick Navigation & Dev Context** — Physical D-pad now passes natively to Compose (OS auto-repeat swallowed so one press = one step) instead of synthetic key pulses; analog stick damping retuned for responsiveness (0.55 arm threshold, 2 frames, 340 ms hold delay, 130 ms repeat, 0.42 release). Added docs/FLIP_NATIVE_DEV_CONTEXT.md with full build/release/git-core-patch/static-recompiler context for Kanban workers.
- **v0.1.45 — Static Core Native Memory Codegen (Phase 5)** — The experimental Static Core now emits ARM64 for conservative ARM/Thumb LDR/STR byte/halfword/word forms, pre/post-index writeback, literal loads, LDM/STM and PUSH/POP. Every access uses a stable runtime trampoline into the real ARM data bus (including MMIO side effects, sequential transfers, interpreter-matching cycle hooks and ARM unaligned-word rotation); unsupported or PC-loading forms remain on JIT fallback. Added committed Unicorn helper-ABI coverage and dynamic static-memory diagnostics. On-device behavior remains unverified.
- **v0.1.46 — Signing Security Fix & Static Core Memory Codegen Polish** — Removed the exposed signing keystore and hard-coded password fallback from the repository; local builds read ~/.flipnative-signing/signing.properties and CI uses GitHub Actions secrets with a rotated key (existing installs need one uninstall/reinstall). Fixed joystick arming off-by-one (now steps after exactly 2 deflected frames), corrected docs submodule patch path, and clarified Performance Lab/README hybrid-static status.
- **v0.1.50 — Static Recompiler Phase 8 (Full SMC Invalidation, Page-Generation Code Cache, JIT Cache Interop & Cache Limits)** — Replaced the per-execution raw guest-byte comparison with a page-generation cache (`StaticAotCache.h/.cpp`): every cached block/negative entry records the generation of the logical 4 KiB code pages it was compiled from, and any guest write, DMA/overlay load, CP15 TCM write or JIT cache invalidation bumps the touched pages' generations and drops dependent entries, so self-modifying code, code copied from ROM to RAM and overlay loads into MainRAM/SharedWRAM/ITCM are recompiled before the next execution with no per-run byte compare. Cache keys now include CPU, ARM/Thumb mode, executable region class, localized physical offset (SharedWRAM/NWRAM slot and remap identity) and guest virtual address (mirror aliases). Guest PCs are validated against the core's executable regions and mirrors first; non-executable regions (DTCM, IO), wrong-CPU mirrors and unmapped/empty code return false and fall back to the JIT unchanged. Core hooks in `ARMJIT::CheckAndInvalidate`, `InvalidateByAddr`, `CheckAndInvalidateITCM/WVRAM`, `ResetBlockCache`, `MapAtAddress`, `CompileBlock` and a new `ReconcileCodeProtection` keep static blocks coherent with JIT invalidation and keep JIT fastmem write protection enabled on pages holding static blocks (so fastmem slow-path writes reach the same invalidation path). The cache is bounded by block count, executable bytes and miss count with LRU eviction, and entries own their executable payload through shared_ptr so a helper-triggered DMA/IRQ invalidation or eviction never unmaps a block while it is executing; cache locks are never held across core calls. Added a host-testable cache module with a 19-test suite (key identity, page-generation invalidation, spanning pages, pin transitions, miss expiry, LRU/byte-budget eviction, deferred payload release, region/global flush); existing host suites still pass (1,539 + 16,596 + 10-cycle runs). No on-device validation was performed for this release.
- **v0.1.49 — Static Recompiler Phase 7 (Cycle-Accurate Timing, IRQ/Halt Checkpoints, MMIO & Data-Abort Safety)** — Replaced the coarse `InstrCount * CodeCycles` estimate with per-instruction cycle accounting that calls the melonDS core's real `AddCycles_C` / `AddCycles_CI` / `AddCycles_CDI` / `AddCycles_CD` methods for both ARM9 (live `RegionCodeCycles`, ITCM and cached-memory rules) and ARM7 (`ARM7MemTimings`, including per-operand multiply cycle counts and region-dependent load/store overlap), with pure timing helpers shared between the runtime and host tests. Added intra-block checkpoints after every instruction plus a block-boundary checkpoint so pending unmasked IRQ, Halted and IdleLoop state exits to ARM.cpp's shared post-block StopExecution handling exactly like the JIT path. Data-bus helpers now pass the instruction pipeline PC, sync exception state on ARM9 data aborts, and abort the block cleanly before load/writeback/cycle completion; SWI/MRS/MSR/MRC/MCR/branches route through the runtime special helper with corrected melonDS exception LR values (`R15 - 4` ARM / `R15 - 2` Thumb) and real `JumpTo` pipeline-refill cycles/region updates. Added host Unicorn cycle/checkpoint/abort suite (10 tests); existing suites updated to the new helper ABI (1,539 core + 16,596 differential/helper runs + memory ABI). The runtime helper is compiled for Android in the NDK build and host-verified through a documented Python model plus shared C++ timing helpers; no on-device validation was performed and static blocks still do not synthesize the JIT's idle-loop fast-forward hint.
- **v0.1.48 — Static Recompiler Phase 6 (Conditional ALU, Shifts, Multiplies, Thumb-1 Coverage, SVC/CP15 Helpers)** — The experimental Static Core now emits native ARM64 for predicated ARM data-processing instructions across all 16 condition codes and for register operands shifted by immediate or register (LSL/LSR/ASR/ROR/RRX with exact shifter-carry semantics through a runtime shift helper), MUL/MLA and UMULL/UMLAL/SMULL/SMLAL (with ARM9/ARM7 carry-model differences), non-S ALU writes to PC, and Thumb-1 shifts, NEG, MUL, ADR, ADD Rd,SP, high-register ops, PC-writing MOV/ADD, PUSH/POP with LR/PC (interworking per core), BL/BLX 32-bit pairs and conditional branches. SVC, MRS/MSR (flags fields) and CP15 MRC/MCR execute through a runtime special helper that mirrors the melonDS interpreter paths; control-field PSR writes, other Thumb-2 encodings, PC-loading transfers and unsupported coprocessor forms still reject the whole block to the JIT. Host verification now runs 1,539 legacy block executions plus 16,596 Phase 6 differential/helper-ABI executions on Unicorn against an ARM reference. No on-device validation was performed for this release.
- **v0.1.47 — CI Core Patch Verification & Build Integrity Checks** — CI now verifies the committed local core patch applies cleanly to the pristine pinned core submodule commit before building, asserts the Static Core integration hooks are present after patching, and fails early with a clear error/regeneration instruction if the patch is stale or truncated. Added `scripts/verify_core_patch.sh` (clean-tree `git apply --cached --check` via temporary index, hook assertion, and local dirty-submodule-matches-patch guard) and `scripts/verify_toolchain.sh` (SDK/NDK/CMake/Gradle version consistency plus `flip-native.<version>.apk` release asset naming check). Toolchain versions are declared once in the workflow, CI verifies the built APK version with aapt2 before upload/release, and docs/README now document patch regeneration, local submodule dirty-state expectations, and exact build requirements. No on-device behavior changed in this release.
- **Single Build in Your Chosen Builds Folder** — When a Builds folder is selected in Settings, native compilation streams `game.fnrom`, `aot_index.bin` and `build_manifest.json` directly into that folder only (one build, no duplicate in app storage), the library discovers builds from that folder, and games launch straight from its payload via a SAF file descriptor (no cache copy). App storage is used only as a fallback if the selected folder is unavailable.
- **OLED-black Game Canvas** — Every single-screen layout (Stacked, Side-by-Side, Hybrid, Book, Single Focus) renders over pure `#000000` OLED black, including dual-screen Presentation displays.
- **Controller-Friendly In-Game Menu** — The quick menu is fully navigable with D-pad/stick and A/B, opens on the first save slot, and features four clean Save State slots with live SAVED/EMPTY status at the top, inline save/load feedback, Resume on the left and equal-size Exit Game right beside it, and clear Mic Blow / Close Lid explanations.
- **Fast Forward Hold or Toggle** — App-wide setting in Settings → Controller & Input: hold the bound button to fast-forward (default) or press to toggle on/off.
- **Refined Controls & QoL** — Instant **Swap Screens** button & remappable gamepad hotkey, **Cycle Layout**, **Fast Forward**, **Mic Blow**, **DS Lid Close/Open**, **Quick Save/Load**, and auto-hiding touch controls that disappear when a controller is recognized.
- **Per-Game & Pre-Compiled Shader Profiles** — Ships with **46 tuned game profiles** and **9 GLSL ES 3.00 shaders** (`native_sharp`, `oled_crisp`, `hd_3d_clean`, `lcd_grid`, `crt_handheld`, plus RetroArch-inspired `sharp_lcd`, `crt_geom`, `lcd_dotmatrix`, and `crt_arcade`) tuned for OLED/LCD handhelds and smart battery pacing.
- **1:1 DS Cartridge Scans** — All 46 profiled games use authentic Nintendo DS cartridge front scans (LaunchBox Games Database community "Cart - Front" collection) with the real plastic shell, NINTENDO DS header, full cover art, ESRB rating badge, red Nintendo logo, gold Official Nintendo Seal, and printed NTR/TWL region code exactly as on the physical card, at exact 517×564 proportions across the library, popup, build library and launch screens. Games without a bundled scan fall back to the DS shell with a clean `NO COVER` label; optional overrides load from `files/covers/<GAME_CODE>.png`.
- **Continuous Focus Swirl** — One app-wide animation clock drives the duo-tone swirl and breathing outline across cartridges, buttons, toggles, and menus. The outline draws outside the clip with a persistent base and comet highlight, so it stays visible even on selected white/black pills in light and dark themes; switching tabs moves focus and the outline to the tab you switched to, and the animation never resets while navigating.
- **Instant Direct Launch** — Games with a native build, per-game Direct Launch, or app-wide Always Launch Directly boot straight from the library without the popup. Press **Y** on a controller or long-press a cover whenever you want the game menu.
- **Custom On-Screen Keyboard** — Search and DS system name editing use a clean floating Compose keyboard with a live search box and matching-game preview above the keys. No system keyboard, fully usable in immersive fullscreen.
- **Build a Library** — Multi-select supported games and compile native builds in one queue, with a global Keep/Delete choice for original `.nds` files plus per-game overrides, live per-game progress, and a completion summary.
- **Controller Recognition & Button Mapping** — Flip Native recognizes connected controllers and handhelds and hides the on-screen pad automatically. A dedicated Button Mapping page remaps every in-game hotkey to any controller button, with instant swap on conflicts and a RESET CONTROLS button always available in the header.
- **Auto Update Prompt** — When a newer release is detected, Flip Native presents the download & install prompt automatically at launch instead of hiding it behind an UPDATE badge or Settings button.
- **Built-in Diagnostics & Log Sharing** — One-tap **Copy** or **Share Logs** (Android Share Sheet `.txt` report) combining app and native C++ core logs whenever something goes wrong.

---

## Two Ways to Play

| Mode | How it works | Best for |
|---|---|---|
| **Direct Play** | Tap any `.nds` game in your library to boot immediately using its tuned per-game profile & pre-compiled shader pipeline. | Fast pick-up-and-play without creating extra folders. |
| **Native Build** | Packs a verified `.fnrom` + AOT hint index + manifest into `Builds/<Clean Game Name>/` and optionally deletes the source `.nds`. Boots from `game.fnrom` when Direct ROM is off. | Organized permanent library with clean game-name folders and zero duplicate files. Normal execution is ARM64 JIT; the default-off Static Core runs only its verified subset with JIT fallback. |

---

## Dual-Screen & Controls

- **Dual-Screen Handhelds**: Flip Native automatically detects secondary displays via Android `DisplayManager` + `Presentation`. Top screen renders on Display 0 and Bottom touch screen renders on Display 1 with native stylus touch — press **Swap Screens (`R2`)** to flip displays anytime.
- **Single-Screen Handhelds & Phones**: Switch seamlessly between Stacked, Side-by-Side, Hybrid Top, Hybrid Bottom, and Single Screen Focus with **`L2`**, and swap screens instantly with **`R2`**.
- **Default Handheld Hotkeys**:
  - `R2` — Swap Screens
  - `L2` — Cycle Screen Layout
  - `R3` — Toggle Fast Forward
  - `L3` — Hold to Blow Microphone
  - `Home / Mode` — Open In-Game Quick Menu

---

## DSi Support

- **Nintendo DS & DSi-Enhanced `.nds` titles** (such as *Pokémon Black 2*, *White*, *White 2*, *Pokémon Conquest*, and *Mario vs. Donkey Kong: Mini-Land Mayhem!*) boot **out of the box** using built-in FreeBIOS — no BIOS dumps required.
- Full **DSi Mode** (134 MHz ARM9 clock, extra RAM, and DSiWare support) is supported when user-dumped DSi BIOS, firmware, and NAND files are provided.

---

## Supported Games

<!-- FLIPNATIVE begin: Supported games table generated from profiles/games.tsv -->

Flip Native **0.1.50-alpha** ships with **46 tuned per-game & shader profiles** ready for Direct Play or Native Build compilation.

| Game | Game Code | System | Shader Profile | Default Layout | Battery Profile | Status |
|---|---|---|---|---|---|---|
| Advance Wars - Days of Ruin | `YW2E` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Advance Wars - Dual Strike | `AWRE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Adventure Time - Hey Ice King! Why'd You Steal Our Garbage!! | `TATE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Animal Crossing - Wild World | `ADME` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Chrono Trigger | `YQUE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Elite Beat Agents | `AOSE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Final Fantasy III | `AFFE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Final Fantasy IV | `YF4E` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Final Fantasy Tactics A2 - Grimoire of the Rift | `A6FE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Mario & Luigi - Bowser's Inside Story | `CLJE` | DS | `native_sharp` | `hybrid_top` | `battery_smart` | Profiled |
| Mario & Luigi - Partners in Time | `ARME` | DS | `native_sharp` | `hybrid_top` | `battery_smart` | Profiled |
| Mario & Sonic at the Olympic Winter Games | `COLE` | DS | `hd_3d_clean` | `stacked` | `balanced_perf` | Profiled |
| Mario Hoops 3 on 3 | `AB3E` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Mario Kart DS | `AMCE` | DS | `hd_3d_clean` | `hybrid_top` | `balanced_perf` | Profiled |
| Mario Party DS | `A8TE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Mario vs. Donkey Kong - Mini-Land Mayhem! | `V2GE` | DSi-Enhanced | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Mario vs. Donkey Kong 2 - March of the Minis | `AMQE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Marvel Super Hero Squad | `BMUE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Mega Man Zero Collection | `B6ZE` | DS | `native_sharp` | `hybrid_top` | `battery_smart` | Profiled |
| Metal Slug 7 | `YM7E` | DS | `native_sharp` | `hybrid_top` | `battery_smart` | Profiled |
| Metroid Prime - Hunters | `AMHE` | DS | `hd_3d_clean` | `hybrid_top` | `balanced_perf` | Profiled |
| New Super Mario Bros. | `A2DE` | DS | `hd_3d_clean` | `hybrid_top` | `battery_smart` | Profiled |
| Nicktoons - Attack of the Toybots | `YAYE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Nicktoons Unite! | `ANUE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Nine Hours, Nine Persons, Nine Doors | `BSKE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Ninja Gaiden - Dragon Sword | `YNGE` | DS | `hd_3d_clean` | `book_vertical` | `balanced_perf` | Profiled |
| Plants vs. Zombies | `BWBE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Pokemon - Black Version 2 | `IREO` | DSi-Enhanced | `hd_3d_clean` | `stacked` | `balanced_perf` | Profiled |
| Pokemon - Diamond Version | `ADAE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - HeartGold Version | `IPKE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - Pearl Version | `APAE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - Platinum Version | `CPUE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - SoulSilver Version | `IPGE` | DS | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - White Version | `IRAO` | DSi-Enhanced | `hd_3d_clean` | `stacked` | `battery_smart` | Profiled |
| Pokemon - White Version 2 | `IRDO` | DSi-Enhanced | `hd_3d_clean` | `stacked` | `balanced_perf` | Profiled |
| Pokemon Conquest | `VPYT` | DSi-Enhanced | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Dash | `APDE` | DS | `oled_crisp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Mystery Dungeon - Blue Rescue Team | `APHE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Mystery Dungeon - Explorers of Darkness | `YFYE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Mystery Dungeon - Explorers of Sky | `C2SE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Mystery Dungeon - Explorers of Time | `YFTE` | DS | `native_sharp` | `stacked` | `battery_smart` | Profiled |
| Pokemon Ranger - Guardian Signs | `B3RE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Pokemon Ranger - Shadows of Almia | `YP2E` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Pokemon Ranger | `ARGE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| Pokemon Trozei! | `APTE` | DS | `oled_crisp` | `hybrid_bottom` | `battery_smart` | Profiled |
| The World Ends with You | `AWLE` | DS | `oled_crisp` | `stacked` | `battery_smart` | Profiled |

<!-- FLIPNATIVE end -->

---

## Roadmap

| Milestone | Version | Target Highlights |
|---|---|---|
| **Alpha** *(Current)* | `0.1.0-alpha` – `0.49` | ARM64 JIT DS/DSi core, Direct Play + Native Build compiler, Dual-Screen `Presentation`, Swap Screens, 46 tuned per-game & shader profiles, Log Sharing. |
| **Beta** | `0.50` – `0.98` | Vulkan renderer backend, hardware 2x–4x 3D upscaling, full DSi NAND/DSiWare manager, expanded community game profile catalog, custom per-button touch layout editor. |
| **Official Release** | `0.99` – `1.00` | Production stability, complete DS/DSi compatibility, and modular **Nintendo 3DS** core integration. |

---

## Building from Source

```bash
git clone --recursive https://github.com/1738cordless/Flip-Native.git
cd Flip-Native
bash scripts/verify_core_patch.sh
(cd android/app/src/main/cpp/third_party/melonDS && git apply ../../patches/melonDS-flipnative.patch)
cd android
gradle :app:assembleDebug
```

Requirements: JDK 17, Android SDK 35 (compile/target SDK 35, build-tools 35.0.0), Android NDK 28.2.13676358, CMake 3.22.1, Gradle 8.14.3. The local core submodule patch must be applied before building; `scripts/verify_core_patch.sh` verifies it against the pinned submodule commit and `scripts/verify_toolchain.sh` checks toolchain/release-naming consistency (see [docs/FLIP_NATIVE_DEV_CONTEXT.md](docs/FLIP_NATIVE_DEV_CONTEXT.md) for patch regeneration after editing the core).

---

## Credits & License

- Built on an open-source C++ Nintendo DS emulation core (GPL-3.0) with Flip Native's own ARM64 JIT integration, build compiler, shell, renderer and UI.
- Built around clean, profile-driven workflows and a console-like library experience.
- Licensed under **GPL-3.0-or-later**. See [LICENSE](LICENSE).

> Profile icons: Nintendo DS and 3DS home-screen icon sprites from VGMuseum's icon galleries (extracted by DanTheMan827).

> 3D cartridge: DS cartridge design/textures inspired by the LittleNGVFX template by @littlengvfx, rebuilt as a watertight beveled solid and rendered with a custom OpenGL ES 3.0 TextureView renderer; the front face uses Flip Native's own 517×564 cartridge covers and the back uses the template back texture.
