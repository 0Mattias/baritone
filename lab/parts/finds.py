"""What the random worlds found, as checks that can be flown again: finds [lava,...]. The numbers in FINDINGS.md"""
import time
from batch import Batch, each
from parts.batch34 import now


def lava(b):
    "Lava flows to where he stands and thinks"
    lost = []
    for i in range(5):
        z = 9000 + 20 * i; b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)", f"fill -4 -61 {z - 4} 4 -61 {z + 4} stone", f"fill -4 -60 {z - 4} 4 -58 {z + 4} air", "effect give @p instant_health 1 10 true", "(1 s)")
        b.t("#set primaryTimeoutMS 4000", "#set failureTimeoutMS 4000"); k = now(b); b.t(f"#goto 1000 {z}"); time.sleep(.5); said = b.c(f"setblock -1 -60 {z} lava"); time.sleep(5); b.t("#stop")
        time.sleep(1.1); rows = [r for r in b.g.ticks() if r[0] > k]; wet = sum("l" in r[10] for r in rows); b.lab.say(f"{said.strip()}, lava at his feet: {b.passed(f'block 0 -60 {z} lava')}"); lost.append((round(20 - min(r[7] for r in rows), 1), wet)); b.c(f"fill -8 -60 {z - 8} 8 -60 {z + 8} air", "effect clear @p", "effect give @p instant_health 1 10 true", "(2 s)")
    b.t("#set reset all"); b.check("lava", lava.__doc__, all(l <= 8 and w <= 20 for l, w in lost), f"(health lost, ticks in lava) {lost}", "every time at most 8 health lost and a second in it")


def run(lab, more):
    only = more[0].split(",") if more and not more[0].startswith("-") else None
    for build in ("new", "old"):
        if lab.jars.get(build): each(Batch(lab, build), [("lava", lava)], only)
