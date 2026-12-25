"""Scouts: what flying in waves costs, what a scout tells of its chunks, and finding what nobody told it of.
    area [--half 1250] [--bots 3] [--lose MINUTES]   one order for a crew
    wave [--n 6000]           one scout, straight on for that many blocks over real land: speed, fireworks, elytra, health"""
import argparse, json, math, pathlib, shutil, time
from swarm import *


class Ears(Director):
    """A director that also keeps what scouts say, line by line"""
    def __init__(self, lab, port=4747):
        self.told = open(lab.out / "told.jsonl", "w"); super().__init__(lab, port)

    def hear(self, c):
        me = self
        class Tee:
            def __init__(self, c): self.c = c
            def makefile(self, *a, **k):
                f = self.c.makefile(*a, **k)
                def lines():
                    for l in f:
                        if '"k":"spied"' in l[:20] or '"k":"met"' in l[:20] or '"k":"saw"' in l[:20] or '"k":"cannot"' in l[:20]:
                            with me.lock: me.told.write(l); me.told.flush()
                        yield l
                return lines()
            def __getattr__(self, n): return getattr(self.c, n)
        super().hear(Tee(c))


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("what"); a.add_argument("--n", type=int, default=6000); a.add_argument("--view", type=int, default=10); a.add_argument("--seed", type=int, default=9100001); a.add_argument("--world"); a.add_argument("--x", type=int, default=0); a.add_argument("--z", type=int, default=0); a.add_argument("--bots", type=int, default=3); a.add_argument("--half", type=int, default=1250); a.add_argument("--elytra", type=int, default=2); a.add_argument("--lose", type=float); a.add_argument("--most", type=float, default=30); a.add_argument("--order"); a.add_argument("--deep", action="store_true"); a = a.parse_args(more)
    globals()[a.what](lab, a)


def ready(lab, a, names, **settings):
    s = lab.server("world", props={"level-seed": a.seed, "difficulty": "normal", "view-distance": a.view, "simulation-distance": 4}, heap="3500M")
    if a.world: shutil.copytree(a.world, s.world, ignore=shutil.ignore_patterns("session.lock", "playerdata", "stats", "advancements"))
    s.start(); s(*RULES, "gamerule randomTickSpeed 0")
    gs = games(lab, s, names, view=a.view, settings={"swarmScout": "true", "allowInventory": "true", "elytraAutoSwap": "true", **settings}); return s, gs


def gear(s, n, elytra=1, rockets=1, extra=""):
    s(f"clear {n}", f"item replace entity {n} armor.chest with elytra{extra}", *(f"item replace entity {n} hotbar.{i} with firework_rocket 64" for i in range(rockets)), *(f"item replace entity {n} inventory.{i} with elytra{extra}" for i in range(elytra - 1)), f"effect give {n} instant_health 1 10", f"effect give {n} saturation 1 10")


def wave(lab, a):
    names = ["Bot1"]; d = Ears(lab); s, gs = ready(lab, a, names); g = gs[0]; gear(s, "Bot1", 2, 1); s(f"tp Bot1 {a.x} 200 {a.z}", "effect give Bot1 slow_falling 60 1 true", f"spreadplayers {a.x} {a.z} 0 40 false Bot1"); time.sleep(6); s("effect clear Bot1 slow_falling")
    p = g.state(); lab.say(f"from {p['pos']}"); d.wait(names, lambda q: True, 30); m = int(g.do("mark start").split()[1]); to = [p["pos"][0] + a.n, 0, p["pos"][2]]; d.order(names, {"do": "scout", "to": to}); t = time.monotonic()
    while time.monotonic() - t < a.n / 20 + 60:
        time.sleep(10); q = g.state(); lab.say(f"  {q['pos'][0] - p['pos'][0]:.0f} on, height {q['pos'][1]:.0f}, {q['rockets']} rockets, elytra {q['wing']}, health {q['hp']}, {q['flags']}")
        if q["pos"][0] > to[0] - 60: break
    r = [q for q in g.ticks() if q[0] >= m]; far = r[-1][3][0] - r[0][3][0]; sec = (r[-1][1] - r[0][1]) / 20
    lab.result("wave", wave.__doc__ or "Straight on in waves", far > a.n - 100 and r[-1][7] >= 19, f"{far:.0f} blocks in {sec:.0f} s, {far / sec:.1f} a second, {r[0][11] - r[-1][11]} fireworks, heights {min(q[3][1] for q in r[600:]):.0f} to {max(q[3][1] for q in r):.0f}, health {r[-1][7]}", "")
    d.order(names, {"do": "land"}); time.sleep(45); lab.say(f"after landing {g.state()}"); d.close()


