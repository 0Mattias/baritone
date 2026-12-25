"""Where #elytra comes down, each scene flown by every build of the line: known_A [ground,leaves,clearing,field,fire,low,bastion] [--n 4]"""
import argparse, math, re, time
from parts.flights import server as nether, fly as flight

NETHER = "execute in minecraft:the_nether run "
FLOOR = -61


def go(lab, s, g, goal, start, rockets=64, limit=100, sets=()):
    """One flight in the flat world. How it ended, where, and what it cost"""
    n = g.name; g.say("#stop", "#set reset all", "#elytraTermsAccepted true", "#chatDebug true", *("#set " + q for q in sets))
    s(f"clear {n}", f"effect clear {n}", f"item replace entity {n} armor.chest with elytra", f"give {n} firework_rocket {rockets}", f"effect give {n} instant_health 1 10", f"effect give {n} saturation 1 10"); time.sleep(.5)
    s(f"attribute {n} minecraft:gravity base set 0", f"tp {n} {start[0]} {start[1]} {start[2]} -90 0"); time.sleep(4)  # until the land is there
    before, mark = len(g.ticks()), g.mark(); g.say(f"#goal {goal[0]} {goal[1]}", "#elytra"); s(f"attribute {n} minecraft:gravity base set 0.08"); end, why = time.monotonic() + limit, "TIMEOUT"
    while time.monotonic() < end:
        time.sleep(.1); st = g.state()
        if st is None: continue
        if st["hp"] <= 0 or "d" in st["flags"]: why = "DIED"; break
        if any("Done :)" in l for l in g.chat(mark)): why = "LANDED"; break
    time.sleep(2); rows = g.ticks()[before:]; g.say("#stop"); p = rows[-1][3]
    lost = round(sum(max(0, a[7] - b[7]) for a, b in zip(rows, rows[1:])), 1)
    found = next((i for i, l in enumerate(g.chat(mark)) if "Found potential" in l), None)
    return {"end": why, "pos": tuple(round(c, 1) for c in p), "off": round(math.dist((p[0], p[2]), goal)), "lost": lost, "rockets": rows[0][11] - rows[-1][11], "ticks": len(rows), "wet": "l" in rows[-1][10], "found": found is not None,
            "chat": " | ".join(l.replace("[Baritone] ", "") for l in g.chat(mark) if "still moving" not in l)[-500:]}


# x of the goal, what is built there, and what a good flight looks like
def ground(s, x, z):
    for i, b in enumerate(("oak_planks", "bricks", "dirt", "stone_bricks") * 4): s(f"fill {x - 80 + 10 * i} {FLOOR} {z - 80} {x - 71 + 10 * i} {FLOOR} {z + 79} {b}")
def leaves(s, x, z):
    s(f"fill {x - 80} {FLOOR + 6} {z - 80} {x + 79} {FLOOR + 6} {z + 79} oak_leaves[persistent=true]", f"fill {x - 80} {FLOOR + 5} {z - 80} {x + 79} {FLOOR + 5} {z + 79} oak_leaves[persistent=true]")
def clearing(s, x, z): leaves(s, x, z); s(f"fill {x + 9} {FLOOR + 5} {z - 7} {x + 23} {FLOOR + 6} {z + 7} air")
def field(s, x, z): s(f"fill {x - 9} {FLOOR} {z - 9} {x + 9} {FLOOR} {z + 9} farmland[moisture=7]", f"fill {x - 9} {FLOOR + 1} {z - 9} {x + 9} {FLOOR + 1} {z + 9} wheat[age=7]", f"fill {x - 2} {FLOOR + 1} {z - 2} {x + 2} {FLOOR + 1} {z + 2} air", f"fill {x - 2} {FLOOR} {z - 2} {x + 2} {FLOOR} {z + 2} grass_block")
def fire(s, x, z):
    """A lane three wide between ledges with magma and lava on them"""
    s(f"fill {x - 12} {FLOOR + 1} {z - 12} {x + 12} {FLOOR + 1} {z + 12} magma_block", f"fill {x - 1} {FLOOR + 1} {z - 1} {x + 1} {FLOOR + 1} {z + 1} air")


SCENES = {"ground": (ground, 0, 200, 64), "leaves": (leaves, 600, 200, 64), "clearing": (clearing, 1200, 200, 64), "field": (field, 1800, 200, 64), "fire": (fire, 2400, 200, 64), "low": (leaves, 3000, 60, 8)}
OFF = {"ground": 12, "leaves": 12, "clearing": 24, "field": 32, "fire": 40, "low": 90}


