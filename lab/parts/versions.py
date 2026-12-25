"""The 13 checks of the versions' TESTS.md, for a build that is for another Minecraft than 1.21.4, with its marks: versions [1 2 5 ...] [--build new|old]
    1 2 4 5 6 7 8 9 12   on foot and in the air on one flat world, one game
    3                    eight Nether flights
    10 11                swarm/skills.py of the commit
    13                   A1 and A2 of bots.py, then 13c. That takes hours, so better: 'bots A1', 'bots A2a:1' and so on, and 'versions 13c'
    13c                  only its three flights through vines or past scaffolding, four games
    start                for a version whose neighbour has passed: it starts, #version answers, 50 blocks on foot and one flight on route H1
Where a check of another list compares with an older build, that half is left out, as TESTS.md says."""
import argparse, gzip, math, re, struct, time, types
from batch import Batch, each
from parts import batch34, batch56, bots, build, core, flights, skills
from parts.batch34 import LATE, NONE, DONE, at, now, r1
from swarm import G, NAMES, Program, build_run, home, refill

SKILLS = {"10": "light_high,step_high,step_nether,eye_frame,step_end,bucket,sleep,use_chest", "11": "enderman,hit,hit_zombie,hit_not,wear,eat,craft_table,smelt"}
ROUTES = ("S2-3b", "H1", "S3-2", "S3-5")


def under(b, f, old, new):
    """A check of another list, with a number of this one"""
    b.check = lambda n, *a, **k: Batch.check(b, n.replace(old, new, 1), *a, **k)
    try: return f(b)
    finally: del b.check


def lines(b, kind, tick):
    """The lines of one kind in the recording after this tick. It is written out once a second"""
    time.sleep(1.1); r = []
    for l in open(b.g.rec, encoding="utf-8", errors="replace"):
        w = l.split()
        if len(w) > 2 and w[0] == kind and w[1].isdigit() and int(w[1]) > tick: r.append((int(w[1]), *map(float, w[2:])))
    return r


def held(b, tick):
    """Which slot was in the hand on this tick and which came after it"""
    h = lines(b, "H", 0); return [int(([s for t, s in h if t <= tick] or [-1])[-1])] + [int(s) for t, s in h if t > tick]


# ---- 1 and 2

def trip(b, n):
    b.clean(); b.c("tp @p 0.5 -60 200.5", "(3 s)"); b.t("#goto 50 -60 200"); a = b.near(50, -60, 200, 40); b.t("#goto 0 -60 200"); c = b.near(0, -60, 200, 40); b.t("#stop"); return f"{n}: there in {r1(a)} s, back in {r1(c)} s", a is not None and c is not None


def mixins(b): return [l[:300] for l in b.g.log.since(0).split("\n") if re.search(r"(?i)mixin.*(error|fail|exception)|(error|fatal)\].*mixin|InjectionError|InvalidInjection", l) and "labtool" not in l and "libflite" not in l]


def v1(b):
    "It starts"
    one, a = trip(b, "first"); b.g.leave(); out = b.g.do("state") == "none"; b.g.join(); two, c = trip(b, "after joining again"); bad = mixins(b)
    b.check("1", v1.__doc__, a and c and out and not bad, f"{one}; left {out}; {two}; {len(bad)} mixin errors in the log", "no mixin error, gets there both times", bad[:5])


def v2(b):
    "Under a rocket"
    # with elytraFreeLook off the player really looks where Baritone flies, so the recording has the look of every tick. Fit.java writes down how far off Baritone's own step and boost are
    b.clean("#elytraTermsAccepted true", "#elytraFreeLook false", "#elytraSmoothLook false"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "item replace entity @p weapon.offhand with firework_rocket 64"); k = now(b); up = core.glide(b, "#goal 6000 2600"); t, e = time.monotonic(), []
    while up and time.monotonic() - t < 120 and sum(x[1] == 1 for x in e) < 120: e = lines(b, "E", k); time.sleep(2)
    b.t("#stop"); fire, calm = [x for x in e if x[1] == 1], [x for x in e if x[1] == 0]; far = max((x[3] for x in fire), default=0); b.c("tp @p 0.5 -60 2600.5")
    b.check("2", v2.__doc__, None if not up or len(fire) < 100 else far < 1e-3, f"{len(fire)} ticks under one rocket, {far:.6f} blocks apart at most; {len(calm)} ticks gliding, {max((x[3] for x in calm), default=0):.6f}", "100 ticks, less than 0.001 blocks apart, but for the tick where a rocket starts or ends", [f"tick {x[0]}: {x[3]:.6f}" for x in fire if x[3] >= 1e-3][:10])


# ---- 3: flights in the Nether, the camera 90 degrees off the way

