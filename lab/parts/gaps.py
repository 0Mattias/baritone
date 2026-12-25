"""Part F: GAPS-TEST.md, 13 checks: gaps [1,2,...]. 12 also flies the old build. A check that fails is played once more, as the list says."""
import argparse, time, re, shutil
from batch import Batch, Slow, each


def g1(b):
    "Stone by hand while floating"
    b.clean(); b.c("fill 0 -60 5000 8 -53 5004 bedrock", "fill 1 -59 5001 7 -56 5003 water", "fill 1 -55 5001 7 -53 5003 air", "fill 4 -59 5001 4 -53 5003 stone", "tp @p 2.5 -56 5002.5", "(3 s)"); b.t("#goto 6 -56 5002"); t = b.near(6, -56, 5002, 150, 1.2, 1.5)
    return bool(t), f"{t and round(t, 1)} s, {len(b.said('taken too long'))} times 'taken too long'", "there within 150 s"
def g2(b):
    "From a slab onto two layers of snow, and a repeater"
    r = []
    for block in ("snow[layers=2]", "repeater"):
        b.walk(); b.c("fill 0 -60 5019 8 -57 5021 glass", "fill 0 -59 5020 8 -57 5020 air", "fill 0 -60 5020 3 -60 5020 oak_slab", "fill 4 -60 5020 8 -60 5020 stone", f"fill 4 -59 5020 8 -59 5020 {block}", "tp @p 0.5 -59.5 5020.5", "(3 s)"); b.t("#goto 8 -59 5020"); r.append(b.near(8, -59, 5020, 10)); b.t("#stop")
    return all(r), str([x and round(x, 1) for x in r]) + " s", "both within 10 s"
def g3(b):
    "Stop on ice before a drop"
    b.walk(); b.c("fill 0 -50 5040 11 -50 5040 packed_ice"); y = []
    for _ in range(6): b.c("tp @p 0.5 -49 5040.5", "(2 s)"); b.t("#goto 11 -49 5040", "(8 s)"); y.append(b.pos()[1]); b.t("#stop")
    return all(abs(v + 49) < .01 for v in y), f"{sum(abs(v + 49) < .01 for v in y)} of 6 still up there", "6 of 6"
def g4(b):
    "A shulker on a bridge, no way round"
    b.walk(); b.c("fill 0 -50 5060 20 -50 5060 stone", "summon shulker 10.5 -49 5060.5 {NoAI:1b,PersistenceRequired:1b}", "tp @p 0.5 -49 5060.5", "(3 s)")
    if "passed" not in b.c("execute if entity @e[type=shulker]"): b.c("difficulty easy", "summon shulker 10.5 -49 5060.5 {NoAI:1b,PersistenceRequired:1b}", "(1 s)")
    there = "passed" in b.c("execute if entity @e[type=shulker]"); b.t("#goto 20 -49 5060"); w = b.wait("I get stuck at the same step again and again", 120); time.sleep(2); p = b.pos(); time.sleep(1); q = b.pos(); b.c("difficulty peaceful")
    return (None if not there else bool(w) and p == q and abs(p[1] + 49) < .1), f"says so {bool(w)}, at {p}, shulker there {there}", "says so and stands still up there"
KINDS = [f"{b}[{p}={v}]" for b, p, vs in (("candle", "candles", (1, 2, 3, 4)), ("turtle_egg", "eggs", (1, 2, 3, 4)), ("pink_petals", "flower_amount", (1, 2, 3, 4)), ("chest", "type", ("left", "right", "single")), ("oak_door", "hinge", ("left", "right")), ("stone_button", "face", ("floor", "wall", "ceiling")), ("wall_torch", "facing", ("north", "south", "east", "west")), ("ladder", "facing", ("north", "south", "east", "west"))) for v in vs] + ["torch", "stone", "dirt", "air"]
def kind(b, x, y, z): return next((k for k in KINDS if b.passed(f"block {x} {y} {z} {k}")), "something else")
def tell(b, what):
    """The whole story of a miss: each different line of the chat once with its count, and the way the player took"""
    from collections import Counter
    c = Counter(re.sub(r"-?\d+", "#", l) for l in b.chat()); b.lab.say(f"  {what}, the chat: " + " | ".join(f"{n} x {l[:260]}" for l, n in c.most_common(24)))
    r = b.g.ticks()[-7000:]; b.lab.say("  where he was, every 2 s: " + " ".join("%.0f,%.0f,%.0f" % q[3] for q in r[::40])[-1500:])
