# The joined build: one list for the test Mac

All of this fork's untested work is in one branch, `claude/joined`. This list takes the place of the separate tests for `claude/real-bots`, `claude/group-orders`,
`claude/survival-skills`, `claude/swarm-soar`, `claude/hunt-all` and `claude/hunt-s31`. **The marks were set on December 24, 2026, before anybody flew
or played it.** None of them may be changed after a run.

## How to use it

- **The parts stand in the order of how much they matter.** Each stands alone: stop after any of them, and what was run counts.
- **Fly the commit that the message to you names,** and write it down. Another commit of the branch is another test. Take the **unoptimized** jar
  (`baritone-unoptimized-...`), because some checks of parts 1 and 7 read names out of a stack trace.
- **"Today's fork"** below is `1.21.4` at `87d00b39`, built the same way.
- **Only the local 1.21.4 test server, with local accounts.** Nothing on a public server, no real account. No code changes, no merging, nothing public.
- **Each part names the page that says how to do its checks.** Those pages are in this branch, in `mac-test` and `swarm`. Where a page names an older build,
  an older controller or a test that has to come first, this list wins. Marks here also win over the marks there.
- **One controller for all of it:** `baritone-control` version 4.1. Versions 2, 2.1, 3, 3.1 and 4 don't count. Build it once before the games run:
  `cargo build --release`.
- **Report** for each check its number, what was counted against the mark, and pass or fail. For a miss also the recording and the game's log. If a check
  can't be done because of how the place was built, that is no failure: say so.

| Part | What | Minutes | Together |
| --- | --- | --- | --- |
| 1 | It starts, and a normal player loses nothing | 60 | 1:00 |
| 2 | Ordinary elytra flights | 55 | 1:55 |
| 3 | Bots land where it's safe | 75 | 3:10 |
| 4 | Bots over long ways, with the controller | 120 | 5:10 |
| 5 | Bots build, farm and fish together | 175 | 8:05 |
| 6 | One bot, one skill at a time | 45 | 8:50 |
| 7 | The rest of the bug hunt | 270 | 13:20 |
| 8 | Climb and dive | 160 | 16:00 |
| 9 | From an empty bag, by itself | 2.5 hours, then up to 21 more | |

The minutes are what the waits and limits add up to when things go normally. **If there are only two hours, run 1 and 2. With five, 1 to 4.**

**Not in here, because the Mac has passed it and the join can't have changed it:** the 60 flights over mountains and the other chases of
[SECOND-TEST.md](../swarm/SECOND-TEST.md). In 600 made-up flights over hills, water and lava, each with a landing, the joined bots did the same as the
swarm's own branch (`claude/swarm-ledge-landing` at `29a91b95`), tick for tick. That holds for `swarmSoar` off. Part 8 is for on.

## Part 1: it starts, and a normal player loses nothing (60 minutes)

One game, no swarm. Set up as part 0 of [FOURTH-BATCH.md](FOURTH-BATCH.md) says (10 minutes). `N.M` below is the check with that number there.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1a | The game starts, and joins the server | 1 | It does. If not, stop everything and send the crash report |
| 1b | 1.9, 1.10, 1.11: the last rockets out of reach, a flight that ends in water, a take-off on a chunk border | as there | as there |
| 1c | 1.13, 1.14: a death while clearing and while mining, in another dimension | as there | as there |
| 1d | 1.18, 1.20, 1.21: the faster pickaxe, a selection, letting go of the keys | as there | as there |
| 1e | 1.24, 1.25: a wall and a bridge that the server doesn't allow | as there | as there |
| 1f | 1.3: off the ice into a pool. It is the one of the first 27 that missed on `f851166a`, with 6 of 10. Only if the commit you fly has a new fix for it | as there | as there |
| 1g | With `swarmPlanner` empty, here and in today's fork: `#build house.schem`, `#farm 8`, `#mine 16 oak_log`, `#goto` over 200 blocks of hills | 2 each | Both do the same, and none takes over a tenth longer here |

