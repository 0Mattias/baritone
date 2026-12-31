"""What the review's simulators showed, in the real game: second_look [a,b,c,e,g,f,a2,d] [--times 3]
With "NEW vs OLD" both builds fly, one after the other. a pass means that the player gets it done unhurt; the numbers are those of REVIEW.md (a 1, b 7, c 8, e 5, g 11, f 4). a2 (a pier from nothing) and d (9, a server at 5 ticks) are written but have never flown to the end"""
import argparse, math, re, time
from batch import Batch, each

TIMES, SCENES = 3, 9


class Seen:
    """What a scene looked like from the client's side, ten times a second"""
    def __init__(self): self.hp, self.air, self.low, self.died, self.line, self.secs, self.lava, self.end, self.wet, self.wettest = 20, 300, 999, False, None, None, False, None, 0, 0
    def __str__(self): return f"{(self.line or 'no last word').replace('[Baritone] ', '')[:90]!r} after {self.secs:.0f} s, health at least {self.hp:.0f}, air at least {self.air:.0f}" + (", DIED" if self.died else "") + (", in the lava" if self.lava else "") + f", ends at {' '.join(f'{v:.1f}' for v in self.end)}"


def watch(b, seconds, words, also=None, still=None):
    """Until one of the words stands in the chat, he dies, also() is true, or nothing has changed in still() for so many seconds: still = (count, seconds)"""
    r, t0 = Seen(), time.monotonic(); n, since = None, t0
    while time.monotonic() - t0 < seconds:
        s = b.g.state()
        if not s: time.sleep(.1); continue
        r.hp, r.air, r.low, r.end = min(r.hp, s["hp"]), min(r.air, s["air"]), min(r.low, s["pos"][1]), s["pos"]
        r.lava |= "l" in s["flags"]
        if s["hp"] <= 0 or "d" in s["flags"]: r.died = True; r.line = "died"; break
        said = b.said(words)
        if said: r.line = said[-1]; break
        if also and also(s): r.line = "there"; break
        if still:
            m = still[0]()
            if m != n: n, since = m, time.monotonic()
            elif time.monotonic() - since > still[1]: r.line = f"nothing changed for {still[1]} s"; break
        time.sleep(.1)
    r.secs = time.monotonic() - t0; return r


END = r"Done building|Unable to do it|Pausing(?! since)|Building failed"


def awake(b):
    """On a slow computer a loading screen is still there after the joining, and nothing goes away undrawn"""
    for _ in range(10):
        x = b.g.do("screen"); b.lab.say(f"  the screen: {x}")
        if x == "title" or x.startswith("other"): b.g.do("close")
        b.hands(); s = b.g.state()
        if s and "o" not in s["flags"] and b.g.do("screen") == "none": return


def shown(b, box, what, n):
    if not b.sees(box, what, n, 20): b.lab.say(f"  he doesn't see the {n} {what} of the scene")


def want(b, x1, y1, z1, x2, y2, z2, what): b.t("#sel clear", f"#sel 1 {x1} {y1} {z1}", f"#sel 2 {x2} {y2} {z2}"); b.mark(); b.t(f"#sel set {what}")


def have(b, box, what): return sum(bool(re.match(what, c)) for c in b.cells(*box).values())


