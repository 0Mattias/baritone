"""Powder snow: out of it when he has fallen in, and never into it by himself. snow [--times 3] [--only in,past,thin,shaft]"""
import argparse
from batch import Batch, each
from parts.second_look import watch, shown

ARGS = [None]


def scene(b, k, fill):
    x, z = 6 + k % 12 * 24, 1006 + k // 12 * 24; b.clean(); b.c(f"fill {x - 2} -60 {z - 2} {x + 20} -57 {z + 14} air", f"fill {x - 2} -56 {z - 2} {x + 20} -44 {z + 14} air", f"fill {x - 2} -60 {z - 2} {x + 20} -56 {z + 14} stone", *[f.format(x=x, z=z, x1=x + 3, x2=x + 9, z1=z + 3, z2=z + 9) for f in fill]); return x, z


def fly(b, name, k, fill, at, to, hands, n):
    good, notes = 0, []
    for i in range(ARGS[0].times):
        x, z = scene(b, k * ARGS[0].times + i, fill)
        for j, h in enumerate(hands): b.c(f"item replace entity @p hotbar.{j} with {h}")
        b.c(f"tp @p {x + at[0] + i * .3} {at[1]} {z + at[2]} 0 0", "(3 s)"); shown(b, (x, -60, z, x + 12, -56, z + 12), "powder_snow", n); hp = b.hp(); b.g.do(f"mark {name} {i}"); b.mark(); b.t(f"#goto {x + to[0]} -55 {z + to[1]}")
        s = watch(b, 60, r"Unable|No path|couldn't get|Can't", also=lambda s: s["pos"][0] > x + to[0] - .5 and s["pos"][1] > -55.2 and "g" in s["flags"]); ok = s.line == "there" and s.hp > hp - 4; good += ok; notes.append(f"{s}, {hp:.0f} at the start; chat {b.g.chat(b.marked)[-3:]}"[:420]); b.t("#stop"); b.c("effect give @p instant_health 1 5", "(1 s)")
    b.check(name, SCENES[name][0], good == ARGS[0].times, f"{good} of {ARGS[0].times}", "all out within 60 s, at most 4 health lost", notes)


PIT = ["fill {x1} -59 {z1} {x2} -56 {z2} powder_snow"]
SCENES = {
    "in": ("Four deep in powder snow, with a few blocks and a shovel", PIT, (6.2, -55, 6.5), (14, 6), ("cobblestone 16", "iron_shovel"), 196),
    "bare": ("Four deep in powder snow, with bare hands", PIT, (6.2, -55, 6.5), (14, 6), (), 196),
    "one": ("Four deep in powder snow, one block wide", ["fill {x1} -59 {z1} {x1} -56 {z1} powder_snow"], (3.4, -55, 3.5), (14, 6), (), 4),
    "past": ("A field of powder snow in the way", ["fill {x} -57 {z1} {x2} -56 {z2} powder_snow"], (1.5, -55, 1.5), (14, 11), ("cobblestone 16",), 140),
    "thin": ("A strip of powder snow right across", ["fill {x1} -58 {z} {x1} -56 {z2} powder_snow", "fill {x1} -58 {z2} {x1} -56 {z2} powder_snow"], (0.8, -55, 5.5), (14, 5), (), 30),
}


def wing(b):
    "#elytra from the bottom of a pit of powder snow"
    good, notes = 0, []
    for i in range(ARGS[0].times):
        x, z = scene(b, 24 + i, PIT if i else ["fill {x1} -58 {z1} {x2} -56 {z2} powder_snow"]); b.c("item replace entity @p armor.chest with elytra", "item replace entity @p hotbar.0 with firework_rocket 64", "item replace entity @p hotbar.1 with cobblestone 16"); b.t("#elytraTermsAccepted true", "#elytraAutoJump true")
        b.c(f"tp @p {x + 6.2 + i * .3} -55 {z + 6.5} 0 0", "(3 s)"); shown(b, (x, -60, z, x + 12, -56, z + 12), "powder_snow", 147); b.g.do(f"mark wing {i}"); b.mark(); b.t(f"#goal {x + 6} -50 {z + 900}", "#elytra")
        s = watch(b, 60, r"Unable|No path|Failed|failed|Can't", also=lambda s: s["pos"][1] > -50); ok = s.line == "there" and s.hp > 14; good += ok; notes.append(f"{s}; chat {b.g.chat(b.marked)[-4:]}"[:520]); b.t("#stop"); b.c("effect give @p instant_health 1 5", f"tp @p {x} -55 {z}", "(2 s)")
    b.check("wing", wing.__doc__, good == ARGS[0].times, f"{good} of {ARGS[0].times}", "in the air within 60 s, at most 6 health lost", notes)


def run(lab, more):
    from parts.second_look import awake
    p = argparse.ArgumentParser(); p.add_argument("--times", type=int, default=3); p.add_argument("--only", default=",".join([*SCENES, "wing"])); ARGS[0] = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b); b.c("forceload add 0 1000 300 1080", "(3 s)")
        each(b, [(n, (lambda n, k: lambda b: fly(b, n, k, *SCENES[n][1:]))(n, k)) for k, n in enumerate(SCENES)] + [("wing", wing)], ARGS[0].only.split(",")); b.g.stop(); b.s.stop()
