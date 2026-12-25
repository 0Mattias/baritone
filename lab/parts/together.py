"""Part D: bots build, farm and fish together, with the controller 4.2. together 5.2 5.3 5.4 5.5 5.6 5.7 5.8 5.9 5.10 5.11 5.12 5.13 5.14 [--rounds N].
FIFTH-TEST.md says how. The ground: polished andesite two deep under each plan and 8 blocks out, counted afterwards."""
import argparse, math, re, shutil, statistics, threading, time
from swarm import *

HOUSE = {"cobblestone": 81, "oak_planks": 64, "oak_slab": 81}
COTTAGE = {"cobblestone": 35, "oak_log": 8, "oak_planks": 36, "glass": 2, "oak_door": 2, "oak_stairs": 28, "oak_slab": 7, "torch": 3}
TOOLS = ("diamond_pickaxe", "diamond_axe", "diamond_shovel")


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("checks", nargs="+"); a.add_argument("--rounds", type=int); a = a.parse_args(more)
    s = lab.server("flat", props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 12, "simulation-distance": 10}, heap="3G").start()
    s(*RULES, f"setworldspawn 0 {G} 0", "scoreboard objectives add caught minecraft.custom:minecraft.fish_caught", "scoreboard objectives add ripe dummy")
    pack = s.world / "datapacks/plans"; shutil.copytree(lab.plans() / "datapack", pack, dirs_exist_ok=True); s("reload")
    d = D(lab, s, pack, a.rounds)
    for i, n in enumerate(NAMES):
        g = lab.game(n, view=12, settings={"swarmPlanner": "127.0.0.1:4747", "chatDebug": "true"}, server=s, heap="2200M"); (g.dir / "schematics").mkdir(exist_ok=True)
        for f in (lab.plans()).glob("*.schem"): shutil.copy(f, g.dir / "schematics")
        g.start().join(); d.gs.append(g)
    for c in a.checks: lab.say(f"--- {c}"); CHECKS[c](d)
    n = sum(g.log.since(0).count("The server puts back what I break or place") for g in d.gs)
    lab.result("5.15", "Nobody takes the others for a server that refuses", n == 0, f"{n} such lines", "never")


