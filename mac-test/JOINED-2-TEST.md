# The second joined build: what is left for the test Mac

The branch is `claude/joined-2`. It is the first joined build with the stress test's fixes (`22830b26`), and on top of that:

- Bots brake while a firework still burns, float down when they have no speed left, stay up in deep water, land by themselves after they were cut off, hold on to a landing while the server stalls, and walk off magma and other ground that hurts.
- Three longer jobs for bots, off by default: search, escort, and swapping out to fetch new gear.
- Building no longer digs up the ground around it, and nobody slides off ice past the pool below.
- 22 smaller gaps in walking, building, picking up and saved maps.
- Baritone takes a quarter to a half of the time per tick that it took. The paths are the same.

This list goes on where [JOINED-TEST.md](JOINED-TEST.md) stops, called "the first list" below. **The marks were set on December 24, 2026, before anybody flew it.** The rules under
"How to use it" there hold here too: the parts stand in the order of how much they matter, each stands alone, only the local server with local accounts, no code changes, nothing
merged, nothing public, no marks changed.

**Fly the commit that the message to you names,** the unoptimized jar, with controller 4.2. `swarm-run` and `swarm-go` come from the same commit.
"The first build" is `22830b26`, and "today's fork" is `1.21.4` at `87d00b39`.

## What still counts from `22830b26`

- **Part 1:** all of it but 1f and 1g. 1f is C4 here, and 1g is C3 and C5. That the game starts gets looked at again in A1, because this build hooks into one new place in the game.
- **Part 2, ordinary elytra flights:** all of it. Nothing that steers a flight has changed for a player without a swarm. How a flight looks for its landing spot has, and that is I5 here.
- **Part 6, one skill at a time:** all of it. What changed there since is only how a bot swims, lands and fetches flying gear.
- **The 60 mountain flights** of SECOND-TEST. The chase is the same, tick for tick.

A result of `22830b26` that came after this list was sent counts just as well.

| Part | What | Minutes | Together | What it decides |
| --- | --- | --- | --- | --- |
| A | Bots come down whole | 160 | 2:40 | Whether the landing, braking and stress fixes can go into the fork, and whether 4.4 of part B and part H fly |
| B | Bots over long ways, with the controller | 130 | 4:50 | Whether the controller can lead bots on real ways, and be trusted after a slow server |
| C | Building leaves the ground alone, off the ice, and a normal player's day | 45 | 5:35 | Whether the building and ice fixes can go in, and whether part D flies |
| D | Bots build, farm and fish together | 175 | 8:30 | Whether the group jobs can go in |
| E | The new moves | 45 | 9:15 | Whether search, escort and swapping out work at all. They stay off by default |
| F | The known gaps | 35 | 9:50 | Whether those 22 fixes can go in |
| G | The rest of the bug hunt | 270 | 14:20 | Whether the hunt's other fixes can go in |
| H | Climb and dive | 160 | 17:00 | Whether `swarmSoar` can be on by default for bots |
| I | Less time per tick | 35 | 17:35 | Whether the speed round can go in |
| J | From an empty bag, by itself | 2.5 hours, then up to 21 more | | Whether the skills are enough for a whole game |

If a part fails, the others still count. What comes out or goes in is decided after the report, not on the Mac.

**With an hour and a half, fly A1, A2, A5 and A9. With three hours, A and C.** C needs one game only and none of the bots, so it can go first if the four games can't run.

## Part A: bots come down whole (160 minutes)

Part 3 of the first list, [LEDGE-TEST.md](../swarm/LEDGE-TEST.md), [BRAKE-TEST.md](../swarm/BRAKE-TEST.md) and [STORM-TEST.md](../swarm/STORM-TEST.md) in one, with each check once.
The set-up is that of [THIRD-TEST.md](../swarm/THIRD-TEST.md), and [storm-pack](../swarm/storm-pack) for A5.

