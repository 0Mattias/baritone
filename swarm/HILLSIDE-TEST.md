# The hillside test: landing beside rock of any shape

The first fix for cliffs (`7eba4ef7`, [CLIFF-TEST.md](CLIFF-TEST.md)) took every slope as high as the bot for a wall. In the simulator 13 of 24
bots without fireworks burned beside a hillside that they could have landed on, and beside a cliff a few blocks lower than the bot most of
them did. Now a bot works out beforehand where each glide ends. That stands or falls with the real game gliding just as the simulator does,
and it's what this tests, in about 50 minutes. The marks were set before anybody flew it.

The set-up, `G` and "refill" are those of [THIRD-TEST.md](THIRD-TEST.md). All four games and `swarm-run` need the new build, but for part 1.
CLIFF-TEST doesn't have to be flown first.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The low cliff with the version before (`7eba4ef7`), no fireworks | 2 rounds | None. It should show the mistake: the runner, in the middle, burns in about 2 of 3 rounds |
| 2 | The low cliff with the new build, no fireworks | 3 rounds, 12 landings | 12 of 12 on dry ground. Nobody burns, nobody dies |
| 3 | The same with full fireworks | 2 rounds, 8 landings | 8 of 8 on dry ground, and nobody lights more than 5 fireworks to land |
| 4 | The high cliff, no fireworks | 2 rounds, 8 landings | 8 of 8 on dry ground |
| 5 | The hillside, no fireworks | 4 rounds, 16 landings | 16 of 16 on dry ground, at least 4 of them on the hillside. Nobody loses more than 5 points of health |
| 6 | The same with full fireworks | 2 rounds, 8 landings | 8 of 8 on dry ground, and nobody loses more than 5 points of health |
| 7 | Part 6 of THIRD-TEST, the lake without a cliff | 2 rounds, 8 landings | 8 of 8 on dry ground |
| 8 | Part 8 of THIRD-TEST, on a mountainside | 2 rounds, 8 landings | Nobody dies, and nobody loses more than 5 points of health |
| 9 | The flat check of a new build | 10 flights | 8 touched, nobody dies |

Stop at the first player that lands in lava in parts 2 to 7, and keep its recording. If nobody burns in part 1, say so and go on.

**The lake.** On the flat world. Keep everybody at x -200 while anything is built.

```
/forceload add -110 -150 169 -1
/forceload add -110 0 169 149
/fill -110 G-1 -150 79 G-1 -1 minecraft:lava
/fill -110 G-1 0 79 G-1 149 minecraft:lava
```

**The low cliff.** For each y from G-1 to G+38 these two, so 80 commands. It has to be solid, not a shell:

```
/fill 80 y -150 169 y -1 minecraft:stone
/fill 80 y 0 169 y 149 minecraft:stone
```

**1, 2.** `cargo run --release -p swarm-run -- Runner --start ring --flights 1 --origin -10,G+46,0 --home -200,G,0 --out flights-low`

About ten seconds after "gathering", when all four are over the lake and a little above the top of the cliff, stop `swarm-run` with Ctrl-C, and
in the same moment `/clear @a minecraft:firework_rocket`. Their orders run out two seconds later, and they land by themselves with what
height they have. A round counts when all four were over the lake, nobody had a firework left, and nobody was still being pushed by one. Note
where each one stands, and how high it was at the start. Refill before each round.

**3.** The same without the `/clear`.

**4.** The two commands of the low cliff for each y from G+39 to G+65 as well. Then as in 1.

**5.** The hillside is cut out of the cliff, one block up for each block further in. For each n from 1 to 65 these two, so 130 commands:

```
/fill 80 G+n -150 79+n G+n -1 minecraft:air
/fill 80 G+n 0 79+n G+n 149 minecraft:air
```

Then as in 1, with `--origin 20,G+46,0 --out flights-hillside`. One of the bots may wait above the hillside and not over the lake. That is fine.

**6.** The same without the `/clear`.

**7, 8, 9.** As in THIRD-TEST, somewhere else.

**Not tested here:** strips and islands too narrow to circle over, the void, and a clock that steps back while everybody stays connected. The
simulator flies the first two and the tests of `swarm-run` the third. A bot with no fireworks and nothing dry within its glide still burns. No
search can help that.