class D:
    def __init__(self, lab, s, pack, rounds): self.lab, self.s, self.pack, self.rounds, self.gs, self.x = lab, s, pack, rounds, [], 60

    def place(self, w=9, h=9, up=16):
        """A new spot, 40 blocks from the last, with its floor; everybody stands beside it with nothing"""
        s = self.s; self.x += 40; x, z = self.x, 0; self.box = f"{x - 8} 62 {z - 8} {x + w + 7} 63 {z + h + 7}"; s(f"forceload add {x - 40} {z - 32} {x + 48} {z + 48}"); time.sleep(3)
        for i, n in enumerate(NAMES): s(f"clear {n}", f"effect give {n} instant_health 1 10 true", f"tp {n} {x - 4}.5 {G} {z + 2 * i}.5 -90 0")
        time.sleep(3); s(f"fill {self.box} polished_andesite", "kill @e[type=item]"); return x, z

    def ground(self): return self.s.filled(f"fill {self.box} glass replace air")

    def give(self, name, what, dirt=32, tools=TOOLS):
        things = [*tools, *([f"dirt {dirt}"] if dirt else [])]
        for k, n in what.items():
            while n > 0: things.append(f"{k} {min(n, 64)}" if k != "oak_door" else f"{k} {min(n, 64)}"); n -= 64
        self.s(*(f"item replace entity {name} {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {t}" for i, t in enumerate(things)))

    def count(self, what, x, z):
        self.s(f"execute positioned {x} {G} {z} run function swarm:{what}"); return tuple(int((re.search(r"has (-?\d+)", self.s(f"scoreboard players get {k} swarm")) or [0, -1])[1]) for k in ("right", "left_over"))

    def bag(self, name, item): m = re.search(r"Found (\d+)", self.s(f"clear {name} {item} 0")); return int(m[1]) if m else 0

    def chest(self, x, y, z):
        r = {}
        for q in re.finditer(r"\{[^{}]*\}", re.sub(r"components: \{.*?\}\s*,?", "", self.s(f"data get block {x} {y} {z} Items"))):
            k, n = re.search(r'id: "minecraft:(\w+)"', q[0]), re.search(r"count: (\d+)", q[0])
            if k: r[k[1]] = r.get(k[1], 0) + int(n[1] if n else 1)
        return r

    def boss(self, tag):
        """The controller, waiting for four bots"""
        p = control(self.lab, self.s, None, "--plans", self.lab.plans(), "--record", f"{tag}.jsonl"); p.type("wait bots 4 60"); return p

    def done(self, p, seconds):
        """Waits for the newest job, then reads who. Seconds it took"""
        n = len(p.lines); t = time.monotonic(); over = threading.Event(); w = threading.Thread(target=self.watch, args=(over,), daemon=True); w.start(); p.type(f"wait done {seconds}"); p.type("who"); p.wait(r"^Bot3\s", seconds + 90, n); over.set(); w.join(10); return time.monotonic() - t, any("Not so in time" in l for l in p.lines[n:])

    def watch(self, over, most=10):
        """Tells of the first few times that a bot stands still for 12 seconds above the ground: where exactly, and what is around him"""
        at = {}
        while not over.wait(1) and most:
            for g in self.gs:
                try: st = g.state()
                except Exception: return
                if st is None: continue
                a = at.get(g.name)
                if a is None or math.dist(a[0], st["pos"]) > .3: at[g.name] = (st["pos"], time.monotonic(), False)
                elif not a[2] and time.monotonic() - a[1] > 12 and st["pos"][1] > G + .4 and most:
                    at[g.name] = (a[0], a[1], True); most -= 1; self.lab.say(f"  {g.name} stands for 12 s at {[round(c, 2) for c in st['pos']]}, looks {st['yaw']:.0f} {st['pitch']:.0f}, {st['flags']}, screen {g.do('screen')}; {g.around(st['pos'])}")

    def end(self, p): p.type("stop now"); time.sleep(2); p.type("quit now"); p.end(20)


def times(lines, n=4): return [l for l in lines if not re.match(r"(Runner|Bot\d)\s", l)][-n:]


def lying(d, x, z):
    """What is left round the house when something is missing: items on the ground, and every cobblestone, also inside the house"""
    d.lab.say("  items: " + d.s(f"execute as @e[type=item,x={x - 24},y=50,z={z - 24},dx=60,dy=60,dz=60] run data get entity @s")[:3000])
    d.lab.say("  cobblestone: " + " ".join(f"{a - x},{b - G},{c - z}" for a in range(x - 9, x + 20) for c in range(z - 9, z + 20) for b in range(G, G + 9) if d.s.passed(f"block {a} {b} {c} cobblestone")))


def wrong(d, plan, x, z):
    """Which blocks of a plan aren't right: the counting function's own tests, one by one"""
    f = d.pack / f"data/swarm/function/{plan}.mcfunction"; out = []
    for l in f.read_text().split("\n"):
        m = re.match(r"execute (if|unless) block ~(-?\d+) ~(-?\d+) ~(-?\d+) (\S+) run scoreboard players add (\w+)", l)
        if m and d.s.passed(f"block {x + int(m[2])} {G + int(m[3])} {z + int(m[4])} {m[5]}") == (m[6] != "right") and (m[6] == "right" or m[1] == "if"): out.append(f"{m[2]} {m[3]} {m[4]} should be {m[5]}")
        elif m and m[6] != "right" and m[1] == "unless" and not d.s.passed(f"block {x + int(m[2])} {G + int(m[3])} {z + int(m[4])} {m[5]}"): out.append(f"{m[2]} {m[3]} {m[4]} should be empty")
    def stands(q):
        a = "%d %d %d" % tuple(int(c) + o for c, o in zip(q.split()[:3], (x, G, z))); n = q.split()[-1].split("[")[0]; return next((k for k in ("air", f"{n}[type=top]", f"{n}[type=double]", f"{n}[type=bottom]", n, "dirt", "oak_slab", "cobblestone", "oak_planks") if d.s.passed(f"block {a} {k}")), "something else") if ":" in n else "something"
    d.lab.say(f"  not right: {[q + ', is ' + stands(q) for q in out[:8]]}, {len(out)} in all")


