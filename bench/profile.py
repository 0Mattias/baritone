#!/usr/bin/env python3
"""Where the time and the memory of Baritone goes, from a JFR recording of an unoptimized build"""
import collections, re, subprocess, sys
f = sys.argv[1]
def events(kind):
    p = subprocess.Popen(["jfr", "print", "--stack-depth", "64", "--events", kind, f], stdout=subprocess.PIPE, text=True)
    e = None
    for line in p.stdout:
        if line.startswith("jdk."): e = {"stack": []}
        elif line.startswith("}"):
            if e: yield e
            e = None
        elif e is not None:
            s = line.strip()
            m = re.match(r"([\w.$<>]+)\(.*\)\s+line: (\d+)?", s)
            if m: e["stack"].append((m.group(1), m.group(2)))
            elif s.startswith("sampledThread"): e["thread"] = s.split('"')[1] if '"' in s else "?"
            elif s.startswith("eventThread"): e["thread"] = s.split('"')[1] if '"' in s else "?"
            elif s.startswith("startTime"): e["at"] = when(s)
            elif s.startswith("sumOfPauses") or s.startswith("duration"): e[s.split()[0]] = s.split("=")[1].strip()
            elif s.startswith("name"): e["name"] = s.split("=")[1].strip()
            elif s.startswith("weight"): 
                n, u = s.split("=")[1].split()[:2]; e["weight"] = float(n) * {"bytes": 1, "kB": 1e3, "MB": 1e6, "GB": 1e9}.get(u, 1)
            elif s.startswith("objectClass"): e["cls"] = s.split("=")[1].split()[0]
def when(s):
    m = re.search(r"(\d\d):(\d\d):(\d\d)[.,](\d+)", s); return int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]) + float("0." + m[4])
def short(m): return ".".join(m.split(".")[-2:])
def group(t): return re.sub(r"\d+", "N", t)
for kind in ("jdk.ExecutionSample", "jdk.ObjectAllocationSample"):
    self_, incl, line_, total, cls = collections.Counter(), collections.Counter(), collections.Counter(), collections.Counter(), collections.Counter()
    for e in events(kind):
        st = e["stack"]; w = e.get("weight", 1); t = group(e.get("thread", "?"))
        ours = [m for m, _ in st if m.startswith("baritone.") and "bench" not in m and "GameEventHandler" not in m and ".launch." not in m]
        total["all"] += w
        if not ours: continue
        total[t] += w
        self_[(t, short(st[0][0]), short(ours[0]))] += w
        for m in set(ours): incl[(t, short(m))] += w
        first = next((m, l) for m, l in st if m.startswith("baritone.") and m == ours[0])
        line_[(t, short(first[0]) + ":" + str(first[1]))] += w
        if "cls" in e: cls[(t, e["cls"], short(ours[0]))] += w
    print("##", kind, {k: round(v) for k, v in total.most_common(8)})
    for title, c, n in (("inclusive", incl, 70), ("self", self_, 45), ("line", line_, 35), ("class", cls, 30)):
        print("--", title)
        for k, v in c.most_common(n): print(f"{v:12.0f}  {k}")

if len(sys.argv) > 2:
    # what the game's thread was at in the ticks that took long
    import datetime
    slow = []
    for l in open(sys.argv[2]):
        if l.startswith("SLOWAT"):
            _, job, tick, took, at = l.split(); d = datetime.datetime.fromtimestamp(int(at) / 1e9)
            end = d.hour * 3600 + d.minute * 60 + d.second + d.microsecond / 1e6
            slow.append([int(took) / 1e6, job, tick, end - int(took) / 1e9, end, collections.Counter()])
    for e in events("jdk.ExecutionSample"):
        if e.get("thread") not in ("main", "Render thread"): continue
        for s in slow:
            if s[3] <= e["at"] <= s[4]:
                b = [m + ":" + str(l) for m, l in e["stack"] if m.startswith("baritone.") and "bench" not in m and "GameEventHandler" not in m]
                s[5][short(e["stack"][0][0]) + " < " + " < ".join(x.split(".", x.count(".") - 1)[-1] for x in b[:7])] += 1
    for e in events("jdk.GarbageCollection"):
        for s in slow:
            if s[3] <= e["at"] <= s[4]: s[5]["GC " + str(e.get("name")) + " " + str(e.get("sumOfPauses"))] += 1
    for s in sorted(slow, key=lambda s: -s[0])[:40]:
        print(f"SLOW {s[1]} {s[2]} {s[0]:.1f} ms"); [print("      ", n, k) for k, n in s[5].most_common(6)]
