"""Plays what bots built in real Minecraft once more in real Minecraft, for the film: replay FILM.txt SCRIPT.txt [--size 1920x1080] [--every 1] [--from 0] [--to 999].
Block changes and places come from the recording of parts/town.py. The players that stand in for the bots are moved to where the bots were."""
import argparse, bisect, collections, math, re, shutil, time
import parts.town as T
from swarm import FLAT, G
OY = T.OY
LOOSE = re.compile("trapdoor|door|torch|lantern|carpet|ladder|pane|fence|wall|poppy|cornflower|dandelion|allium|daisy|bluet|tulip|grass$|fern|campfire")


def curve(k, t):
    """Through the points, smooth in between"""
    if t <= k[0][0]: return k[0][1]
    if t >= k[-1][0]: return k[-1][1]
    i = max(j for j, p in enumerate(k) if p[0] <= t); (t0, a), (t1, b) = k[i], k[i + 1]; h = t1 - t0; s = (t - t0) / h
    def slope(i, c):
        if i == 0: return (k[1][1][c] - k[0][1][c]) / (k[1][0] - k[0][0])
        if i == len(k) - 1: return (k[i][1][c] - k[i - 1][1][c]) / (k[i][0] - k[i - 1][0])
        return (k[i + 1][1][c] - k[i - 1][1][c]) / (k[i + 1][0] - k[i - 1][0])
    return [(2 * s**3 - 3 * s**2 + 1) * a[c] + (s**3 - 2 * s**2 + s) * h * slope(i, c) + (-2 * s**3 + 3 * s**2) * b[c] + (s**3 - s**2) * h * slope(i + 1, c) for c in range(len(a))]


def line(k, t):
    if t <= k[0][0]: return k[0][1]
    if t >= k[-1][0]: return k[-1][1]
    i = max(j for j, p in enumerate(k) if p[0] <= t); (t0, a), (t1, b) = k[i], k[i + 1]; return a + (b - a) * (t - t0) / (t1 - t0)


