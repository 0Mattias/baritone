"""The small choices of the bug hunt that changed the code: choices [K1,K2,...]. With an old build it plays them there as well, where they should miss."""
import argparse, math, time
from batch import Batch, each

OVER, NETHER = "execute in minecraft:overworld run ", "execute in minecraft:the_nether run "


def k1(b):
    "A pressure plate with TNT under it, as in a desert pyramid"
    good, notes = 0, []
    for kind in ("open", "open", "open", "corridor"):
        b.clean(); b.c("fill 0 -62 6000 12 -61 6008 sandstone", "fill 0 -60 6000 12 -55 6008 air", *(["fill 0 -60 6000 12 -58 6008 stone", "fill 0 -60 6004 12 -59 6004 air"] if kind == "corridor" else []),
                       "fill 5 -62 6003 7 -62 6005 tnt", "setblock 6 -60 6004 stone_pressure_plate", "item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 0.5 -60 6004.5 -90 0", "(3 s)")
        b.t("#goto 12 -60 6004"); t = b.near(12, -60, 6004, 30); time.sleep(5); hp = b.hp(); left = sum(b.passed(f"block {x} -62 {z} tnt") for x in (5, 6, 7) for z in (6003, 6004, 6005))
        good += bool(t and hp == 20 and left >= (6 if kind == "corridor" else 9))  # with no way round it digs along under the plate
        notes.append(f"{kind}: {t and round(t, 1)} s, health {hp}, {left} of 9 TNT left, plate there {b.passed('block 6 -60 6004 stone_pressure_plate')}")
    b.c("fill 0 -60 6000 12 -55 6008 air", "fill 0 -62 6000 12 -61 6008 stone", "kill @e[type=tnt]")
    b.check("K1", k1.__doc__, good == 4, f"{good} of 4 across", "4 of 4 across, unhurt, no explosion", notes)


def k2(b):
    "#mine 64 wheat[age=7] brings 64 wheat"
    b.clean(); b.c("fill 0 -62 6020 11 -62 6031 stone", "fill 0 -61 6020 11 -61 6031 farmland[moisture=7]", "fill 0 -60 6020 11 -60 6031 wheat[age=7]", "tp @p -2.5 -60 6025.5", "(3 s)")
    b.t("#mine 64 wheat[age=7]"); said = b.wait(r"Have \d+ valid items", 300); time.sleep(1); n, seeds = b.count("wheat"), b.count("wheat_seeds"); b.t("#stop")
    b.c("fill 0 -60 6020 11 -60 6031 air", "fill 0 -62 6020 11 -61 6031 stone", "kill @e[type=item]")
    b.check("K2", k2.__doc__, bool(said and n >= 64), f"{n} wheat and {seeds} seeds, '{said}'", "at least 64 wheat")


def k3(b):
    "A death in the nether on the way somewhere"
    b.clean(); b.c(OVER + "fill 285 69 -5 345 69 5 stone", OVER + "fill 285 70 -5 345 75 5 air", NETHER + "fill 288 69 -5 345 69 5 stone", NETHER + "fill 288 70 -5 345 75 5 air", OVER + "spawnpoint @p 295 70 0")
    r = []
    for say in ("#goto 340 70 0", "#explore 340 0"):
        b.c(NETHER + "tp @p 296 70 0", "(5 s)"); b.mark(); b.t(say, "(1 s)"); b.c("kill @p", "(15 s)"); p = b.pos(); far = math.dist(p, (295.5, 70, .5)); r.append((len(b.said("woke up in another dimension")), round(far, 1))); b.t("#stop")
    # a bed in the same dimension changes nothing
    b.c(OVER + "tp @p 296 70 0", "(3 s)"); b.mark(); b.t("#goto 340 70 0", "(1 s)"); b.c("kill @p"); t = b.near(340, 70, 0, 40); said = len(b.said("woke up in another dimension"))
    b.check("K3", k3.__doc__, all(n == 1 and far <= 3 for n, far in r) and bool(t) and said == 0, f"(said it, blocks from the spawn): {r}. In the same dimension there after {t and round(t, 1)} s", "said once and stays within 3 blocks, twice. In the same dimension it arrives")
    b.c("spawnpoint @p 0 -60 6000")


