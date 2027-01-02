"""Several bots at one big build, with the real controller: crews [--kinds hall,keep,castle] [--crews 4] [--bots 4] [--limit 1500] [--small] [--stock: all of it in chests]
The plans are those that one alone builds in known_S3. Counted as in known_G4."""
import argparse, os, time
from parts import known_G4 as G4, known_S3 as S3
from parts.shapes import SHAPES

BIG = ("hall", "keep", "castle", "high", "spire", *SHAPES)


class Yard(G4.Yard):
    step, share, at, room = 72, .7, -60, (36, 32, 36)


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--kinds", default="hall,keep"); p.add_argument("--crews", default="4"); p.add_argument("--bots", type=int, default=4); p.add_argument("--limit", type=int, default=1500); p.add_argument("--n", type=int, default=1); p.add_argument("--small", action="store_true"); p.add_argument("--stock", action="store_true"); p.add_argument("--hill", action="store_true"); p.add_argument("--ms", help="how far away the server is, there and back"); p.add_argument("--food", action="store_true"); p.add_argument("--gone", help="so many seconds into it one of them is kicked"); a = p.parse_args(more)
    if a.stock: os.environ["STOCK"] = "1"
    if a.hill: os.environ["HILL"] = "1"
    if a.ms: os.environ["MS"] = a.ms
    if a.food: os.environ["FOOD"] = "1"
    if a.gone: os.environ["GONE"] = a.gone
    for k in BIG: G4.KINDS[k] = lambda seed, k=k: whole(k)
    y = Yard(lab, a); runs = []
    for _ in range(a.n):
        for k in a.kinds.split(","):
            for crew in map(int, a.crews.split(",")): runs.append(y.build(k, 0, crew))
    lab.result("big", "several at one big build", all(r["whole"] for r in runs), f"{sum(r['whole'] for r in runs)} of {len(runs)} whole, {', '.join(str(round(r['secs'])) for r in runs)} s", "all whole", [r["line"] for r in runs if not r["whole"]])


def whole(kind):
    if kind == "spire": # the top of one tower of the castle: a block that hangs free, with a flag on it
        cells = {q: c for q, c in whole("castle").items() if q[0] <= 9 and q[2] >= 19 and q[1] >= 14}; low = [min(q[i] for q in cells) for i in range(3)]
        return {tuple(q[i] - low[i] for i in range(3)): c for q, c in cells.items()}
    cells = SHAPES[kind]() if kind in SHAPES else S3.PLANS[kind]()[0]; low = [min(q[i] for q in cells) for i in range(3)]
    return {tuple(q[i] - low[i] for i in range(3)): c for q, c in cells.items() if c != "air"}
