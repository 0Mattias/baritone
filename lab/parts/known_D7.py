"""What hangs under the edge of a roof: known_D7 one [--only log3,stairs] [--modes edge,creative,whole] [--n 1] [--look]
known_D7 crew [--only log9,stairs] [--modes edge,whole] [--crew 4]
log: upright logs one over the other, each with nothing but the one above it to click on. stairs and slabs: the upper half, in a row under the edge.
edge = the roof and its wall stand already, only what hangs is missing. creative = the same in creative. whole = nothing is there yet.
Whole = everything as ordered. Clean = whole, and nothing dug out or left standing beside it"""
import argparse, time
from batch import Batch
from parts import known_E as E, known_G4 as G4, known_P as P
from parts.second_look import awake

WALL = "stone_bricks"


def roof(h, w=7, l=7):
    "A wall three thick below a roof that reaches out two on every side"
    return {(i, j, k): WALL for i in range(w) for j in range(h + 1) for k in range(l) if j == h or 2 <= i <= w - 3 and 2 <= k <= l - 3}


def logs(h, n, x, z): return {(x, h - 1 - i, z): "oak_log[axis=y]" for i in range(n)}
def row(h, x, what): return {(x, h - 1, k): what for k in range(2, 5)}


SCENES = {
    "log3": (4, logs(4, 3, 0, 0)), "log3up": (7, logs(7, 3, 0, 0)), "log9": (10, logs(10, 9, 0, 0)), "log3wall": (7, logs(7, 3, 1, 3)), "log9wall": (10, logs(10, 9, 1, 3)), "log1": (5, logs(5, 1, 0, 3)),
    "stairsto": (4, row(4, 1, "oak_stairs[facing=east,half=top]")), "stairsfrom": (4, row(4, 1, "oak_stairs[facing=west,half=top]")), "stairsup": (7, row(7, 1, "oak_stairs[facing=east,half=top]")), "stairsupfrom": (7, row(7, 1, "oak_stairs[facing=west,half=top]")),
    "stairsout": (4, row(4, 0, "oak_stairs[facing=east,half=top]")), "stairsalong": (7, row(7, 1, "oak_stairs[facing=north,half=top]")),
    "slabs": (4, row(4, 1, "oak_slab[type=top]")), "slabsup": (7, row(7, 1, "oak_slab[type=top]")), "slabsout": (7, row(7, 0, "oak_slab[type=top]")),
}

# the edge of the roof itself is stairs or upper slabs, and ends right above them
EDGE = {}
for kind, over in (("eave", "oak_stairs[facing=east]"), ("eavetop", "stone_brick_slab[type=top]")):
    for n, what in (("to", "oak_stairs[facing=east,half=top]"), ("from", "oak_stairs[facing=west,half=top]"), ("slab", "oak_slab[type=top]"), ("log", "oak_log[axis=y]")):
        SCENES[kind + n] = (6, {(1, 5, k): what for k in range(7)}); EDGE[kind + n] = {(i, 6, k): over if i else "air" for i in range(2) for k in range(7)}


def one(b, name, mode):
    h, hangs = SCENES[name]; put = lambda c: [f"setblock {{x{i}}} {{y{j}}} {{z{k}}} {s}" for (i, j, k), s in c.items()]
    stands = [f"fill {{x2}} {{y}} {{z2}} {{x4}} {{y{h}}} {{z4}} {WALL}", f"fill {{x}} {{y{h}}} {{z}} {{x6}} {{y{h}}} {{z6}} {WALL}", *put(EDGE.get(name, {}))]; thing = next(iter(hangs.values())).split("[")[0]
    before = ([] if mode == "whole" else stands) + (["gamemode creative @p"] if mode == "creative" else [])
    return E.job(b, f"{name} {mode}", (7, h + 1, 7), [*stands, *put(hangs)], before, [f"{thing} 64", "cobblestone 64", f"{WALL} 64", f"{WALL} 64", f"{WALL} 64", "dirt 32", "diamond_pickaxe", "diamond_axe"], "{x-4}.5 {y} {z3}.5 -90 0", 200 if mode == "whole" else 90)


def single(lab, a):
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if lab.jars["old"]: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        E.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for mode in a.modes.split(","):
            names = [n for n in SCENES if not a.only or n in a.only.split(",")]
            def fly(b=b): P.report(b, f"{mode} {'first' if build == 'new' else 'second'}", __doc__.split("\n")[0], [one(b, n, mode) for _ in range(a.n) for n in names])
            P.trail(b, lambda b: fly()) if a.look else fly()
        b.g.stop(); b.s.stop()


class Yard(G4.Yard):
    edge = False

    def plan(self, kind, seed):
        r = super().plan(kind, seed)
        if self.edge:
            x = 40 * (self.spot + 1); self.s(f"forceload add {x - 10} -10 {x + 20} 20", "(1 s)", *(f"setblock {x + p[0]} {G4.G + p[1]} {p[2]} {s}" for p, s in (roof(SCENES[kind][0]) | EDGE.get(kind, {})).items()))
        return r


def crew(lab, a):
    names = [n for n in SCENES if not a.only or n in a.only.split(",")]
    for n in names: G4.KINDS[n] = lambda seed, n=n: {p: s for p, s in (roof(SCENES[n][0]) | EDGE.get(n, {}) | SCENES[n][1]).items() if s != "air"}
    a.bots, a.limit, a.small = a.crew, 150, a.crew > 4; y = Yard(lab, a); t = time.monotonic(); runs = []
    for mode in a.modes.split(","):
        y.edge = mode == "edge"; runs = []
        for _ in range(a.n):
            for n in names:
                if time.monotonic() - t < 32 * 60: r = y.build(n, 0, a.crew); lab.say(f"    ({mode})"); runs.append(r)
        s = lambda k: sum(r[k] for r in runs)
        if runs: lab.result(f"{mode} by {a.crew}", "what hangs under a roof, by several", all(r["whole"] for r in runs), f"{sum(r['whole'] for r in runs)} of {len(runs)} whole, {s('wrong')} wrong, {s('left')} left, {s('dug')} dug, {s('secs'):.0f} s together", "all whole", [r["line"] for r in runs if not r["whole"]])


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("what", choices=("one", "crew")); p.add_argument("--only"); p.add_argument("--modes", default="edge"); p.add_argument("--n", type=int, default=1); p.add_argument("--look", action="store_true"); p.add_argument("--crew", type=int, default=4); a = p.parse_args(more)
    (single if a.what == "one" else crew)(lab, a)
