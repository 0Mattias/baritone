"""Part A: bots come down whole. Which checks: bots A1 A2a:1 A2b:2 A3 A4 A5 A6 A7 A8 A9 A10 A11 A12, each on worlds of its own, so many machines can share them.
A2a:N, A2b:N and A11 fly on mountainside N (1 to 3). --rounds N for other than the list's number, --flights N for A1."""
import argparse, math, re, time
from swarm import *


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a.add_argument("--flights", type=int, default=20); a.add_argument("--view", type=int, default=20); a.add_argument("--controller", action="store_true")
    a = a.parse_args(more); lab.view = a.view; lab.real = a.controller
    if a.controller:
        plain = lab.result; lab.result = lambda check, what, *r: plain(check + " controller", what.replace("the lab's director in place of the controller", "the controller").replace("the lab's director", "the controller"), *r)
    exe = build_run(lab)
    for c in a.checks:
        name, _, place = c.partition(":")
        lab.say(f"--- {c}")
        (a6c if lab.real and name == "A6" else CHECKS[name])(lab, exe, a, int(place or 1))


def world(lab, a):
    """The flat world with four games, made once"""
    if not hasattr(lab, "flat"):
        for g in lab.games: g.stop()
        for s in lab.servers: s.stop()
        lab.games.clear()
        lab.flat = flat(lab, a.view); lab.gs = games(lab, lab.flat, view=a.view)
    return lab.flat, lab.gs


def tally(lab, p):
    said = "\n".join(p.lines); m = re.search(r"touched in (\d+) of (\d+)", said); w = re.search(r"walls hit: (\d+), came down: (\d+), died: (\d+)", said)
    flights = len(re.findall(r"^Flight \d+", said, re.M))
    return (int(m[1]), int(m[2])) if m else (len(re.findall(r": touched by", said)), flights), tuple(map(int, (w[1], w[2], w[3]))) if w else None, said


def a1(lab, exe, a, _):
    s, gs = world(lab, a); refill(s); home(s, 0, G, 0)
    p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", a.flights, "--home", f"0,{G},0", "--out", "flights-a1")
    if not p.end(a.flights * 100 + 300): lab.say("swarm-run took too long")
    (hit, of), sums, said = tally(lab, p)
    print("\n".join(p.lines[-160:]))
    again = said.count("is flown again from the start")
    lab.result("A1", "The flat check", of == a.flights and hit >= math.ceil(a.flights * 17 / 20) and bool(sums) and sums[2] == 0, f"{hit} of {of} touched, walls {sums and sums[0]}, came down {sums and sums[1]}, died {sums and sums[2]}, flown again {again}", "17 of 20, nobody dies",
               re.findall(r"  speed: .*|  sightings .*", said)[:2])


def ring(lab, s, exe, origin, homes, *args):
    return Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 1, "--origin", ",".join(map(str, origin)), "--home", ",".join(map(str, homes)), "--out", "flights-land", *args)


def flying(gs): return all((st := g.state()) and "f" in st["flags"] for g in gs)


def round_(lab, s, gs, exe, origin, homes, *args, chase=False, clear=False, then=None):
    """One round of landings: gather, stop swarm-run, and look how everybody comes down"""
    refill(s); home(s, *homes)
    for g in gs: g.do("close")
    p = ring(lab, s, exe, origin, homes, *args)
    if not p.wait("gathering", 60): p.ctrl_c(); lab.say("nobody gathered: " + " / ".join(p.lines[-6:])); return None
    if chase:
        if not p.wait("closing in", 150): p.ctrl_c(); lab.say("no chase: " + " / ".join(p.lines[-6:])); time.sleep(20); return None
        time.sleep(1)
    else:
        t = time.monotonic()
        while time.monotonic() - t < 60 and not (flying(gs) and time.monotonic() - t > 10): time.sleep(0.1)
        if then: then()
    ok = flying(gs)
    p.ctrl_c(); marks = [int(g.do("mark stop").split()[1]) for g in gs]
    if clear: s("clear @a firework_rocket")
    ls = [landing(g, m) for g, m in zip(gs, marks)]
    for l in ls: lab.say("  " + l["say"])
    if not ok: lab.say("  the round doesn't count: not all four were in the air"); return None
    if chase and sum(l["speed"] > 1.2 for l in ls) < 2: lab.say("  the round doesn't count: fewer than two were fast"); return None
    return ls


