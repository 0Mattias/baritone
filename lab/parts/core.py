"""Part 1 of FOURTH-BATCH.md, the core of the bug hunt, with its numbers and marks: core [1.1,1.2,...] [--build new|old]"""
import argparse, math, re, subprocess, sys, time
from batch import Batch, Slow, each

LOADED = """forceload add 0 400 31 447
forceload add 96 96 111 111
forceload add 396 396 407 405
forceload add 428 96 438 104
forceload add 515 98 521 102
forceload add 4000 -4 4042 6
forceload add 4200 -3 4212 5
forceload add 4300 0 4308 2
forceload add 4496 0 4511 15
forceload add 0 2400 80 2414
forceload add 0 2592 95 2687
forceload add 0 1690 15 1711
forceload add 0 3000 31 3015
forceload add 0 3100 31 3101
forceload add 0 40 15 47
forceload add 0 3696 31 3759
forceload add 0 20000 15 20015
forceload add 0 25200 31 25231
forceload add 0 26590 31 26610
execute in minecraft:overworld run forceload add 288 -16 352 16
execute in minecraft:the_nether run forceload add 288 -16 352 16"""


def c1(b):
    "The last step down before a drop"
    b.walk(); b.c("""fill 0 -51 400 3 -51 400 stone
setblock 4 -52 400 stone
setblock 5 -53 400 stone
fill 0 -46 420 2 -46 420 stone
setblock 3 -47 420 stone
setblock 4 -48 420 stone
setblock 5 -49 420 stone
setblock 6 -50 420 stone
setblock 7 -51 420 stone
fill 7 -51 421 13 -51 421 stone""")
    for part, y, z, goal, wait, test in (("a", -50, 400.5, "5 -52 400", 6, lambda p: abs(p[1] + 52) < .01 and 5 <= p[0] < 6), ("b", -45, 420.5, "13 -50 421", 8, lambda p: abs(p[1] + 50) < .01 and 13 <= p[0] < 14)):
        good, bad = 0, []
        for x in (.3, .4, .5, .6, .7):
            for _ in range(2):
                b.c("effect give @p instant_health 1 5", f"tp @p {x} {y} {z} -90 0", "(3 s)"); b.t(f"#goto {goal}", f"({wait} s)"); p = b.pos(); b.t("#stop")
                if test(p): good += 1
                else: bad.append(f"from x {x}: {p}")
        b.check("1.1" + part, "The last step down before a drop", good == 10, f"{good} of 10", "10 of 10", bad)


def c2(b):
    "The water bucket while the player looks around"
    b.walk(); b.c("""setblock 100 -42 100 stone
fill 97 -60 97 103 -58 103 air
fill 97 -61 97 103 -61 103 stone
item replace entity @p hotbar.0 with water_bucket""")
    good, notes = 0, []
    for _ in range(3):
        b.c("effect give @p instant_health 1 4 true", "tp @p 100.5 -41 100.5 -90 0", "(3 s)"); b.t("#blockFreeLook true", "#goto 106 -60 100")
        t = b.near(106, -60, 100, 20); hp = b.hp(); has = "passed" in b.c("execute if items entity @p hotbar.0 water_bucket"); b.t("#stop")
        good += t is not None and hp == 20 and has; notes.append(f"{t and round(t, 1)} s, health {hp}, bucket {has}")
    b.check("1.2", c2.__doc__, good == 3, f"{good} of 3", "3 of 3", notes)


STARTS = [(396.5, 396.5), (396.5, 400.5), (396.5, 404.5), (399.5, 396.5), (399.5, 404.5), (402.5, 396.5), (402.5, 400.5), (402.5, 404.5), (405.5, 396.5), (405.5, 404.5)]


def ice(b, times=1):
    b.walk(); b.c("""fill 396 -42 396 405 -42 405 packed_ice
fill 406 -50 399 407 -50 401 stone
setblock 406 -50 400 air
setblock 406 -61 400 water""")
    good, notes = 0, []
    for k in range(times):
        for i, (x, z) in enumerate(STARTS):
            b.c("effect give @p instant_health 1 4 true", f"tp @p {x} -41 {z}", "(3 s)"); b.t("#goto 406 -61 400", "(15 s)"); hp = b.hp(); st = b.g.state(); b.t("#stop")
            if hp == 20 and "w" in st["flags"]: good += 1
            else: notes.append(f"start {i + 1}: health {hp}, at {tuple(round(c, 1) for c in st['pos'])}, {'in the water' if 'w' in st['flags'] else 'dry'}")
    return good, notes