def fold(v, n): v %= 2 * n; return v if v < n else 2 * n - 1 - v


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("film"); a.add_argument("script"); a.add_argument("--size", default="1920x1080"); a.add_argument("--every", type=int, default=1); a.add_argument("--from", dest="start", type=float, default=0); a.add_argument("--to", type=float, default=1e9); a.add_argument("--round", type=int, default=96); a = a.parse_args(more)
    old = T.Grid(T.here / "before.grid"); events, tracks = [], collections.defaultdict(list)
    for l in open(a.film):
        w = l.rstrip("\n").split(" ", 5)
        if w[0] == "C": events.append((float(w[1]), (int(w[2]), int(w[3]), int(w[4])), w[5]))
        elif w[0] == "B": q = l.split(); tracks[q[2]].append((float(q[1]), [float(v) for v in q[3:8]]))
    zero = min(e[0] for e in events) - 5; events = [(t - zero, p, b) for t, p, b in events]; events.sort(key=lambda e: (e[0], bool(LOOSE.search(T.split(e[2])[0])), e[1][1])); tracks = {n: [(t - zero, v) for t, v in k] for n, k in tracks.items()}; last = events[-1][0]
    time_, hour, takes = [], [], []
    for l in open(a.script):
        w = l.split("#")[0].split()
        if not w: continue
        num = lambda s: last + float(s[3:] or 0) if s.startswith("end") else float(s)
        if w[0] == "time": time_.append((float(w[1]), num(w[2])))
        elif w[0] == "hour": hour.append((float(w[1]), float(w[2])))
        elif w[0] == "take": takes.append({"from": float(w[1]), "to": float(w[2]), "follow": w[4] if len(w) > 4 else None, "k": []})
        elif w[0] == "k": takes[-1]["k"].append((float(w[1]), [float(v) for v in w[2].split(",") + w[3].split(",")]))
    s = lab.server("replay", props={"level-type": "minecraft\\:flat", "generator-settings": FLAT, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 14, "simulation-distance": 6, "max-players": 9}, heap="3G")
    pack = s.world / "datapacks/town"; (pack / "data/town/structure").mkdir(parents=True); (pack / "pack.mcmeta").write_text('{"pack":{"pack_format":61,"description":"town"}}'); put = []; r = a.round // 32 * 32
    col = {}
    for cx in range(-r, old.w + r, 32):
        for cz in range(-r, old.l + r, 32):
            cells = {}
            for z in range(cz, cz + 32):
                for x in range(cx, cx + 32):
                    f = (fold(x, old.w), fold(z, old.l))
                    if f not in col: col[f] = [(y, b) for y in range(old.a[1], old.a[4] + 1) for wy in (y + OY,) for b in (old[f[0], y, f[1]],) if b != ("stone" if wy < G - 4 else "dirt" if wy < G - 1 else "grass_block" if wy == G - 1 else T.AIR)]
                    for y, b in col[f]: cells[x - cx, y - old.a[1], z - cz] = b
            n = f"p{len(put)}"; T.template(pack / f"data/town/structure/{n}.nbt", (32, old.h, 32), cells); put.append((n, cx, cz))
    lab.say(f"{len(put)} pieces of land are written"); s.start(); cs = range((-r) // 16, (old.w + r) // 16, 8)
    s("gamerule randomTickSpeed 0", "gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doFireTick false", "gamerule doTileDrops false", "gamerule sendCommandFeedback false", "gamerule spawnRadius 0", "time set 1000", "weather clear", *(f"forceload add {x * 16} {z * 16} {x * 16 + 127} {z * 16 + 127}" for x in cs for z in cs)); time.sleep(25)
    for n, x, z in put: s(f"place template town:{n} {x} {old.a[1] + OY} {z}")
    s("kill @e[type=item]", "setworldspawn 111 64 72"); lab.say("the land stands"); W, H = map(int, a.size.split("x"))
    cam = lab.game("Camera", view=14, server=s, heap="3G"); cam.size = (W, H); cam.options = {"graphicsMode": "1", "ao": "true", "entityShadows": "true", "mipmapLevels": "4", "maxFps": "60", "fov": "0.0", "particles": "1"}; cam.start().join(); s("gamemode spectator Camera", "tp Camera 111 90 72"); cam.do("gui off"); cam.do("render on"); (cam.dir / "screenshots").mkdir(exist_ok=True)
    names = sorted(tracks); hands = {}
    for n in names: g = lab.game(n, view=3, server=s, heap="1200M"); g.start().join(); s(f"gamemode creative {n}", f"attribute {n} minecraft:gravity base set 0"); g.do("gui off")
    time.sleep(15); done = 0; pic = 0; t0 = time.monotonic(); total = int(min(takes[-1]["to"], a.to) * 30); state = lambda n, t: curve_track(tracks[n], t)
    for f in range(0, total, a.every):
        sec = f / 30; t = line(time_, sec); cmds = []
        while done < len(events) and events[done][0] <= t:
            _, p, b = events[done]; done += 1
            if "piston" not in b: cmds.append(f"setblock {p[0]} {p[1] + OY} {p[2]} {b}")
            if b != T.AIR and names:
                n = min(names, key=lambda n: math.dist(state(n, t)[:3], p)); i = T.item(b)
                if i and hands.get(n) != i and math.dist(state(n, t)[:3], p) < 7: hands[n] = i; cmds.append(f"item replace entity {n} weapon.mainhand with {i}")
        if sec < a.start: s(*cmds); continue
        for n in names: v = state(n, t); cmds.append(f"tp {n} {v[0]:.3f} {v[1] + OY:.3f} {v[2]:.3f} {v[3]:.1f} {v[4]:.1f}")
        k = next((q for q in takes if q["from"] <= sec < q["to"]), takes[-1]); v = curve(k["k"], sec)
        if k["follow"]: o = smooth_track(tracks[k["follow"]], t); v = [v[i] + o[i % 3] for i in range(6)]
        dx, dy, dz = v[3] - v[0], v[4] - v[1], v[5] - v[2]; yaw = math.degrees(math.atan2(-dx, dz)); pitch = math.degrees(math.atan2(-dy, math.hypot(dx, dz)))
        cmds += [f"time set {int(line(hour, sec))}", f"tp Camera {v[0]:.3f} {v[1] + OY - 1.62:.3f} {v[2]:.3f} {yaw:.3f} {pitch:.3f}"]; s(*cmds)
        end = time.monotonic() + 1
        while time.monotonic() < end:
            st = cam.state()
            if st and math.dist(st["pos"], (v[0], v[1] + OY - 1.62, v[2])) < .02: break
            time.sleep(.01)
        time.sleep(.22 if len(cmds) > 12 else .13); cam.do(f"shot r{f:05}.png"); time.sleep(.07); pic += 1
        if pic % 60 == 0: lab.say(f"{pic} pictures, second {sec:.1f} of {total / 30:.1f}, {done} of {len(events)} changes, {(time.monotonic() - t0) / pic:.2f} s each")
    d = cam.dump(98, 22 + OY, 47, 141, 47 + OY, 106); end = {}
    for _, p, b in events: end[p] = b
    off = [(p, b, d.get((p[0], p[1] + OY, p[2]))) for p, b in end.items() if T.fits(d.get((p[0], p[1] + OY, p[2]), T.AIR), b) != "same"]; lab.result("replay", "The film shows what the bots built", len(off) == 0 if done == len(events) else None, f"{len(off)} of {len(end)} blocks differ from the recording", "none", off[:20])
    time.sleep(3); shutil.move(cam.dir / "screenshots", lab.out / "frames"); lab.say(f"pictures in {lab.out / 'frames'}")


def curve_track(k, t):
    i = bisect.bisect_right(k, t, key=lambda q: q[0]); a, b = k[max(0, i - 1)], k[min(i, len(k) - 1)]
    q = 0 if b[0] <= a[0] else min(1, max(0, (t - a[0]) / (b[0] - a[0]))); return [x + (y - x) * q for x, y in zip(a[1], b[1])]


def smooth_track(k, t): p = [curve_track(k, t + d * .4)[:3] for d in range(-8, 9)]; return [sum(q[i] for q in p) / len(p) for i in range(3)]
