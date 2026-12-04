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

## Fbneo app (own frontend, in development)

`android/` is a standalone Android app named **Fbneo** that runs the FBNeo core without RetroArch. Android 7.0+, 64-bit.

- Put ROMs in `/sdcard/Fbneo/roms` (or choose another folder in the app). BIOS files such as `neogeo.zip` go next to the ROMs.
- Optional covers: `/sdcard/Fbneo/covers/<romname>.png`
- Save states: `/sdcard/Fbneo/states`
- Portrait and landscape; in-game **Menu > Atur tombol** moves and resizes the touch buttons (saved per orientation)
- App skins, button skins and your own background picture in **Pengaturan**
- **Cover** button: pick a picture, or download from the libretro thumbnail collection
- Live preview: the selected game runs its own demo on the home screen
- Save states: 5 slots plus an automatic one, each shown with its picture and time
- Visual rewind: **⏪** pauses and shows pictures of earlier moments (every half second, up to about a minute); look through them, then **Main dari sini** or **Batal**. History uses at most 48 MB, so games with large states keep a shorter history
- Memory search (**Menu > Cari memori**): 1, 2 and 4 bytes (plain, 68000 word order, or BCD); found values can be changed or locked. Locks are listed under **Cheat**, saved per game and start switched off. Not every system exposes its RAM
- Fast forward 2x or 3x
- Auto-resume: leaving a game saves it, and the next start offers to continue
- Controllers: L2 opens rewind, hold R2 to fast forward, MODE or the left stick button opens the menu
- Game search and favourites
- Button vibration: off, light, medium or strong
- If a game fails to load, the core's messages are shown and can be copied

Built by the **Fbneo app** workflow. Frontend tests run on a PC with `android/hosttest/run.sh`.
FBNeo is free for non-commercial use only; do not sell this app or add ads. ROMs are not included.

## Frameskip bertahap

Tombol Frameskip sekarang punya: mati, 1–3 (tetap), otomatis, dan **20% / 33% / 50% / 66%** (persen frame yang
dilewati, tersebar merata seperti "percent of FPS" di PPSSPP). Pilih persen kecil dulu, naikkan kalau masih berat.

## Delay frame

Di Pengaturan ada **Delay frame** (0–10 ms): emulator menunggu sebentar sebelum membaca tombol tiap frame, jadi
tombol terbaca lebih baru dan lag terasa berkurang. Delay otomatis dipotong kalau game sudah berat, supaya tidak
bikin game makin lambat.