def c3(b):
    "Off the ice into a pool"
    good, notes = ice(b); b.check("1.3", c3.__doc__, good == 10, f"{good} of 10", "10 of 10 (the Mac had 6 of 10 at f851166a, misses from starts 2, 6, 7 and 8)", notes)


def c4(b):
    "Down from a scaffolding tower"
    b.walk(); b.c("fill 4300 -60 1 4300 -53 1 scaffolding[distance=0]", "tp @p 4300.5 -52 1.5 -90 0", "(3 s)"); y = b.pos()[1]
    b.t("#goto 4308 -60 1"); t = b.near(4308, -60, 1, 30); b.t("#stop"); hp = b.hp()
    b.c("fill 4303 -60 0 4306 -53 2 stone", "item replace entity @p hotbar.0 with dirt 64", "tp @p 4300.5 -52 1.5 -90 0", "(3 s)"); b.t("#allowPlace true", "#goto 4305 -52 1"); t2 = b.near(4305, -52, 1, 30); hp2 = b.hp()
    n = b.fill("fill 4300 -60 1 4300 -53 1 air replace scaffolding")
    b.check("1.4", c4.__doc__, None if abs(y + 52) > .1 else bool(t and hp == 20 and t2 and hp2 == 20 and n == 8), f"down in {t and round(t, 1)} s with {hp}, across in {t2 and round(t2, 1)} s with {hp2}, {n} scaffolding left", "both arrive unhurt, 8 left")


def c5(b):
    "A tripwire trap"
    b.clean("#allowPlace false")
    scene = """fill 4200 -60 -3 4212 -57 5 stone
fill 4200 -60 1 4212 -59 1 air
setblock 4206 -60 0 tripwire_hook[facing=south,attached=true]
setblock 4206 -60 2 tripwire_hook[facing=north,attached=true]
setblock 4206 -60 1 tripwire[north=true,south=true,attached=true]
setblock 4206 -60 -2 dispenser[facing=up]{Items:[{Slot:0b,id:"minecraft:arrow",count:64}]}"""
    arrows = lambda: int((re.search(r"count: (\d+)", b.c("data get block 4206 -60 -2 Items")) or [0, 0])[1])
    b.c(scene, "(1 s)", "setblock 4206 -60 1 air", "(1 s)"); test = arrows(); b.c("kill @e[type=arrow]", scene, "(1 s)"); full = arrows()
    b.c("item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 4201.5 -60 1.5 -90 0", "(3 s)"); b.t("#goto 4211 -60 1"); t = b.near(4211, -60, 1, 90)
    n, wire = arrows(), b.passed("block 4206 -60 1 tripwire")
    b.check("1.5", c5.__doc__, None if (test, full) != (63, 64) else bool(t and n == 64 and wire), f"arrives in {t and round(t, 1)} s, {n} arrows, wire {wire}" + ("" if (test, full) == (63, 64) else f". The trap itself gave {test} and {full}"), "arrives, 64 arrows, the wire is whole")


def c6(b):
    "A candle in a low corridor, and sculk shriekers"
    b.clean("#allowPlace false"); b.c("""fill 4000 -60 0 4012 -57 2 stone
fill 4000 -60 1 4012 -59 1 air
setblock 4006 -60 1 candle
fill 4030 -60 -4 4042 -57 6 stone
fill 4030 -60 -2 4042 -57 4 air
fill 4036 -60 -2 4036 -60 2 sculk_shrieker
item replace entity @p hotbar.0 with iron_pickaxe
tp @p 4001.5 -60 1.5 -90 0
(3 s)""")
    b.t("#goto 4011 -60 1"); t = b.near(4011, -60, 1, 30); b.t("#stop"); b.c("tp @p 4031.5 -60 0.5 -90 0", "(3 s)"); b.t("#goto 4041 -60 0")
    end, shriek, t2, t0 = time.monotonic() + 30, 0, None, time.monotonic()
    while time.monotonic() < end and t2 is None:
        shriek += any(b.passed(f"block 4036 -60 {z} sculk_shrieker[shrieking=true]") for z in range(-2, 3)); t2 = b.near(4041, -60, 0, 0.2)
        if t2 is not None: t2 = time.monotonic() - t0
    late = b.said("taken too long")
    b.check("1.6", c6.__doc__, bool(t and t2 and not late and not shriek), f"candle {t and round(t, 1)} s, shriekers {t2 and round(t2, 1)} s, shrieked {shriek} times, {len(late)} times 'taken too long'", "both arrive, no shriek")


