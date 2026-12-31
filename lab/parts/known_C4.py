"""town [--n 3] [--first 100] [--bots 8] [--way also,crews] [--limit 420]: several houses at once for one crowd, with "also build" or with a crew named for each
Without town: the houses of known_G3 with a line for each bot, second by second: known_C4 [what known_G3 takes]
b builds, w walks, f fetches or puts away, . has no part. Under it how many blocks are to go, or what the controller says instead"""
import argparse, math, re, time
from swarm import *
from parts import known_G3
from parts.known_G3 import Yard, brief, items


SHORT = {"building": "b", "walking": "w", "standing still": ".", "fetching supplies": "f", "putting things away": "p"}


def tracks(lines, names):
    """The lines that `who` gave, one letter for each time it was asked"""
    rows, says, row, k = {n: "" for n in names}, [], {}, 0
    for l in lines:
        m = re.match(r"(Runner|Bot\d+)\s+(.*?)\s+at\s+-?\d+\s+-?\d+\s+-?\d+", l)
        if m: row[m[1]] = SHORT.get(m[2], "?"); continue
        j = re.match(r"job \d+\s+.*?: (.*)", l)
        if j and row:
            for n in names: rows[n] += row.get(n, " ")
            t = re.sub(r" blocks to go$", "", j[1]); (not says or says[-1][1] != t) and says.append((k, t)); k += 1; row = {}
    return rows, says


def town(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--n", type=int, default=3); a.add_argument("--first", type=int, default=100); a.add_argument("--bots", type=int, default=8); a.add_argument("--way", default="also,crews"); a.add_argument("--rounds", type=int, default=2); a.add_argument("--limit", type=int, default=420); a = a.parse_args(more); a.small = True
    y = Yard(lab, a); s = y.s; names = y.names; sums = {}
    for k in range(a.rounds):
        plans = [y.plan("house", a.first + k * a.n + i) for i in range(a.n)]
        for way in a.way.split(","):
            y.spot += 1; z = 60 * y.spot; at = [40 + 26 * i for i in range(a.n)]; far = (at[0] - 8, 60, z - 8, at[-1] + 24, G + 18, z + 24)
            s(f"forceload add {far[0] - 2} {far[2] - 2} {far[3] + 2} {far[5] + 2}", "(2 s)", f"fill {far[0]} 62 {far[2]} {far[3]} 63 {far[5]} polished_andesite", *(f"tp {n} {at[0] - 5}.5 {G} {z + 1.5 * i + .5:.1f} -90 0" for i, n in enumerate(names)), "(3 s)", "kill @e[type=item]")
            need = {}
            for _, want, _ in plans:
                for q, v in items(want).items(): need[q] = need.get(q, 0) + v
            things = ["diamond_pickaxe", "diamond_axe", "diamond_shovel", "dirt 32"]
            for q, v in need.items():
                v = math.ceil(v * .6) + 8
                while v > 0: things.append(f"{q} {min(v, 64)}"); v -= 64
            for n in names: s(f"clear {n}", f"effect give {n} instant_health 1 10 true", *(f"item replace entity {n} {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {t}" for i, t in enumerate(things[:36])))
            before = y.gs[0].dump(*far); p = control(lab, s, None, "--plans", y.plans); p.type(f"wait bots {a.bots} 60"); p.wait(f"{a.bots}|bots", 40); time.sleep(3)
            for i, (name, _, _) in enumerate(plans): who = "all" if way == "also" else ",".join(names[i::a.n]); p.type(f"{'also ' if way == 'also' and i else ''}build {name}.schem {at[i]} {G} {z} {who}")
            t = time.monotonic(); ends = {}; time.sleep(3)
            while time.monotonic() - t < a.limit:
                m = len(p.lines); p.type("who"); p.wait(rf"^{names[-1]}\s", 3, m); time.sleep(.05); going = [l for l in p.lines[m:] if re.match(r"job \d", l)]
                for name, _, _ in plans:
                    if name not in ends and p.lines[m:] and not any(f"{name}.schem" in l for l in going): ends[name] = round(time.monotonic() - t)
                if len(ends) == a.n or p.p.poll() is not None: break
                time.sleep(.8)
            secs = time.monotonic() - t; rows, _ = tracks(p.lines, names); looks = max(map(len, rows.values()), default=0) or 1; none = sum(v.count(".") for v in rows.values()) * secs / looks; said = [l for l in p.lines if re.search(r"Job \d+: ", l)]
            p.type("stop now"); time.sleep(1.5); p.type("quit now"); p.end(15); time.sleep(.5); now = y.gs[0].dump(*far); wrong, inside = [], set()
            for i, (name, want, (w, h, l)) in enumerate(plans):
                for c in ((at[i] + dx, G + dy, z + dz) for dx in range(w) for dy in range(h) for dz in range(l)):
                    inside.add(c); b, o = now.get(c, "air"), want.get((c[0] - at[i], c[1] - G, c[2] - z), "air")
                    if b != o: wrong.append(f"{name} {c[0] - at[i]},{c[1] - G},{c[2] - z} {brief(b)} for {brief(o)}")
            other = [f"{c[0]},{c[1] - G},{c[2] - z} {brief(now[c])}" for c in now if c not in inside and now[c] != before.get(c)]
            q = sums.setdefault(way, []); q.append((not wrong and not other, secs, none)); lab.say(f"  {way} {[n for n, _, _ in plans]}: {'WHOLE' if q[-1][0] else 'NOT WHOLE'} in {secs:.0f} s, each after {ends}, no part {none:.0f} of {secs * a.bots:.0f} bot-seconds, wrong {len(wrong)} {wrong[:4]}, beside them {len(other)} {other[:4]}, says {said[-a.n:]}\n" + "\n".join(f"      {n:<7}{v}" for n, v in rows.items()))
    for way, q in sums.items(): lab.result(f"C4 town {way}", f"{a.bots} bots, {a.n} houses", all(v[0] for v in q), f"{sum(v[0] for v in q)} of {len(q)} whole, {sum(v[1] for v in q):.0f} s together, no part {sum(v[2] for v in q):.0f} bot-seconds", "all whole")


def run(lab, more):
    if more[:1] == ["town"]: return town(lab, more[1:])
    held = []; real = known_G3.control
    def control(*a, **k): p = real(*a, **k); held.append(p); return p
    known_G3.control = control; build = known_G3.Yard.build
    def shown(self, kind, seed, crew):
        r = build(self, kind, seed, crew); rows, says = tracks(held[-1].lines, self.names[:crew]); n = max(map(len, rows.values()), default=0) or 1
        r["none"] = sum(v.count(".") for v in rows.values()) * r["secs"] / n; r["of"] = r["secs"] * crew
        lab.say(f"  {kind} {seed}: no part {r['none']:.0f} of {r['of']:.0f} bot-seconds, {n} looks in {r['secs']:.0f} s\n" + "\n".join(f"      {b:<7}{v}" for b, v in rows.items()) + "\n      " + "; ".join(f"{a} {b}" for a, b in says)[:1500])
        return r
    known_G3.Yard.build = shown
    known_G3.run(lab, more)
