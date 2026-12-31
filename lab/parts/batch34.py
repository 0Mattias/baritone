"""Parts 3 and 4 of FOURTH-BATCH.md, walking and elytra, with its numbers and marks: batch34 [3,4.1,4.2,...] [--build new|old]"""
import argparse, math, re, shutil, subprocess, time
from batch import Batch, each

LOADED = {"3": ("""forceload add 0 96 15 111
forceload add 0 192 15 207
forceload add -16 304 15 383
forceload add 0 432 31 447
forceload add 418 396 441 404
forceload add 440 380 446 380
forceload add 396 88 505 111
forceload add 456 398 466 402
forceload add 470 96 481 111
forceload add 592 400 610 400
forceload add 700 700 700 700
forceload add 794 799 810 801
forceload add 4400 0 4412 3
forceload add -16 -16 15 15""", "(10 s)"), "4": ("""forceload add 0 2400 127 2415
forceload add 0 2592 95 2687
forceload add 560 -40 640 40""", "(5 s)")}
LATE, NONE, DONE = "taken too long", "No path found", r"Done :\)"


def r1(t): return None if t is None else round(t, 1)
def at(p): return tuple(round(c, 1) for c in p)
def now(b): return b.g.state()["tick"]
def since(b, tick):
    """The recorded ticks after this one. The recording is written out once a second"""
    time.sleep(1.1); return [r for r in b.g.ticks() if r[0] > tick]
def arrows(b, where): m = re.search(r"count: (\d+)", b.c(f"data get block {where} Items")); return int(m[1]) if m else 0
def on(b, block): return "passed" in b.c(f"execute at @p if block ~ ~-0.5 ~ {block}")


# ---- part 3: walking, falls, water, traps
def c3_1(b):
    "A jump past a trap plate"
    b.clean("#allowBreak false", "#allowPlace false", "#allowParkour true", "#blocksToAvoid tripwire,stone_pressure_plate")
    full = 'setblock 4405 -62 1 dispenser[facing=down]{Items:[{Slot:0b,id:"minecraft:arrow",count:64}]}'
    b.c("fill 4400 -60 0 4412 -57 3 bedrock", "fill 4400 -60 1 4412 -57 2 air", "fill 4404 -63 1 4404 -61 2 air", full, "setblock 4405 -61 1 stone", "setblock 4405 -60 1 stone_pressure_plate")
    b.c("tp @p 4405.5 -60 1.5", "(3 s)"); test = arrows(b, "4405 -62 1"); b.c("tp @p 4401.5 -60 1.5 -90 0", "(2 s)", "setblock 4405 -62 1 air", full, "(1 s)"); start = arrows(b, "4405 -62 1"); times = []
    for _ in range(5): b.c("tp @p 4401.5 -60 1.5 -90 0", "(3 s)"); b.t("#goto 4411 -60 1"); times.append(b.near(4411, -60, 1, 30)); b.t("#stop")
    n = arrows(b, "4405 -62 1"); good = sum(t is not None for t in times)
    b.check("3.1", c3_1.__doc__, None if test >= 64 or start != 64 else good == 5 and n == 64, f"{good} of 5 arrive, in {[r1(t) for t in times]} s, {n} arrows. Standing on the plate left {test}, filled up again {start}", "arrives five times, 64 arrows")


def c3_2(b):
    "Vines across a jump"
    b.clean("#allowParkour true", "#allowBreak false", "#allowPlace false"); b.c("fill 794 -51 799 800 -51 801 stone", "fill 804 -51 799 810 -51 801 stone", "fill 801 -44 799 801 -44 801 stone", *(f"fill 801 {y} 799 801 {y} 801 weeping_vines_plant" for y in range(-45, -50, -1)), "fill 801 -50 799 801 -50 801 weeping_vines", "(2 s)")
    hang = all(b.passed(f"block 801 {y} {z} weeping_vines{'' if y == -50 else '_plant'}") for y in range(-50, -44) for z in (799, 800, 801))
    def ten():
        falls, no, over = 0, 0, 0
        for _ in range(10):
            b.c("effect give @p instant_health 1 4 true", "tp @p 796.5 -50 800.5", "(3 s)"); b.mark(); b.t("#goto 807 -50 800", "(8 s)", "#stop"); p = b.pos()
            falls += p[1] < -50.1; no += bool(b.said(NONE)); over += p[0] >= 804 and abs(p[1] + 50) < .1
        return falls, no, over
    f, n, o = ten(); b.check("3.2a", c3_2.__doc__, None if not hang else f == 0 and n == 10, f"{f} falls, 'No path found' {n} of 10 times, vines hang {hang}", "0 falls, 'No path found' each time")
    b.c("fill 801 -50 799 801 -45 801 air"); f, n, o = ten(); b.check("3.2b", "The same jump without the vines", o == 10, f"{o} of 10 across, {f} falls", "10 of 10 jump across")


def c3_3(b):
    "Powder snow at head height"
    b.clean("#allowParkour true", "#allowWalkOnMagmaBlocks true", "#allowBreak false", "#allowPlace false"); b.c("fill 0 -40 370 3 -40 370 stone", "fill 6 -40 370 9 -40 370 stone", "setblock 4 -38 370 powder_snow", "tp @p 0.5 -39 370.5", "(3 s)")
    b.t("#goto 8 -39 370", "(10 s)"); p, no = b.pos(), len(b.said(NONE)); b.check("3.3", c3_3.__doc__, bool(no) and abs(p[1] + 39) < .1, f"'{NONE}' {no} times, at {at(p)}", "'No path', stays up")


