"""Part 10 of FOURTH-BATCH.md, round 2 of the bug hunt, with its numbers and marks: batch10 [10.1,10.2,...] [--build new|old]. With an old build beside the new
one, 10.30 also bridges there (that is 2.6) and compares. JOINED-TEST.md and GAPS-TEST.md change no mark of this part."""
import argparse, math, re, shutil, time
from batch import Batch, Slow, each

LOADED = """forceload add -16 20000 47 20015
forceload add -16 20096 47 20111
forceload add 0 20200 31 20207
forceload add 0 20288 31 20319
forceload add 584 80 735 127
forceload add 0 21000 15 21015
forceload add 0 21100 15 21103
forceload add 16 22000 63 22047
forceload add -48 23960 47 24039
forceload add 0 24096 47 24111
forceload add 0 24192 47 24207
forceload add -48 21296 47 21311
forceload add 0 25000 31 25183
forceload add 0 26690 850 26710"""
NETHER, OVER, END = (f"execute in minecraft:{d} run " for d in ("the_nether", "overworld", "the_end"))


# ---- helpers, for batch789 too

def sec(t): return "never" if t is None else f"{t:.1f} s"
def rows(b, tick): return [r for r in b.g.ticks() if r[0] >= tick]
def tick(b): return b.g.state()["tick"]
def late(b): return len(b.said("taken too long"))


def full(b, seconds, what):
    """Waits all of the seconds. When what(state) was true for the first time, or None"""
    end = time.monotonic() + seconds; t = b.g.until(what, seconds); time.sleep(max(0, end - time.monotonic())); return t


def at(x, y, z, high=0.6): return lambda s: abs(s["pos"][0] - x - .5) <= .99 and abs(s["pos"][2] - z - .5) <= .99 and abs(s["pos"][1] - y) <= high


def air(b, dim, x, y, z):
    """The nearest place with air for a player. The ground there has to be loaded"""
    near = sorted(((i, j, k) for i in range(-16, 17, 2) for j in range(-16, 17, 2) for k in range(-16, 17, 2)), key=lambda p: math.hypot(*p))
    for i, j, k in near:
        p = x + i, y + j, z + k
        if "passed" in b.c(f"execute in {dim} if block {p[0]} {p[1]} {p[2]} air if block {p[0]} {p[1] + 1} {p[2]} air"): return p
    return None


def glide(b, goal, z):
    """The list's take-off: the goal, up into the air, and at once #elytra"""
    b.t(goal); b.c(f"tp @p 0.5 100 {z}.5"); b.t("#elytra"); return b.g.until(lambda s: "f" in s["flags"], 3) is not None


def shot(b, name):
    """A picture of the window, into the results"""
    b.g.do("render on"); time.sleep(1); b.g.do(f"shot {name}.png"); time.sleep(1); b.g.do("render off"); f = b.g.dir / "screenshots" / f"{name}.png"
    if f.exists(): shutil.copy(f, b.lab.out)
    return f.exists()


def play(b, checks):
    """A game that closes is a failure. It is started again and the next check goes on; the second time is the end"""
    closed = 0
    for number, f in checks:
        try: each(b, [(number, f)])
        except OSError as e:
            closed += 1; b.lab.result(number, (f.__doc__ or "").strip(), False, f"the game closed, or he was thrown out: {e}", "", [b.g.log.since(0)[-1500:]])
            if closed == 2 or b.s.p.poll() is not None: raise
            b.g.stop(); b.g.start().join()


def pick(checks, only):
    only = [x for x in only.split(",") if x]; return [(n, f) for n, f in checks if not only or n in only or n.split(".")[0] in only]


# ---- the checks

def c1(b):
    "A bridge that starts at stairs or a chest"
    b.clean(); b.c("fill 0 100 20000 20 100 20004 air", "fill 0 100 20000 4 100 20004 stone", "fill 11 100 20000 15 100 20004 stone", "scoreboard players set @p chests 0"); good, notes, there = 0, [], at(13, 101, 20002)
    for i, e in enumerate(("oak_stairs[facing=west]", "oak_stairs[facing=east]", "chest")):
        b.c("fill 5 100 20000 10 100 20004 air", f"fill 4 100 20000 4 100 20004 {e}", "clear @p", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "tp @p 1.5 101 20002.5", "(3 s)"); b.g.do("slot 0")
        ready = b.sees((4, 100, 20000, 4, 100, 20004), re.escape(e.split("[")[0]), 5) and b.sees((5, 100, 20000, 10, 100, 20004), "air", 30); p = b.pos(); b.mark(); k = tick(b); n = b.score("chests")
        b.t("#goto 13 101 20002"); t = b.g.until(lambda s: there(s) or s["pos"][1] < 95, 30); q = b.g.state()["pos"]; ok = t is not None and q[1] > 95; good += ok and t <= 15; b.t("#stop")
        if q[1] <= 95: b.g.until(lambda s: s["pos"][1] < -50 and "g" in s["flags"], 10); time.sleep(1.5)  # till he is back, or the next tp gives him this fall's damage
        r = rows(b, k); low = next((j for j, x in enumerate(r) if x[3][1] < 100.4), None)
        # where he last stood, whether he sneaked there, and what was in the way: the low side of stairs is half a block down, a chest an eighth
        stood = r[max((j for j, x in enumerate(r[:low]) if "g" in x[10]), default=0)] if low else None
        notes.append(f"{e}: {sec(t) if ok else 'never'}, at {tuple(round(v, 1) for v in q)}, {b.score('chests') - n} chests opened, he started at {tuple(round(v, 1) for v in p)}, the client had seen the scene {ready}" + (f", fell {(r[low][0] - k) / 20:.1f} s after the #goto, last on the ground at x {stood[3][0]:.2f} y {stood[3][1]:.3f}, {'sneaking' if 's' in stood[10] else 'not sneaking'}" if low else ""))
        if not ok and i < 2: notes += ["   " + x for x in b.tell()]
    n = b.score("chests"); b.check("10.1", c1.__doc__, good == 3 and n == 0, f"{good} of 3 across within 15 s, {n} chests opened", "3 of 3, 0", notes)


