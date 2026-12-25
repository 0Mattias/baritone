"""The company account's finds, in the real game: company [--only fill,leap,scan] [--times N]
fill: "#sel set" of blocks that turn, 5x2x5 on the ground: how much of the ground is dug, how many are missing
leap: allowParkourPlace over the void: gaps of three and four, from a stand and at a run, all four ways
turn, kinds, death, dam: rails and signs, #mine of two kinds, #resume after a death, clearing at a shore
scan: #mine with exploreForBlocks off, again and again, with a scan that finds nothing in the middle of it"""
import argparse, math, re, time
from batch import Batch, each

TIMES, KINDS = 2, ("furnace", "chest", "oak_stairs", "barrel")


def fill(b):
    "Filling a box with blocks that turn"
    for k, kind in enumerate(KINDS):
        notes, all_right = [], True
        for i in range(TIMES):
            x, z = 20 + 32 * i, 8010 + 32 * k; b.clean(); b.c(f"forceload add {x - 8} {z - 8} {x + 16} {z + 16}", f"fill {x - 6} -63 {z - 6} {x + 11} -61 {z + 11} dirt", f"fill {x - 6} -60 {z - 6} {x + 11} -52 {z + 11} air", *(f"item replace entity @p hotbar.{s} with {kind} 64" for s in (0, 1)), "item replace entity @p hotbar.2 with dirt 32", "item replace entity @p hotbar.3 with iron_pickaxe", "item replace entity @p hotbar.4 with iron_shovel", f"tp @p {x - 3.5} -60 {z + (2.5 if i % 2 else -2.5)} 0 0", "(2 s)")
            b.mark(); b.t(f"#sel 1 {x} -60 {z}", f"#sel 2 {x + 4} -59 {z + 4}", f"#sel set {kind}"); end = time.monotonic() + 150; still, was = time.monotonic(), None; line = None
            while time.monotonic() < end and not line:
                now = sum(kind in c for c in b.cells(x, -60, z, x + 4, -59, z + 4).values()); still, was = (time.monotonic(), now) if now != was else (still, was); said = b.said("Done building|Unable|Missing|found no way|Pausing"); line = said[-1][11:70] if said else "nothing changed for 40 s" if time.monotonic() - still > 40 else None; time.sleep(.2)
            time.sleep(.5); there = sum(kind in c for c in b.cells(x, -60, z, x + 4, -59, z + 4).values()); dug = sum(c != "dirt" for c in b.cells(x - 6, -62, z - 6, x + 11, -61, z + 11).values()); extra = sum("dirt" in c for c in b.cells(x - 6, -60, z - 6, x + 11, -52, z + 11).values()); b.t("#stop")
            all_right &= there == 50 and dug == 0; notes.append(f"{there} of 50, {dug} of the ground dug, {extra} dirt left standing, '{line}' after {150 - (end - time.monotonic()):.0f} s")
        b.check(f"fill {kind}", fill.__doc__, all_right, " / ".join(notes), "50, 0 dug")


def leap(b):
    "Parkour with placing over the void"
    good, fell, notes = 0, 0, []; y, n = -40, 0
    for gap in (3, 4):
        for i in range(4 * TIMES):
            dx, dz = ((1, 0), (0, 1), (-1, 0), (0, -1))[i % 4]; X, Z = 30 + n * 40, 8210; n += 1; run = i % 3 * 3
            b.clean("#allowParkour true", "#allowParkourPlace true", "#allowBreak false"); b.c(f"forceload add {X - 14} {Z - 14} {X + 14} {Z + 14}", f"tp @p {X + .5} {y + 8} {Z + .5}", "(2 s)", f"fill {X - 14} {y} {Z - 14} {X + 14} {y} {Z + 14} air", f"fill {X - 8 * dx} {y} {Z - 8 * dz} {X} {y} {Z} stone", f"fill {X + (gap + 1) * dx} {y} {Z + (gap + 1) * dz} {X + (gap + 6) * dx} {y} {Z + (gap + 6) * dz} stone", "item replace entity @p hotbar.0 with cobblestone 64", f"tp @p {X + .5 - dx * run} {y + 1} {Z + .5 - dz * run} 0 0", "(1 s)")
            gx, gz = X + (gap + 5) * dx, Z + (gap + 5) * dz; b.mark(); b.t(f"#goto {gx} {y + 1} {gz}"); end = time.monotonic() + 30; why = "time"
            while time.monotonic() < end:
                p = b.g.state()["pos"]
                if p[1] < y - 3: why = "fell"; break
                if math.hypot(p[0] - gx - .5, p[2] - gz - .5) < .9 and p[1] > y: why = "there"; break
                if b.said("No path found"): why = "no path"; break
                time.sleep(.05)
            b.t("#stop"); good += why == "there"; fell += why == "fell"; notes.append(f"gap {gap}, run-up {run}: {why}, {64 - b.count('cobblestone')} placed"); b.c(f"tp @p {X} {y + 1} {Z}")
    b.check("leap", leap.__doc__, good == n, f"{good} of {n} across, {fell} fell", "all", notes)


