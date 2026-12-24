# The sixth test: from an empty bag

A bot can now be told to craft, smelt, eat, sleep, hit, use a thing on a block, come back after dying and step into a portal. This tests each of
these in the real game, and then all of them together. **The marks were set on December 24, before anybody played it.** So far it only ran
without Minecraft's world: against the game's own windows and items in the tests of this branch, and for hundreds of hours in a made-up one.

Only on the local test server. It clears bags, kills players and lets one bot dig and fight for hours. Nothing in it is for a server with other
people on it.

## What it needs

- One game with a build of `claude/survival-skills`, the newest commit, survival. Nobody else on the server.
- The server with `enable-rcon=true`, a `rcon.password` and `rcon.port=25575`, on this computer only. `skills.py` refuses any other.
- For parts 1 and 2 a new flat world whose grass is at y 63 and that has strongholds, `allow-nether=true`, and in `server.properties`, before the
  world is made: `level-type=minecraft\:flat` and `generator-settings={"biome":"minecraft:plains","features":false,"lakes":false,"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":123},{"block":"minecraft:dirt","height":3},{"block":"minecraft:grass_block","height":1}],"structure_overrides":["minecraft:strongholds"]}`.
  For part 3 a normal world.
- `inactivityFpsLimit:"minimized"` in the game's `options.txt`, and a window that stays open. Otherwise the game slows down after ten
  minutes without a hand on the mouse, and `search` measures that.
- In the game: `#set swarmPlanner 127.0.0.1:4747`. Nothing else is set.
- For part 3 `baritone-brain`, built with `cargo build --release`, and its four little plans from `plans/` in the game's `schematics` folder.

## 1. Nothing is different without an order

With `swarmPlanner` empty, in this build and in the fork's 1.21.4, twice each: `#mine 16 oak_log` from the same place, `#goto` over 200 blocks
of hills, `#farm 8` on the same field, `#build` of a small plan. **Pass:** both do the same, and the times differ by less than a tenth. While it is
empty no window opens by itself, nothing is eaten, and a dead player stays on the death screen.

## 2. One skill at a time

    python3 swarm/skills.py PASSWORD

It builds each place, gives one order, and asks the server how it went: what is in the bag, which block stands there, who is still alive. It never
goes by the bot's word alone. About 40 minutes. The marks are in the program, next to each trial, and must not be changed after the first run:

| | Trials | Pass |
| --- | --- | --- |
| In a window | craft by hand, from two kinds of wood, at a table, with too little; smelt, with and without fuel; put on; throw away | all of 31 |
| With its hands | eat; put down a furnace, a torch behind a wall, a block against a chest; bucket; light a portal; fill a frame of the End; follow an eye; sleep by night and by day | all of 48 |
| Mobs | a cow, a zombie; not its own wolf or a cow with a name; come back after dying | all of 18 |
| | an enderman, from under a roof | 3 of 5 |
| On the ground | into the Nether, into the End, close itself in | all of 13 |
| Digging | a flint out of gravel; leave one block alone; nothing there; a block that can't be | all of 12 |
| What it says | about itself, about what is around it, and without holding up the game | all of 11 |
| The line breaks | while it crafts, while it eats | all of 10 |

`--only craft,sleep` plays some of them again and writes a file of its own. `VOID` means that the server refused to set the place up: that play says
nothing about the bot, and the program needs a fix. Stop when an item disappears that nobody threw away, or when it hits something it should not: those
are faults in the idea and not in a number. The rest goes on after a miss. If time is short, do `craft`, `craft_table`, `smelt`, `eat`,
`use_ground`, `sleep`, `hit`, `respawn`, `step_nether` and `step_end` first: without one of them the third part can't work.

## 3. The brain, from nothing

Only if part 2 has passed for the ten above. A new normal world for each life, `/difficulty normal`, mobs and hunger as they are, no commands in
between. In the folder of `baritone-brain`:

    ./target/release/baritone-brain live 4747 HOURS live.log

It says each new order and why. It goes by the game's ticks, so `/tick sprint` may make it faster, as long as the game keeps up.

| | What | How often | Pass |
| --- | --- | --- | --- |
| A | The first 30 minutes | 5 worlds | 4 of 5 have a stone pickaxe and have eaten cooked food; 3 of 5 have iron |
| B | 3 hours, if A has passed | 3 of those | 1 of 3 gets into the Nether |
| C | 12 hours, if B has passed | 1 | No mark. How far it gets is what we want to know |

**What to expect.** In the made-up world, over the same orders, it has iron in 7 minutes, is in the Nether after an hour, and in 23 of 40 worlds it had
the elytra within 12 hours, usually after 8 and a half. The real one has cliffs, caves, leaves, water and mobs that come round corners, so it will be slower and die
more. When it does the same thing for more than 5 minutes without getting anywhere, write down the order, the place and the last 200 lines of
`live.log`, and go on with the next world. That list is worth more than the marks.

**What the marks leave open.** 5 of 5 says that at least one in two goes well, at 95% confidence, on flat ground that was made for it. It shows
that a skill works, not how often it fails.

Known before the test: it can't close itself in where there is nothing to put a block against, and says `noway`. It can't let itself fall on purpose.
With its hand full of something else, the first hit after taking the sword is a weak one.
