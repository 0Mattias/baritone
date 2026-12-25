"""Part B: long ways, with the controller 4.2. ways 4.2 4.3 4.4 4.5 4.12 B1 B2 [--rounds N], and 4.6 to 4.10 of FOURTH-TEST"""
import argparse, math, re, time
import lab as L
from swarm import *
from parts.bots import mountain, rejoin, world


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a.add_argument("--view", type=int, default=20); a.add_argument("--place", type=int, default=1); a.add_argument("--fps", default="120"); a = a.parse_args(more); lab.view = a.view; L.OPTIONS["maxFps"] = a.fps
    for c in a.checks: lab.say(f"--- {c}"); CHECKS[c](lab, a)


def land_at(lab, s, x, z, r=2000):
    """A place over land near there, and how high it is: the first of a few that isn't water"""
    for i in range(24):
        q = (x + (i % 5) * 120, z + (i // 5) * 120); s(f"forceload add {q[0]} {q[1]}"); t = time.monotonic()
        while time.monotonic() - t < 60 and not s.passed(f"loaded {q[0]} 64 {q[1]}"): time.sleep(.5)
        s("kill @e[type=marker,tag=h]", f"execute positioned {q[0]} 0 {q[1]} positioned over motion_blocking run summon marker ~ ~ ~ {{Tags:[\"h\"]}}"); wet = "passed" in s("execute at @e[type=marker,tag=h,limit=1] if block ~ ~-1 ~ water"); m = re.search(r"d, (-?[\d.]+)d,", s("data get entity @e[type=marker,tag=h,limit=1] Pos")); s(f"forceload remove {q[0]} {q[1]}")
        if m and not wet: return q[0], float(m[1]), q[1]
    raise RuntimeError("only water there")


def arrived(p, start, x, z, names):
    w = who(p, start); return [n for n in names if n in w and "can't" not in w[n][0] and math.dist((w[n][1][0], w[n][1][2]), (x, z)) <= 150 and ("circl" in w[n][0] or math.dist((w[n][1][0], w[n][1][2]), (x, z)) <= 120)], w


def dead(gs, marks): return [g.name for g, m in zip(gs, marks) if any(r[0] >= m and "d" in r[10] for r in g.ticks())]
def marks(gs): return [int(g.do("mark start").split()[1]) for g in gs]


def b42(lab, a):
    "One bot, one way of 1,500 blocks"
    s, gs = world(lab, a); ok, notes = 0, []
    for i in range(2):
        refill(s); home(s, 0, G, 0); g = gs[1]; m = marks(gs); t = time.monotonic()
        p = control(lab, s, f"wait bots 4 60; goto Bot1 {1500 if i == 0 else 0} {0 if i == 0 else 1500}; wait there 180; wait 20; who; stop; wait down 120; who", "--record", f"b42-{i}.jsonl"); p.end(400); x, z = ((1500, 0), (0, 1500))[i]
        first = next((k for k, l in enumerate(p.lines) if re.match(r"Bot1\s", l)), 0); near, w = arrived(p, first, x, z, ["Bot1"]); w1 = [l for l in p.lines if re.match(r"Bot1\s", l)]; q = [r for r in g.ticks() if r[0] >= m[1]]; lost = sum(max(0, u[7] - v[7]) for u, v in zip(q, q[1:])); good = near and not lost and not dead(gs, m); ok += bool(good); notes += w1
    lab.result("4.2", b42.__doc__, ok == 2, f"{ok} of 2 arrive and circle unhurt", "2 of 2", notes)


def b43(lab, a):
    "Four bots, 3,000 blocks over mountains, there and back"
    s, gs, origin, at, _ = mountain(lab, a, a.place); n = a.rounds or 5; names = [g.name for g in gs]; x, y, z = land_at(lab, s, at[0] + 3000, at[2]); good, notes, died, all_ = 0, [], [], 0
    for i in range(n):
        refill(s); home(s, *at); m = marks(gs)
        p = control(lab, s, f"wait bots 4 60; goto all {x} {z}; wait there 300; wait 20; who; goto all {at[0]} {at[2]}; wait there 300; wait 20; who; stop; wait down 120; who", "--record", f"b43-{i}.jsonl"); p.end(1000)
        parts = [j for j, l in enumerate(p.lines) if re.match(r"(Runner|Bot\d)\s", l) and not (j and re.match(r"(Runner|Bot\d)\s", p.lines[j - 1]))]
        for (gx, gz), j in zip(((x, z), (at[0], at[2])), parts):
            w = who(type("P", (), {"lines": p.lines[j:j + 4]})); there = [q for q in w if "can't" not in w[q][0] and math.dist((w[q][1][0], w[q][1][2]), (gx, gz)) <= 120]; good += len(there); all_ += 4; notes += [f"round {i + 1}: {q} {w[q]}, wanted {gx} {gz}" for q in w if q not in there]
        late = [l for l in p.lines if l.startswith("Not so in time")]; died += dead(gs, m); lab.say(f"  round {i + 1}: {good} of {all_} so far, {len(late)} waits ran out, died {died}")
        if died: break
    lab.result("4.3", b43.__doc__, None if all_ < 8 * n and not died else good >= math.ceil(all_ * 37 / 40) and not died, f"{good} of {all_} ways arrive, {len(died)} died", "37 of 40 within 5 minutes, nobody dies", notes)


def b44(lab, a):
    "Stop on the way, over mountains and over water"
    s, gs, origin, at, _ = mountain(lab, a, a.place); x, y, z = land_at(lab, s, at[0] + 3000, at[2]); ls = []; waits = (30, 40, 50, 60, 70)[:a.rounds or 5]
    for w in waits:
        refill(s); home(s, *at); p = control(lab, s); p.type("wait bots 4 60"); p.type(f"goto all {x} {z}")
        t = time.monotonic()
        while time.monotonic() - t < 90 and not all("f" in g.state()["flags"] for g in gs): time.sleep(.2)
        time.sleep(w); p.type("stop now"); m = marks(gs); r = [landing(g, k, 0, 125) for g, k in zip(gs, m)]; ls += r; p.type("who"); time.sleep(1); p.type("quit now"); p.end(30)
        for l in r: lab.say(f"  after {w} s: {l['say']}")
        if any(l["dead"] for l in r): break
    ok = [l for l in ls if l["stands"] and not l["dead"] and not l["wet"] and not l["lava"] and l["lost"] <= 5]
    lab.result("4.4", b44.__doc__, len(ok) == 4 * len(waits), f"{len(ok)} of {len(ls)} on dry ground within 2 minutes having lost 5 or less, {sum(l['dead'] for l in ls)} died, most lost {max(l['lost'] for l in ls)}", "20 of 20", [l["say"] for l in ls if l not in ok])


def burns(g, k):
    """Where and how it first burned, touched lava or died since its mark"""
    r = [q for q in g.ticks() if q[0] >= k]; i = next((i for i, q in enumerate(r) if any(c in q[10] for c in "dbl")), None)
    if i is None: return None
    a, z = r[max(0, i - 20)], r[min(len(r) - 1, i + 100)]
    return f"{g.name} {r[i][10]!r} {i / 20:.1f} s after the start at {tuple(round(c) for c in r[i][3])}, at {math.dist(r[i][4], (0, 0, 0)):.1f} blocks a tick, health {r[i][7]:.0f}; a second before it was at {tuple(round(c) for c in a[3])} {a[10]!r}, 5 s later health {z[7]:.0f} {z[10]!r} at {tuple(round(c) for c in z[3])}"


def nether(lab, a):
    """Everybody on a floor of stone in an open cave of the Nether, where route H2 starts, with a roof of blocks over it"""
    s, gs = world(lab, a); N = "execute in minecraft:the_nether run "; x, y, z = -470, 97, -373
    if not hasattr(lab, "room"):
        lab.room = (x, y, z); s(N + f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}"); time.sleep(8); wet = s.filled(N + f"fill {x - 12} {y - 6} {z - 12} {x + 12} {y + 12} {z + 12} air replace lava"); s(N + f"fill {x - 6} {y - 1} {z - 6} {x + 6} {y - 1} {z + 6} stone", N + f"fill {x - 6} {y} {z - 6} {x + 6} {y + 5} {z + 6} air", N + f"fill {x - 6} {y + 6} {z - 6} {x + 6} {y + 6} {z + 6} stone"); lab.say(f"  the floor is at {lab.room}, {wet} blocks of lava taken away round it")
    refill(s)
    for i, g in enumerate(gs): s(N + f"tp {g.name} {x + 2 * i - 3}.5 {y} {z}.5 -90 0")
    time.sleep(5)
    if any("l" in g.state()["flags"] or "b" in g.state()["flags"] for g in gs): raise RuntimeError("the floor isn't a safe place to start")
    return s, gs


def b45(lab, a):
    "The Nether, 1,000 blocks"
    good, notes, died, n = 0, [], [], a.rounds or 5
    for i in range(n):
        s, gs = nether(lab, a); m = marks(gs); ang = i * 2 * math.pi / 5; x, z = lab.room[0] + round(1000 * math.cos(ang)), lab.room[2] + round(1000 * math.sin(ang))
        p = control(lab, s, f"wait bots 4 60; goto all {x} {z}; wait done 300; who", "--record", f"b45-{i}.jsonl"); p.end(420); time.sleep(5)
        for g, k in zip(gs, m):
            st = g.state(); d = math.dist(st["pos"][::2], (x, z)); ok = "g" in st["flags"] and st["dim"].endswith("the_nether") and d <= 150; good += ok; notes += [] if ok else [f"round {i + 1}: {g.name} {d:.0f} from the place at {st['pos']}, {st['flags']}, {st['hp']} health"]
        burnt = [g.name for g, k in zip(gs, m) if (w := burns(g, k)) and not notes.append(w)]; died += dead(gs, m); lab.say(f"  round {i + 1}: {good} of {4 * (i + 1)} so far, died {died}, burned {burnt}"); died += burnt
        if died: break
    lab.result("4.5", b45.__doc__, good >= math.ceil(4 * n * 17 / 20) and not died, f"{good} of {4 * n} land within 150 blocks, burned or died: {died}", "17 of 20, nobody burns or dies", notes)


def b46(lab, a):
    "Stop on the way in the Nether"
    good, notes, bad, waits = 0, [], [], (10, 17, 25, 32, 40)[:a.rounds or 5]
    for w in waits:
        s, gs = nether(lab, a); m = marks(gs); p = control(lab, s, f"wait bots 4 60; goto all {lab.room[0] + 1000} {lab.room[2] + 300}; wait {w}; stop; wait down 180; who"); p.end(420); time.sleep(3)
        for g, k in zip(gs, m):
            r = [q for q in g.ticks() if q[0] >= k]; ok = "g" in r[-1][10] and not any(c in q[10] for q in r for c in "dbl"); good += ok; notes += [] if ok else [f"after {w} s: {g.name} at {r[-1][3]} {r[-1][10]}, burned or died {any(c in q[10] for q in r for c in 'dbl')}"]
        notes += [w for g, k in zip(gs, m) if (w := burns(g, k))]
    lab.result("4.6", b46.__doc__, good == 4 * len(waits), f"{good} of {4 * len(waits)} down, unburned", "20 of 20", notes)


def b412(lab, a):
    "disconnectOnArrival on, 800 blocks, stop, here and in the Nether"
    r = []
    for hell in (False, True):
        if hell: s, gs = nether(lab, a)
        else: s, gs = world(lab, a); refill(s); home(s, 0, G, 0)
        for g in gs: g.say("#set disconnectOnArrival true")
        p = control(lab, s, "wait bots 4 60; goto all %d %d; wait there 200; wait 5; stop; wait down 120; who" % ((lab.room[0] + 800, lab.room[2]) if hell else (800, 0))); p.end(450); time.sleep(3); st = [g.state() for g in gs]; r.append([bool(x) and "g" in x["flags"] for x in st])
        for g, x in zip(gs, st):
            if not x: rejoin(g)
            g.say("#set disconnectOnArrival false")
    lab.result("4.12", b412.__doc__, all(all(x) for x in r), f"on the ground and still on the server: {r}", "all four, both times")


def b48(lab, a):
    "Hardly any fireworks"
    s, gs = world(lab, a); ok, notes = 0, []
    for i in range(a.rounds or 3):
        refill(s); home(s, 0, G, 0); s("item replace entity Bot2 weapon.offhand with air", *(f"item replace entity Bot2 hotbar.{k} with air" for k in range(9)), "item replace entity Bot2 hotbar.0 with firework_rocket 16"); m = marks(gs)
        p = control(lab, s, "wait bots 4 60; goto all 3000 0; wait there 300; wait 5; who; stop; wait down 120; who"); p.end(600); x = landing(gs[2], m[2] + 200, 0, 5); why = [l for l in p.lines if "Bot2" in l and re.search(r"firework|rocket", l)]; far = [g.name for g in (gs[0], gs[1], gs[3]) if max(r[3][0] for r in g.ticks() if r[0] >= m[1]) > 2850]
        good = x["stands"] and not x["dead"] and why and len(far) == 3; ok += bool(good); notes.append(f"{x['say']}; said {why[:1]}; there {far}")
    lab.result("4.8", b48.__doc__, ok == (a.rounds or 3), f"{ok} of {a.rounds or 3}", "3 of 3", notes)


def b49(lab, a):
    "The controller is stopped on the way, and started again"
    s, gs = world(lab, a); ok, notes = 0, []
    for i in range(a.rounds or 3):
        refill(s); home(s, 0, G, 0); p = control(lab, s, "wait bots 4 60; goto all 3000 0; wait there 300"); p.wait("goto|going|3000", 90); time.sleep(40); p.ctrl_c(); m = marks(gs); ls = [landing(g, k, 40, 125) for g, k in zip(gs, m)]; refill(s)
        q = control(lab, s, "wait bots 4 60; who; goto all 0 0; wait there 300; who; stop; wait down 120"); t = time.monotonic(); back = q.wait(r"^Bot3\s", 60); t = time.monotonic() - t; q.end(600); good = all(l["stands"] and not l["dead"] for l in ls) and back and t <= 32 and not any("Not so in time" in l for l in q.lines); ok += bool(good); notes.append(f"down {[l['stands'] for l in ls]}, all back after {t:.0f} s, in time {not any('Not so in time' in l for l in q.lines)}")
    lab.result("4.9", b49.__doc__, ok == (a.rounds or 3), f"{ok} of {a.rounds or 3}", "3 of 3", notes)


def b1(lab, a):
    "Joining again after a server was slow for minutes"
    s, gs = world(lab, a); ok, notes = 0, []
    for i in range(a.rounds or 3):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("hold all"); time.sleep(20); m = s.log.size()
        for _ in range(8): s.freeze(3); time.sleep(14)
        late = s.log.since(m).count("Can't keep up"); s("kick Bot1"); time.sleep(1); rejoin(gs[1]); time.sleep(30); x = gs[1].state()["pos"]; n = len(p.lines); p.type("goto Bot1 200 0"); t = time.monotonic(); took = None
        while time.monotonic() - t < 15 and took is None:
            time.sleep(.2); st = gs[1].state()
            if math.dist(st["pos"], x) > 3 and "f" in st["flags"]: took = time.monotonic() - t
        bad = [l for l in p.lines if "Is it on another server" in l]; p.type("stop now"); time.sleep(40); p.type("quit now"); p.end(60); good = late >= 6 and not bad and took is not None and took <= 10; ok += good; notes.append(f"{late} lines 'Can't keep up', took the order after {took and round(took, 1)} s, 'another server' {len(bad)} times")
        if late < 6: notes.append("too few such lines, so this round doesn't count")
    lab.result("B1", b1.__doc__, ok == (a.rounds or 3), f"{ok} of {a.rounds or 3}", "3 of 3", notes)


def b2(lab, a):
    "Four bots that hold side by side"
    s, gs = world(lab, a); ok, notes = 0, []
    for i in range(a.rounds or 2):
        refill(s); home(s, 0, G, 0); p = control(lab, s); p.type("wait bots 4 60"); p.type("goto all 0 0"); t = time.monotonic()
        while time.monotonic() - t < 60 and not all("f" in g.state()["flags"] for g in gs): time.sleep(.1)
        p.type("hold all"); time.sleep(10); at = [g.state()["pos"] for g in gs]; pairs = [(abs(u[1] - v[1]), math.dist(u[::2], v[::2])) for j, u in enumerate(at) for v in at[j + 1:]]; p.type("who"); good = all(h >= 10 or d >= 24 for h, d in pairs); ok += good; notes.append("height and side: " + ", ".join(f"{h:.0f}/{d:.0f}" for h, d in pairs)); p.type("stop now"); time.sleep(40); p.type("quit now"); p.end(60)
    lab.result("B2", b2.__doc__, ok == (a.rounds or 2), f"{ok} of {a.rounds or 2}", "each two 10 apart in height or 24 to the side", notes)


CHECKS = {"4.2": b42, "4.3": b43, "4.4": b44, "4.5": b45, "4.6": b46, "4.8": b48, "4.9": b49, "4.12": b412, "B1": b1, "B2": b2}
