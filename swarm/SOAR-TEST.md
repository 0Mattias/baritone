# The soaring test: does climbing and diving catch up in the real game?

With `swarmSoar` on, a bot climbs on fireworks and dives without them on its way to the runner. In the simulator that makes it a fifth
to a third faster than fireworks alone, so it catches up from behind. This tests it in the real game: 115 flights, about 3 hours. The marks
were set before anybody flew it.

The set-up is that of [FIRST-TEST.md](FIRST-TEST.md) and [SECOND-TEST.md](SECOND-TEST.md): local server only, view distance 20, four normal
windows, unbreakable elytras, `#set swarmSightDelay 0`, `--home` for late players. All four games and `swarm-run` need the branch
`claude/swarm-soar`.
Refill after every part. A flight can end 4,000 blocks from the start, so most of the time goes into flying back.

| | World | Bots start | Runner | `swarmSoar` | Flights | Pass |
| --- | --- | --- | --- | --- | --- | --- |
| A | flat | in place | `rule` | off | 10 | 8 touched |
| B | flat | 150 blocks behind | `rule`, sees 320 | off | 5 | None. At most 1 touched shows what is wrong today |
| C | flat | 150 blocks behind | `rule`, sees 320 | **on** | 15 | 10 touched, and nobody dies |
| D | flat | from a camp | `rule`, sees 320 | on | 15 | 9 touched, and nobody dies |
| E | flat | in place | `rule` | on | 10 | 8 touched, and nobody dies |
| F | mountains, three places | 150 blocks behind | `rule`, sees 320 | on | 3 x 20 | No bot dies in 60, the bots hit at most 3 walls, and 30 touched |

**Stop** at the first death in C, D, E or F, and keep the recording. If B touches more than 1, go on: then the simulator is wrong about
today's bots, and C shows less.

**Whose walls?** `swarm-run` counts the bots at the end, and the runner on a line of its own. The runner only has to be hard to catch: what it flies into says nothing about
the bots.

**No mark, only to know:** ten more flights like C with `--style swoop`, a runner that climbs and dives itself. In the simulator it gets
away more often than not.

**Look at the speed too.** In the files of C, take the fastest second of any bot, measured over the ground without its height. It should be over 2.2 blocks a tick in at least 12
of the 15 flights. Fireworks alone never make more than 1.7. If touches fail but this passes, the last 35 blocks are the problem.

**The setting.** In the three bots' games, before `swarmPlanner`, because it's read when a bot joins:

```
#set swarmSoar true
#reset swarmPlanner
#set swarmPlanner 127.0.0.1:4747
```

**The commands.** `G` is the ground of the flat world. In F, `--floor`, `--origin` and `--home` are those of stage B in SECOND-TEST.

```
A, E  cargo run --release -p swarm-run -- Runner --start ring --flights 10 --home X,G,Z --out flights-soar-a
B     cargo run --release -p swarm-run -- Runner --start behind --flights 5 --sight 320 --roof 320 --seconds 90 --home X,G,Z --out flights-soar-b
C     cargo run --release -p swarm-run -- Runner --start behind --flights 15 --sight 320 --roof 320 --seconds 90 --home X,G,Z --out flights-soar-c
D     cargo run --release -p swarm-run -- Runner --start camp --flights 15 --sight 320 --roof 320 --seconds 90 --home X,G,Z --out flights-soar-d
F     cargo run --release -p swarm-run -- Runner --start behind --flights 20 --sight 320 --roof 320 --seconds 90 --origin X,Y,Z --floor F --home X,G,Z --out flights-soar-f1
```

**What passing means.** With the setting on, bots fly differently, so the 60 mountain flights of SECOND-TEST count only for bots with it off.
F is the new 60. With no death in 60 the real rate is below 5%, at 95% confidence.

**Not tested here:** worn elytras, the Nether, lag, a server with other plugins, and people. Below 100 points of elytra a bot stops climbing
and diving, because it would wear out on the way down.
