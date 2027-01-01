"""Random little builds: known_P [random,never,exact,air,stairs] [--n N] [--first N] [--seeds 117,125]
random and exact as in known_E, without what can't stand in the game at all (a lantern on a lantern or on air, a carpet on air): those are in never.
Whole = everything as ordered. Clean = whole, and nothing dug out or left standing beside it"""
import argparse, itertools, random, re, threading, time
from batch import Batch, each
from parts import known_E as E
from parts.second_look import awake

SEEDS = [None]
HOLDS = ("stone", "cobblestone", "oak_planks", "glass", "oak_log", "furnace", "piston", "oak_slab[type=top]")


def plan(seed):
    r = random.Random(1000 + seed); w, h, l = r.randint(1, 5), r.randint(1, 3), r.randint(1, 5); dense = .3 + .7 * r.random(); kinds = r.sample(E.MIX, r.randint(1, 4)); p = {}
    for j in range(h):
        for i in range(w):
            for k in range(l):
                if r.random() < dense: p[i, j, k] = r.choice(kinds)
    start = r.choice(("{x-3}.5 {y} {z1}.5 -90 0", "{x6}.5 {y} {z6}.5 135 0")); before = []
    if r.random() < .3: before = ["fill {x} {y} {z" + str(l) + "} {x" + str(w) + "} {y" + str(h) + "} {z" + str(l) + "} stone"]
    return (w, h, l), p, kinds, start, before


def never(p):
    "What has nothing to stand on"
    out = []
    for (i, j, k), s in p.items():
        below = p.get((i, j - 1, k)) if j else "stone"
        if s == "lantern" and not (below and (below.startswith(HOLDS) or "half=top" in below)) or s == "red_carpet" and not below: out.append((i, j, k))
    return out