def c3_4(b):
    "Diagonally up past a fire"
    b.clean("#allowDiagonalAscend true"); b.c("setblock 1 -60 201 stone", "setblock 1 -60 200 netherrack", "setblock 1 -59 200 fire", "(1 s)"); lit, good, notes = True, 0, []
    for _ in range(5):
        b.c("effect give @p instant_health 1 4 true", "tp @p 0.5 -60 200.5", "(3 s)"); lit &= b.passed("block 1 -59 200 fire"); b.t("#goto 1 -59 201"); fire, end = -999, time.monotonic() + 6
        while time.monotonic() < end: fire = max(fire, b.s.number("@p", "Fire")); time.sleep(.5)
        hp, p = b.hp(), b.pos(); b.t("#stop"); good += hp == 20 and fire <= 0; notes.append(f"health {hp}, Fire {fire:.0f} at most, at {at(p)}")
    b.check("3.4", c3_4.__doc__, None if not lit else good == 5, f"{good} of 5 unburnt, the fire burns {lit}", "20.0 and Fire never above 0, five times", notes)


def c3_5(b):
    "Digging while standing on magma"
    b.clean("#allowWalkOnMagmaBlocks true"); b.c("""fill 0 -61 320 3 -61 320 magma_block
fill -2 -60 319 8 -59 319 bedrock
fill -2 -60 321 8 -59 321 bedrock
fill -2 -60 320 -2 -59 320 bedrock
fill 4 -60 320 5 -59 320 dirt
fill 4 -61 320 5 -61 320 dirt
tp @p -0.5 -60 320.5
(3 s)""")
    first = b.hp(); b.t("#goto 8 -60 320"); t = b.near(8, -60, 320, 30); hp = b.hp()
    b.check("3.5", c3_5.__doc__, None if first != 20 else t is not None and hp == 20, f"there in {r1(t)} s, health {hp}, before the order {first}", "within 30 s, health 20.0")


def c3_6(b):
    "Diagonal steps off slabs and magma"
    b.walk("#allowDiagonalAscend true", "#allowDiagonalDescend true", "#allowWalkOnMagmaBlocks true")
    b.c("setblock 470 -50 100 oak_slab[type=bottom]", "fill 471 -49 101 471 -49 104 stone", "effect give @p slow_falling 60", "tp @p 470.5 -49.5 100.5", "(3 s)"); b.t("#goto 471 -48 104", "(10 s)"); p, no = b.pos(), len(b.said(NONE)); b.t("#stop")
    b.check("3.6a", "Diagonally up off a slab", bool(no) and abs(p[1] + 49.5) < .05, f"'{NONE}' {no} times, at {at(p)}", "'No path', after 10 s still at y -49.5")
    b.mark(); b.c("setblock 470 -50 100 stone", "tp @p 470.5 -49 100.5", "(3 s)"); b.t("#goto 471 -48 104"); t = b.near(471, -48, 104, 6); b.t("#stop")
    b.check("3.6b", "The same off a whole block (nothing got worse)", t is not None, f"{r1(t)} s", "at 471 -48 104 within 6 s")
    b.mark(); b.c("effect clear @p", "effect give @p instant_health 1 5", "fill 479 -50 100 480 -50 100 magma_block", "fill 481 -51 101 481 -51 104 stone", "(1 s)", "tp @p 480.5 -49 100.5"); b.t("#goto 481 -50 104"); t = b.near(481, -50, 104, 10); hp, p = b.hp(), b.pos()
    b.check("3.6c", "Diagonally down off magma", t is not None and hp >= 15, f"{r1(t)} s, health {hp}, at {at(p)}", "at 481 -50 104 within 10 s, health 15 or more")


def c3_7(b):
    "A torch at the feet"
    b.clean("#allowBreak false"); b.c("tp @p 700.5 -60 700.5", "(3 s)", "setblock 700 -60 700 torch", "item replace entity @p hotbar.0 with cobblestone 64"); b.t("#goto 700 -55 700", "(30 s)", "#stop"); torch, p = b.passed("block 700 -60 700 torch"), b.pos()
    b.check("3.7a", c3_7.__doc__, torch, f"torch {torch}, at {at(p)}", "the torch is still there. Higher than y -58 is wished for, not the mark")
    b.mark(); b.c("fill 698 -60 698 702 -54 702 air", "tp @p 700.5 -60 700.5", "setblock 700 -60 700 torch"); b.t("#allowBreak true", "#goto 700 -55 700"); t = b.near(700, -55, 700, 30); time.sleep(1); n = sum(b.passed(f"block 700 {y} 700 cobblestone") for y in range(-60, -55))
    b.check("3.7b", "The same with breaking allowed", t is not None and n == 5, f"up in {r1(t)} s, {n} of 5 blocks of cobblestone in the torch's column", "pillars straight up from the torch")


def c3_8(b):
    "The off hand stays out of it"
    b.clean("#allowBreak false"); b.c("""fill 600 -51 400 602 -51 400 stone
fill 606 -51 400 608 -51 400 stone
tp @p 600.5 -50 400.5
item replace entity @p hotbar.0 with cobblestone 64
item replace entity @p weapon.offhand with torch 64
summon armor_stand 603.5 -51 400.5 {NoGravity:1b,Invulnerable:1b}
(3 s)""")
    b.t("#goto 608 -50 400", "(8 s)"); st = b.g.state(); air, torches = b.passed("block 603 -51 400 air"), b.passed("items entity @p weapon.offhand torch[count=64]"); crouch = "s" in st["flags"] and 602.7 <= st["pos"][0] < 604
    b.c("kill @e[type=armor_stand]"); t0 = time.monotonic(); t = b.near(608, -50, 400, 30); time.sleep(max(0, 30 - time.monotonic() + t0)); stone = b.passed("block 603 -51 400 cobblestone")
    b.check("3.8", c3_8.__doc__, False if not (air and torches) else None if not crouch else t is not None and stone, f"603 is air {air}, 64 torches {torches}, then there in {r1(t)} s, cobblestone at 603 {stone}. Before the kill he was at {at(st['pos'])}, crouching {'s' in st['flags']}", "both tests pass, then he arrives and the last line passes too")


