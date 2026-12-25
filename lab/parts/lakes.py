"""Clearing an area in the middle of still water, random lakes: lakes KIND [--n 10] [--from 1]
even: 3 to 5 wide, 2 or 3 deep, open water on one side at least. uneven: every column 1 to 3 deep. shaft: water 2 or 3 deep beside rock that's dug out too, with open water next to its top.
hole: one or two columns 2 or 3 deep, in the bed of a lake.
Counts, and says how each ends: done, paused, still (nothing changes for 30 s and nothing is said) or looping (150 s)"""
import argparse, random, re, time
from batch import Batch
TOP = -55  # the water's surface block. the rock around it reaches as high


def lake(kind, seed):
    r = random.Random(f"{kind}-{seed}")
    if kind == "shaft":
        w, l, deep = r.randint(2, 4), r.randint(1, 3), r.randint(2, 3); wet = {(0, z) for z in range(l) if z == 0 or r.random() < .5}
        return w, l, deep, {**{c: deep for c in wet}, **{(x, z): r.choice((1, 1, 2)) for x in (-1, -2) for z in range(l) if (0, z) in wet}}
    w, l = (r.randint(3, 5), r.randint(3, 5)) if kind != "hole" else r.choice([(1, 1), (1, 1), (2, 1), (1, 2), (2, 2)])
    margin = [r.choice((0, 3)) for _ in range(4)]
    if not any(margin): margin[r.randrange(4)] = 3
    deep = r.randint(2, 3); inside = lambda x, z: 0 <= x < w and 0 <= z < l; col = {}
    for x in range(-margin[0], w + margin[1]):
        for z in range(-margin[2], l + margin[3]):
            col[x, z] = deep if kind == "even" else r.randint(1, 3) if kind == "uneven" else deep if inside(x, z) else r.choice((1, 1, deep))
    return w, l, deep if kind != "uneven" else 3, col


def one(b, kind, seed, X, Z):
    w, l, deep, col = lake(kind, seed); b.clean()
    b.c(f"forceload add {X - 12} {Z - 12} {X + 20} {Z + 20}", f"tp @p {X + .5} {TOP + 8} {Z + .5}", "effect give @p slow_falling 20 0 true", "(2 s)", f"fill {X - 9} {TOP - 5} {Z - 9} {X + 14} {TOP} {Z + 14} stone", f"fill {X - 9} {TOP + 1} {Z - 9} {X + 14} {TOP + 12} {Z + 14} air")
    b.c("tick freeze", *(f"fill {X + x} {TOP - d + 1} {Z + z} {X + x} {TOP} {Z + z} water" for (x, z), d in col.items()), "tick unfreeze")
    b.c("item replace entity @p hotbar.0 with dirt 64", "item replace entity @p hotbar.1 with diamond_pickaxe", "item replace entity @p hotbar.2 with diamond_shovel", "item replace entity @p hotbar.3 with cobblestone 64", "effect clear @p", "effect give @p haste 1000 4 true", "effect give @p water_breathing 1000 0 true", "effect give @p resistance 1000 4 true", f"tp @p {X - 6}.5 {TOP + 1} {Z - 6}.5", "(1 s)")
    box = (X, TOP - deep + 1, Z, X + w - 1, TOP, Z + l - 1); b.mark(); b.t("#sel 1 {} {} {}".format(*box[:3]), "#sel 2 {} {} {}".format(*box[3:]), "#sel cleararea"); t = still = time.monotonic(); was = end = None
    while not end:
        time.sleep(.3); now = tuple(b.cells(*box).values()); said = b.said("Done building|Unable|Missing|ound no way|Pausing|only way to the rest"); still = time.monotonic() if now != was else still; was = now
        end = ("done" if any("Done" in x for x in said) else "paused") if said else "still" if time.monotonic() - still > 30 else "looping" if time.monotonic() - t > 150 else None
    if end != "done":
        big = b.cells(X - 3, TOP - deep, Z - 3, X + w + 2, TOP + 1, Z + l + 2); sign = lambda c: "~" if "water[level=0" in c or c == "water" else "-" if "water" in c else "." if "air" in c else "d" if "dirt" in c else "c" if "cobble" in c else "#"
        for y in range(TOP + 1, TOP - deep, -1): b.lab.say(f"  y {y - TOP:+d}: " + " ".join("".join(sign(big[x, y, z]) for x in range(X - 3, X + w + 3)) + "|" for z in range(Z - 3, Z + l + 3)))
        b.lab.say(f"  he's at {tuple(round(v - o, 1) for v, o in zip(b.pos(), (X, TOP, Z)))}, area x 0 to {w - 1}, z 0 to {l - 1}. " + " | ".join(b.chat()[-3:])[:300])
    left = [c for c in b.cells(*box).values() if "air" not in c]; water = sum("water" in c for c in left); b.t("#stop"); b.c(f"kill @e[type=item]")
    b.lab.say(f"LAKE {kind} {seed}: {end} after {time.monotonic() - t:.0f} s, {len(left)} left of {w * l * deep}, {water} of them water. " + " | ".join(x[11:] for x in b.said("Done building|Unable|ound no way|standing at|only way")[-2:])[:200])
    return end, len(left)


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("kind"); a.add_argument("--n", type=int, default=10); a.add_argument("--first", type=int, default=1); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build); got = []
        for kind in a.kind.split(","):
            for i in range(a.n): got.append((kind, *one(b, kind, a.first + i, 40 + 48 * (i % 8), 12000 + 48 * (i // 8))))
            mine = [g for g in got if g[0] == kind]; ends = {e: sum(g[1] == e for g in mine) for e in ("done", "paused", "still", "looping")}
            b.check(f"lakes {kind}", f"Clearing an area in {kind} lakes, {build}", ends["done"] == len(mine), f"{ends}, {sum(g[2] for g in mine)} blocks left", "all done")
        b.g.stop(); b.s.stop(); time.sleep(3)
