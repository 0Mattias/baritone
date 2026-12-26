"""#mine, #farm and #explore: what ended too early, froze or went where it shouldn't. known_H [vein,tools,house,farm,explore,filter] [--times N]"""
import argparse, json, time
from batch import Batch

X, Z = 0, 21000


def vein(b, z):
    "#mine allowOnlyExposedOres without exploring, a vein that comes to light ore by ore"
    b.clean("#allowOnlyExposedOres true", "#exploreForBlocks false", "#mineScanDroppedItems true")
    # the ores below fill up every list, and none of them is exposed. the vein is behind them on it
    b.c(f"fill 1 -60 {z + 1} 14 -50 {z + 14} stone", f"fill 2 -60 {z + 2} 13 -58 {z + 13} coal_ore", f"fill 1 -54 {z + 8} 10 -54 {z + 8} coal_ore", f"fill -3 -60 {z + 7} 0 -55 {z + 9} stone",
        "item replace entity @p hotbar.0 with diamond_pickaxe[enchantments={levels:{'minecraft:efficiency':5}}]", f"tp @p -1.5 -54 {z + 8}.5 -90 0", "(4 s)")
    b.mark(); b.t("#mine coal_ore"); t0 = time.monotonic(); end = b.wait("No locations", 60); t = time.monotonic() - t0; time.sleep(1)
    left = sum("coal_ore" in c for c in b.cells(1, -54, z + 8, 10, -54, z + 8).values()); b.t("#proc", "(0.5 s)"); idle = bool(b.said("No process in control")); b.t("#stop")
    return left == 0 and idle, f"{left} of 10 left, 'No locations' {bool(end)} after {t:.0f} s, ended {idle}"


def tools(b, z):
    "#mine of two kinds with allowInventory, the second tool in the bag, all slots full"
    b.clean("#allowInventory true", "#exploreForBlocks false")
    b.c(f"fill 6 -60 {z + 2} 6 -59 {z + 5} diamond_ore", f"fill 6 -60 {z + 9} 6 -59 {z + 12} snow_block", *(f"item replace entity @p hotbar.{i} with bread" for i in range(1, 9)),
        "item replace entity @p hotbar.3 with iron_pickaxe", "item replace entity @p hotbar.0 with golden_pickaxe", "item replace entity @p inventory.12 with iron_shovel", f"tp @p 1.5 -60 {z + 7}.5", "(3 s)")
    b.mark(); b.t("#mine diamond_ore snow_block"); b.wait("No locations|say mine again|canceling", 90); time.sleep(1); b.t("#stop")
    ore = sum("diamond_ore" in c for c in b.cells(6, -60, z + 2, 6, -59, z + 5).values()); snow = sum("snow_block" in c for c in b.cells(6, -60, z + 9, 6, -59, z + 12).values())
    got = b.count("diamond"), b.count("snowball")
    return ore == 0 and snow == 0 and got[0] >= 7 and got[1] >= 28, f"{ore} of 8 ores and {snow} of 8 snow blocks left, {got[0]} diamonds and {got[1]} snowballs, {' | '.join(x[11:] for x in b.said('No usable'))[:160]}"


def house(b, z):
    "#farm with cocoa beans beside a house of stripped jungle logs, and a farm of the same logs further off"
    b.clean(); b.c(f"fill 4 -60 {z} 10 -57 {z + 6} stripped_jungle_log hollow", f"fill 4 -57 {z} 10 -57 {z + 6} jungle_wood", f"fill 7 -60 {z} 7 -59 {z} air",
        f"fill 30 -60 {z} 30 -60 {z + 4} stripped_jungle_log", f"setblock 31 -60 {z + 2} cocoa[age=2,facing=west]", "item replace entity @p hotbar.0 with cocoa_beans 64", f"tp @p 1.5 -60 {z + 3}.5", "(4 s)")
    b.mark(); b.t("#farm"); b.wait("Farm failed", 75); b.t("#stop"); time.sleep(.5)
    on = sum("cocoa" in c for c in b.cells(3, -60, z - 1, 11, -56, z + 7).values()); there = sum("cocoa" in c for c in b.cells(29, -60, z - 1, 31, -60, z + 5).values())
    return on == 0 and there == 12, f"{on} pods on the house, {there} of 12 on the farm"


def passage(b, z):
    # with a floor of dirt he digs his way under it
    b.c(f"fill 0 -62 {z} 30 -57 {z + 2} bedrock", f"fill 1 -60 {z + 1} 30 -59 {z + 1} air", "difficulty easy", f"summon shulker 8.5 -60 {z + 1}.5 {{NoAI:1b,PersistenceRequired:1b}}", f"tp @p 2.5 -60 {z + 1}.5 -90 0", "(3 s)")
    return b.passed("entity @e[type=shulker]")


