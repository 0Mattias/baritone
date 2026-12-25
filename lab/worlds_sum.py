#!/usr/bin/env python3
"""worlds_sum.py LOG..: adds up the TRIP lines of parts/worlds.py over all machines, as WORLDS.md says"""
import collections, json, math, re, sys
T, S = {}, {}
for f in sys.argv[1:]:
    for l in open(f, errors="replace"):
        if m := re.search(r"TRIP (\{.*\})", l): d = json.loads(m[1]); d["trouble"] = "NOT FLOWN" if d.get("at", 0) is None else d["trouble"]; T[d["seed"], d["trip"], d["build"]] = d
        if m := re.search(r"\] (new|old) (\d+): STORY (\w+) (.*)", l): S[int(m[2]), m[3], m[1]] = m[4]
both = sorted({(s, t) for s, t, b in T if all((s, t, x) in T and T[s, t, x]["trouble"] != "NOT FLOWN" for x in ("new", "old"))})
print(f"{len({s for s, _ in both})} worlds, {len(both)} trips flown by both builds")
trips = list(dict.fromkeys(t for _, t in sorted(both, key=lambda q: q[1])))
for b in ("new", "old"):
    c = collections.Counter(T[s, t, b]["trouble"] for s, t in both); print(f"{b}: trouble on {sum(v for k, v in c.items() if k != 'fine')} of {len(both)}: " + ", ".join(f"{k} {v}" for k, v in c.most_common() if k != "fine"))
    for t in trips: r = [T[s, u, b] for s, u in both if u == t]; print(f"   {t:<7} {sum(d['trouble'] == 'fine' for d in r)} of {len(r)} fine; " + ", ".join(f"{k} {v}" for k, v in collections.Counter(d["trouble"] for d in r).most_common() if k != "fine") + f"; {sum(d.get('dug', 0) for d in r)} blocks broken, {sum(d.get('lost', 0) for d in r):.0f} health lost, middle time {sorted(d.get('seconds', 0) for d in r)[len(r) // 2]} s")
w = sum(T[s, t, "new"]["trouble"] == "fine" != T[s, t, "old"]["trouble"] for s, t in both); l = sum(T[s, t, "old"]["trouble"] == "fine" != T[s, t, "new"]["trouble"] for s, t in both); n = w + l
print(f"only the old build had trouble on {w} trips, only the new one on {l}; sign test p = {min(1, 2 * sum(math.comb(n, k) for k in range(min(w, l) + 1)) / 2 ** n):.3f}" if n else "no difference")
R = ["DIED", "HURT", "CRASH", "CIRCLES", "STUCK", "WRONG", "GAVE UP", "LATE"]
for (s, t, b), d in sorted(T.items(), key=lambda q: (R.index(q[1]["trouble"]) if q[1]["trouble"] in R else 9, q[0])):
    if b == "new" and d["trouble"] in R: o = T.get((s, t, "old"), {}); print(f"\n{d['trouble']} {s} {t} ({d['biome']}), the old build: {o.get('trouble')}; {json.dumps({k: v for k, v in d.items() if k in ('seconds', 'lost', 'dug', 'at', 'wrong', 'right', 'got')})}\n    {S.get((s, t, b), '')[:1500]}")