def flat(lab, names, n):
    s = lab.server("flat", props={"level-name": "known", "level-type": "minecraft\\:flat", "level-seed": 7770001, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 12}).start()
    s("gamerule randomTickSpeed 0", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "gamerule doFireTick false", "gamerule naturalRegeneration false", "gamerule keepInventory true", "gamerule doImmediateRespawn true", "time set noon")
    for name in names:
        make, x, _, _ = SCENES[name]
        for a in (x - 88, x): s(f"forceload add {a} -88 {a + 87} 87")
        time.sleep(6); make(s, x, 0); s("forceload remove all")
    for build in (["new", "old"] if lab.jars["old"] else ["new"]):
        g = lab.game(f"{build.capitalize()}Flat", build, view=10, server=s, heap="3G").start().join()
        for name in names:
            make, x, far, rockets = SCENES[name]; fs = []
            for i in range(n):
                f = go(lab, s, g, (x, 0), (x - far + .5, 0, .5 + 7 * (i - n / 2)), rockets); fs.append(f)
                f["trod"] = 361 - 25 - (s.filled(f"fill {x - 9} {FLOOR} -9 {x + 9} {FLOOR} 9 farmland[moisture=6] replace farmland[moisture=7]") or 0) if name == "field" else 0
                if name == "field": s(f"fill {x - 9} {FLOOR} -9 {x + 9} {FLOOR} 9 farmland[moisture=7] replace farmland"); make(s, x, 0)
                lab.say(f"FLIGHT {build} {name} {i + 1}: {f}")
            ok = all(f["end"] == "LANDED" and f["lost"] <= 2 and f["off"] <= OFF[name] and not f["trod"] for f in fs)
            lab.result(f"{name} {build}", f"Comes down at {name}", ok, f"{sum(f['end'] == 'LANDED' for f in fs)} of {n} landed, off {[f['off'] for f in fs]}, height {[f['pos'][1] for f in fs]}, health lost {[f['lost'] for f in fs]}, rockets {[f['rockets'] for f in fs]}, ticks {[f['ticks'] for f in fs]}, trodden {[f['trod'] for f in fs]}", f"all landed, at most {OFF[name]} off, unhurt")
        g.stop()
    s.stop()


def bastion(lab, n):
    s = nether(lab, 7770001, 12, "hell"); s("difficulty normal"); places = []
    for ox, oz in ((0, 0), (900, 0), (0, 900), (-900, 0), (0, -900), (900, 900), (-900, -900), (900, -900)):
        m = re.search(r"\[(-?\d+), ~, (-?\d+)\]", s(NETHER + f"execute positioned {ox} 64 {oz} run locate structure minecraft:bastion_remnant"))
        if m and (int(m[1]), int(m[2])) not in places: places.append((int(m[1]), int(m[2])))
    lab.say(f"bastions at {places}")
    for build in (["new", "old"] if lab.jars["old"] else ["new"]):
        g = lab.game(f"{build.capitalize()}Hell", build, view=12, server=s, heap="3G").start().join(); r = []
        for x, z in places[:n]:
            start = None
            for d in ((200, 0), (0, 200), (-200, 0), (0, -200), (200, 200), (-200, 200), (200, -200), (-200, -200)):
                a, b = x + 24 + d[0], z + 24 + d[1]; s(NETHER + "forceload remove all", NETHER + f"forceload add {a - 16} {b - 16} {a + 16} {b + 16}"); e = time.monotonic() + 40
                while time.monotonic() < e and not s.passed(f"loaded {a} 64 {b}") and "passed" not in s(NETHER + f"execute if loaded {a} 64 {b}"): time.sleep(.3)
                start = next((((a, y, b)) for y in range(100, 45, -5) if "passed" in s(NETHER + f"execute if blocks {a - 4} {y - 4} {b - 4} {a + 4} {y + 4} {b + 4} {a - 4} 200 {b - 4} all")), None)
                if start: break
            s(NETHER + "forceload remove all")
            if not start: lab.say(f"no open place near the bastion at {x} {z}"); continue
            f = flight(lab, s, g, (x + 24, z + 24), tuple(c + .5 for c in start), (), 2400); end = f["rows"][-1][3] if f["rows"] else (0, 0, 0)
            t = time.monotonic(); hp = 20; near = False; bx, by, bz = (math.floor(c) for c in end)
            while time.monotonic() - t < 20:
                near |= "passed" in s(f"execute as {g.name} at @s if entity @e[type=piglin_brute,distance=..16]"); q = g.state(); hp = min(hp, q["hp"] if q else 20); time.sleep(.5)
            on = [b for b in ("blackstone", "basalt", "polished_blackstone_bricks", "cracked_polished_blackstone_bricks", "gilded_blackstone", "netherrack", "crimson_nylium", "warped_nylium", "soul_sand", "nether_wart_block", "warped_wart_block") if "passed" in s(NETHER + f"execute if block {bx} {by - 1} {bz} {b}")]
            s(NETHER + f"tp {g.name} {bx} 200 {bz}"); bricks = s(NETHER + f"execute positioned {bx} {by} {bz} run fill {bx - 14} {max(0, by - 14)} {bz - 14} {bx + 14} {by + 14} {bz + 14} polished_blackstone_bricks replace cracked_polished_blackstone_bricks"); m = re.search(r"filled (\d+)", bricks); bricks = int(m[1]) if m else 0
            r.append((f["end"], f["off"], bricks, near, round(hp, 1), on)); lab.say(f"FLIGHT {build} bastion {x} {z} from {start}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, lost {f['lost']}, {f['off']} off, at {end} on {on}, {bricks} cracked bricks within 14, a brute within 16: {near}, health at least {hp} in the 20 s after")
            if f["end"] != "LANDED": lab.say("  chat: " + " | ".join(f["chat"][-10:]))
        lab.result(f"bastion {build}", "A flight to a bastion lands outside of it", all(q[0] == "LANDED" and q[2] < 32 and not q[3] for q in r) if r else None, f"{r} (end, off, bricks around, a brute near, health)", "all land, none among the bricks or near a brute")
        g.stop()
    s.stop()


