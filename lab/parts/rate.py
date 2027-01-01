"""How one bot spends its time while it builds: rate [house20,hut,wall,floor] . Blocks placed from one spot, what it could still have placed from there as it left, how far to the next"""
import argparse, math, time, types
from batch import Batch
from parts import known_G4 as G4, known_K as K, known_S3 as S3
from parts.second_look import awake

wall = lambda: ({(x, y, z): "cobblestone" for x in range(12) for z in range(12) for y in range(6) if x in (0, 11) or z in (0, 11)}, (12, 6, 12))
floor = lambda: ({(x, 0, z): "cobblestone" for x in range(14) for z in range(14)}, (14, 1, 14))
def boxed(cells): return cells, tuple(max(p[i] for p in cells) + 1 for i in range(3))
NEAR = [(1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)]


def one(b, what, seconds):
    S3.PLANS["floor"], S3.PLANS["ring"] = floor, wall
    for n in (20, 21, 28): S3.PLANS["house" + "abcdefghijklmnopqrstuvwxyz"[n - 20]] = lambda n=n: boxed(G4.house(n))
    plan, _ = S3.PLANS["".join(c for c in what if c.isalpha()).removesuffix("s")](); cells, rows, t0, old = b.cells, [], time.monotonic(), [None]
    def watched(x1, y1, z1, *to):
        now = cells(x1, y1, z1, *to); o = (x1 + 8, y1 + 1, z1 + 8); s = b.g.state()
        if old[0] and s: rows.append((time.monotonic() - t0, tuple(v - q for v, q in zip(s["pos"], o)), [tuple(v - q for v, q in zip(p, o)) for p, c in now.items() if c not in ("air", "?") and old[0].get(p) in ("air", None)], {tuple(v - q for v, q in zip(p, o)) for p, c in now.items() if c not in ("air", "?")}, sum(c not in ("air", "?") and now.get(p) in ("air", None) for p, c in old[0].items())))
        old[0] = now; return now
    real = S3.time; S3.time = types.SimpleNamespace(monotonic=time.monotonic, sleep=lambda s: time.sleep(.1 if s == 4 else s)); b.cells = watched
    try: S3.whole(b, what, seconds)
    finally: b.cells, S3.time = cells, real
    stops = []  # when it came, where, what it placed from there, and what there was as it left
    for t, at, new, there, gone in rows:
        for p in new:
            if stops and math.dist(stops[-1]["at"][::2], at[::2]) < .6 and abs(stops[-1]["at"][1] - at[1]) < .6: pass
            else: stops.append(dict(t=t, at=at, n=0, steps=0))
            q = stops[-1]; q["n"] += p in plan; q["steps"] += p not in plan; q["end"], q["there"] = t, there
    left = []
    for q in stops:
        x, y, z = q["at"]; feet = (math.floor(x), math.floor(y + .1), math.floor(z))
        left.append(sum(p not in q["there"] and math.dist((x, y + 1.6, z), [v + .5 for v in p]) < 4.3 and p[1] - feet[1] in (-1, 0) and p != feet and (any(tuple(v + d for v, d in zip(p, n)) in q["there"] for n in NEAR) or p[1] == 0) for p in plan))
    if not stops: b.lab.say(f"  {what}: nothing seen"); return
    n = sum(q["n"] for q in stops); steps = sum(q["steps"] for q in stops); whole = stops[-1]["end"] - stops[0]["t"]; stood = sum(q["end"] - q["t"] for q in stops)
    way = [math.dist(a["at"], c["at"]) for a, c in zip(stops, stops[1:])]; gap = [c["t"] - a["end"] for a, c in zip(stops, stops[1:])]
    b.lab.say(f"  {what}: {n} blocks and {steps} steps in {whole:.0f} s from {len(stops)} spots, {n / len(stops):.1f} each. Placing {stood:.0f} s, between {whole - stood:.0f} s. To the next spot {sum(way) / max(1, len(way)):.1f} blocks and {sum(gap) / max(1, len(gap)):.2f} s. Left that it could have placed from there: {sum(left) / len(left):.1f}, and some at {sum(v > 0 for v in left)} spots")
    for k in range(0, len(stops), max(1, len(stops) // 60)):
        q = stops[k]; b.lab.say(f"    {q['t']:.1f}+{q['end'] - q['t']:.1f} at {','.join(f'{v:.1f}' for v in q['at'])}: {q['n']}+{q['steps']}, left {left[k]}")
    b.lab.result(what + " rate", f"{what}: blocks a second", True, f"{n / whole:.2f}", "-")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only"); p.add_argument("--seconds", type=int, default=900); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        K.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for what in q.only.split(","):
            try: one(b, what, q.seconds)
            except Exception as e: lab.say(f"  {what}: the lab stumbled over {type(e).__name__} {e}"); lab.result(what, what, None, f"{type(e).__name__} {e}")
        b.g.stop(); b.s.stop()
