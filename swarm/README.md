# Swarm planner for Baritone

Decides where each bot goes. Baritone does the flying, on the same branch of the fork as this folder. One kind of work is built, the
elytra intercept.

| Part | What it is |
| --- | --- |
| `crates/planner` | The library: crew list, jobs, orders, and the intercept. No network, no clock, no Minecraft, no simulator |
| `crates/pilot` | How one bot follows an order, 20 times a second. The reference for the Java side. Also the runners of the tests |
| `crates/link` | The messages, version 1, and the feed for the viewer. [LINK.md](LINK.md) describes them |
| `crates/sim` | Fights against a fleeing flyer. It talks to the planner in the same text lines a real bot will use |
| `crates/run` | `swarm-run`, the program for the real test: connects to the players, flies the fleeing one, and writes down what happened |
| `crates/train` | `swarm-train`: fights against runners that flee like good players, over made-up land, and the search for a better plan |
| `crates/moves` | `swarm-moves`: the longer jobs in simulation, each beside a simple way to do the same |
| `pilot-cases.jsonl` | 600 orders, half of them with a flyer slower than the bots, with the direction the reference takes, to test the Java side against |

`cargo test` runs all tests in half a minute. `cargo run --release -p swarm-try -- camp` repeats an experiment: `same`, `first`,
`link`, `camp`, `spoil`, `slow`, `lost` or `people`. Only serde and serde_json are needed.

## How the intercept works

1. **Place.** Each bot gets a place around the flyer, 180 blocks out, that moves along with it. Bots go round the flyer and stay
   further off than it can see.
2. **Close.** When there is a bot on every side, all go for it at once. From here each bot steers by its own eyes.
3. **Stop.** After a touch, when it got out, when too few bots are left, or when nobody sees it. Bots land.

**With `#set swarmSoar true` in every bot's game** they climb on fireworks and dive without them (`swarm_pilot::soar`), which is faster
than fireworks alone. When the whole crew does that, the planner skips the net and sends everybody at once, and when nobody sees the
flyer they go on to where it should be for 17 seconds. Off unless it's set, and not flown in the game yet: [SOAR-TEST.md](SOAR-TEST.md).

## Longer jobs

Four more things that the planner can do. All are off unless somebody starts them, and the bots need `#set swarmMoves true`. **None of it has
been in the real game yet.** `swarm-go` starts them with real bots, and [MOVES-TEST.md](MOVES-TEST.md) is the test.

| | What it does |
| --- | --- |
| `Search` | Looks for somebody whom nobody sees, in a square or from where somebody was last seen. It keeps 500 guesses of where that is, and each bot flies where it rules out the most of them |
| `Escort` | Stays with a player and hits attackers. When the player is out of sight, one bot goes after them the way they went, and the others look around there. A player who stays about is seen again within a minute in 75% of simulated flights, and was in 47% before. Only those count who were named, or who hurt the player or a bot, unless the player went for them first |
| `Pack` | Several runners at once. Bots are shared out evenly, and move over when one is caught or lost |
| `Rules::swap` | Any job for longer than one bot's fireworks last: a full bot sets out before the other one has to go home |

What `swarm-moves` says about them, on kinds of land, runners and attackers that were kept apart from those they were tuned on. The marks were set before
any of it was built:

| | Simple way | This | Mark | |
| --- | --- | --- | --- | --- |
| Somebody lost is seen again within a minute | 48% | **82%** | 70%, and 20 points more | met |
| Found within 4 minutes in 3,000 by 3,000 blocks | 36%, in lanes | 41% | 10 points more | missed |
| The player lives for 90 seconds, against one to three attackers | 47%, bots beside them (16% with none) | 67% | 85%, and at most two thirds of the hits | missed: also 80% of the hits |
| Runners hit within 90 seconds | 70%, split evenly for good | 76% | 10 points more | missed |
| At least four bots on duty, over 40 minutes | 29% of the time. 80% when each goes home as it runs low | **99%** | 95% of the time | met |

**What that says.** An escort can't stop the first blow: seven in ten hits came from somebody who hadn't been hit yet, and most of them in one
fast pass. Bots that stay close make the attacker pay for it and drive off the second one. Against attackers who turn on the bots it costs bots, three to
ten in a hundred in 90 seconds.
Moving bots over pays more the longer it goes on: after 3 minutes 84% of the runners are hit against 76%.
Lanes are nearly as good at finding somebody as anything cleverer.

**How far to trust it.** Runners, attackers and bots were all written by the same hand. Everybody has 20 health, loses 5 with every blow and doesn't heal, an attacker
gives up after three, and landing is simplified. After the marks were set, the escort's attackers were made harder for every way alike. Over
islands the swap showed three faults in the scene, and each time it was flown again over new land with that one mended for every way alike: bots circled down into
lava, since the simulator has no landing code; the player flew down into the void; and bots on their way to the supplies got stuck beneath an island, which
cost 11 of 360 and 97% in place of 99%. Real bots go there by Baritone's pathfinder. A fresh reader also found 14 faults, one of them lanes that began at the
far end of the square, and everything was flown again over new land with those mended. Last, the stress test showed that a sweep climbed up to
680 blocks, which won it nothing, so now it climbs 100 at most, and all of it was flown again. The numbers are from that last time. Over all four times
the escort had 55 to 67% against 43 to 50%, and `Pack` 71 to 76% against 67 to 70%.

