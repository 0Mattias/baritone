"""Row 14 of the circling lab too, --only box: a box that lava runs into, its one way out behind him. CIRCLING-TEST.md: circling ROW [--n N]. new is the cure, old the build without it. Rows 1 to 8, 10 and 11 with their marks.
Row 8 takes a list of routes, so that several machines can share the 36: circling 8 --only H1,H2"""
import argparse, math, re, time
from parts.flights import ROUTES, fly, server

NETHER = "execute in minecraft:the_nether run "
WHERE = {"M11": (20261224, (560.5, 90, -1054.5), (629, -2288)), **{k: (v["seed"], tuple(v["start"]), tuple(v["goal"])) for k, v in ROUTES.items()}}
WORDS = ("Stuck", "Found no way on", "Touched down")


def circles(rows):
    """Within 48 blocks for 60 seconds in the air"""
    i = 0
    for j in range(len(rows)):
        if "f" not in rows[j][10]: i = j + 1; continue
        while i < j and max(abs(a - b) for a, b in zip(rows[i][3], rows[j][3])) > 48: i += 1
        if j - i >= 1200: return True
    return False


def say(lab, build, name, i, f):
    c = circles(f["rows"]); own = [l for l in f["chat"] if any(w in l for w in WORDS)]
    lab.say(f"FLIGHT {build} {name} {i}: {f['end']} after {f['ticks']} ticks, {f['rockets']} rockets, {f['lost']} lost, {f['off']} from the goal{', CIRCLES' if c else ''}" + (f"; said {' | '.join(own)[:300]}" if own else ""))
    if c or f["end"] != "LANDED": lab.say(f"    ended at {f['rows'][-1][3] if f['rows'] else None}; chat: {' | '.join(f['chat'][-6:])[:700]}")
    if f["end"] in ("DIED", "TIMEOUT"):
        r = f["rows"]; lab.say("    every second, place, health, flags: " + "  ".join("%.0f,%.0f,%.0f" % q[3] + f" {q[7]:.0f} {q[10]}" for q in (r[:700:20] + r[-300::20] if len(r) > 1000 else r[::20]))); lab.say(f"    hurt: {[(i, round(h, 1), r[i][10]) for i, h in f['hurt'][-12:]]}; wing {r[-1][12]}, rockets {r[-1][11]}")
    return c