def one(b, seed):
    size, p, kinds, start, before = plan(seed); used = sorted({s.split("[")[0] for s in p.values()})
    return E.job(b, f"seed {seed}, {'x'.join(map(str, size))} {' '.join(kinds)}", size, [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {s}" for (i, j, k), s in p.items()] or ["setblock {x} {y} {z} cobblestone"], before,
                 [*([f"{u} 64" for u in used][:5] or ["cobblestone 64"]), *([] if "cobblestone" in used else ["cobblestone 64"]), "diamond_pickaxe"], start, int(__import__("os").environ.get("LIMIT", 120)))


def trail(b, fly=lambda b: report(b, "trail", trail.__doc__, [one(b, s) for s in SEEDS[0]])):
    "What he does with the builds of --seeds, one at a time: every block that changes, where he stands, and every new line of the chat"
    from parts import known_K as K
    real = E.watch
    def look(b, seconds, end):
        x = 8 + 32 * (E.SPOT[0] % 40); box = x - 6, -61, E.Z - 6, x + 10, -53, E.Z + 10; old = b.cells(*box); t0 = time.monotonic(); out, seen, at = [], len(b.chat()), None; got = []; th = threading.Thread(target=lambda: got.append(real(b, seconds, end))); th.start()
        while th.is_alive() and len(out) < 900:
            now = b.cells(*box); t = f"{time.monotonic() - t0:.1f}"; p = b.g.state()["pos"]; p = tuple(round(v - o, 1) for v, o in zip(p, (x, -60, E.Z)))
            out += [f"{t} [{q[0] - x},{q[1] + 60},{q[2] - E.Z} {old[q]}>{now[q]}]" for q in now if now[q] != old[q]]; old = now
            if at is None or sum(abs(a - c) for a, c in zip(p, at)) > .4: out.append(f"{t} at {p[0]} {p[1]} {p[2]}"); at = p
            c = b.chat(); out += [f"{t} CHAT {l[11:180]}" for l in c[seen:]]; seen = len(c); time.sleep(.05)
        th.join(); (b.lab.out / f"trail-{E.SPOT[0]}.txt").write_text("\n".join(out)); short = [l for l in out if not re.search("CHAT .*(movements considered|Favoring|for path|a path|within loaded|cached region|Skipping|All done|SplicedPath|Took )", l)]
        near = [l for i, l in enumerate(short) if " at " not in l or i + 1 < len(short) and " at " not in short[i + 1]]
        for l in near[:200] + near[200:][-60:]: b.lab.say("    " + l.replace("oak_", "").replace("axis=", "").replace("facing=", "")[:150])
        return got[0]
    E.watch = look
    try: fly(b)
    finally: E.watch = real


def exacttrail(b):
    "The same with the builds of --seeds that have exactly as many as they take"
    def fly(b):
        for E.FIRST[0] in SEEDS[0]: E.N[0] = 1; E.exact(b)
    trail(b, fly)


def boxtrail(b):
    "The same with the closed houses of known_E: --first 10 --n 1 is the last of them"
    trail(b, E.box)


def report(b, number, doc, runs, whole=lambda r: r["done"] and r["right"] == r["all"]):
    good = [r for r in runs if whole(r)]; clean = [r for r in good if not r["dug"] and not r["left"]]
    for r in runs: b.lab.say("  " + r["line"])
    b.lab.result(number, doc, len(clean) == len(runs), f"{len(good)} of {len(runs)} whole, {len(clean)} of them clean, {sum(r['dug'] for r in runs)} blocks dug beside it, {sum(r['left'] for r in runs)} left there, {sum(r['secs'] for r in runs):.0f} s together", "all clean", [r["line"] for r in runs if r not in clean])


def seeds(want):
    return SEEDS[0] or list(itertools.islice((s for s in itertools.count(E.FIRST[0]) if bool(never(plan(s)[1])) == want), E.N[0] or 20))


def randoms(b):
    "Random little builds that can stand, with enough of everything"
    report(b, "random", randoms.__doc__, [one(b, s) for s in seeds(False)])


def nevers(b):
    "Random little builds in which some lanterns or carpets have nothing to stand on: the rest gets built, and nothing else stays"
    want = seeds(True); report(b, "never", nevers.__doc__, [one(b, s) | {"lacks": len(never(plan(s)[1]))} for s in want], lambda r: not r["done"] and "None after" not in r["line"] and r["right"] >= r["all"] - r["lacks"])


def air(b):
    "Observers, pistons and furnaces that touch nothing, one or two above the ground"
    runs = []
    for item, facing, up in E.some(list(itertools.product(("observer", "piston", "furnace"), ("east", "west", "north", "south", "up", "down"), (1, 2)))):
        if item == "furnace" and facing in ("up", "down") or up == 1 and (item, facing) in (("observer", "up"), ("piston", "down")): continue
        runs.append(E.job(b, f"{item} {facing}, {up} up", (1, 1 + up, 1), [f"setblock {{x}} {{y{up}}} {{z}} {item}[facing={facing}]"], [], [f"{item} 8", *E.STONE], "{x-4}.5 {y} {z2}.5 -90 0", 45))
    report(b, "air", air.__doc__, runs)


def turned(b):
    "Upper trapdoors, upper stairs and upper slabs that touch nothing, one or two above the ground"
    runs = []
    for (item, state), facing, up in E.some(list(itertools.product((("oak_trapdoor", "oak_trapdoor[half=top,facing=F]"), ("oak_trapdoor", "oak_trapdoor[half=bottom,facing=F]"), ("oak_stairs", "oak_stairs[half=top,facing=F]"), ("oak_slab", "oak_slab[type=top]")), ("east", "west", "north", "south"), (1, 2)))):
        if item == "oak_slab" and facing != "east": continue
        runs.append(E.job(b, f"{state.replace('F', facing)}, {up} up", (1, 1 + up, 1), [f"setblock {{x}} {{y{up}}} {{z}} {state.replace('F', facing)}"], [], [f"{item} 8", *E.STONE], "{x-4}.5 {y} {z2}.5 -90 0", 45))
    report(b, "turned", turned.__doc__, runs)


def exact(b):
    E.exact(b)


def exactfive(b):
    "Five times each of --seeds with exactly as many as they take"
    n, first = E.N[0], E.FIRST[0]; runs = []; real = E.report; E.report = lambda b, number, doc, got, *more: runs.extend(got)
    try:
        for s in SEEDS[0] * 5: E.FIRST[0], E.N[0] = s, 1; E.exact(b)
    finally: E.report = real; E.N[0], E.FIRST[0] = n, first
    real(b, "exactfive", exactfive.__doc__, runs)


def exact50(b):
    "exact, whatever --n and --first say"
    n, first = E.N[0], E.FIRST[0]; E.N[0], E.FIRST[0] = 50, 0
    try: E.exact(b)
    finally: E.N[0], E.FIRST[0] = n, first


CHECKS = [("trail", trail), ("random", randoms), ("never", nevers), ("air", air), ("turned", turned), ("exact", exact), ("exactfive", exactfive), ("exact50", exact50), ("exacttrail", exacttrail), ("boxtrail", boxtrail)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="random"); p.add_argument("--n", type=int); p.add_argument("--first", type=int, default=0); p.add_argument("--seeds"); q = p.parse_args(more); E.N[0], E.FIRST[0] = q.n, q.first; SEEDS[0] = [int(s) for s in q.seeds.split(",")] if q.seeds else None
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in q.only.split(","): each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
