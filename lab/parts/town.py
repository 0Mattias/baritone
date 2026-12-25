"""A hamlet out of one sentence, built by bots in real Minecraft: town [--bots 3] [--only houses] [--minutes 240] [--film].
lab/town holds the land before and after, as the town planner wrote them, and the boxes of its pieces. The land is put into a flat world with templates.
Every bot gets a box that is nobody else's, first the houses, then the rest in tiles, and builds it with a plain #build, storey by storey. The server hands out
exactly what a storey needs. At the end every block of the town is compared with the plan."""
import argparse, collections, gzip, io, math, pathlib, random, re, shutil, struct, subprocess, threading, time
from swarm import FLAT, G

here = pathlib.Path(__file__).parent.parent / "town"
OY = G - 28  # the town's street lies at 27 in the plan, and at 63 in the world
AIR = "air"
SETTINGS = {"chatDebug": "true", "allowInventory": "true", "buildIgnoreProperties": "open,north,south,east,west,up,down,signal_fire,lit", "allowParkour": "false", "renderPath": "false", "renderGoal": "false"}


# ---- files

class Grid:
    """x, y, z as in the plan"""
    def __init__(self, file):
        head, names, data = file.read_bytes().split(b"\n", 2); self.a = tuple(map(int, head.split()[2:8])); self.names = names.decode().split(";"); a = self.a
        self.w, self.h, self.l = a[3] - a[0] + 1, a[4] - a[1] + 1, a[5] - a[2] + 1; cells = []
        for n, c in struct.iter_unpack("<HI", data): cells += [n] * c
        self.cells = cells
    def __getitem__(self, p): x, y, z = p; a = self.a; return self.names[self.cells[((y - a[1]) * self.l + z - a[2]) * self.w + x - a[0]]] if a[0] <= x <= a[3] and a[1] <= y <= a[4] and a[2] <= z <= a[5] else AIR


def split(b):
    n, _, p = b.partition("["); return n, dict(q.split("=") for q in p.rstrip("]").split(",") if q)


class Nbt:
    def __init__(self): self.o = io.BytesIO()
    def head(self, k, n): self.o.write(struct.pack(">bH", k, len(n)) + n.encode())
    def int(self, n, v): self.head(3, n); self.o.write(struct.pack(">i", v))
    def short(self, n, v): self.head(2, n); self.o.write(struct.pack(">h", v))
    def text(self, n, v): self.head(8, n); self.o.write(struct.pack(">H", len(v)) + v.encode())
    def list(self, n, k, c): self.head(9, n); self.o.write(struct.pack(">bi", k, c))
    def end(self): self.o.write(b"\0")
    def save(self, f): f.parent.mkdir(parents=True, exist_ok=True); f.write_bytes(gzip.compress(self.o.getvalue(), 5))


def template(f, size, cells):
    """cells: {(x, y, z): block}"""
    names = {}; n = Nbt(); n.head(10, ""); n.int("DataVersion", 4189); n.list("size", 3, 3); n.o.write(struct.pack(">iii", *size))
    for b in cells.values(): names.setdefault(b, len(names))
    n.list("palette", 10, len(names))
    for b in names:
        k, props = split(b); n.text("Name", "minecraft:" + k)
        if props:
            n.head(10, "Properties")
            for q, v in props.items(): n.text(q, v)
            n.end()
        n.end()
    n.list("blocks", 10, len(cells)); one = b"\x09\0\x03pos\x03\0\0\0\x03"; two = b"\x03\0\x05state"
    n.o.write(b"".join(one + struct.pack(">iii", *p) + two + struct.pack(">i", names[b]) + b"\0" for p, b in cells.items()))
    n.list("entities", 10, 0); n.end(); n.save(f)


def schem(f, size, at):
    names = {AIR: 0}; data = bytearray()
    for y in range(size[1]):
        for z in range(size[2]):
            for x in range(size[0]):
                v = names.setdefault(at(x, y, z), len(names))
                while v > 127: data.append(v & 127 | 128); v >>= 7
                data.append(v)
    n = Nbt(); n.head(10, "Schematic"); n.int("Version", 2); n.int("DataVersion", 4189); n.short("Width", size[0]); n.short("Height", size[1]); n.short("Length", size[2]); n.int("PaletteMax", len(names)); n.head(10, "Palette")
    for b, i in names.items(): n.int("minecraft:" + b, i)
    n.end(); n.head(7, "BlockData"); n.o.write(struct.pack(">i", len(data)) + data); n.end(); n.save(f)