def c3_9(b):
    "The water in the shaft isn't ours"
    b.walk(); b.c("item replace entity @p hotbar.0 with bucket", "setblock 440 -42 380 stone", "setblock 441 -61 380 water", "tp @p 440.5 -41 380.5", "(3 s)"); b.t("#goto 446 -60 380"); t0 = time.monotonic(); t = b.near(446, -60, 380, 10); time.sleep(max(0, 10 - time.monotonic() + t0))
    water, bucket, hp = b.passed("block 441 -61 380 water"), b.passed("items entity @p hotbar.0 bucket"), b.hp()
    b.check("3.9", c3_9.__doc__, t is not None and water and bucket and hp == 20, f"there in {r1(t)} s, water {water}, empty bucket {bucket}, health {hp}", "there, both tests pass, 20.0")


def quick(b, number, what, ready, goal, high):
    """There within 5 s without giving up on a movement. The chat is read for 10 s, because the old build's line came late"""
    t0 = time.monotonic(); b.t("#goto " + " ".join(map(str, goal))); t = b.near(*goal, 10, high=high); time.sleep(max(0, 10 - time.monotonic() + t0)); late = len(b.said(LATE))
    b.check(number, what, None if not ready else t is not None and t <= 5 and not late, f"{r1(t)} s, {late} times '{LATE}', set-up right {ready}", "within 5 s, no such line")


def c3_10(b):
    "Seagrass and an empty bucket"
    b.walk(); b.c("fill 0 -52 100 2 -52 100 stone", "setblock 3 -61 100 seagrass", "item replace entity @p hotbar.3 with bucket", "tp @p 0.5 -51 100.5", "(3 s)"); quick(b, "3.10", c3_10.__doc__, b.passed("block 3 -61 100 seagrass"), (3, -61, 100), .99)


def c3_11(b):
    "Down onto repeaters"
    b.walk(); b.c("fill 458 -60 398 462 -60 402 repeater", "fill 460 -60 400 460 -58 400 stone", "tp @p 460.5 -57 400.5", "(3 s)")
    quick(b, "3.11", c3_11.__doc__, all(b.passed(f"block {x} -60 {z} repeater") for x in range(458, 463) for z in range(398, 403) if (x, z) != (460, 400)), (466, -60, 400), .6)


def c3_12(b):
    "Off a quay into deep water"
    b.walk(); b.c("fill 420 -60 396 436 -56 404 stone", "fill 424 -60 397 435 -57 403 water", "fill 424 -56 397 435 -56 403 air", "tp @p 421.5 -55 400.5", "(3 s)"); b.t("#goto 430 -57 400"); t = b.near(430, -57, 400, 20, high=.99); no = len(b.said(NONE))
    b.check("3.12", c3_12.__doc__, t is not None and not no, f"{r1(t)} s, {no} times '{NONE}'", "within 20 s, no such line")


def c3_13(b):
    "A pillar out of shallow water"
    b.walk("#allowPlace true"); b.c("fill 489 -60 89 505 -60 105 stone", "fill 490 -60 90 504 -60 104 water", "item replace entity @p hotbar.0 with dirt 64", "tp @p 497.5 -60 97.5", "(3 s)"); b.t("#goto -54")
    t = b.g.until(lambda s: s["pos"][1] >= -54.01 and "g" in s["flags"], 15); late = len(b.said(LATE)); b.check("3.13", c3_13.__doc__, t is not None and not late, f"{r1(t)} s, at y {b.pos()[1]:.1f}, {late} times '{LATE}'", "y -54 or higher within 15 s, no such line")


def c3_14(b):
    "A narrow stairwell"
    b.walk(); b.c("fill 396 -61 98 416 -45 102 stone", "fill 397 -60 100 400 -58 100 air", *(f"fill {401 + i} {i - 60} 100 {401 + i} {i - 57} 100 air" for i in range(8)), "fill 409 -52 100 413 -50 100 air", *(f"setblock {401 + i} {i - 60} 100 oak_stairs[facing=east]" for i in range(8))); good, bad = 0, []
    for x in (397.5, 397.7, 397.9, 398.1, 398.3, 398.5, 398.7, 398.9, 399.2, 399.5):
        b.c(f"tp @p {x} -60 100.5 -90 0", "(1 s)"); b.t("#goto 411 -52 100", "(10 s)"); p = b.pos(); b.t("#stop")
        if 411 <= p[0] < 412 and abs(p[1] + 52) < .1: good += 1
        else: bad.append(f"from x {x}: {at(p)}")
    b.check("3.14", c3_14.__doc__, good == 10, f"{good} of 10", "10 of 10 at x 411, y -52", bad)


def c3_15(b):
    "Soul sand, then a slab"
    b.walk(); b.c("fill 449 -61 98 461 -54 102 stone", "fill 450 -59 100 460 -56 100 air", "fill 450 -60 100 453 -60 100 soul_sand", "fill 454 -59 100 460 -59 100 oak_slab[type=bottom]", "tp @p 450.5 -59 100.5", "(3 s)"); b.t("#goto 458 -58 100"); t = b.near(458, -58.5, 100, 8, high=.1)
    b.check("3.15", c3_15.__doc__, t is not None, f"{r1(t)} s, at {at(b.pos())}, {len(b.said(LATE))} times '{LATE}'", "at x 458, y -58.5 within 8 s")


def c3_16(b):
    "Across block 0 0 0"
    b.walk(); b.c("fill -6 -1 -6 6 -1 6 stone", "tp @p -3.5 0 -3.5", "(3 s)"); b.t("#goto 4 0 4"); t = b.near(4, 0, 4, 10); b.check("3.16", c3_16.__doc__, t is not None, f"{r1(t)} s, at {at(b.pos())}", "arrives within 10 s")
    # down before the platform goes, or he falls 60 blocks
    b.t("#stop"); b.c("tp @p 8.5 -60 8.5", "(1 s)", "fill -6 -1 -6 6 -1 6 air")


