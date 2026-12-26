"""Whether a build ends the way its plan says: doors, trapdoors, rails, chests. known_F [door,gate,rooms,open,rails,slope,chests] [--n N]"""
import argparse, time
from batch import Batch, each
Z = 27000


def paste(b, box, to, items, start, seconds=120):
    """Copies box (x1 y1 z1 x2 y2 z2) to where its first corner is to be. What differs in the end, how long it took and what was said"""
    x, y, z, X, Y, W = box; dx, dy, dz = (to[i] - box[i] for i in range(3))
    b.clean("#allowInventory true"); b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with diamond_axe", *(f"give @p {i} 64" for i in items), f"tp @p {start[0]}.5 {start[1]} {start[2]}.5", "(3 s)")
    want = b.cells(*box); b.t(f"#sel 1 {x} {y} {z}", f"#sel 2 {X} {Y} {W}", f"#sel copy {x} {y} {z}"); time.sleep(1); b.mark(); b.t(f"#sel paste {to[0]} {to[1]} {to[2]}"); t = time.monotonic(); d = b.wait(r"Done building|Pausing", seconds); t = time.monotonic() - t; time.sleep(1); b.t("#stop"); time.sleep(.5)
    have = b.cells(x + dx, y + dy, z + dz, X + dx, Y + dy, W + dz)
    diff = [f"{p[0] - x} {p[1] - y} {p[2] - z}: {have[p[0] + dx, p[1] + dy, p[2] + dz]} is to be {w}" for p, w in want.items() if have[p[0] + dx, p[1] + dy, p[2] + dz] != w]
    dug = b.fill(f"fill 0 -61 {Z} 60 -61 {Z + 40} glass replace air"); b.c(f"fill 0 -61 {Z} 60 -61 {Z + 40} stone")
    return diff, f"{t:.0f} s, {'done' if d and 'Done' in str(d) else d or 'never done'}" + (f", {dug} dug" if dug else "") + "".join(" | " + s for s in b.said("Left|no way to place|Unable")), t


def floor(b): b.c(f"fill 0 -60 {Z} 60 -50 {Z + 40} air", f"fill 0 -63 {Z} 60 -61 {Z + 40} stone", "kill @e[type=item]")


def hut(b, x, z, door, carpets=True, two=False):
    "7 long, 5 deep, with a door in the middle of the north side, and one between two rooms"
    b.c(f"fill {x} -60 {z} {x + 6} -57 {z + 4} oak_planks", f"fill {x + 1} -60 {z + 1} {x + 5} -58 {z + 3} air", *([f"fill {x + 3} -60 {z + 1} {x + 3} -58 {z + 3} oak_planks"] if two else []))
    for X, Y, side in [(x + (1 if two else 3), z, "south")] + ([(x + 3, z + 2, "east")] if two else []):
        b.c(f"setblock {X} -60 {Y} oak_door[facing={side},half=lower,open={door}]", f"setblock {X} -59 {Y} oak_door[facing={side},half=upper,open={door}]")
    if carpets: b.c(f"fill {x + 1} -60 {z + 1} {x + 5} -60 {z + 3} red_carpet replace air")


def many(b, name, doc, scene, n, mark="all"):
    good, notes = 0, []
    for i in range(n):
        floor(b); diff, say, _ = scene(b); good += not diff; notes.append(say + "".join(" | " + d for d in diff[:6]))
    b.check(name, doc, good == n, f"{good} of {n} to the letter", mark, notes)


def door(b):
    hut(b, 10, Z + 10, "false"); hut(b, 30, Z + 10, "false", False); return paste(b, (10, -60, Z + 10, 16, -57, Z + 14), (30, -60, Z + 10), ["red_carpet", "oak_planks", "oak_door", "dirt"], (33, -60, Z + 4))
def rooms(b):
    hut(b, 10, Z + 10, "false", True, True); hut(b, 30, Z + 10, "false", False, True); return paste(b, (10, -60, Z + 10, 16, -57, Z + 14), (30, -60, Z + 10), ["red_carpet", "oak_planks", "oak_door", "dirt"], (31, -60, Z + 4))
def whole(b):
    hut(b, 10, Z + 10, "false", True, True); return paste(b, (10, -60, Z + 10, 16, -57, Z + 14), (30, -60, Z + 10), ["red_carpet"] + ["oak_planks"] * 3 + ["oak_door", "dirt", "dirt"], (31, -60, Z + 4))
def gate(b):
    for x, c in ((10, True), (30, False)):
        b.c(f"fill {x} -60 {Z + 10} {x + 6} -60 {Z + 14} oak_fence", f"fill {x + 1} -60 {Z + 11} {x + 5} -60 {Z + 13} {'red_carpet' if c else 'air'}", f"setblock {x + 3} -60 {Z + 10} oak_fence_gate[facing=south]")
    return paste(b, (10, -60, Z + 10, 16, -60, Z + 14), (30, -60, Z + 10), ["red_carpet", "oak_fence", "oak_fence_gate", "dirt"], (33, -60, Z + 4))