def nether(lab, build_, routes, times, check, what, mark, camera=True):
    done, notes = [], []
    for seed in sorted({flights.ROUTES[n]["seed"] for n in routes}):
        s = flights.server(lab, seed, 12, f"server-{seed}"); g = lab.game(f"Flyer{len(lab.games)}", build_, view=12, heap="3G").start().join()
        for n in [n for n in routes if flights.ROUTES[n]["seed"] == seed]:
            goal, start = flights.ROUTES[n]["goal"], flights.ROUTES[n]["start"]
            def turn(st): g.do(f"look {math.degrees(math.atan2(st['pos'][0] - goal[0], goal[1] - st['pos'][2])) + 90:.1f} 0"); return False
            for i in range(times):
                f = flights.fly(lab, s, g, goal, start, over=turn if camera else None); wall = [(f["rows"][i][3], h) for i, h in f["hurt"] if "f" in f["rows"][i][10] and not (h <= 1 and "b" in f["rows"][i][10])]; other = len(f["hurt"]) - len(wall)
                done.append(f["end"] == "LANDED" and not wall and (camera or not f["hurt"]))
                notes.append(f"{n} {i + 1}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['off']} from the goal, hurt in the air at {wall}, {other} times otherwise, {f['late']} ticks over 250 ms. Mac on 1.21.4: {flights.ROUTES[n]['mac']['ticks_middle']} ticks"); lab.say("FLIGHT " + notes[-1])
                if any("SILENT" in c for c in f["chat"]): lab.say("    silent: " + " | ".join(c for c in f["chat"] if "SILENT" in c)[:1500])
                if not done[-1]: lab.say("    chat: " + " | ".join(f["chat"][-12:])[:1500])
        g.stop(); s.stop()
    lab.result(check, what, all(done), f"{sum(done)} of {len(done)}", mark, notes)


# ---- 4: part 1 of THIRD-BATCH.md

RING = [(round(2000 + 300 * math.cos(math.radians(a))), round(2000 + 300 * math.sin(math.radians(a)))) for a in range(0, 360, 10)]
SCENES = """forceload remove all
forceload add 0 0 207 111
(5 s)
fill 4 -61 3 43 -57 11 stone
fill 5 -60 4 42 -57 10 air
fill 9 -63 4 38 -61 10 mud
fill 0 -40 16 4 -40 16 mud
fill 9 -40 16 12 -40 16 stone
fill 0 -40 22 4 -40 22 farmland
fill 9 -40 22 12 -40 22 stone
fill 0 -40 28 4 -40 28 dirt_path
fill 9 -40 28 12 -40 28 stone
fill 0 -61 39 38 -55 41 stone
fill 1 -60 40 37 -56 40 air
fill 6 -60 40 13 -60 40 stone
fill 20 -60 40 25 -60 40 stone
setblock 6 -59 40 oak_fence_gate[facing=east]
setblock 14 -59 40 oak_fence_gate[facing=east]
setblock 26 -60 40 oak_fence_gate[facing=east]
setblock 32 -60 40 oak_fence_gate[facing=east]
fill 0 -61 44 10 -57 52 stone
fill 1 -60 48 9 -58 48 air
fill 2 -60 49 2 -58 49 air
fill 2 -59 50 2 -58 50 air
setblock 2 -59 50 chest[facing=north]
setblock 3 -60 48 oak_door[facing=east,half=lower]
setblock 3 -59 48 oak_door[facing=east,half=upper]
fill 0 -63 59 18 -57 63 stone
fill 1 -60 60 17 -57 62 air
fill 4 -63 60 14 -61 62 water
fill 9 -61 60 9 -61 61 oak_fence[waterlogged=true]
fill 59 -60 99 61 -55 101 stone
fill 60 -60 100 60 -55 100 air
setblock 100 -42 100 stone
fill 160 319 80 190 319 100 stone"""


def go(b, start, goal, seconds, **k):
    """tp, wait, #goto. Seconds, and how often a movement took too long"""
    b.mark(); b.c(f"tp @p {start}", "(3 s)"); b.t("#goto " + " ".join(map(str, goal))); t = b.near(*goal, seconds, **k); p = b.pos(); b.t("#stop"); return t, len(b.said(LATE)), p


def m1(b):
    "A field of mud"
    t, late, p = go(b, "6.5 -60 7.5", (41, -60, 7), 20); n = b.fill("fill 9 -63 4 38 -61 10 packed_mud replace mud"); b.check("4-1.1", m1.__doc__, t is not None and n == 630, f"{r1(t)} s, at {at(p)}, {n} mud", "within 20 s, 630")
def m2(b):
    "Bridging off mud, farmland and a dirt path"
    b.t("#allowPlace true")
    for part, what, z in (("a", "mud", 16), ("b", "farmland", 22), ("c", "a dirt path", 28)): b.c("clear @p", "item replace entity @p hotbar.0 with dirt 64"); t, late, p = go(b, f"1.5 -39 {z}.5", (11, -39, z), 30); b.check("4-1.2" + part, "Bridging off " + what, t is not None and not late, f"{r1(t)} s, at {at(p)}, {late} times '{LATE}'", "within 30 s, no such line, not fallen")
