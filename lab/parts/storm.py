"""STORM-TEST.md: what broke in the stress test. storm 1 to 8, and 9 to 11 for what was cured after that: storm 2 6 [--rounds N]
1 the flat check, 2 between pillars, 3 a game drops out in the air (3s: only with swarm-run, 3c: only with the controller), 4 a nearly worn elytra, 5 joining again after a slow server,
6 four that hold side by side, 7 at sea without fireworks, 8 server and planner go down together, 9 a game crashes in the air and the planner with it, 10 the runner runs low over lava, 11 down from high up.
The parts that part A of the joined list has too are flown by its code, with this list's numbers, and with the controller where the list wants it.
7c is 7 with the controller: over the sea by `goto`, down by `stop`, and up again out of the water by `release` and `goto`."""
import argparse, math, re, time
from swarm import *
from parts import bots
from parts.bots import flying, lake, rejoin, world


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a.add_argument("--flights", type=int, default=10); a.add_argument("--view", type=int, default=20); a = a.parse_args(more)
    lab.view, lab.real = a.view, False; exe = build_run(lab)
    for c in a.checks: lab.say(f"--- storm {c}"); CHECKS[c](lab, exe, a)


def borrowed(number, f, real=False, judge=None):
    """A check of part A under this list's number. judge: from what was counted to whether it passed"""
    def g(lab, exe, a):
        say = lab.result
        def result(check, what, ok, counted, mark="", notes=()):
            return say("S" + number, what.replace("the lab's director in place of the controller", "the controller").replace("the lab's director", "the controller") if real else what, ok if ok is None or not judge else judge(counted), counted, mark, notes)
        lab.result, lab.real = result, real
        try: f(lab, exe, a, 1)
        finally: lab.result, lab.real = say, False
    return g


def every(counted): m = re.match(r"(\d+) of (\d+) ", counted); return bool(m) and m[1] == m[2]


def down(p, seconds=45): p.type("stop now"); time.sleep(seconds); p.type("quit now"); p.end(10)


def s1(lab, exe, a):
    s, gs = world(lab, a); refill(s); home(s, 0, G, 0); n = a.flights
    p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", n, "--home", f"0,{G},0", "--out", "flights-s1")
    if not p.end(n * 100 + 300): lab.say("swarm-run took too long")
    (hit, of), sums, said = bots.tally(lab, p)
    lab.result("S1", "The flat check", of == n and hit >= math.ceil(n * .8) and bool(sums) and sums[2] == 0, f"{hit} of {of} touched, walls {sums and sums[0]}, came down {sums and sums[1]}, died {sums and sums[2]}", "8 of 10, nobody dies", p.lines[-12:])


def s5(lab, exe, a):
    s, gs = world(lab, a); ok, notes, n = 0, [], a.rounds or 3
    for i in range(n):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("hold all"); time.sleep(6); m = s.log.size()
        for _ in range(8): s.freeze(3); time.sleep(14)
        late = len(re.findall("Can't keep up", s.log.since(m)))
        s("kick Bot1"); time.sleep(1); rejoin(gs[1]); time.sleep(30); k = len(p.lines); p.type("goto Bot1 200 0"); y = gs[1].state()["pos"]
        took = gs[1].until(lambda st: "f" in st["flags"] or math.dist(st["pos"], y) > 3, 10); refused = [l for l in p.lines if "another server" in l]
        lab.say(f"  round {i + 1}: the server fell behind {late} times, Bot1 {f'is off after {took:.1f} s' if took is not None else 'did not move in 10 s'}, refused {refused[:1]}, said {p.lines[k:k + 3]}")
        if late < 6: notes.append(f"round {i + 1} doesn't count, the log says it {late} times")
        elif took is not None and not refused: ok += 1
        else: notes.append(f"round {i + 1}: {took}, {refused[:1]}, {p.lines[k:k + 4]}")
        down(p)
    void = sum("doesn't count" in x for x in notes)
    lab.result("S5", "Joining again after the server was slow for minutes", None if void else ok == n, f"{ok} of {n} take an order within 10 seconds and were never asked whether they are on another server", "3 of 3", notes)


def s6(lab, exe, a):
    s, gs = world(lab, a); ok, notes, n = 0, [], a.rounds or 2
    for i in range(n):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("goto all 0 0"); t = time.monotonic()
        while time.monotonic() - t < 60 and not flying(gs): time.sleep(.1)
        up = flying(gs); p.type("hold all"); time.sleep(10); at = [g.state()["pos"] for g in gs]
        near = [(gs[u].name, gs[v].name, round(abs(at[u][1] - at[v][1])), round(math.hypot(at[u][0] - at[v][0], at[u][2] - at[v][2]))) for u in range(4) for v in range(u) if abs(at[u][1] - at[v][1]) < 10 and math.hypot(at[u][0] - at[v][0], at[u][2] - at[v][2]) < 24]
        lab.say(f"  round {i + 1}: {'all four up' if up else 'not all four took off'}, at {[tuple(round(c) for c in q) for q in at]}, too near (names, height, side): {near}")
        ok += up and not near; notes += [f"round {i + 1}: {near or 'not all four took off'}"] if near or not up else []; down(p)
    lab.result("S6", "Four bots that hold side by side", ok == n, f"{ok} of {n} rounds with each two 10 blocks apart in height or 24 to the side", "2 of 2", notes)


