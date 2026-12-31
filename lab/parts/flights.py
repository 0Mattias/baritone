"""Ordinary elytra flights in the Nether. Routes, seeds, starts and goals are those of the overnight run on the Mac (data/routes.json, with what the Mac's
42 flights of each did). shaft: S3-1-SHAFT.md. routes: a list of routes, N times each. More: --set "name value" for another setting, --vs flies both builds in turns.

    flights shaft --n 20 | flights routes --only H1,H7 --n 3 [--view 12] [--set "elytraFindWayOut false"] [--vs]"""
import argparse, re, json, pathlib, time
from batch import Slow

ROUTES = json.loads((pathlib.Path(__file__).parent.parent / "data/routes.json").read_text())
LIMIT = 6000  # ticks, as overnight


def fly(lab, s, g, goal, start, settings=(), limit=LIMIT, over=None):
    """One flight. Returns what the recording says about it"""
    g.say("#stop", "#set reset all", "#elytraTermsAccepted true", "#chatDebug true", *("#set " + x for x in settings))
    x, y, z = start
    s(f"clear {g.name}", f"item replace entity {g.name} armor.chest with elytra", f"give {g.name} firework_rocket 640", f"effect give {g.name} instant_health 1 10", f"effect give {g.name} saturation 1 10")
    time.sleep(0.5)
    if "nether" not in g.state()["dim"]:  # the way between two worlds takes a while, and #elytra typed too early does nothing. So go there first
        s(f"effect give {g.name} resistance 12 4 true", f"effect give {g.name} fire_resistance 12 0 true", f"effect give {g.name} slow_falling 12 0 true", f"execute in minecraft:the_nether run tp {g.name} {x} {y} {z} 0 0"); g.until(lambda q: "nether" in q["dim"] and g.do("screen") not in ("loading", "connecting"), 40); time.sleep(3); s(f"effect clear {g.name}", f"effect give {g.name} instant_health 1 10")
    before = len(g.ticks()); mark = g.mark()
    g.say(f"#goal {goal[0]:.0f} {goal[1]:.0f}")
    # he hangs there until #elytra is typed. A slow machine takes a second for that, and he'd be down on the ground, or in the lava below
    s(f"attribute {g.name} minecraft:gravity base set 0", f"execute in minecraft:the_nether run tp {g.name} {x} {y} {z} 0 0")
    g.say("#elytra"); s(f"attribute {g.name} minecraft:gravity base set 0.08")
    t0, why = time.monotonic(), "TIMEOUT"
    t1 = g.state()["time"]
    while time.monotonic() - t0 < limit / 20 * 2:
        time.sleep(0.2)
        st = g.state()
        if st is None: continue
        if st["hp"] <= 0 or "d" in st["flags"] or time.monotonic() - t0 > 4 and "nether" not in st["dim"]: why = "DIED"; break  # it respawns at once, in the other world
        chat = g.chat(mark)
        if any("Done :)" in l for l in chat): why = "LANDED"; break
        if over and over(st): why = "OVER"; break
        if st["time"] - t1 > limit: break
    time.sleep(1); g.say("#stop"); time.sleep(0.5)
    rows = [r for r in g.ticks()[before:] if abs(r[3][0]) < 1e7]
    at = next((i for i, r in enumerate(rows) if max(abs(r[3][0] - x), abs(r[3][2] - z)) < 3), 0); rows = rows[at:]
    hurt = [(i, a[7] - b[7]) for i, (a, b) in enumerate(zip(rows, rows[1:])) if b[7] < a[7]]
    typed = next((t for t, l in (g.said(rows[0][0]) if rows else []) if re.search(r"\[Baritone\] > elytra\b", l)), None)
    early = [(i, h) for i, h in hurt if typed and rows[i][0] < typed]; hurt = hurt[len(early):]  # he was put up there a moment before, and lands hard for that now and then
    if early: lab.say(f"   {sum(h for _, h in early):.1f} health lost before #elytra was typed, not counted: at {rows[early[0][0]][3]}, flags {rows[early[0][0]][10]}")
    flown = [r for r in rows if "f" in r[10]]
    chat = g.chat(mark)
    end = rows[-1][3] if rows else (0, 0, 0)
    said = g.said(rows[0][0]) if rows else []; a = next((t for t, l in said if "searching for safe landing spot" in l), None); b = next((t for t, l in said if "Found potential landing spot" in l), None)
    return {"end": why, "ticks": len(rows), "rockets": max(r[11] for r in rows) - min(r[11] for r in rows[-3:]) if rows else 0, "hurt": hurt, "lost": round(sum(h for _, h in hurt), 1), "off": round(((end[0] - goal[0]) ** 2 + (end[2] - goal[1]) ** 2) ** .5),
            "search": b - a if a and b else None, "hit": [(rows[i][0] - a if a else None, rows[i][0] - b if b else None) for i, _ in hurt[:4]], "rows": rows, "chat": chat, "late": sum(r[2] > 250 for r in rows), "glided": len(flown)}


