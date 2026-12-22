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

`cargo test` runs 43 tests in a few seconds. `cargo run --release -p swarm-try -- camp` repeats an experiment: `same`, `first`,
`link`, `camp`, `spoil`, `slow`, `lost` or `people`. Only serde and serde_json are needed.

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
there until the planner gave up. The third steering change below came after it, and with that the bots touched 20 of 20 on the same day.

**A fix that made it worse.** `830e2066` took it that the server sends a place every second tick, and moved a sighting that came off that
beat. It got better in simulation and worse in the game: 5 of 10 touched instead of 20 of 20. The simulation sent places every second
tick too, so it couldn't show the harm. With places that come on nearly every tick, that correction halves the flyer's speed, and with
real clocks for one server and four games the made-up sky shows the same drop: 88 of 90 without it, 26 of 90 with it. The recordings
of the first test fit places on nearly every tick, but don't settle it, because they don't hold when each place came. So bots again
go by the ticks they measure, over at least two of them, which is right for either. Before anybody corrects this again, log those ticks in
the game.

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
| Spread out beforehand, looks ahead | 77% | 78% | 94% | 100% | 86% | 100% | 90% | 84% | 93% | 80% |
| The same, 150 blocks off the middle | 31% | 31% | 82% | 100% | 75% | 97% | 48% | 34% | 89% | 93% |
| From one camp, looks ahead | 0% | 0% | 0% | 14% | 14% | 100% | 0% | 0% | 52% | 0% |

- **Once it's surrounded, no kind of runner gets away.**
- **From one camp, a runner that notices bots 320 blocks off does get away.** At equal speed there is nothing to be done about it once
  everybody is on the same side. Steering doesn't fix that, places do: three bots spread out 830 blocks apart, so that the runner comes
  in between two of them before it sees either (`--start posts`), catch most of them. More bots on the same circle stand closer
  together, are seen from outside, and catch fewer.
- None of these is a person. They are ways in which a person might fly.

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
