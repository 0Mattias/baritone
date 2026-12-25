#!/usr/bin/env python3
"""Plays SIXTH-TEST.md: gives one order at a time to one bot, sets up each place for it, and asks the server how it went.

    python3 skills.py PASSWORD [--rcon 127.0.0.1:25575] [--listen 4747] [--only craft,sleep] [--out FILE]

On a local test server only. It clears the player's bag and builds and kills whatever it likes around x 2000 and beyond. Needs nothing but
Python. In the game: #set swarmPlanner 127.0.0.1:4747
"""
import argparse, json, math, re, socket, struct, sys, threading, time

TRIALS = []


def trial(times, need, what):
    """How often it is played, and how many of those have to go well"""
    def add(f):
        TRIALS.append((f.__name__, times, need, what, f))
        return f
    return add


class Rcon:
    """The server's own remote console"""

    def __init__(self, address, password):
        host, port = address.rsplit(":", 1)
        if host not in ("127.0.0.1", "localhost", "::1"):
            sys.exit("only for a server on this computer")
        self.s = socket.create_connection((host, int(port)), 10)
        self.s.settimeout(180)  # it may be busy with making the Nether
        self.n = 0
        if self.packet(3, password)[0] == -1:
            sys.exit("the server doesn't take that password")

    def packet(self, kind, body):
        self.n += 1
        data = struct.pack("<ii", self.n, kind) + body.encode() + b"\0\0"
        self.s.sendall(struct.pack("<i", len(data)) + data)
        answer = self.read(struct.unpack("<i", self.read(4))[0])
        return struct.unpack("<i", answer[:4])[0], answer[8:-2].decode("utf-8", "replace")

    def read(self, n):
        data = b""
        while len(data) < n:
            more = self.s.recv(n - len(data))
            if not more:
                sys.exit("the server is gone")
            data += more
        return data

    def __call__(self, command):
        return self.packet(2, command)[1]


class Bot:
    """One bot at the other end of the line, see LINK.md"""

    def __init__(self, port):
        self.server = socket.create_server(("127.0.0.1", port))
        self.lock = threading.Condition()
        self.link = None
        self.name = self.id = None
        self.can = []
        self.n = self.jobs = self.looks = 0
        self.state, self.work, self.where, self.seen = {}, {}, {}, {}
        self.eyes, self.refused, self.gaps, self.last = [], [], [], None
        threading.Thread(target=self.serve, daemon=True).start()

    def serve(self):
        while True:
            link = self.server.accept()[0]
            link.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            with self.lock:
                self.link, self.last = link, None
            try:
                for line in link.makefile("r", encoding="utf-8", newline="\n"):
                    self.hear(json.loads(line))
            except (OSError, ValueError):
                pass
            with self.lock:
                if self.link is link:
                    self.link, self.state = None, {}
                self.lock.notify_all()

    def hear(self, m):
        with self.lock:
            k = m.get("k")
            if k == "hello":
                self.id, self.name, self.can = m["bot"], m["name"], m.get("can", [])
                self.send({"k": "welcome", "v": 1, "bot": self.id})
            elif k == "state":
                now = time.monotonic()
                if self.last:
                    self.gaps.append(now - self.last)
                self.last, self.state = now, m
            elif k == "work":
                self.work = m
            elif k == "where":
                self.where = m
            elif k == "seen":
                self.seen[m["id"]] = m["what"]
            elif k == "eye":
                self.eyes.append(m)
            elif k == "cannot":
                self.refused.append(m)
            self.lock.notify_all()

    def send(self, m):
        if self.link:
            try:
                self.link.sendall((json.dumps(m, separators=(",", ":")) + "\n").encode())
            except OSError:
                pass

    def cut(self):
        """The line breaks, as when the planner dies"""
        with self.lock:
            if self.link:
                self.link.shutdown(socket.SHUT_RDWR)

    def until(self, what, seconds):
        end = time.monotonic() + seconds
        with self.lock:
            while not what():
                left = end - time.monotonic()
                if left <= 0:
                    return False
                self.lock.wait(min(left, 0.25))
            return True

    def order(self, act, job=None):
        with self.lock:
            t = self.state.get("t", 0)
            self.n += 1
            if job is None:
                self.jobs += 1
                job = f"s{self.jobs}"
            self.send({"k": "order", "bot": self.id, "n": self.n, "t": t, "until": t + 40, "job": job, "act": act})
            return job

    def do(self, act, seconds):
        """Sends it again and again, until the bot says how it went: done, out, full, noway, nothing, ... or late"""
        job, end = None, time.monotonic() + seconds
        over = lambda: self.work.get("job") == job and self.work["how"]["is"] != "going"
        while time.monotonic() < end:
            job = self.order(act, job)
            if self.until(over, min(0.5, max(0.0, end - time.monotonic()))):
                how = self.work["how"]
                return how.get("why", how["is"])
        return "late"

    def look(self, **what):
        with self.lock:
            self.looks += 1
            i = self.looks
            self.send({"k": "look", "bot": self.id, "id": i, "what": what})
        return self.seen.pop(i) if self.until(lambda: i in self.seen, 5) else {}

    def halt(self):
        self.do({"do": "halt"}, 5)


