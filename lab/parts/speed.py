"""Part I: SPEED-TEST.md 2, 3 and 4. new against old. 5 is 'flights routes --only H1,H7,N1 --n 3 --vs --view 20'. 1 (a single-player world) isn't here."""
import re, subprocess, time
from batch import Batch


def record(b, seconds, name, during=None):
    pid, f = b.g.p.pid, b.lab.out / f"{name}.jfr"
    subprocess.run(["jcmd", str(pid), "JFR.start", "name=lab", "settings=profile", f"filename={f}"], capture_output=True, check=True); r = during() if during else None; time.sleep(seconds)
    subprocess.run(["jcmd", str(pid), "JFR.stop", "name=lab"], capture_output=True, check=True); return f, r


def samples(f):
    """Samples of the game's thread with a line of Baritone in them, and all of its samples"""
    said = subprocess.run(["jfr", "print", "--stack-depth", "64", "--events", "jdk.ExecutionSample", str(f)], capture_output=True, text=True).stdout.split("jdk.ExecutionSample {")
    own = [s for s in said if 'sampledThread = "Render thread"' in s]; return sum(bool(re.search(r"^\s*baritone\.", s, re.M)) for s in own), len(own)


def play(lab, build):
    b = Batch(lab, build, view=20, **{"view-distance": 20}); r = {"idle": [], "goto": []}; b.c("forceload add 0 29500 420 29504", "(2 s)", *(f"fill {10 + 20 * i} -60 29490 {20 + 20 * i} {-58 + i % 3} 29515 stone" for i in range(20)), "tp @p 0.5 -60 29502.5 -90 0"); time.sleep(120)
    for i in range(2): b.t("#stop"); f, _ = record(b, 60, f"{build}-idle-{i}"); r["idle"].append(samples(f)[0])
    for i in range(2):
        b.walk(); b.c("tp @p 0.5 -60 29502.5 -90 0", "(3 s)"); f, _ = record(b, 60, f"{build}-goto-{i}", lambda: b.t("#goto 415 -60 29502")); there = b.near(415, -60, 29502, 90); r["goto"].append((samples(f)[0], bool(there)))
    b.g.stop(); b.g.start().join(); b.clean(); f, _ = record(b, 10, f"{build}-mine", lambda: b.g.by_hand("#mine diamond_ore"))
    said = subprocess.run(["jfr", "print", "--stack-depth", "64", str(f)], capture_output=True, text=True).stdout; threads = set()
    for e in re.split(r"\n(?=jdk\.)", said):
        if "ServerLevelStub.load" in e: threads.update(re.findall(r'(?:sampledThread|eventThread) = "([^"]+)"', e))
    r["loot"] = sorted(threads); b.t("#stop"); b.g.stop(); b.s.stop(); lab.say(f"{build}: {r}"); return r


def run(lab, more):
    n, o = play(lab, "new"), play(lab, "old"); half = lambda a, b: sum(a) <= sum(b) / 2
    lab.result("I2", "Samples while standing still for a minute", half(n["idle"], o["idle"]), f"{n['idle']} against {o['idle']}", "at most half")
    lab.result("I3", "Samples during #goto over 400 blocks", half([x for x, _ in n["goto"]], [x for x, _ in o["goto"]]) and all(t for _, t in n["goto"]), f"{n['goto']} against {o['goto']}", "at most half, and gets there")
    lab.result("I4", "Loot tables are read off the game's thread", None if not n["loot"] and not o["loot"] else "Render thread" not in n["loot"], f"new on {n['loot']}, old on {o['loot']}", "new only on Baritone's threads, old on the game's")
