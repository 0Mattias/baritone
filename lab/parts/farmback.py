"""Is it the check itself that makes #farm leave crops? A field of a few crops that is ripe again in the tick in which the last one is broken, as in the first rounds of the speed task's benchmark: farmback [--rounds N]"""
import argparse, re, time
from batch import Batch


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--rounds", type=int, default=30); a = a.parse_args(more)
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        lab.say(f"=== {build} ==="); b = Batch(lab, build, **{"enable-command-block": "true"}); x, y, z = 20, -60, 6420; b.clean(); n = 4; field = f"{x} {y} {z} {x + n - 1} {y} {z}"
        b.c("forceload add 0 6400 47 6447", "tp @p 18.5 -60 6418.5", "(4 s)", f"fill 8 {y - 1} 6408 36 {y - 1} 6436 stone", f"fill 8 {y} 6408 36 {y + 3} 6436 air", f"fill {x} {y - 1} {z} {x + n - 1} {y - 1} {z} farmland[moisture=7]", f"fill {field} wheat[age=7]", "scoreboard objectives add f dummy", "scoreboard players set times f 0", "scoreboard players set n f 1",
            f"setblock 30 {y - 1} 6430 repeating_command_block[facing=east]{{auto:1b,Command:\"execute store result score n f run clone {field} 20 {y} 6432 filtered minecraft:wheat[age=7]\"}}",
            f"setblock 31 {y - 1} 6430 chain_command_block[facing=east]{{auto:1b,Command:\"execute if score n f matches 0 run scoreboard players add times f 1\"}}", f"setblock 32 {y - 1} 6430 chain_command_block[facing=east]{{auto:1b,Command:\"execute if score n f matches 0 run fill {field} wheat[age=7]\"}}")
        times = lambda: int(m[1]) if (m := re.search(r"has (-?\d+)", b.c("scoreboard players get times f"))) else -1
        stuck = 0
        for r in range(a.rounds):
            had = times(); b.c("clear @p", "kill @e[type=item]", f"tp @p 18.5 {y} 6418.5", "give @p wheat_seeds 64", "(1 s)"); b.mark(); b.t("#farm 14"); end = time.monotonic() + 20
            while time.monotonic() < end and times() == had: time.sleep(.02)
            ok = times() > had; b.t("#stop"); cells = b.g.dump(x, y, z, x + n - 1, y, z)
            if not ok: stuck += 1; lab.say(f"  round {r}: stands at {[round(c, 1) for c in b.g.state()['pos']]}, field {[re.sub('.*age=', '', c) for c in cells.values()]}, says {b.chat()[-3:]}")
        b.check("farmback", __doc__.split(":")[0], True, f"{stuck} of {a.rounds} rounds never ended", "")
        for g in lab.games: g.stop()
