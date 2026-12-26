"""Little builds with exactly as many blocks as they take: known_T [exact,mixed,thrown] [--n N] [--first N]
Writes down every block that comes or goes while he builds, with where he stands and how many he still has, and what lies around at the end"""
import argparse, random, re, time
from batch import Batch, each
from parts import known_E as E
from parts.second_look import awake

WHAT = "cobbled_deepslate"


def spy(b, x, z):
    """Goes in for known_E's watch: the same, and notes what changes in the box while it waits"""
    import parts.second_look as L
    box = (x - 9, -61, z - 9, x + 17, -50, z + 18); notes = []
    def go(b2, seconds, words):
        was = [b.cells(*box)]; t0 = time.monotonic()
        def look(s):
            now = b.cells(*box)
            for p, c in now.items():
                if c != was[0].get(p): notes.append(f"{time.monotonic() - t0:.1f} s at {' '.join(f'{v:.1f}' for v in s['pos'])}: {p[0] - x},{p[1] + 60},{p[2] - z} {was[0].get(p)} -> {c}")
            was[0] = now; return False
        return L.watch(b2, seconds, words, also=look)
    return go, notes


def one(b, name, size, plan, bag, start, before=()):
    x = 8 + 32 * ((E.SPOT[0] + 1) % 40); real = E.watch; E.watch, notes = spy(b, x, E.Z)
    try: r = E.job(b, name, size, plan, list(before), bag, start, 90)
    finally: E.watch = real
    r["ok"] = r["done"] and r["right"] == r["all"]
    lie = b.c("execute as @e[type=item] run data get entity @s Pos", "execute as @e[type=item] run data get entity @s Item.id"); b.lab.say(f"  {r['line']}")
    if not r["ok"]:
        has = b.count(WHAT)
        for line in (f"has {has} left. Lying there (x less {x}, z less {E.Z}): {str(lie)[:300]!r}", *notes[-40:], *b.chat()[-12:]): b.lab.say("    " + line)
    b.c("kill @e[type=item]"); return r


def shape(seed):
    r = random.Random(seed); w, h, l = r.randint(1, 5), r.randint(2, 3), r.randint(1, 5); dense = .4 + .6 * r.random()
    return w, h, l, [(i, j, k) for j in range(h) for i in range(w) for k in range(l) if r.random() < dense] or [(0, 0, 0)]


def exact(b):
    "Little builds of cobbled deepslate with exactly as many as they take"
    runs = []
    for seed in range(E.FIRST[0], E.FIRST[0] + (E.N[0] or 40)):
        w, h, l, on = shape(seed); n = len(on)
        runs.append(one(b, f"seed {seed}, {n}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {WHAT}" for i, j, k in on], [f"{WHAT} {min(n, 64)}", *([f"{WHAT} {n - 64}"] if n > 64 else []), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0"))
    bad = [r["line"] for r in runs if not r["ok"]]; b.lab.result("exact", exact.__doc__, not bad, f"{len(runs) - len(bad)} of {len(runs)} done and right, {sum(r['left'] for r in runs)} left there, {sum(r['dug'] for r in runs)} dug, {sum(r['secs'] for r in runs):.0f} s together", "all", bad)


def short(b):
    "The same with three too few: has to end by itself, with only those three missing"
    runs = []; k = 0
    for seed in range(E.FIRST[0], E.FIRST[0] + (E.N[0] or 40) // 2):
        w, h, l, on = shape(seed); n = len(on) - 3
        if n < 1: continue
        r = one(b, f"seed {seed}, {n} of {n + 3}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {WHAT}" for i, j, k in on], [f"{WHAT} {min(n, 64)}", *([f"{WHAT} {n - 64}"] if n > 64 else []), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0")
        r["ok"] = "Pausing" in r["line"] and r["all"] - r["right"] == 3; runs.append(r)
    bad = [r["line"] for r in runs if not r["ok"]]; b.lab.result("short", short.__doc__, not bad, f"{len(runs) - len(bad)} of {len(runs)}, {sum(r['all'] - r['right'] for r in runs)} missing in all, {sum(r['left'] for r in runs)} left there, {sum(r['secs'] for r in runs):.0f} s together", "all", bad)


CHECKS = [("exact", exact), ("short", short)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="exact"); p.add_argument("--n", type=int); p.add_argument("--first", type=int, default=0); q = p.parse_args(more); E.N[0], E.FIRST[0] = q.n, q.first
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in q.only.split(","): each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