def rounds(lab, n, f, tries=None):
    got, left = [], tries or 2 * n + 1
    while len(got) < n and left:
        left -= 1; r = f()
        if r: got.append(r)
        if r and any(l["dead"] for l in r): lab.say("  a death: the check stops here"); break
    return got


def verdict(lab, check, what, got, n, mark, slide=True, lost=5, dry=False, rockets=None, few=0):
    ls = [l for r in got for l in r]
    dead, much, slid = sum(l["dead"] for l in ls), [l for l in ls if l["lost"] > lost], sum((l["slid"] or 0) > 3 for l in ls)
    wet = [l for l in ls if l["lava"] or l["wet"] or not l["stands"]]
    ok = None if len(got) < n and not dead else not dead and len(much) <= few and (not slide or slid <= max(1, len(ls) // 24)) and (not dry or not wet) and (rockets is None or all(l["rockets"] <= rockets for l in ls))
    lab.result(check, what, ok, f"{len(ls)} landings: {dead} died, {len(much)} lost more than {lost}, most {max((l['lost'] for l in ls), default=0)}, {slid} ended more than 3 below their first touch" + (f", {len(wet)} not on dry ground" if dry else "") + (f", most rockets {max((l['rockets'] for l in ls), default=0)}" if rockets else ""), mark, [l["say"] for l in ls if l in much or l["dead"] or (dry and l in wet) or (slide and (l["slid"] or 0) > 3)])


# ---- mountains

SEEDS = {1: 11, 2: 22, 3: 33}


def mountain(lab, a, n):
    """An ordinary world, and a place to start beside the peaks that /locate finds. The Mac's three places aren't known here, so these are others"""
    if getattr(lab, "hill", None) == n: return lab.hill_at
    for g in lab.games: g.stop()
    for s in lab.servers: s.stop()
    lab.games.clear(); lab.__dict__.pop("flat", None)
    s = lab.server(f"hills-{n}", props={"level-seed": SEEDS[n], "difficulty": "peaceful", "view-distance": a.view, "simulation-distance": 10, "generate-structures": "false"}, heap="5G").start(); s(*RULES)
    spots = []
    for b in ("jagged_peaks", "stony_peaks"):
        m = re.search(r"\[(-?\d+), (-?\d+|~), (-?\d+)\].*?\((\d+) blocks", s(f"locate biome minecraft:{b}"))
        if m: spots.append((int(m[4]), int(m[1]), int(m[3]), b))
    _, cx, cz, biome = min(spots)
    lab.say(f"mountains {n}: {biome} at {cx} {cz}")
    step, r = 48, 6
    pts = [(cx + i * step, cz + j * step) for i in range(-r, r + 1) for j in range(-r, r + 1)]
    for x, z in pts: s(f"forceload add {x} {z}")
    h = {}
    for t in range(200):
        for x, z in pts:
            if (x, z) in h or not s.passed(f"loaded {x} 100 {z}"): continue
            s("kill @e[type=marker,tag=h]", f"execute positioned {x} 0 {z} positioned over motion_blocking_no_leaves run summon marker ~ ~ ~ {{Tags:[\"h\"]}}")
            m = re.search(r"d, (-?[\d.]+)d,", s("data get entity @e[type=marker,tag=h,limit=1] Pos"))
            if m: h[x, z] = float(m[1])
        if len(h) == len(pts): break
        time.sleep(2)
    s("forceload remove all")
    P = max(h.values())
    # beside the slope: open ground with much height around it, not in water
    best = None
    for (x, z), y in h.items():
        if abs(x - cx) > 200 or abs(z - cz) > 200: continue
        near = [v for (a_, b_), v in h.items() if 0 < math.hypot(a_ - x, b_ - z) <= 200]
        score = sorted(near)[len(near) * 3 // 4] - y - abs(y - sorted(near)[len(near) // 4])
        if best is None or score > best[0]: best = (score, x, z, y)
    _, x, z, y = best
    # four players side by side under the open sky
    s(f"forceload add {x} {z}"); time.sleep(2)
    y = int(y); s(f"fill {x - 1} {y} {z - 1} {x + 6} {y + 6} {z + 2} air", f"fill {x - 1} {y - 1} {z - 1} {x + 6} {y - 1} {z + 2} stone", "forceload remove all", f"setworldspawn {x} {y} {z}")
    F = min(h.values()); origin = (x, min(int(P) + 20, 280), z)
    lab.say(f"  start {x} {y} {z}, lowest {F:.0f}, highest {P:.0f}, origin {origin}")
    lab.hill, lab.hill_at = n, (s, None, origin, (x, y, z), ("--floor", int(F) + 15, "--roof", min(int(P) + 60, 310)))
    lab.gs = games(lab, s, view=a.view, heap="2400M")
    lab.hill_at = (s, lab.gs, *lab.hill_at[2:])
    return lab.hill_at


def a2(chase):
    def f(lab, exe, a, n):
        s, gs, origin, at, args = mountain(lab, a, n); k = a.rounds or 2
        # the first one makes the land and doesn't count
        lab.say("a round to make the land, which doesn't count"); round_(lab, s, gs, exe, origin, at, *args)
        got = rounds(lab, k, lambda: round_(lab, s, gs, exe, origin, at, *args, chase=chase))
        verdict(lab, f"A2{'b' if chase else 'a'}:{n}", "Told to land on a mountainside" + (" in the middle of a chase" if chase else ""), got, k, "nobody dies, nobody loses more than 5, at most 1 of 24 ends more than 3 below its first touch")
    return f


def a11(lab, exe, a, n):
    s, gs, origin, at, args = mountain(lab, a, n); k = a.rounds or 2
    round_(lab, s, gs, exe, origin, at, *args)
    import threading
    def one():
        done = threading.Event()
        def watch():
            t = time.monotonic()
            while time.monotonic() - t < 120 and not done.is_set():
                if len(marks) == 4 and any((st := g.state()) and st["tick"] > m + 5 and "g" in st["flags"] for g, m in zip(gs, marks)):
                    lab.say("  the server stops for 3 s"); s.freeze(3); return
                time.sleep(0.02)
        refill(s); home(s, *at); p = ring(lab, s, exe, origin, at, *args)
        if not p.wait("gathering", 60): p.ctrl_c(); return None
        t = time.monotonic()
        while time.monotonic() - t < 60 and not (flying(gs) and time.monotonic() - t > 10): time.sleep(0.1)
        ok = flying(gs); p.ctrl_c(); marks = [int(g.do("mark stop").split()[1]) for g in gs]
        w = threading.Thread(target=watch); w.start(); w.join(125); done.set()
        ls = [landing(g, m) for g, m in zip(gs, marks)]
        for l in ls: lab.say("  " + l["say"])
        return ls if ok else None
    got = rounds(lab, k, one)
    verdict(lab, f"A11:{n}", "The server stops for three seconds as the first one touches the mountain", got, k, "nobody dies, nobody loses more than 5, at most 1 of 8 slides more than 3")


# ---- lava

def lake(s, block="lava"):
    s("forceload add -150 -150 149 -1", "forceload add -150 0 149 149"); time.sleep(3)
    for z0, z1 in ((-150, -51), (-50, 49), (50, 149)): s(f"fill -150 {G - 1} {z0} 149 {G - 1} {z1} {block}")


def a3(lab, exe, a, _):
    s, gs = world(lab, a); k = a.rounds or 2
    got = rounds(lab, k, lambda: round_(lab, s, gs, exe, (0, G + 44, 0), (0, G, 0), chase=True))
    verdict(lab, "A3 flat", "Told to land in the middle of a chase, over flat ground", got, k, "nobody loses more than 5", slide=False)
    home(s, 220, G, 0); lake(s)
    got = rounds(lab, k, lambda: round_(lab, s, gs, exe, (0, G + 46, 0), (200, G, 0), chase=True))
    verdict(lab, "A3 lake", "The same over a lake of lava", got, k, "8 of 8 on dry ground, nobody loses more than 5", slide=False, dry=True)
    lake(s, "grass_block"); s("forceload remove all")


def a4(lab, exe, a, _):
    """Leaves the cliff standing, so nothing else should come after it on the same machine"""
    s, gs = world(lab, a); home(s, -200, G, 0)
    s("forceload add -110 -150 169 -1", "forceload add -110 0 169 149"); time.sleep(4)
    s(f"fill -110 {G - 1} -150 79 {G - 1} -1 lava", f"fill -110 {G - 1} 0 79 {G - 1} 149 lava")
    for y in range(G - 1, G + 39): s(f"fill 80 {y} -150 169 {y} -1 stone", f"fill 80 {y} 0 169 {y} 149 stone")
    low = rounds(lab, 1, lambda: round_(lab, s, gs, exe, (-10, G + 46, 0), (-200, G, 0), clear=True))
    verdict(lab, "A4 low cliff", "Beside lava and a low cliff, without fireworks", low, 1, "all on dry ground, nobody loses more than 5", slide=False, dry=True)
    for y in range(G + 39, G + 66): s(f"fill 80 {y} -150 169 {y} -1 stone", f"fill 80 {y} 0 169 {y} 149 stone")
    for n in range(1, 66): s(f"fill 80 {G + n} -150 {79 + n} {G + n} -1 air", f"fill 80 {G + n} 0 {79 + n} {G + n} 149 air")
    no = rounds(lab, 2, lambda: round_(lab, s, gs, exe, (20, G + 46, 0), (-200, G, 0), clear=True))
    verdict(lab, "A4 hillside, none", "Beside lava and a hillside, without fireworks", no, 2, "all on dry ground, nobody loses more than 5", slide=False, dry=True)
    full = rounds(lab, 2, lambda: round_(lab, s, gs, exe, (20, G + 46, 0), (-200, G, 0)))
    verdict(lab, "A4 hillside, full", "The hillside with full fireworks", full, 2, "all on dry ground, nobody loses more than 5", slide=False, dry=True)


# ---- with the lab's own director in place of the controller

def directed(lab, s, gs, where, height, wait, act=None):
    """goto all, wait there, then land. Returns the landings"""
    d = leader(lab); names = [g.name for g in gs]
    try:
        if not d.wait(names, lambda st: True, 60): lab.say("not all bots came to the director"); return None
        d.order(names, lambda i: {"do": "travel", "to": [where[0], where[1] + height, where[2]], "land": False})
        there = d.wait(names, lambda st: math.hypot(st["p"][0] - where[0], st["p"][2] - where[2]) < 60 and st["gliding"], 120)
        time.sleep(wait)
        if act: act(d, names)
        d.order(names, {"do": "land"}); marks = [int(g.do("mark stop").split()[1]) for g in gs]
        ls = [landing(g, m, 0, 150) for g, m in zip(gs, marks)]
        for l in ls: lab.say("  " + l["say"])
        if not there: lab.say("  the round doesn't count: not everybody got there"); return None
        return ls
    finally: d.close(); time.sleep(3)


def pack(lab, s, name):
    import shutil
    to = s.world / "datapacks" / name
    if not to.exists(): shutil.copytree(lab.src / "swarm" / name, to)
    s("reload"); time.sleep(3)


def a5(lab, exe, a, _):
    s, gs = world(lab, a); k = a.rounds or 6; pack(lab, s, "storm-pack")
    home(s, 0, G, 0); s("forceload add -96 -96 95 95"); time.sleep(4)
    home(s, 110, G, 0); s(f"execute positioned 0 {G} 0 run function storm:pillars"); time.sleep(3)
    def one(): refill(s); home(s, 110, G, 0); return directed(lab, s, gs, (0, G, 0), 100, 5)
    got = rounds(lab, k, one)
    verdict(lab, "A5", "Between pillars, with the lab's director in place of the controller", got, k, "24 of 24 alive, at most 4 lose more than 5, nobody uses more than 40 fireworks", slide=False, rockets=40, few=4)
    s(f"execute positioned 0 {G} 0 run function storm:clear", "forceload remove all")


def a7(lab, exe, a, _):
    s, gs = world(lab, a); k = a.rounds or 2; ls = []
    for _ in range(k):
        refill(s); home(s, 0, G, 0)
        d = leader(lab); names = [g.name for g in gs]
        d.wait(names, lambda st: True, 60)
        for n in names: s(f"item replace entity {n} armor.chest with elytra[damage=332]")
        marks = [int(g.do("mark up").split()[1]) for g in gs]
        d.order(names, {"do": "travel", "to": [0, G + 180, 0], "land": False})
        # the controller sends a bot down with less than 60 points on its elytra, and from high up earlier (planner, Rules::wing_at)
        t, down = time.monotonic(), set()
        while time.monotonic() - t < 240 and len(down) < 4:
            for g in gs:
                st = g.state()
                if lab.real:  # it does that by itself
                    if st and "g" in st["flags"] and time.monotonic() - t > 40: down.add(g.name)
                elif g.name not in down and st and st["wing"] < max(60, 10 + (st["pos"][1] - 64) / 4) and "f" in st["flags"]: down.add(g.name); d.order([g.name], {"do": "land"}); lab.trace(f"{g.name} down at wing {st['wing']}, y {st['pos'][1]:.0f}")
            time.sleep(0.1)
        time.sleep(45); d.close()
        for g, m in zip(gs, marks):
            rows = [r for r in g.ticks() if r[0] >= m]; st = g.state()
            ls.append({"name": g.name, "dead": any("d" in r[10] for r in rows), "wing": st["wing"], "ground": "g" in st["flags"], "top": max(r[3][1] for r in rows), "lost": round(sum(max(0, x[7] - y[7]) for x, y in zip(rows, rows[1:])), 1)})
            lab.say(f"  {ls[-1]}")
    lab.result("A7", "A nearly worn elytra, 180 blocks up, with the lab's director", all(not l["dead"] and l["ground"] and l["wing"] >= 1 for l in ls), f"{sum(not l['dead'] and l['ground'] and l['wing'] >= 1 for l in ls)} of {len(ls)} landed alive with a point left, least {min(l['wing'] for l in ls)}", "8 of 8", [l for l in ls if l["dead"] or l["wing"] < 1])


def a12(lab, exe, a, _):
    s, gs = world(lab, a); k = a.rounds or 3
    def stripes(b):
        for z in range(-60, 51, 10): s(f"fill -60 {G - 1} {z} 60 {G - 1} {z + 5} {b}")
    home(s, 0, G, 0); s("forceload add -64 -64 63 63"); time.sleep(3); home(s, 90, G, 0); stripes("magma_block")
    def off(g, l):
        x, y, z = l["at"]; return not s.passed(f"block {math.floor(x)} {G - 1} {math.floor(z)} magma_block")
    fine, all_, lost, notes = 0, 0, [], []
    for _ in range(k):
        refill(s); home(s, 90, G, 0); ls = directed(lab, s, gs, (0, G, 0), 60, 5)
        if not ls: continue
        time.sleep(30)
        for g, l in zip(gs, ls):
            p, q = s.pos(g.name), None; time.sleep(0.3); q = s.pos(g.name); still = math.dist(p, q) < 0.05
            # what it stands on, and what it lost since it touched down
            on = s.passed(f"block {math.floor(q[0])} {G - 1} {math.floor(q[2])} magma_block"); all_ += 1; good = still and not on and not l["dead"]; fine += good
            hp = g.state()["hp"]; lost.append(max(l["lost"], 20 - hp)); notes += [] if good else [f"{l['say']}, now at {q}, {'on magma' if on else 'off it'}"]
    lab.result("A12 stripes", "Landing on stripes of magma, with the lab's director", None if all_ < 4 * k else fine == all_ and max(lost) <= 2, f"{fine} of {all_} stand still off the magma, most lost {max(lost, default=0):.1f}", "12 of 12, nobody loses more than 2", notes)
    s(f"fill -60 {G - 1} -60 60 {G - 1} 60 magma_block"); refill(s); home(s, 90, G, 0); ls = directed(lab, s, gs, (0, G, 0), 60, 5)
    if ls:
        time.sleep(60); hp = [g.state()["hp"] for g in gs]
        d = leader(lab); names = [g.name for g in gs]; d.wait(names, lambda st: True, 60)
        d.order(names, lambda i: {"do": "travel", "to": [30 * i, G + 60, 0], "land": False}); up = 0; t = time.monotonic()
        while time.monotonic() - t < 40 and up < 4: up = sum("f" in g.state()["flags"] for g in gs); time.sleep(0.5)
        lab.result("A12 all magma", "In the middle of nothing but magma, with the lab's director", min(hp) >= 18 and up == 4 and not any(l["dead"] for l in ls), f"health a minute later {hp}, {up} of 4 took off again", "nobody loses more than 2, 4 of 4 take off")
        d.order(names, {"do": "travel", "to": [90, G, 0], "land": True}); time.sleep(40); d.close()
    s(f"fill -60 {G - 1} -60 60 {G - 1} 60 grass_block", "forceload remove all")


# ---- games and servers that go away

def rejoin(g):
    for _ in range(20):
        try: g.do("close"); g.join(); return time.monotonic()
        except RuntimeError: g.do("leave"); time.sleep(1)
    raise RuntimeError(f"{g.name} can't come back")


def a6(lab, exe, a, _):
    """The half with swarm-run: Bot1 comes back at once, Bot2 after two minutes"""
    s, gs = world(lab, a); k, ok, notes = a.rounds or 3, 0, []
    for i in range(k):
        refill(s); home(s, 0, G, 0)
        p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 2, "--origin", f"0,{G + 44},0", "--out", "flights-a6")
        if not p.wait("gathering", 60): notes.append("nobody gathered"); p.ctrl_c(); continue
        t = time.monotonic()
        while time.monotonic() - t < 60 and not flying(gs[1:3]): time.sleep(0.1)
        time.sleep(2); s("kick Bot1", "kick Bot2"); time.sleep(1)
        t = rejoin(gs[1]); m = int(gs[1].do("mark back").split()[1]); l = landing(gs[1], m, 0, 60)
        down = time.monotonic() - t
        good = l["stands"] and not l["dead"] and not l["wet"] and down <= 70
        lab.say(f"  Bot1 after {down:.0f} s: {l['say']}")
        time.sleep(max(0, 120 - (time.monotonic() - t))); t = rejoin(gs[2]); on = p.wait("closing in|^Flight 1", 180)
        st = gs[2].state(); ok += good; notes += [] if good else [l["say"]]
        lab.say(f"  Bot2 back, the flight {'goes on' if on else 'did not go on in 3 minutes'}, Bot2 {st['flags']} {st['hp']}")
        if not on: notes.append("the flight didn't go on once Bot2 was back")
        p.ctrl_c(); time.sleep(20)
    lab.result("A6 swarm-run", "A game that drops out in the air and comes back", ok == k and not notes, f"{ok} of {k} on dry ground, alive, within 60 seconds", "3 of 3", notes)


def a6c(lab, exe, a, _):
    """The half with the controller: on the way to 1500 0 Bot1 is kicked, joins at once, and the controller lands it"""
    s, gs = world(lab, a); k, ok, notes = a.rounds or 3, 0, []
    for i in range(k):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("goto all 1500 0"); t = time.monotonic()
        while time.monotonic() - t < 90 and not flying(gs): time.sleep(.2)
        time.sleep(20); n = len(p.lines); s("kick Bot1"); time.sleep(1); t = rejoin(gs[1]); m = int(gs[1].do("mark back").split()[1]); l = landing(gs[1], m, 0, 60); down = time.monotonic() - t
        said = [q for q in p.lines[n:] if "Bot1" in q]; good = l["stands"] and not l["dead"] and not l["wet"] and down <= 70; ok += good; lab.say(f"  Bot1 after {down:.0f} s: {l['say']}; the controller: {said[:3]}"); notes += [] if good else [l["say"]]
        p.type("stop now"); time.sleep(45); p.type("quit now"); p.end(10)
    lab.result("A6", "A game that drops out in the air and comes back", ok == k, f"{ok} of {k} on dry ground, alive, within 60 seconds", "3 of 3", notes)


def a9(lab, exe, a, _):
    s, gs = world(lab, a); k = a.rounds or 3; ls = []
    for i in range(k):
        refill(s); home(s, 0, G, 0)
        p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 2, "--origin", f"0,{G + 44},0", "--out", "flights-a9")
        if not p.wait(r"\bgo\b|closing in", 120): lab.say("it never said go: " + " / ".join(p.lines[-5:]))
        time.sleep(3 if i % 2 else 8)
        s.p.kill(); s.p.wait(); p.ctrl_c(); time.sleep(3)
        for g in gs: g.do("leave")
        s.start(); marks = []
        for g in gs: rejoin(g); marks.append(int(g.do("mark back").split()[1]))
        for g, m in zip(gs, marks):
            l = landing(g, m, 0, 90); ls.append(l); lab.say("  " + l["say"] + f", after {l['after'] and l['after'] / 20} s")
    good = sum(l["stands"] and not l["dead"] and not l["wet"] and not l["lava"] and l["after"] <= 1800 for l in ls)
    lab.result("A9", "The server and the planner go down together", good == len(ls), f"{good} of {len(ls)} stand on dry ground within 90 seconds, alive", "12 of 12", [l["say"] for l in ls if not l["stands"] or l["dead"]])


def a10(lab, exe, a, _):
    s, gs = world(lab, a); stops, last, notes, flights = 0, 0, [], 6
    refill(s); home(s, 0, G, 0)
    p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", flights, "--home", f"0,{G},0", "--out", "flights-a10"); seen = 0
    while p.p.poll() is None and stops < 3 and time.monotonic() - p.t0 < 1500:
        new = p.lines[seen:]; seen = len(p.lines)
        if any("closing in" in l for l in new) and time.monotonic() - last > 30:
            m = s.log.size(); s.freeze(3); last = time.monotonic(); time.sleep(2); late = "Can't keep up" in s.log.since(m); stops += late; lab.say(f"  a stop, the server's log {'says so' if late else 'does not say so'}")
        time.sleep(0.05)
    p.end(300); said = "\n".join(p.lines); dead = re.findall(r"(\w+) died", said); again = said.count("is flown again"); real = re.findall(r"(Runner|Bot\d) (?:was|fell|hit|died|experienced|drowned|burned|tried|went)[^\n]*", s.log.since(0))
    print("\n".join(p.lines[-60:]))
    lab.result("A10", "A server that stops for three seconds in a chase", None if stops < 3 else not again and not dead, f"{stops} stops counted, {again} flights started over, swarm-run said of {len(dead)} that they died, the server of {len(real)}", "no flight starts over, nobody is said to have died")


def a8(lab, exe, a, _):
    for g in lab.games: g.stop()
    for s in lab.servers: s.stop()
    lab.games.clear(); lab.__dict__.pop("flat", None)
    s = lab.server("sea", props={"level-seed": 5, "difficulty": "peaceful", "view-distance": a.view, "generate-structures": "false"}, heap="5G").start(); s(*RULES)
    def open_sea(x, z):
        """Water at sea level all the way there and 200 blocks round the place 300 blocks on"""
        ps = [(x + a, z + b) for a in range(0, 501, 100) for b in (-200, -100, 0, 100, 200)]
        for p in ps: s("forceload add %d %d" % p)
        try:
            for p in ps:
                e = time.monotonic() + 40
                while not s.passed("loaded %d 62 %d" % p) and time.monotonic() < e: time.sleep(.2)
                if not s.passed("block %d 62 %d water" % p): return False
            return True
        finally: s("forceload remove all")
    place = None
    for i in range(24):
        m = re.search(r"\[(-?\d+), (-?\d+|~), (-?\d+)\]", s(f"execute positioned {(i % 5) * 2500} 64 {(i // 5) * 2500} run locate biome minecraft:{'deep_ocean' if i % 2 else 'deep_lukewarm_ocean'}"))
        if not m: continue
        for d in (0, -500):
            if open_sea(int(m[1]) + d, int(m[3])): place = (int(m[1]) + d, int(m[3])); break
        if place: break
    if not place: lab.result("A8", "Landing at sea without fireworks", None, "found no open sea of 500 blocks"); return
    x, z = place; lab.say(f"open sea from {x} {z} on")
    s(f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}"); time.sleep(10); s(f"fill {x - 4} 63 {z - 4} {x + 4} 63 {z + 4} oak_planks", f"fill {x - 4} 64 {z - 4} {x + 4} 68 {z + 4} air", f"setworldspawn {x} 64 {z}")
    gs = lab.gs = games(lab, s, view=a.view); names = [g.name for g in gs]; ls = []
    for _ in range(a.rounds or 2):
        refill(s); home(s, x - 2, 64, z); d = leader(lab); d.wait(names, lambda st: True, 60)
        to = [x + 300, 124, z]; d.order(names, {"do": "travel", "to": to, "land": False})
        d.wait(names, lambda st: math.hypot(st["p"][0] - to[0], st["p"][2] - to[2]) < 80, 90); time.sleep(5)
        s("clear @a firework_rocket"); marks = [int(g.do("mark stop").split()[1]) for g in gs]; d.order(names, {"do": "land"}); time.sleep(120)
        for g, m in zip(gs, marks):
            rows = [r for r in g.ticks() if r[0] >= m]; y = g.state()["pos"][1]
            ls.append({"name": g.name, "dead": any("d" in r[10] for r in rows), "top": y > 61, "y": round(y, 1), "air": min(r[9] for r in rows), "lost": round(sum(max(0, p[7] - q[7]) for p, q in zip(rows, rows[1:]) if q[9] <= 0), 1)}); lab.say(f"  {ls[-1]}")
        for n in names: s(f"give {n} firework_rocket 64")
        t = time.monotonic(); d.order(names, lambda i: {"do": "travel", "to": [to[0] + 40 * i, 130, to[2]], "land": False}); up = 0
        while time.monotonic() - t < 60 and up < 4: up = sum("f" in g.state()["flags"] and g.state()["pos"][1] > 66 for g in gs); time.sleep(0.5)
        for l in ls[-4:]: l["up"] = up
        for g in gs:
            q = g.state()
            if "f" not in q["flags"] or q["pos"][1] <= 66: lab.say(f"  {g.name} isn't: at {q['pos']} {q['flags']!r}, {q['rockets']} rockets, the elytra lasts {q['wing']}, its orders' answers {d.bots.get(g.name, {}).get('cannot')}, chat {g.chat()[-5:]}")
        lab.say(f"  {up} of 4 in the air again after {time.monotonic() - t:.0f} s"); d.order(names, {"do": "land"}); d.close(); time.sleep(3)
    lab.result("A8", "Landing at sea without fireworks, with the lab's director", all(not l["dead"] and l["top"] and not l["lost"] and l["up"] == 4 for l in ls), f"{sum(not l['dead'] and l['top'] and not l['lost'] for l in ls)} of {len(ls)} at the surface after two minutes, no health lost to drowning; in the air again: {[l['up'] for l in ls[::4]]} of 4", "8 of 8, 8 of 8", [l for l in ls if l["dead"] or not l["top"] or l["lost"]])


CHECKS = {"A1": a1, "A2a": a2(False), "A2b": a2(True), "A3": a3, "A4": a4, "A5": a5, "A6": a6, "A7": a7, "A8": a8, "A9": a9, "A10": a10, "A11": a11, "A12": a12}
