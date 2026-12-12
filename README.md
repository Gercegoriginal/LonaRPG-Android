# LonaRPG Android (Native mkxp-z Port)

**English** | [Русский](README_RU.md)

A native, high-performance Android port of **LonaRPG** (RPG Maker VX Ace) built on top of **mkxp-z**. Designed as a stable, zero-overhead alternative to wrapper/emulator solutions like JoiPlay, delivering smooth **60 FPS** gameplay, native save thumbnails, and an ergonomic mobile-first touch interface.

> **Disclaimer:** This repository contains only the Android engine wrapper, runtime patches, and touch UI. No copyrighted game assets are included — you must provide your own copy of LonaRPG.

---

## Is This a Full Native Port?

**Yes.** Unlike JoiPlay or PC emulators that translate instructions or wrap Windows runtimes with heavy overhead, this project runs the game engine **natively on Android**:
* **Engine Core:** Compiled C++ **mkxp-z** using **SDL2** and hardware-accelerated **OpenGL ES** rendering.
* **Scripting Runtime:** Embedded native **Ruby** interpreter executing RGSS3 scripts directly on ARM64 without emulation layers.
* **Runtime Patching:** Non-invasive Ruby hooks (`lona_patch.rb`) loaded at startup to bypass Windows-only dependencies (DLLs/Win32API) while keeping original game files untouched.

---

## Key Features

* **Stable 60 FPS Performance:** Direct OpenGL ES rendering with minimal CPU overhead and zero artificial frame-pacing stutters.
* **Custom Mobile Touch Overlay:**
  * Dark & Gold vector-rendered controls with custom icons for every action (`Z`, `X`, `SHIFT`, `CTRL`, `ALT`, `A`, `S`, `D`, `Q`, `W`).
  * **Movable Skill Folder:** A dedicated folder button that expands/collapses a secondary skill bar (`F`, `E`, `R`, `SPACE`) so all 9 skill slots stay accessible without cluttering the screen.
  * **Full Layout Editor:** Drag, resize, and adjust button opacity down to **10%** (with proportional alpha scaling).
  * Switchable Analog Stick and styled D-Pad modes.
* **Native Save System & Thumbnails:** Generates and displays real PNG save previews inside the in-game Save/Load menu without crashing.
* **Localized Settings Menu:** Translates previously unlocalized internal engine/INI keys (`GamePlay`, `GameOptions`, `CACHE`, `Screen Size`, etc.) into Russian and English on the fly.
* **Mod Crash Protection:** Safely catches exceptions during mod script loading so a broken mod won't crash the entire app on boot.

---

## Under the Hood: Technical Fixes & Workarounds

Porting LonaRPG (which relies heavily on Windows-specific RGSS3 hacks) to Android required several targeted solutions:

1. **Zero-Lag Hook Architecture (`Module#prepend`):**
   * *Problem:* Global `TracePoint` hooks on `eval` or `:end` caused severe menu input lag and `FrozenError (can't modify frozen NilClass)` crashes during dynamic script loading, while overriding `Kernel#eval` broke `FileGetter` context visibility.
   * *Solution:* Replaced `TracePoint` with lightweight `Module#prepend` hooks attached via `rgss_main` and `Graphics.singleton_class` (surviving downstream overrides by `4000_Mouse_Support.rb` and `60_FullScreenPlus.rb`). Hooks self-deactivate once applied — **0 FPS impact**.

2. **Native PNG Save Previews & PhysFS Cache Sync:**
   * *Problem:* LonaRPG uses Windows-only DLL calls (`Bitmap#export` / `Win32API`) to save `UserData/SaveXX.png`. On Android, either the file wasn't created, or `mkxp-z`'s PhysFS virtual filesystem cache didn't see newly written files on disk, causing `No such file or directory - UserData/SaveXX.png` crashes on subsequent saves.
   * *Solution:* Implemented a pure-Ruby/Zlib PNG encoder (`LonaPngWriter`) using `SceneManager.background_bitmap` / `Graphics.snap_to_bitmap`, followed by `System.reload_cache` to sync PhysFS. Added a fail-safe `Cache.savefile_bitmap` fallback to `SaveNotFound.png` for imported saves without thumbnails.

3. **Settings Menu Localization:**
   * *Problem:* Internal options in `122_Scene_TitleOption.rb` are hardcoded strings passed to the parent `OptionMenu#buildOptions` (`118_OptionMenu.rb`).
   * *Solution:* Prepended `OptionMenu#buildOptions` to dynamically translate labels based on `$lang` / `$LonaINI` without modifying original game scripts.

---

## Roadmap

- [x] **Phase 1 — Core Stability & UI:** Native `mkxp-z` build, zero-lag runtime hooks, native PNG save previews, movable Skill Folder (`F/E/R/SP`), 10% opacity support, full Russian settings localization.
- [ ] **Phase 2 — Mod & Save Manager:** Universal mod installer (`.zip` / `.7z` / `.rar`) with dependency validation, plus smart Save Import/Export supporting both raw `.rvdata2` files and archives.
