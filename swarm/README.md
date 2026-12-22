# Swarm planner for Baritone

Decides where each bot goes. Baritone does the flying, on the fork's branch `claude/swarm-bots`. One kind of work is built, the
elytra intercept.

| Part | What it is |
| --- | --- |
| `crates/planner` | The library: crew list, jobs, orders, and the intercept. No network, no clock, no Minecraft, no simulator |
| `crates/pilot` | How one bot follows an order, 20 times a second. The reference for the Java side. Also the runners of the tests |
| `crates/link` | The messages, version 1, and the feed for the viewer. [LINK.md](LINK.md) describes them |
| `crates/sim` | Fights against a fleeing flyer. It talks to the planner in the same text lines a real bot will use |
| `crates/run` | `swarm-run`, the program for the real test: connects to the players, flies the fleeing one, and writes down what happened |
| `pilot-cases.jsonl` | 600 orders, half of them with a flyer slower than the bots, with the direction the reference takes, to test the Java side against |

`cargo test` runs 45 tests in a few seconds. `cargo run --release -p swarm-try -- camp` repeats an experiment: `same`, `first`,
`link`, `camp`, `spoil`, `slow`, `lost`, `uneven` or `people`. Only serde and serde_json are needed.

## How the intercept works

1. **Place.** Each bot gets a place around the flyer, 180 blocks out, that moves along with it. Bots go round the flyer and stay
   further off than it can see.
2. **Close.** When there is a bot on every side, all go for it at once. From here each bot steers by its own eyes.
3. **Stop.** After a touch, when it got out, when too few bots are left, or when nobody sees it. Bots land.

## What the real game says

First test, December 22, 2026, on one Mac: Minecraft 1.21.4, a flat empty world, view distance 20, three bots and one runner.

| | Touched |
| --- | --- |
| In place, planner | 17 of 20, usually after 6.7 s |
| In place, each bot on its own | 2 of 20 |
| From one camp, planner | 20 of 20, usually after 27.5 s. The flights were nearly the same, so they count for less than 20 |
| In place, planner, with the third steering change below | 20 of 20, on the same day |

**Why it missed three times.** In all three, one or two bots passed the runner, ended up 5 to 8 blocks behind it at the same speed, and stayed
there until the planner gave up. The recordings of the 20 flights with a net show how often that nearly happened: a bot's closest pass
was usually 5.6 blocks off, and in simulation 3. What fits is that sightings don't come evenly. The server sends a place every second
tick, but some show up a tick late, and the game's clock is set right about once a second. A bot that takes them as they come thinks
the runner is a third slower than it is, and aims behind it. With one sighting in five a tick late, the simulation passes at 4 to 6
blocks, like the real game, and starts to miss. That is the best explanation there is, not a proof: the recordings don't hold what each
bot was shown, and its looks point to fewer late sightings than one in five.

**What changed.** A bot now knows that places are sent every second tick, and puts a late one back on that beat (`Sight`,
`SwarmSight`). In a made-up sky with Baritone's real code and uneven sightings, misses went from 20 in 300 flights to 8 in 300. In the
simulator the worst case, four bots in open sky, went from 81% to 99%. This and the third steering change below came after the first
test.

## What the simulation says

Three bots under a roof 88 blocks up, unless it says otherwise. "Touched" is the share of fights with at least one hit.

| | Touched |
| --- | --- |
| The design's rules in this simulator, same random numbers | 72.4%, exactly the design's figure |
| Bots already in place, the design's rule / with the planner (new random numbers) | 73.8% / 99.8% |
| **Bots start together on the route, each goes straight at it** | **0%** |
| **Bots start together on the route, planner** | **99.6%** |
| The same, 400 blocks beside the route | 94% |
| Open sky, three bots from one camp / four | 99% / 100% |
| Two bots | 0% |
| One of three disappears | 0% |

**Three changes to the design's steering** make the difference once the bots are in place:

- A bot judges the flyer's course from its last two sightings, not over 6 ticks. Before, it was late for every turn and dive.
- It flies alongside until 3 blocks, not 8. From 8 it fell in behind the flyer, at equal speed and just out of reach.

