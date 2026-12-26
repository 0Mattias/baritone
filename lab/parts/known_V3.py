"""What is new in Minecraft since 1.21.5, one short scene a find: known_V3 [names, or walk, build, look, all] [--n N]
walk    ice ghast pane forest farm geyser bridge
build   litter petals heart dried shelf statue candles
look    chain find bed lines goals chat
With "NEW vs OLD" both builds fly the same scenes. A scene that this Minecraft has nothing for is left out"""
import argparse, gzip, math, random, re, struct, time, zlib
import lab as LAB
from batch import Batch, Slow, each
from parts import known_E as E
from parts.batch56 import picture
from parts.second_look import awake, watch
from parts.versions import plan

N, ME = [None], "Tester"
SAFE = "effect give @p resistance infinite 255 true"
show = lambda p: " ".join(f"{v:.1f}" for v in p) if p else "?"


# ---- walking

def ice(b):
    "V15: stays on the edge of ice after arriving"
    X, Z, y = 100, 4000, -46; b.c(f"forceload add {X - 16} {Z - 16} {X + 80} {Z + 32}", "(3 s)"); falls = runs = missed = held = 0; notes = []; r = random.Random(5)
    for k, kind in enumerate(("ice", "packed_ice", "blue_ice")):
        x = X + 24 * k; b.walk("#allowParkour false"); b.c(SAFE, f"fill {x} {y - 1} {Z} {x + 8} {y - 1} {Z + 8} {kind}")
        goals = [(0, 4), (8, 4), (4, 0), (4, 8), (0, 0), (8, 8), (8, 0), (0, 8), (0, 2), (8, 6)][:N[0]]
        for gx, gz in goals:
            sx, sz = (8 - gx if gx in (0, 8) else r.randint(1, 7)), (8 - gz if gz in (0, 8) else r.randint(1, 7)); b.c(f"tp @p {x + sx}.5 {y} {Z + sz}.5 {r.randint(-180, 179)} 0", "(1 s)"); b.t(f"#goto {x + gx} {y} {Z + gz}")
            t0, there, fell = time.monotonic(), None, False
            while time.monotonic() - t0 < 12:
                s = b.g.state(); p = s["pos"]
                if p[1] < y - 1: fell = True; break
                if there is None and abs(p[0] - x - gx - .5) < .8 and abs(p[2] - Z - gz - .5) < .8: there = time.monotonic()
                if there and time.monotonic() - there > 3.5: break
                time.sleep(.05)
            runs += 1; falls += fell; missed += there is None and not fell; held += not fell and "s" in s["flags"]; b.t("#stop")
            if fell or there is None: notes.append(f"{kind} from {sx},{sz} to {gx},{gz}: {'fell' if fell else 'not there'}, at {show(p)}")
        b.c(f"fill {x} {y - 1} {Z} {x + 8} {y - 1} {Z + 8} air")
    b.check("V15 ice", ice.__doc__, not falls and not missed, f"{falls} of {runs} fell off, {missed} didn't get there, {held} still sneaking 3.5 s later", "none falls", notes)


def ghast(b):
    "V16: doesn't walk off a happy ghast high up"
    X, Z = 100, 5000; b.c(f"forceload add {X - 80} {Z - 80} {X + 80} {Z + 80}", "(5 s)"); fell, runs, notes = 0, 0, []
    def on(y):
        b.clean(); b.c(SAFE, "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.1 with diamond_pickaxe", f"summon happy_ghast {X}.5 {y} {Z}.5 {{NoAI:1b,NoGravity:1b,PersistenceRequired:1b}}", "(1 s)", f"tp @p {X}.5 {y + 4.2} {Z}.5 0 0", "(2 s)"); return b.g.state()["pos"][1]
    for dx, dz in [(60, 0), (-60, 10), (20, 55), (12, 0), (0, -30), (-25, -25)][:N[0]]:
        top = on(-30)
        if abs(top + 26) > .3: notes.append(f"he isn't on it, at y {top}"); continue
        b.mark(); b.t(f"#goto {X + dx} {Z + dz}"); t0 = time.monotonic(); down = None
        while down is None and time.monotonic() - t0 < 40: s = b.g.state(); down = time.monotonic() - t0 if s["pos"][1] < top - 3 else None; time.sleep(.1)
        b.t("#stop"); runs += 1; fell += down is not None; notes.append(f"to {dx},{dz}: {f'fell after {down:.1f} s' if down else 'still up there'}, at {show(s['pos'])}, {b.count('cobblestone')} cobblestone, says: {' | '.join(l[11:90] for l in b.chat()[-4:])}")
    b.check("V16 ghast", ghast.__doc__, None if not runs else not fell, f"{fell} of {runs} fell", "none falls", notes)
    top = on(-60); b.t(f"#goto {X + 14} -60 {Z}"); t = b.near(X + 14, -60, Z, 30); b.t("#stop"); b.c("kill @e[type=happy_ghast]"); b.check("V16 landed", "From the back of a happy ghast on the ground he still gets down", None if abs(top + 56) > .3 else t is not None, f"there after {t and round(t, 1)} s", "within 30 s")