def blocked(b, start, there, gone_after=80, then=100, before=lambda: None):
    """Something nobody sees stands in the only way, and is gone after that"""
    b.mark(); b.t(start); t0 = time.monotonic(); failed = b.wait("Farm failed|Failed$|Exploration failed", gone_after); t = time.monotonic() - t0; before(); b.c("tp @e[type=shulker] 0 -200 0", "kill @e[type=shulker]"); done = b.g.until(there, then, .25); b.c("difficulty peaceful"); b.t("#stop")
    return bool(done) and not failed, f"failed {bool(failed)}{f' after {t:.0f} s' if failed else ''}, there {done and round(done)} s after it was gone, said {len(b.said('same step'))} times that it's stuck"


def farm(b, z):
    "#farm, a shulker in the only way for 80 s"
    b.clean(); b.c(f"fill 30 -62 {z - 63} 42 -57 {z - 55} bedrock", f"fill 31 -62 {z - 3} 42 -57 {z + 5} bedrock", f"fill 32 -60 {z - 2} 41 -58 {z + 4} air", f"fill 30 -60 {z + 1} 31 -59 {z + 1} air", f"fill 36 -57 {z - 1} 38 -57 {z + 3} glowstone", f"fill 36 -61 {z - 1} 38 -61 {z + 3} farmland[moisture=7]", "(2 s)", f"fill 36 -60 {z - 1} 38 -60 {z + 3} wheat[age=7]", "give @p wheat_seeds 64")
    if not passage(b, z): return None, "no shulker"
    ripe = lambda: sum("age=7" in c for c in b.cells(36, -60, z - 1, 38, -60, z + 3).values()); left = []  # in the dark the wheat comes off by itself, and with nothing left to do #farm ends
    ok, what = blocked(b, "#farm", lambda s: ripe() == 0, before=lambda: left.append(ripe())); return ok if left == [15] else None, f"{left[0]} of 15 ripe before it was gone, {what}"


def explore(b, z):
    "#explore, a shulker in the only way for 80 s"
    b.clean()
    if not passage(b, z): return None, "no shulker"
    return blocked(b, f"#explore 3000 {z}", lambda s: s["pos"][0] > 60)


def filter(b, z):
    "#explorefilter invert, one chunk twice on the list and one very far away"
    r = []
    for name, chunks in (("twice", [(1006, z >> 4), (1006, z >> 4)]), ("far", [(-900000, 700000)])):
        b.clean(); b.c(f"tp @p 1.5 -60 {z}.5", "(3 s)"); (b.g.dir / f"{name}.json").write_text(json.dumps([{"x": x, "z": q} for x, q in chunks])); b.t(f"#explorefilter {name}.json invert", "(1 s)")
        was = b.g.ticks()[-1][0]; b.t("#explore 0 0"); time.sleep(10); now = b.g.ticks()[-1][0]; moved = b.pos()[0]; r.append((name, now - was, round(moved)))
        if now - was < 100: break
        b.t("#stop")
    return len(r) == 2 and all(n > 100 for _, n, _ in r) and r[0][2] > 10 and r[1][2] < -10, "ticks in 10 s and x: " + ", ".join(f"{n} {t} {x}" for n, t, x in r)


ALL = (vein, tools, house, farm, explore, filter)  # the last one can end the old build's game


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?"); p.add_argument("--times", type=int, default=3); a = p.parse_args(more if isinstance(more, list) else more.split()); only = a.only.split(",") if a.only else None
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build)
        for i, f in enumerate(ALL):
            if only and f.__name__ not in only: continue
            good, notes = 0, []
            for k in range(1 if f is filter else a.times):
                z = Z + 400 * i + 60 * k; b.c("gamemode spectator @p", f"forceload add -8 {z - 8} 48 {z + 24}", f"tp @p 1.5 -50 {z}.5", "(3 s)")
                try: ok, what = f(b, z)
                except Exception as e: ok, what = None, f"{type(e).__name__} {e}"
                good += bool(ok); notes.append(f"{'+' if ok else '?' if ok is None else '-'} {what}"); lab.say(f"  {build} {f.__name__} {k + 1}: {notes[-1]}")
                b.c("forceload remove all")
            n = len(notes); lab.result(f"{f.__name__} {build}", f.__doc__, good == n, f"{good} of {n}: {' / '.join(notes)[:900]}", "all with the new build")
        try: b.g.stop(); b.s.stop()
        except Exception: pass
        time.sleep(3)
