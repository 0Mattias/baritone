"""The review's second table in real Minecraft: second [candle,pickup,furnace,refill,rare] """
import argparse, time
from batch import Batch, each
from parts import night
from parts.night import DONE, few, paste, hut


def candle(b):
    "Along a passage past doorways with candles or daylight detectors before them: stepped over, not broken"
    r = []; Z = 6300
    for what in ("candle", "daylight_detector"):
        for doors in ((5,), (3, 5, 8)):
            b.clean(); b.c(f"fill -2 -60 {Z - 8} 14 -50 {Z + 8} air", f"fill -2 -61 {Z - 8} 14 -61 {Z + 8} stone", f"fill -2 -60 {Z - 2} 14 -57 {Z} bricks", f"fill -2 -60 {Z - 1} 14 -57 {Z - 1} air", *(c for x in doors for c in (f"fill {x} -60 {Z} {x} -59 {Z} air", f"setblock {x} -60 {Z - 1} {what}")), f"tp @p 0.5 -60 {Z - 1}.5", "(2 s)"); b.mark()
            b.t(f"#goto 12 -60 {Z - 1}"); t = b.near(12, -60, Z - 1, 20); b.lab.say(f"    {b.g.around((x + .5, -60, Z - .5)) if False else ''} way " + " ".join(f"{q[3][0]:.1f},{q[3][1]:.2f}" for q in b.g.ticks()[-60:]) + f" cells {b.cells(3, -60, Z - 1, 8, -60, Z - 1)}"[:400]) ; left = sum(b.passed(f"block {x} -60 {Z - 1} {what}") for x in doors); b.t("#stop"); r.append((what, t and round(t, 1), left, len(doors))); b.lab.say(f"  {r[-1]}")
    b.check("candle", candle.__doc__, all(t and left == n for _, t, left, n in r), " ".join(f"{w}: {t} s, {l} of {k} left;" for w, t, l, k in r), "there, all left")


def pickup(b):
    "#pickup with one item that nobody gets to, and one that drops later"
    b.clean(); b.c("fill -8 -60 6330 20 -50 6350 air", "fill -8 -61 6330 20 -61 6350 stone", "fill 3 -60 6338 5 -58 6340 bedrock", "setblock 4 -60 6339 air", "kill @e[type=item]", "tp @p 0.5 -60 6339.5", "(2 s)", 'summon item 4.5 -60 6339.5 {Item:{id:"minecraft:emerald",count:1},PickupDelay:0}', "(1 s)"); b.mark()
    b.t("#pickup"); b.wait("(?i)no way", 20); time.sleep(2); b.c('summon item 14.5 -60 6345.5 {Item:{id:"minecraft:diamond",count:1},PickupDelay:0}'); end = time.monotonic() + 20
    while time.monotonic() < end and not b.count("diamond"): time.sleep(.5)
    n = b.count("diamond"); b.t("#stop"); b.check("pickup", pickup.__doc__, n == 1, f"{n} diamond in the bag", "1")


def furnace(b):
    "Furnaces and stairs wanted one above the ground with nothing beside them"
    r = []
    for what in ("furnace[facing=north]", "furnace[facing=east]", "oak_stairs[facing=south]", "oak_stairs[facing=west,half=top]"):
        for up in (1, 2):
            b.clean(); b.c("fill -8 -60 6360 20 -45 6390 air", "fill -8 -61 6360 20 -61 6390 stone", f"setblock 4 {-60 + up} 6385 {what}", *few(what.split("[")[0]), "tp @p 0.5 -60 6368.5", "(2 s)"); b.mark(); paste(b, f"4 {-60 + up} 6385", f"4 {-60 + up} 6385", f"4 {-60 + up} 6370"); t = time.monotonic(); said = b.wait("(?i)" + DONE + "|paus|no way", 60); t = time.monotonic() - t; b.t("#stop"); ok = b.passed(f"block 4 {-60 + up} 6370 {what}"); put = len([1 for l in b.chat() if "lace" in l])
            r.append((what, up, ok, round(t))); b.lab.say(f"  {r[-1]}: {str(said)[:120]}, dirt left {b.count('dirt')}")
    b.check("furnace", furnace.__doc__, all(x[2] for x in r), f"{r}", "all placed")


