"""One bot does ordinary things, and each is measured: how long, how well, how often the server put him back. For comparing runs of the test at different speeds of
the clock (LAB_FASTER), and for a player whose game runs faster than the server (LAB_TIMER). It passes no judgement, the numbers are for the reader.

    pace [down,ice,bucket,goto,bridge,pillar,mine,dig,hard,tunnel,farm,house] [--n 3] [--ping 100], in ms there and back"""
import argparse, json, re, shutil, time
from batch import Batch, Slow, each
from parts.core import STARTS

PLACE = "effect give @p instant_health 1 5 true"


def seconds(b, f, limit):
    """Until f() is true, looked at often"""
    t = time.monotonic()
    while time.monotonic() - t < limit:
        if f(): return round(time.monotonic() - t, 2)
        time.sleep(.05)
    return None


def there(b, x, y, z, limit): t = b.near(x, y, z, limit); return t and round(t, 2)


def down(b, i):
    "The last step down before a drop"
    b.walk(); b.c("forceload add 0 400 31 447", "fill 0 -51 400 3 -51 400 stone", "setblock 4 -52 400 stone", "setblock 5 -53 400 stone"); r = []
    for x in (.3, .5, .7):
        b.c(PLACE, f"tp @p {x} -50 400.5 -90 0", "(2 s)"); b.t("#goto 5 -52 400", "(4 s)"); p = b.pos(); b.t("#stop"); r.append(abs(p[1] + 52) < .01 and 5 <= p[0] < 6)
    return None, r.count(True) / 3


def ice(b, i):
    "Off the ice into a pool"
    b.walk(); b.c("forceload add 396 396 407 405", "(1 s)", "fill 396 -42 396 405 -42 405 packed_ice", "fill 406 -50 399 407 -50 401 stone", "setblock 406 -50 400 air", "setblock 406 -61 400 water"); good, ts = 0, []
    for x, z in STARTS[i % 2::2]:
        b.c(PLACE, f"tp @p {x} -41 {z}", "(2 s)"); b.t("#goto 406 -61 400"); t = b.g.until(lambda s: "w" in s["flags"], 15); time.sleep(1); hp = b.hp(); b.t("#stop"); good += t is not None and hp == 20; ts.append(t or 15)
    return round(sum(ts) / len(ts), 2), good / 5


def bucket(b, i):
    "Down 18 blocks with a water bucket"
    b.walk(); b.c("forceload add 96 96 111 111", "(1 s)", "setblock 100 -42 100 stone", "fill 97 -60 97 103 -58 103 air", "fill 97 -61 97 103 -61 103 stone", "item replace entity @p hotbar.0 with water_bucket", PLACE, "tp @p 100.5 -41 100.5 -90 0", "(2 s)")
    b.t("#goto 106 -60 100"); t = there(b, 106, -60, 100, 20); hp = b.hp(); has = b.passed("items entity @p hotbar.0 water_bucket"); b.t("#stop"); return t, (hp == 20) / 2 + has / 2


def look(b, i):
    "Down 18 blocks with a water bucket while the player looks around"
    b.t("#blockFreeLook true"); r = bucket(b, i); b.t("#blockFreeLook false"); return r


def goto(b, i):
    "#goto 215 blocks over ten walls"
    b.walk(); b.c("forceload add 0 29500 220 29504", "(2 s)", *(f"fill {10 + 20 * k} -60 29490 {20 + 20 * k} {-58 + k % 3} 29515 stone" for k in range(10)), PLACE, "tp @p 0.5 -60 29502.5 -90 0", "(3 s)"); b.t("#goto 215 -60 29502"); t = there(b, 215, -60, 29502, 120); hp = b.hp(); b.t("#stop"); return t, t is not None and hp == 20