class Place:
    """A fresh piece of flat ground for one trial. Its middle is where the bot stands, on y 64"""

    def __init__(self, rcon, bot, number):
        self.rcon, self.bot, self.x, self.z, self.notes, self.void = rcon, bot, 2000 + 64 * number, 0, [], None
        me = bot.name
        if not bot.until(lambda: bot.link and bot.state, 60):
            sys.exit(f"the bot is gone, before trial {number}. Is the game still there, and has it left the swarm?")
        if bot.state.get("hp", 20) <= 0:
            bot.do({"do": "respawn"}, 20)
        for c in ("time set 1000", "weather clear", f"gamemode survival {me}", f"execute in minecraft:overworld run tp {me} {self.x} 64 0 0 0"):
            rcon(c)
        bot.until(lambda: bot.where.get("dim") == "minecraft:overworld" and abs(bot.state.get("p", [0])[0] - self.x) < 40, 20)
        time.sleep(2)
        for _ in range(30):
            if "not loaded" not in self.rcon(f"fill {self.words(-12, 59, -12)} {self.words(12, 63, 12)} grass_block"):
                break
            time.sleep(1)
        self.fill(-12, 64, -12, 12, 75, 12, "air")
        for c in (f"tp {me} {self.x}.5 64 0.5 0 0", f"execute at {me} run kill @e[type=!player,distance=..60]", f"clear {me}", f"effect clear {me}",
                  f"effect give {me} instant_health 1 10", f"effect give {me} saturation 1 20", f"spawnpoint {me} {self.x} 64 0"):
            rcon(c)
        time.sleep(1.5)

    def set_up(self, command):
        """What the server won't do is the fault of this program and not of the bot"""
        said = self.rcon(command)
        if any(w in said for w in ("<--[HERE]", "not loaded", "Incorrect", "Unknown", "Unable", "Invalid")):
            self.void = f"{command}: {said}"
            self.notes.append(self.void)

    def spot(self, x, y, z):
        return [self.x + x, y, self.z + z]

    def words(self, x, y, z):
        return " ".join(map(str, self.spot(x, y, z)))

    def fill(self, x, y, z, a, b, c, block):
        self.set_up(f"fill {self.words(x, y, z)} {self.words(a, b, c)} {block}")

    def put(self, x, y, z, block):
        self.set_up(f"setblock {self.words(x, y, z)} {block}")

    def stands(self, x, y, z, block):
        return "passed" in self.rcon(f"execute if block {self.words(x, y, z)} {block}")

    def give(self, **goods):
        for name, n in goods.items():
            self.set_up(f"give {self.bot.name} {name} {n}")
        time.sleep(0.5)

    def has(self, item):
        """What the server says, with what is on the pointer and in the grid"""
        m = re.search(r"Found (\d+)", self.rcon(f"clear {self.bot.name} {item} 0"))
        return int(m[1]) if m else 0

    def number(self, field):
        m = re.search(r"data: (-?[\d.]+)", self.rcon(f"data get entity {self.bot.name} {field}"))
        return float(m[1]) if m else math.nan

    def summon(self, x, z, what, data=""):
        self.set_up(f"summon {what} {self.x + x}.5 64 {self.z + z}.5 {data}".rstrip())
        time.sleep(1)

    def alive(self, what):
        return "passed" in self.rcon(f"execute at {self.bot.name} if entity @e[type={what},distance=..60]")

    def id_of(self, what):
        for m in self.bot.look(at="near", far=40).get("alive", []):
            if m["what"] == what:
                return m["id"]
        self.notes.append(f"sees no {what}")
        return -1

    def tidy(self, *items):
        """The bot's own view of its bag is the server's, so nothing is left in a grid or on the pointer"""
        bag = self.bot.look(at="me").get("bag", {})
        wrong = [f"{i}: {bag.get(i, 0)} here, {self.has(i)} there" for i in items if bag.get(i, 0) != self.has(i)]
        self.notes += wrong
        return not wrong

    def do(self, seconds, **act):
        how = self.bot.do(act, seconds)
        self.notes.append(how)
        time.sleep(0.3)
        return how