def c7(b):
    "Out of a water shaft"
    b.walk(); b.c("fill 515 -60 98 521 -52 102 stone", "fill 518 -59 100 518 -52 100 water", "tp @p 518.5 -58 100.5", "(1 s)"); b.t("#goto 520 -51 100"); t = b.near(520, -51, 100, 14)
    b.c("tp @p 520.5 -51 100.5"); b.check("1.7", c7.__doc__, bool(t and t <= 10.5), f"{t and round(t, 1)} s", "within 10 s")


def c8(b):
    "Digging while standing in water"
    b.walk("#allowBreak true"); b.c("fill 428 -61 96 438 -58 104 oak_planks", "fill 430 -60 100 430 -58 100 air", "setblock 430 -60 100 water", "tp @p 430.5 -60 100.5", "(3 s)"); b.t("#goto 434 -57 100")
    t = b.near(434, -57, 100, 60); b.t("#stop"); late = b.said("taken too long"); n = b.fill("fill 428 -61 96 438 -58 104 stone replace oak_planks")
    b.check("1.8", c8.__doc__, bool(t and t <= 20 and not late and n == 390), f"{t and round(t, 1)} s, {n} planks left, {len(late)} times 'taken too long'", "within 20 s, 390 left")


def glide(b, goal):
    """Take off as the list means it"""
    b.t(goal); b.c("tp @p 0.5 100 2600.5"); b.t("#elytra"); return b.g.until(lambda s: "f" in s["flags"], 3) is not None


def c9(b):
    "The last rockets are out of reach"
    b.clean("#elytraTermsAccepted true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 8", "item replace entity @p inventory.10 with firework_rocket 64"); b.t("#allowInventory false")
    ok = glide(b, "#goal 6000 2600"); done = b.wait(r"Done :\)", 120); n = b.count("firework_rocket"); e, m, no = len(b.said("Emergency landing")), len(b.said("There are 64 more fireworks")), len(b.said("no fireworks"))
    b.check("1.9a", c9.__doc__, None if not ok else bool(done and e == 1 and m and not no and n == 69), f"done {bool(done)}, {e} 'Emergency landing', {m} 'There are 64 more', {no} 'no fireworks', {n} left", "done, one emergency landing, 69 left. 68 or 70 is 'number only'")
    b.clean("#elytraTermsAccepted true"); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p weapon.offhand with firework_rocket 64")
    ok = glide(b, "#goal 800 2600"); done = b.wait(r"Done :\)", 120); p = b.pos(); n = b.count("firework_rocket"); far = math.hypot(p[0] - 800, p[2] - 2600); e = len(b.said("Emergency landing"))
    b.check("1.9b", "Rockets in the off hand", None if not ok else bool(done and far <= 150 and n < 64 and not e), f"done {bool(done)}, {far:.0f} from the goal, {n} left, {e} emergency landings", "done within 150 blocks, fewer than 64 left")


def c10(b):
    "A flight that ends in the water"
    b.clean("#elytraTermsAccepted true", "#elytraAutoJump false"); b.c("fill 10 -60 2610 71 -53 2671 glass", "fill 11 -60 2611 70 -53 2670 water", "item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64")
    glide(b, "#goal 6000 2600"); b.c("(3 s)", "tp @p 40.5 -56 2640.5", "(60 s)"); air, hp, p = b.s.number("@p", "Air"), b.hp(), b.pos(); said = len(b.said("Coming up for air until you stop me")); inside = 11 <= p[0] <= 71 and 2611 <= p[2] <= 2671
    b.t("#stop"); b.c("fill 10 -60 2610 71 -53 2671 air", "tp @p 0.5 -60 2600.5")
    b.check("1.10", c10.__doc__, None if not inside else hp == 20 and air >= 100 and said == 1, f"health {hp}, air {air}, said it {said} times, at {p}", "health 20, air 100 or more, once")


