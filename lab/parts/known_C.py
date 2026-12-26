"""How a swarm's bot lands and travels by itself, with the lab's director: known_C roof cover worn ridge [--rounds N]"""
import argparse, math, random, re, time
from swarm import *
from parts.bots import directed, pack


def world(lab, a):
    """The flat world with four games of the build that is up"""
    if getattr(lab, "is_up", None) != lab.build:
        for g in lab.games: g.stop()
        for s in lab.servers: s.stop()
        lab.games.clear(); time.sleep(3)
        lab.flat = flat(lab, a.view); lab.gs = games(lab, lab.flat, view=a.view, build=lab.build); lab.is_up = lab.build
    return lab.flat, lab.gs


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a.add_argument("--view", type=int, default=20); a = a.parse_args(more); lab.view = a.view
    for lab.build in ("new", "old") if lab.jars.get("old") else ("new",):
        for c in a.checks: lab.say(f"--- {c}, {lab.build}"); CHECKS[c](lab, a)


def roof(lab, a):
    """A cave 118 wide and 13 high: a lake of lava with pillars and a few banks. They take off from the middle, and are told to land while a firework burns"""
    s, gs = world(lab, a); names = [g.name for g in gs]; Z, H, ls, n = 400, 13, [], a.rounds or 8
    home(s, 0, G, Z - 90); s(f"forceload add -64 {Z - 64} 63 {Z + 63}"); time.sleep(5)
    s(f"fill -62 {G - 1} {Z - 62} 62 {G - 1} {Z + 62} lava", f"fill -62 {G + H} {Z - 62} 62 {G + H} {Z + 62} stone")
    for w in (f"-62 {G} {Z - 62} -60 {G + H} {Z + 62}", f"60 {G} {Z - 62} 62 {G + H} {Z + 62}", f"-62 {G} {Z - 62} 62 {G + H} {Z - 60}", f"-62 {G} {Z + 60} 62 {G + H} {Z + 62}"): s(f"fill {w} stone")
    s(f"fill -8 {G - 1} {Z - 8} 8 {G - 1} {Z + 8} stone"); r = random.Random(7)
    for i in range(-6, 7):
        for k in range(-6, 7):
            if max(abs(i), abs(k)) < 2: continue
            x, z, d = i * 9, Z + k * 9, r.random()
            if d < .14: s(f"fill {x - 2} {G - 1} {z - 2} {x + 2} {G + H} {z + 2} stone")
            elif d > .9: s(f"fill {x - 4} {G - 1} {z - 4} {x + 4} {G - 1} {z + 4} stone")
    for i in range(n):
        refill(s); home(s, -2, G, Z); d = leader(lab)
        if not d.wait(names, lambda st: True, 60): lab.say("not all bots came to the director"); d.close(); continue
        way = [math.pi / 2 * k + i * .7 for k in range(4)]
        d.order(names, lambda k: {"do": "fly", "at": [round(45 * math.cos(way[k])), G + 7, round(Z + 45 * math.sin(way[k]))], "vel": [0, 0, 0], "from": 0}); time.sleep(3 + (i % 4) * .7)
        d.order(names, {"do": "land"}); marks = [int(g.do("mark stop").split()[1]) for g in gs]
        for g, m in zip(gs, marks): l = landing(g, m, 0, 60); ls.append(l); lab.say("  " + l["say"])
        d.close(); time.sleep(3)
    dead = sum(l["dead"] or l["lava"] for l in ls)
    lab.result(f"C6 {lab.build}", "Lands in a low cave over lava", None if len(ls) < 4 * n else dead <= n / 4, f"{dead} of {len(ls)} died or got into the lava, {sum(l['lost'] for l in ls) / max(1, len(ls)):.1f} health and {sum(l['rockets'] for l in ls) / max(1, len(ls)):.1f} fireworks each", "at most 1 in 16", [l["say"] for l in ls if l["dead"] or l["lava"]])
    home(s, 0, G, Z - 90); s("forceload remove all")