PICKAXE = ["cobblestone"] * 3 + ["", "stick", "", "", "stick", ""]


# ---- in a window

@trial(5, 5, "Four logs to 16 planks, in its own hands")
def craft(p):
    p.give(oak_log=5)
    return p.do(20, do="craft", make="oak_planks", n=16, grid=["oak_log", "", "", ""]) == "done" and p.has("oak_planks") == 16 and p.has("oak_log") == 1 and p.tidy("oak_log", "oak_planks")


@trial(5, 5, "Two sets of sticks from three oak planks and one of birch")
def craft_mixed(p):
    p.give(oak_planks=3, birch_planks=1)
    return p.do(20, do="craft", make="stick", n=8, grid=["#planks", "", "#planks", ""]) == "done" and p.has("stick") == 8 and p.tidy("oak_planks", "birch_planks", "stick")


@trial(5, 5, "Two stone pickaxes at a table 8 blocks away")
def craft_table(p):
    p.put(8, 64, 2, "crafting_table")
    p.give(cobblestone=10, stick=5)
    return p.do(30, do="craft", make="stone_pickaxe", n=2, grid=PICKAXE, at=p.spot(8, 64, 2)) == "done" and p.has("stone_pickaxe") == 2 and p.has("cobblestone") == 4 and p.tidy("cobblestone", "stick")


@trial(3, 3, "Planks for one table and a half: makes one, says out")
def craft_out(p):
    p.give(oak_planks=6)
    return p.do(20, do="craft", make="crafting_table", n=2, grid=["oak_planks"] * 4) == "out" and p.has("crafting_table") == 1 and p.has("oak_planks") == 2 and p.tidy("oak_planks")


@trial(3, 3, "5 of 9 raw iron, and the other 4 back")
def smelt(p):
    p.put(5, 64, 0, "furnace")
    p.give(raw_iron=9, coal=3)
    return p.do(90, do="smelt", make="iron_ingot", n=5, **{"from": "raw_iron"}, fuel="coal", at=p.spot(5, 64, 0)) == "done" and p.has("iron_ingot") == 5 and p.has("raw_iron") == 4 and p.tidy("raw_iron", "coal")


@trial(2, 2, "Nothing to burn: says out, and keeps the iron")
def smelt_out(p):
    p.put(5, 64, 0, "furnace")
    p.give(raw_iron=9)
    return p.do(30, do="smelt", make="iron_ingot", n=5, **{"from": "raw_iron"}, fuel="coal", at=p.spot(5, 64, 0)) == "out" and p.tidy("raw_iron") and p.has("raw_iron") == 9


