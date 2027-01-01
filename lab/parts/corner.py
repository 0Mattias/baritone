"""Diagonally round the corner of a wall, with nothing to stand on at the other corner: corner [--n N]"""
import random, time
from batch import Batch, each
from parts.second_look import awake


def scene(b, n):
    "Goes diagonally round the corner of a wall high up, with nothing beside it"
    X, Z, y = 100, 7000, -40; b.c(f"forceload add {X - 16} {Z - 16} {X + 16} {Z + 16}", "(3 s)"); r = random.Random(3); runs = fell = missed = 0; notes = []
    for turn in range(8):
        sx, sz, swap = (1, -1)[turn & 1], (1, -1)[turn >> 1 & 1], turn >> 2
        at = lambda u, v: (X + sx * (v if swap else u), Z + sz * (u if swap else v))
        b.walk("#allowDiagonalDescend false", "#allowParkour false"); b.c("effect give @p resistance infinite 255 true", f"fill {X - 8} {y - 2} {Z - 8} {X + 8} {y + 3} {Z + 8} air")
        for u in range(-4, 1): b.c("setblock {} {} {} stone".format(at(u, 0)[0], y - 1, at(u, 0)[1]))
        for u in range(1, 5): b.c("setblock {} {} {} stone".format(at(u, 1)[0], y - 1, at(u, 1)[1]))
        for h in (0, 1): b.c("setblock {} {} {} stone".format(at(0, 1)[0], y + h, at(0, 1)[1]))
        for k in range(n):
            u = r.choice((-4, -3, -2, -1, 0)); px, pz = at(u, 0); gx, gz = at(r.choice((1, 2, 4)), 1)
            edge = k % 2; u = 0 if edge else u; px, pz = at(u, 0); ou, ov = (r.uniform(.3, .6), r.uniform(-.1, .19)) if edge else (r.uniform(-.25, .25), r.uniform(-.25, .19))  # or he stands at the edge, as after placing something
            b.c(f"tp @p {px + .5 + sx * (ov if swap else ou):.2f} {y} {pz + .5 + sz * (ou if swap else ov):.2f} {r.randint(-180, 179)} 0", "(0.6 s)"); b.t(f"#goto {gx} {y} {gz}"); t0, how = time.monotonic(), "not there"
            while time.monotonic() - t0 < 9:
                p = b.g.state()["pos"]
                if p[1] < y - .9: how = "fell"; break
                if abs(p[0] - gx - .5) < .7 and abs(p[2] - gz - .5) < .7: how = ""; break
                time.sleep(.05)
            b.t("#stop"); runs += 1; fell += how == "fell"; missed += how == "not there"
            if how: notes.append(f"turn {turn}, from {u}, {ou:.2f} {ov:.2f}: {how}")
    b.check("corner", scene.__doc__, not fell and not missed, f"{fell} of {runs} fell, {missed} didn't get there", "none falls", notes)


def run(lab, more):
    n = int(more[more.index("--n") + 1]) if "--n" in more else 6
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        b = Batch(lab, build); awake(b); def_ = lambda b, n=n: scene(b, n); def_.__doc__ = scene.__doc__
        each(b, [("corner", def_)]); b.g.stop(); b.s.stop()
