# The trap test: somebody logs out in the middle of a fight

**The marks were set on December 24, before anybody tried it.** Nothing here has run in the real game. Its server's code was asked what it does, in a test
without a game, and the rest is simulated.

What it takes: the local server with four bots, `Runner`, and a second test account for `Runner` that logs out and back in: with offline accounts on
the local server a second name will do. `resistance` off. All 128 files of `swarm-trap plans FOLDER` in the `schematics` folder of every bot. One bot has 128
obsidian and 256 cobblestone, a netherite pickaxe with Efficiency V, all have a mace with Density V, a chestplate, Feather Falling IV and a spare elytra.

The trap waits for the strike order of the fight. Until that is in, part 5 is flown with `meet` and tells nothing about kills.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | `Runner` logs out in flight, 5 times, on the ground, 3 times, dies, 2 times, is teleported 1,000 blocks away, 2 times | 12 | `gone` says the right thing 12 of 12 times |
| 2 | `Runner` comes back after each logout | 8 | Within 1.8 blocks of `p`, and inside of the room that the cage has, 8 of 8 |
| 3 | The server is stopped and started while `Runner` is there | 2 | No bot says `left` |
| 4 | A cage around a logout on the ground, 20 and 40 blocks up | 3 of each | 8 of 9 stand within 3 minutes, with every block right, and no bot dies |
| 5 | `Runner` comes back into it: stares, flies up, digs, 3 times each, one totem | 9 | 6 of 9 killed before it is out. No bot dies |
| 6 | It comes back, and logs out again at once | 3 | The bots wait again, and the cage still stands |
