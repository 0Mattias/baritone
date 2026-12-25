"""Lava that comes in the Nether, where it's three times as fast"""
import time
from batch import Batch, each
from parts.batch34 import now
N = "execute in minecraft:the_nether run "
WAYS = {
    "beside him on open ground": ([], "setblock {x} 70 0 lava", -1, 0),
    "around the corner": ([], "setblock {x} 70 -1 lava", -1, 0),
    "a lava fall beside him": ([], "setblock {x} 74 0 lava", -1, 0),
    "in a passage with one way out": (["fill {a} 70 -2 {b} 72 2 stone", "fill {a} 70 0 {b} 72 0 air"], "setblock {x} 70 0 lava", -1, 0),
    "with a ledge": (["fill {c} 70 -9 {d} 70 9 stone"], "setblock {x} 70 0 lava", -1, 0),
    "in a dead end of four blocks": (["fill {a} 70 -2 {b} 72 2 stone", "fill {e} 70 0 {f} 72 0 air"], "setblock {x} 70 0 lava", -1, 0),
}


def hells(b):
    "Lava flows to where he stands and thinks, in the Nether"
    got = {}
    for i, (name, (build, lava, dx, dz)) in enumerate(WAYS.items()):
        X = 300; w = dict(x=X + dx, a=X - 14, b=X + 14, c=X + 2, d=X + 9, e=X - 1, f=X + 3)
        b.c(N + f"forceload add {X - 20} -20 {X + 20} 20", N + f"fill {X - 15} 69 -15 {X + 15} 69 15 stone", N + f"fill {X - 15} 70 -15 {X + 15} 77 15 air", N + f"fill {X - 15} 70 -15 {X + 15} 70 15 air", *[N + l.format(**w) for l in build], N + f"tp @p {X}.5 70 0.5 0 0", "(4 s)", "effect give @p instant_health 1 10 true", "(1 s)")
        b.t("#set slowPath true", "#set slowPathTimeoutMS 5000"); k = now(b); b.t(f"#goto 1000 0"); time.sleep(.5); b.c(N + lava.format(**w)); time.sleep(8); b.t("#stop"); time.sleep(1.1)
        rows = [r for r in b.g.ticks() if r[0] > k]; last = rows[-1]; got[name] = (round(20 - min(r[7] for r in rows), 1), sum("l" in r[10] for r in rows)); b.lab.say(f"{name}: {got[name]}, at the end {last[2:6]}, said {b.chat()[-6:]}")
        b.c(N + f"fill {X - 15} 70 -15 {X + 15} 77 15 air replace lava", N + f"fill {X - 15} 70 -15 {X + 15} 77 15 air", "effect clear @p", "effect give @p instant_health 1 10 true", "tp @p 0 -60 0", "(2 s)")
    b.t("#set reset all"); b.check("hells", hells.__doc__, all(l <= 8 and w <= 20 for n, (l, w) in got.items() if "dead end" not in n), f"(health lost, ticks in lava) {got}", "the same, but for the dead end")


def run(lab, more):
    for build in ("new", "old"):
        if lab.jars.get(build): each(Batch(lab, build), [("hells", hells)], None)