def pane(b):
    "V18: right against a thin wall, to the other side of it"
    X, Z = 100, 6000; b.c(f"forceload add {X - 16} {Z - 16} {X + 16} {Z + 16}", "(3 s)"); good, notes = 0, []
    walls = [("glass pane", ["glass_pane"] * 3, .87), ("iron bars", ["iron_bars"] * 3, .87), ("iron door", ["iron_door[facing=east,half=lower]", "iron_door[facing=east,half=upper]"], .5), ("open trapdoors", ["iron_trapdoor[facing=east,open=true]"] * 2, .5)] + ([("shelf", ["oak_shelf[facing=east]"] * 2, .63)] if b.lab.since(1, 21, 9) else [])
    for name, rows, at in walls:
        b.walk(); b.c(f"fill {X} -60 {Z - 6} {X} -56 {Z + 6} air", *(f"setblock {X} {-60 + i} {Z + k} {w}" for k in range(-3, 4) for i, w in enumerate(rows)), f"tp @p {X + at} -60 {Z}.5 90 0", "(2 s)")
        s = b.g.state()["pos"]; b.t(f"#goto {X - 4} -60 {Z}"); t = b.near(X - 4, -60, Z, 25); b.t("#stop"); good += t is not None; notes.append(f"{name}: from {show(s)}, {f'there after {t:.1f} s' if t else 'not there in 25 s, at ' + show(b.pos())}")
    b.check("V18 pane", pane.__doc__, good == len(walls), f"{good} of {len(walls)} got there", "all within 25 s", notes)


def forest(b):
    "V7: what grows on the floor under a roof isn't remembered as stone: from far away he picks the short way through it"
    X, Z = 0, 8000; b.c(f"forceload add {X - 32} {Z - 120} {X + 31} {Z + 120}", "(8 s)"); short, notes, late = 0, [], 0; kinds = [("leaf litter", "leaf_litter[segment_amount=4]"), ("bushes", "bush"), ("wildflowers", "wildflowers[flower_amount=2]"), ("dry grass", "short_dry_grass")][:N[0]]
    for name, block in kinds:
        b.walk("#allowParkour false"); b.c(f"fill {X} -60 {Z - 118} {X + 5} -57 {Z + 118} stone", *(f"fill {X} -60 {z} {X + 5} -59 {z} air" for z in (Z, Z + 40)), f"fill {X} -60 {Z} {X + 5} -60 {Z} {block}", f"tp @p {X + 12}.5 -60 {Z}.5", "(8 s)")
        ready = b.passed(f"block {X + 3} -60 {Z} {block}"); b.c(f"tp @p {X + 210}.5 -60 {Z}.5", "(6 s)"); b.mark(); b.t(f"#goto {X - 12} -60 {Z}"); t0, gap = time.monotonic(), None
        while time.monotonic() - t0 < 110:
            p = b.g.state()["pos"]; gap = p[2] if gap is None and X + 1 < p[0] < X + 5 else gap
            if abs(p[0] - X + 11.5) < 1 and abs(p[2] - Z - .5) < 1: break
            time.sleep(.1)
        secs = time.monotonic() - t0; b.t("#stop"); no = len(b.said("(?i)impossible|too long")); late += no; ok = ready and gap is not None and abs(gap - Z - .5) < 2; short += ok
        notes.append(f"{name}: set up {ready}, went through at {gap and round(gap - Z)} (the overgrown one is 0, the clear one 40), {secs:.0f} s, {no} times 'impossible'")
    b.c(f"fill {X} -60 {Z - 118} {X + 5} -57 {Z + 118} air", f"forceload remove {X - 32} {Z - 120} {X + 31} {Z + 120}"); b.check("V7 forest", forest.__doc__, short == len(kinds), f"{short} of {len(kinds)} took the short way", "all", notes)
    for n in notes: b.lab.say("  " + n)