def area(lab, a):
    """A crew scouts a square with one order, in a world with places that it knows nothing of"""
    names = [f"Scout{i + 1}" for i in range(a.bots)]; s, gs = ready(lab, a, names, **({"swarmScoutDeep": "true"} if a.deep else {})); keep = lab.out / "scouted"
    wing = 'elytra[enchantments={levels:{"minecraft:unbreaking":3}}]'
    s(f"spreadplayers {a.x} {a.z} 0 30 false @a", "(6 s)")
    for n in names: gear(s, n, a.elytra, 1, wing[6:])
    time.sleep(2); before = [g.state() for g in gs]; h = a.half; order = a.order or f"scout all {a.x - h} {a.z - h} {a.x + h} {a.z + h}"
    p = Program(lab, s, lab.control, "run", "--listen", 4747, "--scouted", keep, "--record", lab.out / "scouts.tape", "-c", f"wait bots {a.bots} 60; {order}; wait 5; wait done; finds 100; who; wait 20")
    t = time.monotonic(); lost = None; ends = {}
    while p.p.poll() is None and time.monotonic() - t < a.most * 60:
        time.sleep(15); now = time.monotonic() - t
        if a.lose and lost is None and now > a.lose * 60: lost = names[-1]; lab.say(f"  {lost}'s game is ended, {now:.0f} s"); gs[-1].p.kill()
        l = []
        for n, g in zip(names, gs):
            if n == lost: continue
            q = g.state()
            if q: ends[n] = q; l.append(f"{n} {q['pos'][0]:.0f} {q['pos'][1]:.0f} {q['pos'][2]:.0f} r{q['rockets']} w{q['wing']} hp{q['hp']:.0f} {q['flags']}")
        lab.say(f"  {now:.0f} s: " + "; ".join(l) + "  |  " + next((x for x in reversed(p.lines) if "%" in x or "found" in x or "sees" in x), "")[:150])
    for l in p.lines: lab.say("  | " + l[:230])
    used = sum(b["rockets"] - ends[n]["rockets"] for n, b in zip(names, before) if n in ends); dead = [n for n in ends if ends[n]["hp"] <= 0]
    done = next((l for l in p.lines if "% of" in l), ""); first = [q for g in gs[:1] for q in g.ticks()]
    lab.result("area", area.__doc__, "100%" in done and not dead, f"{done.strip()} | {used} fireworks | dead {dead} | {time.monotonic() - t:.0f} s with the controller", "")


