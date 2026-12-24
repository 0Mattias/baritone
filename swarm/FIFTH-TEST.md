# The fifth test: building, farming and fishing together

Bots can now be given one part of a building, a plot of a field, a place at a pond or a chest. This tests that in the real game. **The marks
were set on December 24, before anybody played it.** So far it only ran without Minecraft, with made-up hands.

It needs nobody in the air, so it doesn't matter how the flying tests end. The flying code is the one of `claude/real-bots` at
`3d36c850`, with the landing fix for hillsides. Build from `cafaeab4` on this branch or later: a build from before it has the older landing and
doesn't count, because in test 8 and between the rounds somebody may well fly.

## What it needs

- The local test server, four games with this build, survival, in a flat world whose grass is at y 63, so that plans stand at y 64. By day.
- `/difficulty peaceful`, because nobody eats by itself yet. `/gamerule doDaylightCycle false`, `/gamerule doWeatherCycle false`.
- `plans/house.schem` and `plans/cottage.schem` in the `schematics` folder of every game and in the one that the controller reads (`--plans`).
- `plans/datapack` in the world's `datapacks`, then `/reload`. `/execute positioned 100 64 0 run function swarm:house` says how many blocks of a house
  with its lowest corner there are right, and how many there are that shouldn't be.
- Each game: a diamond pickaxe, axe and shovel, 32 dirt to stand on, `#set swarmPlanner 127.0.0.1:4747`. Nothing else is set.
- The controller is version 4 of `baritone-control`. `CONTROL` stands for `./target/release/baritone-control run --listen 4747 --plans FOLDER`.

A new place for every house, 40 blocks from the last. "Materials" means what `make.py` prints, for each bot 1.5 times the whole plan in the tests
with four, so that nobody runs out. What went wrong without a mark for it is written down all the same.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | Without a controller: `#build house.schem` and `#farm 8` in this build and in the fork's 1.21.4 | 2 each | Both do the same. The time differs by less than a tenth |
| 2 | One bot builds the house | 3 | 3 of 3: all 226 right, nothing too many, within 5 minutes. Look at this before going on |
| 3 | Four bots build the house | 5 | 5 of 5 all right with nothing too many. The middle time is at most half of one bot's |
| 4 | Four bots build the cottage, with stairs, a door, torches and logs | 3 | In each at least 118 of 121 right, and the controller names what it can't do. Nobody stands still for more than a minute before it says so |
| 5 | Stop in the middle, 10 seconds later release, and the same order again | 5 | Nothing is placed or dug from 2 seconds after the stop on, all five houses end up right |
| 6 | The controller is killed in the middle, and started again after 15 seconds | 3 | Nothing is placed or dug from 4 seconds after that on. After the start they finish the house |
| 7 | One is killed with `/kill` in the middle, and stays dead for 20 seconds | 3 | The others finish. Nobody works on its part in the first 2 seconds |
| 8 | One player types `#goto` in the middle, another one `#stop` | 2 each | That one leaves the swarm and does what it was told, the others finish |
| 9 | All materials in two chests, everybody with nothing but tools | 3 | 3 of 3 right. At the end, what is left over is in the chests, and everybody still has their tools |
| 10 | Four bots on a wheat field of 18 by 18 with a ditch of water in the middle and a chest, 10 minutes, `/gamerule randomTickSpeed 60` | 2 | At least 600 wheat in the chest. At most 5 blocks of soil turned to dirt. No plot stands ripe for 2 minutes. Then stop: nobody moves |
| 11 | Four bots at a pond of 14 by 10, 3 deep, rods without enchantments in a chest, 10 minutes | 2 | At least 60 catches, and no two at one place. Then stop: no line in the water after 3 seconds |
| 12 | Two build the house out of a chest, one farms and one fishes, then all four go on where there is work | 2 | The house is right, the farm and the pond give something, and nobody is idle for more than a minute while there is work |

Stop when a bot digs into a part that another is on, when an item disappears that nobody dropped, or when a tool lands in a chest. Those are
faults in the idea and not in a number. The others go on after a miss. If time is short, 1, 2, 3, 5, 9, 10 and 11 are the ones that matter most.

**2 and 3.** `CONTROL --record house-1.jsonl -c "wait bots 4 60; build house.schem 100 64 0 all; wait done 600; who"`, and the same with a name in
place of `all`. The made-up hands need 76 seconds alone and 31 with four. They know no way finding and no jumps, so expect more.

**4.** The door is two blocks and one item, but the controller asks for two. Write down every block that isn't right, with what stands there. Known
before the test: a stair or a torch can only be placed from some sides, and where a wall is already in the way of all of them it stays out.

**5.** `-c "wait bots 4 60; build house.schem 140 64 0 all; wait 20; stop; wait 10; who; release; build house.schem 140 64 0 all; wait done 600; who"`.
Watch one game's log for the 10 seconds, or count with `swarm:house` right after the stop and before the release.

**9.** `chest X Y Z` for both, before the build. Twice the materials in all, some of each in both.

**10.** Four rows of soil at most from water. The ground around it is as high as the soil. One ripe field to begin with, 128 seeds in the chest and
none in the bags. `farm X1 63 Z1 X2 64 Z2 all`. Count the wheat in the chest and the bags together.

**11.** `fish X1 63 Z1 X2 63 Z2 all`, with one rod for each and four more. A rod without enchantments takes 5 to 30 seconds for a bite, so four rods
should give about 100 in 10 minutes. The mark is lower because of the ways to the chest.

**What the marks leave open.** Five right houses out of five say that at least one in two is right, at 95% confidence, on flat ground in peace. That
shows that it works, not how often it fails. Hills, caves, mobs, hunger, other players and a server over a network come after that.
