"""Parts 9, 8 and 7 of FOURTH-BATCH.md, in the order of JOINED-TEST.md, with their numbers and marks: batch789 [9 | 8 | 7 | 9.4,7.12,...] [--build new|old].
9.AJ is the Auto-Jump line that goes along with part 9's starts. Of the marks that JOINED-TEST.md and GAPS-TEST.md change, only elytraFindWayOut in 9.9 is here."""
import argparse, math, os, re, shutil, subprocess, sys, time
from collections import Counter
from lab import OPTIONS
from batch import Batch
from parts.batch10 import NETHER, OVER, air, full, late, pick, play, rows, sec, shot, tick
from parts.flights import ROUTES, fly, server as nether


# ---- part 9: starts of the game, and what goes along with each

def options(b):
    """Opens and closes Options. From the title screen, because the lab has no Escape in the world"""
    for n in (4, 5):
        if b.g.do("screen") != "title": b.g.do("close"); time.sleep(1)
        for _ in range(n): b.g.do("press 258")
        b.g.do("press 257"); time.sleep(1); found = b.g.do("screen").endswith(" Options"); b.g.do("press 256"); time.sleep(.5)
        if found: return True
    return False


def end(b):
    """Disconnects, 5 s, quits. Also the second window, if there is one"""
    if b.B: b.B.stop(); b.B = None
    if b.g.p.poll() is None:
        b.g.leave(); time.sleep(5); opened = options(b) if b.begun else None; b.g.stop()
        if b.begun: b.auto.append(((re.search(r"autoJump:(\w+)", (b.g.dir / "options.txt").read_text()) or [0, "?"])[1], opened))
    b.begun = b.single = False; b.g.name = b.name


def begin(b):
    """One of part 9's starts: the game anew, and the Auto-Jump line as the first thing"""
    end(b); OPTIONS["autoJump"] = "true"; b.g.start().join(); b.mark(); b.c("tp @p 0.5 -60 4100.5", "(3 s)"); b.t("#goto 30 -60 4100"); t = b.near(30, -60, 4100, 60); b.begun = True
    if t is None: b.lab.say("the walk after the start didn't arrive: " + " | ".join(b.chat()[-4:]))


def home(b): end(b); OPTIONS["autoJump"] = "false"; b.g.view, b.g.jvm = 8, []; b.g.start().join()


def region(b, name): return next(b.g.dir.glob(f"baritone/*/minecraft/overworld_384/cache/{name}"), None)


def count(b, f, height=384):
    """How many chunks a file of the saved map holds, or None when it can't be read"""
    m = f and re.match(r"\d+", subprocess.run([sys.executable, "-I", str(b.lab.tool("count.py")), str(f), str(height)], capture_output=True, text=True).stdout.strip()); return int(m[0]) if m else None


def scene93(b):
    """'Getting ready for 9.3', once"""
    if b.ready93: return
    b.c(NETHER + "forceload add 496 -32 527 31", "(5 s)", NETHER + "fill 512 32 -32 512 127 31 stone", "gamemode spectator @p", NETHER + "tp @p 480 100 0", "(20 s)"); b.t("#saveall", "(5 s)"); b.c(OVER + "tp @p 0 -60 0", "gamemode survival @p", "(3 s)"); b.ready93 = True


def start5(b, f, jvm):
    r = {}; old = set(f.parent.glob("r.9.9.bcr.*.bad")) if f else set()
    if f: x = f.read_bytes()[:2000]; (f.parent / "x").write_bytes(x); f.write_bytes(x)
    b.g.jvm = jvm; begin(b); b.t("#set load", "(1 s)"); b.mark(); b.t("#help FIND", "(1 s)"); r["help"], r["chat"] = b.said(r"(?i)(^|\s)find( / \w+)* - "), b.chat()[-3:]
    b.c("tp @p 5050 -60 5050", "(10 s)"); end(b); b.g.jvm = []; r["syntax"] = b.g.log.since(0).count("Invalid syntax in setting file")
    if f: bad = [p for p in f.parent.glob("r.9.9.bcr.*.bad") if p not in old and re.fullmatch(r"r\.9\.9\.bcr\.\d+\.bad", p.name)]; r["bad"], r["same"], r["n"] = len(bad), len(bad) == 1 and bad[0].read_bytes() == x, count(b, region(b, "r.9.9.bcr"))
    return r


