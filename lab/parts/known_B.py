"""Known faults of the take-off with #elytra: known_B [--times 5] [--only pit,down,twice,level,hurt,roof,shut,air,there,home]"""
import argparse, time
from batch import Batch, each
from parts.second_look import awake, shown, watch

ARGS = [None]
WINGS = ("item replace entity @p armor.chest with elytra[unbreakable={}]", "item replace entity @p hotbar.0 with firework_rocket 64")
HEAL = "effect give @p instant_health 1 5 true"
STOPS = r"Unable|Failed to compute a walking|no way out|Can't take off|Stuck"
flies = lambda s: "f" in s["flags"]


def ready(b, z, *client):
    b.t("#stop"); b.c("effect clear @p", f"tp @p 0.5 -60 {z - 20}.5", "(1 s)"); b.clean("#elytraTermsAccepted true", "#elytraChatSpam true", *client); b.c(*WINGS, HEAL)


def table(b, z):
    "A table of stone 5 thick, its top at y 60, and a lower one with its top at y 31 under it and around"
    b.c(f"fill 0 56 {z} 14 60 {z + 14} stone", f"fill -12 30 {z - 12} 40 30 {z + 26} stone", f"fill 0 61 {z} 14 70 {z + 14} air")


def drop(b, at):
    "Out of the air onto that place. After one teleport the elytra is still open and a firework takes him on, so again until he stands. Taking the elytra away is no good: that's an emergency landing"
    for _ in range(40):
        b.c(f"tp @p {at} 0 90")
        if b.g.until(lambda s: "g" in s["flags"] and not flies(s), .15, .03) is not None: return True
    return False


def pit(b):
    "#elytra from the bottom of a pit of powder snow, four deep, on a table 30 above the ground"
    z, good, notes = 2000, 0, []
    for i in range(ARGS[0].times):
        ready(b, z, "#elytraAutoJump true"); table(b, z); b.c(f"fill 4 57 {z + 4} 10 60 {z + 10} powder_snow", f"tp @p {5.5 + i % 5} 61 {z + 7}.5 0 0", "(4 s)"); shown(b, (4, 57, z + 4, 10, 60, z + 10), "powder_snow", 196); b.g.do(f"mark pit {i}"); b.mark(); b.t(f"#goal 900 {z + 7}", "#elytra")
        s = watch(b, 90, STOPS, also=flies); ok = s.line == "there" and s.hp > 14; good += ok; notes.append(f"{s}; chat {b.chat()[-4:]}"[:600])
    b.check("B2a", pit.__doc__, good == ARGS[0].times, f"{good} of {ARGS[0].times}", "glides within 90 s, at most 6 health lost", notes)


def down(b):
    "Came down in powder snow on the way, elytraAutoJump off"
    z, good, notes = 2100, 0, []
    for i in range(ARGS[0].times):
        ready(b, z, "#elytraAutoJump false"); table(b, z); b.c(f"fill 4 57 {z + 4} 10 60 {z + 10} powder_snow"); up = touch(b, z); b.g.do(f"mark down {i}"); b.mark(); sat = drop(b, f"{5.5 + i % 5} 57.2 {z + 7}.5"); at = b.pos()
        s = watch(b, 60, STOPS, also=lambda s: flies(s) and s["pos"][1] > 61); ok = up and sat and s.line == "there" and s.hp > 14; good += ok; notes.append(f"glided before {up}, stood in it {sat} at {at}: {s}; chat {b.chat()[-4:]}"[:700])
    b.check("B2b", down.__doc__, good == ARGS[0].times, f"{good} of {ARGS[0].times}", "glides again within 90 s, at most 6 health lost", notes)