def m3(b):
    "Doors"
    b.t("#allowPlace true"); b.c("clear @p", "scoreboard players set @p chests 0"); good, notes = 0, []
    for _ in range(6):
        b.c("item replace entity @p hotbar.0 with dirt 64", "setblock 3 -60 48 oak_door[facing=east,half=lower,open=false]", "setblock 3 -59 48 oak_door[facing=east,half=upper,open=false]", "tp @p 2.5 -60 48.5 0 0", "(1 s)"); b.t("#goto 7 -60 48"); t = b.near(7, -60, 48, 10); b.t("#stop"); c, n = b.score("chests"), b.count("dirt"); good += t is not None and not c and n == 64; notes.append(f"{r1(t)} s, {c} chests opened, {n} dirt")
        if b.g.do("screen") != "none": b.g.do("close")
    b.check("4-1.3", m3.__doc__, good == 6, f"{good} of 6", "6 of 6 within 10 s, no chest opened, 64 dirt", notes); b.t("#allowPlace false"); b.c("clear @p")
def m4(b):
    "Fence gates on steps"
    one, l1, p = go(b, "2.5 -60 40.5", (30, -60, 40), 40); two, l2, q = go(b, "32.075 -60 40.5", (36, -60, 40), 15); g = [b.passed(f"block {x} oak_fence_gate[open=true]") for x in ("6 -59 40", "14 -59 40", "26 -60 40", "32 -60 40")]
    b.check("4-1.4", m4.__doc__, one is not None and two is not None and all(g), f"a {r1(one)} s, at {at(p)}; b {r1(two)} s, at {at(q)}; open {g}", "a within 40 s, b within 15 s, all four open")
def m5(b):
    "A canal with a waterlogged fence"
    r = []
    while len(r) < 3 and not (r and r[0][0] is not None and not r[0][1]): r.append(go(b, "2.5 -60 60.5", (16, -60, 60), 30)[:2])
    b.check("4-1.5", m5.__doc__, r[0][0] is not None and not r[0][1], f"{r1(r[0][0])} s, {r[0][1]} times '{LATE}'", "within 30 s, no such line", [f"all tries: {[(r1(t), l) for t, l in r]}"] if len(r) > 1 else [])


STAY = (("a", "waterlogged leaves, no bucket", ["fill 97 -61 97 103 -61 103 oak_leaves[persistent=true,waterlogged=true]"], None),
        ("b", "oak leaves", ["item replace entity @p hotbar.0 with water_bucket", "fill 97 -61 97 103 -61 103 oak_leaves[persistent=true]"], None), ("c", "redstone ore", ["fill 97 -61 97 103 -61 103 redstone_ore"], None), ("d", "sponge", ["fill 97 -61 97 103 -61 103 sponge"], None),
        ("e", "stone with a sponge beside each landing", ["fill 97 -61 97 103 -61 103 stone", *(f"setblock {x} -60 {z} sponge" for x in (99, 101) for z in (99, 101))], None),
        ("f", "stone buttons", ["fill 97 -60 97 103 -60 103 air", "fill 97 -60 97 103 -60 103 stone_button[face=floor]"], ["97 -60 97 stone_button", "103 -60 103 stone_button"]),
        ("g", "tall grass", ["fill 97 -60 97 103 -60 103 air", "fill 97 -61 97 103 -61 103 grass_block", "fill 98 -60 98 102 -60 102 tall_grass[half=lower]", "fill 98 -59 98 102 -59 102 tall_grass[half=upper]"], ["100 -60 100 tall_grass[half=lower]", "100 -59 100 tall_grass[half=upper]"]))


def m6(b):
    "The tower: falls"
    b.c("clear @p", "tp @p 100.5 -41 100.5", "(3 s)")
    for part, what, lay, there in STAY:
        b.mark(); b.c(*lay, "(1 s)"); ok = all(b.passed("block " + x) for x in there or ()); b.t("#goto 106 -60 100", "(4 s)"); hp, p, no = b.hp(), b.pos(), len(b.said(NONE)); bucket = part == "a" or b.passed("items entity @p hotbar.0 water_bucket"); b.t("#stop")
        b.check("4-1.6" + part, "He stays up: " + what, None if not ok else bool(no) and abs(p[1] + 41) < .1 and hp == 20 and bucket, f"'{NONE}' {no} times, at {at(p)}, health {hp}, bucket still full {bucket}, set-up right {ok}", "'No path found =(', still at y -41, health 20, the bucket is full")
        if p[1] < -41.1: b.c("effect give @p instant_health 1 4 true", "tp @p 100.5 -41 100.5", "(3 s)")
    for part, what, lay in (("h", "stone", "stone"), ("i", "double slabs", "smooth_stone_slab[type=double]")):
        t, hp = fall(b, "100.5 -41 100.5", "fill 97 -61 97 103 -61 103 " + lay); b.check("4-1.6" + part, "With the bucket onto " + what, t is not None and hp == 20, f"{r1(t)} s, health {hp}", "within 20 s, health 20")
    b.c("fill 97 -60 97 103 -58 103 air", "clear @p")