def stranger(lab, a):
    """Two scouts pass somebody who isn't theirs: they tell of the player and keep well away"""
    names = ["Scout1", "Scout2"]; s, gs = ready(lab, a, names); gs.append(lab.game("Somebody", "new", view=a.view, settings={}, server=s, heap="1800M").start().join())
    s("gamemode creative Somebody", f"spreadplayers {a.x} {a.z} 0 30 false Scout1 Scout2", f"spreadplayers {a.x + 700} {a.z} 0 5 false Somebody", "(6 s)")
    for n in names: gear(s, n, 1, 1)
    time.sleep(2); p = Program(lab, s, lab.control, "run", "--listen", 4747, "--scouted", lab.out / "scouted", "-c", f"wait bots 2 60; scout all {a.x} {a.z - 500} {a.x + 1400} {a.z + 500}; wait 5; wait done; finds 40; wait 12; forget players; wait 5")
    t = time.monotonic()
    while p.p.poll() is None and time.monotonic() - t < 400: time.sleep(1)
    for l in p.lines: lab.say("  | " + l[:200])
    w = {r[1]: r[3] for r in gs[2].ticks()}; steady = next(iter(w.values())) if w else None; q = list(w.values())[-1]
    d = [min((math.hypot(r[3][0] - q[0], r[3][2] - q[2]) for r in g.ticks()), default=1e9) for g in gs[:2]]
    kept = [f.name for f in (lab.out / "scouted").iterdir() if b"Somebody" in f.read_bytes()]; told = any("player" in l and "Somebody" in l and "sure" in l for l in p.lines)
    # The server shows a player from 160 blocks on (10 chunks), so nobody can turn before that. The first to see them gets 20 blocks to turn, the other was told in time.
    lab.result("stranger", stranger.__doc__, min(d) >= 140 and max(d) >= 200 and any("sees the player" in l for l in p.lines) and told and not kept, f"never nearer than {min(d):.0f} blocks, the other one {max(d):.0f}. On the list {told}, after forget players in {kept or 'no file'}", "")


def supplies(lab, a):
    """Scout1 changes a worn elytra for its spare in the air, and Scout2 gets a new one out of the chest and goes on"""
    names = ["Scout1", "Scout2"]; s, gs = ready(lab, a, names, allowBreak="false", allowPlace="false")
    s(f"spreadplayers {a.x} {a.z} 0 12 false @a", "(6 s)"); x, y, z = (int(math.floor(v)) for v in gs[1].state()["pos"])
    s(f"fill {x - 2} {y - 1} {z - 2} {x + 6} {y - 1} {z + 2} stone", f"fill {x - 2} {y} {z - 2} {x + 6} {y + 5} {z + 2} air", f"setblock {x + 4} {y} {z} chest", *(f"item replace block {x + 4} {y} {z} container.{i} with elytra" for i in range(6)), *(f"item replace block {x + 4} {y} {z} container.{i} with firework_rocket 64" for i in range(9, 18)))
    gear(s, "Scout1", 2, 1); s("item replace entity Scout1 armor.chest with elytra[damage=370]"); gear(s, "Scout2", 1, 1); s("item replace entity Scout2 armor.chest with elytra[damage=220]")
    time.sleep(2); p = Program(lab, s, lab.control, "run", "--listen", 4747, "--scouted", lab.out / "scouted", "-c", f"wait bots 2 60; chest {x + 4} {y} {z}; scout all {a.x} {a.z} 1100; wait 5; wait done; wait 15")
    t = time.monotonic(); seen = {n: [] for n in names}
    while p.p.poll() is None and time.monotonic() - t < 600:
        time.sleep(10); q = [g.state() for g in gs]
        for n, r in zip(names, q): seen[n].append(r["wing"])
        lab.say(f"  {time.monotonic() - t:.0f} s: " + "; ".join(f"{n} {r['pos'][0]:.0f} {r['pos'][1]:.0f} {r['pos'][2]:.0f} r{r['rockets']} w{r['wing']} hp{r['hp']:.0f} {r['flags']}" for n, r in zip(names, q)))
    for l in p.lines: lab.say("  | " + l[:160])
    up = {n: any(b > c + 50 for c, b in zip(v, v[1:])) for n, v in seen.items()}; fine = all(g.state()["hp"] >= 19 for g in gs)
    lab.result("supplies", supplies.__doc__, all(up.values()) and fine and any("100%" in l or "99%" in l for l in p.lines), f"new elytra: {up}, unhurt {fine}, {next((l.strip() for l in p.lines if '% of' in l), 'not done')}", "")