def c3_17(b):
    "A jump off magma with Frost Walker"
    b.clean("#allowParkour true", "#allowWalkOnMagmaBlocks true", "#allowBreak false", "#allowPlace false"); b.c("fill 0 -40 360 3 -40 360 magma_block", "fill 7 -40 360 10 -40 360 stone", 'item replace entity @p armor.feet with iron_boots[enchantments={levels:{"minecraft:frost_walker":2}}]', "tp @p 0.5 -39 360.5", "(3 s)")
    k = now(b); b.t("#goto 9 -39 360"); t = b.near(9, -39, 360, 10); low = min(r[3][1] for r in since(b, k)); b.check("3.17", c3_17.__doc__, t is not None and low >= -39.05, f"across in {r1(t)} s, lowest y {low:.2f}, {len(b.said(NONE))} times '{NONE}'", "jumps, and doesn't fall below y -39")


def c3_18(b):
    "Keeping away from monsters, not from cows"
    b.clean("#avoidance true", "#mobAvoidanceCoefficient 5", "#mobSpawnerAvoidanceCoefficient 5"); b.c("difficulty easy")
    try:
        for part, what, ready, test, after, ok, mark in (
                ("a", "a cow", ("summon cow 4620.5 -60 1.5 {NoAI:1b}", "(1 s)"), "entity @e[type=cow]", "kill @e[type=cow]", lambda d: d < 2, "under 2"),
                ("b", "a zombie", ("summon zombie 4620.5 -60 1.5 {NoAI:1b,PersistenceRequired:1b}", "effect give @e[type=zombie] fire_resistance infinite", "(1 s)"), "entity @e[type=zombie]", "kill @e[type=zombie]", lambda d: d > 5, "over 5"),
                ("c", "a spawner", ("setblock 4620 -60 1 spawner", "tp @p 5200.5 -60 1.5", "(10 s)", "tp @p 4600.5 -60 1.5", "(10 s)"), "block 4620 -60 1 spawner", "setblock 4620 -60 1 air", lambda d: d > 10, "over 10")):
            b.mark(); b.c("tp @p 4600.5 -60 1.5", "(3 s)", *ready); there = b.passed(test); k = now(b); b.t("#goto 4640 -60 1"); t = b.near(4640, -60, 1, 60); b.t("#stop"); d = max(abs(r[3][2] - 1.5) for r in since(b, k)); b.c(after)
            b.check("3.18" + part, f"Past {what}", None if not there else t is not None and ok(d), f"{d:.1f} blocks off the straight line at most, there in {r1(t)} s, {what} is there {there}", mark)
    finally: b.c("difficulty peaceful", "setblock 4620 -60 1 air")


def c3_19(b):
    "A very short path history"
    b.clean("#maxPathHistoryLength 3"); b.c("tp @p 0.5 -60 700.5", "(3 s)"); b.t("#goto 40 -60 700"); t = b.near(40, -60, 700, 30); b.check("3.19", c3_19.__doc__, t is not None, f"{r1(t)} s", "gets there within 30 s. The old build's game crashes")


def c3_20(b):
    "A new goal while it walks or searches (nothing got worse)"
    b.clean("#slowPathTimeDelayMS 20", "#slowPathTimeoutMS 3000", "#slowPath true"); b.c("tp @p 0.5 -60 160.5", "(3 s)"); k = now(b); b.t("#goto 3000 160", "(1 s)", "#slowPath false", "#goto -30 160"); t = b.near(-30, -60, 160, 25); b.t("#stop"); x = max(r[3][0] for r in since(b, k))
    b.check("3.20a", "A new goal while the first search runs (nothing got worse)", t is not None and x <= 9, f"x {x:.1f} at most, x -30 after {r1(t)} s", "never above 9, and there within 25 s"); b.t("#set reset slowPathTimeDelayMS", "#set reset slowPathTimeoutMS")
    b.t("#sprintJumping true"); good, notes = 0, []
    for i in range(8):
        b.c("tp @p 0.5 -60 160.5", "(3 s)"); t0 = time.monotonic(); b.t("#goto 3000 160"); time.sleep(max(0, t0 + 1 + .05 * i - time.monotonic())); st = b.g.state(); b.t("#goto -10 160"); t = b.near(-10, -60, 160, 25); b.t("#stop"); more = max(r[3][0] for r in since(b, st["tick"])) - st["pos"][0]
        good += t is not None and more <= 8; notes.append(f"after {1 + .05 * i:.2f} s at x {st['pos'][0]:.1f}, {'on the ground' if 'g' in st['flags'] else 'in the air'}: {more:.1f} further, x -10 after {r1(t)} s")
    b.t("#sprintJumping false"); b.check("3.20b", "A new goal in the middle of a jump (nothing got worse)", good == 8, f"{good} of 8", "8 of 8 at most 8 further, and x -10 is reached", notes)
    b.t("#failureTimeoutMS 5000"); times = []
    for _ in range(4): b.c("tp @p 0.5 -60 160.5", "(3 s)"); b.t("#goto ~ ~40 ~", "(1 s)", "#goto ~30 ~"); times.append(b.near(30, -60, 160, 20)); b.t("#stop")
    good = sum(t is not None for t in times); b.check("3.20c", "A new goal after a search that fails (nothing got worse)", good == 4, f"{good} of 4, in {[r1(t) for t in times]} s", "4 of 4 at x 30 within 20 s")


def c3_21(b):
    "No way out of a hole (nothing got worse)"
    b.walk(); b.c("tp @p 60.5 -60 100.5", "(3 s)"); b.mark()
    for _ in range(30): t0 = time.monotonic(); b.t("#goto ~ ~40 ~"); time.sleep(max(0, 1 - time.monotonic() + t0))
    time.sleep(3); n, no = len(b.said("Starting to search for path")), len(b.said(NONE + r" =\(")); b.check("3.21", c3_21.__doc__, n == 30 and no == 30, f"{n} times 'Starting to search for path', {no} times 'No path found =('", "exactly 30 and 30")