def fall(b, start, *lay):
    b.mark(); b.c("clear @p", "item replace entity @p hotbar.0 with water_bucket", "effect give @p instant_health 1 4 true", "fill 97 -60 97 103 -58 103 air", *lay, f"tp @p {start}", "(3 s)"); b.t("#goto 106 -60 100"); t = b.near(106, -60, 100, 20); time.sleep(.5); hp = b.hp(); b.t("#stop"); return t, hp


def m7(b):
    "At the build limit"
    one = go(b, "161.5 320 90.5", (171, 320, 95), 15); b.c("fill 185 319 80 190 319 100 air", "fill 185 318 80 190 318 100 stone"); b.t("#goto 188 319 90"); two = b.near(188, 319, 90, 15); b.t("#goto 170 320 90"); three = b.near(170, 320, 90, 15); b.t("#stop"); b.c("tp @p 0.5 -60 160.5")
    b.check("4-1.7", m7.__doc__, None not in (one[0], two, three), f"{r1(one[0])}, {r1(two)} and {r1(three)} s", "all three reached, 15 s each")
def m10(b):
    "A typo in a coordinate"
    b.c("tp @p 0.5 -60 160.5", "(3 s)"); b.mark(); b.t("#goto 1000 64, 2000", "(3 s)"); err, going, p = len(b.said("Error at argument")), len(b.said("Going to:")), b.pos(); b.t("#goto ~ ~ ~20"); t = b.near(0, -60, 180, 10); b.t("#stop")
    b.check("4-1.10", m10.__doc__, bool(err) and not going and abs(p[2] - 160.5) < .1 and t is not None, f"'Error at argument' {err} times, 'Going to:' {going}, at {at(p)}; then {r1(t)} s", "says so, doesn't move, then there within 10 s")
def m11(b):
    "It finds the block behind it"
    b.c("kill @e[type=marker]", "tp @p 0.5 -60 160.5", "(3 s)"); b.t("#goto gold_block", "(5 s)"); a = b.pos(); b.c('execute as @p at @p rotated ~ 0 positioned ^ ^ ^-10 run summon marker ~ ~ ~ {Tags:["gold"]}', "execute at @e[type=marker,tag=gold,limit=1] run setblock ~ ~ ~ gold_block"); g = b.s.pos("@e[type=marker,tag=gold,limit=1]")
    t0, t, far = time.monotonic(), None, 0
    while g and time.monotonic() - t0 < 12: d = math.dist(b.g.state()["pos"], g); far = max(far, d); t = t or (time.monotonic() - t0 if d < 2.5 else None); time.sleep(.1)
    b.t("#stop"); b.c("execute at @e[type=marker,tag=gold,limit=1] run setblock ~ ~ ~ air", "kill @e[type=marker]"); b.check("4-1.11", m11.__doc__, None if not g or not 8 < math.dist(a, g) < 16 else t is not None and t <= 8 and far <= 20, f"beside it after {r1(t)} s, {far:.1f} from it at most, it was {g and round(math.dist(a, g), 1)} away", "within 8 s, never more than 20 from it")
def m12(b):
    "The ring of tables again"
    b.c("tp @p 2000.5 -60 2000.5", "(3 s)"); b.t("#goto crafting_table"); t = b.g.until(lambda s: min(math.dist(s["pos"][::2], (x + .5, z + .5)) for x, z in RING) < 2.5, 300, .5); time.sleep(1); b.t("#stop"); b.g.do("close"); b.check("4-1.12", m12.__doc__, t is not None and b.g.p.poll() is None, f"{r1(t)} s", "beside a table within 5 minutes, the game stays open")
def m13(b):
    "Logging off on arrival"
    b.c("tp @p 0.5 -60 160.5", "(3 s)"); b.t("#disconnectOnArrival true", "#goto 3000 160", "(2 s)", "#goal clear", "(5 s)"); on = b.g.do("state") != "none" and b.name in b.c("list"); off = None
    if on:
        b.t("#goto ~10 ~ ~"); t0 = time.monotonic()
        while off is None and time.monotonic() - t0 < 15: off = time.monotonic() - t0 if b.g.do("state") == "none" else None; time.sleep(.2)
    if b.g.do("state") != "none": b.g.leave()
    time.sleep(2); b.g.join(); b.t("#set reset disconnectOnArrival"); b.check("4-1.13", m13.__doc__, on and off is not None and off <= 10, f"still there after #goal clear {on}, logged off {r1(off)} s after the second", "still there, then logged off within 10 s")


def v4(b):
    b.c(*(f"forceload add {x} {z}" for x, z in RING), "(5 s)", *(f"setblock {x} -60 {z} crafting_table" for x, z in RING), SCENES)
    def ready(f):
        def g(b): b.walk(); f(b)
        g.__doc__ = f.__doc__; return g
    each(b, [("4-1." + n, f if n in "89" else ready(f)) for n, f in (("1", m1), ("2", m2), ("3", m3), ("4", m4), ("5", m5), ("6", m6), ("7", m7), ("8", lambda b: under(b, batch34.c3_20, "3.20", "4-1.8")), ("9", lambda b: under(b, batch34.c3_21, "3.21", "4-1.9")), ("10", m10), ("11", m11), ("12", m12), ("13", m13))])


