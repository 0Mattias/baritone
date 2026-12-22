# The second test

The first one had a flat empty world and a runner with one fixed rule. This one goes over it again with the new steering, adds real
mountains, and then runners that are harder to foresee. One thing changes at a time, so that a miss can be explained. A program flies
every player in every stage.

**This is not proof against a human.** The runners are ways in which a person might fly, written by the same hand as the bots. A person
learns from one flight to the next, and none of these does.

| | World | Runner | Bots start | Flights | Pass |
| --- | --- | --- | --- | --- | --- |
| A | flat | the fixed rule | in place | 20 | 17 touched. **Flown on December 22: 20 of 20** |
| B | mountains | the fixed rule | in place, then from a camp | 20 + 20 | 14 touched in each, and nobody dies |
| C | flat | all ten kinds, 4 flights each | in place | 40 | 32 touched, and each kind at least once |
| D | flat | `sly`, tuned to get away | in place | 20 | 12 touched |
| E | flat | `mixed`, looks ahead, sees 320 blocks | spread out | 20 | 13 touched |
| F | mountains | all ten kinds, 3 flights each | in place | 30 | 22 touched, and nobody dies |

The marks were set before anybody flew the stage. They are lower than the simulation says, because the first real test fell short of
it. A flight in which the runner dies by itself is no touch. A bot that hits a wall and flies on is no failure, but it's counted and
printed. If C fails, D to F say little, so look at C first.

## First, the flat check

A new build flies 20 flights on the flat world before it goes anywhere else, with the commands of stage A, and passes with 17 touched.
It is there because a version that looked better in simulation touched only 5 of 10.

```
cargo run --release -p swarm-run -- Runner --start ring --flights 20 --out flights-flat
```

## Stage B, mountains

**The world.** An ordinary generated one on the local test server, view distance 20. `/locate biome minecraft:jagged_peaks` or
`stony_peaks` finds a place. Look for one with a valley or a meadow to start from, where four players can stand under open sky, and note
three numbers: the y of the lowest ground around (**G**), the y of the highest peak within about 400 blocks (**P**), and the x and z of
the start.

**Set up, once:**

```
/gamerule keepInventory true
/gamerule doImmediateRespawn true
/gamerule spawnRadius 0
/gamerule doMobSpawning false
/setworldspawn X G Z
```

With these a player that dies stands at the start again with its gear, and the next flight goes on. The gear is the same as in
[FIRST-TEST.md](FIRST-TEST.md): an unbreakable elytra, and fireworks in the off hand and the whole hotbar. No totems and no food
effects, or a crash doesn't show.

**The commands.** `--floor` is G + 15, `--roof` is P + 60 but at most 310, and `--origin` is the start, at the height P + 20:

```
cargo run --release -p swarm-run -- Runner --start ring --flights 2  --origin X,Y,Z --floor F --roof R --out flights-hills-look
cargo run --release -p swarm-run -- Runner --start ring --flights 20 --origin X,Y,Z --floor F --roof R --seconds 30 --out flights-hills-ring
cargo run --release -p swarm-run -- Runner --start camp --flights 20 --origin X,Y,Z --floor F --roof R --out flights-hills-camp
```

and in each game `#set swarmPlanner 127.0.0.1:4747` and `#set swarmSightDelay 0`, as before. `--heading DEGREES` turns the camp's
route: 0 is east, 90 is south. Point it along the mountains, not out over the sea.

The first two flights don't count. They look whether the numbers are sane, and make the server generate the land: a client that waits for
land sees no walls. For the camp, fly the route once by hand or with one more flight that isn't counted.

**What it prints.** After each flight, who hit a wall, came down or died. At the end, all of them together.

**What the real mountains said**, December 22, with the games on `723c4a1b` and `swarm-run` from `830e2066`: 20 of 20 in place, with 4 wall
hits and no deaths. From a camp 19 of 20, with 3 wall hits, and 3 bots died, so that part isn't passed. All three dived at the runner down
the same slope and hit the ground.

**What the simulation says.** The game moves a player up or down first, then along the longer of x and z, then along the other. Bots used
to look along the straight line, and clipped the edges of cliffs that they thought they had cleared. With that mended, players over
made-up mountains got hurt 4 times in 285 flights instead of 92. Those mountains were smooth heights without overhangs, trees or caves,
and nobody ever died there, so that simulation is too kind: it doesn't show what killed the three bots.

## Stages C to F, runners that are harder to foresee

The kinds are `rule`, `dodge`, `dive`, `stop`, `back`, `ram`, `weave`, `low`, `mixed` and `sly`. [README.md](README.md) says what they do
and what the simulation makes of them. Every flight prints its seed, and the same seed makes the same choices: flight 5 of `--seed 1`
is flight 1 of `--seed 5`, with the same `--style` for it. The world and the timing still differ, so the runner has the same mind again
but not the same path.

`--sight 320` is how far the game shows players at view distance 20. All four games need the new build: a runner that stops gets a new
order, `glide`, that older builds refuse.

C, D and E go on the flat world, with the same `--origin`, `--floor` and `--roof` as stage A. E needs free air for about 3,000 blocks
along `--heading`, and takes up to two minutes a flight, and about 40 fireworks a player with the way back, so it goes in two parts. Refill in between.

```
cargo run --release -p swarm-run -- Runner --start ring --flights 40 --style all --seed 1 --sight 320 --seconds 30 --out flights-kinds
cargo run --release -p swarm-run -- Runner --start ring --flights 20 --style sly --seed 101 --sight 320 --seconds 30 --out flights-sly
cargo run --release -p swarm-run -- Runner --start posts --flights 10 --style mixed --seed 201 --sight 320 --eyes screen --wide 250 --seconds 120 --out flights-posts
```

The last one goes twice, with `--seed` 201 and then 211. F goes where stage B was, with B's numbers:

```
cargo run --release -p swarm-run -- Runner --start ring --flights 30 --style all --seed 301 --sight 320 --seconds 30 --origin X,Y,Z --floor F --roof R --out flights-hills-kinds
```

At the end `swarm-run` prints how many flights ended in a touch for each kind.

## What to look at

- **Did somebody die or get hurt, and where?** The planner doesn't know the ground. Each bot avoids it by itself, looking half a second ahead.
- **Did the runner use the valleys?** Its floor is just over them, so it can dive behind a ridge. Bots that lose sight of it for two
  seconds give up.
- **Does a bot's window stutter near walls?** Boxed in, it looks in up to 204 directions a tick. It asks the game less often than
  before, but that has only been counted, not timed in the game.
- **Which kinds get away, and how?** With 4 flights each, one miss says nothing and four say a lot. Fly those seeds again before
  changing anything.
- **Does a runner die or hit a wall by itself?** `low` and `dive` come closest to the ground.
- Keep every flight's file, also the misses.