def late(lab, n, ms):
    """700 blocks over real hills, with every answer a second late. Nobody may stand somewhere on the way in the end"""
    from batch import Slow
    s = lab.server("hills", props={"level-seed": 7000072, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 10}, heap="4G").start()
    s("gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "gamerule keepInventory true", "gamerule doImmediateRespawn true", "time set noon"); d = Slow(lab, ms / 2)
    for build in (["new", "old"] if lab.jars["old"] else ["new"]):
        g = lab.game(f"{build.capitalize()}Late", build, view=10, server=s, heap="3G").start(); g.join(d.address); fs = []
        for i in range(n):
            t = 2 * math.pi * i / n; x, z = 1500 * (i % 4), 1500 * (i // 4); s("forceload remove all", f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}"); time.sleep(8)
            f = go(lab, s, g, (round(x + 700 * math.cos(t)), round(z + 700 * math.sin(t))), (x + .5, 170, z + .5), 128, 130); fs.append(f); lab.say(f"FLIGHT {build} late {i + 1}: {f}")
        lab.result(f"late {build}", f"700 blocks with answers {ms} ms late", sum(f["end"] == "LANDED" for f in fs) == n, f"{sum(f['end'] == 'LANDED' for f in fs)} of {n} landed, off {[f['off'] for f in fs]}, health lost {[f['lost'] for f in fs]}, rockets {[f['rockets'] for f in fs]}, ends {[f['end'] for f in fs]}", "all land")
        g.stop()
    d.close(); s.stop()


def sea(lab):
    """World 7000063: where there's land around 101 38, so far that a landing at -56 -34 would be the nearest"""
    s = lab.server("sea", props={"level-seed": 7000063, "view-distance": 6}, heap="4G").start(); gx, gz = 101, 38; s(*(f"forceload add {x} {z} {min(x + 127, gx + 208)} {min(z + 127, gz + 208)}" for x in range(gx - 208, gx + 208, 128) for z in range(gz - 208, gz + 208, 128)))
    end = time.monotonic() + 240
    while time.monotonic() < end and not all(s.passed(f"loaded {gx + a} 64 {gz + b}") for a in (-200, 0, 200) for b in (-200, 0, 200)): time.sleep(1)
    land = []; rows = []
    for z in range(gz - 192, gz + 193, 12):
        row = ""
        for x in range(gx - 192, gx + 193, 12):
            s("kill @e[type=marker]", f"execute positioned {x} 0 {z} positioned over motion_blocking run summon marker ~ ~ ~"); m = re.search(r"d, (-?[\d.]+)d,", s("data get entity @e[type=marker,limit=1] Pos")); y = round(float(m[1])) if m else 0
            wet = s.passed(f"block {x} {y - 1} {z} water"); row += "~" if wet else "#"
            if not wet: land.append((round(math.dist((x, z), (gx, gz))), x, y, z))
        rows.append(row)
    lab.say("MAP, 12 blocks each, the goal in the middle: " + " / ".join(rows)); land.sort()
    for d, x, y, z in land[:8]: lab.say(f"LAND {d} blocks off at {x} {y} {z}: " + next((b for b in ("grass_block", "dirt", "sand", "gravel", "stone", "clay", "#minecraft:leaves", "snow", "podzol") if s.passed(f"block {x} {y - 1} {z} {b}")), "something else"))
    lab.result("sea", sea.__doc__, None, f"nearest land in a grid of 12: {land[:4]}"); s.stop()


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("only", nargs="?", default=""); a.add_argument("--n", type=int, default=4); a.add_argument("--ms", type=int, default=1000); a = a.parse_args(more)
    names = a.only.split(",") if a.only else [*SCENES, "bastion"]
    if [q for q in names if q in SCENES]: flat(lab, [q for q in names if q in SCENES], a.n)
    if "bastion" in names: bastion(lab, 8 if a.n == 4 else a.n)
    if "late" in names: late(lab, a.n, a.ms)
    if "sea" in names: sea(lab)
