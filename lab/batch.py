"""The world and the words of FOURTH-BATCH.md: CLEAN, WALK, console, client. Checks written with it read like the list."""
import re, subprocess, sys, time

SETUP = """gamerule randomTickSpeed 0
gamerule doDaylightCycle false
gamerule doWeatherCycle false
gamerule doMobSpawning false
gamerule doFireTick false
gamerule naturalRegeneration false
gamerule keepInventory true
gamerule doImmediateRespawn true
gamerule commandBlockOutput false
time set noon
weather clear
scoreboard objectives add barrels minecraft.custom:minecraft.open_barrel
scoreboard objectives add smoker minecraft.custom:minecraft.interact_with_smoker
scoreboard objectives add mslab minecraft.mined:minecraft.oak_slab
scoreboard objectives add msand minecraft.mined:minecraft.sand
scoreboard objectives add mdeep minecraft.mined:minecraft.deepslate
scoreboard objectives add mcarpet minecraft.mined:minecraft.red_carpet
scoreboard objectives add mfurnace minecraft.mined:minecraft.furnace
scoreboard objectives add ufurnace minecraft.used:minecraft.furnace
scoreboard objectives add chests minecraft.custom:minecraft.open_chest
scoreboard objectives add glide minecraft.custom:minecraft.aviate_one_cm
scoreboard objectives add rockets minecraft.used:minecraft.firework_rocket
scoreboard objectives add apples minecraft.used:minecraft.golden_apple"""


class Batch:
    """b.c(...) console, b.t(...) client, b.clean(), b.walk(), b.pos(), b.hp(), b.passed('block 1 2 3 stone'), b.fill('...') counts"""
    def __init__(self, lab, build="new", view=8, name="Tester", **props):
        self.lab, self.name = lab, name
        self.s = lab.server(f"batch-{build}", props={"level-name": "fourth-batch", "level-type": "minecraft\\:flat", "level-seed": 7770001, "generate-structures": "false", "difficulty": "peaceful", "spawn-protection": 16, "view-distance": 12, **props})
        self.g = lab.game(name, build, view=view, server=self.s, heap="3G")
        files = lab.src / "mac-test/make_files.py"
        # its dimensions are written for 1.21.4, and a newer server may not start with them. Nothing in parts/versions.py goes there
        if files.exists() and not lab.since(1, 21, 5): subprocess.run([sys.executable, "-I", str(files), str(self.s.world), str(self.g.dir)], check=True)
        self.s.start(); self.s(SETUP); self.g.start().join()
        self.marked = 0

    # ---- the list's words
    def c(self, *lines): return self.s(*lines)
    def t(self, *lines): self.g.say(*lines)
    def clean(self, *client):
        self.t("#stop", "#sel clear", "#set reset all", "#chatDebug true")
        self.c("gamemode survival @p", "clear @p", "effect clear @p", "kill @e[type=!player]", "effect give @p instant_health 1 4 true", "effect give @p saturation 1 10 true"); self.t(*client); self.mark()
    def walk(self, *client): self.clean("#allowBreak false", "#allowPlace false", *client)
    def mark(self): self.marked = self.g.mark(); return self.marked

    # ---- looking
    def pos(self): return self.s.pos("@p")
    def hp(self): return self.s.number("@p", "Health")
    def passed(self, test): return self.s.passed(test)
    def fill(self, command): return self.s.filled(command)
    def count(self, item): m = re.search(r"Found (\d+)", self.c(f"clear @p {item} 0")); return int(m[1]) if m else 0
    def score(self, what): m = re.search(r"has (-?\d+)", self.c(f"scoreboard players get @p {what}")); return int(m[1]) if m else 0
    def chat(self): return self.g.chat(self.marked)
    def said(self, pattern): return [l for l in self.chat() if re.search(pattern, l)]
    def wait(self, pattern, seconds): return self.g.wait(pattern, seconds, self.marked)
    def near(self, x, y, z, seconds, far=0.99, high=0.6):
        """Waits until the player is in that block, more or less. Seconds it took, or None"""
        return self.g.until(lambda s: abs(s["pos"][0] - x - 0.5) <= far and abs(s["pos"][2] - z - 0.5) <= far and abs(s["pos"][1] - y) <= high, seconds)
    def highest(self): return max(r[3][1] for r in self.g.ticks()[-100:])

    def check(self, number, what, ok, counted, mark="", notes=()):
        """With a miss the last lines of the chat go along"""
        if ok is False: notes = [*notes, "chat: " + " | ".join(self.chat()[-8:])[:900]]
        return self.lab.result(number, what, ok, counted, mark, notes)


class Slow:
    """delay.py: the same server, but further away, on 127.0.0.1:25566"""
    def __init__(self, lab, ms=50):
        self.p = subprocess.Popen([sys.executable, "-I", str(lab.src / "mac-test/delay.py"), str(ms)], stdout=subprocess.DEVNULL); time.sleep(1)
    address = "127.0.0.1:25566"
    def close(self): self.p.kill(); self.p.wait()


def each(b, checks, only=None):
    """Runs them one after the other. One that breaks doesn't stop the rest"""
    import traceback
    for number, f in checks:
        if only and number not in only: continue
        b.lab.say(f"--- {number} {(f.__doc__ or '').strip()}"); b.g.do(f"mark {number}")
        try: f(b)
        except ConnectionError: raise
        except Exception as e:
            b.lab.result(number, (f.__doc__ or "").strip(), None, f"the lab's own script broke: {type(e).__name__} {e}"); b.lab.trace(traceback.format_exc()); traceback.print_exc()
        b.t("#stop")
        if not b.g.state(): raise ConnectionError("the player isn't in the world any more")
