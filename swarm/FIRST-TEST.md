# The first real test

Three bots and one flyer on your own server, with local accounts. No real accounts, no public server.

## Before the first flight

1. **The fork's branch `claude/swarm-bots`, built.** It built on the Mac on December 22 at `c8791ad1` and all 150 tests passed. What
   came after that is tests and the folder `swarm`, which Baritone's build doesn't touch.
2. **The Mac for about two hours,** with four clients in normal windows and nothing else heavy.
3. **The server's view distance at 16 or more,** better 20. At the usual 10 a bot sees 160 blocks, and touches fall from 90% to 33%.
4. **A place with free air** from y 64 to y 152, about 1,500 blocks each way. Other heights go in `--floor` and `--roof`.
5. Each player gets an elytra and a few stacks of fireworks, in the off hand first, and stands under open sky. The flyer needs enough
   health for the hits. A bot uses 7 to 15 fireworks a flight.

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
writes it to `flights`, with a file for the viewer. `#stop` in a game takes that player out. `#reset swarmPlanner` turns it off again.

## The runs

1. **Look first:** `--flights 2`. Check the three numbers below before going on.
2. **In place:** `--start ring --flights 40 --how net,alone`. The planner and each bot on its own take turns. Pass at 10 touches of 20,
   and 8 more than without.
3. **From one camp:** `--start camp --flights 20`. All three wait together, 600 blocks ahead.

In a made-up sky, with Baritone's real code, the planner touched the runner in 45 of 48 flights in place and 44 of 48 from a camp.
Expect less in the real game.

## What to look at first

`swarm-run` prints these after each flight. A bad one would explain a failed test:

| | Good | Bad |
| --- | --- | --- |
| Speed | bots as fast as the runner, about 33 blocks a second | 10% slower: no touches |
| Age of what a bot sees | 2 to 4 ticks | over 5 |
| The bots' own count of that age | off by less than 1 | else change `swarmSightDelay` in every game |
| Turning | 15 degrees a tick or more | under 8 costs a third |
