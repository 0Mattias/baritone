"""Jobs right beside lava, for the rule that he steps out of its way: second_look_hazards [ledge,wall,flow,ore,tunnel,low]
Counts for every start: done, health lost, seconds, blocks walked, how often he came back into a block that he had left, how often he stepped aside"""
import argparse, math, re, time
from batch import Batch, each
from parts.second_look import awake, watch, shown, want, have, END

SPOT = [0]


def spot(b, z0):
    "A fresh place for every start, 32 further on"
    SPOT[0] += 1; x = 8 + 40 * (SPOT[0] - 1); b.c(f"forceload add {x - 8} {z0 - 8} {x + 32} {z0 + 24}", "(1.5 s)"); return x


def go(b, name, box, what, n, at):
    b.c(f"tp @p {at}", "(3 s)"); shown(b, box, what, n); b.c("effect give @p instant_health 1 4 true", "(1 s)"); b.g.do(f"mark {name}"); b.mark(); return b.g.state()["tick"]


def sums(b, t):
    rows = [r for r in b.g.ticks() if r[0] >= t]; lost = sum(max(0, p[7] - q[7]) for p, q in zip(rows, rows[1:])); way = sum(math.hypot(p[3][0] - q[3][0], p[3][2] - q[3][2]) for p, q in zip(rows, rows[1:]))
    seen, back, last = set(), 0, None
    for r in rows:
        c = tuple(math.floor(v + .01) for v in r[3])
        if c != last: back += c in seen; seen.add(c); last = c
    aside, burn, other = len(b.said("Lava is coming")), len(b.said("Out of the fire")), len(b.said("swimming out"))
    return lost, f"lost {lost:.0f}, walked {way:.0f}, back into a block {back} times, stepped aside {aside}, out of the fire {burn}, swam out {other}, {sum('l' in r[10] for r in rows)} ticks in lava, {sum('b' in r[10] for r in rows)} on fire"


def report(b, number, doc, runs):
    good = sum(r[0] for r in runs); b.check(number, doc, good == len(runs), f"{good} of {len(runs)} done, health lost {' '.join(f'{r[1]:.0f}' for r in runs)}, seconds {' '.join(f'{r[2]:.0f}' for r in runs)}", "all, unhurt", [r[3] for r in runs])


def ledge(b):
    "#goto past a lava lake on a ledge one wide"
    runs = []
    for i, kind in enumerate(("straight", "bends", "steps", "straight, lava on both sides")):
        z = 1010; x = spot(b, z); b.walk(); b.c(f"fill {x - 1} -61 {z - 1} {x + 25} -56 {z + 9} stone", f"fill {x} -60 {z} {x + 24} -56 {z + 8} air", f"fill {x - 1} -63 {z - 1} {x + 25} -62 {z + 9} stone", f"fill {x + 3} -61 {z} {x + 21} -61 {z + 8} lava")
        if kind == "bends": b.c(f"fill {x + 3} -61 {z + 7} {x + 9} -61 {z + 7} stone", f"fill {x + 9} -61 {z + 3} {x + 9} -61 {z + 7} stone", f"fill {x + 9} -61 {z + 3} {x + 15} -61 {z + 3} stone", f"fill {x + 15} -61 {z + 3} {x + 15} -61 {z + 6} stone", f"fill {x + 15} -61 {z + 6} {x + 21} -61 {z + 6} stone")
        elif kind == "steps": b.c(f"fill {x + 3} -61 {z + 8} {x + 21} -61 {z + 8} stone", f"fill {x + 7} -60 {z + 8} {x + 9} -60 {z + 8} stone", f"fill {x + 14} -60 {z + 8} {x + 17} -60 {z + 8} stone")
        elif kind == "straight": b.c(f"fill {x + 3} -61 {z + 8} {x + 21} -61 {z + 8} stone")
        else: b.c(f"fill {x + 3} -61 {z + 4} {x + 21} -61 {z + 4} stone")
        t = go(b, f"ledge {kind}", (x, -61, z, x + 24, -61, z + 8), "lava", 100, f"{x + 1.5} -60 {z + 4.5} -90 0"); b.t(f"#goto {x + 23} -60 {z + 4}")
        s = watch(b, 40, "No path found|Unable", lambda s: abs(s["pos"][0] - x - 23.5) < .8 and abs(s["pos"][2] - z - 4.5) < .8); b.t("#stop"); lost, words = sums(b, t); runs.append((s.line == "there", lost, s.secs, f"{kind}: {s}; {words}")); b.c(f"fill {x} -61 {z} {x + 24} -61 {z + 8} stone")
    report(b, "ledge", ledge.__doc__, runs)


