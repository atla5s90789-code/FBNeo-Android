#!/bin/sh
# Test on an emulator with the fake core. Usage: emulator_test.sh DEBUG_APK OUTPUT_DIR
set -eu
APK=$1
OUT=$2
PKG=id.atla5s.fbneo
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
fail() { echo "FAILED: $1"; adb logcat -d > "$OUT/logcat.txt"; grep -E "AndroidRuntime|FATAL|Fatal" "$OUT/logcat.txt" | tail -40; echo "-- keys:"; grep FbneoInput "$OUT/logcat.txt" | tail -30; adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp"; exit 1; }
alive() { adb shell ps | tr -d '\r' | grep -q " $1\$" || fail "process $1 is not running"; }
stop() { adb shell am force-stop $PKG; sleep 1; }
home() { adb shell am start -W -n $PKG/.HomeActivity -e core testcore "$@"; }
game() { rom=$1; shift; adb shell am start -W -n $PKG/.GameActivity -e rom "/sdcard/Fbneo/roms/$rom.zip" -e core testcore "$@"; }
# tap the first thing on screen whose text or description starts with the argument
find_ui() {
  for try in 1 2 3 4; do
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
    if adb exec-out cat /sdcard/ui.xml > ui.xml 2>/dev/null && python3 - "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
wanted = sys.argv[1]
nodes = list(ET.parse("ui.xml").iter("node"))
for exact in (True, False):
    for n in nodes:
        if wanted == "@edit":
            values = ["@edit"] if n.get("class") == "android.widget.EditText" else []
        else:
            values = [n.get("text", ""), n.get("content-desc", "")]
        for value in values:
            # dialog buttons may be reported in capitals
            a, b = value.casefold(), wanted.casefold()
            if a == b if exact else a.startswith(b):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                open("point.txt", "w").write("%d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
                sys.exit(0)
sys.exit(1)
PY
    then return 0; fi
    sleep 2
  done
  return 1
}
tap() { find_ui "$1" || { shot "missing"; fail "not on screen: $1"; }; adb shell input tap $(cat point.txt); sleep 1.5; }
see() { find_ui "$1" || { shot "missing"; fail "not on screen: $1"; }; }
has() { adb shell "[ -s '$1' ] && echo yes" | grep -q yes || fail "missing file $1"; }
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
game mslug -e show edit
sleep 7
# button 1 starts 48 units from the right and 40 from the bottom on a 1920x1080 screen
adb shell input swipe 1402 648 960 420 600
sleep 2
shot 06-editor
# drag the editor panel (by its text, in the middle of the screen) out of the way
adb shell input swipe 960 480 960 800 500
sleep 1
shot 06b-editor-panel-moved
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

echo "== save slots with pictures"
stop
adb shell rm -rf /sdcard/Fbneo/states /sdcard/Fbneo/cheats
game mslug
sleep 12
adb shell input keyevent BACK
sleep 1.5
tap "Simpan"
tap "Slot 1"
sleep 2
has /sdcard/Fbneo/states/mslug.slot1.state
has /sdcard/Fbneo/states/mslug.slot1.state.png
tap "Muat"
see "Slot 1"
shot 14-save-slots
tap "Slot 1"
sleep 2
alive $PKG:game

echo "== visual rewind"
sleep 8
adb shell input keyevent BACK
sleep 1.5
tap "⏪ Rewind"
sleep 2
see "Main dari sini"
shot 15-rewind-now
for i in 1 2 3 4 5 6 7 8; do tap "◀"; done
see "Main dari sini"
grep -q "detik yang lalu" ui.xml || fail "rewind did not move back"
shot 16-rewind-earlier
tap "Main dari sini"
sleep 3
shot 17-after-rewind
alive $PKG:game

echo "== memory search and cheat"
adb shell input keyevent BACK
sleep 1.5
tap "Cari memori"
see "RAM game"
tap "@edit"
adb shell input text 3
sleep 1
tap "Cari baru"
sleep 2
shot 18-memory-search
tap "0x000000"
see "Kunci nilai"
shot 19-memory-edit
tap "Kunci nilai"
sleep 2
adb shell cat /sdcard/Fbneo/cheats/mslug.txt | tr -d '\r' | tee cheats.txt
grep -q '^0|0|0|3|1|' cheats.txt || fail "cheat was not saved"
tap "Tutup"
sleep 2
alive $PKG:game

echo "== the game's own settings"
adb shell input keyevent BACK
sleep 1.5
tap "Pengaturan game"
see "Speed: 2"
shot 19b-game-settings
tap "Speed"
tap "4"
sleep 1
see "Speed: 4"
adb shell input keyevent BACK
sleep 1
adb shell input keyevent BACK
sleep 1.5

echo "== controller: L2 opens rewind, a button hides the touch controls"
# (Android 7's "input" cannot name a source together with keyevent)
adb shell input keyevent 96
sleep 1
shot 20-gamepad-hides-buttons
adb shell input keyevent 104
sleep 2
see "Main dari sini"
adb shell input keyevent BACK
sleep 1

echo "== automatic save and resume"
sleep 12
adb shell input keyevent HOME
sleep 4
has /sdcard/Fbneo/states/mslug.auto.state
has /sdcard/Fbneo/states/mslug.auto.state.png
stop
game mslug
sleep 6
see "Lanjutkan permainan terakhir?"
shot 21-resume
tap "Lanjutkan"
sleep 2
alive $PKG:game

echo "== favourites, search, settings"
stop
prefs 1 0 0
home
sleep 5
tap "☆"
sleep 1
see "★"
prefs_read | grep -q 'name="favorites"' || fail "favourite not saved"
tap "Cari"
tap "@edit"
adb shell input text sf2
sleep 1
tap "Cari"
sleep 3
see "✕ sf2"
see "sf2.zip   •   1 dari 1"
shot 22-search
tap "✕ sf2"
# scroll the settings list until the text shows up
seek() {
  for n in 1 2 3 4 5 6 7 8; do
    find_ui "$1" && return 0
    adb shell input swipe 960 800 960 300 300
    sleep 1
  done
  shot "missing"; fail "not found when scrolling: $1"
}
tap "Pengaturan"
seek "Getar tombol: sedang"
shot 23-settings
tap "Getar tombol"
seek "Getar tombol: kuat"
tap "Getar tombol"
seek "Getar tombol: mati"
seek "Suara halus saat game lambat: aktif"
seek "Profil performa: Seimbang"
adb shell input keyevent BACK
sleep 1

echo "== portrait: rewind and memory panel"
stop
prefs 2 0 0
game kof98
sleep 12
shot 24-portrait-game
adb shell input keyevent 104
sleep 2
see "Main dari sini"
shot 25-portrait-rewind
adb shell input keyevent BACK  # Back closes the rewind screen
sleep 1.5
adb shell input keyevent BACK
sleep 1.5
shot 26-portrait-menu
tap "Cari memori"
see "RAM game"
shot 27-portrait-memory

echo "== artwork: frame with an opening, and a plain background"
python3 - <<'PY'
from PIL import Image, ImageDraw
im = Image.new("RGBA", (1280, 720), (30, 30, 120, 255))
d = ImageDraw.Draw(im)
d.rectangle([20, 20, 1259, 699], outline=(255, 200, 0, 255), width=12)
d.rectangle([320, 60, 960, 660], fill=(0, 0, 0, 0))   # opening, 640 x 600
im.save("frame.png")
bg = Image.new("RGB", (1280, 720), (10, 90, 40))
ImageDraw.Draw(bg).ellipse([100, 100, 1180, 620], outline=(255, 255, 255), width=10)
bg.save("plain.png")
PY
stop
adb shell rm -f /sdcard/Fbneo/states/mslug.auto.state /sdcard/Fbneo/states/mslug.auto.state.png
adb shell mkdir -p /sdcard/Fbneo/artwork
adb push frame.png /sdcard/Fbneo/artwork/mslug.png > /dev/null
prefs 1 0 0
game mslug
sleep 8
shot 28-artwork-frame
stop
adb push plain.png /sdcard/Fbneo/artwork/mslug.png > /dev/null
adb shell rm -f /sdcard/Fbneo/states/mslug.auto.state /sdcard/Fbneo/states/mslug.auto.state.png
game mslug
sleep 8
shot 29-artwork-background
adb shell input keyevent BACK
sleep 1.5
tap "Artwork"
see "Cara membuat gambar bingkai"
shot 30-artwork-menu
adb shell input keyevent BACK
sleep 1
adb shell rm -rf /sdcard/Fbneo/artwork

echo "== artwork: a MAME pack is converted by itself"
python3 - <<'PY'
import zipfile
from PIL import Image, ImageDraw
def png(name, size, colour):
    im = Image.new("RGBA", size, colour); ImageDraw.Draw(im).rectangle([4, 4, size[0] - 5, size[1] - 5], outline=(255, 255, 255, 255), width=6); im.save(name)
png("p_bezel.png", (400, 360), (60, 20, 90, 255)); png("p_marq.png", (400, 110), (150, 40, 40, 255)); png("p_cp.png", (400, 150), (30, 90, 150, 255))
lay = """<mamelayout version="2">
<element name="bezel"><image file="p_bezel.png"/></element>
<element name="marq"><image file="p_marq.png"/></element>
<element name="cp"><image file="p_cp.png"/></element>
<view name="Upright_Artwork">
 <screen index="0"><bounds x="58" y="73" width="284" height="213"/></screen>
 <bezel element="bezel"><bounds x="0" y="0" width="400" height="360"/></bezel>
 <marquee element="marq"><bounds x="0" y="-112" width="400" height="110"/></marquee>
 <cpanel element="cp"><bounds x="0" y="360" width="400" height="150"/></cpanel>
</view></mamelayout>"""
with zipfile.ZipFile("pack.zip", "w") as z:
    z.writestr("default.lay", lay)
    for n in ("p_bezel.png", "p_marq.png", "p_cp.png"): z.write(n)
PY
stop
adb shell rm -rf /sdcard/Fbneo/artwork /sdcard/Fbneo/states/mslug.auto.state /sdcard/Fbneo/states/mslug.auto.state.png
adb shell mkdir -p /sdcard/Fbneo/artwork
adb push pack.zip /sdcard/Fbneo/artwork/mslug_1.zip > /dev/null
prefs 1 0 0
game mslug
sleep 12
has /sdcard/Fbneo/artwork/mslug.png
has /sdcard/Fbneo/artwork/mslug_potret.png
shot 31-mame-pack-landscape
stop
prefs 2 0 0
adb shell rm -f /sdcard/Fbneo/states/mslug.auto.state /sdcard/Fbneo/states/mslug.auto.state.png
game mslug
sleep 8
shot 32-mame-pack-portrait
adb shell rm -rf /sdcard/Fbneo/artwork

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