def a(b):
    "Number 1: a massive block of planks whose core is water"
    good, shut, notes, n = 0, 0, [], 0; k = 0; b.c("forceload add 0 1000 160 1040", "(3 s)")
    for start in ("on top", "beside", "on a corner"):
        for N, H in ((3, 3), (3, 4), (5, 3)):
            if n >= SCENES: break
            x, z, m = 8 + n * 16, 1010, N // 2; n += 1; y = -60; top = y + H - 1
            b.clean(); b.c(f"fill {x} {y} {z} {x + N - 1} {top} {z + N - 1} oak_planks", f"fill {x + m} {y} {z + m} {x + m} {top - 1} {z + m} water", "item replace entity @p hotbar.0 with oak_planks 64", "item replace entity @p hotbar.1 with dirt 64", "item replace entity @p hotbar.2 with iron_axe",  # by hand the lid is so dear that a slow computer's search runs out of time first
                           f"tp @p " + (f"{x + m + .5} {top + 1} {z + .5}" if start == "on top" else f"{x - 4.5} -60 {z + .5}" if start == "beside" else f"{x + .5} {top + 1} {z + .5}") + " 0 0", "(3 s)")
            box = (x, y, z, x + N - 1, top, z + N - 1); shown(b, box, "water", H - 1); b.g.do(f"mark a{n}"); want(b, *box, "oak_planks"); s = watch(b, 90, END, still=(lambda: tuple(b.cells(x - 1, y, z - 1, x + N, top + 2, z + N).values()), 35)); right = have(b, box, "oak_planks")
            inside = s.end and x + m <= s.end[0] < x + m + 1 and z + m <= s.end[2] < z + m + 1 and s.end[1] < top; lid = b.cells(x + m, top, z + m, x + m, top, z + m)[x + m, top, z + m]
            ok = bool(s.line and "Done" in s.line and right == N * H * N and s.hp > 14); good += ok; shut += bool(inside and "planks" in lid)
            notes.append(f"{N}x{H}x{N}, {start}: {s}, {right} of {N * H * N} right" + (f", INSIDE, the lid is {lid}" if inside else "")); b.t("#stop"); b.c(f"fill {x} {y} {z} {x + N - 1} {top} {z + N - 1} air")
    b.check("a1", a.__doc__, good == n, f"{good} of {n} done unhurt, {shut} shut in", "all", notes)


def pier(b):
    "Number 1: a pier of planks in a pond three deep, from nothing"
    good, notes = 0, []; b.c("forceload add 0 1100 160 1130", "(3 s)")
    for i in range(TIMES):
        x, z = 4 + i * 24, 1104; b.clean(); b.c(f"fill {x} -60 {z} {x + 14} -57 {z + 14} stone", f"fill {x + 3} -59 {z + 3} {x + 11} -57 {z + 11} water", *(f"item replace entity @p hotbar.{j} with oak_planks 64" for j in range(3)), "item replace entity @p hotbar.3 with dirt 64", "item replace entity @p hotbar.4 with iron_axe",
            f"tp @p {x + 1.5 + i * 2} -56 {z + 1.5} 0 0", "(3 s)"); box = (x + 5, -59, z + 5, x + 9, -57, z + 9); shown(b, box, "water", 75); b.g.do(f"mark pier{i}"); want(b, *box, "oak_planks"); s = watch(b, 240, END); right = have(b, box, "oak_planks"); ok = bool(s.line and "Done" in s.line and right == 75 and s.hp > 14); good += ok
        notes.append(f"start {i + 1}: {s}, {right} of 75 right"); b.t("#stop")
    b.check("a2", pier.__doc__, good == TIMES, f"{good} of {TIMES} done unhurt", "all", notes)


def pits(b):
    "Number 7: small things in a hole and a niche two deep"
    b.c("forceload add 0 1200 160 1230", "(3 s)"); k = 0
    for kind in ("hole", "niche"):
        for item, block in (("red_carpet", "red_carpet"), ("torch", "torch"), ("lantern", "lantern")):
            good, notes = 0, []
            for i in range(TIMES):
                x, z = 6 + (k % 9) * 16, 1206; k += 1; b.clean()
                if kind == "hole": b.c(f"fill {x} -60 {z} {x + 10} -57 {z + 10} stone", f"fill {x + 5} -58 {z + 5} {x + 5} -57 {z + 5} air"); at, start = (x + 5, -58, z + 5), (x + 1.5 + 3 * i, -56, z + 1.5)
                else: b.c(f"fill {x} -60 {z} {x + 10} -55 {z + 10} air", f"fill {x} -60 {z + 5} {x + 8} -56 {z + 10} cobblestone", f"fill {x + 4} -59 {z + 5} {x + 4} -59 {z + 6} air"); at, start = (x + 4, -59, z + 6), (x + 1.5 + 3 * i, -60, z + .5)
                b.c(f"item replace entity @p hotbar.0 with {item} 8", "item replace entity @p hotbar.5 with dirt 64", f"tp @p {start[0]} {start[1]} {start[2]} 0 20", "(3 s)"); shown(b, (x, -60, z, x + 8, -57, z + 10), "stone" if kind == "hole" else "cobblestone", 150); b.g.do(f"mark b {kind} {item} {i}"); want(b, *at, *at, block); s = watch(b, 40, END)
                there = b.passed(f"block {at[0]} {at[1]} {at[2]} {block}"); ok = bool(s.line and "Done" in s.line and there); good += ok; notes.append(f"start {i + 1}: {s}, {item} there {there}"); b.t("#stop"); b.c(f"fill {x} -60 {z} {x + 10} -55 {z + 10} air")
            b.check(f"b {kind} {item}", pits.__doc__, good == TIMES, f"{good} of {TIMES} done", "all", notes)


