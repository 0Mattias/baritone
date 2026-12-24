# `swarm-link`, version 1

One JSON object on each line, UTF-8, both ways over one connection per bot. Places are `[x, y, z]` in blocks, speeds in blocks per
tick. Ticks are the server's own, 50 ms each, and **every bot has to use the same count**.

A reader skips kinds, fields and orders that it does not know. Additions like that keep the version. A change that an old reader
would get wrong raises it, and the planner refuses a bot with a higher version than its own.

## Bot to planner

| `k` | When | Fields |
| --- | --- | --- |
| `hello` | first | `v` 1, `bot` its id, `name`, `can` the orders it knows (empty means `fly`, `meet`, `glide` and `land`) |
| `state` | every tick or every second one | `bot`, `t`, `p` feet, `v` speed, `look` `[yaw, pitch]`, `hp`, `gliding`, `rockets` left, `wing` durability left, `order` newest order it has, `trip` how far it is with a `travel`: `up`, `search`, `way`, `there`, `down` or `failed` |
| `saw` | whenever the server sends a new place of another player | `bot`, `t`, `other` the player's name, `p`, `gliding` |
| `touch` | its hit landed | `bot`, `t`, `other` |
| `where` | after `hello`, and when it changes | `bot`, `t`, `server` the address its game has for the server, or empty when it doesn't know, `dim` for instance `minecraft:the_nether`, `roof` whether there is rock overhead everywhere |
| `route` | about once a second while Baritone's pathfinder flies it, and once with nothing in it when that is over | `bot`, `t`, `at` up to 48 places of the way ahead. For showing, nobody steers by it |
| `cannot` | it will not follow an order | `bot`, `t`, `n` the order, `why` |
| `bye` | it stops | `bot`, `t`, `why` |
| `work` | on foot, see below | `bot`, `t`, `n`, `job`, `how`, `need`, `extra`, `bag`, `room`, `rod` |
| `chest` | it has a chest open, once its contents are there and after each change | `bot`, `t`, `at`, `holds`, `room` empty slots |
| `seen` | the answer to `look` | `bot`, `t`, `id`, `what` |

`t` in `saw` is the tick on which the player **was** there, not the tick of sending. In Baritone `swarmSightDelay` says how many ticks
that is, 2 by default, and `swarm-run` measures it. The client also smooths what it draws, so send the last place that came from the
server.

A bot that says nothing for 20 ticks is lost. When it speaks again it is taken back, without another `hello`: its game may only have stood
still for a moment. One that said `bye` or lost its connection has to say `hello`.

After a `cannot` a bot is still there. It gets no orders until its `state` shows that it can fly again, with 3 fireworks and 20 points of
elytra, and then it does. One `why` is for good: `don't know how`, for an order that the bot's version doesn't have.

When everybody has left, or the clocks of most of those connected went back by more than 20 ticks or are more than 200 off, the planner starts
over with that clock. A single player whose clock is more than 200 ticks off is refused.

## Planner to bot

| `k` | Fields |
| --- | --- |
| `welcome` | `v`, `bot` |
| `order` | `bot`, `n` counts up, `t`, `until`, `job`, `act` |
| `look` | `bot`, `id`, `what`. A question, not an order: the bot keeps what it is doing |

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `fly` | `at`, `vel`, `from` | Be at a point that is `at` on tick `from` and moves by `vel`. With `vel` zero, wait around it |
| `meet` | `other`, `at`, `vel`, `from`, `alone` | Cut that player off and hit it. Steer by its own sight, and by these fields only while it sees nothing. With `alone` true, turn in behind it instead of flying alongside; that is only for comparing, and may be left out |
| `glide` | `way` | Hold this look and light no fireworks. Only a test's runner gets it, to slow down on purpose |
| `travel` | `to`, `land`, `dim` | Go there however far it is, by Baritone's own elytra pathfinder: take off, look for a way, fly it, and circle there. With `land` true, or under a roof, land there instead, within 150 blocks of `to`, and be done. With `dim`, only while it is in that dimension. Only for bots with `travel` in `can` |
| `land` | | Come down on dry ground. Over lava, water, the void or land that isn't loaded it first looks where a glide without fireworks would end: on open land, on land too narrow to circle over, or on a hillside. If no glide ends well it goes to the nearest dry spot that nothing stands in the way of, with fireworks also up on a cliff or over a ridge. With nothing dry in sight it flies on, for as long as it has fireworks, and over the void too. When they are gone it comes down wherever it is. Under a roof Baritone's pathfinder does the landing |