def cover(lab, a):
    """Out from under a roof 25 up and 450 long"""
    s, gs = world(lab, a); names = [g.name for g in gs]; Z, out, n = -300, [], a.rounds or 3
    home(s, 0, G, Z); s(f"forceload add -40 {Z - 60} 189 {Z + 60}", f"forceload add 190 {Z - 60} 420 {Z + 60}"); time.sleep(8)
    for z in (Z - 60, Z - 30, Z, Z + 30): s(f"fill -40 {G + 25} {z} 419 {G + 25} {z + 30} stone")
    lab.say("  the roof is " + ("up" if all("passed" in s(f"execute if block {x} {G + 25} {Z + z} stone") for x in (-40, 0, 200, 419) for z in (-60, 0, 60)) else "NOT up"))
    for i in range(n):
        refill(s); home(s, 0, G, Z); d = leader(lab)
        if not d.wait(names, lambda st: True, 60): lab.say("not all bots came to the director"); d.close(); continue
        marks = [int(g.do("mark go").split()[1]) for g in gs]; d.order(names, {"do": "travel", "to": [3000, G + 40, Z], "land": False})
        d.wait(names, lambda st: st["p"][0] > 420, 150); time.sleep(3)
        for g, m in zip(gs, marks):
            rows = [r for r in g.ticks() if r[0] >= m]; at = next((k for k, r in enumerate(rows) if r[3][0] > 420), None); upto = rows[:at] if at else rows
            out.append((at, upto[0][11] - upto[-1][11], round(sum(max(0, x[7] - y[7]) for x, y in zip(upto, upto[1:])), 1), any("d" in r[10] for r in upto))); lab.say(f"  {g.name}: past the roof after {at} ticks, {out[-1][1]} rockets, lost {out[-1][2]}")
        d.order(names, {"do": "land"}); time.sleep(25); d.close(); time.sleep(3)
    took = sorted(o[0] for o in out if o[0]); used = sorted(o[1] for o in out)
    lab.result(f"C36 {lab.build}", "Travels from under a roof 450 blocks long", None if len(out) < 4 * n else len(took) == len(out) and used[len(used) // 2] <= 20 and not any(o[3] for o in out), f"{len(took)} of {len(out)} got out, in the middle after {took[len(took) // 2] if took else 0} ticks with {used[len(used) // 2] if used else 0} fireworks, at most {used[-1] if used else 0}, lost {sum(o[2] for o in out):.0f} health, {sum(o[3] for o in out)} died", "all, 20 fireworks in the middle", [str(o) for o in out])
    home(s, 0, G, 0); s("forceload remove all")


def worn(lab, a):
    """150 up over pillars, 20 points left on an elytra with Unbreaking III"""
    s, gs = world(lab, a); n, ls, fell = a.rounds or 4, [], []; pack(lab, s, "storm-pack")
    home(s, 0, G, 0); s("forceload add -96 -96 95 95"); time.sleep(4); home(s, 110, G, 0); s(f"execute positioned 0 {G} 0 run function storm:pillars"); time.sleep(3)
    def swap(d, names):
        for x in names: s(f'item replace entity {x} armor.chest with elytra[damage=412,enchantments={{levels:{{"minecraft:unbreaking":3}}}}]')
        time.sleep(.3)
    for i in range(n):
        refill(s); home(s, 110, G, 0); marks = [int(g.do("mark up").split()[1]) for g in gs]; got = directed(lab, s, gs, (0, G, 0), 150, 5, swap)
        if not got: continue
        ls += got
        for g, m in zip(gs, marks):
            most = now = 0
            for r in g.ticks():
                if r[0] >= m: now = now - r[4][1] if r[4][1] < -.5 and "f" in r[10] else 0; most = max(most, now)
            fell.append(round(most)); lab.say(f"  {g.name}: the deepest it sank as a fall {most:.0f}, elytra left {g.state()['wing']}")
    lab.result(f"C7 {lab.build}", "Down from 150 over pillars, 20 points left and Unbreaking III", None if len(ls) < 4 * n else not any(l["dead"] for l in ls) and sum(f > 20 for f in fell) == 0, f"{sum(l['dead'] for l in ls)} of {len(ls)} died, {sum(l['lost'] > 5 for l in ls)} lost more than 5, {sum(f > 20 for f in fell)} dived more than 20 as a fall", "nobody dies, nobody dives", [l["say"] for l in ls if l["dead"] or l["lost"] > 5])
    s(f"execute positioned 0 {G} 0 run function storm:clear", "forceload remove all")


def ridge(lab, a):
    """To a place behind a ridge that gets steeper and closes in on both sides, 120 high and as rough as a stony peak"""
    s, gs = world(lab, a); names = [g.name for g in gs]; Z, out, n, r = 900, [], a.rounds or 4, random.Random(3)
    home(s, -40, G, Z); s(f"forceload add 16 {Z - 64} 127 {Z + 63}"); time.sleep(5)
    for z in range(-60, 60, 4):
        for y in range(0, 120, 4): x = max(20, round(30 - .02 * (z + 2) ** 2 + y / 3.2 + r.randrange(4))); s(f"fill {x} {G + y} {Z + z} 100 {G + y + 3} {Z + z + 3} stone")
    for i in range(n):
        refill(s); home(s, -40, G, Z); d = leader(lab)
        if not d.wait(names, lambda st: True, 60): lab.say("not all bots came to the director"); d.close(); continue
        marks = [int(g.do("mark go").split()[1]) for g in gs]; d.order(names, lambda k: {"do": "fly", "at": [250, G + 56 + 10 * k, Z], "vel": [0, 0, 0], "from": 0})
        d.wait(names, lambda st: math.hypot(st["p"][0] - 250, st["p"][2] - Z) < 40, 90); time.sleep(3)
        for g, m in zip(gs, marks):
            rows = [q for q in g.ticks() if q[0] >= m]; at = next((k for k, q in enumerate(rows) if math.hypot(q[3][0] - 250, q[3][2] - Z) < 40), None); upto = rows[:at] if at else rows
            out.append((at, upto[0][11] - upto[-1][11], round(sum(max(0, x[7] - y[7]) for x, y in zip(upto, upto[1:])), 1), any("d" in q[10] for q in upto))); lab.say(f"  {g.name}: there after {at} ticks, {out[-1][1]} rockets, lost {out[-1][2]}, was at {tuple(round(c) for c in upto[-1][3])}")
        d.order(names, {"do": "land"}); time.sleep(20); d.close(); time.sleep(3)
    took = sorted(o[0] for o in out if o[0])
    lab.result(f"C9 {lab.build}", "To a place behind a steep ridge", None if len(out) < 4 * n else len(took) == len(out) and not any(o[3] for o in out), f"{len(took)} of {len(out)} get there within 90 s, in the middle after {took[len(took) // 2] if took else 0} ticks, {sum(o[1] for o in out) / max(1, len(out)):.0f} fireworks each, lost {sum(o[2] for o in out):.0f} health, {sum(o[3] for o in out)} died", "all", [str(o) for o in out])
    home(s, 0, G, 0); s("forceload remove all")


CHECKS = {"ridge": ridge, "roof": roof, "cover": cover, "worn": worn}