- While it is more than 25 blocks away, it comes in twice as fast. Before, a flyer that turned found a gap that was still open. This
  took 96% to 99.8% in place and 90% to 99.6% from a camp. It costs a little from 400 blocks beside the route (97% to 94%) and when one
  of four bots drops out.

The first two came from flying Baritone's new code against `swarm-run` in a made-up sky, where orders and hits arrive later than in this
simulator. There the old rule touched the flyer in about 1 flight of 3, and the new ones in 45 of 48 with the bots in place and 44 of
48 from one camp. The third made no clear difference there: 46 of 50 and 28 of 30.

**Runners that don't follow one rule.** The runner of the first test always takes the longest way out, and sees 128 blocks far. These
see 320 blocks, which is as far as the game shows anybody at view distance 20, and choose by lot from a seed: they turn off hard at the
last moment, dive, stop, double back, fly at a bot, snake, or stay low. One mixes all of that. `sly` was tuned in the simulator, by
trying about 1,700 settings, to get away from the planner. `rule` is the old one. "Looks ahead" means that it notices who is on its
screen, and looks round every few seconds.

| Touched | rule | dodge | dive | stop | back | ram | weave | low | mixed | sly |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| In place | 100% | 100% | 100% | 100% | 100% | 100% | 100% | 100% | 100% | 100% |
| Spread out beforehand, looks ahead | 77% | 77% | 93% | 100% | 83% | 100% | 87% | 81% | 92% | 81% |
| The same, 150 blocks off the middle | 38% | 38% | 85% | 100% | 58% | 98% | 59% | 39% | 84% | 94% |
| From one camp, looks ahead | 0% | 0% | 0% | 1% | 6% | 95% | 0% | 0% | 47% | 0% |

- **Once it's surrounded, no kind of runner gets away.** `sly` only does when sightings are bad: with places 4 to 5 ticks old and one in
  ten late, it gets away in 13%.
- **From one camp, a runner that notices bots 320 blocks off does get away.** At equal speed there is nothing to be done about it once
  everybody is on the same side. Steering doesn't fix that, places do: three bots spread out 830 blocks apart, so that the runner comes
  in between two of them before it sees either (`--start posts`), catch most of them. More bots on the same circle stand closer
  together, are seen from outside, and catch fewer.
- None of these is a person. They are ways in which a person might fly.

In a made-up sky with Baritone's real code, the ten kinds were touched in 209 of 210 flights in place, 119 of 120 in place over
mountains, and 76 of 80 with the bots spread out.

**What spoils it**, starting from the camp:

| | Touched |
| --- | --- |
| Flyer 2% / 5% / 10% faster than the bots | 97% / 85% / 0% |
| Flyer reacts in 1 tick instead of 5 | 99.8% |
| Bots see it 4 to 5 / 5 to 6 ticks late | 98% / 25% |
| Bots see 384 / 256 / 160 blocks far | 99.6% / 99% / 34% |
| Flyer sees 160 / 192 blocks far instead of 128 | 96% / 0% (the places have to be further out than it sees, see `--wide`) |
| Bots turn at most 15 / 8 degrees a tick | 96% / 64% |

A slower flyer, from 1.6 down to 0.5 blocks a tick, is caught every time: by the net, and by one bot that just goes for it from behind.
The planner still wants three bots for a net, also when one would do.

**What it means for the fork:**

- A bot has to steer by itself. With orders 4 times a second and no eyes of its own, touches fall to 8 to 19%.
- How often the planner speaks hardly matters after that. Once a second still gives 99.6%.
- More than one hit needs a fresher picture. At 4 to 5 ticks old there is no third hit, at 3 to 4 ticks in 65% of fights, and at 2 to
  3 ticks in 97%.

## What is assumed

The same as in the design's simulator, which isn't in this repository: the hit rule, a flyer that always takes the best way out, no terrain, no
healing, no blocks. New here: the bots see the flyer 512 blocks far, and the flyer strays up to 20 degrees until it sees somebody
128 blocks off. The settings were tuned on other random numbers than the ones reported.

## Adding a job

Implement `Job` in `crates/planner/src/lib.rs`: how many bots it wants, which ones fit, and a plan that gives each one an order.
`tests/planner.rs` has a small one. Farming, building and fishing also need new orders in `Act` and, as the design says, claims on
areas and a record of what the chests hold. None of that is built.
