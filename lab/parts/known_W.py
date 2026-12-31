"""Flies over a part of the Nether so that its land lies in the game's own cache, and keeps that: known_W X,Y,Z:X,Z [X,Y,Z:X,Z ..] --view 20"""
import argparse, shutil
from parts.flights import ROUTES, fly, server


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("ways", nargs="+"); a.add_argument("--view", type=int, default=20); a = a.parse_args(more); a.ways = [w.replace("@", "-") for w in a.ways]
    s = server(lab, ROUTES["H1"]["seed"], a.view); g = lab.game("Land", view=a.view, heap="3G").start().join()
    for w in a.ways:
        p, q = w.split(":"); f = fly(lab, s, g, [float(v) for v in q.split(",")], [float(v) for v in p.split(",")])
        lab.say(f"FLIGHT {w}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['lost']} lost; at {[f['rows'][i][3] for i, _ in f['hurt'][:4]]}")
    g.stop(); n = 0
    for r in lab.work.rglob("*.bcr"): (lab.out / "land").mkdir(exist_ok=True); shutil.copy(r, lab.out / "land" / r.name); n += 1
    lab.result("land", "The land is kept", n > 0, f"{n} files", "some")
