"""A vine at a step down, and #farm with something in the only way: known_N vine,corner,farm [--times 5]. New against old"""
import argparse, time
from batch import Batch, each
from parts import known_G, known_H

TIMES = 5


def vine(b):
    "Up onto a block with a vine and down again under a low roof"
    for what, state in (("vine", "vine[south=true]"), ("ladder", "ladder[facing=north]"), ("nothing", "air")):
        for name, turn in (("straight", False), ("around the corner", True)):
            runs = []; b.walk()
            for i in range(TIMES):
                X, Z = 6800 + 24 * i, 100  # along x: floor 0, one up at 3, down again at 4. three high everywhere but over the block with the vine
                b.c(f"fill {X - 2} -60 {Z - 6} {X + 10} -50 {Z + 6} air", f"fill {X - 1} -60 {Z - 2} {X + 8} -54 {Z + 2} stone", f"fill {X} -59 {Z} {X + 7} -57 {Z} air", f"setblock {X + 3} -59 {Z} stone", f"fill {X + 3} -56 {Z} {X + 3} -55 {Z} air",
                    *([f"fill {X} -59 {Z} {X + 2} -57 {Z} stone", f"fill {X + 3} -59 {Z - 5} {X + 3} -55 {Z - 1} air", f"fill {X + 3} -60 {Z - 5} {X + 3} -60 {Z - 1} stone"] if turn else []),
                    f"fill {X + 3} -58 {Z} {X + 3} -56 {Z} {state}", f"tp @p {X + 3.5 if turn else X + .5} -59 {Z - 3.5 if turn else Z + .5} {0 if turn else -90} 0", "(1 s)")
                b.t(f"#goto {X + 7} -59 {Z}"); runs.append(known_G.there(b, X + 7, -59, Z, 25)); b.t("#stop")
            known_G.tell(b, f"vine {what} {name}", f"{vine.__doc__}: {what}, {name}", runs)


def corner(b):
    "At a run into a vine on the wall ahead, then around the corner and down a step under a low roof"
    for what, state in (("vine", "vine[south=true]"), ("ladder", "ladder[facing=north]"), ("nothing", "air")):
        runs = []; b.walk()
        for i in range(4 * TIMES):
            X, Z = 6800 + 24 * (i % 5), 100  # the way along z has its floor one higher than the one along x
            b.c(f"fill {X - 2} -60 {Z - 12} {X + 10} -50 {Z + 6} air", f"fill {X + 1} -60 {Z - 12} {X + 8} -54 {Z + 2} stone", f"fill {X + 3} -58 {Z - 11} {X + 3} -56 {Z} air", f"fill {X + 3} -55 {Z} {X + 3} -55 {Z} air", f"fill {X + 4} -59 {Z} {X + 7} -57 {Z} air",
                f"fill {X + 3} -58 {Z} {X + 3} -56 {Z} {state}", f"tp @p {X + 3.35 + .1 * (i % 4)} -58 {Z - 10.5 + .27 * (i % 11)} 0 0", "(1 s)")
            b.t(f"#goto {X + 7} -59 {Z}"); runs.append(known_G.there(b, X + 7, -59, Z, 25)); b.t("#stop")
        known_G.tell(b, f"corner {what}", f"{corner.__doc__}: {what}", runs)


def farm(b):
    "#farm, a shulker in the only way for 80 s"
    good, notes = 0, []
    for k in range(TIMES):
        z = 23000 + 60 * k; b.c("gamemode spectator @p", f"forceload add -8 {z - 8} 48 {z + 24}", f"tp @p 1.5 -50 {z}.5", "(3 s)"); t0 = b.g.state()["tick"]; ok, what = known_H.farm(b, z); good += bool(ok); notes.append(f"{'+' if ok else '-'} {what}")
        rows = [p for p in b.g.ticks() if p[0] >= t0]; b.lab.say(f"  {k + 1} {notes[-1]}: " + " | ".join(f"{(p[0] - t0) // 20} s {p[3][0]:.1f} {p[3][1]:.1f} {p[3][2] - z:.1f} hp {p[7]:.0f}" for p in rows[::60])[:1500]); b.lab.say("  " + " | ".join(l[-150:] for l in b.chat())[:3500]); b.c("forceload remove all", "forceload add 6780 90 6920 110")
    b.check("farm", farm.__doc__, good == TIMES, f"{good} of {TIMES}: {' / '.join(notes)}", "all")


def run(lab, more):
    global TIMES
    a = argparse.ArgumentParser(); a.add_argument("only"); a.add_argument("--times", type=int, default=5); a = a.parse_args(more); TIMES = known_G.TIMES = a.times
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build); b.c("forceload add 6780 80 6920 110", "(4 s)"); lab.say(f"=== {build}")
        each(b, [(n, globals()[n]) for n in a.only.split(",")]); b.g.stop(); b.s.stop(); time.sleep(3)
