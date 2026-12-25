#!/usr/bin/env python3
"""Several bots in one real world: crew.py MC JAR BRAIN BOTS SEED MINUTES OUT RATE
Starts a private server that only this machine can reach, a game without a picture for each bot, and one brain for all of them. No command
helps the bots. LAB_SHIFT moves its ports, so that several worlds fit on one machine. RATE only makes the server's clock run faster, for the mobs as well. With one bot it is the same, to compare them."""
import json, os, pathlib, re, shutil, signal, socket, struct, subprocess, sys, time
here = pathlib.Path(__file__).resolve().parent
mc, jar, brain = (pathlib.Path(p).resolve() for p in sys.argv[1:4])
bots, seed, minutes, out, rate = int(sys.argv[4]), sys.argv[5], float(sys.argv[6]), pathlib.Path(sys.argv[7]).resolve(), float(sys.argv[8])
end = time.time() + minutes * 60
out.mkdir(parents=True, exist_ok=True)
names = [f"Bot{i + 1}" for i in range(bots)]
shift = int(os.environ.get("LAB_SHIFT", 0)); GAME, RCON, TAP, BRAIN = 25565 + shift, 25575 + shift, 25566 + shift, 4747 + shift
server = pathlib.Path("server").resolve(); server.mkdir(exist_ok=True)
view = os.environ.get("LAB_VIEW", "10")
(server / "eula.txt").write_text("eula=true\n")
word = os.urandom(12).hex()
(server / "server.properties").write_text("\n".join([f"level-seed={seed}", "server-ip=127.0.0.1", f"server-port={GAME}", "online-mode=false", "difficulty=normal", "gamemode=survival",
    f"view-distance={view}", "simulation-distance=10", "spawn-protection=0", "max-tick-time=-1", "enable-rcon=true", f"rcon.password={word}", f"rcon.port={RCON}",
    "enable-query=false", "sync-chunk-writes=false", "motd=private test", f"max-players={bots}", "allow-nether=true", "pause-when-empty-seconds=-1"]) + "\n")
all_ = []
def start(cmd, log, **kw):
    p = subprocess.Popen(cmd, stdout=open(log, "ab"), stderr=subprocess.STDOUT, start_new_session=True, **kw); all_.append(p); return p
def port(n, seconds):
    for _ in range(seconds * 2):
        try: socket.create_connection(("127.0.0.1", n), 1).close(); return True
        except OSError: time.sleep(0.5)
    return False
class Rcon:
    def __init__(s): s.s = socket.create_connection(("127.0.0.1", RCON), 10); s(word, 3)
    def __call__(s, text, kind=2):
        b = struct.pack("<ii", 1, kind) + text.encode() + b"\0\0"; s.s.sendall(struct.pack("<i", len(b)) + b)
        n = struct.unpack("<i", s.read(4))[0]; return s.read(n)[8:-2].decode(errors="replace")
    def read(s, n):
        b = b""
        while len(b) < n:
            more = s.s.recv(n - len(b))
            if not more: raise OSError("gone")
            b += more
        return b
