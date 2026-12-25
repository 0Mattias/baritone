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


CHECKS = [("K1", k1), ("K2", k2), ("K4", k4), ("K3", k3), ("K5", k5), ("K6", k6)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); only = [x for x in a.parse_args(more).only.split(",") if x]
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        lab.say(f"=== the {build} build"); b = Batch(lab, build, name="Tester" if build == "new" else "Before")
        b.c("forceload add 0 6000 15 6060", OVER + "forceload add 280 -16 352 16", NETHER + "forceload add 280 -16 352 16", "forceload add 0 2592 95 2687", "(8 s)")
        each(b, CHECKS, only); b.g.stop(); b.s.stop()