| | What | How often | Pass |
| --- | --- | --- | --- |
| A1 | All four games start and join. Then the flat check of a new build, part 1 of THIRD-TEST. It is also STORM 1, LEDGE 4, 3a and A of SOAR-TEST | 20 flights | They start. 17 touched, nobody dies |
| A2 | Told to land on a mountainside, BRAKE 1, and the same in the middle of a chase, BRAKE 2 | 2 + 2 rounds on each of three, 48 landings | In each half: nobody dies, nobody loses more than 5 points of health, and at most 1 of 24 ends up more than 3 blocks below where it first touched the ground |
| A3 | Told to land in the middle of a chase over flat ground and over the lake of lava, BRAKE 3 and 4 | 2 + 2 rounds, 16 landings | Nobody loses more than 5 points, and 8 of 8 at the lake on dry ground |
| A4 | Beside lava without fireworks, LEDGE 3, and the hillside with full fireworks, part 6 of [HILLSIDE-TEST.md](../swarm/HILLSIDE-TEST.md) | 3 + 2 rounds, 20 landings | 20 of 20 on dry ground, nobody loses more than 5 points |
| A5 | Between pillars, STORM 2, without the rounds "before" | 6 rounds, 24 landings | 24 of 24 alive, at most 4 lose more than 5 points, nobody uses more than 40 fireworks |
| A6 | A game that drops out in the air and comes back, STORM 3 | 3 with `swarm-run`, 3 with the controller | 6 of 6 on dry ground, alive, within 60 seconds of joining |
| A7 | A nearly worn elytra, 180 blocks up, STORM 4 | 2 rounds, 8 bots | 8 of 8 land alive, with 1 point or more left on the elytra |
| A8 | Landing at sea without fireworks, STORM 7 | 2 rounds, 8 landings | 8 of 8 are at the surface two minutes later, alive, having lost no health to drowning. With new fireworks 8 of 8 are in the air within 60 seconds |
| A9 | The server and the planner go down together, STORM 8 | 3 rounds, 12 bots | 12 of 12 stand on dry ground within 90 seconds of joining, alive, with `swarm-run` still off |
| A10 | A server that stops for three seconds, LEDGE 2 | Until 3 stops count, 6 flights at most | No flight starts over, and `swarm-run` says of nobody that they died |
| A11 | A server that stops for three seconds while they land on a mountainside: as A2's first half, and stop only the server's process (`kill -STOP`, 3 s, `kill -CONT`) as the first bot touches the ground | 2 rounds on one mountainside, 8 landings | Nobody dies, nobody loses more than 5 points, and at most 1 of 8 ends up more than 3 blocks below where it first touched the ground |
| A12 | Landing on magma, with the controller, [HOT-TEST.md](../swarm/HOT-TEST.md) 1 and 2 | 3 + 1 rounds, 16 landings | 12 of 12 off the stripes and still, 4 of 4 alive in the middle of nothing but magma and in the air again. Nobody loses more than 2 points |

For each landing of A2 to A5 write down the health when the stop came, at the first touch and three seconds after it stands, and the same heights.
A miss of the 5 points in A2 or A3 stops part B's 4.4, not the rest. Stop a check at its first death or its first player in lava, and go on with the next one.

A10 met its mark at `29a91b95`, over 6 stops. It is shorter here because `swarm-run` has changed since.

## Part B: long ways, with the controller (130 minutes)

Part 4 of the first list as it stands there, 4.2 to 4.5 and 4.12, with the marks there and controller 4.2. Its check 4.4 needs A2 and A3. On top of it, from STORM-TEST:

| | What | How often | Pass |
| --- | --- | --- | --- |
| B1 | Joining again after a server was slow for minutes, STORM 5, without the one "before" | 3 | The controller never says "Is it on another server?", and the bot takes an order within 10 seconds, 3 of 3 |
| B2 | Four bots that hold side by side, STORM 6 | 2 | Each two are 10 blocks apart in height or 24 to the side |