@trial(3, 3, "A diamond helmet in place of an iron one, and a shield")
def wear(p):
    p.give(diamond_helmet=1, shield=1)
    p.rcon(f"item replace entity {p.bot.name} armor.head with iron_helmet")
    ok = p.do(10, do="wear", what="diamond_helmet") == "done" and p.do(10, do="wear", what="shield") == "done"
    worn = p.bot.look(at="me").get("worn", {})
    return ok and worn.get("head", {}).get("what") == "diamond_helmet" and worn.get("offhand", {}).get("what") == "shield" and p.has("iron_helmet") == 1


@trial(5, 5, "66 of 74 dirt and nothing else")
def drop(p):
    p.give(dirt=74, stone_pickaxe=1)
    ok = p.do(10, do="drop", goods={"dirt": 66}) == "done"
    return ok and p.has("dirt") == 8 and p.has("stone_pickaxe") == 1


# ---- with its hands

def hungry(p):
    p.rcon(f"effect give {p.bot.name} hunger 5 255 true")  # the first 20 points are the saturation
    time.sleep(5)
    p.rcon(f"effect clear {p.bot.name}")
    time.sleep(0.5)


@trial(5, 5, "One loaf when hungry")
def eat(p):
    hungry(p)
    p.give(bread=5)
    before = p.number("foodLevel")
    return p.do(10, do="eat", what="bread") == "done" and p.has("bread") == 4 and p.number("foodLevel") >= min(20, before + 5)


@trial(5, 5, "A furnace on the ground, 3 blocks away")
def use_ground(p):
    p.give(furnace=1)
    return p.do(20, do="use", what="furnace", on=p.spot(3, 63, 1), side="up") == "done" and p.stands(3, 64, 1, "furnace")


@trial(5, 5, "A torch on the side of a block 7 blocks away, that stands behind a wall")
def use_wall(p):
    p.fill(4, 64, -3, 4, 66, 3, "stone")
    p.put(7, 65, 0, "stone")
    p.give(torch=1)
    return p.do(40, do="use", what="torch", on=p.spot(7, 65, 0), side="west") == "done" and p.stands(6, 65, 0, "wall_torch[facing=west]")


@trial(5, 5, "Cobblestone against a chest, without opening it")
def use_chest(p):
    p.put(3, 64, 0, "chest")
    p.give(cobblestone=1)
    return p.do(20, do="use", what="cobblestone", on=p.spot(3, 64, 0), side="up") == "done" and p.stands(3, 65, 0, "cobblestone")


@trial(5, 5, "Water into a bucket and out again")
def bucket(p):
    p.put(3, 63, 0, "water")
    p.give(bucket=1)
    ok = p.do(20, do="use", what="bucket", on=p.spot(3, 63, 0)) == "done" and p.has("water_bucket") == 1
    return ok and p.do(20, do="use", what="water_bucket", on=p.spot(-2, 63, 0), side="up") == "done" and p.stands(-2, 64, 0, "water")


def frame(p):
    p.fill(4, 63, 3, 7, 67, 3, "obsidian")
    p.fill(5, 64, 3, 6, 66, 3, "air")


@trial(5, 5, "Lights a portal with flint and steel")
def light(p):
    frame(p)
    p.give(flint_and_steel=1)
    ok = p.do(20, do="use", what="flint_and_steel", on=p.spot(5, 63, 3), side="up") == "done"
    time.sleep(0.5)
    return ok and p.stands(5, 64, 3, "nether_portal")


def high_frame(p):
    p.fill(4, 64, 3, 7, 68, 3, "obsidian")
    p.fill(5, 65, 3, 6, 67, 3, "air")


@trial(5, 5, "Lights a portal that stands on the ground, and not in it")
def light_high(p):
    high_frame(p)
    p.give(flint_and_steel=1)
    ok = p.do(20, do="use", what="flint_and_steel", on=p.spot(5, 64, 3), side="up") == "done"
    time.sleep(0.5)
    return ok and p.stands(5, 65, 3, "nether_portal")


