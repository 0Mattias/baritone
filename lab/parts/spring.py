"""Out of water that runs off to all sides, where no path goes: spring [--each N] [--only NAME] | spring --fall N, with --away MS for a server further away"""
import argparse, pathlib, subprocess, sys, time
from batch import Batch, Slow, each
from parts.second_look import awake, watch
from parts.second_look_hazards import spot, sums, report


class Uneven(Slow):
    "A server further away on a line that isn't even"
    def __init__(self, lab, ms, more): self.p = subprocess.Popen([sys.executable, "-I", str(pathlib.Path(__file__).parents[1] / "uneven.py"), str(ms), str(more)], stdout=subprocess.DEVNULL); time.sleep(1)


KINDS = {
    # name: what to set, with X and Z for the middle, and where he stands
    "a spring in the open": (["setblock X -60 Z water"], "X.5 -60 Z.5"),
    "poured onto petals": (["fill Xm3 -60 Zm3 Xp3 -60 Zp3 pink_petals", "setblock X -59 Z water"], "X.5 -60 Z.5"),
    "beside it, on petals": (["fill Xm3 -60 Zm3 Xp3 -60 Zp3 pink_petals", "setblock X -59 Z water"], "X.5 -60 Zm1.5"),
    "below a fall 4 high": (["setblock X -57 Zp1 stone", "setblock X -56 Zp1 water"], "X.5 -60 Z.5"),
    "on a hill": (["fill Xm2 -60 Zm2 Xp2 -60 Zp2 stone", "fill Xm1 -59 Zm1 Xp1 -59 Zp1 stone", "setblock X -58 Z water"], "X.5 -58 Z.5"),
    "in a hollow": (["fill Xm8 -60 Zm8 Xp8 -60 Zp8 stone", "fill Xm3 -60 Zm3 Xp3 -60 Zp3 air", "setblock X -60 Z water"], "X.5 -60 Z.5"),
    "still running on": (["setblock X -60 Z water"], "X.5 -60 Z.5", "the water comes last"),
}


def put(line, x, z):
    for n in range(9, 0, -1): line = line.replace(f"Xm{n}", str(x - n)).replace(f"Xp{n}", str(x + n)).replace(f"Zm{n}", str(z - n)).replace(f"Zp{n}", str(z + n))
    return line.replace("X", str(x)).replace("Z", str(z))


def spring(b, each_n, only=None):
    "#goto out of water that runs off to all sides"
    for name, (lines, at, *late) in KINDS.items():
        if only and only not in name: continue
        runs = []
        for i in range(each_n):
            z = 2010; x = spot(b, z) + 6; b.walk(); b.clean(); b.c(f"fill {x - 9} -61 {z - 9} {x + 24} -61 {z + 9} stone", f"fill {x - 9} -60 {z - 9} {x + 24} -50 {z + 9} air", *([] if late else [*[put(l, x, z) for l in lines], "(5 s)"]), f"tp @p {put(at, x, z)} -90 0", "(1 s)", "effect give @p instant_health 1 4 true", "(1 s)", *([put(l, x, z) for l in lines] if late else [])); b.mark(); t = b.g.state()["tick"]
            b.t(f"#goto {x + 20} -60 {z}"); s = watch(b, 60, "never", lambda s: abs(s["pos"][0] - x - 20.5) < .8 and abs(s["pos"][2] - z - .5) < .8); b.t("#stop"); lost, words = sums(b, t)
            rows = [r for r in b.g.ticks() if r[0] >= t]
            if s.secs > 20: b.lab.say("      way: " + " | ".join(f"{(r[0] - t) / 20:.0f} s {r[3][0] - x:.1f} {r[3][1]:.1f} {r[3][2] - z:.1f}" for r in rows[::20]))
            runs.append((s.line == "there", lost, s.secs, f"{name}: {s}; {words}; said {len(b.said('No path found'))} times that there's no path")); b.c(f"fill {x - 9} -60 {z - 9} {x + 24} -50 {z + 9} air")
        report(b, name, spring.__doc__, runs)


PLANTS = ["air", "short_grass", "pink_petals"]  # in the way of the click, whole or only a quarter of the block. On stone they'd break off before he comes


def knows(b, block):
    "Whether this version has the block"
    return "Unknown block" not in b.s(f"execute if block 97 -60 97 {block}")


def poured(b, n, onto):
    "20 blocks down with a bucket, onto something flat that the water takes along"
    from parts.versions import fall
    b.walk(); b.c("forceload add 96 96 111 111", "(3 s)", "fill 98 -42 98 102 -41 102 air", "setblock 100 -41 100 stone"); got = []
    for i in range(n):
        t, hp = fall(b, f"100.5 -40 {(100.5, 100.3, 100.7)[i % 3]}", "fill 97 -61 97 103 -61 103 grass_block", f"fill 97 -60 97 103 -60 103 {onto}")
        w = {k: len(b.said(v)) for k, v in (("changed", "Something has changed"), ("no path", "No path found"), ("swims", "swimming out of the water"))}; w["water left"] = sum("water" in v for v in b.cells(97, -60, 97, 104, -59, 103).values()); got.append((t, hp, w["water left"])); b.lab.say(f"      {i + 1}: {t if t is None else round(t, 1)} s, health {hp}, {w}")
    b.check(f"poured {onto}", f"20 blocks down with a bucket, onto {onto}", all(t is not None and hp == 20 and not left for t, hp, left in got), f"{sum(t is not None for t, _, _ in got)} of {n} there, {sum(hp == 20 for _, hp, _ in got)} unhurt, {sum(not left for _, _, left in got)} took all the water back", "all three, each time")


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--each", type=int, default=2); p.add_argument("--only"); p.add_argument("--fall", type=int, default=0); p.add_argument("--onto", default="", help="one plant or several, short_grass,pink_petals. Otherwise all that the version has"); p.add_argument("--away", type=int, default=0, help="ms to the server, each way"); p.add_argument("--uneven", type=int, default=0, help="and up to this many more"); q = p.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b)
        d = Uneven(lab, q.away, q.uneven) if q.uneven else Slow(lab, q.away) if q.away else None
        if d: b.g.leave(); b.g.join(d.address)
        if q.fall: each(b, [(f"poured {o}", lambda b, o=o: poured(b, q.fall, o)) for o in (q.onto.split(",") if q.onto else PLANTS + ["leaf_litter"] * knows(b, "leaf_litter"))])
        else: each(b, [("spring", lambda b: spring(b, q.each, q.only))], ["spring"])
        b.g.stop(); b.s.stop()
        if d: d.close()
