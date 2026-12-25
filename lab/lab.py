"""One private Minecraft server and up to four games with Baritone, on one machine without a screen. See README.md.

    lab = Lab(out, mc, mod)                  where results go, where mc.py put Minecraft, the lab's own mod
    s = lab.server(props={...}); s.start(); s("time set noon")          a console command and its answer
    g = lab.game("Bot1", jar, view=8, settings={"chatDebug": "true"})   a game, started and at the title screen
    g.join(); g.say("#goto 5 64 5"); g.wait("Test passed", 20)
    lab.result("C4", "Off the ice", ok, "20 of 20", ...)
"""
import contextlib, ctypes, functools, json, math, os, pathlib, re, shutil, signal, socket, struct, subprocess, sys, threading, time
import mc as minecraft

PASSWORD = "lab"  # of a console that only this machine can reach


class Clock:
    """The clock of the whole test, see clock/clock.c. LAB_FASTER is how many times as fast as the real one it runs while nothing starts, and starting takes real time"""
    def __init__(self):
        self.c = ctypes.CDLL(None) if os.environ.get("LAB_CLOCK") else None; self.speed = float(os.environ.get("LAB_FASTER") or 1) if self.c else 1.0; self.held = 0; self.lock = threading.Lock()
        if self.c: self.c.lab_clock_set.argtypes = [ctypes.c_double]; self.c.lab_clock_real.restype = ctypes.c_double; self.c.lab_clock_set(self.speed)
    def real(self): return self.c.lab_clock_real() if self.c else time.monotonic()
    @contextlib.contextmanager
    def slowly(self):
        """Real time for everybody, as long as somebody needs it"""
        with self.lock:
            self.held += 1
            if self.c: self.c.lab_clock_set(1.0)
        try: yield
        finally:
            with self.lock:
                self.held -= 1
                if self.c and not self.held: self.c.lab_clock_set(self.speed)


CLOCK = Clock()


def timer(name):
    """How fast this game ticks against a server that runs as always, as with a player's timer mod: LAB_TIMER=3 for every game, LAB_TIMER=Runner:3,Bot1:2 for some"""
    given = dict(([None, *x.split(":")])[-2:] for x in os.environ.get("LAB_TIMER", "").split(",") if x); return given.get(name, given.get(None, 1))


def slowly(f):
    @functools.wraps(f)
    def g(*a, **k):
        with CLOCK.slowly(): return f(*a, **k)
    return g


class Rcon:
    def __init__(self, port):
        self.lock = threading.Lock()
        self.s = socket.create_connection(("127.0.0.1", port), 10)
        self.s.settimeout(240)
        self.n = 0
        self.packet(3, PASSWORD)

    def packet(self, kind, body):
        with self.lock:
            self.n += 1
            data = struct.pack("<ii", self.n, kind) + body.encode() + b"\0\0"
            self.s.sendall(struct.pack("<i", len(data)) + data)
            a = self.read(struct.unpack("<i", self.read(4))[0])
            return a[8:-2].decode("utf-8", "replace")

    def read(self, n):
        data = b""
        while len(data) < n:
            more = self.s.recv(n - len(data))
            if not more: raise ConnectionError("the server is gone")
            data += more
        return data


class Log:
    """A growing log file, read from a mark on"""
    def __init__(self, path): self.path = pathlib.Path(path)
    def size(self): return self.path.stat().st_size if self.path.exists() else 0
    def since(self, mark):
        if not self.path.exists(): return ""
        with open(self.path, "rb") as f:
            f.seek(mark); return f.read().decode("utf-8", "replace")
    def wait(self, pattern, seconds, mark=0):
        end = time.monotonic() + seconds
        while True:
            m = re.search(pattern, self.since(mark))
            if m: return m
            if time.monotonic() > end: return None
            time.sleep(0.1)


SERVER = {"online-mode": "false", "enforce-secure-profile": "false", "server-ip": "127.0.0.1", "server-port": "25565", "enable-rcon": "true", "rcon.password": PASSWORD, "rcon.port": "25575",
          "view-distance": "12", "simulation-distance": "10", "allow-flight": "true", "difficulty": "peaceful", "gamemode": "survival", "spawn-protection": "0", "enable-command-block": "true",
          "max-tick-time": "-1", "level-name": "world", "broadcast-rcon-to-ops": "false", "sync-chunk-writes": "false", "white-list": "false", "enable-query": "false", "pause-when-empty-seconds": "0"}


