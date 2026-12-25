"""What the random worlds found, as checks that can be flown again: finds [lava,vine,...]. The numbers in FINDINGS.md"""
import time
from batch import Batch, each
from parts.batch34 import now


def lava(b):
    "Lava flows to where he stands and thinks"
    lost = []
    for i in range(5):
        z = 9000 + 20 * i; b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)", f"fill -4 -61 {z - 4} 4 -61 {z + 4} stone", f"fill -4 -60 {z - 4} 4 -58 {z + 4} air", "effect give @p instant_health 1 10 true", "(1 s)")
        b.t("#set slowPath true", "#set slowPathTimeoutMS 5000"); k = now(b); b.t(f"#goto 1000 {z}"); time.sleep(.5); said = b.c(f"setblock -1 -60 {z} lava"); time.sleep(5); b.t("#stop")
        time.sleep(1.1); rows = [r for r in b.g.ticks() if r[0] > k]; wet = sum("l" in r[10] for r in rows); b.lab.say(f"{said.strip()}, lava at his feet: {b.passed(f'block 0 -60 {z} lava')}"); lost.append((round(20 - min(r[7] for r in rows), 1), wet)); b.c(f"fill -8 -60 {z - 8} 8 -60 {z + 8} air", "effect clear @p", "effect give @p instant_health 1 10 true", "(2 s)")
    b.t("#set reset all"); b.check("lava", lava.__doc__, all(l <= 8 and w <= 20 for l, w in lost), f"(health lost, ticks in lava) {lost}", "every time at most 8 health lost and a second in it")



def vine(b):
    "Places a block while he stands in a vine, on a ladder or in neither"
    r = {}
    for i, (what, there, at) in enumerate((("nothing", "air", 4), ("a vine", "vine[north=true]", 4), ("a ladder", "ladder[facing=south]", 7), ("a tall vine", "vine[north=true]", 4), ("a tall ladder", "ladder[facing=south]", 7))):
        z, top = 9200 + 20 * i, -57 if "tall" in what else -60; b.c(f"tp @p 0.5 -60 {z + 3}.5", "(2 s)", f"fill -4 -61 {z - 4} 4 -61 {z + 6} stone", f"fill -4 -60 {z - 4} 4 -55 {z + 6} air", f"fill 0 -60 {z - 1} 0 {top} {z - 1} stone", f"fill 0 -60 {z} 0 {top} {z} {there}", "clear @p", "item replace entity @p hotbar.0 with cobblestone 64", f"tp @p 0.5 -60 {z}.{at} 0 0", "(1 s)")
        b.t("#sel clear", f"#sel 1 -1 -60 {z + 2}", f"#sel 2 1 -60 {z + 2}", "#sel fill cobblestone"); t0 = time.monotonic(); n = 0
        while time.monotonic() - t0 < 20 and n < 3: time.sleep(.25); n = sum(b.passed(f"block {x} -60 {z + 2} cobblestone") for x in (-1, 0, 1))
        r[what] = (n, round(time.monotonic() - t0, 1)); b.lab.say(f"{what}: {r[what]}, {b.c('data get entity @p Inventory[0]').strip()[-90:]}"); b.t("#stop"); b.c("(1 s)")
    b.check("vine", vine.__doc__, all(n == 3 for n, _ in r.values()), f"(blocks of 3, seconds) {r}", "3 of 3 within 20 s each time")

def corner(b):
    "Around a corner and up a step, with lava beside the step. Where he is in his stride as he gets there makes the difference"
    lost = []
    for i in range(8):
        # nothing above the walls, or he waits before he jumps. behind the step there's something to dig, so he lets go of the keys as he lands. the lava has run as far as it can, so it stays beside the step. every other time from the other side
        z, m = 9400 + 24 * i, 1 if i % 2 else -1; X = lambda x: x * m
        f = lambda x1, y1, z1, x2, y2, z2, w: f"fill {X(x1)} {y1} {z + z1} {X(x2)} {y2} {z + z2} {w}"
        b.c("effect clear @p", f"tp @p {X(8)}.5 -60 {z}.5", "(2 s)", f(-6, -61, -9, 11, -61, 3, "stone"), f(-6, -58, -9, 11, -55, 3, "air"), f(-6, -60, -9, 11, -59, 3, "stone"), f(0, -60, 0, 9, -59, 0, "air"), f(0, -59, -1, 0, -59, -7, "air"), f(-6, -58, -2, 11, -57, -2, "stone"), f(1, -58, -1, 1, -57, -1, "stone"), f(0, -59, -2, 0, -58, -2, "dirt"), f(-4, -59, -1, -1, -59, -1, "air"), f(-1, -59, 0, -1, -59, 0, "air"), f"tp @p {X(8) + .3 + .055 * (i // 2):.3f} -60 {z}.5 90 0", f"setblock {X(-4)} -59 {z - 1} lava", "effect give @p instant_health 1 10 true", "(6 s)")
        beside = b.passed(f"block {X(-1)} -59 {z - 1} lava"); dry = b.passed(f"block 0 -59 {z - 1} air"); b.t("#set allowPlace false", "#set allowSprint false"); k = now(b); b.t(f"#goto 0 -59 {z - 6}"); b.g.until(lambda s: s["pos"][2] < z - 5, 20); time.sleep(.5); b.t("#stop")
        rows = [r for r in b.g.ticks() if r[0] > k]; fell = sum(max(0, p[7] - q[7]) for p, q in zip(rows, rows[1:])); end = rows[-1][3]; lost.append((round(fell, 1), beside and dry, round(end[2] - z, 1), len(rows)))
        b.lab.say(f"corner {i}: lost {fell}, lava beside the step {beside}, the step itself dry {dry}, ends at {end}, {len(rows)} ticks")
    b.t("#set reset all"); ready = all(r[1] for r in lost); b.check("corner", corner.__doc__, None if not ready else all(r[0] == 0 and r[2] <= -3 for r in lost), f"(health lost, scene right, z, ticks) {lost}", "there every time, no health lost")


def run(lab, more):
    only = more[0].split(",") if more and not more[0].startswith("-") else None
    for build in ("new", "old"):
        if lab.jars.get(build): b = Batch(lab, build); each(b, [("lava", lava), ("vine", vine), ("corner", corner)], only); b.g.stop(); b.s.stop(); time.sleep(3)
