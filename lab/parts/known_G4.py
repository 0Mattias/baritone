"""Several bots build one thing together, with the real controller: known_G4 [--kinds house,mix] [--crews 4,1] [--bots 4] [--n 6] [--first 0] [--minutes 25] [--small] [--limit 420]
Every seed is a plan of its own. It's set up by commands first and read from there, so a block counts only the way the game itself has it. Each crew builds the same plan, on two layers of polished andesite.
Counted: right, wrong, left beside it, dug out of the ground, seconds, how long each stood still and with what to do, who was hurt or ends up shut in"""
import argparse, collections, gzip, json, math, os, random, re, shutil, statistics, threading, time
from lab import Game, OPTIONS
from swarm import *

ALL = ["Runner", *(f"Bot{i}" for i in range(1, 8))]
SOLID = ["cobblestone", "oak_planks", "stone_bricks", "glass", "oak_log[axis=y]", "oak_log[axis=x]", "oak_log[axis=z]"]
TURNED = ["oak_slab[type=bottom]", "oak_slab[type=top]", "oak_stairs[facing=west]", "oak_stairs[facing=north,half=top]", "oak_stairs[facing=south]", "oak_stairs[facing=east,half=top]", "furnace[facing=north]", "furnace[facing=east]", "chest[facing=south]"]


def mix(seed):
    """A heap of everything, every block with another one beside or below it. 6x5x6 at most"""
    r = random.Random(5000 + seed); w, h, l = r.randint(3, 6), r.randint(2, 5), r.randint(3, 6); dense = .45 + .5 * r.random(); kinds = r.sample(SOLID, 2) + r.sample(TURNED, r.randint(1, 3)); b = {}
    for y in range(h):
        for x in range(w):
            for z in range(l):
                if r.random() < dense and (y == 0 or any(q in b for q in ((x, y - 1, z), (x - 1, y, z), (x, y, z - 1)))):
                    s = r.choice(kinds)
                    if s.startswith("chest") and any(b.get(q, "").startswith("chest") for q in ((x - 1, y, z), (x, y, z - 1))): s = kinds[0]
                    b[x, y, z] = s
    b.setdefault((0, 0, 0), kinds[0]); b.setdefault((w - 1, 0, l - 1), kinds[0]); return b