- An order with a lower `n` than the last is ignored.
- After `until`, with nothing newer, the bot lands by itself. So nobody keeps flying when the planner dies.
- The same `travel` sent again carries on with the journey. One to another place starts a new one.
- When a journey can't go on, the bot says `cannot` with the reason, once, and comes down where it is.
- A bot that changes server or dimension drops its order and says `where`. Nobody seen before the change is in what it sees after it.
- `crates/pilot` is the exact rule for `fly` and `meet`. `pilot-cases.jsonl` holds examples: `me`, `act`, `eye` (what the bot
  sees itself, or null) and `now` go in, and `look`, a direction one block long, has to come out. Walls are the bot's own business.

```json
{"k":"hello","v":1,"bot":"bot1","name":"Dev1","can":["fly","meet","land"]}
{"k":"state","bot":"bot1","t":100,"p":[80.5,76,0.5],"v":[1.68,0,0],"look":[-90,0],"hp":20,"gliding":true,"rockets":64,"wing":431,"order":6}
{"k":"saw","bot":"bot1","t":97,"other":"Runner","p":[0.5,76,0.5],"gliding":true}
{"k":"where","bot":"bot1","t":99,"server":"127.0.0.1:25565","dim":"minecraft:overworld","roof":false}
{"k":"order","bot":"bot1","n":6,"t":60,"until":100,"job":"2","act":{"do":"travel","to":[4000,200,-3000],"dim":"minecraft:overworld"}}
{"k":"order","bot":"bot1","n":7,"t":101,"until":141,"job":"1","act":{"do":"meet","other":"Runner","at":[0.5,76,0.5],"vel":[1.683,0,0],"from":97}}
```

## Work on foot

For bots that build, farm and fish. A bot that can says so in `can`: `halt`, `go` and `look` always, and `build`, `farm`, `fish`, `take`,
`put` as far as it knows them. Baritone knows all of them. All places here are whole blocks, and an
area is `[lowest corner, highest corner]`, both part of it.

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `halt` | | Stop working as soon as it is safe, let go of all keys, stand there. It must not leave the swarm. In the air: like `land` |
| `go` | `to`, `near` | Walk to within `near` blocks, up to 6 higher or lower than `to`, because whoever sends it may not know the ground |
| `build` | `file`, `corner`, `area`, `off`, `sum` | Make `area` as the plan in `file` says, with the plan's lowest corner at `corner`. Don't dig or put scaffolding in the areas in `off`, which are other bots'. What is in `area` and not in the plan should be air. Outside of the plan it only takes away what it has put there itself to stand on. `sum` is the CRC-32 of the planner's own copy of the file, as 8 hex digits. It may be left out |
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
| `{"is":"stuck","why":...}` | `out` none left of what it needs, `full` no room, `noway` can't get there, `blocked` by `who` standing at `at`, `plan` it doesn't have that file, can't read it, or has another one under that name. `cannot` says which |

An order on foot that it can't follow counts as `stuck` too, whether or not it also says `cannot`.

`need` (what is still to be placed) and `extra` (blocks that have to go) are about its `area` and only for `build`. `bag` is what it carries,
`room` its empty slots, `rod` how often its best rod can still be used. What it needs for itself isn't in `bag`, so nobody
has it put that away: tools, armor, bows, arrows, fireworks, food that
isn't a crop or a fish, fishing rods that are about to break, and shulker boxes that hold something. Things are counted by name, without `minecraft:`.

After a chest it says once what is in there now, before it says `done`: `{"k":"chest","bot":...,"t":...,"at":[x,y,z],"holds":{...},"room":empty
slots}`. Stuck with `full` means that not everything went in.

`look.what` is `{"at":"build","file":...,"corner":...,"area":...}`, `{"at":"crops","area":...}` or `{"at":"water","area":...}`, and `seen.what`
answers with `{"of":"build","need":...,"extra":...}`, `{"of":"crops","ripe":...,"growing":...,"bare":...,"most":"wheat"}`, with the block that most of it is, or
`{"of":"water","water":[...],"stands":[...]}`: water with nothing over it, and dry places beside it, at most 1500 of each because a line may
have 65,536 characters. A bot that doesn't have all of the area loaded doesn't answer. One that never will, because it doesn't have the plan for
instance, answers with `{"of":"nothing","why":...}`. A look at a building can have a `sum` too.

```json
{"k":"order","bot":"bot1","n":8,"t":200,"until":240,"job":"w12","act":{"do":"build","file":"house.schem","corner":[0,64,0],"area":[[0,64,0],[4,68,4]],"off":[[[5,64,0],[9,68,4]]]}}
{"k":"work","bot":"bot1","t":210,"n":8,"job":"w12","how":{"is":"going"},"need":{"oak_planks":31},"extra":0,"bag":{"oak_planks":64},"room":30}
```

## To the viewer

The planner writes the viewer's own `flight-stream`, version 1, so the viewer needs no change. It uses `bot`, `t`, `end` and these
events: `job` what the bot is doing, `target`, `touch`, `lost`, `net` the places the planner wants filled, and `say` for each
stage. `rockets` is sent with every tick and becomes a chart.
