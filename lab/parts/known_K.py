"""Builds that never came to an end: known_K [tower,closed,wall,stair,pillar,castle] [--n N] [--first N]
With "NEW vs OLD" both builds fly the same scenes, one after the other. Every plan is a .schem with air around it, given with #build.
Counted for every start: done, blocks missing, blocks left where the plan wants air, seconds, and the longest time without anything of the plan placed or cleared"""
import argparse, gzip, itertools, json, math, pathlib, random, re, shutil, time
from batch import Batch, each
from parts.second_look import awake, END

SPOT, N, FIRST = [0], [None], [0]
Z = 2210
S, C, W, G, R = "stone_bricks", "cobblestone", "spruce_planks", "glass", "waxed_cut_copper"
BAG = [f"{S} 64", f"{C} 64", f"{W} 64", f"{G} 64", f"{R} 64", f"{R} 64", "dirt 64", "diamond_pickaxe", f"{S} 64"]


def schem(b, name, cells, size):
    w, h, l = size; names = ["air", *sorted(set(cells.values()))]; ix = {n: i for i, n in enumerate(names)}; head = lambda k, n: bytes([k]) + len(n).to_bytes(2, "big") + n.encode()
    data = bytes(ix[cells.get((x, y, z), "air")] for y in range(h) for z in range(l) for x in range(w))
    out = head(10, "Schematic") + head(3, "Version") + (2).to_bytes(4, "big") + head(3, "DataVersion") + (4189).to_bytes(4, "big") + b"".join(head(2, k) + v.to_bytes(2, "big") for k, v in (("Width", w), ("Height", h), ("Length", l)))
    out += head(10, "Palette") + b"".join(head(3, "minecraft:" + n) + i.to_bytes(4, "big") for i, n in enumerate(names)) + b"\0"
    d = b.g.dir / "schematics"; d.mkdir(exist_ok=True); (d / f"{name}.schem").write_bytes(gzip.compress(out + head(7, "BlockData") + len(data).to_bytes(4, "big") + data + b"\0", mtime=0))


base = lambda s: re.sub(r"\[.*", "", s)


def track(b, look, o, seconds=14):
    "What he does while nothing comes of it: where he is, and each block that comes and goes"
    old, t0, out, last = look(), time.monotonic(), [], None
    while time.monotonic() - t0 < seconds:
        now = look(); s = b.g.state(); t = f"{time.monotonic() - t0:.1f}"
        for p, c in now.items():
            if c != old.get(p): out.append(f"{t} [{p[0] - o[0]},{p[1] - o[1]},{p[2] - o[2]} {base(old.get(p, '?'))}>{base(c)}]")
        at = tuple(round(v - q, 1) for v, q in zip(s["pos"], o))
        if last is None or math.dist(at, last) > .4: out.append(f"{t} at {at[0]} {at[1]} {at[2]}"); last = at
        old = now; time.sleep(.1)
    return " | ".join(out)[:1500] + " ## " + b.tell()[0][-900:]