def starts45(b):
    """Starts 4 and 5, which 9.10, 9.1 and 9.2 share. Once"""
    if b.r45: return b.r45
    r = {}
    if not region(b, "r.9.9.bcr"):  # 1.27
        b.clean(); b.g.leave(); b.g.join(); time.sleep(45); b.c("tp @p 4700 -60 4700", "(10 s)", "tp @p 0 -60 0", "(10 s)")
    end(b); f = region(b, "r.9.9.bcr"); r["n"] = count(b, f); txt = b.g.dir / "baritone/settings.txt"
    with open(txt, "a") as t: t.write("# no digging, but for these\nallowBreakAnyway dirt\n")
    if f: f.chmod(0)
    r["locked"] = bool(f) and not os.access(f, os.R_OK)
    try: begin(b); b.t("#set reset allowBreakAnyway", "(1 s)"); scene93(b); b.c("tp @p 0 -60 0", "(3 s)", "tp @p 5050 -60 5050", "(10 s)")
    finally:
        if f: f.chmod(0o644)
    end(b); r["a"] = count(b, f); said = txt.read_text(); r["kept"] = "# no digging, but for these" in said and bool(re.search(r"(?m)^allowBreakAnyway\s*$", said))
    r["5"] = start5(b, f, ["-Duser.language=tr", "-Duser.country=TR"]); ok = lambda s: s["same"] and (s["n"] or 0) >= 80
    if f and not ok(r["5"]): s = start5(b, f, []); r["again"] = f"without the Turkish options: {s['bad']} .bad, the same {s['same']}, {s['n']} chunks"
    r["b"] = bool(f) and ok(r["5"]); b.r45 = r; b.g.start().join(); return r


def c9_10(b):
    "An empty list in settings.txt"
    r = starts45(b); b.check("9.10", c9_10.__doc__, r["5"]["syntax"] == 0 if r["kept"] else None, f"{r['5']['syntax']} times 'Invalid syntax in setting file' in start 5, the comment and an empty allowBreakAnyway were still in the file {r['kept']}", "never")


def c9_1(b):
    "A map file that can't be read"
    r = starts45(b); n, s = r["n"], r["5"]
    if n is None: b.check("9.1", c9_1.__doc__, None, "there is no readable r.9.9.bcr from 1.27"); return
    b.check("9.1a", c9_1.__doc__, (r["a"] or 0) >= n + 80 if r["locked"] else None, f"{r['a']} chunks after, {n} before" + ("" if r["locked"] else ". chmod 000 didn't lock it here"), "at least 80 more")
    b.check("9.1b", "A map file that is cut off", r["b"], f"{s['bad']} .bad file, the same as the cut one {s['same']}, {s['n']} chunks in the new one", "one, the same, at least 80", [r["again"]] if "again" in r else [])


def c9_2(b):
    "#help on a Turkish computer"
    r = starts45(b)["5"]; b.check("9.2", c9_2.__doc__, bool(r["help"]), f"{(r['help'] or r['chat'])[:2]}", "the help of find")


def c9_3(b):
    "Saved terrain before invented terrain"
    scene93(b); hits, far, notes = 0, 0, []
    for _ in range(3):
        begin(b); b.walk("#elytraTermsAccepted true", "#elytraChatSpam true", "#elytraNetherSeed 7770001", "#elytraPredictTerrain true")
        b.c("effect give @p resistance infinite 4 true", "item replace entity @p armor.chest with elytra[unbreakable={}]", "item replace entity @p hotbar.0 with firework_rocket 64", NETHER + "tp @p 300 100 0", "(5 s)"); p = air(b, "minecraft:the_nether", 300, 100, 0) or (300, 100, 0)
        # in the 5 s he falls to the ground, so he is lifted up again to glide off
        k = tick(b); b.t("#goal 700 0"); b.c(NETHER + "tp @p {} {} {}".format(*p)); b.t("#elytra"); d = b.wait(r"Done :\)", 90); b.t("#stop"); b.c(OVER + "tp @p 0.5 -60 4100.5", "(3 s)")
        near = [int(m[1]) for l in b.chat() if (m := re.search(r"Recalculated segment around path blockage near (-?\d+) ", l))]; bad = [x for x in near if 500 <= x <= 520]; x = max([r[3][0] for r in rows(b, k) if r[3][2] < 3000] or [0]); hits += bool(bad); far += x > 520; notes.append(f"from {p} to x {x:.0f}, done {bool(d)}, blockages near X {near}")
    b.c(NETHER + "forceload remove all"); b.check("9.3", c9_3.__doc__, False if hits else True if far == 3 else None, f"{hits} of 3 have a blockage with X from 500 to 520, {far} of 3 flew past there", "none of the 3", notes)


