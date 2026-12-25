#!/usr/bin/env python3
"""run.py PART --new NAME.jar [--old NAME.jar] --src CHECKOUT --mc DIR --mod labtool.jar --out DIR [more, for the part itself]"""
import argparse, importlib, pathlib, sys, traceback
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from lab import Lab
a = argparse.ArgumentParser(allow_abbrev=False)
a.add_argument("part")
for o in ("new", "old", "src", "mc", "mod", "out", "control", "work"): a.add_argument("--" + o)
a, more = a.parse_known_args()
<<<<<<< HEAD
lab = Lab(a.out, a.mc, a.mod, {"new": a.new, "old": a.old}, "work-" + pathlib.Path(a.out).name)  # two runs on a machine must not share a world
=======
lab = Lab(a.out, a.mc, a.mod, {"new": a.new, "old": a.old}, a.work or "work")
>>>>>>> origin/claude/flight-lab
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
print(f"=== {sum(r['ok'] is True for r in lab.results)} passed, {sum(r['ok'] is False for r in lab.results)} missed, {sum(r['ok'] is None for r in lab.results)} not judged")
sys.exit(bad)
