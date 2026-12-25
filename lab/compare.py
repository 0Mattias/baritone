#!/usr/bin/env python3
# compare.py DIR...: when each run (one or four bots) first got to each thing, and how often it died
import re, sys, pathlib
KEYS = ["stone pickaxe", "iron", "iron armour", "diamonds", "obsidian", "portal", "nether", "pearls", "rods", "eyes", "stronghold", "end", "elytra"]
seen = {}
for d in map(pathlib.Path, sys.argv[1:]):
    first, deaths, last = {}, 0, 0
    for l in open(d / "story.log"):
        m = re.match(r"\[[\d:]+\] (\d+):(\d+):(\d+) (.*)", l)
        if not m: continue
        t = int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]); w = m[4]
        if w.startswith("FIRST "): first.setdefault(w[6:].rsplit(" by ", 1)[0], t)
        if w.startswith("DIED"): deaths += 1
    n = len(list(d.glob("Bot*")))
    for b in d.glob("Bot*"):
        for l in open(b / "story.log"):
            m = re.match(r"\[[\d:]+\] (\d+):(\d+):(\d+) ", l)
            if m: last = max(last, int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]))
    seen[d.name] = (n, first, deaths, last)
    print(d.name, f"{n} bots, {last // 60} min, {deaths} deaths:", ", ".join(f"{k} {v // 60}:{v % 60:02}" for k, v in first.items()))