def pond(b):
    "Number 8: a floor of furnaces over water"
    b.c("forceload add 0 1300 200 1330", "(3 s)"); k = 0
    for deep, up in ((3, 1), (3, 0), (2, 0)):
        good, notes = 0, []
        for i in range(TIMES):
            x, z = 4 + k * 20, 1304; k += 1; b.clean(); b.c(f"fill {x} -60 {z} {x + 14} -50 {z + 14} air", f"fill {x} -60 {z} {x + 14} -57 {z + 14} stone", f"fill {x + 4} {-56 - deep} {z + 4} {x + 10} -57 {z + 10} water", "item replace entity @p hotbar.0 with furnace 64", "item replace entity @p hotbar.1 with dirt 64", "item replace entity @p hotbar.2 with iron_pickaxe",
                f"tp @p " + (f"{x + 1.5} -56 {z + 5.5}" if i == 0 else f"{x + 7.5} {-56 - deep} {z + 7.5}" if i == 1 else f"{x + 9.5} -56 {z + 1.5}") + " 0 0", "(2 s)")
            box = (x + 5, -56 + up, z + 5, x + 9, -56 + up, z + 9); n = lambda: have(b, box, "furnace"); shown(b, (x, -60, z, x + 14, -57, z + 14), "water", 49 * deep); b.g.do(f"mark c {deep} {up} {i}"); want(b, *box, "furnace"); s = watch(b, 100, END, still=(lambda: tuple(b.cells(x + 3, -60, z + 3, x + 11, -52, z + 11).values()), 20)); right = n()
            ys = [r[3][1] for r in b.g.ticks()[-600:]]; bobs = sum((p < q) and (q >= r) for p, q, r in zip(ys, ys[1:], ys[2:]))
            ok = bool(s.line and "Done" in s.line and right == 25); good += ok; notes.append(f"{('beside it', 'in the water', 'beside it')[i % 3]}: {s}, {right} of 25" + ("" if ok else f", up and down {bobs} times in the last 30 s, between {min(ys):.1f} and {max(ys):.1f}")); b.t("#stop")
        b.check(f"c {deep} deep, {up} above", pond.__doc__, good == TIMES, f"{good} of {TIMES} done", "all", notes)


def weigh(b, tps):
    """Loads the server's own tick until it only gets so many a second. /tick rate would slow the game itself too. Gives the function's lines"""
    d = b.s.world / "datapacks/heavy"; f = d / "data/heavy/function"; f.mkdir(parents=True, exist_ok=True); (d / "pack.mcmeta").write_text('{"pack":{"pack_format":61,"description":"x"}}'); t = d / "data/minecraft/tags/function"; t.mkdir(parents=True, exist_ok=True); (t / "tick.json").write_text('{"values":["heavy:tick"]}')
    b.c("forceload add 1600 1600 1631 1663"); line = "execute if blocks 1600 100 1600 1631 131 1631 1600 100 1632 all\n"
    def set(n): (f / "tick.mcfunction").write_text(line * n); b.c("reload", "(4 s)"); return ms(b)
    n = 100; got = set(n); base = 1000 / tps
    for _ in range(3): n = max(1, int(n * base / max(got, 1))); got = set(n); b.lab.say(f"  {n} comparisons a tick make it {got:.0f} ms");
    return n


def ms(b): # by the world's own clock against ours
    g = lambda: int(re.search(r"(\d+)", b.c("time query gametime"))[1]); t, x = time.monotonic(), g(); time.sleep(4); y = g(); return (time.monotonic() - t) * 1000 / max(1, y - x)