def house(seed):
    """Floor, walls with corners of logs, a door, windows, chests and torches, a stair up when it has two storeys, a gable of stairs or a flat roof with a rim. 6x5x6 to 14x8x14"""
    r = random.Random(9000 + seed); w, l = r.randint(6, 14), r.randint(6, 14); two = r.random() < .4; gable = not two and l <= 9; b = {}; wall = r.choice(("oak_planks", "cobblestone", "stone_bricks")); top = 6 if two else 3
    for x in range(w):
        for z in range(l):
            b[x, 0, z] = "cobblestone"; edge = x in (0, w - 1) or z in (0, l - 1)
            for y in range(1, top + 1):
                if edge: b[x, y, z] = "oak_log[axis=y]" if x in (0, w - 1) and z in (0, l - 1) else wall
            if two and not edge: b[x, 3, z] = "oak_planks"
    d = r.randint(2, w - 3); b[d, 1, 0], b[d, 2, 0] = "oak_door[facing=south,half=lower]", "oak_door[facing=south,half=upper]"
    for x in range(2, w - 2, 3):
        for y in ((2, 5) if two else (2,)): b[x, y, l - 1] = "glass"; (y == 5) and b.__setitem__((x, y, 0), "glass")
    for z in range(2, l - 2, 3):
        for x in (0, w - 1): b[x, 2, z] = "glass"
    if two:
        for i in range(3): b[1 + i, 1 + i, l - 2] = "oak_stairs[facing=east]"; b.pop((1 + i, 3, l - 2), None) if i < 2 else None
    b[w - 2, 1, 1] = "chest[facing=west]"; b[w - 2, 1, 3] = "furnace[facing=west]"; b[1, 2, 1] = "wall_torch[facing=south]"
    if two: b[1, 4, 1] = "chest[facing=south]"; b[w - 2, 5, 2] = "wall_torch[facing=west]"
    if gable:
        k = 0
        while 2 * k < l - 1:
            for x in range(w): b[x, top + 1 + k, k] = "oak_stairs[facing=south]"; b[x, top + 1 + k, l - 1 - k] = "oak_stairs[facing=north]"
            for z in range(k + 1, l - 1 - k): b[0, top + 1 + k, z] = b[w - 1, top + 1 + k, z] = wall
            k += 1
        if l % 2:
            for x in range(w): b[x, top + 1 + k, l // 2] = "oak_slab[type=bottom]"
    else:
        for x in range(w):
            for z in range(l): b[x, top + 1, z] = "oak_slab[type=bottom]" if x in (0, w - 1) or z in (0, l - 1) else "oak_planks"
    return b


KINDS = {"house": house, "mix": mix}


def schem(blocks):
    """The second version of Sponge's format, as data/plans/make.py writes it"""
    w, h, l = (max(p[i] for p in blocks) + 1 for i in range(3)); head = lambda kind, name: bytes([kind]) + len(name).to_bytes(2, "big") + name.encode(); names = ["air", *sorted(set(blocks.values()))]
    data = bytes(names.index(blocks.get((x, y, z), "air")) for y in range(h) for z in range(l) for x in range(w))
    out = head(10, "Schematic") + head(3, "Version") + (2).to_bytes(4, "big") + head(3, "DataVersion") + (4189).to_bytes(4, "big") + b"".join(head(2, k) + v.to_bytes(2, "big") for k, v in (("Width", w), ("Height", h), ("Length", l)))
    return gzip.compress(out + head(10, "Palette") + b"".join(head(3, "minecraft:" + n) + i.to_bytes(4, "big") for i, n in enumerate(names)) + b"\0" + head(7, "BlockData") + len(data).to_bytes(4, "big") + data + b"\0", mtime=0)


def items(blocks):
    c = collections.Counter()
    for s in blocks.values():
        if "half=upper" not in s: c[s.split("[")[0].replace("wall_torch", "torch")] += 2 if "type=double" in s else 1
    return c


def shut(cells, pos, box):
    """Whether there's no way out of the building from there, on foot or through a hole that a player fits in. Doors are open to him"""
    free = lambda p: re.match(r"air|cave_air|.*torch|.*carpet|.*_door", cells.get(p, "stone")); at = tuple(int(v // 1) for v in (pos[0], pos[1] + .6, pos[2])); seen, todo = {at}, [at]
    while todo:
        x, y, z = todo.pop()
        if not (box[0] <= x <= box[3] and y <= box[4] and box[2] <= z <= box[5]): return False
        for d in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, 1, 0), (0, -1, 0)):
            p = (x + d[0], y + d[1], z + d[2])
            if p not in seen and free(p) and (free((p[0], p[1] + 1, p[2])) or free((p[0], p[1] - 1, p[2]))): seen.add(p); todo.append(p)
    return True


def late_last(q): return "torch" in q[1] or "door" in q[1], q[0][1], q[0]


class Yard:
    step, share, at, room = 40, 1.4, -40, (16, 14, 16)  # from one build to the next, how much of what it takes each one gets, where the plan is put up, and the room there

    def __init__(self, lab, a):
        self.lab, self.a, self.names, self.spot = lab, a, ALL[:a.bots], 0
        s = self.s = lab.server("flat", props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 6, "simulation-distance": 6}, heap="2G").start(); s(*RULES, f"setworldspawn 0 {G} 0", "gamerule commandModificationBlockLimit 1000000")  # the yard of a castle and a keep together is more than 32768 blocks
        ms = float(os.environ.get("MS", 0)); self.far = None  # everybody that far away from it, there and back
        if ms:
            from batch import Slow
            self.far = Slow(lab, ms / 2)
        self.plans = lab.work / "plans"; self.plans.mkdir(parents=True, exist_ok=True); self.gs = []
        if a.small: Game.size = (320, 240); OPTIONS["maxFps"] = "30"
        for n in self.names:
            g = lab.game(n, view=6, settings={"swarmPlanner": "127.0.0.1:4747", "chatDebug": "true"}, server=s, heap="450M" if a.small else "1500M", jvm=("-Xms128M", "-XX:-UseG1GC", "-XX:+UseSerialGC", "-Xss512k") if a.small else ()); (g.dir / "schematics").mkdir(exist_ok=True); g.start().join(self.far and self.far.address); self.gs.append(g)

    def plan(self, kind, seed):
        """The plan as the game has it once it stands: its blocks by their full names, and the file for everybody"""
        want = KINDS[kind](seed); s, x, z = self.s, self.at, 0; X, Y, Z = self.room; s(f"forceload add {x} {z} {x + X} {z + Z}", *(f"tp {n} {x - 4}.5 {G} {z + i}.5 -90 0" for i, n in enumerate(self.names)), "(2 s)", f"fill {x - 2} {G} {z - 2} {x + X} {G + Y} {z + Z} air", f"fill {x - 2} {G - 1} {z - 2} {x + X} {G - 1} {z + Z} polished_andesite")
        late = lambda q: ("torch" in q[1], q[0][1], q[0]); s(*(f"setblock {x + p[0]} {G + p[1]} {z + p[2]} {b}" for p, b in sorted(want.items(), key=late))); time.sleep(1.5)
        w, h, l = (max(p[i] for p in want) + 1 for i in range(3)); c = self.gs[0].dump(x, G, z, x + w - 1, G + h - 1, z + l - 1); there = {(p[0] - x, p[1] - G, p[2] - z): b for p, b in c.items() if b != "air"}
        lost = set(want) - set(there)
        if lost: self.lab.say(f"  the plan {kind} {seed} lacks {[(p, want[p]) for p in sorted(lost)[:4]]} where the game took them out")
        s(f"fill {x - 2} {G} {z - 2} {x + X} {G + Y} {z + Z} air", "kill @e[type=item]"); name = f"{kind}{seed}"; f = schem(there)
        for d in (self.plans, *(g.dir / "schematics" for g in self.gs)): (d / f"{name}.schem").write_bytes(f)
        return name, there, (w, h, l)

    def build(self, kind, seed, crew):
        name, want, (w, h, l) = self.plan(kind, seed); s, names = self.s, self.names[:crew]; self.spot += 1; x, z = self.step * self.spot, 0
        s(f"forceload add {x - 10} {z - 10} {x + w + 10} {z + l + 10}", "(1 s)", *(f"tp {n} {x - 5}.5 {G} {z + 1.5 * i + .5:.1f} -90 0" for i, n in enumerate(self.names)), "(3 s)", f"fill {x - 8} 62 {z - 8} {x + w + 7} 63 {z + l + 7} polished_andesite", "kill @e[type=item]", "(1.5 s)"); need = items(want)
        for i, n in enumerate(self.names):
            things = ["diamond_pickaxe", "diamond_axe", "diamond_shovel", "dirt 32"]
            for k, v in [] if os.environ.get("STOCK") else sorted(need.items(), key=lambda q: q[1]):  # of what it takes most nobody has to carry all, but there are only 36 slots
                v = math.ceil(v * self.share) + 2
                while v > 0: things.append(f"{k} {min(v, 64)}"); v -= 64
            s(f"clear {n}", f"effect give {n} instant_health 1 10 true"); n in names and s(*(f"item replace entity {n} {'hotbar.' + str(i) if i < 9 else 'inventory.' + str(i - 9)} with {t}" for i, t in enumerate(things[:36])))
        if os.environ.get("FOOD"): s("difficulty normal", *(f"item replace entity {n} inventory.26 with bread 32" for n in names), *(f"effect clear {n}" for n in names))  # nobody heals by itself, as it is in a real world
        chests = []
        if os.environ.get("STOCK"):  # all of it lies in chests beside the site, and nobody has more than tools and some dirt
            stacks = [f"{k} {min(64, m - i)}" for k, v in sorted([*need.items(), ("dirt", 190)], key=lambda q: -q[1]) for m in [v + 2] for i in range(0, m, 64)]
            chests = [(x - 7, G, z + 3 * i) for i in range(math.ceil(len(stacks) / 27))]
            for i, q in enumerate(chests): s("setblock %d %d %d chest" % q, *("item replace block %d %d %d container.%d with %s" % (*q, j, t) for j, t in enumerate(stacks[27 * i:27 * i + 27])))
        if os.environ.get("HILL"):  # on a slope, as it is out there: up to four blocks to dig away, and hollows up to three deep under its floor
            rise = lambda i, j: round(.5 + 3.5 * math.sin(i / 4 + seed) * math.cos(j / 5)) if i > -3 else 0
            for i in range(-8, w + 8):
                for j in range(-8, l + 8):
                    r = rise(i, j); c = (x + i, z + j)
                    if r > 0: s(f"fill {c[0]} {G} {c[1]} {c[0]} {G + r - 1} {c[1]} dirt", f"setblock {c[0]} {G + r - 1} {c[1]} grass_block")
                    elif r < 0: s(f"fill {c[0]} {G + r} {c[1]} {c[0]} {G - 1} {c[1]} air", f"setblock {c[0]} {G + r - 1} {c[1]} grass_block")
        if os.environ.get("START"):  # as a miss left it: -5,24,5 isn't there yet, +4,1,4=cobblestone is too much
            start = dict(want)
            for q in os.environ["START"].split(";"):
                at, _, b = q[1:].partition("="); at = tuple(map(int, at.split(","))); start.pop(at, None)
                if q[0] == "+": start[at] = b
            s(*(f"setblock {x + q[0]} {G + q[1]} {z + q[2]} {b}" for q, b in sorted(start.items(), key=late_last)), "(2 s)")
            for q in filter(None, os.environ.get("LACKS", "").split(";")):  # and what one of them had used up, Runner=dirt,cobblestone
                n, _, of = q.partition("="); s(*(f"clear {n} {b}" for b in of.split(",")))
            for q in filter(None, os.environ.get("AT", "").split(";")):  # and who stood where, Runner=13,15,11
                n, _, at = q.partition("="); at = tuple(map(int, at.split(","))); s(f"tp {n} {x + at[0]}.5 {G + at[1]} {z + at[2]}.5", "(0.5 s)")
        s("(2 s)")  # until everybody has seen that
        far = (x - 8, 60, z - 8, x + w + 7, G + h + 5, z + l + 7); before = self.gs[0].dump(*far); p = control(self.lab, s, None, "--plans", self.plans); p.type(f"wait bots {self.a.bots} 60"); p.wait(f"{self.a.bots}|bots", 40); [p.type("chest %d %d %d" % q) for q in chests]; time.sleep(3); marks = [len(g.ticks()) for g in self.gs]; chat = [g.mark() for g in self.gs]
        p.type(f"build {name}.schem {x} {G} {z} {'all' if crew == self.a.bots else ','.join(names)}"); t = time.monotonic(); n0 = len(p.lines); needs = 0; at, still, stood, over, stages = {}, collections.defaultdict(list), [], None, []
        while time.monotonic() - t < self.a.limit + 5:  # every second where each is, and what the controller has him do
            if os.environ.get("GONE") and time.monotonic() - t > int(os.environ["GONE"]): s(f"kick {names[1]} gone"); os.environ.pop("GONE"); self.lab.say(f"  {names[1]} is gone")
            k = len(p.lines); p.type("who"); p.wait(rf"^{self.names[-1]}\s", 3, k); time.sleep(.05); say = who_all(p, k); job = next((q for q in p.lines[k:] if q.startswith("job ")), None); needs = needs + 1 if job and ("It needs" in job or "stands at" in job) else 0
            for g in self.gs[:crew]:
                try: q = g.state()
                except Exception: q = None
                if not q: continue
                o = at.get(g.name)
                if not o or math.dist(o[0], q["pos"]) > .05 or abs(o[1] - q["yaw"]) + abs(o[2] - q["pitch"]) > 1:
                    if o and time.monotonic() - o[3] > 4: still[g.name].append((round(time.monotonic() - o[3]), o[4], tuple(round(c - e, 1) for c, e in zip(o[0], (x, G, z)))))
                    at[g.name] = [q["pos"], q["yaw"], q["pitch"], time.monotonic(), say.get(g.name, "?"), False]
                elif time.monotonic() - o[3] > 12 and not o[5] and say.get(g.name, "").startswith("build") and len(stood) < 3: o[5] = True; stood.append(f"{g.name} still for 12 s at {[round(c - e, 1) for c, e in zip(q['pos'], (x, G, z))]}, looks {q['yaw']:.0f} {q['pitch']:.0f}, does '{say.get(g.name)}': {g.around(q['pos'])}")
            if job:
                over = job; now = re.sub(r'\d+ blocks', 'some blocks', job.split(': ', 1)[-1]) if ' 0 blocks' not in job else 'only something to take away'
                if not stages or stages[-1][1] != now: stages.append((round(time.monotonic() - t), now))
            if needs > 25 or p.p.poll() is not None or not job and time.monotonic() - t > 5: over = next((q for q in reversed(p.lines[n0:k]) if not q.startswith("job ") and not re.match(r"(Runner|Bot\d)\s", q)), over) if not job else over; break
            time.sleep(.8)
        secs = time.monotonic() - t; p.type("stop now"); time.sleep(1.5); p.type("quit now"); p.end(15); time.sleep(.5)
        now = self.gs[0].dump(*far); inside = lambda c: 0 <= c[0] - x < w and 0 <= c[1] - G < h and 0 <= c[2] - z < l; rel = lambda c: f"{c[0] - x},{c[1] - G},{c[2] - z}"
        wrong = [f"{rel(c)} {brief(now[c])} for {brief(want.get((c[0] - x, c[1] - G, c[2] - z), 'air'))}" for c in now if inside(c) and now[c] != want.get((c[0] - x, c[1] - G, c[2] - z), "air")]
        out = [c for c in now if not inside(c) and now[c] != before[c] and c not in chests]; dug = [c for c in out if before[c] != "air"]; left = [c for c in out if before[c] == "air"]
        hurt = {}; stuck = []; low = {}
        for g, m in zip(self.gs[:crew], marks):
            hp = [r[7] for r in g.ticks()[m:]]; lost = sum(max(0, a - b) for a, b in zip(hp, hp[1:])); lost and hurt.__setitem__(g.name, round(lost, 1)); low[g.name] = round(min(hp, default=20), 1); q = g.state(); q and shut(now, q["pos"], (x, G, z, x + w - 1, G + h - 1, z + l - 1)) and stuck.append(f"{g.name} at {[round(c - e, 1) for c, e in zip(q['pos'], (x, G, z))]}")
        hits = [f"{g.name} {d:.0f} at {at}, {far:.1f} down" for g, m in zip(self.gs[:crew], marks) for d, at, far in hurts(g.ticks()[m:], (x, G, z))]
        waits = sum(v[0] for q in still.values() for v in q if v[1].startswith("build")); idle = sum(v[0] for q in still.values() for v in q if not v[1].startswith("build")); whole = not wrong and not left and (len(dug) <= (12 if os.environ.get("HILL") else 0)) and not stuck
        line = f"{kind} {seed} ({w}x{h}x{l}, {len(want)}) by {crew}: {'WHOLE' if whole else 'NOT WHOLE'} in {secs:.0f} s, {len(wrong)} wrong {wrong[:5]}, left {len(left)} {[rel(c) + ' ' + brief(now[c]) for c in left[:5]]}, dug {len(dug)} {[rel(c) for c in dug[:5]]}, still while building {waits} s, without a part {idle} s, hurt {hurt}, least health {low}, shut in {stuck}, says: {(over or 'nothing')[:120]}"
        notes = [f"stood: {sorted(((n, *v) for n, q in still.items() for v in q), key=lambda v: -v[1])[:5]}", *stood, f"went: {'; '.join(f'{a} s {b}' for a, b in stages)[-800:]}"] if not whole or waits > 15 or secs > 90 else []
        if not whole:
            for g in self.gs[:crew]:
                bag = collections.Counter()
                for m in re.finditer(r'count: (\d+), Slot: \d+b, id: "minecraft:(\w+)"', str(s(f"data get entity {g.name} Inventory"))): bag[m[2]] += int(m[1])
                notes.append(f"{g.name} has {dict(bag)}")
            notes.append(f"all that is left: {sorted((c[1] - G, c[0] - x, c[2] - z) for c in left)}, wrong inside: {wrong}")
        if hits: notes.append(f"{len(hits)} times hurt, all the way: " + " | ".join(hits))
        if not whole or secs > 200:
            for g, m in zip(self.gs[:crew], chat):
                c = collections.Counter(re.sub(r"-?\d+", "#", q.replace("[Baritone] ", "")) for q in g.chat(m)); notes.append(f"{g.name} said: " + " | ".join(f"{n} x {q[:130]}" for q, n in c.most_common(5)))
                way = [re.sub(r"BetterBlockPos|Primary: |GoalComposite|JankyComposite|Fallback: |GoalGetToBlock|block|[{}]", "", q.split("search for path from ")[1])[:150] if "search for path from " in q else "NO WAY" for q in g.chat(m) if "search for path from " in q or "No path found" in q]; runs = []
                for q in way:  # the same again and again counts once
                    if runs and runs[-1][0] == q: runs[-1][1] += 1
                    else: runs.append([q, 1])
                notes.append(f"{g.name} all the way, the last 120: " + " | ".join(q + (f" x{n}" if n > 1 else "") for q, n in runs[-120:]))
                seen = list(dict.fromkeys(q.split("search for path from ")[1] for q in reversed(g.chat(m)) if "search for path from " in q))[:4]; notes.append(f"{g.name} last went: " + " | ".join(re.sub(r"BetterBlockPos|Primary: |GoalComposite|JankyComposite", "", q)[:420] for q in seen))
            if not whole or secs > 600:
                for g, m in zip(self.gs[:crew], chat): notes.append(f"{g.name} by the clock, all the way: " + clock(g.log.since(m), x, G, z))
            if not whole:
                for g, m in zip(self.gs[:crew], chat): notes.append(f"{g.name} at the end, all the way: " + at_the_end(g.log.since(m)) + f" | health {[(round(r[7], 1), r[8]) for r in g.ticks()[-1:]]}")
            for g, m in zip(self.gs[:crew], chat):
                q = idles(g.log.since(m))
                if q: notes.append(f"{g.name} idle, all the way: " + q)
            notes.append("controller: " + " / ".join(q for q in p.lines[n0:] if not re.match(r"(Runner|Bot\d)\s", q))[-700:])
        self.lab.say("  " + line + "".join("\n      " + (q[:24000] if "all the way" in q else q[:900]) for q in notes)); return dict(kind=kind, seed=seed, crew=crew, whole=whole, secs=secs, wrong=len(wrong), left=len(left), dug=len(dug), waits=waits, idle=idle, hurt=len(hurt), stuck=len(stuck), blocks=len(want), line=line)


