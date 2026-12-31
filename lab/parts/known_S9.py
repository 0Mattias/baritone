"""Bigger ones with many stairs that have to be turned: known_S9 [eaves,corner]
A hip roof with stairs outside and upper stairs under them. Those are what he gives up on for a while"""
import argparse
from batch import Batch, each
from parts import known_E as E, known_P as P
from parts.second_look import awake


SEEDS = list(range(1300, 1320))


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


def corner(b):
    "20 of the random builds in the corner of a hill of dirt and stone, one higher than they are"
    runs = []
    for seed in SEEDS:
        (w, h, l), p, kinds, _, _ = P.plan(seed); bad = P.never(p); used = sorted({s.split("[")[0] for c, s in p.items() if c not in bad})
        hill = [f"fill {{x{w}}} {{y}} {{z-2}} {{x{w + 3}}} {{y{h}}} {{z{l + 3}}} stone", f"fill {{x-2}} {{y}} {{z{l}}} {{x{w + 3}}} {{y{h}}} {{z{l + 3}}} dirt"]
        runs.append(E.job(b, f"seed {seed}, {w}x{h}x{l} {' '.join(kinds)}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {s}" for (i, j, k), s in p.items() if (i, j, k) not in bad] or ["setblock {x} {y} {z} cobblestone"], hill,
                          [*([f"{u} 64" for u in used][:5]), *([] if "cobblestone" in used else ["cobblestone 64"]), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0", 120))
    P.report(b, "corner", corner.__doc__, runs)


CHECKS = [("eaves", eaves), ("corner", corner)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="eaves"); p.add_argument("--seeds"); q = p.parse_args(more); SEEDS[:] = map(int, q.seeds.split(",")) if q.seeds else SEEDS
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in q.only.split(","): each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