def c11(b):
    "A take-off right on a chunk border"
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraAutoJump true"); b.c("fill 0 30 2400 80 30 2414 stone", "fill 16 60 2400 60 60 2414 stone", "effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]")
    good, notes = 0, []
    for _ in range(5):
        b.c("item replace entity @p hotbar.0 with firework_rocket 64", "tp @p 18.5 61 2407.5", "(3 s)"); b.mark(); b.t("#goal 3000 2407", "#elytra"); t = b.g.until(lambda s: "f" in s["flags"], 30); x = b.g.state()["pos"][0]
        waits = 0
        if t is None: b.t("#proc"); time.sleep(.3); waits = len(b.said("Waiting for elytra path"))
        b.t("#stop"); good += t is not None; notes.append(f"{t and round(t, 1)} s, at x {x:.1f}, waiting {waits}"); b.c("(1 s)")
    b.c("tp @p 18.5 61 2407.5", "(2 s)")  # still up in the air the next check takes his wings and he falls to his death, and walks its first round from the spawn
    b.check("1.11", c11.__doc__, good == 5, f"{good} of 5 glide within 30 s", "5 of 5", notes)


def c12(b):
    "Up and down steps in a worn elytra"
    b.walk(); b.c("""fill 4 -60 26595 20 -60 26605 stone
fill 5 -59 26595 19 -59 26605 stone
fill 6 -58 26595 18 -58 26605 stone
fill 7 -57 26595 17 -57 26605 stone
fill 8 -56 26595 16 -56 26605 stone
fill 0 -60 26594 24 -50 26594 stone
fill 0 -60 26606 24 -50 26606 stone
item replace entity @p armor.chest with elytra
scoreboard players set @p glide 0
tick rate 12""")
    took = []
    for _ in range(10): b.c("tp @p 0.5 -60 26600.5", "(3 s)"); b.t("#goto 24 -60 26600"); took.append(b.near(24, -60, 26600, 20)); took[-1] is None and b.lab.say(f"  stuck at {b.pos()}, {b.g.state()['flags']}")
    good = sum(t is not None for t in took)
    n = b.score("glide"); b.c("tick rate 20"); b.check("1.12", c12.__doc__, good == 10 and n == 0, f"{good} of 10 there, glided {n} cm", "10 of 10, 0", [f"seconds: {[t and round(t, 1) for t in took]}"])


NETHER, OVER = "execute in minecraft:the_nether run ", "execute in minecraft:overworld run "


def c13(b):
    "A death while clearing, in another dimension"
    b.clean(); b.c(OVER + "fill 290 69 -5 345 69 5 stone", OVER + "fill 301 70 -1 340 72 1 oak_planks", NETHER + "fill 290 69 -5 345 69 5 stone", NETHER + "fill 290 70 -5 345 75 5 air", NETHER + "fill 301 70 -1 340 72 1 netherrack", OVER + "spawnpoint @p 295 70 0",
                   "give @p diamond_pickaxe", "give @p diamond_axe", NETHER + "tp @p 296 70 0", "(5 s)")
    b.t("#sel clear", "#sel 1 301 70 -1", "#sel 2 340 72 1", "#sel cleararea", "(8 s)"); gone = not b.c(OVER.replace("overworld", "the_nether") + "execute if blocks 301 70 -1 303 72 1 301 70 -1 all").startswith("x") and b.c(NETHER + "execute if block 301 70 0 air")
    b.mark(); b.c("kill @p"); far = 0
    for _ in range(58): time.sleep(1); p = b.pos(); far = max(far, math.dist(p, (295.5, 70, .5))) if _ > 3 else far
    one = len(b.said("I was building in another dimension")); b.t("#resume", "(5 s)"); two = len(b.said("I was building in another dimension")); p = b.pos(); far = max(far, math.dist(p, (295.5, 70, .5)))
    b.c(NETHER + "tp @p 296 70 0", "(5 s)"); b.t("#resume"); done = b.wait("Done building", 240)
    n, m = b.fill(OVER + "fill 301 70 -1 340 72 1 glass replace oak_planks"), b.fill(NETHER + "fill 301 70 -1 340 72 1 glass replace netherrack")
    b.check("1.13", c13.__doc__, bool(one == 1 and two == 2 and far <= 3 and done and n == 360 and m == 0), f"said it {one} and then {two} times, {far:.1f} from the spawn, done {bool(done)}, {n} planks here, {m} netherrack there", "1 and 2, within 3 blocks, done, 360, 0", [f"digging before the death: {gone}"])