def way(d, crew, seconds):
    """Where the builders were, every 5 seconds, and what they said"""
    for g in d.gs:
        if crew not in ("all", g.name): continue
        r = g.ticks()[-int(seconds * 20) - 60:]; d.lab.say(f"  {g.name}, every 5 s: " + " ".join("%.0f,%.0f,%.0f" % (q[3][0] - d.x, q[3][1], q[3][2]) for q in r[::100])[:900])
        from collections import Counter
        c = Counter(re.sub(r"-?\d+", "#", l) for l in g.chat()[-400:]); d.lab.say("    said: " + " | ".join(f"{n} x {l[:140]}" for l, n in c.most_common(9)))


def houses(d, check, what, crew, rounds, mark, limit, stuff=HOUSE, plan="house", all_=226, least=None):
    took, good, notes = [], 0, []
    for i in range(rounds):
        x, z = d.place(); [d.give(n, {k: math.ceil(v * 1.5) for k, v in stuff.items()}) for n in (NAMES if crew == "all" else [crew])]
        p = d.boss(f"d{check}-{i}"); p.wait("4|bots", 30); time.sleep(3); p.type(f"build {plan}.schem {x} {G} {z} {crew}"); t, late = d.done(p, 600); right, over = d.count(plan, x, z); dug = d.ground(); ok = right >= (least or all_) and bool(over == 0 or least) and dug == 0 and t <= limit; good += ok; took.append(t); d.end(p)
        notes.append(f"{t:.0f} s, {right} of {all_} right, {over} too many, {dug} blocks of ground dug" + ("" if ok else ": " + " / ".join(times(p.lines, 8))))
        if not ok or t > 200: wrong(d, plan, x, z); way(d, crew, t)
    d.lab.result(check, what, good == rounds, f"{good} of {rounds}, middle time {statistics.median(took):.0f} s", mark, notes); return took


def d2(d): d.one = houses(d, "5.2", "One bot builds the house", "Bot1", d.rounds or 3, "all 226 right, nothing too many, within 5 minutes, no ground dug", 300)
def d3(d):
    t = houses(d, "5.3", "Four bots build the house", "all", d.rounds or 5, "all right, nothing too many, no ground dug", 700)
    if hasattr(d, "one"): a, b = statistics.median(t), statistics.median(d.one); d.lab.result("5.3 time", "Four are faster than one", a <= b / 2, f"{a:.0f} s against {b:.0f}", "at most half")
def d4(d): houses(d, "5.4", "Four bots build the cottage", "all", d.rounds or 3, "at least 118 of 121 right, and the controller names what it can't do", 700, COTTAGE, "cottage", 121, 118)


def half(d, p, x, z, seconds=120):
    """Waits until about a third of the house stands"""
    t = time.monotonic()
    while time.monotonic() - t < seconds:
        if d.count("house", x, z)[0] >= 70: return True
        time.sleep(1)
    return False


def start(d, tag):
    x, z = d.place(); [d.give(n, {k: math.ceil(v * 1.5) for k, v in HOUSE.items()}) for n in NAMES]; p = d.boss(tag); time.sleep(4); p.type(f"build house.schem {x} {G} {z} all"); return x, z, p


def after(d, p, x, z):
    """The same order again, and how the house looks in the end"""
    t, late = d.done(p, 600); r = d.count("house", x, z); return r == (226, 0) and d.ground() == 0, f"then {t:.0f} s, {r[0]} of 226 right, {r[1]} too many"


