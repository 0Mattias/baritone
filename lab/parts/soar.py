"""Part H: SOAR-TEST.md. soar B|C|D|E [--flights N] on the flat world, soar F:1..3 on mountains, soar P:1..3 there too, from in place and without soaring"""
import argparse, json, math, re
from swarm import *
from parts.bots import mountain, tally


def fastest(lab, out):
    """Flights whose fastest second of any bot, over the ground, was over 2.2 blocks a tick: read from the games' own recordings"""
    top = {}
    for g in lab.gs[1:]:
        r = [x for x in g.ticks() if "f" in x[10]]
        for a, b in zip(r, r[20:]):
            if b[0] - a[0] == 20: top[a[0] // 1200] = max(top.get(a[0] // 1200, 0), math.dist(a[3][::2], b[3][::2]) / 20)
    return top


def hurts(lab, marks):
    """Every loss of health in the games' own recordings: whose, on which flight, how fast it was, what did it, and how much of the land ahead was there"""
    rows = {}
    for g in lab.gs:
        rows[g.name] = r = []
        for l in open(g.rec, encoding="utf-8", errors="replace"):
            w = l.split()
            if w and w[0] == "T" and len(w) >= 22: r.append((int(w[2]), int(w[3]) / 1000, [float(x) for x in w[4:7]], [float(x) for x in w[7:10]], float(w[12]), w[15], int(w[19]), int(w[20]), w[21], float(w[11])))
    at = {n: {x[0]: x[2] for x in r} for n, r in rows.items()}
    for n, r in rows.items():
        for i in range(21, len(r)):
            a, b = r[i - 1], r[i]
            if b[4] >= a[4] - 0.01: continue
            k = 1 + sum(m < b[0] for m in marks)
            sp = lambda x: f"{math.hypot(x[3][0], x[3][2]):.2f}/{x[3][1]:.2f}"
            near = min((math.dist(b[2], p[b[0]]) for m, p in at.items() if m != n and b[0] in p), default=-1)
            jump = max(math.dist(x[2], y[2]) for x, y in zip(r[i - 20:i], r[i - 19:i + 1]))
            lab.say(f"hurt: flight {k} {n} {a[4]:.1f}>{b[4]:.1f} {b[8]} flags {a[5]}>{b[5]} speed before {sp(r[i - 5])} {sp(r[i - 2])} {sp(a)} after {sp(b)} height over land {[round(r[j][2][1] - r[j][7]) for j in (i - 20, i - 10, i - 5, i - 1, i)]} land ahead {[r[j][6] for j in (i - 20, i - 10, i)]} longest tick {max(x[1] for x in r[i - 20:i + 1]):.0f} ms, step {jump:.1f}, nearest player {near:.0f}, pitch {r[i - 5][9]:.0f}, at {[round(x) for x in b[2]]}")


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("check"); a.add_argument("--flights", type=int); a.add_argument("--view", type=int, default=20); a = a.parse_args(more); lab.view = a.view
    exe = build_run(lab); name, _, place = a.check.partition(":")
    far = ["--sight", 320, "--roof", 320, "--seconds", 90]
    start, n, args, need = {"B": ("behind", 5, far, None), "C": ("behind", 15, far, 10), "D": ("camp", 15, far, 9), "E": ("ring", 10, [], 8), "F": ("behind", 20, far, None), "P": ("ring", 20, [], None)}[name]
    n = a.flights or n
    if name in "FP":
        s, gs, origin, at, m = mountain(lab, a, int(place)); args = ["--origin", ",".join(map(str, origin)), "--floor", m[1], *args]
    else: s = flat(lab, a.view); gs = lab.gs = games(lab, s, view=a.view); at = (0, G, 0)
    if name not in "BP":
        for g in gs[1:]: g.say("#set swarmSoar true", "#reset swarmPlanner", "(1 s)", "#set swarmPlanner 127.0.0.1:4747")
    refill(s); home(s, *at); p = Program(lab, s, exe / "swarm-run", "Runner", "--start", start, "--flights", n, *args, "--home", ",".join(map(str, at)), "--out", f"flights-soar-{name.lower()}")
    # a flight can end 4,000 blocks away, and fireworks run out on the way back
    marks = []; end, seen = time.monotonic() + n * 240 + 600, 0
    while p.p.poll() is None and time.monotonic() < end:
        k = sum(l.startswith("Flight ") for l in p.lines)
        if k != seen: seen = k; marks.append(gs[0].state()["time"]); refill(s)
        time.sleep(.5)
    p.ctrl_c(); (hit, of), sums, said = tally(lab, p); print("\n".join(p.lines[-400:])); dead = sums[2] if sums else said.count(" died")
    who = {}
    for l in p.lines:
        for w in re.finditer(r"(\w+) hit (?:a wall|walls (\d+) times)", l): who[w[1]] = who.get(w[1], 0) + int(w[2] or 1)
    try: hurts(lab, marks)
    except Exception as e: lab.say(f"no list of hurts: {e!r}")
    lab.say(f"who hit walls: {who}")
    lab.say("fastest second of a bot in each minute, blocks a tick: " + ", ".join(f"{v:.2f}" for v in fastest(lab, None).values()))
    if name == "B": lab.result("H B", "150 blocks behind, without soaring", None, f"{hit} of {of} touched", "none; at most 1 shows what is wrong today")
    elif name == "P": lab.result(f"H P:{place}", "Bots that only use fireworks, in place, over mountains", dead == 0 and of == n and (sums or [9])[0] <= 1 and hit >= 0.8 * n, f"{hit} of {of} touched, walls {sums and sums[0]} {who}, died {dead}", "nobody dies, at most 1 wall, 16 of 20 touched")
    elif name == "F": lab.result(f"H F:{place}", "Climb and dive over mountains", dead == 0 and of == n and (sums or [9])[0] <= 1, f"{hit} of {of} touched, walls {sums and sums[0]} {who}, died {dead}", "in 3 x 20: nobody dies, at most 3 walls, 30 touched")
    else: lab.result("H " + name, {"C": "Climb and dive from 150 blocks behind", "D": "from a camp", "E": "in place"}[name], of == n and hit >= math.ceil(need * n / {"C": 15, "D": 15, "E": 10}[name]) and dead == 0, f"{hit} of {of} touched, died {dead}", f"{need}, nobody dies")
