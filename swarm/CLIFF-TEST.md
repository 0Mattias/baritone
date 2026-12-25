# The cliff test: landing beside rock that is higher than the bot

**This is for the first version of the fix, `7eba4ef7`, which isn't to be merged.** It lands beside cliffs but not always on hillsides and low
cliffs. [HILLSIDE-TEST.md](HILLSIDE-TEST.md) tests the version after it. What this one shows about the real game still counts.

[THIRD-TEST.md](THIRD-TEST.md) landed on open land. A second check of the code on December 24 found that the inside of a cliff counted as
dry ground. A bot with no fireworks went for it, slid down the wall and burned, although there was a shore it could have reached. In the
simulator that was 24 of 24, and none now. This tests the fix in the real game, in about 30 minutes. The marks were set before anybody flew it.

The set-up, `G` and "refill" are those of THIRD-TEST. All four games and `swarm-run` need the new build, but for part 1.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The cliff with the old build (`c11cd653`), no fireworks | 1 round | None. It should show the mistake: Bot1 is the one nearest to the cliff |
| 2 | The cliff with the new build, no fireworks | 4 rounds, 16 landings | 16 of 16 on dry ground. Nobody burns, nobody dies |
| 3 | The same with full fireworks | 2 rounds, 8 landings | 8 of 8 on dry ground, the top of the cliff included |
| 4 | Part 6 of THIRD-TEST, the lake without a cliff | 2 rounds, 8 landings | 8 of 8 on dry ground |
| 5 | Part 8 of THIRD-TEST, on a mountainside | 2 rounds, 8 landings | Nobody dies, and nobody loses more than 5 points of health |
| 6 | The flat check of a new build | 10 flights | 8 touched, nobody dies |

Stop at the first player that lands in lava in parts 2 to 5, and keep its recording. If nobody burns in part 1, say so and go on: then the
real game is kinder than the simulator, and part 2 shows less than it should.

**The cliff.** On the flat world, a lake with a block of stone 65 high along its east side. Keep everybody at x -200 while it is built.

```
/forceload add -110 -150 169 -1
/forceload add -110 0 169 149
/fill -110 G-1 -150 79 G-1 -1 minecraft:lava
/fill -110 G-1 0 79 G-1 149 minecraft:lava
```

Then for each y from G-1 to G+65 these two, so 134 commands. It has to be solid, not a shell:

```
/fill 80 y -150 169 y -1 minecraft:stone
/fill 80 y 0 169 y 149 minecraft:stone
```

**1, 2.** `cargo run --release -p swarm-run -- Runner --start ring --flights 1 --origin -10,G+46,0 --home -200,G,0 --out flights-cliff`

About ten seconds after "gathering", when all four are over the lake and below the top of the cliff, stop `swarm-run` with Ctrl-C, and in the
same moment `/clear @a minecraft:firework_rocket`. Their orders run out two seconds later, and they land by themselves with what height
they have. A round counts when all four were over the lake, nobody had a firework left, and nobody was still being pushed by one. Note where
each one stands, and how high it was at the start. Refill before each round.

**3.** The same without the `/clear`.

**4, 5, 6.** As in THIRD-TEST, after the cliff is gone or somewhere else.

**Not tested here:** a cave in the cliff at the height of the bot, and a canyon with lava all along its floor. Both land safely in the
simulator, the canyon with three fireworks or more. Without any there is nothing dry to reach in it.
