"""Hits in the air on a route in the Nether. Every flight in a world of its own, so the first one meets land that is still being made.

    known_J --n 8 [--only H1] [--again 1] [--lag 0.15,1.0] [--view 12] [--ms 100]

again: this many flights more in the same world, with a new game. ms: the server's answers come so much later. lag: hold the server still for so many seconds, once in so many. With "vs" both builds fly in turns.
A build that prints EL lines gets the last 45 of them shown before each hit."""
import argparse, pathlib, random, re, threading, time
from batch import Slow
from parts import skills
from parts.flights import ROUTES, fly, server


def show(lab, g, mark):
    lines = [l for l in g.log.since(mark).split("\n") if re.search(r"EL(HIT|ROCKET)? \d", l) or "EL" not in l and "[Baritone]" in l]
    cut = lambda l: re.sub(r"^.*?(EL(HIT|ROCKET)? \d|\[CHAT\])", r"\1", l)
    last = 0
    for i, l in enumerate(lines):
        if "ELHIT" in l:
            for q in lines[max(last, i - 60):i + 1]: lab.say("   " + cut(q)[:1200])
            last = i + 1
    el = [l for l in lines if re.search(r"EL \d", l)]
    slow = [(int(m[1]), int(m[2])) for l in el for m in [re.search(r"SERVER (\d+) ticks in (\d+) ms", l)] if m]
    if el: lab.say(f"   server's seconds {[b for a, b in slow if a <= 40]}; ticks without the lock {sum('NOLOCK' in l for l in el)}, no pitch {sum('NOPITCH' in l for l in el)}, escapes {sum('ESCAPE' in l for l in el)} of {len(el)}")


def zombie(lab, more):
    """zombie [rules]: skills.py's fight with a zombie, ten times. With "rules" out of data/skills_J.py, which sets the rules by their newer names as well"""
    f = lab.src / "swarm/skills.py"; said = (pathlib.Path(__file__).parent.parent / "data/skills_J.py" if "rules" in more else f).read_text()
    f.write_text(said.replace('@trial(3, 3, "Kills a zombie that hits back', '@trial(10, 10, "Kills a zombie that hits back')); skills.run(lab, ["--only", "hit_zombie"])


def run(lab, more):
    if more[:1] == ["zombie"]: return zombie(lab, more)
    a = argparse.ArgumentParser(); a.add_argument("--n", type=int, default=4); a.add_argument("--only", default="H1"); a.add_argument("--again", type=int, default=0); a.add_argument("--lag", default=""); a.add_argument("--ms", type=int, default=0); a.add_argument("--view", type=int, default=12); a.add_argument("--set", action="append", default=[])
    a = a.parse_args(more); tally = {}; builds = ["new", "old"] if lab.jars["old"] else ["new"]
    for n in a.only.split(","):
        for i in range(a.n):
            for b in builds if i % 2 == 0 else builds[::-1]:
                s = server(lab, ROUTES[n]["seed"], a.view, f"server-{b}-{n}-{i}")
                stop = threading.Event(); far = Slow(lab, a.ms / 2) if a.ms else None
                if a.lag:
                    hold, every = map(float, a.lag.split(","))
                    def lag():
                        while not stop.wait(random.uniform(.5, 1.5) * every): s.freeze(hold)
                try:
                    for k in range(1 + a.again):
                        g = lab.game(f"{b.capitalize()}{len(lab.games)}", b, view=a.view, heap="3G").start().join(far and far.address); mark = g.mark()
                        if a.lag: stop.clear(); t = threading.Thread(target=lag, daemon=True); t.start()
                        f = fly(lab, s, g, ROUTES[n]["goal"], ROUTES[n]["start"], a.set)
                        if a.lag: stop.set(); t.join()
                        tally.setdefault((b, n, "first" if k == 0 else "again"), []).append(f)
                        lab.say(f"FLIGHT {b} {n} {'first' if k == 0 else 'again'}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['lost']} health lost in {len(f['hurt'])} hits, {f['late']} ticks over 250 ms" + (f"; at {[f['rows'][i][3] for i, _ in f['hurt'][:4]]}" if f["hurt"] else ""))
                        show(lab, g, mark); g.stop()
                finally:
                    stop.set(); s.stop()
                    if far: far.close()
    for (b, n, k), t in sorted(tally.items()):
        hurt = [f["lost"] for f in t if f["lost"] > .2]; mid = lambda q: sorted(f[q] for f in t)[len(t) // 2]
        lab.result(f"J {n} {b} {k}", f"{n}, {'first flight in a new world' if k == 'first' else 'later flights'}", all(f["end"] == "LANDED" for f in t) and len(hurt) * 12 <= len(t), f"{sum(f['end'] == 'LANDED' for f in t)} of {len(t)} landed, {len(hurt)} hurt {hurt}, middle {mid('ticks')} ticks, {mid('rockets')} rockets", "all land, at most 1 of 12 hurt")