def c3_22(b):
    "Two selections with half a world between them"
    b.clean(); b.c("tp @p 8.5 -60 2150.5", "(3 s)"); b.t("#sel 1 10 -60 2160", "#sel 2 14 -60 2164", "#sel 1 3010 0 5160", "#sel 2 3014 0 5164"); k = now(b); b.t("#sel cleararea", "(5 s)"); e = now(b); b.t("#stop", "#sel clear"); gap = max(r[2] for r in since(b, k) if r[0] <= e)
    b.check("3.22", c3_22.__doc__, gap < 250, f"{gap:.0f} ms between two ticks at most", "under 250 ms")


def c3_23(b):
    "The map is saved every ten minutes (nothing got worse)"
    clock = lambda m: int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]); stamp = r"(?m)^.{0,10}?(\d\d):(\d\d):(\d\d)\b.*"
    joined = clock([*re.finditer(stamp + re.escape(b.name) + " joined the game", b.s.log.since(0))][-1]); age = lambda: (clock(time.strftime("0:%H:%M:%S").split(":")) - joined) % 86400
    if age() < 645: time.sleep(max(0, 300 - age())); b.t("#goto ~10 ~", "(10 s)", "#stop"); time.sleep(max(0, 650 - age()))
    saves = [(clock(m) - joined) % 86400 for m in re.finditer(stamp + "World save took", b.g.log.since(0))]; near = [any(abs(s - want) <= 15 for s in saves) for want in (30, 630)]
    b.check("3.23", c3_23.__doc__, all(near), f"'World save took' {saves} s after joining", "at about 30 s and 630 s (within 15 s)")


def c3_24(b):
    "What the careful step costs"
    b.walk(); b.c("fill 0 -46 440 2 -46 440 stone", "setblock 3 -47 440 stone", "setblock 4 -48 440 stone", "fill 5 -49 440 30 -49 440 stone"); times = []
    for _ in range(5):
        b.c("tp @p 0.5 -45 440.5 -90 0", "(3 s)"); b.mark(); k = now(b); b.t("#goto 30 -48 440"); b.g.until(lambda q: q["pos"][0] >= 30, 30); time.sleep(.3); b.t("#stop"); rows = since(b, k)
        sent = [int(l.split()[1]) for l in open(b.g.rec, encoding="utf-8", errors="replace") if l.startswith("S ") and "#goto 30 -48 440" in l]; done = [r[0] for r in rows if r[3][0] >= 30]; times.append(done[0] - sent[-1] if done else None)
    ok = sorted(t for t in times if t is not None); b.check("3.24", c3_24.__doc__, None, f"{times} ticks, the middle one {ok[len(ok) // 2] if len(ok) == 5 else None}. Part 2 isn't in this run, so these are only noted. --build old gives the times to compare with", "the middle time at most 2 ticks over the old build's")


# ---- part 4: elytra
def takeoff(b, goal):
    """'Take off' as 1.9 means it: he falls and glides within 3 s"""
    b.t(goal); b.c("tp @p 0.5 100 2600.5"); b.t("#elytra"); return b.g.until(lambda s: "f" in s["flags"], 3) is not None


def flight(b, limit=90, goal="600 0", start="450 60 0 -90 0"):
    """One flight of 4.1. Whether he opened the elytra, whether he says that he's done, where he is, his health, whether he stands"""
    b.c("clear @p", "item replace entity @p armor.chest with elytra", "give @p firework_rocket 640", "effect give @p instant_health 1 10"); b.mark(); b.t(f"#goal {goal}"); b.c(f"tp @p {start}", "(1 s)"); b.t("#elytra")
    up = b.g.until(lambda s: "f" in s["flags"], 4) is not None; done = up and b.wait(DONE, limit) is not None; r = up, done, b.pos(), b.hp(), "g" in b.g.state()["flags"]; b.lab.say(f"FLIGHT to {goal}: glides {up}, done {done}, at {at(r[2])}, health {r[3]}, stands {r[4]}"); return r


def c4_1(b):
    "Landing beside a fire"
    b.clean("#elytraTermsAccepted true"); b.c("fill 570 -61 -30 630 -61 30 magma_block", "fill 599 -61 -1 601 -61 1 netherrack", "fill 607 -61 -1 609 -61 1 netherrack", "setblock 601 -60 0 fire"); good, ready, notes = 0, True, []
    for _ in range(3): lit = b.passed("block 601 -60 0 fire"); up, done, p, hp, stands = flight(b); b.t("#stop"); ready &= lit and up; good += done and stands and hp >= 20 and math.hypot(p[0] - 600, p[2]) <= 45 and abs(p[1] + 60) < 1; notes.append(f"fire {lit}, glides {up}, done {done}, at {at(p)}, stands {stands}, health {hp}")
    b.check("4.1", c4_1.__doc__, None if not ready else good == 3, f"{good} of 3", "all 3 land unhurt, at most 45 off: since group 20 he goes round the magma where he can", notes)


def c4_2(b):
    "A worn elytra"
    b.clean("#elytraTermsAccepted true", "#elytraMinimumDurability 1"); b.c("item replace entity @p armor.chest with elytra[damage=420]", "item replace entity @p inventory.10 with elytra", "item replace entity @p hotbar.0 with firework_rocket 64"); up = takeoff(b, "#goal 800 2600"); done = b.wait(DONE, 120); p = b.pos(); far = math.hypot(p[0] - 800, p[2] - 2600)
    damage = lambda slot: b.s.number("@p", f'Inventory[{{Slot:{slot}b}}].components."minecraft:damage"'); chest = damage(102) if b.passed("items entity @p armor.chest elytra") else None; chest = 0 if chest != chest else chest  # one without damage has no such line
    old = [s for s in (19, *range(9)) if damage(s) == 430]
    b.check("4.2", c4_2.__doc__, None if not up else bool(done and far <= 150 and chest is not None and chest < 60 and old), f"done {bool(done)}, {far:.0f} from the goal, {chest} damage on the chest, 430 in slot {old}", "done within 150 blocks, under 60 on the chest, 430 in slot 19 or the hotbar", [b.c("data get entity @p Inventory")[:600]])