def twice(b):
    "A second #elytra at every moment of the steps before the edge"
    b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraAutoJump true"); b.c("fill 0 30 2400 80 30 2414 stone", "fill 16 60 2400 60 60 2414 stone", "effect give @p resistance infinite 4 true", WINGS[0]); fell, stood, early, n, notes = 0, 0, 0, 0, []
    for k in range(4 * ARGS[0].times + 4):
        wait = .35 + .05 * (k % 12); b.c(WINGS[1], "tp @p 18.5 61 2407.5", "(1.5 s)"); b.mark(); b.t("#goal 300 2407"); t0 = time.monotonic(); b.t("#elytra"); t = b.g.until(flies, max(.01, t0 + wait - time.monotonic()), .02)
        if t is not None: early += 1; b.t("#stop"); continue
        n += 1; b.t("#elytra"); low = b.g.until(lambda s: flies(s) or s["pos"][1] < 31.1, 20, .03); p = b.g.state()
        if low is not None and not flies(p) and p["pos"][1] < 32: fell += 1; up = b.g.until(flies, 20); stood += up is None; notes.append(f"{wait:.2f} s: fell without the elytra, then {'took off from there' if up else 'stood there without a word' if not b.said('Failed') else 'said that there is no way'}")
        elif low is None: stood += 1; notes.append(f"{wait:.2f} s: neither glided nor fell, {b.chat()[-3:]}")
        b.t("#stop")
    b.c("effect clear @p resistance"); b.check("B4.11", twice.__doc__, None if n < 8 else fell == 0 and stood == 0, f"{fell} of {n} fell 30 blocks without the elytra, {stood} never glided ({early} glided before the second one)", "none", notes)


def level(b):
    "#elytra while standing at y 31, the height that the search wants to get to"
    good, notes = 0, []; b.walk(); b.c("fill 0 30 2400 80 30 2414 stone", "fill 16 60 2400 60 60 2414 air")
    for i in range(ARGS[0].times):
        ready(b, 2400, "#elytraAutoJump true"); b.c(f"tp @p {8 + 6 * i}.5 31 2407.5", "(2 s)"); b.mark(); b.t("#goal 900 2407", "#elytra"); s = watch(b, 40, STOPS, also=flies); ok = s.line == "there"; good += ok; notes.append(f"{s}; chat {b.chat()[-3:]}"[:400])
    b.check("B31", level.__doc__, good == ARGS[0].times, f"{good} of {ARGS[0].times} glide", "all within 40 s", notes)


def touch(b, z, x=7.5):
    "In the air first, and then down on the table"
    b.t(f"#goal 900 {z + 7}"); b.c(f"tp @p 7.5 120 {z + 7}.5 0 0"); b.t("#elytra"); up = b.g.until(flies, 5) is not None; b.c("(1 s)"); return up


def hurt(b):
    "Touched down with 3 health left"
    z, good, went, notes = 2200, 0, 0, []
    for i in range(ARGS[0].times):
        ready(b, z, "#elytraAutoJump false"); table(b, z); up = touch(b, z); b.c("damage @p 17"); b.g.do(f"mark hurt {i}"); b.mark(); sat = drop(b, f"7.5 61 {z + 7}.5"); hp = b.hp()
        early = b.g.until(flies, 8); went += early is not None; b.c(HEAL); later = early is None and b.g.until(flies, 10) is not None; ok = up and sat and later; good += ok; notes.append(f"stood {sat} with {hp:.0f} health, " + (f"took off after {early:.1f} s" if early else "waited") + f", took off once healed {later}; chat {b.chat()[-3:]}"[:400])
    b.check("B5", hurt.__doc__, good == ARGS[0].times, f"{went} of {ARGS[0].times} took off with 3 health, {good} waited and took off once healed", "0, all", notes)


def roof(b):
    "Touched down under a ceiling two high, open to all sides"
    z, good, notes = 2300, 0, []
    for i in range(ARGS[0].times):
        ready(b, z, "#elytraAutoJump false"); table(b, z); b.c(f"fill 3 63 {z + 3} 11 63 {z + 11} stone"); up = touch(b, z); b.g.do(f"mark roof {i}"); b.mark(); sat = drop(b, f"{5.5 + i % 5} 61 {z + 7}.5")
        s = watch(b, 60, STOPS, also=lambda s: flies(s) and s["pos"][1] > 62); ok = s.line == "there" and s.hp > 14; good += ok; notes.append(f"glided before {up}, stood there {sat}: {s}; chat {b.chat()[-4:]}"[:600])
    b.check("B13a", roof.__doc__, good == ARGS[0].times, f"{good} of {ARGS[0].times}", "glides again within 60 s", notes)


def shut(b):
    "The same with walls all round: he says that he can't, and nothing gets dug"
    z, good, notes = 2300, 0, []
    for i in range(2):
        ready(b, z, "#elytraAutoJump false"); table(b, z); b.c(f"fill 3 61 {z + 3} 11 63 {z + 11} stone", f"fill 4 61 {z + 4} 10 62 {z + 10} air"); up = touch(b, z); b.mark(); drop(b, f"7.5 61 {z + 7}.5"); s = watch(b, 60, STOPS); walls = [f"{x} {y} {q}" for x in range(3, 12) for y in (61, 62) for q in range(z + 3, z + 12) if x in (3, 11) or q in (z + 3, z + 11)]; dug = sum(not b.passed(f"block {w} stone") for w in walls); ok = bool(s.line and "Can't take off" in s.line and not dug); good += ok; notes.append(f"glided before {up}, {dug} blocks of the walls gone: {s}; chat {b.chat()[-4:]}"[:600])
    b.check("B13b", shut.__doc__, good == 2, f"{good} of 2", "'Can't take off from here' within 60 s", notes)


