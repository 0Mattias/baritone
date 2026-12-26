"""One look at what he does: probe"""
import time
from batch import Batch
from parts import night


def run(lab, more):
    lab.nothing_to_judge = True
    b = Batch(lab, "new"); b.c("forceload add -16 5984 47 6215", "(8 s)"); w, h, l = 6, 4, 6
    b.clean(); b.c("fill -10 -60 5990 30 -40 6035 air", "fill -10 -61 5990 30 -61 6035 stone", *night.KIT); night.hut(b, 0, 6020, w, h, l, "cobblestone", "oak_slab")
    b.c("tp @p 2.5 -60 6002.5", "(3 s)"); b.mark(); night.paste(b, "0 -60 6020", f"{w - 1} {-60 + h} {6020 + l - 1}", "0 -60 6000")
    for i in range(4):
        time.sleep(8); s = b.g.state(); lab.say(f"{s}"); lab.say(str(b.g.around(s["pos"])))
        lab.say(" ".join(f"{t[3][0]:.2f},{t[3][1]:.2f},{t[3][2]:.2f}/{t[5]:.0f}/{t[6]:.0f}/{t[10]}" for t in b.g.ticks()[-14:]))
    lab.say(b.differ((0, -60, 6000, 5, -56, 6005), "cobblestone|air|oak_slab")); lab.say(" | ".join(b.chat()[-30:])[-3000:])
    for g in lab.games: g.stop()