def d5(d):
    "Stop in the middle, release, and the same order again"
    good, notes, n = 0, [], d.rounds or 5
    for i in range(n):
        x, z, p = start(d, f"d5.5-{i}"); going = half(d, p, x, z); p.type("stop now"); time.sleep(2.3); a = d.count("house", x, z); time.sleep(8); b = d.count("house", x, z); p.type("release"); p.type(f"build house.schem {x} {G} {z} all"); ok, say = after(d, p, x, z); d.end(p); good += bool(going and a == b and ok); notes.append(f"2 s after the stop {a}, 8 s later {b}, {say}")
    d.lab.result("5.5", d5.__doc__, good == n, f"{good} of {n}", "nothing placed or dug from 2 seconds after the stop on, all houses right", notes)


def d6(d):
    "The controller is killed in the middle, and started again after 15 seconds"
    good, notes, n = 0, [], d.rounds or 3
    for i in range(n):
        x, z, p = start(d, f"d5.6-{i}"); half(d, p, x, z); p.p.kill(); time.sleep(4.3); a = d.count("house", x, z); time.sleep(10); b = d.count("house", x, z); p = d.boss(f"d5.6-{i}b"); time.sleep(4); p.type(f"build house.schem {x} {G} {z} all"); ok, say = after(d, p, x, z); d.end(p); good += bool(a == b and ok); notes.append(f"4 s after it {a}, 10 s later {b}, {say}")
    d.lab.result("5.6", d6.__doc__, good == n, f"{good} of {n}", "nothing placed or dug from 4 seconds after that on, then they finish", notes)


def d7(d):
    "One is killed in the middle, and stays dead for 20 seconds"
    good, notes, n = 0, [], d.rounds or 3
    for i in range(n):
        x, z, p = start(d, f"d5.7-{i}"); half(d, p, x, z); d.s("gamerule doImmediateRespawn false", "kill Bot2"); time.sleep(20); d.s("gamerule doImmediateRespawn true"); d.gs[2].do("close"); ok, say = after(d, p, x, z); d.end(p); good += bool(ok); notes.append(say)
    d.lab.result("5.7", d7.__doc__, good == n, f"{good} of {n}", "the others finish. Whether anybody took its part in the first 2 seconds isn't measured", notes)


def d8(d):
    "One player types #goto in the middle, another one #stop"
    good, notes, n = 0, [], d.rounds or 2
    for i in range(n):
        for word in ("#goto", "#stop"):
            x, z, p = start(d, f"d5.8-{i}{word[1:]}"); half(d, p, x, z); g = d.gs[1]; g.say(f"#goto {x - 30} {z + 30}" if word == "#goto" else word); time.sleep(3); u = g.state()["pos"]; time.sleep(12); v = g.state()["pos"]; obeys = math.dist((v[0], v[2]), (x - 29.5, z + 30.5)) < 2 if word == "#goto" else math.dist(u, v) < .5; ok, say = after(d, p, x, z); d.end(p); g.say("#stop"); good += bool(ok and obeys); notes.append(f"{word}: did as told {obeys}, {say}")
    d.lab.result("5.8", d8.__doc__, good == 2 * n, f"{good} of {2 * n}", "that one leaves and does what it was told, the others finish", notes)


def put(d, at, things): d.s(f"setblock {at} chest", *(f"item replace block {at} container.{i} with {t}" for i, t in enumerate(things)))


def d9(d):
    "All materials in two chests, everybody with nothing but tools"
    good, notes, n = 0, [], d.rounds or 3
    for i in range(n):
        x, z = d.place(); c = [(x - 6, G, z - 4), (x - 6, G, z + 12)]
        for q in c: put(d, "%d %d %d" % q, ["cobblestone 64", "cobblestone 17", "oak_planks 64", "oak_slab 64", "oak_slab 17"])
        for m in NAMES: d.give(m, {}, dirt=0)
        p = d.boss(f"d5.9-{i}"); time.sleep(4); [p.type("chest %d %d %d" % q) for q in c]; p.type(f"build house.schem {x} {G} {z} all"); t, late = d.done(p, 600); time.sleep(15)
        r = d.count("house", x, z); dug = d.ground(); held = {k: sum(d.bag(m, k) for m in NAMES) for k in HOUSE}; left = [d.chest(*q) for q in c]; there = {k: sum(q.get(k, 0) for q in left) for k in HOUSE}; tools = all(d.bag(m, k) == 1 for m in NAMES for k in TOOLS); strange = {k for q in left for k in q} & set(TOOLS); d.end(p)
        ok = r == (226, 0) and dug == 0 and tools and not strange and not any(held.values()) and all(there[k] == HOUSE[k] for k in HOUSE); good += ok; ok or lying(d, x, z); r == (226, 0) or wrong(d, "house", x, z); notes.append(f"{t:.0f} s, {r[0]} right, {r[1]} too many, {dug} dug, in bags {held}, in chests {there}, all tools {tools}")
    d.lab.result("5.9", d9.__doc__, good == n, f"{good} of {n}", "all right, what is left over in the chests, everybody has their tools", notes)


