# The brake test: told to land in the middle of a firework

[LEDGE-TEST.md](LEDGE-TEST.md) at `29a91b95` showed no slide in 24 landings and no false death in 12 flights. It missed one mark: 1 of the 24 landings on
mountains cost 8.3 points of health, and 5 was the most allowed. That bot was in a dive when its orders ran out, with a firework still burning. It began to land
less than 4 blocks above the ground, at 1.5 blocks a tick, between walls and most likely under trees or rock. It only braked when the firework was over, 3 ticks before a wall.

Two things are different now, in every kind of landing:

- It brakes with a firework burning as well, and it looks for a way that does for both: when the firework ends right away, and when it goes on.
- A bot that has no speed left looks level and floats down. It used to look up for a way out, and dropped.

In the simulator, in hollows 6 to 24 blocks wide, half of them with a low roof, 61 of 5,495 such landings cost more than 5 points before and none does now. Over open
hills, islands, strips, cliffs, lava and caves no kind of landing got worse. How the bots chase is the same tick for tick, so the flights of SECOND-TEST still count.

The marks were set before anybody flew it. The set-up is that of [THIRD-TEST.md](THIRD-TEST.md). In the joined list these belong to part 3.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | Part 1 of LEDGE-TEST again, on the mountainsides | 2 rounds on each of three, 24 landings | Nobody dies, nobody loses more than 5 points of health, and at most 1 of 24 ends up more than 3 blocks below where it first touched the ground |
| 2 | The same, but stopped in the middle of a chase | 2 rounds on each of three, 24 landings | The same |
| 3 | Stopped in the middle of a chase over flat ground | 2 rounds, 8 landings | Nobody loses more than 5 points |
| 4 | Stopped in the middle of a chase over the lake of lava, part 6 of THIRD-TEST | 2 rounds, 8 landings | 8 of 8 on dry ground, nobody loses more than 5 points |

**2, 3, 4.** Stop `swarm-run` with Ctrl-C one second after "closing in" shows, when everybody has fireworks burning. They follow their last orders for up to two
seconds and then land by themselves. A round counts when at least two of the four were faster than 1.2 blocks a tick on their first tick of "landing" in the log.
If not, fly it again, and report that round as well. Refill before each round.

Stop at the first death, and in part 4 at the first player in lava. The others go on after a miss. Keep the log of every tick, from five seconds before the first tick of "landing"
until 3 seconds after it stands, and for a miss also how the place looks: what is above it and around it, 8 blocks each way.

**If only 1 to 3 pass,** the landing is fine and the lake isn't. Say so, because part 4 also depends on where the chase was when it was stopped.
