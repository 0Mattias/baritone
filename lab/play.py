#!/usr/bin/env python3
"""One bot in one real world: play.py MC JAR BRAIN SEED MINUTES OUT [RATE]
Starts a private server that only this machine can reach, the game without a picture, and the brain, and writes what happened into OUT.
No command helps the bot. RATE only makes the server's clock run faster, for the mobs as well."""
import os, pathlib, re, shutil, signal, socket, struct, subprocess, sys, time
here = pathlib.Path(__file__).resolve().parent
mc, jar, brain = (pathlib.Path(p).resolve() for p in sys.argv[1:4])
seed, minutes, out = sys.argv[4], float(sys.argv[5]), pathlib.Path(sys.argv[6]).resolve()
rate = float(sys.argv[7]) if len(sys.argv) > 7 else 20
end = time.time() + minutes * 60
n = int(os.environ.get("LAB_N", "0")) * 100  # each world on this machine has its own doors
PLAN, SERVER, TAP, RCON = 4747 + n, 25565 + n, 25566 + n, 25575 + n
out.mkdir(parents=True, exist_ok=True)
server, game = pathlib.Path("server").resolve(), pathlib.Path("game").resolve()
(game / "baritone").mkdir(parents=True, exist_ok=True); (game / "schematics").mkdir(exist_ok=True); server.mkdir(exist_ok=True)
for f in (here.parent / ("plans" if (here.parent / "plans").exists() else "brain/plans")).glob("*.schem"): shutil.copy(f, game / "schematics")
(game / "baritone/settings.txt").write_text(f"swarmPlanner 127.0.0.1:{PLAN}\navoidance true\nacceptableThrowawayItems dirt,cobblestone,netherrack,stone,cobbled_deepslate,end_stone\n")
(server / "eula.txt").write_text("eula=true\n")
word = os.urandom(12).hex()
(server / "server.properties").write_text("\n".join([f"level-seed={seed}", "server-ip=127.0.0.1", f"server-port={SERVER}", "online-mode=false", "difficulty=normal", "gamemode=survival",
    f"view-distance={os.environ.get('LAB_VIEW', '10')}", "simulation-distance=10", "spawn-protection=0", "max-tick-time=-1", "enable-rcon=true", f"rcon.password={word}", f"rcon.port={RCON}",
    "enable-query=false", "sync-chunk-writes=false", "motd=private test", "max-players=1", "allow-nether=true", "pause-when-empty-seconds=-1"]) + "\n")
all_ = []
def start(cmd, log, **kw):
    p = subprocess.Popen(cmd, stdout=log if log == subprocess.PIPE else open(log, "ab"), stderr=subprocess.STDOUT if log != subprocess.PIPE else subprocess.DEVNULL, start_new_session=True, **kw); all_.append(p); return p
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
def sh(c): subprocess.run(c, shell=True)
srv = start(["java", "-Xms1G", "-Xmx1700M", "-XX:+UseG1GC", "-jar", str(mc / "server.jar"), "nogui"], out / "server.log", cwd=server)
print("server is up:", port(RCON, 240), flush=True)
rcon = Rcon()
if rate != 20: print(rcon(f"tick rate {rate}"), flush=True)
think = start([str(brain), "live", str(PLAN), "1000", str(out)], out / "brain.out")
# a small machine for each: the tap writes down what goes through, to look at it again later
tap = start(f"exec {brain} tap {TAP} 127.0.0.1:{SERVER} | (trap '' TERM; exec zstd -q -3 --single-thread -f -o {out}/tap.zst)", out / "tap.log", shell=True)
time.sleep(1)
def play():
    env = dict(os.environ, LAB_ARGS=f"--quickPlayMultiplayer 127.0.0.1:{TAP}", LAB_WIDTH="320", LAB_HEIGHT="180")
    return start(["xvfb-run", "-a", "-s", "-screen 0 320x240x24", "python3", str(here / "launch.py"), "run", str(mc), str(game), str(jar)], out / "game.log", env=env)
client = play(); starts, away, next_look, next_push = 1, 0, time.time() + 60, time.time() + 150
def push():
    if not os.environ.get("LAB_PUSH"): return
    subprocess.run(["bash", str(here / "push.sh"), str(out), os.environ["LAB_PUSH"]])
first, looks = time.time(), 2
times = open(out / "machine.tsv", "a")
kit = os.environ.get("LAB_KIT")
if kit:
    # only for trying a later part of the way by itself. such a run says nothing about how far the bot gets alone
    import json
    while "Bot" not in rcon("list") and time.time() < end: time.sleep(0.5)
    for c in json.loads((here / "kits.json").read_text())[kit]: print(c, "->", rcon(c), flush=True)
while time.time() < end and think.poll() is None and srv.poll() is None:
    time.sleep(5)
    if client.poll() is not None and starts < 40:
        print("the game is gone, start it again", flush=True); client = play(); starts += 1
    if time.time() > next_look:
        next_look += 60
        try:
            on = "Bot" in rcon("list"); t = rcon("tick query").replace("\n", " ")
        except Exception as e: on, t = False, str(e); rcon = Rcon() if srv.poll() is None else rcon
        times.write(time.strftime("[%H:%M:%S] ") + f"on={on} load={os.getloadavg()[0]:.1f} {t}\n"); times.flush()
        away = 0 if on else away + 1
        if away >= 3:
            print("the bot isn't on the server, start the game again", flush=True); os.killpg(client.pid, signal.SIGKILL); client = play(); starts += 1; away = 0
    if looks and time.time() > first + 120:
        # what the game's own thread is at, to see whether something holds it up
        looks -= 1
        pid = subprocess.run(["pgrep", "-f", "java.*--username Bot"], capture_output=True, text=True).stdout.split()
        with open(out / "stack.txt", "a") as f:
            for _ in range(10):
                t = subprocess.run(["jstack", pid[-1]], capture_output=True, text=True).stdout if pid else ""
                i = t.find('"Render thread"'); f.write(time.strftime("%H:%M:%S ") + "\n".join(t[i:].split("\n\n")[0].split("\n")[:16]) + "\n\n")
        print(subprocess.run("top -H -b -n 1 | head -25", shell=True, capture_output=True, text=True).stdout, file=open(out / "top.txt", "a"))
    if time.time() > next_push: next_push += 300; push()
print("over:", "the brain ended" if think.poll() is not None else "the server ended" if srv.poll() is not None else "the time is up", flush=True)
try: rcon("save-all flush"); print(rcon("data get entity Bot Inventory")[:3000]); rcon("stop"); srv.wait(60)
except Exception as e: print(e)
for p in all_:
    try: os.killpg(p.pid, signal.SIGTERM)
    except OSError: pass
time.sleep(3); push()
