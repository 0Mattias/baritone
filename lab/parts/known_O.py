"""Building in and over water: known_O [quay,shallow,rim,wall,base,deeper,over,far] [--times 3] [--view 8]
With "NEW vs OLD" both builds fly the same scenes, one after the other. Counted: done, blocks right, health, air, left beside the build, and how often he turns back"""
import argparse, re
from batch import Batch, each
from parts.second_look import awake, watch, want, shown, have, END

SPOT, TIMES = [0], [3]


def pond(b, name, deep, box, what, start, rim=0, seconds=150, wide=13, margin=3, bag=("dirt 64", "iron_axe", "iron_pickaxe"), extra=()):
    """A pond in stone, its water up to y -57, the ground around it as high and rim more. box in the pond's own numbers, x and z from its corner, y from its surface"""
    SPOT[0] += 1; k = SPOT[0]; x, z = 6 + 28 * (k % 36), 2010 + 28 * (k // 36); w = wide; m = margin; b.clean("#allowInventory false")
    b.c(f"forceload add {x - 4} {z - 4} {x + w + 2 * m} {z + w + 2 * m}", f"tp @p {x}.5 -50 {z}.5", "effect give @p slow_falling 5 0 true", "(1 s)", f"fill {x - 3} -63 {z - 3} {x + w + 2 * m + 2} {-57 + rim} {z + w + 2 * m + 2} stone", f"fill {x - 3} {-56 + rim} {z - 3} {x + w + 2 * m + 2} -42 {z + w + 2 * m + 2} air", f"fill {x + m} {-56 - deep} {z + m} {x + m + w - 1} {-57 + rim} {z + m + w - 1} air", f"fill {x + m} {-56 - deep} {z + m} {x + m + w - 1} -57 {z + m + w - 1} water", *extra)
    items = [f"{what} 64"] * 4 + list(bag); X, Z = x + m, z + m
    b.c(*(f"item replace entity @p hotbar.{i} with {t}" for i, t in enumerate(items)), "effect clear @p", f"tp @p {X + start[0]} {-57 + start[1]} {Z + start[2]} 0 20", "(2 s)")
    at = (X + box[0], -57 + box[1], Z + box[2], X + box[3], -57 + box[4], Z + box[5]); all_ = (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1); around = (X - 2, -56 - deep, Z - 2, X + w + 1, -50, Z + w + 1)
    shown(b, (X, -56 - deep, Z, X + w - 1, -57, Z + w - 1), "water", w * w * deep); solid = lambda: {p for p, c in b.cells(*around).items() if not re.match("air|water", c)}; before = solid(); b.g.do(f"mark {name} {k}"); want(b, *at, what)
    s = watch(b, seconds, END, still=(lambda: tuple(b.cells(*around).values()), 40)); right = have(b, at, what); now = solid(); inside = {(i, j, l) for i in range(at[0], at[3] + 1) for j in range(at[1], at[4] + 1) for l in range(at[2], at[5] + 1)}
    way = [(r[3][0] // 1, r[3][2] // 1) for r in b.g.ticks()[-600:]]; spots = [p for i, p in enumerate(way) if not i or p != way[i - 1]]
    b.t("#stop", "#sel clear"); b.c(f"forceload remove {x - 4} {z - 4} {x + w + 2 * m} {z + w + 2 * m}")
    ok = bool(s.line and "Done" in s.line and right == all_ and s.hp > 14)
    return ok, f"{name}: {s}, {right} of {all_} right, dug beside it {len(before - now - inside)}, left beside it {len(now - before - inside)}" + ("" if ok else f", in the last 30 s {len(spots)} steps between {len(set(spots))} places")


def several(b, name, doc, runs):
    good = [r() for r in runs]
    for g in good: b.lab.say("  " + g[1])
    b.lab.result(name, doc, all(g[0] for g in good), f"{sum(g[0] for g in good)} of {len(good)} done unhurt", "all", [g[1] for g in good if not g[0]])


def starts(n): return [(-1.5, 1, -1.5), (6.5, 1, -1.5), (-1.5, 1, 9.5), (14.5, 1, 6.5), (3.5, 1, 14.5), (1.5, 0, 1.5)][:n]


def quay(b):
    "A quay of planks along the shore, three deep"
    several(b, "quay", quay.__doc__, [lambda s=s: pond(b, "quay", 3, (0, -2, 3, 2, 0, 8), "oak_planks", s) for s in starts(TIMES[0])])


def shallow(b):
    "A pier of planks in a pond two deep"
    several(b, "shallow", shallow.__doc__, [lambda s=s: pond(b, "shallow", 2, (3, -1, 3, 7, 0, 7), "oak_planks", s) for s in starts(TIMES[0])])


def rim(b):
    "The same where the shore is one higher than the water, two and three deep"
    several(b, "rim", rim.__doc__, [lambda s=s, d=d: pond(b, f"rim {d}", d, (2, 1 - d, 3, 5, 0, 6), "oak_planks", (s[0], s[1] + 1, s[2]), rim=1) for s in starts(TIMES[0]) for d in (2, 3)])


def wall(b):
    "A wall right across a pond, from its bottom to two above the water"
    several(b, "wall", wall.__doc__, [lambda s=s: pond(b, "wall", 3, (0, -2, 5, 8, 2, 5), "cobblestone", s, wide=9) for s in starts(TIMES[0])])


def base(b):
    "What a house on the water stands on, 7 by 7 and three deep"
    several(b, "base", base.__doc__, [lambda s=s: pond(b, "base", 3, (3, -2, 3, 9, 0, 9), "stone_bricks", s, seconds=240) for s in starts(TIMES[0])])


def deeper(b):
    "Four deep, from the edge he doesn't get to the ground of that"
    several(b, "deeper", deeper.__doc__, [lambda s=s: pond(b, "deeper", 4, (3, -3, 3, 5, 0, 5), "oak_planks", s) for s in starts(TIMES[0])])


def over(b):
    "A floor over water one deep, right on it and one, two and three higher"
    for up in (1, 2, 3, 4):
        for what in ("oak_planks", "furnace"):
            several(b, f"over {up} {what}", over.__doc__, [lambda s=s: pond(b, f"over {up} {what}", 1, (2, up, 2, 6, up, 6), what, s, wide=9, seconds=120) for s in [(-1.5, 1, 4.5), (4.5, 0, 4.5), (1.5, 0, 1.5)][:TIMES[0]]])


HOLES = ["3,3", "2,3 3,3 4,3", "0,0 6,6", "3,3 3,4 4,3 4,4"]


def under(b):
    "The last holes of a floor over water one deep, and he stands in the water below it. open: to the sides. shut: walls all around"
    for walls in ("open", "shut"):
        for up in (2, 3):
            runs = []
            for h in HOLES:
                for at in ((3.5, 0, 3.5), (1.5, 0, 5.5))[:TIMES[0]]:
                    k = SPOT[0] + 1; X, Z = 6 + 28 * (k % 36) + 3, 2010 + 28 * (k // 36) + 3; y = -57 + up
                    extra = ([f"fill {X - 1} -56 {Z - 1} {X + 7} {y} {Z + 7} stone hollow", f"fill {X} -56 {Z} {X + 6} {y} {Z + 6} air"] if walls == "shut" else []) + [f"fill {X} {y} {Z} {X + 6} {y} {Z + 6} oak_planks"] + [f"setblock {X + int(c.split(',')[0])} {y} {Z + int(c.split(',')[1])} air" for c in h.split()]
                    runs.append(lambda h=h, at=at, extra=extra: pond(b, f"{walls} {up} [{h}]", 1, (0, up, 0, 6, up, 6), "oak_planks", at, wide=7, seconds=80, extra=extra)); SPOT[0] += 1
            SPOT[0] -= len(runs)
            several(b, f"under {walls} {up}", under.__doc__, runs)


def far(b):
    "A long strip to clear with a lake beside its west end. He has gone on east when somebody drains the lake, and is out of sight of it at the end"
    for drained in (True, False):
        runs = []
        for i in range(TIMES[0]):
            SPOT[0] += 1; x, z = 10000 + 400 * SPOT[0], 2600; b.clean("#allowInventory false")
            b.c(f"forceload add {x - 6} {z - 8} {x + 146} {z + 8}", f"tp @p {x - 3}.5 -56 {z + 4}.5", "(3 s)", f"fill {x - 6} -62 {z - 8} {x + 146} -57 {z + 8} stone", f"fill {x - 6} -56 {z - 8} {x + 146} -50 {z + 8} air", f"fill {x} -57 {z} {x + 140} -57 {z + 2} air", f"fill {x} -57 {z - 3} {x + 2} -57 {z + 2} water", f"fill {x + 3} -57 {z} {x + 3} -57 {z + 2} stone", f"fill {x + 140} -57 {z} {x + 140} -57 {z + 2} dirt")
            b.c("item replace entity @p hotbar.0 with dirt 64", "item replace entity @p hotbar.1 with diamond_pickaxe", "item replace entity @p hotbar.2 with diamond_shovel", f"tp @p {x - 2}.5 -56 {z + 1}.5", "(3 s)"); b.g.do(f"mark far {i}"); b.mark(); b.t(f"#sel 1 {x} -57 {z}", f"#sel 2 {x + 140} -57 {z + 2}", "#sel cleararea"); gone = [False]
            def look(s, x=x, z=z):
                if drained and not gone[0] and s["pos"][0] > x + 15: gone[0] = True; b.c(f"fill {x} -57 {z - 3} {x + 2} -57 {z - 1} air")
                return False
            s = watch(b, 240, END, also=look); time.sleep(.6); said = b.said("standing at"); b.t("#stop"); far_ = s.end[0] - x; b.c(f"tp @p {x}.5 -55 {z + 5}.5", "(3 s)"); left = {k: c for k, c in b.cells(x, -57, z, x + 3, -57, z + 2).items() if "air" not in c}
            solid = sum("water" not in c for c in left.values()); wet = len(left) - solid; ok = bool(s.line and "Done" in s.line and wet == 0 and (solid == 0 if drained else 0 < solid <= 6)); runs.append((ok, f"{'drained' if drained else 'left as it is'}: {s}, ends {far_:.0f} blocks east of the lake, there {solid} blocks and {wet} of water left. {' '.join(said)[-90:]}")); b.c(f"forceload remove {x - 6} {z - 8} {x + 146} {z + 8}")
        for r in runs: b.lab.say("  " + r[1])
        b.lab.result(f"far {'drained' if drained else 'as it is'}", far.__doc__, all(r[0] for r in runs), f"{sum(r[0] for r in runs)} of {len(runs)}", "drained: nothing left. as it is: the dam stays, and it's dry behind it", [r[1] for r in runs if not r[0]])


CHECKS = [("far", far), ("under", under), ("quay", quay), ("shallow", shallow), ("rim", rim), ("wall", wall), ("base", base), ("deeper", deeper), ("over", over)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="quay,shallow,rim,wall,base,over"); p.add_argument("--times", type=int, default=3); p.add_argument("--view", type=int, default=8); q = p.parse_args(more); TIMES[0] = q.times; only = q.only.split(",")
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build, view=q.view); awake(b); SPOT[0] = 0
        for k in only: each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
