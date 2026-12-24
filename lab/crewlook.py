#!/usr/bin/env python3
"""What came of crews, side by side: crewlook.py RUN... (each a folder as push-crew.sh makes it)"""
import collections, lzma, pathlib, re, sys
def read(p):
    p = pathlib.Path(p)
    if p.exists(): return p.read_text(errors="replace")
    x = pathlib.Path(str(p) + ".xz"); return lzma.open(x, "rt", errors="replace").read() if x.exists() else ""
def sec(c): h, m, s = map(int, c.split(":")); return h * 3600 + m * 60 + s
def mmss(t): return f"{t // 60}:{t % 60:02d}"
for run in map(pathlib.Path, sys.argv[1:]):
    print("=" * 100); print(read(run / "name").strip())
    story = read(run / "story.log")
    print("  first: " + ", ".join(f"{m[2]} {mmss(sec(m[1]))} {m[3][-1]}" for m in re.finditer(r"\] (\S+) FIRST (.*) by (\S+)", story)))
    print("  built: " + ", ".join(f"{m[3]} {mmss(sec(m[1]))} {m[2][-1]}" for m in re.finditer(r"\] (\S+) (\S+) has put down a (chest|portal)", story)))
    log = read(run / "server.log")
    dead = [(m[1], m[2], m[3]) for m in re.finditer(r"\[(\d+:\d+:\d+)\] \[Server thread/INFO\]: (Bot\d) (was .*|died.*|fell .*|drowned.*|burned.*|tried .*|hit .*|blew .*|suffocated.*|starved.*|walked .*|went .*|froze.*|discovered.*|experienced.*)", log)]
    m = re.findall(r"on=(\d+) load=([\d.]+).*?free=(\d+)M.*?Average time per tick: ([\d.]+)ms", read(run / "machine.tsv"))
    if m: print(f"  machine: load {m[-1][1]}, {m[-1][2]} MB free, server tick {m[-1][3]} ms, on: {collections.Counter(x[0] for x in m).most_common(3)}")
    for bot in sorted(run.glob("Bot*")):
        s = read(bot / "story.log"); trace = [l.split("\t") for l in read(bot / "trace.tsv").splitlines()]; trace = [f for f in trace if len(f) > 13]
        if not trace: print(f"  {bot.name}: nothing"); continue
        wall = [t for f in (trace[0], trace[-1]) for t in [sec(f[1].strip("[]"))]]
        game = int(trace[-1][0]) - int(trace[0][0]); real = (wall[1] - wall[0]) % 86400
        t = int(trace[-1][0]); where = collections.Counter("under ground" if f[2] == "Overworld" and float(f[6]) > 4 else f[2] for f in trace)
        print(f"  {bot.name}: {mmss(t)} played at {20 * game / max(1, real):.0f} ticks a second, deaths {len([d for d in dead if d[1] == bot.name])}, at {trace[-1][2]} {trace[-1][3]} {trace[-1][5]} -{trace[-1][6]}, hp {trace[-1][7]}, armour {trace[-1][9]}, " + ", ".join(f"{k} {mmss(v)}" for k, v in where.most_common()))
        print("      marks: " + ", ".join(f"{m[2]} {mmss(sec(m[1]))}" for m in re.finditer(r"\] (\S+) MARK (.*?) at ", s)))
        for d in dead:
            if d[1] == bot.name: print(f"      died {d[0]}: {d[2]}")
        print("      orders: " + ", ".join(f"{k} {v}" for k, v in collections.Counter(f[12] for f in trace).most_common(12)))
        stuck = collections.Counter(f"{m[1]} {m[2]}: {m[3]}" for m in re.finditer(r"STUCK (\w+) (\w+)[^,]*, (.*)", s))
        print("      stuck: " + ", ".join(f"{k} x{v}" for k, v in stuck.most_common(8)))
        still = re.findall(r"\] (\S+) STILL for (\d+) s: (.*)", s)
        if still: print("      still: " + "; ".join(f"{a} {b}s {c[:70]}" for a, b, c in still[-5:]))
        fault = collections.Counter(re.findall(r"FAULT (.*)", s))
        if fault: print("      faults:", fault.most_common(3))
        bags = re.findall(r"\] (\S+) BAG (.*)", s)
        if bags: print("      bag", bags[-1][0], bags[-1][1][:420])
