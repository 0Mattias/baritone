#!/usr/bin/env python3
"""fly.py RUNS: flies what the plan put on this machine. One run speaks for itself, live. Several fly at the same time, each in a network of its own,
so that nobody's ports are in anybody's way, and are printed one after the other at the end."""
import json, os, pathlib, shutil, subprocess, sys, time
runs = json.loads(os.environ["RUNS"]); here = pathlib.Path.cwd()


def command(r, out, display):
    c = ["xvfb-run", "-n", str(display), "-s", "-screen 0 1280x720x24", sys.executable, "-u", "lab/run.py", r["part"], "--new", f"jars/{r['new']}.jar", *(["--old", f"jars/{r['old']}.jar"] if r["old"] else []),
         "--src", f"src-{r['new'][:8]}", "--mc", "mc", "--mod", "tools/labtool.jar", "--control", "tools/baritone-control", "--out", str(out), "--work", f"work-{r['name']}", *r["more"].split()]
    return c


def head(r): print(f"  PART: {r['part']}\n  NEW: {r['new']}\n  NAME: {r['name']}\n  MORE: {r['more']}", flush=True)


for new in {r["new"] for r in runs}:
    d = f"src-{new[:8]}"; subprocess.run(["git", "init", "-q", d], check=True); subprocess.run(["git", "-C", d, "fetch", "-q", "--depth", "1", f"https://github.com/{os.environ['GITHUB_REPOSITORY']}", new], check=True); subprocess.run(["git", "-C", d, "checkout", "-q", "FETCH_HEAD"], check=True)
    # a build without the swarm's work on foot has no test files of its own: they come from the second build
    if not pathlib.Path(d, "mac-test").exists():
        h = "helper"
        if not pathlib.Path(h).exists():
            subprocess.run(["git", "init", "-q", h], check=True); subprocess.run(["git", "-C", h, "fetch", "-q", "--depth", "1", f"https://github.com/{os.environ['GITHUB_REPOSITORY']}", "11d196ba6f38b3b157aba79a5f9638586fe9b9c7"], check=True); subprocess.run(["git", "-C", h, "checkout", "-q", "FETCH_HEAD"], check=True)
        for x in ("mac-test", "swarm/plans", "swarm/storm-pack"):
            if not pathlib.Path(d, x).exists(): shutil.copytree(pathlib.Path(h, x), pathlib.Path(d, x))
if len(runs) == 1: head(runs[0]); sys.exit(subprocess.run(command(runs[0], "out", 99)).returncode)
ps = []
for i, r in enumerate(runs):
    out = here / "out" / r["name"]; out.mkdir(parents=True); f = open(out / "said.txt", "wb"); keep = [f"{k}={os.environ[k]}" for k in ("PATH", "HOME", "JAVA_HOME") if k in os.environ]
    ps.append((r, out, subprocess.Popen(["sudo", "unshare", "-n", "sh", "-c", 'ip link set lo up && exec "$@"', "sh", "sudo", "-u", os.environ.get("USER", "runner"), "env", *keep, *command(r, out, 99 + i)], stdout=f, stderr=subprocess.STDOUT)))
bad = 0; left = list(ps)
while left:
    time.sleep(2)
    for q in list(left):
        if q[2].poll() is not None: left.remove(q); bad |= q[2].returncode != 0; print(f"{q[0]['name']} is through, exit code {q[2].returncode}", flush=True)
for r, out, p in ps: print(f"##### {r['name']}"); head(r); sys.stdout.flush(); sys.stdout.buffer.write((out / "said.txt").read_bytes()); sys.stdout.flush()
sys.exit(bad)