def g5(b):
    "Candles, doors, chests and the like"
    b.clean(); b.c("forceload add 0 5080 15 5096", "(3 s)", "setblock 0 -60 5080 candle[candles=3]", "setblock 2 -60 5080 turtle_egg[eggs=4]", "setblock 4 -60 5080 pink_petals[flower_amount=3]", "setblock 6 -60 5080 oak_door[half=lower,hinge=right,facing=east]", "setblock 6 -59 5080 oak_door[half=upper,hinge=right,facing=east]", "setblock 8 -60 5080 stone_button[face=floor]", "fill 10 -60 5081 12 -58 5081 stone",
                   "setblock 10 -59 5080 wall_torch[facing=north]", "setblock 12 -59 5080 ladder[facing=north]", "setblock 14 -60 5080 chest[type=left,facing=north]", "setblock 15 -60 5080 chest[type=right,facing=north]", "fill 0 -60 5095 15 -58 5096 air", *(f"give @p {x}" for x in ("candle 8", "turtle_egg 8", "pink_petals 8", "oak_door 2", "stone_button 2", "stone 16", "torch 4", "ladder 4", "chest 4")), "item replace entity @p inventory.20 with dirt 32", "tp @p 7.5 -60 5090.5", "(2 s)")
    b.t("#allowInventory true", "#sel 1 0 -60 5080", "#sel 2 15 -58 5081", "#sel copy 0 -60 5080", "#sel paste 0 -60 5095"); d = b.wait("Done building", 240); same = b.passed("blocks 0 -60 5080 15 -58 5081 0 -60 5095 all")
    off = [] if same else [(x, y, z) for x in range(16) for y in (-60, -59, -58) for z in (5080, 5081) if not b.passed(f"blocks {x} {y} {z} {x} {y} {z} {x} {y} {z + 15} all")]
    for x, y, z in off[:6]: b.lab.say(f"  differs at {x} {y} {z}: wanted {kind(b, x, y, z)}, is {kind(b, x, y, z + 15)}")
    for x, y, z in off[:6]:
        if x == 6: b.lab.say(f"  the door at {x} {y}: " + ", ".join(f"{w} " + " ".join(f"{k}={v}" for k, vs in (("facing", "north east south west"), ("hinge", "left right"), ("half", "lower upper"), ("open", "true false"), ("powered", "true false")) for v in vs.split() if b.passed(f"block {x} {y} {q} oak_door[{k}={v}]")) for w, q in (("wanted", z), ("is", z + 15))))
    return bool(d) and len(off) <= 1, f"done {bool(d)}, {len(off)} blocks differ", "done, 1 differs at most"
def g6(b):
    "Clearing beside still water"
    b.clean(); b.c("fill 0 -62 5120 10 -61 5126 water", "give @p dirt 64", "give @p iron_shovel", "tp @p 2.5 -60 5117.5", "(3 s)"); b.t("#sel 1 0 -62 5120", "#sel 2 4 -61 5126", "#sel cleararea"); d = b.wait("Done building", 360); d or tell(b, "clearing"); d or b.lab.say("  left of it: " + " / ".join("".join(next((k for k, q in (("w", "water"), ("d", "dirt"), (".", "air")) if b.passed(f"block {x} {y} {z} {q}")), "?") for x in range(11)) for y in (-61, -62) for z in range(5120, 5127))); left = [int(m[1]) for l in b.chat() if (m := re.search(r"Left (\d+) blocks standing", l))]; n = b.fill("fill 5 -62 5120 10 -61 5126 air replace water")
    return bool(d and left and 12 <= left[-1] <= 16 and n == 84), f"left {left}, done {bool(d)}, {n} water outside", "left 14 (12 to 16), done, 84"
