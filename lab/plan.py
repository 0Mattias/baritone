#!/usr/bin/env python3
"""Reads plan.txt and says what to build and what to run, for the workflow. A line of the plan:
    NAME | PART | new build [vs old build] | more for the part
A build is a commit of this fork, or a name from builds.txt."""
import json, pathlib, re, sys
here = pathlib.Path(__file__).parent
known = dict(l.split()[:2] for l in (here / "builds.txt").read_text().split("\n") if l.strip() and not l.startswith("#"))
runs, builds = [], set()
for l in (here / "plan.txt").read_text().split("\n"):
    if not l.strip() or l.startswith("#"): continue
    name, part, b, *more = [x.strip() for x in l.split("|")]
    new, _, old = b.partition(" vs ")
    new, old = known.get(new, new), known.get(old, old)
    for x in (new, old):
        if x: assert re.fullmatch("[0-9a-f]{40}", x), f"{x} is no full commit and not in builds.txt"; builds.add(x)
    m = re.match(r"(.*)\*(\d+)$", name)
    for i in range(int(m[2]) if m else 1):
        runs.append({"name": f"{m[1]}-{i + 1}" if m else name, "part": part, "new": new, "old": old, "more": (more[0] if more else "").replace("{i}", str(i + 1)), "with": f"{new}*"})
assert len({r["name"] for r in runs}) == len(runs), "two runs have one name"
print("builds=" + json.dumps(sorted(builds))); print("runs=" + json.dumps(runs))