def c9_4(b):
    "Slow chunks"
    for view in (3, 2):
        end(b); b.g.view = view; begin(b); b.walk("#allowParkour false"); good, ran, out, notes = 0, 0, 0, []
        for n in (1, 2, 3) if view == 3 else (4, 5, 6):  # land never seen before
            b.c("effect give @p resistance infinite 4 true", f"tp @p 0.5 -60 {n}00000.5", "(5 s)"); b.mark(); b.t(f"#goto 5000 {n}00000", "(8 s)"); b.s.freeze(22); st = b.g.state(); time.sleep(3); x1 = b.g.state(); time.sleep(20); x2 = b.g.state()
            if not (st and x1 and x2): out += 1; notes.append(f"{n}: disconnected"); b.g.do("close"); b.g.join(); b.walk("#allowParkour false"); continue
            last = [r[3] for r in rows(b, st["tick"] - 20) if r[0] <= st["tick"]]; moved = math.dist(last[0], last[-1]); ran += moved > .2; d = x2["pos"][0] - x1["pos"][0]; said = len(b.said("There's a chunk missing next to us")); b.t("#stop")
            good += d > 50 and said > 0; notes.append(f"{n}: moved {moved:.1f} in the last second of the stop, then {d:.0f} blocks in 20 s from x {x1['pos'][0]:.0f}, 'a chunk missing' {said} times")
        if not ran: break
        b.lab.say(f"he still ran after 22 s with a render distance of {view}")
    b.check("9.4a", c9_4.__doc__, None if ran or out else good == 3, f"{good} of 3 with a render distance of {view}, still running before the server went on {ran}, disconnected {out}", "3 of 3: over 50 blocks, and says so", notes)
    b.walk("#allowParkour false"); b.c("forceload add -2 1098 2 1102", "(1 s)", "fill -2 -61 1098 2 -56 1102 bedrock hollow", "tp @p 0.5 -60 1100.5", "(5 s)"); b.mark(); b.t("#goto 300 1100", "(5 s)", "#proc", "(0.5 s)"); idle, said = bool(b.said("No process in control")), len(b.said("chunk missing")); b.t("#stop")
    b.c("tp @p 0.5 -60 4100.5", "fill -2 -61 1098 2 -56 1102 air", "forceload remove all"); b.g.view = 8; b.check("9.4b", "A closed box isn't a missing chunk (nothing got worse)", idle and not said, f"no process {idle}, 'chunk missing' {said} times", "none within 5 s, never")


def two(b):
    """Two windows from one game folder, A and B"""
    if b.B and b.B.p.poll() is None and b.B.state(): return b.B
    end(b); b.g.name = "A"; b.g.start().join(); b.B = b.lab.game("B", server=b.s); b.B.dir, b.B.jar = b.g.dir, b.g.jar; b.B.start().join(); return b.B


def c9_5(b):
    "The one we follow logs in again"
    B = two(b); one = len({os.readlink(f"/proc/{g.p.pid}/cwd") for g in (b.g, B)}) == 1; b.t("#stop", "#sel clear", "#set reset all", "#chatDebug true"); b.c("gamemode survival A", "clear A", "effect clear A", "kill @e[type=!player]", "effect give A instant_health 1 4 true", "tp A 0.5 -60 1760.5", "tp B 0.5 -60 1760.5", "(3 s)"); b.mark()
    b.t("#follow player B", "(2 s)"); B.leave(); B.join(); b.c("tp B 30.5 -60 1760.5", "(15 s)"); p, q = b.s.pos("A"), b.s.pos("B"); d = math.dist(p, q); b.check("9.5", c9_5.__doc__, d <= 4 if one else None, f"A is {d:.1f} blocks from B, both from one folder {one}", "within 4")


def c9_6(b):
    "Two games, one folder"
    B = two(b); word = r"HOME .*@ (.+)"; b.t("#stop"); b.c("tp A 9800 -60 9800", "tp B 10180 -60 10180", "(15 s)"); m = B.mark(); b.mark(); b.t("#sethome", "(1 s)"); B.say("#sethome", "(1 s)")
    new = [re.search(word, l)[1] for c in (b.chat(), B.chat(m)) for l in c if re.search("Waypoint added: " + word, l)]; b.c("kick @a", "(15 s)"); B.stop(); end(b); n = count(b, region(b, "r.19.19.bcr")); begin(b); b.mark(); b.t("#wp list home", "(1 s)")
    old = [m[1] for l in b.chat() if (m := re.search(word, l))]; both = len(new) == 2 and not Counter(new) - Counter(old); b.check("9.6", c9_6.__doc__, None if len(new) != 2 else (n or 0) >= 230 and both, f"{n} chunks, {len(new)} homes set, both in the list {both}, {len(old)} homes there", "at least 230, both")


def put(b):
    """A new flat world "New World" among the game's own. The lab can't press the buttons that make one, so a server made it, and the game only plays it"""
    if not b.flat:
        s = b.lab.server("single", props={"level-name": "New World", "level-type": "minecraft\\:flat", "generate-structures": "false", "server-port": 25567, "rcon.port": 25577}, heap="1G").start(); s("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set noon"); s.stop(); b.flat = s.world
    to = b.g.dir / "saves/New World"; shutil.rmtree(to, ignore_errors=True); shutil.copytree(b.flat, to, ignore=shutil.ignore_patterns("session.lock"))


