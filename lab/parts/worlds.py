"""Random real worlds, two builds side by side: WORLDS.md has the rules. worlds SEED[,SEED..] [--trips walk,mine], or worlds --part I --each N --base 5000001 [--trips ..].
Every trip ends in one line TRIP, a trip with trouble tells its story, and tools/worlds.py adds them up over all machines."""
import argparse, json, math, random, re, shutil, threading, time, traceback
from parts.circling import circles

BIOMES = ("plains", "forest", "jungle", "desert", "savanna", "badlands", "swamp", "windswept_hills", "jagged_peaks", "snowy_taiga", "dark_forest", "old_growth_pine_taiga", "stony_shore", "cherry_grove", "mangrove_swamp", "meadow", "ice_spikes", "wooded_badlands", "bamboo_jungle", "windswept_savanna", "grove", "birch_forest", "stony_peaks", "beach")
LOGS = [w + "_log" for w in ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "cherry", "mangrove")]
KIT = ("diamond_pickaxe", "diamond_axe", "diamond_shovel", "dirt 64", "cobblestone 64", "water_bucket")
NETHER = "execute in minecraft:the_nether run "
ORDER = ("DIED", "HURT", "CRASH", "CIRCLES", "STUCK", "WRONG", "GAVE UP", "LATE")
print_lock = threading.Lock()


def run(lab, more):
    a = argparse.ArgumentParser(allow_abbrev=False); a.add_argument("seeds", nargs="?", default=""); a.add_argument("--part", type=int, default=1); a.add_argument("--each", type=int, default=3); a.add_argument("--base", type=int, default=5000001); a.add_argument("--trips", default=""); a.add_argument("--view", type=int, default=10); a = a.parse_args(more)
    seeds = [int(x) for x in a.seeds.split(",")] if a.seeds else [a.base + (a.part - 1) * a.each + i for i in range(a.each)]; only = [t for t in a.trips.split(",") if t] or list(TRIPS)
    for seed in seeds:
        out = {}
        ts = [threading.Thread(target=world, args=(lab, seed, b, only, a.view, out)) for b in (("new", "old") if lab.jars["old"] else ("new",))]
        for t in ts: t.start()
        for t in ts: t.join()
        rows = {b: {t["trip"]: t for t in r} for b, r in out.items()}; both = [t for t in only if all(t in r and r[t]["trouble"] != "NOT FLOWN" for r in rows.values())]
        lab.result(f"world {seed}", "ten trips in a real world", None, "; ".join(f"{b}: " + (", ".join(f"{t} {r[t]['trouble']}" for t in both if r[t]["trouble"] != "fine") or "no trouble") for b, r in rows.items()) + f" (of {len(both)} trips)")


def world(lab, seed, b, only, view, out):
    r = out[b] = []; s = g = None
    try:
        k = 0 if b == "new" else 1
        s = lab.server(f"{b}-{seed}", props={"level-seed": seed, "server-port": 25565 + 10 * k, "rcon.port": 25665 + k, "view-distance": view + 1, "simulation-distance": 8}, heap="2500M"); pack = s.world / "datapacks/plans"; pack.parent.mkdir(parents=True, exist_ok=True); shutil.copytree(lab.src / "swarm/plans/datapack", pack, dirs_exist_ok=True); s.start()
        s("gamerule keepInventory true", "gamerule doImmediateRespawn true", "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule spawnRadius 0", "time set noon", "weather clear")
        g = lab.game(f"{b.capitalize()}{seed % 100000}", b, view=view, server=s, heap="2500M", settings={"elytraTermsAccepted": "true", "chatDebug": "true"}); (g.dir / "schematics").mkdir(exist_ok=True); shutil.copy(lab.src / "swarm/plans/house.schem", g.dir / "schematics"); g.start().join(seconds=120)
        w = World(lab, s, g, seed, b)
        for t in only:
            try: r.append(w.trip(t))
            except ConnectionError: r.append(w.crashed(t)); break
            except Exception as e: w.say(f"the lab's own script broke on {t}: {type(e).__name__} {e}"); lab.trace(traceback.format_exc()); r.append({"trip": t, "trouble": "NOT FLOWN", "why": str(e)})
    except Exception as e: lab.say(f"{b} {seed}: {type(e).__name__} {str(e)[:1500]}"); lab.trace(traceback.format_exc())
    finally:
        for x in (g, s):
            if x:
                try: x.stop()
                except Exception: pass


