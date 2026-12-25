"""More trials for swarm/skills.py: fights, falls, lava, water, and things put down wherever there is room. python3 alive_trials.py PATH_OF_SKILLS VERSION PASSWORD [..]"""
import importlib.util, json, math, re, sys, threading, time

spec = importlib.util.spec_from_file_location("skills", sys.argv.pop(1))
S = importlib.util.module_from_spec(spec); spec.loader.exec_module(S)
S.TRIALS.clear()
trial = S.trial
import mc
VERSION = sys.argv.pop(1)
say = S.Rcon.__call__
S.Rcon.__call__ = lambda self, command: say(self, mc.fit(VERSION, command))


def hp(p): return p.number("Health")


def fall(p, up, what):
    p.give(water_bucket=1)
    p.rcon(f"tp {p.bot.name} {p.x}.5 {64 + up} 0.5 0 0")
    time.sleep(1.5 + math.sqrt(up) / 2)
    left = [y for y in range(63, 67) for x in range(-1, 2) for z in range(-1, 2) if p.stands(x, y, z, "water")]
    p.notes += [f"health {hp(p)}", f"buckets {p.has('water_bucket')}", f"water left {len(left)}"]
    return hp(p) >= 19 and p.has("water_bucket") == 1 and not left


@trial(10, 9, "Falls 40 blocks that nobody has planned: lands on its own water and takes it along")
def fall_far(p): return fall(p, 40, "")


@trial(5, 5, "Falls 9 blocks")
def fall_near(p): return fall(p, 9, "")


@trial(3, 3, "Falls 30 blocks into a pond two deep: leaves its bucket alone")
def fall_pond(p):
    p.fill(-3, 62, -3, 3, 63, 3, "water")
    p.give(water_bucket=1)
    p.rcon(f"tp {p.bot.name} {p.x}.5 94 0.5 0 0")
    time.sleep(4)
    p.notes += [f"health {hp(p)}", f"buckets {p.has('water_bucket')}", f"held {p.number('SelectedItemSlot')}"]
    return hp(p) >= 19 and p.has("water_bucket") == 1


def armour(p, kind="iron"):
    for slot, piece in (("head", "helmet"), ("chest", "chestplate"), ("legs", "leggings"), ("feet", "boots")):
        p.set_up(f"item replace entity {p.bot.name} armor.{slot} with {kind}_{piece}")


def lava(p, low):
    armour(p, "diamond")
    p.give(iron_pickaxe=1, cobblestone=20)
    p.fill(-4, 58, -4, 4, 63, 4, "stone")
    p.fill(-1, 59, -1, 1, 63 - low, 1, "lava")
    if low:
        p.fill(-1, 64 - low, -1, 1, 63, 1, "air")
    time.sleep(1)
    p.rcon(f"tp {p.bot.name} {p.x}.5 {63 - low} 0.5 0 0")
    how = p.do(20, do="out")
    p.rcon(f"effect give {p.bot.name} fire_resistance 10 0")
    p.notes += [f"health {hp(p)}", str(p.bot.state.get("p"))]
    return how == "done" and hp(p) > 0


@trial(5, 5, "Out of a pit full of lava")
def out_lava(p): return lava(p, 0)


@trial(5, 4, "Out of a pit of lava with banks two higher, too high to climb")
def out_lava_bank(p): return lava(p, 2)


@trial(5, 5, "Out of a flooded hole, through the lid")
def out_hole(p):
    p.give(iron_pickaxe=1)
    p.fill(-3, 57, -3, 3, 63, 3, "stone")
    p.fill(0, 58, 0, 0, 61, 0, "water")
    p.rcon(f"tp {p.bot.name} {p.x}.5 58 0.5 0 0")
    how = p.do(25, do="out")
    y = p.number("Pos[1]")
    p.notes += [f"health {hp(p)}", f"y {y}"]
    return how == "done" and hp(p) > 10 and p.number("Air") > 0


@trial(5, 5, "Out of water that runs downhill")
def out_stream(p):
    for i in range(7):
        p.fill(-6 + i, 64, -1, -6 + i, 64 + 7 - i, 1, "stone")
    p.fill(-6, 72, -1, -6, 72, 1, "water")
    time.sleep(8)
    p.rcon(f"tp {p.bot.name} {p.x - 3}.5 69 0.5 0 0")
    time.sleep(0.3)
    how = p.do(20, do="out")
    q = [math.floor(v) for v in p.bot.state.get("p", [0, 0, 0])]
    wet = "passed" in p.rcon(f"execute at {p.bot.name} if block ~ ~ ~ water")
    p.notes += [f"at {q}", f"wet {wet}", f"health {hp(p)}"]
    return how == "done" and not wet


def put(p, what, seconds=30):
    how = p.do(seconds, do="use", what=what)
    n = p.has(what)
    p.notes.append(f"{n} left")
    return how == "done" and n == 0


@trial(5, 5, "A table wherever there is room, out in the open")
def put_open(p):
    p.give(crafting_table=1)
    return put(p, "crafting_table")


@trial(5, 5, "A furnace in a tunnel: digs the room for it")
def put_tunnel(p):
    p.give(furnace=1, iron_pickaxe=1)
    p.fill(-6, 58, -6, 6, 63, 6, "stone")
    p.fill(0, 60, 0, 0, 61, 0, "air")
    p.rcon(f"tp {p.bot.name} {p.x}.5 60 0.5 0 0")
    time.sleep(1)
    return put(p, "furnace")


