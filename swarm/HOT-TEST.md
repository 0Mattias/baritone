# The hot ground test: left standing on magma

The stress test of the new moves found bots that were left standing on magma. A bot that found nothing better came down there and was let go, and lost a point of health
every half second until it was dead. Now it sneaks, which magma does nothing to, and goes on foot to the nearest ground that doesn't hurt, up to 10 blocks away. That's also
for fire, cactus, sweet berries, wither roses and powder snow. It walks straight and only over level ground, digs nothing and builds nothing. With nothing in reach it stays
and sneaks if it's magma, until it gets an order.

16,200 made-up landings over nine kinds of land came out the same as before, but for two bots that used to stay on magma. The chase is the same to the last digit, so the
flights of [SECOND-TEST.md](SECOND-TEST.md) go on counting. The other fault found there, a bot let go while the server stalls, has its check in the joined list, A11.

About 10 minutes, with the controller, on the flat world of [THIRD-TEST.md](THIRD-TEST.md), whose `G` and "refill" these are. **The marks were set before anybody flew it.**

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | Landing on stripes of magma | 3 rounds, 12 landings | 12 of 12 stand still on ground that isn't magma 30 seconds after they touched down, and nobody loses more than 2 points of health |
| 2 | Landing in the middle of nothing but magma | 1 round, 4 landings | A minute after they touched down nobody has lost more than 2 points. Then 4 of 4 take off at `goto all` |

**1.** In the console, for every Z from -60 to 50 in steps of 10: `fill -60 G-1 Z 60 G-1 Z+5 minecraft:magma_block`. That leaves strips of grass 4 blocks wide.
Then `CONTROL -c "goto all 0 0 G+60; wait there 60; stop; wait down 120; wait 30; who"`.

**2.** `fill -60 G-1 -60 60 G-1 60 minecraft:magma_block`, and the same line with `wait 60`. Afterwards `release` and `goto all 0 0 G+60`, and then put the grass back with the same `fill` and `minecraft:grass_block`.

Stop at the first death, and keep the log of every tick.
