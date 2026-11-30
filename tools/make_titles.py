#!/usr/bin/env python3
"""Turn FBNeo's gamelist.txt into "romname<TAB>full title" lines for the app.

Usage: make_titles.py GAMELIST_TXT OUTPUT_TSV
"""
import os
import sys

source, target = sys.argv[1], sys.argv[2]
rows = []
with open(source, encoding="utf-8", errors="replace") as f:
    for line in f:
        cells = [c.strip() for c in line.split("|")]
        # | name | status | full name | ...   (console sets are prefixed like "gba_")
        if len(cells) < 5 or cells[1] in ("", "name") or "_" in cells[1]:
            continue
        rows.append("%s\t%s" % (cells[1], cells[3]))
os.makedirs(os.path.dirname(target) or ".", exist_ok=True)
with open(target, "w", encoding="utf-8") as f:
    f.write("\n".join(rows) + "\n")
print("%d titles written" % len(rows))
if len(rows) < 1000:
    sys.exit("too few titles: gamelist format changed?")
