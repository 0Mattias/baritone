"""Elytra flights past walls in the Nether while the server stutters: it stands still for a moment, now and then, and then makes up for it with two or three ticks at once.

    known_W5 --n 5 [--again 1] [--only H1,L1] [--view 20] [--hold 0.06,0.18] [--every 0.2,0.6] [--steady] [--probe]

Only the lab's own server is held (Server.freeze). After every hold the server's own clock is read as soon as it answers and again 25 ms later, so a line says how many ticks came at once.
probe: writes down what the server has him at and how fast, about 30 times a second, against the game's own recording. steady: no holding. With "vs" both builds fly in turns."""
import argparse, bisect, random, re, threading, time
from lab import Rcon
from parts.flights import ROUTES, fly, server

# from the last bend before the two places where a flight at home was hit, on to where it went
MORE = {"L1": {"seed": 7770001, "start": [-734.5, 100.0, 805.5], "goal": [-1100.0, 830.0]}, "L2": {"seed": 7770001, "start": [258.5, 81.0, 932.5], "goal": [-812.0, 688.0]}}
ROUTES = {**ROUTES, **MORE}


class Stutter:
    def __init__(self, lab, s, g, hold, every, on, probe):
        self.lab, self.s, self.g, self.hold, self.every, self.on, self.probe = lab, s, g, hold, every, on, probe
        self.stop, self.jumps, self.held, self.holds, self.seen, self.odd = threading.Event(), [], 0, 0, [], 0
        self.r = Rcon(int(s.props["rcon.port"])); self.t = threading.Thread(target=self.run, daemon=True); self.t.start()
        if probe: self.r2 = Rcon(int(s.props["rcon.port"])); self.t2 = threading.Thread(target=self.look, daemon=True); self.t2.start()

    def clock(self):
        m = re.search(r"(\d+)", self.r.packet(2, "time query gametime")); return int(m[1]) if m else None

    def run(self):
        # all of the console's connections share one answer in the server, so now and then it is somebody else's: those are left out, and the holding goes on
        n = 0
        while not self.stop.wait(random.uniform(*self.every)):
            t = random.uniform(*self.hold); a = b = c = None; n += 1
            try:
                if not self.probe and n % 4 == 0: a = self.clock()
                if self.on: self.s.freeze(t)
                self.held += t; self.holds += 1
                if a: b = self.clock(); time.sleep(.025); c = self.clock()
                if a and b and c and a <= b <= c < a + 12: self.jumps.append((round(t * 1000), b - a, c - a))
            except ProcessLookupError: return
            except Exception as e: self.odd += 1

    def look(self):
        while not self.stop.wait(.03):
            try:
                q = [self.r2.packet(2, f"data get entity {self.g.name} {w}") for w in ("Pos", "Motion")]
                n = [[float(v) for v in re.findall(r"(-?[\d.]+(?:E-?\d+)?)d", x)] for x in q]
                if len(n[0]) == 3 and len(n[1]) == 3: self.seen.append((n[0], n[1]))
            except Exception: pass

    def end(self):
        self.stop.set(); self.t.join(); k = [c for _, _, c in self.jumps]
        self.lab.say(f"   held {self.holds} times, {self.held:.1f} s in all; of {len(k)} looked at, ticks within 25 ms of the end: " + ", ".join(f"{x}: {k.count(x)}" for x in sorted(set(k))) + f"; first ones {self.jumps[:8]}, {self.odd} odd answers")
        if self.probe: self.t2.join()


