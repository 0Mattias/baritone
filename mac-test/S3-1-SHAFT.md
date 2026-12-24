Build: branch `claude/hunt-s31`, commit `3c439a84`. That is the fourth batch's build plus this one fix, kept apart because it changes how every elytra flight aims. Run it after FOURTH-BATCH.md.

### The shaft on route S3-1 (about 14 minutes a build)
Marks set on December 24, 2026, before any run.

A world of its own, not the fourth batch's: `level-seed=20260101` (not 7770001), nothing else changed from the overnight run of December 21 to 22: same recorder, view distance and settings. Client: `#set reset all`, `#elytraTermsAccepted true`, `#chatDebug true`.
20 flights, at most 40 s each. **Console:** `clear @p`, `item replace entity @p armor.chest with elytra`, `give @p firework_rocket 640`, `effect give @p instant_health 1 10`. **Client:** `#goal 1300 -200`. **Console:** `execute in minecraft:the_nether run tp @p 0.5 100 0.5`. **Client**, at once: `#elytra`. `#stop` as soon as he is past z -60 beyond x 690, or after 40 s.
Count from the recorder's ticks: from the first tick with x between 660 and 740 and z below -15 to the first one after it with z below -60. That is the tunnel at y 101, the shaft down at 698 -38 and the way out at y 90.
- **Check the set-up first:** he comes through the tunnel (y above 95 on the first of the two ticks). Flights that take another way don't count; fly until 20 do, 30 at most.
- **Pass:** at most 4 of 20 take more than 62 ticks, and none dies. **Before** (recorded, 42 flights): 21 of 42 took more, up to 134.
- **Nothing got worse:** at most 1 of the 20 is hurt between those two ticks (recorded: 0 of 42).
- If it fails, repeat on `claude/hunt-all` without this commit, 20 flights.
- **Fix:** s31, the only commit on claude/hunt-s31.
