#!/usr/bin/env python3
"""Generate a MAME-style on-screen overlay (landscape) with icon buttons for RetroArch.

Usage: make_overlay.py OUTPUT_DIR
Writes landscape.png and fbneo-landscape.cfg into OUTPUT_DIR.
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

W, H = 1920, 1080
out = sys.argv[1]
os.makedirs(out, exist_ok=True)

img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
d = ImageDraw.Draw(img, "RGBA")
FILL = (255, 255, 255, 60)
RING = (255, 255, 255, 170)
ICON = (255, 255, 255, 235)
descs = []


def add(inp, cx, cy, hw, hh):
    descs.append("%s,%.5f,%.5f,rect,%.5f,%.5f" % (inp, cx / W, cy / H, hw / W, hh / H))


def circle(cx, cy, r):
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=FILL, outline=RING, width=6)


# ---- icons (all drawn inside a circle of radius ~78 around cx, cy) ----
def icon_jump(cx, cy):
    d.polygon([(cx, cy - 46), (cx - 38, cy - 4), (cx + 38, cy - 4)], fill=ICON)
    d.rectangle((cx - 14, cy - 6, cx + 14, cy + 42), fill=ICON)


def icon_sword(cx, cy):
    d.line((cx - 36, cy + 36, cx + 30, cy - 30), fill=ICON, width=14)
    d.polygon([(cx + 24, cy - 24), (cx + 46, cy - 46), (cx + 40, cy - 20)], fill=ICON)
    d.line((cx - 30, cy - 2, cx + 2, cy + 30), fill=ICON, width=10)


def icon_fist(cx, cy):
    d.rounded_rectangle((cx - 36, cy - 14, cx + 36, cy + 40), radius=12, fill=ICON)
    for i in range(4):
        d.ellipse((cx - 36 + i * 18, cy - 38, cx - 36 + i * 18 + 20, cy - 12), fill=ICON)


def icon_star(cx, cy):
    pts = []
    for i in range(10):
        r = 46 if i % 2 == 0 else 20
        a = -math.pi / 2 + i * math.pi / 5
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    d.polygon(pts, fill=ICON)


def icon_bolt(cx, cy):
    d.polygon([(cx + 8, cy - 48), (cx - 30, cy + 6), (cx - 2, cy + 6),
               (cx - 12, cy + 48), (cx + 32, cy - 8), (cx + 2, cy - 8)], fill=ICON)


def icon_shield(cx, cy):
    d.polygon([(cx - 34, cy - 40), (cx + 34, cy - 40), (cx + 34, cy + 4),
               (cx, cy + 46), (cx - 34, cy + 4)], fill=ICON)


# ---- D-pad (left) ----
DX, DY, CELL = 330, 760, 95
d.ellipse((DX - 290, DY - 290, DX + 290, DY + 290), fill=(255, 255, 255, 35), outline=RING, width=6)
for dx, dy in [(0, -1), (0, 1), (-1, 0), (1, 0)]:
    cx, cy = DX + dx * 200, DY + dy * 200
    if dx == 0:
        pts = [(cx, cy + dy * 40), (cx - 40, cy - dy * 25), (cx + 40, cy - dy * 25)]
    else:
        pts = [(cx + dx * 40, cy), (cx - dx * 25, cy - 40), (cx - dx * 25, cy + 40)]
    d.polygon(pts, fill=ICON)
for dx in (-1, 0, 1):
    for dy in (-1, 0, 1):
        if dx == 0 and dy == 0:
            continue
        parts = []
        if dy < 0:
            parts.append("up")
        if dy > 0:
            parts.append("down")
        if dx < 0:
            parts.append("left")
        if dx > 0:
            parts.append("right")
        add("|".join(parts), DX + dx * 2 * CELL, DY + dy * 2 * CELL, CELL, CELL)

# ---- Action buttons (right): 6 buttons ----
R = 78
buttons = [
    ("y", 1420, 640, icon_sword),
    ("x", 1600, 640, icon_star),
    ("l", 1780, 640, icon_bolt),
    ("b", 1420, 830, icon_jump),
    ("a", 1600, 830, icon_fist),
    ("r", 1780, 830, icon_shield),
]
for inp, cx, cy, icon in buttons:
    circle(cx, cy, R)
    icon(cx, cy)
    add(inp, cx, cy, 90, 90)

# ---- Coin / Start / Menu (top) ----
try:
    font = ImageFont.load_default(size=40)
except TypeError:
    font = ImageFont.load_default()
for inp, cx, label in [("select", 760, "COIN"), ("start", 1160, "START")]:
    d.rounded_rectangle((cx - 110, 30, cx + 110, 100), radius=30, fill=FILL, outline=RING, width=5)
    d.text((cx, 65), label, fill=ICON, font=font, anchor="mm")
    add(inp, cx, 65, 120, 45)
d.rounded_rectangle((900, 30, 1020, 100), radius=30, fill=FILL, outline=RING, width=5)
for yy in (50, 65, 80):
    d.line((930, yy, 990, yy), fill=ICON, width=6)
add("menu_toggle", 960, 65, 70, 45)

img.save(os.path.join(out, "landscape.png"))

lines = [
    "overlays = 1",
    'overlay0_overlay = "landscape.png"',
    'overlay0_name = "landscape"',
    "overlay0_full_screen = true",
    "overlay0_normalized = true",
    "overlay0_range_mod = 1.5",
    "overlay0_alpha_mod = 1.0",
    "overlay0_descs = %d" % len(descs),
]
for i, s in enumerate(descs):
    lines.append('overlay0_desc%d = "%s"' % (i, s))
with open(os.path.join(out, "fbneo-landscape.cfg"), "w") as f:
    f.write("\n".join(lines) + "\n")
print("overlay written with %d touch zones" % len(descs))