def item(b):
    n, p = split(b)
    if n in (AIR, "water") or n.endswith("_door") and p.get("half") == "upper" or p.get("half") == "upper" and n in ("tall_grass", "large_fern"): return None
    return n


def fits(real, want):
    """same, turned (the right block, but not as planned) or wrong"""
    if real == want: return "same"
    a, p = split(real); b, q = split(want)
    if a != b: return "same" if a in ("cave_air", "void_air") and b == AIR else "wrong"
    return "same" if all(p.get(k, v) == v for k, v in q.items() if k not in ("distance", "snowy", "waterlogged")) else "turned"


# ---- the run

class Town:
    def __init__(self, lab, a):
        self.lab, self.a = lab, a; self.old, self.new = Grid(here / "before.grid"), Grid(here / "after.grid"); w = self.new
        self.changed = [(x, y, z) for i, (m, n) in enumerate(zip(self.old.cells, w.cells)) if self.old.names[m] != w.names[n] for y, r in (divmod(i, w.w * w.l),) for z, x in (divmod(r, w.w),)]
        c = list(zip(*self.changed)); self.box = (min(c[0]) - 2, min(c[1]) - 3, min(c[2]) - 2, max(c[0]) + 2, max(c[1]) + 4, max(c[2]) + 2)
        self.pieces = [l.split("|") for l in (here / "pieces.txt").read_text().split("\n") if l]; self.middle = tuple(map(int, self.pieces[-1][3].split()))
        self.lock = threading.Lock(); self.reading = collections.defaultdict(threading.Lock); self.real = {}; self.base = {}; self.t0 = time.monotonic(); self.over = False; self.count = 0; self.film = open(lab.out / "film.txt", "w"); self.log = open(lab.out / "town.txt", "w")

    def say(self, s): self.lab.say(s); self.log.write(f"{time.monotonic() - self.t0:.1f} {s}\n"); self.log.flush()

    def land(self):
        s = self.s = self.lab.server("town", props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 12, "simulation-distance": 8}, heap="3G")
        pack = s.world / "datapacks/town"; (pack / "data/town/structure").mkdir(parents=True); (pack / "pack.mcmeta").write_text('{"pack":{"pack_format":61,"description":"town"}}')
        g = self.old; put = []
        for cx in range(0, g.w, 32):
            for cz in range(0, g.l, 32):
                cells = {}
                for y in range(g.a[1], g.a[4] + 1):
                    wy = y + OY; flat = "stone" if wy < G - 4 else "dirt" if wy < G - 1 else "grass_block" if wy == G - 1 else AIR
                    for z in range(cz, min(cz + 32, g.l)):
                        for x in range(cx, min(cx + 32, g.w)):
                            b = g[x, y, z]
                            if b != flat: cells[x - cx, y - g.a[1], z - cz] = b
                if cells: template(pack / f"data/town/structure/p{cx}_{cz}.nbt", (min(32, g.w - cx), g.h, min(32, g.l - cz)), cells); put.append((cx, cz))
        s.start(); mx, my, mz = self.middle
        s("gamerule randomTickSpeed 0", "gamerule keepInventory true", "gamerule doImmediateRespawn true", "gamerule spawnRadius 0", "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doFireTick false", "gamerule spectatorsGenerateChunks false", "time set 1000", "weather clear", "forceload add -16 -16 175 175"); time.sleep(12)
        for cx, cz in put: said = s(f"place template town:p{cx}_{cz} {cx} {g.a[1] + OY} {cz}"); assert "enerated" in said or "laced" in said or "oaded" in said, said
        s("kill @e[type=item]", f"setworldspawn {mx} {my + OY + 1} {mz}"); self.say(f"the land stands: {len(put)} pieces")

    def dump(self, g, box):
        x1, y1, z1, x2, y2, z2 = box
        with self.reading[g.name]: return {(x, y - OY, z): b for (x, y, z), b in g.dump(x1, y1 + OY, z1, x2, y2 + OY, z2).items()}

    def want(self, p): return self.new[p] if self.old[p] != self.new[p] else self.base.get(p, AIR)

    def wrong(self, g, box): d = self.dump(g, box); return [p for p, b in d.items() if fits(b, self.want(p)) == "wrong"], d

    def tiles(self):
        """Boxes for everything that isn't in a house"""
        houses = [tuple(map(int, p[2].split())) for p in self.pieces if p[1] == "house" and p[0].startswith("house")]; t = collections.defaultdict(list); inside = collections.defaultdict(list)
        for p in self.changed:
            h = next((i for i, b in enumerate(houses) if b[0] <= p[0] <= b[3] and b[2] <= p[2] <= b[5]), None)
            if h is None: t[p[0] // 14, p[2] // 14].append(p)
            else: inside[h].append(p)
        box = lambda c: tuple(min(q[i] for q in c) for i in range(3)) + tuple(max(q[i] for q in c) for i in range(3))
        return [(f"house {i + 1}", box(c)) for i, c in sorted(inside.items())], [(f"tile {k[0]}-{k[1]}", box(c)) for k, c in sorted(t.items(), key=lambda q: -len(q[1]))]

    def shutters(self, g, box, step):
        """Shutters are trapdoors. The builder leaves them shut, so he opens those of the last layer by hand, from on top of the wall"""
        x1, y1, z1, x2, y2, z2 = box; now = self.dump(g, box); shut = []
        for p, b in now.items():
            w = self.want(p)
            if "trapdoor" in b and split(b)[0] == split(w)[0] and split(b)[1].get("open") != split(w)[1].get("open") and (step == "rest" or p[1] == step - 1):
                dx, dz = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[split(w)[1]["facing"]]; shut.append((p, (p[0] - dx, p[1] + 1, p[2] - dz)))
        here = (g.state() or {"pos": (0, 0, 0)})["pos"]; done = 0
        if not shut: return
        while shut and time.monotonic() < self.end:
            shut.sort(key=lambda q: abs(q[1][0] - here[0]) + abs(q[1][2] - here[2])); p, (x, y, z) = shut.pop(0); here = (x, y, z)
            if step == "rest" or now.get((x, y, z), AIR) != AIR or now.get((x, y + 1, z), AIR) != AIR: continue
            g.say("#allowBreak false", "#allowPlace false", f"#goto {x} {y + OY} {z}")
            if g.until(lambda s: math.floor(s["pos"][0]) == x and math.floor(s["pos"][2]) == z and abs(s["pos"][1] - y - OY) < .3 and s["vel"][0] ** 2 + s["vel"][2] ** 2 < 1e-4, 7) is None: g.say("#stop"); continue
            g.say("#stop"); time.sleep(.1); st = g.state()["pos"]; dx, dy, dz = p[0] + .5 - st[0], p[1] + OY + .12 - st[1] - 1.62, p[2] + .5 - st[2]
            g.do(f"look {math.degrees(math.atan2(-dx, dz)):.2f} {math.degrees(math.atan2(-dy, math.hypot(dx, dz))):.2f}"); time.sleep(.15); g.do("click use"); time.sleep(.2); done += "open=true" in self.dump(g, (*p, *p))[p]
        g.say("#stop", "#allowBreak true", "#allowPlace true")
        if done: self.say(f"  {g.name} opened {done} shutters by hand")

    def build(self, g, name, box):
        """One box: first what has to go, then layer by layer from the bottom, and at the end once more whatever didn't work. What is wrong at the end"""
        t0 = time.monotonic(); x1, y1, z1, x2, y2, z2 = box; later = set(); stood = 0; full = [p for p in self.changed if x1 <= p[0] <= x2 and z1 <= p[2] <= z2]; own = set(full); f = f"{re.sub('[^a-z0-9-]', '', name)}.schem"
        self.say(f"{g.name} starts {name}: {x2 - x1 + 1} by {z2 - z1 + 1}, {len(full)} blocks to change")
        def due(p): return p[1] + (split(self.want(p))[1].get("hanging") == "true")  # a lantern can't hang before there is something above it
        for step in ["clear", *range(y1, y2 + 2), "rest", "rest", "rest"]:
            if step != 'clear' and self.a.shutters: self.shutters(g, box, step)
            tries = idle = 0
            while time.monotonic() < self.end:
                bad, now = self.wrong(g, box); air = lambda p: self.want(p) == AIR
                if step == "rest": later.clear()
                left = [p for p in bad if (air(p) if step == "clear" else step == "rest" or due(p) <= step and not (air(p) and p[1] > step)) and p not in later]
                if not left: break
                todo = set(left); top = max(p[1] for p in left) if step in ("clear", "rest") else min(step, y2); part = (x1, y1, z1, x2, top, z2); need = collections.Counter(filter(None, (item(self.want(p)) for p in left)))
                things = ["diamond_pickaxe", "diamond_axe", "diamond_shovel"] + [f"{k} {min(64, n - i)}" for k, c in need.most_common() for n in (c + min(6, c // 8 + 1),) for i in range(0, n, 64)]
                things = things[:35] + ["dirt 64"] * min(2, 36 - len(things[:35]))
                self.s(f"clear {g.name}", f"effect give {g.name} instant_health 1 4 true", f"effect give {g.name} saturation 1 10 true", *(f"item replace entity {g.name} {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {t}" for i, t in enumerate(things)))
                # what isn't its turn stays as it is
                self.count += 1; f = f"{re.sub('[^a-z0-9-]', '', name)}-{self.count}.schem"; schem(g.dir / "schematics" / f, (x2 - x1 + 1, top - y1 + 1, z2 - z1 + 1), lambda x, y, z: self.want(q) if (q := (x + x1, y + y1, z + z1)) in todo or q not in bads else now[q]) if (bads := set(bad)) else None
                m = g.mark(); g.say(f"#build {f} {x1} {y1 + OY} {z1}"); last, since, best = "", time.monotonic(), len(left); spot, still, seen = None, time.monotonic(), len(left); is_wrong = lambda: [p for p, b in self.dump(g, part).items() if p in todo and fits(b, self.want(p)) == "wrong"]
                while time.monotonic() < self.end:
                    l = g.wait(r"Done building|Unable to do it|again and again|Can't read|Cannot|not found", 1.5, m); n = len(is_wrong())
                    if n < best: best, since = n, time.monotonic()
                    if l: last = l; break
                    st = g.state(); t = time.monotonic()
                    if st and (spot is None or math.dist(spot, st["pos"]) > 1.8 or n < seen): spot, still = st["pos"], t
                    seen = n
                    if t - still > (5 if step != "clear" else 9) or t - since > 30:
                        last = "stood still"; stood += 1; self.say(f"  {g.name} stands still at {st and [round(c, 1) for c in st['pos']]}, {n} left: {[(p, now[p], self.want(p)) for p in is_wrong()[:3]]}")
                        g.say("#stop"); d = self.dump(g, box); y = round(st["pos"][1]) - OY if st else top
                        # to another place on what he has built, or on the ground beside it
                        up = [(x, h, z) for (x, h, z), b in d.items() if abs(h - y) < 2 and h > y1 and b == AIR and d.get((x, h + 1, z), AIR) == AIR and re.search("planks|log|stone|brick|dirt|grass_block|stem|andesite|mud", split(d.get((x, h - 1, z), AIR))[0]) and "stairs" not in d[x, h - 1, z] and 3 < abs(x - st["pos"][0]) + abs(z - st["pos"][2]) < 14] if st else []
                        x, h, z = random.choice(up) if up and idle < 2 else (x1 - 3 if stood % 2 else x2 + 3, None, z1 - 3 if stood % 4 < 2 else z2 + 3)
                        g.say("#allowBreak false", "#allowPlace false", f"#goto {x} {h + OY} {z}" if h is not None else f"#goto {x} {z}"); g.until(lambda s: abs(s["pos"][0] - x - .5) < 1.2 and abs(s["pos"][2] - z - .5) < 1.2, 9); g.say("#stop", "#allowBreak true", "#allowPlace true"); break
                g.say("#stop"); time.sleep(.2); after = is_wrong(); why = [c for c in g.chat(m) if re.search("Missing|found no way|Not allowed|Would fall|x Block|\\dx ", c)][-6:]
                self.say(f"  {g.name}, {name}, {step if isinstance(step, str) else f'layer {step - y1 + 1} of {y2 - y1 + 1}'}: {len(left)} to do, {len(after)} left, {time.monotonic() - t0:.0f} s. {last[-60:]}" + (" | " + " / ".join(w[-160:] for w in why) if after and why else ""))
                tries += 1; idle = idle + 1 if len(after) >= len(left) else 0
                if not after or idle >= 3 or tries >= 14: later.update(after); break
        bad, now = self.wrong(g, box); turned = [p for p, b in now.items() if fits(b, self.want(p)) == "turned"]
        self.say(f"{name} by {g.name}: {len(full) - sum(p in own for p in bad)} of {len(full)} right, {len(bad)} wrong in its box, {len(turned)} turned, {stood} times it stood still, {time.monotonic() - t0:.0f} s")
        for p in bad[:12]: self.say(f"    {p}: {now[p]}, planned {self.want(p)}")
        g.say("#stop"); return name, len(full), len(bad), len(turned), time.monotonic() - t0

    def lying(self, g):
        """A log that lies on the ground alone can only be placed against something beside it. So he puts dirt there first, and takes it away again"""
        bad, now = self.wrong(g, self.box); todo = {p: split(self.want(p))[1]["axis"] for p in bad if split(self.want(p))[1].get("axis") in ("x", "z")}
        while todo:
            p = min(todo); a = todo[p]; d = (1, 0) if a == "x" else (0, 1); row = [p]
            while (q := (row[-1][0] + d[0], p[1], row[-1][2] + d[1])) in todo: row.append(q)
            for q in row: del todo[q]
            ends = [(p[0] - d[0], p[1], p[2] - d[1]), (row[-1][0] + d[0], p[1], row[-1][2] + d[1])]; put = next((e for e in ends if now.get(e) == AIR), None)
            box = tuple(min(q[i] for q in row + ends) - (i != 1) for i in range(3)) + tuple(max(q[i] for q in row + ends) + (i != 1) for i in range(3))
            for what in ({put: "dirt"} if put else {}, {**({put: "dirt"} if put else {}), **{q: self.want(q) for q in row}}, {**{q: self.want(q) for q in row}, **({put: AIR} if put else {})}):
                if not what: continue
                n = {**self.dump(g, box), **what}; self.count += 1; f = f"lying-{self.count}.schem"; schem(g.dir / "schematics" / f, tuple(box[i + 3] - box[i] + 1 for i in range(3)), lambda x, y, z: n[x + box[0], y + box[1], z + box[2]])
                self.s(f"clear {g.name}", f"give {g.name} diamond_shovel", f"give {g.name} dirt 16", f"give {g.name} {item(self.want(p))} 16"); time.sleep(.5); m = g.mark(); g.say(f"#build {f} {box[0]} {box[1] + OY} {box[2]}"); g.wait("Done building|Unable to do it", 20, m); g.say("#stop")
        self.say(f"logs that lie: {[(p, self.want(p)) for p in self.wrong(g, self.box)[0] if 'axis' in self.want(p)]} still missing")

    # ---- the pictures and the record
    def watch(self, cam):
        n = 0; b = self.look; cx, cz = (b[0] + b[3]) / 2, (b[2] + b[5]) / 2; r = max(b[3] - b[0], b[5] - b[2]) * .5 + 14; clock = 1000.0; went = None; (cam.dir / "screenshots").mkdir(exist_ok=True)
        cam.do("gui off")
        while not self.over or went is None or n < went + 150:
            t = time.monotonic()
            if self.over and went is None: went = n
            done = 1 - len([p for p in self.changed if self.real and fits(self.real.get(p, AIR), self.want(p)) == "wrong"]) / len(self.changed); to = 1000 + 10500 * done + (0 if went is None else (n - went) * 18); clock += max(0, min(90, to - clock))
            w = math.radians(200 + n * .45); x, z = cx + r * math.cos(w), cz + r * math.sin(w); y = self.middle[1] + OY + 17
            yaw = math.degrees(math.atan2(-(cx - x), cz - z)); pitch = math.degrees(math.atan2(y - (self.middle[1] + OY + 5), math.hypot(cx - x, cz - z)))
            self.s(f"tp Camera {x:.3f} {y:.3f} {z:.3f} {yaw:.3f} {pitch:.3f}", f"time set {int(clock)}")
            try:
                time.sleep(.25); cam.do("render on"); time.sleep(.6 if n else 12); cam.do(f"shot t{n:05}.png"); time.sleep(.15); cam.do("render off"); n += 1
            except Exception as e: self.say(f"camera: {e!r}"); return
            time.sleep(max(0, (2.5 if went is None else .3) - time.monotonic() + t))
        self.say(f"{n} pictures")

    def record(self, cam, gs):
        """Every change of the town, and where the bots are"""
        while not self.over:
            t = time.monotonic()
            try:
                d = self.dump(cam, self.box); now = time.monotonic() - self.t0
                for p, b in d.items():
                    if self.real.get(p) != b and b != "?": self.real[p] = b; self.film.write(f"C {now:.1f} {p[0]} {p[1]} {p[2]} {b}\n")
                for _ in range(4):
                    for g in gs:
                        st = g.state()
                        if st: self.film.write(f"B {time.monotonic() - self.t0:.2f} {g.name} {st['pos'][0]:.2f} {st['pos'][1] - OY:.2f} {st['pos'][2]:.2f} {st['yaw']:.0f} {st['pitch']:.0f} {st['hp']:.0f}\n")
                    time.sleep(.4)
                self.film.flush()
            except Exception as e: self.say(f"record: {e!r}"); return


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("--bots", type=int, default=3); a.add_argument("--only", default=""); a.add_argument("--minutes", type=float, default=240); a.add_argument("--film", action="store_true"); a.add_argument("--shutters", action="store_true"); a.add_argument("--resume", default=""); a = a.parse_args(more)
    t = Town(lab, a); t.say(f"{len(t.changed)} blocks to change in {t.box}"); t.land(); gs = []
    for i in range(a.bots):
        g = lab.game(f"Bot{i + 1}", view=8, settings=SETTINGS, server=t.s, heap="1900M"); (g.dir / "schematics").mkdir(exist_ok=True); g.start().join(); t.s(f"gamemode survival {g.name}", f"tp {g.name} {t.middle[0] - 2 + 2 * i}.5 {t.middle[1] + OY + 3} {t.middle[2] + 4}.5"); gs.append(g)
    cam = lab.game("Camera", view=11, server=t.s, heap="2300M"); cam.size = (1280, 720); cam.options = {"graphicsMode": "1", "ao": "true", "entityShadows": "true", "mipmapLevels": "4", "maxFps": "30", "fov": "0.0"}; cam.start().join(); t.s("gamemode spectator Camera", f"tp Camera {t.middle[0]} {t.middle[1] + OY + 25} {t.middle[2]}"); time.sleep(8)
    t.base = t.dump(cam, t.box); t.real = dict(t.base); odd = [p for p, b in t.base.items() if fits(b, t.old[p]) != "same"]; t.say(f"the land differs from the plan's in {len(odd)} of {len(t.base)} blocks: " + "; ".join(f"{p} {t.base[p]} for {t.old[p]}" for p in odd[:8]))
    f = gzip.open(lab.out / "base.txt.gz", "wt"); f.writelines(f"{p[0]} {p[1]} {p[2]} {b}\n" for p, b in t.base.items() if b != AIR); f.close()
    if a.resume:  # where an earlier run has stopped: its recording says what stood where
        last = {}; loose = re.compile("trapdoor|door|torch|lantern|carpet|ladder|pane|fence|wall|poppy|cornflower|dandelion|allium|daisy|bluet|tulip|grass$|fern|campfire")
        for l in open(a.resume):
            if l[0] == "C": q = l.rstrip().split(" ", 5); last[int(q[2]), int(q[3]), int(q[4])] = q[5]
        s = t.s; s("gamerule doTileDrops false"); both = sorted(last.items(), key=lambda e: (bool(loose.search(split(e[1])[0])), e[0][1]))
        for _ in range(2): s(*(f"setblock {x} {y + OY} {z} {b}" for (x, y, z), b in both))
        s("gamerule doTileDrops true", "kill @e[type=item]"); time.sleep(5); now = t.dump(cam, t.box); t.real = dict(now); t.say(f"goes on where the run before has stopped, {sum(now.get(p) != b for p, b in last.items())} of {len(last)} blocks differ from there")
    t.end = time.monotonic() + a.minutes * 60; ts = [threading.Thread(target=t.record, args=(cam, gs), daemon=True)] + ([threading.Thread(target=t.watch, args=(cam,), daemon=True)] if a.film else [])
    houses, rest = t.tiles(); t.look = tuple(min(b[1][i] for b in (houses[:1] if a.only == 'house' else houses)) for i in range(3)) + tuple(max(b[1][i] for b in (houses[:1] if a.only == 'house' else houses)) for i in range(3, 6)); t.say(f"houses {houses}, the rest in {len(rest)} tiles"); told = []; start = time.monotonic()
    for q in ts: q.start()
    todo = list(houses if a.only == "houses" else houses[:1] if a.only == "house" else houses + rest); busy = {n: b for n, b in todo if n.startswith("house")}
    def go(g):
        while True:
            with t.lock:
                # nobody works in the box of a house that somebody else still builds
                j = next((j for j in todo if j[0].startswith("house") or not any(j[1][0] <= b[3] + 1 and b[0] - 1 <= j[1][3] and j[1][2] <= b[5] + 1 and b[2] - 1 <= j[1][5] for b in busy.values())), None)
                if not todo: return
                if j: todo.remove(j)
            if not j: time.sleep(1); continue
            try: told.append(t.build(g, *j))
            except Exception as e: import traceback; t.say(f"{g.name} on {j[0]}: {traceback.format_exc()}")
            with t.lock: busy.pop(j[0], None)
    def all_go():
        ws = [threading.Thread(target=go, args=(g,)) for g in gs]
        for w in ws: w.start()
        for w in ws: w.join()
    if a.resume: todo.clear(); busy.clear()
    all_go()
    for i in range(8):  # what somebody has trodden down or left behind
        if a.only: break
        bad, now = t.wrong(cam, t.box)
        if not bad: break
        t.say(f"once more around: {len(bad)} blocks, " + "; ".join(f"{p} {split(now[p])[0]} for {split(t.want(p))[0]}" for p in bad[:12])); k = collections.defaultdict(list)
        for p in bad: k[p[0] // 14, p[2] // 14].append(p)
        for c, ps in k.items(): todo.append((f"round {i + 1}, {c[0]}-{c[1]}", tuple(min(q[i] for q in ps) for i in range(3)) + tuple(max(q[i] for q in ps) for i in range(3))))
        all_go(); t.lying(gs[0])
    took = time.monotonic() - start; time.sleep(4); bad, now = t.wrong(cam, t.box); own = set(t.changed); kinds = collections.Counter(); turned = collections.Counter()
    for p in bad: kinds[("instead of " + split(t.want(p))[0] + ": " + split(now[p])[0]) if t.want(p) != AIR else "too many: " + split(now[p])[0]] += 1
    for p, b in now.items():
        if fits(b, t.want(p)) == "turned": q, w = split(b)[1], split(t.want(p))[1]; turned[split(b)[0] + " " + ",".join(k for k in w if q.get(k, w[k]) != w[k])] += 1
    f = gzip.open(lab.out / "end.txt.gz", "wt"); f.writelines(f"{p[0]} {p[1]} {p[2]} {b}\n" for p, b in now.items() if b != AIR); f.close()
    right = len(own) - sum(p in own for p in bad); t.over = True
    lab.result("town", "Bots build a hamlet from one sentence", not bad, f"{right} of {len(own)} blocks as planned after {took / 60:.1f} minutes with {a.bots} bots, {sum(p not in own for p in bad)} wrong beside them, {sum(turned.values())} right but turned", "all", [f"{k}: {n}" for k, n in kinds.most_common(40)] + [f"turned, {k}: {n}" for k, n in turned.most_common(20)] + [f"{n}: {w} wrong of {f}, {q} turned, {s:.0f} s" for n, f, w, q, s in told]); t.log.write("\n".join(map(str, lab.results[-1]["notes"])) + "\n"); t.log.close()
    for q in ts: q.join(900)
    t.film.close()
    if a.film: subprocess.run(["ffmpeg", "-v", "error", "-y", "-framerate", "30", "-i", str(cam.dir / "screenshots/t%05d.png"), "-c:v", "libx264", "-crf", "20", "-pix_fmt", "yuv420p", str(lab.out / "town.mp4")]); [shutil.copy(p, lab.out) for p in sorted((cam.dir / "screenshots").glob("t*.png"))[::60]]