class Server:
    def __init__(self, lab, d, props, heap="3G"):
        self.lab, self.dir, self.heap, self.p = lab, d, heap, None
        d.mkdir(parents=True, exist_ok=True)
        self.props = {**SERVER, **{k: str(v) for k, v in (props or {}).items()}}
        (d / "eula.txt").write_text("eula=true\n")
        self.log = Log(d / "logs/latest.log")
        self.starts = 0

    @property
    def world(self): return self.dir / self.props["level-name"]

    @slowly
    def start(self, seconds=240):
        for port in (self.props["server-port"], self.props["rcon.port"]):
            with socket.socket() as q:
                if not q.connect_ex(("127.0.0.1", int(port))): raise RuntimeError(f"something already answers at port {port}, most likely a server of a run that was stopped. End it first: pgrep -af server.jar")
        (self.dir / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in self.props.items()))
        self.starts += 1
        out = open(self.lab.out / f"server-{self.dir.name}-{self.starts}.log", "wb")
        # the log of the last start is moved away when the server starts, so what counts is what is printed
        self.log = Log(out.name)
        self.p = subprocess.Popen(["java", "-Xms1G", f"-Xmx{self.heap}", "-XX:+UseG1GC", "-jar", str(self.lab.mc / "server.jar"), "nogui"], cwd=self.dir, stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT)
        if not self.log.wait(r"RCON running", seconds): raise RuntimeError("the server didn't start: " + self.log.since(0)[-2000:])
        self.rcon = Rcon(int(self.props["rcon.port"]))
        return self

    def __call__(self, *commands):
        """Console commands without a slash, one after the other, as 1.21.4 has them: mc.fit makes them fit a newer game. The answer of the last one"""
        said = ""
        for c in commands:
            for line in c.strip().split("\n"):
                line = line.strip()
                if not line: continue
                m = re.fullmatch(r"\((\d+(?:\.\d+)?) s\)", line)
                if m: time.sleep(float(m[1])); continue
                line = minecraft.fit(self.lab.version, line); said = self.rcon.packet(2, line)
                self.lab.trace(f"> {line} => {said[:300]}")
        return said

    def number(self, who, field):
        m = re.search(r"data: (-?[\d.]+)", self(f"data get entity {who} {field}")); return float(m[1]) if m else float("nan")

    def pos(self, who="@p"):
        m = re.search(r"\[(-?[\d.E-]+)d, (-?[\d.E-]+)d, (-?[\d.E-]+)d\]", self(f"data get entity {who} Pos")); return tuple(float(m[i]) for i in (1, 2, 3)) if m else None

    def filled(self, command):
        """How many blocks a fill changed"""
        said = self(command)
        if "not loaded" in said and (m := re.search(r"(.*\b)fill (-?\d+) -?\d+ (-?\d+) (-?\d+) -?\d+ (-?\d+)", command)):  # he's gone too far away by now for the land to stay
            self(f"{m[1]}forceload add {m[2]} {m[3]} {m[4]} {m[5]}"); time.sleep(2); said = self(command)
        m = re.search(r"filled (\d+) block", said)
        return int(m[1]) if m else 0 if "No blocks were filled" in said else None

    def passed(self, test): return "passed" in self(f"execute if {test}")

    def freeze(self, seconds):
        os.kill(self.p.pid, signal.SIGSTOP); time.sleep(seconds); os.kill(self.p.pid, signal.SIGCONT)

    def stop(self, seconds=60):
        if self.p and self.p.poll() is None:
            try: self.rcon.packet(2, "stop")
            except Exception: pass
            try: self.p.wait(seconds)
            except subprocess.TimeoutExpired: self.p.kill(); self.p.wait()


OPTIONS = {"version": "4189", "renderDistance": "8", "simulationDistance": "8", "pauseOnLostFocus": "false", "onboardAccessibility": "false", "tutorialStep": "none", "maxFps": "120", "enableVsync": "false",
           "inactivityFpsLimit": '"minimized"', "skipMultiplayerWarning": "true", "joinedFirstServer": "true", "graphicsMode": "0", "ao": "false", "entityShadows": "false", "soundCategory_master": "0.0",
           "narrator": "0", "autoJump": "false", "particles": "2", "mipmapLevels": "0"}