def ore(b):
    "#mine 3 diamond ores with a still pool of lava two blocks away"
    runs = []
    for i, kind in enumerate(("in the rock, one stone between", "in the floor beside a pool", "in the rock under lava, one stone between", "on the shore, the pool behind it")):
        z = 1110; x = spot(b, z); b.clean(); b.c(f"fill {x - 2} -63 {z - 2} {x + 14} -61 {z + 12} stone", f"fill {x - 2} -60 {z - 2} {x + 14} -54 {z + 12} air", "item replace entity @p hotbar.0 with iron_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64")
        if i in (0, 2): b.c(f"fill {x + 3} -60 {z} {x + 14} -54 {z + 10} stone")
        if i == 0: b.c(f"fill {x + 7} -60 {z + 4} {x + 9} -58 {z + 6} lava", f"fill {x + 5} -59 {z + 4} {x + 5} -59 {z + 6} diamond_ore")
        if i == 1: b.c(f"fill {x + 5} -61 {z + 3} {x + 9} -61 {z + 7} lava", f"fill {x + 5} -61 {z + 1} {x + 7} -61 {z + 1} diamond_ore")
        if i == 2: b.c(f"fill {x + 5} -57 {z + 3} {x + 9} -57 {z + 7} lava", f"fill {x + 6} -59 {z + 4} {x + 6} -59 {z + 6} diamond_ore")
        if i == 3: b.c(f"fill {x + 5} -61 {z + 2} {x + 9} -61 {z + 8} lava", f"fill {x + 7} -60 {z + 9} {x + 9} -60 {z + 9} diamond_ore", f"fill {x + 3} -60 {z + 10} {x + 14} -57 {z + 11} stone", f"fill {x + 11} -60 {z} {x + 12} -57 {z + 11} stone")
        t = go(b, f"ore {i}", (x, -61, z, x + 14, -55, z + 12), "diamond_ore", 3, f"{x + .5} -60 {z + 5.5} -90 0"); b.t("#mine 3 diamond_ore"); s = watch(b, 60, "No locations|Unable|Have 3|have 3", lambda s: b.count("diamond") >= 3); n = b.count("diamond"); b.t("#stop"); lost, words = sums(b, t)
        runs.append((n >= 3, lost, s.secs, f"{kind}: {n} diamonds, {s}; {words}")); b.c(f"fill {x - 2} -61 {z - 2} {x + 14} -54 {z + 12} air")
    report(b, "ore", ore.__doc__, runs)


