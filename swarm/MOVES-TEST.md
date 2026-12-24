# The longer jobs in the real game: search, several runners, escort, and swapping bots out

`Search`, `Pack`, `Escort` and `Rules::swap` work in simulation. This is the first time in the game: 20 runs, about an hour and a half.
It asks whether all of it works at all, not how well. The marks were set before anybody flew it.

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

Everybody starts on the ground, more or less together, with 640 fireworks. Bot1 to Bot3 are bots, and `Runner` is the fourth. Refill after each run.
Each command says at the end what came of it, and writes all that was said into its `--out` file. Keep those.

| | What | Runs | Pass |
| --- | --- | --- | --- |
| 1 | Search | 6 | The runner is found in 4 of 6, and nobody dies |
| 2 | Several runners: two bots, two runners | 5 | Both are hit in 3 of 5, no hit on anybody else, and nobody dies |
| 3 | Escort: two bots, a player and an attacker | 6 | In every run the attacker is hit within 20 seconds after the first blow on the player, no bot ever hits the player, and nobody of the bots dies. In 4 of 6 two bots are beside the player for 80% of the seconds |
| 4 | Swap: three bots, two on duty, for 15 minutes | 3 | Two are beside the player for 90% of the seconds, bots come back full at least twice, and nobody falls or lands away from the chest without setting out again |

**Stop** a part at the first death of a bot in it, and keep the recording. A part that fails says nothing about the others, so go on with those.

In survival blows hurt. In part 3 give all four `/effect give @a minecraft:resistance infinite 2 true` and natural healing, and no weapon, so
that nobody dies of the test itself.

**1. Search.** The runner is out of sight of the start, in a square of 2,000 blocks. Take another corner each time.

```
cargo run --release -p swarm-run --bin swarm-go -- search --runner Runner --area X,Z,1000 --seconds 240 --floor L --roof 320 \
  --fly Runner=X+700,F,Z+700/X+900,F,Z+600/X+700,F,Z+500 --out search-1.jsonl
```

The search begins when the runner has reached its first place, and so does the clock.

**2. Several runners.** Bot1 and Bot2 are bots. Bot3 and `Runner` run.

```
cargo run --release -p swarm-run --bin swarm-go -- pack --bots 2 --runner Runner,Bot3 --seconds 180 --floor L --roof 320 \
  --fly Runner=X+200,F,Z/X+200,F,Z+300/X+500,F,Z --fly Bot3=X-200,F,Z/X-200,F,Z-300/X-500,F,Z --out pack-1.jsonl
```

**3. Escort.** Bot1 and Bot2 are bots, Bot3 is the player, and `Runner` attacks it. The bots aren't told that: they have to see it.

```
cargo run --release -p swarm-run --bin swarm-go -- escort --bots 2 --player Bot3 --attack Runner --after 30 --seconds 120 --floor L --roof 320 \
  --fly Bot3=X,F,Z/X+3000,F,Z --out escort-1.jsonl
```

**4. Swap.** `Runner` is the player. Put a chest on open ground at `X,G,Z`, with 27 stacks of fireworks, and one beside it (a double chest)
with ten unworn elytras. Use elytras that wear out here. The player goes round a place 500 blocks away.

```
cargo run --release -p swarm-run --bin swarm-go -- escort --bots 3 --duty 2 --supplies X,G,Z --rockets 192 --wing 380 --player Runner \
  --seconds 900 --floor L --roof 320 --fly Runner=X+600,F,Z/X+500,F,Z+100/X+400,F,Z/X+500,F,Z-100 --out swap-1.jsonl
```

All three bots start with 192 fireworks and a new elytra, beside the chest. The player needs an unbreakable elytra and 640 fireworks, and new ones after ten minutes.

**What passing means.** That the orders arrive, that the bots follow them, and that chests, clicks and take-offs work. How good the plans are comes from the
simulation, with hundreds of flights, and those say that escort and the area search miss their marks.

**Not tested here:** mountains, lag, more than three bots, people, and supplies that somebody else is at.