@trial(5, 5, "Fills a portal frame of the End with an eye")
def eye_frame(p):
    p.put(3, 64, 0, "end_portal_frame")
    p.give(ender_eye=1)
    return p.do(20, do="use", what="ender_eye", on=p.spot(3, 64, 0), side="up") == "done" and p.stands(3, 64, 0, "end_portal_frame[eye=true]")


@trial(5, 5, "Says where an eye went, at most 5 degrees off from what /locate says")
def throw(p):
    m = re.search(r"\[(-?\d+), ~, (-?\d+)\]", p.rcon(f"execute at {p.bot.name} run locate structure minecraft:stronghold"))
    if not m:
        p.notes.append("this world has no stronghold")
        return False
    p.bot.eyes.clear()
    p.give(ender_eye=1)
    if p.do(30, do="throw", what="ender_eye") != "done" or not p.bot.eyes:
        return False
    a, b = p.bot.eyes[-1]["from"], p.bot.eyes[-1]["to"]
    off = math.degrees(math.atan2(int(m[2]) - a[2], int(m[1]) - a[0]) - math.atan2(b[2] - a[2], b[0] - a[0]))
    off = abs((off + 180) % 360 - 180)
    p.notes.append(f"{off:.1f} degrees")
    return off <= 5


@trial(5, 5, "Sleeps through the night in a bed 8 blocks away")
def sleep(p):
    p.put(8, 64, 0, "white_bed[part=foot,facing=east]")
    p.put(9, 64, 0, "white_bed[part=head,facing=east]")
    p.rcon("time set 14000")
    time.sleep(1)
    ok = p.do(60, do="sleep", at=p.spot(8, 64, 0)) == "done"
    me = p.bot.look(at="me")
    return ok and me.get("day", 99999) < 1000 and not me.get("sleeps")


@trial(3, 3, "By day one click, and that is where it comes back to")
def sleep_day(p):
    p.put(8, 64, 0, "white_bed[part=foot,facing=east]")
    p.put(9, 64, 0, "white_bed[part=head,facing=east]")
    return p.do(30, do="sleep", at=p.spot(8, 64, 0)) == "done" and abs(p.number("SpawnX") - p.x - 8) <= 1


# ---- mobs

@trial(5, 5, "Kills a cow 10 blocks away")
def hit(p):
    p.summon(10, 0, "cow")
    p.give(iron_sword=1)
    return p.do(60, do="hit", id=p.id_of("cow"), **{"with": "iron_sword"}) == "done" and not p.alive("cow")


@trial(3, 3, "Kills a zombie that hits back, by night")
def hit_zombie(p):
    p.rcon("time set 14000")
    p.summon(10, 0, "zombie")
    p.give(iron_sword=1)
    return p.do(60, do="hit", id=p.id_of("zombie"), **{"with": "iron_sword"}) == "done" and not p.alive("zombie")


@trial(3, 3, "Kills a zombie from behind a shield with somebody's cow beside it, and doesn't hurt the cow")
def hit_beside(p):
    p.rcon("time set 14000")
    p.fill(-1, 64, -1, -1, 65, 1, "stone") # or the zombie pushes it away from the cow
    p.summon(0, -1, "cow", "{CustomName:'\"Berta\"',NoAI:1b}")
    p.summon(8, 0, "zombie")
    p.give(iron_sword=1)
    p.rcon(f"item replace entity {p.bot.name} weapon.offhand with shield")
    t0 = time.monotonic()
    how = p.do(45, do="hit", id=p.id_of("zombie"), stay=True, **{"with": "iron_sword"})
    health = p.rcon(f"execute at {p.bot.name} run data get entity @e[type=cow,limit=1,sort=nearest,name=Berta] Health")
    p.notes += [how, health, round(time.monotonic() - t0, 1), p.rcon(f"data get entity {p.bot.name} Inventory[{{Slot:-106b}}].id"), p.rcon(f"data get entity {p.bot.name} Health")]
    return how == "done" and not p.alive("zombie") and "10.0f" in health