def c14(b):
    "A death while mining, in another dimension"
    b.clean(); b.c("give @p diamond_pickaxe", NETHER + "fill 335 70 3 337 70 3 ancient_debris", NETHER + "tp @p 296 70 0", "(5 s)"); b.mark(); b.t("#mine ancient_debris", "(2 s)"); b.c("kill @p", "(20 s)"); p = b.pos(); b.t("#proc", "(1 s)")
    n = len(b.said("I was mining in another dimension")); proc = b.chat()[-3:]; far = math.dist(p, (295.5, 70, .5))
    b.check("1.14", c14.__doc__, n == 1 and far <= 3 and not any("Mine " in l for l in proc), f"said it {n} times, {far:.1f} from the spawn, #proc: {' | '.join(proc)[:200]}", "once, within 3 blocks, no mine")


def c15(b):
    "A selection left in the nether"
    b.clean(); b.c("give @p diamond_pickaxe", OVER + "fill 301 70 -1 340 72 1 oak_planks", OVER + "setblock 299 70 3 dirt", NETHER + "tp @p 296 70 0", "(5 s)"); b.t("#sel clear", "#sel 1 301 70 -1", "#sel 2 340 72 1"); b.c(OVER + "tp @p 296 70 0", "(5 s)")
    b.mark(); b.t("#sel 1 299 70 3", "#sel 2 299 70 3", "#sel cleararea"); done = b.wait("Done building", 20); b.t("#stop"); air = b.passed("block 299 70 3 air"); n = b.fill(OVER + "fill 301 70 -1 340 72 1 glass replace oak_planks")
    b.c(NETHER + "tp @p 296 70 0", "(5 s)"); b.mark(); b.t("#sel clear", "(1 s)"); r = b.said("Removed 1 selection"); b.c(OVER + "tp @p 296 70 0", "(3 s)")
    b.check("1.15", c15.__doc__, bool(done and air and n == 360 and r), f"done {bool(done)}, dirt gone {air}, {n} planks, 'Removed 1' {bool(r)}", "done, gone, 360, yes")


def c16(b):
    "The bed and the chest you want to get to"
    b.clean(); b.c("setblock 10 -60 1700 white_bed[facing=east,part=foot]", "setblock 11 -60 1700 white_bed[facing=east,part=head]", "setblock 10 -60 1705 chest", "tp @p 0.5 -60 1700.5", "(3 s)")
    b.t("#wp clear bed", "#wp save bed 11 -60 1700", "#wp goto bed", "(15 s)"); p = b.pos(); b.t("#find @ 10 -60 1705", "#path", "(15 s)"); q = b.pos(); bed, chest = b.passed("block 11 -60 1700 white_bed"), b.passed("block 10 -60 1705 chest")
    near = lambda p, x, z: max(abs(p[0] - x - .5), abs(p[2] - z - .5)) <= 1.8
    b.check("1.16", c16.__doc__, near(p, 11, 1700) and near(q, 10, 1705) and bed and chest, f"at {p} and {q}, bed {bed}, chest {chest}", "within 1 block of each, both whole"); b.c("setblock 10 -60 1705 air")


def c17(b):
    "The chest under an item"
    b.clean(); r = []
    for z, block in ((3000, "chest"), (3010, "soul_sand")):
        b.c(f"tp @p 2.5 -60 {z}.5", "(3 s)", f"setblock 8 -60 {z} {block}", f"summon item 8.5 -59.125 {z}.5 {{Item:{{id:\"minecraft:diamond\",count:1}},PickupDelay:32767s,Age:-32768s}}", "(1 s)"); b.t("#pickup", "(30 s)")
        ok, p = b.passed(f"block 8 -60 {z} {block}"), b.pos(); r.append((ok, 8 <= p[0] < 9 and abs(p[1] + 59.125) < .1, p)); b.t("#stop"); b.c("kill @e[type=item]", f"setblock 8 -60 {z} air")
    b.check("1.17", c17.__doc__, all(x[0] and x[1] for x in r), str(r), "both blocks whole, and he stands on them")


