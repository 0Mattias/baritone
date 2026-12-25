"""Moments of the town's real build in which a bot stood still, set up again: town_again [n,n] . The bot gets what is missing in that layer and 100 seconds, and nobody nudges it"""
import argparse, collections, gzip, json, pathlib, time
from batch import Batch
HERE = pathlib.Path(__file__).parent; OFF = (-120, -82, 6350); FLOOR = -61
SET = ("allowInventory true", "buildIgnoreProperties open,north,south,east,west,up,down,signal_fire,lit", "allowParkour false")


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("which", nargs="?", default=""); a.add_argument("--seconds", type=int, default=100); a = a.parse_args(more)
    scenes = json.load(gzip.open(HERE / "town_scenes.json.gz", "rt")); which = [int(n) for n in a.which.split(",")] if a.which else [i for i, s in enumerate(scenes) if s["todo"]]
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"=== {build} ==="); b = Batch(lab, build); b.c("forceload add -40 6340 40 6463", "gamerule doMobSpawning false", "gamerule randomTickSpeed 0", "(4 s)"); res = {}
        for i in which:
            s = scenes[i]; x1, y1, z1, x2, y2, z2 = s["box"]; px1, _, pz1, px2, top, pz2 = s["part"]; w, l = x2 - x1 + 1, z2 - z1 + 1
            to = lambda x, y, z: f"{x + OFF[0]} {y + OFF[1]} {z + OFF[2]}"; todo = {tuple(t[:3]): t[3] for t in s["todo"]}; b.clean()
            cells = {(x, y, z): s["names"][s["cells"][((y - y1) * l + z - z1) * w + x - x1]] for y in range(y1, y2 + 1) for z in range(z1, z2 + 1) for x in range(x1, x2 + 1)}
            b.c("gamerule doTileDrops false", "gamerule doMobSpawning false", *(f"fill -40 {y} {zz} 40 {y + 3} {zz + 39} air" for y in range(-60, -28, 4) for zz in (6385, 6425)), f"fill -40 {FLOOR} 6385 40 {FLOOR} 6463 stone")
            # in rows of the same block, what hangs on others last
            rows = []
            for y in range(y1, y2 + 1):
                for z in range(z1, z2 + 1):
                    x = x1
                    while x <= x2:
                        e = x
                        while e < x2 and cells[e + 1, y, z] == cells[x, y, z]: e += 1
                        if cells[x, y, z] != "air": rows.append((any(k in cells[x, y, z] for k in ("ladder", "torch", "lantern", "trapdoor", "carpet", "door", "campfire", "vine")), f"fill {to(x, y, z)} {to(e, y, z)} {cells[x, y, z]}"))
                        x = e + 1
            for late in (False, True): b.c(*(c for h, c in rows if h == late))
            # the layer as it's meant to be, beside it
            up = 60; b.c(*(f"clone {to(px1, y, pz1)} {to(px2, y, pz2)} {px1 + OFF[0]} {y + OFF[1]} {pz1 + OFF[2] + up}" for y in range(s["part"][1], top + 1)), *(f"setblock {x + OFF[0]} {y + OFF[1]} {z + OFF[2] + up} {c}" for (x, y, z), c in todo.items()), "gamerule doTileDrops true", "kill @e[type=item]")
            need = collections.Counter(c.split("[")[0] for c in todo.values() if c != "air"); things = ["diamond_pickaxe", "diamond_axe", "diamond_shovel"] + [f"{k} {min(64, n + 6)}" for k, n in need.most_common()] + ["dirt 64", "dirt 64"]
            bx, by, bz = s["bot"]; b.c(*(f"item replace entity @p {'hotbar.' + str(n) if n < 9 else 'inventory.' + str(n - 9)} with {t}" for n, t in enumerate(things)), f"tp @p {bx + OFF[0]:.2f} {by + OFF[1] + .1:.2f} {bz + OFF[2]:.2f}", "(2 s)")
            b.t(*("#" + q for q in SET)); left = lambda: [p for p, c in todo.items() if not b.passed(f"block {to(*p)} {c.split('[')[0]}")]
            m = lambda p: f"{p[0] + OFF[0]} {p[1] + OFF[1]} {p[2] + OFF[2] + up}"; one = (px1, s["part"][1], pz1); b.mark()
            b.t("#sel clear", f"#sel 1 {m(one)}", f"#sel 2 {m((px2, top, pz2))}", f"#sel copy {m(one)}", f"#sel paste {to(*one)}"); t = time.monotonic(); said = b.wait("(?i)Done building|pausing", a.seconds); t = time.monotonic() - t; q = left(); n = sum("Starting to search" in c for c in b.chat()); why = [c for c in b.chat() if "x Block" in c][-4:]; b.t("#stop")
            res[s["name"]] = (len(todo), len(q), round(t)); lab.say(f"  {i} {s['name']}: {len(todo)} to do, {len(q)} left after {t:.0f} s, {n} searches, {str(said)[:60]} {[(p, todo[p]) for p in q[:4]]} {why}"[:900])
        b.check("town_again", __doc__.split(":")[0], True, f"(to do, left, seconds) {res}", "as few left as can be")
        for g in lab.games: g.stop()