def c4_3(b):
    "The first search fails, then he gets out"
    # elytraFindWayOut is on by default since JOINED-TEST, whose part 7 says to turn it off where this list doesn't name it
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraAutoJump false", "#elytraFindWayOut false"); b.c("effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]", "fill 103 99 2403 108 104 2408 stone hollow"); good, ready, notes = 0, True, []
    for _ in range(3):
        b.c("item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 106.0 100 2406.0", "(3 s)"); b.t("#goal 3000 2408", "#elytra", "(3 s)"); b.mark(); b.t("#elytra", "(2 s)"); failed = bool(b.said("Failed to compute path to destination")); b.mark(); t0 = time.monotonic(); b.c("tp @p 106.0 220 2406.0")
        path = bool(b.wait("Computed (path|segment)", 3)); time.sleep(max(0, 10 - time.monotonic() + t0)); p, glides, n = b.pos(), "f" in b.g.state()["flags"], b.count("firework_rocket"); b.t("#stop"); ready &= failed; good += path and glides and p[1] > 120 and n < 64; notes.append(f"the search failed first {failed}, a path within 3 s {path}, at {at(p)}, glides {glides}, {n} rockets left")
    b.c("fill 103 99 2403 108 104 2408 air"); b.check("4.3", c4_3.__doc__, None if not ready else good == 3, f"{good} of 3", "3 of 3: a path within 3 s, glides above y 120, at least 1 rocket gone", notes)


def c4_4(b):
    "Other commands after a flight that ended early"
    time.sleep(6)  # whoever still falls from 4.3 is down by then
    b.clean("#elytraTermsAccepted true"); b.c("spawnpoint @p 0 -60 2700", "item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 0.5 -60 2600.5", "(3 s)")
    b.t("#goal 3000 2600", "#elytra", "(3 s)", "#goto 20 2600", "(15 s)"); p = b.pos(); b.check("4.4a", "#goto after #elytra on the ground", abs(math.floor(p[0]) - 20) <= 1 and abs(math.floor(p[2]) - 2600) <= 1, f"at {at(p)}", "at 20 2600 (1 block)")
    b.mark(); b.t("#goal 3000 2600", "#elytra", "(3 s)", "#mine 5 grass_block", "(60 s)"); n = b.count("dirt"); b.check("4.4b", "#mine after #elytra on the ground", n >= 5, f"{n} dirt", "5 or more")
    b.t("#stop"); b.mark(); up = takeoff(b, "#goal 3000 2600"); b.c("(3 s)", "kill @p", "(5 s)"); p = b.pos(); b.t("#goto ~10 ~", "(15 s)"); q = b.pos()
    b.check("4.4c", "#goto after a death in flight", None if not up else abs(math.floor(q[0]) - math.floor(p[0]) - 10) <= 1 and abs(q[2] - p[2]) <= 1.5, f"from {at(p)} to {at(q)}, glided before {up}", "10 blocks from where he respawned")
    # "tp @p ~ 100 ~" on a console counts from the world's spawn, not from the player
    b.t("#stop"); b.mark(); b.t("#goal 3000 2600", "#elytra", "(10 s)"); b.c("execute at @p run tp @p ~ 100 ~"); t = b.g.until(lambda s: "f" in s["flags"], 3); b.check("4.4d", "Lifted up after #elytra on the ground (nothing got worse)", t is not None, f"glides after {r1(t)} s", "within 3 s")


def c4_5(b):
    "Logging off in an emergency landing"
    b.clean("#elytraTermsAccepted true", "#disconnectOnArrival true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 8"); m = b.marked; up = takeoff(b, "#goal 6000 2600"); t0 = time.monotonic(); out = False
    while time.monotonic() - t0 < 120 and not out: out = b.g.do("state") == "none"; time.sleep(.2)
    t = time.monotonic() - t0; done = b.g.wait(DONE, 1, m)
    if not out: b.g.do("leave")
    time.sleep(2); b.g.do("leave"); b.g.join(); y = b.pos()[1]
    b.check("4.5", c4_5.__doc__, None if not up else bool(out and done and -60.1 <= y <= -59.9), f"logged off {out} after {t:.0f} s, done before it {bool(done)}, y {y:.2f}", "'Done :)' before he logs off, y between -60.1 and -59.9")


def floors(b, number, what, times, blocks, old=""):
    good, ready, notes = 0, True, []
    for _ in range(times): up, done, p, hp, stands = flight(b); ground = [x for x in blocks if on(b, x)]; far = math.hypot(p[0] - 600, p[2]); b.t("#stop"); ready &= up; good += bool(done and stands and ground and far <= 5); notes.append(f"glides {up}, done {done}, at {at(p)}, {far:.1f} from 600 0, stands on {ground or 'something else'}, health {hp}")
    b.check(number, what, None if not ready else good == times, f"{good} of {times}", f"done, standing on {' or '.join(blocks)} at most 5 blocks from 600 0", notes)


def c4_6(b):
    "The floor of a crimson forest, and refused spots"
    b.clean("#elytraTermsAccepted true"); b.c("fill 570 -61 -30 630 -61 30 crimson_nylium", "fill 598 -60 -2 610 -60 2 air"); floors(b, "4.6a", c4_6.__doc__, 2, ["crimson_nylium"]); floors(b, "4.6b", "The third flight in the same session (nothing got worse)", 1, ["crimson_nylium"])


BASALT = "fill 570 -61 -30 630 -61 30 basalt", "fill 570 -61 -30 600 -61 30 blackstone"