def c18(b):
    "The faster pickaxe that gets nothing out"
    b.clean(); b.c("""tp @p 0.5 -60 3100.5
(3 s)
item replace entity @p hotbar.0 with iron_pickaxe
item replace entity @p hotbar.1 with stone_pickaxe[enchantments={levels:{"minecraft:efficiency":4}}]
setblock 5 -60 3100 diamond_ore
setblock 10 -60 3100 diamond_ore
setblock 15 -60 3100 diamond_ore
(1 s)"""); b.mark(); b.t("#mine diamond_ore", "(30 s)", "#stop"); n, no = b.count("diamond"), len(b.said("No usable tool")); b.mark()
    b.c("clear @p", "tp @p 20.5 -60 3100.5", "item replace entity @p hotbar.0 with stone_pickaxe", "setblock 25 -60 3100 diamond_ore", "(1 s)"); b.t("#mine diamond_ore", "(15 s)"); no2 = len(b.said("No usable tool"))
    b.t("#stop"); b.c("fill 5 -60 3100 25 -60 3100 air"); b.check("1.18", c18.__doc__, n == 3 and no == 0 and no2 == 1, f"{n} diamonds, 'No usable tool' {no} and {no2} times", "3, 0 and 1")


def c19(b):
    "A field in the way"
    b.walk(); b.c("fill 4500 -61 0 4510 -61 10 air", "fill 4500 -62 0 4510 -62 10 farmland[moisture=7]", "fill 4500 -61 0 4510 -61 10 wheat[age=7]", "setblock 4500 -61 5 air", "setblock 4500 -62 5 stone"); n = 0
    for _ in range(10): b.c("tp @p 4497.5 -60 1.5 -90 0", "(3 s)"); b.t("#goto 4505 -61 1"); n += b.near(4505, -61, 1, 20) is not None
    b.t("#stop"); d = b.fill("fill 4500 -62 0 4510 -62 10 stone replace dirt"); b.check("1.19", c19.__doc__, n == 10 and d == 0, f"{n} of 10 arrive, {d} blocks trampled", "10 of 10, none"); b.c("fill 4500 -61 0 4510 -61 10 air", "kill @e[type=item]")


def c20(b):
    "#sel contract"
    b.clean(); b.c("fill 0 -60 40 4 -56 44 dirt", "tp @p -2.5 -60 42.5", "(3 s)"); b.t("#sel 1 0 -60 40", "#sel 2 4 -58 44", "#sel contract a up 10", "#sel cleararea", "(60 s)", "#stop", "#sel clear"); n = b.fill("fill 0 -60 40 4 -56 44 stone replace dirt")
    b.check("1.20", c20.__doc__, 90 <= n <= 100, f"{n} of 125 left", "90 to 100")


SNEAK = 'execute as @p if predicate {"condition":"minecraft:entity_properties","entity":"this","predicate":{"flags":{"is_sneaking":true}}}'


def c21(b):
    "Letting go of the keys"
    b.clean(); b.c("tp @p 8.5 -60 3702.5 -90 20", "(3 s)", "item replace entity @p hotbar.0 with stone 64", "item replace entity @p hotbar.1 with stone 64", "item replace entity @p hotbar.2 with diamond_pickaxe")
    sneaks, same, moves, notes = 0, 0, 0, []
    for kind in "aaabbbc":
        for _ in range(4):
            b.t("#stop"); b.c("fill 6 -60 3700 30 -54 3712 air", *(["fill 10 -60 3700 20 -58 3704 stone"] if kind == "b" else []), "kill @e[type=item]", "tp @p 8.5 -60 3702.5 -90 20", "item replace entity @p hotbar.0 with stone 64", "(1.5 s)")
            full = 45 * 11 // 3 if kind == "b" else 0
            b.t("#sel clear", "#sel 1 10 -60 3700", *(["#sel 2 20 -58 3704", "#sel cleararea"] if kind == "b" else ["#sel 2 13 -58 3704", "#sel fill stone"]))
            end = time.monotonic() + 30
            while time.monotonic() < end:
                # counted without changing anything: the stone in the bag, and what is gone from the wall
                n = 128 - b.count("stone") if kind != "b" else sum(b.passed(f"block {x} -60 {z} air") for x in (10, 11) for z in range(3700, 3705))
                if n >= 3: break
            st = b.g.state(); walking = math.hypot(st["vel"][0], st["vel"][2]) > 0.05; b.t("#goto ~ ~ ~" if kind == "c" else "#stop", "(1 s)")
            if not walking: break
        if kind != "c": b.c("clone 6 -61 3700 30 -54 3712 6 -61 3740")
        sneak = "passed" in b.c(SNEAK); sneaks += sneak
        if kind != "c": b.c("(10 s)"); ok = b.passed("blocks 6 -61 3700 30 -54 3712 6 -61 3740 all"); same += ok
        b.t("#stop"); b.c("tp @p 8.5 -60 3720.5 -90 0", "(1 s)"); x = b.pos()[0]; b.g.do("down forward"); time.sleep(1); b.g.do("up forward"); time.sleep(.3); d = b.pos()[0] - x; moves += d > 3
        notes.append(f"{kind}: sneaks {sneak}, {'walking then' if walking else 'still then'}, W moves {d:.1f}")
    b.check("1.21", c21.__doc__, sneaks == 0 and same == 6 and moves == 7, f"sneaking after {sneaks} of 7, nothing changed in {same} of 6, W works after {moves} of 7", "0, 6 of 6, 7 of 7", notes)