1b to 1e are the checks of the hunt's core where another branch has changed the same code. The rest of its core counts from the run of `f851166a`.
In 1g, "the same" means the same blocks built, crops harvested and logs mined. With `swarmPlanner` empty no window opens by itself, nothing is eaten, and a dead player stays on the death screen.

## Part 2: ordinary elytra flights (55 minutes)

One game, no swarm. Every elytra flight aims a little differently now, so this is the change that most players would meet first.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 2a | The shaft on route S3-1, as in [S3-1-SHAFT.md](S3-1-SHAFT.md) | 20 flights | At most 4 of 20 take more than 62 ticks, none dies, at most 1 is hurt there |
| 2b | Routes S2-3b, H1, H7, S3-2, S3-5, S3-7, S3-8 and N1, as in the overnight run | 3 each, 24 | 23 of 24 land, nobody dies, at most 2 flights hit a wall, no rocket hits the player |

For 2b use the server, seed, recorder and settings of the overnight run, but leave `elytraFindWayOut` alone, since it's on by default now. H7 and S3-5 are
in it because the simulator hit a wall there twice in the joined build. Over 140 simulated flights that was 3 against 1 in today's fork, which can be chance.
If 2b misses only the walls, fly the same 24 with today's fork before calling it a failure.

## Part 3: bots land where it's safe (75 minutes)

Four games and `swarm-run` from this branch, set up as in [THIRD-TEST.md](../swarm/THIRD-TEST.md). Part 4 needs this one.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 3a | The flat check of a new build, part 1 of THIRD-TEST | 20 flights | 17 touched, nobody dies |
| 3b | Landing on a mountainside, part 1 of [LEDGE-TEST.md](../swarm/LEDGE-TEST.md) | 2 rounds on each of three, 24 landings | Nobody dies, nobody loses more than 5 points of health, and at most 1 of 24 ends up more than 3 blocks below where it first touched the ground |
| 3c | Beside lava without fireworks: the low cliff and the hillside, part 3 there | 1 + 2 rounds, 12 landings | 12 of 12 on dry ground, nobody loses more than 5 points |
| 3d | The hillside with full fireworks, part 6 of [HILLSIDE-TEST.md](../swarm/HILLSIDE-TEST.md), and beside a lake, as in part 6 of [SLOW-TEST.md](../swarm/SLOW-TEST.md) | 2 + 2 rounds, 16 landings | 16 of 16 on dry ground, nobody loses more than 5 points |
| 3e | A server that stops for three seconds, part 2 of LEDGE-TEST | Until 6 stops count, 12 flights at most | No flight starts over. `swarm-run` says nothing about a clock, and of nobody that they died unless the server's log says so too, and it doesn't |

3b, 3c and 3e are LEDGE-TEST with its own marks. If the Mac has passed that on `29a91b95`, fly 3a, 3c and 3d only: the joined bots land the same
in simulation, but one landing place in lava is worth a second look. For each landing, write down the health and the height at the first touch and
three seconds after it stands. Stop at the first death or the first player in lava.

## Part 4: long ways, with the controller (120 minutes)

[FOURTH-TEST.md](../swarm/FOURTH-TEST.md), whose numbers these are. Its check 1 is 3a here.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 4.2 | One bot, one way of 1,500 blocks. Look at this before going on | 2 | Both arrive and circle, unhurt |
| 4.3 | Four bots, 3,000 blocks over mountains, there and back | 40 ways | 37 of 40 arrive within 5 minutes, and nobody dies |
| 4.4 | Stop on the way, over mountains and over water | 20 landings | 20 of 20 on dry ground within 2 minutes, nobody dies, nobody loses more than 5 points |
| 4.5 | The Nether, 1,000 blocks | 20 ways | 17 of 20 land within 150 blocks of the place, and nobody burns or dies |
| 4.12 | `#set disconnectOnArrival true` in all four games, `goto all` 800 blocks, `stop`, and once more in the Nether | 2 | All four are down and still on the server, both times. Set it back to false |
| 4.6 to 4.11 | As there, if there is time | as there | as there |

