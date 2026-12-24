"""What the bots' tests share: four games on one server, swarm-run, a small director of its own, and how a landing is read from the recordings."""
import json, math, os, re, signal, socket, subprocess, threading, time

FLAT = '{"biome":"minecraft:plains","features":false,"lakes":false,"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":123},{"block":"minecraft:dirt","height":3},{"block":"minecraft:grass_block","height":1}],"structure_overrides":[]}'
G = 64  # where a player stands on the flat world
NAMES = ["Runner", "Bot1", "Bot2", "Bot3"]
RULES = ("gamerule keepInventory true", "gamerule doImmediateRespawn true", "gamerule spawnRadius 0", "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doFireTick false", "time set noon")


def flat(lab, view=20, **props):
    s = lab.server("flat", props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "generate-structures": "false", "difficulty": "normal", "level-seed": 7770001, "view-distance": view, "simulation-distance": 10, **props}, heap="3G").start()
    s(*RULES, f"setworldspawn 0 {G} 0")
    return s


def games(lab, s, names=NAMES, view=20, settings=None, heap="2200M", build="new"):
    gs = []
    for n in names:
        gs.append(lab.game(n, build, view=view, settings={"swarmSightDelay": "0", "swarmPlanner": "127.0.0.1:4747", "chatDebug": "true", **(settings or {})}, server=s, heap=heap).start().join())
    return gs


def refill(s, names=NAMES, rockets=True, elytra="elytra[unbreakable={}]"):
    for n in names:
        s(f"item replace entity {n} armor.chest with {elytra}", f"effect give {n} instant_health 1 10", f"effect give {n} saturation 1 10")
        if rockets: s(f"item replace entity {n} weapon.offhand with firework_rocket 64", *(f"item replace entity {n} hotbar.{i} with firework_rocket 64" for i in range(9)))


def home(s, x, y, z, names=NAMES):
    """Everybody on the ground, side by side, standing still"""
    for i, n in enumerate(names):
        s(f"effect give {n} resistance 3 4 true", f"tp {n} {x + 1.5 * i + 0.5:.1f} {y} {z + 0.5:.1f} 0 0")
    time.sleep(3.5)


def build_run(lab, bins=("swarm-run", "swarm-go")):
    d = lab.src / "swarm"
    r = subprocess.run(["cargo", "build", "--release", "-q", "-p", "swarm-run"], cwd=d, capture_output=True, text=True)
    if r.returncode: raise RuntimeError(r.stderr[-3000:])
    return d / "target/release"


