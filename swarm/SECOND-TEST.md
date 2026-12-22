# The second test

The first one had a flat empty world. This one goes over it again with the new steering, and then adds real mountains. One thing changes
at a time, so that a miss can be explained. A program flies the runner in every stage. The stages with runners that act less
predictably come after these two.

| | World | Flights | Pass |
| --- | --- | --- | --- |
| A | flat, as before | 20 in place | 17 of 20 touched, no worse than before |
| B | mountains | 20 in place, 20 from a camp | 14 of 20 touched in each, and nobody dies in any of the 40 |

The marks were set before anybody flew. A flight in which the runner dies by itself is no touch. A bot that hits a wall and flies on
is no failure, but it's counted and printed.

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

**What the simulation says.** With Baritone's real code over made-up mountains up to 90 and 150 blocks high, 285 flights before and 285
after bots learned to look around corners the way the game moves them:

| | Before (`830e2066`) | Now |
| --- | --- | --- |
| Touched | 281 of 285 | 283 of 285 |
| Hurt by a wall, all four players together | 92 times | 4 times |
| Damage in all | 366 | 8 |
| Died | 0 | 0 |

The game moves a player up or down first, then along the longer of x and z, then along the other. Bots used to look along the straight
line, and clipped the edges of cliffs that they thought they had cleared. The mountains were smooth heights without overhangs, trees or
caves, and land that was always loaded. Expect worse. A wall hit in the real game now deserves a look at the flight's file.

## What to look at

- **Did somebody die or get hurt, and where?** The planner doesn't know the ground. Each bot avoids it by itself, looking half a second ahead.
- **Did the runner use the valleys?** Its floor is just over them, so it can dive behind a ridge. Bots that lose sight of it for two
  seconds give up.
- **Does a bot's window stutter near walls?** Boxed in, it looks in up to 204 directions a tick. It asks the game less often than
  before, but that has only been counted, not timed in the game.
- Keep every flight's file, also the misses.