@trial(5, 5, "Leaves alone: its own wolf, a cow with a name")
def hit_not(p):
    p.give(iron_sword=1)
    m = re.search(r"\[I;[^\]]*\]", p.rcon(f"data get entity {p.bot.name} UUID"))
    p.summon(4, 0, "wolf", "{Owner:%s,Sitting:1b}" % m[0])
    p.summon(-4, 0, "cow", "{CustomName:'\"Berta\"',NoAI:1b}")
    ids = [p.id_of(what) for what in ("wolf", "cow")]
    hows = [p.do(4, do="hit", id=i, **{"with": "iron_sword"}) for i in ids]
    return min(ids) > 0 and "done" not in hows and "late" not in hows and p.alive("wolf") and p.alive("cow")


@trial(5, 3, "Lets an enderman come and kills it, under a roof")
def enderman(p):
    p.rcon("time set 14000")
    p.fill(-1, 66, -1, 1, 66, 1, "stone")
    p.rcon(f"effect give {p.bot.name} resistance 120 1 true")
    p.summon(7, 0, "enderman")
    p.give(diamond_sword=1)
    return p.do(90, do="hit", id=p.id_of("enderman"), stay=True, **{"with": "diamond_sword"}) == "done" and not p.alive("enderman")


@trial(5, 5, "Stays dead until it is told to come back, and then does")
def respawn(p):
    p.rcon(f"kill {p.bot.name}")
    time.sleep(5)
    if p.bot.state.get("hp", 1) > 0:
        p.notes.append("came back by itself")
        return False
    return p.do(20, do="respawn") == "done" and p.bot.state.get("hp", 0) == 20


# ---- on the ground

def elsewhere(p, dim, seconds):
    return p.bot.until(lambda: p.bot.where.get("dim") == dim, seconds)


def step_to(p, spot, dim):
    end, job = time.monotonic() + 45, None
    while time.monotonic() < end and not elsewhere(p, dim, 0.5):
        if job and p.bot.work.get("job") == job and p.bot.work["how"]["is"] == "stuck":
            p.notes.append(p.bot.work["how"]["why"])
            return False
        job = p.bot.order({"do": "step", "to": spot}, job)
    return elsewhere(p, dim, 1)


@trial(3, 3, "Into the Nether through a portal")
def step_nether(p):
    frame(p)
    p.fill(5, 64, 3, 6, 66, 3, "nether_portal[axis=x]")
    return step_to(p, p.spot(5, 64, 3), "minecraft:the_nether")


@trial(3, 3, "Into the Nether through a portal that stands on the ground, with nothing to put under its feet")
def step_high(p):
    high_frame(p)
    p.fill(5, 65, 3, 6, 67, 3, "nether_portal[axis=x]")
    return step_to(p, p.spot(5, 65, 3), "minecraft:the_nether")


@trial(5, 5, "Into the End, over the frame of the portal")
def step_end(p):
    p.fill(4, 63, -2, 8, 63, 2, "end_portal_frame[eye=true]")  # level with the ground, as the side with the stairs is in a stronghold
    p.fill(5, 63, -1, 7, 63, 1, "end_portal")
    return step_to(p, p.spot(6, 63, 0), "minecraft:the_end")


@trial(5, 5, "Closes itself in, 3 deep, with a tunnel to one side")
def shut(p):
    p.fill(0, 61, 0, 0, 63, 0, "air")
    p.fill(1, 61, 0, 3, 62, 0, "air")
    p.rcon(f"tp {p.bot.name} {p.x}.5 61 0.5")
    p.give(cobblestone=8)
    ok = p.do(20, do="shut", what="cobblestone") == "done"
    me = p.bot.look(at="me")
    p.notes.append(f"{me.get('open')} open")
    return ok and me.get("open") == 0


# ---- digging

@trial(3, 3, "A flint out of gravel, however much gravel that takes")
def mine_of(p):
    p.fill(4, 64, -3, 9, 65, 3, "gravel")
    p.give(iron_shovel=1)
    return p.do(120, do="mine", blocks=["gravel"], n=1, of="flint") == "done" and p.has("flint") >= 1


