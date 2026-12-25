"""What he remembers of a place: known_I [--only bag,logins,roofless] [--n N], or known_I --ground SEED:X:Z[:nether] ..: what lies around a place where a trip went wrong"""
import argparse, gzip, json, time
from batch import Batch, each
from parts.second_look import awake

ROOFLESS = {"type": "minecraft:the_nether", "generator": {"type": "minecraft:flat", "settings": {"biome": "minecraft:nether_wastes", "features": False, "lakes": False, "layers": [{"block": "minecraft:lava", "height": 1}], "structure_overrides": []}}}
TICK = """fill 300 -60 300 305 -59 300 coal_ore replace air
execute if score gives known matches 1 as @a[scores={ores=1..}] run loot give @s loot minecraft:blocks/coal_ore
scoreboard players set @a ores 0
"""


def pack(b, dimension=False):
    p = b.s.world / "datapacks/known"; (p / "data/known/function").mkdir(parents=True, exist_ok=True); (p / "data/minecraft/tags/function").mkdir(parents=True, exist_ok=True); (p / "data/known/dimension").mkdir(parents=True, exist_ok=True)
    (p / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 61, "description": "known"}})); (p / "data/known/function/tick.mcfunction").write_text(TICK)
    if dimension: (p / "data/known/dimension/roofless.json").write_text(json.dumps(ROOFLESS)); (p / "data/minecraft/tags/function/tick.json").write_text('{"values": []}')
    else: (p / "data/minecraft/tags/function/tick.json").write_text('{"values": ["known:tick"]}')


def again(b, change=None):
    """The server ends and starts again, and the game joins it"""
    b.g.leave(); b.s.stop()
    if change: change()
    b.s.start(); b.g.join(seconds=120); time.sleep(3); awake(b)


def bag(b, n):
    "A mine that puts the ore back before anybody sees a hole, and what it drops into the bag"
    got = {}
    b.c("scoreboard objectives add ores minecraft.mined:minecraft.coal_ore", "scoreboard objectives add known dummy", "gamerule doTileDrops false", "forceload add 290 290 310 310", "fill 296 -61 296 309 -61 306 stone", "fill 296 -60 296 309 -56 306 air"); pack(b); b.c("reload", "(2 s)")
    for kind, gives in (("mine", 1), ("claim", 0)):
        got[kind] = []
        for i in range(n):
            b.g.leave(); b.g.join(seconds=60); time.sleep(3)  # he remembers it for five minutes, or until he leaves
            b.clean("#set allowPlace false", "#set exploreForBlocks false"); b.c(f"scoreboard players set gives known {gives}", "scoreboard players set @a ores 0", "item replace entity @p hotbar.0 with diamond_pickaxe", "tp @p 302.5 -60 303.5 180 0", "(2 s)"); b.t("#mine 30 coal_ore"); t0 = time.monotonic()
            while time.monotonic() - t0 < 60 and b.count("coal") < 30 and not (b.said("leave that alone") and time.monotonic() - t0 > 25): time.sleep(.5)
            got[kind].append((b.count("coal"), round(time.monotonic() - t0), bool(b.said("leave that alone")))); b.lab.say(f"{kind} {i}: {got[kind][-1]}, said {b.chat()[-5:]}"); b.t("#stop"); time.sleep(1)
    b.c("gamerule doTileDrops true")
    b.check("bag", bag.__doc__, all(c >= 30 and not s for c, _, s in got["mine"]) and all(s for *_, s in got["claim"]), f"(coal, seconds, says that he leaves it alone) {got}", "30 coal in the mine without a word, and in the claim he still sees that it's one")


def homes(b):
    m = b.g.mark(); b.t("#wp list home"); time.sleep(1.5); return b.g.chat(m)


def logins(b, n):
    "A server that makes up the hash of its seed for each login: the homes of all evenings before, after a trip to the nether"
    gone, said = 0, []

    def seed():
        f = b.s.world / "level.dat"; d = bytearray(gzip.decompress(f.read_bytes())); i = d.index(b"\x04\x00\x04seed") + 7; d[i:i + 8] = (int.from_bytes(d[i:i + 8], "big") * 31 + 7919 & 0x7FFFFFFFFFFFFFFF).to_bytes(8, "big"); f.write_bytes(gzip.compress(bytes(d)))
    for evening in range(6):
        if evening: again(b, seed)
        l = homes(b); there = sum("HOME <" in x for x in l) == evening; said.append(l[-3:]); gone += evening > 0 and not there; b.lab.say(f"evening {evening}: all the homes {'there' if there else 'not there'}, {l}")
        b.c(f"tp @p {100 + evening}.5 -60 100.5", "(2 s)"); b.t("#sethome"); time.sleep(1)
        b.c("execute in minecraft:the_nether run fill -2 99 -2 2 99 2 stone", "execute in minecraft:the_nether run tp @p 0.5 100 0.5", "(5 s)", f"execute in minecraft:overworld run tp @p {100 + evening}.5 -60 100.5", "(5 s)")
    b.check("logins", logins.__doc__, gone == 0, f"gone on {gone} of 5 evenings; folders {sorted(p.name for p in b.g.dir.glob('baritone/*/*/*'))}", "never")