def opened(b):
    b.c(f"setblock 10 -60 {Z + 10} oak_door[facing=south,half=lower,open=true]", f"setblock 10 -59 {Z + 10} oak_door[facing=south,half=upper,open=true]", f"setblock 12 -60 {Z + 10} oak_fence_gate[facing=south,open=true]",
        f"setblock 14 -60 {Z + 10} oak_trapdoor[facing=south,half=bottom,open=true]", f"setblock 17 -60 {Z + 10} oak_planks", f"setblock 16 -60 {Z + 10} spruce_trapdoor[facing=west,half=top,open=true]", f"setblock 18 -60 {Z + 10} barrel[facing=up]", f"fill 10 -60 {Z + 12} 18 -60 {Z + 12} oak_planks", f"setblock 12 -59 {Z + 12} oak_trapdoor[facing=north,half=bottom,open=true]", f"setblock 15 -59 {Z + 12} oak_trapdoor[facing=north,half=bottom,open=false]")
    return paste(b, (10, -60, Z + 10, 18, -59, Z + 12), (30, -60, Z + 10), ["oak_door", "oak_fence_gate", "oak_trapdoor", "spruce_trapdoor", "barrel", "oak_planks", "dirt"], (33, -60, Z + 6))
def track(b, cells):
    for _ in range(2): b.c(*(f"setblock {x} {y} {z} {kind}[shape={s}]" for x, y, z, kind, s in cells)) # the second time they stand the way they should
    b.c("(1 s)")
def rails(b):
    "A ring with four corners, and an S beside it"
    z = Z + 10; c = [(10, -60, z, "rail", "south_east"), (15, -60, z, "rail", "south_west"), (10, -60, z + 4, "rail", "north_east"), (15, -60, z + 4, "rail", "north_west")] + [(x, -60, q, "rail", "east_west") for x in range(11, 15) for q in (z, z + 4)] + [(x, -60, q, "rail", "north_south") for x in (10, 15) for q in range(z + 1, z + 4)]
    c += [(17, -60, z, "rail", "north_south"), (17, -60, z + 1, "rail", "north_east"), (18, -60, z + 1, "rail", "south_west"), (18, -60, z + 2, "rail", "north_east"), (19, -60, z + 2, "rail", "south_west"), (19, -60, z + 3, "rail", "north_south")]
    track(b, c); return paste(b, (10, -60, z, 19, -60, z + 4), (30, -60, z), ["rail", "dirt"], (28, -60, Z + 8))
def slope(b):
    "Up over a hill and down again, half of it powered, and one that goes round a corner at its foot"
    z = Z + 10; b.c(f"fill 13 -60 {z} 17 -60 {z} stone", f"fill 14 -59 {z} 16 -59 {z} stone")
    c = [(11, -60, z, "rail", "east_west"), (12, -60, z, "rail", "ascending_east"), (13, -59, z, "powered_rail", "ascending_east"), (14, -58, z, "rail", "east_west"), (15, -58, z, "powered_rail", "east_west"), (16, -58, z, "rail", "east_west"), (17, -59, z, "rail", "ascending_west"), (18, -60, z, "powered_rail", "ascending_west"), (19, -60, z, "rail", "south_west"), (19, -60, z + 1, "rail", "north_south"), (10, -60, z, "rail", "south_east"), (10, -60, z + 1, "rail", "north_south")]
    track(b, c); return paste(b, (10, -60, z, 19, -58, z + 1), (30, -60, z), ["rail", "powered_rail", "stone", "dirt"], (28, -60, Z + 8))
def chests(b, small=True):
    "A big chest, where nothing is, and where two small ones stand"
    z = Z + 10; b.c(f"setblock 10 -60 {z} chest[facing=north,type=left]", f"setblock 11 -60 {z} chest[facing=north,type=right]")
    if small: b.c(f"setblock 30 -60 {z} chest[facing=north]", f"setblock 31 -60 {z} chest[facing=north]", f"item replace block 30 -60 {z} container.0 with diamond 5")
    return paste(b, (10, -60, z, 11, -60, z), (30, -60, z), ["chest", "dirt"], (30, -60, Z + 6), 60)


def snow(n):
    def f(b):
        z = Z + 10; b.c(*(f"fill {x} -60 {z} {x} {-61 + i} {z + 2} stone" for q in (10, 30) for i in range(1, 4) for x in [q + i]), *(f"fill {10 + i} {-60 + i} {z} {10 + i} {-60 + i} {z + 2} snow[layers={n}]" for i in range(4)))
        return paste(b, (10, -60, z, 13, -57, z + 2), (30, -60, z), ["snow"] * 3 + ["stone", "dirt"], (28, -60, z + 1), 180)
    return f


def small(b):
    "Two small chests with something in them where a big one goes: they stay whole, and he says so"
    floor(b); diff, say, _ = chests(b); kept = b.passed(f"items block 30 -60 {Z + 10} container.0 diamond"); said = bool(b.said("small chests")); b.check("chests", small.__doc__, kept and said, f"kept {kept}, said {said}", "both", [say, *diff])


SCENES = [("door", "Carpets in a hut that he goes into through its door", door), ("rooms", "The same with a door between two rooms", rooms), ("whole", "The whole hut with two rooms", whole), ("gate", "Carpets in a pen with a gate", gate), ("open", "Doors, a gate and trapdoors that are to stand open", opened),
          ("rails", rails.__doc__, rails), ("slope", slope.__doc__, slope), ("big", "A big chest where nothing is", lambda b: chests(b, False)), ("snow3", "Three layers of snow up four steps", snow(3)), ("snow4", "Four layers of snow up four steps", snow(4))]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?"); p.add_argument("--n", type=int, default=5); a = p.parse_args(more)
    for build in ("new", "old"):
        if build == "old" and not lab.jars.get("old"): break
        b = Batch(lab, build); b.c(f"forceload add 0 {Z} 60 {Z + 40}", "(3 s)")
        each(b, [(n if build == "new" else n, lambda b, n=n, d=d, f=f: many(b, n if build == "new" else n + " before", d, f, a.n)) for n, d, f in SCENES] + [("chests", small)], a.only.split(",") if a.only else None); b.g.stop(); b.s.stop()
