"""What one bot costs its machine: cost [--view 8] [--heap 2500M] [--draw] [--fps 120] [--jvm "-XX:+UseSerialGC -Xss512k"] [--bots 1] [--only idle,walk,build,fly]
Start-up, then for each job the cores it takes (by thread), the memory it holds, what of the heap is still in use after a collection, and how long he thinks before he moves"""
import argparse, collections, math, os, pathlib, re, shutil, statistics, subprocess, threading, time
from lab import OPTIONS, Game
from parts.together import HOUSE
SEED, TICK = 7770001, os.sysconf("SC_CLK_TCK")


def cpu(pid):
    """Seconds of a core so far, by the threads' names"""
    r = collections.Counter()
    for t in pathlib.Path(f"/proc/{pid}/task").iterdir():
        try: s = (t / "stat").read_text()
        except OSError: continue
        name = re.sub(r"[-# ]*\d+$", "", s[s.index("(") + 1:s.rindex(")")]); w = s[s.rindex(")") + 2:].split(); r[name] += (int(w[11]) + int(w[12])) / TICK
    return r


def memory(pid):
    """MB that are this process's own share"""
    return int(re.search(r"^Pss:\s+(\d+)", pathlib.Path(f"/proc/{pid}/smaps_rollup").read_text(), re.M)[1]) // 1024


def parts(pid):
    """Where the memory goes, MB: the biggest of what the kernel lists"""
    c = collections.Counter(); name = ""
    for l in open(f"/proc/{pid}/smaps"):
        m = re.match(r"([0-9a-f]+)-[0-9a-f]+ (\S+) \S+ \S+ \d+ *(.*)", l)
        if m: at = int(m[1], 16); name = m[3].split("/")[-1][:30] if m[3].startswith("/") else m[3] or ("java heap" if at < 1 << 32 and at > 1 << 30 else "java code" if "x" in m[2] else "classes" if at < 1 << 34 else "other")
        elif l.startswith("Pss:"): c[name] += int(l.split()[1])
    return ", ".join(f"{k} {v // 1024}" for k, v in c.most_common(9))


def heap(pid):
    """MB in use on the heap after a collection, MB that it holds, and outside of the heap: classes and code"""
    subprocess.run(["jcmd", str(pid), "GC.run"], capture_output=True); time.sleep(1); t = subprocess.run(["jcmd", str(pid), "GC.heap_info"], capture_output=True, text=True).stdout
    return sum(int(x) for x in re.findall(r"used (\d+)K", t.split("Metaspace")[0])) // 1024, re.sub(r"\s+", " ", t.split("\n", 1)[1])[:260]


class Meter:
    def __init__(self, g, s): self.g, self.s = g, s
    def __enter__(self): self.t, self.a, self.b, self.n = time.monotonic(), cpu(self.g.p.pid), cpu(self.s.p.pid), len(self.g.ticks()); return self
    def __exit__(self, *_):
        d = time.monotonic() - self.t; a = cpu(self.g.p.pid); a.subtract(self.a); b = sum(cpu(self.s.p.pid).values()) - sum(self.b.values()); gaps = [r[2] for r in self.g.ticks()[self.n:]] or [0]
        self.cores, self.server, self.seconds = sum(a.values()) / d, b / d, d
        self.line = f"{self.cores:.2f} cores ({', '.join(f'{k} {v / d:.2f}' for k, v in a.most_common(7) if v / d >= .01)}), {memory(self.g.p.pid)} MB, server {self.server:.2f} cores and {memory(self.s.p.pid)} MB, a tick every {statistics.median(gaps):.0f} ms, over {d:.0f} s"


def moves(g, order, limit=20):
    """Types it, and waits until he moves. Milliseconds"""
    p = g.state()["pos"]; t = time.monotonic(); g.do("chat " + order); u = g.until(lambda q: math.dist(q["pos"], p) > .05, limit, .005); return u and round((time.monotonic() - t) * 1000)


