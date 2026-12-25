"""Part E: MOVES-TEST.md: moves search|escort|swap|pack [--runs N] [--first K] [--minutes M]. Judged by the list's own marks"""
import argparse, math, re
from swarm import *

F, L = G + 60, G + 50
FLY = ["--floor", L, "--roof", 320]


def after(lines, pattern): return [(m[1], float(m[2])) for l in lines if (m := re.search(pattern + r" after (\d+) s", l))]


def flight(g, mark):
    """What the recording says since the mark: deaths, health lost, and each time that it came down (tick, place, ticks until it flew again)"""
    rows = [r for r in g.ticks() if r[0] >= mark]; downs = []; dead = [(r[0], tuple(round(c) for c in r[3])) for a, r in zip(rows, rows[1:]) if "d" in r[10] and "d" not in a[10]]
    for i in range(1, len(rows)):
        if "f" in rows[i - 1][10] and "f" not in rows[i][10]: downs.append([rows[i][0], tuple(round(c) for c in rows[i][3]), None])
        if "f" not in rows[i - 1][10] and "f" in rows[i][10] and downs and downs[-1][2] is None: downs[-1][2] = rows[i][0] - downs[-1][0]
    hurt = [(b[0], round(a[7] - b[7], 1), tuple(round(c) for c in b[3])) for a, b in zip(rows, rows[1:]) if b[7] < a[7] - .01]
    return {"dead": dead, "hurt": hurt, "downs": downs, "rockets": [rows[0][11], rows[-1][11]] if rows else None, "wing": [rows[0][12], rows[-1][12]] if rows else None, "t0": rows[0][0] if rows else 0}


