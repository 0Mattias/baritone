"""Walking past, off and out of things: known_G wire,lid,ladder,web,magma,worn [--times 5]. New against old"""
import argparse, math, re, time
from batch import Batch, each

TIMES = 5


def there(b, x, y, z, seconds):
    b.c("effect give @p instant_health 1 4 true"); b.g.until(lambda s: s["hp"] >= 20, 3); b.mark(); t0 = time.monotonic(); hp = [20.0]
    def ok(s): hp[0] = min(hp[0], s["hp"]); return math.floor(s["pos"][0]) == x and math.floor(s["pos"][2]) == z and abs(s["pos"][1] - y) < .6 and "o" not in s["flags"] or s["hp"] <= 0
    t = b.g.until(ok, seconds); return (t if hp[0] > 0 else None), hp[0], len(b.said("taken too long"))


def burns(b, t0):
    "Every loss of health: where he was then, and how"
    rows = [p for p in b.g.ticks() if p[0] >= t0]
    return [f"{q[0] - t0} at {q[3][0]:.2f} {q[3][1]:.2f} {q[3][2]:.2f} {p[10]}>{q[10]}" for p, q in zip(rows, rows[1:]) if q[7] < p[7]]


def tell(b, name, doc, runs, mark="all, unhurt"):
    good = sum(r[0] is not None for r in runs); secs = [r[0] for r in runs if r[0] is not None]
    b.check(name, doc, good == len(runs) and all(r[1] >= 20 for r in runs), f"{good} of {len(runs)}, {sum(secs) / max(1, len(secs)):.1f} s each, {sum(20 - r[1] for r in runs):.0f} health lost, {sum(r[2] for r in runs)} times 'taken too long'", mark, [" ".join(f"{r[0]:.1f}" if r[0] else "-" for r in runs)])


def nodrops(b):
    "Past the wire of a trap, and what he digs drops nothing"
    b.c("gamerule doTileDrops false")
    try: wire(b, "nodrops", nodrops.__doc__)
    finally: b.c("gamerule doTileDrops true")


def wire(b, name="wire", doc="Past the wire of a trap, from both sides"):
    b.clean("#allowPlace false"); shot, runs, deep = 0, [], []; b.c("tp @p 4201.5 -60 -8.5", "(4 s)")
    arrows = lambda: int((re.search(r"count: (\d+)", b.c("data get block 4206 -60 -2 Items")) or [0, 0])[1])
    for i in range(TIMES):
        b.c("""fill 4200 -60 -3 4212 -57 5 stone
fill 4200 -60 1 4212 -59 1 air
setblock 4206 -60 0 tripwire_hook[facing=south,attached=true]
setblock 4206 -60 2 tripwire_hook[facing=north,attached=true]
setblock 4206 -60 1 tripwire[north=true,south=true,attached=true]
setblock 4206 -60 -2 dispenser[facing=up]{Items:[{Slot:0b,id:"minecraft:arrow",count:64}]}""", "item replace entity @p hotbar.0 with iron_pickaxe", "effect give @p instant_health 1 4 true")
        a, z = ((4201, 4211), (4211, 4201))[i % 2]; b.c(f"tp @p {a}.5 -60 1.5 {-90 if a < z else 90} 0", "(2.5 s)"); full = arrows(); t0 = b.g.state()["tick"]; b.t(f"#goto {z} -60 1"); r = there(b, z, -60, 1, 60); b.t("#stop"); n = full - arrows(); shot += n > 0; runs.append(r)
        in_it = [min(p[3][2] + .3, 2) - 1 if p[3][2] < 1 else 2 - (p[3][2] - .3) for p in b.g.ticks() if p[0] >= t0 and 4205.7 < p[3][0] < 4207.3 and (.7 < p[3][2] < 2.3)]; deep.append(max(in_it, default=0)); b.c("kill @e[type=arrow]", "kill @e[type=item]")
    good = sum(r[0] is not None for r in runs); b.check(name, doc, good == TIMES and not shot, f"{good} of {TIMES} arrive, shot at {shot} times", "all, never", ["how far in: " + " ".join(f"{d:.2f}" for d in deep), "seconds: " + " ".join(f"{r[0]:.1f}" if r[0] else "-" for r in runs)])