def c2(b):
    "Lifted off a platform"
    b.clean(); b.c("fill -5 99 20096 40 99 20104 end_stone"); good, notes = 0, []
    for _ in range(10):
        b.c("effect clear @p levitation", "effect give @p instant_health 1 4 true", "item replace entity @p hotbar.0 with cobblestone 64", "tp @p -4 100 20104", "(3 s)"); k = tick(b); b.t("#goto 40 100 20096", "(2 s)"); b.c("effect give @p levitation 10 0")
        there = at(40, 100, 20096); t = b.g.until(lambda s: there(s) or s["pos"][1] < 98, 40); ok = t is not None and there(b.g.state()); r = rows(b, k); low, high = min(x[3][1] for x in r), max(x[3][1] for x in r); b.t("#stop")
        good += ok and low > 98; notes.append(f"{sec(t) if ok else 'not there'}, y from {low:.1f} to {high:.1f}")
    b.check("10.2", c2.__doc__, good == 10, f"{good} of 10 came down on the platform and went on", "10 of 10", notes)


def c3(b):
    "A shulker in the way"
    b.clean(); b.c("tp @p 0.5 -60 20203.5", "(3 s)", "summon shulker 10 -60 20203", "(1 s)"); there = "passed" in b.c("execute positioned 10.5 -60 20203.5 if entity @e[type=shulker,distance=..1]")
    b.t("#goto 20 -60 20203"); t = b.near(20, -60, 20203, 30); n = late(b); b.t("#stop"); b.c("kill @e[type=shulker]")
    b.check("10.3", c3.__doc__, bool(t and not n) if there else None, f"there in {sec(t)}, {n} times 'taken too long'" + ("" if there else ". The shulker wasn't in the way"), "walks round it, never")


def c4(b):
    "Adventure mode"
    b.clean("#allowPlace false"); b.c("fill 605 -60 84 605 -58 116 stone", "fill 605 -60 112 605 -58 112 air", "give @p iron_pickaxe", "tp @p 600.5 -60 100.5", "(3 s)", "gamemode adventure @p"); k = tick(b)
    b.t("#goto 610 -60 100"); t = b.near(610, -60, 100, 30); gap = any(604.5 < r[3][0] < 606.5 and 112 <= r[3][2] < 113 for r in rows(b, k)); b.t("#mine stone", "(3 s)"); no = b.said("Unable to mine in adventure mode"); b.c("gamemode survival @p")
    b.check("10.4", c4.__doc__, bool(t and t <= 15 and gap and no), f"there in {sec(t)}, through the gap {gap}, '{(no or [None])[0]}'", "through the gap at z 112 within 15 s, and #mine says so")


def c5(b):
    "Put back again and again"
    b.clean("#allowPlace false"); b.c("tp @p 678.5 -60 100.5", "(3 s)", 'setblock 680 -61 80 repeating_command_block{auto:1b,Command:"execute as @a[x=685,y=-61,z=90,dx=6,dy=4,dz=20] run tp @s 684.5 -60 100.5"}', "(1 s)", "tp @p 687 -60 100", "(1 s)")
    x = b.pos()[0]; b.c("tp @p 678.5 -60 100.5", "(1 s)"); b.mark(); t0 = time.monotonic(); b.t("#goto 700 -60 100"); w = b.wait("I get put back here again and again", 30); t = time.monotonic() - t0
    time.sleep(max(0, 38 - time.monotonic() + t0)); p = b.pos(); time.sleep(2); q = b.pos(); b.t("#stop"); b.c("setblock 680 -61 80 grass_block")
    b.check("10.5", c5.__doc__, None if abs(x - 684.5) > .1 else bool(w) and math.dist(p, q) < .1, f"says so after {t:.1f} s: {bool(w)}, then moves {math.dist(p, q):.2f} in 2 s" + ("" if abs(x - 684.5) <= .1 else f". The command block doesn't work, he stood at x {x}"), "within 30 s, then he stands still")


def c6(b):
    "Out of a lava lake"
    b.clean("#allowPlace false"); b.c("fill 719 -64 89 735 -61 111 stone", "fill 720 -63 90 734 -61 110 lava", "effect give @p fire_resistance 300", "tp @p 725.5 -61 100.5"); b.t("#goto 712 -60 100"); k = tick(b); t = b.near(712, -60, 100, 30); time.sleep(1.2)
    r = rows(b, k); lava = [x[0] for x in r if "l" in x[10]]; dry = "l" not in b.g.state()["flags"]; out = (lava[-1] - k) / 20 if lava else 0; b.t("#stop")
    b.check("10.6", c6.__doc__, None if not lava else bool(t and t <= 20 and dry and out <= 15), f"last in the lava after {out:.1f} s, there in {sec(t)}, 'No path found' {len(b.said('No path found'))} times" + ("" if lava else ". He never was in the lava"), "out within 15 s, there within 20 s")