def alone(b):
    """Into the one single-player world, by the keyboard. None, or the screen where it got stuck"""
    g = b.g
    if g.do("screen") != "title": g.do("close"); time.sleep(1)
    g.do("press 258"); g.do("press 257"); time.sleep(3)
    for _ in range(2):
        if g.do("screen").endswith("Select World"): g.do("press 258"); g.do("press 257"); time.sleep(3)
    end_ = time.monotonic() + 60
    while time.monotonic() < end_:
        if g.do("state") != "none" and g.do("screen") == "none": b.single = True; time.sleep(2); return None
        time.sleep(.25)
    where = g.do("screen"); g.do("close"); time.sleep(1); g.join(); return where


def c9_7(b):
    "A new world with the name of a deleted one"
    b.g.leave(); put(b); stuck = alone(b)
    if stuck: b.check("9.7", c9_7.__doc__, None, f"the lab didn't get into the single-player world, it stands at: {stuck}"); return
    b.mark(); b.t("#sethome", "(40 s)"); added = bool(b.said("Waypoint added")); b.g.leave(); put(b); stuck = alone(b)
    if stuck: b.check("9.7", c9_7.__doc__, None, f"the lab didn't get into the second world, it stands at: {stuck}"); return
    b.mark(); b.t("#wp list home", "(1 s)"); no = bool(b.said("No waypoints found by that tag")); b.check("9.7", c9_7.__doc__, no if added else None, f"the first world had a home {added}, 'No waypoints found by that tag' {no}: {b.chat()[-2:]}", "'No waypoints found by that tag'", ["the lab deleted and made the world on disk, not in the menu. The folder is 'New World' both times"])


def menu(b, seconds):
    """A menu that stops the game, for so long. Escape needs a window that has the keyboard, so it is the advancements screen, which stops a single-player game the same way. How many ticks went by"""
    b.g.do("click advancements"); time.sleep(.5); t = b.g.state()["time"]; time.sleep(seconds - .5); return b.g.state()["time"] - t if b.g.do("screen").startswith("other") else 9999


def c9_8(b):
    "The pause menu"
    stuck = None
    if not b.single: b.g.leave(); put(b); stuck = alone(b)
    if stuck: b.check("9.8a", c9_8.__doc__, None, f"the lab didn't get into the single-player world, it stands at: {stuck}")
    else:
        b.mark(); b.t("#stop", "#chatDebug true", "#goto 0 -60 0"); b.near(0, -60, 0, 60); b.t("#goto 200 -60 0", "(3 s)"); one = menu(b, 15); b.g.do("close"); t = b.near(200, -60, 0, 90)
        b.t("#goto 0 -60 0", "(3 s)"); two_ = menu(b, 15); n = late(b); b.g.leave(); stuck = alone(b); x = 0 if stuck else b.g.state()["pos"][0]; b.t("#chatDebug true", "#goto 0 -60 0"); u = None if stuck else b.near(0, -60, 0, 90); n = max(n, late(b)); b.t("#stop"); paused = one <= 2 and two_ <= 2
        b.check("9.8a", c9_8.__doc__, None if not paused or stuck else bool(t and u and x > 5 and not n), f"walks on and arrives after the first pause in {sec(t)}, after joining again from x {x:.0f} in {sec(u)}, {n} times 'taken too long'" + ("" if paused else f". The menu didn't stop the game: {one} and {two_} ticks went by") + (f". Stuck at {stuck}" if stuck else ""), "both, never", ["with the advancements screen in place of Escape"])
    begin(b); b.hands(); b.mark(); x = b.g.state()["pos"][0]; b.t("#goto ~100 ~"); b.g.do("click advancements"); time.sleep(.3); at, x1 = b.g.do("screen"), b.g.state()["pos"][0]; time.sleep(4.7); then = b.g.do("screen"); open_ = at.startswith("other") and then.startswith("other"); d = b.g.state()["pos"][0] - x; b.g.do("close"); b.t("#stop")
    b.check("9.8b", "A menu on the server (nothing got worse)", d > 10 if open_ else None, f"{d:.0f} blocks in 5 s, {x1 - x:.1f} of them before the menu was up. The screen at first: {at}, and after 5 s: {then}", "he walks on (over 10 blocks is the lab's own number)")


class Gear:
    """The server for fly(), but with 3 rockets on the hotbar, 64 in the bag and the camera 90 degrees off the flight, as WHOLE-FORK-RUN.md wants for its part 1"""
    def __init__(self, s, route): self.s, (x, _, z), (u, w) = s, route["start"], route["goal"]; self.yaw = (math.degrees(math.atan2(x - u, w - z)) + 270) % 360 - 180
    def __call__(self, *lines):
        for l in lines:
            if m := re.fullmatch(r"give (\S+) firework_rocket \d+", l): said = self.s(f"item replace entity {m[1]} hotbar.0 with firework_rocket 3", f"item replace entity {m[1]} inventory.0 with firework_rocket 64")
            else: said = self.s(re.sub(r"( tp .*) 0 0$", rf"\g<1> {self.yaw:.0f} 0", l))
        return said


