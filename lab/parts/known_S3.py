"""Big builds, whole: known_S3 [castle4,castle1,castle0,hall..,barn..,tower..,temple..,survival..] with "NEW vs OLD" both fly the same.
Each name is a plan and how: "hall4" is layers of four in creative, "hall4s" the same in survival, where the lab puts more into the bag. Counted: done, right, nothing left, nothing dug beside it, seconds, ticks over 100 ms, searches over 50 ms"""
import argparse, gzip, pathlib, re, struct, time
from batch import Batch
from parts import known_K as K
from parts.second_look import awake, END

S, C, W, G, R = K.S, K.C, K.W, K.G, K.R
st = lambda m, f, h="bottom": f"{m}_stairs[facing={f},half={h},shape=straight]"
HERE = pathlib.Path(__file__).parents[1] / "data"


def hall():
    "20 x 20, three floors with a hole for the stairs, windows, a roof of stairs"
    B = {}; M = 3; n = 20; at = lambda x, y, z, c: B.__setitem__((x + M, y, z + M), c)
    for y in range(10):
        for x in range(n):
            for z in range(n):
                edge = x in (0, n - 1) or z in (0, n - 1); i = x if z in (0, n - 1) else z
                if edge: at(x, y, z, C if y == 0 else G if y % 5 in (2, 3) and i % 4 in (2, 3) and 1 < i < n - 2 else S)
                elif y in (0, 5): at(x, y, z, W)
                elif y in (1, 2, 3, 4, 6, 7, 8, 9) and x in (6, 13) and z in (6, 13): at(x, y, z, "spruce_log[axis=y]")
    for y in (1, 2): B.pop((n // 2 + M, y, M)); B.pop((n // 2 - 1 + M, y, M))
    for i in range(5):
        for z in (9, 10): at(3 + i, 1 + i, z, st("spruce", "east"))
    for x in (3, 4, 5, 6):
        for z in (9, 10): B.pop((x + M, 5, z + M), None)
    k, p, q = 0, -1, n
    while p < q:
        for x in range(-1, n + 1): at(x, 10 + k, p, st(R, "south")); at(x, 10 + k, q, st(R, "north"))
        for x in (0, n - 1):
            for z in range(p + 1, q): at(x, 10 + k, z, W)
        p += 1; q -= 1; k += 1
    side = n + 2 * M; return B, (side, max(y for _, y, _ in B) + 3, side)


def keep():
    "A high house, 11 x 11 and 24 up, with a floor every four and a balcony round each, and a flat roof with a rim"
    B = {}; M = 4; n = 11; at = lambda x, y, z, c: B.__setitem__((x + M, y, z + M), c)
    for y in range(24):
        for x in range(n):
            for z in range(n):
                edge = x in (0, n - 1) or z in (0, n - 1); i = x if z in (0, n - 1) else z
                if edge: at(x, y, z, "spruce_log[axis=y]" if x in (0, n - 1) and z in (0, n - 1) else G if y % 4 == 2 and i % 3 == 1 else S)
                elif y % 4 == 0 and not (y and x in (2, 3) and z in (2, 3)): at(x, y, z, W)
        if y and y % 8 == 0:
            for x in range(-1, n + 1):
                for z in range(-1, n + 1):
                    if x in (-1, n) or z in (-1, n): at(x, y, z, W); at(x, y + 1, z, "spruce_fence")
    for y in (1, 2): B.pop((n // 2 + M, y, M))
    for x in range(-1, n + 1):
        for z in range(-1, n + 1):
            at(x, 24, z, C)
            if (x in (-1, n) or z in (-1, n)) and (x + z) % 2: at(x, 25, z, S)
    side = n + 2 * M; return B, (side, 29, side)


def read(name):
    "A .schem as cells"
    d = gzip.decompress((HERE / "plans" / f"{name}.schem").read_bytes()); i = 0
    def u(f): nonlocal i; v = struct.unpack_from(f, d, i)[0]; i += struct.calcsize(f); return v
    def txt(): nonlocal i; k = u(">H"); v = d[i:i + k].decode(); i += k; return v
    def tag(t):
        nonlocal i
        if t in (1, 2, 3, 4, 5, 6): return u({1: ">b", 2: ">h", 3: ">i", 4: ">q", 5: ">f", 6: ">d"}[t])
        if t == 7: k = u(">i"); v = d[i:i + k]; i += k; return v
        if t == 8: return txt()
        if t == 9: k = u(">b"); return [tag(k) for _ in range(u(">i"))]
        if t == 11: return [u(">i") for _ in range(u(">i"))]
        if t == 12: return [u(">q") for _ in range(u(">i"))]
        o = {}
        while (k := u(">b")): m = txt(); o[m] = tag(k)
        return o
    k = u(">b"); txt(); r = tag(k); r = r.get("Schematic", r); names = {v: n.replace("minecraft:", "") for n, v in r["Palette"].items()}; w, h, l = r["Width"], r["Height"], r["Length"]; raw = r["BlockData"]; out = {}; j = p = 0
    while j < len(raw):
        v = s = 0
        while True:
            b = raw[j]; j += 1; v |= (b & 127) << s; s += 7
            if not b & 128: break
        if names[v] != "air": out[p % w, p // (w * l), p // w % l] = names[v]
        p += 1
    return out, (w, h, l)


PLANS = {"castle": K.castle_cells, "late": K.castle_cells, "hall": hall, "keep": keep, "gapa": keep, "shuta": K.castle_cells, "shutb": K.castle_cells, "shutc": K.castle_cells, "shutd": K.castle_cells, "shute": K.castle_cells, "leftc": K.castle_cells, "gapb": keep, "gapc": keep, "tower": lambda: K.tower(3, 6, walk=True), "high": lambda: K.tower(4, 18, walk=True), "temple": lambda: read("temple"), "house": lambda: read("house"), "cottage": lambda: read("cottage")}


LATE = {(5, 13, 2), (6, 13, 2), (7, 13, 2), (24, 13, 8), (24, 13, 24), (28, 13, 28), (5, 14, 2), (6, 14, 2), (7, 14, 2)}  # what he couldn't get to, run of Dec 26, 11:33 PM
GAPS = {"gapa": {(7, 8, 4)}, "gapb": {(14, 8, 9)}, "gapc": {(4, 8, 6), (7, 8, 14)}}  # one brick of a wall between two floors: a keep waited for it, run 53005677697
SHUT = {"leftc": [(5, 6, 11), (6, 8, 11), (6, 9, 11), (6, 10, 11), (6, 11, 11), (6, 12, 11), (7, 13, 11), (9, 6, 21), (9, 6, 22), (10, 6, 21), (10, 12, 21), (12, 5, 5), (13, 4, 5), (14, 3, 5), (15, 2, 5), (16, 1, 5), (17, 0, 5), (18, 9, 12), (18, 10, 12), (19, 11, 12), (19, 12, 12), (20, 6, 7), (20, 7, 7), (20, 8, 7), (20, 9, 8), (20, 9, 9), (20, 10, 9), (23, 0, 2), (23, 9, 12), (23, 10, 12), (23, 11, 12), (23, 12, 12), (23, 13, 12), (23, 14, 20), (23, 14, 21), (24, 9, 12), (24, 14, 21), (25, 6, 12), (25, 7, 12), (25, 8, 12), (27, 0, 15), (27, 1, 16), (27, 2, 17), (27, 3, 18), (27, 4, 19), (27, 5, 20), (30, 3, 28), (30, 4, 28), (30, 5, 28), (30, 6, 28), (30, 7, 28), (30, 8, 28), (30, 9, 28), (30, 10, 28), (30, 11, 28), (30, 12, 28), (30, 13, 28)], "shute": [(6, 16, 6), (6, 17, 6)], "shutc": [(25, 14, 24)], "shutd": [(25, 14, 24), (25, 14, 25), (28, 14, 27), (4, 1, 26)], "shuta": [(4, 1, 26), (4, 2, 26), (4, 3, 26)], "shutb": [(4, 1, 26), (4, 2, 26), (4, 3, 26)] + [(x, 0, 32) for x in range(2, 28, 2)] + [(x, y, 16) for x in range(8, 22, 2) for y in range(1, 4)]}  # his own steps in a tower that he closed, run 53011732803; c: under the round roof of a tower, b: with many more to take out elsewhere


def begun(cells, x, y, z, high, but):
    "Commands that put up what is there already: all below that height"
    out = []; todo = {p: c for p, c in cells.items() if p[1] < high and p not in but}
    for p in sorted(todo, key=lambda p: (p[1], p[2], p[0])):
        if p not in todo: continue
        c = todo[p]; e = p[0]
        while todo.get((e, p[1], p[2])) == c: del todo[e, p[1], p[2]]; e += 1
        out.append(f"fill {x + p[0]} {y + p[1]} {z + p[2]} {x + e - 1} {y + p[1]} {z + p[2]} {c}")
    return out


def whole(b, what, seconds):
    m = re.fullmatch(r"([a-z]+)(\d+)(s?)", what); cells, size = PLANS[m[1]](); layers, survival = int(m[2]), bool(m[3]); w, h, l = size
    K.SPOT[0] += 1; x, y, z = 8 + 64 * (K.SPOT[0] % 16), -60, K.Z + 100; items = {}
    for c in cells.values(): items[K.base(c)] = items.get(K.base(c), 0) + 1
    order = sorted(items, key=lambda i: -items[i])
    b.clean(*(["#buildInLayers true", f"#layerHeight {layers}"] if layers else []), *(["#allowInventory true"] if survival or len(order) > 8 else []))
    b.c(f"forceload add {x - 12} {z - 12} {x + w + 12} {z + l + 12}", f"tp @p {x - 6}.5 -60 {z - 6}.5", "(1 s)", "gamerule commandModificationBlockLimit 1000000", *(f"fill {x - 10} {a} {z - 10} {x + w + 9} {a + 7} {z + l + 9} air" for a in range(-60, -12, 8)), f"fill {x - 10} -64 {z - 10} {x + w + 9} -61 {z + l + 9} stone")
    K.schem(b, what, cells, size)
    if m[1] == "late": b.c(*begun(cells, x, y, z, 16, LATE))  # the last of the castle, which takes 20 minutes to get to
    if m[1] in SHUT: b.c(*begun(cells, x, y, z, 99, ()), *(f"setblock {x + p[0]} {y + p[1]} {z + p[2]} cobblestone" for p in SHUT[m[1]] if p not in cells))
    if m[1] in GAPS: b.c(*begun(cells, x, y, z, 12, GAPS[m[1]]))
    if not survival: b.c("gamemode creative @p")
    b.c(*(f"give @p {i} 64" for i in order + ([] if "cobblestone" in order else ["dirt"])), *(["give @p diamond_pickaxe", "give @p diamond_axe", "enchant @p efficiency 5"] if survival else []), f"tp @p {x - 4}.5 {y} {z + l // 2}.5 -90 0", "(2 s)"); b.g.do(f"mark {what}"); b.mark(); tick0 = len(b.g.ticks())
    look = lambda: b.cells(x - 8, y - 1, z - 8, x + w + 7, y + h - 1, z + l + 7); have = lambda now, p: K.base(now.get((p[0] + x, p[1] + y, p[2] + z), "?"))
    def count():
        now = look(); miss = [p for p, c in cells.items() if have(now, p) != K.base(c)]; over = [(p[0] - x, p[1] - y, p[2] - z) for p, c in now.items() if p[1] >= y and c not in ("air", "?") and (p[0] - x, p[1] - y, p[2] - z) not in cells]; dug = [(p[0] - x, p[1] - y, p[2] - z) for p, c in now.items() if p[1] == y - 1 and c != "stone"]; return miss, over, dug
    b.t(f"#build {what}.schem {x} {y} {z}"); t0 = since = time.monotonic(); known = set(); best = tidy = None; idle = 0; line = "no last word"; marks = []
    while time.monotonic() - t0 < seconds:
        time.sleep(4); s = b.g.state(); said = b.said(END); miss, over, dug = count(); n = (len(miss), len(over)); t = time.monotonic()
        if set(dug) - known:  # what was he up to
            now = look(); new = sorted(set(dug) - known); known |= set(dug)
            b.lab.say(f"  {what} at {t - t0:.0f} s: the ground at {' '.join('%d,%d,%d is %s' % (*q, have(now, q)) for q in new)}, {n} to go, he at {[round(v - o, 1) for v, o in zip((s or {'pos': (x, y, z)})['pos'], (x, y, z))]}, the corner is at {x} {y} {z}" + "".join("\n      " + l[:420] for l in b.chat()[-400:] if re.search("Starting to|All done|No path|fail|Fail|way|Left", l))[-5000:])
        # with nearly all of it there, a step less is one too, also while a block is out for the way
        if len(miss) < 6 and (tidy is None or sum(n) < tidy): tidy, since = sum(n), t
        if best is None or n < best: best, since = n, t
        idle = max(idle, t - since)
        if survival:
            for i in [*order, "cobblestone" if "cobblestone" in order else "dirt"]:
                if b.count(i) < 100: b.c(f"give @p {i} 64")
        if not marks or t - t0 > marks[-1][0] + 60: marks.append((t - t0, len(miss)))
        if said or s and s["hp"] <= 0: line = said[-1] if said else "died"; break
        if t - since > (200 if len(miss) > 5 else 500): break  # what hangs high goes first, and he puts up steps to get there
    secs = time.monotonic() - t0; trace = "" if "Done" in line else f"at {[round(p - o, 1) for p, o in zip(b.g.state()['pos'], (x, y, z))]} {b.g.around(b.g.state()['pos'])}\n    " + (K.track(b, look, (x, y, z), 25)[:3000] if line == "no last word" else "") + "".join("\n      " + l[:1100] for l in b.chat()[-400:] if re.search("Starting to|Got nothing|All done|no way|No path|fail|Fail", l))[-9000:]; time.sleep(1); b.t("#stop"); time.sleep(.3); miss, over, dug = count(); b.c(f"forceload remove {x - 12} {z - 12} {x + w + 12} {z + l + 12}")
    ticks = b.g.ticks()[tick0:]; slow = sum(r[2] > 100 for r in ticks); took = [int(v) for l in b.chat() for v in re.findall(r"Took (\d+)ms", l)]; done = "Done" in line; show = lambda ps: " ".join("%d,%d,%d" % p for p in sorted(ps, key=lambda q: q[1])[:20])
    good = done and not miss and not over and not dug
    b.lab.say(f"  {what}: {'done' if done else line.replace('[Baritone] ', '')[:140]} after {secs:.0f} s, {len(miss)} of {len(cells)} missing ({show(miss)}), {len(over)} too many ({show(over)}), {len(dug)} dug ({show(dug)}), {idle:.0f} s without a change, {slow} ticks over 100 ms, {sum(v > 50 for v in took)} of {len(took)} searches over 50 ms (longest {max(took, default=0)}), " + " ".join(f"{a:.0f}s:{n}" for a, n in marks[::2]) + ("\n    " + trace if trace else ""))
    if over: b.lab.say(f"  LEFT {what}, he at {[round(v - o, 1) for v, o in zip((b.g.state() or {'pos': (x, y, z)})['pos'], (x, y, z))]}: " + " ".join("%d,%d,%d" % q for q in sorted(over)[:300]))
    b.lab.result(what, f"{what}: {len(cells)} blocks", good, f"{'done' if done else 'not done'}, {len(miss)} missing, {len(over)} left, {len(dug)} dug, {secs:.0f} s, longest wait {idle:.0f} s, {slow} ticks over 100 ms, {sum(v > 50 for v in took)} searches over 50 ms", "all")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only"); p.add_argument("--seconds", type=int, default=2400); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        K.SPOT[0] = 0; b = Batch(lab, build); awake(b)
        for what in q.only.split(","):
            try: whole(b, what, q.seconds)
            except Exception as e: lab.say(f"  {what}: the lab stumbled over {type(e).__name__} {e}"); lab.result(what, what, None, f"{type(e).__name__} {e}")
        b.g.stop(); b.s.stop()