def g7(b):
    "#pickup, item out of reach"
    b.walk(); b.c("fill 9 -60 5139 11 -57 5141 iron_bars", "setblock 10 -60 5140 air", "setblock 10 -59 5140 air", "summon item 10.5 -60 5140.5 {Item:{id:\"diamond\",count:1},Age:-32768}", "tp @p 0.5 -60 5140.5", "(3 s)"); b.t("#pickup diamond"); w = b.wait("No way to", 60); time.sleep(2); b.t("#proc", "(1 s)"); idle = b.said("No process in control"); return bool(w and idle), f"{w}, idle {bool(idle)}", "'No way to' within 60 s, then idle"
def g8(b):
    "#pickup, item that can't be picked up"
    b.walk(); b.c("summon item 10.5 -60 5160.5 {Item:{id:\"diamond\",count:1},Age:-32768,PickupDelay:32767}", "tp @p 0.5 -60 5160.5", "(3 s)"); b.t("#pickup diamond"); w = b.wait("I can't pick up", 25); return bool(w), str(w), "'I can't pick up' within 25 s"
def g9(b):
    "Out of solid deepslate"
    b.clean(); b.c("forceload add 0 5180 30 5220", "(3 s)", "fill 0 -60 5180 30 -40 5220 deepslate", "fill 14 -52 5199 16 -50 5201 air", "give @p iron_pickaxe", "effect give @p night_vision infinite 0 true", "tp @p 15.5 -52 5200.5", "(3 s)"); b.t("#goto crying_obsidian"); t = b.g.until(lambda s: sum((p - q) ** 2 for p, q in zip(s["pos"], (15.5, -52, 5200.5))) >= 625, 300, .5); return bool(t), f"25 blocks away after {t and round(t)} s", "within 300 s"
def g10(b):
    "Elytra, no place to jump off, under water"
    b.clean(); b.c("fill 0 -60 5240 10 -50 5250 bedrock", "fill 1 -59 5241 9 -55 5249 water", "fill 1 -54 5241 9 -50 5249 air", "item replace entity @p armor.chest with elytra", "give @p firework_rocket 64", "tp @p 5.5 -59 5245.5"); b.t("#elytraTermsAccepted true", "#elytraAutoJump true", "#allowBreak false", "#allowPlace false", "#goal 3000 5245", "#elytra", "(90 s)"); n = len(b.said("Failed to compute a walking path to a spot to jump off")); p = b.pos(); hp = b.hp()
    return hp > 0 and 0 <= p[0] <= 11 and n <= 1, f"health {hp}, at {p}, said {n} times that it finds no spot", "alive after 90 s, at most once"
def g11(b):
    "Two worlds behind one address"
    s, g = b.s, b.g; g.leave(); g.join("localhost:25565"); g.say("#sethome", "(5 s)"); g.leave(); first = dict(s.props); s.stop()
    s.props.update({"level-name": "other-world", "level-seed": "99"}); s.start(); g.join("localhost:25565"); m = g.mark(); g.say("#home", "(3 s)"); one = g.chat(m)[-3:]; p = g.state()["pos"]; g.say("#stop"); g.leave(); s.stop()
    s.props = first; s.start(); g.join("localhost:25565"); m = g.mark(); g.say("#home", "(3 s)"); two = g.chat(m)[-3:]; g.say("#stop"); g.leave(); g.join(); b.mark()
    none = lambda c: any(re.search(r"(?i)no waypoint|not found|no home|none|couldn't|could not|unable|must", l) for l in c)
    return none(one) and not none(two), f"in the other world: {' | '.join(one)[:200]}; back: {' | '.join(two)[:200]}", "no home there, the home here"
def bridge(b):
    d = Slow(b.lab); r = []
    try:
        b.g.leave(); b.g.join(d.address); b.clean(); b.c("forceload add 0 5270 52 5272", "(3 s)", "fill 0 -40 5270 2 -40 5272 stone", "fill 50 -40 5270 52 -40 5272 stone")
        for _ in range(3):
            b.t("#stop"); b.c("fill 3 -40 5270 49 -39 5272 air", "clear @p", "give @p cobblestone 128", "tp @p 1.5 -39 5271.5", "(3 s)"); b.t("#goto 51 -39 5271"); t0 = b.g.until(lambda s: s["pos"][0] > 3.2, 30, .02); t = time.monotonic(); u = b.near(51, -39, 5271, 180, 1.2); r.append(round(time.monotonic() - t, 1) if u else None)
        b.t("#stop"); return r
    finally: b.g.leave(); d.close(); b.g.join()
