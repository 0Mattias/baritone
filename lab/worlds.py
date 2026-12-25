#!/usr/bin/env python3
"""Several worlds side by side on one machine, each with its own server, game and brain. WORLDS says which, as in lab/plan.json"""
import json, os, pathlib, subprocess, sys, time
top = pathlib.Path.cwd(); all_ = []
for i, w in enumerate(json.loads(os.environ["WORLDS"])):
    d = top / f"w{w['slot']}"; d.mkdir(exist_ok=True)
    name = f"{w['kit']} run {os.environ['GITHUB_RUN_ID']}, seed {w['seed']}, bot {w['bot']}, lab {os.environ['GITHUB_SHA']}, {w['minutes']} minutes at {w['rate']}"
    env = dict(os.environ, LAB_N=str(i), LAB_PUSH=f"claude/survival-out-{w['slot']}", LAB_KIT=w["kit"], LAB_NAME=name)
    all_.append(subprocess.Popen([sys.executable, str(top / "lab/play.py"), str(top / "mc"), str(top / "dist/bot.jar"), str(top / "brain/target/release/baritone-brain"), str(w["seed"]), str(w["minutes"]), "out", str(w["rate"])], cwd=d, env=env))
    time.sleep(40)
sys.exit(max(p.wait() for p in all_))