def turns(b):
    "All that can be turned some way, two above the ground with nothing beside"
    r = {}; F = ("north", "south", "east", "west"); b.clean()
    for what in [f"oak_stairs[facing={f},half={h}]" for f in F for h in ("bottom", "top")] + [f"oak_log[axis={a}]" for a in "xyz"] + [f"{k}[facing={f}]" for k in ("furnace", "observer", "piston") for f in (*F, *(() if k == "furnace" else ("up", "down")))] + ["oak_slab[type=top]", "oak_slab[type=bottom]", "chest[facing=west]", "barrel[facing=up]"]:
        b.clean(); b.c("fill -4 -60 6362 12 -45 6388 air", "fill -4 -61 6362 12 -61 6388 stone", f"setblock 4 -58 6385 {what}", *few(what.split("[")[0]), "tp @p 0.5 -60 6368.5", "(1 s)"); b.mark(); paste(b, "4 -58 6385", "4 -58 6385", "4 -58 6370"); said = b.wait("(?i)" + DONE + "|paus|no way", 60); b.t("#stop"); ok = b.passed(f"block 4 -58 6370 {what}"); left = b.fill("fill 0 -60 6366 8 -50 6374 glass replace dirt") or 0
        r[what] = (ok, bool(said), left); b.lab.say(f"  {what}: right {ok}, says {str(said)[:80]}, {left} dirt left standing")
    b.check("turns", turns.__doc__, all(s for _, s, _ in r.values()), f"{sum(o for o, _, _ in r.values())} of {len(r)} right, wrong: {[k for k, v in r.items() if not v[0]]}, never ends: {[k for k, v in r.items() if not v[1]]}", "all end")


def sideways(b):
    "Logs at the edge of a platform, with nothing below them: placed right or given up, not put down and dug out for ever"
    r = {}
    for what in ("oak_log[axis=y]", "stripped_oak_log[axis=y]", "oak_log[axis=z]", "oak_stairs[facing=east,half=top]"):
        for y in (-55, -58):
            b.clean(); b.c("fill -4 -60 6362 14 -45 6388 air", "fill -4 -61 6362 14 -61 6388 stone", f"fill 0 {y} 6368 3 {y} 6371 stone", f"setblock 4 -55 6385 {what}", *few(what.split("[")[0]), f"tp @p 1.5 {y + 1} 6369.5", "(1 s)"); b.mark(); paste(b, "4 -55 6385", "4 -55 6385", f"4 {y} 6370"); said = b.wait("(?i)" + DONE + "|pausing", 60); b.t("#stop"); ok = b.passed(f"block 4 {y} 6370 {what}"); n = sum("Starting to search" in l for l in b.chat())
            r[what, y] = (ok, bool(said), n); b.lab.say(f"  {what} at {y}: right {ok}, says {str(said)[:80]}, {n} searches")
    b.check("sideways", sideways.__doc__, all(s for _, s, _ in r.values()), f"{r}", "all end")


def refill(b):
    "A floor of 150 blocks when the hotbar has only 64 of them and the rest is in the backpack"
    b.clean(); b.c("fill -8 -60 6400 24 -50 6430 air", "fill -8 -61 6400 24 -61 6430 stone", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", *(f"item replace entity @p hotbar.{i} with stick" for i in range(2, 9)), "item replace entity @p inventory.3 with cobblestone 64", "item replace entity @p inventory.9 with cobblestone 64", "tp @p 0.5 -60 6405.5", "(2 s)"); b.mark()
    b.t("#allowInventory true", "#sel 1 3 -60 6408", "#sel 2 17 -60 6417", "#sel fill cobblestone"); done = b.wait(DONE, 150); b.t("#stop"); n = b.fill("fill 3 -60 6408 17 -60 6417 bricks replace cobblestone"); b.check("refill", refill.__doc__, bool(done) and n == 150, f"done {bool(done)}, {n} of 150", "done, 150")


def rare(b):
    "#mine for an ore that isn't there: does the game go on?"
    b.clean(); b.c("tp @p 0.5 -60 6440.5", "(3 s)"); one = b.g.state()["tick"]; t = time.monotonic(); time.sleep(5); idle = (b.g.state()["tick"] - one) / (time.monotonic() - t); b.mark(); b.t("#mine ancient_debris"); one = b.g.state()["tick"]; t = time.monotonic(); time.sleep(20); n = (b.g.state()["tick"] - one) / (time.monotonic() - t); b.t("#stop")
    b.check("rare", rare.__doc__, n > idle * .9, f"{n:.1f} ticks a second, {idle:.1f} before", "as before")


CHECKS = [(f.__name__, f) for f in (candle, pickup, furnace, refill, rare, turns, sideways)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("what", nargs="?"); a = a.parse_args(more)
    for build in ("new", "old"):
        if lab.jars[build]:
            lab.say(f"=== {build} ==="); b = Batch(lab, build); b.c("forceload add -16 5984 47 6271", "forceload add -16 6272 47 6463", "(8 s)"); names = a.what.split(",") if a.what else [n for n, _ in CHECKS if n not in ("turns", "sideways")]; each(b, CHECKS + night.CHECKS, names)
            for g in lab.games: g.stop()
            for s in lab.servers: s.stop()
            lab.games.clear()
