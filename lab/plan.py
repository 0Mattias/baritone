#!/usr/bin/env python3
"""Reads plan.txt and says what to build and what to run, for the workflow. A line of the plan:
    NAME | PART | new build [vs old build] | more for the part
A line that begins with & flies on the machine of the line before it, at the same time. Two parts with one game each fit on a machine, or one with four.
A build is a commit of this fork, or a name from builds.txt, which also says for which Minecraft it is."""
import json, pathlib, re, sys
from mc import VERSION, LOADERS, java
here = pathlib.Path(__file__).parent
known, versions, mods = {}, {}, {VERSION: "second"}
for l in (here / "builds.txt").read_text().split("\n"):
    if not l.strip() or l.startswith("#"): continue
    n, c, *w = l.split(); known[n] = c; v = versions[c] = w[0] if w and w[0] in LOADERS else VERSION; mods.setdefault(v, n)
    assert w[:1] == [v] or not (w and re.fullmatch(r"\d+(\.\d+)+", w[0])), f"{w[0]} isn't in mc.py"
runs, builds, names = [], set(), []
for l in (here / "plan.txt").read_text().split("\n"):
    if not l.strip() or l.startswith("#"): continue
    join = l.lstrip().startswith("&"); name, part, b, *more = [x.strip() for x in l.strip().lstrip("&").split("|")]
    new, _, old = b.partition(" vs ")
    new, old = known.get(new, new), known.get(old, old)
    for x in (new, old):
        if x: assert re.fullmatch("[0-9a-f]{40}", x), f"{x} is no full commit and not in builds.txt"; builds.add(x)
    v = versions.get(new, VERSION); assert not old or versions.get(old, VERSION) == v, f"{name}: two versions of Minecraft in one run"
    m = re.match(r"(.*)\*(\d+)$", name)
    for i in range(int(m[2]) if m else 1):
        one = {"name": f"{m[1]}-{i + 1}" if m else name, "part": part, "new": new, "old": old, "more": (more[0] if more else "").replace("{i}", str(i + 1))}; names.append(one["name"])
        if join and runs:
            assert runs[-1]["version"] == v, f"{name}: two versions of Minecraft on one machine"; runs[-1]["runs"].append(one)
        else: runs.append({"name": one["name"], "runs": [one], "version": v, "java": java(v)})
assert len(set(names)) == len(names), "two runs have one name"
# the lab's own mod is built in the source of one commit for that version
print("versions=" + json.dumps([{"version": v, "java": java(v), "from": known[mods[v]]} for v in sorted({r["version"] for r in runs})]))
print("builds=" + json.dumps([{"commit": b, "java": java(versions.get(b, VERSION))} for b in sorted(builds)])); print("runs=" + json.dumps(runs))