class Controller:
    """Stands in for the lab's director in part A's check 8, so that the same flight is told by the controller's own words"""
    def __init__(self, lab): self.lab, self.p, self.bots, self.stopped = lab, control(lab, lab.servers[-1]), {}, False; self.p.type("wait bots 4 60"); time.sleep(8)
    def wait(self, names, so, seconds):
        e = time.monotonic() + seconds
        while time.monotonic() < e and not all(so({"p": g.state()["pos"]}) for g in self.lab.gs): time.sleep(.3)
    def order(self, names, act):
        act = act(0) if callable(act) else act
        if act["do"] == "land": self.p.type("stop now"); self.stopped = True; return
        if self.stopped: self.p.type("release"); self.stopped = False; time.sleep(3)  # they were given fireworks just now, and say so once a second
        x, y, z = act["to"]; self.p.type(f"goto all {x} {z} {y}")
    def close(self): time.sleep(20); self.p.type("quit now"); self.p.end(10); self.lab.say("  it said: " + " / ".join(self.p.lines[-14:]))


def s7c(lab, exe, a):
    was, bots.leader = bots.leader, Controller
    try: borrowed("7c", bots.a8, True, every)(lab, exe, a)
    finally: bots.leader = was


def s9(lab, exe, a):
    """What the swarm wrote down is all that's left of the flight: neither the game nor the controller remembers it"""
    s, gs = world(lab, a); ok, notes, n = 0, [], a.rounds or 3; g = gs[1]
    for i in range(n):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("goto all 1500 0"); t = time.monotonic()
        while time.monotonic() - t < 90 and not flying(gs): time.sleep(.2)
        time.sleep(15); g.p.kill(); g.p.wait(); p.p.kill(); time.sleep(5); q = control(lab, s); g.start(); rejoin(g); m = int(g.do("mark back").split()[1]); l = landing(g, m, 0, 90)
        good = l["stands"] and not l["dead"] and not l["wet"] and l["lost"] <= 5; ok += good; lab.say(f"  round {i + 1}: {l['say']}"); notes += [] if good else [l["say"]]; down(q)
    lab.result("S9", "A game crashes in the air, and the controller with it", ok == n, f"{ok} of {n} on dry ground, alive, at most 5 health lost", "3 of 3", notes)


def s10(lab, exe, a):
    s, gs = world(lab, a); ok, notes, n = 0, [], a.rounds or 3; home(s, 220, G, 0); lake(s)
    for i in range(n):
        refill(s); home(s, 200, G, 0); p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 1, "--origin", f"0,{G + 46},0", "--home", f"200,{G},0", "--out", "flights-s10")
        if not p.wait("closing in", 150): notes.append("no chase"); p.ctrl_c(); time.sleep(20); continue
        time.sleep(2); s("clear Runner firework_rocket", "item replace entity Runner weapon.offhand with firework_rocket 4"); m = int(gs[0].do("mark low").split()[1]); l = landing(gs[0], m, 0, 90)
        why = p.wait("out of fireworks", 1); good = l["stands"] and not l["dead"] and not l["lava"]; ok += good; lab.say(f"  round {i + 1}: {l['say']}, swarm-run: {why}"); notes += [] if good else [l["say"]]; p.ctrl_c(); time.sleep(25)
    lab.result("S10", "The runner runs low on fireworks over a lake of lava", ok == n, f"{ok} of {n} on dry ground, alive", "3 of 3", notes)
    lake(s, "grass_block"); s("forceload remove all")


def s11(lab, exe, a):
    s, gs = world(lab, a); ls, n = [], a.rounds or 2
    for i in range(n):
        refill(s); home(s, 0, G, 0); r = bots.directed(lab, s, gs, (0, G, 0), 200, 15)  # they are over the place from the start, and climb
        if r: ls += r
    took = sorted(l["after"] / 20 for l in ls if l["after"] is not None)
    lab.result("S11", "Down from high up, with the lab's director", None if len(ls) < 4 * n else len(took) == len(ls) and not any(l["dead"] or l["lost"] > 5 for l in ls), f"{len(took)} of {len(ls)} stand, from y {min((l['y0'] for l in ls), default=0)} and higher, the first after {took[0] if took else 0:.0f} s, the last after {took[-1] if took else 0:.0f} s, most lost {max((l['lost'] for l in ls), default=0)}", "8 of 8 alive, nobody loses more than 5", [l["say"] for l in ls if l["dead"] or l["lost"] > 5 or l["after"] is None])


CHECKS = {"1": s1, "2": borrowed("2", bots.a5, True), "3s": borrowed("3s", bots.a6), "3c": borrowed("3c", bots.a6c, True), "4": borrowed("4", bots.a7, True), "5": s5, "6": s6, "7": borrowed("7", bots.a8, True, every), "7c": s7c, "8": borrowed("8", bots.a9), "9": s9, "10": s10, "11": s11}