class World:
    def __init__(self, lab, s, g, seed, b):
        self.lab, self.s, self.g, self.seed, self.b = lab, s, g, seed, b; rnd = random.Random(seed); self.biome = BIOMES[seed % len(BIOMES)]
        self.way = {t: rnd.uniform(0, 2 * math.pi) for t in TRIPS}; self.off = {t: (rnd.randint(-250, 250), rnd.randint(-250, 250)) for t in TRIPS}
        m = re.search(r"\[(-?\d+), (-?\d+|~), (-?\d+)\]", s(f"execute positioned {rnd.randint(-3000, 3000)} 64 {rnd.randint(-3000, 3000)} run locate biome minecraft:{self.biome}")); self.x, self.z = (int(m[1]), int(m[3])) if m else (0, 0)
        self.down = None; self.say(f"world {seed}: {self.biome} at {self.x} {self.z}")

    def say(self, x): self.lab.say(f"{self.b} {self.seed}: {x}")

    # ---- places, the same for both builds
    def load(self, x, z, dim="overworld"):
        n = f"execute in minecraft:{dim} run "; self.s(n + "forceload remove all", n + f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}"); e = time.monotonic() + 60
        while time.monotonic() < e and "passed" not in self.s(f"execute in minecraft:{dim} if loaded {x} 64 {z}"): time.sleep(.3)

    def top(self, x, z):
        """How high the ground is, or None over water, lava and the like"""
        self.s("kill @e[type=marker]", f"execute positioned {x} 0 {z} positioned over motion_blocking_no_leaves run summon marker ~ ~ ~"); m = re.search(r"d, (-?[\d.]+)d,", self.s("data get entity @e[type=marker,limit=1] Pos"))
        if not m: return None
        y = round(float(m[1])); bad = ("water", "lava", "powder_snow", "magma_block", "cactus", "#minecraft:leaves"); return None if any(self.s.passed(f"block {x} {y - 1} {z} {b}") for b in bad) or not self.s.passed(f"block {x} {y} {z} #minecraft:replaceable") or y > 250 else y

    def land(self, t):
        """Dry ground near this trip's place"""
        for i in range(24):
            x, z = self.x + self.off[t][0] + 60 * (i % 4), self.z + self.off[t][1] + 60 * (i // 4); self.load(x, z); y = self.top(x, z)
            if y is not None: return x, y, z

    def open_nether(self, t, ground=False):
        """An open place in the Nether. ground: with something to stand on"""
        for i in range(16):
            x, z = self.x // 8 + self.off[t][0] + 48 * (i % 4), self.z // 8 + self.off[t][1] + 48 * (i // 4); self.load(x, z, "the_nether")
            for y in range(100, 38, -6):
                if "passed" not in self.s(NETHER + f"execute if blocks {x - 2} {y - 1} {z - 2} {x + 2} {y + 3} {z + 2} {x - 2} 200 {z - 2} all"): continue
                if not ground: return x, y, z
                for k in range(y - 1, 31, -1):
                    if "passed" not in self.s(NETHER + f"execute if block {x} {k} {z} air"): break
                if "passed" in self.s(NETHER + f"execute unless block {x} {k} {z} #minecraft:replaceable unless block {x} {k} {z} lava unless block {x} {k} {z} magma_block") and all("passed" not in self.s(NETHER + f"execute if block {x + i} {j} {z + l} {b}") for i in (-1, 0, 1) for l in (-1, 0, 1) for j in (k, k + 1) for b in ("lava", "fire")): return x, k + 1, z

    # ---- a trip
    def kit(self, *more):
        n = self.g.name; self.g.say("#stop", "#sel clear", "#set reset all", "#set elytraTermsAccepted true", "#set chatDebug true"); self.s(f"gamemode survival {n}", f"clear {n}", "kill @e[type=item]", f"effect clear {n}", f"effect give {n} instant_health 1 10 true", f"effect give {n} saturation 1 10 true")
        for i, k in enumerate((*KIT, *more)): self.s(f"item replace entity {n} {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {k}")

    def put(self, x, y, z, dim="overworld"): self.s(f"effect give {self.g.name} resistance 4 4 true", f"execute in minecraft:{dim} run tp {self.g.name} {x}.5 {y} {z}.5"); self.g.until(lambda q: dim in q["dim"] and self.g.do("screen") not in ("loading", "connecting"), 40); time.sleep(4.5)

    def dump(self, x1, y1, z1, x2, y2, z2):
        """{(x, y, z): block} as his own game sees it"""
        f = self.g.dir / "box.txt"; self.g.do(f"dump {x1} {y1} {z1} {x2} {y2} {z2} {f}"); cells = []
        for l in f.read_text().split("\n"):
            if l: n, b = l.split(" ", 1); cells += [b] * int(n)
        return dict(zip(((x, y, z) for y in range(y1, y2 + 1) for z in range(z1, z2 + 1) for x in range(x1, x2 + 1)), cells))

    def around(self, at):
        """What stands around him, layer by layer from two below his feet: rows from north to south, west to east"""
        x, y, z = (math.floor(c + .01) for c in at); b = self.dump(x - 2, y - 2, z - 2, x + 2, y + 3, z + 2); key = {"air": ".", "cave_air": "."}; out = []
        for j in range(y - 2, y + 4):
            for k in range(z - 2, z + 3):
                for i in range(x - 2, x + 3): key.setdefault(b[i, j, k], chr(65 + len(key) - 2))
            out.append(f"y{j - y:+d} " + "/".join("".join(key[b[i, j, k]] for i in range(x - 2, x + 3)) for k in range(z - 2, z + 3)))
        return f"around {x} {y} {z}: " + "  ".join(out) + "; " + ", ".join(f"{v} {k}" for k, v in key.items() if v != ".")

    def house(self):
        """The blocks of the house that aren't right, and what stands there"""
        x, y, z = self.site; b = self.dump(x, y, z, x + 8, y + 4, z + 8); bad = []
        for l in (self.lab.src / "swarm/plans/datapack/data/swarm/function/house.mcfunction").read_text().split("\n"):
            m = re.match(r"execute if block ~(\d+) ~(\d+) ~(\d+) minecraft:(\w+)(?:\[(.*?)\])? run .*right", l)
            if m:
                i, j, k = int(m[1]), int(m[2]), int(m[3]); h = b.get((x + i, y + j, z + k), "?")
                if h.split("[")[0] != m[4] or not all(q in h for q in (m[5] or "").split(",")): bad.append(f"{i} {j} {k} {m[4]}, is {h}")
        return bad

    def broken(self):
        """All blocks he broke so far, by the game's own statistics"""
        self.s("save-all"); time.sleep(1); f = list((self.s.world / "stats").glob("*.json")); d = json.loads(f[0].read_text())["stats"].get("minecraft:mined", {}) if f else {}; return sum(d.values()), d

    def count(self, item): m = re.search(r"Found (\d+)", self.s(f"clear {self.g.name} {item} 0")); return int(m[1]) if m else 0

    def trip(self, t):
        limit, f = TRIPS[t]; self.note = {}; start = f(self)
        if start is None: self.say(f"TRIP {json.dumps(dict(seed=self.seed, build=self.b, trip=t, trouble='NOT FLOWN'))}"); return {"trip": t, "trouble": "NOT FLOWN"}
        said, there, wrong = start
        g, dug0 = self.g, self.broken(); mark, k, t0 = g.mark(), int(g.do(f"mark {t}").split()[1]), time.monotonic()
        for l in said: g.say(l) if isinstance(l, str) else l()
        end, still, at, asked = "LATE", 0, None, t0
        near, most = (2.5, 90) if t in ("mine", "trees", "build", "farm") else (6, 45); since = t0
        while time.monotonic() - t0 < limit:
            time.sleep(.25); st = g.state()
            if st is None: continue
            if "d" in st["flags"] or st["hp"] <= 0 or self.died(k): end = "DIED"; break
            if there(st): end = "fine"; break
            now = time.monotonic()
            if at is None or math.dist(at, st["pos"]) > near: at, since = st["pos"], now
            if t in ("fly", "nether"):
                if any("Done :)" in l for l in g.chat(mark)): end = "OVER"; break
            if now - asked > 6 and now - since > 5 and now - t0 > 8:
                asked, m2 = now, g.mark(); g.say("#proc")
                if g.wait("No process in control", 2, m2): end = "OVER"; break
            if now - since > most: end = "STUCK"; break
        seconds = time.monotonic() - t0; g.say("#stop"); time.sleep(.7); rows = [q for q in g.ticks() if q[0] >= k]; chat = [l for l in g.chat(mark) if "> proc" not in l and "No process in control" not in l]
        extra = []
        if t == "build": bad = self.house(); self.note["right"] = 226 - len(bad); extra = [f"not right {bad[:12]}"] if bad else []
        if end != "fine" and rows: extra.append(self.around(rows[-1][3]))
        dug = self.broken(); kinds = {n[10:]: v - dug0[1].get(n, 0) for n, v in dug[1].items() if v > dug0[1].get(n, 0)}
        if end in ("OVER", "fine"):
            w = wrong(rows)
            if w: self.note["wrong"] = w
            end = "WRONG" if w and (end == "fine" or any(re.search(r"Done|All done", l) for l in chat[-6:])) else "GAVE UP" if w else "fine"
        hurt = [(i, p[7] - q[7]) for i, (p, q) in enumerate(zip(rows, rows[1:])) if q[7] < p[7]]; lost = round(sum(h for _, h in hurt), 1); log = g.log.since(mark)
        found = {end} - {"fine"}
        if any("d" in q[10] for q in rows): found.add("DIED")
        if lost >= 6: found.add("HURT")
        if re.search(r"\tat baritone\.", log) or any(q[2] > 1000 for q in rows[60:]): found.add("CRASH")
        if t in ("fly", "nether") and circles(rows): found.add("CIRCLES")
        trouble = min(found, key=ORDER.index) if found else "fine"
        d = dict(seed=self.seed, build=self.b, trip=t, trouble=trouble, all=sorted(found, key=ORDER.index), seconds=round(seconds), lost=lost, dug=dug[0] - dug0[0], biome=self.biome, at=[round(c) for c in rows[-1][3]] if rows else None, start=[round(c) for c in rows[0][3]] if rows else None, **self.note)
        self.say("TRIP " + json.dumps(d))
        if trouble != "fine":
            worst = [f"{h:.0f} at {tuple(round(c, 1) for c in rows[i][3])} {rows[i][10]!r}" for i, h in sorted(hurt, key=lambda q: -q[1])[:4]]; slow = max((q[2], q[0]) for q in rows[60:]) if len(rows) > 60 else None
            self.say(f"STORY {t} {trouble}: typed {[l for l in said if isinstance(l, str)]}; hurt {worst}; slowest tick {slow}; broke {dict(sorted(kinds.items(), key=lambda q: -q[1])[:8])}; {'; '.join(extra)}; every 5 s: " + " ".join("%.0f,%.0f,%.0f" % q[3] for q in rows[-2400::100]) + "; chat: " + " | ".join(self.short(chat))[-1800:])
            e = re.search(r"\n[^\n]*(?:Exception|Error)[^\n]*(?:\n[^\n]*){0,12}", log) if "\tat baritone." in log else None
            if e: self.say("LOG " + e[0][:1500])
        return d

    def died(self, k):
        r = self.g.ticks()[-40:] if time.monotonic() % 2 < .3 else []; return any("d" in q[10] and q[0] >= k for q in r)

    def crashed(self, t): self.say("TRIP " + json.dumps(dict(seed=self.seed, build=self.b, trip=t, trouble="CRASH", all=["CRASH"], biome=self.biome))); self.say("LOG " + self.g.log.since(0)[-3000:]); return {"trip": t, "trouble": "CRASH"}

    @staticmethod
    def short(chat):
        """The same line many times once, with its count"""
        out = []
        for l in (l.replace("[Baritone] ", "") for l in chat):
            q = re.sub(r"-?\d+(\.\d+)?", "#", l)
            hit = next((o for o in out[-8:] if o[1] == q), None)
            if hit: hit[2] += 1; hit[0] = l
            else: out.append([l, q, 1])
        return [(f"{n} x " if n > 1 else "") + l[:200] for l, _, n in out[-24:]]


def way(w, t, x, z, far): return round(x + far * math.cos(w.way[t])), round(z + far * math.sin(w.way[t]))
def flat_off(rows, x, z): return math.dist((rows[-1][3][0], rows[-1][3][2]), (x, z))


def walk(w, t="walk", far=500):
    p = w.land(t)
    if not p: return None
    w.kit(); w.put(*p); gx, gz = way(w, t, p[0], p[2], far)
    return [f"#goto {gx} {gz}"], lambda st: math.floor(st["pos"][0]) == gx and math.floor(st["pos"][2]) == gz, lambda r: "" if flat_off(r, gx + .5, gz + .5) < 2 else f"{flat_off(r, gx, gz):.0f} blocks from the goal"


def down(w):
    p = w.land("down")
    if not p: return None
    w.kit(); w.put(*p); w.down = p
    return ["#goto -40"], lambda st: math.floor(st["pos"][1] + .1) == -40, lambda r: "" if abs(r[-1][3][1] + 40) < 1.5 else f"at y {r[-1][3][1]:.0f}"


def up(w):
    """From where 'down' ended, if it got below y 0. Else from a room of its own under the same place, so that both builds have a way to go"""
    if not w.down: return None
    x, y, z = w.down; w.kit(); n = w.g.name; w.load(x, z); w.s(f"fill {x - 1} -40 {z - 1} {x + 1} -38 {z + 1} air", f"fill {x - 2} -41 {z - 2} {x + 2} -41 {z + 2} deepslate"); w.put(x, -40, z)
    return [f"#goto {x} {y} {z}"], lambda st: tuple(math.floor(c + .01) for c in st["pos"]) == (x, y, z), lambda r: "" if math.dist(r[-1][3], (x + .5, y, z + .5)) < 2 else f"{math.dist(r[-1][3], (x, y, z)):.0f} blocks from the goal"


def dig(w, t, blocks, items, n):
    p = w.land(t)
    if not p: return None
    w.kit(); w.put(*p); have = lambda: sum(w.count(i) for i in items); last = {"n": 0, "t": 0.}
    def there(st):
        if time.monotonic() - last["t"] > 1: last["n"], last["t"] = have(), time.monotonic()
        return last["n"] >= n
    def wrong(r): got = have(); w.note["got"] = got; return "" if got >= n else f"{got} of {n}"
    return ["#mine " + str(n) + " " + " ".join(blocks)], there, wrong


def mine(w): return dig(w, "mine", ("iron_ore", "deepslate_iron_ore"), ("raw_iron",), 12)
def trees(w): return dig(w, "trees", LOGS, LOGS, 16)


def build(w):
    # as settings come he only uses the hotbar, so all that the house needs is there: 81 cobblestone, 64 planks, 81 slabs
    p = w.land("build")
    if not p: return None
    x, y, z = w.site = p; w.kit("oak_planks 64", "oak_slab 64", "oak_slab 64"); w.s(f"item replace entity {w.g.name} hotbar.5 with cobblestone 64", f"item replace entity {w.g.name} inventory.0 with water_bucket"); w.put(x - 4, max(y, w.top(x - 4, z - 4) or y), z - 4)
    m = re.search(r"cloned (\d+) block", w.s(f"clone {x} {y} {z} {x + 8} {y + 3} {z + 8} {x} 310 {z} masked")); w.s(f"fill {x} 310 {z} {x + 8} 313 {z + 8} air"); w.note["inside"] = int(m[1]) if m else 0
    def wrong(r):
        w.s(f"execute positioned {x} {y} {z} run function swarm:house"); q = re.search(r"has (-?\d+)", w.s("scoreboard players get right swarm")); n = int(q[1]) if q else 0; w.note["right"] = n; return "" if n >= 221 else f"{n} of 226 right"
    return [f"#build house.schem {x} {y} {z}"], lambda st: False, wrong


def farm(w):
    p = w.land("farm")
    if not p: return None
    x, y, z = p; w.kit("wheat_seeds 32"); w.s(f"fill {x} {y} {z} {x + 8} {y + 6} {z + 8} air", f"fill {x - 1} {y - 2} {z - 1} {x + 9} {y - 1} {z + 9} dirt", f"fill {x} {y - 1} {z} {x + 8} {y - 1} {z + 8} farmland[moisture=7]", f"setblock {x + 4} {y - 1} {z + 4} water", f"fill {x} {y} {z} {x + 8} {y} {z + 8} wheat[age=7]", f"setblock {x + 4} {y} {z + 4} air", f"fill {x - 3} {y - 1} {z} {x - 2} {y - 1} {z + 2} stone", f"fill {x - 3} {y} {z} {x - 2} {y + 2} {z + 2} air"); w.put(x - 2, y, z + 1); last = {"t": 0., "n": 0}
    def there(st):
        if time.monotonic() - last["t"] > 1: last["n"], last["t"] = w.count("wheat"), time.monotonic()
        return last["n"] >= 80
    def wrong(r): n = w.count("wheat"); w.note["got"] = n; return "" if n >= 72 else f"{n} of 80 wheat"
    return ["#farm 14"], there, wrong


def wings(w, t, p, goal, dim):
    w.kit(); n = w.g.name; w.s(f"item replace entity {n} armor.chest with elytra", f"give {n} firework_rocket 320")
    if dim not in w.g.state()["dim"]: w.s(f"effect give {n} fire_resistance 12 0 true"); w.put(*p, dim); w.s(f"effect clear {n}")
    w.note["from"] = p
    return [f"#goal {goal[0]} {goal[1]}", lambda: w.s(f"execute in minecraft:{dim} run tp {n} {p[0]}.5 {p[1]} {p[2]}.5"), "#elytra"], lambda st: False, lambda r: "" if flat_off(r, *goal) <= 150 else f"{flat_off(r, *goal):.0f} blocks from the goal"


def soar(w):
    p = w.land("fly")
    return p and wings(w, "fly", (p[0], p[1] + 60, p[2]), way(w, "fly", p[0], p[2], 1200), "overworld")


def nether(w):
    p = w.open_nether("nether", True)
    return p and wings(w, "nether", p, way(w, "nether", p[0], p[2], 1000), "the_nether")


def hell(w):
    p = w.open_nether("hell", True)
    if not p: return None
    w.kit(); w.put(*p, "the_nether"); gx, gz = way(w, "hell", p[0], p[2], 250)
    return [f"#goto {gx} {gz}"], lambda st: math.floor(st["pos"][0]) == gx and math.floor(st["pos"][2]) == gz, lambda r: "" if flat_off(r, gx + .5, gz + .5) < 2 else f"{flat_off(r, gx, gz):.0f} blocks from the goal"


TRIPS = {"walk": (180, walk), "down": (180, down), "up": (240, up), "mine": (300, mine), "trees": (240, trees), "build": (420, build), "farm": (60, farm), "fly": (200, soar), "nether": (200, nether), "hell": (180, hell)}
