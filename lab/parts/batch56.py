"""Parts 5 (mining, farming, one job after another) and 6 (building) of FOURTH-BATCH.md, with its numbers and marks: batch56 [5,6.1,6.14,...] [--build new|old]
GAPS-TEST.md and JOINED-TEST.md part 7 change no mark of these two parts. With --old, 6.14 is dug in the old build too (that is 2.4), for the time."""
import argparse, itertools, math, re, shutil, time, zlib
from batch import Batch, each

LOADED = {"5": """forceload add 0 800 15 815
forceload add -2 896 31 911
forceload add 16 288 31 303
forceload add 496 496 511 511
forceload add 0 3040 63 3215
forceload add 0 3296 63 3311
forceload add 0 3392 63 3439
forceload add 48 3488 63 3519""", "6": """forceload add 0 2000 31 2191
forceload add 0 2192 95 2303
forceload add 288 288 319 319
forceload add 592 592 607 607
forceload add -16 480 31 511
forceload add -16 992 15 1007"""}
PAUSED, DONE = r"Pausing\. resume", "Done building"  # chatDebug also writes "Pausing since ..." of a path, that's something else


def judge(b, number, f, ok, counted, mark, notes=(), wrong=None):
    """wrong: what was wrong with the set-up, then the check says nothing"""
    b.check(number, f if isinstance(f, str) else f.__doc__, None if wrong else ok, counted + (f". SET-UP WRONG: {wrong}" if wrong else ""), mark, notes)


def rounds(r):
    """One miss is a miss, otherwise one that says nothing is no pass"""
    return False if False in r else None if None in r else True


def until(test, seconds, every=.25):
    """Seconds until test() is true, or None"""
    t = time.monotonic()
    while True:
        if test(): return time.monotonic() - t
        if time.monotonic() - t > seconds: return None
        time.sleep(every)


def send(b, line): b.g.do("chat " + line)  # like b.t, without its 0.1 s
def s(t): return "never" if t is None else f"after {t:.1f} s"


# ---- part 5

def c5_1(b):
    "#farm during a #goto"
    b.clean("#rightClickContainerOnArrival false"); r, notes = [], []
    for z in (5900, 6200, 6500):
        b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)"); b.t(f"#goto 3000 {z}", "(3 s)"); a = b.fill("execute at @p run fill ~-12 ~-1 ~-1 ~-10 ~-1 ~1 farmland[moisture=7]"); w = b.fill("execute at @p run fill ~-12 ~ ~-1 ~-10 ~ ~1 wheat[age=7]")
        x = math.floor(b.g.state()["pos"][0]); box = x - 22, -60, z - 1, x, -60, z + 1; seen = b.sees(box, r"wheat\[age=7\]", w or 6, 1) or b.sees(box, r"wheat\[age=7\]", 6, 0); send(b, "#farm"); t0 = time.monotonic(); x0 = top = b.g.state()["pos"][0]
        ripe = [(x, y) for x in range(math.floor(x0) - 16, math.floor(x0) - 6) for y in (z - 1, z, z + 1) if b.passed(f"block {x} -60 {y} wheat[age=7]")]; first = None
        while time.monotonic() - t0 < 20:
            top = max(top, b.g.state()["pos"][0])
            if first is None and not all(b.passed(f"block {x} -60 {y} wheat[age=7]") for x, y in ripe): first = time.monotonic() - t0
            time.sleep(.5)
        b.t("#stop"); good = top - x0 <= 6 and first is not None and first <= 15; r.append(good if len(ripe) >= 6 and seen and x0 > 2 else None); notes.append(f"Z {z}: {len(ripe)} ripe wheat (the fills: {a}, {w}), seen by the client before the #farm {seen}, X {x0:.1f} at the #farm, grew {top - x0:.1f}, first wheat broken {s(first)}")
    judge(b, "5.1", c5_1, rounds(r), f"{r.count(True)} of 3", "3 of 3: X at most 6 more, first wheat within 15 s. Set-up: 9 ripe, 6 if a row is missing", notes)


def c5_2(b):
    "An old #pickup and #mine"
    b.clean(); r, notes = [], []
    for z in (7700, 8000, 8300):
        b.c("clear @p", "item replace entity @p hotbar.0 with diamond_pickaxe", f"tp @p 0.5 -60 {z}.5", "(3 s)", f'summon item -4 -60 {z} {{Item:{{id:"minecraft:cobblestone",count:1}}}}'); b.t("#pickup", "(5 s)"); has = b.count("cobblestone")
        b.c(*(f"setblock {x} -60 {z} diamond_ore" for x in (20, 30, 40, 50, 60)), "(1 s)"); b.t("#mine diamond_ore", "(45 s)", "#stop"); n = b.fill(f"fill 20 -60 {z} 60 -60 {z} dirt replace diamond_ore"); r.append(n == 0 if has else None); notes.append(f"Z {z}: {has} cobblestone picked up, {n} ores left")
    judge(b, "5.2", c5_2, rounds(r), f"{r.count(True)} of 3", "3 of 3 with no ore left", notes)


def c5_3(b):
    "An item nobody can pick up, and a full inventory"
    b.clean(); b.c("tp @p 0.5 -60 3050.5", "(3 s)", "item replace entity @p hotbar.0 with iron_pickaxe", 'summon item 5.5 -60 3050.5 {Item:{id:"minecraft:diamond",count:1},PickupDelay:32767s,Age:-32768s}', "setblock 20 -60 3050 diamond_ore", "(1 s)")
    b.t("#mine diamond_ore", "(40 s)", "#stop"); n, p = b.count("diamond"), b.pos(); b.c("kill @e[type=item]", "setblock 20 -60 3050 air"); judge(b, "5.3a", "An item nobody can pick up", n == 1, f"{n} diamonds, he's at {p}", "1 diamond")
    b.c("clear @p", "tp @p 0.5 -60 3070.5", "item replace entity @p hotbar.0 with iron_pickaxe", *(f"item replace entity @p hotbar.{i} with cobblestone 64" for i in range(1, 9)), *(f"item replace entity @p inventory.{i} with cobblestone 64" for i in range(27)),
        "setblock 8 -60 3070 diamond_ore", "setblock 24 -60 3070 diamond_ore", "(1 s)"); b.mark(); b.t("#mine diamond_ore", "(60 s)"); stands = b.passed("block 24 -60 3070 diamond_ore"); one = len(b.said("No room in the inventory for Diamond"))
    b.c("clear @p cobblestone 64", "(30 s)"); n, two = b.count("diamond"), len(b.said("No room in the inventory for Diamond")); judge(b, "5.3b", "A full inventory", one == two == 1 and stands and n == 2, f"'No room in the inventory for Diamond' {one} times, {two} in the end, second ore still there {stands}, then {n} diamonds", "exactly once, yes, 2")
    b.t("#stop"); b.c("fill 8 -60 3070 24 -60 3070 air")


