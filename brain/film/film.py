"""Draws one run as a short film: python3 film/film.py run.tsv out.mp4 [still.png frame ...]
The run comes from `baritone-brain film SEED HOURS > run.tsv`. Needs Pillow, numpy and ffmpeg."""
import subprocess, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H, MAP, PX, FPS = 1280, 720, 880, 10, 30
SECONDS = 32
def font(size, bold=False):
    return ImageFont.truetype(f"/usr/share/fonts/opentype/inter/Inter-{'SemiBold' if bold else 'Regular'}.otf", size)
F = {k: font(*v) for k, v in dict(small=(15, 0), text=(18, 0), step=(18, 1), cap=(26, 1), big=(38, 1), huge=(52, 1)).items()}
BG, PANEL, INK, SOFT, DIM = (15, 18, 22), (22, 26, 32), (236, 239, 243), (150, 160, 172), (72, 81, 93)
GREEN, RED, GOLD, BLUE = (98, 201, 128), (240, 92, 84), (244, 190, 84), (110, 170, 240)
LAND = dict(Plains=(74, 104, 62), Forest=(46, 80, 48), Desert=(150, 134, 88), Snow=(150, 162, 170), Swamp=(62, 78, 56), Ocean=(36, 62, 98), Hills=(96, 98, 94),
            Wastes=(98, 44, 40), Crimson=(120, 32, 40), Warped=(28, 98, 96), Valley=(78, 66, 58), Basalt=(66, 66, 72), LavaSea=(186, 88, 30), EndIsland=(168, 166, 118), Void=(24, 21, 34))
MARKS = "Wood|Stone pickaxe|Cooked food|Iron|Iron armour|Diamonds|Obsidian|The Nether|Blaze rods|Ender pearls|12 eyes of ender|Stronghold|The End|Outer islands|End ship|Elytra".split("|")
WORDS = dict(go="On the way", hunt="Hunting", smelt="Cooking and smelting", ambush="Hunting endermen from under a roof", bridge="Building a bridge over the void",
             fight="Fighting", hide="Closed in, getting well", fetch="Back for what it lost", enter="Through the portal", flee="Running away", craft="Crafting",
             down="Going down to dig", pour="Making obsidian with water", sleep="Sleeping")
WORDS |= {"take elytra": "Up into the End ship", "fill frames": "Eyes into the End portal", "build portal": "Building the Nether portal", "throw eye": "Following an eye of ender"}
WHERE = dict(Overworld="Overworld", Nether="Nether", End="The End")

chunks, rows = [], []
for line in open(sys.argv[1]):
    c = line.rstrip("\n").split("\t")
    if c[0] == "c":
        chunks.append((len(rows), c[1], int(c[2]), int(c[3]), c[4], c[5] == "1", c[6] == "1", int(c[7])))
    else:
        rows.append(dict(t=float(c[1]), dim=c[2], x=float(c[3]), z=float(c[4]), deep=float(c[5]), hp=float(c[6]), food=float(c[7]), armour=float(c[8]), kind=c[9], why=c[10],
                         marks=int(c[11]), dark=c[13] == "1", died=c[14], angry=int(c[15])))
def words(r):
    if r["kind"] == "mine":
        what = r["why"].split(" until")[0].removeprefix("mine ").removeprefix("dig ")
        return dict(diamond="Digging for diamonds", iron="Digging for iron", coal="Digging for coal", logs="Chopping wood", obsidian="Digging obsidian",
                    gold="Digging for gold", gravel="Digging gravel for flint").get(what, "Digging stone")
    if r["why"].startswith("to the "): return "On the way " + r["why"]
    if r["kind"] == "fight": return "Fighting: " + r["why"].split(",")[0]
    return WORDS.get(r["kind"])

SIZE, MID = 1200, 600
land = {d: np.zeros((SIZE, SIZE, 3), np.uint8) + np.array(BG, np.uint8) for d in WHERE}
marks_on, trail, crosses = {d: [] for d in WHERE}, {d: [] for d in WHERE}, {d: [] for d in WHERE}
first, deaths, caption, since = {}, 0, "Nothing in its bag", 0

def clock(t): return f"{int(t // 3600)} h {int(t % 3600 // 60):02d} min"

def bar(d, y, name, v, top, colour):
    d.text((912, y), name, font=F["small"], fill=SOFT)
    for i in range(10):
        x = 990 + i * 26
        full = min(max(v / top * 10 - i, 0), 1)
        d.rounded_rectangle((x, y + 2, x + 21, y + 15), 3, fill=(43, 50, 60))
        if full > 0.05: d.rounded_rectangle((x, y + 2, x + 21 * full, y + 15), 3, fill=colour)

