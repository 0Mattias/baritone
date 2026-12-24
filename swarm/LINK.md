# `swarm-link`, version 1

One JSON object on each line, UTF-8, both ways over one connection per bot. Places are `[x, y, z]` in blocks, speeds in blocks per
tick. Ticks are the server's own, 50 ms each, and **every bot has to use the same count**.

A reader skips kinds, fields and orders that it does not know. Additions like that keep the version. A change that an old reader
would get wrong raises it, and the planner refuses a bot with a higher version than its own.

## Bot to planner

| `k` | When | Fields |
| --- | --- | --- |
| `hello` | first | `v` 1, `bot` its id, `name`, `can` the orders it knows (empty means all) |
| `state` | every tick or every second one | `bot`, `t`, `p` feet, `v` speed, `look` `[yaw, pitch]`, `hp`, `gliding`, `rockets` left, `wing` durability left, `order` newest order it has, `trip` how far it is with a `travel`: `up`, `search`, `way`, `there`, `down` or `failed` |
| `saw` | whenever the server sends a new place of another player | `bot`, `t`, `other` the player's name, `p`, `gliding` |
| `touch` | its hit landed | `bot`, `t`, `other` |
| `where` | after `hello`, and when it changes | `bot`, `t`, `server` the address its game has for the server, or empty when it doesn't know, `dim` for instance `minecraft:the_nether`, `roof` whether there is rock overhead everywhere |
| `route` | about once a second while Baritone's pathfinder flies it, and once with nothing in it when that is over | `bot`, `t`, `at` up to 48 places of the way ahead. For showing, nobody steers by it |
| `cannot` | it will not follow an order | `bot`, `t`, `n` the order, `why` |
| `bye` | it stops | `bot`, `t`, `why` |

`t` in `saw` is the tick on which the player **was** there, not the tick of sending. In Baritone `swarmSightDelay` says how many ticks
that is, 2 by default, and `swarm-run` measures it. The client also smooths what it draws, so send the last place that came from the
server.

A bot that says nothing for 20 ticks is lost. When it speaks again it is taken back, without another `hello`: its game may only have stood
still for a moment. One that said `bye` or lost its connection has to say `hello`.

After a `cannot` a bot is still there. It gets no orders until its `state` shows that it can fly again, with 3 fireworks and 20 points of
elytra, and then it does. One `why` is for good: `don't know how`, for an order that the bot's version doesn't have.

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

| `act.do` | Fields | What the bot does |
| --- | --- | --- |
| `fly` | `at`, `vel`, `from` | Be at a point that is `at` on tick `from` and moves by `vel`. With `vel` zero, wait around it |
| `meet` | `other`, `at`, `vel`, `from`, `alone` | Cut that player off and hit it. Steer by its own sight, and by these fields only while it sees nothing. With `alone` true, turn in behind it instead of flying alongside; that is only for comparing, and may be left out |
| `glide` | `way` | Hold this look and light no fireworks. Only a test's runner gets it, to slow down on purpose |
| `travel` | `to`, `land`, `dim` | Go there however far it is, by Baritone's own elytra pathfinder: take off, climb clear of what is around, look for a way, fly it, and circle there. With `land` true, or under a roof, land there instead, within 150 blocks of `to`, and be done. With `dim`, only while it is in that dimension. Only for bots with `travel` in `can` |
| `land` | | Come down on dry ground. Over lava, water, the void or land that isn't loaded it first looks where a glide without fireworks would end: on open land, on land too narrow to circle over, or on a hillside, and where nothing hurts, such as magma or powder snow, if it can. If no glide ends well it goes to the nearest dry spot that nothing stands in the way of, with fireworks also up on a cliff or over a ridge. With nothing dry in sight it flies on, for as long as it has fireworks, and over the void too. When they are gone it comes down wherever it is. Under a roof Baritone's pathfinder does the landing |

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

## To the viewer

The planner writes the viewer's own `flight-stream`, version 1, so the viewer needs no change. It uses `bot`, `t`, `end` and these
events: `job` what the bot is doing, `target`, `touch`, `lost`, `net` the places the planner wants filled, and `say` for each
stage. `rockets` is sent with every tick and becomes a chart.