def field(d):
    """18 by 18, ripe, with two ditches, so that no row is more than four from water, and a function that counts how long each plant has been ripe"""
    x, z = d.place(18, 18); s = d.s; s(f"fill {x - 8} 63 {z - 8} {x + 25} 63 {z + 25} grass_block", f"fill {x - 8} 62 {z - 8} {x + 25} 62 {z + 25} dirt", f"fill {x} 63 {z} {x + 17} 63 {z + 17} farmland[moisture=7]")
    for q in (4, 13): s(f"fill {x + q} 63 {z} {x + q} 63 {z + 17} water")
    for i in range(18):
        if i not in (4, 13): s(f"fill {x + i} 64 {z} {x + i} 64 {z + 17} wheat[age=7]")
    (d.pack / "data/swarm/function/ripe.mcfunction").write_text("".join(f"execute store success score now ripe if block {x + i} 64 {z + k} wheat[age=7]\nexecute if score now ripe matches 0 run scoreboard players set c{i}_{k} ripe 0\nexecute if score now ripe matches 1 run scoreboard players add c{i}_{k} ripe 1\nscoreboard players operation top ripe > c{i}_{k} ripe\n" for i in range(18) if i not in (4, 13) for k in range(18))); s("reload"); time.sleep(3)
    s("scoreboard players reset *", "scoreboard players set top ripe 0"); return x, z


def still(d, seconds=10): u = [g.state()["pos"] for g in d.gs]; time.sleep(seconds); return [round(math.dist(p, g.state()["pos"]), 2) for p, g in zip(u, d.gs)]


def d10(d):
    "Four bots on a wheat field, 10 minutes"
    good, notes, n = 0, [], d.rounds or 2
    for i in range(n):
        x, z = field(d); c = (x + 9, G, z - 2); put(d, "%d %d %d" % c, ["wheat_seeds 64", "wheat_seeds 64"]); [d.give(m, {}, dirt=0) for m in NAMES]; p = d.boss(f"d5.10-{i}"); time.sleep(4); d.s("gamerule randomTickSpeed 60"); p.type("chest %d %d %d" % c); p.type(f"farm {x} 63 {z} {x + 17} 64 {z + 17} all"); t = time.monotonic(); k = 0
        while time.monotonic() - t < 600: d.s("function swarm:ripe"); k += 1; time.sleep(max(0, t + 10 * k - time.monotonic()))
        p.type("stop now"); time.sleep(3); moved = still(d); d.s("gamerule randomTickSpeed 3"); top = int((re.search(r"has (-?\d+)", d.s("scoreboard players get top ripe")) or [0, -1])[1]); wheat = d.chest(*c).get("wheat", 0) + sum(d.bag(m, "wheat") for m in NAMES); dirt = d.s.filled(f"fill {x} 63 {z} {x + 17} 63 {z + 17} glass replace dirt"); inchest = d.chest(*c); p.type("quit now"); p.end(20)
        ok = wheat >= 600 and dirt <= 5 and top < 12 and max(moved) < .3; good += ok; notes.append(f"{wheat} wheat, {dirt} soil turned to dirt, longest ripe about {top * 10} s, moved after the stop {moved}, chest {inchest}")
    d.lab.result("5.10", d10.__doc__, good == n, f"{good} of {n}", "600 wheat, at most 5 soil to dirt, nothing ripe for 2 minutes, nobody moves after the stop", notes)