def k4(b):
    "A bridge with nothing but cobbled deepslate"
    r = []
    for what in ("cobbled_deepslate", "tuff"):
        b.clean("#allowBreak false"); b.c("fill 0 -45 6050 2 -45 6052 stone", "fill 3 -45 6050 12 -45 6052 air", "fill 13 -45 6050 15 -45 6052 stone", f"give @p {what} 64", "tp @p 1.5 -44 6051.5", "(3 s)"); b.t("#goto 14 -44 6051"); r.append(b.near(14, -44, 6051, 40)); b.t("#stop")
    b.check("K4", k4.__doc__, all(r), str([t and round(t, 1) for t in r]) + " s", "across with either, within 40 s"); b.c("fill 0 -45 6050 15 -45 6052 air")


def k5(b):
    "After a flight it logs off on the ground"
    good, notes = 0, []
    for i in range(3):
        b.clean("#elytraTermsAccepted true", "#elytraAutoJump false", "#disconnectOnArrival true"); b.c("effect give @p night_vision 1", "item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64")
        b.t("#goal 700 2600"); b.c("tp @p 0.5 100 2600.5"); b.t("#elytra"); flew = b.g.until(lambda s: "f" in s["flags"], 5) is not None
        end = time.monotonic() + 150
        while b.g.do("state") != "none" and time.monotonic() < end: time.sleep(.5)
        off = b.g.do("state") == "none"
        if not off: b.t("#stop"); notes.append(f"still online, flew {flew}"); continue
        # the tick it logs off in isn't recorded any more, so the last one and its speed say where it was
        time.sleep(1); last = b.g.ticks()[-1]; b.g.join(); time.sleep(2); p, hp = b.pos(), b.hp()
        down = last[3][1] + last[4][1] < -59.9; ok = down and abs(p[1] + 60) < .1 and hp == 20; good += ok; notes.append(f"left at y {last[3][1]:.1f}, falling {-last[4][1]:.1f} a tick, {last[10]!r}. Back at {tuple(round(c, 1) for c in p)} with health {hp}")
    b.check("K5", k5.__doc__, good == 3, f"{good} of 3", "3 of 3 leave on the ground and come back unhurt", notes); b.clean()


def k6(b):
    "Closing the game keeps the map"
    b.clean(); b.c("forceload add 30000 6000 30015 6015", "(3 s)", "tp @p 30000.5 -60 6000.5", "(12 s)"); name = f"r.{30000 >> 9}.{6000 >> 9}.bcr"
    before = list(b.g.dir.glob(f"baritone/**/{name}")); b.g.stop(); time.sleep(1); after = list(b.g.dir.glob(f"baritone/**/{name}")); late = "Shutdown" in b.g.log.since(0) and "watchdog" in b.g.log.since(0).lower()
    b.check("K6", k6.__doc__, None if before else bool(after) and not late, f"the map file of the place: before {len(before)}, after {len(after)}, {after and after[0].stat().st_size} bytes", "none before, one after")
    b.g.start().join(); b.c("tp @p 0.5 -60 6000.5", "forceload remove all")


def k7(b):
    "A death in the middle of a build, with a bed in the same dimension"
    b.clean(); b.c("fill 20 -60 6200 29 -57 6209 air", "spawnpoint @p 1 -60 6180", "give @p white_wool 320", "tp @p 17.5 -60 6204.5", "(3 s)"); b.t("#sel 1 20 -60 6200", "#sel 2 29 -59 6209", "#sel fill white_wool")
    end = time.monotonic() + 60
    while b.count("white_wool") > 270 and time.monotonic() < end: time.sleep(.5)
    b.c("kill @p"); said = b.wait("I died, so I paused the build", 10); time.sleep(5); n = b.count("white_wool"); time.sleep(10); n2, p = b.count("white_wool"), b.pos(); far = math.dist(p, (1.5, -60, 6180.5))
    b.t("#resume"); done = b.wait("Done building", 240); left = b.fill("fill 20 -60 6200 29 -59 6209 white_wool"); b.t("#stop"); b.c("fill 20 -60 6200 29 -57 6209 air")
    b.check("K7", k7.__doc__, bool(said and 0 < 320 - n < 200 and n == n2 and far <= 3 and done and left == 0), f"after {320 - n} blocks: '{said}', {n - n2} placed in the next 10 s, {far:.1f} blocks from the bed. After #resume: '{done}', {left} missing", "says so, places nothing and stays, finishes after #resume")