def c7(b):
    "From a flooded room into a low flooded passage"
    b.clean("#allowBreak false"); b.c("""fill 0 -61 24100 17 -56 24108 stone
fill 1 -60 24101 6 -58 24107 air
fill 11 -60 24101 16 -58 24107 air
fill 7 -60 24104 10 -59 24104 air
fill 1 -60 24101 6 -60 24107 water
fill 11 -60 24101 16 -60 24107 water
fill 7 -60 24104 10 -60 24104 water
tp @p 2.5 -60 24104.5
(3 s)"""); r = []
    for _ in range(5):
        for x in (14, 2): b.t(f"#goto {x} -60 24104"); r.append(full(b, 15, at(x, -60, 24104, 1)))
    b.check("10.7", c7.__doc__, all(t is not None for t in r) and not late(b), f"{sum(t is not None for t in r)} of 10 arrive, {late(b)} times 'taken too long'", "10 of 10 within 15 s, never", [", ".join(map(sec, r))])


def c8(b):
    "Straight up with allowBreak off"
    b.clean("#allowBreak false"); b.c("item replace entity @p hotbar.0 with dirt 64", "tp @p 0.5 -60 21000.5", "(3 s)"); b.t("#goto 0 -44 21000"); t = b.near(0, -44, 21000, 30); b.t("#stop"); n = len(b.said("Something has changed in the world"))
    b.check("10.8", c8.__doc__, bool(t and t <= 20 and n == 0), f"up there in {sec(t)}, {n} times 'Something has changed in the world'", "within 20 s, never")


def c9(b):
    "Down onto a scaffolding tower"
    b.walk(); b.c("fill 0 -50 21100 5 -50 21100 packed_ice", "fill 6 -60 21100 6 -53 21100 scaffolding[distance=0]", "(1 s)"); stands = lambda: sum(b.passed(f"block 6 {y} 21100 scaffolding") for y in range(-60, -52)); before, good, notes = stands(), 0, []
    for z in ("21100.3", "21100.7"):
        for i in range(12):
            b.c(f"tp @p {.3 + .5 * i:.1f} -49 {z}", "(2 s)"); b.t("#goto 6 -52 21100", "(7 s)"); p = b.pos(); b.t("#stop")
            if abs(p[1] + 52) < .05: good += 1
            else: notes.append(f"from x {.3 + .5 * i:.1f}, z {z}: {p}")
    after = stands(); b.check("10.9", c9.__doc__, good == 24 and not late(b) if before == after == 8 else None, f"{good} of 24 at y -52, {late(b)} times 'taken too long', {before} and then {after} of the 8 scaffoldings stand", "24 of 24, never", notes)


def c10(b):
    "#goto stone where no stone can be reached"
    b.clean("#allowBreak false"); b.c("fill 16 -63 22000 63 -62 22047 stone", "tp @p 40.5 -60 22024.5", "(5 s)"); b.t("#goto stone", "(40 s)"); p = b.pos(); far = math.hypot(p[0] - 40.5, p[2] - 22024.5); n = len(b.said("Unable to find any path to")); b.t("#stop")
    b.check("10.10", c10.__doc__, far >= 30 and n <= 5, f"{far:.0f} blocks from the start, {n} times 'Unable to find any path to'", "at least 30, at most 5")


