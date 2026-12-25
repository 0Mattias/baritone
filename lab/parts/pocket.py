"""#tunnel 3 3 14 through rock into a pocket of lava beside it (0) or above it (1), tick by tick: pocket [--kinds 0,1] [--times N]"""
import argparse, time
from batch import Batch


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--kinds", default="0,1"); a.add_argument("--times", type=int, default=2); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"=== {build} ==="); b = Batch(lab, build); b.c("gamerule doMobSpawning false"); res = []; n = 0
        for _ in range(a.times):
            for kind in map(int, a.kinds.split(",")):
                x, y, z = 20 + 60 * (n % 8), -60, 7010 + 60 * (n // 8); n += 1; b.clean()
                b.c("effect clear @p", f"forceload add {x - 2} {z - 2} {x + 24} {z + 16}", f"tp @p {x + 1.5} -50 {z + 6.5} -90 0", "(3 s)", f"fill {x - 1} -63 {z - 2} {x + 22} -52 {z + 14} stone", f"fill {x} -60 {z + 5} {x + 2} -58 {z + 7} air", "item replace entity @p hotbar.0 with iron_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "effect give @p haste 600 2 true",
                    f"fill {x + 8} -60 {z + 8} {x + 8} -59 {z + 8} lava" if not kind else f"fill {x + 8} -57 {z + 6} {x + 9} -57 {z + 6} lava", f"tp @p {x + 1.5} -60 {z + 6.5} -90 0", "effect give @p instant_health 1 20", "(2 s)")
                b.mark(); b.t("#chatDebug true"); b.t("#tunnel 3 3 14"); low = 20.; was = {}; f = open(f"{lab.out}/pocket-{build}-{n}.txt", "w"); end = time.monotonic() + 130; why = "time"
                while time.monotonic() < end:
                    s = b.g.state(); now = {(p[0] - x, p[1], p[2] - z): ("L" + c.split("level=")[-1].strip("]") if "lava" in c else "." if "air" in c else "#") for p, c in b.g.dump(x + 3, -60, z + 4, x + 14, -57, z + 9).items()}
                    d = {k: v for k, v in now.items() if was.get(k) != v}; was = now; low = min(low, s["hp"])
                    f.write(f"{s["tick"]} {[round(s['pos'][i] - (x, 0, z)[i], 2) for i in range(3)]} hp {s["hp"]} {d}\n"); f.flush()
                    c = " ".join(b.chat()[-4:])
                    if low <= 0 or s["hp"] <= 6 or "Done building" in c or "Unable" in c or "No path" in c: why = c[-60:]; break
                    time.sleep(.04)
                b.t("#stop"); res.append((kind, low)); lab.say(f"  kind {kind}: lowest health {low}, {why}")
        b.check("pocket", __doc__.split(":")[0], all(r[1] > 16 for r in res), str(res), "unhurt")
        for g in lab.games: g.stop()
