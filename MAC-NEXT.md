# A night of Minecraft flights on the Mac

Commit to fly: 876d2546c2ee1b3f7a65a69bbdf4bbae4facf528

You are a Claude Code session in the baritone folder on a Mac. This folder holds a fork of Baritone, a program that walks, builds and flies by itself in Minecraft. A lab in the cloud has flown this build already. Three things only a fast real computer can judge, and they come first:

1. **Bots.** Four real games with the newest controller: building, farming and fishing together, sharing chests, flying in a group.
2. **Walls.** Whether Nether flights still brush a wall when the computer runs smoothly.
3. **Slow.** The game held at 10 frames a second: take-offs over mountains, and the long ways.

After them come repeats and more checks, about 12 hours in all. You set it up (about 45 minutes, somebody is there), then one program flies the whole list by itself.

## 0. What needs a person: all of it now, nothing later

- **Permission questions of Claude Code.** Setting up asks for: cloning, Gradle and Cargo builds, about 500 MB of Minecraft's own files from Mojang and Fabric, **starting the local server and the four games**, and starting `night.py`. The server and the games were blocked twice on this Mac until somebody pressed Allow. Do steps 1 to 4 while the person is there.
- **Minecraft's EULA.** The lab writes `eula=true` for its own private test server. The owner said yes to that for local test servers before. If your rules want it again, ask now.
- **The Mac.** Plugged in, lid open, logged in, not locked, "Later" for updates. Brightness may go right down. Nothing here needs Screen Recording or Accessibility, a password or a sign-in: the games take their own pictures.
- **Hands off** for about 12 minutes in step 3, and from step 4 on.

If a question is refused, stop there, say which step, and look for no way round it.

## Rules, for the whole night