def job(b, name, cells, size, start, seconds=120, layers=0, creative=True, before=(), bag=BAG, up=0, file=None, floor=True, every=1.0, extra=(), give=True):
    SPOT[0] += 1; w, h, l = size; x, y, z = 8 + 48 * (SPOT[0] % 24), -60 + up, Z
    b.clean(*(["#buildInLayers true", f"#layerHeight {layers}"] if layers else []), *extra); b.c(f"forceload add {x - 12} {z - 12} {x + w + 12} {z + l + 12}", f"tp @p {x - 6}.5 -60 {z - 6}.5", "(1 s)")
    b.c("gamerule commandModificationBlockLimit 1000000")
    for a in range(-60, -12, 8): b.c(f"fill {x - 10} {a} {z - 10} {x + w + 9} {a + 7} {z + l + 9} air")
    b.c(f"fill {x - 10} -64 {z - 10} {x + w + 9} -61 {z + l + 9} stone")
    at = lambda c: re.sub(r"\{([xyz])([+-]?[\d.]*)\}", lambda m: f"{ {'x': x, 'y': y, 'z': z}[m[1]] + float(m[2] or 0):g}", c)
    if not file: schem(b, name.split()[0], cells, size)
    b.c(*(at(c) for c in before), *([f"gamemode creative @p"] if creative else []), *(f"item replace entity @p hotbar.{i} with {t}" for i, t in enumerate(bag) if t), at(f"tp @p {start}"), "(2 s)"); b.g.do(f"mark {name.replace(' ', '_')}"); b.mark()
    look = lambda: b.cells(x, y, z, x + w - 1, y + h - 1, z + l - 1)
    def count():
        now = look(); miss = [p for p, c in cells.items() if base(now.get((p[0] + x, p[1] + y, p[2] + z), "?")) != base(c)]; over = [(p[0] - x, p[1] - y, p[2] - z) for p, c in now.items() if c not in ("air", "?") and (p[0] - x, p[1] - y, p[2] - z) not in cells]; return miss, over
    b.t(f"#build {file or name.split()[0]}.schem {x} {y} {z}"); t0 = time.monotonic(); best = tidy = None; since = t0; idle = 0; line = "no last word"; bad = (0, 0, 0); died = False
    while time.monotonic() - t0 < seconds:
        time.sleep(every); s = b.g.state(); died |= bool(s and (s["hp"] <= 0 or "d" in s["flags"])); said = b.said(END)
        miss, over = count(); n = (len(miss), len(over)); t = time.monotonic()  # what he climbed on goes at the end of each layer, that's work too
        if best is None or n < best: best, since = n, t
        if len(miss) < 6 and (tidy is None or sum(n) < tidy): tidy, since = sum(n), t  # a step less, also while a block is out for the way
        idle = max(idle, t - since)
        if give and idle > 200 and seconds > 300: break  # nothing more to see
        if said or died: line = said[-1] if said else "died"; break
    secs = time.monotonic() - t0; trace = track(b, look, (x, y, z)) if line == "no last word" else ""; time.sleep(.6); end = b.g.state()["pos"]; b.t("#stop"); time.sleep(.3); miss, over = count(); b.c(f"forceload remove {x - 12} {z - 12} {x + w + 12} {z + l + 12}")
    done = "Done" in line; show = lambda ps: " ".join("%d,%d,%d" % p for p in ps[:5]); at_ = " ".join(f"{v - o:.1f}" for v, o in zip(end, (x, y, z)))
    r = dict(name=name, done=done, miss=len(miss), over=len(over), secs=secs, idle=idle, died=died, line=f"{name}: {'done' if done else line.replace('[Baritone] ', '')[:140]} after {secs:.0f} s, {len(miss)} of {len(cells)} missing ({show(miss)}), {len(over)} too many ({show(over)}), {idle:.0f} s without a change, he's at {at_}{', DIED' if died else ''}")
    b.lab.say("  " + r["line"] + ("\n    " + trace if trace else "")); return r


def report(b, number, doc, runs):
    good = [r["done"] and not r["miss"] and not r["over"] and not r["died"] for r in runs]
    b.lab.result(number, doc, all(good), f"{sum(good)} of {len(runs)} done, right and clean, {sum(not r['done'] and 'no last word' in r['line'] for r in runs)} never ended, {sum(r['miss'] for r in runs)} missing, {sum(r['over'] for r in runs)} left, {sum(r['secs'] for r in runs):.0f} s together", "all", [r["line"] for r, g in zip(runs, good) if not g])


def some(jobs): return jobs[FIRST[0]:][:N[0]]


def ring(r): return [(dx, dz) for dx in range(-r - 2, r + 3) for dz in range(-r - 2, r + 3)]