class Program:
    """swarm-run or swarm-go: its lines, and those for the server's console passed on"""
    def __init__(self, lab, s, exe, *args):
        self.lab, self.s, self.lines, self.t0 = lab, s, [], time.monotonic()
        lab.trace("$ " + " ".join([exe.name, *map(str, args)]))
        self.p = subprocess.Popen([str(exe), *map(str, args)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, cwd=lab.out)
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for l in self.p.stdout:
            l = l.rstrip(); self.lines.append(l); self.lab.trace("  | " + l)
            if l.startswith("CONSOLE "):
                try: self.s(l[8:])
                except Exception as e: self.lab.trace(str(e))

    def type(self, line): self.lab.trace("  < " + line); self.p.stdin.write(line + "\n"); self.p.stdin.flush()

    def wait(self, pattern, seconds, start=0):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            for l in self.lines[start:]:
                if re.search(pattern, l): return l
            if self.p.poll() is not None: time.sleep(0.3); return next((l for l in self.lines[start:] if re.search(pattern, l)), None)
            time.sleep(0.02)
        return None

    def ctrl_c(self):
        if self.p.poll() is None: self.p.send_signal(signal.SIGINT)
        try: self.p.wait(5)
        except subprocess.TimeoutExpired: self.p.kill()

    def end(self, seconds):
        try: self.p.wait(seconds); return True
        except subprocess.TimeoutExpired: self.ctrl_c(); return False


def control(lab, s, script=None, *more):
    """The controller, version 4.2: with a script of goals, or without one to type() into"""
    return Program(lab, s, lab.control, "run", "--listen", 4747, *more, *(["-c", script] if script else []))


def who(p, start=0):
    """The last answer to `who`: name -> (what it does, place)"""
    r = {}
    for l in p.lines[start:]:
        m = re.match(r"(Runner|Bot\d)\s+(.*?)\s+at\s+(-?\d+)\s+(-?\d+)\s+(-?\d+)\s", l)
        if m: r[m[1]] = (m[2], tuple(map(int, m.group(3, 4, 5))))
    return r


class Director:
    """Gives orders to all the bots over the link, as a controller would, see swarm/LINK.md. It isn't the controller: a check with it says something about the bots only."""
    def __init__(self, lab, port=4747):
        self.lab, self.bots, self.orders, self.n, self.lock, self.on = lab, {}, {}, 0, threading.RLock(), True
        self.server = socket.create_server(("127.0.0.1", port), reuse_port=False)
        threading.Thread(target=self.doors, daemon=True).start(); threading.Thread(target=self.beat, daemon=True).start()

    def doors(self):
        while self.on:
            try: c = self.server.accept()[0]
            except OSError: return
            c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            threading.Thread(target=self.hear, args=(c,), daemon=True).start()

    def hear(self, c):
        name = None
        try:
            for l in c.makefile("r", encoding="utf-8", newline="\n"):
                m = json.loads(l); k = m.get("k")
                with self.lock:
                    if k == "hello":
                        name = m["name"]; self.bots[name] = {"id": m["bot"], "c": c, "can": m.get("can", []), "state": None, "cannot": [], "where": None}
                        self.send(name, {"k": "welcome", "v": 1, "bot": m["bot"]}); self.lab.trace(f"director: {name} joined")
                    elif name and k == "state": self.bots[name]["state"] = m
                    elif name and k == "where": self.bots[name]["where"] = m
                    elif name and k in ("cannot", "bye"): self.bots[name]["cannot"].append(m.get("why")); self.lab.trace(f"director: {name} {k} {m.get('why')}")
        except (OSError, ValueError): pass
        with self.lock:
            if name and self.bots.get(name, {}).get("c") is c: del self.bots[name]; self.lab.trace(f"director: {name} is gone")

    def send(self, name, m):
        try: self.bots[name]["c"].sendall((json.dumps(m, separators=(",", ":")) + "\n").encode())
        except (OSError, KeyError): pass

    def beat(self):
        while self.on:
            with self.lock:
                for name, (job, act) in list(self.orders.items()):
                    b = self.bots.get(name)
                    if not b or not b["state"]: continue
                    self.n += 1; t = b["state"]["t"]
                    self.send(name, {"k": "order", "bot": b["id"], "n": self.n, "t": t, "until": t + 40, "job": job, "act": act})
            time.sleep(0.25)

    def order(self, names, act):
        """The same order again and again until another comes. act may be a function of the bot's number"""
        with self.lock:
            for i, n in enumerate(names):
                self.n += 1; self.orders[n] = (f"d{self.n}", act(i) if callable(act) else act)

    def none(self):
        with self.lock: self.orders.clear()

    def wait(self, names, what, seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            with self.lock:
                if all(n in self.bots and self.bots[n]["state"] and what(self.bots[n]["state"]) for n in names): return True
            time.sleep(0.1)
        return False

    def close(self):
        self.on = False
        try: self.server.shutdown(socket.SHUT_RDWR)  # else accept() keeps the port
        except OSError: pass
        self.server.close()
        with self.lock:
            for b in self.bots.values():
                try: b["c"].shutdown(socket.SHUT_RDWR)
                except OSError: pass


class Boss:
    """The real controller behind the same words as Director, for the checks that the list gives to the controller"""
    def __init__(self, lab):
        self.lab, self.bots, self.stopped = lab, {}, False
        self.gs = {g.name: g for g in lab.gs}; self.p = control(lab, lab.servers[-1]); self.p.type("wait bots 4 60"); self.p.type("who"); self.p.wait(r"^(Runner|Bot\d)\s", 75); time.sleep(1)

    def order(self, names, act):
        acts = [act(i) if callable(act) else act for i in range(len(names))]; every = len(names) == len(self.gs); who = "all" if every else ",".join(names)
        if acts[0]["do"] == "land": self.p.type("stop now" if every else f"land {who}"); self.stopped |= every; return
        if self.stopped: self.p.type("release"); self.stopped = False
        if callable(act) and any(a != acts[0] for a in acts): self.p.type(f"hold {who}"); return
        x, y, z = acts[0]["to"]; self.p.type(f"goto {who} {x} {z} {y}")

    def none(self): pass

    def wait(self, names, what, seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            st = [self.gs[n].state() for n in names]
            if all(s and what({"p": s["pos"], "gliding": "f" in s["flags"]}) for s in st): return True
            time.sleep(0.2)
        return False

    def close(self): self.p.type("quit now"); self.p.end(8)


def leader(lab): return Boss(lab) if getattr(lab, "real", False) else Director(lab)


def landing(g, mark, delay=40, seconds=90):
    """How a landing went, from the tick `mark` on: g.do('mark ...') says which. Waits until the player stands. delay: ticks until the order has run out"""
    end = time.monotonic() + seconds
    while True:
        rows = [r for r in g.ticks() if r[0] >= mark]
        stand = stands(rows)
        if (stand is not None and len(rows) > stand + 70) or any("d" in r[10] for r in rows) or time.monotonic() > end: break
        time.sleep(1)
    if not rows: return {"ok": False, "say": "no recording"}
    first = next((i for i, r in enumerate(rows) if "g" in r[10]), None)
    last = min(len(rows) - 1, (stand if stand is not None else len(rows) - 1) + 60)
    dead = any("d" in r[10] for r in rows)
    lost = sum(max(0, a[7] - b[7]) for a, b in zip(rows[:last], rows[1:last + 1]))
    v = rows[min(delay, len(rows) - 1)][4]
    d = {"name": g.name, "dead": dead, "stands": stand is not None, "lost": round(lost, 1), "hp0": rows[0][7], "y0": round(rows[0][3][1], 1), "touch": None if first is None else round(rows[first][3][1], 1), "rests": round(rows[last][3][1], 1),
         "at": tuple(round(c, 1) for c in rows[last][3]), "speed": round(math.sqrt(sum(c * c for c in v)), 2), "after": None if stand is None else stand, "rockets": rows[0][11] - rows[last][11], "lava": any("l" in r[10] for r in rows), "wet": "w" in rows[last][10], "lit": any(r[13] for r in rows[:3]),
         "hurt_at": [(i, tuple(round(c, 1) for c in rows[i][3]), rows[i][10]) for i in range(1, last + 1) if rows[i][7] < rows[i - 1][7]][:4]}
    d["slid"] = None if first is None else round(d["touch"] - d["rests"], 1)
    d["say"] = f"{g.name}: {'DEAD' if dead else 'stands' if d['stands'] else 'does not stand'} at {d['at']}, lost {d['lost']}, from y {d['y0']} at {d['speed']} blocks a tick, touched at {d['touch']}, {d['rockets']} rockets" + (", in LAVA" if d["lava"] else "") + (", in water" if d["wet"] else "") + (f", hurt at {d['hurt_at']}" if d["hurt_at"] else "")
    return d


def stands(rows):
    """The first tick from which it stays on the ground, still, for a second"""
    run = 0
    for i, r in enumerate(rows):
        still = "g" in r[10] and "f" not in r[10] and abs(r[4][0]) + abs(r[4][2]) < 0.02
        run = run + 1 if still else 0
        if run == 20: return i - 19
    return None
