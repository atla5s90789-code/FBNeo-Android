#!/bin/sh
# Smoke test on an emulator with the fake core. Usage: emulator_test.sh DEBUG_APK OUTPUT_DIR
set -eu
APK=$1
OUT=$2
PKG=id.atla5s.fbneo
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
alive() { adb shell ps | grep -q "$1" || { echo "process $1 is not running"; adb logcat -d > "$OUT/logcat.txt"; exit 1; }; }

adb install -g "$APK"
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell mkdir -p /sdcard/Fbneo/roms
for rom in kof98 mslug sf2 dino 1942 samsho2 neogeo; do
  adb shell "echo test > /sdcard/Fbneo/roms/$rom.zip"
done
adb logcat -c

adb shell am start -W -n $PKG/.HomeActivity
sleep 8
shot 1-home
alive $PKG

adb shell am start -W -n $PKG/.GameActivity -e rom /sdcard/Fbneo/roms/mslug.zip -e core testcore
sleep 8
shot 2-game
alive $PKG:game

adb shell input keyevent BACK
sleep 3
shot 3-menu

adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.GameActivity -e rom /sdcard/Fbneo/roms/vertical.zip -e core testcore
sleep 8
shot 4-vertical
alive $PKG:game

adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.GameActivity -e rom /sdcard/Fbneo/roms/broken.zip -e core testcore
sleep 6
shot 5-error

adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|Fatal signal" "$OUT/logcat.txt"; then
  echo "the app crashed"
  exit 1
fi
echo "EMULATOR TEST PASSED"