def farm(b):
    "V4: #farm takes the flower off a cactus, and leaves those in a garden"
    X, Z = 100, 9000; b.clean(); b.c(f"forceload add {X - 16} {Z - 16} {X + 32} {Z + 32}", "(3 s)"); one = [(X + 2 * i, Z + 2 * k) for i in range(3) for k in range(3)]; two = [(X + 8 + 2 * i, Z) for i in range(3)]; bed = [(X + 8 + 2 * i, Z + 5) for i in range(3)]
    b.c(*(f"setblock {x} -61 {z} sand" for x, z in one + two), *(f"setblock {x} -60 {z} cactus" for x, z in one + two), *(f"setblock {x} -59 {z} cactus" for x, z in two), *(f"setblock {x} -59 {z} cactus_flower" for x, z in one), *(f"setblock {x} -58 {z} cactus_flower" for x, z in two), *(f"setblock {x} -60 {z} cactus_flower" for x, z in bed), f"tp @p {X - 3}.5 -60 {Z - 3}.5", "(2 s)")
    left = lambda: sum(b.passed(f"block {x} -59 {z} cactus_flower") for x, z in one) + sum(b.passed(f"block {x} -58 {z} cactus_flower") for x, z in two); before = left(); b.t("#farm 20"); t0 = time.monotonic()
    while time.monotonic() - t0 < 60 and left(): time.sleep(1)
    secs = time.monotonic() - t0; time.sleep(4); b.t("#stop"); foot = sum(b.passed(f"block {x} -60 {z} cactus") for x, z in one + two); garden = sum(b.passed(f"block {x} -60 {z} cactus_flower") for x, z in bed)
    b.check("V4 farm", farm.__doc__, None if before != 12 else not left() and foot == 12 and garden == 3, f"{left()} of {before} cacti still have their flower after {secs:.0f} s, {foot} of 12 cacti stand, {garden} of 3 flowers in the garden, picked up {b.count('cactus_flower')} flowers and {b.count('cactus')} cactus, health {b.hp()}", "0, 12 and 3")


def geyser(b):
    "V13: goes round a geyser and not through it"
    X, Z, y = 100, 10000, -50; b.c(f"forceload add {X - 16} {Z - 16} {X + 32} {Z + 32}", "(3 s)"); b.walk()
    b.c(f"fill {X - 4} -58 {Z - 2} {X + 18} {y - 1} {Z + 9} stone", f"fill {X} {y - 3} {Z} {X + 14} {y - 1} {Z + 7} water", f"fill {X + 3} {y - 5} {Z} {X + 11} {y - 5} {Z + 5} magma_block", f"fill {X + 3} {y - 4} {Z} {X + 11} {y - 4} {Z + 5} potent_sulfur", *(f"fill {X} {y} {z} {X + 14} {y + 2} {z} stone" for z in (Z - 1, Z + 8)), f"tp @p {X - 2}.5 {y} {Z + 2}.5", "(6 s)"); state = b.cells(X + 5, y - 4, Z + 2, X + 5, y - 4, Z + 2); inside = thrown = there = 0; notes = [f"the sulfur is {list(state.values())}"]; n = N[0] or 6
    for i in range(n):
        x1, x2 = (X - 2, X + 16) if i % 2 == 0 else (X + 16, X - 2); b.c(SAFE, f"tp @p {x1}.5 {y} {Z + 2}.5", "(2 s)"); k = b.g.state()["tick"]; b.t(f"#goto {x2} {y} {Z + 2}"); t = b.near(x2, y, Z + 2, 45); b.t("#stop"); time.sleep(1.1); rows = [r[3] for r in b.g.ticks() if r[0] >= k]
        ticks = sum(X + 3 <= p[0] < X + 12 and Z <= p[2] < Z + 6 and p[1] < y for p in rows); high = max(p[1] for p in rows) - y; inside += ticks > 5; thrown += high > 2; there += t is not None; notes.append(f"{f'{t:.1f} s' if t else 'not there'}, {ticks} ticks in the geyser, {high:.1f} high at most")
    b.check("V13 geyser", geyser.__doc__, None if "potent" not in str(state) else not inside and there == n, f"swam through it {inside} of {n} times, thrown up {thrown} times, {there} got there", "none, and all get there", notes)
    for s in notes: b.lab.say("  " + s)


def bridge(b):
    "V14: as slow sneaking on two keys as on one. The server is 100 ms away, so he has to hold at the edge"
    X, Z, y = 100, 11000, -40; b.c(f"forceload add {X - 16} {Z - 16} {X + 32} {Z + 32}", "(3 s)"); r = random.Random(3); there, n = 0, N[0] or 24; far = Slow(b.lab, 100)
    try:
        b.g.leave(); b.g.join(Slow.address); awake(b); first = b.g.state()["tick"]
        for i in range(n):
            b.clean("#allowParkour false"); dz = r.choice((-6, -5, -4, 4, 5, 6)); b.c(SAFE, "item replace entity @p hotbar.0 with cobblestone 64", f"fill {X - 4} {y - 1} {Z - 10} {X + 14} {y - 1} {Z + 10} air", f"fill {X - 2} {y - 1} {Z - 1} {X} {y - 1} {Z + 1} stone", f"fill {X + 6} {y - 1} {Z + dz - 1} {X + 8} {y - 1} {Z + dz + 1} stone", f"tp @p {X - 2 + r.random() * 2.6:.2f} {y} {Z + r.random():.2f} {r.randint(-180, 179)} 0", "(1 s)"); b.t(f"#goto {X + 7} {y} {Z + dz}"); there += b.near(X + 7, y, Z + dz, 40) is not None
        b.t("#stop"); time.sleep(1.1); fast, slow = sneaks([x for x in b.g.ticks() if x[0] >= first])
    finally: b.g.leave(); far.close(); b.g.join()
    b.check("V14 bridge", bridge.__doc__, None if not slow else not fast and there == n, f"{fast} of {fast + slow} ticks of sneaking were pushed too hard, {there} of {n} got across", "none, and all get across")


