"""Part E: MOVES-TEST.md 1 to 3: moves search|escort|swap [--runs N]"""
import argparse
from swarm import *

F, L = G + 60, G + 50


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("what"); a.add_argument("--runs", type=int, default=3); a.add_argument("--view", type=int, default=20); a = a.parse_args(more)
    exe = build_run(lab) / "swarm-go"; s = flat(lab, a.view); gs = lab.gs = games(lab, s, view=a.view, settings={"allowInventory": "true", "swarmMoves": "true", "swarmSoar": "true"})
    x, z, ok, notes = 0, 0, 0, []
    for i in range(1 if a.what == "swap" else a.runs):
        refill(s); home(s, 0, G, 0)
        if a.what == "search":
            sx, sz = [(1, 1), (-1, 1), (1, -1)][i % 3]
            p = Program(lab, s, exe, "search", "--runner", "Runner", "--area", "0,0,1000", "--seconds", 240, "--floor", L, "--roof", 320, "--fly", f"Runner={700 * sx},{F},{700 * sz}/{900 * sx},{F},{600 * sz}/{700 * sx},{F},{500 * sz}", "--out", f"search-{i + 1}.jsonl"); p.end(600)
        elif a.what == "escort":
            s("effect give @a resistance infinite 2 true"); p = Program(lab, s, exe, "escort", "--bots", 2, "--player", "Bot3", "--attack", "Runner", "--after", 30, "--seconds", 120, "--floor", L, "--roof", 320, "--fly", f"Bot3=0,{F},0/3000,{F},0", "--out", f"escort-{i + 1}.jsonl"); p.end(500)
        else:
            s("setblock 4 64 6 chest[type=left,facing=north]", "setblock 5 64 6 chest[type=right,facing=north]", *(f"item replace block 4 64 6 container.{k} with firework_rocket 64" for k in range(27)), *(f"item replace block 5 64 6 container.{k} with elytra" for k in range(10)))
            for n in NAMES[1:]: s(f"clear {n}", f"item replace entity {n} armor.chest with elytra", *(f"item replace entity {n} hotbar.{k} with firework_rocket 64" for k in range(3)))
            p = Program(lab, s, exe, "escort", "--bots", 3, "--duty", 2, "--supplies", f"4,{G},6", "--rockets", 192, "--wing", 380, "--player", "Runner", "--seconds", 900, "--floor", L, "--roof", 320, "--fly", f"Runner=600,{F},0/500,{F},100/400,{F},0/500,{F},-100", "--out", "swap-1.jsonl")
            time.sleep(600); refill(s, ["Runner"]); p.end(700)
        print("\n".join(p.lines[-60:])); time.sleep(25)
        dead = [g.name for g in gs if any("d" in r[10] for r in g.ticks())]; notes.append(" / ".join(p.lines[-6:])[:700] + (f"; died: {dead}" if dead else ""))
    # swarm-go says itself what came of it; the marks are held against its words by hand
    lab.result("E " + a.what, MARKS[a.what][0], None, "see what swarm-go said", MARKS[a.what][1], notes)


MARKS = {"search": ("Search", "found in 2 of 3, nobody dies"), "escort": ("Escort", "the attacker is hit within 20 s of the first blow in every run, no bot hits the player or dies; in 2 of 3 two bots beside the player for 80% of the seconds"), "swap": ("Swap", "two beside the player for 90% of the seconds, bots come back full at least twice")}
