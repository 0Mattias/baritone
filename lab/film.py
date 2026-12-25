#!/usr/bin/env python3
"""film.py MC JAR BRAIN TAPE OUT: the pictures that lab/film.json asks for"""
import functools, json, os, pathlib, shutil, subprocess, sys, time
print = functools.partial(print, flush=True)
here = pathlib.Path(__file__).resolve().parent
mc, jar, brain, tape, out = (pathlib.Path(p).resolve() for p in sys.argv[1:6])
p = json.loads(pathlib.Path(os.environ.get("FILM_JSON", here / "film.json")).read_text())
d = pathlib.Path("film").resolve(); d.mkdir(exist_ok=True); out.mkdir(exist_ok=True)
subprocess.run(f"zstd -dq < {tape} > {d}/tape; ls -la {d}/tape; {brain} poses {d}/tape > {d}/poses.tsv", shell=True)
lines = (d / "poses.tsv").read_text().splitlines(); print(len(lines), "ticks", lines[1], lines[-1])
first = float(lines[1].split("\t")[0])
if p.get("anchors"):
    # where the story says it was, and when: the clock of what was written down fits best where the two agree
    import bisect
    at = [[float(v) for v in l.split("\t")[:4]] for l in lines[1:]]; when = [a[0] for a in at]
    def off(o): return sorted((lambda q: abs(q[1] - x) + abs(q[3] - z))(at[min(len(at) - 1, bisect.bisect(when, first + (w + o) * 1000))]) for w, g, x, z in p["anchors"])[: len(p["anchors"]) * 3 // 4]
    best = min((sum(off(o / 4)), o / 4) for o in range(-80, 240)); first += best[1] * 1000; print("the story begins", best[1], "s in, off by", round(best[0] / len(p["anchors"]), 1), "blocks")
# the list of shots counts seconds from when the bot was first there
(d / "shots.tsv").write_text("\n".join(" ".join(str(x) for x in [round(first + s[0] * 1000), *s[1:]]) for s in p["shots"]) + "\n"); print((d / "shots.tsv").read_text())
game = pathlib.Path("filmgame").resolve(); game.mkdir(exist_ok=True)
w, h = p.get("size", [1280, 720])
replay = subprocess.Popen([str(brain), "replay", str(d / "tape")], stdout=open(out / "replay.log", "w"), stderr=subprocess.STDOUT)
time.sleep(5 + (d / "tape").stat().st_size / 5e8)
env = dict(os.environ, LAB_ARGS="--quickPlayMultiplayer 127.0.0.1:25966", LAB_WIDTH=str(w), LAB_HEIGHT=str(h), LAB_FILM="1")
g = subprocess.Popen(["timeout", "14000", "xvfb-run", "-a", "-s", f"-screen 0 {w}x{h}x24", "python3", str(here / "launch.py"), "run", str(mc), str(game), str(jar), f"-Dlab.film={d}", f"-Dlab.tick={p.get('tick', 50)}", f"-Dlab.fps={p.get('fps', 30)}"],
    stdout=open(out / "game.log", "w"), stderr=subprocess.STDOUT, env=env)
began = last = time.time(); n = 0; print("the game starts", time.strftime("%H:%M:%S"))
while g.poll() is None:
    time.sleep(10); k = len(list(d.glob("f*.png")))
    if k and not n: print("first picture", time.strftime("%H:%M:%S"))
    if k != n: n, last = k, time.time()
    if time.time() - last > 900: print("nothing new for 15 minutes"); break
print(n, "pictures in", round(time.time() - began), "seconds"); g.kill(); replay.kill()
if (d / "frames.tsv").exists(): shutil.copy(d / "frames.tsv", out)
if n:
    subprocess.run(f"ffmpeg -v error -y -framerate {p.get('fps', 30)} -i {d}/f%06d.png -c:v libx264 -crf {p.get('crf', 20)} -preset slow -pix_fmt yuv420p {out}/film.mp4", shell=True); 
    # what doesn't fit through goes smaller
    for more in (3, 6, 9):
        if (out / "film.mp4").stat().st_size > 90e6: subprocess.run(f"ffmpeg -v error -y -framerate {p.get('fps', 30)} -i {d}/f%06d.png -c:v libx264 -crf {p.get('crf', 20) + more} -preset slow -pix_fmt yuv420p {out}/film.mp4", shell=True)
    (out / "first").write_text(str(first)); subprocess.run(f"ls -la {out}", shell=True)
