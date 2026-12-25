#!/usr/bin/env python3
"""cut.py PLAN.json FILMS OUT.mp4: puts the views of a crew together. PLAN is lab/crewfilm.json with "cut": [["grid", shot, text] | [view number, shot, text]].
Every view has the same shots, so shot K of all of them is the same moment."""
import json, pathlib, subprocess, sys
p = json.load(open(sys.argv[1])); films = pathlib.Path(sys.argv[2]); out = sys.argv[3]
v = p["views"]; W, H = 1920, 1080; font = "/usr/share/fonts/opentype/inter/Inter-SemiBold.otf"
def begin(view, k): return sum(s[1] for s in view["shots"][:k])
def text(t, x, y, size, alpha=1): return f"drawtext=fontfile={font}:text='{t}':x={x}:y={y}:fontsize={size}:fontcolor=white@{alpha}:shadowcolor=black@0.55:shadowx=1:shadowy=1" if t else "null"
parts = []
def nr(w, k): return w["names"].index(k) if isinstance(k, str) else k
for n, (which, name, words, *only) in enumerate(p["cut"]):
    skip, long = only or (0, None)  # only this part of the shot
    f = f"/tmp/part{n:02}.mp4"
    if which == "grid":
        ins = []; chain = []
        for i, w in enumerate(v):
            k = nr(w, name)
            ins += ["-ss", str(begin(w, k) + skip), "-t", str(long or w["shots"][k][1]), "-i", str(films / w["name"] / "film.mp4")]
            chain.append(f"[{i}:v]scale={W//2-2}:{H//2-2},{text('Bot ' + str(w['of']), 22, H//2-48, 22, 0.9)}[a{i}]")
        chain.append("[a0][a1][a2][a3]xstack=inputs=4:layout=0_0|w0+4_0|0_h0+4|w0+4_h0+4:fill=black[g]")
        chain.append(f"[g]pad={W}:{H}:0:0,{text(words, '(w-tw)/2', '(h-th)/2', 40)},format=yuv420p[o]")
        cmd = ["ffmpeg", "-v", "error", "-y", *ins, "-filter_complex", ";".join(chain), "-map", "[o]"]
    else:
        w = v[which]; k = nr(w, name)
        cmd = ["ffmpeg", "-v", "error", "-y", "-ss", str(begin(w, k) + skip), "-t", str(long or w["shots"][k][1]), "-i", str(films / w["name"] / "film.mp4"), "-vf", f"scale={W}:{H}:flags=lanczos,{text(words, 60, H-100, 40)},format=yuv420p"]
    subprocess.run([*cmd, "-r", "30", "-c:v", "libx264", "-crf", "14", "-preset", "veryfast", f], check=True); parts.append(f)
open("/tmp/parts.txt", "w").write("".join(f"file '{f}'\n" for f in parts))
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", "/tmp/parts.txt", "-c:v", "libx264", "-crf", str(p.get("crf", 21)), "-preset", "medium", "-movflags", "+faststart", out], check=True)
print(subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration,size", "-of", "csv", out], capture_output=True, text=True).stdout)