def lag(lab, st, rows):
    """Whose move the server's copy still has: for each look, the place it stands at is one of the recording's, and its speed is that of so many ticks before"""
    pos = [r[3] for r in rows]; tally, off = {}, {}
    for p, v in st.seen:
        i = min(range(len(pos)), key=lambda i: sum(abs(a - b) for a, b in zip(pos[i], p)))
        if sum(abs(a - b) for a, b in zip(pos[i], p)) > .02 or i < 12 or i > len(pos) - 6: continue
        d = lambda k: sum((a - b) ** 2 for a, b in zip(rows[i + k][4], v)) ** .5
        k = min(range(-6, 5), key=d); tally[k] = tally.get(k, 0) + 1; off.setdefault("now", []).append(d(0)); off.setdefault("1 before", []).append(d(-1)); off.setdefault("best", []).append(d(k))
    q = lambda l: f"half under {sorted(l)[len(l) // 2]:.3f}, 95 % {sorted(l)[int(len(l) * .95)]:.3f}, most {max(l):.2f}"
    if off: lab.say(f"   the server's speed is that of the game so many ticks away: {dict(sorted(tally.items()))}; off by, blocks a tick: " + "; ".join(f"{n} {q(l)}" for n, l in off.items()))


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--n", type=int, default=5); a.add_argument("--again", type=int, default=0); a.add_argument("--only", default="H1"); a.add_argument("--view", type=int, default=20)
    a.add_argument("--hold", default="0.06,0.18"); a.add_argument("--every", default="0.2,0.6"); a.add_argument("--steady", action="store_true"); a.add_argument("--probe", action="store_true"); a.add_argument("--set", action="append", default=[]); a = a.parse_args(more)
    pair = lambda s: tuple(map(float, s.split(","))); builds = ["new", "old"] if lab.jars["old"] else ["new"]; tally = {}; a.set = [x.replace("=", " ") for x in a.set]
    for i in range(a.n):
        for n in a.only.split(","):
            for b in builds if i % 2 == 0 else builds[::-1]:
                s = server(lab, ROUTES[n]["seed"], a.view, f"server-{b}-{n}-{i}")
                try:
                    for k in range(1 + a.again):
                        g = lab.game(f"{b.capitalize()}{len(lab.games)}", b, view=a.view, heap="3G").start().join(); mark = g.mark()
                        st = Stutter(lab, s, g, pair(a.hold), pair(a.every), not a.steady, a.probe)
                        try: f = fly(lab, s, g, ROUTES[n]["goal"], ROUTES[n]["start"], a.set)
                        finally: st.end()
                        r = f["rows"]; own = [("c" in r[j + 1][10] or "c" in r[j][10]) for j, _ in f["hurt"]]
                        # what he lost before he had wings open is the lab's
                        f["real"] = [(j, h, o) for (j, h), o in zip(f["hurt"], own) if any("f" in q[10] for q in r[max(0, j - 3):j + 1])]
                        tally.setdefault((b, n), []).append(f)
                        lab.say(f"FLIGHT {b} {n} {k}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['lost']} health lost in {len(f['hurt'])} hits, {f['late']} ticks over 250 ms")
                        for (j, h), o in zip(f["hurt"], own): lab.say(f"   HIT {b} tick {r[j][0]} of {r[j][0] - r[0][0]}: {h:.1f} lost, {'his own' if o else 'only the server'}, flags {r[j][10]} {r[j + 1][10]}, on the way " + " ".join(f"({q[3][0]:.1f} {q[3][1]:.1f} {q[3][2]:.1f} v {q[4][0]:.2f} {q[4][1]:.2f} {q[4][2]:.2f})" for q in r[max(0, j - 25):j + 3]) + "; said " + " | ".join(f"{t} {l[:110]}" for t, l in g.said(r[max(0, j - 60)][0]) if t <= r[min(len(r) - 1, j + 3)][0])[-1400:])
                        if a.probe: lag(lab, st, r)
                        g.stop()
                finally: s.stop()
    for (b, n), t in sorted(tally.items()):
        mid = lambda q: sorted(f[q] for f in t)[len(t) // 2]; hurt = [round(sum(h for _, h, _ in f["real"]), 1) for f in t if f["real"]]; hits = [o for f in t for _, _, o in f["real"]]
        lab.result(f"W5 {n} {b}", f"{n} while the server stutters", all(f["end"] == "LANDED" for f in t), f"{sum(f['end'] == 'LANDED' for f in t)} of {len(t)} landed, {len(hurt)} hurt {hurt}, hits {len(hits)}, his own {sum(hits)}, only the server {len(hits) - sum(hits)}, {sum(f['ticks'] for f in t)} ticks and {sum(f['rockets'] for f in t)} rockets in all, middle {mid('ticks')} ticks, {mid('rockets')} rockets", "all land")
