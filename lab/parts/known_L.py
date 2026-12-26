"""How a swarm's bot lands by itself in a low cave over lava, until it's down or dead: known_L cave [--rounds N] [--rockets N]"""
import argparse, collections, math, random, time
from swarm import *
from parts.known_C import world

Z, H, WAIT = 400, 13, 150


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a.add_argument("--rockets", type=int, default=32); a.add_argument("--view", type=int, default=20); a = a.parse_args(more); lab.view = a.view
    for lab.build in ("new", "old") if lab.jars.get("old") else ("new",):
        for c in a.checks: lab.say(f"--- {c}, {lab.build}"); CHECKS[c](lab, a)


def few(s, n):
    """Only so many fireworks, as nobody has 640 on him: one that hangs under the roof has to come down some time"""
    refill(s, rockets=False)
    for x in NAMES: s(f"clear {x} firework_rocket", f"item replace entity {x} weapon.offhand with firework_rocket {n}")


def how(rows, rocks):
    """How a landing went, and where each bit of health went: lava (and its fire), floor, wall, or roof (up there with nothing beside it)"""
    where, end, out = collections.Counter(), None, "hangs"
    for i, (x, y) in enumerate(zip(rows, rows[1:]), 1):
        p, f = y[3], y[10]
        near = min([60 - abs(p[0]), 60 - abs(p[2] - Z)] + [max(abs(p[0] - bx), abs(p[2] - bz)) - 2.5 for bx, bz in rocks]) < 2.5
        if y[7] < x[7]: where["lava" if "l" in f or "b" in f else "wall" if near else "floor" if "g" in f or p[1] < 65 else "roof"] += x[7] - y[7]
        # one that has died is at the spawn on the next tick that is written down
        if "d" in f or y[7] <= 0 or abs(p[2]) < 100: out, end = "DEAD", i; break
    stand = stands(rows)
    if out != "DEAD" and stand is not None: out, end = "stands", stand
    upto = rows[:(end or len(rows) - 1) + 1]
    last = next((r for r in reversed(upto) if abs(r[3][2]) >= 100), upto[-1])
    return {"how": out, "ticks": len(upto), "rockets": rows[0][11] - min(r[11] for r in upto if abs(r[3][2]) >= 100), "where": {k: round(v, 1) for k, v in where.items()}, "lost": sum(where.values()), "at": tuple(round(c, 1) for c in last[3]), "lava": any("l" in r[10] for r in upto),
            "roof": sum(r[3][1] > G + H - 0.9 for r in upto), "hp": last[7]}


def cave(lab, a):
    """The cave of known_C roof: 118 wide and 13 high, a lake of lava with pillars and a few banks. They fly out from the middle, and are told to land while a firework burns"""
    s, gs = world(lab, a); names = [g.name for g in gs]; ls, n, rocks = [], a.rounds or 12, []
    home(s, 0, G, Z - 90); s(f"forceload add -64 {Z - 64} 63 {Z + 63}"); time.sleep(5)
    s(f"fill -62 {G - 1} {Z - 62} 62 {G - 1} {Z + 62} lava", f"fill -62 {G + H} {Z - 62} 62 {G + H} {Z + 62} stone")
    for w in (f"-62 {G} {Z - 62} -60 {G + H} {Z + 62}", f"60 {G} {Z - 62} 62 {G + H} {Z + 62}", f"-62 {G} {Z - 62} 62 {G + H} {Z - 60}", f"-62 {G} {Z + 60} 62 {G + H} {Z + 62}"): s(f"fill {w} stone")
    s(f"fill -8 {G - 1} {Z - 8} 8 {G - 1} {Z + 8} stone"); r = random.Random(7)
    for i in range(-6, 7):
        for k in range(-6, 7):
            if max(abs(i), abs(k)) < 2: continue
            x, z, d = i * 9, Z + k * 9, r.random()
            if d < .14: s(f"fill {x - 2} {G - 1} {z - 2} {x + 2} {G + H} {z + 2} stone"); rocks.append((x + .5, z + .5))
            elif d > .9: s(f"fill {x - 4} {G - 1} {z - 4} {x + 4} {G - 1} {z + 4} stone")
    lab.say("  the cave is " + ("there" if all("passed" in s(f"execute if block {q} stone") for q in (f"0 {G + H} {Z}", f"-61 {G + 5} {Z}", f"0 {G - 1} {Z}")) and "passed" in s(f"execute if block 20 {G - 1} {Z - 14} lava") else "NOT as it should be"))
    for i in range(n):
        few(s, a.rockets); home(s, -2, G, Z); d = leader(lab)
        if not d.wait(names, lambda st: True, 60): lab.say("not all bots came to the director"); d.close(); continue
        way = [math.pi / 2 * k + i * .7 for k in range(4)]
        d.order(names, lambda k: {"do": "fly", "at": [round(45 * math.cos(way[k])), G + 7, round(Z + 45 * math.sin(way[k]))], "vel": [0, 0, 0], "from": 0}); time.sleep(3 + (i % 4) * .7)
        d.order(names, {"do": "land"}); marks = [int(g.do("mark stop").split()[1]) for g in gs]; end = time.monotonic() + WAIT; time.sleep(5)
        while True:
            got = [how([q for q in g.ticks() if q[0] >= m], rocks) for g, m in zip(gs, marks)]
            if all(l["how"] != "hangs" for l in got) or time.monotonic() > end: break
            time.sleep(3)
        for g, l in zip(gs, got): lab.say(f"  {i}: {g.name} {l['how']} at {l['at']} after {l['ticks']} ticks, {l['roof']} of them at the roof, {l['rockets']} rockets, lost {l['lost']:.1f} {l['where'] or ''}" + (" in LAVA" if l["lava"] else ""))
        ls += got; d.close(); time.sleep(3)
    dead, hang, k = sum(l["how"] == "DEAD" for l in ls), sum(l["how"] == "hangs" for l in ls), max(1, len(ls)); where = collections.Counter()
    for l in ls: where.update(l["where"])
    lab.result(f"L6 {lab.build}", f"Lands in a low cave over lava, with {a.rockets} fireworks", None if len(ls) < 4 * n else dead + hang <= n / 4, f"{dead} of {len(ls)} died, {hang} not down after {WAIT} s, {sum(l['lava'] for l in ls)} got into the lava, {sum(l['lost'] for l in ls) / k:.1f} health ({', '.join(f'{x} {v / k:.1f}' for x, v in where.most_common())}) and {sum(l['rockets'] for l in ls) / k:.1f} fireworks each, in the middle {sorted(l['ticks'] for l in ls)[k // 2] if ls else 0} ticks",
               "at most 1 in 16", [str(l) for l in ls if l["how"] != "stands" or l["lost"] > 5])
    home(s, 0, G, Z - 90); s("forceload remove all")


CHECKS = {"cave": cave}