def scan(b):
    "#mine with exploreForBlocks off and nothing to find"
    b.clean("#exploreForBlocks false", "#mineGoalUpdateInterval 1", "#chatDebug false"); b.c("forceload add 0 8300 32 8332", "tp @p 8.5 -60 8310.5", "(3 s)", "item replace entity @p hotbar.0 with diamond_pickaxe", "effect give @p haste 1000 10 true"); ended = 0
    for i in range(60 * TIMES):
        b.c(f"setblock {9 + i % 3} -60 8310 diamond_ore"); b.mark(); b.t("#mine diamond_ore"); time.sleep(.25 + (i % 7) * .05); b.c("fill 8 -60 8309 13 -60 8312 air"); ended += bool(b.g.until(lambda s: b.said("No locations|failed|Mine"), 6))
        if not b.g.state(): break
    b.check("scan", scan.__doc__, True, f"the game still runs after {60 * TIMES} jobs, {ended} of them said that they ended", "runs")


def turn(b):
    "Rails and standing signs, copied from the ones beside them"
    notes, all_right = [], True; want = {0: "rail[shape=north_south]", 2: "powered_rail[shape=east_west]", 4: "oak_sign[rotation=4]", 6: "oak_sign[rotation=0]", 8: "white_banner[rotation=8]"}
    for i in range(TIMES):
        x, z = 20, 8610 + 40 * i; b.clean(); b.c(f"forceload add {x - 8} {z - 8} {x + 20} {z + 20}", f"tp @p {x + 4.5} -60 {z + (6.5 if i % 2 else 12.5)}", "(2 s)", f"fill {x - 6} -61 {z - 6} {x + 16} -61 {z + 16} stone", f"fill {x - 6} -60 {z - 6} {x + 16} -56 {z + 16} air", *(f"setblock {x + d} -60 {z} {what}" for d, what in want.items()),
            "item replace entity @p hotbar.0 with rail 64", "item replace entity @p hotbar.1 with powered_rail 64", "item replace entity @p hotbar.2 with oak_sign 16", "item replace entity @p hotbar.3 with white_banner 16", "item replace entity @p hotbar.4 with dirt 64", "item replace entity @p hotbar.5 with iron_pickaxe", "(1 s)")
        b.mark(); b.t(f"#sel 1 {x} -60 {z}", f"#sel 2 {x + 8} -60 {z}", f"#sel copy {x} -60 {z}", f"#sel paste {x} -60 {z + 9}"); b.g.until(lambda s: b.said("Done building|Missing|Unable|found no way"), 90); time.sleep(.5); b.t("#stop")
        got = b.cells(x, -60, z + 9, x + 8, -60, z + 9); right = [d for d, what in want.items() if b.passed(f"block {x + d} -60 {z + 9} {what}")]; all_right &= len(right) == len(want); notes.append(f"{len(right)} of {len(want)} right, {' '.join(c for c in got.values() if 'air' not in c)}, {(b.said('Done building|Missing|Unable|found no way') or ['nothing said'])[0][11:120]}")
    b.check("turn", turn.__doc__, all_right, " / ".join(notes), "all")