def server(lab, seed, view, name="server"):
    s = lab.server(name, props={"level-seed": seed, "view-distance": view, "difficulty": "peaceful"}, heap="4G").start()
    s("gamerule doImmediateRespawn true", "gamerule keepInventory true", "gamerule doMobSpawning false", "gamerule sendCommandFeedback true")
    return s


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("what", choices=["shaft", "routes"]); a.add_argument("--only", default=""); a.add_argument("--n", type=int, default=1)
    a.add_argument("--view", type=int, default=12); a.add_argument("--set", action="append", default=[]); a.add_argument("--vs", action="store_true"); a.add_argument("--fresh", action="store_true"); a.add_argument("--ms", type=int, default=0); a.add_argument("--warm", action="store_true")  # warm: one flight more on each route first, which makes the land and doesn't count
    a = a.parse_args(more); a.set = [x.replace("=", " ") for x in a.set]  # the plan can't have a blank in a word
    if a.what == "shaft": return shaft(lab, a)
    names = list(ROUTES) if a.only in ("", "all") else a.only.split(",")
    tally = {}
    for seed in sorted({ROUTES[n]["seed"] for n in names}):
        s = server(lab, seed, a.view, f"server-{seed}"); far = Slow(lab, a.ms / 2) if a.ms else None  # ms: the server's answers come so much later
        for build in (["new", "old"] if a.vs else ["new"]):
            g = lab.game(f"{build.capitalize()}{len(lab.games)}", build, view=a.view, heap="3G").start().join(far and far.address)
            for n in [n for n in names if ROUTES[n]["seed"] == seed]:
                if a.warm and build == "new": f = fly(lab, s, g, ROUTES[n]["goal"], ROUTES[n]["start"], a.set); lab.say(f"to make the land, {n}: {f['end']} after {f['ticks']} ticks, not counted")
                for i in range(a.n):
                    if a.fresh and tally: g.stop(); g.start().join(far and far.address)
                    f = fly(lab, s, g, ROUTES[n]["goal"], ROUTES[n]["start"], a.set)
                    t = tally.setdefault(build, []); t.append((n, f))
                    lab.say(f"FLIGHT {build} {n} {i + 1}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['lost']} health lost in {len(f['hurt'])} hits, {f['off']} from the goal, {f['late']} ticks over 250 ms"
                            f". Mac, 21 flights: {ROUTES[n]['mac']['ticks_middle']} ticks, {ROUTES[n]['mac']['rockets_middle']} rockets, {ROUTES[n]['mac']['clean']} clean")
                    if not f["glided"]: lab.say(f"    never glided. Place, speed, flags at the start, after 1, 2, 5 and 30 s: {[(f['rows'][i][3], f['rows'][i][4], f['rows'][i][10]) for i in (0, 20, 40, 100, 600) if i < len(f['rows'])]}")
                    if f["end"] != "LANDED" or f["hurt"]: lab.say("    chat: " + " | ".join([l for l in f["chat"] if not re.search("still moving|cached region", l)][-14:])[:1500] + (f" ; ticks after it began to look for a landing spot, and after it found one: {f['hit']}" + f" ; hurt at {[f['rows'][i][3] for i, _ in f['hurt'][:4]]}, flags {[f['rows'][i][10] for i, _ in f['hurt'][:4]]}, a second before {[(f['rows'][max(0, i - 20)][3], f['rows'][max(0, i - 20)][10]) for i, _ in f['hurt'][:1]]}" if f["hurt"] else ""))
            g.stop()
        s.stop()
        if far: far.close()
    if a.vs:
        mid = {k: sorted(f["search"] for _, f in t if f["search"] is not None) for k, t in tally.items()}; lab.say(f"search, each flight: {mid}"); mid = {k: v[len(v) // 2] if v else None for k, v in mid.items()}
        lab.result("I5 search", "Ticks from 'searching' to 'Found potential landing spot', the middle one", None if None in mid.values() else mid["new"] <= mid["old"], str(mid), "new no longer than old")
    for build, t in tally.items():
        lab.result(f"flights {build}", "routes " + ",".join(sorted({n for n, _ in t})), all(f["end"] == "LANDED" for _, f in t) and sum(bool(f["hurt"]) for _, f in t) <= max(1, len(t) // 12),
                   f"{sum(f['end'] == 'LANDED' for _, f in t)} of {len(t)} landed, {sum(f['end'] == 'DIED' for _, f in t)} died, {sum(bool(f['hurt']) for _, f in t)} were hurt", "23 of 24, none dies, at most 2 hurt")


def shaft(lab, a):
    s = server(lab, ROUTES["S3-1"]["seed"], a.view)
    g = lab.game("Shaft", view=a.view, heap="3G").start().join()
    done, tries, times, hurt, died = 0, 0, [], 0, 0
    while done < a.n and tries < a.n * 3 // 2 + 1:
        tries += 1
        if a.fresh and tries > 1: g.stop(); g.start().join()
        f = fly(lab, s, g, ROUTES["S3-1"]["goal"], ROUTES["S3-1"]["start"], a.set, 800, lambda st: st["pos"][0] > 690 and st["pos"][2] < -60)
        r = f["rows"]
        i = next((i for i, x in enumerate(r) if 660 <= x[3][0] <= 740 and x[3][2] < -15), None)
        j = next((j for j in range(i or 0, len(r)) if r[j][3][2] < -60), None) if i is not None else None
        if f["end"] == "DIED": died += 1
        if i is None or r[i][3][1] <= 95:
            lab.say(f"SHAFT try {tries}: doesn't count, {'never came there' if i is None else 'another way, y %.0f' % r[i][3][1]}, {f['end']}, at {r[-1][3] if r else None}"); continue
        done += 1; t = j - i if j else 999; times.append(t); h = any(i <= k <= (j or 1e9) for k, _ in f["hurt"]); hurt += h
        lab.say(f"SHAFT try {tries}: {t} ticks from {r[i][3]} on{', hurt' if h else ''}, {f['late']} ticks over 250 ms")
    over = sum(t > 62 for t in times)
    lab.result("2a", "The shaft on route S3-1", None if done < a.n else over <= a.n * 4 // 20 and not died and hurt <= max(1, a.n // 20), f"{over} of {done} over 62 ticks (all: {sorted(times)}), {died} died, {hurt} hurt there", "at most 4 of 20 over 62, none dies, at most 1 hurt")