def tower(r, h, roof=True, walk=False, door=False):
    "Round, with a rim, a pointed roof that is hollow, and a walkway up at the side"
    B = {}; o = r + 4; inn = lambda dx, dz, q: dx * dx + dz * dz <= q * q
    for y in range(h):
        for dx, dz in ring(r):
            if inn(dx, dz, r + .4) and not inn(dx, dz, r - .6): B[o + dx, y, o + dz] = C if y < 2 else S
            elif inn(dx, dz, r - .6) and y == 0: B[o + dx, y, o + dz] = C
    if roof:
        for dx, dz in ring(r):
            if inn(dx, dz, r + 1.4): B[o + dx, h, o + dz] = W
        y, q = h + 1, r + 1.4
        while q > .3:
            for dx, dz in ring(r):
                if inn(dx, dz, q) and not inn(dx, dz, q - 1.5): B[o + dx, y, o + dz] = R
            y += 1; q -= .62
        B[o, y, o] = R
    if walk:
        for i in range(r + 1, r + 6):
            for y in range(h - 2): B[o + i, y, o] = S
            B[o + i, h - 3, o + 1] = W
    if door:
        for y in (1, 2): B.pop((o, y, o + r), None)
    side = 2 * o + 1; return B, (side + (3 if walk else 0), max(p[1] for p in B) + 3, side)


STARTS = ("{x-3}.5 {y} {z-3}.5 -45 0", "{x6}.5 {y} {z-4}.5 0 0", "{x-4}.5 {y} {z8}.5 -90 0")
start = lambda s: s.replace("}.5", ".5}")


def towers(b):
    "A round tower with a walkway and a hollow roof, in layers of four"
    B, size = tower(3, 6, walk=True); runs = [job(b, f"tower from {i}, {'creative' if c else 'survival'}", B, size, start(s), 240, 4, c) for (i, s), c in some(list(itertools.product(enumerate(STARTS), (True, False))))]; report(b, "tower", towers.__doc__, runs)


def lids(b):
    "Only the top of it, on a tower that stands: a floor with a hollow roof on it, in layers of four"
    B, size = tower(3, 3); runs = [job(b, f"roof from {i}, {'creative' if c else 'survival'}", B, size, start(s), 150, 4, c) for (i, s), c in some(list(itertools.product(enumerate((*STARTS, "{x7}.5 {y4} {z7}.5 0 0")), (True, False))))]; report(b, "roof", lids.__doc__, runs)


def closed(b):
    "A round tower without a door, row by row"
    B, size = tower(3, 9, roof=False); inside = "{x7.5} {y1} {z7.5} 0 0"; half = {p: c for p, c in B.items() if p[1] < 8}; runs = []
    for (name, s, set_), c in some(list(itertools.product((("from outside", start(STARTS[0]), {}), ("he's in it, up to row 8", inside, half), ("he's at its wall, up to row 8", "{x6.5} {y1} {z5.5} 180 0", half)), (True, False)))):
        runs.append(job(b, f"closed {name}, {'creative' if c else 'survival'}", B, size, s, 150, 1, c, before=[f"setblock {{x{x}}} {{y{y}}} {{z{z}}} {k}" for (x, y, z), k in set_.items()]))
    report(b, "closed", closed.__doc__, runs)


def pillar(b):
    "Up on his own pillar of dirt, ten high, beside a wall that is done but for the top row"
    B = {(x, y, 6): S for x in range(3, 10) for y in range(11)}; runs = []
    for (at, layers), c in some(list(itertools.product((((6, 2), 1), ((1, 6), 1), ((6, 2), 0), ((11, 9), 1)), (True, False)))):
        runs.append(job(b, f"pillar at {at[0]} {at[1]}, layers {layers}, {'creative' if c else 'survival'}", B, (13, 14, 13), f"{{x{at[0]}.5}} {{y10}} {{z{at[1]}.5}} 0 0", 120, layers, c, before=["fill {x3} {y} {z6} {x9} {y9} {z6} stone_bricks", f"fill {{x{at[0]}}} {{y}} {{z{at[1]}}} {{x{at[0]}}} {{y9}} {{z{at[1]}}} dirt"]))
    report(b, "pillar", pillar.__doc__, runs)