def c11(b):
    "Strip mining in deepslate"
    def dig(y, *more):
        b.clean(); b.c(f"tp @p 0.5 {y} 24000.5", "(3 s)", *more, "fill -40 -60 23970 40 -55 24030 deepslate", "fill 0 -59 24000 0 -58 24000 air", "tp @p 0.5 -59 24000.5", "item replace entity @p hotbar.0 with iron_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "scoreboard players set @p mdeep 0"); b.sees((-1, -60, 24001, 1, -55, 24003), "deepslate", 54); k = tick(b); b.t("#legitMine true", "#mine diamond_ore", "(30 s)")
        p = b.pos(); far = math.hypot(p[0] - .5, p[2] - 24000.5); no = len(b.said("canceling mine")); up = next((x for x in rows(b, k) if x[3][1] > -54.5), None); dug = b.score("mdeep"); b.t("#stop")
        said = f"{far:.1f} blocks from the start, y {p[1]:.1f}, {no} times 'canceling mine', {dug} deepslate dug"; return not no and far >= 8 and math.floor(p[1]) in (-59, -58), abs(p[0]) > 41 or abs(p[2] - 24000) > 31 or p[1] > -54.5 or p[1] < -60.5, no, said + (f", on top of the rock after {(up[0] - k) / 20:.0f} s" if up else "")
    ok, out, no, said = dig(-60)
    # the list's rock is six blocks thick and lies open on a flat world: three blocks up and across the grass is cheaper than 40 blocks of tunnel. In real deepslate there's no such way
    if out and not no: first = said; ok, _, no, said = dig(-59, "fill -40 -61 23970 40 -61 24030 bedrock", "fill -40 -54 23970 40 -54 24030 bedrock"); said += f". That is with bedrock under and over the rock, because the list's scene is open at the top and he left it: there {first}"
    b.check("10.11", c11.__doc__, ok, said, "at least 8, y -59 or -58, never")


def c12(b, name="10.12", *more):
    "The level in the nether"
    b.clean(); shell = [(x, y, z) for x in range(-3, 4) for y in range(12, 18) for z in range(-3, 4) if sum((abs(x) == 3, abs(z) == 3, y in (12, 17))) == 1]
    for x in (4000, 4200, 4400):
        b.c(NETHER + f"forceload add {x - 2} 3998 {x + 2} 4002", "(5 s)", NETHER + f"fill {x - 2} 13 3998 {x + 2} 13 4002 netherrack", NETHER + f"fill {x - 2} 14 3998 {x + 2} 16 4002 air", "(1 s)")
        open_ = sum("passed" in b.c(f"execute in minecraft:the_nether if block {x + i} {y} {4000 + k} {what}") for i, y, k in shell for what in ("air", "cave_air", "lava")); wet = b.c(NETHER + f"execute if block {x} 14 4000 lava")
        if not open_ and "passed" not in wet: break
    else: x = None
    if x:
        b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with netherrack 64", NETHER + f"tp @p {x}.5 14 4000.5"); b.t(*more, "#legitMine true", "#mine ancient_debris", "(30 s)"); p = b.pos(); time.sleep(30); q = b.pos(); far = [math.hypot(a[0] - x - .5, a[2] - 4000.5) for a in (p, q)]
        # "both times" is taken to belong to the y, so the 20 blocks are asked for at 60 s
        b.check(name, c12.__doc__, all(10 <= a[1] <= 20 for a in (p, q)) and far[1] >= 20, f"y {p[1]:.1f} and {q[1]:.1f}, {far[0]:.0f} and {far[1]:.0f} blocks away after 30 and 60 s, at x {x}", "y 10 to 20 both times, at least 20 blocks away")
    else: b.check(name, c12.__doc__, None, "no solid rock round the hole at x 4000, 4200 and 4400", "y 10 to 20 both times, at least 20 blocks away")
    b.t("#stop"); b.c(OVER + "tp @p 0.5 -60 24204.5", NETHER + "forceload remove all", "(3 s)")


def c12fast(b):
    "The level in the nether, on a fast computer"
    # the search for the next stretch of tunnel never gets to its goal, it takes the best it has when its time is up. A Mac looks at five times as much in that time as the lab does, and finds the way
    # up into the open caves
    c12(b, "10.12fast", "#primaryTimeoutMS 3000", "#planAheadPrimaryTimeoutMS 20000", "#planAheadFailureTimeoutMS 25000", "#failureTimeoutMS 5000")


def c13(b):
    "legitMine turned on in the middle"
    b.clean(); b.c("tp @p 0.5 -60 24200.5", "(3 s)", "fill 39 -60 24199 41 -58 24201 stone", "setblock 40 -59 24200 diamond_ore", "item replace entity @p hotbar.0 with iron_pickaxe"); b.t("#mine diamond_ore", "(1 s)"); x = b.g.state()["pos"][0]; b.t("#legitMine true", "(30 s)"); ore = b.passed("block 40 -59 24200 diamond_ore"); b.t("#stop")
    b.check("10.13", c13.__doc__, ore if x > .8 or not ore else None, f"at x {x:.1f} after the first second, the ore is there {ore}" + ("" if x > .8 else ". He hadn't started to run"), "it is there")


def c14(b):
    "#mine and a diamond that slides away (weak)"
    b.clean(); b.c("fill 0 -61 21299 40 -61 21301 packed_ice", "setblock -40 -60 21300 diamond_ore"); ready = ("clear @p", "kill @e[type=item]", "item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 2.5 -60 21300.5 -90 0", "(3 s)")
    slide = 'summon item 6.5 -60 21300.5 {Item:{id:"minecraft:diamond",count:1},Motion:[0.6d,0.0d,0.0d]}'; b.c(*ready, slide, "(4 s)"); p = b.s.pos("@e[type=item,limit=1]"); far = p[0] - 6.5 if p else 0; good, notes = 0, []
    for _ in range(3):
        b.t("#stop"); b.c(*ready, slide); b.t("#mine diamond_ore"); t0, xs, got = time.monotonic(), [], None
        while time.monotonic() - t0 < 15 and got is None:
            xs.append(b.g.state()["pos"][0]); got = time.monotonic() - t0 if b.count("diamond") else None; time.sleep(.45)
        back = max(max(xs[:i + 1]) - x for i, x in enumerate(xs)); good += got is not None and back <= 3; notes.append(f"{sec(got)}, back by {back:.1f}, X: " + " ".join(f"{x:.0f}" for x in xs))
    b.t("#stop"); b.check("10.14", c14.__doc__, good == 3 if 10 <= far <= 20 else None, f"{good} of 3. Without him the item slides {far:.1f} blocks in 4 s", "3 of 3 within 15 s and never more than 3 back; the item slides about 15", notes)


def c15(b):
    "Up through a carpet"
    b.clean(); b.c("""tp @p 8.5 -60 25024.5
(3 s)
fill 10 -60 25000 18 -60 25008 red_carpet
fill 12 -56 25004 15 -56 25004 oak_planks
fill 10 -60 25020 18 -60 25028 red_carpet
setblock 12 -56 25024 oak_planks
item replace entity @p hotbar.0 with red_carpet 32
item replace entity @p hotbar.1 with cobblestone 64
item replace entity @p hotbar.2 with oak_planks 64
scoreboard players set @p mcarpet 0"""); b.t("#sel 1 10 -60 25000", "#sel 2 18 -56 25008", "#sel copy 10 -60 25000", "#sel paste 10 -60 25020"); d = b.wait("Done building", 120); n, same = b.score("mcarpet"), b.passed("blocks 10 -60 25000 18 -56 25008 10 -60 25020 all")
    b.check("10.15", c15.__doc__, bool(d and n <= 6 and same), f"done {bool(d)}, {n} carpets broken, the same {same}", "done, at most 6, the same")


def c16(b):
    "Clearing an area with a pond in it"
    b.clean(); b.c("tp @p 7.5 -60 25051.5", "(3 s)", "fill 10 -61 25050 13 -61 25053 water", "item replace entity @p hotbar.0 with dirt 64", "item replace entity @p hotbar.1 with iron_shovel"); b.t("#sel 1 9 -61 25049", "#sel 2 14 -61 25054", "#sel cleararea"); d = b.wait("Done building", 120); n = b.fill("fill 9 -61 25049 14 -61 25054 glass replace air")
    b.check("10.16", c16.__doc__, bool(d) and n == 36, f"done {bool(d)}, {n} blocks of air", "done, 36")


def c17(b):
    "The rest is in the backpack"
    b.clean(); b.c("item replace entity @p hotbar.0 with red_carpet 20", "item replace entity @p inventory.10 with red_carpet 64", "tp @p 8.5 -60 25075.5", "(3 s)"); b.t("#sel 1 10 -60 25070", "#sel 2 17 -60 25077", "#sel set red_carpet"); b.wait("Pausing|I go on once", 60); time.sleep(1); words = [bool(b.said(w)) for w in ("44x", "in your inventory", "Pausing|I go on once")]  # since the hotbar cure it waits for the next stack in place of a pause
    b.t("#stop"); n = b.fill("fill 10 -60 25070 17 -60 25077 glass replace red_carpet"); b.check("10.17", c17.__doc__, n == 20 and all(words), f"{n} carpets, the three words {words}", "20, all three")


def c18(b):
    "A porch"
    b.clean(); b.c("""tp @p 11.5 -60 25116.5
(3 s)
fill 10 -60 25101 10 -59 25101 oak_log
fill 16 -60 25101 16 -59 25101 oak_log
fill 10 -58 25101 16 -58 25101 oak_log[axis=x]
fill 10 -58 25100 16 -58 25100 oak_slab[type=top]
fill 10 -58 25102 16 -58 25102 oak_stairs[facing=north,half=top]
fill 9 -60 25116 9 -54 25126 stone
item replace entity @p hotbar.0 with oak_log 64
item replace entity @p hotbar.1 with oak_slab 64
item replace entity @p hotbar.2 with oak_stairs 64
item replace entity @p hotbar.3 with cobblestone 64"""); b.t("#sel 1 10 -60 25100", "#sel 2 16 -58 25102", "#sel copy 10 -60 25100", "#sel paste 10 -60 25120"); d = b.wait("Done building", 120); same = b.passed("blocks 10 -60 25100 16 -58 25102 10 -60 25120 all")
    b.check("10.18", c18.__doc__, bool(d) and same, f"done {bool(d)}, the same {same}, 'Missing materials' {len(b.said('Missing materials'))} times", "done, the same")


def c19(b):
    "A burning furnace"
    b.clean(); b.c("tp @p 8.5 -60 25171.5", "(3 s)", "fill 10 -60 25150 14 -59 25154 cobblestone hollow", "fill 11 -60 25151 13 -59 25153 air", "setblock 11 -60 25151 furnace[facing=north]", "setblock 11 -60 25171 furnace[facing=north,lit=true]", "item replace entity @p hotbar.0 with cobblestone 64", "scoreboard players set @p mfurnace 0")
    lit = b.passed("block 11 -60 25171 furnace[lit=true]"); b.t("#sel 1 10 -60 25150", "#sel 2 14 -59 25154", "#sel copy 10 -60 25150", "#sel paste 10 -60 25170"); d = b.wait("Done building", 60); n = b.score("mfurnace")
    b.check("10.19", c19.__doc__, bool(d) and n == 0 if lit else None, f"done {bool(d)}, {n} furnaces broken, it burned before {lit}", "done, 0")


def c20(b):
    "Two commands at once, 20 tries (weak)"
    b.clean(); b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 10100.5", "(3 s)", "setblock -20 -60 10100 diamond_ore"); good, notes = 0, []
    for _ in range(20):
        b.c("tp @p 0.5 -60 10100.5", "(2 s)"); b.t("#goto 500 10100", "(1 s)"); b.g.do("chat #mine diamond_ore"); b.g.do("chat #goto 90 10100"); time.sleep(1); b.mark(); b.t("#proc", "(0.3 s)"); said = b.said("Display name:"); b.t("#stop")
        if any("Custom Goal" in l for l in said): good += 1
        else: notes.append(str(said or b.chat()[-2:]))
    b.check("10.20", c20.__doc__, good == 20, f"'Custom Goal' in {good} of 20", "20 of 20", notes)


def hover(b):
    """The jump key twice within a quarter of a second"""
    for k in ("down", "up", "down", "up"): b.g.do(f"{k} jump"); time.sleep(.06)


def c21(b):
    "Hovering in creative"
    b.clean(); good, still, notes = 0, 0, []
    for z in (10300, 10400, 10500):
        b.c("gamemode creative @p", f"tp @p 0.5 -60 {z}.5", "(3 s)")
        for _ in range(3):
            hover(b); b.c(f"tp @p 0.5 -45 {z}.5", "(2 s)"); y = b.pos()[1]
            if abs(y + 45) < .05: break
        still += abs(y + 45) < .05; b.t(f"#goto 30 -60 {z}", "(20 s)"); p = b.pos(); b.t("#stop"); good += 30 <= p[0] <= 31 and abs(p[1] + 60) < .05; notes.append(f"y {y:.1f} before, then {p}")
    b.check("10.21a", c21.__doc__, good == 3 if still == 3 else None, f"{good} of 3, he hovered before in {still} of 3", "3 of 3: X 30 to 31, Y -60", notes)
    for _ in range(4):
        b.c(END + "tp @p 300.5 80 300.5", "(5 s)"); y = b.pos()[1]
        if abs(y - 80) < .05: break
        hover(b)
    b.t("#goto 0 300", "(5 s)"); end = b.pos()[1]; b.t("#stop"); b.c(OVER + "tp @p 0.5 -60 10600.5", "gamemode survival @p", "(3 s)")
    b.check("10.21b", "Hovering over the void", abs(end - 80) < .05 if abs(y - 80) < .05 else None, f"y {y:.1f} before and {end:.1f} after", "still 80")


def c22(b):
    "disconnectOnArrival and #mine"
    b.clean(); b.c("forceload add 0 10592 63 10607", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 10600.5", "(3 s)", *(f"setblock {x} -60 10600 diamond_ore" for x in (5, 10, 15, 20, 25))); b.t("#disconnectOnArrival true", "#mine diamond_ore", "(30 s)"); on = b.g.state() is not None; n = b.fill("fill 5 -60 10600 25 -60 10600 stone replace diamond_ore") if on else None; off, t, more, said = False, None, 0, ""
    if on:
        # the list's 15 s are for the way from the last ore. But when the ores are gone #mine goes on and looks for others (exploreForBlocks), up to 170 blocks away by now. That way gets its time too, at 4 blocks a second
        b.t("#stop"); p = b.g.state()["pos"]; far = math.hypot(p[0] - 60.5, p[2] - 10600.5); more = max(0, far - 36) / 4; b.t("#goto 60 10600"); t0 = time.monotonic()
        while time.monotonic() - t0 < 15 + more and not off:
            off = b.g.state() is None; time.sleep(.1)
        t = time.monotonic() - t0 if off else None; said = f"; the #goto began at x {p[0]:.0f} z {p[2]:.0f}, {far:.0f} blocks away, so it had {15 + more:.0f} s"
    if b.g.state() is None: b.g.join()
    x = b.pos()[0]
    b.t("#stop", "#set reset all"); b.check("10.22", c22.__doc__, on and n == 0 and off and abs(x - 60.5) <= 1, f"on the server after 30 s {on}, {n} ores left, then logged off {off}, after {sec(t)}, at x {x:.1f}{said}", "on, none, then off at x 60")


def c23(b):
    "A chest is open"
    b.clean("#allowInventory true"); b.c("tp @p 0.5 -60 10700.5", "(3 s)", *(f"item replace entity @p hotbar.{n} with ender_pearl 16" for n in range(9)), "item replace entity @p inventory.0 with dirt 64", "setblock 1 -60 10701 chest", "(1 s)")
    b.g.do("look -45 40"); time.sleep(.2); b.g.do("click use"); time.sleep(2); open_ = b.g.do("screen") == "container"; b.t("#goto 0 -50 10700"); end, thrown = time.monotonic() + 5, 0
    while time.monotonic() < end: thrown += "passed" in b.c("execute if entity @e[type=ender_pearl]"); time.sleep(.05)
    still = b.g.do("screen") == "container"; b.g.do("close"); time.sleep(20); n, y = b.count("ender_pearl"), b.pos()[1]; b.t("#stop")
    b.check("10.23", c23.__doc__, None if not open_ else not thrown and n == 144 and abs(y + 50) < .1, f"the chest opened {open_} and stayed open {still}, a pearl in the air {thrown} times, {n} pearls at the end, y {y:.1f}", "never, 144, -50")


def c24(b):
    '"reset" after a setting\'s name'
    b.clean(); b.t("#maxFallHeightNoWater 5", "#maxFallHeightNoWater reset", "#prefix reset", "#goal 1 2", "(1 s)"); r = [bool(b.said(w)) for w in ("Successfully reset maxFallHeightNoWater to 3", "Successfully reset prefix to #", "Goal: GoalXZ")]
    b.check("10.24", c24.__doc__, all(r), f"the three lines {r}", "all three")
    if not r[1]: b.t("resetprefix #")


def c25(b):
    "#sel on a path"
    b.clean(); b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 10800.5", "(3 s)", "fill 0 -61 10800 2 -61 10800 dirt_path", "setblock 1 -60 10800 stone", "tp @p 0.5 -60 10800.5", "(2 s)")
    set_up = all(b.passed(f"block {x}") for x in ("0 -60 10800 air", "1 -60 10800 stone", "2 -60 10800 air", "0 -61 10800 dirt_path", "2 -61 10800 dirt_path")); b.t("#sel 1"); b.c("tp @p 2.5 -60 10800.5", "(2 s)"); b.t("#sel 2", "#sel cleararea", "(10 s)")
    n, gone = b.fill("fill 0 -61 10800 2 -61 10800 stone replace dirt_path"), b.passed("block 1 -60 10800 air"); b.check("10.25", c25.__doc__, n == 2 and gone if set_up else None, f"{n} blocks of path left, the stone is gone {gone}" + ("" if set_up else ". The path wasn't as it should be before"), "2, gone")


def c26(b):
    "Taking off after steps"
    b.walk("#elytraTermsAccepted true", "#elytraAutoJump true"); b.c("fill 0 100 26698 40 110 26702 stone", "fill 1 101 26699 40 110 26701 air", "fill 5 101 26699 25 101 26701 stone", "fill 6 102 26699 24 102 26701 stone", "fill 7 103 26699 23 103 26701 stone", "fill 8 104 26699 22 104 26701 stone"); good, notes, none = 0, [], 0
    # the list forgets the ground. The search for a jump wants to get to y 31 (GoalYLevel in ElytraProcess), and with nothing but the grass at y -61 every way down ends too low. 1.11 has its stone at y 30 for that
    b.c("fill 41 30 26698 60 30 26702 stone")
    for _ in range(5):
        b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 2.5 101 26700.5", "(3 s)"); b.mark(); k = tick(b); b.t("#goal 800 26700", "#elytra"); d = b.wait(r"Done :\)|Failed to compute a walking path", 120); bad = bool(d and "Failed" in d); d = d and not bad; none += bad; b.t("#proc", "(0.5 s)"); r = rows(b, k); off = next((x[3] for x in r if "f" in x[10]), None)
        good += bool(d); notes.append(f"done {bool(d)}, takes off at {off and tuple(round(v, 1) for v in off)} (the open end is at x 41)" + ("" if d else f", at x {max(x[3][0] for x in r):.0f} at most, at {tuple(round(v, 1) for v in r[-1][3])}, " + " | ".join(b.chat()[-4:]))); b.t("#stop")
    b.check("10.26", c26.__doc__, good == 5 if not none else None, f"'Done :)' in {good} of 5, with stone at y 30 under the open end, which the list forgets" + (f". SET-UP WRONG: {none} times no way to the open end" if none else ""), "5 of 5", notes)


def ready(b, *more):
    b.clean("#elytraTermsAccepted true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "scoreboard players set @p rockets 0", *more)


def c27(b):
    "The server hangs in flight"
    ready(b); up = glide(b, "#goal 6000 26600", 26600); used, flew = [], 0
    for _ in range(6):
        # 10 s from one hang to the next
        time.sleep(4 if used else 10); flew += "f" in b.g.state()["flags"]; n = b.score("rockets"); b.s.freeze(5); time.sleep(1); used.append(b.score("rockets") - n)
    dead = any("d" in r[10] for r in b.g.ticks()[-1600:]); b.t("#stop", "(3 s)"); ready(b); glide(b, "#goal 800 26600", 26600); d = b.wait(r"Done :\)", 120)
    b.check("10.27", c27.__doc__, False if dead else sum(used) <= 9 and bool(d) if up and flew == 6 else None, f"{sum(used)} rockets {used}, in flight at {flew} of the 6 hangs, died {dead}; without hangs done {bool(d)}", "9 or fewer, done")


def c28(b):
    "Eating in flight"
    ready(b, "item replace entity @p hotbar.4 with golden_apple 16", "scoreboard players set @p apples 0"); up = glide(b, "#goal 6000 26600", 26600); t0 = time.monotonic(); k0 = tick(b); meals, filled = [], 0
    for i in range(10):
        time.sleep(max(0, t0 + 10 * i + 7.5 - time.monotonic())); a, s = b.score("apples"), b.g.state(); b.g.do("slot 4"); b.g.do("down use"); time.sleep(2.5); b.g.do("up use"); time.sleep(.2); meals.append((s["tick"], "f" in s["flags"], b.score("apples") - a))
        # 64 rockets don't last for the list's 100 s, and at 5 he lands. So he gets new ones, right after a meal
        if b.g.state()["rockets"] < 30: b.c("item replace entity @p hotbar.0 with firework_rocket 64"); filled += 1
    n, r, flew = b.score("apples"), b.score("rockets"), sum(m[1] for m in meals); time.sleep(1.1); rec = rows(b, k0); dead = any("d" in x[10] for x in rec); b.t("#stop"); notes, held = [], 0
    for i, (k, f, e) in enumerate(meals):
        lit = [(y[0] - k) / 20 for x, y in zip(rec, rec[1:]) if k <= y[0] <= k + 52 and y[11] < x[11]]; held += len(lit); notes.append(f"meal {i + 1}: in flight {f}, eaten {e}, rockets lit while the key was held after {' '.join(f'{x:.2f}' for x in lit) or 'none'} s (a meal takes 1.6 s, then the next one begins)")
    # one meal may fail. Two that failed in flight are a miss, whatever became of the others
    b.check("10.28", c28.__doc__, False if dead or sum(f and not e for _, f, e in meals) > 1 else n >= 9 if up and flew == 10 else None, f"{n} of 10 eaten, {r} rockets used, {held} of them while the use key was held, new ones given {filled} times, in flight at {flew} of 10, died {dead}", "9 or more", notes)


def c29(b):
    "A second nether"
    if "nknown" in (said := b.c("execute in test:second run time query gametime")): b.check("10.29a", c29.__doc__, None, f"the data pack isn't loaded: {said}"); return
    b.clean("#elytraTermsAccepted true"); b.c("gamemode creative @p", "item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "execute in test:second run tp @p 0 70 0", "(10 s)"); p = air(b, "test:second", 0, 70, 0)
    if p and p != (0, 70, 0): b.c("execute in test:second run tp @p {} {} {}".format(*p), "(1 s)")
    b.t("#goal 0 200 1500", "#elytra", "(3 s)"); no = b.said("The goal must be within bounds to use elytra flight"); b.mark(); b.t("#goal 1500 0", "#elytra", "(10 s)"); b.g.do("look -90 -60"); pic = shot(b, "10.29"); top = b.highest()
    b.t("#stop"); b.c(OVER + "tp @p 0 -60 0", "gamemode survival @p", "(3 s)"); b.check("10.29a", "A second nether: a goal above the bedrock", bool(no), f"says so {bool(no)}, from {p}", "'The goal must be within bounds to use elytra flight.'")
    b.check("10.29b", "A second nether: the path stays under the bedrock", None, f"needs eyes: picture 10.29.png {pic}. He himself was at y {top:.0f} at most", "the red path stays under the bedrock")


def bridges(b):
    """The scene of 2.6, five times, with an answer time of 100 ms. The seconds of each"""
    d, r = Slow(b.lab), []
    try:
        b.g.leave(); b.g.join(d.address); b.clean(); b.c("tp @p 0.5 -60 20302.5", "(3 s)", "fill 0 100 20300 4 100 20304 stone", "fill 25 100 20300 29 100 20304 stone")
        for _ in range(5): b.c("fill 5 100 20300 24 100 20304 air", "item replace entity @p hotbar.0 with cobblestone 64", "tp @p 1.5 101 20302.5", "(3 s)"); b.t("#goto 27 101 20302"); t = b.near(27, 101, 20302, 60); r.append(t and round(t, 1)); b.t("#stop")
        return r
    finally: b.g.leave(); d.close(); b.g.join()


def c30(b):
    "What waiting for the server costs on a bridge"
    r = b.bridges = bridges(b); mean = sum(r) / 5 if all(r) else None
    if not all(r) or not b.compare: b.check("10.30", c30.__doc__, None if all(r) else False, f"{r} s, mean {mean and round(mean, 1)}" + (", only to note without 2.6" if all(r) else ""), "at most 0.5 s above 2.6")


def c31(b):
    "Nothing taken for a refusal (nothing got worse)"
    words = {"The server puts back what I break or place here": (), "I get put back here again and again": ("10.5",)}; found, seen, stage = [], set(), "before the first"; time.sleep(1.5)
    for f in sorted(b.lab.out.glob(f"{b.name}-*.rec"), key=lambda f: int(re.search(r"-(\d+)\.rec", f.name)[1])):
        for l in open(f, encoding="utf-8", errors="replace"):
            if l.startswith("M "): stage = l.split()[2]; seen.add(stage)
            elif l.startswith("C "): found += [(stage, w) for w in words if w in l]
    bad = [x for x in found if x[0] not in words[x[1]] and x[0] != "10.27"]; b.check("10.31", c31.__doc__, not bad if len(seen) > 1 else None, f"{len(bad)} such lines where they don't belong, looked at {len(seen) - 1} checks", "the first only in 1.24 and 1.25, the second only in 10.5. In 10.27 it is only noted", [f"{s}: {w}" for s, w in found])


CHECKS = [(f"10.{i}", globals()[f"c{i}"]) for i in range(1, 32)] + [("10.12fast", c12fast)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); a.add_argument("--build", default="new"); a = a.parse_args(more)
    b = Batch(lab, a.build); b.c(LOADED, "(10 s)"); b.compare = a.build == "new" and bool(lab.jars["old"]); play(b, pick(CHECKS, a.only))
    b.clean(); b.c("forceload remove all", "worldborder get", "tick rate 20"); r = getattr(b, "bridges", None)
    if r and all(r) and b.compare:
        b.g.stop(); b.s.stop(); o = Batch(lab, "old", name="Old"); o.c("forceload add 0 20288 31 20319", "(5 s)"); q = bridges(o)
        lab.result("10.30", c30.__doc__, sum(r) / 5 <= sum(q) / 5 + .5 if all(q) else None, f"{r} s, mean {sum(r) / 5:.1f}; 2.6 in the old build {q}" + (f", mean {sum(q) / 5:.1f}" if all(q) else ""), "at most 0.5 s above 2.6")
