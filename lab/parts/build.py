"""Part C: building leaves the ground alone, and off the ice. build [C1,C2,C3,C4,C5]. C1 also flies --old (the first build), C3 and C5 also --old (today's fork):
    build C1,C2,C4 with 'second vs first', build C3,C5 with 'second vs fork'"""
import argparse, re, time
from batch import Batch, each
from parts.core import ice


def floor(b): b.c("forceload add 0 27000 47 27047", "(5 s)", "fill 0 -63 27000 47 -61 27047 stone")


def stair(b):
    b.clean(); floor(b); b.c("""setblock 10 -60 27010 cobblestone
setblock 10 -60 27011 oak_stairs[facing=south,half=top]
item replace entity @p hotbar.0 with cobblestone 64
item replace entity @p hotbar.1 with oak_stairs 64
item replace entity @p hotbar.2 with diamond_pickaxe
tp @p 17.5 -60 27020.5
(3 s)"""); b.t("#sel 1 10 -60 27010", "#sel 2 10 -60 27011", "#sel copy 10 -60 27010", "#sel paste 20 -60 27020"); said = b.wait("found no way to place them", 60); b.t("#stop")
    n = b.fill("fill 0 -63 27000 47 -61 27047 glass replace air"); b.c("fill 0 -60 27000 47 -50 27047 air"); return said, n


def C1(b):
    "A stair that nobody can place"
    said, n = stair(b); done = bool(b.said("Done building")); b.check("C1", C1.__doc__, (bool(said) or done) and n == 0, f"pauses {bool(said)}, places it after all {done}, {n} blocks of ground dug", "pauses or places it, none")
def C1old(b):
    said, n = stair(b); b.lab.say(f"C1 in the build before: pauses {bool(said)}, {n} blocks of ground dug. The list expects 6 to 8")


def C2(b):
    "A block of furnaces and one of cobblestone"
    b.clean(); floor(b); b.c(*(f"item replace entity @p hotbar.{i} with furnace 64" for i in range(4)), "item replace entity @p hotbar.7 with cobblestone 64", "item replace entity @p hotbar.8 with diamond_pickaxe", "tp @p 27.5 -60 27027.5", "(3 s)"); b.t("#sel 1 30 -60 27030", "#sel 2 35 -58 27034", "#sel set furnace"); d = b.wait("Done building|found no way", 240); b.t("#stop")
    dug = b.fill("fill 0 -63 27000 47 -61 27047 glass replace air"); n = b.fill("fill 30 -60 27030 35 -58 27034 stone replace furnace"); b.check("C2 furnaces", "A block of 90 furnaces", dug == 0 and n >= 86, f"{n} of 90, {dug} blocks of ground dug, {d}", "86 of 90, none")
    b.clean(); b.c("fill 0 -60 27000 47 -50 27047 air", "fill 20 -60 27020 45 -50 27045 air", "fill 0 -63 27000 47 -61 27047 stone", *(f"item replace entity @p hotbar.{i} with cobblestone 64" for i in range(3)), "item replace entity @p hotbar.8 with diamond_pickaxe", "tp @p 27.5 -60 27027.5", "(3 s)"); b.t("#sel 1 30 -60 27030", "#sel 2 35 -58 27034", "#sel set cobblestone"); d = b.wait("Done building", 180); b.t("#stop")
    dug = b.fill("fill 0 -63 27000 47 -61 27047 glass replace air"); n = b.fill("fill 30 -60 27030 35 -58 27034 stone replace cobblestone"); b.check("C2 cobblestone", "A block of 90 cobblestone", bool(d) and dug == 0 and n == 90, f"{n} of 90, {dug} blocks of ground dug, done {bool(d)}", "90 of 90, none, done"); b.c("fill 0 -60 27000 47 -50 27047 air")


def C4(b):
    "Off the ice into a pool, twice the ten starts"
    b.c("forceload add 396 396 407 405", "(3 s)"); good, notes = ice(b, 2); b.check("C4", C4.__doc__, good == 20, f"{good} of 20", "20 of 20", notes)