def run(lab, more):
    lab.nothing_to_judge = True
    a = argparse.ArgumentParser(); a.add_argument("--view", type=int, default=8); a.add_argument("--heap", default="2500M"); a.add_argument("--draw", action="store_true"); a.add_argument("--fps", type=int, default=120); a.add_argument("--size", default="854x480"); a.add_argument("--no-picture", action="store_true"); a.add_argument("--jvm", default=""); a.add_argument("--bots", type=int, default=1); a.add_argument("--far", type=int, default=250); a.add_argument("--only", default="idle,walk,build,fly"); a.add_argument("--seconds", type=int, default=30); a = a.parse_args([x if x == "--jvm" or not x.startswith("+") else "-XX:" + x for x in more])
    Game.size = tuple(map(int, a.size.split("x"))); OPTIONS["maxFps"] = str(a.fps); only = a.only.split(",")
    s = lab.server("server", props={"level-seed": SEED, "view-distance": a.view, "simulation-distance": 5, "difficulty": "peaceful", "allow-flight": "true"}, heap="4G").start(); s("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "time set noon", "gamerule keepInventory true", "gamerule fallDamage false")
    games = []; own = {"renderWorld": "false"} if a.no_picture else {}; again = ["#set renderWorld false"] if a.no_picture else []
    for i in range(a.bots):
        t = time.monotonic(); g = lab.game(f"Bot{i + 1}", view=a.view, server=s, heap=a.heap, jvm=a.jvm.split(","), render=a.draw, settings=own) if a.jvm else lab.game(f"Bot{i + 1}", view=a.view, server=s, heap=a.heap, render=a.draw, settings=own); g.start(); t1 = time.monotonic() - t - 3; c1 = sum(cpu(g.p.pid).values()); g.join(); t2 = time.monotonic() - t - 4; games.append(g)
        lab.say(f"COST start {g.name}: title after {t1:.0f} s ({c1:.0f} s of a core), in the world after {t2:.0f} s ({sum(cpu(g.p.pid).values()):.0f}), {memory(g.p.pid)} MB")
    g = games[0]; time.sleep(20)

    def job(name, before, after=lambda: None):
        if name not in only: return
        before()
        with Meter(g, s) as m: time.sleep(a.seconds)
        after(); used, how = heap(g.p.pid); how = parts(g.p.pid) + "; " + how; lab.say(f"COST {name}: {m.line}, {used} MB of the heap in use"); lab.say(f"     {how}"); return m
    first = moves(g, "#goto 60 0"); g.say("#stop", "(1 s)"); second = [moves(g, f"#goto {x} {z}") or 0 for x, z in ((200, 0), (0, 200), (-200, 0), (0, -200), (600, 600)) if not g.say("(0.5 s)")]; g.say("#stop"); lab.say(f"COST thinks before he moves: {first} ms the first time, then {second}")
    job("idle", lambda: time.sleep(5))
    job("walk", lambda: (g.say("#goto 3000 0"), time.sleep(3)), lambda: g.say("#stop"))
    if "build" in only:
        shutil.copy(pathlib.Path(__file__).parent.parent / "data/plans/house.schem", (g.dir / "schematics").mkdir(exist_ok=True) or g.dir / "schematics/house.schem")
        s(f"execute at {g.name} run fill ~-3 150 ~-3 ~24 150 ~24 stone", f"execute at {g.name} run tp {g.name} ~ 151 ~", "(3 s)"); x, y, z = (math.floor(v) for v in g.state()["pos"]); s(f"clear {g.name}", *(f"give {g.name} {k} {math.ceil(v * 1.5)}" for k, v in HOUSE.items()), f"give {g.name} diamond_pickaxe", f"give {g.name} dirt 64")
        g.say("#allowInventory true"); mark = g.mark(); wait = moves(g, f"#build house.schem {x + 4} {y} {z + 4}"); lab.say(f"COST thinks before he builds: {wait} ms"); job("build", lambda: None, lambda: (g.say("#stop"), lab.say(f"     done: {g.chat(mark)[-2:]}")))
    if "fly" in only:
        s("execute in minecraft:the_nether run forceload add 207 953"); g.say("#set reset all", *again, "#elytraTermsAccepted true"); s(f"clear {g.name}", f"item replace entity {g.name} armor.chest with elytra", f"give {g.name} firework_rocket 640", f"execute in minecraft:the_nether run tp {g.name} 207.5 65 953.5"); g.until(lambda q: "nether" in q["dim"], 20); time.sleep(6)
        s(f"attribute {g.name} minecraft:gravity base set 0", f"execute in minecraft:the_nether run tp {g.name} 207.5 65 953.5"); g.say("#goal -812 688", "#elytra"); s(f"attribute {g.name} minecraft:gravity base set 0.08"); job("fly", lambda: time.sleep(3), lambda: lab.say(f"     at {g.state()['pos']}"))
    if "what" in only:
        for order in ("VM.native_memory summary", "GC.class_histogram"):
            t = subprocess.run(["jcmd", str(g.p.pid), *order.split(" ", 1)], capture_output=True, text=True).stdout; (lab.out / (order.split()[0] + ".txt")).write_text(t)
        t = (lab.out / "VM.native_memory.txt").read_text(); lab.say("     " + ", ".join(f"{n.strip()} {int(c) // 1024}" for n, c in re.findall(r"^-\s+(.+?) \(reserved=\d+KB, committed=(\d+)KB", t, re.M) if int(c) > 3000))
        size = collections.Counter()
        for n, name in re.findall(r"^\s*\d+:\s+\d+\s+(\d+)\s+(\S+)", (lab.out / "GC.class_histogram.txt").read_text(), re.M): size[name] += int(n)
        lab.say("     " + ", ".join(f"{k} {v >> 20}" for k, v in size.most_common(25)))
    if a.bots > 1:
        def all_of_them(what, orders, seconds=60):
            before = [(cpu(q.p.pid), len(q.ticks())) for q in games]; sb = sum(cpu(s.p.pid).values()); t = time.monotonic(); marks = [q.mark() for q in games]
            for q, o in zip(games, orders): q.say(*o)
            time.sleep(seconds); d = time.monotonic() - t; tick = re.sub(r"\s+", " ", s("tick query")); each = [(sum(cpu(q.p.pid).values()) - sum(b.values())) / d for q, (b, _) in zip(games, before)]; gaps = [statistics.median([r[2] for r in q.ticks()[n:]]) for q, (_, n) in zip(games, before)]
            lab.say(f"COST {a.bots} bots {what} for {d:.0f} s: {', '.join(f'{x:.2f}' for x in each)} cores, {', '.join(str(memory(q.p.pid)) for q in games)} MB, middle tick {', '.join(f'{x:.0f}' for x in gaps)} ms; the server {(sum(cpu(s.p.pid).values()) - sb) / d:.2f} cores, {memory(s.p.pid)} MB; load {os.getloadavg()[0]:.1f} of {os.cpu_count()}; {tick}")
            return [sum("Done building" in l for l in q.chat(m)) for q, m in zip(games, marks)]
        time.sleep(5); all_of_them("stand there", [[]] * a.bots, 20)
        all_of_them("walk apart", [("#set reset all", *again, f"#goto {a.far * math.cos(i * 2 * math.pi / a.bots):.0f} {a.far * math.sin(i * 2 * math.pi / a.bots):.0f}") for i in range(a.bots)])
        s("forceload add 0 0 100 80", "fill 0 150 0 100 150 80 stone", "fill 0 151 0 100 151 80 air")
        for i, q in enumerate(games):
            q.say("#stop"); (q.dir / "schematics").mkdir(exist_ok=True); shutil.copy(pathlib.Path(__file__).parent.parent / "data/plans/house.schem", q.dir / "schematics/house.schem"); x, z = 4 + i % 5 * 18, 4 + i // 5 * 18
            s(f"clear {q.name}", *(f"give {q.name} {k} {math.ceil(v * 1.5)}" for k, v in HOUSE.items()), f"give {q.name} diamond_pickaxe", f"give {q.name} dirt 64", f"tp {q.name} {x}.5 151 {z}.5")
        time.sleep(6); done = all_of_them("build a house each", [("#allowInventory true", f"#build house.schem {4 + i % 5 * 18 + 3} 151 {4 + i // 5 * 18 + 3}") for i in range(a.bots)], 90); lab.say(f"     houses done: {done}")
