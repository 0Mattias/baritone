# The longer jobs in the real game: search, escort, swapping bots out, and several runners

`Search`, `Pack`, `Escort` and `Rules::swap` work in simulation. This is the first time in the game. It asks whether all of it works at all, not how well.
The marks were set before anybody flew it.

**The short test is parts 1 to 3: 7 runs, about 45 minutes.** Part 4, several runners at once, can wait: 5 runs, about 20 minutes.

**The set-up** is that of [FIRST-TEST.md](FIRST-TEST.md): the local server only, view distance 20, four normal windows, unbreakable
elytras, `#set swarmSightDelay 0`. All four games and `swarm-go` need this branch. Flat world, open sky. `G` is the height of the ground,
`F` is `G` + 60, where players fly, and `L` is `F` - 10, below which bots don't plan to go.
Nobody has to fly by hand: `swarm-go` flies the runner, the player and the attacker as well.

In all four games, in this order, because the settings are read when a game joins:

```
#set allowInventory true
#set swarmMoves true
#set swarmSoar true
#reset swarmPlanner
#set swarmPlanner 127.0.0.1:4747
```

Everybody joins on the ground, because whoever is in the air when they join is brought down until the others are there. All start with 640 fireworks. Bot1 to Bot3 are bots, and `Runner` is the fourth. Refill after each run.
Each command says at the end what came of it, and writes all that was said into its `--out` file. Keep those.

| | What | Runs | Pass |
| --- | --- | --- | --- |
| 1 | Search | 3 | The runner is found in 2 of 3, and nobody dies |
| 2 | Escort: two bots, a player and an attacker | 3 | In every run the attacker is hit within 20 seconds after the first blow on the player, no bot ever hits the player, and no bot dies. In 2 of 3 two bots are beside the player for 80% of the seconds |
| 3 | Swap: three bots, two on duty, for 15 minutes | 1 | Two are beside the player for 90% of the seconds, bots come back full at least twice, and nobody falls or lands away from the chest without setting out again |
| 4 | Later: two bots, two runners | 5 | Both are hit in 3 of 5, no hit on anybody else, and nobody dies |

**Stop** a part at the first death of a bot in it, and keep the recording. A part that fails says nothing about the others, so go on with those.

In survival blows hurt. In part 2 give all four `/effect give @a minecraft:resistance infinite 2 true` and natural healing, and no weapon, so
that nobody dies of the test itself.

**1. Search.** The runner is out of sight of the start, in a square of 2,000 blocks. Take another corner each time.

```
cargo run --release -p swarm-run --bin swarm-go -- search --runner Runner --area X,Z,1000 --seconds 240 --floor L --roof 320 \
  --fly Runner=X+700,F,Z+700/X+900,F,Z+600/X+700,F,Z+500 --out search-1.jsonl
```

The search begins when the runner has reached its first place, and so does the clock.

**2. Escort.** Bot1 and Bot2 are bots, Bot3 is the player, and `Runner` attacks it. The bots aren't told that: they have to see it.

```
cargo run --release -p swarm-run --bin swarm-go -- escort --bots 2 --player Bot3 --attack Runner --after 30 --seconds 120 --floor L --roof 320 \
  --fly Bot3=X,F,Z/X+3000,F,Z --out escort-1.jsonl
```

**3. Swap.** `Runner` is the player. Put a chest on open ground at `X,G,Z`, with 27 stacks of fireworks, and one beside it (a double chest)
with ten unworn elytras. Use elytras that wear out here. The player goes round a place 500 blocks away.

```
cargo run --release -p swarm-run --bin swarm-go -- escort --bots 3 --duty 2 --supplies X,G,Z --rockets 192 --wing 380 --player Runner \
  --seconds 900 --floor L --roof 320 --fly Runner=X+600,F,Z/X+500,F,Z+100/X+400,F,Z/X+500,F,Z-100 --out swap-1.jsonl
```

All three bots start with 192 fireworks and a new elytra, beside the chest. The player needs an unbreakable elytra and 640 fireworks, and new ones after ten minutes.

**4. Several runners.** Bot1 and Bot2 are bots. Bot3 and `Runner` run.

```
cargo run --release -p swarm-run --bin swarm-go -- pack --bots 2 --runner Runner,Bot3 --seconds 180 --floor L --roof 320 \
  --fly Runner=X+200,F,Z/X+200,F,Z+300/X+500,F,Z --fly Bot3=X-200,F,Z/X-200,F,Z-300/X-500,F,Z --out pack-1.jsonl
```

**What passing means.** That the orders arrive, that the bots follow them, and that chests, clicks and take-offs work. How good the plans are comes from the
simulation, with hundreds of flights, and those say that escort and the area search miss their marks.

**Not tested here:** mountains, lag, more than three bots, people, and supplies that somebody else is at.

## What came of it

December 24, 2026, flat land, real servers and four real games on one machine, 20 ticks a second.

| | At first | With what the flights and a second reader found mended |
| --- | --- | --- |
| Search | 4 of 4, after 25 to 66 s | 4 of 4, after 26 to 64 s |
| Escort | 3 of 3, hit back within a second | 6 of 6, the same. One attacker who never gives up still landed 26 blows: bots answer blows, they don't stop them |
| Swap | Two beside the player for 94% of the seconds; twice a bot landed halfway and sat there for a minute | All the time in 460, 699 and 882 seconds, 20 refills, nobody landed halfway |
| Two runners | 5 of 5, both within 22 s | 5 of 5, both within 22 s |

Nobody died, and no bot hit anybody else. Mended were a path in Baritone itself that ended early on trips over 500 blocks, the look for a player
out of sight, bots that followed their player into the void, and hurt bots that never got work again.
