"""Eight faults that a stand-in for the game showed in the second build, in real Minecraft: night [roof,gaps,...] [--rounds N]"""
import argparse, math, random, re, time
from batch import Batch, Slow, each
from parts import gaps

DONE = "Done building"
KIT = ["give @p cobblestone 256", "give @p oak_slab 64", "give @p oak_planks 64", "give @p dirt 64", "give @p diamond_pickaxe", "give @p diamond_axe", "give @p diamond_shovel"]


def few(*items): return ["give @p cobblestone 64", "give @p dirt 64", "give @p diamond_pickaxe", "give @p diamond_axe", "give @p diamond_shovel", *(f"give @p {i} 64" for i in items)]  # all of it in the hotbar


def hut(b, x, z, w, h, l, wall, roof): b.c(f"fill {x} -60 {z} {x + w - 1} {-61 + h} {z + l - 1} {wall} hollow", f"fill {x + 1} -60 {z + 1} {x + w - 2} {-61 + h} {z + l - 2} air", f"fill {x} {-60 + h} {z} {x + w - 1} {-60 + h} {z + l - 1} {roof}")
def paste(b, one, two, to): b.t("#sel clear", f"#sel 1 {one}", f"#sel 2 {two}", f"#sel copy {one}", f"#sel paste {to}")
def right(b, x, z, w, h, l, z2): m = re.search(r"(\d+)", b.c(f"execute if blocks {x} -60 {z} {x + w - 1} {-60 + h} {z + l - 1} {x} -60 {z2} all")); return int(m[1]) if m else 0


def build(b, name, w, h, l, roof, at, seconds=200, gap=()):
    """Copies a hut at z 6020 to z 6000 and says how that went"""
    b.clean(); b.c("fill -10 -60 5990 30 -40 6035 air", "fill -10 -61 5990 30 -61 6035 stone", *KIT); hut(b, 0, 6020, w, h, l, "cobblestone", roof)
    if gap: hut(b, 0, 6000, w, h, l, "cobblestone", roof); b.c(*(f"setblock {g} air" for g in gap))
    b.c(f"tp @p {at}", "(3 s)"); b.mark(); paste(b, "0 -60 6020", f"{w - 1} {-60 + h} {6020 + l - 1}", "0 -60 6000"); t = time.monotonic(); done = b.wait(DONE, seconds); t = time.monotonic() - t; b.t("#stop"); same = b.c(f"execute if blocks 0 -60 6020 {w - 1} {-60 + h} {6020 + l - 1} 0 -60 6000 all")
    ok = bool(done) and "passed" in same; b.lab.say(f"  {name}: done {bool(done)} after {t:.0f} s, the same {same.strip()[:60]!r}")
    if not ok: gaps.tell(b, name)
    return ok, round(t)


def roof(b):
    "A roof of slabs, closed from inside, with a drop of more than 3 blocks outside"
    r = [build(b, f"{w}x{h}x{l} from {at}", w, h, l, "oak_slab", at) for w, h, l, at in ((6, 4, 6, "2.5 -60 6002.5"), (5, 4, 5, "2.5 -60 6002.5"), (6, 5, 5, "-3.5 -60 6002.5"))]
    b.check("night 2", roof.__doc__, all(x[0] for x in r), f"{sum(x[0] for x in r)} of {len(r)}, seconds {[x[1] for x in r]}", "all")


def last(b):
    "The last gaps in the walls of a hut"
    r = [build(b, f"{w}x{h}x{l} {k} from {at}, gaps {g}", w, h, l, k, at, 120, g) for w, h, l, k, at, g in (
        (6, 3, 6, "oak_planks", "2.5 -60 6002.5", ("0 -59 6002", "5 -59 6003")), (5, 3, 5, "oak_planks", "2.5 -60 6002.5", ("2 -59 6000", "2 -60 6000")), (6, 4, 6, "oak_planks", "-2.5 -60 6002.5", ("0 -60 6002", "0 -59 6002")),
        (6, 3, 6, "oak_planks", "2.5 -60 6002.5", ()), (5, 3, 5, "oak_planks", "-2.5 -60 6002.5", ()), (7, 3, 5, "oak_planks", "2.5 -60 6002.5", ()))]
    b.check("night 9", last.__doc__, all(x[0] for x in r), f"{sum(x[0] for x in r)} of {len(r)}, seconds {[x[1] for x in r]}", "all")