def pond(d): x, z = d.place(14, 10); d.s(f"fill {x - 8} 58 {z - 8} {x + 21} 63 {z + 17} stone", f"fill {x} 61 {z} {x + 13} 63 {z + 9} water"); return x, z


def d11(d):
    "Four bots at a pond, 10 minutes"
    good, notes, n = 0, [], d.rounds or 2
    for i in range(n):
        x, z = pond(d); c = (x - 4, G, z - 4); put(d, "%d %d %d" % c, ["fishing_rod"] * 8); [d.give(m, {}, dirt=0) for m in NAMES]; d.s(*(f"scoreboard players set {m} caught 0" for m in NAMES)); p = d.boss(f"d5.11-{i}"); time.sleep(4); p.type("chest %d %d %d" % c); p.type(f"fish {x} 63 {z} {x + 13} 63 {z + 9} all"); t = time.monotonic(); close = 0
        while time.monotonic() - t < 600:
            u = [g.state()["pos"] for g in d.gs]; time.sleep(3); v = [g.state()["pos"] for g in d.gs]; st = [q for q, w in zip(u, v) if math.dist(q, w) < .05]; close += any(math.dist(q, w) < 1 for j, q in enumerate(st) for w in st[j + 1:]) and time.monotonic() - t > 30
        got = [int((re.search(r"has (-?\d+)", d.s(f"scoreboard players get {m} caught")) or [0, 0])[1]) for m in NAMES]; p.type("stop now"); time.sleep(3); lines = d.s.passed("entity @e[type=fishing_bobber]"); d.end(p); ok = sum(got) >= 60 and close <= 1 and not lines; good += ok; notes.append(f"{sum(got)} catches {got}, two at one place in {close} looks, a line in the water after the stop {lines}")
    d.lab.result("5.11", d11.__doc__, good == n, f"{good} of {n}", "60 catches, no two at one place, no line in the water 3 seconds after the stop", notes)


def d12(d):
    "Two build out of a chest, one farms and one fishes, then all go on"
    good, notes, n = 0, [], d.rounds or 2
    for i in range(n):
        fx, fz = field(d); px, pz = pond(d); x, z = d.place(); c = (x - 6, G, z - 4); put(d, "%d %d %d" % c, ["cobblestone 64", "cobblestone 64", "oak_planks 64", "oak_planks 64", "oak_slab 64", "oak_slab 64", "wheat_seeds 64", "wheat_seeds 64", "fishing_rod", "fishing_rod", "fishing_rod", "fishing_rod"]); d.s("gamerule randomTickSpeed 60", *(f"scoreboard players set {m} caught 0" for m in NAMES)); [d.give(m, {}, dirt=0) for m in NAMES]
        p = d.boss(f"d5.12-{i}"); time.sleep(4); p.type("chest %d %d %d" % c); p.type(f"farm {fx} 63 {fz} {fx + 17} 64 {fz + 17} Bot2"); p.type(f"fish {px} 63 {pz} {px + 13} 63 {pz + 9} Bot3"); p.type(f"build house.schem {x} {G} {z} Runner,Bot1"); t, late = d.done(p, 900); r = d.count("house", x, z); p.type(f"farm {fx} 63 {fz} {fx + 17} 64 {fz + 17} Runner,Bot1,Bot2"); idle = 0; mark = [int(g.do("mark all").split()[1]) for g in d.gs]; time.sleep(240)
        for g, m in zip(d.gs[:3], mark):
            rows = [q for q in g.ticks() if q[0] >= m + 600]; k = 0
            for j in range(0, len(rows) - 1200, 100): k = max(k, math.dist(rows[j][3], rows[j + 1199][3]) < .1 and len({(round(q[3][0]), round(q[3][2])) for q in rows[j:j + 1200:20]}) == 1)
            idle += k
        fish = sum(int((re.search(r"has (-?\d+)", d.s(f"scoreboard players get {m} caught")) or [0, 0])[1]) for m in NAMES); wheat = d.chest(*c).get("wheat", 0) + sum(d.bag(m, "wheat") for m in NAMES); d.s("gamerule randomTickSpeed 3"); d.end(p); ok = r == (226, 0) and wheat > 0 and fish > 0 and not idle; good += ok; notes.append(f"house {r} in {t:.0f} s, {wheat} wheat, {fish} fish, {idle} stood still for a minute afterwards")
    d.lab.result("5.12", d12.__doc__, good == n, f"{good} of {n}", "the house is right, both others give something, nobody is idle for more than a minute", notes)