def close_look(gs, marks, seconds=30):
    """After each round of blows on the player: where the others were, every fourth tick, ahead / to the right / above, in blocks, seen from the player and the way it flies. * is a blow taken"""
    by = {g.name: {r[1]: r for r in g.ticks() if r[0] >= marks[g.name]} for g in gs}; w = by["Bot3"]; times = sorted(w); hit = {n: {b for a, b in zip(sorted(x), sorted(x)[1:]) if x[b][7] < x[a][7] - .01} for n, x in by.items()}
    out, end = [], -1
    for t in times:
        if t not in hit["Bot3"] and t > end: continue
        if t in hit["Bot3"]:
            if t > end: out.append(f"-- blows from {t}"); 
            end = t + 80
        if t % 4 and not any(t in h for h in hit.values()): continue
        v = w[t][4]; h = math.hypot(v[0], v[2]) or 1; f = (v[0] / h, v[2] / h); row = f"{t}{'*' if t in hit['Bot3'] else ' '} v {math.sqrt(sum(c * c for c in v)):.2f}"
        for n in ("Runner", "Bot1", "Bot2"):
            r = by[n].get(t) or by[n].get(t - 1) or by[n].get(t + 1)
            if r: d = [a - b for a, b in zip(r[3], w[t][3])]; row += f" | {n[0]}{n[-1]} {d[0] * f[0] + d[2] * f[1]:6.1f} {d[2] * f[0] - d[0] * f[1]:6.1f} {d[1]:6.1f} v {math.sqrt(sum(c * c for c in r[4])):.2f}{'*' if t in hit[n] else ' '}"
        out.append(row)
    return out


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("what"); a.add_argument("--runs", type=int); a.add_argument("--first", type=int, default=0); a.add_argument("--minutes", type=int, default=15); a.add_argument("--view", type=int, default=20); a = a.parse_args(more)
    runs = a.runs or {"search": 3, "escort": 3, "swap": 1, "pack": 5}[a.what]
    exe = build_run(lab) / "swarm-go"; s = flat(lab, a.view); gs = lab.gs = games(lab, s, view=a.view, settings={"allowInventory": "true", "swarmMoves": "true", "swarmSoar": "true", "elytraChatSpam": "true"})
    good, notes = [], []
    for i in range(a.first, a.first + runs):
        refill(s); home(s, 0, G, 0); marks = {g.name: g.state()["tick"] for g in gs}; out = f"{a.what}-{i + 1}.jsonl"
        if a.what == "search":
            sx, sz = [(1, 1), (-1, 1), (1, -1), (-1, -1)][i % 4]
            p = Program(lab, s, exe, "search", "--runner", "Runner", "--area", "0,0,1000", "--seconds", 240, *FLY, "--fly", f"Runner={700 * sx},{F},{700 * sz}/{900 * sx},{F},{600 * sz}/{700 * sx},{F},{500 * sz}", "--out", out); p.end(600); bots = NAMES[1:]
            seen = [l for l in p.lines if "a runner was seen after" in l]; ok = bool(seen); said = seen[0] if seen else "not found"
        elif a.what == "escort":
            s("effect give @a resistance infinite 2 true"); bots = ["Bot1", "Bot2"]
            p = Program(lab, s, exe, "escort", "--bots", 2, "--player", "Bot3", "--attack", "Runner", "--after", 30, "--seconds", 120, *FLY, "--fly", f"Bot3=0,{F},0/3000,{F},0", "--out", out); p.end(500)
            blow = after(p.lines, r"(Runner) hit Bot3"); back = after(p.lines, r"(Bot[12]) hit Runner"); wrong = after(p.lines, r"(Bot[12]) hit Bot3"); near = next((tuple(map(int, m.groups())) for l in p.lines if (m := re.search(r"in (\d+) of (\d+) seconds", l))), (0, 0))
            t = next((t for _, t in back if blow and t >= blow[0][1]), None); quick = bool(blow) and t is not None and t - blow[0][1] <= 20
            ok = quick and not wrong; beside = near[1] > 0 and near[0] >= .8 * near[1]
            said = f"first blow {blow[0][1] if blow else 'never'}, hit back {t}, blows on the player {len(blow)}, hits on the attacker {len(back)}, wrong hits {len(wrong)}, two beside in {near[0]} of {near[1]} s"
        elif a.what == "pack":
            bots = ["Bot1", "Bot2"]
            p = Program(lab, s, exe, "pack", "--bots", 2, "--runner", "Runner,Bot3", "--seconds", 180, *FLY, "--fly", f"Runner=200,{F},0/200,{F},300/500,{F},0", "--fly", f"Bot3=-200,{F},0/-200,{F},-300/-500,{F},0", "--out", out); p.end(500)
            said = next((l for l in p.lines if l.startswith("hit ")), "nothing said"); ok = said.startswith("hit 2 of 2") and p.lines[-1].endswith("hits on others: 0")
        else:
            s("setblock 4 64 6 chest[type=left,facing=north]", "setblock 5 64 6 chest[type=right,facing=north]", *(f"item replace block 4 64 6 container.{k} with firework_rocket 64" for k in range(27)), *(f"item replace block 5 64 6 container.{k} with elytra" for k in range(10)))
            for n in NAMES[1:]: s(f"clear {n}", f"item replace entity {n} armor.chest with elytra", *(f"item replace entity {n} hotbar.{k} with firework_rocket 64" for k in range(3)))
            bots = NAMES[1:]; p = Program(lab, s, exe, "escort", "--bots", 3, "--duty", 2, "--supplies", f"4,{G},6", "--rockets", 192, "--wing", 380, "--player", "Runner", "--seconds", a.minutes * 60, *FLY, "--fly", f"Runner=600,{F},0/500,{F},100/400,{F},0/500,{F},-100", "--out", out)
            for _ in range(a.minutes // 8): time.sleep(480); refill(s, ["Runner"])
            p.end(a.minutes % 8 * 60 + 200)
            near = next((tuple(map(int, m.groups())) for l in p.lines if (m := re.search(r"in (\d+) of (\d+) seconds", l))), (0, 0)); full = next((int(m[1]) for l in p.lines if (m := re.search(r"came back full (\d+) times", l))), 0)
            ok = near[1] > 0 and near[0] >= .9 * near[1] and full >= 2; said = f"two beside in {near[0]} of {near[1]} s, came back full {full} times"
        time.sleep(25); f = {g.name: flight(g, marks[g.name]) for g in gs}; died = [n for n in bots if f[n]["dead"]]; ok = ok and not died
        far = [(n, d) for n in bots for d in f[n]["downs"][:-1] if math.dist(d[1][::2], (4, 6)) > 40 and (d[2] or 9999) > 600] if a.what == "swap" else []; ok = ok and not far
        good.append((ok, a.what != "escort" or beside)); lab.say(f"RUN {a.what} {i + 1} {'ok' if ok else 'NOT ok'}: {said}; bots dead: {died or 'none'}" + (f"; came down away from the chest: {far}" if far else "") + "\n   " + "\n   ".join(p.lines[-40:]))
        if a.what == "swap":
            for g in gs[1:]:
                rows = {r[0]: r for r in g.ticks() if r[0] >= marks[g.name]}
                print(f"   what {g.name} said, with place, fireworks and elytra:\n" + "\n".join(f"     {t} {tuple(round(c) for c in rows[t][3]) if t in rows else ''} {rows[t][11:13] if t in rows else ''} {l[:200]}" for t, l in g.said(marks[g.name]))[:9000], flush=True)
        for n, x in f.items(): lab.say(f"   {n}: dead {x['dead']}, hurt {len(x['hurt'])} times {x['hurt'][:12]}, came down {x['downs'][-12:]}, fireworks {x['rockets']}, elytra {x['wing']}, first tick {x['t0']}")
        if a.what == "escort": print("\n".join("   " + l for l in close_look(gs, marks)[:260]), flush=True)
        notes.append(said + (f", died {died}" if died else ""))
    n = sum(g[0] for g in good); need = {"search": math.ceil(runs * 2 / 3), "escort": runs, "swap": runs, "pack": math.ceil(runs * 3 / 5)}[a.what]
    ok = n >= need and (a.what != "escort" or sum(g[1] for g in good) >= math.ceil(runs * 2 / 3)); alive = not any("died" in x for x in notes)
    lab.result("E " + a.what, MARKS[a.what][0], ok and alive, f"{n} of {runs}", MARKS[a.what][1], notes)


MARKS = {"search": ("Search", "found in 2 of 3, nobody dies"), "escort": ("Escort", "the attacker is hit within 20 s of the first blow in every run, no bot hits the player or dies; in 2 of 3 two bots beside the player for 80% of the seconds"),
         "swap": ("Swap", "two beside the player for 90% of the seconds, bots come back full at least twice, nobody dies or stays down away from the chest"), "pack": ("Two runners", "both hit in 3 of 5, no hit on anybody else, nobody dies")}
