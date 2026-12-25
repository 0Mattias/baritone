"""What the lab missed in the second build, one fault after the other and many times over: fixes sea|pond|copy|planks|bridge|slabs|border [--rounds N]"""
import argparse, re, time
from batch import Batch, each
from parts import batch10, batch56, batch789, gaps
from swarm import *


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("what"); a.add_argument("--rounds", type=int, default=5); a = a.parse_args(more)
    for build in ("new", "old"):
        if lab.jars[build]:
            globals()[a.what](lab, build, a.rounds)
            for g in lab.games: g.stop()
            for s in lab.servers: s.stop()
            lab.games.clear()


def rows(g, mark, most=60):
    """Tick by tick: where, how fast up, and the flags"""
    r = [t for t in g.ticks() if t[0] >= mark][:most]
    return " ".join(f"{t[3][1]:.2f}/{t[4][1]:+.2f}{t[10]}{t[11]}" for t in r)


def sea(lab, build, n):
    """Take off out of the sea, and out of water that is one block deep"""
    lab.view = 12; s = flat(lab, 12); lab.gs = gs = games(lab, s, view=12, build=build); names = [g.name for g in gs]
    s("forceload add -112 -112 111 111", "(8 s)")
    for y in range(59, 64): s(f"fill -110 {y} -110 110 {y} 0 water", f"fill -110 {y} 1 110 {y} 110 water")
    got = {"deep": [], "one deep": []}
    s("forceload add -112 200 111 260", "(5 s)", "fill -60 63 210 60 63 250 water")
    for i in range(n):
        for how in got:
            s("clear @a elytra", "(3 s)"); refill(s); d = leader(lab) # whoever still glides goes on doing so after a tp
            for j, x in enumerate(names): s(f"effect give {x} resistance 3 4 true", f"tp {x} {-30 + 20 * j}.5 63 {0.5 if how == 'deep' else 230.5} 0 0")
            d.wait(names, lambda st: True, 60)
            s("clear @a firework_rocket"); d.order(names, {"do": "land"}); time.sleep(6)
            wet = {g.name: g.state() for g in gs}; m = {g.name: int(g.do("mark up").split()[1]) for g in gs}
            for x in names: s(f"give {x} firework_rocket 64")
            t = time.monotonic(); up = {}; d.order(names, lambda j: {"do": "travel", "to": [260 + 40 * j, 130, 0], "land": False})
            while time.monotonic() - t < 45 and len(up) < 4:
                for g in gs:
                    st = g.state()
                    if g.name not in up and "f" in st["flags"] and st["pos"][1] > 70: up[g.name] = round(time.monotonic() - t, 1)
                time.sleep(.2)
            for g in gs:
                if "w" not in wet[g.name]["flags"] and not 61 < wet[g.name]["pos"][1] < 63.9: lab.say(f"  {g.name} wasn't in the water: {wet[g.name]['pos']} {wet[g.name]['flags']!r}"); continue
                got[how].append(up.get(g.name))
                if g.name not in up or len(got[how]) == 1:
                    st = g.state(); b = d.bots.get(g.name, {})
                    lab.say(f"  {how} {i + 1} {g.name} {'up after ' + str(up[g.name]) if g.name in up else 'NOT UP'}: at {st['pos']} {st['flags']!r}, {st['rockets']} rockets, wing {st['wing']}, says {b.get('cannot')} {str(b.get('state'))[:300]}, chat {g.chat()[-4:]}")
                    lab.say("    from the order on: " + rows(g, m[g.name], 90))
            d.order(names, {"do": "land"}); d.close(); time.sleep(3)
    for how, r in got.items(): lab.result(f"sea {how} {build}", sea.__doc__, all(r), f"{sum(x is not None for x in r)} of {len(r)} in the air, seconds {r}", "all")


def pond(lab, build, n):
    """The pond of F6, with a map of it every ten seconds of the first round"""
    b = Batch(lab, build); b.c("forceload add 0 5080 20 5170", "(8 s)"); r = []
    look = lambda: " / ".join("".join(next((k for k, q in (("w", "water[level=0]"), ("f", "water"), ("d", "dirt"), (".", "air")) if b.passed(f"block {x} {y} {z} {q}")), "?") for x in range(7)) for y in (-61, -62) for z in range(5119, 5128))
    for i in range(n):
        b.clean(); b.c("fill -3 -60 5116 14 -56 5130 air", "fill -3 -61 5116 14 -61 5130 grass_block", "fill -3 -63 5116 14 -62 5130 dirt", "fill 0 -62 5120 10 -61 5126 water", "give @p dirt 64", "give @p iron_shovel", "tp @p 2.5 -60 5117.5", "(3 s)"); b.lab.say("  before " + look())
        b.t("#sel 1 0 -62 5120", "#sel 2 4 -61 5126", "#sel cleararea"); t = time.monotonic(); done = None
        while time.monotonic() - t < 360 and not (done := b.wait("Done building", 10)):
            if i == 0 or time.monotonic() - t > 350:
                st = b.g.state(); b.lab.say(f"  {time.monotonic() - t:.0f} s, {tuple(round(c, 1) for c in st['pos'])} {st['flags']}: {look()} | " + " | ".join(l[:160] for l in b.chat()[-3:]))
        t = time.monotonic() - t; left = [int(m[1]) for l in b.chat() if (m := re.search(r"Left (\d+) blocks standing", l))]
        if not done or i == 0: gaps.tell(b, "clearing")
        w = b.fill("fill 5 -62 5120 10 -61 5126 air replace water"); r.append((round(t) if done else None, left[-1] if left else None, w)); b.lab.say(f"  round {i + 1}: {r[-1]}"); b.t("#stop")
    lab.result(f"pond {build}", pond.__doc__, all(x[0] and x[1] and 12 <= x[1] <= 16 and x[2] == 84 for x in r), f"seconds, blocks left standing, water outside: {r}", "all done, 14 left (12 to 16), 84")


def again(check):
    def f(lab, build, n):
        b = Batch(lab, build); b.c("forceload add 0 5080 20 5110", "forceload add 0 5300 20 5330", "(8 s)"); r = []
        for i in range(n):
            x = check(b); r.append(x[0]); b.lab.say(f"  round {i + 1}: {x[0]}, {x[1]}")
            if not x[0] or i == 0: gaps.tell(b, "copy")
            b.t("#stop")
        lab.result(f"{check.__name__} {build}", check.__doc__, all(r), f"{sum(map(bool, r))} of {n}", "all")
    return f


BORDER = "forceload add -32 1168 47 1247"


def listed(module, number, loaded):
    """A check of the lab's own list, many times over"""
    def f(lab, build, n):
        b = Batch(lab, build); b.c(loaded, "(10 s)"); r = []; result = lab.result; lab.result = lambda name, what, ok, got, want="", notes=(), *more: r.append((name, ok)) or lab.say(f"  {name}: {ok}, {got} {notes}")
        try:
            for i in range(n): each(b, [(number, dict((k, v) for k, v in module.CHECKS)[number])])
        finally: lab.result = result
        for name in sorted({x[0] for x in r}): q = [x[1] for x in r if x[0] == name]; lab.result(f"{name} {build}", "", len(q) == n and all(q), f"{sum(map(bool, q))} of {len(q)}", "all")
    return f


copy, planks = again(gaps.g5), again(gaps.g13)
bridge, slabs = listed(batch10, "10.1", batch10.LOADED), listed(batch56, "6.2", batch56.LOADED["6"])
border = listed(batch789, "8.1", BORDER)