def sneaks(rows):
    "Ticks of sneaking on the ground: pushed harder than the game's own keys do, and not"
    fast = slow = 0
    for a, b_, c, d in zip(rows, rows[1:], rows[2:], rows[3:]):
        if d[0] - a[0] != 3 or not all("s" in q[10] and "g" in q[10] and "c" not in q[10] and "w" not in q[10] for q in (a, b_, c, d)): continue
        if math.dist(d[3][::2], c[3][::2]) < .02: continue  # held at an edge
        push = math.hypot(d[3][0] - c[3][0] - c[4][0], d[3][2] - c[3][2] - c[4][2])
        if push > .045: fast += 1
        elif push > .02: slow += 1  # up to .0416 on two keys, as with the game's own
    return fast, slow


# ---- #build

def fields(b, number, doc, item, prop, seeds, under):
    runs = []
    for seed in seeds:
        r = random.Random(seed); f = r.choice(("north", "south", "east", "west")); say = lambda i, k, n: f"setblock {{x{i}}} {{y}} {{z{k}}} {item}[facing={f},{prop}={n}]"; want = {(i, k): r.randint(1, 4) for i in range(3) for k in range(3)}
        floor = "fill {x-1} {y-1} {z-1} {x3} {y-1} {z3} grass_block"  # petals don't stay on stone
        runs.append(E.job(b, f"{item} {seed}", (3, 1, 3), [floor, *(say(i, k, n) for (i, k), n in want.items())], [floor, *(say(i, k, r.randint(1, n)) for (i, k), n in want.items() if under and r.random() < .6)], [f"{item} 64", "cobblestone 64", "diamond_pickaxe"], "{x-3}.5 {y} {z1}.5 -90 0", 75))
    E.report(b, number, doc, runs)


def litter(b):
    "V2: leaf litter in piles"
    fields(b, "V2 litter", litter.__doc__, "leaf_litter", "segment_amount", range(N[0] or 4), False); fields(b, "V2 litter on litter", litter.__doc__ + " where some lies already", "leaf_litter", "segment_amount", range(10, 10 + (N[0] or 4)), True)


def petals(b):
    "V17: petals where some lie already"
    fields(b, "V17 petals", petals.__doc__, "pink_petals", "flower_amount", range(20, 20 + (N[0] or 6)), True)


def candles(b):
    "V17: piles of candles where some stand already, and he stands on one (known to be open)"
    runs = []
    for seed in range(N[0] or 5):
        r = random.Random(40 + seed); want = {(i, k): r.randint(1, 4) for i in range(3) for k in range(2)}
        runs.append(E.job(b, f"candles {seed}", (3, 1, 2), [f"setblock {{x{i}}} {{y}} {{z{k}}} candle[candles={n}]" for (i, k), n in want.items()], [f"setblock {{x{i}}} {{y}} {{z{k}}} candle[candles={r.randint(1, n)}]" for (i, k), n in want.items() if (i, k) == (1, 0) or r.random() < .4], ["candle 64", "cobblestone 64", "diamond_pickaxe"], "{x1}.5 {y1} {z0}.5 0 0", 60))
    E.report(b, "V17 candles", candles.__doc__, runs)


SPOT = [0]