@trial(5, 5, "Leaves the near one alone and digs the far one")
def mine_off(p):
    p.put(3, 64, 0, "gold_block")
    p.put(10, 64, 0, "gold_block")
    p.give(iron_pickaxe=1)
    off = [[p.spot(2, 64, -1), p.spot(4, 64, 1)]]
    return p.do(40, do="mine", blocks=["gold_block"], n=1, off=off) == "done" and p.stands(3, 64, 0, "gold_block") and p.stands(10, 64, 0, "air")


@trial(3, 3, "None there: says so within 15 seconds, and hasn't gone looking")
def mine_none(p):
    p.give(diamond_pickaxe=1)
    at = p.bot.state["p"]
    how = p.do(15, do="mine", blocks=["ancient_debris"], n=1)
    return how == "noway" and math.dist(at, p.bot.state["p"]) < 3


@trial(1, 1, "Refuses a state that no block has")
def mine_wrong(p):
    return p.do(5, do="mine", blocks=["end_portal_frame[eyes=false]"], n=1) not in ("done", "late")


# ---- what it says

@trial(5, 5, "Says the same about itself as the server")
def me(p):
    hungry(p)
    p.give(oak_log=70, iron_pickaxe=2, bread=3)
    said = p.bot.look(at="me")
    p.notes.append(f"{said.get('hp')} {said.get('food')}")
    return abs(said.get("hp", -1) - p.number("Health")) < 0.6 and said.get("food") == p.number("foodLevel") and p.tidy("oak_log", "iron_pickaxe", "bread") \
        and len(said.get("tools", [])) == 2 and said.get("deep") == 0


@trial(5, 5, "Sees the cows, what lies about, and the blocks it is asked for")
def near(p):
    for i in range(3):
        p.summon(5, 2 * i, "cow", "{NoAI:1b}")
    p.rcon(f"summon item {p.x + 6}.5 64 6.5 {{Item:{{id:\"minecraft:diamond\",count:3}},PickupDelay:32767}}")
    p.put(7, 64, 7, "gold_block")
    p.put(9, 64, 7, "end_portal_frame")
    p.put(9, 64, 9, "end_portal_frame[eye=true]")
    time.sleep(1.5)
    said = p.bot.look(at="near", far=24, blocks=["gold_block", "end_portal_frame[eye=false]"])
    # all loaded chunks, so also what is left of the place before this one
    blocks = {name: [b for b in places if abs(b[0] - p.x) <= 20] for name, places in said.get("blocks", {}).items()}
    p.notes.append(json.dumps(blocks))
    return sum(m["what"] == "cow" for m in said.get("alive", [])) == 3 and [(m["what"], m["n"]) for m in said.get("lies", [])] == [("diamond", 3)] \
        and blocks.get("gold_block") == [p.spot(7, 64, 7)] and blocks.get("end_portal_frame[eye=false]") == [p.spot(9, 64, 7)]


@trial(1, 1, "Looks for 8 kinds of blocks every 4 seconds, for a minute, and the game never stands still for a quarter of a second")
def search(p):
    kinds = ["#logs", "#coal_ores", "#iron_ores", "#diamond_ores", "water", "lava", "hay_block", "#beds"]
    p.bot.gaps.clear()
    empty = 0
    for _ in range(15):
        empty += "blocks" not in p.bot.look(at="near", far=24, blocks=kinds, chunks=True, most=256)
        time.sleep(4)
    p.notes.append(f"longest {max(p.bot.gaps) * 1000:.0f} ms, {empty} without an answer")
    return max(p.bot.gaps) < 0.25 and not empty


# ---- when the line breaks

def cut(p, act, after):
    job = p.bot.order(act)
    time.sleep(after)
    if p.bot.work.get("job") != job:
        p.notes.append("never began")
        return False
    p.notes.append(p.bot.work["how"]["is"])
    p.bot.cut()
    time.sleep(6)
    return p.bot.until(lambda: p.bot.link and p.bot.state, 20)