# elytraFindWayOut is on by default in the joined build; 9.9 says true, so true it is
FIVE = ("elytraFindWayOut true", "allowInventory true", "inventoryMoveOnlyIfStationary true", "elytraAllowTightSpaces false")


def c9_9(b):
    "Two ordinary flights (nothing got worse)"
    end(b); b.s.stop(); fs, notes = [], []

    def read(g):
        r = {}
        for n in [x.split()[0] for x in FIVE] + ["swarmPlanner"]: m = g.mark(); g.say(f"#set {n}", "(0.5 s)"); r[n] = re.sub(r"^\[Baritone\]\s*", "", (g.chat(m) or [""])[-1])
        return r

    def flights(name, n):
        s = nether(b.lab, ROUTES[name]["seed"], 12, f"server-{ROUTES[name]['seed']}"); g = b.lab.game(f"Flyer{len(b.lab.games)}", view=12, server=s, heap="3G"); g.jar = b.g.jar
        try:
            g.start().join(); g.say("#set reset all", *("#set " + x for x in FIVE)); first = read(g)
            for _ in range(n):
                f = fly(b.lab, Gear(s, ROUTES[name]), g, ROUTES[name]["goal"], ROUTES[name]["start"], FIVE); f["walls"] = sum("f" in f["rows"][i][10] for i, _ in f["hurt"]); fs.append((name, f)); notes.append(f"{name}: {f['end']} after {f['ticks'] / 20:.0f} s, {f['rockets']} rockets, {f['walls']} hits in flight, {f['lost']} health lost, {f['off']} from the goal")
            last = read(g); notes.append(f"the five settings: {first}" + (" before and after" if last == first else f", after {last}"))
        finally: g.stop(); s.stop()
    try:
        for name in ("S3-2", "H1"): flights(name, 2)
        misses = lambda fs: sum(f["end"] != "LANDED" for _, f in fs) + max(0, sum(f["walls"] for _, f in fs) - 1); first = list(fs); n, more = misses(first), None
        if n == 1:
            # "one miss out of 4 may be chance: fly that route 3 more times before you call it a failure"
            flights(next((k for k, f in first if f["end"] != "LANDED"), max(first, key=lambda x: x[1]["walls"])[0]), 3); more = misses(fs[4:])
        ok = n == 0 or (None if more == 0 else False); b.lab.result("9.9", c9_9.__doc__, ok, f"{sum(f['end'] == 'LANDED' for _, f in first)} of 4 landed, {sum(f['end'] == 'DIED' for _, f in first)} died, {sum(f['walls'] for _, f in first)} hits in flight" + ("" if more is None else f"; 3 more on that route: {more} misses" + (", so it can be chance" if more == 0 else "")), "all 4 land, nobody dies, at most 1 wall hit, no rocket hit (the lab can't tell a rocket's hit from a wall's)", notes)
    finally: b.s.start(); b.g.start().join()


def c9_aj(b):
    "Auto-Jump stays on (weak)"
    while len(b.auto) + b.begun < 10: begin(b)
    end(b); on, opened = sum(v == "true" for v, _ in b.auto), sum(bool(o) for _, o in b.auto); n = len(b.auto); home(b)
    b.check("9.AJ", c9_aj.__doc__, False if on < n else None if opened < n else True, f"autoJump:true after {on} of {n} starts, Options opened and closed in {opened}", "10 of 10", ["Options was opened from the title screen after leaving"])


# ---- part 8

def c8_1(b):
    "Outside the world border"
    b.walk(); b.c("tp @p 0.5 -60 1200.5", "(3 s)", "worldborder center 0.0 1200.0", "worldborder set 40", "effect give @p resistance infinite 4 true", "tp @p 30.5 -60 1225.5", "(3 s)")
    try:
        k = tick(b); b.t("#goto 0 1200"); t = b.near(0, -60, 1200, 30); b.t("#stop", "(1.2 s)"); r = rows(b, k); x, z = max(q[3][0] for q in r), max(q[3][2] for q in r)
        b.check("8.1a", c8_1.__doc__, bool(t and x <= 31 and z <= 1226), f"there in {sec(t)}, at most x {x:.1f} and z {z:.1f}, {late(b)} times 'taken too long', ends at {b.pos()}", "within 30 s, never past x 31 or z 1226")
        b.c("tp @p 0.5 -60 1200.5", "worldborder center 0.3 1200.3", "worldborder set 20"); good, notes = 0, []
        for x, z in ((10, 1200), (-10, 1200), (0, 1210), (0, 1190)): b.t(f"#goto {x} {z}", "(15 s)"); p = b.pos(); good += (math.floor(p[0]), math.floor(p[2])) == (x, z); notes.append(f"{x} {z}: at {p}")
        b.t("#stop"); b.check("8.1b", "The block that the border cuts (nothing got worse)", good == 4, f"{good} of 4 end in that column", "4 of 4", notes)
    finally: b.c("worldborder center 0.0 0.0", "worldborder set 59999968", "effect clear @p")