class Game:
    def __init__(self, lab, name, jar, view, settings, port, heap, jvm, server, render):
        self.lab, self.name, self.jar, self.port, self.view, self.heap, self.jvm, self.server, self.render = lab, name, jar, port, view, heap, jvm, server, render
        self.dir = lab.work / f"game-{name}"
        self.starts, self.p = 0, None
        (self.dir / "mods").mkdir(parents=True, exist_ok=True)
        (self.dir / "baritone").mkdir(exist_ok=True)
        (self.dir / "baritone/settings.txt").write_text("".join(f"{k} {v}\n" for k, v in (settings or {}).items()))

    @slowly
    def start(self, seconds=180):
        for old in (self.dir / "mods").glob("*.jar"): old.unlink()
        shutil.copy(self.jar, self.dir / "mods/baritone.jar"); shutil.copy(self.lab.mod, self.dir / "mods/labtool.jar")
        (self.dir / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in {**OPTIONS, "renderDistance": self.view, **({"preferredGraphicsBackend": '"opengl"'} if self.lab.since(26, 2) else {})}.items()))
        self.starts += 1
        stem = f"{self.name}-{self.starts}"
        self.rec = self.lab.out / f"{stem}.rec"
        out = open(self.lab.out / f"{stem}.log", "wb"); self.log = Log(out.name)
        info = json.loads((self.lab.mc / "launch.json").read_text())
        (self.dir / "natives").mkdir(parents=True, exist_ok=True)
        cmd = ["java", "-Xms512M", f"-Xmx{self.heap}", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=30", f"-Dlab.port={self.port}", f"-Dlab.rec={self.rec}", f"-Dlab.render={str(self.render).lower()}", f"-Dlab.timer={timer(self.name)}", *([f"-Dlab.clock={os.environ['LD_PRELOAD']}"] if CLOCK.c else []), f"-Dorg.lwjgl.system.SharedLibraryExtractPath={self.dir / 'natives'}", *self.jvm,
               "-cp", ":".join(str(self.lab.mc / p) for p in info["cp"]), info["main"], "--username", self.name, "--version", self.lab.version, "--gameDir", str(self.dir), "--assetsDir", str(self.lab.mc / "assets"),
               "--assetIndex", info["index"], "--uuid", "0" * 32, "--accessToken", "0", "--userType", "legacy", "--versionType", "release", "--width", "854", "--height", "480"]
        self.p = subprocess.Popen(cmd, cwd=self.dir, stdout=out, stderr=subprocess.STDOUT)
        end = time.monotonic() + seconds
        while True:
            try:
                self.s = socket.create_connection(("127.0.0.1", self.port), 2); self.s.settimeout(90); self.f = self.s.makefile("r", encoding="utf-8"); self.lock = threading.Lock()
                if self.do("screen") in ("title",) or self.do("screen").startswith("other"): break
                self.s.close()
            except (OSError, ValueError, ConnectionError): pass
            if self.p.poll() is not None or time.monotonic() > end: raise RuntimeError(f"{self.name} didn't start: " + self.log.since(0)[-4000:])
            time.sleep(0.5)
        time.sleep(3)  # the red loading screen goes away while the title is drawn. In the world nothing is, and it would swallow every click
        return self

    def do(self, line):
        with self.lock:
            self.s.sendall((line + "\n").encode()); said = self.f.readline()
        if not said: raise ConnectionError(f"{self.name}'s game is gone")
        said = said.strip()
        if said.startswith("error"): self.lab.trace(f"{self.name}: {line} => {said}")
        return said

    @slowly
    def join(self, address=None, seconds=60):
        to = "join " + (address or f"127.0.0.1:{self.server.props['server-port']}"); mark = self.mark(); self.do(to)
        end = time.monotonic() + seconds; again = 0
        while self.do("state") == "none" or self.do("screen") in ("loading", "connecting"):
            if again < 2 and (why := re.search("Client disconnected with reason: (.*)", self.log.since(mark))): again += 1; self.lab.say(f"{self.name} was sent away while joining ({why[1].strip()}), and tries again"); time.sleep(3); mark = self.mark(); self.do(to)
            if time.monotonic() > end: raise RuntimeError(f"{self.name} didn't get in: {self.do('screen')} " + self.log.since(0)[-3000:])
            time.sleep(0.25)
        time.sleep(1)
        return self

    def leave(self):
        self.do("leave"); time.sleep(1); end = time.monotonic() + 15
        while self.do("state") != "none" and time.monotonic() < end: time.sleep(0.25)

    def say(self, *lines):
        """Types into the chat, as a player would. '(3 s)' waits"""
        for l in lines:
            m = re.fullmatch(r"\((\d+(?:\.\d+)?) s\)", l)
            if m: time.sleep(float(m[1])); continue
            if l == "#elytra": self.arrived()
            self.lab.trace(f"{self.name}: {l}")
            self.do("chat " + l); time.sleep(0.1)

    def arrived(self, seconds=3):
        """Waits until the game shows him where the server has him. The console's tp answers before the game has heard of it, and an #elytra typed in between looks for a way from where he was: he glides down without one"""
        if not self.server or not getattr(self.server, "rcon", None): return
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            q, p = self.state(), self.server.pos(self.name)
            if not q or not p or max(abs(q["pos"][i] - p[i]) for i in (0, 2)) < 6 and abs(q["pos"][1] - p[1]) < 12: return
            time.sleep(.02)

    def by_hand(self, line, pause=0.12):
        """Opens the chat and types letter by letter, then Enter"""
        self.do("open"); time.sleep(0.3)
        for c in line: self.do("type " + c if c != " " else "type"); time.sleep(pause)
        self.do("press 257")

    def mark(self): return self.log.size()

    def said(self, tick=0):
        """The chat with the tick of each line, from the recording"""
        r = []
        for l in open(self.rec, encoding="utf-8", errors="replace"):
            if l.startswith("C "):
                w = l.rstrip("\n").split(" ", 2)
                if len(w) > 2 and int(w[1]) >= tick: r.append((int(w[1]), w[2]))
        return r

    def chat(self, mark=0):
        """What stood in the chat since the mark"""
        return [m[1] for m in re.finditer(r"\[CHAT\] (.*)", self.log.since(mark))]

    def wait(self, pattern, seconds, mark):
        end = time.monotonic() + seconds
        while True:
            for l in self.chat(mark):
                if re.search(pattern, l): return l
            if time.monotonic() > end or self.p.poll() is not None: return None
            time.sleep(0.1)

    def state(self):
        w = self.do("state").split()
        if w[0] != "T": return None
        n = [float(x) for x in w[4:15]]
        return {"tick": int(w[1]), "time": int(w[2]), "pos": n[0:3], "vel": n[3:6], "yaw": n[6], "pitch": n[7], "hp": n[8], "food": n[9], "air": n[10], "flags": w[15], "rockets": int(w[16]), "wing": int(w[17]), "burning": int(w[18]), "dim": w[19]}

    def dump(self, x1, y1, z1, x2, y2, z2):
        """{(x, y, z): block} as his own game sees it"""
        f = self.dir / "box.txt"; self.do(f"dump {x1} {y1} {z1} {x2} {y2} {z2} {f}"); cells = []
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

    def until(self, what, seconds, every=0.1):
        """Waits until what(state) is true. The time it took, or None"""
        t = time.monotonic()
        while time.monotonic() - t < seconds:
            s = self.state()
            if s and what(s): return time.monotonic() - t
            if self.p.poll() is not None: return None
            time.sleep(every)
        return None

    def ticks(self):
        """Every tick so far, as (tick, server time, ms since the last, pos, vel, yaw, pitch, hp, food, air, flags, rockets, wing, burning)"""
        rows = []
        for l in open(self.rec, encoding="utf-8", errors="replace"):
            w = l.split()
            if w and w[0] == "T" and len(w) >= 19:
                n = [float(x) for x in w[4:15]]
                rows.append((int(w[1]), int(w[2]), int(w[3]) / 1000, tuple(n[0:3]), tuple(n[3:6]), n[6], n[7], n[8], n[9], n[10], w[15], int(w[16]), int(w[17]), int(w[18])))
        return rows

    def stop(self):
        if self.p and self.p.poll() is None:
            try: self.do("quit")
            except Exception: pass
            try: self.p.wait(20)
            except subprocess.TimeoutExpired: self.p.kill(); self.p.wait()


