# Swarm planner for Baritone

Decides where each bot goes. Baritone does the flying, on the fork's branch `claude/swarm-bots`. One kind of work is built, the
elytra intercept.

| Part | What it is |
| --- | --- |
| `crates/planner` | The library: crew list, jobs, orders, and the intercept. No network, no clock, no Minecraft, no simulator |
| `crates/pilot` | How one bot follows an order, 20 times a second. The reference for the Java side |
| `crates/link` | The messages, version 1, and the feed for the viewer. [LINK.md](LINK.md) describes them |
| `crates/sim` | Fights against a fleeing flyer. It talks to the planner in the same text lines a real bot will use |
| `crates/run` | `swarm-run`, the program for the real test: connects to the players, flies the fleeing one, and writes down what happened |
| `pilot-cases.jsonl` | 600 orders, half of them with a flyer slower than the bots, with the direction the reference takes, to test the Java side against |

`cargo test` runs 38 tests in a few seconds. `cargo run --release -p swarm-try -- camp` repeats an experiment: `same`, `first`,
`link`, `camp`, `spoil`, `slow` or `lost`. Only serde and serde_json are needed.

## How the intercept works

1. **Place.** Each bot gets a place around the flyer, 180 blocks out, that moves along with it. Bots go round the flyer and stay
   further off than it can see.
2. **Close.** When there is a bot on every side, all go for it at once. From here each bot steers by its own eyes.
3. **Stop.** After a touch, when it got out, when too few bots are left, or when nobody sees it. Bots land.

## What the simulation says

Three bots under a roof 88 blocks up, unless it says otherwise. "Touched" is the share of fights with at least one hit.

| | Touched |
| --- | --- |
| The design's rules in this simulator, same random numbers | 72.4%, exactly the design's figure |
| Bots already in place, the design's rule / with the planner (new random numbers) | 73.8% / 96.2% |
| **Bots start together on the route, each goes straight at it** | **0%** |
| **Bots start together on the route, planner** | **90%** |
| The same, 400 blocks beside the route | 97% |
| Open sky, three bots from one camp / four | 99% / 100% |
| Two bots | 0% |
| One of three disappears | 0% |

**Two changes to the design's steering** make the difference once the bots are in place:

- A bot judges the flyer's course from its last two sightings, not over 6 ticks. Before, it was late for every turn and dive.
- It flies alongside until 3 blocks, not 8. From 8 it fell in behind the flyer, at equal speed and just out of reach.

They came from flying Baritone's new code against `swarm-run` in a made-up sky, where orders and hits arrive later than in this
simulator. There the old rule touched the flyer in about 1 flight of 3, and the new one in 45 of 48 with the bots in place and 44 of
48 from one camp.

**What spoils it**, starting from the camp:

| | Touched |
| --- | --- |
| Flyer 2% / 5% / 10% faster than the bots | 100% / 75% / 0% |
| Flyer reacts in 1 tick instead of 5 | 80% |
| Bots see it 4 to 5 / 5 to 6 ticks late | 94% / 21% |
| Bots see 384 / 256 / 160 blocks far | 92% / 95% / 33% |
| Flyer sees 160 / 192 blocks far instead of 128 | 95% / 0% (the places have to be further out than it sees) |
| Bots turn at most 15 / 8 degrees a tick | 97% / 58% |

A slower flyer, from 1.6 down to 0.5 blocks a tick, is caught every time: by the net, and by one bot that just goes for it from behind.
The planner still wants three bots for a net, also when one would do.

**What it means for the fork:**

- A bot has to steer by itself. With orders 4 times a second and no eyes of its own, touches fall to 20 to 25%.
- How often the planner speaks hardly matters after that. Once a second still gives 92%.
- More than one hit needs a fresher picture. At 4 to 5 ticks old there is no third hit, at 3 to 4 ticks in 70% of fights, and at 2 to
  3 ticks in 99%.

## What is assumed

The same as in the design's simulator, which isn't in this repository: the hit rule, a flyer that always takes the best way out, no terrain, no
healing, no blocks. New here: the bots see the flyer 512 blocks far, and the flyer strays up to 20 degrees until it sees somebody
128 blocks off. The settings were tuned on other random numbers than the ones reported. No Minecraft client or server has run
this.

## Adding a job

Implement `Job` in `crates/planner/src/lib.rs`: how many bots it wants, which ones fit, and a plan that gives each one an order.
`tests/planner.rs` has a small one. Farming, building and fishing also need new orders in `Act` and, as the design says, claims on
areas and a record of what the chests hold. None of that is built.
