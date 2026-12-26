#!/usr/bin/env python3
"""run.py PART --new NAME.jar [--old NAME.jar] --src CHECKOUT --mc DIR --mod labtool.jar --out DIR [more, for the part itself]"""
import argparse, importlib, pathlib, signal, sys, traceback
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from lab import Lab
signal.signal(signal.SIGTERM, lambda *_: sys.exit(1)) # so that a run which is stopped takes its server and its games with it
a = argparse.ArgumentParser(allow_abbrev=False)
a.add_argument("part")
for o in ("new", "old", "src", "mc", "mod", "out", "control", "work"): a.add_argument("--" + o)
a, more = a.parse_known_args()
lab = Lab(a.out, a.mc, a.mod, {"new": a.new, "old": a.old}, a.work or "work")
lab.src = pathlib.Path(a.src).resolve() if a.src else None
lab.control = pathlib.Path(a.control).resolve() if a.control else None
bad = 0
try:
    importlib.import_module("parts." + a.part).run(lab, more)
except BaseException:
    bad = 1; traceback.print_exc()
    lab.trace(traceback.format_exc())
finally:
    try: lab.close()
    except Exception: traceback.print_exc()
if not lab.results and not bad and not lab.nothing_to_judge:
    bad = 1; lab.say("RESULT nothing flown MISS: this part ended without a single result")
elif bad and not lab.results: lab.say("RESULT nothing flown MISS: this part broke off before its first result")
print(f"=== {sum(r['ok'] is True for r in lab.results)} passed, {sum(r['ok'] is False for r in lab.results)} missed, {sum(r['ok'] is None for r in lab.results)} not judged")
sys.exit(bad)
