# `swarm-link`, version 1

One JSON object on each line, UTF-8, both ways over one connection per bot. Places are `[x, y, z]` in blocks, speeds in blocks per
tick. Ticks are the server's own, 50 ms each, and **every bot has to use the same count**.

A reader skips kinds, fields and orders that it does not know. Additions like that keep the version. A change that an old reader
would get wrong raises it, and the planner refuses a bot with a higher version than its own.

## Bot to planner

| `k` | When | Fields |
| --- | --- | --- |
| `hello` | first | `v` 1, `bot` its id, `name`, `can` the orders it knows (empty means `fly`, `meet`, `glide` and `land`) |
| `state` | every tick or every second one | `bot`, `t`, `p` feet, `v` speed, `look` `[yaw, pitch]`, `hp`, `hurt` true when it took a hit since the line before, `gliding`, `rockets` left, `wing` durability left, `order` newest order it has, `trip` how far it is with a `travel`: `up`, `search`, `way`, `there`, `down` or `failed` |
| `saw` | whenever the server sends a new place of another player | `bot`, `t`, `other` the player's name, `p`, `gliding`. For showing, nobody steers by it: `hurt` true when they took a hit since the line before, whoever it came from. With that it also comes when they haven't moved |
| `touch` | its hit landed | `bot`, `t`, `other` |
| `hurt` | its game was told that somebody else hurt a player, itself included. Only a bot with `hurt` in `can` says it | `bot`, `t`, `other` who was hurt, `by` whom |
| `where` | after `hello`, and when it changes | `bot`, `t`, `server` the address its game has for the server, or empty when it doesn't know, `dim` for instance `minecraft:the_nether`, `roof` whether there is rock overhead everywhere |
| `route` | about once a second while Baritone's pathfinder flies it, and once with nothing in it when that is over | `bot`, `t`, `at` up to 48 places of the way ahead. For showing, nobody steers by it |
| `cannot` | it will not follow an order | `bot`, `t`, `n` the order, `why` |
| `bye` | it stops | `bot`, `t`, `why` |
| `work` | on foot, see below | `bot`, `t`, `n`, `job`, `how`, `need`, `extra`, `bag`, `room`, `rod` |
| `chest` | it has a chest open, once its contents are there and after each change | `bot`, `t`, `at`, `holds`, `room` empty slots |
| `seen` | the answer to `look` | `bot`, `t`, `id`, `what` |
| `spied` | a scout gets new chunks, see below | `bot`, `t`, `dim`, `of` up to 16 chunks |
| `met` | a scout's game shows it something new that moves or hangs on a wall | `bot`, `t`, `dim`, `of` things with `id`, `what` and `at` |
| `ground` | the answer to `scan`, one for each chunk | see [The land](#the-land) |

`t` in `saw` is the tick on which the player **was** there, not the tick of sending. In Baritone `swarmSightDelay` says how many ticks
that is, 2 by default, and `swarm-run` measures it. The client also smooths what it draws, so send the last place that came from the
server.

A bot that says nothing for 20 ticks is lost. When it speaks again it is taken back, without another `hello`: its game may only have stood
still for a moment. One that said `bye` or lost its connection has to say `hello`.

After a `cannot` a bot is still there. It gets no orders until its `state` shows that it can fly again, with 3 fireworks and 60 points of
elytra (more above y 264), and then it does. One `why` is for good: `don't know how`, for an order that the bot's version doesn't have.

When everybody has left, or most of those connected name another tick, the planner starts over with that clock. A single player whose clock is
more than 200 ticks off is refused.

A server that can't keep up sets every game's clock back, again and again, and after standing still by all that it missed. From 11 to 200 ticks
back the planner goes on as if nothing had happened: it adds what is missing to what that bot says, and takes it off again from `t`, `until`
and `from` in its orders. So every bot only ever sees its own clock, and an order's `t` can be lower than the last one's. When it was only a
packet that came late, and the clock goes forward again, so does the planner. A bot has to keep its own time in the same way.

## Planner to bot

| `k` | Fields |
| --- | --- |
| `welcome` | `v`, `bot` |
| `order` | `bot`, `n` counts up, `t`, `until`, `job`, `act` |
| `look` | `bot`, `id`, `what`. A question, not an order: the bot keeps what it is doing |
| `scan` | `bot`, `id`, `at`, `sky`, `deep`. What chunks look like, see [The land](#the-land). A question too |

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `fly` | `at`, `vel`, `from` | Be at a point that is `at` on tick `from` and moves by `vel`. With `vel` zero, wait around it |
| `meet` | `other`, `at`, `vel`, `from`, `alone` | Cut that player off and hit it. Steer by its own sight, and by these fields only while it sees nothing. With `alone` true, turn in behind it instead of flying alongside; that is only for comparing, and may be left out |
| `glide` | `way` | Hold this look and light no fireworks. Only a test's runner gets it, to slow down on purpose |
| `sweep` | `at`, `vel`, `from` | Like `fly`, and on the way there up on fireworks and down without them, where that is quicker. Only for a bot with `sweep` in `can` |
| `guard` | `other`, `off`, `at`, `vel`, `from`, `foes`, `out` | Stay `off` from that player, closely, and hit any of `foes` who is in reach. Go for the first of them, or else for the one nearest to the player, as long as they are within `out` blocks of the player. Never hit anybody else. Steer by its own sight, and by `at`, `vel` and `from` only while it doesn't see the player. Only for a bot with `guard` in `can` |
| `refill` | `at`, `rockets`, `wing`, `dim` | Fly to the chest at `at`, land near it, and take fireworks and an elytra until it has that many fireworks and an elytra with that much durability left. Then stay there. With `dim`, only while it is in that dimension. Whatever is missing there it says with `cannot`, and it looks again after a minute. When it finds no way there it lands where it is, says so, and tries again after a minute. When it only came down on the way, it goes on after two seconds, twice. Only for a bot with `refill` in `can` |
| `travel` | `to`, `land`, `dim` | Go there however far it is, by Baritone's own elytra pathfinder: take off, climb clear of what is around, look for a way, fly it, and circle there. With `land` true, or under a roof, land there instead, within 150 blocks of `to`, and be done. With `dim`, only while it is in that dimension. Only for bots with `travel` in `can` |
| `scout` | `to`, `high` | Go that way, only x and z count, in long waves high over the land and with few fireworks, no higher than about `high`, 330 by default. For a bot with `scout` in `can`. It circles while the land ahead hasn't come yet, and puts on another elytra when one is worn out. Under a roof it says `cannot` |
| `land` | | Come down on dry ground. Over lava, water, the void or land that isn't loaded it first looks where a glide without fireworks would end: on open land, on land too narrow to circle over, or on a hillside, and where nothing hurts, such as magma or powder snow, if it can. If no glide ends well it goes to the nearest dry spot that nothing stands in the way of, with fireworks also up on a cliff or over a ridge. With nothing dry in sight it flies on, for as long as it has fireworks, and over the void too. When they are gone it comes down wherever it is. In water it swims up and stays afloat until it gets another order. On ground that hurts it goes on sneaking, because magma does nothing to whoever sneaks. Under a roof Baritone's pathfinder does the landing |

- An order with a lower `n` than the last is ignored.
- After `until`, with nothing newer, the bot lands by itself. So nobody keeps flying when the planner dies.
- The same `travel` sent again carries on with the journey. One to another place starts a new one.
- When a journey can't go on, the bot says `cannot` with the reason, once, and comes down where it is.
- A bot that is cut off from its server in the middle of an order lands by itself once it is back, planner or not. Any order ends that. So does one whose game crashed: for as long as the swarm flies a player there is a file `swarm-flies-NAME.txt` in Baritone's folder, and the next game finds it.
- A bot that changes server or dimension drops its order and says `where`. Nobody seen before the change is in what it sees after it.
- `crates/pilot` is the exact rule for `fly` and `meet`. `pilot-cases.jsonl` holds examples: `me`, `act`, `eye` (what the bot
  sees itself, or null) and `now` go in, and `look`, a direction one block long, has to come out. Walls are the bot's own business.
- `sweep`, `guard`, `refill` and `hurt` are there with `#set swarmMoves true`, and `refill` only with `#set allowInventory true` as well: without it
  a bot can use no fireworks but those in its hotbar. The rule for the first two is in `crates/pilot` too, and
  `src/test/resources/swarm/moves-cases.jsonl` holds 560 examples.

```json
{"k":"hello","v":1,"bot":"bot1","name":"Dev1","can":["fly","meet","land"]}
{"k":"state","bot":"bot1","t":100,"p":[80.5,76,0.5],"v":[1.68,0,0],"look":[-90,0],"hp":20,"gliding":true,"rockets":64,"wing":431,"order":6}
{"k":"saw","bot":"bot1","t":97,"other":"Runner","p":[0.5,76,0.5],"gliding":true,"hurt":true}
{"k":"spied","bot":"bot1","t":98,"dim":"minecraft:overworld","of":[{"at":[5,0],"top":"B0oBRAdJAUYHRwdIAUMHRwFCAUMHRwdDAUIHRwdHB0U=","age":[9,0],"has":{"chest":[2,0,4,64,4,5,64,4],"oak_planks":[93,49,2,64,2,8,67,8]}}]}
{"k":"met","bot":"bot1","t":98,"dim":"minecraft:overworld","of":[{"id":412,"what":"oak_boat","at":[91,63,-4]}]}
{"k":"where","bot":"bot1","t":99,"server":"127.0.0.1:25565","dim":"minecraft:overworld","roof":false}
{"k":"order","bot":"bot1","n":6,"t":60,"until":100,"job":"2","act":{"do":"travel","to":[4000,200,-3000],"dim":"minecraft:overworld"}}
{"k":"order","bot":"bot1","n":6,"t":60,"until":100,"job":"3","act":{"do":"scout","to":[4000,0,-3000]}}
{"k":"order","bot":"bot1","n":7,"t":101,"until":141,"job":"1","act":{"do":"meet","other":"Runner","at":[0.5,76,0.5],"vel":[1.683,0,0],"from":97}}
```

## The land

For drawing it. A bot with `scan` in `can` tells what the land around it looks like. In Baritone that takes `#set swarmLand true`, and it is
off by default. It reads chunks that its game has loaded anyway, on a thread of its own that rests four times as long as it works, and
nothing at all until somebody asks.

`scan` names up to 256 chunks in `at`: `[x, z]`, chunk numbers and not blocks, or `[x, z, sum]` for one that the planner has already, with the
`sum` that came with it. Two more fields say what is wanted:

- `sky`, true if left out: every block that daylight gets to, up to 15 blocks into a cave or under water. Not for a dimension with a roof.
- `deep`, `[from, to]`: every block between these heights that isn't walled in by others. For the Nether, and for a bot in a cave.

The bot answers each chunk with a line of its own, in the order in which they were asked, when nothing more urgent waits to be sent:

| Field of `ground` | |
| --- | --- |
| `bot`, `t`, `id`, `at`, `dim` | `id` and `at` are those of the question |
| `gone` | true, and nothing else follows: that chunk isn't loaded. With `much` it is, but doesn't fit into a line. Ask for less of `deep` |
| `edge` | true when a chunk beside it wasn't loaded. What faces that side is missing then |
| `sum` | stands for the contents. When it is the `sum` that was asked with, nothing else follows |
| `low`, `high` | heights in blocks, whole sections of 16. `high` is not part of it |
| `open` | above `high` there is only air. Otherwise nothing is known of that |
| `names` | blocks as the game writes them, like `spruce_log[axis=y]`, without `minecraft:` and without what doesn't change how they look |
| `data` | what is where, see below |
| `biomes`, `where` | names, and 16 digits (from 0 to f) that choose one for each 4 by 4 columns: x fastest, then z |

`data` is base64 of zlib of pairs of numbers: how many blocks, and which. A number takes seven bits a byte, the lowest first, and the highest
bit says that more follow. Which is 0 for one that isn't seen, 1 for air, and from 2 on the place in `names`. The blocks go up from `low` to
`high` in one column, then on to the next in z, and then in x.

```json
{"k":"scan","bot":"bot1","id":3,"at":[[5,-3],[5,-2,"9f02c1aa"]]}
{"k":"ground","bot":"bot1","t":812,"id":3,"dim":"minecraft:overworld","at":[5,-2],"sum":"9f02c1aa"}
```

## Scouts

With `#set swarmScout true` a bot has `scout` in `can`. From then on it tells about every chunk that the server sends it, in `spied`, whether
it was sent out or not. It only counts. What that means is up to the planner, which sees more than one chunk (`crates/scouts`).

A chunk in `of` has

- `at`: x and z of the chunk, not of blocks.
- `top`: base64 of 32 bytes, two for each 4 by 4 columns, x first. The first is the game's map color (0 is none), the second half the
  height of the highest block over the bottom of the world.
- `age`, if anything can be told: `[from the disk, just made]`. A server lists the blocks of a section in another order when it has read
  it from its disk than when it has just made it. Two or more from the disk and none just made means that somebody was here before.
- `has`, if anything stands there that isn't plain nature: by block, for every stretch of height eight numbers: how many, how many of them
  under the open sky, and the lowest and the highest corner of the box around them, `x y z x y z`. x and z count within the chunk, y in the world.
  `+tower X` and `+shaft X` are single columns of X that stand out of the land or go down into it by 4 blocks or more.

What is buried is left out: blocks lower than the lowest ground within 6 columns. With `swarmScoutDeep` it is told too. The server sends that
anyway, but a player couldn't see it, and most servers count looking at it as cheating.

`what` in `met` is a boat, a minecart, an armor stand, an item frame, a villager, `tame wolf`, `named cow` and so on. Never a name, never what is
written on a sign, and nothing of what is in chests. Players are in `saw`, as always.

## Work on foot

For bots that build, farm and fish. A bot that can says so in `can`: `halt`, `go` and `look` always, and `build`, `farm`, `fish`, `take`,
`put` as far as it knows them. Baritone knows all of them. All places here are whole blocks, and an
area is `[lowest corner, highest corner]`, both part of it.

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `halt` | | Stop working as soon as it is safe, let go of all keys, stand there. It must not leave the swarm. In the air: like `land` |
| `go` | `to`, `near`, `high`, `gently`, `out` | Walk to within `near` blocks, up to `high` higher or lower than `to`. Without `high` that is 6, because whoever sends it may not know the ground. For a place on a map with no height at all, 4096 is any. With `gently`: true it breaks nothing on the way but what it put there itself to stand on, puts something to stand on only around the building that it worked on last, and says `stuck` if there is no way like that. With an area in `out` it goes to wherever it gets out of that first, and only the height of `to` counts |
| `build` | `file`, `corner`, `area`, `off`, `sum`, `leave`, `steps` | Make `area` as the plan in `file` says, with the plan's lowest corner at `corner`. Don't dig or put scaffolding in the areas in `off`, which are other bots'. What is in `area` and not in the plan should be air. Outside of the plan it only takes away what it has put there itself to stand on. `sum` is the CRC-32 of the planner's own copy of the file, as 8 hex digits. It may be left out. With `leave` true it doesn't go for what it has climbed on once all of it is built, and is stuck with no way, `extra` says how much that is. `steps`, at most 1000 `[x,y,z]`, is where others have put something to climb on: it takes that away like its own |
| `farm` | `area`, `seeds` | Harvest what is ripe and plant what is bare, until nothing is left to do, and pick up what falls. `area` holds the soil and the crops, at most 4096 blocks. `seeds` is the only thing to plant there, by its name. It may be left out |
| `fish` | `stand`, `water` | Stand there and fish there, until the rod is about to break, the bag is full or something else is ordered |
| `take` | `chest`, `goods` | Take exactly these out, or as many as there are and as there is room for. A barrel or a shulker box counts as a chest |
| `put` | `chest`, `keep` | Put in everything that `bag` lists but these |

- `file` is a name in the bot's own `schematics` folder, without a path. Every bot needs the same file. Blocks are never sent. A name with
  `/`, `\`, `:` or a dot in front is refused with `cannot`.
- **`job` names the piece of work.** The same `job` in a newer order means go on with it. Another one means drop the old one and begin.
- **A newer order ends the one before it, also when the bot then answers `cannot`.** This goes for `fly`, `travel` and `land` to a bot on foot too.
- After `until`, with nothing newer, or once the connection is gone, the bot halts by itself. That is 40 ticks after the last order at most.
  Only then does somebody else get its piece of work.
- `fly` and `travel` start from the ground. An order for the ground that reaches a bot in the air waits until it has landed.
- What a bot stands on while it builds is at most 3 blocks beside its `area` and 2 above, and it takes that away before it says `done`. Only
  when it finds no way like that it may put something further away, and that stays there. It never does in `off`.
- To farm, to fish and to get to a chest it only walks, and digs and places nothing on the way unless there is no other way at all.
- A bot whose player does something else, or stops it, says `bye`.
- After a `cannot` for an order on foot it goes on getting orders. Fireworks and elytra don't matter here.
- Orders on foot have no `dim`. A bot that changes server or dimension halts and drops its work, as in the air, and says `where`.

`work` says how it goes, every 10 ticks, also without an order, and at once when `job` or `how` changes. All of it is from one tick. `n` is
the newest order it has, of any kind, and `job` that of its newest order on foot. `how` is one of these:

| `how` | |
| --- | --- |
| `{"is":"going"}` | also before its first order |
| `{"is":"done"}` | |
| `{"is":"stuck","why":...}` | `out` none left of what it needs, `full` no room, `noway` can't get there, `blocked` by `who` standing at `at`, `plan` it doesn't have that file, can't read it, or has another one under that name. `cannot` says which. `nothing` is for skills |

An order on foot that it can't follow counts as `stuck` too, whether or not it also says `cannot`.

`need` (what is still to be placed) and `extra` (blocks that have to go) are about its `area` and only for `build`. `bag` is what it carries,
`room` its empty slots, `rod` how often its best rod can still be used. What it needs for itself isn't in `bag`, so nobody
has it put that away: tools, armor, bows, arrows, fireworks, food that
isn't a crop or a fish, fishing rods that are about to break, and shulker boxes that hold something. Things are counted by name, without `minecraft:`.

After a chest it says once what is in there now, before it says `done`: `{"k":"chest","bot":...,"t":...,"at":[x,y,z],"holds":{...},"room":empty
slots}`. Stuck with `full` means that not everything went in.

`look.what` is `{"at":"build","file":...,"corner":...,"area":...}`, `{"at":"crops","area":...}` or `{"at":"water","area":...}`, and `seen.what`
answers with `{"of":"build","need":...,"extra":...}`, and when `area` is all of the building and more with `"steps":[[x,y,z],...]` too, where it has put something to climb on that is still there, `{"of":"crops","ripe":...,"growing":...,"bare":...,"most":"wheat"}`, with the block that most of it is, or
`{"of":"water","water":[...],"stands":[...]}`: water with nothing over it, and dry places beside it, at most 1500 of each because a line may
have 65,536 characters. A bot that doesn't have all of the area loaded doesn't answer. One that never will, because it doesn't have the plan for
instance, answers with `{"of":"nothing","why":...}`. A look at a building can have a `sum` too.

```json
{"k":"order","bot":"bot1","n":8,"t":200,"until":240,"job":"w12","act":{"do":"build","file":"house.schem","corner":[0,64,0],"area":[[0,64,0],[4,68,4]],"off":[[[5,64,0],[9,68,4]]]}}
{"k":"work","bot":"bot1","t":210,"n":8,"job":"w12","how":{"is":"going"},"need":{"oak_planks":31},"extra":0,"bag":{"oak_planks":64},"room":30}
```

## Skills

What a bot needs to get anywhere from an empty bag. One that has them says so in `can`, each by its name, and `me` and `near` as well.
Baritone has all of them. They are orders on foot like the ones above: `job`, `until`, `work`, `cannot` and everything else said there
goes for them too. **Baritone knows no recipe, no plan and no next step.** It does one of these, says how it went, and waits.

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `mine` | `blocks`, `n`, `of`, `off` | Dig up these blocks, wherever they are in the loaded chunks, until it carries `n` of what they drop. With `of`, until it carries `n` of that alone: gravel is not always flint. None in the boxes of `off`, and nothing else there either: with `#beds` it takes the nearest, also the one that it has just put down |
| `craft` | `make`, `n`, `grid`, `at` | Lay out `grid`, row by row, 4 fields for its own hands or 9 for the crafting table at `at`, with `""` for an empty field, and take what comes out, until it carries `n` of `make` |
| `smelt` | `make`, `n`, `from`, `fuel`, `at` | Put `from` and `fuel` into the furnace at `at`, wait there and take out what is done, until it carries `n` of `make`. A blast furnace or a smoker will do. If it gets another order, what is in the furnace stays there |
| `wear` | `what`, `on` | Put that on, in place of what is there. `on` is `head`, `chest`, `legs`, `feet` or `offhand`, and may be left out for armor and shields |
| `drop` | `goods` | Throw these away. It picks them up again if it stays there, so send it at least 8 blocks on afterwards |
| `eat` | `what` | Eat one. `done` as well when it isn't hungry, with nothing eaten |
| `throw` | `what`, `look` | Use it once in the air: an ender pearl, an eye of ender, a snowball. `look` is yaw and pitch, and may be left out for wherever it looks |
| `use` | `what`, `on`, `side` | Click on the block at `on` with it: a bucket on water, flint and steel on obsidian, an eye of ender on a portal frame, or a block, which then stands on that `side`. `side` is `up`, `down`, `north`, `south`, `west` or `east`, and may be left out. Without `what` it uses the block itself, like a lever or a door. With a block and without `on` it puts that wherever there is room around it, digs some in a tunnel, and says where before `done`: `{"k":"put","what":...,"at":[x,y,z]}`. Water for the block right under its feet goes wherever it stands when something hits it on the way |
| `sleep` | `at` | Lie down in the bed there until it's morning. By day it only clicks on it, so that this is where it comes back after dying |
| `hit` | `id`, `with`, `stay` | Go after what has that number in `near` and hit it until it's gone, with `with` in its hand. With `stay` true it waits where it is, looks it in the eye, and hits it when it comes: that is for endermen, from under a roof. Once one is angry it looks at the ground, because an enderman stands still while somebody stares at it. **It never hits a player**, nor a tame animal, one with a name, or what isn't alive. An item frame is the exception, for what is in it |
| `respawn` | | Come back after dying. The dead do nothing else, and nobody comes back without this order. It also ends the credits after the End, which count as dead |
| `step` | `to` | Into the portal block at `to`, of the Nether or the End, and stand in it. Into nothing else |
| `out` | | Swim out of lava to the nearest place where it can stand, or up to where there is air. No path begins in lava, so `go` can't do that |
| `shut` | `what` | Put these blocks into every opening around it and over its head, `open` in `me` counts them. Not under its feet, where it stands on something anyway. It needs something to put them against, so out in the open it can't make a roof: dig down 3 first |

- Names are Minecraft's without `minecraft:`. In `blocks` and `grid` one with a `#` in front is a tag, like `#logs` or `#planks`. In `blocks`
  a block can have a state behind it, like `end_portal_frame[eye=false]`.
- `n` is what it carries in the end, not how many more. So the same order twice, after a lost connection for instance, does it once. `eat`,
  `drop`, `throw` and `use` have nothing to count: sent again under a new `job` they happen again.
- **`make` is one kind of thing.** `#logs` makes the planks of whatever log lies first, so name the log that goes with the planks.
- `use`, `hit` and the ones at a table, a furnace or a bed walk there first. They dig and place on the way if they have to, and so does `mine`.
- `mine` digs with whatever it has. It doesn't say that its pickaxe is too poor for the block, only that it carries no more than before.
- `step` is never `done`. When it works the bot is somewhere else, says `where`, and has dropped the order like any other.
- Whatever it wears or holds stays when the next order comes. Nothing is put back.

One more way to be stuck: `nothing`, it did what it was told and nothing came of it. The block was no place for it, the furnace makes
nothing of that, or there are monsters near the bed. `out` is for whatever it doesn't carry, `noway` also for a table, furnace, bed or target
that isn't there or that it won't touch, and for blocks that don't exist.

After an eye of ender it says where that went, before `done`: `{"k":"eye","bot":...,"t":...,"from":[x,y,z],"to":[x,y,z]}`.

`look.what` can also be:

- `{"at":"me"}`. `seen.what` has `of` `me`, `hp`, `food`, `air`, `level`, `burns`, `lava`, `wet`, `ground`, `sleeps`, `day` (ticks into the day, dark from
  13,000 to 23,000), `deep` (blocks up to the ground above its feet, 0 when it stands on it or under a tree), `open` (ways into where it stands, of 10; 0 is shut in), `worn`
  (by place: `what`, and `left` for how often it can be used), `bag` (**everything** in its 36 slots, unlike `bag` in `work`) and `tools` (one by one, with `left`). The dead answer too.
- `{"at":"near","far":24,"blocks":[...],"chunks":true,"most":256}`. `seen.what` has `of` `near` and what is within `far` blocks, 64 at most, the nearest first and at most 64 of each: `alive`
  (`id`, `what`, `p`, `hp`, `angry`, `holds`, `sees` when nothing is in between, for up to 32 blocks, and `owned` for one that is tame or has a name), `lies` (things on the ground: `id`, `what`, `n`, `p`) and `frames` (item frames with something
  in them). With `blocks`, up to 8 names, `blocks` has the places of each in all loaded chunks, whatever `far` says: `[x,y,z]`, the nearest `most`, 64 at most. With `chunks` true
  it is one place for each chunk that has any, and how many, `[x,y,z,n]`, 256 chunks at most, and `n` stops at 64. That is a map; the other is for when it is there.
  Players are in neither, they are in `saw`.

Ask for `me` and `near` as often as every 5 ticks when it matters, and for blocks every few seconds: that looks through every
chunk, so that answer comes a few ticks later. When it already looks for eight others it says `nothing`.

```json
{"k":"order","bot":"bot1","n":9,"t":300,"until":360,"job":"b7","act":{"do":"craft","make":"stone_pickaxe","n":1,"grid":["cobblestone","cobblestone","cobblestone","","stick","","","stick",""],"at":[10,64,4]}}
{"k":"work","bot":"bot1","t":331,"n":9,"job":"b7","how":{"is":"done"},"bag":{"cobblestone":13,"stick":2},"room":31}
```

## To the viewer

The planner writes the viewer's own `flight-stream`, version 1, so the viewer needs no change. It uses `bot`, `t`, `end` and these
events: `job` what the bot is doing, `target`, `touch`, `lost`, `net` the places the planner wants filled, and `say` for each
stage. `rockets` is sent with every tick and becomes a chart.