def order(b, number, doc, size, palette, blocks, before, bag, count, good=lambda r: r["done"] and not r["broken"] and r["stand"] == r["all"], mark="done, and nothing broken", seconds=40, hours="noon", ground="stone"):
    """A plan as a file, with states that a copy can't have. count: the block whose digging and placing gets counted"""
    SPOT[0] += 1; x, y, z = 100 + 24 * SPOT[0], -60, 12000; name = number.split()[-1] + ".schem"; plan(b, name, size, ["minecraft:" + p if ":" not in p else p for p in palette], blocks); f = b.g.dir / "schematics" / name
    f.write_bytes(gzip.compress(gzip.decompress(f.read_bytes()).replace(b"DataVersion" + struct.pack(">i", 4189), b"DataVersion" + struct.pack(">i", 4325)))); at = lambda c: re.sub(r"\{([xyz])([+-]?\d*)\}", lambda m: str({"x": x, "y": y, "z": z}[m[1]] + int(m[2] or 0)), c)
    b.clean(); b.c(f"forceload add {x - 10} {z - 10} {x + 14} {z + 14}", "(2 s)", f"fill {x - 8} -63 {z - 8} {x + 12} -61 {z + 12} {ground}", f"fill {x - 8} -60 {z - 8} {x + 12} -50 {z + 12} air", f"scoreboard objectives add m{SPOT[0]} minecraft.mined:minecraft.{count}", f"scoreboard objectives add u{SPOT[0]} minecraft.used:minecraft.{count}", f"scoreboard players set @p m{SPOT[0]} 0", f"scoreboard players set @p u{SPOT[0]} 0", f"time set {hours}", *map(at, before), *(f"item replace entity @p hotbar.{i} with {t}" for i, t in enumerate(bag)), f"tp @p {x - 3}.5 -60 {z + 4}.5 -135 0", "(3 s)")
    b.mark(); b.t(f"#build {name} {x} {y} {z}"); s = watch(b, seconds, E.END); time.sleep(3); b.t("#stop"); now = b.cells(x, y, z, x + size[0] - 1, y + size[1] - 1, z + size[2] - 1); stand = sum(re.sub(r"\[.*", "", c) == re.sub(r"\[.*", "", palette[i]) for c, i in zip(now.values(), blocks)); b.c("time set noon")
    r = dict(done=bool(s.line and "Done" in s.line), broken=b.score(f"m{SPOT[0]}"), placed=b.score(f"u{SPOT[0]}"), stand=stand, all=len(blocks), secs=s.secs, line=s.line or "")
    b.check(number, doc, good(r), f"{'done' if r['done'] else r['line'][:120] or 'no end'} after {s.secs:.0f} s, {count} placed {r['placed']} times and broken {r['broken']} times, {stand} of {len(blocks)} stand", mark, [f"there is: {list(now.values())}"[:500]]); return r


def heart(b):
    "V3: a creaking heart that wakes up at night"
    tower = ["pale_oak_log[axis=y]", "creaking_heart[axis=y,creaking_heart_state=dormant,natural=false]", "pale_oak_log[axis=y]"]; bag = ["creaking_heart 8", "pale_oak_log 16", "cobblestone 64", "diamond_axe"]
    order(b, "V3 heart-day", heart.__doc__ + ", built by day", (1, 3, 1), tower[:2], [0, 1, 0], [], bag, "creaking_heart"); order(b, "V3 heart-night", heart.__doc__ + ", built at night", (1, 3, 1), tower[:2], [0, 1, 0], [], bag, "creaking_heart", hours="midnight")
    order(b, "V3 heart-stands", heart.__doc__ + ", it stands already and the rest is built", (2, 3, 1), [*tower[:2], "cobblestone"], [0, 2, 1, 2, 0, 2], [f"setblock {{x}} {{y{i}}} {{z}} {t}" for i, t in enumerate(tower)] + ["(3 s)"], bag, "creaking_heart", hours="midnight")


def dried(b):
    "V3: a dried ghast that got wet"
    order(b, "V3 dried", dried.__doc__, (1, 2, 1), ["dried_ghast[facing=north,hydration=0,waterlogged=true]", "cobblestone"], [0, 1], ["setblock {x} {y} {z+1} stone", "setblock {x} {y} {z-1} stone", "setblock {x-1} {y} {z} stone", "setblock {x+1} {y} {z} stone", "setblock {x} {y} {z} dried_ghast[facing=north,hydration=2,waterlogged=true]"], ["cobblestone 64", "dried_ghast 8", "diamond_pickaxe", "water_bucket"], "dried_ghast")


def shelf(b):
    "V3: shelves that redstone joins"
    s = "oak_shelf[facing=south,powered={},side_chain={},waterlogged=false]"; bag = ["oak_shelf 16", "redstone_block 16", "cobblestone 64", "diamond_axe"]
    order(b, "V3 shelf-joined", shelf.__doc__ + ", a row from nothing", (3, 2, 1), ["redstone_block", *(s.format("true", c) for c in ("right", "center", "left"))], [0, 0, 0, 1, 2, 3], [], bag, "oak_shelf")
    order(b, "V3 shelf-stands", shelf.__doc__ + ", planned one by one", (3, 2, 1), ["redstone_block", s.format("false", "unconnected")], [0, 0, 0, 1, 1, 1], [], bag, "oak_shelf")


def statue(b):
    "V3: the statue of a copper golem in the pose of its item"
    s = "copper_golem_statue[copper_golem_pose={},facing=south,waterlogged=false]"; sit = 'copper_golem_statue[block_state={copper_golem_pose:"sitting"}] 4'
    order(b, "V3 statue-other", "V3: a sitting statue wanted, standing ones in the bag", (1, 1, 1), [s.format("sitting")], [0], [], ["copper_golem_statue 4", "cobblestone 64", "diamond_pickaxe"], "copper_golem_statue", lambda r: not r["done"] and not r["placed"] and not r["broken"] and r["line"], "says what's missing, places none")
    order(b, "V3 statue-same", "V3: a sitting statue wanted, sitting ones in the bag", (1, 1, 1), [s.format("sitting")], [0], [], ["cobblestone 64", sit, "diamond_pickaxe"], "copper_golem_statue"); order(b, "V3 statue-plain", "V3: a standing statue wanted, standing ones in the bag", (1, 1, 1), [s.format("standing")], [0], [], ["copper_golem_statue 4", "cobblestone 64", "diamond_pickaxe"], "copper_golem_statue")