def lid(b):
    "Out of water with something on it"
    for what in ("red_carpet", "lily_pad"):
        for name, wide, whole in (("a pool", 5, True), ("a shaft", 1, True), ("half of a pool", 5, False)):
            runs = []
            for i in range(TIMES):
                X, Z = 6000 + 16 * (i % 8), 100 if what == "lily_pad" else 140; b.walk("#allowBreak true"); b.c(f"fill {X - 2} -60 {Z - 2} {X + wide + 1} -50 {Z + wide + 1} air", f"fill {X - 2} -60 {Z - 2} {X + wide + 1} -57 {Z + wide + 1} stone", f"fill {X} -60 {Z} {X + wide - 1} -57 {Z + wide - 1} water", f"fill {X} -56 {Z} {X + (wide - 1 if whole else wide // 2)} -56 {Z + wide - 1} {what}", "kill @e[type=item]", f"tp @p {X + .5} -60 {Z + .5} 0 0", "(1 s)")
                b.t(f"#goto {X + wide} -56 {Z}"); runs.append(there(b, X + wide, -56, Z, 45)); b.t("#stop")
            tell(b, f"lid {what} {name}", f"{lid.__doc__}: {what}, {name}", runs)
    runs = []; b.walk()
    for i in range(TIMES):
        X, Z = 6000, 180; b.c(f"fill {X - 2} -60 {Z - 2} {X + 10} -58 {Z + 2} stone", f"fill {X} -60 {Z - 1} {X + 8} -58 {Z + 1} water", f"fill {X} -57 {Z - 1} {X + 8} -57 {Z + 1} red_carpet", f"tp @p {X - .5} -57 {Z + .5} -90 0", "(1 s)"); b.t(f"#goto {X + 9} -57 {Z}"); runs.append(there(b, X + 9, -57, Z, 30)); b.t("#stop")
    tell(b, "lid over", "Over a pool with carpets on it", runs)


def ladder(b):
    "Down where the way ends above the floor"
    for what, air in (("ladder", 1), ("ladder", 2), ("ladder", 3), ("vine", 3), ("ladder", 0)):
        for name in ("shaft", "wall"):
            runs = []; b.walk()
            for i in range(TIMES):
                X, Z = 6200 + 24 * i, 100; state = "ladder[facing=east]" if what == "ladder" else "vine[west=true]"
                b.c(f"fill {X - 4} -60 {Z - 4} {X + 8} -40 {Z + 4} air", *([f"fill {X - 4} -60 {Z - 2} {X + 2} -50 {Z + 2} stone", f"fill {X} -60 {Z} {X} -50 {Z} air", f"fill {X} -60 {Z} {X + 8} -59 {Z} air"] if name == "shaft" else [f"fill {X - 4} -60 {Z - 2} {X - 1} -50 {Z + 2} stone"]),
                    f"fill {X} {-60 + air} {Z} {X} -50 {Z} {state}", f"tp @p {X - 1.5} -49 {Z + .5} -90 0", "(1 s)")
                b.t(f"#goto {X + 6} -60 {Z}"); runs.append(there(b, X + 6, -60, Z, 25)); b.t("#stop"); time.sleep(.3)
            tell(b, f"ladder {what} {air} {name}", f"{ladder.__doc__}: {what}, {air} above it, {name}", runs)


def web(b):
    "Out of a cobweb, with a step up beside it and a level way round"
    for deep in (1, 2):
        runs = []; b.walk("#allowBreak true")
        for i in range(TIMES):
            X, Z = 6400 + 24 * i, 100; b.c(f"fill {X - 3} -60 {Z - 4} {X + 8} -55 {Z + 4} air", f"fill {X + 1} -60 {Z} {X + 6} -60 {Z} stone", f"fill {X} -60 {Z} {X} {-61 + deep} {Z} cobweb", f"tp @p {X + .5} -60 {Z + .5} -90 0", "(1 s)")
            b.t(f"#goto {X + 6} -59 {Z}"); runs.append(there(b, X + 6, -59, Z, 90)); b.t("#stop")
        tell(b, f"web {deep}", f"{web.__doc__}, {deep} high", runs)


