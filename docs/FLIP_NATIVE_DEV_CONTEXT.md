# Flip Native — Development Context

## Project
- Repo: `D:/AI VIBE APP BUILDS/Flip Native` (`github.com/1738cordless/Flip-Native`), branch `main`.
- Pure Nintendo DS & DSi emulator built with Android Jetpack Compose + a vendored C++ emulation core (`android/app/src/main/cpp/third_party/melonDS`) with ARM64/x86_64 JIT + ThinLTO.
- All experimental StaticAot recompiler code and `.fnrom` native build packager code have been removed.
- Conventions: Do not put upstream core branding ("melonDS") or other emulator names in user-facing UI strings or `README.md`. Never ship Nintendo BIOS/firmware/NAND files; app supports user-provided dumps only.

## Local Build Environment (D-Drive Toolchain — No C: Writes)
- JDK 17: `D:\Orginized\MintAndroidSDK\jdk`
- Android SDK: `D:\Orginized\MintAndroidSDK\sdk` (`aapt2` at `build-tools/35.0.0/aapt2.exe`)
- Gradle user home: `D:\Orginized\MintAndroidSDK\.gradle`
- Android user home: `D:\Orginized\MintAndroidSDK\.android`
- Gradle 8.14.3 binary: `D:\Orginized\MintAndroidSDK\.gradle\wrapper\dists\gradle-8.14.3-bin\cv11ve7ro1n3o1j4so8xd9n66\gradle.bat`
- Output APK: `android/app/build/outputs/apk/debug/flip-native.<version>.apk`

## Core Submodule Patch
`android/app/src/main/cpp/third_party/melonDS` is an upstream-pinned git submodule. The ONLY local modification is the Android ashmem/fastmem mapping compatibility fix in `src/ARMJIT_Memory.cpp`, saved in `android/app/src/main/cpp/patches/melonDS-flipnative.patch`.
- Never stage or commit the submodule pointer bump; commit only the patch file in the parent repo.
- Regenerate & verify after core edits:
  ```bash
  SUB=android/app/src/main/cpp/third_party/melonDS
  git -C "$SUB" diff HEAD --no-color > android/app/src/main/cpp/patches/melonDS-flipnative.patch
  bash scripts/verify_core_patch.sh
  bash scripts/verify_toolchain.sh
  ```

## Architecture Highlights
- **C++ Core & JNI (`android/app/src/main/cpp/`)**:
  - `FlipCoreEngine.{h,cpp}`: Pure DS/DSi emulator engine (SAF FD + local path ROM loading, JIT options, Threaded 3D, 5 audio interpolation modes, bit depth, in-memory save states for Rewind, DS firmware customization, RTC offset, Slot-2 GBA addons incl. Rumble Pak pulse polling, optional user DS/DSi BIOS/Firmware/NAND).
  - `PlatformAndroid.cpp`: Android log bridge, mic PCM ring buffer with configurable gain, Rumble Pak hook into `FlipCoreEngine`.
  - `FlipNativeJNI.cpp`: Clean 1:1 JNI bridge matched by `FlipNativeBridge.kt`.
  - `NdsRomAnalyzer.{h,cpp}`: Lightweight ROM header & 32×32 banner icon parser only.
- **3D Cartridges & Artwork (`ui/components/Cartridge3D.kt`, `DsCartridge.kt`, `ArtworkManager.kt`, `GameLoadingOverlay.kt`)**:
  - `Cartridge3D.kt`: Loads the baked FNC2 sculpted 3D Nintendo DS/DSi mesh (`assets/cart3d/cart_model.bin`, baked via `scripts/bake_cart3d_model.ps1` with upright `front_shell.png` & `back.png` and inverse-transpose normals — 1,361 triangles including 18 real 3D rear contact-pin guard fins over metallic gold PCB contacts & clearcoat `NINTENDO DS™` header), Cook-Torrance PBR GLES 3.0 shader, transparent EGL + 3×3 SSAA, touch-drag 360° inspection.
  - `FloatingGamePopup.kt`: Clean bloom-free Per-Game Profile displaying interactive 3D cartridge.
  - `ArtworkManager.kt`: GameTDB 4-char code cover scraper + disk/memory cache + 3-pass separable Gaussian blur + dominant accent color extraction.
  - `GameLoadingOverlay.kt`: Full-bleed blurred game background + editorial metadata + bottom-right transparent 360° spinning 3D DS cartridge.
- **In-Game Popup Menu & Settings (`PlayScreen.kt`, `SettingsScreen.kt`, `ProfileEditorScreen.kt`, `ControllerMappingScreen.kt`)**:
  - Controller-first full-screen translucent in-game menu with Quick Save/Load, 10 visual save slots, Rewind, 7 layouts, 13 shaders, named Action Replay cheats, Audio/Mic, per-game & global settings overlays, Fast Forward/Slow Motion, Lid Sleep, Reset/Exit confirmations, and controller hints footer.