def c5_4(b):
    "Beans for a bare log behind 480 full ones"
    b.clean(); b.c("""fill 10 -60 3400 10 -56 3431 jungle_log
fill 14 -60 3400 14 -56 3431 jungle_log
fill 18 -60 3400 18 -56 3431 jungle_log
fill 10 -60 3399 18 -56 3399 stone
fill 10 -60 3432 18 -56 3432 stone"""); cocoa = [b.fill(f"fill {x} -60 3400 {x} -56 3431 cocoa[age=0,facing={to}]") for x, to in ((9, "east"), (11, "west"), (13, "east"), (15, "west"), (17, "east"), (19, "west"))]
    b.c("fill 60 -60 3410 60 -60 3414 jungle_log", "item replace entity @p hotbar.0 with cocoa_beans 64", "tp @p 4.5 -60 3415.5", "(3 s)"); beans = b.passed("entity @e[type=item]"); b.t("#farm"); t0 = time.monotonic(); failed = b.wait("Farm failed", 120); t = time.monotonic() - t0
    n = b.fill("fill 58 -60 3408 62 -60 3416 stone replace cocoa"); judge(b, "5.4", c5_4, n == 12, f"{n} beans planted, {'Farm failed' if failed else 'no Farm failed'} after {t:.0f} s", "12", wrong=None if cocoa == [160] * 6 and not beans else f"the cocoa fills answered {cocoa}, beans on the ground {beans}")
    b.t("#stop"); b.c("fill 9 -60 3399 62 -56 3432 air", "kill @e[type=item]")


def c5_5(b):
    "Cocoa on stripped logs, with a range: without one, and with no pod near, they could be somebody's house"
    b.clean(); b.c("tp @p 50.5 -60 3505.5", "(3 s)", "fill 60 -60 3500 60 -60 3504 stripped_jungle_log", "item replace entity @p hotbar.0 with cocoa_beans 64"); b.sees((60, -60, 3500, 60, -60, 3504), "stripped_jungle_log", 5); b.t("#farm 20", "(60 s)"); n = b.fill("fill 58 -60 3498 62 -60 3506 stone replace cocoa")
    judge(b, "5.5", c5_5, n == 12, f"{n} beans planted", "12"); b.t("#stop"); b.c("fill 58 -60 3498 62 -60 3506 air")


def c5_6(b):
    "#farm without rescans"
    b.clean("#mineGoalUpdateInterval 0"); b.c("fill 2 -61 800 7 -61 805 farmland[moisture=7]", "fill 2 -60 800 7 -60 805 wheat[age=7]", "give @p wheat_seeds 64", "tp @p 0.5 -60 802.5", "(3 s)"); there = b.passed("block 7 -60 805 wheat[age=7]"); b.t("#farm", "(60 s)", "#stop")
    n = b.fill("fill 2 -60 800 7 -60 805 stone replace wheat[age=7]"); judge(b, "5.6", c5_6, n == 0, f"{n} of 36 ripe wheat left", "none", wrong=None if there else "the wheat wasn't there"); b.c("fill 2 -60 800 7 -60 805 air")


def c5_7(b):
    "One ore in the open behind 343 buried ones"
    b.clean("#allowOnlyExposedOres true", "#exploreForBlocks false"); b.c("tp @p 0.5 -60 3205.5", "(3 s)", "item replace entity @p hotbar.0 with iron_pickaxe", "fill 5 -60 3200 15 -50 3210 stone"); put = b.fill("fill 7 -58 3202 13 -52 3208 coal_ore"); b.c("setblock 45 -60 3205 coal_ore")
    # the first look for ore is within the #mine itself (MineProcess.mine), so the client has to know of all of them by then
    seen = b.sees((7, -58, 3202, 13, -52, 3208), "coal_ore", 343) and b.sees((45, -60, 3205) * 2, "coal_ore"); tick = b.g.state()["tick"]
    b.t("#mine coal_ore", "(40 s)", "#stop"); time.sleep(1.1); n = b.count("coal"); left = b.fill("fill 7 -58 3202 13 -52 3208 stone replace coal_ore"); gap, at = max((row[2], row[0] - tick) for row in b.g.ticks() if row[0] > tick)
    judge(b, "5.7", c5_7, n >= 1 and left == 343 and gap <= 500, f"{n} coal, {left} buried ores left, longest freeze {gap:.0f} ms, {at} ticks after the #mine", "1 or more, 343, none over 500 ms", [f"cancelled at once: {b.said('No locations for')}"], None if put == 343 and seen else f"{put} buried ores instead of 343, all seen by the client {seen}")


def c5_8(b):
    "Berries count"
    b.clean(); b.c("tp @p 0.5 -60 3300.5", "(3 s)", *(f"setblock {x} -60 3300 sweet_berry_bush[age=3]" for x in range(5, 39, 3))); b.sees((5, -60, 3300, 38, -60, 3300), "sweet_berry_bush", 12); b.t("#mine 5 sweet_berry_bush", "(60 s)", "#stop"); lines = b.said(r"Have \d+ valid items"); n = int(re.search(r"Have (\d+) valid", lines[-1])[1]) if lines else None
    berries = b.count("sweet_berries"); left = b.fill("fill 0 -60 3300 40 -60 3300 stone replace sweet_berry_bush"); trace = "BlockOptionalMeta" in b.g.log.since(b.marked).replace("BlockOptionalMeta{", "").replace("BlockOptionalMetaLookup{", "")
    judge(b, "5.8", c5_8, n is not None and 5 <= n <= 9 and left is not None and left >= 7, f"{lines[-1] if lines else 'no line'}, {berries} berries, {left} of 12 bushes left", "'Have N valid items' with N 5 to 9, 7 or more left", ["the log names BlockOptionalMeta: look for a stack trace, this commit may have to go out"] if trace else [])