# ---- C3 and C5: a normal player's day, both builds

def house(b):
    "#build house.schem on a stone floor"
    import shutil
    (b.g.dir / "schematics").mkdir(exist_ok=True); shutil.copy(b.lab.plans() / "house.schem", b.g.dir / "schematics")
    shutil.copytree(b.lab.plans() / "datapack", b.s.world / "datapacks/plans", dirs_exist_ok=True); b.c("reload", "forceload add 0 28000 47 28047", "(5 s)"); r = []
    for _ in range(2):
        b.clean(); b.c("fill 0 -60 28000 47 -47 28047 air", "fill 0 -63 28000 47 -61 28047 stone", "tp @p 10.5 -60 28010.5", "(2 s)")
        for i, x in enumerate(("cobblestone 64", "cobblestone 64", "oak_planks 64", "oak_planks 64", "oak_slab 64", "oak_slab 64", "dirt 64", "diamond_pickaxe", "diamond_axe")): b.c(f"item replace entity @p hotbar.{i} with {x}")
        t = time.monotonic(); b.t("#build house.schem 20 -60 28020"); d = b.wait("Done building", 420); t = time.monotonic() - t; b.t("#stop")
        b.c("execute positioned 20 -60 28020 run function swarm:house"); n = [int((re.search(r"has (-?\d+)", b.c(f"scoreboard players get {x} swarm")) or [0, -1])[1]) for x in ("right", "left_over")]
        r.append((bool(d), round(t, 1), b.fill("fill 0 -63 28000 47 -61 28047 glass replace air"), n[0], n[1]))
    b.c("forceload remove 0 28000 47 28047"); return r


# what #farm 8 reaches from where he stands, 14 29008
FIELD = [(x, z) for x in range(10, 19) for z in range(29010, 29019) if (x - 14) ** 2 + (z - 29008) ** 2 <= 64]


def day(b):
    "#farm 8, #mine 16 oak_log and #goto over 200 blocks"
    r = {"farm": [], "mine": [], "goto": []}; b.c("forceload add 0 29000 63 29031", "(3 s)")
    for _ in range(2):
        b.clean(); b.c("fill 10 -61 29010 18 -61 29018 farmland[moisture=7]", "setblock 14 -61 29014 water", "fill 10 -60 29010 18 -60 29018 wheat[age=7]", "setblock 14 -60 29014 air", "tp @p 14.5 -60 29008.5", "give @p wheat_seeds 64", "(2 s)"); t = time.monotonic(); b.t("#farm 8"); end = time.monotonic() + 120
        while time.monotonic() < end and "passed" in b.c("execute if block 0 0 0 air") and any(b.passed(f"block {x} -60 {z} wheat[age=7]") for x, z in FIELD): time.sleep(.2)
        t = time.monotonic() - t; time.sleep(6); r["farm"].append((round(t, 1), b.count("wheat"))); b.t("#stop"); b.c("fill 10 -61 29010 18 -60 29018 air", "fill 10 -61 29010 18 -61 29018 grass_block", "kill @e[type=item]")
        b.clean(); b.c(*(f"fill {30 + 5 * i} -60 29010 {30 + 5 * i} -57 29010 oak_log" for i in range(5)), "give @p iron_axe", "tp @p 26.5 -60 29010.5", "(2 s)"); t = time.monotonic(); b.t("#mine 16 oak_log"); end = time.monotonic() + 120
        while time.monotonic() < end and b.count("oak_log") < 16: time.sleep(.1)
        r["mine"].append((round(time.monotonic() - t, 1), b.count("oak_log"))); b.t("#stop"); b.c("fill 30 -60 29010 60 -55 29010 air")
        b.walk(); b.c("forceload add 0 29500 220 29504", "(2 s)", *(f"fill {10 + 20 * i} -60 29490 {20 + 20 * i} {-58 + i % 3} 29515 stone" for i in range(10)), "tp @p 0.5 -60 29502.5 -90 0", "(3 s)"); t = time.monotonic(); b.t("#goto 215 -60 29502"); u = b.near(215, -60, 29502, 120); r["goto"].append((u and round(time.monotonic() - t, 1), None)); b.t("#stop")
    return r


