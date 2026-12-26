"""legitMine in a hole in bedrock, 9 x 9 and 13 deep, with stairs up: second_look_bowl [plateau,ring]. plateau: nothing on the level can be reached at all. ring: over a rim 12 wide and down again on the other side"""
import time
from batch import Batch, each
from parts.batch34 import now
F = -60

def scene(b, wide, x):
    b.c("effect clear @p", "gamemode creative @p", f"tp @p {x} {F + 20} 0", "(3 s)")
    w = 4 + wide
    for y in range(F - 1, F + 14, 3): b.c(f"fill {x - w} {y} {-w} {x + w} {min(y + 2, F + 13)} {w} bedrock")
    b.c(f"fill {x - 4} {F} -4 {x + 4} {F + 13} 4 air")
    way = [(-4 + i, -4) for i in range(8)] + [(4, -4 + i) for i in range(8)]
    for i, (dx, dz) in enumerate(way[:14]): b.c(f"setblock {x + dx} {F + i} {dz} bedrock")
    b.c("clear @p", "give @p diamond_pickaxe", "gamemode survival @p", f"tp @p {x}.5 {F} 0.5", "effect give @p instant_health 1 10 true", "(1 s)")
    b.t("#set legitMine true"); b.t(f"#set legitMineYLevel {F}"); time.sleep(.3)
    k = now(b); m = b.g.mark(); b.t("#mine diamond_ore"); out = bool(b.g.until(lambda s: max(abs(s["pos"][0] - x), abs(s["pos"][2])) > w + 3, 60)); b.t("#stop"); time.sleep(.5)
    rows = [q for q in b.g.ticks() if q[0] > k]; ys = [q[3][1] for q in rows]; far = max(max(abs(q[3][0] - x), abs(q[3][2])) for q in rows)
    b.t("#set reset all"); b.t("#set chatDebug true")
    return out, round(max(ys) - F, 1), round(far, 1), round(len(rows) / 20, 1)

def run(lab, more):
    lab.nothing_to_judge = True
    for build in ("new", "old"):
        if lab.jars.get(build):
            b = Batch(lab, build)
            for n, (name, wide) in enumerate((("plateau", 45),) * 3):
                r = scene(b, wide, 3000 + 400 * n); lab.say(f"{build} {name}: (got away, blocks up, blocks away, seconds) {r}")
            b.g.stop(); b.s.stop(); time.sleep(3)