def c5_9(b):
    "A block that can't be reached"
    b.clean("#mineGoalUpdateInterval 0", "#exploreForBlocks false"); b.c("fill 20 -60 300 22 -58 302 bedrock", "setblock 21 -59 301 crafting_table", "tp @p 10.5 -60 301.5", "(3 s)"); there = b.passed("block 21 -59 301 crafting_table"); b.t("#goto crafting_table", "(30 s)")
    c = [bool(re.search("No known locations", l)) for l in b.chat() if re.search("Unable to find any path|No known locations", l)]; p = b.pos()
    # "no other table within 200 blocks" can't be looked up. A second one would show as a second first line or as a walk away from here
    judge(b, "5.9", c5_9, c[:2] == [False, True] and c.count(False) == 1, f"'Unable to find any path' {c.count(False)} times, 'No known locations' {c.count(True)} times, at {p}", "once, then the second, within 30 s", wrong=None if there else "no table"); b.t("#stop"); b.c("fill 20 -60 300 22 -58 302 air")


def c5_10(b):
    "Another block while the search for the last one runs"
    b.clean("#allowPlace false", "#rightClickContainerOnArrival false"); b.c("tp @p 0.5 -60 6800.5", "(3 s)", "setblock 2 -20 6800 chest", "(1 s)"); b.mark(); t0 = time.monotonic(); send(b, "#goto chest"); far, line = 0, None
    while time.monotonic() - t0 < 10 and not line: far = max(far, math.dist(b.g.state()["pos"][::2], (.5, 6800.5))); line = b.wait("Unable to find any path to", .05)
    t = time.monotonic() - t0; b.t("#stop"); wrong = None if line and t > .7 and far < 1 else f"#goto chest alone: {line or 'no line'} after {t:.1f} s, {far:.1f} blocks walked before that"; r, notes = [], [f"#goto chest alone gives up after {t:.1f} s"]
    for z in (6800, 7100, 7400):
        b.c(f"tp @p 0.5 -60 {z}.5", "(3 s)", f"setblock 2 -20 {z} chest", f"setblock 20 -60 {z} crafting_table", f"setblock -90 -60 {z} crafting_table", "(1 s)"); b.mark(); send(b, "#goto chest"); time.sleep(.5); send(b, "#goto crafting_table"); time.sleep(30); p = b.pos(); black = b.said("crafting_table.*blacklisting")
        b.t("#stop"); b.c(f"setblock 2 -20 {z} air", f"setblock 20 -60 {z} air", f"setblock -90 -60 {z} air"); r.append(abs(p[0] - 20.5) <= 1.8 and abs(p[2] - z - .5) <= 1.8 and not black); notes.append(f"Z {z}: ends at {p}, {len(black)} blacklisting lines with the table")
    judge(b, "5.10", c5_10, all(r), f"{r.count(True)} of 3", "3 of 3 beside the table at 20, no such line", notes, wrong)


def c5_11(b):
    "The one we follow goes elsewhere"
    # once Java has warmed up, the first search is through within the list's 1 ms and ends with "Finished finding a path". It looks at the clock every 64 steps (AStarPathFinder), so with 0 ms it stops there
    b.clean("#allowBreak false"); r, notes, far, ms = [], [], 100, 1
    for i in range(3):
        while True:
            b.t("#stop", f"#primaryTimeoutMS {ms}"); b.c("kill @e[tag=f]", "tp @p 0.5 -60 4000.5", "(3 s)", f'summon armor_stand {far}.5 -60 4000.5 {{Tags:["f"],NoGravity:1b}}', "(1 s)"); b.mark(); b.t("#follow entity armor_stand"); found = b.wait("No valid entities|Found path segment|Finished finding a path", 10) or "no search"
            if "No valid" in found and far == 100: far = 80
            elif "Finished" in found and ms: ms = 0
            else: break
        over = b.wait("Path almost over", 40)
        if not over: r.append(None); notes.append(f"round {i + 1}: stand at {far}, primaryTimeoutMS {ms}, no 'Path almost over', first search: {found[:120]}"); continue
        time.sleep(1.5); b.c("tp @e[tag=f] 0.5 -60 4060.5"); x0 = top = b.g.state()["pos"][0]; t0 = time.monotonic()
        while time.monotonic() - t0 < 30: top = max(top, b.g.state()["pos"][0]); time.sleep(.1)
        b.t("#stop"); r.append(top - x0 <= 10 if "Found path segment" in found else None); notes.append(f"round {i + 1}: stand at {far}, primaryTimeoutMS {ms}, first search: {found[:120]}, x {x0:.1f} at the tp, then {top - x0:.1f} more")
    b.c("kill @e[tag=f]"); judge(b, "5.11", c5_11, rounds(r), f"{r.count(True)} of 3", "3 of 3: never more than 10 on. Set-up: the first search ends with 'Found path segment'", notes)


def c5_12(b):
    "A typo in #follow"
    b.clean(); b.c("tp @p 0.5 -60 8900.5", "(3 s)", "summon cow 15 -60 8900 {NoAI:1b}"); b.t("#follow entity cow", "(5 s)", "#follow player Alcie", "(1 s)"); b.c("tp @e[type=cow,limit=1] 40 -60 8900", "(10 s)"); p, cow = b.pos(), b.s.pos("@e[type=cow,limit=1]"); no = b.said("No valid entities in range!")
    b.t("#stop"); b.c("kill @e[type=cow]"); far = math.dist(p, cow) if cow else math.nan; judge(b, "5.12", c5_12, bool(no) and far <= 5, f"'No valid entities in range!' {len(no)} times, ends {far:.1f} blocks from the cow", "says so, within 5 blocks", wrong=None if cow else "the cow is gone")


def c5_13(b):
    "Ore along a tunnel with legitMine"
    # the list has bedrock above and below the ore, and such an ore no build ever goes for (the end of MineProcess.plausibleToBreak, as old as upstream). So the block below it is stone
    b.clean("#legitMine true", "#legitMineYLevel -60"); b.c("fill -2 -61 900 24 -57 904 bedrock", "fill 0 -60 902 20 -59 902 air", "setblock 9 -59 901 diamond_ore", "setblock 9 -60 901 stone", "item replace entity @p hotbar.0 with iron_pickaxe", "tp @p 1.5 -60 902.5", "(3 s)"); there = b.passed("block 9 -59 901 diamond_ore"); b.t("#mine diamond_ore")
    t = until(lambda: b.passed("block 9 -59 901 air"), 30); judge(b, "5.13", c5_13, t is not None, f"ore gone {s(t)}, with stone below it where the list has bedrock", "within 30 s", wrong=None if there else "no ore")