def slow(b):
    "Number 9: through stone on a server that only gets 5 ticks a second"
    b.c("forceload add 0 1400 100 1430", "(2 s)"); r = {}
    try:
        for tps in (5,):
            weigh(b, tps)
            for tool in ("stone_pickaxe", "wooden_pickaxe"):
                good, notes = 0, []
                for i in range(TIMES):
                    x, z = 4 + i * 24, 1402; b.clean(); b.c(f"fill {x} -60 {z} {x + 20} -54 {z + 16} stone", f"fill {x} -60 {z} {x + 2} -54 {z + 16} air", f"item replace entity @p hotbar.0 with {tool}", f"tp @p {x + 1.5} -60 {z + 8.5} -90 0", "(4 s)"); shown(b, (x + 3, -60, z, x + 20, -54, z + 16), "stone", 2000); b.g.do(f"mark d {tool} {i}"); b.mark(); b.t(f"#goto {x + 14} -60 {z + 8}")
                    s = watch(b, 240, "No path found|Unable|failed", lambda s: abs(s["pos"][0] - x - 14.5) < .8 and abs(s["pos"][2] - z - 8.5) < .8 and abs(s["pos"][1] + 60) < .6); b.t("#stop"); time.sleep(2); dug = 18 * 7 * 17 - have(b, (x + 3, -60, z, x + 20, -54, z + 16), "stone"); puts = len(b.said("puts back")); ok = s.line == "there"; good += ok; notes.append(f"{s}, dug {dug} (24 needed), {puts} times 'puts back'")
                b.check(f"d {tool} {tps} ticks", slow.__doc__, good == TIMES, f"{good} of {TIMES} there", "all", [*notes, f"a tick of the server at the end: {ms(b):.0f} ms"])
    finally: (b.s.world / "datapacks/heavy/data/heavy/function/tick.mcfunction").write_text(""); b.c("reload", "(3 s)")


def leap(b):
    "Number 5: allowParkourPlace over a gap of four"
    good, notes = 0, []; b.c("forceload add 0 1500 160 1540", "(2 s)")
    for i in range(max(4, 2 * TIMES)):
        dx, dz = ((1, 0), (0, 1), (-1, 0), (0, -1))[i % 4]; X, Z, y = 20 + i * 24, 1520, -40; box = lambda p, q, w, what: b.c(f"fill {X + dx * p - abs(dz) * w} {y} {Z + dz * p - abs(dx) * w} {X + dx * q + abs(dz) * w} {y} {Z + dz * q + abs(dx) * w} {what}")
        b.clean("#allowParkour true", "#allowParkourPlace true"); box(-4, 0, 1 if i < 4 else 0, "stone"); box(5, 9, 1 if i % 2 else 2, "stone"); b.c("item replace entity @p hotbar.0 with cobblestone 64", f"tp @p {X + .5 - dx * (i % 3)} {y + 1} {Z + .5 - dz * (i % 3)} 0 0", "(3 s)"); shown(b, (X - 9, y, Z - 9, X + 9, y, Z + 9), "stone", 14); b.g.do(f"mark e {i}"); b.mark(); gx, gz = X + 8 * dx, Z + 8 * dz; b.t(f"#goto {gx} {y + 1} {gz}")
        s = watch(b, 40, "No path found", lambda s: math.hypot(s["pos"][0] - gx - .5, s["pos"][2] - gz - .5) < .9 and s["pos"][1] > y or s["pos"][1] < y - 3); b.t("#stop"); placed = 64 - b.count("cobblestone"); fell = s.low < y - 2; good += s.line == "there" and not fell; notes.append(f"{'fell' if fell else s}, {s.secs:.1f} s, {placed} blocks placed")
    n = max(4, 2 * TIMES); b.check("e", leap.__doc__, good == n, f"{good} of {n} across", "all", notes)