ports = threading.Lock()


class Lab:
    def __init__(self, out, mc, mod, jars, work="work"):
        self.out, self.mc, self.mod, self.jars, self.work = pathlib.Path(out).resolve(), pathlib.Path(mc).resolve(), pathlib.Path(mod).resolve(), jars, pathlib.Path(work).resolve()
        self.out.mkdir(parents=True, exist_ok=True); self.work.mkdir(parents=True, exist_ok=True)
        f = self.mc / "launch.json"; self.version = json.loads(f.read_text()).get("version", minecraft.VERSION) if f.exists() else minecraft.VERSION
        self.games, self.servers, self.results, self.t0, self.r0 = [], [], [], time.monotonic(), CLOCK.real()
        self.tr = open(self.out / "trace.txt", "a", encoding="utf-8")

    def since(self, *version): return minecraft.num(self.version) >= version

    def tool(self, name):
        """A helper of the test lists: the build's own, or the lab's copy where a build has none"""
        f = self.src / "mac-test" / name; return f if f.exists() else pathlib.Path(__file__).parent / "data/mac-test" / name

    def plans(self):
        """The houses and what counts them: the build's own, or the lab's copy where a build has none"""
        f = self.src / "swarm/plans"; return f if f.exists() else pathlib.Path(__file__).parent / "data/plans"

    def trace(self, s):
        self.tr.write(f"{time.monotonic() - self.t0:8.1f} {s}\n"); self.tr.flush()

    def say(self, s): print(f"[{time.monotonic() - self.t0:6.0f} s] {s}", flush=True); self.trace("# " + s)

    def server(self, name="server", props=None, heap="3G"):
        s = Server(self, self.work / name, props, heap); self.servers.append(s); return s

    def game(self, name, jar=None, view=8, settings=None, server=None, heap="2500M", jvm=(), render=False):
        with ports:  # two threads may ask at once
            g = Game(self, name, self.jars[jar or "new"], view, settings, 4800 + len(self.games), heap, list(jvm), server or (self.servers[-1] if self.servers else None), render)
            self.games.append(g)
        return g

    def result(self, check, what, ok, counted, mark="", notes=()):
        """ok: True, False, or None when the lab couldn't judge it"""
        r = {"check": check, "what": what, "ok": ok, "counted": counted, "mark": mark, "notes": [str(n) for n in notes]}
        self.results.append(r)
        with open(self.out / "results.jsonl", "a", encoding="utf-8") as f: f.write(json.dumps(r) + "\n")
        self.say(f"RESULT {check} {'pass' if ok else 'can not say' if ok is None else 'MISS'}: {what}. {counted}" + (f" (mark {mark})" if mark else "") + "".join("\n      " + str(n) for n in notes))
        return ok

    def speed(self):
        """How well the machine kept up: the game's ticks, and the server's own complaints. All in the test's own time"""
        self.say(f"SPEED the test's clock ran up to {CLOCK.speed:g} times as fast: {time.monotonic() - self.t0:.0f} s of the test in {CLOCK.real() - self.r0:.0f} real seconds")
        for g in self.games:
            for rec in sorted(self.out.glob(f"{g.name}-*.rec")):
                gaps = sorted(int(l.split()[3]) / 1000 for l in open(rec, errors="replace") if l.startswith("T ") and len(l.split()) > 4)[:-1]
                if gaps: self.say(f"SPEED {rec.stem}: {len(gaps)} ticks, middle {gaps[len(gaps) // 2]:.0f} ms, 99% under {gaps[int(len(gaps) * .99)]:.0f} ms, {sum(x > 100 for x in gaps)} over 100 ms, {sum(x > 250 for x in gaps)} over 250 ms")
        for s in sorted(self.out.glob("server-*.log")):
            late = re.findall(r"Can't keep up.*?Running (\d+)ms", s.read_text(errors="replace"))
            said = s.read_text(errors="replace"); back = len(re.findall(r"moved too quickly", said)), len(re.findall(r"moved wrongly", said))
            if any(back): self.say(f"SPEED {s.stem}: put a player back {back[0]} times for moving too quickly and {back[1]} times for moving wrongly")
            self.say(f"SPEED {s.stem}: says {len(late)} times that it can't keep up, {sum(map(int, late))} ms in all")

    def close(self):
        with CLOCK.slowly():
            for g in self.games: g.stop()
            for s in self.servers: s.stop()
        self.speed()
