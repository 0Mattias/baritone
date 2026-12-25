# The storm test: what broke in the stress test

On December 24 the real bots, `swarm-run` and the controller flew 2,400 made-up cases of five minutes through lag, stalls, crashes, restarts,
cliffs, lava and worn gear. This tests what was fixed after that in the real game, in about 75 minutes. **The marks were set before anybody
flew it.** The chase is the same to the last digit, so the 60 mountain flights of [SECOND-TEST.md](SECOND-TEST.md) go on counting.

It needs a build with this file in it, all four games on it, and `swarm-run` from the same build. Parts 2 to 6 also need the controller of
`baritone-control`, branch `claude/swarm-storm-fixes`, or version 4.2 with the joined build. `CONTROL` is
`./target/release/baritone-control run --listen 4747` there. "Before" means `5bca6cde`, and `fix-silence` for the controller. The set-up, `G` (the height
to stand at on the flat world) and "refill" are those of [THIRD-TEST.md](THIRD-TEST.md). [SLOW-TEST.md](SLOW-TEST.md) comes first.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The flat check of a new build | 10 flights | 8 touched, nobody dies |
| 2 | Landing between pillars | 2 rounds before, 6 rounds after | After: 24 of 24 alive, at most 4 lose more than 5 points of health, and nobody uses more than 40 fireworks. Before: write down who dies. The made-up one lost 1 in 5 |
| 3 | A game that drops out in the air and comes back | 3 with `swarm-run`, 3 with the controller | 6 of 6 on dry ground, alive, within 60 seconds of joining |
| 4 | An elytra that is nearly worn out, 180 blocks up | 2 rounds, 8 bots | 8 of 8 land alive, with 1 point or more left on the elytra |
| 5 | Joining again after a server was slow for minutes | 1 before, 3 after | After: the controller never says "Is it on another server?", and the bot takes an order within 10 seconds, 3 of 3 |
| 6 | Four bots that hold side by side | 2 | Each two are 10 blocks apart in height or 24 to the side |
| 7 | Landing at sea with no fireworks | 2 rounds, 8 landings | 8 of 8 are at the surface two minutes later, alive, having lost no health to drowning. With new fireworks 8 of 8 are in the air within 60 seconds |
| 8 | The server and the planner go down together | 3 rounds with `swarm-run`, 12 bots | 12 of 12 stand on dry ground within 90 seconds of joining, alive, with `swarm-run` still off |
| 9 | A game crashes in the air, and the controller with it | 3 | 3 of 3 on dry ground, alive, at most 5 health lost |
| 10 | The runner runs low on fireworks over a lake of lava | 3 | 3 of 3 on dry ground, alive |
| 11 | Down from 200 blocks up | 2 rounds, 8 bots | 8 of 8 alive, nobody loses more than 5. Write down how long it takes |

Stop at the first death after the fix, and keep the recording and the game's log. If time is short, 1, 2, 3 and 8 matter most.

**2.** Put the folder `storm-pack` into the test world's `datapacks`, then in the server's console, with all players within 100 blocks of the middle:
`reload`, and `execute positioned 0 G 0 run function storm:pillars`. The pillars are up to 59 blocks high.
The controller sends them there and brings them down, all four of them as bots:
`CONTROL -c "wait bots 4 60; goto all 0 0 G+100; wait there 120; wait 5; stop; wait down 120; who"`.
Players start outside of the pillars, on open ground. Refill between rounds.
Away with them at the end: `execute positioned 0 G 0 run function storm:clear`.

**3.** On the flat world. With `cargo run --release -p swarm-run -- Runner --start ring --flights 2 --origin 0,G+44,0`: when the bots are
in the air, `/kick Bot1` and `/kick Bot2` in the console. Bot1 joins again at
once and Bot2 only after two minutes. Bot1 has to be down by then. The flight goes on once Bot2 is back.
With the controller: `goto all 1500 0`, after 20 seconds `/kick Bot1`, and it joins again at once. The controller says that it is back in the air and lands it.

**4.** `/item replace entity NAME armor.chest with minecraft:elytra[damage=332]` for all four, on the ground. That leaves 100 seconds. Then `goto all 0 0 G+180`
and nothing else. The controller sends each of them down by itself. `data get entity NAME equipment` or the item's own bar shows what is left.

**5.** The controller, and `hold all`. Only the test server's own process:

`for i in 1 2 3 4 5 6 7 8; do kill -STOP PID; sleep 3; kill -CONT PID; sleep 14; done`

Its log has to say "Can't keep up!" at least 6 times, or it doesn't count. Then `/kick Bot1`, which joins again at once. Wait 30 seconds, then `goto Bot1 200 0`.

**6.** Everybody on the ground, side by side. `goto all 0 0`, and right after the last one has taken off `hold all`. Ten seconds later `who` says where they are.

**7.** In a normal world, over the middle of a big deep ocean (`/locate biome minecraft:deep_ocean`). Players start from a raft of 9 by 9 blocks there.
`goto all X Z Y+60` with the controller, a place 300 blocks further out over water, and once they are there
`/clear @a firework_rocket`, then `stop`. Two minutes later `/give` 64 fireworks to each, then `release` and `goto all X Z Y+60`. (This said `hold all`, but hold leaves whoever isn't flying where it is.)

**8.** On the flat world with the pillars gone. Start `swarm-run` as in part 3, and 20 seconds after "go" stop the server and then `swarm-run`. Start only the server
again, and let all four games join. Nobody may touch their keys.

**9 to 11** are for what was cured in the evening of December 24, after the storm had been counted again. The cloud's flight lab flies the whole list
as its part `storm`. For 9, kill the game and the controller 15 seconds into `goto all 1500 0`, start both again and join; the controller gets no
goal. For 10, `/clear` the runner's fireworks two seconds after "closing in" and give it 4. For 11, `goto all 0 0 G+200` and then `stop`.

**Not tested here,** because it can't be brought about at will: a bot that hopped on the spot for ever after being put on the ground while it fell. A
test of the bot covers that. A landing that slides off a ledge has a fix and a test of its own.