@trial(5, 5, "The line breaks while it crafts: nothing is lost, nothing stays in the grid")
def cut_craft(p):
    p.put(2, 64, 0, "crafting_table")
    p.give(cobblestone=30, stick=20)
    if not cut(p, {"do": "craft", "make": "stone_pickaxe", "n": 9, "grid": PICKAXE, "at": p.spot(2, 64, 0)}, 0.8):
        return False
    made = p.has("stone_pickaxe")
    p.notes.append(f"{made} made")
    return p.has("cobblestone") == 30 - 3 * made and p.has("stick") == 20 - 2 * made and p.tidy("cobblestone", "stick")


@trial(5, 5, "The line breaks while it eats: at most that one is eaten")
def cut_eat(p):
    hungry(p)
    p.give(bread=5)
    ok = cut(p, {"do": "eat", "what": "bread"}, 0.8)
    left = p.has("bread")
    time.sleep(4)  # nobody holds the key down any more
    return ok and left >= 4 and p.has("bread") == left


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("password")
    a.add_argument("--rcon", default="127.0.0.1:25575")
    a.add_argument("--listen", type=int, default=4747)
    a.add_argument("--only", default="")
    a.add_argument("--out", default=time.strftime("skills-%m%d-%H%M.json"))
    a = a.parse_args()
    only = [n for n in a.only.split(",") if n]
    unknown = set(only) - {t[0] for t in TRIALS}
    if unknown:
        sys.exit(f"no such trial: {', '.join(sorted(unknown))}")
    rcon, bot = Rcon(a.rcon, a.password), Bot(a.listen)
    print("waiting for the bot")
    if not bot.until(lambda: bot.name and bot.state and bot.where, 120):
        sys.exit("no bot has come")
    lacks = {"mine", "craft", "smelt", "wear", "drop", "eat", "throw", "use", "sleep", "hit", "respawn", "step", "shut", "me", "near"} - set(bot.can)
    if lacks:
        sys.exit(f"this build can't {', '.join(sorted(lacks))}")
    for c in ("difficulty easy", "gamerule doMobSpawning false", "gamerule doImmediateRespawn false", "gamerule keepInventory false", "gamerule doDaylightCycle true",
              "gamerule doWeatherCycle false", "gamerule sendCommandFeedback true"):
        rcon(c)
    if not a.only or "throw" in only:
        if "The nearest" not in rcon("execute in minecraft:overworld run locate structure minecraft:stronghold"):
            sys.exit("this world has no stronghold, see SIXTH-TEST.md")
    number, rows, all_ok = 0, [], True
    for name, times, need, what, play in TRIALS:
        if only and name not in only:
            continue
        good, notes, void = 0, [], 0
        for _ in range(times):
            number += 1
            p = Place(rcon, bot, number)
            began = time.monotonic()
            try:
                ok = bool(play(p))
            except (KeyError, IndexError, TypeError) as e:
                ok = False
                p.notes.append(f"{type(e).__name__} {e}")
            good += ok
            void += p.void is not None
            notes.append({"ok": ok, "seconds": round(time.monotonic() - began, 1), "notes": p.notes, "x": p.x})
            if not ok:
                print(f"    {name} at x {p.x}: {', '.join(map(str, p.notes))}")
            bot.halt()
        passed = good >= need
        all_ok &= passed
        rows.append({"trial": name, "what": what, "good": good, "of": times, "need": need, "void": void, "passed": passed, "each": notes})
        print(f"{'pass' if passed else 'FAIL'}  {name:<12} {good} of {times}, {need} needed. {what}{f'. VOID: {void} were not set up right' if void else ''}", flush=True)
        with open(a.out, "w") as f:
            json.dump({"build": bot.can, "refused": bot.refused, "trials": rows}, f, indent=1)
    print(f"{sum(r['passed'] for r in rows)} of {len(rows)} passed")
    sys.exit(not all_ok)


if __name__ == "__main__":
    main()
