"""Bigger ones with many stairs that have to be turned: known_S9 [eaves]
A hip roof with stairs outside and upper stairs under them. Those are what he gives up on for a while"""
import argparse
from batch import Batch, each
from parts import known_E as E
from parts.second_look import awake


def roof(n, high):
    out = []
    for y in range(high):
        for ring, half, turn in ((y, "bottom", 0), (y + 1, "top", 1)):
            a, z = ring, n - 1 - ring
            if a > z: continue
            for i in range(a, z + 1):
                for x, k, facing in ((a, i, "east"), (z, i, "west"), (i, a, "south"), (i, z, "north")):
                    if facing in ("east", "west") or a < i < z: out.append((x, y, k, half, {"east": "west", "west": "east", "south": "north", "north": "south"}[facing] if turn else facing))
    return out


def eaves(b):
    "A hip roof of 13 by 13, stairs outside, upper stairs under them"
    p = {(x, y, z): (half, facing) for x, y, z, half, facing in roof(13, 5)}
    r = E.job(b, f"roof of {len(p)} stairs", (13, 5, 13), [f"setblock {{x{x}}} {{y{y}}} {{z{z}}} oak_stairs[facing={f},half={h}]" for (x, y, z), (h, f) in p.items()], [], ["oak_stairs 64"] * 5 + ["cobblestone 64"] * 2 + ["diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0", 900)
    E.report(b, "eaves", eaves.__doc__, [r])


CHECKS = [("eaves", eaves)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="eaves"); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in q.only.split(","): each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