def huts(b, first=0, n=14):
    "Huts of any size, from inside and from outside"
    r = []
    for i in range(first, first + n):
        q = random.Random(i); w, h, l, k = q.randint(4, 8), q.randint(3, 5), q.randint(4, 8), q.choice(["oak_planks", "oak_slab"]); at = q.choice([f"{w // 2}.5 -60 {6000 + l // 2}.5", "1.5 -60 6001.5", f"-2.5 -60 {6000 + l // 2}.5", f"{w // 2}.5 -60 {6001 + l}.5"])
        gap = [f"{x} {-60 + y} {6000 + z}" for x, y, z in [q.choice([(0, q.randint(0, h - 1), q.randint(1, l - 2)), (w - 1, q.randint(0, h - 1), q.randint(1, l - 2)), (q.randint(1, w - 2), q.randint(0, h - 1), 0)]) for _ in range(q.randint(1, 3))]] if i % 3 == 0 else []
        r.append(build(b, f"{i}: {w}x{h}x{l} {k} from {at}, gaps {gap}", w, h, l, k, at, 120, gap))
    b.check("huts", huts.__doc__, all(x[0] for x in r), f"{sum(x[0] for x in r)} of {len(r)}, seconds {[x[1] for x in r]}", "all")


def creative(b):
    "In creative, hovering right beside a building a little above its roof, to a spot on the roof"
    r = []
    for up in (1, 2, 3):
        b.clean(); b.c("fill 8 -60 6050 20 -40 6070 air", "fill 10 -60 6055 16 -46 6061 bricks", "gamemode spectator @p", f"tp @p 9.45 {-45 + up} 6058.5", "(3 s)", "gamemode creative @p", "(1 s)"); y = b.pos()[1]; b.mark(); b.t("#goto 14 -45 6058"); t = b.near(14, -45, 6058, 60); b.t("#stop"); whole = 735 - (b.fill("fill 10 -60 6055 16 -46 6061 glass replace bricks") or 0); low = min(x[3][1] for x in b.g.ticks()[-1200:] if x[3][1] < y + 1)
        r.append((t and round(t, 1), whole)); b.lab.say(f"  {up} above, hovering at {y:.1f}: there after {t and round(t, 1)} s, {whole} bricks broken, lowest {low:.1f}")
    b.c("gamemode survival @p"); b.check("night 3", creative.__doc__, all(t and n == 0 for t, n in r), f"seconds and bricks broken: {r}", "there, none")


def stair(b):
    "A lone upside-down stair beside a cobblestone"
    b.clean(); b.c("fill -5 -60 6080 20 -50 6100 air", "fill -5 -61 6080 20 -61 6100 stone", "setblock 0 -60 6095 cobblestone", "setblock 0 -60 6096 oak_stairs[facing=south,half=top]", *few("oak_stairs"), "tp @p 3.5 -60 6086.5", "(3 s)"); b.mark(); paste(b, "0 -60 6095", "0 -60 6096", "0 -60 6085")
    done = b.wait(DONE, 60); b.t("#stop"); ok = b.passed("block 0 -60 6086 oak_stairs[facing=south,half=top]"); floor = 546 - (b.fill("fill -5 -61 6080 20 -61 6100 andesite replace stone") or 0); more = b.fill("fill -5 -60 6080 20 -50 6092 air replace #minecraft:mineable/pickaxe")
    b.check("night 1", stair.__doc__, bool(done and ok and floor == 0), f"done {bool(done)}, the stair {ok}, {floor} floor blocks dug, {(more or 1) - 1} blocks more left standing", "done, right, 0")


def pool(b):
    "Slabs, stairs and a log up in the top of a pond, one deep"
    b.clean(); what = ["oak_slab[type=top]", "oak_slab[type=top]", "oak_stairs[half=top,facing=east]", "oak_log[axis=x]"]
    b.c("fill -5 -60 6110 20 -50 6135 air", "fill -5 -62 6110 20 -61 6135 stone", "fill 0 -61 6112 6 -61 6118 water", *(f"setblock {2 + i} -60 6130 {w}" for i, w in enumerate(what)), *few("oak_slab", "oak_stairs", "oak_log"), "tp @p -1.5 -60 6115.5", "(3 s)"); b.mark(); paste(b, "2 -60 6130", "5 -60 6130", "2 -61 6115")
    done = b.wait(DONE, 90); b.t("#stop"); ok = [b.passed(f"block {2 + i} -61 6115 {w}") for i, w in enumerate(what)]; b.check("night pond", pool.__doc__, bool(done and all(ok)), f"done {bool(done)}, right {ok}", "all")