def c4_7(b):
    "The floor of a basalt delta"
    b.clean("#elytraTermsAccepted true"); b.c(*BASALT); floors(b, "4.7", c4_7.__doc__, 2, ["basalt", "blackstone"]); b.c("fill 570 -61 -30 630 -61 30 grass_block")


def c4_8(b):
    "A path that starts in the ground"
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraAutoJump false"); b.c("effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]", "item replace entity @p hotbar.0 with firework_rocket 64", "fill 96 66 2400 111 66 2415 stone", "tp @p 104.5 67 2408.5", "(3 s)")
    def once(): b.mark(); b.t("#goal 400 2408", "#elytra", "(5 s)"); n = len(b.said("Recalculated segment since the nearest path point was in a block")); b.t("#stop", "(2 s)"); return n
    n = [once() for _ in range(5)]; b.c("fill 96 66 2400 111 66 2415 air", "fill 96 65 2400 111 65 2415 stone", "tp @p 104.5 66 2408.5", "(3 s)"); low = once(); b.c("fill 96 65 2400 111 66 2415 air"); good = sum(x > 0 for x in n)
    # 0 times is the set-up's fault if the red line starts at the feet, which nobody sees here
    b.check("4.8", c4_8.__doc__, None if good == 0 and low == 0 else good >= 4 and max(n) <= 2 and low == 0, f"the line came {n} times, from y 66 {low} times" + (". Never at all: the chunks may have been there before the search, and only the red line would tell" if good == 0 else ""), "in at least 4 of 5, at most twice in one. From y 66 never")


def c4_9(b):
    "A goal straight above"
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true"); good, notes = 0, []
    for _ in range(3):
        b.c("effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]", "item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 100000.5 -60 -49999.5", "(5 s)"); b.t("#goal ~ 400 ~", "#elytra", "(2 s)"); b.c("tp @p 100000.5 150 -49999.5", "(15 s)"); p, st = b.pos(), b.g.state(); b.t("#stop")
        far = math.hypot(p[0] - 100000, p[2] + 50000); good += far <= 100; notes.append(f"{far:.0f} blocks off, at y {p[1]:.0f}, glides {'f' in st['flags']}, {st['rockets']} rockets left")
    b.check("4.9", c4_9.__doc__, good == 3, f"{good} of 3", "3 of 3 within 100 blocks of x 100000, z -50000", notes)


def c4_10(b):
    "Nowhere to land"
    # elytraFindWayOut off: see 4.3
    b.clean("#elytraTermsAccepted true", "#elytraFindWayOut false"); b.c("forceload add 400 14808 527 15191", "forceload add 528 14808 655 15191", "forceload add 656 14808 783 15191", "(10 s)")
    glass = [b.fill(f"fill {x} -61 {z} {x + 127} -61 {z + 191} magma_block") for x in (400, 528, 656) for z in (14808, 15000)]; b.c("item replace entity @p armor.chest with elytra", "give @p firework_rocket 640"); b.mark(); b.t("#goal 592 15000"); b.c("tp @p 560 110 15000 -90 0", "(1 s)"); k = now(b); b.t("#elytra")
    looking, jcmd = b.wait("searching for safe landing spot", 60), shutil.which("jcmd"); n = seen = 0
    if looking and jcmd:
        time.sleep(10); t0 = time.monotonic()
        for i in range(60):
            time.sleep(max(0, t0 + i / 2 - time.monotonic())); said = subprocess.run([jcmd, str(b.g.p.pid), "Thread.print"], capture_output=True, text=True, timeout=60).stdout; m = re.search(r'(?ms)^"Render thread".*?(?=^\s*$)', said)
            if m: seen += 1; n += "findSafeLandingSpot" in m[0]
    e = now(b); b.t("#stop"); landed = sum("g" in r[10] for r in since(b, k) if r[0] <= e) > 0 or bool(b.said(DONE))
    ok = None if None in glass or not looking or seen < 60 and not landed else n <= 9 and not landed
    b.check("4.10", c4_10.__doc__, ok, f"in {n} of {seen} looks, landed {landed}, searching {bool(looking)}, jcmd {bool(jcmd)}, {sum(g or 0 for g in glass)} blocks of magma", "at most 9 of 60, nothing lands", ["needs the unoptimized jar, which is what the lab builds"])


def c4_11(b):
    "Two #elytra during a take-off (weak)"
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraAutoJump true"); b.c("fill 0 30 2400 80 30 2414 stone", "fill 16 60 2400 60 60 2414 stone", "effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]"); m, good, notes = b.g.log.size(), 0, []; glides = lambda s: "f" in s["flags"]
    for i in range(1, 21):
        b.c("item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 18.5 61 2407.5", "(2 s)"); b.mark(); b.t("#goal 300 2407"); t0 = time.monotonic(); b.t("#elytra"); t = b.g.until(glides, t0 + i / 10 - time.monotonic(), .02)
        if t is None: b.t("#elytra"); t = b.g.until(glides, 30)
        else: notes.append(f"try {i}: he glided before the second #elytra")
        if t is None: p = b.g.state(); b.t("#proc", "(0.3 s)"); notes.append(f"try {i}: at {at(p['pos'])}, speed {math.hypot(p['vel'][0], p['vel'][2]):.2f}, 'Walking to takeoff' {bool(b.said('Walking to takeoff'))}")
        b.t("#stop"); good += t is not None
    bad = [l[:200] for l in b.g.log.since(m).split("\n") if "Exception" in l]; b.check("4.11", c4_11.__doc__, good == 20 and not bad, f"{good} of 20 glide within 30 s, {len(bad)} lines with 'Exception'", "20 of 20, none", [*notes, *bad[:5]])


WHERE = {"NullPointerException": "ElytraBehavior", "ArrayIndexOutOfBoundsException": "NetherPathfinderContext", "IndexOutOfBoundsException": "onRenderPass"}