def c8_2(b):
    "Solid ground in a mod's dimension"
    H = "execute in test:hollow run "
    if "nknown" in (said := b.c(H + "time query gametime")): b.check("8.2", c8_2.__doc__, None, f"the data pack isn't loaded: {said}"); return
    b.clean(); b.c(H + "tp @p 8 60 8", "(10 s)", H + "tp @p 400 60 8", "(10 s)", "gamemode creative @p", "item replace entity @p hotbar.0 with stone 64"); p = b.pos(); stands = "passed" in b.c("execute in test:hollow if block 400 59 8 stone") and abs(p[1] - 60) < .01 and p[0] > 300
    b.t("#sel 1 8 50 8", "#sel 2 10 52 10", "#sel copy 8 50 8", "#sel paste 404 60 8"); d = b.wait("Done building", 60); n = b.fill(H + "fill 404 60 8 406 62 10 glass replace stone"); b.t("#stop"); b.c(OVER + "tp @p 0 -60 0", "gamemode survival @p", "(3 s)")
    b.check("8.2", c8_2.__doc__, n == 27 if stands else None, f"{n} stone, done {bool(d)}, he stood on stone at {p}", "27")


def c8_3(b):
    "Thirty portals (nothing got worse)"
    b.clean(); m = b.g.mark(); homes = lambda d: {f: f.read_bytes() for f in b.g.dir.glob(f"baritone/*/minecraft/{d}/waypoints/home.mp4")}; over, under = homes("overworld_384"), homes("the_nether_*"); b.c("gamemode creative @p")
    for _ in range(30): b.c(NETHER + "tp @p 0 100 0", "(2 s)", OVER + "tp @p 0 -60 0", "(2 s)")
    b.c("gamemode survival @p"); b.t("#sethome"); b.g.leave(); time.sleep(5); b.g.stop(); r = {f"{f.parent.parent.name}/{f.name}": count(b, f, h) for d, h in (("overworld_384", 384), ("the_nether_*", 256)) for f in b.g.dir.glob(f"baritone/*/minecraft/{d}/cache/*.bcr")}
    changed, same = homes("overworld_384") != over, homes("the_nether_*") == under; bad = [l for l in b.g.log.since(m).split("\n") if "Exception" in l and "baritone" in l.lower()]; b.g.start().join(); n = r.get("overworld_384/r.0.0.bcr")
    b.check("8.3", c8_3.__doc__, all(v is not None for v in r.values()) and any(k.startswith("the_nether") for k in r) and (n or 0) >= 50 and changed and same and not bad, f"{sum(v is None for v in r.values())} of {len(r)} files can't be read, r.0.0 has {n}, home changed in the overworld {changed} and not in the nether {same}, {len(bad)} lines with an Exception", "none, 50 or more, yes, yes, none", [str(r), *bad[:3]])


# ---- part 7

def c7_1(b):
    "A bed is saved on a right click"
    b.clean(); b.c("setblock 10 -60 1700 white_bed[facing=east,part=foot]", "setblock 11 -60 1700 white_bed[facing=east,part=head]"); b.t("#wp clear bed"); b.hands(); b.c("tp @p 9.5 -60 1700.5 -90 50", "(3 s)"); st, bed = b.g.state(), b.differ((10, -60, 1700, 11, -60, 1700), "white_bed")
    for _ in range(2): b.g.do("click use"); time.sleep(.5)
    hit = bool(b.said("Respawn point set")); b.t("#wp list bed", "(0.5 s)"); n = len(b.said(r"BED .*@ ")); b.c("fill 10 -60 1700 11 -60 1700 air", "spawnpoint @p 0 -60 0"); b.check("7.1", c7_1.__doc__, n == 1 if hit or n else None, f"{n} BED in the list, the click hit the bed {hit}", "exactly one", [f"stands at {st['pos']}, looks {st['yaw']} {st['pitch']}, blocks there that are no bed: {bed}"])


def c7_2(b):
    "Odd values"
    b.clean(); b.c("tp @p 0.5 -60 1700.5", "(3 s)", "summon pig 6 -60 1700 {NoAI:1b}")
    try:
        b.t("#pathingMapLoadFactor 1", "#smoothLookTicks -1", "#followTargetMaxDistance 50000", "#goto 0 -60 1710"); t = full(b, 10, lambda s: abs(s["pos"][0] - .5) < .99 and abs(s["pos"][2] - 1710.5) < .99); b.t("#follow entities", "(10 s)"); p, pig = b.pos(), b.s.pos("@e[type=pig,limit=1]"); b.t("#stop"); d = math.dist(*(tuple(map(math.floor, q)) for q in (p, pig)))  # from block to block, as followRadius counts its 3 blocks (GoalNear)
        b.check("7.2", c7_2.__doc__, t is not None and d <= 3, f"the game is open, there in {sec(t)}, then {d:.1f} from the pig's block, {math.dist(p, pig):.1f} from the middle of the pig", "open, there, within 3 blocks")
    except OSError as e:
        b.check("7.2", c7_2.__doc__, False, f"the game closed: {e}", "stays open"); b.g.stop(); f = b.g.dir / "baritone/settings.txt"
        f.write_text("".join(l for l in f.read_text().splitlines(True) if not re.match(r"(?i)(pathingMapLoadFactor|smoothLookTicks|followTargetMaxDistance)\b", l))); b.g.start().join()