def hurts(rows, corner):
    """Each time somebody lost health: how much, where from the corner of the build, and how far they had come down since they last stood"""
    out = []; top = rows[0][3][1] if rows else 0
    for o, r in zip(rows, rows[1:]):
        if "g" in o[10]: top = o[3][1]
        top = max(top, r[3][1])
        if o[7] - r[7] > .4: out.append((o[7] - r[7], tuple(round(c - e, 1) for c, e in zip(r[3], corner)), top - r[3][1]))
    return out


def clock(log, x, G, z):
    """When it began to look for which way, from where to what, seen from the corner of the build. The same again and again counts once."""
    runs = []; first = None
    for q in log.split("\n"):
        if "CHAT" not in q or not ("search for path from " in q or "No path found" in q or "Left " in q or "ave up" in q): continue
        m = re.match(r"\[(\d+):(\d+):(\d+)\]", q); t = sum(int(v) * k for v, k in zip(m.groups(), (3600, 60, 1))) if m else 0; first = first or t
        if "No path found" in q:
            if runs: runs[-1][3] += 1
            continue
        if "search for path" not in q: runs.append([t, q.split("] ")[-1][:60], 1, 0]); continue
        at, _, to = q.split("search for path from ")[1].partition(" to "); rel = lambda v: "%d,%d,%d" % tuple(int(c) - o for c, o in zip(v, (x, G, z)))
        goals = [n[4:6] + rel(c) for n, *c in re.findall(r"(Goal(?:Break|GetToBlock|Place|Block|Adjacent))\{x=(-?\d+),y=(-?\d+),z=(-?\d+)", to)]; at = re.findall(r"-?\d+", at); k = (rel(at[:3]) if len(at) > 2 else "?") + ">" + " ".join(goals[:3]) + (f" +{len(goals) - 3}" if len(goals) > 3 else "")
        if runs and runs[-1][1] == k: runs[-1][2] += 1
        else: runs.append([t, k, 1, 0])
    return " | ".join(f"{t - first}s {k}" + (f" x{n}" if n > 1 else "") + (f" none{w}" if w else "") for t, k, n, w in runs[-400:])