def k8(b):
    "A death in the middle of #mine, with a bed in the same dimension"
    b.clean(); b.c("fill 0 -60 6230 47 -57 6236 air", *[f"setblock {x} -60 6233 iron_ore" for x in range(4, 48, 4)], "spawnpoint @p 1 -60 6180", "item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 0.5 -60 6233.5", "(3 s)"); b.t("#mine iron_ore")
    end = time.monotonic() + 60
    while b.count("raw_iron") < 3 and time.monotonic() < end: time.sleep(.1)
    b.c("kill @p"); said = b.wait("I died, so I stopped mining", 10); time.sleep(3); n = b.count("raw_iron"); time.sleep(10); n2, p = b.count("raw_iron"), b.pos(); far = math.dist(p, (1.5, -60, 6180.5))
    b.t("#mine 11 iron_ore"); done = b.wait(r"Have \d+ valid items", 120); total = b.count("raw_iron"); b.t("#stop"); b.c("fill 0 -60 6230 47 -57 6236 air", "kill @e[type=item]")
    b.check("K8", k8.__doc__, bool(said and 3 <= n < 11 and n == n2 and far <= 3 and done and total == 11), f"after {n} of 11: '{said}', {n2 - n} more in the next 10 s, {far:.1f} blocks from the bed. Told again: {total} of 11", "says so, digs nothing and stays, gets the rest when told again")


ORES = [f"setblock {x} -60 6253 diamond_ore" for x in (10, 16, 22)]
WORN = "iron_pickaxe[damage=249]"  # breaks with the next block


def k9(b):
    "The last pickaxe breaks at the first of three diamond ores"
    left = lambda what="diamond_ore": sum(b.passed(f"block {x} -60 6253 {what}") for x in (10, 16, 22))
    b.clean(); b.c("fill 0 -60 6250 30 -57 6256 air", *ORES, f"item replace entity @p hotbar.0 with {WORN}", "item replace entity @p hotbar.1 with stone_pickaxe", "tp @p 5.5 -60 6253.5", "(3 s)"); b.t("#mine diamond_ore")
    said = b.wait("No usable tool", 30); time.sleep(12); n, l, times = b.count("diamond"), left(), len(b.said("No usable tool")); p = b.pos(); time.sleep(4); still = math.dist(p, b.pos()) < .1
    b.check("K9", k9.__doc__, n == 1 and l == 2 and times == 1 and still, f"{n} diamond, {l} of 2 ores left, '{said}' {times} times, stands still: {still}", "1 diamond in hand, the other 2 ores left, said once")
    # with one in the bag that it may take
    b.clean("#allowInventory true"); b.c(*ORES, f"item replace entity @p hotbar.0 with {WORN}", "item replace entity @p inventory.10 with iron_pickaxe", "tp @p 5.5 -60 6253.5", "(3 s)"); b.t("#mine diamond_ore"); time.sleep(25); n, times = b.count("diamond"), len(b.said("No usable tool"))
    b.check("K9b", "The same with another one in the bag, and allowInventory", n == 3 and times == 0, f"{n} of 3 diamonds, warned {times} times", "3 diamonds")
    # only one of two kinds
    b.clean(); b.c(*ORES, "setblock 19 -60 6253 coal_ore", "setblock 26 -60 6253 coal_ore", "item replace entity @p hotbar.0 with stone_pickaxe", "tp @p 5.5 -60 6253.5", "(3 s)"); b.t("#mine diamond_ore coal_ore"); time.sleep(25); n, l = b.count("coal"), left(); said = b.said("No usable tool"); b.t("#stop")
    b.check("K9c", "Diamonds and coal with a stone pickaxe", n == 2 and l == 3 and len(said) == 1, f"{n} of 2 coal, {l} of 3 diamond ores left, {said}", "both coal, no diamond ore destroyed, said once")
    b.c("fill 0 -60 6250 30 -57 6256 air", "kill @e[type=item]")


