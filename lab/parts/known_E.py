"""Placing blocks where there's hardly room for it: known_E [holes,rooms,shell,box,air,exact,random] [--n N] [--first N]
With "NEW vs OLD" both builds fly the same scenes, one after the other. Everything is ordered with #sel copy and #sel paste, so a block counts only the right way round.
Counted for every start: done, blocks right, dug out of the ground or the walls and not put back, left standing beside the build, seconds, and whether he ends up shut in"""
import argparse, itertools, random, re, time
from batch import Batch, each
from parts.second_look import awake, watch, END

SPOT, N, FIRST = [0], [None], [0]
Z = 1610


def same(have, wanted): return have == wanted


def shut(cells, pos):
    "Whether there's no way out from there, on foot or through a hole that a player fits in"
    free = lambda p: re.match(r"air|cave_air|.*torch|.*carpet|short_grass", cells.get(p, "stone")); at = tuple(int(v // 1) for v in (pos[0], pos[1] + .13, pos[2])); seen, todo = {at}, [at]
    while todo:
        x, y, z = todo.pop()
        if (x, y, z) not in cells or y > -50: return False
        for d in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, 1, 0), (0, -1, 0)):
            p = (x + d[0], y + d[1], z + d[2])
            if p not in cells: return False
            if p not in seen and free(p) and free((p[0], p[1] + 1, p[2])): seen.add(p); todo.append(p)
    return True


def job(b, name, size, plan, before, bag, start, seconds=60, extra=()):
    """plan and before are commands with {x} {y} {z} for the corner of the build, plan is built 24 further on and copied from there. Gives (ok, line)"""
    SPOT[0] += 1; x = 8 + 32 * (SPOT[0] % 40); y = -60; b.clean("#allowInventory false", *extra); w, h, l = size; b.c(f"forceload add {x - 10} {Z - 10} {x + 20} {Z + 40}", f"tp @p {x - 6}.5 -60 {Z - 6}.5", "(1 s)", f"fill {x - 9} -64 {Z - 9} {x + 18} -61 {Z + 38} stone", f"fill {x - 9} -60 {Z - 9} {x + 18} -48 {Z + 38} air")
    at = lambda cmd, dz=0, dy=0: re.sub(r"\{([xyz])([+-]?\d*)\}", lambda m: str({"x": x, "y": y + dy, "z": Z + dz}[m[1]] + int(m[2] or 0)), cmd)
    b.c(*(at(c, 24) for c in plan), *(at(c) for c in before), *(f"item replace entity @p {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {t}" for i, t in enumerate(bag) if t), at(f"tp @p {start}"), "(2 s)")
    wanted = b.cells(x, y, Z + 24, x + w - 1, y + h - 1, Z + 24 + l - 1); old = b.cells(x - 9, -64, Z - 9, x + 17, -49, Z + 18); b.g.do(f"mark {name}"); b.mark()
    b.t(f"#sel 1 {x} {y} {Z + 24}", f"#sel 2 {x + w - 1} {y + h - 1} {Z + 24 + l - 1}", f"#sel copy {x} {y} {Z + 24}", f"#sel paste {x} {y} {Z}"); s = watch(b, seconds, END + "|only the hotbar is used"); time.sleep(.6); b.t("#stop"); time.sleep(.3)
    now = b.cells(x - 9, -64, Z - 9, x + 17, -49, Z + 18); wrong = [f"{p[0] - x} {p[1] - y} {p[2] - Z - 24} {now.get((p[0], p[1], p[2] - 24))} for {c}" for p, c in wanted.items() if now.get((p[0], p[1], p[2] - 24)) != c]
    out = [p for p in old if not (0 <= p[0] - x < w and 0 <= p[1] - y < h and 0 <= p[2] - Z < l) and re.sub(r"\[.*", "", old[p]) != re.sub(r"\[.*", "", now[p])]
    dug = [p for p in out if old[p] != "air"]; left = [p for p in out if old[p] == "air"]; inside = shut(now, s.end) if s.end else None; done = bool(s.line and "Done" in s.line)
    b.t("#sel clear"); b.c(f"forceload remove {x - 10} {Z - 10} {x + 20} {Z + 40}")
    show = lambda ps: " ".join(f"{p[0] - x},{p[1] - y},{p[2] - Z}" for p in ps[:6])
    return dict(name=name, done=done, right=len(wanted) - len(wrong), all=len(wanted), dug=len(dug), left=len(left), secs=s.secs, inside=inside, line=f"{name}: {'done' if done else s.line} after {s.secs:.0f} s, {len(wrong)} of {len(wanted)} wrong ({'; '.join(wrong[:3])}), dug {len(dug)} ({show(dug)}), left {len(left)} ({show(left)}){', SHUT IN' if inside else ''}{', DIED' if s.died else ''}")


