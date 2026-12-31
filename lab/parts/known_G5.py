"""The heaps and houses of known_G4, seed by seed, with the last that everybody said when one isn't whole: known_G5 --seeds 0,3,4 [--kinds mix] [--crews 1] [--bots 1] [--limit 180] [--minutes 32] [--small] [--last 40] [--times 1]"""
import argparse, re
from parts import known_G4 as old


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--seeds"); p.add_argument("--kinds", default="mix"); p.add_argument("--crews", default="1"); p.add_argument("--bots", type=int, default=1); p.add_argument("--minutes", type=float, default=32); p.add_argument("--limit", type=int, default=180); p.add_argument("--small", action="store_true"); p.add_argument("--last", type=int, default=40); p.add_argument("--times", type=int, default=1); a = p.parse_args(more)
    y = old.Yard(lab, a); import time; t = time.monotonic(); runs = []
    for _ in range(a.times):
        for seed in map(int, a.seeds.split(",")):
            for kind in a.kinds.split(","):
                for crew in map(int, a.crews.split(",")):
                    if time.monotonic() - t > a.minutes * 60: break
                    marks = [g.mark() for g in y.gs]; r = y.build(kind, seed, crew); runs.append(r)
                    if r["whole"]: continue
                    for g, m in zip(y.gs[:crew], marks):
                        said = [q.replace("[Baritone] ", "") for q in g.chat(m)]; said = [q for q in said if not re.match(r"Favoring size|Took |Path ends|Starting to search|Finished finding|Sprinting|Path almost|Even with|\d+ x", q)]
                        lab.say(f"      {g.name} at last: " + " | ".join(q[:200] for q in said[-a.last:]))
    for kind in a.kinds.split(","):
        for crew in map(int, a.crews.split(",")):
            q = [r for r in runs if r["kind"] == kind and r["crew"] == crew]; s = lambda k: sum(r[k] for r in q)
            if q: lab.result(f"G5 {kind} {crew}", f"{crew} build a {kind} together", all(r["whole"] for r in q), f"{sum(r['whole'] for r in q)} of {len(q)} whole, {s('wrong')} wrong, {s('left')} left, {s('dug')} dug, {s('secs'):.0f} s together, without a part {s('idle')} s, shut in {s('stuck')}", "all whole", [r["line"] for r in q if not r["whole"]])