def slow(b):
    "Honest work that takes its time: obsidian by hand, two ends 200 blocks apart, obsidian behind lava. Has to end with done, and never with a pause"
    far = {(x, 0, 6): S for x in (3, 4, 5, 100, 101, 196, 197, 198)}; one = {(6, 0, 6): S}; runs = []
    for name, cells, size, before, bag, secs in some([("obsidian by hand", one, (13, 3, 13), ["setblock {x6} {y1} {z6} obsidian", "setblock {x6} {y2} {z6} obsidian"], [f"{S} 64"], 700), ("far ends", far, (202, 3, 13), [], BAG, 300), ("lava to fill", {(x, 0, z): S for x in range(3, 10) for z in range(3, 10)}, (13, 3, 13), ["fill {x3} {y} {z3} {x9} {y} {z9} lava", "fill {x2} {y} {z2} {x10} {y} {z2} stone", "fill {x2} {y} {z10} {x10} {y} {z10} stone", "fill {x2} {y} {z2} {x2} {y} {z10} stone", "fill {x10} {y} {z2} {x10} {y} {z10} stone"], BAG, 200)]):
        runs.append(job(b, name, cells, size, "{x6.5} {y} {z0.5} 0 0", secs, 0, False, before=before, bag=bag, give=False))
    b.lab.result("slow", slow.__doc__, all("Pausing" not in r["line"] and "never" not in r["line"] for r in runs), "; ".join(r["line"][:160] for r in runs), "none pauses")


def wall(b):
    "A wall eleven high from the ground, with battlements"
    B = {(x, y, 6): S for x in range(3, 10) for y in range(10)}; B.update({(x, 10, 6): S for x in range(3, 10, 2)}); runs = [job(b, f"wall layers {k}, start {i}", B, (13, 14, 13), start(s), 180, k) for (i, s), k in some(list(itertools.product(enumerate(STARTS), (1, 4, 0))))]; report(b, "wall", wall.__doc__, runs)


def stair(b):
    "Stairs close before him, that he can only just reach"
    runs = []
    for (dist, up, dx), facing in some(list(itertools.product(itertools.product((3.6, 4.0, 4.3, 4.5, 4.7), (0, 1), (0,)), ("north", "south")))):
        B = {(x, 0, 6): f"{R}_stairs[facing={facing},half=bottom,shape=straight]" for x in range(4, 9)}; bag = [*BAG[:5], f"{R}_stairs 64", "dirt 64"]
        runs.append(job(b, f"stair {facing} from {dist}, {up} up", B, (13, 3, 13), f"{{x6.5}} {{y-{up}}} {{z{7 + dist}}} 180 0", 45, 1, up=up, bag=bag, before=[*(["fill {x3} {y-1} {z3} {x10} {y-1} {z6} stone"] if up else [])]))
    report(b, "stair", stair.__doc__, runs)