# ---- 5 to 9

def v5(b):
    "Off hand: a bridge off grass with cobblestone there only"
    b.c("forceload add 0 34 15 34", "(3 s)")
    for what in ("shovel", "hoe"):
        b.walk("#allowPlace true"); b.c("fill 0 -40 34 12 -40 34 air", "fill 0 -40 34 4 -40 34 grass_block", "fill 9 -40 34 12 -40 34 stone", f"item replace entity @p hotbar.0 with iron_{what}", "item replace entity @p weapon.offhand with cobblestone 64")
        t, late, p = go(b, "1.5 -39 34.5", (11, -39, 34), 30); laid = sum(b.passed(f"block {x} -40 34 cobblestone") for x in range(5, 9)); path, soil = (b.fill(f"fill 0 -40 34 4 -40 34 stone replace {x}") for x in ("dirt_path", "farmland"))
        b.check("5 " + what, v5.__doc__ + f", a {what} in slot 1", path == soil == 0 if laid or path or soil else None, f"{path} path, {soil} farmland, {laid} of 4 cobblestone laid, across in {r1(t)} s, {late} times '{LATE}'", "no path and no farmland")


def v6(b):
    "Rockets in the off hand, a sword in slot 1"
    b.clean("#elytraTermsAccepted true", "#allowInventory true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with diamond_sword", "item replace entity @p weapon.offhand with firework_rocket 64", "item replace entity @p inventory.10 with firework_rocket 64"); k = now(b)
    up = core.glide(b, "#goal 800 2600"); done = b.wait(DONE, 120); p, n = b.pos(), b.count("firework_rocket"); far = math.hypot(p[0] - 800, p[2] - 2600); e = len(b.said("Emergency landing")); mid = [r[3][1] for r in batch34.since(b, k) if 100 < r[3][0] < 600]
    b.check("6", v6.__doc__, None if not up else bool(done and far <= 150 and n < 128 and not e), f"done {bool(done)}, {far:.0f} from the goal, {128 - n} rockets lit, {e} emergency landings, lowest on the way y {min(mid, default=math.nan):.0f} of 100 at the start", "lights them or refills, and doesn't sink: there within 150 blocks")


def tag(v):
    """A value as NBT: its kind and its bytes"""
    s = lambda x: struct.pack(">H", len(x.encode())) + x.encode()
    if isinstance(v, dict): return 10, b"".join(bytes([tag(w)[0]]) + s(k) + tag(w)[1] for k, w in v.items()) + b"\0"
    if isinstance(v, str): return 8, s(v)
    if isinstance(v, bytes): return 7, struct.pack(">i", len(v)) + v
    if isinstance(v, tuple): return 2, struct.pack(">h", v[0])
    if isinstance(v, list): return (9, b"\x0a" + struct.pack(">i", len(v)) + b"".join(tag(w)[1] for w in v)) if isinstance(v[0], dict) else (12, struct.pack(">i", len(v)) + b"".join(struct.pack(">Q", w) for w in v))
    return 3, struct.pack(">i", v)