- A private server on this Mac only, reached at 127.0.0.1, with offline test names. Never a public server, never the person's own accounts, or their own worlds and settings: the games have a folder of their own.
- Nothing that hunts, hits, intercepts or tracks players. No combat branches. No escort or interception tests between bots. So fly only the lines that stand in `night.py`, never the lab's parts `bots`, `soar`, `moves`, `skills` or `alive`. ("Runner" is only the name of one bot here.)
- Nothing is pushed, merged, posted or installed beyond what the earlier runs on this Mac already used. A tool is missing? Say so in step 1, don't install it by yourself.
- No change to files outside the test folder `eval-evidence/verify/mac-next`. (Gradle and Cargo fill their usual caches in the home folder, as before.) Nothing is deleted that this run didn't make.
- It stops cleanly when the disk has less than 20 GB free, when the Mac runs on its battery, or when somebody uses the Mac. `night.py` looks every 5 seconds (free disk, `pmset -g batt`, and macOS's own count of seconds since the last key or mouse move, `HIDIdleTime` in `ioreg -c IOHIDSystem`). About 20 seconds of use end the run and close its games. It goes on once nobody has touched the Mac for 30 minutes, with that run from its start.
- Everything goes into ONE file as it happens: `eval-evidence/verify/mac-next/RESULTS.md`. Its first line has the date, the commit and the machine. At the end a summary of at most 40 lines stands at the top.

## 1. Look first (5 minutes)

Run from the baritone folder:

```bash
mkdir -p eval-evidence/verify/mac-next && cd eval-evidence/verify/mac-next && pwd
df -g . | tail -1; pmset -g batt | head -1; sw_vers -productVersion; sysctl -n machdep.cpu.brand_string hw.ncpu hw.memsize
/usr/libexec/java_home -v 21; for p in python3.13 python3.12 python3.11 python3; do command -v $p && $p --version; done
cargo +1.95 --version || cargo --version; git --version
lsof -nP -iTCP -sTCP:LISTEN | grep -E ':(25565|25575|25665|4747|480[0-9]) '
ioreg -c IOHIDSystem | grep -m1 HIDIdleTime; ls ..
```

Go on when you see: 30 GB or more free; "AC Power"; a Java 21 folder; a Python 3.11 or newer; Cargo 1.95 or newer; nothing on those ports; a line with `HIDIdleTime`. If something listens on a port, name it to the person. Don't end a program that you didn't start. `ls ..` shows what the earlier runs left: leave it alone.

This list has to lie in that new folder as `MAC-NEXT.md` (it's there already if you fetched it that way). All later commands run **in that folder**. Then:

```bash
cat > env.sh <<'X'
export JAVA_HOME=$(/usr/libexec/java_home -v 21) PATH="$(/usr/libexec/java_home -v 21)/bin:$PATH" SSL_CERT_FILE=/etc/ssl/cert.pem
for p in python3.13 python3.12 python3.11 python3; do command -v $p >/dev/null && export PY=$(command -v $p) && break; done
X
for f in macfit.py night.py; do awk -v s='```python '$f '$0==s{p=1;next} /^```$/{p=0} p' MAC-NEXT.md > $f; done
shasum -a 256 macfit.py night.py
```

It has to say `0d7dbd0f4594427f…` for macfit.py and `c4771dba217e54ec…` for night.py. If not, the list was changed while it was copied: copy the file itself, not its text.

## 2. Build (20 to 30 minutes)

Everything comes from the public fork `github.com/0mattias/baritone`, at fixed commits:

| Folder | What | Commit |
|---|---|---|
| `src` | the build under test | the commit above (branch `1.21.4`) |
| `labsrc` | the flight lab: server, games, checks | `60c4c410f8d5aeda46a816ed7febd9d4798a6c6a` |
| `control` | the newest controller, without its window | `97ac805a15be6c047120a7875c83d033818c7d18` |

The lab's own `controller.txt` names an older controller. Don't use that one.

```bash
. ./env.sh; set -e
C=$(sed -n 's/^Commit to fly: *//p' MAC-NEXT.md | tr -d '\140 '); echo "$C"
git clone -q https://github.com/0mattias/baritone src
git -C src cat-file -e "$C^{commit}"; git -C src merge-base --is-ancestor "$C" origin/1.21.4 && echo "on 1.21.4"
cp -R src labsrc; cp -R src control
git -C src checkout -q --detach "$C"; cp -R src modsrc
git -C labsrc checkout -q --detach 60c4c410f8d5aeda46a816ed7febd9d4798a6c6a
git -C control checkout -q --detach 97ac805a15be6c047120a7875c83d033818c7d18
cp -R labsrc/lab lab; $PY macfit.py lab; mkdir -p jars
```

See "on 1.21.4" and "the lab fits a Mac now". If the commit isn't a whole hash or isn't there, stop and tell the person. `macfit.py` changes only the copy `lab`: Mac libraries, `-XstartOnFirstThread`, drawing on, 60 frames, four smaller windows side by side, pictures at each miss and each loss of health. The build under test stays as it is.

```bash
. ./env.sh; set -e
G="./gradlew :fabric:build -x test -Pavailable_loaders=fabric -Pmod_version=1.0.0"
(cd src && chmod +x gradlew && $G > ../build-new.log 2>&1); cp src/dist/baritone-unoptimized-fabric-1.0.0.jar jars/new.jar
$PY lab/mod.py put modsrc
(cd modsrc && chmod +x gradlew && $G > ../build-mod.log 2>&1 && $PY ../lab/mod.py take dist/baritone-unoptimized-fabric-1.0.0.jar ../jars/labtool.jar)
(cd control && (cargo +1.95 build --release || cargo build --release) > ../build-control.log 2>&1); control/target/release/baritone-control --help | head -5
$PY lab/mc.py setup mc 1.21.4; ls -la jars mc/server.jar mc/launch.json; git -C src status --short | head
```

See two jars (`labtool.jar` is small), the controller's help, `server.jar`, `launch.json`, and nothing from the last command. If only the lab's mod fails to build and the log names `glfwSetWindowPos`, take the three lines of `case "place":` out of `lab/mod/Lab.java` and the line with `place {8` out of `lab/lab.py`, move `modsrc` aside, copy `src` to `modsrc` once more and repeat from `mod.py put`. The windows then lie on top of each other: put them side by side by hand, or live with it. A failed download: the same command once more.

## 3. The gate (10 minutes, hands off)

```bash
. ./env.sh; $PY night.py gate
```

It flies one Nether route with one game, takes one picture, then has four bots build two houses. Before it, take your hands off the Mac. If your tool ends a command after 10 minutes, run it in the background and read `RESULTS.md`.

Go on at `GATE passed`. Then look at `out/gate-picture-1/*.png`: a real picture of the world, not black. While the four games ran, four windows had to be seen.

| It says | What it is |
|---|---|
| middle over 53 ms, or 99% too high | The Mac is busy. Close other programs, once more. Still so with four games: the bots' results count for less, write it down |
| somebody touched it | Once more, hands off. If it says so again though nobody did, the games themselves reset the count. Then ask the person if the Mac is theirs to miss all night. On a yes, change `near >= 4` in `night.py` to `near >= 10**9` and write into `RESULTS.md` that this night can't tell when the Mac is used |
| four bots didn't build both houses | Once more. Missed again: that is a finding, go on |
| a game or the server didn't start | The lab doesn't fit this Mac yet. Read `out/…/run.log` and `out/…/*.log`, mend the copy in `lab`, never in `src` |

**45 minutes and still no gate?** Go to "If the lab doesn't run".

## 4. Start the night

Tell the person: "From here on nothing needs you." Then:

```bash
. ./env.sh; $PY night.py night; sleep 240; tail -5 RESULTS.md; cat night.log | tail -3
```

It runs apart from this session and keeps the Mac awake (`caffeinate`). It begins when nobody has touched the Mac for 2 minutes. Check that a first run has begun. If nothing has, or your session isn't allowed to leave a program running, give the person that same line for a Terminal window.

- Stop it: `$PY night.py stop`. It closes its games within two minutes and writes the summary.
- After a stop, a crash or a restart of the Mac: the same `night` line. It goes on where it was, up to 12 hours after the first start.
- If you're awake, look every hour or so: `tail -20 RESULTS.md`. Don't build or fly anything beside it.

## 5. What it flies, and the marks

The marks were set beforehand. Don't move them afterwards. Minutes are from the cloud's logs, where the same checks took the same game time. A miss is flown twice more by itself: wrong in 2 of 3 looks is a real miss, in 1 of 3 it's "unsteady". These extra looks use time too, so the last lines of the table may not be reached. That is all right, they matter least.

### First: the bots (2 h 35)

| Run | What | Mark |
|---|---|---|
| bots-build, 14 min | 5.2 one bot builds a house, 3 times. 5.3 four build it, 5 times. 5.5 stopped in the middle, then the same order again, 5 times | all 226 blocks right, nothing too many, no ground dug, within 5 min; 3 of 3, 5 of 5, 5 of 5. Four take at most half of one's time ("5.3 time"). The cloud: 34 s against 68 |
| bots-chests, 12 | 5.9 all materials in two chests, 8 times | 7 of 8. Known: one cobblestone short in about 1 of 20. Anything else that's wrong is a miss |
| bots-farm, 41 | 5.10 four on a wheat field, 5.11 four at a pond, each twice 10 min | 600 wheat or more, at most 5 soil turned to dirt, nothing ripe for 2 min; 60 catches or more |
| bots-pairs, 15 | two houses one and two blocks apart, 6 pairs | 6 of 6, the first stands as it did |
| bots-stop, 18 | 4.2 a worn elytra, 4.4 stop on the way over mountains and water | 2 of 2; 20 of 20 on dry ground within 2 min, 5 health lost at most |
| bots-far, 28 | 4.3 four bots, 3,000 blocks over mountains, there and back, 5 rounds | 37 of 40 ways within 5 min, nobody dies |
| bots-nether, 25 | 4.5 the Nether, 1,000 blocks. 4.6 stop on the way there | 17 of 20 and 20 of 20, nobody burns or dies |
| all of them | 5.15: nobody takes the others for a server that refuses | never |

An older controller on this Mac had 5.2 at 1 of 3 (133 s), 5.3 at 1 of 5 (77 s), 5.9 at 0 of 3. That is what this replaces.

### Second: walls in the Nether (2 h)

Runs `H1-01` to `H1-30`: route H1 (from 207 65 953 to -812 688) in a new world with a new game each, two flights. The first flight meets land that is still being made. In the cloud 29 of 150 first flights were hurt, second ones 1 of 17.

- **First flights:** hurt in 2 or fewer of 30: it was the cloud's slowness. 6 or more: real on fast computers too. 3 to 5: not settled, 30 more on another night.
- **All 60:** nobody dies, 58 or more land.
- Each `HIT` line says where, how much, and how many ticks after the last rocket. Write down whether they gather at one place (x 214, z 932 is where it was seen first) or within 20 ticks after a rocket.

### Third: held at 10 frames a second (50 min)

| Run | What | Mark |
|---|---|---|
| slow-stop, 13 | 4.4 take off over mountains, stop on the way | 20 of 20 down alive, 5 health lost at most |
| slow-far, 17 | 4.3 the long ways, 3 rounds | 23 of 24 ways within 5 min, nobody dies |
| slow-far-2, 17 | the same from another place | the same |

It counts only if it was slow: the `SPEED` lines of these runs must show "99% under" 90 ms or more. The cloud passed 24 of 24 and 20 of 20 without drawing; here the game draws.

### Then, until the time is up (about 6 h 45)

| Run | What | Mark, or what it's for |
|---|---|---|
| routes-1, -2, 40 each | all 36 Nether routes, one flight each | each time 35 of 36 land, nobody dies, at most 2 hurt besides H1. A route that goes wrong is flown twice more |
| level, 40 | mining at a level, 4 places over ground, 4 in the Nether | Nether 4 of 4. From the surface ("over") it often misses in the cloud too: no mark, only write it down |
| level-fast, 5 | 10.12 level in the Nether, 10.27 the server hangs in flight, 10.29 a second Nether | y 10 to 20 both times; 9 rockets or fewer; "within bounds". 10.29b is a picture: the red path stays under the bedrock |
| twice-1 to -3, 6 | 4.11 two `#elytra` in one take-off, 3 times 20 | open fault, 1 of 20 stays down. 59 of 60 or better |
| worn, 4 | 1.12 walking in a worn elytra, 3 times 10 | open fault, 9 of 10. 29 of 30 |
| pier, 13 | a pier of planks in a pond | open fault, 0 of 3 so far. Any that works is news |
| tunnel, 15 | `#tunnel` through rock beside lava | open fault, stops in 2 of 4. Nobody dies |
| H1-far, 12 runs, 36 | H1 in new worlds with 20 chunks instead of 12 | compare "hurt" with the 30 above |
| H9, 22 | route H9, 15 times, a new game each | once it stayed silent after `#elytra`. 15 of 15 take off |
| cave, 9 | a closed cave, 20 times | 19 of 20 on the ground alive, nobody dies |
| world-1 to -6, 17 each | random real worlds nobody has seen, 10 trips each: walk, down, up, mine, trees, build, farm, fly, Nether | at most 6 of 60 trips with trouble, no CRASH, none DIED |
| bots-again, 9 | 5.3, 12 times | 12 of 12 |
| bots-more, 42 | 5.4 the cottage, 5.6 the controller is ended and started again, 5.7 one bot is killed by a command, 5.8 a player types `#goto` or `#stop`, 5.12 two build, one farms, one fishes | 118 of 121 right; the others finish; 5.12 2 of 2 |
| ways-more, 20 | 4.8 hardly any fireworks, 4.9 a goal straight above, 4.12 log off at the goal, B1 a server slow for minutes, B2 four hold side by side | all of them |
| after that | more new worlds for H1, more random worlds, more 5.9 | the same marks |

## 6. A fault of the test, or of the build?

Of the **test**, so it doesn't count:
- "can not say", "the lab's own script broke", "SET-UP WRONG", "didn't get in", "the server didn't start", a run that `broke` with no result. `night.py` flies those once more. (Three always say "can not say": `world …`, 10.29b and "needs eyes".)
- a run marked `used`, `slept` or `too long`. "Too long" twice for the same run is worth a look: the bot may hang.
- a miss in a run whose `SPEED` was bad: middle over 53 ms, or 99% over 150 ms (the slow runs aside). Look at the longest gap just before the miss in the trace.
- wrong scenery: the picture or `trace.txt` shows that a block, a tool or the bot wasn't where the check wants it.

Of the **build**: the scene was right, the ticks were smooth, and it went wrong in 2 of 3 looks. A death, a crash or a lost tool counts the first time.

Everything of a run lies in `out/NAME-N/`: `run.log`; `miss-….png` and `hurt-….png` with the game's name in front; `trace.txt` with every command typed; the games' and the server's logs; and one `*.rec.gz` for each game with chat (`C tick text`) and every tick (`T tick time gap-in-µs x y z vx vy vz yaw pitch health food air flags rockets wing burning dimension`). Look with `gunzip -c FILE | less`. Keep them all.

## 7. In the morning

`night.py` has put its own summary at the top of `RESULTS.md`. Make it better, still at most 40 lines, between the two marks `<!-- summary -->` and `<!-- end of summary -->`:

1. For each of the three questions one line: the answer, the count, against the mark.
2. Each real miss: check, count, what was seen, file. Open its pictures and its trace first, and use section 6.
3. What was unsteady, what wasn't flown and why, whether the ticks were smooth.

Change nothing below the summary. Mend nothing in the build, push nothing. Tell the person that `RESULTS.md` is ready, and leave the folder as it is. Another night: move `done.json` aside first.

## If the lab doesn't run

Then use this Mac's own program from the earlier nights, in `eval-evidence/verify/`: read its scripts and its last results first, and write down which script does what. Build the commit above into a new tree there, as its `src-…` trees were built. Fly in this order, by the test lists in `src`:

1. `swarm/FIFTH-TEST.md` (checks 4.x and 5.x, the controller is `control/target/release/baritone-control`), with the marks from section 5.
2. Route H1, first flight in a new world, 30 times.
3. 4.4 and 4.3 with the frame limit at 10.
4. All 36 routes, over and over.

The rules, the marks and `RESULTS.md` stay the same. Leave out everything in those lists where bots chase, escort, meet in the air or fight. Start the whole night with one command while the person is there, under `caffeinate -dims`, and let it stop for the same three reasons.

## The two scripts

```python macfit.py
"""macfit.py LAB: fits a fresh copy of the flight lab to a Mac. Once only. It stops if a line that it wants to change isn't there"""
import pathlib, sys
lab = pathlib.Path(sys.argv[1])


def swap(name, *pairs):
    f = lab / name; t = f.read_text()
    for old, new in pairs:
        assert t.count(old) == 1, f"{name}: found {t.count(old)} times, not once: {old!r}"
        t = t.replace(old, new)
    f.write_text(t)


swap("mc.py", ('r["os"].get("name") == "linux"', 'r["os"].get("name") == "osx"'))
swap("lab.py",
     ('cmd = ["java", "-Xms512M"', 'cmd = ["java", "-XstartOnFirstThread", "-Xms512M"'),
     ('"maxFps": "120"', '"maxFps": "60"'),
     ('"--width", "854", "--height", "480"', '"--width", "740", "--height", "420"'),
     ("jvm=(), render=False):", "jvm=(), render=True):"),  # on the Mac everything is drawn
     ("    def do(self, line):\n", '    def do(self, line):\n        if line == "render off": return "ok"\n'),
     ("        time.sleep(3)  # the red loading", '        i = self.port - 4800; self.do(f"place {8 + 750 * (i % 2)} {40 + 460 * (i // 2 % 2)}")  # four windows side by side\n        time.sleep(3)  # the red loading'),
     ('        return {"tick": int(w[1])', '        self.look(n[8], w[1])\n        return {"tick": int(w[1])'),
     ("    def dump(self, x1", '''    def look(self, hp, tick):
        """A picture when he has lost health since the last look, 20 at most"""
        was, self.hp = getattr(self, "hp", hp), hp
        if hp < was - 0.4 and getattr(self, "shots", 0) < 20: self.shots = getattr(self, "shots", 0) + 1; self.do(f"shot hurt-tick{tick}-health{hp:.0f}.png")

    def dump(self, x1'''),
     ("        self.results.append(r)\n", '''        self.results.append(r)
        for g in self.games if ok is not True else []:
            if g.p and g.p.poll() is None:
                try: g.do("shot miss-" + re.sub(r"\\W+", "_", str(check)) + ".png")
                except Exception: pass
'''),
     ("        for s in self.servers: s.stop()\n        self.speed()", '''        for s in self.servers: s.stop()
        for f in self.work.glob("game-*/screenshots/*.png"): shutil.copy(f, self.out / f"{f.parent.parent.name}-{f.name}")
        self.speed()'''))
swap("mod/Lab.java", ('            case "quit":\n', '''            case "place":
                org.lwjgl.glfw.GLFW.glfwSetWindowPos(mc.getWindow().getWindow(), Integer.parseInt(a[0]), Integer.parseInt(a[1]));
                return "ok";
            case "quit":
'''))
print("the lab fits a Mac now")
```

```python night.py
"""night.py gate | night | stop: flies the plan by itself. Everything it finds is added to RESULTS.md at once. Run it again and it goes on where it was"""
import collections, gzip, json, os, pathlib, platform, re, shutil, signal, subprocess, sys, time
H = pathlib.Path(__file__).resolve().parent; os.chdir(H)
BOOK, DONE, STOP, HOURS = H / "RESULTS.md", H / "done.json", H / "STOP", float(os.environ.get("HOURS", "12"))
IDLE, AGAIN = 120, 1800  # quiet seconds before the first run, and after somebody used the Mac

# name, what to fly, minutes it takes (it's stopped after 2.5 times as long), how a miss is flown again: {c} is the check
PLAN = [
    ("bots-build", "together 5.2 5.3 5.5", 14, "together {c}"),
    ("bots-chests", "together 5.9 --rounds 8", 12, "together {c} --rounds 8"),
    ("bots-farm", "together 5.10 5.11", 41, "together {c}"),
    ("bots-pairs", "together 5.pairs", 15, "together {c}"),
    ("bots-stop", "ways 4.2 4.4 --fps 60", 18, "ways {c} --fps 60"),
    ("bots-far", "ways 4.3 --fps 60", 28, "ways {c} --fps 60 --rounds 3"),
    ("bots-nether", "ways 4.5 4.6 --fps 60", 25, "ways {c} --fps 60"),
    *[(f"H1-{i:02}", "flights routes --only H1 --n 2", 4, None) for i in range(1, 31)],
    ("slow-stop", "ways 4.4 --fps 10", 13, "ways {c} --fps 10"),
    ("slow-far", "ways 4.3 --fps 10 --rounds 3", 17, "ways {c} --fps 10 --rounds 3"),
    ("slow-far-2", "ways 4.3 --fps 10 --rounds 3 --place 2", 17, "ways {c} --fps 10 --rounds 3 --place 2"),
    *[(f"routes-{i}", "flights routes", 40, "flights routes --only {c}") for i in (1, 2)],
    ("level", "level --n 4", 40, "level --n 2"),
    ("level-fast", "batch10 10.12,10.27,10.29", 5, "batch10 {c}"),
    *[(f"twice-{i}", "batch34 4.11", 2, None) for i in (1, 2, 3)],
    ("worn", "core 1.12 --times 3", 4, None),
    ("pier", "second_look a2", 13, None),
    ("tunnel", "second_look_hazards tunnel", 15, None),
    *[(f"H1-far-{i:02}", "flights routes --only H1 --n 1 --view 20", 3, None) for i in range(1, 13)],
    ("H9", "flights routes --only H9 --n 15 --fresh", 22, None),
    ("cave", "circling 4", 9, "circling {c}"),
    *[(f"world-{i}", f"worlds {7700000 + i}", 17, None) for i in range(1, 7)],
    ("bots-again", "together 5.3 --rounds 12", 9, "together {c}"),
    ("bots-more", "together 5.4 5.6 5.7 5.8 5.12", 42, "together {c}"),
    ("ways-more", "ways 4.8 4.9 4.12 B1 B2 --fps 60", 20, "ways {c} --fps 60"),
]
# when all that is done and there is time left: over and over, with a new number
MORE = [("H1-more", "flights routes --only H1 --n 2", 4, None), ("H1-more", "flights routes --only H1 --n 2", 4, None), ("world-more", "worlds {seed}", 17, None), ("bots-chests-more", "together 5.9 --rounds 8", 12, None)]
GATE = [("gate-one", "flights routes --only H12 --n 1", 4, None), ("gate-picture", "batch10 10.29", 3, None), ("gate-four", "together 5.3 --rounds 2", 5, None)]


def sh(*c):
    try: return subprocess.run(c, capture_output=True, text=True, timeout=20).stdout
    except Exception: return ""


def idle():
    """Seconds since somebody touched the keyboard, the mouse or the trackpad"""
    m = re.search(r'"HIDIdleTime" = (\d+)', sh("ioreg", "-c", "IOHIDSystem")); return int(m[1]) / 1e9 if m else None


def book(s):
    with open(BOOK, "a", encoding="utf-8") as f: f.write(s + "\n")
    print(s, flush=True)


def head():
    if BOOK.exists(): return
    commit = sh("git", "-C", "src", "rev-parse", "HEAD").strip(); lab = sh("git", "-C", "labsrc", "rev-parse", "HEAD").strip(); ctl = sh("git", "-C", "control", "rev-parse", "HEAD").strip()
    book(f"# {time.strftime('%Y-%m-%d %H:%M')}, commit {commit}, machine {sh('sysctl', '-n', 'machdep.cpu.brand_string').strip()}, {os.cpu_count()} cores, {int(sh('sysctl', '-n', 'hw.memsize') or 0) >> 30} GB, macOS {platform.mac_ver()[0]}\n\nController {ctl}, lab {lab}. One line for each thing seen, in the order it was flown.\n")


def why_stop():
    if STOP.exists(): return "somebody asked for it (the file STOP)"
    free = shutil.disk_usage(H).free / 1e9
    if free < 20: return f"only {free:.0f} GB free on the disk"
    if "AC Power" not in sh("pmset", "-g", "batt"): return "the Mac runs on its battery"


def nap(quiet):
    """Waits until nobody has touched the Mac for so long. A reason to stop ends it too"""
    said = False
    while (idle() or 0) < quiet:
        if why_stop() or time.time() > END: return
        if not said: said = True; book(f"- {time.strftime('%H:%M')} waiting until nobody has touched the Mac for {quiet // 60} minutes")
        time.sleep(10)


def end(p):
    """The run closes its own server and games when it's asked to. If it can't, all that it started goes, and nothing else"""
    p.send_signal(signal.SIGTERM)
    try: p.wait(120)
    except subprocess.TimeoutExpired: pass
    try: os.killpg(p.pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError): pass
    p.wait()


def hits(rec):
    """Every loss of health in a flight: where, how much, how long after the last rocket"""
    r, was, last, rockets = [], None, None, None
    for l in open(rec, encoding="utf-8", errors="replace"):
        w = l.split()
        if not w or w[0] != "T" or len(w) < 19: continue
        t, hp, n = int(w[1]), float(w[12]), int(w[16])
        if rockets is not None and n < rockets: last = t
        if was is not None and hp < was - .2: r.append(f"HIT {rec.stem} tick {t} at {float(w[4]):.0f} {float(w[5]):.0f} {float(w[6]):.0f}: {was - hp:.1f} lost, " + (f"{t - last} ticks after a rocket" if last else "no rocket yet"))
        was, rockets = hp, n
    return r


def fly(name, what, minutes, watch=True):
    """One run. 'done', or why not"""
    n = 1
    while (H / "out" / f"{name}-{n}").exists(): n += 1
    out, work = H / "out" / f"{name}-{n}", H / "work" / f"{name}-{n}"; out.mkdir(parents=True)
    part, *more = what.split(); book(f"\n## {time.strftime('%H:%M')} {name}: {what} (out/{out.name})")
    c = [sys.executable, "-u", "lab/run.py", part, "--new", "jars/new.jar", "--src", "src", "--mc", "mc", "--mod", "jars/labtool.jar", "--control", "control/target/release/baritone-control", "--out", str(out), "--work", str(work), *more]
    t0 = last = time.time(); log = open(out / "run.log", "w+", encoding="utf-8", errors="replace"); p = subprocess.Popen(c, stdout=log, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, start_new_session=True); said = "done"; near = 0; seen = 0

    def lines(whole=False):
        nonlocal seen
        text = (out / "run.log").read_text(encoding="utf-8", errors="replace"); cut = len(text) if whole else text.rfind("\n") + 1; new, seen = text[seen:cut], cut
        for l in new.split("\n"):
            m = re.search(r"((RESULT|FLIGHT|TRIP|STORY|SPEED|===) .*|.*the lab's own script broke.*|.*(Traceback|RuntimeError|AssertionError).*)", l)
            if m or re.match(r"      \S", l) or "hurt at" in l: book("- " + (m[1] if m else "   " + l.strip())[:700])
    while p.poll() is None:
        time.sleep(5); now = time.time(); lines()
        if now - last > 90: said = "slept"
        elif now - t0 > minutes * 150: said = "too long"
        elif why_stop(): said = "stop"
        elif watch:
            near = near + 1 if (idle() if idle() is not None else 999) < 15 else 0
            if near >= 4: said = "used"
        last = now
        if said != "done": end(p); break
    p.wait(); log.close(); lines(True)
    if said == "done" and p.returncode: said = "broke"
    if part == "flights": [book("- " + h) for r in sorted(out.glob("*.rec")) for h in hits(r)]
    for r in out.glob("*.rec"):
        with open(r, "rb") as a, gzip.open(f"{r}.gz", "wb") as b: shutil.copyfileobj(a, b)
        r.unlink()
    shutil.rmtree(work, ignore_errors=True)  # the run's own worlds and games, nothing else
    book(f"- {time.strftime('%H:%M')} {name}: {said}, {(time.time() - t0) / 60:.0f} minutes"); return said, (out / "run.log").read_text(encoding="utf-8", errors="replace")


def misses(text, part):
    """What to fly again: the checks that missed, or the routes that went wrong"""
    if part == "flights": return sorted({m[1] for m in re.finditer(r"FLIGHT new (\S+) \d+: (\w+) after .*? rockets, ([\d.]+) health lost", text) if m[2] != "LANDED" or float(m[3]) > 0})
    r = []
    for m in re.finditer(r"RESULT (.+?) (pass|MISS|can not say): (.*)", text):
        c = m[1].replace("circling ", ""); broke = "script broke" in m[3] or "didn't get in" in m[3] or "SET-UP WRONG" in m[3]
        if (m[2] == "MISS" or broke) and not c.startswith("over"): r.append({"5.3 time": "5.2 5.3", "5.15": "5.3", "10.29a": "10.29", "10.29b": "10.29"}.get(c, c))
    return list(dict.fromkeys(r))


def whole(name, what, minutes):
    """A run that somebody or a sleep broke off is flown again from its start"""
    for _ in range(5):
        said, text = fly(name, what, minutes)
        if said not in ("used", "slept"): break
        nap(AGAIN)
        if why_stop() or time.time() > END: return "stop", text
    return said, text


def step(name, what, minutes, again):
    """A run, and its misses twice more. False when the night is over"""
    said, text = whole(name, what, minutes)
    if said == "broke" and not re.search("RESULT|FLIGHT|TRIP", text): book(f"- {name}: a fault of the test, not of the build. Once more"); said, text = whole(name + "-again", what, minutes)
    if said == "stop": return False
    for c in misses(text, what.split()[0]) if again else []:
        bad = 1
        for i in (2, 3):
            if time.time() > END: break
            said, t = whole(f"{name}-look{i}", again.format(c=c), minutes)
            if said == "stop": return False
            bad += bool(misses(t, what.split()[0]))
        book(f"- VERDICT {name} {c}: wrong in {bad} of 3 looks, so {'a real miss' if bad > 1 else 'unsteady, seen once'}")
    return True


def summary(reason):
    """At most 40 lines at the top. All that was written stays below"""
    text = BOOK.read_text(encoding="utf-8"); first, body = text.split("\n", 1); body = re.sub(r"\n<!-- summary -->.*?<!-- end of summary -->\n", "", body, flags=re.S)
    got = collections.OrderedDict(); speed = []; kind = ""
    for l in body.split("\n"):
        if l.startswith("## "): kind = l.split()[2].rstrip(":")
        if m := re.match(r"- RESULT (.+?) (pass|MISS|can not say): (.*)", l):
            if not kind.startswith(("H1", "gate", "world")) and "-look" not in kind: got.setdefault((re.sub(r"(-\d+)?(-again)?$", "", kind), m[1]), []).append(m[2])
        if m := re.match(r"- SPEED \S+: \d+ ticks, middle (\d+) ms, 99% under (\d+)", l): speed.append((int(m[1]), int(m[2]), kind))
    h = lambda pre, k: [m for q in re.split(r"\n## ", body) if re.match(rf"\S+ {pre}", q) for m in re.findall(rf"FLIGHT new H1 {k}: (\w+) after .*?, ([\d.]+) health", q)]
    tell = lambda f: f"{len(f)} flown, {sum(a == 'LANDED' for a, _ in f)} landed, {sum(float(b) > 0 for _, b in f)} hurt, {sum(a == 'DIED' for a, _ in f)} died, most lost {max([float(b) for _, b in f] or [0])}"
    trips = [json.loads(m) for m in re.findall(r"- TRIP (\{.*\})$", body, re.M)] if "- TRIP" in body else []; bad = [f"{t['seed']} {t['trip']} {t['trouble']}" for t in trips if t.get("trouble") not in ("fine", "NOT FLOWN")]
    out = [f"Ended {time.strftime('%Y-%m-%d %H:%M')}: {reason}. {len(re.findall('^## ', body, re.M))} runs.", f"H1, first flight in a new world: {tell(h('H1-[0-9m]', 1))}. Second flight: {tell(h('H1-[0-9m]', 2))}.", f"H1 with 20 chunks: {tell(h('H1-far', 1))}.",
           f"Random worlds: {len(trips)} trips, {len(bad)} with trouble: {'; '.join(bad)[:600] or 'none'}."]
    out += [f"{k[0]} {k[1]}: " + ", ".join(f"{v.count(w)} {w}" for w in ("pass", "MISS", "can not say") if w in v) for k, v in got.items() if set(v) != {"pass"}][:18]
    ok = [k[1] for k, v in got.items() if set(v) == {"pass"}]; out += ["Passed each time: " + ", ".join(dict.fromkeys(ok))[:900]] + re.findall(r"^- (VERDICT .*)", body, re.M)[:12]
    if slow := [f"{k} {a}/{b} ms" for a, b, k in speed if (a > 53 or b > 150) and not k.startswith("slow")]: out.append(f"Runs that were not smooth (middle/99% of the ticks): {'; '.join(slow)[:500]}")
    tmp = BOOK.with_suffix(".tmp"); tmp.write_text("\n".join([first, "", "<!-- summary -->", *("- " + x for x in out[:34]), "<!-- end of summary -->", body.lstrip("\n")]), encoding="utf-8"); os.replace(tmp, BOOK)


def night():
    global END
    state = json.loads(DONE.read_text()) if DONE.exists() else {"end": time.time() + HOURS * 3600, "done": []}; END = state["end"]; DONE.write_text(json.dumps(state)); reason = "all the time is used"; nap(IDLE); k = 0

    def todo():
        nonlocal k
        yield from PLAN
        while True: k += 1; n, w, m, a = MORE[k % len(MORE)]; yield f"{n}-{k:03}", w.replace("{seed}", str(7710000 + k)), m, a
    for name, what, minutes, again in todo():
        if name in state["done"]: continue
        if why_stop() or time.time() + minutes * 60 > END:
            if why_stop(): reason = why_stop(); break
            if END - time.time() < 300: break
            if name.startswith("H1-more"): break  # nothing shorter is left
            continue
        if not step(name, what, minutes, again): reason = why_stop() or reason; break
        state["done"].append(name); DONE.write_text(json.dumps(state))
    summary(reason); book(f"\nEnded {time.strftime('%H:%M')}: {reason}")


def gate():
    global END
    END = time.time() + 3600; bad = []
    if idle() is None: bad.append("ioreg doesn't say how long nobody touched the Mac")
    if why_stop(): bad.append(why_stop())
    for name, what, minutes, _ in GATE if not bad else []:
        t0 = time.time(); said, text = fly(name, what, minutes, watch=False); out = max((H / "out").glob(name + "-*"), key=lambda f: f.stat().st_mtime)
        if said != "done": bad.append(f"{name}: {said}, see {out}/run.log")
        for a, b in re.findall(r"ticks, middle (\d+) ms, 99% under (\d+) ms", text):
            if not 45 <= int(a) <= 53 or int(b) > (150 if "four" in name else 100): bad.append(f"{name}: not smooth, middle {a} ms, 99% under {b} ms")
        if (idle() or 0) < time.time() - t0 - 20: bad.append(f"{name}: the Mac says that somebody touched it meanwhile. If nobody did, the games reset that count, and the night would stop itself")
        if "one" in name and "LANDED" not in text: bad.append("the flight didn't land")
        if "four" in name and not re.search(r"RESULT 5\.3 pass", text): bad.append("four bots didn't build both houses")
        if "picture" in name and not any(f.stat().st_size > 20000 for f in out.glob("*.png")): bad.append("the game made no picture, or an empty one")
    book("- GATE " + ("passed" if not bad else "NOT passed: " + "; ".join(bad))); sys.exit(bool(bad))


if __name__ == "__main__":
    word = sys.argv[1] if len(sys.argv) > 1 else ""
    if word == "stop": STOP.write_text("stop\n"); sys.exit("it stops within a minute or two, and closes its games")
    if word not in ("gate", "night", "fly"): sys.exit(__doc__)
    lock = H / "night.pid"
    if lock.exists() and "night.py" in sh("ps", "-o", "command=", "-p", lock.read_text().strip()): sys.exit("it already runs: " + lock.read_text())
    if word == "night":  # goes on by itself when this window or this session ends, and keeps the Mac awake
        p = subprocess.Popen(["caffeinate", "-dims", sys.executable, "-u", __file__, "fly"], stdin=subprocess.DEVNULL, stdout=open(H / "night.log", "a"), stderr=subprocess.STDOUT, start_new_session=True); sys.exit(f"started, see {BOOK.name} and night.log ({p.pid})")
    lock.write_text(str(os.getpid())); STOP.unlink(missing_ok=True); head(); gate() if word == "gate" else night()
```