def noway(b):
    "Two blocks high up to clear and nothing to climb on"
    b.clean(); b.c("fill -5 -60 6140 20 -40 6160 air", "fill 5 -50 6150 6 -50 6150 stone", "tp @p 3.5 -60 6150.5", "(3 s)"); b.mark(); b.t("#sel clear", "#sel 1 5 -50 6150", "#sel 2 6 -50 6150", "#sel cleararea"); said = b.wait("(?i)no way|paus|missing", 60); b.c("give @p dirt 64", "give @p diamond_pickaxe", "(1 s)"); b.t("#resume"); done = b.wait(DONE, 60); b.t("#stop")
    b.check("night 8", noway.__doc__, bool(said and done), f"says {str(said)[:160]!r}, then with dirt and #resume done {bool(done)}", "says so, done")


def select(b):
    "The first #sel after joining a server, after a trip through the nether"
    b.clean(); b.c("tp @p 0.5 -60 6170.5", "(2 s)"); b.g.leave(); b.g.join(); b.t("#sel 1 3 -60 6172", "#sel 2 4 -60 6172", "(1 s)"); b.c("execute in minecraft:the_nether run tp @p 0 130 0", "(5 s)", "execute in minecraft:overworld run tp @p 0.5 -60 6170.5", "(5 s)"); b.mark(); b.t("#sel clear", "(1 s)"); n = b.said("Removed 1 selection")
    b.check("night 4", select.__doc__, bool(n), " | ".join(b.chat())[:200], "Removed 1 selection")


def surface(b):
    "#surface out of a mine under a platform high up, under a bridge and under a house"
    H = "execute in test:hollow run "; r = []; b.clean(); b.c(H + "forceload add 0 0 90 40", "(8 s)")
    b.c(*(H + c for c in ("fill 4 45 14 6 47 16 air", "fill -5 120 5 15 120 25 stone", "fill 34 45 14 36 47 16 air", "fill 20 66 13 50 66 17 oak_planks", "fill 64 45 14 66 47 16 air", "fill 60 60 10 70 66 20 cobblestone hollow", "fill 61 60 11 69 65 19 air", "fill 65 60 10 65 61 10 air")))
    for name, x in (("platform", 5), ("bridge", 35), ("house", 65)):
        b.clean(); b.c("give @p cobblestone 128", "give @p diamond_pickaxe", H + f"tp @p {x}.5 45 15.5", "(5 s)"); b.mark(); b.t("#surface"); time.sleep(5); b.g.until(lambda s: s["pos"][1] > 59.9 and max(map(abs, s["vel"])) < .1 or s["pos"][1] > 80, 90); time.sleep(10); p = b.pos(); b.t("#stop"); d = b.g.state()["pos"]; r.append((name, [round(c, 1) for c in d])); b.lab.say(f"  {name}: at {d}, " + " | ".join(b.chat()[-3:]))
    b.c("execute in minecraft:overworld run tp @p 0.5 -60 6170.5", "(5 s)"); under = lambda n, p: n == "house" and 60 <= p[0] <= 71 and 10 <= p[2] <= 21 or n == "bridge" and 13 <= p[2] < 18 or n == "platform" and -5 <= p[0] < 16 and 5 <= p[2] < 26
    b.check("night 5", surface.__doc__, all(abs(p[1] - 60) < .6 and not under(n, p) for n, p in r), str(r), "on the ground at 60, with nothing above")


def farm(b):
    "What a farm drops over the edge of soul sand"
    b.clean(); r = []
    for x, y in ((3.05, "one"), (-0.05, "two"), (1.5, "in the middle")):
        b.clean(); b.c("fill -8 -60 6190 12 -45 6210 air", "fill 0 -56 6199 2 -56 6201 soul_sand", "fill 0 -55 6199 2 -55 6201 nether_wart[age=0]", "kill @e[type=item]", "give @p nether_wart 5", "tp @p 1.5 -55 6200.5", "(2 s)", f'summon item {x} -55 6200.5 {{Item:{{id:"minecraft:nether_wart",count:1}},Motion:[0.0,0.0,0.0],PickupDelay:20}}', "(1 s)", "data get entity @e[type=item,limit=1] Pos"); b.mark()
        b.t("#farmWaitForGrowth true", "#replantNetherWart true", "#farm 6", "(15 s)"); failed = bool(b.said("(?i)farm failed")); n = b.count("nether_wart"); b.c("setblock 1 -55 6200 nether_wart[age=3]", "(10 s)"); on = b.passed("block 1 -55 6200 nether_wart[age=0]"); b.t("#stop"); r.append((failed, n, on)); b.lab.say(f"  {y}: failed {failed}, {n} in the bag, goes on {on}: " + " | ".join(b.chat()[-3:]))
    b.check("night 6", farm.__doc__, all(not f and on for f, n, on in r), f"failed, in the bag, goes on: {r}", "never, 6, goes on")


