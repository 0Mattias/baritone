"""Building while he holds on to something: vines, ladders, scaffolding, a ladder under water. second_look_hold"""
import argparse, time
from batch import Batch, each
from parts.second_look import watch, shown, want, have, END


def hold(b):
    "Placing blocks while he stands in vines, on a ladder, on scaffolding or in water beside a ladder"
    b.c("forceload add 0 1000 330 1030", "(3 s)"); k = 0
    for kind in ("vines on the ground", "vines on a wall, 4 up", "a ladder, 4 up", "scaffolding, on top", "scaffolding, in the middle", "a ladder in water 3 deep"):
        good, notes = 0, []
        for i in range(3):
            x, z = 6 + k * 18, 1006; k += 1; b.clean(); b.c(f"fill {x - 2} -60 {z - 2} {x + 13} -50 {z + 13} air", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.1 with cobblestone 64", "item replace entity @p hotbar.2 with stone_pickaxe"); y = -60; n = 5
            if kind == "vines on the ground": b.c(f"fill {x} -60 {z} {x + 10} -57 {z} stone", f"fill {x} -60 {z + 1} {x + 10} -59 {z + 1} vine[north=true]"); at = f"{x + 3.5 + i} -60 {z + 1.5}"; box = (x + 2, -60, z + 3, x + 8, -59, z + 3); what, n = "vine", 22
            elif kind.startswith("vines on a wall"): b.c(f"fill {x} -60 {z} {x + 10} -52 {z} stone", f"fill {x} -60 {z + 1} {x + 10} -53 {z + 1} vine[north=true]"); at = f"{x + 3.5 + i} -60 {z + 3.5}"; box = (x + 2, -56, z + 3, x + 8, -56, z + 3); what, n = "vine", 88
            elif kind.startswith("a ladder, "): b.c(f"fill {x} -60 {z} {x + 10} -54 {z} stone", f"fill {x + 5} -60 {z + 1} {x + 5} -55 {z + 1} ladder[facing=south]"); at = f"{x + 2.5 + i} -60 {z + 3.5}"; box = (x + 3, -56, z + 2, x + 7, -56, z + 2); what, n = "ladder", 6
            elif kind == "scaffolding, on top": b.c(f"fill {x + 5} -60 {z + 5} {x + 5} -56 {z + 5} scaffolding[distance=0,bottom=false]"); at = f"{x + 5.5} -55 {z + 5.5}"; box = (x + 3, -55, z + 7, x + 7, -54, z + 7); what = "scaffolding"
            elif kind == "scaffolding, in the middle": b.c(f"fill {x + 5} -60 {z + 5} {x + 5} -56 {z + 5} scaffolding[distance=0,bottom=false]"); at = f"{x + 5.5} -60 {z + 5.5}"; box = (x + 3, -58, z + 7, x + 7, -57, z + 7); what = "scaffolding"
            else: b.c(f"fill {x} -60 {z} {x + 10} -57 {z + 10} stone", f"fill {x + 3} -59 {z + 3} {x + 7} -57 {z + 7} water", f"fill {x + 5} -59 {z + 3} {x + 5} -57 {z + 3} ladder[facing=south,waterlogged=true]"); at = f"{x + 4.5 + i / 2} -57 {z + 4.5}"; box = (x + 3, -57, z + 5, x + 7, -57, z + 5); what, n = "ladder", 3
            b.c(f"tp @p {at} 0 0", "(3 s)"); shown(b, (x, -60, z, x + 10, -53, z + 10), what, n); b.g.do(f"mark hold {k}"); want(b, *box, "cobblestone"); size = (box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)
            s = watch(b, 60, END, still=(lambda: tuple(b.cells(x, -60, z, x + 10, -53, z + 10).values()), 25)); right = have(b, box, "cobblestone"); ok = bool(s.line and "Done" in s.line and right == size and s.hp > 14); good += ok
            left = have(b, (x, -60, z, x + 10, -50, z + 10), what); notes.append(f"start {i + 1}: {s}, {right} of {size} right, {left} of {n} {what} left"); b.t("#stop"); b.c(f"fill {x - 2} -60 {z - 2} {x + 13} -50 {z + 13} air")
        b.check(kind, hold.__doc__, good == 3, f"{good} of 3 done unhurt", "all", notes)


def run(lab, more):
    from parts.second_look import awake
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b); each(b, [("hold", hold)], ["hold"]); b.g.stop(); b.s.stop()