Stop as it says there: at the first death, the first player in lava, or two bots in a row that take off and come straight down again.

## Part 5: bots build, farm and fish together (175 minutes)

[FIFTH-TEST.md](../swarm/FIFTH-TEST.md), whose numbers these are. It needs nobody in the air. Its check 1 is 1g here.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 5.2 | One bot builds the house. Look at this before going on | 3 | 3 of 3: all 226 right, nothing too many, within 5 minutes |
| 5.3 | Four bots build the house | 5 | 5 of 5 all right with nothing too many. The middle time is at most half of one bot's |
| 5.5 | Stop in the middle, release, and the same order again | 5 | Nothing is placed or dug from 2 seconds after the stop on, and all five houses end up right |
| 5.9 | All materials in two chests, everybody with nothing but tools | 3 | 3 of 3 right, what is left over is in the chests, everybody still has their tools |
| 5.10 | A wheat field, 10 minutes | 2 | At least 600 wheat, at most 5 blocks of soil turned to dirt, no plot ripe for 2 minutes. Then stop: nobody moves |
| 5.11 | A pond, 10 minutes | 2 | At least 60 catches, no two at one place. Then stop: no line in the water after 3 seconds |
| 5.13 | One bot builds `plans/floor.schem`: 32 slabs and 12 carpets | 2 | All 28 right, nothing too many, within 5 minutes |
| 5.14 | The same with 20 slabs in all | 2 | The controller says that it's out of `oak_slab`, not that it can't get there. After 12 more the floor is finished |
| 5.15 | In all of part 5, look for "The server puts back what I break or place" in the four logs | all | Never. Four bots at one wall get in each other's way, and that is no server that refuses |
| 5.4, 5.6, 5.7, 5.8, 5.12 | As there, if there is time | as there | as there |

`python3 swarm/plans/make.py` makes the plans and the datapack again, with `swarm:floor` to count the new one. 5.13 to 5.15 are for places where two branches got in each other's way.

## Part 6: one bot, one skill at a time (45 minutes)

Part 2 of [SIXTH-TEST.md](../swarm/SIXTH-TEST.md): `python3 swarm/skills.py PASSWORD`. The marks are in the program. Craft, sleep, eat, smelt, hit, come back after
dying, through both portals: the ten that part 9 needs come first with `--only craft,craft_table,smelt,eat,use_ground,sleep,hit,respawn,step_nether,step_end`.

## Part 7: the rest of the bug hunt (270 minutes)

Parts 0, 10, 3, 4, 5, 6, 2, 9, 8 and 7 of [FOURTH-BATCH.md](FOURTH-BATCH.md), in this order, and its marks. Each can be left out. If part 0 is still there from part 1 of this list, go on with it.
Two things are different in this build:

- `elytraFindWayOut` is on by default. In 4.3, 4.10 and 9.9 set it to what the check says, and where it says nothing, to `false`.
- "Repeat on the fix's own commit" still means the commits that it names.

## Part 8: climb and dive (160 minutes)

[SOAR-TEST.md](../swarm/SOAR-TEST.md) without A, which is 3a here: B, C, D, E and F, 105 flights, with the marks there. Off by default, so it can wait. Stop at the first death.

## Part 9: from an empty bag, by itself

Part 3 of SIXTH-TEST, only if the ten skills of part 6 passed: 5 worlds of 30 minutes. If that passes, 3 of them go on to 3 hours, and one of those to 12.

## What the marks leave open

23 of 24 flights says that at least 4 in 5 go well, at 95% confidence. 5 of 5 says at least one in two. Passing shows that nothing is badly broken, not how rarely it goes
wrong. A server over a network, other people, other mods and hours without a break come after this.