**In trouble.** The bots' real code, with this and `swarm-go`'s own, in a made-up Minecraft where servers stall and restart and games lag, hang and crash: in 1,000
cases of seven minutes 6 of about 3,400 bots died, and 75 cases had a fault of any kind, most of them a landing that took long. With all of it off, 1,200 cases come out exactly as they did before. How to run it is in
`storm` of the stress test, with the job `moves`.

## Journeys

The planner's own jobs don't use this. It is for a controller that sends bots over long ways: the order `travel` in [LINK.md](LINK.md).

`fly` goes straight at a point and looks half a second ahead, which is right for a fight and wrong for a mountain range. With `travel` the
bot takes off, climbs until it has clear air below and ahead, asks Baritone's own elytra pathfinder for a way, and lets that fly. From 100 blocks before the end it takes over again and
circles. In the Nether there is no room to circle, so it lands there, and `land` goes by the pathfinder too. A bot also says which server and
dimension it is in, because places in two of them have nothing to do with each other.

The code is `SwarmTrip` and `SwarmPlace`, and `SwarmProcess` hands the controls over to `ElytraProcess` and takes them back. How bots fly
for `fly`, `meet` and `glide` is the same as before, tick for tick: 280,000 simulated ticks came out identical. **An older build of this missed
its marks in the real game,** with 27 of 40 ways where 37 were needed. [FOURTH-TEST.md](FOURTH-TEST.md) says why, and is the test for this one.

## From an empty bag

A controller can also order what one needs to get anywhere from nothing: craft, smelt, wear, eat, sleep, hit a mob, use a thing on a block,
throw an eye, step into a portal, come back after dying, and look at what is around. The section "Skills" in [LINK.md](LINK.md) has all of
them. A bot does one of them, says how it went, and waits: it knows no recipe and no next step. Without an order none of it does anything.
[SIXTH-TEST.md](SIXTH-TEST.md) is the test, and `skills.py` plays most of it. **None of this has been in the real game yet.**

## What the real game says

December 22 and 23, 2026, on one Mac: Minecraft 1.21.4, view distance 20, three bots and one runner. The world is flat and empty
unless it says otherwise.

| | Touched |
| --- | --- |
| In place, planner | 17 of 20, usually after 6.7 s |
| In place, each bot on its own | 2 of 20 |
| From one camp, planner | 20 of 20, usually after 27.5 s. The flights were nearly the same, so they count for less than 20 |
| In place, planner, with the third steering change below | 20 of 20, on the same day |
| `320ca561`, in place | 19 of 20 |
| `320ca561`, three mountainsides, from a camp | 58 of 60, and nobody died in a flight |
| `bf0ec113`, flat, three mountainsides, and the runners `sly`, `low` and `dive` | 120 of 120, no wall was hit, and nobody died |

`bf0ec113` is made for delay between a game and the server. Those flights had none, so they show that it does no harm, not that it helps.
[SECOND-TEST.md](SECOND-TEST.md) says what is left, and [THIRD-TEST.md](THIRD-TEST.md) tests what goes on around the flights: landing,
`#stop`, running out of fireworks, and coming back. All eight parts met their marks on December 24, at `f4cb850a`.
[HILLSIDE-TEST.md](HILLSIDE-TEST.md) is for a fix after that, to landing beside cliffs and hillsides. It met every mark, at `63e54a62`.
[SLOW-TEST.md](SLOW-TEST.md) is for servers that stop for a moment, and for what else came out of a check of the whole fork. At `5bca6cde`
the clock was right, but a bot slid off a ledge after it had landed, and five flights ended early.
[LEDGE-TEST.md](LEDGE-TEST.md) is for the fixes to those two. At `29a91b95` neither came back, but 1 of 24 landings cost 8.3 points of health.
[BRAKE-TEST.md](BRAKE-TEST.md) is for that one, a landing in the middle of a firework. It hasn't flown yet.
[CLIFF-TEST.md](CLIFF-TEST.md) is for the version of it before.

**The next flights on a Mac** are in [mac-test/JOINED-TEST.md](../mac-test/JOINED-TEST.md): one list for all branches that are joined here.

**Why it missed three times.** In all three, one or two bots passed the runner, ended up 5 to 8 blocks behind it at the same speed, and stayed
there until the planner gave up. The third steering change below came after it, and with that the bots touched 20 of 20 on the same day.