def wall(b):
    "A wall 9 long and 3 high beside lava"
    runs = []
    for i, kind in enumerate(("beside a pool in the floor, from the pool's side", "beside a pool in the floor, from the other side", "beside a flow that runs into a hole, from its side", "between two pools", "beside a flow that runs into a hole, from the far side", "beside two such flows, from their side")):
        z = 1210; x = spot(b, z); b.clean(); b.c(f"fill {x - 2} -63 {z - 2} {x + 14} -61 {z + 14} stone", f"fill {x - 2} -60 {z - 2} {x + 14} -54 {z + 14} air", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.1 with iron_pickaxe"); n = 1
        if i in (0, 1, 3): b.c(f"fill {x + 3} -61 {z + 3} {x + 9} -61 {z + 5} lava"); n = 21
        if i == 3: b.c(f"fill {x + 3} -61 {z + 7} {x + 9} -61 {z + 9} lava"); n = 42
        if i in (2, 4, 5):
            for k in ((x + 6,) if i != 5 else (x + 4, x + 8)): b.c(f"setblock {k} -61 {z + 2} air", f"setblock {k} -60 {z + 4} lava")
            b.c("(6 s)")
        start = f"{x + .5} -60 {z + (11.5 if i in (1, 4) else 1.5)} -90 0"; box = (x + 2, -60, z + 6, x + 10, -58, z + 6); t = go(b, f"wall {i}", (x, -61, z, x + 14, -60, z + 14), "lava", n, start); c = b.cells(x, -60, z, x + 14, -60, z + 12); b.lab.say("  lava at his feet's height: " + " ".join(f"{p[0] - x},{p[2] - z}{re.sub('[^0-9]', '', v)}" for p, v in c.items() if "lava" in v)); want(b, *box, "cobblestone")
        s = watch(b, 90, END, still=(lambda: have(b, box, "cobblestone"), 25)); n = have(b, box, "cobblestone"); lost, words = sums(b, t); runs.append((bool(s.line and "Done" in s.line and n == 27), lost, s.secs, f"{kind}: {n} of 27, {s}; {words}")); b.t("#stop"); b.c(f"fill {x - 2} -61 {z - 2} {x + 14} -54 {z + 14} air")
    report(b, "wall", wall.__doc__, runs)


def tunnel(b, forms=("#tunnel", "#tunnel 3 3 14")):
    "#tunnel through rock with a pocket of lava"
    for form in forms:
        runs = []
        for i, kind in enumerate(("in the way", "beside it", "above it", "a big one beside and ahead")):
            z = 1310; x = spot(b, z); b.clean(); b.c(f"fill {x - 1} -63 {z - 2} {x + 22} -52 {z + 14} stone", f"fill {x} -60 {z + 5} {x + 2} -58 {z + 7} air", "item replace entity @p hotbar.0 with iron_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "item replace entity @p hotbar.2 with iron_shovel", "effect give @p haste 600 2 true"); w = 0 if form == "#tunnel" else 1
            b.c(*([f"fill {x + 8} -60 {z + 6} {x + 8} -59 {z + 6} lava"], [f"fill {x + 8} -60 {z + 7 + w} {x + 8} -59 {z + 7 + w} lava"], [f"fill {x + 8} {-58 + w} {z + 6} {x + 9} {-58 + w} {z + 6} lava"], [f"fill {x + 9} -60 {z + 6} {x + 11} -58 {z + 9} lava"])[i])
            t = go(b, f"tunnel {form} {i}", (x, -61, z, x + 22, -55, z + 14), "lava", 1, f"{x + 1.5} -60 {z + 6.5} -90 0"); b.t(form); box = (x + 1, -60, z + 5, x + 14, -58, z + 7); free = lambda: sum("stone" not in c for c in b.cells(*box).values())
            s = watch(b, 160, END + "|No path found", (lambda s: s["pos"][0] > x + 17) if form == "#tunnel" else None, still=(lambda: free() if form != "#tunnel" else round(b.g.state()["pos"][0]), 25)); b.t("#stop"); lost, words = sums(b, t); ok = s.line == "there" if form == "#tunnel" else bool(s.line and "Done" in s.line)
            runs.append((ok, lost, s.secs, f"lava {kind}: {s}, x {s.end[0] - x:.1f}; {words}")); b.c("effect clear @p", f"fill {x - 1} -60 {z - 2} {x + 22} -52 {z + 14} air")
        report(b, form.replace(" ", "_"), tunnel.__doc__, runs)


def past(b):
    "The wall in the low passage again, from four places"
    low(b, ("a wall of cobblestone",) * 4)


def wide(b):
    "Only the wide tunnel, twice"
    tunnel(b, ("#tunnel 3 3 14",) * 2)


def holes(b):
    "Not lava: a torch into a hole two deep, and what he digs out of the ground for it"
    runs = []
    for i, (item, tool) in enumerate((("torch", None), ("torch", "iron_pickaxe"), ("red_carpet", None), ("lantern", None), ("oak_planks", None), ("torch", "shaft"))):
        z = 1610; x = spot(b, z); b.clean(); deep = -58 if tool != "shaft" else -59; b.c(f"fill {x} -60 {z} {x + 10} -57 {z + 10} stone", f"fill {x + 5} {deep} {z + 5} {x + 5} -57 {z + 5} air", f"item replace entity @p hotbar.0 with {item} 8", "item replace entity @p hotbar.5 with dirt 64")
        if tool == "iron_pickaxe": b.c("item replace entity @p hotbar.2 with iron_pickaxe")
        box = (x, -60, z, x + 10, -57, z + 10); t = go(b, f"holes {i}", box, "stone", 480, f"{x + 7.5} -56 {z + 1.5} 0 20"); n0 = have(b, box, "stone"); want(b, x + 5, deep, z + 5, x + 5, deep, z + 5, item); s = watch(b, 60, END); time.sleep(1); b.t("#stop"); lost, words = sums(b, t); n1 = have(b, box, "stone"); there = b.passed(f"block {x + 5} {deep} {z + 5} {item}")
        gone = [f"{p[0] - x - 5} {p[1] + 57} {p[2] - z - 5}" for p, c in b.cells(*box).items() if "stone" not in c and (p[0], p[2]) != (x + 5, z + 5)]; runs.append((there and n1 == n0, lost, s.secs, f"{item} with {tool}: there {there}, {n0 - n1} blocks of the ground gone ({', '.join(gone)}), {s}; {words}")); b.c(f"fill {x} -60 {z} {x + 10} -57 {z + 10} air")
    report(b, "holes", holes.__doc__, runs)


def flow(b):
    "Lava from a bucket flows at him while he builds a wall"
    runs = []
    for i in range(5):
        z = 1410; x = spot(b, z); b.clean(); b.c(f"fill {x - 6} -63 {z - 6} {x + 20} -61 {z + 18} stone", f"fill {x - 6} -60 {z - 6} {x + 20} -54 {z + 18} air", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.2 with cobblestone 64", "item replace entity @p hotbar.1 with iron_pickaxe"); box = (x + 2, -60, z + 6, x + 12, -57, z + 6)
        t = go(b, f"flow {i}", (x, -61, z, x + 14, -61, z + 12), "stone", 100, f"{x + 7.5} -60 {z + (3.5 if i % 2 else 9.5)} 0 0"); want(b, *box, "cobblestone"); time.sleep((2, 3, 4, 5, 3)[i]); p = b.g.state()["pos"]; away = (3, 2, 3, 2, 1)[i]; side = 1 if p[2] > z + 6.5 else -1
        at = f"{math.floor(p[0])} -60 {math.floor(p[2]) + side * away}"; b.c(f"setblock {at} lava"); s = watch(b, 90, END, still=(lambda: have(b, box, "cobblestone"), 25)); n = have(b, box, "cobblestone"); lost, words = sums(b, t)
        runs.append((bool(s.line and "Done" in s.line and n == 44), lost, s.secs, f"lava {away} from him: {n} of 44, {s}; {words}")); b.t("#stop"); b.c(f"fill {x - 6} -60 {z - 6} {x + 20} -54 {z + 18} air")
    report(b, "flow", flow.__doc__, runs)


def low(b, kinds=("a wall of cobblestone", "a wall in place of obsidian", "a new floor", "ores in the wall")):
    "Work on foot in a low passage, one block wide, beside lava that stands still because it runs into holes"
    runs = []
    for at, kind in enumerate(kinds):
        i = 0 if kind == kinds[0] else at
        z = 1510; x = spot(b, z); b.clean(); b.c(f"fill {x - 1} -63 {z - 1} {x + 13} -55 {z + 9} stone", f"fill {x} -60 {z + 4} {x + 12} -58 {z + 6} air", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.1 with diamond_pickaxe[enchantments={levels:{'minecraft:efficiency':5}}]")
        for k in (3, 6, 9): b.c(f"fill {x + k} -60 {z + 2} {x + k} -59 {z + 3} air", f"setblock {x + k} -61 {z + 2} air", f"setblock {x + k} -60 {z + 4} lava")
        if i in (0, 2): b.c(f"fill {x + 2} -60 {z + 6} {x + 10} -58 {z + 6} air")
        if i == 1: b.c(f"fill {x} -60 {z + 6} {x + 12} -58 {z + 6} stone", f"fill {x + 2} -60 {z + 6} {x + 10} -59 {z + 6} obsidian")
        if i == 3: b.c(f"fill {x} -60 {z + 6} {x + 12} -58 {z + 6} stone", f"fill {x + 2} -59 {z + 7} {x + 10} -59 {z + 7} diamond_ore")
        b.c("(6 s)"); box = (x + 2, -61, z + 5, x + 10, -61, z + 5) if i == 2 else (x + 2, -60, z + 6, x + 10, -59, z + 6); t = go(b, f"low {i}", (x, -61, z, x + 12, -57, z + 8), "lava", 6, f"{x + (11.5, .5, 7.5, 4.5)[at if i == 0 else 0]} -60 {z + 5.5} 90 0"); c = b.cells(x, -60, z, x + 12, -60, z + 8); b.lab.say("  lava at his feet's height: " + " ".join(f"{p[0] - x},{p[2] - z}{re.sub('[^0-9]', '', v)}" for p, v in c.items() if "lava" in v))
        if i < 3: want(b, *box, "cobblestone"); s = watch(b, 180, END, still=(lambda: tuple(b.cells(*box).values()), 35)); n = have(b, box, "cobblestone"); m = len(b.cells(*box)); ok = bool(s.line and "Done" in s.line and n == m)
        else: b.t("#mine 9 diamond_ore"); m = 9; s = watch(b, 120, "No locations|Unable", lambda s: b.count("diamond") >= 9, still=(lambda: b.count("diamond"), 35)); n = b.count("diamond"); ok = n >= 9
        lost, words = sums(b, t); runs.append((ok, lost, s.secs, f"{kind}: {n} of {m}, {s}; {words}")); b.t("#stop"); b.c(f"fill {x - 1} -61 {z - 1} {x + 13} -55 {z + 9} air")
    report(b, "low", low.__doc__, runs)


CHECKS = [("ledge", ledge), ("wall", wall), ("flow", flow), ("ore", ore), ("tunnel", tunnel), ("low", low), ("wide", wide), ("holes", holes), ("past", past)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="ledge,wall,flow,ore,tunnel,low"); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        SPOT[0] = 0; b = Batch(lab, build); awake(b); each(b, CHECKS, q.only.split(",")); b.g.stop(); b.s.stop()
