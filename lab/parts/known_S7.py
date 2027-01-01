"""known_S5, and with it what he did in each half minute without anything new in its place: known_S7 [high4s,castle4s,..]. Blocks that came and went, and where he was"""
import argparse, re, time
import drops
from batch import Batch
from parts import known_K as K, known_S3 as S3
from parts.second_look import awake


def one(b, what, seconds):
    right, out, low, hp, falls, rows, t0, cells = set(), [], [20.0], [20.0], [], [], time.monotonic(), b.cells
    plan, _ = S3.PLANS["".join(c for c in what if c.isalpha()).removesuffix("s") if what.endswith("s") else "".join(c for c in what if c.isalpha())]()

    want = {p: K.base(c) for p, c in plan.items()}; old = [None]

    def watched(x1, y1, z1, *to):
        now = cells(x1, y1, z1, *to); o = (x1 + 8, y1 + 1, z1 + 8); s = b.g.state()  # as known_S3 looks: 8 around it and one below
        if s:
            low[0] = min(low[0], s["hp"])
            if s["hp"] < hp[0] - .1:
                went = [tuple(int(v) - q for v, q in zip(m, o)) for l in b.chat()[-60:] for m in re.findall(r"Starting to search for path from BetterBlockPos.x=(-?\d+),y=(-?\d+),z=(-?\d+)", l)]
                falls.append(f"{time.monotonic() - t0:.0f}s {hp[0]:.0f} to {s['hp']:.0f} at {tuple(round(v - q, 1) for v, q in zip(s['pos'], o))} from {went[-6:]}")
                if hp[0] - s["hp"] > 6: b.lab.say(f"  fell, {time.monotonic() - t0:.0f}s, now {s['pos']}: " + " || ".join(l[:260] for l in b.chat()[-36:]))
            hp[0] = s["hp"]
        new = [(tuple(v - q for v, q in zip(p, o)), old[0].get(p, "air"), c) for p, c in now.items() if old[0] and old[0].get(p) != c]; old[0] = now
        rows.append((time.monotonic() - t0, tuple(round(v - q, 1) for v, q in zip(s["pos"], o)) if s else None, new, sum(K.base(now.get((p[0] + o[0], p[1] + o[1], p[2] + o[2]), "?")) == c for p, c in want.items()), sum(p[1] >= o[1] and c not in ("air", "?") and (p[0] - o[0], p[1] - o[1], p[2] - o[2]) not in want for p, c in now.items())))
        for p, c in plan.items():
            ok = K.base(now.get((p[0] + o[0], p[1] + o[1], p[2] + o[2]), "?")) == K.base(c)
            if ok: right.add(p)
            elif p in right: right.discard(p); out.append((time.monotonic() - t0, p, tuple(round(v - q, 1) for v, q in zip(s["pos"], o)) if s else None))
        return now
    b.cells = watched
    try: S3.whole(b, what, seconds)
    finally: b.cells = cells
    hurt = (20 - low[0]) / 2
    waits(b, what, plan, rows)
    b.lab.say(f"  {what}: {hurt:.1f} hearts lost, {len(out)} times something right was gone again: " + " | ".join(f"{t:.0f}s {p[0]},{p[1]},{p[2]} he at {at}" for t, p, at in out[:60]))
    b.lab.say(f"  {what}: falls: " + " | ".join(falls[:20]))
    for l in "\n".join(drops.drops(drops.read(b.g.rec))).split("\n"): b.lab.say("  " + l)
    b.lab.result(f"{what} hearts", f"{what}: hearts lost", hurt <= 3, f"{hurt:.1f} hearts, {len(out)} right ones out", "3")


def waits(b, what, plan, rows):
    "Each time that no more of the plan came for 30 s: how many there were of it and beside it, what came and went, and his way"
    best, since, spans = 0, 0, []
    for i, (_, _, _, n, _) in enumerate(rows):
        if n > best:
            if rows[i][0] - rows[since][0] > 30: spans.append((since, i))
            best, since = n, i
    if rows and rows[-1][0] - rows[since][0] > 30: spans.append((since, len(rows) - 1))
    b.lab.say(f"  {what}: {sum(rows[z][0] - rows[a][0] for a, z in spans):.0f} s in {len(spans)} times of over 30 s without anything new: " + " ".join(f"{rows[a][0]:.0f}+{rows[z][0] - rows[a][0]:.0f}" for a, z in spans))
    for a, z in sorted(spans, key=lambda s: rows[s[0]][0] - rows[s[1]][0])[:6]:
        out = []
        for k in range(a + 1, z + 1):
            t, at, new, right, over = rows[k]
            if not new and t - rows[k - 1][0] < 1 and k < z: continue  # he is watched four times a second at the end
            out.append(f"{t:.0f} {right}/{over} @{at and ','.join(f'{v:.0f}' for v in at)}" + "".join(f" {'!' if p in plan else ''}{p[0]},{p[1]},{p[2]} {K.base(o)[:9]}>{K.base(n)[:9]}" for p, o, n in new[:7]))
        text = " | ".join(out); b.lab.say(f"    WAIT {rows[a][0]:.0f} to {rows[z][0]:.0f} s (right ones/too many): " + (text if len(text) < 30000 else text[:15000] + " ... " + text[-15000:]))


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
