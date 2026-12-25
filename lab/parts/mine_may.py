"""#mine of two kinds with allowBreak off: for the one that may be broken there's no tool, the other may not be broken. It stood there for ever, or walked off for ever: mine_may"""
import math, time
from batch import Batch


def run(lab, more):
    for build in ("new", "old"):
        if not lab.jars.get(build): continue
        b = Batch(lab, build)
        for i, (explore, tool) in enumerate(((False, False), (True, False), (True, True))):
            x, z = 40 + 60 * i, 13000; b.clean(f"#exploreForBlocks {str(explore).lower()}", "#allowBreak false", "#allowBreakAnyway coal_ore")
            b.c(f"forceload add {x - 8} {z - 8} {x + 24} {z + 8}", f"tp @p {x}.5 -60 {z}.5", "(3 s)", f"fill {x + 8} -60 {z} {x + 9} -60 {z + 1} coal_ore", f"fill {x + 5} -60 {z + 4} {x + 5} -57 {z + 4} oak_log", *(["item replace entity @p hotbar.0 with iron_pickaxe"] if tool else []), "(1 s)")
            b.mark(); b.t("#mine coal_ore oak_log"); t = time.monotonic(); said = b.g.until(lambda s: b.said("say mine again|No locations|canceling"), 30 if tool else 20); t = time.monotonic() - t; p = b.pos(); far = math.hypot(p[0] - x - .5, p[2] - z - .5); b.t("#proc", "(0.5 s)"); still = b.said("Mine "); b.t("#stop"); logs = sum("oak_log" in c for c in b.cells(x + 5, -60, z + 4, x + 5, -57, z + 4).values()); ores = sum("coal_ore" in c for c in b.cells(x + 8, -60, z, x + 9, -60, z + 1).values())
            ok = logs == 4 and (ores == 0 if tool else ores == 4 and bool(said) and far < 1)
            b.check(f"may {'with a pickaxe' if tool else 'exploring' if explore else 'not exploring'}", run.__doc__ or "mine only what may be broken", ok, f"{build}: says so {bool(said)} after {t:.0f} s, {far:.0f} blocks away, {ores} of 4 ores and {logs} of 4 logs stand, {' | '.join(x[11:] for x in b.said('tool|locations|cancel'))[:200]}", "says that a tool is missing, stands still, no log broken")
        b.g.stop(); b.s.stop(); time.sleep(3)


run.__doc__ = "#mine with allowBreak off and no tool for what it may break"