def g12(b):
    "A long bridge high up, 100 ms"
    b.lab.mine = r = bridge(b); return (None if all(r) else False), f"{r} s, the old build comes after", "nobody falls, at most 15% slower than old"
def g13(b):
    "Planks up high in a carpeted room"
    n, notes = 0, []
    for _ in range(3):
        b.clean(); b.c("fill 0 -60 5300 8 -56 5308 air", "fill 0 -60 5300 8 -60 5308 red_carpet", "setblock 4 -60 5304 air", "fill 3 -56 5304 5 -56 5304 oak_planks", "fill 0 -60 5320 8 -56 5328 air", "fill 0 -60 5320 8 -60 5328 red_carpet", "setblock 4 -60 5324 air", "setblock 2 -56 5324 oak_planks", "fill 2 -60 5330 2 -56 5330 stone", "item replace entity @p hotbar.0 with cobblestone 64", "item replace entity @p hotbar.1 with oak_planks 64", "item replace entity @p hotbar.2 with red_carpet 32", "tp @p -0.5 -60 5324.5", "(2 s)")
        b.t("#sel 1 0 -60 5300", "#sel 2 8 -56 5308", "#sel copy 0 -60 5300", "#sel paste 0 -60 5320"); d = b.wait("Done building", 60); same = b.passed("blocks 0 -60 5300 8 -56 5308 0 -60 5320 all"); n += bool(d and same); notes.append((bool(d), same))
        if not d and len(notes) == 1: tell(b, "planks"); b.lab.say("  wrong: " + str([(x, y, z, kind(b, x, y, z + 20) if not b.passed(f"block {x} {y} {z + 20} cobblestone") else "cobblestone") for x in range(9) for y in range(-60, -55) for z in range(5300, 5309) if not b.passed(f"blocks {x} {y} {z} {x} {y} {z} {x} {y} {z + 20} all")][:20]))
        b.t("#stop")
    return n == 3, f"{n} of 3, {notes}", "3 of 3"


CHECKS = [(str(i), globals()[f"g{i}"]) for i in (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 13, 12, 11)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); a = a.parse_args(more); only = [x for x in a.only.split(",") if x]
    b = Batch(lab, "new"); b.c("forceload add 0 5000 20 5170", "forceload add 0 5230 20 5250", "forceload add 0 5300 20 5330", "(8 s)"); failed = []
    def once(f, n):
        def g(b):
            f_ = f(b); b.lab.last = f_
            if f_[0] is False: failed.append(n); b.lab.say(f"F{n} missed, once more: {f_[1]}; chat: " + " | ".join(b.chat()[-6:])[:600]); b.t("#stop"); f_ = f(b)
            b.check("F" + n, f.__doc__, f_[0], ("the second time: " if n in failed else "") + f_[1], f_[2])
        g.__doc__ = f.__doc__; return g
    each(b, [(n, once(f, n)) for n, f in CHECKS], only)
    again = [n for n in failed] + (["12"] if (not only or "12" in only) and "12" not in failed else [])
    if lab.jars["old"] and again:
        b.g.stop(); b.s.stop(); o = Batch(lab, "old"); o.c("forceload add 0 5000 20 5170", "forceload add 0 5230 20 5250", "forceload add 0 5300 20 5330", "(8 s)")
        for n, f in CHECKS:
            if n not in again: continue
            if n == "12":
                r = bridge(o); m = lab.mine
                if all(r) and all(m): lab.result("F12", g12.__doc__, sum(m) / 3 <= sum(r) / 3 * 1.15, f"{m} s, the old build {r} s", "at most 15% slower")
                else: lab.result("F12", g12.__doc__, all(m) or False, f"{m} s, the old build {r} s", "nobody falls")
            else: r = f(o); lab.say(f"F{n} in the old build: {'pass' if r[0] else 'miss'}, {r[1]}")