# ---- commands, files and what is drawn

def chain(b):
    'V10: "chain" in settings.txt and in commands is the iron chain. The game started with "blocksToDisallowBreaking chain,chest"'
    X, Z = 100, 13000; start = [l for l in b.g.chat(0) if re.search("(?i)chain|setting", l)]; b.mark(); b.t("#set blocksToDisallowBreaking", "(1 s)"); has = b.chat(); ok = any("iron_chain" in l and "chest" in l for l in has); b.check("V10 settings", chain.__doc__, ok, " | ".join(l[11:120] for l in has)[:400], "iron_chain and chest", start[:4])
    b.walk(); b.c(f"forceload add {X - 16} {Z - 16} {X + 16} {Z + 16}", "(3 s)", f"setblock {X + 6} -60 {Z} iron_chain", f"tp @p {X}.5 -60 {Z}.5", "(3 s)"); b.mark(); b.t("#goto chain"); t = b.g.until(lambda s: math.dist(s["pos"][::2], (X + 6.5, Z + .5)) < 2.2, 12); b.t("#stop")
    said = " | ".join(l[11:110] for l in b.chat())[:300]; b.mark(); b.t("#pickup chain", "(2 s)"); no = b.said("(?i)error|no item|invalid|exception|expected"); b.t("#stop"); b.check("V10 commands", "V10: #goto chain and #pickup chain", t is not None and not no, f"#goto {f'there after {t:.1f} s' if t else 'failed: ' + said}, #pickup {'failed: ' + no[0][11:160] if no else 'works'}", "both work")


KINDS = ["copper_chest", "exposed_copper_chest", "weathered_copper_chest", "oxidized_copper_chest", "waxed_copper_chest", "waxed_exposed_copper_chest", "waxed_weathered_copper_chest", "waxed_oxidized_copper_chest"]


def find(b):
    "V1: #find knows the eight copper chests"
    X, Z = 1000, 14000; b.walk(); b.c("tp @p 0.5 -60 4000.5", f"forceload add {X - 16} {Z - 16} {X + 48} {Z + 16}", "(4 s)", *(f"setblock {X + 3 * i} -60 {Z} {k}" for i, k in enumerate([*KINDS, "chest"])), f"tp @p {X}.5 -60 {Z + 5}.5", "(8 s)"); good, notes = 0, []
    for i, k in enumerate([*KINDS, "chest"]): b.mark(); b.t(f"#find {k}", "(1 s)"); ok = bool(b.said(rf"\b{X + 3 * i}\b")); good += ok; notes.append(f"{k}: {'found' if ok else ' | '.join(l[11:110] for l in b.chat())}")
    b.check("V1 find", find.__doc__, None if not notes[-1].endswith(": found") else good == 9, f"{good} of 9 found, the wooden one among them", "9", notes)


def bed(b):
    "V6: a bed that blows up is no waypoint"
    b.clean(); b.c("time set midnight"); r = {}
    for name, dim, y, x in (("Nether", "the_nether", 200, 0), ("End", "the_end", 100, 1000), ("Overworld", "overworld", -40, 200)):
        i = f"execute in minecraft:{dim} run "; b.c(i + f"forceload add {x - 8} -8 {x + 8} 8", "(5 s)", i + f"fill {x - 4} {y - 1} -4 {x + 5} {y - 1} 4 stone", i + f"fill {x - 4} {y} -4 {x + 5} {y + 3} 4 air", i + f"setblock {x + 3} {y} 0 red_bed[facing=east,part=head]", i + f"setblock {x + 2} {y} 0 red_bed[facing=east,part=foot]", "effect give @p resistance infinite 255 true", "effect give @p fire_resistance infinite 0 true", i + f"tp {ME} {x}.5 {y} 0.5 -90 30", "(5 s)"); b.hands(); b.g.do("look -90 30"); time.sleep(.3)
        ready = "red_bed" in str(b.cells(x + 2, y, 0, x + 2, y, 0)); b.g.do("click use"); time.sleep(1.5)
        if b.g.do("screen") != "none": b.g.do("close"); time.sleep(.5)
        gone = not b.passed(f"block {x + 2} {y} 0 red_bed") if dim == "overworld" else "red_bed" not in str(b.cells(x + 2, y, 0, x + 2, y, 0)); b.mark(); b.t("#wp list bed", "(1 s)"); r[name] = (ready, gone, bool(b.said("BED bed")), " | ".join(l[11:100] for l in b.chat())[:200])
        b.c(i + f"fill {x - 4} {y} -4 {x + 5} {y + 3} 4 air", i + f"forceload remove {x - 8} -8 {x + 8} 8")
    b.c("execute in minecraft:overworld run tp Tester 0.5 -60 4000.5", "time set noon", "effect clear @p", "(4 s)")
    b.check("V6 bed", bed.__doc__, None if not (r["Nether"][1] and r["End"][1]) else not r["Nether"][2] and not r["End"][2] and r["Overworld"][2], ", ".join(f"{k}: {'blew up' if v[1] else 'stands' if v[0] else 'was never there'}, {'a' if v[2] else 'no'} waypoint" for k, v in r.items()), "blew up twice without a waypoint, and one in the Overworld", [f"{k}: {v[3]}" for k, v in r.items()])


