# The slow test: a server that can't keep up

A check of the whole fork on December 24 found that bots gave up when the server was slow. It sets every game's clock back then, and
the bots took that for another server and came down in the middle of a flight. At 14 ticks a second a single bot caught 10 of 100 runners in
the simulator, and `swarm-run` never got a flight done at 8. Now it is 100 of 100, and all of them. This tests that in the real game, with
three smaller fixes, in about 45 minutes. The marks were set before anybody flew it.

Fly [HILLSIDE-TEST.md](HILLSIDE-TEST.md) first. This build has the same landing. The set-up, `G` and "refill" are those of
[THIRD-TEST.md](THIRD-TEST.md). All four games and `swarm-run` need the new build, but for part 1.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | Three stops with the build before (`63e54a62`) | 3 stops | None. `swarm-run` should say "the server's clock went back" each time |
| 2 | The same with the new build | 5 stops | `swarm-run` says nothing about a clock, 5 of 5. No bot is more than 8 blocks lower after a stop, 15 of 15 |
| 3 | Flights with a stop in each | 10 flights | No flight starts over, and nobody dies. Write down how many are touched. That has no mark |
| 4 | Another `swarmSightDelay` without joining again | 2 + 2 flights | "bots' own count of that age" moves by 5, give or take 1 |
| 5 | Landing on magma | 2 rounds, 8 landings | 8 of 8 stand on something else |
| 6 | Parts 6 and 8 of THIRD-TEST, a lake and a mountainside | 2 + 2 rounds, 16 landings | 8 of 8 beside the lake on dry ground. Nobody dies, and nobody loses more than 5 points of health |
| 7 | The flat check of a new build | 10 flights | 8 touched, nobody dies |

**What came of it,** on December 24 at `5bca6cde`: part 1 showed the fault 3 of 3 times, and it never came back with the new build. Part 6 missed
its mark, and part 3 lost 5 of its flights. [LEDGE-TEST.md](LEDGE-TEST.md) says why, and tests those two again.

**A stop.** Only the test server's own process, whose number `pgrep -fl server.jar` or the like shows:

`kill -STOP PID; sleep 3; kill -CONT PID`

The server then says "Can't keep up!" in its log. If it doesn't, the stop didn't count. It says so at most every 15 seconds, so leave 30 seconds
between two stops. Don't use `/tick rate` or `/tick freeze`: the games are told about those and slow down with the server.

**1, 2.** The runner goes into a closed box of obsidian, 3 high, so that it never gets to its place and the three bots circle above theirs for as
long as you want. `cargo run --release -p swarm-run -- Runner --start ring --flights 1 --origin 0,G+44,0`, without `--home`. When the bots circle, `data get
entity Bot1 Pos[1]` for all three in the server's console, a stop, three seconds, and the three heights again.

**3.** As part 7, with a stop when "closing in" shows.

**4.** Join with `#set swarmSightDelay 5` and fly 2 flights. Then `#set swarmSightDelay 0` in every game, with nothing else, and 2 more.

**5.** On the flat world, with everybody away:

```
/fill -30 G-1 -30 30 G-1 30 minecraft:magma_block
```

`--origin 0,G+46,0`. When all four are in the air, stop `swarm-run` with Ctrl-C. A round counts when at least the runner was over the magma.

**6, 7.** As in THIRD-TEST.

**Not tested here:** a player with a newer version of the link used to shut out everybody who came after it. There is no newer version yet, so
only a test of `swarm-run` covers that.
