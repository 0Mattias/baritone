"""Big builds in survival, whole: known_S5 [high4s,castle4s,..]. The plans of known_S3, and counted too: hearts lost, what was right and came out again, with where he was, and where he fell"""
import argparse, re, time
from batch import Batch
from parts import known_K as K, known_S3 as S3
from parts.second_look import awake


def one(b, what, seconds):
    right, out, low, hp, falls, t0, cells = set(), [], [20.0], [20.0], [], time.monotonic(), b.cells
    plan, _ = S3.PLANS["".join(c for c in what if c.isalpha()).removesuffix("s") if what.endswith("s") else "".join(c for c in what if c.isalpha())]()

    def watched(x1, y1, z1, *to):
        now = cells(x1, y1, z1, *to); o = (x1 + 8, y1 + 1, z1 + 8); s = b.g.state()  # as known_S3 looks: 8 around it and one below
        if s:
            low[0] = min(low[0], s["hp"])
            if s["hp"] < hp[0] - .1:
                went = [tuple(int(v) - q for v, q in zip(m, o)) for l in b.chat()[-60:] for m in re.findall(r"Starting to search for path from BetterBlockPos.x=(-?\d+),y=(-?\d+),z=(-?\d+)", l)]
                falls.append(f"{time.monotonic() - t0:.0f}s {hp[0]:.0f} to {s['hp']:.0f} at {tuple(round(v - q, 1) for v, q in zip(s['pos'], o))} from {went[-6:]}")
            hp[0] = s["hp"]
        for p, c in plan.items():
            ok = K.base(now.get((p[0] + o[0], p[1] + o[1], p[2] + o[2]), "?")) == K.base(c)
            if ok: right.add(p)
            elif p in right: right.discard(p); out.append((time.monotonic() - t0, p, tuple(round(v - q, 1) for v, q in zip(s["pos"], o)) if s else None))
        return now
    b.cells = watched
    try: S3.whole(b, what, seconds)
    finally: b.cells = cells
    hurt = (20 - low[0]) / 2
    b.lab.say(f"  {what}: {hurt:.1f} hearts lost, {len(out)} times something right was gone again: " + " | ".join(f"{t:.0f}s {p[0]},{p[1]},{p[2]} he at {at}" for t, p, at in out[:60]))
    b.lab.say(f"  {what}: falls: " + " | ".join(falls[:20]))
    b.lab.result(f"{what} hearts", f"{what}: hearts lost", hurt <= 3, f"{hurt:.1f} hearts, {len(out)} right ones out", "3")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only"); p.add_argument("--seconds", type=int, default=2400); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        K.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for what in q.only.split(","):
            try: one(b, what, q.seconds)
            except Exception as e: lab.say(f"  {what}: the lab stumbled over {type(e).__name__} {e}"); lab.result(what, what, None, f"{type(e).__name__} {e}")
        b.g.stop(); b.s.stop()