def frame(r, note=None, tint=None):
    im = Image.new("RGB", (W, H), BG)
    dim = r["dim"]
    cx, cz = r["x"] / 16 + MID, r["z"] / 16 + MID
    nx, nz = MAP // PX + 2, H // PX + 2
    x0, z0 = int(cx - nx / 2), int(cz - nz / 2)
    part = np.kron(land[dim][z0:z0 + nz, x0:x0 + nx], np.ones((PX, PX, 1), np.uint8))
    if r["dark"]: part = (part * np.array([0.5, 0.52, 0.72])).astype(np.uint8)
    at = lambda x, z: ((x / 16 + MID - cx) * PX + MAP / 2, (z / 16 + MID - cz) * PX + H / 2)
    ox, oz = at((x0 - MID) * 16, (z0 - MID) * 16)
    im.paste(Image.fromarray(part), (round(ox), round(oz)))
    d = ImageDraw.Draw(im)
    for x, z, ship in marks_on[dim]:
        a, b = at(x, z)
        d.rounded_rectangle((a - 7, b - 7, a + 7, b + 7), 3, fill=GOLD if ship else (150, 110, 170))
    for run in trail[dim]:
        if len(run) > 1: d.line([at(*p) for p in run], fill=(236, 239, 243), width=3, joint="curve")
    for x, z in crosses[dim]:
        a, b = at(x, z)
        for s in (1, -1): d.line((a - 8, b - 8 * s, a + 8, b + 8 * s), fill=RED, width=5)
    a, b = at(r["x"], r["z"])
    d.ellipse((a - 11, b - 11, a + 11, b + 11), fill=BG)
    d.ellipse((a - 8, b - 8, a + 8, b + 8), fill=RED if r["angry"] else BLUE)
    d.rounded_rectangle((20, 20, 20 + 30 + d.textlength(WHERE[dim], F["cap"]), 64), 8, fill=PANEL)
    d.text((35, 26), WHERE[dim], font=F["cap"], fill=INK)
    d.text((24, H - 32), "Made-up world, not Minecraft", font=F["small"], fill=INK, stroke_width=3, stroke_fill=BG)
    text = note or caption
    w = d.textlength(text, F["cap"])
    d.rounded_rectangle((MAP / 2 - w / 2 - 22, H - 118, MAP / 2 + w / 2 + 22, H - 66), 10, fill=(120, 34, 32) if tint == RED else (30, 92, 54) if tint else PANEL)
    d.text((MAP / 2 - w / 2, H - 110), text, font=F["cap"], fill=INK)
    d.rectangle((MAP, 0, W, H), fill=PANEL)
    d.text((912, 22), clock(r["t"]), font=F["big"], fill=INK)
    d.text((912, 72), f"Died {deaths} time{'s' * (deaths != 1)}", font=F["text"], fill=RED if deaths else SOFT)
    bar(d, 108, "Health", r["hp"], 20, RED); bar(d, 132, "Food", r["food"], 20, GOLD); bar(d, 156, "Armour", r["armour"], 20, BLUE)
    for i, name in enumerate(MARKS):
        y = 196 + i * 31.5
        done = i in first
        d.ellipse((914, y + 5, 928, y + 19), fill=GREEN if done else None, outline=GREEN if done else DIM, width=2)
        d.text((942, y), name, font=F["step"], fill=INK if done else DIM)
        if done:
            t = f"{int(first[i] // 3600)}:{int(first[i] % 3600 // 60):02d}"
            d.text((1250 - d.textlength(t, F["text"]), y), t, font=F["text"], fill=SOFT)
    return im

out = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-", "-c:v", "libx264", "-crf", "21",
                        "-preset", "fast", "-pix_fmt", "yuv420p", "-movflags", "+faststart", sys.argv[2]], stdin=subprocess.PIPE)
stills = dict(zip(map(int, sys.argv[4::2]), sys.argv[3::2]))
n = 0
def show(im, times=1):
    global n
    data = im.tobytes()
    for _ in range(times):
        if n in stills: im.save(stills[n])
        out.stdin.write(data); n += 1

ci, last, step = 0, None, rows[-1]["t"] / (SECONDS * FPS)
due, tally = 0, {}
for i, r in enumerate(rows):
    while ci < len(chunks) and chunks[ci][0] <= i:
        _, dim, x, z, kind, water, lava, city = chunks[ci]; ci += 1
        if abs(x) < MID - 60 and abs(z) < MID - 60:
            c = np.array(LAND[kind], float) * (0.94 + 0.12 * ((x * 7 + z * 13) % 5) / 4)
            if water and kind != "Ocean": c = c * 0.5 + np.array((50, 90, 140)) * 0.5
            if lava and kind != "LavaSea": c = np.array((200, 96, 34))
            land[dim][z + MID, x + MID] = c.clip(0, 255)
        if city: marks_on[dim].append((x * 16 + 8, z * 16 + 8, city >= 2))
    run = trail[r["dim"]]
    if not run or last is None or last["dim"] != r["dim"] or last["died"] or np.hypot(last["x"] - r["x"], last["z"] - r["z"]) > 60: run.append([])
    if not run[-1] or np.hypot(run[-1][-1][0] - r["x"], run[-1][-1][1] - r["z"]) > 6: run[-1].append((r["x"], r["z"]))
    for m in range(16):
        if r["marks"] >> m & 1: first.setdefault(m, r["t"])
    if i == 0: show(frame(r), 45)
    if last and last["dim"] != r["dim"]: tally, since, caption = {}, n, words(r) or "Looking around"
    w = words(r)
    if w: tally[w] = tally.get(w, 0) + 1
    if n - since > 32 and tally:
        caption, since, tally = max(tally, key=tally.get), n, {}
    if r["died"]:
        deaths += 1
        crosses[r["dim"]].append((r["x"], r["z"]))
        show(frame(r, "Died: " + {"void": "fell into the void", "fall": "a fall", "fire": "burnt"}.get(r["died"], "a " + r["died"]) + ". It starts again with nothing", RED), 40)
        tally, since = {}, n - 20
    elif r["t"] >= due:
        due = max(due + step, r["t"] - 60)
        show(frame(r))
    last = r
show(frame(last, f"It has the elytra, after {clock(last['t'])}", GREEN), 110)
out.stdin.close(); out.wait()
print(n, "frames", n / FPS, "s")