def k12(b):
    "Choice 22: let into a claim after #cancel"
    b.clean(); b.c("op Helper", "setworldspawn 8 -60 6290", "fill 0 -60 6282 15 -57 6298 air", *[f"setblock {x} -60 {z} gold_block" for x in (4, 8, 12) for z in (6286, 6292)], "item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 8.5 -60 6289.5", "(3 s)"); b.t("#mine gold_block"); time.sleep(40)
    shut, said = b.count("gold_block"), b.said("(?i)server|refuse|let"); b.t("#cancel"); print(b.c("deop Helper")); time.sleep(2); b.t("#mine 6 gold_block"); done = b.wait(r"Have \d+ valid items", 60); n = b.count("gold_block"); b.t("#stop"); b.c("setworldspawn 0 -60 0", "fill 0 -60 6282 15 -57 6298 air")
    b.check("K12", k12.__doc__, None if shut else n == 6, f"{shut} while it was closed ({said[:2]}), {n} of 6 within a minute after #cancel and being let in, '{done}'", "none, then 6 of 6")


def k13(b):
    "Choice 26: goes round what is gone for good"
    r = {}
    for what in ("turtle_egg", "spawner", "shulker_box", "daylight_detector"):
        b.clean(); b.c("fill 0 -61 6300 12 -58 6310 bedrock", "fill 0 -60 6302 12 -59 6302 air", "fill 4 -60 6302 4 -59 6305 air", "fill 4 -60 6305 8 -59 6305 air", "fill 8 -60 6302 8 -59 6305 air", f"setblock 6 -60 6302 {what}", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 6302.5", "(3 s)")
        b.t("#goto 12 -60 6302"); t = b.near(12, -60, 6302, 30); r[what] = (t and round(t, 1), b.passed(f"block 6 -60 6302 {what}"))
    b.c("fill 0 -60 6300 12 -58 6310 air", "fill 0 -61 6300 12 -61 6310 grass_block")
    b.check("K13", k13.__doc__, all(t and there for t, there in r.values()), f"(seconds, still there): {r}", "there within 30 s, all four still stand")


def k14(b):
    "Choice 34: the saved map of the second world behind one address"
    from batch import SETUP
    s, g, there = b.s, b.g, "localhost:25565"; g.leave(); g.join(there); time.sleep(3); g.leave(); first = dict(s.props); s.stop()
    try:
        s.props.update({"level-name": "choices-other", "level-seed": "99"}); s.start(); s(SETUP); g.join(there); b.clean("#elytraTermsAccepted true")
        b.c("forceload add 10288 -96 10319 96", "(10 s)", "fill 10300 -60 -90 10300 99 90 stone", "fill 10300 100 -90 10300 259 90 stone", "fill 10300 260 -90 10300 319 90 stone", "tp @p 10240.5 -60 0.5", "(20 s)"); wall = b.passed("block 10300 0 0 stone")
        r = []
        for cache in ("true", "false"):
            g.leave(); time.sleep(3); g.join(there); b.clean("#elytraTermsAccepted true", "#elytraAutoJump false", "#elytraAllowAboveBuildLimit false", f"#elytraUseCache {cache}")
            b.c("tp @p 10000.5 100 0.5", "(8 s)", "item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "effect give @p night_vision infinite"); b.t("#goal 10600 0"); b.c("tp @p 10000.5 100 0.5"); b.t("#elytra")
            t = g.until(lambda x: x["pos"][0] >= 10140, 60, .02); p = g.state()["pos"]; r.append((t and round(t, 1), [round(c) for c in p])); b.t("#stop"); b.c("tp @p 10000.5 -60 0.5", "(2 s)")
        (t, p), (t2, q) = r
        b.check("K14", k14.__doc__, None if not (wall and t and t2) else abs(p[2]) >= 15 and abs(q[2]) < 15, f"160 blocks before a wall that is out of sight and 90 blocks wide to each side, he is {p[2]} blocks to the side at {p}, and without the saved map {q[2]} at {q}", "at least 15 to the side with it, less without")
    finally: g.leave(); s.stop(); s.props = first; s.start(); g.join(); b.mark()


CHECKS = [("K1", k1), ("K2", k2), ("K4", k4), ("K3", k3), ("K7", k7), ("K8", k8), ("K9", k9), ("K12", k12), ("K13", k13), ("K5", k5), ("K6", k6), ("K14", k14)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); only = [x for x in a.parse_args(more).only.split(",") if x]
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        lab.say(f"=== the {build} build"); b = Batch(lab, build, name="Tester" if build == "new" else "Before")
        b.c("forceload add 0 6000 15 6060", "forceload add 0 6170 47 6311", OVER + "forceload add 280 -16 352 16", NETHER + "forceload add 280 -16 352 16", "forceload add 0 2592 95 2687", "(8 s)")
        each(b, CHECKS, only); b.g.stop(); b.s.stop()
