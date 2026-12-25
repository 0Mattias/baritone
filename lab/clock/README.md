# A test on a faster clock

`LAB_FASTER=4` in front of `local.py fly` lets a whole test run up to four times as fast: the server, the games, the bots' controller and the lab's own scripts.

```
LAB_FASTER=4 python3 lab/local.py fly "pace | 1a2b3c... | --n 3"
LAB_TIMER=3 python3 lab/local.py fly "pace | 1a2b3c... | --n 3"            # something else: only the games are fast, as with a player's timer mod
LAB_TIMER=Runner:3 python3 lab/local.py fly "bots | 1a2b3c... | A1"        # only that one
```

**How it works.** `clock.c` is loaded in front of the C library of every program that belongs to the test. They all see one clock, and a second on it takes a quarter of a real one. Minecraft and the build under test stay as they are, and so do the marks and the time limits in the scripts: all of them are in the test's own time.

**Why not `/tick rate`.** It speeds the server up, but a game never ticks more than 20 times a second because of it (`Minecraft.getTickTargetMillis` takes the longer of the two). And whatever counts in milliseconds would still go by the real clock: Baritone's searches, the controller and the scripts.

**What doesn't get faster is the computer.** So each game looks at its own ticks. When one is late or takes long to work out, or when the server is behind, it slows the clock down for everybody at once, and lets it get faster again bit by bit, up to what you asked for. `SPEED` at the end says how fast it was on the whole.

- Starting a server or a game and joining runs on real time, and so does making new land (`flights ... --warm`).
- A search in the background gets as many milliseconds as always, but the computer does less in them. Where a check is about a search that runs out of time, fly it at normal speed.
- The clock can also be slower than the real one, down to a quarter. So more games than a computer can carry still tick evenly: `LAB_FASTER=1`.

**How much it gives**, on one of our computers (Dec 25):

| Test | Ask for | You get | Same results as at normal speed |
|---|---|---|---|
| `pace`: jobs on foot, one game | `LAB_FASTER=10` | about 5 times | yes, 60 of 60 right and the times within 3% |
| `core` | `LAB_FASTER=5` | 2.5 times | all but two, see below |
| `flights`: elytra in the Nether | `LAB_FASTER=4` | about 1.2 times | yes, 10 of 10 landed unhurt |
| `bots`: four games at once | nothing | | the computer is busy with them already |

**One command for it, for the parts on foot:** `python3 lab/local.py quick "core | 1a2b3c... | 1.3,1.12"`. What doesn't pass flies once more at normal speed by itself. All of core, batch34, batch56, batch789, batch10, gaps, build and skills on 4fcb1e154, Dec 25: 4 hours 10 minutes of test in 1 hour 54, with two or three of them side by side most of the time. One alone gets about 3 times as fast. After the second try only F5, F11, F13 and 4.3 were open, all known at normal speed. What passed wasn't flown again at normal speed. Missed on the fast clock only: 1.2, 1.5, 3.23, 9.5 and one of three portals in the skills.

**A pass counts, a miss gets flown again at normal speed.** A few things hang on a single tick of the server or on how long the computer takes to load land, and those can miss on a faster clock:

- **1.2, the water bucket while the player looks around:** misses 7 of 39 falls at 5 times, 0 of 33 at normal speed. The water spreads one tick before he picks it up again, he finds no way through it and gives up. Fly it at normal speed.
- **1.12, the worn elytra:** its first run began before the land was there. The others were right.

The last run before a merge stays at normal speed on GitHub's machines, where this isn't wired up.