def picture(b, name):
    """Takes a screenshot, kept with the results. Its file"""
    f = b.g.dir / "screenshots" / name; f.unlink(missing_ok=True); b.g.do("shot " + name)
    if until(lambda: f.exists() and b"IEND" in f.read_bytes()[-12:], 20, .1) is None: raise RuntimeError("no screenshot")
    shutil.copy(f, b.lab.out); return f


def brightness(f):
    """How bright the middle of a picture's upper half is, dot by dot: away from the chat, the hand and the crosshair"""
    d = f.read_bytes(); i, z = 8, b""
    while i < len(d):
        n, kind = int.from_bytes(d[i:i + 4], "big"), d[i + 4:i + 8]
        if kind == b"IHDR": w, h, c = int.from_bytes(d[i + 8:i + 12], "big"), int.from_bytes(d[i + 12:i + 16], "big"), {2: 3, 6: 4}[d[i + 17]]
        if kind == b"IDAT": z += d[i + 8:i + 8 + n]
        i += n + 12
    raw, wide, up, light = zlib.decompress(z), w * c, bytearray(w * c), []
    for y in range(int(h * .43)):
        at = y * (wide + 1); how, l = raw[at], bytearray(raw[at + 1:at + 1 + wide])
        for i in range(wide) if how else ():
            a, u, o = l[i - c] if i >= c else 0, up[i], up[i - c] if i >= c else 0
            if how == 4: e = a + u - o; l[i] = l[i] + min((a, u, o), key=lambda v: abs(e - v)) & 255
            else: l[i] = l[i] + (a if how == 1 else u if how == 2 else (a + u) // 2) & 255
        if y >= h * .05: light += [sum(l[x * c:x * c + 3]) / 3 for x in range(int(w * .3), int(w * .65))]
        up = l
    return light


def c5_14(b):
    "The crack goes away"
    # More than the list: a picture while he digs and one 24 s after the stop, when any crack is gone. What the first two have and the last doesn't is the crack, and the
    # picture of the list, 2 s after the stop, mustn't have it. Night vision, as it's pitch dark in there, and none of Baritone's own lines in the picture
    b.clean("#renderPath false", "#renderGoal false", "#renderSelectionBoxes false"); b.c("tp @p 500.5 -60 500.5", "(3 s)", "fill 498 -61 498 502 -57 502 bedrock", "fill 500 -60 500 500 -59 500 air", "fill 501 -60 500 502 -59 500 obsidian", "item replace entity @p hotbar.0 with diamond_pickaxe", "effect give @p night_vision infinite 0 true"); r, notes = [], []
    b.g.do("render on"); time.sleep(5)
    try:
        for i in range(1, 4):
            b.c("tp @p 500.5 -60 500.5 -90 0", "(1 s)"); send(b, "#goto 505 -60 500"); t0 = time.monotonic(); time.sleep(3.2); st = b.g.state(); one = picture(b, f"5.14-{i}-digs-a.png"); time.sleep(max(0, 4 - time.monotonic() + t0)); two = picture(b, f"5.14-{i}-digs-b.png"); send(b, "#stop")
            look = f"look {st['yaw']} {st['pitch']}"; b.g.do(look); time.sleep(2); at = b.g.state(); after = picture(b, f"5.14-{i}-after-2s.png"); time.sleep(24); b.g.do(look); time.sleep(.5); clean = picture(b, f"5.14-{i}-after-26s.png")
            one, two, after, clean = map(brightness, (one, two, after, clean)); crack = [k for k, c in enumerate(clean) if abs(one[k] - c) > 4 and abs(two[k] - c) > 4]; share = len(crack) / len(clean); still = sum(abs(after[k] - clean[k]) > 4 for k in crack) / max(1, len(crack))
            seen = .005 <= share <= .6 and math.dist(st["pos"], at["pos"]) < .02; r.append(None if not seen or .1 < still < .5 else still <= .1); notes.append(f"try {i}: the crack while digging covers {share:.1%} of the picture's part, {still:.0%} of that is still there 2 s after the stop" + ("" if seen else ". That can't be told apart, look at the pictures"))
    finally: b.g.do("render off")
    judge(b, "5.14", c5_14, rounds(r), f"no crack in {r.count(True)} of 3", "3 of 3", notes + ["the pictures 5.14-*.png lie with the results"])


def proc(b):
    """What #proc answers"""
    b.mark(); send(b, "#proc"); return re.sub(r".*(Display name: )", "", b.wait("Display name|No process in control", 3) or "no answer")


def c5_15(b):
    "Commands right after each other, and one scan at a time"
    b.clean(); b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 8600.5", "(3 s)", "setblock -20 -60 8600 diamond_ore"); said = []
    for _ in range(20):
        b.c("tp @p 0.5 -60 8600.5", "(2 s)"); send(b, "#goto 500 8600"); time.sleep(1); send(b, "#mine diamond_ore"); time.sleep(.065); send(b, "#goto 90 8600"); time.sleep(1); said.append(proc(b)); send(b, "#stop")
    n = sum("Custom Goal" in l for l in said); judge(b, "5.15a", "Commands right after each other", n >= 19, f"{n} of 20 'Custom Goal', {sum(l.startswith('Mine') for l in said)} 'Mine'", "19 of 20", [l[:150] for l in said if "Custom Goal" not in l])
    b.c("tp @p 0.5 -60 9500.5", "(3 s)", *(f"setblock {x} -60 9500 diamond_ore" for x in (20, 30, 40, 50, 60)), "(1 s)"); b.mark(); b.t("#mineGoalUpdateInterval 1", "#mine diamond_ore", "(45 s)", "#stop", "#mineGoalUpdateInterval 5"); n = b.fill("fill 20 -60 9500 60 -60 9500 dirt replace diamond_ore")
    judge(b, "5.15b", "One scan at a time (nothing got worse)", n == 0, f"{n} of 5 ores left", "none")


def c5_16(b):
    "Changing what to mine, 200 tries (weak)"
    b.clean("#exploreForBlocks false"); b.c("item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 0.5 -60 9200.5", "(3 s)", "setblock 30 -60 9200 gold_ore", "setblock -30 -60 9200 diamond_ore"); n, notes = 0, []
    for i in range(200):
        wait = .3 + .3 * (i * .618034 % 1); b.c("tp @p 0.5 -60 9200.5"); send(b, "#mine diamond_ore"); time.sleep(wait); send(b, "#mine gold_ore"); time.sleep(.3); l = proc(b); send(b, "#stop"); ok = l.startswith("Mine") and "gold_ore" in l; n += ok
        if not ok: notes.append(f"try {i + 1}, {wait:.2f} s: {l[:150]}")
    judge(b, "5.16", c5_16, n == 200, f"{n} of 200 mine gold_ore", "200 of 200. A pass proves little", notes[:10])


# ---- part 6

def bag(*items): return [f"item replace entity @p hotbar.{i} with {x}" for i, x in items]


def copy(b, one, two, to): b.t(f"#sel 1 {one}", f"#sel 2 {two}", f"#sel copy {one}", f"#sel paste {to}")


def c6_1(b):
    "Sand without what holds it"
    b.clean(); b.c("scoreboard players set @p msand 0", "fill 10 -60 2080 12 -60 2082 sandstone", "fill 10 -59 2080 12 -59 2082 sand", *bag((0, "sand 64"), (1, "sandstone 5"), (8, "diamond_pickaxe")), "tp @p 8.5 -60 2095.5", "(3 s)"); copy(b, "10 -60 2080", "12 -59 2082", "10 -60 2090")
    pause = b.wait(PAUSED, 90); time.sleep(.3); lines = [bool(b.said(x)) for x in ("Missing materials", r"\b4x .*sandstone", "Would fall")]; n = b.score("msand"); b.c("give @p sandstone 4"); b.mark(); b.t("#resume"); done = b.wait(DONE, 60); same = b.passed("blocks 10 -60 2080 12 -59 2082 10 -60 2090 all")
    judge(b, "6.1", c6_1, bool(pause) and all(lines) and n == 0 and bool(done) and same, f"pauses {bool(pause)}, the three lines {lines}, msand {n}, then done {bool(done)}, the same {same}", "pauses with all three, 0, done, the same")


def c6_2(b):
    "Slabs in a pond"
    b.clean(); b.c("scoreboard players set @p mslab 0", "fill 9 -61 2050 17 -61 2056 water", "fill 10 -60 2065 14 -60 2067 oak_slab", *bag((0, "oak_slab 64"), (8, "diamond_pickaxe")), "tp @p 7.5 -60 2053.5", "(3 s)"); copy(b, "10 -60 2065", "14 -60 2067", "11 -61 2052"); done = b.wait(DONE, 120); b.t("#stop"); m = b.score("mslab"); lacks = b.differ((11, -61, 2052, 15, -61, 2054), r"oak_slab.*waterlogged=true")
    n = b.fill("fill 11 -61 2052 15 -61 2054 stone replace oak_slab[waterlogged=true]"); judge(b, "6.2", c6_2, bool(done) and m == 0 and n == 15, f"done {bool(done)}, mslab {m}, {n} slabs in water", "done, 0, 15", [f"other blocks: {lacks}"])


def c6_3(b):
    "Stone for deepslate"
    # the list pastes at y -58, level with the feet of someone on the dirt: nothing there touches it, so there's no side to click on and no way to start, in any build. One lower the top dirt is
    # beside it, and a click on its side lays the first block sideways, which is what this is about
    notes = []  # if nothing gets laid sideways the check says nothing, then again from the east and from the south
    for side, *dirt, at in (("west", "setblock 9 -60 2131 dirt", "fill 8 -60 2132 9 -59 2132 dirt", "9.5 -58 2132.5"), ("east", "setblock 14 -60 2131 dirt", "fill 14 -60 2132 15 -59 2132 dirt", "14.5 -58 2132.5"), ("south", "setblock 10 -60 2134 dirt", "fill 11 -60 2134 11 -59 2135 dirt", "11.5 -58 2134.5")):
        b.clean("#buildSubstitutes stone->deepslate"); b.c("scoreboard players set @p mdeep 0", *(["fill 8 -60 2129 15 -56 2136 air"] if notes else []), "fill 10 -58 2120 13 -58 2122 stone", *bag((0, "deepslate 64"), (8, "diamond_pickaxe")), *dirt, f"tp @p {at}", "(3 s)"); copy(b, "10 -58 2120", "13 -58 2122", "10 -59 2131"); done = b.wait(DONE, 120); b.t("#stop"); m = b.score("mdeep"); lacks = b.differ((10, -59, 2131, 13, -59, 2133), r"deepslate\[")
        up, lies = b.fill("fill 10 -59 2131 13 -59 2133 stone replace deepslate[axis=y]"), b.fill("fill 10 -59 2131 13 -59 2133 stone replace deepslate"); notes.append(f"from the {side}, pasted at y -59: done {bool(done)}, {up} upright, {lies} sideways, mdeep {m}, other blocks: {lacks}"); ok = bool(done) and (up or 0) + (lies or 0) == 12 and m == 0
        if not ok or up != 12: break
    judge(b, "6.3", c6_3, ok, notes[-1], "done, 12 together, 0", notes[:-1], "nothing was laid sideways from any side" if ok and up == 12 else None)


def c6_4(b):
    "The barrel behind"
    b.clean(); b.c("fill 8 -60 2257 28 -60 2260 stone", *(x for i in range(10, 27, 4) for x in (f"setblock {i} -59 2261 dirt", f"setblock {i} -59 2262 barrel")), "give @p cobblestone 64"); before, wrong, screens, done = b.score("barrels"), [], [], 0
    for x in range(10, 27, 4):
        b.c(f"tp @p {x}.5 -59 2260.5 0 41", "(3 s)"); st = b.g.state()  # from here that look goes onto the dirt's top at z 2261.2, and into the barrel at y -58.7 once the dirt is gone, so where he stands and looks is enough
        if math.dist(st["pos"], (x + .5, -59, 2260.5)) > .05 or abs((st["yaw"] + 180) % 360 - 180) > .5 or abs(st["pitch"] - 41) > .5: wrong.append(f"at x {x} he stands at {st['pos']} and looks {st['yaw']} {st['pitch']}")
        b.mark(); b.t(f"#sel 1 {x} -59 2261", f"#sel 2 {x} -59 2261", "#sel set cobblestone"); done += b.wait(DONE, 15) is not None; b.t("#stop", "#sel clear")
        if b.g.do("screen") != "none": screens.append(x); b.g.do("close")
    n = b.score("barrels") - before; c = b.fill("fill 10 -59 2261 26 -59 2261 stone replace cobblestone"); judge(b, "6.4", c6_4, n == 0 and c == 5, f"{n} barrels opened, {c} cobblestone, done {done} of 5", "0, 5", [f"a screen was open at x {screens}"] if screens else [], "; ".join(wrong) or None)


def c6_5(b):
    "A ceiling, with only cobbled deepslate at hand"
    b.clean(); b.c("""fill 10 -54 2200 12 -54 2202 deepslate
fill 13 -55 2201 73 -55 2201 deepslate
setblock 74 -56 2201 deepslate
setblock 75 -57 2201 deepslate
setblock 76 -58 2201 deepslate
setblock 77 -59 2201 deepslate
setblock 78 -60 2201 deepslate
give @p diamond_pickaxe
give @p cobbled_deepslate 64
tp @p 11.5 -60 2201.5
(3 s)"""); there = b.passed("block 12 -54 2202 deepslate"); b.t("#sel 1 10 -60 2200", "#sel 2 12 -54 2202", "#sel cleararea"); done = b.wait(DONE, 90); b.t("#stop", "#sel clear"); n = b.fill("fill 10 -54 2200 12 -54 2202 glass replace deepslate")
    judge(b, "6.5", c6_5, n == 0, f"{n} of 9 left, done {bool(done)}", "none left", wrong=None if there else "no ceiling")


def c6_6(b):
    "A lying log and an upper slab"
    b.clean(); b.c("fill 8 -60 2243 16 -57 2243 stone", "setblock 10 -60 2242 oak_log[axis=z]", "setblock 12 -60 2242 oak_slab[type=top]", "give @p oak_log 64", "give @p oak_slab 64", "tp @p 11.5 -60 2239.5", "(3 s)"); b.t("#sel 1 10 -60 2242", "#sel 2 12 -60 2242", "#sel copy 10 -60 2242")
    b.c("setblock 10 -60 2242 dirt", "setblock 12 -60 2242 dirt", "(1 s)"); b.t("#sel paste 10 -60 2242"); done = b.wait(DONE, 30); b.t("#stop", "#sel clear"); same = b.passed("block 10 -60 2242 oak_log[axis=z] if block 12 -60 2242 oak_slab[type=top]"); no = b.said("Missing materials|Have these, but found no way")
    # "What round 2 changed": the newer words "Have these, but found no way to place them like this" are a failure here too
    judge(b, "6.6", c6_6, bool(done) and same and not no, f"done {bool(done)}, both right {same}, {len(no)} times 'Missing materials' or 'found no way'", "done, both right, never")


def c6_7(b):
    "Layers switched off during a build"
    b.clean(); b.c("fill 10 -60 2000 13 -56 2000 cobblestone", *bag((0, "cobblestone 64"), (8, "diamond_pickaxe")), "tp @p 8.5 -60 2005.5", "(3 s)"); b.t("#buildInLayers true"); copy(b, "10 -60 2000", "13 -56 2000", "10 -60 2010"); t0 = time.monotonic(); one = b.wait(r"Starting layer 1\b", 90); b.t("#buildInLayers false")
    done = b.wait(DONE, max(0, 90 - time.monotonic() + t0)); t = time.monotonic() - t0; n = b.fill("fill 10 -60 2010 13 -56 2010 stone replace cobblestone"); judge(b, "6.7", c6_7, bool(done) and n == 20, f"done {bool(done)} after {t:.0f} s, {n} blocks", "done within 90 s, 20", wrong=None if one or not done else "it never said 'Starting layer 1'")


def c6_8(b):
    "A layer height of 0"
    b.clean("#layerHeight 0", "#buildInLayers true"); b.c("fill 10 -60 2020 13 -56 2020 cobblestone", *bag((0, "cobblestone 64"), (8, "diamond_pickaxe")), "tp @p 8.5 -60 2025.5", "(3 s)"); copy(b, "10 -60 2020", "13 -56 2020", "10 -60 2030"); done = b.wait(DONE, 5)
    if not done and len(b.said("Starting layer")) > 100: b.t("#stop")  # as the list says for the old build
    elif not done: done = b.wait(DONE, 85)
    l = len(b.said("Starting layer")); b.t("#stop"); n = b.fill("fill 10 -60 2030 13 -56 2030 stone replace cobblestone"); judge(b, "6.8", c6_8, bool(done) and n == 20 and l <= 6, f"done {bool(done)}, {n} blocks, {l} lines 'Starting layer'", "done within 90 s, 20, at most 6")


def c6_9(b):
    "Past the build limit"
    b.clean(); b.c("fill 5 317 2100 20 317 2110 stone", *bag((0, "cobblestone 64"), (8, "diamond_pickaxe")), "tp @p 8.5 318 2105.5", "(3 s)"); y = b.pos()[1]; b.t("#sel 1 12 318 2105", "#sel 2 13 321 2105", "#sel set cobblestone"); b.wait("Unable to do it", 60); time.sleep(.3); b.t("#stop")
    order = [bool(re.search("Unable to do it. Pausing", l)) for l in b.chat() if re.search("4 blocks are above or below what the world has room for|Unable to do it. Pausing", l)]; n = b.fill("fill 12 318 2105 13 319 2105 stone replace cobblestone")
    judge(b, "6.9", c6_9, order[:2] == [False, True] and n == 4, f"'4 blocks are above or below' {order.count(False)} times, 'Unable to do it. Pausing' {order.count(True)} times, {n} blocks", "the first, then the second, 4", wrong=None if abs(y - 318) < .1 else f"he stands at y {y}")


def c6_10(b):
    "A repeated build, each time looked at anew"
    b.clean(); b.c("tp @p 598.5 -60 600.5", "(3 s)", "fill 600 -60 600 603 -60 601 oak_planks", "setblock 600 -60 600 stone", "setblock 602 -60 600 stone", "setblock 601 -60 601 stone", "setblock 603 -60 601 stone", *bag((0, "diamond_pickaxe"), (1, "andesite 64")))
    b.t("#buildRepeat 0,0,1", "#buildRepeatCount 2", "#buildRepeatSneaky false", "#sel 1 600 -60 600", "#sel 2 603 -60 600", "#sel replace stone andesite"); done = b.wait(DONE, 60); b.t("#stop"); r = [b.passed(f"block {p} andesite") for p in ("600 -60 600", "602 -60 600", "601 -60 601", "603 -60 601")]
    n = b.fill("fill 600 -60 600 603 -60 601 stone replace oak_planks"); judge(b, "6.10", c6_10, all(r) and n == 4, f"andesite where it belongs {r}, {n} planks, done {bool(done)}", "all four, 4 planks")


def c6_11(b):
    "Creative with a sword in the first slot"
    b.clean(); b.c("gamemode creative @p", "tp @p 298.5 -60 302.5", "(3 s)"); put = b.fill("fill 300 -60 300 304 -60 304 short_grass"); b.c(*bag((0, "diamond_sword"), (1, "dirt"))); b.t("#sel 1 300 -60 300", "#sel 2 304 -60 304", "#sel cleararea", "(60 s)", "#stop"); n = b.fill("fill 300 -60 300 304 -60 304 stone replace short_grass")
    b.c("gamemode survival @p"); judge(b, "6.11", c6_11, n == 0, f"{n} of 25 left", "none", wrong=None if put == 25 else f"{put} grass instead of 25")


def c6_12(b):
    "Through a waterfall, both halves"
    b.clean(); b.c("setblock 0 -55 500 water", "(5 s)", "tp @p 20.5 -60 500.5", "give @p stone 64", "(3 s)"); falls = lambda: None if b.passed("block 0 -60 500 water[level=8]") else "no falling water at 0 -60 500"; wrong = falls()
    b.t("#sel 1 0 -60 500", "#sel 2 0 -60 500", "#sel set stone"); t = until(lambda: b.passed("block 0 -60 500 stone"), 60); b.t("#stop", "#sel clear"); judge(b, "6.12a", "Stone into a waterfall", t is not None, f"stone {s(t)}", "within 60 s", wrong=wrong)
    b.c("setblock 0 -60 500 air", "setblock 4 -60 500 dirt", "tp @p 20.5 -60 500.5", "(3 s)"); wrong = falls(); b.mark(); b.t("#sel 1 0 -60 500", "#sel 2 4 -60 500", "#sel cleararea"); t = until(lambda: not b.passed("block 4 -60 500 dirt"), 60)
    # GAPS-TEST 6 has blocks left standing beside still water. This water falls, so the older words still hold
    line = b.wait("Unreplaceable liquids", 30) if t is not None else None; judge(b, "6.12b", "Clearing under a waterfall", bool(line), f"dirt gone {s(t)}, then 'Unreplaceable liquids' {bool(line)}", "within 60 s, then says so", wrong=wrong); b.t("#stop"); b.c("fill -9 -60 491 9 -55 509 air")


def c6_13(b):
    "A wall torch that nobody can place"
    b.clean(); b.c("""fill 10 -60 2280 12 -60 2282 cobblestone
fill 24 -60 2280 26 -60 2282 cobblestone
fill 10 -60 2294 12 -60 2296 cobblestone
fill 24 -60 2294 26 -60 2296 cobblestone
setblock 26 -53 2297 glass
setblock 26 -53 2296 wall_torch[facing=north]
tp @p 14.5 -60 2284.5
(3 s)"""); torch = b.passed("block 26 -53 2296 wall_torch[facing=north]"); b.t("#sel 1 10 -60 2280", "#sel 2 26 -53 2296", "#sel copy 10 -60 2280"); b.c("setblock 26 -53 2296 air"); put = b.fill("fill 10 -60 2280 26 -60 2296 stone replace cobblestone"); b.c("clear @p", "give @p diamond_pickaxe")
    # pasted before the client has heard of the stone, everything is still right and it says "Done building" at once
    new = b.sees((10, -60, 2280, 26, -60, 2296), "stone$", 36) and b.sees((26, -53, 2296) * 2, "air"); b.mark(); b.t("#sel paste 10 -60 2280"); end, resumed = time.monotonic() + 240, 0
    while time.monotonic() < end and not b.said(DONE):
        b.c("tp @e[type=item] @p")
        if len(b.said(PAUSED)) > resumed:
            if resumed == 10: break
            b.c("(2 s)"); b.t("#resume"); resumed += 1
        else: time.sleep(1)
    c = b.chat(); stops = [i for i, l in enumerate(c) if re.search(PAUSED, l)]; b.t("#stop", "#sel clear"); lacks = [l for l in c[stops[-2] + 1 if len(stops) > 1 else 0:stops[-1]] if re.search(r"\b\d+x ", l)] if stops else []
    left = " | ".join(f"{x} {y} {z}" for (x, y, z), c in b.cells(10, -60, 2280, 26, -60, 2296).items() if c == "stone"); n = b.fill("fill 10 -60 2280 26 -60 2296 glass replace stone"); judge(b, "6.13", c6_13, n == 0 and bool(lacks) and all("wall_torch" in l for l in lacks), f"{n} stone left, resumed {resumed} times, the last message lacks {lacks}", "none left, only the wall_torch", [f"stone left at {left}"] if left else [], None if torch and put == 36 and new else f"torch {torch}, {put} of 36 blocks, seen by the client {new}")


BLOCKS = [(x, y, z) for y in range(-60, -55) for z in range(1000, 1007) for x in range(7)]  # in the order in which the lab's mod writes them


def aimed(row, gone):
    """The block of the cube that he looks at on this tick"""
    yaw, pitch, (x, y, z) = math.radians(row[5]), math.radians(row[6]), row[3]; d = (-math.sin(yaw) * math.cos(pitch), -math.sin(pitch), math.cos(yaw) * math.cos(pitch)); y += 1.27 if "s" in row[10] else 1.62
    for i in range(1, 226):
        p = tuple(math.floor(a + v * i * .02) for a, v in zip((x, y, z), d))
        if 0 <= p[0] <= 6 and -60 <= p[1] <= -56 and 1000 <= p[2] <= 1006 and gone.get(p, math.inf) > row[0]: return p


def dig(b):
    """2.4 and 6.14. Seconds or None, blocks left, how often he aimed at another block before the last one broke, blocks put there"""
    b.clean(); put = b.fill("fill 0 -60 1000 6 -56 1006 stone"); b.c("item replace entity @p hotbar.0 with iron_pickaxe", "tp @p -2.5 -60 1003.5", "(3 s)"); f, gone, t = b.g.dir / "cube.txt", {}, None; b.t("#sel 1 0 -60 1000", "#sel 2 6 -56 1006", "#sel cleararea"); t0 = time.monotonic()
    while time.monotonic() - t0 < 360 and t is None:
        tick = b.g.state()["tick"]; b.g.do(f"dump 0 -60 1000 6 -56 1006 {f}"); cells = [n for l in f.read_text().splitlines() for c, n in [l.split(" ", 1)] for _ in range(int(c))]
        for p, c in zip(BLOCKS, cells):
            if c not in ("stone", "?"): gone.setdefault(p, tick)
        if b.said(DONE): t = time.monotonic() - t0
        time.sleep(.1)
    b.t("#stop"); time.sleep(1.1); left = b.fill("fill 0 -60 1000 6 -56 1006 glass replace stone"); b.c("fill 0 -60 1000 6 -56 1006 air"); n, last, at, old, turned, same = 0, None, None, None, True, 0
    # The recorder has no "starts to break", so: whenever he turns to another block and stands, or stays on the one behind the last for longer than the pause after a break, that's a start
    for row in b.g.ticks() if gone else ():
        if row[0] < min(gone.values()) - 10 or row[0] > max(gone.values()): continue
        turns = old is not None and max(abs(row[5] - old[0]), abs(row[6] - old[1])) > .3; turned |= turns; old = row[5:7]
        if math.hypot(row[4][0], row[4][2]) > .03: same = 0; continue
        now = aimed(row, gone); same = same + 1 if now == at and not turns else 0; at = now; whole = last and gone.get(last, math.inf) > row[0] + 6
        if at is None or at == last: turned &= at == last and not whole; continue
        if turned or same >= 10: n += bool(whole); last, turned = at, False
    return t, left, n, put


def c6_14(b):
    "A block of stone to dig, compared with 2.4"
    b.lab.dug = t, left, n, put = dig(b); all_ = t is not None and left == 0; judge(b, "6.14a", c6_14, False if not all_ else True if n <= 5 else None, f"done {s(t)}, {left} of 245 left, turned to another block {n} times before the last one broke" + ("" if n <= 5 or not all_ else ". That number is worked out from where he looks, so it may be too high and is no miss"), "at most 5 times, all gone", wrong=None if put == 245 else f"{put} blocks put there")


def c6_15(b):
    "Filling with furnaces and stairs"
    # FIXES-DEC-24 C allows 86 of 90 furnaces for its own block. That is no change of this mark, so 25 stays
    b.clean(); b.c("give @p furnace 64", "give @p oak_stairs 64", "tp @p 8.5 -60 2222.5 0 0", "(3 s)"); done = []
    for z, block in ((2220, "furnace"), (2230, "oak_stairs")): b.mark(); b.t(f"#sel 1 10 -60 {z}", f"#sel 2 14 -60 {z + 4}", f"#sel set {block}"); done.append(bool(b.wait(DONE, 60))); b.t("#stop", "#sel clear")
    n = [b.fill("fill 10 -60 2220 14 -60 2224 stone replace furnace"), b.fill("fill 10 -60 2230 14 -60 2234 stone replace oak_stairs")]; judge(b, "6.15", c6_15, n == [25, 25] and all(done), f"{n[0]} furnaces and {n[1]} stairs, done {done}", "25 and 25, done twice")


def c6_16(b):
    "Double slabs"
    b.clean(); b.c("scoreboard players set @p mslab 0", "fill 10 -60 2180 14 -60 2184 oak_slab[type=double]", *bag((0, "oak_slab 64"), (8, "diamond_pickaxe")), "tp @p 8.5 -60 2195.5", "(3 s)"); copy(b, "10 -60 2180", "14 -60 2184", "10 -60 2190"); done = b.wait(DONE, 180); b.t("#stop"); m = b.score("mslab")
    n = b.fill("fill 10 -60 2190 14 -60 2194 stone replace oak_slab[type=double]"); judge(b, "6.16", c6_16, bool(done) and n == 25 and m <= 2, f"done {bool(done)}, {n} double slabs, mslab {m}", "done, 25, at most 2")


CHECKS = [(f"{p}.{i}", globals()[f"c{p}_{i}"]) for p in (5, 6) for i in range(1, 17)]


def play(b, checks):
    """Each part with its ground and its resets. After a crash the game starts once more and the next check comes, after a second one it's over"""
    crashed = False
    for part, some in itertools.groupby(checks, lambda c: c[0][0]):
        b.c(LOADED[part], "(5 s)")
        for c in some:
            try: each(b, [c])
            except ConnectionError as e:
                b.lab.result(c[0], (c[1].__doc__ or "").strip(), False, f"the game or the player is gone: {e}"); reports = b.g.dir / "crash-reports"
                if reports.exists(): shutil.copytree(reports, b.lab.out / "crash-reports", dirs_exist_ok=True)
                if crashed: raise
                crashed = True; b.g.stop(); b.g.start().join()
        b.clean(); b.c("forceload remove all")


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); a.add_argument("--build", default="new"); a = a.parse_args(more); only = [x for x in a.only.split(",") if x]
    checks = [c for c in CHECKS if not only or c[0] in only or c[0].split(".")[0] in only]; lab.dug = None; b = Batch(lab, a.build); play(b, checks)
    if a.build != "new" or not lab.dug: return
    what, mark, t = "The same block of stone in the old build (2.4)", "at most 5% longer than 2.4", lab.dug[0]
    if not lab.jars["old"]: lab.result("6.14b", what, None, f"{s(t)} here, and no old build to compare with. Then only 6.14a counts, as the list says", mark); return
    b.g.stop(); b.s.stop(); o = Batch(lab, "old"); o.c(LOADED["6"], "(5 s)"); old = dig(o); lab.result("6.14b", what, t <= old[0] * 1.05 if t and old[0] else False if old[0] else None, f"done {s(t)} here, {s(old[0])} there, where {old[1]} were left and he turned {old[2]} times", mark)