def c7_3(b):
    "#follow and censorCoordinates"
    b.clean(); b.c("tp @p 0.5 -60 1700.5", "(3 s)", "summon pig 6 -60 1700 {NoAI:1b}", "(1 s)"); b.t("#censorCoordinates true", "#follow entities", "(1 s)", "#proc", "(0.3 s)"); said = b.said("Display name:"); b.t("#stop"); b.c("kill @e[type=pig]")
    b.check("7.3", c7_3.__doc__, len(said) == 1 and said[0].rstrip().endswith("Following [Pig]"), str(said), "Following [Pig]")


def c7_4(b):
    "#surface"
    b.clean(); b.c("fill 92 -60 1692 108 39 1708 stone", "fill 99 -20 1699 101 -18 1701 air", "item replace entity @p hotbar.0 with diamond_pickaxe", "item replace entity @p hotbar.1 with cobblestone 64")
    # #surface asks for the daylight (SurfaceCommand), and the client works its light out only while it draws, which the lab leaves out: without this it's noon in the cave
    b.g.do("render on")
    try: b.c("tp @p 100.5 -20 1700.5", "(3 s)", "(8 s)"); y = b.pos()[1]; b.t("#surface", "(1 s)")
    finally: b.g.do("render off")
    # since c44e9cc0e it goes to the closest place under the sky, here beside the rock and not on top
    first = [l for l in b.chat() if re.search("Going to|Already at surface|No higher", l)][:1]; m = re.search(r"x=(-?\d+),y=(-?\d+),z=(-?\d+)", "".join(first)); to = [int(v) for v in m.groups()] if m else [100, 40, 1700]; t = b.near(*to, 89); time.sleep(1); early = len(b.said("Already at surface")); b.t("#surface", "(0.5 s)"); two_ = len(b.said("Already at surface")) - early
    sky = b.passed(f"blocks {to[0]} {to[1]} {to[2]} {to[0]} 60 {to[2]} {to[0]} 100 {to[2]} all"); b.t("#stop"); b.c("fill 92 -60 1692 108 39 1708 air"); b.check("7.4", c7_4.__doc__, bool(t and two_ and sky), f"from y {y:.0f}, the first says {first}, there in {sec(t)}, open sky above it {sky}, 'Already at surface' {early} times at the first and {two_} at the second", "there within 90 s, under the open sky, and the second says so")


def c7_5(b):
    "#tunnel with two numbers"
    b.clean(); b.c("tp @p 0.5 -60 1700.5", "(3 s)"); p = b.pos(); b.t("#tunnel 3 3", "(5 s)"); d = math.dist(p, b.pos()); no = b.said("Not enough arguments"); b.check("7.5", c7_5.__doc__, bool(no) and d < .01, f"says so {bool(no)}, moved {d:.2f}", "'Not enough arguments', not moved")


def c7_6(b):
    "#goto a block that can't be mined"
    # in the 5 s the list's water runs down on all sides and 7 blocks further, and no build walks through flowing water (MovementHelper.canWalkThroughPosition). So the world's clock stands
    # still, players aside, and the water stays on the barrel, where it forbids to mine it
    b.clean(); b.c("tick freeze")
    try: c7_6still(b)
    finally: b.c("tick unfreeze")


def c7_6still(b):
    b.c("setblock 10 -60 1720 barrel", "setblock 10 -59 1720 water", "tp @p 0.5 -60 1720.5", "(5 s)"); still = b.passed("block 10 -59 1720 water") and b.passed("block 9 -60 1720 air") and b.passed("block 10 -60 1720 barrel"); k = tick(b); off = lambda p: math.hypot(p[0] - 10.5, p[2] - 1720.5); b.t("#goto barrel"); t = full(b, 15, lambda s: max(abs(s["pos"][0] - 10.5), abs(s["pos"][2] - 1720.5)) <= 1.8); b.g.do("close"); time.sleep(1.2); far = max(off(r[3]) for r in rows(b, k))
    b.t("#stop"); b.c("fill 0 -60 1711 20 -59 1729 air"); b.check("7.6", c7_6.__doc__, t is not None and far <= 15 if still else None, f"beside it after {sec(t)}, {far:.1f} blocks away at most, the water kept from flowing {still}", "within 15 s, never more than 15")