def farms(b, rounds):
    "#farm 8 on its own, many times"
    r = []; b.c("forceload add 0 29000 63 29031", "(3 s)")
    for _ in range(rounds):
        b.clean(); b.c("fill 10 -61 29010 18 -61 29018 farmland[moisture=7]", "setblock 14 -61 29014 water", "fill 10 -60 29010 18 -60 29018 wheat[age=7]", "setblock 14 -60 29014 air", "tp @p 14.5 -60 29008.5", "give @p wheat_seeds 64", "(2 s)"); t = time.monotonic(); b.t("#farm 8"); end = time.monotonic() + 120
        while time.monotonic() < end and any(b.passed(f"block {x} -60 {z} wheat[age=7]") for x, z in FIELD): time.sleep(.2)
        t = time.monotonic() - t; time.sleep(6); r.append((round(t, 1), b.count("wheat"))); b.t("#stop"); b.c("fill 10 -61 29010 18 -60 29018 air", "fill 10 -61 29010 18 -61 29018 grass_block", "kill @e[type=item]")
    return r


def compare(b, f, name, what):
    r = {"new": f(b)}; b.g.leave(); return r


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default="C1,C2,C4"); a = a.parse_args(more); only = a.only.split(",")
    if only[0].startswith("farms"):
        import statistics as st; k = int(only[0][5:] or 10); r = {}
        for turn in (("new", "old") if int(only[1]) % 2 else ("old", "new")):
            b = Batch(lab, turn); r.setdefault(turn, []).extend(farms(b, k)); b.g.stop(); b.s.stop(); lab.say(f"{turn}: {r[turn]}")
        n, o = ([t for t, _ in r[x]] for x in ("new", "old")); w = [sum(c for _, c in r[x]) for x in ("new", "old")]
        lab.result("C5 farms", farms.__doc__, st.mean(n) <= st.mean(o) * 1.1 and w[0] >= w[1], f"mean {st.mean(n):.1f} s (spread {st.stdev(n):.1f}) against {st.mean(o):.1f} (spread {st.stdev(o):.1f}), {w[0]} wheat against {w[1]}, {len(n)} rounds each", "at most a tenth longer, no less wheat", [str(r)]); return
    b = Batch(lab, "new"); each(b, [("C4", C4), ("C1", C1), ("C2", C2)], only)
    mine = {"C3": house(b) if "C3" in only else None, "C5": day(b) if "C5" in only else None}
    if lab.jars["old"]:
        lab.say(f"in the new build: {mine}"); b.g.stop(); b.s.stop(); o = Batch(lab, "old")
        if "C1" in only: C1old(o)
        if "C3" in only:
            r = house(o); n = mine["C3"]; lab.say(f"in the old build: {r}"); tn, to = sum(x[1] for x in n) / 2, sum(x[1] for x in r) / 2
            lab.result("C3", house.__doc__, None if not all(x[0] for x in n + r) else min(x[3] for x in n) >= min(x[3] for x in r) and max(x[4] for x in n) <= max(x[4] for x in r) and all(x[2] == 0 for x in n) and tn <= to * 1.1, f"new: {n}, old: {r} (done, seconds, ground dug, right of 226, too many)", "as many right and no more too many than the old build, no ground dug here, at most a tenth longer")
        if "C5" in only:
            r = day(o); n = mine["C5"]; lab.say(f"in the old build: {r}"); m = lambda x: sum((t or 999) for t, _ in x) / 2
            for k in r: lab.result("C5 " + k, day.__doc__, [c for _, c in n[k]] == [c for _, c in r[k]] and m(n[k]) <= m(r[k]) * 1.1, f"{m(n[k]):.1f} s against {m(r[k]):.1f}, {[c for _, c in n[k]]} against {[c for _, c in r[k]]}", "the same amount, at most a tenth longer")