def temple(b):
    "The stepped temple, begun where he stood and looked at the first stair, only until 60 are there"
    shutil.copy(pathlib.Path(__file__).parents[1] / "data" / "plans" / "temple.schem", (b.g.dir / "schematics").mkdir(exist_ok=True) or b.g.dir / "schematics"); runs = []
    for i, at in some(list(enumerate(("17 {} 36.5", "17.5 {} 36.5", "17 {} 36.2", "16.3 {} 36.7", "-3 {} 32")))):
        for up in (1, 0):
            SPOT[0] += 1; x, y, z = 8 + 48 * (SPOT[0] % 24), -60 + up, Z; b.clean("#buildInLayers true"); b.c(f"forceload add {x - 12} {z - 12} {x + 47} {z + 47}", f"tp @p {x - 6}.5 -60 {z - 6}.5", "(1 s)", *(f"fill {x - 10} {a} {z - 10} {x + 44} {a + 9} {z + 44} air" for a in (-60, -50, -40)), f"fill {x - 10} -64 {z - 10} {x + 44} -61 {z + 44} stone", "gamemode creative @p", *(f"item replace entity @p hotbar.{j} with {t} 64" for j, t in enumerate(("deepslate_tiles", "waxed_cut_copper_stairs", "polished_blackstone_bricks", "waxed_cut_copper", "stone_bricks", "shroomlight", "dirt", "cobblestone"))))
            px, py, pz = at.format(0).split(); b.c(f"tp @p {x + float(px):g} -60 {z + float(pz):g} 160 10", "(2 s)"); b.g.do("mark temple"); b.mark(); b.t(f"#build temple.schem {x} {y} {z}"); t0 = time.monotonic(); n = 0; first = None
            while time.monotonic() - t0 < 45 and n < 60:
                time.sleep(1); n = sum(c not in ("air", "?") for c in b.cells(x, y, z, x + 34, y + 3, z + 34).values())
                if n and first is None: first = time.monotonic() - t0
            s = time.monotonic() - t0; p = b.g.state()["pos"]
            if n < 60:
                q = [b.g.state() for _ in range(40) if not time.sleep(.05)]; b.lab.say("    looks " + " ".join(f"{r['yaw']:.1f}/{r['pitch']:.1f}{r['flags']}" for r in q)); b.lab.say("    " + track(b, lambda: b.cells(x, y - 1, z, x + 34, y + 3, z + 34), (x, y, z), 6))
            b.t("#stop"); runs.append((n >= 60, f"temple from {at.format(-up)}: {n} blocks after {s:.0f} s, the first after {first or 0:.0f} s, he's at {p[0] - x:.1f} {p[1] - y:.1f} {p[2] - z:.1f}")); b.lab.say("  " + runs[-1][1])
    b.lab.result("temple", temple.__doc__, all(r[0] for r in runs), f"{sum(r[0] for r in runs)} of {len(runs)} got going", "all", [r[1] for r in runs if not r[0]])


def hill(b):
    "The same temple on grass, where the ground falls off one before the stair and he stands down there. Only until 25 are there"
    (b.g.dir / "schematics").mkdir(exist_ok=True); shutil.copy(pathlib.Path(__file__).parents[1] / "data" / "plans" / "temple.schem", b.g.dir / "schematics"); runs = []; b.c("gamerule commandModificationBlockLimit 1000000")
    for edge, plants, px in some(list(itertools.product((32, 33, 34, 35), ("", "short_grass", "tall_grass"), (17, 17.5)))):
        SPOT[0] += 1; x, y, z = 8 + 48 * (SPOT[0] % 24), -59, Z; b.clean("#buildInLayers true"); b.c(f"forceload add {x - 12} {z - 12} {x + 47} {z + 47}", f"tp @p {x - 6}.5 -50 {z + 46}.5", "(1 s)", f"fill {x - 10} -60 {z - 10} {x + 44} -30 {z + 44} air", f"fill {x - 10} -64 {z - 10} {x + 44} -61 {z + 44} grass_block", f"fill {x - 10} -60 {z - 10} {x + 44} -60 {z + edge - 1} grass_block")
        if plants:
            r = random.Random(edge); spots = [(i, k) for i in range(8, 28) for k in range(26, 40) if r.random() < .35 and (i, k) not in ((16, 36), (17, 36))]
            b.c(*(c for i, k in spots for c in ([f"setblock {x + i} {y - (k >= edge)} {z + k} short_grass"] if plants == "short_grass" else [f"setblock {x + i} {y - (k >= edge)} {z + k} tall_grass[half=lower]", f"setblock {x + i} {y + 1 - (k >= edge)} {z + k} tall_grass[half=upper]"])))
        b.c("gamemode creative @p", *(f"item replace entity @p hotbar.{j} with {t} 64" for j, t in enumerate(("deepslate_tiles", "waxed_cut_copper_stairs", "polished_blackstone_bricks", "waxed_cut_copper", "stone_bricks", "shroomlight", "dirt", "cobblestone"))), f"tp @p {x + px:g} -60 {z + 36.5:g} 160 10", "(2 s)")
        look = lambda: b.cells(x, y, z, x + 34, y + 3, z + 34); count = lambda: sum(base(c) in ("deepslate_tiles", "waxed_cut_copper_stairs", "polished_blackstone_bricks") for c in look().values()); b.g.do("mark hill"); b.mark(); b.t(f"#build temple.schem {x} {y} {z}"); t0 = time.monotonic(); n = 0; first = None
        while time.monotonic() - t0 < 40 and n < 25:
            time.sleep(1); n = count(); first = time.monotonic() - t0 if n and first is None else first
        s = time.monotonic() - t0; p = b.g.state()["pos"]
        if n < 25: q = [b.g.state() for _ in range(40) if not time.sleep(.05)]; b.lab.say("    looks " + " ".join(f"{r['yaw']:.1f}/{r['pitch']:.1f}{r['flags']}" for r in q)); b.lab.say("    " + track(b, look, (x, y, z), 6))
        b.t("#stop"); runs.append((n >= 25, f"edge {edge}, {plants or 'bare'}, from {px}: {n} blocks after {s:.0f} s, the first after {first or 0:.0f} s, he's at {p[0] - x:.1f} {p[1] - y:.1f} {p[2] - z:.1f}")); b.lab.say("  " + runs[-1][1])
    b.lab.result("hill", hill.__doc__, all(r[0] for r in runs), f"{sum(r[0] for r in runs)} of {len(runs)} got going", "all", [r[1] for r in runs if not r[0]])