def dots(f):
    "A picture as rows of bytes, and how many bytes a dot takes"
    d = f.read_bytes(); i, z = 8, b""
    while i < len(d):
        n, kind = int.from_bytes(d[i:i + 4], "big"), d[i + 4:i + 8]
        if kind == b"IHDR": w, h, c = int.from_bytes(d[i + 8:i + 12], "big"), int.from_bytes(d[i + 12:i + 16], "big"), {2: 3, 6: 4}[d[i + 17]]
        if kind == b"IDAT": z += d[i + 8:i + 8 + n]
        i += n + 12
    raw, wide, up, rows = zlib.decompress(z), w * c, bytearray(w * c), []
    for y in range(h):
        at = y * (wide + 1); how, l = raw[at], bytearray(raw[at + 1:at + 1 + wide])
        for i in range(wide) if how else ():
            a, u, o = l[i - c] if i >= c else 0, up[i], up[i - c] if i >= c else 0
            if how == 4: e = a + u - o; l[i] = l[i] + min((a, u, o), key=lambda v: abs(e - v)) & 255
            else: l[i] = l[i] + (a if how == 1 else u if how == 2 else (a + u) // 2) & 255
        rows.append(l); up = l
    return rows, c


def green(b, name, f=None):
    "How many dots are as green as a goal, and how green the greener half of them is"
    rows, c = dots(f or picture(b, name)); g = sorted(e for l in rows for i in range(0, len(l), c) if (e := l[i + 1] - max(l[i], l[i + 2])) > 75); return len(g), g[len(g) * 3 // 4] if g else 0


def stage(b, X, Z):
    b.walk(); b.c("effect give @p night_vision infinite 0 true", f"forceload add {X - 16} {Z - 16} {X + 32} {Z + 16}", "(3 s)", f"fill {X - 12} -61 {Z - 14} {X + 30} -61 {Z + 14} stone", f"tp @p {X}.5 -60 {Z}.5 -90 10", "(4 s)"); b.hands(); b.g.do("render on"); b.g.do("look -90 10"); time.sleep(1)


def lines(b):
    "V9: with renderGoalIgnoreDepth off the goal shows in the open, and not behind a wall"
    X, Z = 100, 15000; tag = b.lab.jars["new"] == b.g.jar and "new" or "old"; stage(b, X, Z); r = {}
    try:
        for on in ("true", "false"):
            b.t(f"#renderGoalIgnoreDepth {on}", f"#goal {X + 6} -60 {Z}")
            for wall in (False, True): b.c(f"fill {X + 3} -60 {Z - 5} {X + 3} -55 {Z + 5} {'stone' if wall else 'air'}", "(1 s)"); r[on, wall] = green(b, f"{tag}-lines-{on}-{'wall' if wall else 'open'}.png")[0]
    finally: b.g.do("render off"); b.c(f"fill {X + 3} -60 {Z - 5} {X + 3} -55 {Z + 5} air"); b.t("#goal clear")
    b.check("V9 lines", lines.__doc__, None if r["true", False] < 100 or r["true", True] < 100 else r["false", False] > 100 and r["false", True] < 20, f"green dots with the setting on: {r['true', False]} in the open, {r['true', True]} behind a wall; off: {r['false', False]} in the open, {r['false', True]} behind a wall", "many, many, many, none")


def goals(b):
    "V12: the boxes of a goal with several places are as thin as that of a single one"
    X, Z = 100, 16000; tag = b.lab.jars["new"] == b.g.jar and "new" or "old"; b.c(f"forceload add {X - 16} {Z - 16} {X + 40} {Z + 16}", "(2 s)", *(f"setblock {X + 28} -60 {Z + k} gold_ore" for k in (-3, 0, 3))); stage(b, X, Z)
    try:
        b.t(f"#goal {X + 10} -60 {Z}", "(1 s)"); one = green(b, f"{tag}-goals-one.png"); b.t("#goal clear", "#allowBreak true", "#mine gold_ore"); b.g.until(lambda s: s["pos"][0] > X + 15, 20, .02); f = picture(b, f"{tag}-goals-many.png"); p = b.g.state()["pos"]; b.t("#stop"); many = green(b, "", f)
    finally: b.g.do("render off"); b.t("#stop")
    b.check("V12 goals", goals.__doc__, None if one[0] < 100 or many[0] < 100 else many[1] <= one[1] * 1.25, f"one: {one[0]} green dots, {one[1]} of 255 green; several: {many[0]} dots, {many[1]}, he's at {show(p)}", "as green as one")


def written(rows, c):
    "The lower left of a picture, a dot of the game's letters a character, only what's as light as letters are. Two dots of the picture make one of those"
    h = len(rows); return ["".join("#" if min(rows[y][x * c:x * c + 3]) > 150 else " " for x in range(0, 420, 2)).rstrip() for y in range(h * 5 // 8, h * 15 // 16, 2)]


def chat(b):
    'V8: with the chat on "Commands Only" one still sees what Baritone says'
    X, Z = 100, 17000; tag = b.lab.jars["new"] == b.g.jar and "new" or "old"; r = {}; b.g.stop()
    for value, name in (("0", "shown"), ("1", "commands only")):
        LAB.OPTIONS["chatVisibility"] = value
        try: b.g.start().join()
        finally: LAB.OPTIONS.pop("chatVisibility")
        awake(b); stage(b, X, Z); has = re.search("chatVisibility:.*", (b.g.dir / "options.txt").read_text()); b.c(f"fill {X - 12} -61 {Z - 14} {X + 30} -61 {Z + 14} black_concrete", f"fill {X + 8} -60 {Z - 1} {X + 10} -58 {Z + 1} bedrock"); b.g.do("look -90 60"); b.t("#chatDebug false"); time.sleep(14)
        try:
            for what, say in (("asked", "#version"), ("unasked", f"#goto {X + 9} -60 {Z}")):
                before = written(*dots(picture(b, f"{tag}-chat-{value}-{what}-before.png"))); b.t(say, "(1.5 s)" if what == "asked" else "(8 s)"); after = written(*dots(picture(b, f"{tag}-chat-{value}-{what}-after.png"))); n = sum(l.count("#") for l in after) - sum(l.count("#") for l in before); r[name, what] = n
                b.lab.say(f"  {name}, {what}: {has and has[0]}, {n} light dots more"); [b.lab.say("    |" + l) for l in after if l]; b.t("#stop"); time.sleep(12)
        finally: b.g.do("render off")
        b.g.stop()
    b.g.start().join(); b.check("V8 chat", chat.__doc__, None if min(r["shown", w] for w in ("asked", "unasked")) < 60 else all(r["commands only", w] > r["shown", w] * .4 for w in ("asked", "unasked")), f"light dots in the corner of the chat: {r}", "about as many with commands only")


ALL = dict(ice=(ice, (1, 21, 5)), ghast=(ghast, (1, 21, 6)), pane=(pane, (1, 21, 4)), forest=(forest, (1, 21, 5)), farm=(farm, (1, 21, 5)), geyser=(geyser, (26, 2)), bridge=(bridge, (1, 21, 5)),
           litter=(litter, (1, 21, 5)), petals=(petals, (1, 21, 4)), heart=(heart, (1, 21, 5)), dried=(dried, (1, 21, 6)), shelf=(shelf, (1, 21, 9)), statue=(statue, (1, 21, 9)), candles=(candles, (1, 21, 4)),
           chain=(chain, (1, 21, 9)), find=(find, (1, 21, 9)), bed=(bed, (1, 21, 11)), lines=(lines, (26, 2)), goals=(goals, (1, 21, 11)), chat=(chat, (26, 1)))
GROUPS = dict(walk="ice ghast pane forest farm geyser bridge", build="litter petals heart dried shelf statue candles", look="chain find bed lines goals chat")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("what", nargs="*", default=["all"]); p.add_argument("--n", type=int); q = p.parse_args(more); N[0] = q.n; names = [n for w in q.what for n in (" ".join(GROUPS.values()) if w == "all" else GROUPS.get(w, w)).split()]; names = [n for n in names if lab.since(*ALL[n][1])]
    if "chain" in names: names.remove("chain"); names.insert(0, "chain"); game = lab.game; lab.game = lambda *a, **k: game(*a, **{**k, "settings": {"blocksToDisallowBreaking": "chain,chest"}})
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if lab.jars["old"]: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        E.SPOT[0] = SPOT[0] = 0; b = Batch(lab, build); awake(b); each(b, [(n, ALL[n][0]) for n in names]); time.sleep(1.1); fast, slow = sneaks(b.g.ticks()); lab.say(f"  in all of it {fast} of {fast + slow} ticks of sneaking were pushed too hard"); b.g.stop(); b.s.stop()