@trial(3, 3, "A bed in a tunnel")
def put_bed(p):
    p.give(red_bed=1, iron_pickaxe=1)
    p.fill(-6, 58, -6, 6, 63, 6, "stone")
    p.fill(0, 60, 0, 0, 61, 0, "air")
    p.rcon(f"tp {p.bot.name} {p.x}.5 60 0.5 0 0")
    time.sleep(1)
    return put(p, "red_bed", 60)


def fight(p, what, n=1, far=8, data="", seconds=60, lose=20):
    p.rcon("time set 18000")
    p.rcon("difficulty normal")
    armour(p)
    p.give(iron_sword=1)
    p.set_up(f"item replace entity {p.bot.name} weapon.offhand with shield")
    for i in range(n):
        p.summon(far, 3 * i - 3 * (n // 2), what, data)
    p.rcon(f"effect clear {p.bot.name}")
    low, end = 20, time.monotonic() + seconds
    while p.alive(what) and time.monotonic() < end and hp(p) > 0:
        p.do(min(20, max(1, end - time.monotonic())), do="hit", id=p.id_of(what), **{"with": "iron_sword"})
        low = min(low, hp(p))
    p.rcon("time set 1000")
    p.notes += [f"health {hp(p)}", f"lowest {low}", f"after {round(time.monotonic() - end + seconds, 1)} s"]
    return not p.alive(what) and low >= 20 - lose and hp(p) > 0


@trial(5, 5, "A zombie")
def fight_zombie(p): return fight(p, "zombie", data="{CanBreakDoors:0b}", lose=8)


@trial(5, 5, "Three zombies at once")
def fight_zombies(p): return fight(p, "zombie", 3, seconds=90, lose=14)


@trial(5, 5, "A skeleton with its bow")
def fight_skeleton(p): return fight(p, "skeleton", far=10, data='{HandItems:[{id:"minecraft:bow",count:1},{}],equipment:{mainhand:{id:"minecraft:bow",count:1}}}', lose=12)


@trial(5, 4, "A creeper")
def fight_creeper(p): return fight(p, "creeper", lose=12)


@trial(3, 3, "A spider")
def fight_spider(p): return fight(p, "spider", lose=12)


@trial(3, 3, "Kills a zombie with somebody's cow right beside it, and the cow isn't hurt")
def fight_beside(p):
    p.give(iron_sword=1)
    p.summon(3, 0, "zombie", "{NoAI:1b,Health:20f}")
    p.summon(3, 1, "cow", "{CustomName:'\"Berta\"',NoAI:1b}")
    how = p.do(30, do="hit", id=p.id_of("zombie"), **{"with": "iron_sword"})
    m = re.search(r"data: ([\d.]+)", p.rcon(f"data get entity @e[type=cow,x={p.x},y=64,z=0,distance=..20,limit=1] Health"))
    p.notes.append(f"cow {m and m[1]}")
    return how == "done" and not p.alive("zombie") and m and float(m[1]) == 10


@trial(3, 3, "Kills a zombie with somebody's cow right beside it, and the cow isn't hurt, with a shield")
def fight_beside_shield(p):
    p.set_up(f"item replace entity {p.bot.name} weapon.offhand with shield")
    p.give(iron_sword=1)
    p.summon(3, 0, "zombie", "{NoAI:1b,Health:20f}")
    p.summon(3, 1, "cow", "{CustomName:'\"Berta\"',NoAI:1b}")
    how = p.do(30, do="hit", id=p.id_of("zombie"), **{"with": "iron_sword"})
    m = re.search(r"data: ([\d.]+)", p.rcon(f"data get entity @e[type=cow,x={p.x},y=64,z=0,distance=..20,limit=1] Health"))
    p.notes.append(f"cow {m and m[1]}")
    return how == "done" and not p.alive("zombie") and m and float(m[1]) == 10


@trial(3, 3, "Walks through the End with its eyes on the ground")
def end_gaze(p):
    me = p.bot.name
    p.rcon("execute in the_end run forceload add 1990 -10 2060 10")
    time.sleep(3)
    for c in ("execute in the_end run fill 1990 99 -5 2050 99 5 end_stone", "execute in the_end run fill 1990 100 -5 2050 104 5 air", f"execute in the_end run tp {me} 2000.5 100 0.5 -90 0"):
        p.rcon(c)
    p.bot.until(lambda: p.bot.where.get("dim") == "minecraft:the_end", 20)
    time.sleep(3)
    looks, going = [], [True]
    t = threading.Thread(target=lambda: p.bot.do({"do": "go", "to": [2040, 100, 0], "near": 1}, 25) and going.pop())
    t.start()
    while t.is_alive():
        x, pitch = p.number("Pos[0]"), p.number("Rotation[1]")
        if 2004 < x < 2036:
            looks.append(pitch)
        time.sleep(0.1)
    p.notes += [f"looked {min(looks, default=None)} to {max(looks, default=None)}", str(p.bot.work.get("how")), f"x {p.number('Pos[0]')}"]
    p.rcon(f"execute in overworld run tp {me} {p.x} 64 0")
    time.sleep(3)
    return len(looks) > 5 and min(looks) >= 45


if __name__ == "__main__":
    if "--times" in sys.argv:
        i = sys.argv.index("--times"); n = int(sys.argv[i + 1]); del sys.argv[i:i + 2]
        S.TRIALS[:] = [(name, n, round(n * need / times), what, f) for name, times, need, what, f in S.TRIALS]
    S.main()
