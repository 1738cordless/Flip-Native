<div align="center">

<h1>Flip Native</h1>

<p>
  <strong>Console-grade Nintendo DS &amp; DSi emulator for Android dual-screen &amp; single-screen handhelds.</strong>
</p>

<p>
  <img alt="Release" src="https://img.shields.io/badge/release-0.1.54--alpha-FFFFFF?style=for-the-badge">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android%208.0%2B%20(ARM64%20%7C%20x86__64)-34D399?style=for-the-badge">
  <img alt="Systems" src="https://img.shields.io/badge/systems-Nintendo%20DS%20%7C%20DSi-818CF8?style=for-the-badge">
  <img alt="License" src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue?style=for-the-badge">
</p>

</div>

> [!NOTE]
> **Flip Native** is an open-source Nintendo DS & DSi emulator for Android. It is not affiliated with Nintendo. You must supply your own legally dumped `.nds`, `.dsi`, `.srl`, `.ids`, or `.zip` game files. Flip Native never ships Nintendo BIOS, firmware, or NAND files.

---

## What It Is

**Flip Native** is a dedicated, controller-first Nintendo DS and DSi emulator engineered for **full game compatibility, authentic physical DS cartridge presentation, dual-screen handhelds, and ultra-responsive UI**.

Every Nintendo DS and DSi-Enhanced game boots immediately out of the box using built-in FreeBIOS with an ARM64/x86_64 JIT core, threaded 3D software rendering, 13 real-time GLSL ES 3.00 shaders, automatic high-resolution DS box art scraping, and an interactive 3D cartridge showcase.

---

## Key Features

- **Full Nintendo DS & DSi Compatibility** — Plays `.nds`, `.dsi`, `.srl`, `.ids`, and zipped `.zip` DS ROMs straight from your games folder with recursive subfolder scanning and zero per-game lockouts.
- **Authentic 2D & Interactive 3D DS Cartridges** — Sculpted 3D Nintendo DS/DSi cartridge renderer (OpenGL ES 3.0 with 3×3 SSAA, Cook-Torrance PBR lighting, physical 3D front bezel cutout, embossed clearcoat `NINTENDO DS™` header, 18 real 3D recessed rear contact-pin guard fins over gleaming metallic gold PCB contacts, DS charcoal vs. DSi obsidian shell shading, and transparent compositing with zero background bloom). Drag to inspect 360° in any game's profile.
- **Automatic Box Art & Cinematic Blurred Loading Screen** — Automatically scrapes official Nintendo DS cover art by 4-character ROM game code to dress cartridges without bundled scans and drive the launch screen: full-bleed blurred game artwork with slow atmospheric motion, dynamic color accents, editorial title metadata, and that game's 3D DS cartridge spinning 360° in the bottom-right while loading.
- **Controller-First In-Game Popup Menu** — Full-screen dark translucent overlay navigable with D-pad/stick and A/B:
  - Quick-action strip (**Resume**, **Quick Save**, **Quick Load**, **Rewind**, **Screenshot**)
  - Visual **10-slot Save State gallery** (Quick Save, Auto-Save, Slots 1–8) with 4:3 thumbnails, timestamps, overwrite/load confirmations, and ZIP export/import
  - **Rolling Rewind** (~1.5s step-back ring buffer)
  - **7 Screen Layouts** (Stacked, Side-by-Side, Hybrid Top, Hybrid Touch, Top Only, Bottom Only, true rotated Book Mode) + live Screen Gap & Hybrid Ratio sliders + instant **Swap Screens**
  - **13 GLSL ES 3.00 Shaders** (including authentic DS LCD Color Matrix, Scale2x EPX, OLED Crisp, CRT Handheld/Geom/Arcade, LCD Grid/Dot Matrix) + Sharp/Linear/Nearest filtering + Integer Scaling + Frameskip + Threaded 3D
  - **Named Action Replay Cheat Manager** with individual code toggles, inline controller keyboard entry, and `.txt`/`.cht` import
  - Instant toggles for **Fast Forward** (2×–8×/Max, Hold or Toggle), **Slow Motion** (0.5×), **Close/Open DS Lid** (sleep puzzles), and **Touch Controls**
  - Direct in-game access to **Per-Game Settings** (`CUSTOM`/`GLOBAL` badge) and **Global Settings**, plus safe confirm prompts for **Reset** and **Exit**
- **Comprehensive Emulator Settings (11 Categories + Search)** — Appearance (6 themes + OLED Pure Black + grid density), Video & Shaders, Screens & Layout (orientation lock + dual-display modes), Touch Controls (Dark Glass / Frosted Light / Minimal Outline, opacity, scale, left-handed), Physical Controller (11 remappable hotkeys, global & per-game DS button remapping, right-stick virtual stylus pointer / D-pad mirror, analog L2/R2 triggers, Rumble Pak device vibration), Audio & Microphone (5 interpolation modes including SNES Gaussian, 10-bit/16-bit bit depth, latency tuning, blow/device mic + gain), DS/DSi System & Firmware (nickname, 16 DS favorite colors, language, birthday, greeting, Slot-2 RAM/Rumble/Solar/Motion addons, custom RTC, optional user-dumped DS/DSi BIOS/Firmware/NAND importer), Saves & States (external SAF `.sav` mirroring, periodic autosave, autoload, rewind), Library & Artwork, Emulation Core (JIT tuning), and User Profile & Portable Backups.
- **Dual-Screen Handheld Ready** — Automatic Android `Presentation` secondary display support (Dual-Screen DS, Mirror/Clone, Top Only, Bottom Only, Disabled) with native stylus touch.

---

## Default Controller Controls

- **DS Controls**: Standard handheld face buttons, D-pad, L/R shoulders, Start/Select (all remappable globally and per-game)
- **Right Analog Stick**: Virtual stylus pointer on the DS touch screen (`R3` taps) or D-pad mirror
- **Default Hotkeys**:
  - `R2` — Swap Screens
  - `L2` — Cycle Screen Layout
  - `R3` — Fast Forward (Toggle or Hold)
  - `L3` — Hold to Blow Microphone
  - `Home / Mode` — Open In-Game Menu
  - *(Optional bindings for Quick Save, Quick Load, Rewind, Close Lid, Screenshot, Toggle Touch in Settings → Controller)*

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

Requirements: JDK 17, Android SDK 35 (compile/target SDK 35, build-tools 35.0.0), Android NDK 28.2.13676358, CMake 3.22.1, Gradle 8.14.3. Run `scripts/verify_toolchain.sh` and `scripts/verify_core_patch.sh` to validate toolchain and core patch integrity.

---

## Credits & License

- Built on an open-source C++ Nintendo DS emulation core (GPL-3.0) with Flip Native's Android shell, OpenGL ES 3.0 screen & 3D cartridge renderers, audio/input engines, and Jetpack Compose handheld UI.
- Licensed under **GPL-3.0-or-later**. See [LICENSE](LICENSE).

> Profile icons: Nintendo DS and 3DS home-screen icon sprites from VGMuseum's icon galleries (extracted by DanTheMan827).

> 3D cartridge: DS cartridge back shell inspired by the LittleNGVFX template by @littlengvfx, rebuilt in Flip Native as a watertight procedural beveled solid rendered with a custom OpenGL ES 3.0 TextureView renderer.