def visitor(lab, a):
    """Somebody comes to the chest while two scouts are out: worn, they come down well away from them, and fetch new gear once they have left"""
    names = ["Scout1", "Scout2"]; s, gs = ready(lab, a, names, allowBreak="false", allowPlace="false"); some = lab.game("Somebody", "new", view=a.view, settings={}, server=s, heap="1800M").start().join()
    s("gamemode creative Somebody", f"spreadplayers {a.x + 4000} {a.z} 0 5 false Somebody", f"spreadplayers {a.x} {a.z} 0 12 false Scout1 Scout2", "(6 s)"); x, y, z = (int(math.floor(v)) for v in gs[1].state()["pos"])
    s(f"fill {x - 2} {y - 1} {z - 2} {x + 6} {y - 1} {z + 2} stone", f"fill {x - 2} {y} {z - 2} {x + 6} {y + 5} {z + 2} air", f"setblock {x + 4} {y} {z} chest", *(f"item replace block {x + 4} {y} {z} container.{i} with elytra" for i in range(6)), *(f"item replace block {x + 4} {y} {z} container.{i} with firework_rocket 64" for i in range(9, 18)))
    for n in names: gear(s, n, 1, 1); s(f"item replace entity {n} armor.chest with elytra[damage=200]")
    time.sleep(2); p = Program(lab, s, lab.control, "run", "--listen", 4747, "--scouted", lab.out / "scouted", "-c", f"wait bots 2 60; chest {x + 4} {y} {z}; scout all {a.x} {a.z} 1100; wait 5; wait done; wait 15")
    at = lambda g: g.state()["pos"]; off = lambda q: math.hypot(q[0] - x, q[2] - z); t = time.monotonic(); came = left = None; down = 0
    while p.p.poll() is None and time.monotonic() - t < 900:
        time.sleep(2); q = [g.state() for g in gs]; now = time.monotonic() - t
        if came is None and min(off(r["pos"]) for r in q) > 450: s(f"spreadplayers {x + 20} {z + 30} 0 4 false Somebody"); came = now; since = some.state()["time"]; lab.say(f"  {now:.0f} s: somebody stands beside the chest at {at(some)}")
        flying = [r["wing"] and "g" in str(r["flags"]) for r in q]; still = all(math.hypot(r["vel"][0], r["vel"][2]) < .1 if "vel" in r else not f for r, f in zip(q, flying))
        down = down + 1 if came and still and now - came > 60 else 0
        if came and left is None and down >= 10: left = now; lab.say(f"  {now:.0f} s: both are down, " + ", ".join(f"{math.hypot(r['pos'][0] - at(some)[0], r['pos'][2] - at(some)[2]):.0f}" for r in q) + " blocks from them. Somebody leaves"); s(f"spreadplayers {a.x + 4000} {a.z} 0 5 false Somebody")
        if int(now) % 10 < 2: lab.say(f"  {now:.0f} s: " + "; ".join(f"{n} {r['pos'][0]:.0f} {r['pos'][1]:.0f} {r['pos'][2]:.0f} r{r['rockets']} w{r['wing']} hp{r['hp']:.0f} {r['flags']}" for n, r in zip(names, q)))
    for l in p.lines: lab.say("  | " + l[:200])
    w = {r[1]: r[3] for r in some.ticks()}; near = {}
    for n, g in zip(names, gs): near[n] = min((math.hypot(r[3][0] - w[r[1]][0], r[3][2] - w[r[1]][2]) for r in g.ticks() if r[1] >= since and r[1] in w), default=1e9)
    first = {n: next((r for r in g.ticks()[::-1]), None) for n, g in zip(names, gs)}; fine = all(r and r[7] >= 19 for r in first.values()); new = {n: r[12] for n, r in first.items() if r}
    lab.result("visitor", visitor.__doc__, left is not None and min(near.values()) >= 135 and fine and any("100%" in l or "99%" in l for l in p.lines), f"nearest {', '.join(f'{v:.0f}' for v in near.values())} blocks, unhurt {fine}, elytra at the end {new}, {next((l.strip() for l in p.lines if '% of' in l), 'not done')}", "")