def report(b, number, doc, runs, fine=lambda r: r["done"] and r["right"] == r["all"]):
    good = sum(fine(r) for r in runs); b.lab.say(*(f"  {r['line']}" for r in runs)) if False else [b.lab.say("  " + r["line"]) for r in runs]
    b.lab.result(number, doc, good == len(runs), f"{good} of {len(runs)} done and right, {sum(r['dug'] for r in runs)} blocks dug beside it, {sum(r['left'] for r in runs)} left there, {sum(bool(r['inside']) for r in runs)} times shut in, {sum(r['secs'] for r in runs):.0f} s together", "all", [r["line"] for r in runs if not fine(r)])


def some(jobs): return jobs[FIRST[0]:][:N[0]]


THINGS = [("torch", "torch"), ("lantern", "lantern"), ("red_carpet", "red_carpet"), ("furnace", "furnace[facing=north]"), ("chest", "chest[facing=east]"), ("oak_stairs", "oak_stairs[facing=west]"), ("oak_stairs", "oak_stairs[facing=south,half=top]"), ("oak_slab", "oak_slab[type=top]")]
STONE = ["cobblestone 64", "diamond_pickaxe"]


def holes(b):
    "One thing at the bottom of a hole one wide, one to four deep"
    for deep in (1, 2, 3, 4):
        runs = []
        for (item, state), start in some(list(itertools.product(THINGS, ("{x2}.5 {y" + str(deep) + "} {z4}.5 180 20", "{x-4}.5 {y" + str(deep) + "} {z1}.5 -90 20")))):
            ground = [f"fill {{x-6}} {{y0}} {{z-6}} {{x7}} {{y{deep - 1}}} {{z7}} stone", f"fill {{x0}} {{y0}} {{z0}} {{x0}} {{y{deep - 1}}} {{z0}} air"]
            runs.append(job(b, f"{state} {deep} deep", (1, 1, 1), [f"setblock {{x}} {{y}} {{z-1}} stone", f"setblock {{x}} {{y}} {{z}} {state}"], ground, [f"{item} 8", *STONE], start))
        report(b, f"holes {deep}", holes.__doc__, runs)


def rooms(b):
    "One thing in a closed room of 3x3x2, whose walls aren't part of the order"
    runs = []
    for (item, state), start in some(list(itertools.product(THINGS, ("{x-5}.5 {y} {z1}.5 -90 0", "{x0}.5 {y4} {z0}.5 0 0")))):
        runs.append(job(b, f"{state} from {'the roof' if 'y4' in start else 'outside'}", (1, 1, 1), [f"setblock {{x}} {{y}} {{z}} {state}"], ["fill {x-2} {y} {z-2} {x2} {y3} {z2} cobblestone", "fill {x-1} {y1} {z-1} {x1} {y2} {z1} air", "fill {x-1} {y0} {z-1} {x1} {y0} {z1} air"], [f"{item} 8", *STONE], start.replace("{y4}", "{y4}")))
    report(b, "rooms", rooms.__doc__, runs)


FULL = ["fill {x} {y} {z} {x4} {y3} {z4} cobblestone", "fill {x1} {y1} {z1} {x3} {y2} {z3} air"]
INSIDE = [("furnace", ["setblock {x1} {y1} {z1} furnace[facing=south]"]), ("chest", ["setblock {x3} {y1} {z2} chest[facing=west]"]), ("oak_stairs", ["setblock {x2} {y1} {z3} oak_stairs[facing=south]"]), ("oak_slab", ["setblock {x1} {y2} {z3} oak_slab[type=top]"]), ("torch", ["setblock {x2} {y1} {z2} torch"])]
STARTS = ("{x-4}.5 {y} {z2}.5 -90 0", "{x2}.5 {y4} {z2}.5 0 0", "{x8}.5 {y} {z-3}.5 30 0")


def shell(b):
    "A closed house that stands, and lacks one thing inside"
    runs = []
    for (item, put), start in some(list(itertools.product(INSIDE, STARTS))): runs.append(job(b, f"{put[0].split()[-1]} from {start.split()[0]}", (5, 4, 5), [*FULL, *put], FULL, [f"{item} 8", *STONE], start, 90))
    report(b, "shell", shell.__doc__, runs)


def box(b):
    "A closed house from nothing, empty or with things in it, and one that only lacks a hole in the roof, begun from inside"
    runs = []; jobs = [(f"empty from {s.split()[0]}", FULL, [], s) for s in STARTS] + [(f"furnished from {s.split()[0]}", [*FULL, *INSIDE[0][1], *INSIDE[1][1]], [], s) for s in STARTS]
    jobs += [("hole in the roof, he's below it", FULL, [*FULL, "setblock {x2} {y3} {z2} air"], "{x2}.5 {y1} {z2}.5 0 0"), ("hole in the roof, he's in the corner", FULL, [*FULL, "setblock {x3} {y3} {z2} air"], "{x1}.5 {y1} {z1}.5 0 0"), ("hole in the roof, he's on it", FULL, [*FULL, "setblock {x2} {y3} {z2} air"], "{x1}.5 {y4} {z1}.5 0 0"), ("dirt inside", FULL, [*FULL, "setblock {x2} {y1} {z2} dirt"], STARTS[0]), ("dirt inside, he's on the roof", FULL, [*FULL, "setblock {x2} {y1} {z1} dirt"], STARTS[1])]
    for name, plan, before, start in some(jobs): runs.append(job(b, name, (5, 4, 5), plan, before, ["cobblestone 64", "cobblestone 64", "furnace 4", "chest 4", "diamond_pickaxe", "dirt 32"], start, 120))
    report(b, "box", box.__doc__, runs, lambda r: r["done"] and r["right"] == r["all"] and not r["inside"])


