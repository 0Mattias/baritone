"""Pressed against a small block that hangs or stands in the block his feet or his head are in: known_E7 [--only lantern-fence,...] [--ways N,E,S,W] [--floor full,slab] [--build].
He walks up to it from the south with the key held, as somebody would, then #goto four blocks off that way, with nothing to be broken. A pass: there within 12 s. With --build he then builds a short wall behind it, with the lantern in the plan"""
import argparse, math, re, time
from batch import Batch
from parts import known_K as K
from parts.second_look import awake

H, S = "lantern[hanging=true]", "lantern"
# at his feet, at his head, above that
CASES = {"lantern-fence": (H, "oak_fence", "air"), "lantern-chain": (H, "chain", "stone"), "lantern-wall": (H, "cobblestone_wall", "air"), "lantern-bars": (H, "iron_bars", "air"), "lantern-roof": ("air", H, "stone"), "lantern-chain-roof": ("air", H, "chain"),
         "lantern-stands": (S, "air", "air"), "lantern-stands-low": (S, "air", "stone"), "pot-low": ("flower_pot", "air", "stone"), "head-low": ("skeleton_skull", "air", "stone"), "candle-low": ("candle[candles=4]", "air", "stone"), "repeater-low": ("repeater", "air", "stone"), "chain": ("chain", "chain", "stone"), "chain-roof": ("air", "chain", "stone"), "candle": ("candle[candles=4]", "air", "air"), "head": ("skeleton_skull", "air", "air"),
         "pot": ("flower_pot", "air", "air"), "rod": ("end_rod[facing=up]", "end_rod[facing=down]", "stone"), "fence": ("oak_fence", "air", "air"), "fence-lantern": ("oak_fence", S, "air"), "wall-lantern": ("cobblestone_wall", S, "air"), "cake": ("cake", "air", "air"),
         "stand": ("brewing_stand", "air", "air"), "bell": ("bell[attachment=floor]", "air", "air"), "bell-roof": ("air", "bell[attachment=ceiling]", "stone"), "lectern": ("lectern", "air", "air"), "anvil": ("anvil[facing=east]", "air", "air"), "bamboo": ("bamboo", "bamboo", "bamboo"), "dripstone": ("pointed_dripstone[vertical_direction=up]", "air", "air"),
         "grindstone": ("grindstone[face=floor,facing=east]", "air", "air"), "hung-head": ("skeleton_wall_skull[facing=south]", "air", "air"), "cocoa": ("air", "cocoa[facing=north,age=2]", "air")}
WAY = {"N": (0, -4), "E": (4, 0), "S": (0, 4), "W": (-4, 0), "NE": (3, -3)}
SHUT = {"open": [], "door": [(-2, -1), (-1, -1), (0, -1), (2, -1), (3, -1)], "door-behind": [(-2, -1), (-1, -1), (1, -1), (2, -1)], "niche": [(-1, 0), (1, 0), (0, -1)], "hole": [], "corner": [(1, 0), (0, -1), (1, -1)]}


def scene(b, x, z, case, floor, shut):
    f, h, r = CASES[case]; y = -59 if floor == "slab" else -60; c = [f"fill {x - 7} -60 {z - 7} {x + 7} -54 {z + 7} air", f"fill {x - 7} -64 {z - 7} {x + 7} -61 {z + 7} stone"]
    if floor == "slab": c += [f"fill {x - 7} -60 {z - 7} {x + 7} -60 {z + 7} smooth_stone_slab"]
    c += [f"fill {x + i} -60 {z + k} {x + i} -57 {z + k} bricks" for i, k in SHUT[shut]]
    d = {"door": (1, -1), "door-behind": (0, -1)}.get(shut)
    if d:
        c += [f"setblock {x + d[0]} {a} {z + d[1]} oak_door[facing=north,half={p}]" for a, p in ((-60, "lower"), (-59, "upper"))]
        if floor == "slab": c += [f"setblock {x + d[0]} -60 {z + d[1]} stone", f"setblock {x + d[0]} -59 {z + d[1]} oak_door[facing=north,half=lower]", f"setblock {x + d[0]} -58 {z + d[1]} oak_door[facing=north,half=upper]"]
    if shut == "hole": c += [f"fill {x - 1} -63 {z + 1} {x + 1} -60 {z + 1} air", f"setblock {x} -61 {z + 1} oak_planks"]
    c += [f"setblock {x} {y + 2} {z} {r}", f"setblock {x} {y + 1} {z} {h}", f"setblock {x} {y} {z} {f}"]; b.c(*c, "kill @e[type=item]"); return y