**A fix that made it worse.** `830e2066` took it that the server sends a place every second tick, and moved a sighting that came off that
beat. It got better in simulation and worse in the game: 5 of 10 touched instead of 20 of 20. The simulation sent places every second
tick too, so it couldn't show the harm. In the recordings about six in ten places come one tick after the last, and the others two. That
is worked out from where bots looked, because the recordings don't hold when each place came. For a place that comes after one tick that
correction halves the flyer's speed: in 60% of the looks that tell the two apart, bots with it saw half the speed, and about 1% without it.
With real clocks for one server and four games the made-up sky shows the same drop: 88 of 90 without it, 26 of 90 with it. So bots go by
the ticks they measure. Before anybody corrects this again, log those ticks in the game.

**Delay between a game and the server.** Nobody has flown this over a network. In a made-up sky that carries movement, hits, fireworks and
the clock through a delayed connection, with bots in place and 32 flights each:

| | `320ca561` | Now |
| --- | --- | --- |
| No delay | 32 | 32 |
| 50 ms ping | 32 | 32 |
| 100 ms | 25 | 29 |
| 150 ms | 10 | 23 |
| 50 ms, each packet 5 ms late on average | 18 | 30 |
| 100 ms, 5 ms late | 24 | 31 |
| 50 ms, 15 ms late | 10 | 31 |
| 100 ms, 5 ms late, 1 in 100 packets lost | 19 | 21 |
| Runner 50 ms, bots 20, 100 and 150 ms, 5 ms late | 15 | 24 |
| **All nine, of 288** | **185** | **253** |

Uneven delay did most of the harm. It moves a place across a tick, and from the last two places alone the flyer then looks half as fast or
twice as fast. So its speed comes from the last eight ticks now, and its direction still from the last two places. And with an old place, a
bot close in aims up to 1.4 ticks ahead of it instead of half a tick. From a camp in made-up mountains, with six kinds of delay, bots
touched the runner in 178 of 192 flights and nobody died. Nor did anybody in 480 more there after runners that fly low, dive or
follow the rule, half of them with uneven delay: 469 were touched.

## What the simulation says

Three bots under a roof 88 blocks up, unless it says otherwise. "Touched" is the share of fights with at least one hit.

| | Touched |
| --- | --- |
| The design's rules in this simulator, same random numbers | 72.4%, exactly the design's figure |
| Bots already in place, the design's rule / with the planner | 72.4% / 99.0% |
| **Bots start together on the route, each goes straight at it** | **0%** |
| **Bots start together on the route, planner** | **100%** |
| The same, 400 blocks beside the route | 94% |
| Open sky, three bots from one camp / four | 99% / 100% |
| Two bots | 0% |
| One of three disappears | 0% |

**Three changes to the design's steering** make the difference once the bots are in place:

- A bot judges the flyer's course from its last two sightings, not over 6 ticks. Before, it was late for every turn and dive.
- It flies alongside until 3 blocks, not 8. From 8 it fell in behind the flyer, at equal speed and just out of reach.

- While it is more than 25 blocks away, it comes in twice as fast. Before, a flyer that turned found a gap that was still open. At the
  time this took 96% to 99.8% in place and 90% to 99.6% from a camp. It costs a little from 400 blocks beside the route (97% to 94%) and
  when one of four bots drops out.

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
| Flyer 2% / 5% / 10% faster than the bots | 98% / 78% / 0% |
| Flyer reacts in 1 tick instead of 5 | 98% |
| Bots see it 4 to 5 / 5 to 6 ticks late | 97% / 59% |
| Bots see 384 / 256 / 160 blocks far | 99.4% / 99% / 32% |
| Flyer sees 160 / 192 blocks far instead of 128 | 96% / 0% (the places have to be further out than it sees, see `--wide`) |
| Bots turn at most 15 / 8 degrees a tick | 77% / 39% |

The last line got worse with the new lead, from 97% and 68%. Baritone has no such limit, and in the recordings bots turn 18 degrees a tick
and more. It matters for a server that allows only slow turns.

A slower flyer, from 1.6 down to 0.5 blocks a tick, is caught every time: by the net, and by one bot that just goes for it from behind.
The planner still wants three bots for a net, also when one would do.

**What it means for the fork:**

- A bot has to steer by itself. With orders 4 times a second and no eyes of its own, touches fall to 4% in place and 22% from a camp.
- How often the planner speaks hardly matters after that. Once a second still gives 99%.
- More than one hit needs a fresher picture. At 5 to 6 ticks old there is no third hit, at 4 to 5 ticks in 25 to 49% of fights, and
  at 3 to 4 ticks in 94%.

## What is assumed

The same as in the design's simulator, which isn't in this repository: the hit rule, a flyer that always takes the best way out, no terrain, no
healing, no blocks. New here: the bots see the flyer 512 blocks far, and the flyer strays up to 20 degrees until it sees somebody
128 blocks off. The settings were tuned on other random numbers than the ones reported.

## Adding a job

Implement `Job` in `crates/planner/src/lib.rs`: how many bots it wants, which ones fit, and a plan that gives each one an order.
`tests/planner.rs` has a small one. Farming, building and fishing also need new orders in `Act` and, as the design says, claims on
areas and a record of what the chests hold. None of that is built.
