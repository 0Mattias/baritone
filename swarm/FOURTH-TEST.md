# The fourth test: long ways, and a controller

Bots can now be sent over long ways, land, and say where they are. This tests that in the real game, with the bot controller in place of
`swarm-run`. **The marks were set on December 24, before anybody flew it.** They are still the same.

**What an older build did.** On December 24 `d7ae0a3e` flew this with version 2 of the controller. 27 of 40 ways in 3 arrived, and it needs 37. The
other 13 had two reasons, and both are fixed here:

- A game that drew one picture a second counted as gone in between, and then the controller sent all four back to the start of their way, up
  to 194 times for one bot. That was 12 of the 13.
- The pathfinder got the bots a few blocks off the ground, glided on and hit the slope in front of them. That was the other one, and most of the
  health that was lost in 4. Now a bot climbs first: 48 blocks above whatever is below it, with 160 blocks of clear air ahead. After 30
  seconds of climbing it goes in any case.

The same recordings show clocks that the server had set, and bots that dropped their way because of it. So this branch also has the fix of
[SLOW-TEST.md](SLOW-TEST.md) in it.

The local test server, four games with the new build, view distance 20, `#set swarmSightDelay 0`, and the gear of
[FIRST-TEST.md](FIRST-TEST.md): an unbreakable elytra, 64 fireworks in the off hand and the whole hotbar. Refill before every round and not
during one. Players start on the ground under open sky, and nobody is ever teleported into the air. All four are bots here, the runner too.

[LEDGE-TEST.md](LEDGE-TEST.md) comes before this one, because 4 lands by the code that it tests, `29a91b95`. If it fails, this one waits as well.
Older builds of this branch don't count: up to `3d36c850` they fly into the slope, and `507e7331` can slide off a ledge.

Keep the display awake and all four windows in sight, as in the tests before. A game that draws less than two pictures a second runs slower than
the server, and 5 minutes aren't enough for it then. If one does that all the same, write it down, with what F3 says.

The controller is version 2.1 of `baritone-control`. Version 2 doesn't count, it has the first of the two faults. Build it before the games run:
`cargo build --release`. `CONTROL` below stands for `./target/release/baritone-control run --listen 4747`. In each game, once:
`#set swarmPlanner 127.0.0.1:4747`. A line that starts with "Not so in time" means that a wait ran out, and `who` says where everybody is and what they do.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The flat check of a new build, as in [THIRD-TEST.md](THIRD-TEST.md) | 20 flights | 17 touched, nobody dies |
| 2 | One bot, one way of 1,500 blocks | 2 | Both arrive and circle, unhurt. Look at this before going on |
| 3 | Four bots, 3,000 blocks over mountains, there and back | 5 rounds, 40 ways | 37 of 40 arrive within 5 minutes, and nobody dies |
| 4 | Stop on the way, over mountains and over water | 5 rounds, 20 landings | 20 of 20 down on dry ground within 2 minutes. Nobody dies, and nobody loses more than 5 points of health |
| 5 | The Nether, 1,000 blocks | 5 rounds, 20 ways | 17 of 20 land within 150 blocks of the place, and nobody burns or dies |
| 6 | Stop on the way in the Nether | 5 rounds, 20 landings | 20 of 20 down within 3 minutes, and nobody burns or dies |
| 7 | One is taken to another dimension on the way | 3 | It gives up its way at once, the controller says so within 5 seconds, and the other three arrive |
| 8 | Hardly any fireworks | 3 | It comes down by itself, alive and on dry ground, the controller says why, and the others arrive |
| 9 | The controller is stopped on the way, and started again | 3 | All four down within 2 minutes, alive. After the start all four are back within 30 seconds, and take a new order |
| 10 | `#stop` in one game, on the ground | 3 | That one stays down and out. The other three fly |
| 11 | One game in a world of its own | 1 | The controller names it as on another server, and sends nobody there |

Stop at the first death and at the first player that lands in lava, and keep the recording and the game's log. Stop as well when two bots in
a row take off and come straight down again. The others go on after a miss. If time is short, 2, 3, 4 and 5 are the ones that matter most,
and 1 comes first whatever else is flown.

**2.** From flat, open ground at `X,Z`: `CONTROL --record second-1.jsonl -c "wait bots 1 60; goto NAME X+1500 Z; wait there 180; wait 20; who; stop; wait down 120; who"`.
In the game the bot takes off by itself, climbs about 50 blocks and more beside a mountain, looks for a way while it circles, and flies off. That
takes a few seconds.
Then back the same way. Write down how long it took: the made-up one needs 45 seconds for 1,500 blocks.

**3.** The mountains of the second test, and a place 3,000 blocks on that is over land.

```
CONTROL --record third-1.jsonl -c "wait bots 4 60; goto all X2 Z2; wait there 300; wait 20; who; goto all X1 Z1; wait there 300; wait 20; who; stop; wait down 120; who"
```

A bot has arrived when `who` says that it circles or gives a place within 120 blocks of the end. Four places are shared out round
the end, so they never circle in the same spot. One that says "can't do its job" didn't arrive, whatever the reason. Count the reasons.

**4.** The same, with `wait 40; stop` in place of the first `wait there`, and another number each round: 30, 40, 50, 60 and 70. At least one round
has to stop over a mountainside and one over a lake or the sea. Look where each one stands. With fireworks left a bot may also go up and land on
top of a cliff, that's dry ground like any other. In the made-up world, with cliffs in half of them, 5,660 stops like these all ended on dry
ground, after 25 seconds at most. One of them cost 5.4 points of health, all others 5 or less, and one bot slid down after its first touch.

**5.** Everybody goes to the Nether on foot, or is put on solid ground there with a roof of blocks over the place, so that nobody starts in lava.

```
CONTROL --record nether-1.jsonl -c "wait bots 4 60; goto all X Z; wait done 300; who"
```

`X Z` is 1,000 blocks away, somewhere else in each round. They land by themselves at the end, because there is no room to circle.

**6.** The same with `wait 20; stop; wait down 180; who` after the `goto`. Between 10 and 40 seconds, another number each round.

**7.** During a way as in 3, about 30 seconds in: `/execute in minecraft:the_nether run tp NAME X Y Z`, onto a floor in a closed room of 9 by 9 by 5
blocks that was built before. The room is there so that a bot with its elytra open can't get anywhere.

**8.** One bot with 16 fireworks in the hotbar and none in the off hand, the others full, and the way of 3. It lands with 5 left, that's
Baritone's own rule. In the joined build that rule counts the off hand too, and no longer what is in the bag beyond the hotbar. (This said 8 until the first landing fix came in. With 8 it would come down again right
where it took off, and that shows nothing about the way.)

**9.** During a way as in 3, stop the controller with Ctrl-C. Everybody's order runs out two seconds later. Once all four are down, start it again
with `-c "wait bots 4 60; goto all X1 Z1; wait there 300; who"`.

**10.** Everybody on the ground and the controller running without a script. Type `#stop` in one game, then `goto all X Z` in the controller. To take the
player back in: `#reset swarmPlanner`, and set it again.

**11.** One game leaves the server and opens a world of its own, with `swarmPlanner` still set. `who` in the controller, and then `goto all X Z`.

**What the marks leave open.** 37 of 40 with nobody dead says that at least 4 in 5 ways work, at 95% confidence, over mountains like those. It
says nothing about a server over a network, about worlds that aren't loaded as fast as this one, or about other players who don't want
the bots there.