def at_the_end(log, secs=45):
    """All that it said in the last seconds of the build, before it was told to stop, each with its second. The goals are cut short"""
    say = [q for q in log.split("\n") if "CHAT" in q and re.match(r"\[\d+:\d+:\d+\]", q)]; sec = lambda q: sum(int(v) * k for v, k in zip(q[1:9].split(":"), (3600, 60, 1)))
    end = next((sec(q) for q in reversed(say) if "search for path" in q or "broken" in q), sec(say[-1]) if say else 0); r = []
    for q in say:
        if end - secs <= sec(q) <= end + 2 and not re.search(r"Favoring|Path ends within", q): r.append(f"{sec(q) - end + secs}s " + re.sub(r"Goal|Composite|BetterBlockPos|[xyz]=", "", q.split("] ")[-1])[:150])
    return " | ".join(r[-170:])


def idles(log):
    """Where a diagnosis build says that it stood there without a way: the four lines before it, and the first and the last of those"""
    say = [q for q in log.split("\n") if "CHAT" in q]; out = []
    for i, q in enumerate(say):
        if "IDLE 100 " in q: out += [w[1:9] + " " + re.sub(r"BetterBlockPos|[xyz]=", "", w.split("] ")[-1])[:220] for w in say[max(0, i - 5):i]] + [q[1:9] + " " + q.split("] ")[-1][:900]]
        elif "IDLE " in q and not (i + 1 < len(say) and "IDLE " in say[i + 1]) and "IDLE 100 " not in q: out.append("until " + q[1:9] + " " + q.split("] ")[-1][:700])
    return " | ".join(out[:60])