srv = start(["java", "-Xms1G", "-Xmx" + os.environ.get("LAB_SERVER", "3G"), "-XX:+UseG1GC", "-jar", str(mc / "server.jar"), "nogui"], out / "server.log", cwd=server)
print("server is up:", port(RCON, 180), flush=True)
rcon = Rcon()
# until all of them are there the clock stands still, so nobody has a head start
print(rcon("tick freeze"), flush=True)
think = start([str(brain), "together", str(BRAIN), "1000", str(out), str(bots)], out / "brain.out")
class Client:
    def __init__(s, i):
        s.i, s.name, s.away, s.starts = i, names[i], 0, 0
        s.dir = pathlib.Path(f"game{i + 1}").resolve(); (s.dir / "baritone").mkdir(parents=True, exist_ok=True); (s.dir / "schematics").mkdir(exist_ok=True)
        (out / s.name).mkdir(exist_ok=True)
        for f in (here.parent / "brain/plans").glob("*.schem"): shutil.copy(f, s.dir / "schematics")
        (s.dir / "baritone/settings.txt").write_text(f"swarmPlanner 127.0.0.1:{BRAIN}\n")
        # the tap writes down what goes through, to look at it again later
        s.tap = start(f"exec {brain} tap {TAP + i} 127.0.0.1:{GAME} | (trap '' TERM INT; exec zstd -q -3 -T1 -f -o {out}/{s.name}/tap.zst)", out / s.name / "tap.log", shell=True)
        time.sleep(0.5); s.play()
    def play(s):
        s.starts += 1
        env = dict(os.environ, LAB_USER=s.name, LAB_HEAP=os.environ.get("LAB_HEAP", "2300M" if bots > 1 else "4G"), LAB_ARGS=f"--quickPlayMultiplayer 127.0.0.1:{TAP + s.i}")
        s.p = start(["xvfb-run", "-a", "-s", "-screen 0 854x480x24", "python3", str(here / "launch.py"), "run", str(mc), str(s.dir), str(jar)], out / s.name / "game.log", env=env)
    def kill(s):
        try: os.killpg(s.p.pid, signal.SIGKILL)
        except OSError: pass
def on():
    t = rcon("list"); return [n for n in names if re.search(rf"\b{n}\b", t)]
clients = []
for i in range(bots): clients.append(Client(i)); time.sleep(4)
t0 = time.time()
while len(on()) < bots and time.time() < t0 + 420:
    time.sleep(1)
    for c in clients:
        if c.p.poll() is not None and c.starts < 5: print(c.name, "didn't start, again", flush=True); c.play()
print("in the world:", on(), round(time.time() - t0), "s", flush=True)
time.sleep(5)
kit = os.environ.get("LAB_KIT")
if kit:
    # only for trying a later part of the way by itself. such a run says nothing about how far they get alone
    for c in json.loads((here / "kits.json").read_text())[kit]: print(c, "->", rcon(re.sub(r"\bBot\b", "@a", c)), flush=True)
print(rcon(f"tick rate {rate}"), rcon("tick unfreeze"), flush=True)
def push():
    if os.environ.get("LAB_PUSH"): subprocess.run(["bash", str(here / "push-crew.sh"), str(out), os.environ["LAB_PUSH"]])
times = open(out / "machine.tsv", "a"); next_look, next_push = time.time() + 60, time.time() + 150
while time.time() < end and think.poll() is None and srv.poll() is None:
    time.sleep(5)
    for c in clients:
        if c.p.poll() is not None and c.starts < 40: print(time.strftime("%H:%M:%S"), c.name, "is gone, start it again", flush=True); c.play()
    if time.time() > next_look:
        next_look += 60
        try: there = on(); t = rcon("tick query").replace("\n", " ")
        except Exception as e: there, t = names, str(e); rcon = Rcon() if srv.poll() is None else rcon
        mem = [l.split()[1] for l in open("/proc/meminfo") if l.startswith("MemAvailable")][0]
        times.write(time.strftime("[%H:%M:%S] ") + f"on={len(there)} load={os.getloadavg()[0]:.1f} free={int(mem) // 1024}M {t}\n"); times.flush()
        for c in clients:
            c.away = 0 if c.name in there else c.away + 1
            if c.away >= 3: print(time.strftime("%H:%M:%S"), c.name, "isn't on the server, start its game again", flush=True); c.kill(); c.play(); c.away = 0
    if time.time() > next_push: next_push += 200; push()
print("over:", "the brain ended" if think.poll() is not None else "the server ended" if srv.poll() is not None else "the time is up", flush=True)
try:
    for n in names: print(n, rcon(f"data get entity {n} Inventory")[:2000])
    rcon("save-all flush"); rcon("stop"); srv.wait(60)
except Exception as e: print(e)
for p in all_:
    try: os.killpg(p.pid, signal.SIGTERM)
    except OSError: pass
time.sleep(8); push()  # the tapes still have to be written to their end