def c22(b):
    "Another goal after #pause"
    b.clean("#rightClickContainerOnArrival false"); b.c("item replace entity @p hotbar.0 with diamond_pickaxe"); good, notes = 0, []
    for z in (5000, 5300, 5600):
        b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)"); b.t(f"#goto 3000 {z}", "(3 s)"); b.c("execute at @p run setblock ~-10 ~ ~ crafting_table"); x0 = b.pos()[0] - 10; b.t("#pause", "(0.5 s)", "#goto crafting_table", "(0.5 s)", "#resume"); at = b.g.state()["pos"][0]; top, t, t0 = at, None, time.monotonic()
        while time.monotonic() - t0 < 20:
            p = b.g.state()["pos"]; top = max(top, p[0]); t = t or (time.monotonic() - t0 if abs(p[0] - x0) < 2.5 else None); time.sleep(.2)
        b.t("#stop"); b.c("execute at @p run fill ~-3 ~ ~-3 ~3 ~ ~3 air replace crafting_table"); ok = top - at <= 4 and t and t <= 15; good += bool(ok); notes.append(f"X grew {top - at:.1f}, beside it after {t and round(t, 1)} s")
    b.check("1.22", c22.__doc__, good == 3, f"{good} of 3", "3 of 3", notes)


def c23(b):
    "A #pause and what was asked for last"
    b.clean(); b.c("item replace entity @p hotbar.0 with diamond_pickaxe"); good, notes = 0, []
    for z in (9800, 9900, 10000):
        b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)", f"setblock -20 -60 {z} diamond_ore"); b.t(f"#goto 3000 {z}", "(2 s)", "#pause", "(1 s)", "#mine diamond_ore", "(1 s)", f"#goto 60 {z}", "(1 s)", "#resume", "(25 s)"); x = b.pos()[0]; ore = b.passed(f"block -20 -60 {z} diamond_ore"); b.t("#stop")
        good += 59 <= x <= 62 and ore; notes.append(f"X {x:.1f}, ore {ore}")
    b.check("1.23a", c23.__doc__, good == 3, f"{good} of 3", "3 of 3", notes)
    b.c("tp @p 0.5 -60 10200.5", "(3 s)"); b.t("#pause", "#forcecancel", "(0.5 s)", "#goto 30 10200", "(12 s)"); x = b.pos()[0]; b.t("#pause", "(1 s)"); b.g.leave(); b.g.join(); time.sleep(5); b.mark(); b.t("#paused", "(1 s)"); no = b.said("is not paused")
    b.check("1.23b", "After #forcecancel, and after joining again", 29 <= x <= 32 and bool(no), f"X {x:.1f}, '{(b.chat() or [''])[-1]}'", "X 29 to 32, 'Baritone is not paused'")


def c24(b):
    "A wall that the server doesn't let him break"
    b.clean("#allowPlace false"); b.c("setworldspawn 600 -60 100", "op Nobody1", "tp @p 600.5 -60 100.5", "(3 s)", "fill 605 -60 84 605 -58 116 stone", "fill 605 -60 112 605 -58 112 air", "give @p iron_pickaxe"); b.mark(); b.t("#goto 610 -60 100"); t = b.near(610, -60, 100, 60); wall = b.passed("block 605 -60 100 stone"); one = len(b.said("The server puts back what I break"))
    b.t("#stop"); b.c("tp @p 650.5 -60 100.5", "(3 s)", "fill 655 -60 100 655 -45 100 sand"); b.t("#mine 16 sand"); end = time.monotonic() + 60
    while time.monotonic() < end and b.count("sand") < 16: time.sleep(1)
    n, two = b.count("sand"), len(b.said("The server puts back what I break")); b.check("1.24", c24.__doc__, bool(t and t <= 40 and one == 1 and wall and n == 16 and two == 1), f"there in {t and round(t, 1)} s, said it {one} times, wall {wall}; then {n} sand and {two - one} more such lines", "within 40 s, once, whole; 16 and none")


