# The second test

The first one had a flat empty world and a program flying the runner. This one adds real terrain, and then a person. One thing changes
at a time, so that a miss can be explained.

| | World | Who flies the runner | Flights | Pass |
| --- | --- | --- | --- | --- |
| A | flat, as before | the program | 20 in place | no worse than 17 of 20, with the new steering |
| B | mountains | the program | 20 in place, 20 from a camp | 10 of 20 each, and nobody dies in a wall |
| C | flat | a person | 10 from a camp, 5 without the planner | 4 of 10, and more than without |
| D | mountains | a person | 10 from a camp | no pass mark, it shows what to work on |

## What it needs

- **B and D:** an ordinary generated world on the test server, over a mountain range with peaks near y 150. `--floor` a little above the
  valleys and `--roof` about 60 above the peaks, so that both sides can hide and climb. The planner doesn't know the ground: each bot
  avoids it by itself, looking half a second ahead. That has only been tried on flat walls.
- **C and D:** a person who flies an elytra well, with a normal window, for about 30 minutes. They fly away from the bots as they like, with
  fireworks, and don't fight back.
- **The Mac** for about two hours, three bots and the runner, view distance 20, and the gear from [FIRST-TEST.md](FIRST-TEST.md).

## To build first

- `swarm-run --by-hand`: the runner's game reports where it is, and gets no orders. The flight starts when the person flies past the
  camp's side. Today the program always steers the runner.
- A count of players that hit a wall or died, in the table of flights.

## What to look at

- **How far off does the person notice the bots?** This matters most. The net goes up 180 blocks out, and in the simulation a runner that
  notices bots at 192 always gets away. With `--wide 280` it's caught in 99%, up to about 190 blocks. View distance 20 shows players up to
  320 blocks off, so a person who looks around could notice more than that.
- **How do they get out?** A person may dive, stop, or turn into a bot on purpose. The program always takes the longest way out.
- **Why did the runner get away three times in the first test?** Keep every flight's file this time, also the misses.
