"""The rest of #elytra's known faults: known_M [there,home,push,put,cold,late] [--times 4] [--ms 1000]"""
import argparse, math, time
from batch import Batch, Slow, each
from parts.known_A import go
from parts.known_B import WINGS, STOPS, flies, ready, table, touch, drop
from parts.second_look import awake, shown, watch

ARGS = [None]
FLOOR = (20, 580)
SLAB = "smooth_stone_slab[type=bottom]"


def floor(b, y, z0):
    "Half blocks, which nobody lands on, as far as he can see from where he looks for a place. The goal is at x 300"
    if b.passed(f"block 300 {y} {z0} smooth_stone_slab"): return
    for x in range(FLOOR[0] - 16, FLOOR[1] + 16, 160): b.c(*(f"forceload add {x} {z} {x + 159} {z + 159}" for z in range(z0 - 240, z0 + 240, 160)), "(6 s)", *(f"fill {max(x, FLOOR[0])} {y} {z} {min(x + 159, FLOOR[1])} {y} {z + 79} {SLAB}" for z in range(z0 - 240, z0 + 240, 80)), "forceload remove all")


def off(b, auto, z):
    "In the air at once, whatever the build does with elytraAutoJump up there"
    ready(b, z, "#elytraAutoJump false"); b.t(f"#goal 300 {z}"); b.c(f"tp @p 0.5 100 {z}.5 -90 0"); b.t("#elytra"); up = b.g.until(flies, 4) is not None; b.t(f"#elytraAutoJump {auto}"); return up


def there(b):
    "At the goal, nowhere to land, elytraAutoJump on: how often does he come down?"
    floor(b, -61, 3120); good, notes, ups = 0, [], 0  # and a flight of stairs up to a ledge to jump off from
    b.c("forceload add 280 3100 330 3130", "(2 s)", *(f"fill {296 + i} -60 3110 {296 + i} {-60 + i} 3112 white_wool" for i in range(13)), "fill 309 -60 3108 316 -49 3114 white_wool", f"fill 309 -48 3108 316 -48 3114 {SLAB}")
    for i in range(2):
        b.t("#stop"); b.g.do(f"mark there {i}"); b.c("effect give @p resistance infinite 4 true"); up = off(b, "true", 3120); b.mark(); s = watch(b, 220, r"Stuck|Down near the goal|Done :|Failed"); b.c("(2 s)"); n = len(b.said("gliding down")); again = b.g.until(flies, 8) is not None
        ok = bool(up and s.line and "Down near" in s.line and n == 1 and not again); good += ok; ups += up; notes.append(f"glided {up}, {n} times down, up again {again}, {b.g.state()['rockets']} rockets left: {s}; chat {b.chat()[-8:]}"[:1100])
    b.t("#stop"); b.check("M14", there.__doc__, None if not ups else good == 2, f"{good} of 2 came down once and said so", "2", notes)


def home(b):
    "Put 600 blocks away while he glides down"
    floor(b, 44, 4200); good, seen, notes = 0, 0, []  # so near below that he looks for dry ground and flies down to it
    for i in range(3):
        b.t("#stop"); b.g.do(f"mark home {i}"); up = off(b, "false", 4200); b.mark(); down = b.wait("gliding down", 150); low = down and b.g.until(lambda s: s["pos"][1] < 62, 12, .05); high = b.pos()[1]; seen += bool(low and high > 47); b.mark(); b.c("tp @p -300.5 160 4200.5"); t0 = time.monotonic(); on = b.wait("A long way off the path", 25); t = time.monotonic() - t0
        ok = bool(down and on and t < 4); good += ok; notes.append(f"glided {up}, on the way down {bool(down)} at y {high:.0f}, " + (f"on to the goal after {t:.1f} s" if on else "nothing for 25 s") + f"; chat {b.chat()[-4:]}"[:500])
    b.t("#stop"); b.check("M34", home.__doc__, None if seen < 2 else good == 3, f"{good} of 3", "looks for a new path within 4 s", notes)


def shove(b, z, to, name, doc):
    good, silent, n, notes = 0, 0, 0, []; b.c("forceload add -16 2580 48 2630", "(2 s)")
    for i in range(ARGS[0].times):
        ready(b, z, "#elytraAutoJump true"); b.c(f"fill 0 56 {z} 14 60 {z + 14} stone", f"fill -12 29 {z - 12} 40 30 {z + 26} stone", "effect give @p resistance infinite 4 true", f"tp @p {6.5 + i % 3} 61 {z + 7}.5 0 0", "(2 s)"); b.g.do(f"mark {name} {i}"); b.mark(); b.t(f"#goal 900 {z + 7}"); b.t("#elytra")
        walks = b.g.until(lambda s: math.hypot(s["pos"][0] - 6.5 - i % 3, s["pos"][2] - z - 7.5) > 1.5 and "g" in s["flags"], 15, .02); b.c(f"tp @p {to}"); n += walks is not None; t = b.g.until(flies, 25, .03); y = b.pos()[1]
        good += t is not None; silent += t is None and not b.said(STOPS); notes.append(f"walked {walks is not None}, " + (f"glides after {t:.1f} s at y {y:.0f}" if t is not None else f"stands at {b.pos()}") + f"; chat {b.chat()[-4:]}"[:500])
    b.c("effect clear @p"); b.check(name, doc, None if n < 2 else good == ARGS[0].times, f"{good} of {ARGS[0].times} glide, {silent} stand there for 25 s without a word", "all glide", notes)