def why(lab, g, f, at):
    """What the game's own log says about a flight that went wrong, and its start tick by tick"""
    if f["end"] == "LANDED": return
    r = f["rows"]; lab.say("    start, every 10 ticks: " + "  ".join("%.0f,%.1f,%.0f" % q[3] + f" {q[7]:.0f} {q[10]} r{q[11]}" for q in r[:600:10]))
    lab.say("    chat: " + " | ".join(l.replace("[Baritone] ", "") for l in f["chat"][:60])[:3500])
    said = g.log.since(at).split("\n"); odd = [i for i, l in enumerate(said) if re.search(r"Exception|Error|^\s+at baritone|Caused by|died|slain|lava|WARN", l) and "narrator" not in l]
    for i in odd[:60]: lab.say("    log: " + said[i][:300])


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("row", type=int); a.add_argument("--n", type=int); a.add_argument("--only", default=""); a.add_argument("--fresh", type=int, default=0, help="this many rounds, each in a world that nobody has been in"); a.add_argument("--view", type=int, default=12); a = a.parse_args(more)
    row = a.row
    if row == 8:
        names = a.only.split(",") if a.only else list(ROUTES); fs = []
        for seed, k in [(seed, k) for k in range(a.fresh or 1) for seed in sorted({WHERE[n][0] for n in names})]:
            s = server(lab, seed, a.view, f"server-{seed}-{k}"); g = lab.game(f"Cure{seed % 100000}x{k}", view=a.view, heap="3G").start().join()
            for n in [n for n in names if WHERE[n][0] == seed]:
                at = g.mark(); f = fly(lab, s, g, WHERE[n][2], WHERE[n][1], ["elytraChatSpam true"]); c = say(lab, "flight", n, len(fs) + 1, f); fs.append((n, f, c)); why(lab, g, f, at)
            g.stop(); s.stop()
        odd = [n for n, f, c in fs if any(w in l for l in f["chat"] for w in WORDS)]
        lab.result(f"circling 8 {names[0]}..{names[-1]}", "Ordinary flights lose nothing", all(f["end"] == "LANDED" for _, f, _ in fs) and sum(bool(f["hurt"]) for _, f, _ in fs) <= 2 and not odd, f"{sum(f['end'] == 'LANDED' for _, f, _ in fs)} of {len(fs)} landed, {sum(f['end'] == 'DIED' for _, f, _ in fs)} died, {sum(bool(f['hurt']) for _, f, _ in fs)} hit something, said a word of the cure: {odd}", "36 of 36, nobody dies, at most 2 hit a wall, none says one")
        return
    if row == 15:  # where one stood for five minutes: what does he do there?
        seed, start, goal = WHERE["H1"]; spot = tuple(float(c) for c in a.only.split(",")); s = server(lab, seed, a.view); g = lab.game("Cure", "new", view=a.view, heap="3G").start().join()
        for i in range(a.n or 3): f = fly(lab, s, g, goal, start, ("elytraChatSpam true",), 1400, over=moved(lab, s, g, spot, 5)); say(lab, "new", "that place", i + 1, f); why(lab, g, f, 0)
        g.stop(); return
    if row == 10:  # put somewhere else right after #elytra, as by #home or a server that has something to say about where he is
        seed, start, goal = WHERE["H3"]; other = WHERE["H2"][1]; s = server(lab, seed, a.view); got = {}
        for build, n in (("new", a.n or 10), ("old", 3)):
            g = lab.game("Cure" if build == "new" else "Without", build, view=a.view, heap="3G").start().join()
            for i in range(n):
                f = fly(lab, s, g, goal, other, limit=2400, over=moved(lab, s, g, start, 0.3 + i % 5)); c = say(lab, build, "teleported", i + 1, f); why(lab, g, f, 0) if i < 2 else None; got.setdefault(build, []).append(f)
            g.stop()
        n, o = got["new"], got["old"]; good = lambda fs: sum(f["end"] == "LANDED" and f["off"] <= 100 for f in fs)
        lab.result("circling 10", "Teleported on the way", good(n) == len(n), f"with the cure {good(n)} of {len(n)} land at the goal, without it {good(o)} of {len(o)}", "all"); return
    if row == 13: return bricks(lab, a)
    if row == 12: return sea(lab, a)
    route = {1: "M11", 2: "M11", 3: "S2-5", 4: "H4", 5: "S2-5", 6: "S2-5", 7: "H4", 11: "S2-5", 14: "S2-5"}[row]; seed, start, goal = WHERE[route]
    sets = {1: ["elytraFindWayOut false"], 4: ["elytraFindWayOut false"], 7: ["elytraFindWayOut false", "disconnectOnArrival true"]}.get(row, [])
    plan = {1: [("new", 4), ("old", 2)], 2: [("new", 4), ("old", 4)], 3: [("new", 20)], 4: [("new", 20)], 5: [("new", 10), ("old", 2)], 11: [("new", 8), ("old", 4)], 14: [("new", 6), ("old", 4)], 6: [("new", 2)], 7: [("new", 3)]}[row]
    s = server(lab, seed, a.view); got = {}
    for build, n in [(b, n) for b, n in plan if lab.jars.get(b)]:
        g = lab.game("Cure" if build == "new" else "Without", build, view=a.view, heap="3G").start().join(); fs = got.setdefault(build, [])
        for i in range(a.n if a.n and build == "new" else n):
            if row in (5, 6, 11, 14): fs.append(platform(lab, s, g, build, i, start, goal, row == 6, -1 if row == 14 else (3 if i % 2 == 0 else 1) if row == 11 else 0, {"pit": 5, "box": 8}.get(a.only, 0))); continue
            if row == 7: fs.append(leaving(lab, s, g, start, goal, sets)); continue
            f = fly(lab, s, g, goal, start, sets, 1900 if row == 4 else 6000, over=(lambda st: "g" in st["flags"] and "f" not in st["flags"] and st["hp"] > 0 and abs(st["vel"][0]) + abs(st["vel"][2]) < .01 and flew(g)) if row in (1, 4) else None)
            if f["end"] == "OVER": f["end"] = "GROUND"
            f["circles"] = say(lab, build, route, i + 1, f); fs.append(f)
        g.stop()
    n, o = got["new"], got.get("old", [])
    if row == 1:
        bad = [f for f in n if f["circles"] or f["end"] in ("DIED", "TIMEOUT") or f["rockets"] > 40]
        lab.result("circling 1", "M11, the cause", None if not any(f["circles"] for f in o) and not bad else not bad, f"with the cure {len(n) - len(bad)} of {len(n)} good, rockets {[f['rockets'] for f in n]}. Without it {sum(f['circles'] for f in o)} of {len(o)} circle", "none circles, dies or uses more than 40. Without it both should circle, or this proves nothing")
    elif row == 2: lab.result("circling 2", "M11 as everybody flies it", all(f["end"] == "LANDED" and f["off"] <= 32 for f in n), f"with the cure {sum(f['end'] == 'LANDED' and f['off'] <= 32 for f in n)} of {len(n)} land within 32 blocks, without it {sum(f['end'] == 'LANDED' and f['off'] <= 32 for f in o)} of {len(o)}", "4 of 4")
    elif row == 3: lab.result("circling 3", "S2-5", all(f["end"] == "LANDED" and not f["circles"] for f in n), f"{sum(f['end'] == 'LANDED' for f in n)} of {len(n)} land, {sum(f['circles'] for f in n)} circle", "all land, none circles")
    elif row == 4:
        quiet = [f for f in n if f["end"] == "GROUND" and not any(w in l for l in f["chat"] for w in (*WORDS, "land", "Land"))]
        lab.result("circling 4", "The closed cave H4", sum(f["end"] in ("GROUND", "LANDED") for f in n) >= len(n) - len(n) // 20 and not any("l" in r[10] and f["end"] == "DIED" for f in n for r in f["rows"][-40:]) and not quiet, f"{sum(f['end'] in ('GROUND', 'LANDED') for f in n)} of {len(n)} on the ground alive within 90 s, {sum(f['end'] == 'DIED' for f in n)} died, {len(quiet)} without a word", "19 of 20, none dies in lava, none without a message")
        gaps = [r[2] for f in n for r in f["rows"]]; lab.say(f"longest tick {max(gaps):.0f} ms (row 9 asks about row 1 without the cure)")
    elif row == 11: tell = lambda fs: ", ".join(f"{sum(f['landed'] for f in q)} of {len(q)} with lava {d} away" for d in (3, 1) for q in [[f for f in fs if f["lava"] == d]]); lab.result("circling 11", "Touched down beside lava", all(f["landed"] for f in n if f["lava"] == 3), f"land at the goal: {tell(n)}. The older build: {tell(o)}", "all with lava 3 away")
    elif row == 14: lab.result("circling 14", "Lava where he jumped off", all(f["landed"] for f in n), f"{sum(f['landed'] for f in n)} of {len(n)} land at the goal, {sum(f['died'] for f in n)} died. The older build: {sum(f['landed'] for f in o)} of {len(o)}", "all land")
    elif row == 5: lab.result("circling 5", "Touched down on the way", sum(f["up"] and f["landed"] for f in n) >= 9 * len(n) // 10 and not any(f["died"] for f in n), f"with the cure {sum(bool(f['up']) for f in n)} of {len(n)} in the air within 6 s, {sum(f['landed'] for f in n)} land at the goal, {sum(f['died'] for f in n)} died. Without it {sum(bool(f['up']) for f in o)} of {len(o)} take off", "9 of 10, none dies")
    elif row == 6: lab.result("circling 6", "The same with a chest open", all(f["stayed"] and f["up"] for f in n), f"{[(f['stayed'], f['up']) for f in n]} (stayed while it was open, in the air within 6 s)", "2 of 2")
    elif row == 7: lab.result("circling 7", "Logging out", all(f["out"] and f["ground"] for f in n), f"{[(f['out'], f['ground'], f['say']) for f in n]} (logged out, stood on the ground)", "3 of 3 on the ground")


def moved(lab, s, g, to, after):
    t = {"at": None}
    def over(st):
        if t["at"] is None and "nether" in st["dim"]: t["at"] = time.monotonic() + after
        if t["at"] and time.monotonic() > t["at"]: s(NETHER + f"tp {g.name} {to[0]} {to[1]} {to[2]} 0 0"); t["at"] = float("inf")
        return False
    return over


def bricks(lab, a):
    """Again and again beside a goal that he can't land at: how hard does he come down?"""
    s = lab.server("bricks", props={"generate-structures": "false", "level-type": "minecraft\\:flat", "generator-settings": '{"biome":"minecraft:ocean","lakes":false,"features":false,"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":90},{"block":"minecraft:bricks","height":2}]}', "view-distance": a.view, "difficulty": "peaceful"}).start()
    s("gamerule doMobSpawning false", "gamerule keepInventory true", "gamerule doImmediateRespawn true"); g = lab.game("Glide", "new", view=a.view, heap="3G").start().join(); g.say("#set reset all", "#elytraTermsAccepted true", "#chatDebug true", *(["#set elytraChatSpam true"] if a.only else [])); got = []
    for i in range(a.n or 10):
        s(f"clear {g.name}", f"item replace entity {g.name} armor.chest with elytra", f"give {g.name} firework_rocket 640", f"effect clear {g.name}", f"effect give {g.name} instant_health 1 10"); mark = g.mark(); at = len(g.ticks())
        g.say(f"#goal {400 + 40 * i} {40 * i}"); s(f"tp {g.name} 100 {120 + 5 * (i % 4)} 0 -90 0"); time.sleep(.6); g.say("#elytra"); s(f"effect give {g.name} saturation 100 10"); end = time.monotonic() + 100
        while time.monotonic() < end and not any("Stuck" in l and "stopping" in l or "Came down beside" in l or "Down near the goal" in l or "Done :)" in l for l in g.chat(mark)) and g.state()["hp"] > 0: time.sleep(.3)
        time.sleep(.3); g.say("#stop"); rows = g.ticks()[at:]; down = next((k for k, r in enumerate(rows) if k > 100 and "g" in r[10]), None); hard = min(r[4][1] for r in rows[down - 4:down]) if down else None; hp = min(r[7] for r in rows)
        got.append((hard, hp)); lab.say(f"FLIGHT {i + 1}: down at {hard} a tick, {20 - hp:.1f} lost, fastest dive {min([r[4][1] for r in rows[100:]] or [0]):.2f}, {[l for l in g.chat(mark) if 'Came down' in l or 'Down near' in l or 'Done' in l or 'Stuck' in l or 'fell' in l]}")
        if hp <= 0: time.sleep(3)
    lab.result("circling 13", "Coming down where nothing is a landing spot", all(hp > 15 for _, hp in got), f"{sum(hp > 15 for _, hp in got)} of {len(got)} lose at most 4 health, {sum(hp <= 0 for _, hp in got)} died, touching down at {[h and round(h, 2) for h, _ in got]}", "nobody loses more than 4")


def flew(g):
    return any("f" in r[10] for r in g.ticks()[-1800:-40])


def platform(lab, s, g, build, i, start, goal, chest, lava=0, pit=0):
    """Puts a stone platform with a rim into the open beside the way, and the bot on it in the middle of its flight"""
    if not hasattr(lab, "spot"):
        f = fly(lab, s, g, goal, start); lab.say(f"a flight to find the way: {f['end']}")
        e, was = time.monotonic() + 240, None
        for r in f["rows"][::10]:
            x, y, z = (math.floor(c) for c in r[3])
            if math.dist((x, z), (start[0], start[2])) < 260 or math.dist((x, z), goal) < 250 or not 40 <= y <= 100 or was and math.dist(was, (x, z)) < 24 or time.monotonic() > e: continue
            was = x, z; s(NETHER + "forceload remove all", NETHER + f"forceload add {x - 48} {z - 16} {x + 48} {z + 16}"); w = time.monotonic() + 15  # the way behind him isn't loaded any more
            while time.monotonic() < w and any("passed" not in s(NETHER + f"execute if loaded {x + d} {y} {z}") for d in (-40, 0, 40)): time.sleep(.2)
            hit = next(((x + dx, y + dy, z) for dx in (0, 12, -12, 24, -24, 34, -34) for dy in (0, 8, -8) if "passed" in s(NETHER + f"execute if blocks {x + dx - 12} {y + dy - 8} {z - 12} {x + dx + 12} {y + dy + 9} {z + 12} {x + dx - 12} 140 {z - 12} all")), None)
            if hit: lab.spot = hit; break
        if not hasattr(lab, "spot"): raise RuntimeError("no open place beside the way")
        x, y, z = lab.spot; lab.say(f"the platform is at {lab.spot}")
        s(NETHER + f"fill {x - 4} {y} {z - 4} {x + 4} {y + 1} {z + 4} stone hollow", NETHER + f"fill {x - 3} {y + 1} {z - 3} {x + 3} {y + 1} {z + 3} air")
    x, y, z = lab.spot
    if lava: s(NETHER + f"fill {x - 3} {y + 1} {z - 3} {x + 3} {y + 2} {z + 3} air")
    s(NETHER + f"setblock {x + 2} {y + 1} {z} {'chest' if chest else 'air'}")
    if pit: s(NETHER + f"fill {x - 4} {y + 1} {z - 4} {x + 4} {y + pit} {z + 4} stone", NETHER + f"fill {x - 3} {y + 1} {z - 3} {x + 3} {y + pit} {z + 3} air", *([NETHER + f"fill {x - 4} {y + pit + 1} {z - 4} {x + 4} {y + pit + 1} {z + 4} stone", NETHER + f"fill {x - 3} {y + 5} {z - 4} {x + 3} {y + pit} {z - 4} air"] if pit == 8 else []));
    state = {"put": None}
    def over(st):
        if state["put"] is None and "f" in st["flags"] and math.dist(st["pos"][::2], (start[0], start[2])) > 200:
            s(NETHER + f"tp {g.name} {x}.5 {y + 1} {z}.5"); state["put"] = len(g.ticks()); state["t"] = time.monotonic()
            if lava > 0: s(NETHER + f"setblock {x + lava} {y + 1} {z} lava")  # it flows a block in half a second
            if lava == -1:
                e = time.monotonic() + 8
                while time.monotonic() < e and not (abs((q := g.ticks()[-1])[3][0] - x) < 3 and (q[3][1] > y + 1.3 or pit) and "f" not in q[10]): time.sleep(.01)  # he jumps, and where he was there's lava
                s(NETHER + f"fill {x - 3} {y + 1} {z - 3} {x + 3} {y + (4 if pit == 8 else 5 if pit else 2)} {z + 3} lava")
            if chest:
                g.do("look -90 40"); time.sleep(.2); g.do("click use"); time.sleep(.5); state["open"] = g.do("screen"); time.sleep(20); state["stayed"] = "g" in g.state()["flags"] and g.do("screen") == "container"; g.do("close"); state["put"] = len(g.ticks())
        return False
    f = fly(lab, s, g, goal, start, ("elytraChatSpam true",) if pit else (), 6000, over); rows = g.ticks()[state["put"] or 0:]
    up = next((k for k, r in enumerate(rows) if "f" in r[10] and k > 2), None)
    r = {"up": bool(state["put"] and up is not None and up <= 125), "landed": f["end"] == "LANDED" and f["off"] <= 60, "died": f["end"] == "DIED", "stayed": state.get("stayed")}
    if lava: s(NETHER + f"fill {x - 3} {y + 1} {z - 3} {x + 3} {y + 5} {z + 3} air"); r["lava"] = lava; lab.say("    from the platform on, every 2 ticks: " + "  ".join("%.1f,%.1f,%.1f" % q[3] + f" {q[7]:.0f} {q[10]} r{q[11]}" for q in rows[:120:2]))
    lab.say(f"FLIGHT {build} platform{f' with lava {lava} away' if lava else ''} {i + 1}: {f['end']}, in the air again after {up and up / 20} s, {f['off']} from the goal, {f['lost']} lost" + (f", {sum('climbing out of the lava' in l for l in f['chat'])} ticks of climbing out" if pit else "") + (f", screen {state.get('open')}, stayed {state.get('stayed')}" if chest else "")); return r


def leaving(lab, s, g, start, goal, sets):
    n = len(g.ticks()); f = None
    g.say("#stop", "#set reset all", "#elytraTermsAccepted true", "#chatDebug true", *("#set " + x for x in sets)); s(f"clear {g.name}", f"item replace entity {g.name} armor.chest with elytra", f"give {g.name} firework_rocket 640", f"effect give {g.name} instant_health 1 10")
    time.sleep(.5); m = g.mark(); g.say(f"#goal {goal[0]:.0f} {goal[1]:.0f}"); s(NETHER + f"tp {g.name} {' '.join(map(str, start))}"); g.say("#elytra"); end = time.monotonic() + 320; out = False
    while time.monotonic() < end and not out: out = g.do("state") == "none"; time.sleep(.2)
    last = g.ticks()[-1]; r = {"out": out, "ground": "g" in last[10], "say": (g.chat(m) or [""])[-1][:100]}; lab.say(f"FLIGHT leaving: {r}, last at {last[3]} {last[10]}")
    if out: time.sleep(2); g.do("leave"); g.join()
    return r


def sea(lab, a):
    """What the fresh review found: over an endless sea he keeps circling, and beside a goal that he can't land at he comes down with words that fit"""
    for name, top, want in (("sea", '{"block":"minecraft:water","height":6}', "circles"), ("bricks", '{"block":"minecraft:bricks","height":2}', "down")):
        if a.only and name not in a.only.split(","): continue
        s = lab.server(name, props={"generate-structures": "false", "level-type": "minecraft\\:flat", "generator-settings": '{"biome":"minecraft:ocean","lakes":false,"features":false,"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":90},' + top + ']}', "view-distance": a.view, "difficulty": "peaceful"}).start()
        s("gamerule doMobSpawning false", "gamerule keepInventory true"); lab.say("the ground: " + str([(y, b) for y in range(24, 36) for b in ("bricks", "stone", "water", "grass_block") if "passed" in s(f"execute if block 0 {y} 0 minecraft:{b}")]))
        for build in ("new", "old") if lab.jars.get("old") else ("new",):
            g = lab.game(f"{build.capitalize()}{name}", build, view=a.view, heap="3G").start().join(); g.say("#set reset all", "#elytraTermsAccepted true", "#chatDebug true")
            s(f"clear {g.name}", f"item replace entity {g.name} armor.chest with elytra", f"give {g.name} firework_rocket 640", f"effect give {g.name} saturation 100 10"); mark = g.mark(); at = len(g.ticks())
            g.say("#goal 400 0"); s(f"tp {g.name} 0 120 0 -90 0"); time.sleep(1.5); s(f"tp {g.name} 0 130 0 -90 0"); g.say("#elytra"); end = time.monotonic() + 170
            while time.monotonic() < end and not any("Stuck" in l and "stopping" in l or "Came down beside" in l or "Down near the goal" in l or "Done :)" in l for l in g.chat(mark)): time.sleep(.5)
            rows = g.ticks()[at:]; words = [l.replace("[Baritone] ", "") for l in g.chat(mark) if re.search("Stuck|Found n|Came down|Down near|In the water|Can't take|Pathing complete|Done|Touched", l)]; last = rows[-1]
            wet = sum("w" in r[10] for r in rows); f = {"flies": "f" in last[10], "ground": "g" in last[10], "hp": last[7]}
            lab.say(f"FLIGHT {build} {name}: {f}, wet for {wet} ticks, at {last[3]}, {640 - last[11]} rockets in {len(rows)} ticks; said {words}"); g.say("#stop"); g.stop()
            if build == "new": lab.result(f"circling 12 {name}", "Nowhere to land at the goal", f["flies"] and not wet if want == "circles" else f["ground"] and f["hp"] > 15 and not any("no way on" in w for w in words), f"{f}, wet for {wet} ticks, said {words}", "keeps flying, never wet" if want == "circles" else "down unhurt, and no word of having found no way on")
        s.stop()