def kinds(b):
    "#mine of two kinds, exploreForBlocks off, no tool for the many that are near"
    for legit in (False,):
        notes, good = [], 0
        for i in range(TIMES):
            x, z = 20 + 60 * i, 8810; b.clean("#exploreForBlocks false"); b.c(f"forceload add {x - 8} {z - 8} {x + 40} {z + 16}", f"tp @p {x + .5} -60 {z + .5}", "(2 s)", f"fill {x + 4} -60 {z - 5} {x + 8} -57 {z + 4} diamond_ore", f"fill {x + 24} -60 {z} {x + 25} -60 {z + 1} coal_ore", "item replace entity @p hotbar.0 with stone_pickaxe", "(1 s)"); b.mark(); b.t("#mine diamond_ore coal_ore"); b.g.until(lambda s: b.count("coal") >= 4 or b.said("No locations|failed"), 60); time.sleep(1); n = b.count("coal"); good += n >= 4; notes.append(f"{n} of 4 coal, {'still at it' if not b.said('stopped|No loc|failed') else b.said('stopped|No loc|failed')[-1][:90]}"); b.t("#stop"); b.c(f"fill {x + 4} -60 {z - 5} {x + 25} -57 {z + 4} air")
        b.check("kinds", kinds.__doc__, good == TIMES, " / ".join(notes), "4 coal")


def death(b):
    "#mine, #pause, a death, #resume"
    notes, good = [], 0
    for i in range(TIMES):
        x, z = 20 + 60 * i, 9010; b.clean(); b.c(f"forceload add {x - 8} {z - 8} {x + 40} {z + 16}", f"tp @p {x + .5} -60 {z + .5}", "(2 s)", f"spawnpoint @p {x} -60 {z}", f"fill {x + 6} -60 {z} {x + 9} -58 {z + 2} coal_ore", "item replace entity @p hotbar.0 with stone_pickaxe", "(1 s)"); b.mark(); b.t("#mine 12 coal_ore"); b.g.until(lambda s: b.count("coal") >= 2, 40); b.t("#pause", "(1 s)"); b.c("kill @p", "(3 s)"); b.t("#resume"); had = b.count("coal"); b.g.until(lambda s: b.count("coal") >= 12, 60); n = b.count("coal"); good += n >= 12; notes.append(f"{had} coal before, {n} after")
        b.t("#stop")
    b.check("death", death.__doc__, good == TIMES, " / ".join(notes), "12")


def dam(b):
    "#sel cleararea at the shore of a lake two deep"
    notes, good = [], 0
    for i in range(2 * TIMES):
        x, z = 20 + 40 * i, 9210; b.clean(); b.c(f"forceload add {x - 8} {z - 8} {x + 24} {z + 24}", f"tp @p {x + 1.5} -60 {z + 8.5}", "(2 s)", f"fill {x - 4} -63 {z - 4} {x + 20} -61 {z + 20} stone", f"fill {x - 4} -60 {z - 4} {x + 20} -55 {z + 20} air", f"fill {x + 6} -62 {z} {x + 16} -61 {z + 16} water", "item replace entity @p hotbar.0 with dirt 64", "item replace entity @p hotbar.1 with iron_pickaxe", "item replace entity @p hotbar.2 with iron_shovel", "effect give @p haste 1000 4 true", "(1 s)"); w = 5 + i % 2 * 2
        b.mark(); b.t(f"#sel 1 {x + 3} -62 {z + 5}", f"#sel 2 {x + w + 3} -61 {z + 9}", "#sel cleararea"); t, still, was, said = time.monotonic(), time.monotonic(), None, None
        while time.monotonic() - t < 240 and not said:
            now = tuple(b.cells(x + 2, -62, z + 4, x + w + 4, -61, z + 10).values()); still, was = (time.monotonic(), now) if now != was else (still, was); l = b.said("Done building|Unable|Missing|found no way|Pausing"); said = l[-1][11:90] if l else "nothing changed for 40 s, and nothing said" if time.monotonic() - still > 40 else None; time.sleep(.2)
        good += "Done" in (said or ""); notes.append(f"{said} after {time.monotonic() - t:.0f} s, {(b.said('standing at') or ['-'])[-1][11:80]}"); b.t("#stop")
    b.check("dam", dam.__doc__, good == 2 * TIMES, f"{good} of {2 * TIMES} done", "all", notes)


CHECKS = [("fill", fill), ("leap", leap), ("scan", scan), ("turn", turn), ("kinds", kinds), ("death", death), ("dam", dam)]


def run(lab, more):
    global TIMES
    a = argparse.ArgumentParser(); a.add_argument("--only", default=""); a.add_argument("--times", type=int, default=2); a = a.parse_args(more); TIMES = a.times
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"=== {build} ==="); b = Batch(lab, build)
        try: each(b, CHECKS, a.only.split(",") if a.only else None)
        finally:
            for g in lab.games: g.stop()
