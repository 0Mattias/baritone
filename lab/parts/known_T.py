"""Little builds with exactly as many blocks as they take: known_T [exact,short,pauses] [--n N] [--first N]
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


def hangs(on):
    "Whether some of it touches nothing that stands on the ground: for that he needs one more than the plan has"
    on, held = set(on), {p for p in on if p[1] == 0}; todo = list(held)
    while todo:
        x, y, z = todo.pop()
        for q in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z), (x, y - 1, z), (x, y, z + 1), (x, y, z - 1)):
            if q in on and q not in held: held.add(q); todo.append(q)
    return held != on


def exact(b):
    "Little builds of cobbled deepslate with exactly as many as they take"
    runs = []
    for seed in range(E.FIRST[0], E.FIRST[0] + (E.N[0] or 40)):
        w, h, l, on = shape(seed); n = len(on)
        runs.append(one(b, f"seed {seed}, {n}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {WHAT}" for i, j, k in on], [f"{WHAT} {min(n, 64)}", *([f"{WHAT} {n - 64}"] if n > 64 else []), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0")); runs[-1]["hangs"] = hangs(on)
    bad = [r["line"] for r in runs if not r["ok"]]; b.lab.result("exact", exact.__doc__, not bad, f"{len(runs) - len(bad)} of {len(runs)} done and right, of those without anything in the air {sum(r['ok'] for r in runs if not r['hangs'])} of {sum(not r['hangs'] for r in runs)}, {sum(r['left'] for r in runs)} left there, {sum(r['dug'] for r in runs)} dug, {sum(r['secs'] for r in runs):.0f} s together", "all", bad)


def short(b):
    "The same with three too few: has to end by itself, with only those three missing"
    runs = []; k = 0
    for seed in range(E.FIRST[0], E.FIRST[0] + (E.N[0] or 40) // 2):
        w, h, l, on = shape(seed); n = len(on) - 3
        if n < 1: continue
        r = one(b, f"seed {seed}, {n} of {n + 3}", (w, h, l), [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {WHAT}" for i, j, k in on], [f"{WHAT} {min(n, 64)}", *([f"{WHAT} {n - 64}"] if n > 64 else []), "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0")
        r["ok"] = "Pausing" in r["line"] and r["all"] - r["right"] == 3; runs.append(r)
    bad = [r["line"] for r in runs if not r["ok"]]; b.lab.result("short", short.__doc__, not bad, f"{len(runs) - len(bad)} of {len(runs)}, {sum(r['all'] - r['right'] for r in runs)} missing in all, {sum(r['left'] for r in runs)} left there, {sum(r['secs'] for r in runs):.0f} s together", "all", bad)


def pauses(b):
    "Half of the carpets for a hut are missing, and for a hut with two rooms and a pen: he pauses, and has shut what he opened"
    from parts import known_F as F
    good, notes, n = 0, [], 0; Z = F.Z; b.c(f"forceload add 0 {Z} 60 {Z + 40}", "(3 s)")
    for i in range(b.times):
        for kind in ("door", "rooms", "gate"):
            F.floor(b); n += 1; start = (33, -60, Z + 4) if kind != "rooms" else (31, -60, Z + 4)
            if kind == "gate":
                for x, c in ((10, True), (30, False)):
                    b.c(f"fill {x} -60 {Z + 10} {x + 6} -60 {Z + 14} oak_fence", f"fill {x + 1} -60 {Z + 11} {x + 5} -60 {Z + 13} {'red_carpet' if c else 'air'}", f"setblock {x + 3} -60 {Z + 10} oak_fence_gate[facing=south]")
            else: F.hut(b, 10, Z + 10, "false", True, kind == "rooms"); F.hut(b, 30, Z + 10, "false", False, kind == "rooms")
            b.c(f"fill 11 -60 {Z + 11} 14 -60 {Z + 12} blue_carpet replace red_carpet")
            top = -60 if kind == "gate" else -57
            diff, say, _ = F.paste(b, (10, -60, Z + 10, 16, top, Z + 14), (30, -60, Z + 10), ["red_carpet", "dirt"], start)
            wrong = [d for d in diff if "to be blue_carpet" not in d]; ok = not wrong and "Pausing" in say and len(diff) > 0; good += ok; notes.append(f"{kind}: {say}, {len(diff)} carpets missing" + "".join(" | " + w for w in wrong[:4]))
    b.check("pauses", pauses.__doc__, good == n, f"{good} of {n}", "all", notes)


CHECKS = [("exact", exact), ("short", short), ("pauses", pauses)]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="exact"); p.add_argument("--n", type=int); p.add_argument("--first", type=int, default=0); q = p.parse_args(more); E.N[0], E.FIRST[0] = q.n, q.first
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b); b.times = q.n or 4
        for k in q.only.split(","): each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