def air(b):
    "Observers and pistons that touch nothing, one or two above the ground"
    runs = []
    for item, facing, up in some(list(itertools.product(("observer", "piston", "furnace"), ("east", "west", "north", "south", "up", "down"), (1, 2)))):
        if item == "furnace" and facing in ("up", "down"): continue
        runs.append(job(b, f"{item} {facing}, {up} up", (1, 1 + up, 1), [f"setblock {{x}} {{y{up}}} {{z}} {item}[facing={facing}]"], [], [f"{item} 8", *STONE], "{x-4}.5 {y} {z2}.5 -90 0", 45))
    report(b, "air", air.__doc__, runs)


def exact(b):
    "Little builds of cobbled deepslate with exactly as many as they take"
    runs = []
    for seed in range(FIRST[0], FIRST[0] + (N[0] or 24)):
        r = random.Random(seed); w, h, l = r.randint(1, 5), r.randint(2, 3), r.randint(1, 5); dense = .4 + .6 * r.random(); on = [(i, j, k) for j in range(h) for i in range(w) for k in range(l) if r.random() < dense] or [(0, 0, 0)]
        runs.append(job(b, f"seed {seed}, {len(on)}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} cobbled_deepslate" for i, j, k in on], [], [f"cobbled_deepslate {len(on) if len(on) < 65 else 64}", *([f"cobbled_deepslate {len(on) - 64}"] if len(on) > 64 else []), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0", 90))
    report(b, "exact", exact.__doc__, runs)


MIX = ["cobblestone", "oak_planks", "glass", "oak_log", "oak_log[axis=x]", "oak_log[axis=z]", "oak_slab", "oak_slab[type=top]", "furnace[facing=north]", "furnace[facing=east]", "oak_stairs[facing=west]", "oak_stairs[facing=north,half=top]", "oak_stairs[facing=south]", "oak_stairs[facing=east,half=top]", "chest[facing=south]", "red_carpet", "lantern", "piston[facing=up]"]


def mixed(b, number, doc, inbag=False, fine=None):
    runs = []
    for seed in range(FIRST[0], FIRST[0] + (N[0] or 30)):
        r = random.Random(1000 + seed); w, h, l = r.randint(1, 5), r.randint(1, 3), r.randint(1, 5); dense = .3 + .7 * r.random(); kinds = r.sample(MIX, r.randint(1, 4)); plan, used = [], set()
        for j in range(h):
            for i in range(w):
                for k in range(l):
                    if r.random() < dense: s = r.choice(kinds); plan.append(f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {s}"); used.add(s.split("[")[0])
        kinds_used = sorted(used); r.shuffle(kinds_used) if inbag else None; bag = [f"{u} 64" for u in kinds_used][:5]; deep = bag.pop() if inbag and bag else None; start = r.choice(("{x-3}.5 {y} {z1}.5 -90 0", "{x6}.5 {y} {z6}.5 135 0")); before = []
        if r.random() < .3: before = ["fill {x} {y} {z" + str(l) + "} {x" + str(w) + "} {y" + str(h) + "} {z" + str(l) + "} stone"]
        runs.append(job(b, f"seed {seed}, {w}x{h}x{l} {' '.join(kinds)}", (w, h, l), plan or ["setblock {x} {y} {z} cobblestone"], before, [*(bag or ["cobblestone 64"]), *([] if "cobblestone" in used else ["cobblestone 64"]), "diamond_pickaxe"] if not deep else [*(x := [*bag, "dirt 64", "diamond_pickaxe"]), *[None] * (12 - len(x)), deep], start, 90 if inbag else 120))
    report(b, number, doc, runs, *([fine] if fine else []))


def randoms(b):
    "Random little builds, with enough of everything"
    mixed(b, "random", randoms.__doc__)


def backpack(b):
    "Random little builds, with one of the kinds only in the backpack: has to end by itself, with that kind missing"
    mixed(b, "bag", backpack.__doc__, True, lambda r: "Pausing" in r["line"] or "only the hotbar" in r["line"] or r["done"])


CHECKS = [("holes", holes), ("rooms", rooms), ("shell", shell), ("box", box), ("air", air), ("exact", exact), ("random", randoms), ("bag", backpack)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="holes,rooms,shell,box"); p.add_argument("--n", type=int); p.add_argument("--first", type=int, default=0); q = p.parse_args(more); N[0], FIRST[0] = q.n, q.first; only = q.only.split(",")
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in only: each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