def brief(b): return re.sub(r"waterlogged=false,?|powered=false,?|open=false,?|lit=false,?|type=single,?|shape=straight,?|\[\]", "", b).replace(",]", "]")


def who_all(p, start):
    r = {}
    for l in p.lines[start:]:
        m = re.match(r"(Runner|Bot\d)\s+(.*?)\s+at\s+-?\d+\s+-?\d+\s+-?\d+", l)
        if m: r[m[1]] = m[2]
    return r


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("--kinds", default="house,mix"); p.add_argument("--crews", default="4,1"); p.add_argument("--bots", type=int, default=4); p.add_argument("--n", type=int, default=6); p.add_argument("--first", type=int, default=0); p.add_argument("--minutes", type=float, default=25); p.add_argument("--limit", type=int, default=420); p.add_argument("--small", action="store_true"); a = p.parse_args(more)
    y = Yard(lab, a); runs = []; t = time.monotonic()
    for seed in range(a.first, a.first + a.n):
        for kind in a.kinds.split(","):
            for crew in map(int, a.crews.split(",")):
                if time.monotonic() - t > a.minutes * 60: break
                try: runs.append(y.build(kind, seed, crew))
                except ConnectionError: raise
                except Exception as e: import traceback; lab.say(f"  {kind} {seed} by {crew}: the lab's own script broke, {type(e).__name__} {e}"); lab.trace(traceback.format_exc()); traceback.print_exc()
    for kind in a.kinds.split(","):
        for crew in map(int, a.crews.split(",")):
            q = [r for r in runs if r["kind"] == kind and r["crew"] == crew]
            if not q: continue
            one = {(r["seed"]): r["secs"] for r in runs if r["kind"] == kind and r["crew"] == 1}; fast = [one[r["seed"]] / r["secs"] for r in q if r["seed"] in one]; good = sum(r["whole"] for r in q); s = lambda k: sum(r[k] for r in q)
            lab.result(f"G3 {kind} {crew}", f"{crew} build a {kind} together", good == len(q), f"{good} of {len(q)} whole, {s('wrong')} wrong, {s('left')} left, {s('dug')} dug, {s('secs'):.0f} s together, still while building {s('waits')} s, without a part {s('idle')} s, hurt in {s('hurt')}, shut in {s('stuck')}" + (f", {statistics.median(fast):.1f} times as fast as one" if crew > 1 and fast else ""), "all whole", [r["line"] for r in q if not r["whole"]])
