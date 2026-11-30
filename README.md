# FBNeo-Android

The FBNeo (FinalBurn Neo) libretro core, built by GitHub Actions for RetroArch on Android, plus a ready-made touch setup.

- Target: Android 7.0+ (API 24), 64-bit (arm64-v8a)
- Core is built from https://github.com/libretro/FBNeo with -O3
- Each release contains:
  - `RetroArch-arm64.apk`: the official, unmodified latest stable RetroArch (AArch64)
  - `FBNeo-Setup.zip`: the core, default config, MAME-style icon overlay (landscape) and cheats
  - `fbneo_libretro_android.so`: the core on its own

## Install

1. Install `RetroArch-arm64.apk`. If you already have RetroArch (AArch64) from the official site, you can keep it. If installing fails because of a different signature (for example a Play Store copy), back up your saves, uninstall it, then install again.
2. Open RetroArch once, allow storage access, then close it.
3. Extract `FBNeo-Setup.zip` to the **root of internal storage**, so that its `RetroArch` folder merges with `/sdcard/RetroArch`.
4. In RetroArch: **Main Menu > Load Core > Install or Restore a Core**, then pick `fbneo_libretro_android.so`.
   If the list is empty, check that **Settings > Directory > Downloads** is `/storage/emulated/0/RetroArch/downloads`.
5. Optional (touch overlay and tuned settings): **Main Menu > Configuration File > Load Configuration**, then pick `RetroArch/fbneo.cfg`. Do this on a fresh install: settings not listed in the file fall back to defaults.
6. **Load Content** and pick your game zip. ROMs are not included, and their set version must match the current FBNeo.

Cheats are in `RetroArch/cheats/FBNeo - Arcade Games` (**Quick Menu > Cheats > Load Cheat File**).