def refused(b, rounds=4):
    "Bridges over a deep drop where blocks are refused, right away and three blocks out"
    b.c("op Nobody1", "forceload add -16 19984 40 20016", "(4 s)"); r = {}; random.seed(7)
    try:
        for ms in (0, 25, 50, 75, 125):
            d = Slow(b.lab, ms) if ms else None; b.g.leave(); b.g.join(d.address if d else None)
            for spawn in (7, 24):
                b.clean(); b.c(f"setworldspawn {spawn} -60 20002", "fill 0 100 20000 4 100 20004 stone", "fill 11 100 20000 15 100 20004 stone", "fill 5 98 20000 10 102 20004 air"); fell = 0
                for i in range(rounds):
                    x = .3 + 3.6 * random.random(); b.c("fill 5 99 20000 10 102 20004 air", "effect give @p resistance 20 4 true", "clear @p", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", f"tp @p {x:.2f} 101 20002.5 {random.randint(-180, 180)} 0", "(2 s)"); b.mark(); b.t("#goto 13 101 20002"); low, end = 999, time.monotonic() + 13
                    while time.monotonic() < end and low > 99: low = min(low, b.g.state()["pos"][1]); time.sleep(.1)
                    b.t("#stop"); fell += low < 99
                    if low < 99: b.lab.say(f"  {2 * ms} ms, spawn {spawn}, from {x:.2f}: fell. " + " | ".join(b.chat()[-3:])[:300])
                r[f"{2 * ms} ms {'right away' if spawn == 7 else '3 blocks out'}"] = fell
            b.g.leave()
            if d: d.close()
    finally: b.c("deop Nobody1", "setworldspawn 0 -60 0"); b.g.join()
    b.check("night 7", refused.__doc__, not any(r.values()), f"falls of {rounds} each: {r}", "none")


def lava(b):
    "Lava that flows onto him while he thinks, builds, digs or pauses, and fire under him. High up, so that every step over an edge is a fall"
    r = {}; Y = -20
    def scene(name, client, then=(), seconds=25, fire=False, wide=3):
        b.clean(); b.c(f"fill -12 {Y - 3} 6225 24 {Y + 6} 6255 air", f"fill -8 {Y - 1} {6240 - wide} 8 {Y - 1} {6240 + wide} netherrack", "give @p cobblestone 16", "give @p diamond_pickaxe", *then, f"tp @p 0.5 {Y} 6240.5", "(2 s)"); b.mark(); b.t(*client); time.sleep(1.5)
        p = b.pos(); x, z = math.floor(p[0]), math.floor(p[2]); b.c(f"setblock {x} {Y} {z} fire" if fire else f"setblock {x + 2} {Y} {z} lava"); hp, low, end = 20, 999, time.monotonic() + seconds
        while time.monotonic() < end: s = b.g.state(); hp = min(hp, s["hp"]); low = min(low, s["pos"][1]); time.sleep(.1)
        r[name] = (hp, round(low, 1)); b.lab.say(f"  {name}: health at least {hp}, never lower than {low:.1f}, " + " | ".join(l for l in b.chat() if "Lava is" in l or "Out of the" in l)[:300]); b.t("#stop"); b.c("effect give @p fire_resistance 30 0 true", "effect clear @p"); return hp > 12 and low > Y - 1.3
    far = "#goto 5000 200 5000"
    ok = [scene("thinks", ["#allowPlace false", "#primaryTimeoutMS 20000", "#failureTimeoutMS 20000", far]),
          scene("pauses", [far, "(1 s)", "#pause"]),
          scene("on a narrow way", ["#allowPlace false", "#primaryTimeoutMS 20000", "#failureTimeoutMS 20000", far], wide=0),
          scene("builds", ["#sel 1 -3 -20 6242", "#sel 2 3 -17 6242", "#sel fill cobblestone"]),
          scene("digs", ["#sel 1 -2 -20 6242", "#sel 2 2 -18 6242", "#sel cleararea"], [f"fill -2 {Y} 6242 2 {Y + 2} 6242 obsidian"]),
          scene("fire", [far, "(1 s)", "#pause"], fire=True)]
    b.check("lava", lava.__doc__, all(ok), f"lowest health and height: {r}", "above 12, not under -21")


CHECKS = [(f.__name__, f) for f in (roof, last, huts, creative, stair, pool, noway, select, surface, farm, lava, refused)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("what", nargs="?"); a = a.parse_args(more)
    for build in ("new", "old"):
        if lab.jars[build]:
            lab.say(f"=== {build} ==="); b = Batch(lab, build); b.c("forceload add -16 5984 47 6271", "(8 s)"); each(b, CHECKS, a.what.split(",") if a.what else [n for n, _ in CHECKS if n != "huts"])
            for g in lab.games: g.stop()
            for s in lab.servers: s.stop()
            lab.games.clear()