def c7_7(b):
    "#goto a smoker opens it"
    b.clean(); b.c("setblock 10 -60 1740 smoker", "tp @p 0.5 -60 1740.5", "(3 s)"); b.t("#goto smoker", "(10 s)"); b.g.do("close"); time.sleep(.3); n = b.score("smoker"); b.check("7.7", c7_7.__doc__, n == 1, f"opened {n} times, at {b.pos()}", "1")


def c7_8(b):
    "#home"
    b.clean(); b.t("#wp clear home"); b.c("tp @p 0.5 -60 1760.5", "(3 s)"); b.t("#sethome"); b.c("tp @p 20.5 -60 1760.5", "(1 s)"); b.t("#sethome"); b.c("tp @p 10.5 -60 1770.5", "(1 s)"); b.t("#home", "(15 s)"); p = b.pos()
    b.check("7.8", c7_8.__doc__, tuple(map(math.floor, p)) == (20, -60, 1760), f"at {p}", "at 20 -60 1760")


def c7_9(b):
    "#explorefilter"
    b.mark(); b.t("#explorefilter filter.json", "(1 s)"); r = b.said("Explore filter applied. Inverted: false"); b.check("7.9", c7_9.__doc__, bool(r), str(b.chat()[-1:]), "'Explore filter applied. Inverted: false'")


def c7_10(b):
    "One waypoint twice"
    b.clean(); b.t("#wp clear user", "#wp save user base 10 -60 600", "(3 s)", "#wp save user base 10 -60 600", "(0.5 s)"); word = r"USER base @ (.+)"; saved = [re.search(word, l)[1] for l in b.said("Waypoint added: " + word)]; b.mark(); b.t("#wp list user", "(0.5 s)"); there = [re.search(word, l)[1] for l in b.said(word)]; b.mark(); b.t("#wp info base", "(0.5 s)"); base = b.chat()[1:4]; b.mark(); b.t("#wp info user", "(0.5 s)"); one = bool(b.said(word)) and not b.said("Multiple waypoints")
    # "base" is the other name of the tag home (IWaypoint.Tag), so the list's #wp info base shows the homes of 7.8. The one that was saved here is the only one of the tag user
    b.check("7.10", c7_10.__doc__, len(saved) == 2 and there == saved[1:] and saved[0] != saved[1] and one, f"saved at {saved}, in the list {there}, #wp info user finds one {one}, and #wp info base, which means the homes: {base}", "one entry, with the time of the second")


def c7_11(b):
    "#wp restore with a negative number"
    b.mark(); b.t("#wp restore -1", "(0.5 s)"); b.check("7.11", c7_11.__doc__, bool(b.said("Restored 0 waypoints")), str(b.chat()[-1:]), "'Restored 0 waypoints'")


def c7_12(b):
    "Suggestions for #follow entity"
    pic, seen = False, []
    for n in range(1, 6):
        # the lab can't read the list on the screen, but Tab puts its entries into the line one after the other, and Enter shows what stands there
        b.mark(); b.g.do("open"); time.sleep(.3)
        for c in "#follow entity zomb": b.g.do("type " + c if c != " " else "type"); time.sleep(.05)
        if n == 1: pic = shot(b, "7.12")
        for _ in range(n): b.g.do("press 258")
        b.g.do("press 257"); time.sleep(.5); seen += [m[1] for l in b.chat() if (m := re.search(r"> follow entity (\S+)", l))]; b.t("#stop")
        if seen[-1:] in (["minecraft:zombie"], ["zomb"], []): break
    b.check("7.12", c7_12.__doc__, "minecraft:zombie" in seen, f"Tab gives {seen}", "minecraft:zombie is suggested", [f"picture 7.12.png {pic}"])


CHECKS = [(f"9.{n}", globals()[f"c9_{str(n).lower()}"]) for n in (10, 1, 2, 3, 4, 5, 6, 7, 8, 9, "AJ")] + [(f"8.{n}", globals()[f"c8_{n}"]) for n in (1, 2, 3)] + [(f"7.{n}", globals()[f"c7_{n}"]) for n in range(1, 13)]


def run(lab, more):
    a = argparse.ArgumentParser(); a.add_argument("only", nargs="?", default=""); a.add_argument("--build", default="new"); a = a.parse_args(more); todo = pick(CHECKS, a.only)
    b = Batch(lab, a.build); b.auto, b.begun, b.single, b.B, b.ready93, b.flat, b.r45 = [], False, False, None, False, None, None
    play(b, [c for c in todo if c[0][0] == "9"]); rest = [c for c in todo if c[0][0] != "9"]
    if rest and (b.begun or b.B): home(b)
    play(b, [c for c in rest if c[0][0] == "8"]); seven = [c for c in rest if c[0][0] == "7"]
    if seven: b.c("forceload add 0 1690 111 1780", "(5 s)"); play(b, seven); b.clean("#wp clear home", "#wp clear user"); b.c("forceload remove all")
