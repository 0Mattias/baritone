"""What the survival bot can do by itself, one trial at a time on flat ground: alive [--only fall_far,out_lava]. An older build only has the fights."""
import json, pathlib, subprocess, sys
from parts.skills import FLAT


def run(lab, more):
    lab.server(props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "difficulty": "normal", "view-distance": 10, "level-seed": 1}).start()
    g = lab.game("Bot1", view=10, settings={"swarmPlanner": "127.0.0.1:4747"}).start().join()
    lab.say("in: " + str(g.state()))
    trials = pathlib.Path(__file__).resolve().parents[1] / "alive_trials.py"
    p = subprocess.run([sys.executable, "-u", str(trials), str(lab.src / "swarm/skills.py"), lab.version, "lab", "--out", str(lab.out / "alive.txt"), *more], stdout=open(lab.out / "alive.log", "w"), stderr=subprocess.STDOUT)
    print((lab.out / "alive.log").read_text())
    lab.say(f"ended with {p.returncode}")
    f = lab.out / "alive.txt"
    if f.exists():
        for r in json.loads(f.read_text())["trials"]:
            each = [f"{'ok ' if e['ok'] else 'MISS'} {e['seconds']} s: {', '.join(map(str, e['notes']))[:300]}" for e in r["each"]]
            for line in each: lab.say(r["trial"] + " " + line)
            lab.result("alive " + r["trial"], r["what"], None if r["void"] else r["passed"], f"{r['good']} of {r['of']}", f"{r['need']} of {r['of']}", [e for e in each if e.startswith("MISS")])