def wool(b):
    "Nothing to land on at the goal and 200 blocks around it, and a flight of stairs up to a ledge"
    if b.passed("block 300 -61 3120 white_wool"): return
    b.c("forceload add 90 2910 299 3119", "forceload add 300 2910 510 3119", "forceload add 90 3120 299 3330", "forceload add 300 3120 510 3330", "(10 s)", *(f"fill 100 -61 {z} 500 -61 {z + 79} white_wool" for z in range(2920, 3320, 80)), *(f"fill {296 + i} -60 3110 {296 + i} {-60 + i} 3112 white_wool" for i in range(13)), "fill 309 -60 3108 316 -48 3114 white_wool")


def air(b):
    "Put high up and #elytra at once, as the routes start: does the elytra open?"
    for auto in ("true", "false"):
        n, up, notes = 6 * ARGS[0].times, 0, []; ready(b, 3120, f"#elytraAutoJump {auto}"); b.c("effect give @p resistance infinite 4 true"); b.t("#goal 900 3120")
        for i in range(n):
            b.t("#stop"); b.c(WINGS[1], f"tp @p 0.5 -60 {3080 + i % 3}.5", "(1 s)"); b.mark(); b.c("tp @p 0.5 60 3120.5"); b.t("#elytra"); t = b.g.until(flies, 5, .03); up += t is not None
            if t is None: notes.append(f"try {i + 1}: at y {b.pos()[1]:.0f}, chat {b.chat()[-3:]}"[:300])
        b.t("#stop"); b.check("H9" + ("a" if auto == "true" else "b"), air.__doc__ + f" elytraAutoJump {auto}", up == n, f"{up} of {n} glide", "all", notes[:8])


def there(b):
    "At the goal, nowhere to land, elytraAutoJump on"
    wool(b); ready(b, 3120, "#elytraAutoJump true"); b.t("#goal 300 3120"); b.c("tp @p 0.5 100 3120.5"); b.t("#elytra"); up = b.g.until(flies, 3) is not None; s = watch(b, 240, r"Stuck|Down near the goal|Done :|Failed"); b.c("(2 s)"); n, again = len(b.said("gliding down")), b.g.until(flies, 8) is not None
    b.check("B14", there.__doc__, None if not up or not n else bool(s.line and "Down near" in s.line and n == 1 and not again), f"{n} times down, {s}", "comes down once and says so", [f"chat {b.chat()[-12:]}"[:1500]])


def home(b):
    "Put 600 blocks away while he glides down"
    wool(b); good, notes = 0, []
    for i in range(2):
        ready(b, 3120, "#elytraAutoJump false"); b.t("#goal 300 3120"); b.c("tp @p 0.5 100 3120.5"); b.t("#elytra"); up = b.g.until(flies, 3) is not None; down = b.wait("gliding down", 120); time.sleep(1.5); high = b.pos()[1]; b.mark(); r = b.g.state()["rockets"]; b.c("tp @p -300.5 160 3120.5"); t0 = time.monotonic(); on = b.wait("A long way off the path", 25); t = time.monotonic() - t0
        ok = on and t < 4; good += bool(ok); notes.append(f"glided {up}, on the way down {bool(down)} at y {high:.0f}, " + (f"on to the goal after {t:.1f} s" if on else "nothing for 25 s") + f"; chat {b.chat()[-3:]}"[:400]); b.t("#stop")
    b.check("B34", home.__doc__, good == 2, f"{good} of 2", "looks for a new path within 4 s", notes)


SCENES = {f.__name__: f for f in (pit, down, twice, level, hurt, roof, shut, air, there, home)}


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--times", type=int, default=5); p.add_argument("--only", default=",".join(SCENES)); ARGS[0] = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b); b.c("forceload add -16 1970 48 2130", "forceload add -16 2170 48 2330", "forceload add -16 2380 95 2430", "(3 s)")
        each(b, list(SCENES.items()), ARGS[0].only.split(",")); b.g.stop(); b.s.stop()
