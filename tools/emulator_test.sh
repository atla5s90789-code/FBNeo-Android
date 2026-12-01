#!/bin/sh
# Test on an emulator with the fake core. Usage: emulator_test.sh DEBUG_APK OUTPUT_DIR
set -eu
APK=$1
OUT=$2
PKG=id.atla5s.fbneo
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
fail() { echo "FAILED: $1"; adb logcat -d > "$OUT/logcat.txt"; grep -E "AndroidRuntime|FATAL|Fatal" "$OUT/logcat.txt" | tail -40; exit 1; }
alive() { adb shell ps | tr -d '\r' | grep -q " $1\$" || fail "process $1 is not running"; }
stop() { adb shell am force-stop $PKG; sleep 1; }
home() { adb shell am start -W -n $PKG/.HomeActivity -e core testcore "$@"; }
game() { rom=$1; shift; adb shell am start -W -n $PKG/.GameActivity -e rom "/sdcard/Fbneo/roms/$rom.zip" -e core testcore "$@"; }
prefs_read() { adb shell run-as $PKG cat shared_prefs/fbneo.xml | tr -d '\r'; }
# usage: prefs ORIENTATION UI_SKIN PAD_SKIN
prefs() {
  cat > prefs.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <int name="orientation" value="$1" />
    <int name="uiSkin" value="$2" />
    <int name="padSkin" value="$3" />
</map>
XML
  adb push prefs.xml /data/local/tmp/prefs.xml > /dev/null
  adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat /data/local/tmp/prefs.xml > shared_prefs/fbneo.xml'"
}

adb install -g "$APK"
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell mkdir -p /sdcard/Fbneo/roms
for rom in kof98 mslug sf2 dino 1942 samsho2 neogeo; do
  adb shell "echo test > /sdcard/Fbneo/roms/$rom.zip"
done
adb logcat -c

echo "== home, landscape, live preview moves"
prefs 1 0 0
home
sleep 8
shot 01-home
sleep 1
shot 02-home-later
alive $PKG
python3 -c 'import PIL' 2>/dev/null || python3 -m pip install --quiet pillow
python3 - "$OUT" <<'PY' || fail "preview is not moving"
import sys
from PIL import Image, ImageChops
a, b = (Image.open("%s/%s.png" % (sys.argv[1], n)).convert("RGB") for n in ("01-home", "02-home-later"))
# lower right part holds the cabinet screen; the clock is at the top
box = (a.width // 2, a.height // 2, a.width, a.height)
area = ImageChops.difference(a.crop(box), b.crop(box)).getbbox()
print("changed area:", area)
sys.exit(0 if area else 1)
PY

echo "== real cover download from the thumbnail server"
stop
home --ez autocover true
sleep 45
echo "-- from the build machine:"
curl -sS -m 20 -o /dev/null -w 'HTTP %{http_code}, TLS verify %{ssl_verify_result}\n' "https://thumbnails.libretro.com/FBNeo%20-%20Arcade%20Games/Named_Titles/Metal%20Slug%20-%20Super%20Vehicle-001.png" || true
curl -sv -m 20 -o /dev/null https://thumbnails.libretro.com/ 2>&1 | grep -E 'issuer:|subject:' || true
echo "-- chain:"
echo | openssl s_client -connect thumbnails.libretro.com:443 -servername thumbnails.libretro.com -showcerts 2>/dev/null | grep -E '^ *[0-9] s:|^ +i:' || true
B=https://thumbnails.libretro.com
for p in "FBNeo%20-%20Arcade%20Games/" "FBNeo%20-%20Arcade%20Games/Named_Boxarts/1942%20%28Revision%20B%29.png" "FBNeo%20-%20Arcade%20Games/Named_Snaps/Metal%20Slug%20-%20Super%20Vehicle-001.png" "FBNeo%20-%20Arcade%20Games/Named_Boxarts/Metal%20Slug%20-%20Super%20Vehicle-001.png"; do
  curl -s -m 20 -o /dev/null -w "%{http_code} %{content_type} %{size_download} $p\n" "$B/$p" || true
done
curl -s -m 20 "$B/" | grep -oE 'href="[^"]*(FBNeo|FinalBurn)[^"]*"' || true
curl -s -m 30 "$B/FBNeo%20-%20Arcade%20Games/Named_Boxarts/" | grep -oE 'href="[^"]*(Metal(%20| )Slug|1942)[^"]*"' | head -8 || true
echo "-- from the app:"
adb logcat -d -s FbneoCover | tail -20
shot 02b-download
adb shell ls /sdcard/Fbneo/covers | tr -d '\r' | tee covers.txt
grep -q '\.png$' covers.txt || fail "no cover was downloaded"
stop
home
sleep 7
shot 03-home-covers

echo "== game, then move a button in the editor"
stop
game mslug
sleep 7
shot 04-game
alive $PKG:game
adb shell input keyevent BACK
sleep 2
shot 05-menu
stop
game mslug --ez edit true
sleep 7
# button 1 starts 48 units from the right and 40 from the bottom on a 1920x1080 screen
adb shell input swipe 1402 648 960 420 600
sleep 2
shot 06-editor
adb shell input keyevent BACK
sleep 2
prefs_read | tee prefs.txt
python3 - <<'PY' || fail "moved button was not saved"
import re, sys
text = open("prefs.txt").read()
m = re.search(r"padLandscape\">[^<]*?b1:([0-9.]+),([0-9.]+),", text)
print(m and m.groups())
sys.exit(0 if m and abs(float(m[1]) - 0.5) < 0.06 and abs(float(m[2]) - 0.39) < 0.06 else 1)
PY

echo "== portrait, other skins"
stop
prefs 2 1 2
home
sleep 8
shot 07-portrait-home-neon
alive $PKG
stop
game mslug
sleep 7
shot 08-portrait-game-neon
alive $PKG:game
stop
game vertical
sleep 7
shot 09-portrait-vertical-game
stop
prefs 2 2 1
home
sleep 8
shot 10-portrait-home-dingdong
stop
game mslug
sleep 7
shot 11-portrait-game-dingdong
stop
prefs 1 3 1
home
sleep 8
shot 12-home-crt
stop
game broken
sleep 6
shot 13-error

adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|Fatal signal" "$OUT/logcat.txt"; then
  fail "the app crashed"
fi
echo "EMULATOR TEST PASSED"