def roofless(b, n):
    "A second nether without a roof, islands at 120 over nothing, and #elytra as soon as he's there, when his own chunk may still be on its way"
    again(b, lambda: pack(b, True)); got = []
    for i in range(n):
        x = 1000 * i; I = "execute in known:roofless run "
        for a, e in ((x, 2), (x + 400, 12)): b.c(I + f"forceload add {a - 16} -16 {a + 16} 16", "(1 s)", I + f"fill {a - e} 119 {-e} {a + e} 119 {e} stone", I + "forceload remove all")
        b.clean("#set elytraTermsAccepted true", "#set elytraAutoJump true"); b.c("execute in minecraft:overworld run tp @p 0.5 -60 0.5", "(3 s)", "item replace entity @p armor.chest with elytra", "give @p firework_rocket 128"); b.t(f"#goal {x + 400} 0"); time.sleep(.5); k = b.g.ticks()[-1][0]
        b.c(f"execute in known:roofless run tp @p {x}.5 120 0.5"); b.g.until(lambda q: "roofless" in q["dim"], 10, .005); b.g.do("chat #elytra"); missing = list(b.g.dump(x, 119, 0, x, 119, 0).values()); t0 = time.monotonic(); end = None
        while time.monotonic() - t0 < 75 and not end:
            time.sleep(.3); end = next((l for l in b.chat() if "Done :)" in l or "Stuck" in l or "bounds" in l or "Can't" in l), None)
        rows = [r for r in b.g.ticks() if r[0] > k]; last = rows[-1][3]; got.append((round(abs(last[0] - x - 400)), round(time.monotonic() - t0), round(max(r[3][1] for r in rows)), "stone" not in missing[0])); b.lab.say(f"roofless {i}: (from the goal, seconds, highest, chunk missing) {got[-1]}, {end}, said {b.chat()[-6:]}"); b.t("#stop"); time.sleep(1)
    b.check("roofless", roofless.__doc__, all(d < 100 for d, *_ in got), f"(from the goal, seconds, highest, chunk missing) {got}", "each one near the goal")


def level(b, n):
    "#goto to a level, and on the way down he breaks into a cave there"
    got = []; b.c("gamerule fallDamage true", "forceload add -10 -10 200 10", "(3 s)")
    for i in range(n):
        x = 12 * i
        b.clean(); b.c(f"fill {x - 5} -60 -5 {x + 5} -30 5 stone", f"fill {x - 5} -29 -5 {x + 5} -20 5 air", f"fill {x - 5} -58 -5 {x + 5} -42 5 bedrock", f"fill {x - 4} -58 -4 {x + 4} -42 4 air", f"fill {x - 4} -59 -4 {x + 4} -59 4 hay_block", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64", "item replace entity @p hotbar.2 with water_bucket", f"tp @p {x}.5 -29 0.5", "(2 s)"); b.t("#goto -50"); t0 = time.monotonic(); quiet = None
        while time.monotonic() - t0 < 60:
            time.sleep(2); m = b.g.mark(); b.t("#proc"); quiet = b.g.wait("No process in control", 1, m)
            if quiet: time.sleep(1.5); break
        got.append((round(b.pos()[1]), bool(quiet), round(time.monotonic() - t0))); b.lab.say(f"level {i}: (height at the end, says it's done, seconds) {got[-1]}, said {[l for l in b.chat() if 'proc' not in l][-4:]}"); b.t("#stop"); time.sleep(.5)
    b.check("level", level.__doc__, all(y == -50 for y, *_ in got), f"(height at the end, says it's done, seconds) {got}", "at -50 when it's done")


GROUND = ("water", "lava", "grass_block", "sand", "red_sand", "gravel", "stone", "deepslate", "dirt", "coarse_dirt", "podzol", "mud", "clay", "sandstone", "terracotta", "snow_block", "snow", "powder_snow", "ice", "packed_ice", "calcite", "bamboo", "#minecraft:leaves", "#minecraft:logs", "lily_pad", "sugar_cane", "short_grass", "tall_grass", "fern", "seagrass", "kelp")


def ground(lab, places):
    """The topmost block around each place, every 8 blocks, 200 to each side"""
    for i, (seed, group) in enumerate(sorted({p.split(":")[0]: [q for q in places if q.split(":")[0] == p.split(":")[0]] for p in places}.items())):
        s = lab.server(f"ground-{seed}", props={"level-seed": seed, "view-distance": 4}); s.start(); s("gamerule doMobSpawning false")
        for p in group:
            x, z = (int(c) for c in p.split(":")[1:3]); grid = []; near = {}
            for a in range(x - 200, x + 201, 128): s(*[f"forceload add {a} {b} {a + 127} {b + 127}" for b in range(z - 200, z + 201, 128)])
            time.sleep(25)
            for dz in range(-192, 193, 16):
                row = ""
                for dx in range(-192, 193, 16):
                    s("kill @e[type=marker]", f"execute positioned {x + dx} 0 {z + dz} positioned over motion_blocking run summon marker ~ ~-1 ~"); m = s("data get entity @e[type=marker,limit=1] Pos"); kind = next((g for g in GROUND if s.passed(f"block {x + dx} {round(float(m.split('d, ')[1]))} {z + dz} {g}")), "?") if "d, " in m else "none"; near[kind] = near.get(kind, 0) + 1; row += chr(65 + GROUND.index(kind)) if kind in GROUND else "?"
                grid.append(row)
            lab.result(f"ground {p}", ground.__doc__, None, f"{near}; every 16 blocks from north to south: {' '.join(grid)}; letters: {', '.join(chr(65 + k) + ' ' + g for k, g in enumerate(GROUND) if g in near)}"); s("forceload remove all")
        s.stop()


def run(lab, more):
    if more and more[0] == "--ground": return ground(lab, more[1:])
    a = argparse.ArgumentParser(); a.add_argument("--only", default="bag,logins,roofless"); a.add_argument("--n", type=int, default=6); a = a.parse_args(more)
    for build in ("new", "old"):
        if lab.jars.get(build):
            b = Batch(lab, build)
            try: each(b, [(k, lambda b, f=globals()[k]: f(b, a.n)) for k in a.only.split(",")], None)
            finally: b.g.stop(); b.s.stop()  # the other build's server has the same port