def push(b):
    "Pushed over the side on his way to the jump, 30 blocks above the next ground"
    shove(b, 2600, "7.5 61 2597.5", "Mpush", push.__doc__)


def put(b):
    "Put down at y 31 on his way to the jump, by a teleport or by a fall that went wrong"
    shove(b, 2600, "7.5 31 2595.5", "Mput", put.__doc__)


def cold(b):
    "Out of a pit of powder snow: is what it costs the cold or a fall?"
    z, falls, notes = 2000, 0, []; b.c("forceload add -16 1970 48 2130", "(2 s)")
    for i in range(5):
        ready(b, z, "#elytraAutoJump true"); table(b, z); b.c(f"fill 4 57 {z + 4} 10 60 {z + 10} powder_snow", f"tp @p {5.5 + i} 61 {z + 7}.5 0 0", "(4 s)"); shown(b, (4, 57, z + 4, 10, 60, z + 10), "powder_snow", 196); b.g.do(f"mark cold {i}"); b.mark(); first = len(b.g.ticks()); b.t(f"#goal 900 {z + 7}", "#elytra")
        s = watch(b, 90, STOPS, also=flies); r = b.g.ticks()[first:]; hits = [(j / 20, a[7] - c[7], c[3], round(min(q[4][1] for q in r[max(0, j - 3):j + 2]), 2)) for j, (a, c) in enumerate(zip(r, r[1:])) if c[7] < a[7]]
        bad = [h for h in hits if h[1] > 1.01 or h[3] < -.6]; falls += len(bad); notes.append(f"start {5.5 + i}: {s}; hits (s, health, where, fastest fall just before): {[(round(h[0], 1), round(h[1], 1), tuple(round(v, 1) for v in h[2]), h[3]) for h in hits]}"[:1500])
    b.lab.result("Mcold", cold.__doc__, falls == 0, f"{falls} hits by a fall", "0", notes)


def late(lab, n, ms):
    "700 blocks over hills that nobody has seen yet, each build in a world of its own, with every answer late"
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        s = lab.server(f"hills-{build}", props={"level-seed": 7000072, "generate-structures": "false", "difficulty": "peaceful", "view-distance": 10}, heap="4G").start()
        s("gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "gamerule keepInventory true", "gamerule doImmediateRespawn true", "time set noon"); d = Slow(lab, ms / 2)
        g = lab.game(f"{build.capitalize()}Late", build, view=10, server=s, heap="3G").start(); g.join(d.address); fs = []
        for i in range(n):
            t = 2 * math.pi * i / n; x, z = 1500 * (i % 4), 1500 * (i // 4); s("forceload remove all", f"forceload add {x - 16} {z - 16} {x + 16} {z + 16}"); time.sleep(8)
            for again in ("fresh", "again"):  # the second time all of it is there, which is what the first is measured by
                f = go(lab, s, g, (round(x + 700 * math.cos(t)), round(z + 700 * math.sin(t))), (x + .5, 170, z + .5), 128, 130); f["on"] = again; fs.append(f); lab.say(f"FLIGHT {build} late {i + 1} {again}: {f}")
        a, c = ([f for f in fs if f["on"] == w] for w in ("fresh", "again")); far = sum(p["off"] > q["off"] + 25 for p, q in zip(a, c))
        lab.result(f"Mlate {build}", late.__doc__ + f", {ms} ms", all(f["end"] == "LANDED" for f in fs) and not far, f"{sum(f['end'] == 'LANDED' for f in fs)} of {2 * n} landed, off fresh {[f['off'] for f in a]}, again {[f['off'] for f in c]}, health lost {[f['lost'] for f in fs]}, rockets fresh {[f['rockets'] for f in a]}, again {[f['rockets'] for f in c]}, ticks fresh {[f['ticks'] for f in a]}, again {[f['ticks'] for f in c]}", "all land, on fresh land at most 25 further off than when it's there")
        g.stop(); d.close(); s.stop()


SCENES = {f.__name__: f for f in (there, home, push, put, cold)}


def run(lab, more):
    p = argparse.ArgumentParser(); p.add_argument("only", nargs="?", default=",".join(SCENES)); p.add_argument("--times", type=int, default=4); p.add_argument("--ms", type=int, default=1000); ARGS[0] = a = p.parse_args(more); names = a.only.split(",")
    if "late" in names: late(lab, a.times, a.ms)
    if not set(names) & set(SCENES): return
    for build in ("new", "old"):
        if not lab.jars[build]: continue
        if len([j for j in lab.jars.values() if j]) > 1: lab.say(f"===== the {'first' if build == 'new' else 'second'} build named =====")
        b = Batch(lab, build); awake(b)
        each(b, list(SCENES.items()), names); b.g.stop(); b.s.stop()
