# The second test

The first one had a flat empty world and a runner with one fixed rule. This one goes over it again with the new steering, adds real
mountains, and then runners that are harder to foresee. One thing changes at a time, so that a miss can be explained. A program flies
every player in every stage.

**This is not proof against a human.** The runners are ways in which a person might fly, written by the same hand as the bots. A person
learns from one flight to the next, and none of these does.

**What has been flown**, all on December 22:

| Version | World | Flights | Touched | Died |
| --- | --- | --- | --- | --- |
| `723c4a1b` | flat, in place | 20 | 20 | 0 |
| `830e2066`, withdrawn | flat, in place | 10 | 5 | 0 |
| Games on `723c4a1b`, `swarm-run` from `830e2066` | mountains, in place | 20 | 20 | 0 |
| The same | mountains, from a camp | 20 | 19 | 3 bots |
| Cliff fix with the old sight, put together by hand | flat, in place | 10 | 10 | 0 |
| The same | mountains, from a camp | 20 | 20 | 0, and no wall was hit |

The last set shows that the cliff fix builds with the game and flies, over the same slope as the three deaths and still low. It doesn't
show that dives are safe. With 0 deaths in 20 flights the real rate can still be 14%. If the three deaths were in three flights, going
from that to none happens by luck about once in nine times. It says nothing about levelling off, which it didn't have.

**What comes next**, with `320ca561` or later, in this order:

| | World | Runner | Bots start | Flights | Pass |
| --- | --- | --- | --- | --- | --- |
| A | flat | the fixed rule | in place | 20 | 17 touched |
| B | mountains, three places | the fixed rule | from a camp | 3 x 20 | 14 touched in each 20, and nobody dies in 60 |
| D | flat | `sly`, tuned to get away | in place | 20 | 12 touched |
| G | mountains | `low`, then `dive` | in place | 10 + 10 | 14 touched, and nobody dies |
| C | flat | all ten kinds, 4 flights each | in place | 40 | 32 touched, and each kind at least once |
| E | flat | `mixed`, looks ahead, sees 320 blocks | spread out | 20 | 13 touched |
| F | mountains | all ten kinds, 3 flights each | in place | 30 | 22 touched, and nobody dies |

The marks were set before anybody flew the stage. They are lower than the simulation says, because the real test has fallen short of it
before. A flight in which the runner dies by itself is no touch. A bot that hits a wall and flies on is no failure, but it's counted and
printed.

**What `320ca561` still has to show.** That levelling off costs no touches in the game: that is A, and the touches in B. And that no dive is
deadly: that is the 60 flights in B.

- **Why 60:** with no death in 60 flights the real rate is below 5%, at 95% confidence. 100 flights would say below 3%, and 149 below 2%.
- **Why three places:** 20 flights from one camp are nearly the same flight. Fly the slope where the three died, and two other
  mountainsides. The 60 flights only say something about mountains like those.
- **What counts:** only flights of one version. The 20 that were flown with the cliff fix alone don't, and a change to how bots fly starts
  the count again.
- **If somebody dies:** stop, and read the flight's file first. If nothing is changed, it takes 93 flights with only that one death to say
  below 5%.
- **What counting can't show:** whether levelling off is better than the cliff fix alone. In simulation that would take hundreds of
  flights. The files show it more directly: how far a bot had fallen in one go when it was close to the ground.

**Why `sly`, `low` and `dive` first.** `sly` tries hardest to get away, so if it's caught on the flat, the other kinds are likely to be.
`low` and `dive` pull the bots down to the ground, which is where they die. `ram`, `stop` and `back` can wait: in simulation those flights
are over in 1 to 3 seconds. With `320ca561`, over three made-up mountains with 36 flights of each kind in place, all 360 ended in a touch
and nobody died, so only the game can tell the kinds apart now.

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

**What killed them.** While a glide sinks faster than half a block a tick, the game adds up how far it has fallen, and the first touch with
the ground hurts for all of it, however lightly. A dive of 25 blocks is enough to die. The bots brushed the slope because they looked
ahead along a straight line, and the game doesn't move a player that way: it goes up or down first, then along the longer of x and z,
then along the other. The made-up sky didn't count falls, so nobody could die there. It does now, and the bots that were flown die in it
the same way: at full health, 50 to 70 blocks from the runner, on a slope that they thought was clear.

**What changed.** Bots look along the way the game moves them, and level off for a moment when they have fallen more than 8 blocks and the
ground is near, which starts the count again. Close along the side of a made-up mountain, a bot had fallen 210 blocks by the game's
count before, and never more than 10 now.

**What the simulation says.** From the camp over 8 made-up mountains with rough ground and trees, and then in place and from the camp over
24 of them:

| | Flights | Touched | Hurt | Damage in all | Died |
| --- | --- | --- | --- | --- | --- |
| As flown, 8 mountains, not all of its flights finished | 62 | 52 | 142 times | 1,675 | 16 |
| Looking along the game's way, the same 8 | 96 | 96 | 4 times | 29 | 0 |
| And levelling off, the same 8 | 96 | 96 | 10 times | 42 | 0 |
| Looking along the game's way, 24 mountains | 480 | 480 | 23 times | 139 | 0 |
| And levelling off, 24 mountains | 480 | 480 | 38 times | 152 | 0 |

So the look does nearly all of it. In about 1,000 other flights it still left 2 dead by a fall, and levelling off none in about 700, which is
too few to tell apart by counting. The deaths as flown are more than in the game, because these mountains are steeper. They have no
overhangs or caves, and land is always loaded.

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

The last one goes twice, with `--seed` 201 and then 211. G and F go where stage B was, with B's numbers:

```
cargo run --release -p swarm-run -- Runner --start ring --flights 10 --style low --seed 401 --sight 320 --seconds 30 --origin X,Y,Z --floor F --roof R --out flights-hills-low
cargo run --release -p swarm-run -- Runner --start ring --flights 10 --style dive --seed 501 --sight 320 --seconds 30 --origin X,Y,Z --floor F --roof R --out flights-hills-dive
cargo run --release -p swarm-run -- Runner --start ring --flights 30 --style all --seed 301 --sight 320 --seconds 30 --origin X,Y,Z --floor F --roof R --out flights-hills-kinds
```

At the end `swarm-run` prints how many flights ended in a touch for each kind.

## What to look at

- **Did somebody die or get hurt, and where?** A fall and a wall look different in the file: a fall ends on the ground, a wall doesn't. The planner doesn't know the ground. Each bot avoids it by itself, looking half a second ahead.
- **Did the runner use the valleys?** Its floor is just over them, so it can dive behind a ridge. Bots that lose sight of it for two
  seconds give up.
- **Does a bot's window stutter near walls?** Boxed in, it looks in up to 204 directions a tick. It asks the game less often than
  before, but that has only been counted, not timed in the game.
- **Which kinds get away, and how?** With 4 flights each, one miss says nothing and four say a lot. Fly those seeds again before
  changing anything.
- **Does a runner die or hit a wall by itself?** `low` and `dive` come closest to the ground.
- Keep every flight's file, also the misses.