def plan(b, name, size, palette, blocks):
    """A .schem or a .litematic as 1.21.4 saves it. blocks: numbers in the palette, x first, then z, then y"""
    xyz = dict(zip("xyz", size)); d = b.g.dir / "schematics"; d.mkdir(exist_ok=True); state = lambda p: re.match(r"([^\[]+)(?:\[(.*)\])?", p).groups()
    if name.endswith(".schem"): root, v = "Schematic", {"Version": 2, "DataVersion": 4189, "Width": (size[0],), "Height": (size[1],), "Length": (size[2],), "PaletteMax": len(palette), "Palette": {p: i for i, p in enumerate(palette)}, "BlockData": bytes(blocks)}
    else:
        bits = max(2, (len(palette) - 1).bit_length()); all_ = sum(x << i * bits for i, x in enumerate(blocks)); longs = [all_ >> 64 * i & (1 << 64) - 1 for i in range((len(blocks) * bits + 63) // 64)]
        root, v = "", {"Version": 7, "MinecraftDataVersion": 4189, "Metadata": {"Name": "lab", "RegionCount": 1, "EnclosingSize": xyz}, "Regions": {"lab": {"Position": {"x": 0, "y": 0, "z": 0}, "Size": xyz, "BlockStatePalette": [{"Name": n, **({"Properties": dict(x.split("=") for x in p.split(","))} if p else {})} for n, p in map(state, palette)], "BlockStates": longs}}}
    (d / name).write_bytes(gzip.compress(b"\x0a" + struct.pack(">H", len(root)) + root.encode() + tag(v)[1]))


def chains(b):
    "Chains from 1.21.4"
    chain = "iron_chain" if b.lab.since(1, 21, 9) else "chain"; b.c(f"scoreboard objectives add mchain minecraft.mined:minecraft.{chain}", "forceload add 0 30000 31 30031", "(5 s)")
    for name, z in (("chains.schem", 30008), ("chains.litematic", 30020)):
        plan(b, name, (5, 2, 1), ["minecraft:cobblestone", "minecraft:chain[axis=y,waterlogged=false]"], [0] * 5 + [1] * 5); b.clean()
        b.c("scoreboard players set @p mchain 0", f"fill 10 -60 {z} 11 -60 {z} cobblestone", f"fill 10 -59 {z} 11 -59 {z} {chain}[axis=y]", "item replace entity @p hotbar.0 with cobblestone 64", f"item replace entity @p hotbar.1 with {chain} 64", "item replace entity @p hotbar.8 with diamond_pickaxe", f"tp @p 12.5 -60 {z + 4}.5", "(3 s)")
        ready = b.passed(f"block 11 -59 {z} {chain}[axis=y]"); b.t(f"#build {name} 10 -60 {z}"); d = b.wait("Done building", 90); time.sleep(2); b.t("#stop"); up = [b.passed(f"block {x} -59 {z} {chain}[axis=y]") for x in range(10, 15)]; gone = b.score("mchain")
        b.check("7 " + name.split(".")[1], chains.__doc__, None if not ready else bool(d) and all(up) and not gone, f"done {bool(d)}, {sum(up)} of 5 {chain} stand, 2 stood before, {gone} broken", "all get built, none that stands is broken")


def v7(b):
    under(b, build.C1, "C1", "7 C1"); under(b, build.C2, "C2", "7 C2"); r = build.house(b)
    b.check("7 C3", build.house.__doc__, all(x[0] and x[2] == 0 for x in r), f"{r} (done, seconds, ground dug, right of 226, too many)", "done, 'No blocks were filled' for the floor each time", ["the comparison with the older build is left out"]); chains(b)


def v8(b):
    "Through water with a shelf, a copper golem statue and a dried ghast"
    b.walk(); b.c("forceload add 0 64 31 79", "(3 s)", "fill 0 -63 69 18 -57 73 stone", "fill 1 -60 70 17 -57 72 air", "fill 4 -63 70 14 -61 72 water"); there = []
    for x, z, block in ((6, 70, "oak_shelf"), (9, 71, "copper_golem_statue"), (12, 70, "dried_ghast")): b.c(f"fill {x} -61 {z} {x} -61 {z + 1} {block}[waterlogged=true]"); there.append(b.passed(f"block {x} -61 {z + 1} {block}[waterlogged=true]"))
    t, late, p = go(b, "2.5 -60 71.5", (16, -60, 71), 40)
    b.check("8 water", v8.__doc__, None if not all(there) else t is not None, f"{r1(t)} s, at {at(p)}, {late} times '{LATE}', the three are there {there}", "it gets through")
    b.c("forceload add 396 396 407 405", "(3 s)"); good, notes = core.ice(b, 1); b.check("8 ice", "Off the ice into a pool", good == 10, f"{good} of 10", "10 of 10 in the water with full health", notes)


def v9(b):
    "20 blocks down with a bucket"
    b.walk(); b.c("forceload add 96 96 111 111", "(3 s)", "fill 98 -42 98 102 -41 102 air", "setblock 100 -41 100 stone"); r = [fall(b, "100.5 -40 100.5", "fill 97 -61 97 103 -61 103 stone") for _ in range(3)]
    b.check("9 stone", v9.__doc__ + " onto stone", all(t is not None and hp == 20 for t, hp in r), str([(r1(t), hp) for t, hp in r]) + " (seconds, health)", "3 of 3 without damage")
    t, hp = fall(b, "100.5 -40 100.5", "fill 97 -61 97 103 -61 103 stone", "fill 97 -60 97 103 -60 103 leaf_litter"); b.check("9 leaf litter", v9.__doc__ + " onto leaf litter", t is not None and hp == 20, f"{r1(t)} s, health {hp}", "no damage"); b.c("setblock 100 -41 100 air", "fill 97 -60 97 103 -58 103 air")


# ---- 12, only for 26.2

def spear(b):
    "A spear in slot 1"
    b.clean(); b.c("scoreboard objectives add mwheat minecraft.mined:minecraft.wheat", "scoreboard objectives add mgrass minecraft.mined:minecraft.short_grass", "scoreboard players set @p mwheat 0", "scoreboard players set @p mgrass 0", "forceload add 0 31000 31 31031", "(3 s)", "fill 10 -61 31010 14 -61 31014 farmland[moisture=7]", "fill 10 -60 31010 14 -60 31014 wheat[age=7]", "fill 10 -60 31020 24 -60 31024 short_grass", "item replace entity @p hotbar.0 with iron_spear", "tp @p 8.5 -60 31012.5", "(3 s)")
    has = b.passed("items entity @p hotbar.0 iron_spear"); b.g.do("slot 0"); time.sleep(.5); b.t("#farm 10"); first, end = None, time.monotonic() + 60
    while time.monotonic() < end and b.score("mwheat") < 25: first = first or (now(b) if b.score("mwheat") else None); time.sleep(.05)
    n = b.score("mwheat"); first = first or now(b); b.t("#stop"); slots = held(b, first)
    b.check("12 spear farm", "#farm ripe wheat with a spear in slot 1", None if not has else n > 0 and 0 not in slots, f"{n} of 25 wheat broken, slots in the hand from the first one on {[s + 1 for s in slots][:30]}, spear there {has}", "it uses another slot")
    b.clean(); b.c("item replace entity @p hotbar.0 with iron_spear", "scoreboard players set @p mgrass 0", "(1 s)"); b.g.do("slot 0"); k = now(b); t, late, p = go(b, "7.5 -60 31022.5", (27, -60, 31022), 30); n = b.score("mgrass"); slots = held(b, k)
    b.check("12 spear grass", "Through short grass with a spear in slot 1", None if not has else t is not None and (n == 0 or 0 not in slots[1:] and len(slots) > 1), f"{r1(t)} s, {n} grass broken, slots in the hand {[s + 1 for s in slots][:20]}", "it uses another slot, or breaks nothing")


def note(b):
    "A note block on copper from 1.21.4"
    plan(b, "note.schem", (1, 2, 1), ["minecraft:copper_block", "minecraft:note_block[instrument=harp,note=0,powered=false]"], [0, 1]); b.c("scoreboard objectives add unote minecraft.used:minecraft.note_block", "scoreboard objectives add mnote minecraft.mined:minecraft.note_block", "forceload add 0 31000 31 31031", "(3 s)")
    # he stands on the copper that he has just placed, and has to go up on the note block. With nothing else to build with that doesn't work, because the one in his hand would sound of copper
    # and isn't exactly the one in the plan (BuilderProcess.costOfPlacingAt, placeable.contains). With cobblestone he finds the way, and then it shows what TESTS.md asks for
    for number, more in (("12 note block", ()), ("12 note block and cobblestone", ("item replace entity @p hotbar.2 with cobblestone 64",))):
        b.clean(); b.c("fill 23 -60 31001 25 -57 31003 air", "scoreboard players set @p unote 0", "scoreboard players set @p mnote 0", "item replace entity @p hotbar.0 with copper_block 64", "item replace entity @p hotbar.1 with note_block 64", "item replace entity @p hotbar.8 with diamond_axe", *more, "tp @p 24.5 -60 31005.5", "(3 s)")
        ready = b.sees((24, -60, 31002, 24, -59, 31002), "air", 2); b.t("#build note.schem 24 -60 31002"); d = b.wait("Done building", 60); time.sleep(5); b.t("#stop"); u, m, up = b.score("unote"), b.score("mnote"), b.passed("block 24 -59 31002 note_block"); s = b.g.state()["pos"]
        b.check(number, note.__doc__ + (", with cobblestone in the hotbar" if more else ""), bool(d) and u == 1 and m == 0 and up if ready else None, f"done {bool(d)}, placed {u} times, broken {m} times, stands {up}, it is {'copper below' if b.passed('block 24 -60 31002 copper_block') else 'no copper below'}, {len(b.said('No path found'))} times 'No path found'", "placed once and not broken again",
            [f"he is at {tuple(round(v, 1) for v in s)}, there is: {b.differ((23, -60, 31001, 25, -57, 31003), 'air')}"])


def beam(b):
    "The beam at a goal"
    shots, notes = [], []; b.walk(); b.c("forceload add 0 6000 63 6015", "(3 s)", *(f"fill 0 {y - 1} 6000 60 {y - 1} 6004 stone" for y in (70, 200))); b.g.do("render on")
    try:
        for y in (70, 200):
            for on in ("true", "false"):
                b.c(f"tp @p 2.5 {y} 6002.5 -90 0", "(5 s)"); b.t(f"#renderGoalXZBeacon {on}")
                for way, pitch in (("level", 0), ("up", -50), ("down", 50)):
                    b.c(f"tp @p 2.5 {y} 6002.5 -90 {pitch}", "(1 s)"); b.t("#goto 40 6002", "(1 s)"); b.g.do(f"look -90 {pitch}"); time.sleep(.3)
                    try: shots.append(batch56.picture(b, f"12-beam-y{y}-{'on' if on == 'true' else 'off'}-{way}.png").name)
                    except (RuntimeError, OSError) as e: notes.append(f"y {y}, {on}, {way}: {e}, {b.g.do('screen')}")
                    b.t("#stop")
    finally: b.g.do("render off"); b.c(*(f"fill 0 {y - 1} 6000 60 {y - 1} 6004 air" for y in (70, 200)))
    b.check("12 beam", beam.__doc__, None, f"{len(shots)} of 12 pictures, for a person's eyes", "only with the setting on, from the bottom of the world to the top", [*shots, *notes])


# ---- 13: the three flights

def v13(lab, exe=None):
    """Curtains of hanging vines (or posts of scaffolding, from 1.21.11 on) where the bots fly. A glide that ends in the air is what must not happen"""
    exe = exe or build_run(lab); lab.view = 20; s, gs = bots.world(lab, types.SimpleNamespace(view=20)); post = lab.since(1, 21, 11); what = "scaffolding" if post else "hanging vines"; spots = [(x, z) for x in range(-75, 76, 25) for z in range(-75, 76, 25)]
    home(s, 130, G, 0); s("forceload add -96 -96 95 95", "(5 s)")
    if post:
        for x, z in spots: s(f"fill {x} {G} {z} {x} {G + 60} {z + 2} scaffolding[distance=0]")
    else:
        x, z = spots[0]; s(f"fill {x} {G + 62} {z} {x} {G + 62} {z + 6} stone", *(f"fill {x} {G + y} {z} {x} {G + y} {z + 6} weeping_vines_plant" for y in range(61, 26, -1)), f"fill {x} {G + 26} {z} {x} {G + 26} {z + 6} weeping_vines")
        for a, c in spots[1:]: s(f"clone {x} {G + 26} {z} {x} {G + 62} {z + 6} {a} {G + 26} {c}")
    time.sleep(3); y = G + 44; there = all(s.passed(f"block {x} {y} {z + 1} {'scaffolding' if post else 'weeping_vines_plant'}") for x, z in spots); refill(s); home(s, 130, G, 0); marks = [int(g.do("mark 13").split()[1]) for g in gs]
    p = Program(lab, s, exe / "swarm-run", "Runner", "--start", "ring", "--flights", 3, "--origin", f"0,{y},0", "--home", f"130,{G},0", "--out", "flights-13"); p.end(900); (hit, of), sums, said = bots.tally(lab, p); print("\n".join(p.lines[-80:])); time.sleep(15); near, ended = 0, []
    for g, m in zip(gs, marks):
        rows = [r for r in g.ticks() if r[0] >= m]; near += sum("f" in r[10] and max(abs(r[3][0]), abs(r[3][2])) < 80 and G + 20 < r[3][1] < G + 62 for r in rows)
        ended += [f"{g.name} on tick {b[0]} at {at(b[3])}, {b[10]}" for a, b in zip(rows, rows[1:]) if "f" in a[10] and "f" not in b[10] and "g" not in b[10] and b[3][1] > G + 3]
    lab.result("13c", f"Three flights with four games, {what} in the way", False if ended else None if of < 3 or near < 200 or not there else True, f"{of} flights, {near} ticks of gliding between them, {len(ended)} glides ended in the air, walls {sums and sums[0]}, died {sums and sums[2]}, {what} there {there}", "no glide ends early", ended[:12])


def v13all(lab): bots.run(lab, ["A1", *(f"A2{h}:{n}" for n in (1, 2, 3) for h in "ab")]); v13(lab, lab.src / "swarm/target/release")


# ---- start, for the other four versions

def answers(b):
    "It starts, #version answers, 50 blocks on foot"
    b.mark(); b.t("#version"); v = b.wait("You are running Baritone|Null version", 5); s, ok = trip(b, "50 blocks"); bad = mixins(b); b.check("start 1", answers.__doc__, bool(v) and ok and not bad, f"'{v}'; {s}; {len(bad)} mixin errors", "answers, gets there, no mixin error", bad[:5])


FOOT = {"1": v1, "2": v2, "4": v4, "5": v5, "6": v6, "7": v7, "8": v8, "9": v9, "12": [("12 spear", spear), ("12 note block", note), ("12 beam", beam)], "start": answers}


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("what", nargs="+", choices=[*FOOT, "3", *SKILLS, "13", "13c"]); a.add_argument("--build", default="new"); a = a.parse_args(more); lab.say(f"Minecraft {lab.version}")
    foot = [w for w in a.what if w in FOOT]
    if foot:
        b = Batch(lab, a.build, **{"spawn-protection": 0}); b.c("forceload add 0 192 63 207", "forceload add 0 2592 95 2607", "(5 s)")
        for w in foot: v4(b) if w == "4" else each(b, FOOT[w] if isinstance(FOOT[w], list) else [(w, FOOT[w])])
        b.g.stop(); b.s.stop()
    if "3" in a.what: nether(lab, a.build, ROUTES, 2, "3", "Nether flights, the camera 90 degrees off", "8 land, no wall damage")
    if "start" in a.what: nether(lab, a.build, ("H1",), 1, "start 2", "One flight in the Nether, route H1", "lands unhurt", camera=False)
    only = ",".join(SKILLS[w] for w in a.what if w in SKILLS)
    if only: skills.run(lab, ["--only", only])
    if "13" in a.what: v13all(lab)
    elif "13c" in a.what: v13(lab)
