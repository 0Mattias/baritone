# The third test: what goes on around the flights

A check of the code on December 23 found six bugs beside the flights. This tests their fixes in the real game. The marks were set before
anybody flew it. The local test server, four games, view distance 20, `#set swarmSightDelay 0`, the gear of [FIRST-TEST.md](FIRST-TEST.md),
and the settings and `--home` of [SECOND-TEST.md](SECOND-TEST.md). All four games and `swarm-run` need the new build.

`G` is the y on which a player stands. "Refill" is 64 fireworks in the off hand and the whole hotbar, as always.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The flat check of a new build | 20 flights | 17 touched, nobody dies |
| 2 | `#stop` without an order | 3 | It stays out all 3 times, and comes back all 3 times |
| 3 | The runner, then a bot, runs out of fireworks | 3 + 3 | The next flight starts within 2 minutes of the refill, 6 of 6, with nothing typed in a game |
| 4 | Everybody leaves the server and comes back | 3 | The next flight starts within 2 minutes, 3 of 3, and `swarm-run` wasn't restarted |
| 5 | One bot more than needed runs out for ten seconds | 3 | Five more flights after each |
| 6 | Landing over lava | 5 rounds, 20 landings | 20 of 20 on dry ground. Nobody burns, nobody dies |
| 7 | Landing over water | 2 rounds, 8 landings | 8 of 8 on dry ground |
| 8 | Landing on flat ground, and on a mountainside | 2 + 2 rounds, 16 landings | Nobody dies, and nobody loses more than 5 points of health |

Stop at the first player that lands in lava, and keep its recording. The others go on after a miss, because they don't depend on each other.

**1.** `cargo run --release -p swarm-run -- Runner --start ring --flights 20 --home X,G,Z --out flights-third`

**2.** Everybody on the ground. Start `swarm-run` as in 1, with `--flights 2`. Set `swarmPlanner` in one game only, and wait for "Joined the
swarm". Type `#stop` there. It has to say "Left the swarm", and `swarm-run` that the player is out. Set it in the other three. For one minute
nobody may take off, the stopped player least of all. Then `#reset swarmPlanner` and `#set swarmPlanner 127.0.0.1:4747` in the first game:
both flights are flown. Once with the runner stopped, twice with a bot.

**3.** `--flights 4`. When "closing in" shows for the first flight, `/clear Runner minecraft:firework_rocket`. Wait until `swarm-run` says
"still waiting: the runner is out of rockets", which takes about a minute after the flight is over. Refill it. The same with a bot in place of the runner.

**4.** `--flights 3`. After the first flight, disconnect all four games from the server, wait 30 seconds, and join again.

**5.** `--bots 2 --flights 7`, with all three bots connected. When "closing in" shows for the first flight, clear one bot's fireworks, and refill it
ten seconds later.

**6.** On the flat world, a lake of lava 300 blocks across around x 0 and z 0, let into the ground so that it doesn't flow. Players have to be near
for the land to be loaded, so load it first:

```
/forceload add -150 -150 149 -1
/forceload add -150 0 149 149
/fill -150 G-1 -150 149 G-1 -51 minecraft:lava
/fill -150 G-1 -50 149 G-1 49 minecraft:lava
/fill -150 G-1 50 149 G-1 149 minecraft:lava
```

Write the number for `G-1`. Everybody starts on dry ground, at x 200. Then:

`cargo run --release -p swarm-run -- Runner --start ring --flights 1 --origin 0,G+46,0 --home 200,G,0 --out flights-lava`

About ten seconds after "gathering", when all four are over the lake, stop `swarm-run` with Ctrl-C. Their orders run out two seconds later, and
they land by themselves, the runner from the middle and the bots from 80 blocks out. A round counts when all four were over the lake at
that moment. Note where each one stands. Refill before each round, and not during one. Then one more round with 5 fireworks each, which
has no mark: it shows how far they get.

**7.** The same with `minecraft:water` in the three commands.

**8.** The same without a lake: twice on flat ground, and twice on a mountainside of the second test, with its `--origin`.

**Not tested here:** the server's clock going back without a disconnect, which takes two servers behind a proxy, and a bot with nothing dry in
sight. That one flies on until its fireworks are gone, up to about 4,000 blocks with a full hotbar, and comes down there.
