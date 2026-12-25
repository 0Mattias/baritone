#!/usr/bin/env python3
"""Bots that each live alone in a world of their own, next to each other on one machine: apart.py MC JAR BRAIN SEED,SEED,... MINUTES OUT RATE
So one bot has the same machine under it as one of a crew. World K goes to the branch LAB_PUSH followed by K."""
import os, pathlib, subprocess, sys, time
here = pathlib.Path(__file__).resolve().parent
mc, jar, brain = (str(pathlib.Path(p).resolve()) for p in sys.argv[1:4]); out = pathlib.Path(sys.argv[6]).resolve()
all_ = []
for k, seed in enumerate(sys.argv[4].split(","), 1):
    d = pathlib.Path(f"apart{k}").resolve(); d.mkdir(exist_ok=True)
    env = dict(os.environ, LAB_SHIFT=str(100 * k), LAB_SERVER="1300M", LAB_HEAP="2100M", LAB_NAME=os.environ.get("LAB_NAME", "") + f", world {seed}")
    if env.get("LAB_PUSH"): env["LAB_PUSH"] += str(k)
    all_.append(subprocess.Popen(["python3", "-u", str(here / "crew.py"), mc, jar, brain, "1", seed, sys.argv[5], str(out / f"world{k}"), sys.argv[7]], cwd=d, env=env)); time.sleep(20)
sys.exit(max(p.wait() for p in all_))
