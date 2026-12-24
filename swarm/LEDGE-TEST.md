# The ledge test: standing still after a landing

[HILLSIDE-TEST.md](HILLSIDE-TEST.md) met every mark at `63e54a62`. [SLOW-TEST.md](SLOW-TEST.md) at `5bca6cde` missed two:

- One bot lost 17 points of health on a mountainside. It touched a ledge, let go while it was still moving, slid off and fell 20 blocks. In the
  logs of both tests 4 of 16 landings on mountains slid off something like that. All builds before this one do it.
- `swarm-run` ended 5 of 10 flights with a stop in them, because a player that the server puts back by 40 blocks or more counted as dead.

Now a bot holds on, sneaking, until it stands, and glides on when it went over an edge after all. It also slows down or turns away before it
runs into a step in the slope, which is what probably cost a bot 12.9 points in an earlier round. In the simulator, on 9,000 landings in rough hills
and mountains, 821 slid down 2 blocks or more before and 13 do now, and 57 cost more than 5 points of health before and none does now.

This tests only what was missed, and that nothing else got worse, in about 30 minutes. The marks were set before anybody flew it. The set-up,
`G` and "refill" are those of [THIRD-TEST.md](THIRD-TEST.md). All four games and `swarm-run` need the new build.

**What came of it,** on December 24 at `29a91b95`: parts 2, 3 and 4 met their marks, and in part 1 nobody slid. One of the 24 landings there cost 8.3 points of
health, so part 1 missed its mark. [BRAKE-TEST.md](BRAKE-TEST.md) says why, and tests it again.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | Landing on a mountainside | 2 rounds on each of the three of SECOND-TEST, 24 landings | Nobody dies, nobody loses more than 5 points of health, and at most 1 of 24 ends up more than 3 blocks below where it first touched the ground |
| 2 | Flights with a stop in each | Until 6 stops count, 12 flights at most | No flight starts over. `swarm-run` says of nobody that they died, unless the server's log says so too, and it doesn't |
| 3 | Landing beside lava, no fireworks | The low cliff once and the hillside twice, 12 landings | 12 of 12 on dry ground, and nobody loses more than 5 points of health |
| 4 | The flat check of a new build | 10 flights | 8 touched, nobody dies |

Stop part 3 at the first player that lands in lava, and keep its recording. The others go on after a miss. Keep the log of every tick for parts 1
and 3: from the first tick on the ground until 3 seconds after.

**1.** Part 8 of THIRD-TEST, with full fireworks. A round counts when all four were in the air when `swarm-run` was stopped. From the logs
write down for each landing the health before and after, the height of the first touch and the height where it stands at last. Every round that
counts is reported, also when it has to be flown again for something else.

**2.** Part 3 of SLOW-TEST. The server says "Can't keep up!" at most every 15 seconds, so leave at least 30 seconds between two stops. When a flight
gets to "closing in" sooner than that, let it go by without a stop. A stop counts when the server's log says so. Write down how
far each stop put everybody back, because only 40 blocks and more is what went wrong before.

**3.** Parts 2 and 5 of HILLSIDE-TEST.

**4.** Part 7 of SLOW-TEST.

**Not tested here:** a ledge too narrow to come to a stop on. There the bot goes over the edge and has to glide on, which takes a fall of about 5
blocks and more than one point left on its elytra. The simulator covers that.