def magma(b):
    "Number 4: down off magma with lava behind the landing"
    b.c("forceload add 0 1600 32 1700", "(2 s)")
    for bad in ("lava", "fire"):
        n, arr, burnt, notes, y = 4 * TIMES, 0, 0, [], -50
        Z = 1610 if bad == "lava" else 1650
        # the lava is the thin end of a flow, which comes no further. no walls beside the bad block itself, they would hold him back
        b.c(f"fill 4 {y - 1} {Z} 10 {y - 1} {Z} stone", f"fill 4 {y} {Z} 10 {y} {Z} magma_block", f"setblock 11 {y - 1} {Z} stone", f"fill 11 {y - 1} {Z + 1} 11 {y - 1} {Z + 5} stone", f"fill 12 {y - 1} {Z - 1} 17 {y - 1} {Z + 1} stone", f"fill 13 {y} {Z - 1} 17 {y + 1} {Z - 1} stone", f"fill 13 {y} {Z + 1} 17 {y + 1} {Z + 1} stone", f"setblock 16 {y} {Z} stone",
            *([f"setblock 15 {y} {Z} lava"] if bad == "lava" else [f"setblock 12 {y - 1} {Z} netherrack", f"setblock 12 {y} {Z} fire"]), "(8 s)"); b.lab.say(f"  behind the landing: {b.c(f'execute if block 12 {y} {Z} {bad}')}, on it: {b.cells(11, y, Z, 11, y, Z)}")
        b.c(f"fill 11 {y - 1} {Z} 11 {y - 1} {Z} magma_block")
        for i in range(n):
            b.walk("#allowWalkOnMagmaBlocks true"); b.c(f"tp @p {5.0 + 5 * ((i * 7) % n) / n + .3} {y + 1} {Z + .3 + .1 * (i % 5)} -90 0", "(1 s)"); b.g.do(f"mark f {bad} {i}"); b.mark(); t = b.g.state()["tick"]; b.t(f"#goto 11 {y} {Z + 4}"); s = watch(b, 25, "No path found", lambda s: "l" in s["flags"] or "b" in s["flags"] or abs(s["pos"][2] - Z - 4.5) < .7 and s["pos"][1] < y + .5 or s["pos"][1] < y - 3)
            time.sleep(.3); rows = [r for r in b.g.ticks() if r[0] >= t]; far = max(r[3][0] for r in rows); hot = any("l" in r[10] or "b" in r[10] for r in rows); burnt += hot; arr += s.line == "there" and not hot and s.low > y - 1; b.t("#stop"); notes.append(f"{'BURNS' if hot else s.line}, went to x {far:.2f} (the bad block begins at 12, his side is 0.3 further), health {s.hp:.0f}"); b.c("setblock 5 -60 1600 water", "tp @p 5.5 -60 1600.5", "(0.4 s)")
        b.check(f"f {bad}", magma.__doc__, burnt == 0, f"{burnt} of {n} got into it, {arr} arrived unhurt", "none", notes)


def refill(b):
    "Number 11: the stack in the hotbar runs out, and the next one comes a moment later"
    good, notes = 0, []; b.c("forceload add 0 1800 100 1815", "(2 s)")
    for i, late in enumerate((0, 1, 3)[:max(1, TIMES)]):
        x, z = 4 + i * 20, 1802; b.clean(); b.c(f"fill {x} -60 {z} {x + 9} -60 {z + 9} air", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p inventory.0 with cobblestone 64", f"tp @p {x - 1.5} -60 {z + .5}", "(3 s)"); box = (x, -60, z, x + 9, -60, z + 9); b.g.do(f"mark g {late}"); want(b, *box, "cobblestone"); t0 = time.monotonic(); out = None
        while time.monotonic() - t0 < 120 and out is None:
            if not b.passed("items entity @p hotbar.0 cobblestone"): out = time.monotonic() - t0
        time.sleep(late); b.c("item replace entity @p inventory.0 with air", "item replace entity @p hotbar.0 with cobblestone 64"); n0 = have(b, box, "cobblestone"); s = watch(b, 60, "Done building", still=(lambda: have(b, box, "cobblestone"), 15)); n = have(b, box, "cobblestone"); ok = n == 100; good += ok; notes.append(f"refilled {late} s after it ran out: {n0} then, {n} of 100 at the end, {s}, paused {bool(b.said('Pausing'))}"); b.t("#stop")
    b.check("g", refill.__doc__, good == len(notes), f"{good} of {len(notes)} done", "all", notes)


CHECKS = [("a", a), ("a2", pier), ("b", pits), ("c", pond), ("d", slow), ("e", leap), ("f", magma), ("g", refill)]


def run(lab, more):
    global TIMES
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default="a,b,c,e,g,f"); p.add_argument("--times", type=int, default=3); q = p.parse_args(more); TIMES = q.times; only = q.only.split(",")
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b)
        for k in only: each(b, [c for c in CHECKS if c[0] == k])
        b.g.stop(); b.s.stop()
