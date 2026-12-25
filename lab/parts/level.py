"""legitMine in a real world: does he get to his level from the surface, stay on it, and go on past lava and caves? level [--n 4] [--fast]"""
import argparse, math, time
from batch import Batch
NETHER = "execute in minecraft:the_nether run "


def stay(b, name, where, level, seconds, fast):
    b.clean(); b.c("item replace entity @p hotbar.0 with diamond_pickaxe[unbreakable={}]", "item replace entity @p hotbar.1 with cobblestone 64", "item replace entity @p hotbar.2 with iron_shovel", "effect give @p fire_resistance infinite 0 true", "effect give @p resistance infinite 4 true", *where, "(8 s)")
    if fast: b.t("#primaryTimeoutMS 3000", "#planAheadPrimaryTimeoutMS 20000", "#planAheadFailureTimeoutMS 25000", "#failureTimeoutMS 5000")
    ore = "ancient_debris" if level > 0 else "diamond_ore deepslate_diamond_ore"; b.t("#legitMine true", f"#mine {ore}"); p, ys, there, off, went = b.pos(), [], None, 0, 0
    for i in range(seconds // 5):
        time.sleep(5); q = b.pos(); ys.append(round(q[1])); went += math.hypot(q[0] - p[0], q[2] - p[2]); p = q
        if there is None and abs(q[1] - level) <= 5: there = 5 * (i + 1)
        if there is not None: off = max(off, abs(q[1] - level))
    ended = b.said("canceling mine"); still = len(set(ys[-6:])) == 1 and went < 5; b.t("#stop")
    b.check(name, "legitMine stays on its level in a real world", there is not None and off <= 12 and not ended, f"on the level after {there} s, then at most {off:.0f} off it, {went:.0f} blocks along, gave up {bool(ended)}, stood still {still}, y {ys}", "gets there, at most 12 off, doesn't give up")
    b.c("execute in minecraft:overworld run tp @p 0 200 0")


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--n", type=int, default=3); a.add_argument("--fast", action="store_true"); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build, **{"level-name": "hills", "level-type": "minecraft\\:normal"})
        for i in range(a.n):
            x, z = 2000 + 1500 * i, -3000 + 900 * i
            b.c(f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}", "(12 s)"); stay(b, f"over-{i + 1}", [f"execute positioned {x} 0 {z} positioned over motion_blocking run tp @p ~.5 ~ ~.5"], -59, 150, a.fast)
            b.c(NETHER + f"forceload add {x - 4} {z - 4} {x + 4} {z + 4}", "(8 s)", NETHER + f"fill {x - 2} 13 {z - 2} {x + 2} 13 {z + 2} netherrack", NETHER + f"fill {x - 1} 14 {z - 1} {x + 1} 16 {z + 1} air"); stay(b, f"nether-{i + 1}", [NETHER + f"tp @p {x}.5 14 {z}.5"], 15, 100, a.fast)
        b.g.stop(); b.s.stop()