def castle_cells():
    st = lambda m, f: f"{m}_stairs[facing={f},half=bottom,shape=straight]"; B = {}; M, SIDE = 3, 27; L = "spruce_log[axis=y]"
    def put(x, y, z, c): B[x, y, z] = c
    def one(cx, cz, r, h, roof):
        inn = lambda dx, dz, q: dx * dx + dz * dz <= q * q; near = [(dx, dz) for dx in range(-r - 1, r + 2) for dz in range(-r - 1, r + 2)]
        for y in range(h):
            for dx, dz in near:
                if inn(dx, dz, r + .4) and not inn(dx, dz, r - .6): put(cx + dx, y, cz + dz, C if y < 2 else S)
                elif inn(dx, dz, r - .6) and y == 0: put(cx + dx, y, cz + dz, C)
        for dx, dz in near:
            if inn(dx, dz, r + 1.4): put(cx + dx, h, cz + dz, W)
        y, q = h + 1, r + 1.4
        while q > .3:
            for dx, dz in near:
                if inn(dx, dz, q) and not inn(dx, dz, q - 1.5): put(cx + dx, y, cz + dz, R)
            y += 1; q -= roof
        put(cx, y, cz, R); [put(cx, y + k, cz, "spruce_fence") for k in (1, 2, 3)]; put(cx + 1, y + 3, cz, "orange_wool"); put(cx + 2, y + 3, cz, "orange_wool"); put(cx + 1, y + 2, cz, "orange_wool")
        for yy in (5, h - 3):
            for dx, dz in ((r, 0), (-r, 0), (0, r), (0, -r)): put(cx + dx, yy, cz + dz, G); put(cx + dx, yy + 1, cz + dz, G)
    a, e, H = M + 3, M + SIDE - 4, 7
    for i in range(a + 3, e - 2):
        for y in range(H):
            for x, z in ((i, a), (i, e), (a, i), (e, i)): put(x, y, z, C if y < 2 else S)
        for x, z, dx, dz in ((i, a, 0, 1), (i, e, 0, -1), (a, i, 1, 0), (e, i, -1, 0)):
            put(x + dx, H - 2, z + dz, W)
            if (i - a) % 2: put(x, H, z, S)
    for cx, cz in ((a, a), (a, e), (e, a), (e, e)): one(cx, cz, 3, 13, .62)
    c = (a + e) // 2
    for dx in range(-3, 4):
        for y in range(H + 3):
            for z in (e, e + 1):
                if abs(dx) <= 1 and y < 4 or dx == 0 and y == 4: B.pop((c + dx, y, z), None)
                else: put(c + dx, y, z, C if y < 2 else S)
        if dx % 2: put(c + dx, H + 3, e + 1, S)
        put(c + dx, H + 2, e, S)
    for dx in (-1, 0, 1):
        for y in range(3, 5 if dx == 0 else 4): put(c + dx, y, e, "spruce_fence")
    x0, x1, z0, z1, KH = c - 5, c + 5, c - 5, c + 3, 14
    for y in range(KH):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x in (x0, x1) or z in (z0, z1): put(x, y, z, L if x in (x0, x1) and z in (z0, z1) else C if y < 2 else W if y == 6 else S)
                elif y == 0: put(x, y, z, W)
    for y in (3, 4, 9, 10, 11):
        for x in (c - 3, c, c + 3): put(x, y, z0, G); put(x, y, z1, G)
        for z in (c - 3, c - 1, c + 1): put(x0, y, z, G); put(x1, y, z, G)
    for y in (1, 2): B.pop((c, y, z1), None)
    for y in (3, 4): put(c, y, z1, S)
    k, p, q = 0, z0 - 1, z1 + 1
    while p <= q:
        for x in range(x0 - 1, x1 + 2):
            put(x, KH + k, p, st(R, "south") if p < q else R)
            if q > p: put(x, KH + k, q, st(R, "north"))
        for x in (x0, x1):
            for z in range(p + 1, q): put(x, KH + k, z, W)
        p += 1; q -= 1; k += 1
    for x in (x0, x1): put(x, KH + 2, (z0 + z1) // 2, G)
    side = max(max(p[0], p[2]) for p in B) + 1 + M; return B, (side, max(p[1] for p in B) + 3, side)


CASTLE = [f"{S} 64", f"{C} 64", f"{W} 64", f"{G} 64", f"{R} 64", f"{R}_stairs 64", "spruce_log 64", "spruce_fence 64", "orange_wool 64"]


def castle(b, height=4):
    "The castle of the film, whole"
    B, size = castle_cells(); report(b, f"castle{height}", castle.__doc__, [job(b, f"castle layers {height}", B, size, "{x-4.5} {y} {z16.5} -90 0", 2900, height, bag=CASTLE, every=5)])


def stuck(b):
    "The castle as it stood when he went round and round in the film: on from there"
    B, size = castle_cells(); runs = json.loads((pathlib.Path(__file__).parents[1] / "data" / "stuck-castle.json").read_text()); before = [f"fill {{x{q[0]}}} {{y{q[1]}}} {{z{q[2]}}} {{x{q[4]}}} {{y{q[1]}}} {{z{q[2]}}} {q[3]}" for q in runs]
    report(b, "stuck", stuck.__doc__, [job(b, f"stuck from {i}", B, size, at, 400, 4, bag=CASTLE, before=before, every=5) for i, at in some(list(enumerate(("{x26.5} {y14} {z24.5} 90 40", "{x22.6} {y14} {z21.5} 0 0", "{x-4.5} {y} {z16.5} -90 0"))))])


CHECKS = [("tower", towers), ("roof", lids), ("closed", closed), ("pillar", pillar), ("wall", wall), ("slow", slow), ("stair", stair), ("temple", temple), ("hill", hill), ("castle", castle), ("stuck", stuck), ("castle1", lambda b: castle(b, 1)), ("castle0", lambda b: castle(b, 0))]


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="roof,closed,pillar,temple"); p.add_argument("--n", type=int); p.add_argument("--first", type=int, default=0); q = p.parse_args(more); N[0], FIRST[0] = q.n, q.first; only = q.only.split(",")
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for k in only: each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
