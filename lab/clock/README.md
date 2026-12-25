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
| `pace`, `core`: on foot, one game | `LAB_FASTER=10` | about 5 times | yes, 60 of 60 jobs right and the times within 3% |
| `flights`: elytra in the Nether | `LAB_FASTER=4` | about 1.2 times | yes, 10 of 10 landed unhurt |
| `bots`: four games at once | nothing | | the computer is busy with them already |

Nothing else may run beside it that needs the computer: it stays right, but gets slower. The last run before a merge stays at normal speed on GitHub's machines, where this isn't wired up.

**A pass counts, a miss gets flown again at normal speed.** Two of about 55 falls with a water bucket went wrong at 5 times (the water was still running off when he looked for his way), none of 31 at normal speed. That's too few to blame the clock, or to clear it.