def magma(b):
    "Along, up and down magma that he may walk on"
    b.walk("#allowWalkOnMagmaBlocks true", "#allowDiagonalDescend true", "#allowDiagonalAscend true", "#allowParkour false"); y0 = -58
    kinds = {"level corners": (1, 1, 0), "down corners": (1, 1, -1), "up corners": (1, 1, 1), "up straight": (1, 0, 1), "down straight": (1, 0, -1)}
    for k, (name, (dx, dz, dy)) in enumerate(kinds.items()):
        for floor in ("magma then stone", "all magma"):
            runs = []
            for i in range(TIMES):
                X, Z = 6600 + 24 * i, 100 + 24 * k; low = y0 if dy >= 0 else y0 + 8; b.c(f"fill {X - 2} -60 {Z - 2} {X + 12} -45 {Z + 12} air", *(f"setblock {X + n * dx} {low + n * dy} {Z + n * dz} {'magma_block' if n % 2 or floor == 'all magma' and 0 < n < 8 else 'stone'}" for n in range(9)), f"tp @p {X + .3 + .1 * (i % 5)} {low + 1} {Z + .7 - .1 * (i % 5)} -90 0", "(1 s)"); t0 = b.g.state()["tick"]
                b.t(f"#goto {X + 8 * dx} {low + 1 + 8 * dy} {Z + 8 * dz}"); runs.append(there(b, X + 8 * dx, low + 1 + 8 * dy, Z + 8 * dz, 40)); b.t("#stop"); i < 2 and b.lab.say(f"  {name}, {floor}, from {X} {Z}: " + " | ".join(burns(b, t0))[:1500])
            tell(b, f"magma {name}, {floor}", f"{magma.__doc__}: {name}, {floor}", runs)


def walks(b):
    "Ordinary ways, for the time that they and their searches take"
    b.clean(); runs = []; took = []
    b.c("forceload add 7000 90 7060 200", "(2 s)", "fill 7000 -60 100 7050 -50 140 stone", "fill 7001 -60 101 7049 -51 139 air", *(f"fill {x} -60 101 {x} -57 {139 if n % 2 else 101} stone" for n, x in enumerate(range(7005, 7046, 5))), *(f"fill {x} -60 {101 if n % 2 else 105} {x} -58 {135 if n % 2 else 139} oak_planks" for n, x in enumerate(range(7007, 7046, 5))), "fill 7020 -60 110 7024 -60 130 water", "fill 7030 -59 110 7033 -59 130 oak_slab", "item replace entity @p hotbar.0 with iron_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64")
    for i in range(TIMES):
        a, z = (7002, 7048) if i % 2 == 0 else (7048, 7002); b.c(f"tp @p {a}.5 -60 {104 + 3 * (i % 10)}.5 0 0", "(2 s)"); b.t(f"#goto {z} -60 {134 - 3 * (i % 10)}"); runs.append(there(b, z, -60, 134 - 3 * (i % 10), 60)); took += [int(m[1]) * 1. / max(1, int(m[2])) * 1000 for l in b.chat() for m in [re.search(r"Took (\d+)ms, (\d+) movements", l)] if m]; b.t("#stop")
    tell(b, "walks", walks.__doc__ + f", {1000 * sum(took) / max(1, len(took)):.0f} ns a movement in {len(took)} searches", runs)


def worn(b):
    "Up and down steps in a worn elytra, on a slow server"
    b.walk(); b.c("fill 4 -60 26595 20 -60 26605 stone", "fill 5 -59 26595 19 -59 26605 stone", "fill 6 -58 26595 18 -58 26605 stone", "fill 7 -57 26595 17 -57 26605 stone", "fill 8 -56 26595 16 -56 26605 stone", "fill 0 -60 26594 24 -50 26594 stone", "fill 0 -60 26606 24 -50 26606 stone", "item replace entity @p armor.chest with elytra", "scoreboard players set @p glide 0", "tick rate 12"); runs = []
    try:
        for i in range(4 * TIMES):
            b.c("tp @p 0.5 -60 26600.5 -90 0", "(3 s)"); t0 = b.g.state()["tick"]; b.t("#goto 24 -60 26600"); r = there(b, 24, -60, 26600, 20); runs.append(r)
            if r[0] is None:
                rows = [p for p in b.g.ticks() if p[0] >= t0]; b.lab.say("  stuck: " + " | ".join(b.chat()[-12:])[:1500]); b.lab.say("  " + " | ".join(f"{p[0] - t0} {p[3][0]:.2f} {p[3][1]:.2f} {p[3][2]:.2f} v {p[4][0]:.2f} {p[4][1]:.2f} yaw {p[5]:.0f} {p[10]}" for p in rows[::8])[:6000])
            b.t("#stop")
    finally: b.c("tick rate 20")
    n = b.score("glide"); tell(b, "worn", worn.__doc__ + f", glided {n} cm", runs)


def run(lab, more):
    global TIMES
    a = argparse.ArgumentParser(); a.add_argument("only"); a.add_argument("--times", type=int, default=5); a = a.parse_args(more); TIMES = a.times
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build); b.c("forceload add 6000 90 6230 200", "forceload add 6231 90 6460 200", "forceload add 6461 90 6780 240", "(5 s)"); lab.say(f"=== {build}")
        each(b, [(n, globals()[n]) for n in a.only.split(",")]); b.g.stop(); b.s.stop(); time.sleep(3)
