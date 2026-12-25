"""Known faults of the take-off with #elytra: known_B [--times 5] [--only pit,down,twice,level]"""
import argparse, time
from batch import Batch, each
from parts.second_look import awake, shown, watch

ARGS = [None]
WINGS = ("item replace entity @p armor.chest with elytra[unbreakable={}]", "item replace entity @p hotbar.0 with firework_rocket 64")
HEAL = "effect give @p instant_health 1 5 true"
STOPS = r"Unable|No path|Failed to compute a walking|no way out|Can't take off|Stuck"
flies = lambda s: "f" in s["flags"]


def ready(b, z, *client):
    b.t("#stop"); b.c("effect clear @p", f"tp @p 0.5 -60 {z - 20}.5", "(1 s)"); b.clean("#elytraTermsAccepted true", "#elytraChatSpam true", *client); b.c(*WINGS, HEAL)


def table(b, z):
    "A table of stone 5 thick, its top at y 60, and a lower one with its top at y 31 under it and around"
    b.c(f"fill 0 56 {z} 14 60 {z + 14} stone", f"fill -12 30 {z - 12} 40 30 {z + 26} stone", f"fill 0 61 {z} 14 70 {z + 14} air")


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
        ready(b, z, "#elytraAutoJump false"); table(b, z); b.c(f"fill 4 57 {z + 4} 10 60 {z + 10} powder_snow"); b.t(f"#goal 900 {z + 7}"); b.c(f"tp @p 7.5 120 {z + 7}.5 0 0"); b.t("#elytra"); up = b.g.until(flies, 5) is not None; b.c("(1 s)", f"tp @p {5.5 + i % 5} 61.2 {z + 7}.5 0 90"); b.g.do(f"mark down {i}"); b.mark()
        sat = b.g.until(lambda s: not flies(s) and s["pos"][1] < 60, 6) is not None; s = watch(b, 90, STOPS, also=lambda s: flies(s) and s["pos"][1] > 61); ok = s.line == "there" and s.hp > 14; good += ok; notes.append(f"glided before {up}, was in it {sat}: {s}; chat {b.chat()[-4:]}"[:600])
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


SCENES = {f.__name__: f for f in (pit, down, twice, level)}


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--times", type=int, default=5); p.add_argument("--only", default=",".join(SCENES)); ARGS[0] = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b); b.c("forceload add -16 1970 48 2130", "forceload add -16 2380 95 2430", "(3 s)")
        each(b, list(SCENES.items()), ARGS[0].only.split(",")); b.g.stop(); b.s.stop()