def bridge(b, i):
    "A bridge of 24 blocks over a drop"
    b.clean(); b.c("forceload add 0 3000 47 3015", "(1 s)", "fill 0 -60 3000 47 -20 3015 air", "fill 0 -30 3004 4 -30 3010 stone", "fill 29 -30 3004 33 -30 3010 stone", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.8 with diamond_pickaxe", "tp @p 2.5 -29 3007.5 -90 0", "(2 s)")
    b.t("#goto 31 -29 3007"); t = there(b, 31, -29, 3007, 90); hp = b.hp(); b.t("#stop"); return t, t is not None and hp == 20


def pillar(b, i):
    "Straight up, 20 blocks"
    b.clean(); b.c("forceload add 0 3200 15 3215", "(1 s)", "fill 0 -60 3200 15 -20 3215 air", "item replace entity @p hotbar.0 with cobblestone 64", "tp @p 7.5 -60 3207.5", "(2 s)"); b.t("#goto 7 -40 3207"); t = there(b, 7, -40, 3207, 60); hp = b.hp(); b.t("#stop"); return t, t is not None and hp == 20


def mine(b, i):
    "#mine 16 oak_log"
    b.clean(); b.c("forceload add 0 29000 63 29031", "(2 s)", *(f"fill {30 + 5 * k} -60 29010 {30 + 5 * k} -57 29010 oak_log" for k in range(5)), "give @p iron_axe", "tp @p 26.5 -60 29010.5", "(2 s)"); b.t("#mine 16 oak_log"); t = seconds(b, lambda: b.count("oak_log") >= 16, 120); n = b.count("oak_log"); b.t("#stop"); b.c("fill 30 -60 29010 60 -55 29010 air"); return t, min(1, n / 16)


def dig(b, i):
    "#sel cleararea, 75 blocks of stone with a diamond pickaxe"
    b.clean(); b.c("forceload add 0 3300 15 3315", "(1 s)", "fill 0 -60 3300 15 -50 3315 air", "fill 5 -60 3305 9 -58 3309 stone", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 2.5 -60 3307.5 -90 0", "(2 s)"); b.t("#sel 1 5 -60 3305", "#sel 2 9 -58 3309", "#sel cleararea"); t = b.wait("Done building", 150) and round(time.monotonic() - b.since, 2); b.t("#stop"); n = b.fill("fill 5 -60 3305 9 -58 3309 glass replace stone"); return t, 1 - n / 75


def hard(b, i):
    "#sel cleararea, 8 blocks of obsidian with a diamond pickaxe, 9.4 s each at best"
    b.clean(); b.c("forceload add 0 3300 15 3315", "(1 s)", "fill 0 -60 3300 15 -50 3315 air", "fill 5 -60 3306 6 -59 3307 obsidian", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 2.5 -60 3307.5 -90 0", "(2 s)"); b.t("#sel 1 5 -60 3306", "#sel 2 6 -59 3307", "#sel cleararea"); t = b.wait("Done building", 150) and round(time.monotonic() - b.since, 2); time.sleep(1); b.t("#stop"); n = b.fill("fill 5 -60 3305 9 -58 3309 glass replace obsidian"); return t, 1 - n / 8


def tunnel(b, i):
    "#goto 20 blocks through solid stone"
    b.clean(); b.c("forceload add 0 3400 47 3415", "(1 s)", "fill 0 -60 3400 47 -50 3415 stone", "fill 1 -60 3406 3 -58 3408 air", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 2.5 -60 3407.5 -90 0", "(2 s)"); b.t("#goto 24 -60 3407"); t = there(b, 24, -60, 3407, 90); b.t("#stop"); b.c("fill 0 -60 3400 47 -50 3415 air"); return t, t is not None


def farm(b, i):
    "#farm 80 ripe wheat"
    b.clean(); b.c("forceload add 0 29000 63 29031", "(2 s)", "fill 10 -61 29010 18 -61 29018 farmland[moisture=7]", "setblock 14 -61 29014 water", "fill 10 -60 29010 18 -60 29018 wheat[age=7]", "setblock 14 -60 29014 air", "tp @p 14.5 -60 29008.5", "give @p wheat_seeds 64", "(2 s)"); b.t("#farm 16")
    left = lambda: sum("wheat[age=7]" in c for c in b.cells(10, -60, 29010, 18, -60, 29018).values()); t = seconds(b, lambda: not left(), 120); time.sleep(3); n = b.fill("fill 10 -60 29010 18 -60 29018 air replace wheat[age=7]"); young = b.fill("fill 10 -60 29010 18 -60 29018 air replace wheat"); b.t("#stop"); b.c("fill 10 -61 29010 18 -61 29018 grass_block", "kill @e[type=item]"); return t, (80 - n + young) / 160


def house(b, i):
    "#build house.schem, 226 blocks on a stone floor"
    if not (b.g.dir / "schematics").exists() or not (b.s.world / "datapacks/plans").exists():
        (b.g.dir / "schematics").mkdir(exist_ok=True); shutil.copy(b.lab.plans() / "house.schem", b.g.dir / "schematics"); shutil.copytree(b.lab.plans() / "datapack", b.s.world / "datapacks/plans", dirs_exist_ok=True); b.c("reload", "forceload add 0 28000 47 28047", "(5 s)")
    b.clean(); b.c("fill 0 -60 28000 47 -47 28047 air", "fill 0 -63 28000 47 -61 28047 stone", "tp @p 10.5 -60 28010.5", "(2 s)")
    for k, x in enumerate(("cobblestone 64", "cobblestone 64", "oak_planks 64", "oak_planks 64", "oak_slab 64", "oak_slab 64", "dirt 64", "diamond_pickaxe", "diamond_axe")): b.c(f"item replace entity @p hotbar.{k} with {x}")
    time.sleep(1); b.mark(); b.t("#build house.schem 20 -60 28020"); t = b.wait("Done building", 420) and round(time.monotonic() - b.since, 1); b.t("#stop"); b.c("execute positioned 20 -60 28020 run function swarm:house")
    n = [int((re.search(r"has (-?\d+)", b.c(f"scoreboard players get {x} swarm")) or [0, -1])[1]) for x in ("right", "left_over")]
    if n != [226, 0]:
        off = [l.split(" run ")[0].split(" block ")[1] for l in (b.lab.plans() / "datapack/data/swarm/function/house.mcfunction").read_text().split("\n") if " block " in l and "passed" not in b.c(("execute positioned 20 -60 28020 " + l.split(" run ")[0].replace("execute ", "").replace("unless", "if"))).lower()]
        b.lab.say(f"house: {n[0]} of 226 right, {n[1]} left over, wrong at {off[:9]}")
    return t, (n[0] - max(0, n[1])) / 226


ALL = {f.__name__: f for f in (down, ice, bucket, goto, bridge, pillar, mine, dig, hard, tunnel, farm, house, look)}


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=",".join(ALL)); a.add_argument("--n", type=int, default=3); a.add_argument("--ping", type=int, default=0); a = a.parse_args(more); b = Batch(lab); got = {}
    if a.ping: b.g.leave(); far = Slow(lab, a.ping // 2); b.g.join(far.address)
    back = lambda: len(re.findall("moved too quickly|moved wrongly", b.s.log.since(0)))
    for name in a.only.split(","):
        def one(b, f=ALL[name]):
            for i in range(a.n):
                was, tick = back(), b.g.state()["tick"]; t, good = f(b, i); r = {"seconds": t, "good": round(float(good), 3), "put_back": back() - was, "ticks": b.g.state()["tick"] - tick}; got.setdefault(f.__name__, []).append(r)
                with open(lab.out / "pace.jsonl", "a") as o: o.write(json.dumps({"what": f.__name__, **r}) + "\n")
                lab.say(f"PACE {f.__name__} {i + 1}: {t} s, good {good:.2f}, put back {r['put_back']}" + ("" if good == 1 else "\n      " + "\n      ".join(b.tell())))
        one.__doc__ = ALL[name].__doc__; each(b, [(name, one)])
    for k, v in got.items(): lab.result("pace " + k, ALL[k].__doc__, None, f"good {[r['good'] for r in v]}, seconds {[r['seconds'] for r in v]}, put back {[r['put_back'] for r in v]}")
