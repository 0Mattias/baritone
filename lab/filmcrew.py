#!/usr/bin/env python3
"""filmcrew.py MC JAR BRAIN TAPES VIEW OUT: one view of a crew's run, as lab/crewfilm.json asks for it. TAPES has Bot1/tap.zst and so on.
Times of shots are seconds on the run's own clock, the one in its logs, so the same moment can be filmed from all of them."""
import functools, json, os, pathlib, shutil, subprocess, sys, time
print = functools.partial(print, flush=True)
here = pathlib.Path(__file__).resolve().parent
mc, jar, brain, tapes = (pathlib.Path(p).resolve() for p in sys.argv[1:5]); out = pathlib.Path(sys.argv[6]).resolve()
p = json.loads((here / "crewfilm.json").read_text()); v = next(v for v in p["views"] if v["name"] == sys.argv[5]); rate = p.get("rate", 20)
tape = tapes / f"Bot{v['of']}"
began = int(next(l for l in (tape / "tap.log").read_text().splitlines() if l.startswith("began")).split()[1])
d = pathlib.Path("film").resolve(); d.mkdir(exist_ok=True); out.mkdir(exist_ok=True)
subprocess.run(f"zstd -dq < {tape}/tap.zst > {d}/tape; ls -la {d}/tape; {brain} poses {d}/tape > {d}/poses.tsv", shell=True)
lines = (d / "poses.tsv").read_text().splitlines(); print(len(lines), "ticks", lines[1], lines[-1])
at = lambda clock: p["zero"] + clock * 1000 * 20 / rate - began
(d / "shots.tsv").write_text("\n".join(" ".join(str(x) for x in [round(at(s[0])), s[1], s[2] * rate / 20, *s[3:]]) for s in v["shots"]) + "\n"); print((d / "shots.tsv").read_text())
port = os.environ.get("LAB_PORT", "25566")  # so that two can be made at once
game = pathlib.Path("filmgame").resolve(); game.mkdir(exist_ok=True)
w, h = v.get("size", p.get("size", [1280, 720]))
replay = subprocess.Popen([str(brain), "replay", str(d / "tape"), port], stdout=open(out / "replay.log", "w"), stderr=subprocess.STDOUT)
time.sleep(5 + (d / "tape").stat().st_size / 5e8)
env = dict(os.environ, LAB_USER=f"Bot{v['of']}", LAB_ARGS=f"--quickPlayMultiplayer 127.0.0.1:{port}", LAB_WIDTH=str(w), LAB_HEIGHT=str(h), LAB_FILM="1")
g = subprocess.Popen(["timeout", "18000", "xvfb-run", "-a", "-s", f"-screen 0 {w}x{h}x24", "python3", str(here / "launch.py"), "run", str(mc), str(game), str(jar), f"-Dlab.film={d}", f"-Dlab.say={int(port) + 1}", f"-Dlab.tick={1000 / rate:g}", f"-Dlab.fps={p.get('fps', 30)}"],
    stdout=open(out / "game.log", "w"), stderr=subprocess.STDOUT, env=env)
start = last = time.time(); n = 0; print("the game starts", time.strftime("%H:%M:%S"))
while g.poll() is None:
    time.sleep(10); k = len(list(d.glob("f*.png")))
    if k and not n: print("first picture", time.strftime("%H:%M:%S"))
    if k != n: n, last = k, time.time()
    if time.time() - last > 2400: print("nothing new for 40 minutes"); break
print(n, "pictures in", round(time.time() - start), "seconds"); g.kill(); replay.kill()
if (d / "frames.tsv").exists(): shutil.copy(d / "frames.tsv", out)
if n: subprocess.run(f"ffmpeg -v error -y -framerate {p.get('fps', 30)} -i {d}/f%06d.png -c:v libx264 -crf {p.get('crf', 19)} -preset slow -pix_fmt yuv420p {out}/film.mp4; ls -la {out}", shell=True)