def c25(b):
    "A bridge that the server takes back"
    d = Slow(b.lab); b.g.leave(); b.g.join(d.address); b.clean(); b.c("op Nobody1", "setworldspawn 7 -60 20002", "tp @p 7.5 -60 20002.5", "(3 s)", "fill 0 100 20000 4 100 20004 stone", "fill 11 100 20000 15 100 20004 stone"); good, notes = 0, []  # from up there he fell to his death before the floor was in, and the first round began on the ground
    try:
        for _ in range(5):
            b.g.leave(); b.g.join(d.address); b.c("clear @p", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "tp @p 1.5 101 20002.5", "(3 s)"); b.g.until(lambda s: s["pos"][1] > 100 and "o" not in s["flags"], 20); time.sleep(1); b.mark(); b.t("#chatDebug true", "#goto 13 101 20002"); low, end = 999, time.monotonic() + 60
            while time.monotonic() < end: low = min(low, b.g.state()["pos"][1]); time.sleep(.2)
            b.t("#proc", "(1 s)"); idle = b.said("No process in control"); n = len(b.said("The server puts back what I break or place here")); b.t("#stop"); ok = low > 100 and idle and n == 1; good += bool(ok); notes.append(f"lowest {low:.1f}, said it {n} times, idle {bool(idle)}")
    finally: b.c("deop Nobody1", "setworldspawn 0 -60 0")
    b.check("1.25", c25.__doc__, good == 5, f"{good} of 5", "5 of 5", notes)
    # 1.26 needs the same slow connection
    try: c26(b)
    finally: b.g.leave(); d.close(); b.g.join()


def c26(b):
    "Furnaces with the camera turned away"
    b.clean(); b.c("gamemode creative @p", "tp @p 12.5 -60 25222.5 90 0", "(3 s)", "fill 10 -60 25200 14 -60 25200 furnace[facing=south]", "item replace entity @p hotbar.0 with furnace 64", "scoreboard players set @p ufurnace 0"); b.mark(); b.t("#blockFreeLook true", "#sel 1 10 -60 25200", "#sel 2 14 -60 25200", "#sel copy 10 -60 25200", "#sel paste 10 -60 25220"); done = b.wait("Done building", 30); n = b.score("ufurnace"); b.c("gamemode survival @p"); b.clean()
    b.check("1.26", c26.__doc__, bool(done and n == 5), f"done {bool(done)}, {n} furnaces placed", "done, 5")


def c27(b):
    "Leaving saves the map"
    b.clean(); cache = lambda: list(b.g.dir.glob("baritone/*/minecraft/overworld_384/cache/r.9.9.bcr")); before = cache(); b.g.leave(); b.g.join(); time.sleep(45); b.c("tp @p 4700 -60 4700", "(10 s)", "tp @p 0 -60 0", "(10 s)"); m = b.g.mark(); b.g.leave(); time.sleep(5); log = b.g.log.since(m); lines = [l in log for l in ("mc.world unloaded unnoticed!", "Started saving the world in a new thread", "Saving region 9,9 to disk")]
    n = 0
    if cache(): n = int((re.search(r"\d+", subprocess.run([sys.executable, "-I", str(b.lab.tool("count.py")), str(cache()[0])], capture_output=True, text=True).stdout) or [0])[0])
    b.check("1.27", c27.__doc__, None if before else all(lines) and n >= 100, f"the three lines: {lines}, {n} chunks", "all three, 100 or more"); b.g.join()


CHECKS = [(f"1.{i}", globals()[f"c{i}"]) for i in range(1, 28) if i != 26]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); a.add_argument("--build", default="new"); a.add_argument("--times", type=int, default=1); a = a.parse_args(more)
    b = Batch(lab, a.build); b.c(LOADED, "(10 s)")
    for _ in range(a.times): each(b, CHECKS, [x for x in a.only.split(",") if x])