def d13(d): houses(d, "5.13", "One bot builds the floor: slabs and carpets", "Bot1", d.rounds or 2, "all 28 right, nothing too many, within 5 minutes, no ground dug", 300, {"oak_slab": 22, "white_carpet": 8}, "floor", 28)


def d14(d):
    "The floor with 20 slabs in all"
    good, notes, n = 0, [], d.rounds or 2
    for i in range(n):
        x, z = d.place(); d.give("Bot1", {"oak_slab": 20, "white_carpet": 12}); p = d.boss(f"d5.14-{i}"); time.sleep(4); p.type(f"build floor.schem {x} {G} {z} Bot1"); n0, t0, why = len(p.lines), time.monotonic(), None
        while not why and time.monotonic() - t0 < 180: p.type("who"); why = p.wait(r"needs \d+ oak.slab|nobody can get to", 5, n0)  # what a job waits for stands in `who`
        time.sleep(3); first = d.count("floor", x, z); m = len(p.lines); d.s("give Bot1 oak_slab 12"); t = time.monotonic()
        while time.monotonic() - t < 60 and d.count("floor", x, z)[0] < 28: time.sleep(2)
        by = "by itself"
        if d.count("floor", x, z)[0] < 28: by = "after the same order again"; p.type(f"build floor.schem {x} {G} {z} Bot1"); d.done(p, 200)
        r = d.count("floor", x, z); d.end(p); ok = bool(why) and not re.search("get to|reach", why) and r == (28, 0); good += ok; notes.append(f"says {why!r} with {first[0]} right, then {r[0]} right and {r[1]} too many, {by}")
    d.lab.result("5.14", d14.__doc__, good == n, f"{good} of {n}", "says that it's out of oak_slab, and after 12 more the floor is finished", notes)


def pairs(d):
    """Two houses beside each other, one and two blocks apart, by one bot and by four. The first has to stand as it did"""
    good, notes, n = 0, [], 0
    f = (d.pack / "data/swarm/function/house.mcfunction").read_text(); wide = max(int(m[1]) for m in re.finditer(r"block ~(-?\d+) ~-?\d+ ~-?\d+ (?!air)\S+ run scoreboard players add right", f)) + 1
    for crew in ("all", "Bot1", "all"):
        for gap in (1, 2):
            n += 1; x, z = d.place(9 + wide + gap); [d.give(m, {k: math.ceil(v * 2.5) for k, v in HOUSE.items()}) for m in (NAMES if crew == "all" else [crew])]
            p = d.boss(f"d5.pairs-{n}"); p.wait("4|bots", 30); time.sleep(3); r = []
            for at in (x, x + wide + gap): p.type(f"build house.schem {at} {G} {z} {crew}"); t, late = d.done(p, 600); r.append(f"{t:.0f} s"); r.append(d.count("house", x, z))
            r.append(d.count("house", x + wide + gap, z)); dug = d.ground(); d.end(p); ok = r[1] == r[3] == r[4] == (226, 0) and dug == 0; good += ok
            notes.append(f"{crew}, {gap} apart: first {r[1]} in {r[0]}, after the second {r[3]} in {r[2]}, the second {r[4]}, {dug} dug")
            if not ok: wrong(d, "house", x, z); wrong(d, "house", x + wide + gap, z)
    d.lab.result("5.pairs", pairs.__doc__, good == n, f"{good} of {n}", "all six pairs right, nothing too many, no ground dug", notes)


CHECKS = {"5.pairs": pairs, **{f"5.{k}": globals()[f"d{k}"] for k in range(2, 15)}}
