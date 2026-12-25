#!/usr/bin/env python3
"""table.py LOG...: medians of the runs in job logs (lines JOB / FIXED / SAVE after a RESULT line), one column a build, with the lowest and highest"""
import collections, re, statistics as st, sys
data = collections.defaultdict(lambda: collections.defaultdict(list)); builds = []; hashes = collections.defaultdict(lambda: collections.defaultdict(set)); results = collections.defaultdict(lambda: collections.defaultdict(list))
for f in sys.argv[1:]:
    b = None
    for line in open(f, errors="replace"):
        line = line.strip()
        m = re.search(r"=== RESULT (\S+)", line)
        if m and "echo" not in line:
            b = m.group(1); 
            if b not in builds: builds.append(b)
        if not b: continue
        m = re.match(r"(JOB|FIXED|SAVE|NODES|PACKED) ?(\S*) (.*)", line)
        if not m: continue
        kind, name, rest = m.groups()
        if kind == "SAVE": name, rest = "save", name
        if kind == "PACKED": hashes["packed"][b].add(name); continue
        kv = dict(x.split("=", 1) for x in rest.split() if "=" in x)
        for k, v in kv.items():
            if k == "hash": hashes[name][b].add(v)
            elif k == "result": results[name][b].append(v)
            else:
                try: data[(name, k)][b].append(float(v.split(",")[0]))
                except ValueError: pass
want = ["ticks", "frame_us", "frame_p99", "frame_max", "frame_KB", "card_us", "vertices", "seconds", "main_us_per_tick", "p99_us", "max_us", "main_KB_per_tick", "bg_cpu_ms", "bg_MB", "pool_cpu_ms", "pool_MB", "whole_p99_us", "whole_max_us", "gc_ms", "median_ms", "sum_of_best_ms", "first_ms", "MB", "ms", "nodes"]
print(f"{'':34}" + "".join(f"{b:>30}" for b in builds))
for (name, k), per in data.items():
    if k not in want: continue
    print(f"{name + ' ' + k:34}" + "".join(f"{st.median(per[b]):>12.1f} ({min(per[b]):.0f}-{max(per[b]):.0f})".rjust(30) if per.get(b) else " " * 30 for b in builds))
for n, per in hashes.items(): print("HASH", n, {b: sorted(v) for b, v in per.items()})
for n, per in results.items(): print("RESULT", n, dict(per))
