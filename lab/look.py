#!/usr/bin/env python3
"""What came of some runs, side by side: look.py RUN... (each a folder with story.log, trace.tsv, hurt.tsv and server.log)"""
import collections, lzma, pathlib, re, sys
WHERE = ["day, on top", "night, on top", "under ground", "Nether", "End"]
def read(p):
    p = pathlib.Path(p)
    if p.exists(): return p.read_text(errors="replace")
    x = pathlib.Path(str(p) + ".xz"); return lzma.open(x, "rt", errors="replace").read() if x.exists() else ""
def where(dim, deep, day):
    if dim != "Overworld": return dim
    return "under ground" if deep > 4 else "night, on top" if 650 < day < 1150 else "day, on top"
spent, came, kinds, hurt, deaths, marks, stuck, still = (collections.Counter(), collections.Counter(), collections.defaultdict(collections.Counter), collections.defaultdict(collections.Counter), collections.Counter(), collections.defaultdict(list), collections.Counter(), collections.Counter())
total = 0
for run in sys.argv[1:]:
    seen, last = set(), None
    for line in read(f"{run}/trace.tsv").splitlines():
        f = line.split("\t")
        if len(f) < 14: continue
        w = where(f[2], float(f[6]), float(f[10])); spent[w] += 1; last = f
        for m in f[13].split():
            g = re.match(r"(\w+)#(\d+)!(\d+)", m)
            if g and int(g[3]) <= 16 and g[2] not in seen: seen.add(g[2]); came[w] += 1; kinds[w][g[1]] += 1
        order = f[12]; still[order] += 1
    total += float(last[0]) if last else 0
    for line in read(f"{run}/hurt.tsv").splitlines():
        f = line.split("\t")
        if len(f) < 8: continue
        near = re.findall(r"(\w+)([!:])(\d+)", f[7]); fell = float(f[6])
        who = "fall" if fell < -9 else "fire" if "burns" in f[7] or "lava" in f[7] else "no air" if "no air" in f[7] else "hunger" if "starving" in f[7] else \
            next((k for k, a, d in near if k == "creeper" and int(d) <= 7 and float(f[1]) > 5), None) or next((k for k, a, d in near if a == "!" and int(d) <= (4 if k not in ("skeleton", "blaze", "ghast", "stray", "bogged", "shulker", "piglin") else 24)), None) or "not clear"
        hurt[f[3]][who] += float(f[1])
    for line in read(f"{run}/server.log").splitlines():
        g = re.search(r"INFO\]: Bot (was .*|died.*|fell .*|drowned.*|burned.*|tried .*|hit .*|blew .*|suffocated.*|starved.*|walked .*|went .*|froze.*|discovered.*|experienced.*)", line)
        if g: deaths[re.sub(r" using .*", "", g[1])] += 1
    for line in read(f"{run}/story.log").splitlines():
        g = re.search(r"\] (\d+):(\d+):(\d+) MARK (.*) at ", line)
        if g: marks[g[4]].append(int(g[1]) * 3600 + int(g[2]) * 60 + int(g[3]))
        g = re.search(r"STUCK (\w+) (\w+)[^,]*, (.*)", line)
        if g: stuck[" ".join(g.groups())] += 1
n = len(sys.argv) - 1
print(f"{n} worlds, {total / 3600:.1f} hours of play, {sum(deaths.values())} deaths, one every {total / 60 / max(1, sum(deaths.values())):.0f} minutes")
print("\nGot there, how many worlds, and when (minutes):")
for m, t in sorted(marks.items(), key=lambda x: (-len(x[1]), sorted(x[1])[len(x[1]) // 2])): print(f"  {m:16} {len(t)} of {n}   " + " ".join(f"{x / 60:.0f}" for x in sorted(t)))
print("\nMobs that went for it within 16 blocks, one every so many seconds:")
for w in WHERE:
    if spent[w]: print(f"  {w:14} {spent[w] / 60:6.0f} min   {came[w]:4}   " + (f"{spent[w] / came[w]:5.0f} s   " if came[w] else "    -     ") + ", ".join(f"{k} {c}" for k, c in kinds[w].most_common(7)))
print("\nHealth lost, by what was probably behind it:")
for d, c in hurt.items(): print(f"  {d:10} " + ", ".join(f"{k} {v:.0f}" for k, v in c.most_common(9)))
print("\nDeaths: " + ", ".join(f"{k} {v}" for k, v in deaths.most_common()))
print("Stuck: " + ", ".join(f"{k} {v}" for k, v in stuck.most_common(14)))
print("Seconds on each order: " + ", ".join(f"{k} {v}" for k, v in still.most_common(16)))
