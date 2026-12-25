# The first real test

Flown on December 22, and passed: 17 of 20 with the planner, 2 of 20 without, 20 of 20 from one camp. This stays as the guide for
flying it again. [SECOND-TEST.md](SECOND-TEST.md) is what comes next.

Three bots and one flyer on your own server, with local accounts. No real accounts, no public server.

## Before the first flight

1. **The fork's branch `claude/swarm-bots`, built.** It built on the Mac on December 22 at `c8791ad1` and all 150 tests passed. What
   came after that is tests, one line of steering and the folder `swarm`, so build it again before flying.
2. **The Mac for about two hours,** with four clients in normal windows and nothing else heavy.
3. **The server's view distance at 16 or more,** better 20. At the usual 10 a bot sees 160 blocks, and touches fall from 90% to 33%.
4. **A place with free air** from y 64 to y 152, about 1,500 blocks each way. Other heights go in `--floor` and `--roof`.
5. Each player gets an **unbreakable elytra** and fireworks in the off hand and the whole hotbar, and stands under open sky. A normal
   elytra lasts about 7 minutes in the air. A flight with the planner takes 7 to 15 fireworks a player, one without it 30 to 60 with
   the way back. Refill after each run, or a bot that runs out holds everything up.
6. On a server on the same computer, `#set swarmSightDelay 0` in every game. Over a network 1 for every 50 ms of ping is about right,
   and in simulation one too many or one too few makes little difference. Nobody has flown it over a real network yet.

## Flying it

Start the program from the folder with this file, with the name of the player that runs. It needs Rust 1.85 or newer:

```
cargo run --release -p swarm-run -- Runner --start ring --flights 20
```

Then in each of the four games, the runner's too:

```
#set swarmPlanner 127.0.0.1:4747
```

It waits until all four are there, sends them up, and flies one flight after the other. After each it prints what happened, and
writes it to `flights`, with a file for the viewer. `#stop` in a game takes that player out, also while
it waits for an order. To bring it back, `#reset swarmPlanner`, wait a second, and set it again. Joining a server anew brings it
back too, if the setting is still there. `#reset swarmPlanner` alone turns it off.

**If a player doesn't come to the start of the next flight,** never teleport it into the air. [SECOND-TEST.md](SECOND-TEST.md) says how
`swarm-run` gets it back to the ground.

## The runs

1. **Look first:** `--flights 2`. Check the three numbers below before going on.
2. **In place:** `--start ring --flights 40 --how net,alone --seconds 30`. Without the net nobody gives up, so a flight would last the full minute. The planner and each bot on its own take turns. Pass at 10 touches of 20,
   and 8 more than without.
3. **From one camp:** `--start camp --flights 20`, with the full 60 seconds: it takes about 27 to get round the runner. All three wait together, 600 blocks ahead.

In a made-up sky, with Baritone's real code, the planner touched the runner in 45 of 48 flights in place and 44 of 48 from a camp.
Expect less in the real game.

## What to look at first

`swarm-run` prints these after each flight. A bad one would explain a failed test:

| | Good | Bad |
| --- | --- | --- |
| Speed | bots as fast as the runner, about 33 blocks a second | 10% slower: no touches |
| Age of what a bot sees, right to one tick | 0 to 4 ticks | over 5 |
| The bots' own count of that age | off by less than 1 | else change `swarmSightDelay` in every game |
| Turning | 18 degrees a tick or more | at 15 a fifth of the touches is gone, at 8 more than half |
