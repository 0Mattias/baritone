"""Part H: SOAR-TEST.md. soar B|C|D|E [--flights N] on the flat world, soar F:1..3 on mountains, soar M:1..3 stage B of SECOND-TEST with it off"""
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


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("check"); a.add_argument("--flights", type=int); a.add_argument("--view", type=int, default=20); a = a.parse_args(more); lab.view = a.view
    exe = build_run(lab); name, _, place = a.check.partition(":")
    far = ["--sight", 320, "--roof", 320, "--seconds", 90]
    start, n, args, need = {"B": ("behind", 5, far, None), "C": ("behind", 15, far, 10), "D": ("camp", 15, far, 9), "E": ("ring", 10, [], 8), "F": ("behind", 20, far, None), "M": ("camp", 20, [], 14)}[name]
    n = a.flights or n
    if name in "FM":
        s, gs, origin, at, m = mountain(lab, a, int(place)); args = ["--origin", ",".join(map(str, origin)), *(["--floor", m[1], *args] if name == "F" else m)]
    else: s = flat(lab, a.view); gs = lab.gs = games(lab, s, view=a.view); at = (0, G, 0)
    if name == "M":  # stage B of SECOND-TEST: two that make the land don't count
        refill(s); home(s, *at); p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 2, *args, "--home", ",".join(map(str, at)), "--out", "flights-land"); p.end(500)
    elif name != "B":
        for g in gs[1:]: g.say("#set swarmSoar true", "#reset swarmPlanner", "(1 s)", "#set swarmPlanner 127.0.0.1:4747")
    refill(s); home(s, *at); p = Program(lab, s, exe / "swarm-run", "Runner", "--start", start, "--flights", n, *args, "--home", ",".join(map(str, at)), "--out", f"flights-soar-{name.lower()}")
    # a flight can end 4,000 blocks away, and fireworks run out on the way back
    end, seen = time.monotonic() + n * 240 + 600, 0
    while p.p.poll() is None and time.monotonic() < end:
        k = sum(l.startswith("Flight ") for l in p.lines)
        if k != seen: seen = k; refill(s)
        time.sleep(.5)
    p.ctrl_c(); (hit, of), sums, said = tally(lab, p); print("\n".join(p.lines[-140:])); dead = sums[2] if sums else said.count(" died")
    who = {}
    for l in p.lines:
        for w in re.finditer(r"(\w+) hit (?:a wall|walls (\d+) times)", l): who[w[1]] = who.get(w[1], 0) + int(w[2] or 1)
    lab.say(f"who hit walls: {who}")
    lab.say("fastest second of a bot in each minute, blocks a tick: " + ", ".join(f"{v:.2f}" for v in fastest(lab, None).values()))
    if name == "B": lab.result("H B", "150 blocks behind, without soaring", None, f"{hit} of {of} touched", "none; at most 1 shows what is wrong today")
    elif name == "F": lab.result(f"H F:{place}", "Climb and dive over mountains", dead == 0 and of == n and (sums or [9])[0] <= 1, f"{hit} of {of} touched, walls {sums and sums[0]} {who}, died {dead}", "in 3 x 20: nobody dies, at most 3 walls, 30 touched")
    elif name == "M": lab.result(f"B:{place}", "Stage B of SECOND-TEST: from a camp over mountains, climb and dive off", dead == 0 and of == n and hit >= need, f"{hit} of {of} touched, walls {sums and sums[0]} {who}, came down {sums and sums[1]}, died {dead}", "14 of 20 touched, nobody dies in 60")
    else: lab.result("H " + name, {"C": "Climb and dive from 150 blocks behind", "D": "from a camp", "E": "in place"}[name], of == n and hit >= math.ceil(need * n / {"C": 15, "D": 15, "E": 10}[name]) and dead == 0, f"{hit} of {of} touched, died {dead}", f"{need}, nobody dies")