def errors(b, number, what):
    """All logs of this run's game. Each of the three exceptions counts if its trace names the place"""
    logs = [f.read_text(errors="replace") for f in sorted(b.lab.out.glob(f"{b.name}-*.log"))]; bad = [f"{m[1]} out of {WHERE[m[1]]}: {m[2].split(chr(10))[0].strip()[-150:]}" for t in logs for m in re.finditer(r"(NullPointerException|ArrayIndexOutOfBoundsException|IndexOutOfBoundsException)[^\n]*\n((?:[^\n]*\tat [^\n]*\n)+)", t) if WHERE[m[1]] in m[2]]
    b.check(number, what, not bad, f"{len(bad)} of these, {sum(len(re.findall('Exception', t)) for t in logs)} times the word 'Exception' in {len(logs)} logs", "none", bad[:5])


def c4_12(b):
    "No errors in the log (nothing got worse)"
    # the line is only drawn, and can only go wrong, while the game draws at all
    b.clean("#elytraTermsAccepted true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64"); up = takeoff(b, "#goal 3000 2600"); b.g.do("render on"); time.sleep(10); b.g.do("shot batch34-4.12.png"); time.sleep(3); b.g.do("render off"); b.t("#stop"); shot = b.g.dir / "screenshots/batch34-4.12.png"
    if shot.exists(): shutil.copy(shot, b.lab.out)
    errors(b, "4.12a", c4_12.__doc__)
    b.check("4.12b", "The light blue line ahead of him in flight", None, f"needs eyes: batch34-4.12.png lies beside the logs {shot.exists()}, drawn for 13 s of a flight, he glided {up}", "still drawn ahead of him")
    # the part "only if there's time". The lava is put there about every tick, as fast as the console answers
    b.clean("#elytraTermsAccepted true"); b.c(*BASALT, "effect give @p fire_resistance infinite"); good, notes = 0, []
    for _ in range(5):
        b.c("clear @p", "item replace entity @p armor.chest with elytra", "give @p firework_rocket 640", "effect give @p instant_health 1 10"); b.mark(); b.t("#goal 600 0"); b.c("tp @p 450 60 0 -90 0", "(1 s)"); b.t("#elytra"); spots = []
        if b.wait("searching for safe landing spot", 90):
            end = time.monotonic() + 60
            while time.monotonic() < end and not b.said("Found potential landing spot"): b.c("execute at @p run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 lava replace air"); spots.append(b.pos()); time.sleep(.02)
            b.wait(DONE, 30)
        good += bool(spots); notes.append(f"lava {len(spots)} times, found a spot {bool(b.said('Found potential landing spot'))}, done {bool(b.said(DONE))}"); b.t("#stop")
        for x, y, z in {tuple(math.floor(c / 4) * 4 for c in p) for p in spots}: b.c(f"fill {x - 5} {max(y - 5, -60)} {z - 5} {x + 9} {max(y + 9, -60)} {z + 9} air replace lava")
    time.sleep(10); b.c("fill 570 -61 -30 630 -61 30 grass_block"); b.check("4.12c", "Lava around him while he looks for a place to land", True if good == 5 else None, f"no crash, lava in {good} of 5 flights", "5 of 5 without a crash", notes)


def c4_13(b):
    "The elytra and the world border"
    b.clean("#elytraTermsAccepted true"); goods = "item replace entity @p armor.chest with elytra", "give @p firework_rocket 640"
    try:
        b.c("forceload add 380 12000 520 12000", "tp @p 480 -60 11850", "(3 s)", "worldborder center 0.0 12000.0", "worldborder set 1000"); wall = b.fill("fill 380 -60 12000 520 60 12000 stone"), b.fill("fill 380 61 12000 520 195 12000 stone"); b.c(*goods); k = now(b)
        b.t("#goal 700 12000", "#elytra", "(5 s)"); said = len(b.said("The goal is outside the world border")); flew = any("f" in r[10] for r in since(b, k)); b.t("#stop"); b.check("4.13a", "A goal outside the world border", bool(said) and not flew, f"said it {said} times, flew {flew}", "says so, no flight")
        good, ready, notes = 0, None not in wall, []
        for _ in range(3):
            k = now(b); up, done, p, hp, stands = flight(b, 120, "480 12150", "480 60 11850 0 0"); b.t("#stop"); far = math.hypot(p[0] - 480, p[2] - 12150); low = min(r[7] for r in since(b, k)[40:]); ready &= up; good += stands and far <= 40 and hp == 20; notes.append(f"glides {up}, done {done}, {far:.0f} from the goal, stands {stands}, health {hp}, lowest on the way {low}")
        b.check("4.13b", c4_13.__doc__, None if not ready else good == 3, f"{good} of 3", "all 3 land within 40 blocks of the goal with 20 health", notes)
    finally: b.c("worldborder center 0.0 0.0", "worldborder set 59999968")
    errors(b, "4.12d", "No errors in the log, 4.13 too")


CHECKS = [(f"{part}.{i}", globals()[f"c{part}_{i}"]) for part, n in ((3, 24), (4, 13)) for i in range(1, n + 1)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="*"); a.add_argument("--build", default="new"); a = a.parse_args(more); only = [x for w in a.only for x in w.split(",") if x]; crashed = False
    b = Batch(lab, a.build)
    for part in "34":
        checks = [c for c in CHECKS if c[0].startswith(part + ".") and (not only or part in only or c[0] in only)]
        if not checks: continue
        b.c(*LOADED[part])
        for c in checks:
            try: each(b, [c])
            except OSError as e:
                # a crash: on with the next check in a new game. The same again: stop
                lab.result(c[0], c[1].__doc__, False, f"the game went away: {type(e).__name__} {e}"); b.g.stop()
                if crashed or b.s.p.poll() is not None: raise
                crashed = True; b.g.start().join()
        b.clean(); b.c("forceload remove all")