## Part C: building leaves the ground alone, off the ice, and a normal player's day (45 minutes)

The first build could dig out the ground under and around a build, to reach a block that needs a certain side. So its `#build` checks and its part 5 were held back.
One game, no swarm. C1, C2 and C4 are [FIXES-DEC-24.md](FIXES-DEC-24.md), whose commands these are, in the world of part 0 of [FOURTH-BATCH.md](FOURTH-BATCH.md).

| | What | How often | Pass |
| --- | --- | --- | --- |
| C1 | A stair that nobody can place, B there | 1, and 1 in the first build | It pauses with "found no way to place them", and "No blocks were filled". The first build digs 6 to 8 blocks |
| C2 | A block of furnaces and one of cobblestone, C and D there | 1 each | "No blocks were filled" for the floor both times. At least 86 of 90 furnaces, and 90 of 90 cobblestone with "Done building" |
| C3 | 1g of the first list, the `#build house.schem` part of it, here and in today's fork, on a stone floor three deep like that of C1 and counted the same way | 2 each | Both build the same, "No blocks were filled" for the floor here, and it takes no more than a tenth longer |
| C4 | Off the ice into a pool, A there | 20 | 20.0f and in the water, 20 of 20 |
| C5 | The rest of 1g: `#farm 8`, `#mine 16 oak_log`, and `#goto` over 200 blocks of hills | 2 here, against the times of today's fork from 1g | The same harvested and mined, and none takes over a tenth longer. If 1g hasn't been played yet, play today's fork twice as well |

If C1, C2 or C3 digs up ground, leave out part D and say so.

## Part D: bots build, farm and fish together (175 minutes)

Part 5 of the first list as it stands there, with one mark more: in 5.2, 5.3, 5.5, 5.9 and 5.13 nothing of the ground under and around the build is dug. To count it, put
`polished_andesite` two deep under the plan and 8 blocks out on each side before the first house, and look afterwards with `fill ... glass replace air` over the same box: "No blocks were filled".
Use another world for that count, or fill the glass back. In 5.10 the soil is worked on, so it doesn't hold there.

## Part E: the new moves (45 minutes)

Parts 1 to 3 of [MOVES-TEST.md](../swarm/MOVES-TEST.md) with its marks: search, escort and swapping out, 7 runs. Its part 4, several runners at once, is not in this list.
`swarmMoves`, `swarmSoar` and `allowInventory` are on for this part only. Set all three back to `false` after it. It needs A1.

## Part F: the known gaps (35 minutes)

[GAPS-TEST.md](GAPS-TEST.md), 13 checks with their own marks, one game, no swarm. Its "old build" is the first build. If time is short, 3, 9, 10, 11 and 12 matter most: falls, drowning, giving up and mixed-up maps.

## Part G: the rest of the bug hunt (270 minutes)

Part 7 of the first list as it stands there. Where one of its checks expects what the known gaps have changed since, the mark in GAPS-TEST wins. Say which.

## Part H: climb and dive (160 minutes)

Part 8 of the first list as it stands there. It needs A1, and stops at the first death.

## Part I: less time per tick (35 minutes)

[SPEED-TEST.md](SPEED-TEST.md), 1 to 5, with its marks. *New* is the commit that the message to you names, and *old* is `22830b26`. Its 6 is C3 and C5 here. If I5 misses, the speed round comes out and the rest of this list still counts, except for the elytra checks of part G.

## Part J: from an empty bag, by itself

Part 9 of the first list, if the ten skills of its part 6 passed.

## What only simulation has seen

Hillsides: a build on a slope still has ground dug beside it in more than half of 40 simulated builds, as in today's fork, because the way to the build goes through it. That isn't a failure of part C or D, whose floors are flat.
A bot that is sent for supplies from the water, from magma or from the air without the means to fly there stays where it can live. A test of the bot covers that, and no check here does.