def press(b, x, y, z, shut):
    b.t("#stop"); b.c(f"tp @p {x}.5 {y - (.5 if y == -59 else 0)} {z + 1.65} 180 0", "(0.5 s)"); b.g.do("look 180 0"); b.g.do("down forward"); time.sleep(.9); b.g.do("up forward"); time.sleep(.4)
    if shut == "hole": b.c(f"setblock {x} -61 {z + 1} air", "(0.4 s)")
    return b.g.state()["pos"]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--only", default=",".join(CASES)); a.add_argument("--ways", default="N,E,S,W,NE"); a.add_argument("--floor", default="full"); a.add_argument("--shut", default="open"); a.add_argument("--build", action="store_true"); a.add_argument("--limit", type=float, default=12); a.add_argument("--breaks", action="store_true"); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"===== the {'first' if build == 'new' else 'second'} build named ====="); b = Batch(lab, build); awake(b); n = 0; x, z = 40, 40; b.clean(); b.c("forceload add 0 0 80 80", "gamerule doTileDrops false", "(1 s)")
        for floor in a.floor.split(","):
            for shut in a.shut.split(","):
                for case in a.only.split(","):
                    out, bad = [], 0
                    for w in a.ways.split(","):
                        y = scene(b, x, z, case, floor, shut); b.clean(f"#allowBreak {str(a.breaks).lower()}", "#allowPlace false"); at = press(b, x, y, z, shut); inside = math.floor(at[2]) == z and math.floor(at[0]) == x
                        gx, gz = x + WAY[w][0], z + WAY[w][1]; gy = y; b.mark(); b.t(f"#goto {gx} {gy} {gz}"); t = b.near(gx, gy, gz, a.limit, .6, .8); s = b.g.state()["pos"]; hp = b.hp()
                        out.append(f"{w} from {at[0] - x:.2f},{at[1] - y:.3f},{at[2] - z:.3f}{'' if inside else '(beside)'}: " + (f"{t:.1f} s" if t else f"NOT, at {s[0] - x:.2f},{s[1] - y:.3f},{s[2] - z:.3f}")); bad += not t
                        if not t: lab.say(f"  MISS {floor} {shut} {case} {w}: " + " | ".join(l[11:180] for l in b.chat()[-14:]))
                    n += 1; lab.result(f"{floor}/{shut}/{case}", "away from a small block", not bad, f"{len(out) - bad} of {len(out)}: " + "; ".join(out), "all")
        if a.build:
            for floor in a.floor.split(","):
                for case in a.only.split(","):
                    y = scene(b, x, z, case, floor, "open"); f, h, r = CASES[case]; cells = {(4, 0, 4): f, (4, 1, 4): h, **{(i, k, 0): "bricks" for i in range(9) for k in range(2)}}; cells = {p: c for p, c in cells.items() if c != "air"}
                    K.schem(b, "e7", cells, (9, 2, 5)); b.clean(); b.c("give @p bricks 64"); at = press(b, x, y, z, "open"); b.mark(); b.t(f"#build e7.schem {x - 4} {y} {z - 4}"); t0 = time.monotonic(); done = b.wait("Done building|Unable|gave up|can't", 60)
                    now = b.cells(x - 4, y, z - 4, x + 4, y + 1, z); miss = [p for p, c in cells.items() if not now[x - 4 + p[0], y + p[1], z - 4 + p[2]].startswith(c.split("[")[0])]
                    lab.result(f"build/{floor}/{case}", "a wall behind it, from up against it", bool(done and "Done" in done) and not miss, f"from {at[1] - y:.3f},{at[2] - z:.3f}, {time.monotonic() - t0:.0f} s, {len(miss)} missing, {done}", "done, 0 missing", [] if done and not miss else [" | ".join(l[11:180] for l in b.chat()[-14:])])
        b.g.stop(); b.s.stop()
