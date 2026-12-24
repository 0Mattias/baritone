# Fourth batch: one run of the bug hunt's fixes, joined

Marks set on December 24, 2026, before any run. The 180 commits below (24 branches, and 12 after they were joined) have only ever run against stand-ins and unit tests, never in the real game. This is their first time in it, all together.

- **This run: only parts 0 and 1**, about an hour, after every other test that is queued. The other parts and S3-1-SHAFT.md wait. Part 2 isn't in it, so for 1.1 and 1.3 nothing shows yet that the old build fails there: say so in the report. If a check of part 1 fails, repeat it as "If something fails" says. Merge nothing, whatever comes out.
- **Build:** branch `claude/hunt-all` at `f851166a`, the first one that passes GitHub's build and tests. It is 446133f0, which the rest of this page names, plus a change to two unit tests. If the branch has moved, still use this commit and say so. Exactly this commit plus the recorder is fine. Take the **unoptimized** jar (`baritone-unoptimized-...`): three checks read names out of a stack trace, and the normal jar scrambles them.
- **If digging goes wrong** (1.8, 1.20, 1.21 b, 2.4 against 6.14, 5.13, or he starts on a block and leaves it again and again), two commits are the first to take out for a repeat. They are the last two from upstream and change how every dig is aimed. First `ef38202d` (ef38202d3b04609a60e5d606720a0d7384cd0a40, our follow-up), then `ac7a93cd` (ac7a93cde4779f1581126db607e21bb3145afdbd, upstream's ea818699). `git revert ef38202d` stops at one test file, `src/test/java/baritone/TestWorld.java`: keep that as it is on the branch. `git revert ac7a93cd` then goes through. In a local build only: say so in the report, don't push it.
- **Old build**, for part 2 and for repeats: `c11cd653` (c11cd6534a6c2350d3a6594a164349c391fe441c), and only for repeats of round 2 `199dbb39` (199dbb397f0baab1f710375be0f66db51ac29ca7, the branch before round 2), also unoptimized, also with the recorder.
- **Where:** the local 1.21.4 test server only, one game window (only 9.6 needs two), a test copy of the game folder. A program does everything. Nobody touches the window meanwhile.
- **No code changes, no merging, nothing public, nothing upstream.**
- **How it works:** run every check once on the joined build. Only a check that fails is repeated on other builds, see the end.
- **Order:** as on the page. Part 1 is the "must pass" core. After that the run can be cut short after any part. Part 10 is the newest code: it stands between 7 and 8 only because 8 closes the game. If time is short, do it right after part 1 (it needs the wall of 1.24 and nothing else). Nothing in a later part is needed for an earlier one.

| Part | What | Checks | Game start | Minutes |
|---|---|---|---|---|
| 0 | World, files, settings | | | 10 |
| **1** | **The core: what kills, destroys, loses the map or hangs** | **27** | **1** | **62** |
| 2 | Six of them on the old build, for comparison | 6 | 2 (old build) | 20 |
| 3 | Walking, falls, water, traps | 24 | 3 | 33 |
| 4 | Elytra | 13 | 3 | 33 |
| 5 | Mining, farming, one job after another | 16 | 3 | 33 |
| 6 | Building | 16 | 3 | 39 |
| 7 | Commands and waypoints | 12 | 3 | 8 |
| **10** | **Round 2** | **31** | **3** | **55** |
| 8 | World border, portals, a mod's dimension | 3 | 3 | 7 |
| 9 | What needs its own start of the game | 11 | 4 to 14 | 43 |

159 checks, 14 starts of the game, together about 5 3/4 hours. The minutes are what the waits and limits add up to if things go normally; a check that hangs costs its whole limit.

What needs more than commands. All of it works on the Mac without installing anything and without a password:

| Needed for | What | How |
|---|---|---|
| 1.25, 1.26, 2.6, 10.30 | an answer time of 100 ms | `python3 -I delay.py 50` (lies beside this list) passes `127.0.0.1:25566` on to the server on 25565, 50 ms each way. Join that address, and the usual one afterwards. **Check the set-up first:** the server list shows about 100 ms for it. If the server isn't on 25565: `delay.py 50 25566 <port>` |
| 1.24, 1.25 | a place where he may not build | `spawn-protection=16` from the start. It does nothing while `ops.json` is empty, `op Nobody1` turns it on, `deop Nobody1` off |
| 9.4, 10.27 | a server that hangs | `kill -STOP` and `kill -CONT` to its process id |
| 1.12 | a slow server | `tick rate 12`, back with `tick rate 20` |
| 10.5 | a place that nobody may enter | `enable-command-block=true` and one command block |
| 8.2, 10.29 | worlds of a mod or a second nether | the data pack out of `make_files.py`, before the server's first start |

How to read it:

- Blocks marked **console** are server console commands, one a line, no slash. `@p` is the only player. Blocks marked **client** are typed into the client's chat. Several on one line, each in its own quotes, are sent in that order.
- Times like `(1 s)` are waits. After a `tp` to a new place wait 3 s, so that the ground is there, also where it isn't written.
- "Chat" is `latest.log`. Many marks need lines that only `chatDebug` writes, so it stays on all the time.
- Counting: `fill A B stone replace dirt` answers "Successfully filled N block(s)", or "No blocks were filled" for 0. It changes the scene, so it always comes last. Reading the blocks with the recorder is just as good. `clear @p diamond 0` counts items ("Found N matching item(s)") and takes none.
- **CLEAN** stands before most checks. It means, **client:** `#stop`, `#sel clear`, `#set reset all`, `#chatDebug true`, then **console:** `gamemode survival @p`, `clear @p`, `effect clear @p`, `kill @e[type=!player]`, `effect give @p instant_health 1 4 true`. So each check starts with all settings at their default (breaking and placing allowed), except `chatDebug`.
- **WALK** means CLEAN, then **client:** `#allowBreak false`, `#allowPlace false`.
- **Check the set-up first** means that the set-up could turn out differently in the real game. Look at it before the check. If it's wrong, mend it and write down how. That is no failure of the bot.
- **Nothing got worse** marks a check that the old build passes too. It can only show harm, not that the fix works.
- **Weak** marks a check that the old build passes often. A miss counts, a pass proves little.
- Every check ends with `#stop`. If a check runs past its limit, `#stop`, note it as failed, go on. If the player dies where no mark expects it, note it as failed and go on: he respawns at once and keeps his things.
- **Fix** names the branch without `claude/hunt-`, the commit, and the number that the check has in that branch's report. "Moved" means: same scene, other place, because two scenes overlapped.

## Part 0: the world and the files (about 10 minutes)

A new flat world, not the one from THIRD-BATCH.md: scenes overlap. Standard superflat, overworld, no structures. The ground's top block is at y -61, so the player stands at y -60. If it's another height, stop and tell me: too many scenes hang on it.

`server.properties`: `level-name=fourth-batch`, `level-type=minecraft\:flat`, `level-seed=7770001`, `generate-structures=false`, `gamemode=survival`, `difficulty=peaceful`, `spawn-protection=16`, `enable-command-block=true`, `allow-flight=true`, `view-distance=12`, `online-mode=false`, `allow-nether=true`. Move `ops.json` away before the start, so that nobody is an op, and back when all is done. The seed is for the nether, which stays a normal one. Client: render distance 8, `pauseOnLostFocus:false`, `autoJump:false`.

**Move the bot's saved map of this server address away** (`baritone/<address as typed>` in the test copy, and `baritone/127.0.0.1` with 25566 in its name). The address is the same as last time and the world isn't, so it would lead him to blocks that aren't there. Also start with an empty `baritone/settings.txt`.

Before the server starts for the first time, run `python3 -I make_files.py <server folder>/fourth-batch <game folder>`. It writes a data pack (a mod-like dimension for 8.2, a second nether for 10.29) and `filter.json` (for 7.9). It, `count.py` and `delay.py` have to lie beside this list.

`python3 -I count.py r.X.Z.bcr` says how many chunks a file of the saved map holds. `<cache>` below is `baritone/<address as typed>/minecraft/overworld_384/cache` in the test copy.

**console**, once:
```
gamerule randomTickSpeed 0
gamerule doDaylightCycle false
gamerule doWeatherCycle false
gamerule doMobSpawning false
gamerule doFireTick false
gamerule naturalRegeneration false
gamerule keepInventory true
gamerule doImmediateRespawn true
gamerule commandBlockOutput false
time set noon
weather clear
scoreboard objectives add barrels minecraft.custom:minecraft.open_barrel
scoreboard objectives add smoker minecraft.custom:minecraft.interact_with_smoker
scoreboard objectives add mslab minecraft.mined:minecraft.oak_slab
scoreboard objectives add msand minecraft.mined:minecraft.sand
scoreboard objectives add mdeep minecraft.mined:minecraft.deepslate
scoreboard objectives add mcarpet minecraft.mined:minecraft.red_carpet
scoreboard objectives add mfurnace minecraft.mined:minecraft.furnace
scoreboard objectives add ufurnace minecraft.used:minecraft.furnace
scoreboard objectives add chests minecraft.custom:minecraft.open_chest
scoreboard objectives add glide minecraft.custom:minecraft.aviate_one_cm
scoreboard objectives add rockets minecraft.used:minecraft.firework_rocket
scoreboard objectives add apples minecraft.used:minecraft.golden_apple
execute in test:hollow run time query gametime
execute in test:second run time query gametime
```
The last two must answer with a time. If one says that the dimension is unknown, the data pack isn't loaded: leave out 8.2 or 10.29 and go on.

## Part 1: the core (about 62 minutes, start 1)

If only one part is run, this one. The game starting at all is the first result: one fix hooks into a new place in the game, and a wrong name there would stop the start.

**console**, once. The ground must be loaded before anything can be set there:
```
forceload add 0 400 31 447
forceload add 96 96 111 111
forceload add 396 396 407 405
forceload add 428 96 438 104
forceload add 515 98 521 102
forceload add 4000 -4 4042 6
forceload add 4200 -3 4212 5
forceload add 4300 0 4308 2
forceload add 4496 0 4511 15
forceload add 0 2400 80 2414
forceload add 0 2592 95 2687
forceload add 0 1690 15 1711
forceload add 0 3000 31 3015
forceload add 0 3100 31 3101
forceload add 0 40 15 47
forceload add 0 3696 31 3759
forceload add 0 20000 15 20015
forceload add 0 25200 31 25231
forceload add 0 26590 31 26610
execute in minecraft:overworld run forceload add 288 -16 352 16
execute in minecraft:the_nether run forceload add 288 -16 352 16
```
(10 s)

### 1.1 The last step down before a drop
WALK. **Console:**
```
fill 0 -51 400 3 -51 400 stone
setblock 4 -52 400 stone
setblock 5 -53 400 stone
fill 0 -46 420 2 -46 420 stone
setblock 3 -47 420 stone
setblock 4 -48 420 stone
setblock 5 -49 420 stone
setblock 6 -50 420 stone
setblock 7 -51 420 stone
fill 7 -51 421 13 -51 421 stone
```
- **a, the end.** For x = 0.3, 0.4, 0.5, 0.6, 0.7, twice each. **Console:** `effect give @p instant_health 1 5`, `tp @p <x> -50 400.5 -90 0`, (3 s). **Client:** `#goto 5 -52 400`, (6 s). **Console:** `data get entity @p Pos`. **Client:** `#stop`
- **b, the bend.** The same five x, twice each. **Console:** `effect give @p instant_health 1 5`, `tp @p <x> -45 420.5 -90 0`, (3 s). **Client:** `#goto 13 -50 421`, (8 s). **Console:** `data get entity @p Pos`. **Client:** `#stop`
- **Pass:** a: 10 of 10 at y -52 with x from 5.0 up to 6.0. b: 10 of 10 at y -50 with x from 13.0 up to 14.0. Never at y -60.
- **Before:** a: at least 8 of 10 lie on the ground at y -60, the others hang at x 6.0 to 6.3. b: at least 3 of 10 on the ground. Check 2.1 looks at that.
- **Fix:** edges d9d8bb99 (7a, 7b).

### 1.2 The water bucket while the player looks around
WALK. **Console:**
```
setblock 100 -42 100 stone
fill 97 -60 97 103 -58 103 air
fill 97 -61 97 103 -61 103 stone
item replace entity @p hotbar.0 with water_bucket
```
Three times, **console:** `effect give @p instant_health 1 4 true`, `tp @p 100.5 -41 100.5 -90 0`, (3 s). **Client:** `#blockFreeLook true`, `#goto 106 -60 100`. Don't touch the mouse.
- **Look at:** `data get entity @p Health`, `execute if items entity @p hotbar.0 water_bucket`.
- **Pass, each:** there within 20 s, 20.0f, "Test passed".
- **Before:** falls 19 blocks, 4.0f.
- **Fix:** falls 6da5588d (F1).

### 1.3 Off the ice into a pool
WALK. A platform of packed ice, a ledge 8 below its edge with a hole in it, and one block of water 11 further down. **Console:**
```
fill 396 -42 396 405 -42 405 packed_ice
fill 406 -50 399 407 -50 401 stone
setblock 406 -50 400 air
setblock 406 -61 400 water
```
Ten times, with X Z = 396.5 396.5, 396.5 400.5, 396.5 404.5, 399.5 396.5, 399.5 404.5, 402.5 396.5, 402.5 400.5, 402.5 404.5, 405.5 396.5, 405.5 404.5. **Console:** `effect give @p instant_health 1 4 true`, `tp @p X -41 Z`, (3 s). **Client:** `#goto 406 -61 400`, (15 s). **Console:** `data get entity @p Health`
- **Pass:** 20.0f and in the water, ten of ten.
- **Before:** lands on the ledge 8 down, 5 damage, 6 of 10 in the simulation. Check 2.3 has to show it.
- **Fix:** falls 371c26b4 (F2).

### 1.4 Down from a scaffolding tower
WALK. **Console:**
```
fill 4300 -60 1 4300 -53 1 scaffolding[distance=0]
tp @p 4300.5 -52 1.5 -90 0
```
(3 s) **Check the set-up first:** all 8 still stand, he's on top. **Client:** `#goto 4308 -60 1`, at most 30 s, `#stop`. **Console:** `data get entity @p Health`
Then back up and over to a wall, **console:**
```
fill 4303 -60 0 4306 -53 2 stone
item replace entity @p hotbar.0 with dirt 64
tp @p 4300.5 -52 1.5 -90 0
```
(3 s) **Client:** `#allowPlace true`, `#goto 4305 -52 1`, at most 30 s. **Console:** `data get entity @p Health`, and last of all `fill 4300 -60 1 4300 -53 1 air replace scaffolding`
- **Pass:** first arrives with full health and the last line says 8. Second arrives without damage.
- **Before:** first "No path". Second falls off the tower.
- **Fix:** rules 3fcb93b5 (R3).

### 1.5 A tripwire trap
CLEAN, then **client:** `#allowPlace false`. **Console**, the scene:
```
fill 4200 -60 -3 4212 -57 5 stone
fill 4200 -60 1 4212 -59 1 air
setblock 4206 -60 0 tripwire_hook[facing=south,attached=true]
setblock 4206 -60 2 tripwire_hook[facing=north,attached=true]
setblock 4206 -60 1 tripwire[north=true,south=true,attached=true]
setblock 4206 -60 -2 dispenser[facing=up]{Items:[{Slot:0b,id:"minecraft:arrow",count:64}]}
```
- **Check the set-up first:** `setblock 4206 -60 1 air`, (1 s), then `data get block 4206 -60 -2 Items` has to say 63. If not, mend it. Then place everything again, starting with `fill 4200 -60 -3 4212 -57 5 stone`, and look that it says 64.

**Console:** `item replace entity @p hotbar.0 with iron_pickaxe`, `tp @p 4201.5 -60 1.5 -90 0`, (3 s). **Client:** `#goto 4211 -60 1`, at most 90 s
- **Look at:** position, `data get block 4206 -60 -2 Items`, `execute if block 4206 -60 1 tripwire`.
- **Pass:** arrives, still 64 arrows, "Test passed".
- **Before:** breaks the wire, 63 arrows.
- **Fix:** rules a83bb099 (R2).

### 1.6 A candle in a low corridor, and sculk shriekers
CLEAN, then **client:** `#allowPlace false`. **Console:**
```
fill 4000 -60 0 4012 -57 2 stone
fill 4000 -60 1 4012 -59 1 air
setblock 4006 -60 1 candle
fill 4030 -60 -4 4042 -57 6 stone
fill 4030 -60 -2 4042 -57 4 air
fill 4036 -60 -2 4036 -60 2 sculk_shrieker
item replace entity @p hotbar.0 with iron_pickaxe
tp @p 4001.5 -60 1.5 -90 0
```
(3 s) **Client:** `#goto 4011 -60 1`, at most 30 s, `#stop`. **Console:** `tp @p 4031.5 -60 0.5 -90 0`, (3 s). **Client:** `#goto 4041 -60 0`, at most 30 s. Every second, **console:** `execute if block 4036 -60 0 sculk_shrieker[shrieking=true]` and the same for z -2, -1, 1, 2.
- **Pass:** both arrive, no "taken too long" in chat, no shrieker ever shrieks.
- **Before:** "taken too long" over and over at the candle, never arrives. Straight over the shrieker at z 0, and it shrieks.
- **Fix:** rules 7ec013d7 (R1).

### 1.7 Out of a water shaft
WALK. **Console:**
```
fill 515 -60 98 521 -52 102 stone
fill 518 -59 100 518 -52 100 water
tp @p 518.5 -58 100.5
```
(1 s) **Client:** `#goto 520 -51 100`
- **Pass:** at 520 -51 100 within 10 s.
- **Before:** "No path found", stays under water. Take him out within 15 s (`tp @p 520.5 -51 100.5`), or he drowns.
- **Fix:** water d23088f9 (W6).

### 1.8 Digging while standing in water
WALK, then **client:** `#allowBreak true`. **Console:**
```
fill 428 -61 96 438 -58 104 oak_planks
fill 430 -60 100 430 -58 100 air
setblock 430 -60 100 water
tp @p 430.5 -60 100.5
```
(3 s) **Client:** `#goto 434 -57 100`
- **Look at:** position and time, then `fill 428 -61 96 438 -58 104 stone replace oak_planks`.
- **Pass:** there within 20 s, no "taken too long", count 390 (3 of 393 dug).
- **Before:** still in the hole after 60 s, "This movement has taken too long" again and again, count 393.
- **Fix:** water 0c3b9fa5 (W2).

### 1.9 The last rockets are out of reach
CLEAN, then **client:** `#elytraTermsAccepted true`. "Take off" from here on means: **console** `tp @p 0.5 100 2600.5`, **client** at once `#elytra`. **Check the set-up first:** he falls and glides within 3 s.
- **a. Console:** `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 8`, `item replace entity @p inventory.10 with firework_rocket 64`. **Client:** `#allowInventory false`, `#goal 6000 2600`, take off. Wait for "Done :)", at most 2 min. **Console:** `clear @p firework_rocket 0`
- **Pass, a:** one "Emergency landing", "There are 64 more fireworks", "Done :)", no line "no fireworks", and 69 found. **Before:** "no fireworks" again and again, 64 found, no "Done :)".
- 69 means that he lights exactly 3. If only this number misses, by one or two, report it as "number only" and don't repeat the check on other builds.
- **b, in the off hand.** CLEAN, `#elytraTermsAccepted true`. **Console:** `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p weapon.offhand with firework_rocket 64`. **Client:** `#goal 800 2600`, take off, at most 2 min. **Console:** `data get entity @p Pos`, `clear @p firework_rocket 0`
- **Pass, b:** "Done :)" within 150 blocks of 800 2600, fewer than 64 found, no "Emergency landing". **Before:** "Emergency landing" at once, 64 found.
- **Fix:** elytra-gear 39367df8 (G1).

### 1.10 A flight that ends in the water
CLEAN, then **client:** `#elytraTermsAccepted true`, `#elytraAutoJump false`. **Console:**
```
fill 10 -60 2610 71 -53 2671 glass
fill 11 -60 2611 70 -53 2670 water
item replace entity @p armor.chest with elytra
item replace entity @p hotbar.0 with firework_rocket 64
```
**Client:** `#goal 6000 2600`, take off, (3 s). **Console:** `tp @p 40.5 -56 2640.5`, (60 s), `data get entity @p Air`, `data get entity @p Health`, `data get entity @p Pos`
- **Check the set-up first:** he must still be in the pool (x 11 to 71, z 2611 to 2671).
- **Pass:** Health 20, Air 100 or more, "Coming up for air until you stop me" once in chat.
- **Before:** Air 0 after 15 to 20 s, dead before 40 s.
- **Fix:** elytra-gear 7e416771 (G2), changed by 1d160bf1. The mark was Air 250 or more: since then he only swims up when Air is down to 250, so that the keyboard works in between.
- **After it, console:** `fill 10 -60 2610 71 -53 2671 air`

### 1.11 A take-off right on a chunk border
WALK, then **client:** `#elytraTermsAccepted true`, `#elytraChatSpam true`, `#elytraAutoJump true`. **Console:**
```
fill 0 30 2400 80 30 2414 stone
fill 16 60 2400 60 60 2414 stone
effect give @p resistance infinite 4 true
item replace entity @p armor.chest with elytra[unbreakable={}]
```
5 times, **console:** `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 18.5 61 2407.5`, (3 s). **Client:** `#goal 3000 2407`, `#elytra`. As soon as he glides (`data get entity @p FallFlying` = 1b) the try is over: `#stop`. While he doesn't, `#proc` once a second.
- **Check the set-up first:** he jumps off at x 16 towards x 15. If he takes another edge, start nearer to x 16.
- **Pass:** 5 of 5 glide within 30 s. `#proc` is never at "Waiting for elytra path" for more than 5 s.
- **Before:** 5 of 5 stand at "Waiting for elytra path" until `#stop`.
- **Fix:** elytra-path 3fc1858e (C1).

### 1.12 Up and down steps in a worn elytra
The server runs at 12 ticks a second, as a busy one does. Moved to z 26600. WALK. **Console:**
```
fill 4 -60 26595 20 -60 26605 stone
fill 5 -59 26595 19 -59 26605 stone
fill 6 -58 26595 18 -58 26605 stone
fill 7 -57 26595 17 -57 26605 stone
fill 8 -56 26595 16 -56 26605 stone
fill 0 -60 26594 24 -50 26594 stone
fill 0 -60 26606 24 -50 26606 stone
item replace entity @p armor.chest with elytra
scoreboard players set @p glide 0
tick rate 12
```
Ten times, **console:** `tp @p 0.5 -60 26600.5`, (3 s). **Client:** `#goto 24 -60 26600`, at most 20 s. **Console:** `data get entity @p Pos`. Last, `scoreboard players get @p glide`, `tick rate 20`
- **Pass:** at the goal 10 of 10, glide 0. **Before:** glide over 0.
- **Fix:** flight2 00d747a5 (V1).

### 1.13 A death while clearing, in another dimension
The same scene at the same place in both worlds: 360 planks here, 360 netherrack in the nether. CLEAN. **Console:**
```
execute in minecraft:overworld run fill 290 69 -5 345 69 5 stone
execute in minecraft:overworld run fill 301 70 -1 340 72 1 oak_planks
execute in minecraft:the_nether run fill 290 69 -5 345 69 5 stone
execute in minecraft:the_nether run fill 290 70 -5 345 75 5 air
execute in minecraft:the_nether run fill 301 70 -1 340 72 1 netherrack
execute in minecraft:overworld run spawnpoint @p 295 70 0
give @p diamond_pickaxe
give @p diamond_axe
execute in minecraft:the_nether run tp @p 296 70 0
```
(5 s) **Client:** `#sel clear`, `#sel 1 301 70 -1`, `#sel 2 340 72 1`, `#sel cleararea`, (8 s). **Console:** `kill @p`, (60 s). **Client:** `#resume`, (5 s). **Console:** `execute in minecraft:the_nether run tp @p 296 70 0`, (5 s). **Client:** `#resume`, at most 240 s
- **Check the set-up first:** some netherrack is gone before the kill, and he stands at 295 70 0 in the overworld after it.
- **Look at:** chat, his position until the last `tp`. Last, **console:** `execute in minecraft:overworld run fill 301 70 -1 340 72 1 glass replace oak_planks` and `execute in minecraft:the_nether run fill 301 70 -1 340 72 1 glass replace netherrack`
- **Pass, all:** "I was building in another dimension" once after the death and once after the first `#resume`; within 3 blocks of the spawn until the `tp`; "Done building" in the nether; 360 planks counted in the overworld; "No blocks were filled" in the nether.
- **Before:** no line, he walks to the planks and digs; fewer than 360.
- **Fix:** dimension 0e945db1 (D1).

### 1.14 A death while mining, in another dimension
CLEAN. **Console:**
```
give @p diamond_pickaxe
execute in minecraft:the_nether run fill 335 70 3 337 70 3 ancient_debris
execute in minecraft:the_nether run tp @p 296 70 0
```
(5 s) **Client:** `#mine ancient_debris`, (2 s). **Console:** `kill @p`, (20 s), `data get entity @p Pos`. **Client:** `#proc`
- **Pass:** "I was mining in another dimension" once, within 3 blocks of 295 70 0, `#proc` shows no mine.
- **Before:** more than 10 blocks away or digging.
- **Fix:** dimension f98aa5ab (D2).

### 1.15 A selection left in the nether
CLEAN. **Console:**
```
give @p diamond_pickaxe
execute in minecraft:overworld run fill 301 70 -1 340 72 1 oak_planks
execute in minecraft:overworld run setblock 299 70 3 dirt
execute in minecraft:the_nether run tp @p 296 70 0
```
(5 s) **Client:** `#sel clear`, `#sel 1 301 70 -1`, `#sel 2 340 72 1`. **Console:** `execute in minecraft:overworld run tp @p 296 70 0`, (5 s). **Client:** `#sel 1 299 70 3`, `#sel 2 299 70 3`, `#sel cleararea`, at most 20 s, `#stop`. **Console:** `execute in minecraft:overworld if block 299 70 3 air`, then `execute in minecraft:overworld run fill 301 70 -1 340 72 1 glass replace oak_planks`, then `execute in minecraft:the_nether run tp @p 296 70 0`, (5 s). **Client:** `#sel clear`. **Console:** `execute in minecraft:overworld run tp @p 296 70 0`
- **Pass, all:** "Done building" within 20 s, the dirt is gone, 360 planks counted; back in the nether `#sel clear` answers "Removed 1 selections".
- **Before:** it goes on with the planks, fewer than 360.
- **Fix:** dimension 2aa12982 (D3).

### 1.16 The bed and the chest you want to get to
CLEAN. **Console:**
```
setblock 10 -60 1700 white_bed[facing=east,part=foot]
setblock 11 -60 1700 white_bed[facing=east,part=head]
setblock 10 -60 1705 chest
tp @p 0.5 -60 1700.5
```
(3 s) **Client:** `#wp clear bed`, `#wp save bed 11 -60 1700`, `#wp goto bed`, (15 s). Read the position. **Client:** `#find @ 10 -60 1705`, `#path`, (15 s)
- **Look at:** both positions, `execute if block 11 -60 1700 white_bed`, `execute if block 10 -60 1705 chest`.
- **Pass:** within 1 block of each, "Test passed" twice.
- **Before:** the bed is dug up. For the chest use `#goal 10 -60 1705` there, which is what a click on the result of `#find` sent: dug up too.
- **Fix:** commands b157e39c (1).
- Leave the bed for 7.1. **Console:** `setblock 10 -60 1705 air`

### 1.17 The chest under an item
CLEAN. The diamond can't be picked up, so he has to try. **Console:**
```
tp @p 2.5 -60 3000.5
(3 s)
setblock 8 -60 3000 chest
summon item 8.5 -59.125 3000.5 {Item:{id:"minecraft:diamond",count:1},PickupDelay:32767s,Age:-32768s}
```
(1 s) **Client:** `#pickup`, (30 s). **Console:** `execute if block 8 -60 3000 chest`, `data get entity @p Pos`. **Client:** `#stop`. **Console:** `kill @e[type=item]`, `setblock 8 -60 3000 air`, then the same once more with soul sand:
```
tp @p 2.5 -60 3010.5
(3 s)
setblock 8 -60 3010 soul_sand
summon item 8.5 -59.125 3010.5 {Item:{id:"minecraft:diamond",count:1},PickupDelay:32767s,Age:-32768s}
```
(1 s) **Client:** `#pickup`, (30 s). **Console:** `execute if block 8 -60 3010 soul_sand`, `data get entity @p Pos`
- **Check the set-up first:** `data get entity @e[type=item,limit=1,sort=nearest,x=8,y=-59,z=3000] Pos` says y about -59.125.
- **Pass:** "Test passed" twice, and he stands on it both times (x 8 to 9, y about -59.125).
- **Before:** the block is dug out.
- **Fix:** mine-farm 9c171791 (1).

### 1.18 The faster pickaxe that gets nothing out
CLEAN. **Console:**
```
tp @p 0.5 -60 3100.5
(3 s)
item replace entity @p hotbar.0 with iron_pickaxe
item replace entity @p hotbar.1 with stone_pickaxe[enchantments={levels:{"minecraft:efficiency":4}}]
setblock 5 -60 3100 diamond_ore
setblock 10 -60 3100 diamond_ore
setblock 15 -60 3100 diamond_ore
```
(1 s) **Client:** `#mine diamond_ore`, (30 s), `#stop`. **Console:** `clear @p diamond 0`, `clear @p`, `tp @p 20.5 -60 3100.5`, `item replace entity @p hotbar.0 with stone_pickaxe`, `setblock 25 -60 3100 diamond_ore`, (1 s). **Client:** `#mine diamond_ore`, (15 s)
- **Pass:** 3 diamonds and no "No usable tool" in the first run, exactly one "No usable tool" in the second.
- **Before:** 0 diamonds, no line.
- **Fix:** mine-farm 422460b5 (3). The `tp` before the second run is mine: after the first he may be exploring.
- **After it, console:** `fill 5 -60 3100 25 -60 3100 air`

### 1.19 A field in the way
WALK. A sunken field with one stone to step on. **Console:**
```
fill 4500 -61 0 4510 -61 10 air
fill 4500 -62 0 4510 -62 10 farmland[moisture=7]
fill 4500 -61 0 4510 -61 10 wheat[age=7]
setblock 4500 -61 5 air
setblock 4500 -62 5 stone
```
Ten times, **console:** `tp @p 4497.5 -60 1.5 -90 0`, (3 s). **Client:** `#goto 4505 -61 1`, at most 20 s each. Last, **console:** `fill 4500 -62 0 4510 -62 10 stone replace dirt`
- **Pass:** ten arrive, "No blocks were filled".
- **Before:** about 5 blocks (3 to 8).
- **Fix:** rules c38b7621 (R5).
- **After it, console:** `fill 4500 -61 0 4510 -61 10 air`, `kill @e[type=item]`

### 1.20 #sel contract
Moved from z 0 to z 40. CLEAN. **Console:** `fill 0 -60 40 4 -56 44 dirt`, `tp @p -2.5 -60 42.5`, (3 s). **Client:**
```
#sel 1 0 -60 40
#sel 2 4 -58 44
#sel contract a up 10
#sel cleararea
(60 s)
```
`#stop`, `#sel clear`. **Console:** `fill 0 -60 40 4 -56 44 stone replace dirt`
- **Pass:** 90 to 100 (of 125: only one layer may go).
- **Before:** 50 or less.
- **Fix:** upstream a8962a2d (1).

### 1.21 Letting go of the keys
Moved from z 3000 to z 3700. CLEAN. **Console:**
```
tp @p 8.5 -60 3702.5 -90 20
(3 s)
item replace entity @p hotbar.0 with stone 64
item replace entity @p hotbar.1 with stone 64
item replace entity @p hotbar.2 with diamond_pickaxe
```
- **a, 3 rounds. Console:** `fill 6 -60 3700 30 -54 3712 air`, `tp @p 8.5 -60 3702.5 -90 20`. **Client:** `#sel clear`, `#sel 1 10 -60 3700`, `#sel 2 13 -58 3704`, `#sel fill stone`, as soon as the third block is placed `#stop`, (1 s). Then **console:**
```
clone 6 -61 3700 30 -54 3712 6 -61 3740
execute as @p if predicate {"condition":"minecraft:entity_properties","entity":"this","predicate":{"flags":{"is_sneaking":true}}}
(10 s)
execute if blocks 6 -61 3700 30 -54 3712 6 -61 3740 all
```
- **b, 3 rounds.** The same with `fill 10 -60 3700 20 -58 3704 stone` after the first `fill`, and `#sel 2 20 -58 3704`, `#sel cleararea` in place of the last two client lines, `#stop` after the third block is gone.
- **c, once.** a again, but `#goto ~ ~ ~` instead of `#stop`, (1 s), and only the sneaking test.
- After each, press W for a second (the key, not the bot).
- **Check the set-up first:** `#stop` has to come while it places from one spot. If he's walking at that moment the round doesn't count, repeat it.
- **Pass:** the sneaking test says "Test failed" all 7 times, the comparison "Test passed" all 6 times, and W moves him at normal speed after each.
- **Before:** "Test passed" for sneaking (a), the keys are dead, blocks go on being placed or dug.
- **Fix:** keys 17500447 (A).

### 1.22 Another goal after #pause, 3 rounds, Z = 5000, 5300, 5600
CLEAN, then **client:** `#rightClickContainerOnArrival false`. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`. X is `data get entity @p Pos`.
Each round, **console:** `tp @p 0.5 -60 Z.5`, (3 s). **Client:** `#goto 3000 Z`, (3 s). **Console:** `execute at @p run setblock ~-10 ~ ~ crafting_table`. **Client:** `#pause`, (0.5 s), `#goto crafting_table`, (0.5 s), `#resume`. Read X twice a second for 20 s, `#stop`. **Console:** `execute at @p run fill ~-3 ~ ~-3 ~3 ~ ~3 air replace crafting_table`
- **Pass:** 3 of 3: X never more than 4 over what it was at `#resume`, and beside the table within 15 s.
- **Before:** X first grows by more than 40.
- **Fix:** control 699de0f7 (C1).

### 1.23 A #pause and what was asked for last
CLEAN. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`
- **a, 3 rounds, Z = 9800, 9900, 10000. Console:** `tp @p 0.5 -60 Z.5`, (3 s), `setblock -20 -60 Z diamond_ore`. **Client:** `#goto 3000 Z`, (2 s), `#pause`, (1 s), `#mine diamond_ore`, (1 s), `#goto 60 Z`, (1 s), `#resume`, (25 s). **Console:** `data get entity @p Pos`, `execute if block -20 -60 Z diamond_ore`. **Client:** `#stop`
- **Pass, a:** 3 of 3: X between 59 and 62, "Test passed". **Before:** the ore is gone, X near -20.
- **b, once. Console:** `tp @p 0.5 -60 10200.5`, (3 s). **Client:** `#pause`, `#forcecancel`, (0.5 s), `#goto 30 10200`, (12 s). Read X. **Client:** `#pause`, disconnect in the menu, join again, (5 s), `#paused`
- **Pass, b:** X between 29 and 32, then "Baritone is not paused". **Before:** X stays 0.5, then "Baritone is paused".
- **Fix:** orders fa41b97d (O1), ec543db1 (O3).

### 1.24 A wall that the server doesn't let him break
CLEAN, then **client:** `#allowPlace false`. **Console:** `setworldspawn 600 -60 100`, `op Nobody1`, `tp @p 600.5 -60 100.5`, (3 s), `fill 605 -60 84 605 -58 116 stone`, `fill 605 -60 112 605 -58 112 air`, `give @p iron_pickaxe`. **Client:** `#goto 610 -60 100`, at most 60 s. **Console:** `data get entity @p Pos`, `execute if block 605 -60 100 stone`
Then the opposite, outside of the protected place, **console:** `tp @p 650.5 -60 100.5`, (3 s), `fill 655 -60 100 655 -45 100 sand`. **Client:** `#mine 16 sand`, at most 60 s. **Console:** `clear @p sand 0`
- **Check the set-up first:** `ops.json` names Nobody1 and not the player.
- **Pass:** at 610 -60 100 within 40 s, "The server puts back what I break" once in chat, the wall whole. Then 16 sand, and no second such line.
- **Before:** still digging at the same two blocks after 60 s.
- **Fix:** refused fa64f9f6 (X1).
- Leave the wall for 10.4. Leave Nobody1 an op for 1.25.

### 1.25 A bridge that the server takes back
Moved to z 20000. Needs an answer time of 100 ms: start `python3 -I delay.py 50`, disconnect, join `127.0.0.1:25566`. CLEAN. **Console:** `setworldspawn 7 -60 20002`, `fill 0 100 20000 4 100 20004 stone`, `fill 11 100 20000 15 100 20004 stone`
5 times: disconnect and join again (else he still remembers the blocks from the last try). **Console:** `clear @p`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p hotbar.1 with cobblestone 64`, `tp @p 1.5 101 20002.5`, (3 s). **Client:** `#chatDebug true`, `#goto 13 101 20002`, at most 60 s, then `#proc`, `#stop`. **Console:** `data get entity @p Pos`
- **Pass:** never falls, 5 of 5, and by himself he comes to an end within the 60 s: "The server puts back what I break or place here" once in each try, `#proc` says "No process in control".
- **Before:** falls at the first block.
- **Fix:** bridges 11282c57 (2), and dedd7a21 for the end of it. The second half of the mark is mine: the report's build went on trying for ever, dedd7a21 cured that (6 of 6 in the simulation at 446133f0).
- **After it, console:** `deop Nobody1`, `setworldspawn 0 -60 0`

### 1.26 Furnaces with the camera turned away
Moved to z 25200. The same slow connection. CLEAN. **Console:**
```
gamemode creative @p
tp @p 12.5 -60 25222.5 90 0
(3 s)
fill 10 -60 25200 14 -60 25200 furnace[facing=south]
item replace entity @p hotbar.0 with furnace 64
scoreboard players set @p ufurnace 0
```
**Client:** `#blockFreeLook true`, `#sel 1 10 -60 25200`, `#sel 2 14 -60 25200`, `#sel copy 10 -60 25200`, `#sel paste 10 -60 25220`, at most 30 s. **Console:** `scoreboard players get @p ufurnace`, `gamemode survival @p`
- **Pass:** "Done building", ufurnace 5. **Before:** more than 5, not done. If the old build gives 5 too, the answer was too quick and the check says nothing.
- **Fix:** builder2 fe7f963e (6).
- **After it:** CLEAN, disconnect, stop delay.py, join the usual address again.

### 1.27 Leaving saves the map, last because it closes the game
CLEAN. **Check the set-up first:** there is no `<cache>/r.9.9.bcr` yet. Disconnect in the menu, join again, wait 45 s (the first timed save is at 30 s). **Console:** `tp @p 4700 -60 4700`, (10 s), `tp @p 0 -60 0`, (10 s). Disconnect in the menu, (5 s), quit the game. All of it within 9 minutes of joining.
- **Pass:** after the disconnect the log has "mc.world unloaded unnoticed!", "Started saving the world in a new thread" and "Saving region 9,9 to disk", and `python3 -I count.py <cache>/r.9.9.bcr` is at least 100. Write the number down, 9.1 needs it.
- **Before:** none of the three lines, no file.
- **Fix:** map 05b759ae and c884db34 (1).

**Resets, console:** `forceload remove all`, `execute in minecraft:the_nether run forceload remove all`, `worldborder get` (has to say 59999968), `setworldspawn 0 -60 0`, `deop Nobody1` ("Nothing changed" is fine).

## Part 2: six of them on the old build (about 20 minutes, start 2, c11cd653)

This isn't a test of the fork. It shows whether the scenes catch the fault at all, and it gives the three times that parts 3, 6 and 10 compare with. Use a second copy of the game folder, made after part 0 and without a saved map, so that the old build can't touch the new one's map. If you're short of time, 2.1 to 2.3 are the ones that matter.

**Console:**
```
forceload add 0 400 31 447
forceload add 396 396 407 405
forceload add -16 992 15 1007
forceload add 380 12000 520 12000
```
(5 s)

### 2.1 The step down again
Check 1.1, a and b, word for word (the scene is still there).
- **Expected:** a: at least 8 of 10 on the ground at y -60, the others at x 6.0 to 6.3. b: at least 3 of 10 on the ground.
- If a passes here too, the simulation was wrong and 1.1 proves nothing. Say so.

### 2.2 What the careful step costs
Three steps down, then 25 blocks straight on. WALK. **Console:**
```
fill 0 -46 440 2 -46 440 stone
setblock 3 -47 440 stone
setblock 4 -48 440 stone
fill 5 -49 440 30 -49 440 stone
```
5 times, **console:** `tp @p 0.5 -45 440.5 -90 0`, (3 s). **Client:** `#goto 30 -48 440`. Time from the order to "All done" or standing still.
- **Only to note:** the 5 times and the middle one. 3.24 compares.

### 2.3 The ice again
Check 1.3, word for word.
- **Expected:** 5 damage in about 6 of 10. If fewer than 2 of 10 are hurt, 1.3 proves nothing. Say so.

### 2.4 A block of stone to dig
CLEAN. **Console:** `fill 0 -60 1000 6 -56 1006 stone`, `item replace entity @p hotbar.0 with iron_pickaxe`, `tp @p -2.5 -60 1003.5`, (3 s). **Client:** `#sel 1 0 -60 1000`, `#sel 2 6 -56 1006`, `#sel cleararea`, at most 6 min
- **Only to note:** the time until "Done building", and with the recorder how often he starts on another block before the last one broke. 6.14 compares.

### 2.5 The border again
Check 4.13 b, word for word, its set-up and its reset too.
- **Expected:** the drawn path goes round the wall at x above 520, and at least 2 of 3 lose health at x 499 to 500, or die. If all 3 land unhurt, 4.13 b proves nothing.

### 2.6 Bridging with 100 ms
Moved to z 20300. Start `python3 -I delay.py 50`, disconnect, join `127.0.0.1:25566`. CLEAN. **Console:** `tp @p 0.5 -60 20302.5`, (3 s), `fill 0 100 20300 4 100 20304 stone`, `fill 25 100 20300 29 100 20304 stone`
5 times, **console:** `fill 5 100 20300 24 100 20304 air`, `item replace entity @p hotbar.0 with cobblestone 64`, `tp @p 1.5 101 20302.5`, (3 s). **Client:** `#goto 27 101 20302`, at most 60 s. Time from the order to the arrival.
- **Only to note:** the 5 times and their mean. 10.30 compares.
- **After it:** disconnect, stop delay.py, join the usual address.

**Resets, console**, in this order: `worldborder center 0.0 0.0`, `worldborder set 59999968`, `fill 380 -60 12000 520 60 12000 air`, `fill 380 61 12000 520 195 12000 air`, `forceload remove all`. Close the game.

## Part 3: walking, falls, water, traps (about 33 minutes, start 3)

The joined build again, in its own game folder. This start goes on until the end of part 8. **Note the time of joining**, 3.23 needs it. **Console**, once:
```
forceload add 0 96 15 111
forceload add 0 192 15 207
forceload add -16 304 15 383
forceload add 0 432 31 447
forceload add 418 396 441 404
forceload add 440 380 446 380
forceload add 396 88 505 111
forceload add 456 398 466 402
forceload add 470 96 481 111
forceload add 592 400 610 400
forceload add 700 700 700 700
forceload add 794 799 810 801
forceload add 4400 0 4412 3
forceload add -16 -16 15 15
```
(10 s)

### 3.1 A jump past a trap plate
CLEAN, then **client:** `#allowBreak false`, `#allowPlace false`, `#allowParkour true`, `#blocksToAvoid tripwire,stone_pressure_plate`. **Console:**
```
fill 4400 -60 0 4412 -57 3 bedrock
fill 4400 -60 1 4412 -57 2 air
fill 4404 -63 1 4404 -61 2 air
setblock 4405 -62 1 dispenser[facing=down]{Items:[{Slot:0b,id:"minecraft:arrow",count:64}]}
setblock 4405 -61 1 stone
setblock 4405 -60 1 stone_pressure_plate
```
- **Check the set-up first:** standing on the plate (`tp @p 4405.5 -60 1.5`) has to cost an arrow: `data get block 4405 -62 1 Items`. Then fill the dispenser up again: `setblock 4405 -62 1 air`, and its line from above once more.

Five times, **console:** `tp @p 4401.5 -60 1.5 -90 0`, (3 s). **Client:** `#goto 4411 -60 1`, at most 30 s. Last, `data get block 4405 -62 1 Items`
- **Pass:** arrives five times, 64 arrows.
- **Before:** lands on the plate, fewer arrows.
- **Fix:** rules 7942c0a5 (R4).

### 3.2 Vines across a jump
Three wide gap, vines hang right behind the first edge. CLEAN, then **client:** `#allowParkour true`, `#allowBreak false`, `#allowPlace false`. **Console:**
```
fill 794 -51 799 800 -51 801 stone
fill 804 -51 799 810 -51 801 stone
fill 801 -44 799 801 -44 801 stone
fill 801 -45 799 801 -45 801 weeping_vines_plant
fill 801 -46 799 801 -46 801 weeping_vines_plant
fill 801 -47 799 801 -47 801 weeping_vines_plant
fill 801 -48 799 801 -48 801 weeping_vines_plant
fill 801 -49 799 801 -49 801 weeping_vines_plant
fill 801 -50 799 801 -50 801 weeping_vines
```
- **Check the set-up first:** the vines still hang after 2 s, down to y -50.
- **a.** Ten times, **console:** `effect give @p instant_health 1 4 true`, `tp @p 796.5 -50 800.5`, (3 s). **Client:** `#goto 807 -50 800`, (8 s), `#stop`. Read the position.
- **b.** **Console:** `fill 801 -50 799 801 -45 801 air`, then the same ten times.
- **Pass:** a: 0 falls, "No path found" each time. b: 10 of 10 jump across (as in the old build).
- **Before:** a: falls into the gap (18 of 18 in the simulation for each kind of vine).
- **Fix:** hands 253fc394 (7).

### 3.3 Powder snow at head height
Moved from z 410 to z 370. CLEAN, then **client:** `#allowParkour true`, `#allowWalkOnMagmaBlocks true`, `#allowBreak false`, `#allowPlace false`. **Console:** `fill 0 -40 370 3 -40 370 stone`, `fill 6 -40 370 9 -40 370 stone`, `setblock 4 -38 370 powder_snow`, `tp @p 0.5 -39 370.5`, (3 s). **Client:** `#goto 8 -39 370`, (10 s)
- **Pass:** "No path", stays up. **Before:** jumps into it.
- **Fix:** upstream 21ecb5ff (8).

### 3.4 Diagonally up past a fire
CLEAN, then **client:** `#allowDiagonalAscend true`. **Console:** `setblock 1 -60 201 stone`, `setblock 1 -60 200 netherrack`, `setblock 1 -59 200 fire`. **Check the set-up first:** the fire burns. Five times, **console:** `effect give @p instant_health 1 4 true`, `tp @p 0.5 -60 200.5`, (3 s). **Client:** `#goto 1 -59 201`, (6 s). **Console:** `data get entity @p Health`, and `data get entity @p Fire` twice a second from the `#goto` on
- **Pass:** 20.0 and Fire never above 0. **Before:** burns at least once.
- **Fix:** upstream 69e4a77f (3).

### 3.5 Digging while standing on magma
The set-up isn't quite the report's. There he starts on the magma, which burns him while he waits for the command, and the corridor is open behind him, so he could walk round outside. Here he starts beside the magma, and the corridor is closed behind him. The mark is the same. CLEAN, then **client:** `#allowWalkOnMagmaBlocks true`. **Console:**
```
fill 0 -61 320 3 -61 320 magma_block
fill -2 -60 319 8 -59 319 bedrock
fill -2 -60 321 8 -59 321 bedrock
fill -2 -60 320 -2 -59 320 bedrock
fill 4 -60 320 5 -59 320 dirt
fill 4 -61 320 5 -61 320 dirt
tp @p -0.5 -60 320.5
```
(3 s) **Client:** `#goto 8 -60 320`
- **Check the set-up first:** Health is 20.0 before the `#goto`.
- **Pass:** there within 30 s, Health 20.0. **Before:** at least 1 less.
- **Fix:** upstream afb0476b and b5710639 (6).

### 3.6 Diagonal steps off slabs and magma
WALK, then **client:** `#allowDiagonalAscend true`, `#allowDiagonalDescend true`, `#allowWalkOnMagmaBlocks true`
- **a. Console:** `setblock 470 -50 100 oak_slab[type=bottom]`, `fill 471 -49 101 471 -49 104 stone`, `effect give @p slow_falling 60`, `tp @p 470.5 -49.5 100.5`, (3 s). **Client:** `#goto 471 -48 104`. **Pass:** "No path", after 10 s still at y -49.5. **Before:** falls to the ground.
- **b. Console:** `setblock 470 -50 100 stone`, `tp @p 470.5 -49 100.5`, (3 s). **Client:** the same. **Pass:** at 471 -48 104 within 6 s. **Before:** the same (nothing got worse).
- **c. Console:** `effect clear @p`, `effect give @p instant_health 1 5`, `fill 479 -50 100 480 -50 100 magma_block`, `fill 481 -51 101 481 -51 104 stone`, `tp @p 480.5 -49 100.5`. **Client,** at once: `#goto 481 -50 104`. **Pass:** at 481 -50 104 within 10 s, health 15 or more. **Before:** sneaks at the corner (481.3 -49 101.3) for ever.
- **Fix:** water 7bb77c02 (W4).

### 3.7 A torch at the feet
CLEAN, then **client:** `#allowBreak false`. **Console:** `tp @p 700.5 -60 700.5`, (3 s), `setblock 700 -60 700 torch`, `item replace entity @p hotbar.0 with cobblestone 64`. **Client:** `#goto 700 -55 700`, (30 s), `#stop`. **Console:** `execute if block 700 -60 700 torch`, `data get entity @p Pos`
Then **console:** `fill 698 -60 698 702 -54 702 air`, `tp @p 700.5 -60 700.5`, `setblock 700 -60 700 torch`. **Client:** `#allowBreak true`, `#goto 700 -55 700`, (30 s)
- **Pass:** first "Test passed". The feet should end at y -55 or higher than -58, but he may refuse to come back over the torch's column; the torch is the mark. Second: he pillars straight up from the torch, as before.
- **Before:** cobblestone where the torch was.
- **Fix:** hands 5b892bbd (6).

### 3.8 The off hand stays out of it
Moved from x 400 to x 600. CLEAN, then **client:** `#allowBreak false`. **Console:**
```
fill 600 -51 400 602 -51 400 stone
fill 606 -51 400 608 -51 400 stone
tp @p 600.5 -50 400.5
item replace entity @p hotbar.0 with cobblestone 64
item replace entity @p weapon.offhand with torch 64
summon armor_stand 603.5 -51 400.5 {NoGravity:1b,Invulnerable:1b}
```
(3 s) **Client:** `#goto 608 -50 400`, (8 s). **Console:** `execute if block 603 -51 400 air`, `execute if items entity @p weapon.offhand torch[count=64]`, `kill @e[type=armor_stand]`, (30 s), `execute if block 603 -51 400 cobblestone`
- **Check the set-up first:** before the `kill` he must be crouching at x 603 and clicking. If a torch hangs at the side of 602, that is the fault.
- **Pass:** "Test passed" twice, then he arrives and the last line passes too. **Before:** a wall torch at 603 -51 400, 63 torches left.
- **Fix:** hands f9121b5c (2).

### 3.9 The water in the shaft isn't ours
WALK. **Console:** `item replace entity @p hotbar.0 with bucket`, `setblock 440 -42 380 stone`, `setblock 441 -61 380 water`, `tp @p 440.5 -41 380.5`, (3 s). **Client:** `#goto 446 -60 380`, (10 s). **Console:** `execute if block 441 -61 380 water`, `execute if items entity @p hotbar.0 bucket`, `data get entity @p Health`
- **Pass:** there, "Test passed" twice, 20.0f. **Before:** the water is gone and the bucket is full.
- **Fix:** falls b238f415 (F3).

### 3.10 Seagrass and an empty bucket
WALK. **Console:** `fill 0 -52 100 2 -52 100 stone`, `setblock 3 -61 100 seagrass`, `item replace entity @p hotbar.3 with bucket`, `tp @p 0.5 -51 100.5`, (3 s). **Client:** `#goto 3 -61 100`
- **Check the set-up first:** the seagrass stands there, in water.
- **Pass:** down within 5 s, no "This movement has taken too long". **Before:** that line, about 6 s of clicking first.
- **Fix:** upstream 92c45657 (2).

### 3.11 Down onto repeaters
WALK. **Console:** `fill 458 -60 398 462 -60 402 repeater`, `fill 460 -60 400 460 -58 400 stone`, `tp @p 460.5 -57 400.5`, (3 s). **Client:** `#goto 466 -60 400`
- **Check the set-up first:** repeaters all round the pillar.
- **Pass:** there within 5 s, no "This movement has taken too long". **Before:** that line once, about 7 s.
- **Fix:** falls 3aab8c55 (F5).

### 3.12 Off a quay into deep water
WALK. **Console:** `fill 420 -60 396 436 -56 404 stone`, `fill 424 -60 397 435 -57 403 water`, `fill 424 -56 397 435 -56 403 air`, `tp @p 421.5 -55 400.5`, (3 s). **Client:** `#goto 430 -57 400`
- **Pass:** there within 20 s, no "No path found". **Before:** "No path found =(".
- **Fix:** falls 19af31ae (F4).

### 3.13 A pillar out of shallow water
WALK, then **client:** `#allowPlace true`. **Console:** `fill 489 -60 89 505 -60 105 stone`, `fill 490 -60 90 504 -60 104 water`, `item replace entity @p hotbar.0 with dirt 64`, `tp @p 497.5 -60 97.5`, (3 s). **Client:** `#goto -54`
- **Pass:** y -54 or higher within 15 s, no "taken too long". **Before:** still at y -60 after 30 s, "taken too long" about every 6 s.
- **Fix:** water fc49ced3 (W5).

### 3.14 A narrow stairwell
WALK. **Console:**
```
fill 396 -61 98 416 -45 102 stone
fill 397 -60 100 400 -58 100 air
fill 401 -60 100 401 -57 100 air
fill 402 -59 100 402 -56 100 air
fill 403 -58 100 403 -55 100 air
fill 404 -57 100 404 -54 100 air
fill 405 -56 100 405 -53 100 air
fill 406 -55 100 406 -52 100 air
fill 407 -54 100 407 -51 100 air
fill 408 -53 100 408 -50 100 air
fill 409 -52 100 413 -50 100 air
setblock 401 -60 100 oak_stairs[facing=east]
setblock 402 -59 100 oak_stairs[facing=east]
setblock 403 -58 100 oak_stairs[facing=east]
setblock 404 -57 100 oak_stairs[facing=east]
setblock 405 -56 100 oak_stairs[facing=east]
setblock 406 -55 100 oak_stairs[facing=east]
setblock 407 -54 100 oak_stairs[facing=east]
setblock 408 -53 100 oak_stairs[facing=east]
```
Ten times, with x = 397.5, 397.7, 397.9, 398.1, 398.3, 398.5, 398.7, 398.9, 399.2, 399.5: **console** `tp @p <x> -60 100.5 -90 0`, (1 s), **client** `#goto 411 -52 100`, (10 s), **console** `data get entity @p Pos`, **client** `#stop`.
- **Pass:** 10 of 10 at x 411, y -52. **Before:** about half never get past the first stairs, jittering, with no "taken too long" in the chat.
- **Fix:** water 8945ab59 (W1).

### 3.15 Soul sand, then a slab
WALK. **Console:** `fill 449 -61 98 461 -54 102 stone`, `fill 450 -59 100 460 -56 100 air`, `fill 450 -60 100 453 -60 100 soul_sand`, `fill 454 -59 100 460 -59 100 oak_slab[type=bottom]`, `tp @p 450.5 -59 100.5`, (3 s). **Client:** `#goto 458 -58 100`
- **Pass:** at x 458, y -58.5 within 8 s. **Before:** stands at x 453.7 and pushes, "taken too long" about every 6 s.
- **Fix:** water 74c30357 (W3).

### 3.16 Across block 0 0 0
WALK. **Console:** `fill -6 -1 -6 6 -1 6 stone`, `tp @p -3.5 0 -3.5`, (3 s; he stands in block -4 0 -4). **Client:** `#goto 4 0 4`
- **Pass:** arrives within 10 s. **Before:** gets to about -1 0 -1 and stays, searching again and again.
- **Fix:** hands 4c3734df (4).
- **After it, console:** `fill -6 -1 -6 6 -1 6 air`

### 3.17 A jump off magma with Frost Walker
Moved from z 400 to z 360. CLEAN, then **client:** `#allowParkour true`, `#allowWalkOnMagmaBlocks true`, `#allowBreak false`, `#allowPlace false`. **Console:** `fill 0 -40 360 3 -40 360 magma_block`, `fill 7 -40 360 10 -40 360 stone`, `item replace entity @p armor.feet with iron_boots[enchantments={levels:{"minecraft:frost_walker":2}}]`, `tp @p 0.5 -39 360.5`, (3 s). **Client:** `#goto 9 -39 360`
- **Pass:** jumps, y stays -39. **Before:** "No path". (The jump itself goes up by about one. What counts is that he doesn't fall.)
- **Fix:** upstream 504b93c9 (7).

### 3.18 Keeping away from monsters, not from cows
CLEAN, then **client:** `#avoidance true`, `#mobAvoidanceCoefficient 5`, `#mobSpawnerAvoidanceCoefficient 5`. **Console:** `difficulty easy`. Three times **console** `tp @p 4600.5 -60 1.5`, (3 s), **client** `#goto 4640 -60 1`, over open ground, with this at 4620 -60 1:
- **a. Console:** `summon cow 4620.5 -60 1.5 {NoAI:1b}`. Afterwards `kill @e[type=cow]`
- **b. Console:** `summon zombie 4620.5 -60 1.5 {NoAI:1b,PersistenceRequired:1b}`, `effect give @e[type=zombie] fire_resistance infinite`. (It's noon, and he would burn away. The last line isn't in the report.) Afterwards `kill @e[type=zombie]`
- **c. Console:** `setblock 4620 -60 1 spawner`, `tp @p 5200.5 -60 1.5`, (10 s), `tp @p 4600.5 -60 1.5`, (10 s)
- **Check the set-up first:** the cow and the zombie are there when he sets off. For the `summon`, he has to be at 4600 already.
- **Look at:** the largest distance from z 1.5 along the way.
- **Pass:** a under 2, b over 5, c over 10. **Before:** a over 5, c under 2.
- **Fix:** rules f1b8c727 (a, b) and 438e4dcb (c) (R6).
- **After it, console:** `difficulty peaceful`, `setblock 4620 -60 1 air`

### 3.19 A very short path history
CLEAN, then **client:** `#maxPathHistoryLength 3`. **Console:** `tp @p 0.5 -60 700.5`, (3 s). **Client:** `#goto 40 -60 700`, at most 30 s
- **Pass:** gets there. **Before:** the game crashes (IndexOutOfBounds or IllegalArgument), so when you repeat it on the old build, do it last.
- **Fix:** upstream db8ac064 (4).

### 3.20 A new goal while it walks or searches (nothing got worse)
This is 1.8 of THIRD-BATCH.md, asked for again because fix 4c659628 changed the same lines. Open ground. CLEAN. Before every try, **console:** `tp @p 0.5 -60 160.5`, (3 s)
- **a. The first search is still running. Client:** `#slowPathTimeDelayMS 20`, `#slowPathTimeoutMS 3000`, `#slowPath true`, `#goto 3000 160`, (1 s), `#slowPath false`, `#goto -30 160`. **Pass:** x never goes above 9, and x -30 is reached within 25 s. Then `#set reset slowPathTimeDelayMS`, `#set reset slowPathTimeoutMS`
- **b. In the middle of a jump. Client:** `#sprintJumping true`. 8 tries: `#goto 3000 160`, after 1.00, 1.05, 1.10 ... 1.35 s `#goto -10 160`. Note x when the second command goes out. **Pass:** in 8 of 8 x never gets more than 8 above the noted one, and x -10 is reached. Then `#sprintJumping false`
- **c. The first search fails. Client:** `#failureTimeoutMS 5000`. 4 tries: `#goto ~ ~40 ~`, (1 s), `#goto ~30 ~`. **Pass:** 4 of 4 at x 30 within 20 s.
- **Fix:** keys 4c659628 (D). Its unit test is the proof; nothing can make a search run out of memory by command.

### 3.21 No way out of a hole (nothing got worse)
1.9 of THIRD-BATCH.md, for the same reason. CLEAN, then **client:** `#allowBreak false`, `#allowPlace false`. **Console:** `tp @p 60.5 -60 100.5`, (3 s). **Client:** 30 times, 1 s apart: `#goto ~ ~40 ~`
- **Pass:** exactly 30 lines "Starting to search for path" and 30 "No path found =(" since the first command.

### 3.22 Two selections with half a world between them
CLEAN. **Console:** `tp @p 8.5 -60 2150.5`, (3 s). **Client:** `#sel 1 10 -60 2160`, `#sel 2 14 -60 2164`, `#sel 1 3010 0 5160`, `#sel 2 3014 0 5164`, `#sel cleararea`, (5 s), `#stop`, `#sel clear`
- **Look at:** the longest gap between two client ticks in those 5 s (recorder).
- **Pass:** under 250 ms. **Before:** over 1 s.
- **Fix:** builder-b 87db53a4 (7). A building check, but it takes 10 s and it's a freeze.

### 3.23 The map is saved every ten minutes (nothing got worse)
Nothing to do but stay in this world for 11 minutes from joining, which part 3 does anyway. He has to walk a little around minute 5.
- **Look at:** latest.log at the end of part 3.
- **Pass:** "World save took" at about 30 s and 630 s after joining. **Before:** the same; the error that ended it can't be provoked by hand.
- **Fix:** map 8571eaa9 (7).

### 3.24 What the careful step costs
The scene of 2.2 still stands. WALK. 5 times, **console:** `tp @p 0.5 -45 440.5 -90 0`, (3 s). **Client:** `#goto 30 -48 440`
- **Pass:** the middle time is at most 2 ticks (0.1 s) longer than in 2.2. If part 2 was left out, build the scene from there and only note the times.
- **Fix:** edges d9d8bb99 (7c).

**Resets:** CLEAN. **Console:** `forceload remove all`

## Part 4: elytra (about 33 minutes, same start)

**Console**, once:
```
forceload add 0 2400 127 2415
forceload add 0 2592 95 2687
forceload add 560 -40 640 40
```
(5 s) "Take off" as in 1.9: **console** `tp @p 0.5 100 2600.5`, **client** at once `#elytra`.

### 4.1 Landing beside a fire
CLEAN, then **client:** `#elytraTermsAccepted true`. A floor of magma with two safe spots of 3x3, a fire beside the nearer one. **Console:** `fill 570 -61 -30 630 -61 30 magma_block`, `fill 599 -61 -1 601 -61 1 netherrack`, `fill 607 -61 -1 609 -61 1 netherrack`, `setblock 601 -60 0 fire`
3 flights, at most 90 s each. **Console:** `clear @p`, `item replace entity @p armor.chest with elytra`, `give @p firework_rocket 640`, `effect give @p instant_health 1 10`. **Client:** `#goal 600 0`. **Console:** `tp @p 450 60 0 -90 0`, (1 s). **Client:** `#elytra`. At the end `data get entity @p Pos`
- **Check the set-up first:** the fire still burns before each flight, and he opens the elytra while he falls.
- **Pass:** all 3 land with x between 606 and 611. **Before:** all 3 with x between 598 and 603, beside the fire.
- **Fix:** elytra-landing b183c2dc (L3).

### 4.2 A worn elytra
CLEAN, then **client:** `#elytraTermsAccepted true`, `#elytraMinimumDurability 1`. **Console:** `item replace entity @p armor.chest with elytra[damage=420]`, `item replace entity @p inventory.10 with elytra`, `item replace entity @p hotbar.0 with firework_rocket 64`. **Client:** `#goal 800 2600`, take off, at most 2 min. **Console:** `data get entity @p Pos`, `data get entity @p Inventory`
- **Pass:** "Done :)" within 150 blocks of the goal, damage under 60 in slot 102, 430 in slot 19 or the hotbar. **Before:** comes down 11 to 13 s after take-off, 431 still on the chest.
- **Fix:** elytra-gear f168000b (G3).

### 4.3 The first search fails, then he gets out
WALK, then **client:** `#elytraTermsAccepted true`, `#elytraChatSpam true`, `#elytraAutoJump false`. **Console:** `effect give @p resistance infinite 4 true`, `item replace entity @p armor.chest with elytra[unbreakable={}]`, `fill 103 99 2403 108 104 2408 stone hollow`
3 tries, **console:** `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 106.0 100 2406.0`, (3 s). **Client:** `#goal 400 2408`, `#elytra`, (3 s), `#elytra`, (2 s). **Console:** `tp @p 106.0 220 2406.0`, (10 s), `data get entity @p Pos`, `clear @p firework_rocket 0`. **Client:** `#stop`
- **Check the set-up first:** the second `#elytra` must say "Failed to compute path to destination". If it doesn't, the set-up is wrong.
- **Pass, 3 of 3:** "Computed path" or "Computed segment" within 3 s of the last `tp`, after 10 s he glides above y 120 and at least 1 rocket is gone. **Before:** the elytra opens, no line, no rocket, on the ground.
- **Fix:** elytra-path a62439f3 (B).
- **After it, console:** `fill 103 99 2403 108 104 2408 air`

### 4.4 Other commands after a flight that ended early
CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `spawnpoint @p 0 -60 2700`, `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 0.5 -60 2600.5`, (3 s)
- **a. Client:** `#goal 3000 2600`, `#elytra`, (3 s), `#goto 20 2600`, (15 s). **Console:** `data get entity @p Pos`. **Pass:** at 20 2600 (1 block).
- **b. Client:** `#goal 3000 2600`, `#elytra`, (3 s), `#mine 5 grass_block`, (60 s). **Console:** `clear @p dirt 0`. **Pass:** 5 or more dirt.
- **c. Client:** `#stop`, `#goal 3000 2600`, take off, (3 s). **Console:** `kill @p`, (5 s), `data get entity @p Pos`. **Client:** `#goto ~10 ~`, (15 s). **Console:** `data get entity @p Pos`. **Pass:** 10 blocks from where he respawned.
- **Before:** never moves, all three.
- **d. Client:** `#stop`, `#goal 3000 2600`, `#elytra`, (10 s). **Console:** `tp @p ~ 100 ~`. **Pass:** glides within 3 s. **Before:** the same (nothing got worse).
- **Fix:** elytra-gear 22ed469a (G5). The `spawnpoint` line isn't in the report; it only puts him on open ground.

### 4.5 Logging off in an emergency landing
CLEAN, then **client:** `#elytraTermsAccepted true`, `#disconnectOnArrival true`. **Console:** `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 8`. **Client:** `#goal 6000 2600`, take off. He logs off by himself, at most 2 min. Join again and at once **console:** `data get entity @p Pos`
- **Pass:** "Done :)" in latest.log before the disconnect, y between -60.1 and -59.9. **Before:** no "Done :)", y -50 or higher.
- **Fix:** elytra-gear 8ad0af07 (G4).
- This leaves the server, so finish 3.23 first.

### 4.6 The floor of a crimson forest, and refused spots
CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `fill 570 -61 -30 630 -61 30 crimson_nylium`, `fill 598 -60 -2 610 -60 2 air`. 3 flights as in 4.1.
- **Pass:** the first two end with "Done :)", standing on nylium at most 5 blocks from 600 0. **Before:** lands on the grass outside, over 30 blocks away.
- The third flight, in the same session, is for a614f4cb (nothing got worse). **Pass:** the same mark.
- **Fix:** elytra-landing 89cdae33 (L1) and a614f4cb (L5).

### 4.7 The floor of a basalt delta
CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `fill 570 -61 -30 630 -61 30 basalt`, `fill 570 -61 -30 600 -61 30 blackstone`. 2 flights as in 4.1.
- **Pass:** both end with "Done :)", standing on basalt or blackstone at most 5 blocks from 600 0. **Before:** on the grass, over 30 blocks away.
- **Fix:** elytra-landing 0ed6af3e (L2).
- **After it, console:** `fill 570 -61 -30 630 -61 30 grass_block`

### 4.8 A path that starts in the ground
WALK, then **client:** `#elytraTermsAccepted true`, `#elytraChatSpam true`, `#elytraAutoJump false`. **Console:** `effect give @p resistance infinite 4 true`, `item replace entity @p armor.chest with elytra[unbreakable={}]`, `item replace entity @p hotbar.0 with firework_rocket 64`, `fill 96 66 2400 111 66 2415 stone`, `tp @p 104.5 67 2408.5`, (3 s). The feet are at y 67 on purpose: only where y divided by 4 leaves 3 is the block below the feet the start.
5 times, **client:** `#goal 400 2408`, `#elytra`, (5 s), `#stop`, (2 s). Don't move. Then once from one block lower, **console:** `fill 96 66 2400 111 66 2415 air`, `fill 96 65 2400 111 65 2415 stone`, `tp @p 104.5 66 2408.5`, (3 s), and the same client lines.
- **Pass:** "Recalculated segment since the nearest path point was in a block" within 5 s in at least 4 of 5, and at most twice in any one try. The one from y 66: the line doesn't come.
- **Before:** that line can't come, and nothing takes its place. The red line runs through the block below the feet and stays.
- If it comes 0 times and the red line starts at the feet: the chunks were there before the search. That is the set-up, not a failure. Say so.
- **Fix:** elytra-path 51b0109d (A).
- **After it, console:** `fill 96 65 2400 111 66 2415 air`

### 4.9 A goal straight above
WALK, then **client:** `#elytraTermsAccepted true`, `#elytraChatSpam true`. 3 times, **console:** `effect give @p resistance infinite 4 true`, `item replace entity @p armor.chest with elytra[unbreakable={}]`, `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 100000.5 -60 -49999.5`, (5 s). **Client:** `#goal ~ 400 ~`, `#elytra`, (2 s). **Console:** `tp @p 100000.5 150 -49999.5`, (15 s), `data get entity @p Pos`. **Client:** `#stop`
- **Pass, 3 of 3:** within 100 blocks of x 100000, z -50000. **Before:** on the way to 0, 0, more than 200 blocks off.
- **Fix:** elytra-path 72d93d60 (D).

### 4.10 Nowhere to land
Moved from z 0 to z 15000: stone counts as a safe place to land, and the stairwell of 3.14 would have stood in it. A floor of glass, 384 x 384. CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `forceload add 400 14808 527 15191`, `forceload add 528 14808 655 15191`, `forceload add 656 14808 783 15191`, (10 s), then
```
fill 400 -61 14808 527 -61 14999 glass
fill 400 -61 15000 527 -61 15191 glass
fill 528 -61 14808 655 -61 14999 glass
fill 528 -61 15000 655 -61 15191 glass
fill 656 -61 14808 783 -61 14999 glass
fill 656 -61 15000 783 -61 15191 glass
item replace entity @p armor.chest with elytra
give @p firework_rocket 640
```
**Client:** `#goal 592 15000`. **Console:** `tp @p 560 110 15000 -90 0`, (1 s). **Client:** `#elytra`. 10 s after "searching for safe landing spot", take 60 `jcmd <pid of the game> Thread.print`, half a second apart. Then `#stop`.
- **Pass:** `findSafeLandingSpot` is in the Render thread in at most 9 of 60, and nothing lands. **Before:** in 20 or more.
- Needs the unoptimized jar.
- **Fix:** elytra-landing 70c34b23 (L4).

### 4.11 Two #elytra during a take-off (weak)
The plateau of 1.11 still stands (if not, its two `fill` lines). WALK, then **client:** `#elytraTermsAccepted true`, `#elytraChatSpam true`, `#elytraAutoJump true`. **Console:** `effect give @p resistance infinite 4 true`, `item replace entity @p armor.chest with elytra[unbreakable={}]`
20 times, **console:** `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 18.5 61 2407.5`, (2 s). **Client:** `#goal 300 2407`, `#elytra`, after 0.1, 0.2 ... 2.0 s `#elytra` again. As soon as he glides the try is over: `#stop`.
- **Pass:** 20 of 20 glide within 30 s, none ends at "Walking to takeoff" without walking, nothing with "Exception" in latest.log. **Before:** about 1 in 100 ends at "Walking to takeoff". The unit test is the proof.
- **Fix:** elytra-path 20c58c6f (C2).

### 4.12 No errors in the log (nothing got worse)
Over 1.9 to 1.12, all of part 4 (4.13 too), part 10, 9.3 and 9.9, latest.log and what is on the screen:
- **Pass:** no `NullPointerException` out of ElytraBehavior, no `ArrayIndexOutOfBoundsException` out of NetherPathfinderContext, no `IndexOutOfBoundsException` out of onRenderPass, and the light blue line is still drawn ahead of him in flight.
- **Only if there's time, 5 flights as in 4.7 with `effect give @p fire_resistance infinite`:** from "searching for safe landing spot" until "Found potential landing spot." the server program runs `execute at @p run fill ~-1 ~-1 ~-1 ~1 ~1 ~1 lava replace air` every tick. **Pass:** 5 of 5 without a crash. **Before:** a crash in at least 1 of 5, but that is a guess.
- **Fix:** elytra-path c42d136f, 821d5e95, 69d7c187 (F).

### 4.13 The elytra and the world border
Was in the core. Moved from z 0 to z 12000. CLEAN, then **client:** `#elytraTermsAccepted true`. First go there, then set the border, or it hurts him on the way. **Console:**
```
forceload add 380 12000 520 12000
tp @p 480 -60 11850
(3 s)
worldborder center 0.0 12000.0
worldborder set 1000
fill 380 -60 12000 520 60 12000 stone
fill 380 61 12000 520 195 12000 stone
item replace entity @p armor.chest with elytra
give @p firework_rocket 640
```
- **a. Client:** `#goal 700 12000`, `#elytra`. **Pass:** "The goal is outside the world border." in chat, no flight. **Before:** no such line.
- **b.** 3 flights, at most 120 s each. Before each, **console:** `clear @p`, `item replace entity @p armor.chest with elytra`, `give @p firework_rocket 640`, `effect give @p instant_health 1 10`. **Client:** `#goal 480 12150`. **Console:** `tp @p 480 60 11850 0 0`, (1 s). **Client:** `#elytra`. Read `data get entity @p Health` and `data get entity @p Pos` after each.
- **Pass, b:** all 3 land within 40 blocks of the goal with 20 health.
- **Before, b:** at least 2 of 3 lose health at x 499 to 500, or die. Check 2.5 has to show it.
- **Fix:** elytra-landing 526a734f (L6).
- **After it, console**, before he goes anywhere else: `worldborder center 0.0 0.0`, `worldborder set 59999968`

**Resets:** CLEAN. **Console:** `forceload remove all`

## Part 5: mining, farming, one job after another (about 33 minutes, same start)

**Console**, once:
```
forceload add 0 800 15 815
forceload add -2 896 31 911
forceload add 16 288 31 303
forceload add 496 496 511 511
forceload add 0 3040 63 3215
forceload add 0 3296 63 3311
forceload add 0 3392 63 3439
forceload add 48 3488 63 3519
```
(5 s)

### 5.1 #farm during a #goto, 3 rounds, Z = 5900, 6200, 6500
CLEAN, then **client:** `#rightClickContainerOnArrival false`. Each round, **console:** `tp @p 0.5 -60 Z.5`, (3 s). **Client:** `#goto 3000 Z`, (3 s). **Console:** `execute at @p run fill ~-12 ~-1 ~-1 ~-10 ~-1 ~1 farmland[moisture=7]`, `execute at @p run fill ~-12 ~ ~-1 ~-10 ~ ~1 wheat[age=7]`. **Client:** `#farm`. Read X twice a second for 20 s, `#stop`
- **Check the set-up first:** 9 ripe wheat (one row may be missing, he walks on between the two lines).
- **Pass:** 3 of 3: X never more than 6 over what it was at `#farm`, and the first wheat broken within 15 s. **Before:** X first grows by more than 40.
- **Fix:** control 699de0f7 (C2).

### 5.2 An old #pickup and #mine, 3 rounds, Z = 7700, 8000, 8300
CLEAN. Each round, **console:** `clear @p`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 Z.5`, (3 s), `summon item -4 -60 Z {Item:{id:"minecraft:cobblestone",count:1}}`. **Client:** `#pickup`, (5 s; the cobblestone has to be in the inventory). **Console:** `setblock 20 -60 Z diamond_ore`, the same at x 30, 40, 50 and 60, (1 s). **Client:** `#mine diamond_ore`, (45 s), `#stop`. **Console:** `fill 20 -60 Z 60 -60 Z dirt replace diamond_ore`
- **Pass:** 3 of 3 "No blocks were filled". **Before:** 4 blocks filled: he stands still after the first diamond, without a word.
- **Fix:** control 781c55bb (C4).

### 5.3 An item nobody can pick up, and a full inventory
CLEAN.
- **a. Console:**
```
tp @p 0.5 -60 3050.5
(3 s)
item replace entity @p hotbar.0 with iron_pickaxe
summon item 5.5 -60 3050.5 {Item:{id:"minecraft:diamond",count:1},PickupDelay:32767s,Age:-32768s}
setblock 20 -60 3050 diamond_ore
```
(1 s) **Client:** `#mine diamond_ore`, (40 s), `#stop`. **Console:** `clear @p diamond 0`, `kill @e[type=item]`, `setblock 20 -60 3050 air`
- **b. Console:** `clear @p`, `tp @p 0.5 -60 3070.5`, `item replace entity @p hotbar.0 with iron_pickaxe`, then `item replace entity @p hotbar.N with cobblestone 64` for N 1 to 8 and `item replace entity @p inventory.N with cobblestone 64` for N 0 to 26, `setblock 8 -60 3070 diamond_ore`, `setblock 24 -60 3070 diamond_ore`, (1 s). **Client:** `#mine diamond_ore`, (60 s). **Console:** `execute if block 24 -60 3070 diamond_ore`, `clear @p cobblestone 64`, (30 s), `clear @p diamond 0`
- **Pass:** a: 1 diamond in the inventory. b: "No room in the inventory for Diamond" exactly once, "Test passed", then 2 diamonds.
- **Before:** a: stands on the item, 0. b: the same as now, but no line in chat.
- **Fix:** mine-farm 98a4f85a (2).
- **After it, console:** `fill 8 -60 3070 24 -60 3070 air`

### 5.4 Beans for a bare log behind 480 full ones
CLEAN. **Console:**
```
fill 10 -60 3400 10 -56 3431 jungle_log
fill 14 -60 3400 14 -56 3431 jungle_log
fill 18 -60 3400 18 -56 3431 jungle_log
fill 10 -60 3399 18 -56 3399 stone
fill 10 -60 3432 18 -56 3432 stone
fill 9 -60 3400 9 -56 3431 cocoa[age=0,facing=east]
fill 11 -60 3400 11 -56 3431 cocoa[age=0,facing=west]
fill 13 -60 3400 13 -56 3431 cocoa[age=0,facing=east]
fill 15 -60 3400 15 -56 3431 cocoa[age=0,facing=west]
fill 17 -60 3400 17 -56 3431 cocoa[age=0,facing=east]
fill 19 -60 3400 19 -56 3431 cocoa[age=0,facing=west]
fill 60 -60 3410 60 -60 3414 jungle_log
item replace entity @p hotbar.0 with cocoa_beans 64
tp @p 4.5 -60 3415.5
```
(3 s) **Client:** `#farm`, (120 s or until "Farm failed"). **Console:** `fill 58 -60 3408 62 -60 3416 stone replace cocoa`
- **Check the set-up first:** each cocoa fill answers 160 blocks, and no beans lie on the ground.
- **Pass:** the last fill changes 12. "Farm failed" after that is right, there's nothing left to do. **Before:** "Farm failed" within a few seconds, "No blocks were filled".
- **Fix:** mine-farm f15c8ac6 (6).
- **After it, console:** `fill 9 -60 3399 62 -56 3432 air`, `kill @e[type=item]`

### 5.5 Cocoa on stripped logs
CLEAN. **Console:** `tp @p 50.5 -60 3505.5`, (3 s), `fill 60 -60 3500 60 -60 3504 stripped_jungle_log`, `item replace entity @p hotbar.0 with cocoa_beans 64`. **Client:** `#farm`, (60 s). **Console:** `fill 58 -60 3498 62 -60 3506 stone replace cocoa`
- **Pass:** 12. **Before:** "Farm failed" at once, none.
- **Fix:** mine-farm b8324727 (7).
- **After it, console:** `fill 58 -60 3498 62 -60 3506 air`

### 5.6 #farm without rescans
CLEAN, then **client:** `#mineGoalUpdateInterval 0`. **Console:** `fill 2 -61 800 7 -61 805 farmland[moisture=7]`, `fill 2 -60 800 7 -60 805 wheat[age=7]`, `give @p wheat_seeds 64`, `tp @p 0.5 -60 802.5`, (3 s). **Client:** `#farm`, (60 s), `#stop`. **Console:** `fill 2 -60 800 7 -60 805 stone replace wheat[age=7]`
- **Pass:** "No blocks were filled" (no ripe wheat left). **Before:** stands still.
- **Fix:** upstream 5d9d42e8 and its test f0095c14 (12).
- **After it, console:** `fill 2 -60 800 7 -60 805 air`

### 5.7 One ore in the open behind 343 buried ones
CLEAN, then **client:** `#allowOnlyExposedOres true`, `#exploreForBlocks false`. **Console:**
```
tp @p 0.5 -60 3205.5
(3 s)
item replace entity @p hotbar.0 with iron_pickaxe
fill 5 -60 3200 15 -50 3210 stone
fill 7 -58 3202 13 -52 3208 coal_ore
setblock 45 -60 3205 coal_ore
```
**Client:** `#mine coal_ore`, (40 s), `#stop`. **Console:** `clear @p coal 0`, then `fill 7 -58 3202 13 -52 3208 stone replace coal_ore`
- **Look at:** both counts, and how long the game stands still at the `#mine`.
- **Pass:** at least 1 coal, the fill changes 343, no freeze over half a second. **Before:** "No locations for ... known, cancelling" at once, 0 coal.
- **Fix:** mine-farm eb01331e (4).

### 5.8 Berries count
CLEAN. **Console:** `tp @p 0.5 -60 3300.5`, (3 s), `setblock X -60 3300 sweet_berry_bush[age=3]` for X = 5, 8, 11, 14, 17, 20, 23, 26, 29, 32, 35, 38 (12 bushes). **Client:** `#mine 5 sweet_berry_bush`, (60 s), `#stop`. **Console:** `clear @p sweet_berries 0`, then `fill 0 -60 3300 40 -60 3300 stone replace sweet_berry_bush`
- **Pass:** "Have N valid items" with N from 5 to 9, and at least 7 bushes left (the count of the fill). **Before:** no such line, all 12 gone.
- If it says nothing and berries lie around, look in latest.log for a stack trace with `BlockOptionalMeta`: then the lookup of what a block drops is broken, and this commit has to go out.
- **Fix:** mine-farm aa91c8a0 (5).

### 5.9 A block that can't be reached
CLEAN, then **client:** `#mineGoalUpdateInterval 0`, `#exploreForBlocks false`. **Console:** `fill 20 -60 300 22 -58 302 bedrock`, `setblock 21 -59 301 crafting_table`, `tp @p 10.5 -60 301.5`, (3 s). **Client:** `#goto crafting_table`, (30 s)
- **Check the set-up first:** no other crafting table within 200 blocks.
- **Pass:** one "Unable to find any path", then "No known locations", within 30 s. **Before:** the first line over and over.
- **Fix:** upstream 1aa587b5 (5).
- **After it, console:** `fill 20 -60 300 22 -58 302 air`

### 5.10 Another block while the search for the last one runs, 3 rounds, Z = 6800, 7100, 7400
CLEAN, then **client:** `#allowPlace false`, `#rightClickContainerOnArrival false`. Each round, **console:** `tp @p 0.5 -60 Z.5`, (3 s), `setblock 2 -20 Z chest`, `setblock 20 -60 Z crafting_table`, `setblock -90 -60 Z crafting_table`, (1 s). **Client:** `#goto chest`, (0.5 s), `#goto crafting_table`, (30 s), `#stop`. **Console:** `setblock 2 -20 Z air`, `setblock 20 -60 Z air`, `setblock -90 -60 Z air`
- **Check the set-up first:** `#goto chest` alone has to say "Unable to find any path to" after about 2 s without walking off before that.
- **Pass:** 3 of 3 end beside the table at 20, and no "blacklisting" line names crafting_table. **Before:** "Unable to find any path to ...crafting_table..., blacklisting", and he walks to -90.
- **Fix:** control 95bb1dac (C3).

### 5.11 The one we follow goes elsewhere
CLEAN, then **client:** `#allowBreak false`, `#primaryTimeoutMS 1`. 3 times, **console:** `kill @e[tag=f]`, `tp @p 0.5 -60 4000.5`, (3 s), `summon armor_stand 100.5 -60 4000.5 {Tags:["f"],NoGravity:1b}`, (1 s). **Client:** `#follow entity armor_stand`. 1.5 s after the first "Path almost over. Planning ahead...", **console:** `tp @e[tag=f] 0.5 -60 4060.5`. Note his x at that moment. (30 s) `#stop`
- **Check the set-up first:** chat has "Found path segment" for the first search, not "Finished finding a path", and the client still sees the stand 100 blocks away (else take 80).
- **Pass:** x never grows by more than 10 after the `tp`, 3 of 3. **Before:** runs on to about x 97.
- **Fix:** keys 7b732875 (B).
- **After it, console:** `kill @e[tag=f]`

### 5.12 A typo in #follow
CLEAN. **Console:** `tp @p 0.5 -60 8900.5`, (3 s), `summon cow 15 -60 8900 {NoAI:1b}`. **Client:** `#follow entity cow`, (5 s), `#follow player Alcie`, (1 s). **Console:** `tp @e[type=cow,limit=1] 40 -60 8900`, (10 s), `data get entity @p Pos`. **Client:** `#stop`. **Console:** `kill @e[type=cow]`
- **Pass:** chat says "No valid entities in range!", and he ends within 5 blocks of the cow. **Before:** the same line, and he stays near 15.
- **Fix:** control 689df36f (C6).

### 5.13 Ore along a tunnel with legitMine
CLEAN, then **client:** `#legitMine true`, `#legitMineYLevel -60`. **Console:** `fill -2 -61 900 24 -57 904 bedrock`, `fill 0 -60 902 20 -59 902 air`, `setblock 9 -59 901 diamond_ore`, `item replace entity @p hotbar.0 with iron_pickaxe`, `tp @p 1.5 -60 902.5`, (3 s). **Client:** `#mine diamond_ore`, at most 30 s. **Console:** `execute if block 9 -59 901 air`
- **Pass:** ore gone within 30 s. **Before:** the old build should pass too. What this guards against is upstream's change ac7a93cd alone, without our ef38202d: that turns to branch mining first.
- **Fix:** upstream ef38202d (13).

### 5.14 The crack goes away
CLEAN. **Console:** `tp @p 500.5 -60 500.5`, (3 s), `fill 498 -61 498 502 -57 502 bedrock`, `fill 500 -60 500 500 -59 500 air`, `fill 501 -60 500 502 -59 500 obsidian`, `item replace entity @p hotbar.0 with diamond_pickaxe`. Three times, **console:** `tp @p 500.5 -60 500.5 -90 0`, (1 s). **Client:** `#goto 505 -60 500`, (4 s), `#stop`, (2 s), then a screenshot that shows the obsidian.
- **Pass:** no crack in any of the three. **Before:** a crack that stays about 20 s.
- **Fix:** hands ce6dd433 (3).

### 5.15 Commands right after each other, and one scan at a time
CLEAN.
- **a, 20 tries. Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 8600.5`, (3 s), `setblock -20 -60 8600 diamond_ore`. Each try, **console:** `tp @p 0.5 -60 8600.5`, (2 s). **Client:** `#goto 500 8600`, (1 s), `#mine diamond_ore`, (0.065 s), `#goto 90 8600`, (1 s), `#proc`, `#stop`. **Pass:** `#proc` names "Custom Goal" in at least 19 of 20. (Two lines can still land in one tick when the game stutters.) **Before:** "Mine" in more than half.
- **b, once** (nothing got worse). **Console:** `tp @p 0.5 -60 9500.5`, (3 s), `setblock 20 -60 9500 diamond_ore`, the same at x 30, 40, 50 and 60, (1 s). **Client:** `#mineGoalUpdateInterval 1`, `#mine diamond_ore`, (45 s), `#stop`, `#mineGoalUpdateInterval 5`. **Console:** `fill 20 -60 9500 60 -60 9500 dirt replace diamond_ore`. **Pass:** "No blocks were filled" (5 of 5 mined): the scans go on after the first. **Before:** the same.
- **Fix:** a control da707f93 (C5). b control 90c088ce (C8).

### 5.16 Changing what to mine, 200 tries, about 5 minutes (weak)
CLEAN, then **client:** `#exploreForBlocks false`. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 9200.5`, (3 s), `setblock 30 -60 9200 gold_ore`, `setblock -30 -60 9200 diamond_ore`. Each try, **console:** `tp @p 0.5 -60 9200.5`. **Client:** `#mine diamond_ore`, (0.3 to 0.6 s, another each time), `#mine gold_ore`, (0.3 s), `#proc`, `#stop`
- **Pass:** `#proc` says Mine with gold_ore 200 of 200. **Before:** nothing in control, perhaps 1 to 4 times of 200. It hangs on how long a scan takes, so a pass proves little, a miss proves the fix wrong.
- **Fix:** control a8a6b582 (C7).

**Resets:** CLEAN. **Console:** `forceload remove all`

## Part 6: building (about 39 minutes, same start)

**Console**, once:
```
forceload add 0 2000 31 2191
forceload add 0 2192 95 2303
forceload add 288 288 319 319
forceload add 592 592 607 607
forceload add -16 480 31 511
forceload add -16 992 15 1007
```
(5 s)

### 6.1 Sand without what holds it
CLEAN. **Console:** `scoreboard players set @p msand 0`, `fill 10 -60 2080 12 -60 2082 sandstone`, `fill 10 -59 2080 12 -59 2082 sand`, `item replace entity @p hotbar.0 with sand 64`, `item replace entity @p hotbar.1 with sandstone 5`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 8.5 -60 2095.5`, (3 s). **Client:** `#sel 1 10 -60 2080`, `#sel 2 12 -59 2082`, `#sel copy 10 -60 2080`, `#sel paste 10 -60 2090`, at most 90 s. Then **console:** `scoreboard players get @p msand`, `give @p sandstone 4`. **Client:** `#resume`, (60 s). **Console:** `execute if blocks 10 -60 2080 12 -59 2082 10 -60 2090 all`
- **Pass:** first a pause with "Missing materials", "4x ...sandstone" and "Would fall", msand 0; then "Done building" and "Test passed". **Before:** no pause in 90 s, msand 3 or more.
- **Fix:** builder-b f76bdc94 (4).

### 6.2 Slabs in a pond
CLEAN. **Console:** `scoreboard players set @p mslab 0`, `fill 9 -61 2050 17 -61 2056 water`, `fill 10 -60 2065 14 -60 2067 oak_slab`, `item replace entity @p hotbar.0 with oak_slab 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 7.5 -60 2053.5`, (3 s). **Client:** `#sel 1 10 -60 2065`, `#sel 2 14 -60 2067`, `#sel copy 10 -60 2065`, `#sel paste 11 -61 2052`, at most 120 s
- **Look at:** chat, `scoreboard players get @p mslab`, `fill 11 -61 2052 15 -61 2054 stone replace oak_slab[waterlogged=true]`.
- **Pass:** "Done building", mslab 0, 15 blocks. **Before:** never done, mslab above 5 after 60 s.
- **Fix:** builder-b 25f7c09b (3).

### 6.3 Stone for deepslate
CLEAN, then **client:** `#buildSubstitutes stone->deepslate`. **Console:** `scoreboard players set @p mdeep 0`, `fill 10 -58 2120 13 -58 2122 stone`, `item replace entity @p hotbar.0 with deepslate 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `setblock 9 -60 2131 dirt`, `fill 8 -60 2132 9 -59 2132 dirt`, `tp @p 9.5 -58 2132.5`, (3 s). **Client:** `#sel 1 10 -58 2120`, `#sel 2 13 -58 2122`, `#sel copy 10 -58 2120`, `#sel paste 10 -58 2131`, at most 120 s
- **Look at:** `scoreboard players get @p mdeep`, then `fill 10 -58 2131 13 -58 2133 stone replace deepslate[axis=y]` and `fill 10 -58 2131 13 -58 2133 stone replace deepslate`.
- **Pass:** "Done building", the two together 12, mdeep 0. **Before:** mdeep 3 or more, not done.
- **Check the set-up:** if the first count is 12, nothing was laid sideways and the check says nothing. Repeat it from another side.
- **Fix:** builder-b 069be26a (6).

### 6.4 The barrel behind
Moved from z 3057 to z 2257. CLEAN. **Console:** `fill 8 -60 2257 28 -60 2260 stone`, then for x = 10, 14, 18, 22, 26: `setblock x -59 2261 dirt`, `setblock x -59 2262 barrel`. Then `give @p cobblestone 64`.
For each x: **console** `tp @p x.5 -59 2260.5 0 41`, (3 s), **client** `#sel 1 x -59 2261`, `#sel 2 x -59 2261`, `#sel set cobblestone`, at most 15 s, `#stop`, `#sel clear`; close any open screen. Then **console:** `scoreboard players get @p barrels`, `fill 10 -59 2261 26 -59 2261 stone replace cobblestone`
- **Check the set-up first:** with that look the crosshair is on the dirt, and on the barrel once the dirt is gone.
- **Pass:** no score (or 0), and 5 blocks. **Before:** 3 or more.
- **Fix:** builder-a 8f8fc47e (D).

### 6.5 A ceiling, with only cobbled deepslate at hand
Moved from z 3000 to z 2200. CLEAN. **Console:**
```
fill 10 -54 2200 12 -54 2202 deepslate
fill 13 -55 2201 73 -55 2201 deepslate
setblock 74 -56 2201 deepslate
setblock 75 -57 2201 deepslate
setblock 76 -58 2201 deepslate
setblock 77 -59 2201 deepslate
setblock 78 -60 2201 deepslate
give @p diamond_pickaxe
give @p cobbled_deepslate 64
tp @p 11.5 -60 2201.5
```
(3 s) **Client:** `#sel 1 10 -60 2200`, `#sel 2 12 -54 2202`, `#sel cleararea`, at most 90 s, `#stop`, `#sel clear`. **Console:** `fill 10 -54 2200 12 -54 2202 glass replace deepslate`
- **Pass:** "No blocks were filled". **Before:** stands below it, 9 blocks.
- **Fix:** builder-a 113932ba (A).

### 6.6 A lying log and an upper slab
Moved from z 3042 to z 2242. CLEAN. **Console:** `fill 8 -60 2243 16 -57 2243 stone`, `setblock 10 -60 2242 oak_log[axis=z]`, `setblock 12 -60 2242 oak_slab[type=top]`, `give @p oak_log 64`, `give @p oak_slab 64`, `tp @p 11.5 -60 2239.5`, (3 s). **Client:** `#sel 1 10 -60 2242`, `#sel 2 12 -60 2242`, `#sel copy 10 -60 2242`. **Console:** `setblock 10 -60 2242 dirt`, `setblock 12 -60 2242 dirt`, (1 s). **Client:** `#sel paste 10 -60 2242`, at most 30 s, `#stop`, `#sel clear`. **Console:** `execute if block 10 -60 2242 oak_log[axis=z] if block 12 -60 2242 oak_slab[type=top]`
- **Pass:** "Test passed", "Done building", no "Missing materials". **Before:** "Missing materials for at least", paused.
- **Fix:** builder-a 8ef0f82e (C).

### 6.7 Layers switched off during a build
CLEAN. **Console:** `fill 10 -60 2000 13 -56 2000 cobblestone`, `item replace entity @p hotbar.0 with cobblestone 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 8.5 -60 2005.5`, (3 s). **Client:** `#buildInLayers true`, `#sel 1 10 -60 2000`, `#sel 2 13 -56 2000`, `#sel copy 10 -60 2000`, `#sel paste 10 -60 2010`; as soon as chat says "Starting layer 1" `#buildInLayers false`, at most 90 s. **Console:** `fill 10 -60 2010 13 -56 2010 stone replace cobblestone`
- **Pass:** "Done building" within 90 s and 20 blocks. **Before:** "Done building" with 4 to 8.
- **Fix:** builder-b b67b2acf (1).

### 6.8 A layer height of 0
CLEAN, then **client:** `#layerHeight 0`, `#buildInLayers true`. **Console:** `fill 10 -60 2020 13 -56 2020 cobblestone`, `item replace entity @p hotbar.0 with cobblestone 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 8.5 -60 2025.5`, (3 s). **Client:** `#sel 1 10 -60 2020`, `#sel 2 13 -56 2020`, `#sel copy 10 -60 2020`, `#sel paste 10 -60 2030`, at most 90 s. **Console:** `fill 10 -60 2030 13 -56 2030 stone replace cobblestone`
- **Pass:** 20 blocks, at most 6 lines "Starting layer", "Done building" within 90 s. **Before:** hundreds of such lines a second; send `#stop` at 5 s there.
- **Fix:** builder-b 39307d60 (2).

### 6.9 Past the build limit
CLEAN. **Console:** `fill 5 317 2100 20 317 2110 stone`, `item replace entity @p hotbar.0 with cobblestone 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 8.5 318 2105.5`, (3 s). **Client:** `#sel 1 12 318 2105`, `#sel 2 13 321 2105`, `#sel set cobblestone`, at most 60 s, `#stop`. **Console:** `fill 12 318 2105 13 319 2105 stone replace cobblestone`
- **Pass:** "4 blocks are above or below what the world has room for", then "Unable to do it. Pausing", 4 blocks. **Before:** neither line in 60 s, it goes on clicking.
- **Fix:** builder-b 40aa2e06 (5).

### 6.10 A repeated build, each time looked at anew
CLEAN. **Console:** `tp @p 598.5 -60 600.5`, (3 s), `fill 600 -60 600 603 -60 601 oak_planks`, `setblock 600 -60 600 stone`, `setblock 602 -60 600 stone`, `setblock 601 -60 601 stone`, `setblock 603 -60 601 stone`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p hotbar.1 with andesite 64`. **Client:** `#buildRepeat 0,0,1`, `#buildRepeatCount 2`, `#buildRepeatSneaky false`, `#sel 1 600 -60 600`, `#sel 2 603 -60 600`, `#sel replace stone andesite`, until "Done building", at most 60 s. **Console:**
```
execute if block 600 -60 600 andesite
execute if block 602 -60 600 andesite
execute if block 601 -60 601 andesite
execute if block 603 -60 601 andesite
fill 600 -60 600 603 -60 601 stone replace oak_planks
```
- **Pass:** four times "Test passed", and 4 planks. **Before:** andesite at 600 and 602 -60 601 instead, the stone in that row stays.
- **Fix:** hands 97bd9e3f (5).

### 6.11 Creative with a sword in the first slot
CLEAN. **Console:** `gamemode creative @p`, `tp @p 298.5 -60 302.5`, (3 s), `fill 300 -60 300 304 -60 304 short_grass`, `item replace entity @p hotbar.0 with diamond_sword`, `item replace entity @p hotbar.1 with dirt`. **Client:** `#sel 1 300 -60 300`, `#sel 2 304 -60 304`, `#sel cleararea`, (60 s), `#stop`. **Console:** `fill 300 -60 300 304 -60 304 stone replace short_grass`
- **Pass:** "No blocks were filled". **Before:** 25, or nearly, it clicks at the first one for ever.
- **Fix:** hands f6cde8f6 (1).

### 6.12 Through a waterfall, both halves
CLEAN. **Console:** `setblock 0 -55 500 water`, (5 s), `tp @p 20.5 -60 500.5`, `give @p stone 64`, (3 s)
- **Check the set-up first:** `execute if block 0 -60 500 water[level=8]` says "Test passed".
- **a. Client:** `#sel 1 0 -60 500`, `#sel 2 0 -60 500`, `#sel set stone`, at most 60 s, `#stop`, `#sel clear`. **Pass:** `execute if block 0 -60 500 stone` within 60 s. (The old build passes too, upstream's change alone says "Unreplaceable liquids" and pauses.)
- **b. Console:** `setblock 0 -60 500 air`, `setblock 4 -60 500 dirt`, `tp @p 20.5 -60 500.5`, (3 s). **Client:** `#sel 1 0 -60 500`, `#sel 2 4 -60 500`, `#sel cleararea`. **Pass:** the dirt is gone within 60 s, then "Unreplaceable liquids". **Before:** the dirt stays while he heads for the waterfall.
- **Fix:** upstream 2d3da566 and 7f101f5f (9).
- **After it, console:** `fill -9 -60 491 9 -55 509 air`

### 6.13 A wall torch that nobody can place, at most 4 minutes
Moved from z 3080 to z 2280. CLEAN. **Console:**
```
fill 10 -60 2280 12 -60 2282 cobblestone
fill 24 -60 2280 26 -60 2282 cobblestone
fill 10 -60 2294 12 -60 2296 cobblestone
fill 24 -60 2294 26 -60 2296 cobblestone
setblock 26 -53 2297 glass
setblock 26 -53 2296 wall_torch[facing=north]
tp @p 14.5 -60 2284.5
```
(3 s) **Client:** `#sel 1 10 -60 2280`, `#sel 2 26 -53 2296`, `#sel copy 10 -60 2280`. **Console:** `setblock 26 -53 2296 air`, `fill 10 -60 2280 26 -60 2296 stone replace cobblestone`, `clear @p`, `give @p diamond_pickaxe`. **Client:** `#sel paste 10 -60 2280`
Every second, **console:** `tp @e[type=item] @p` (the drops have to be picked up). After each "Pausing" wait 2 s, `#resume`, at most 10 times. Then `#stop`, `#sel clear`, **console:** `fill 10 -60 2280 26 -60 2296 glass replace stone`
- **Pass:** "No blocks were filled", and the last message lacks only the wall_torch. **Before:** 9 or more, however often it's resumed.
- **Fix:** builder-a 8e31ab2a (E).

### 6.14 A block of stone to dig, compared with 2.4
The same lines as in 2.4, `fill` included. CLEAN. **Console:** `fill 0 -60 1000 6 -56 1006 stone`, `item replace entity @p hotbar.0 with iron_pickaxe`, `tp @p -2.5 -60 1003.5`, (3 s). **Client:** `#sel 1 0 -60 1000`, `#sel 2 6 -56 1006`, `#sel cleararea`, at most 6 min
- **Look at:** with the recorder, how often he starts on another block before the last one broke, and the time.
- **Pass:** at most 5 times in 245 blocks, all gone, and no longer than 5% over 2.4. **Before:** more often.
- This fix changes every dig, so this is the check for what it costs. If part 2 was left out, only the first two halves count.
- **Fix:** upstream ac7a93cd (14).

### 6.15 Filling with furnaces and stairs
Moved from z 3020 to z 2220. CLEAN. **Console:** `give @p furnace 64`, `give @p oak_stairs 64`, `tp @p 8.5 -60 2222.5 0 0`, (3 s). **Client:** `#sel 1 10 -60 2220`, `#sel 2 14 -60 2224`, `#sel set furnace`, at most 60 s, `#stop`, `#sel clear`, `#sel 1 10 -60 2230`, `#sel 2 14 -60 2234`, `#sel set oak_stairs`, at most 60 s, `#stop`, `#sel clear`. **Console:** `fill 10 -60 2220 14 -60 2224 stone replace furnace`, `fill 10 -60 2230 14 -60 2234 stone replace oak_stairs`
- **Pass:** 25 and 25, "Done building" twice.
- **Before:** stands still, at most 12 of the furnaces.
- **Fix:** builder-a d1f00716 (B).

### 6.16 Double slabs
CLEAN. **Console:**
```
scoreboard players set @p mslab 0
fill 10 -60 2180 14 -60 2184 oak_slab[type=double]
item replace entity @p hotbar.0 with oak_slab 64
item replace entity @p hotbar.8 with diamond_pickaxe
tp @p 8.5 -60 2195.5
```
(3 s) **Client:** `#sel 1 10 -60 2180`, `#sel 2 14 -60 2184`, `#sel copy 10 -60 2180`, `#sel paste 10 -60 2190`, at most 180 s
- **Look at:** chat, `scoreboard players get @p mslab`, `fill 10 -60 2190 14 -60 2194 stone replace oak_slab[type=double]`.
- **Pass:** "Done building", 25 blocks, mslab at most 2.
- **Before:** pauses at once, "Missing materials ... type=double", 0 blocks.
- **Fix:** builder-b d0b6e5ec (8).

**Resets:** CLEAN. **Console:** `forceload remove all`

## Part 7: commands and waypoints (about 8 minutes, same start)

**Console**, once: `forceload add 0 1690 111 1780`, (5 s)

### 7.1 A bed is saved on a right click
CLEAN. The bed of 1.16 still stands (else its two `setblock` lines for the bed). **Client:** `#wp clear bed`. **Console:** `tp @p 9.5 -60 1700.5 -90 50`, (3 s). Right click the bed with the use key, twice. **Client:** `#wp list bed`
- **Check the set-up first:** the crosshair is on the bed.
- **Pass:** exactly one BED in the list. **Before:** "No waypoints found by that tag".
- **Fix:** commands b6954dcd (2).
- **After it, console:** `fill 10 -60 1700 11 -60 1700 air`, `spawnpoint @p 0 -60 0`

### 7.2 Odd values
CLEAN. **Console:** `tp @p 0.5 -60 1700.5`, (3 s), `summon pig 6 -60 1700 {NoAI:1b}`. **Client:** `#pathingMapLoadFactor 1`, `#smoothLookTicks -1`, `#followTargetMaxDistance 50000`, `#goto 0 -60 1710`, (10 s), `#follow entities`, (10 s), `#stop`
- **Pass:** the game stays open, he gets there, then to within 3 blocks of the pig. **Before:** the game closes at the first. After a crash take the three out of settings.txt.
- **Fix:** commands 09493485 (8).

### 7.3 #follow and censorCoordinates
CLEAN. **Console:** `tp @p 0.5 -60 1700.5`, (3 s), `summon pig 6 -60 1700 {NoAI:1b}`, (1 s). **Client:** `#censorCoordinates true`, `#follow entities`, (1 s), `#proc`, `#stop`
- **Pass:** the display name is `Following [Pig]`. **Before:** it has x=, y=, z= in it.
- **Fix:** commands e27c34b3 (7).
- **After it, console:** `kill @e[type=pig]`

### 7.4 #surface
CLEAN. **Console:** `fill 92 -60 1692 108 39 1708 stone`, `fill 99 -20 1699 101 -18 1701 air`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p hotbar.1 with cobblestone 64`, `tp @p 100.5 -20 1700.5`, (3 s). **Client:** `#surface`, (90 s), `#surface`
- **Pass:** at 100 40 1700 within 90 s, and the second says "Already at surface". **Before:** "Already at surface" at y -20, he doesn't move.
- **Fix:** commands 14ec332c (3).
- **After it, console:** `fill 92 -60 1692 108 39 1708 air`

### 7.5 #tunnel with two numbers
CLEAN. **Console:** `tp @p 0.5 -60 1700.5`, (3 s). **Client:** `#tunnel 3 3`, (5 s)
- **Pass:** "Not enough arguments", he hasn't moved. **Before:** "Goal: GoalStrictDirection" and off he goes.
- **Fix:** commands fab1a22b (5).

### 7.6 #goto a block that can't be mined
CLEAN. **Console:** `setblock 10 -60 1720 barrel`, `setblock 10 -59 1720 water`, `tp @p 0.5 -60 1720.5`, (5 s). **Client:** `#goto barrel`, at most 15 s. Close an open screen.
- **Pass:** beside it within 15 s, never more than 15 blocks away from it. **Before:** he runs off exploring.
- **Fix:** commands fb5deb7e (6).
- **After it, console:** `fill 0 -60 1711 20 -59 1729 air`

### 7.7 #goto a smoker opens it
CLEAN. **Console:** `setblock 10 -60 1740 smoker`, `tp @p 0.5 -60 1740.5`, (3 s). **Client:** `#goto smoker`, (10 s). Close the screen. **Console:** `scoreboard players get @p smoker`
- **Pass:** it is 1. **Before:** he stops beside it, no score.
- **Fix:** commands a1a8851c (9).

### 7.8 #home
CLEAN. **Client:** `#wp clear home`. **Console:** `tp @p 0.5 -60 1760.5`, (3 s). **Client:** `#sethome`. **Console:** `tp @p 20.5 -60 1760.5`, (1 s). **Client:** `#sethome`. **Console:** `tp @p 10.5 -60 1770.5`, (1 s). **Client:** `#home`, (15 s)
- **Pass:** at 20 -60 1760. **Before:** "Multiple waypoints were found:", he stays.
- **Fix:** commands 93a87619 (13).

### 7.9 #explorefilter
**Client:** `#explorefilter filter.json` (the file from part 0, in the game folder)
- **Pass:** "Explore filter applied. Inverted: false". **Before:** "File not found".
- **Fix:** commands 6ff47c75 (12).

### 7.10 One waypoint twice
CLEAN. **Client:** `#wp clear user`, `#wp save user base 10 -60 600`, (3 s), `#wp save user base 10 -60 600`, `#wp list user`, `#wp info base`
- **Pass:** one entry, with the time of the second. **Before:** two entries.
- **Fix:** upstream 75513688 and cb18f157 (10).

### 7.11 #wp restore with a negative number
**Client:** `#wp restore -1`
- **Pass:** "Restored 0 waypoints". **Before:** "An unhandled exception occurred".
- **Fix:** commands 0d8f4c31 (10).

### 7.12 Suggestions for #follow entity
Type `#follow entity zomb` in the chat without Enter, look at the suggestions (picture), leave the chat with Escape.
- **Pass:** minecraft:zombie is suggested. **Before:** nothing.
- **Fix:** commands f90fb561 (14).

**Resets:** CLEAN. **Client:** `#wp clear home`, `#wp clear user`. **Console:** `forceload remove all`

<!-- ROUND 2 STARTS HERE -->
## Part 10: round 2 (about 55 minutes, same start)

It stands here because part 8 closes the game. The other round 2 checks are 1.12, 1.23 to 1.26, 2.6 and 9.10. **Console**, once:
```
forceload add -16 20000 47 20015
forceload add -16 20096 47 20111
forceload add 0 20200 31 20207
forceload add 0 20288 31 20319
forceload add 584 80 735 127
forceload add 0 21000 15 21015
forceload add 0 21100 15 21103
forceload add 16 22000 63 22047
forceload add -48 23960 47 24039
forceload add 0 24096 47 24111
forceload add 0 24192 47 24207
forceload add -48 21296 47 21311
forceload add 0 25000 31 25183
forceload add 0 26690 850 26710
```
(10 s)

### 10.1 A bridge that starts at stairs or a chest
CLEAN. **Console:** `fill 0 100 20000 20 100 20004 air`, `fill 0 100 20000 4 100 20004 stone`, `fill 11 100 20000 15 100 20004 stone`, `scoreboard players set @p chests 0`
Three times, with E = `oak_stairs[facing=west]`, `oak_stairs[facing=east]`, `chest`: **console** `fill 5 100 20000 10 100 20004 air`, `fill 4 100 20000 4 100 20004 E`, `clear @p`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p hotbar.1 with cobblestone 64`, `tp @p 1.5 101 20002.5`, (3 s), first hotbar slot in the hand, **client** `#goto 13 101 20002`, at most 30 s. Last, `scoreboard players get @p chests`
- **Pass:** across within 15 s, 3 of 3, chests 0. **Before:** leans over the edge for ever.
- **Fix:** bridges 42e1b730 (1).

### 10.2 Lifted off a platform
CLEAN. **Console:** `fill -5 99 20096 40 99 20104 end_stone`. 10 times, **console:** `effect give @p instant_health 1 4 true`, `item replace entity @p hotbar.0 with cobblestone 64`, `tp @p -4 100 20104`, (3 s). **Client:** `#goto 40 100 20096`, (2 s). **Console:** `effect give @p levitation 10 0`. At most 40 s
- **Pass:** comes down on the platform every time and goes on by himself. **Before:** about one in four goes over the rim.
- **Fix:** bridges 63602d5e (4).

### 10.3 A shulker in the way
CLEAN. **Console:** `tp @p 0.5 -60 20203.5`, (3 s), `summon shulker 10 -60 20203`. **Client:** `#goto 20 -60 20203`, at most 30 s
- **Check the set-up first:** the shulker is still there, in the straight way.
- **Pass:** walks round it, no "taken too long". **Before:** pushes, timeouts.
- **Fix:** bridges 123810d2 (5).

### 10.4 Adventure mode
The wall of 1.24 (else its two `fill` lines). CLEAN, then **client:** `#allowPlace false`. **Console:** `give @p iron_pickaxe`, `tp @p 600.5 -60 100.5`, (3 s), `gamemode adventure @p`. **Client:** `#goto 610 -60 100`, at most 30 s, `#mine stone`, (3 s). **Console:** `gamemode survival @p`
- **Pass:** through the gap at z 112, there within 15 s; `#mine` says "Unable to mine in adventure mode". **Before:** pushes against the wall for ever.
- **Fix:** refused 76c2cbf5 (X2).

### 10.5 Put back again and again
CLEAN, then **client:** `#allowPlace false`. **Console:** `tp @p 678.5 -60 100.5`, (3 s), `setblock 680 -61 80 repeating_command_block{auto:1b,Command:"execute as @a[x=685,y=-61,z=90,dx=6,dy=4,dz=20] run tp @s 684.5 -60 100.5"}`. **Client:** `#goto 700 -60 100`, (40 s)
- **Check the set-up first:** `tp @p 687 -60 100` puts him at 684.5. Then back to 678.5.
- **Pass:** "I get put back here again and again" within 30 s, then he stands still. **Before:** runs into it for as long as you watch, nothing in chat.
- **Fix:** refused c78ed395 (X3).
- **After it, console:** `setblock 680 -61 80 grass_block`

### 10.6 Out of a lava lake
CLEAN, then **client:** `#allowPlace false`. **Console:** `fill 719 -64 89 735 -61 111 stone`, `fill 720 -63 90 734 -61 110 lava`, `effect give @p fire_resistance 300`, `tp @p 725.5 -61 100.5`. **Client,** at once: `#goto 712 -60 100`, at most 30 s
- **Pass:** out of the lava within 15 s, at 712 -60 100 within 20 s. **Before:** "No path found" at once, he sinks to the bottom.
- **Fix:** refused bbe2fd04 (X4).

### 10.7 From a flooded room into a low flooded passage
CLEAN, then **client:** `#allowBreak false`. **Console:**
```
fill 0 -61 24100 17 -56 24108 stone
fill 1 -60 24101 6 -58 24107 air
fill 11 -60 24101 16 -58 24107 air
fill 7 -60 24104 10 -59 24104 air
fill 1 -60 24101 6 -60 24107 water
fill 11 -60 24101 16 -60 24107 water
fill 7 -60 24104 10 -60 24104 water
tp @p 2.5 -60 24104.5
```
(3 s) **Client,** five times: `#goto 14 -60 24104`, (15 s), `#goto 2 -60 24104`, (15 s)
- **Pass:** all ten arrive in their 15 s, "taken too long" never. **Before:** "This movement has taken too long" in most of the ten.
- **Fix:** mine2 7e3dfa76 (3).

### 10.8 Straight up with allowBreak off
CLEAN, then **client:** `#allowBreak false`. **Console:** `item replace entity @p hotbar.0 with dirt 64`, `tp @p 0.5 -60 21000.5`, (3 s). **Client:** `#goto 0 -44 21000`, at most 30 s
- **Pass:** at y -44 within 20 s, and "Something has changed in the world" never. **Before:** 199dbb39 says it after every block, 16 times. c11cd653 doesn't (nothing got worse).
- **Fix:** babf6bf5.

### 10.9 Down onto a scaffolding tower
Off ice, as he comes in faster there. WALK. **Console:** `fill 0 -50 21100 5 -50 21100 packed_ice`, `fill 6 -60 21100 6 -53 21100 scaffolding[distance=0]`
24 times, with x = 0.3, 0.8, 1.3 ... 5.8 and z = 21100.3, then 21100.7: **console** `tp @p <x> -49 <z>`, (2 s), **client** `#goto 6 -52 21100`, (7 s), **console** `data get entity @p Pos`, **client** `#stop`
- **Check the set-up first:** all 8 scaffoldings still stand.
- **Pass:** 24 of 24 at y -52, "This movement has taken too long" never. **Before:** 199dbb39 sinks in about 1 of 7 (17 of 120 in the simulation). c11cd653 finds no path.
- **Fix:** 4363afb3.

### 10.10 #goto stone where no stone can be reached
48 x 48 stone under one layer of grass. CLEAN, then **client:** `#allowBreak false`. **Console:** `fill 16 -63 22000 63 -62 22047 stone`, `tp @p 40.5 -60 22024.5`, (5 s). **Client:** `#goto stone`, (40 s). **Console:** `data get entity @p Pos`
- **Pass:** at least 30 blocks from the start, at most 5 lines "Unable to find any path to". (He goes exploring after one failed search. In the next chunk he sees more of it, so the line can come again.) **Before:** 199dbb39 tries one after another and stays, still on the stone after 40 s. c11cd653 passes.
- **Fix:** 399c41e7.

### 10.11 Strip mining in deepslate
CLEAN. **Console:** `tp @p 0.5 -60 24000.5`, (3 s), `fill -40 -60 23970 40 -55 24030 deepslate`, `fill 0 -59 24000 0 -58 24000 air`, `tp @p 0.5 -59 24000.5`, `item replace entity @p hotbar.0 with iron_pickaxe`, `item replace entity @p hotbar.1 with cobblestone 64`. **Client:** `#legitMine true`, `#mine diamond_ore`, (30 s). **Console:** `data get entity @p Pos`
- **Pass:** no "canceling mine", at least 8 blocks from the start, y -59 or -58. **Before:** "canceling mine" within 6 s, not a block dug.
- **Fix:** mine2 e1f1b987 (1).

### 10.12 The level in the nether
CLEAN. **Console:** `execute in minecraft:the_nether run forceload add 3998 3998 4002 4002`, (5 s), `execute in minecraft:the_nether run fill 3998 13 3998 4002 13 4002 netherrack`, `execute in minecraft:the_nether run fill 3998 14 3998 4002 16 4002 air`, `item replace entity @p hotbar.0 with diamond_pickaxe`, `item replace entity @p hotbar.1 with netherrack 64`, `execute in minecraft:the_nether run tp @p 4000.5 14 4000.5`. **Client:** `#legitMine true`, `#mine ancient_debris`. Read the position at 30 s and at 60 s
- **Check the set-up first:** solid rock round the hole, no lava runs in. Else the same 200 further in x.
- **Pass:** y from 10 to 20 both times, at least 20 blocks away. **Before:** y under 8 at 60 s.
- **Fix:** mine2 7ae29481 (2).
- **After it, client:** `#stop`. **Console:** `execute in minecraft:overworld run tp @p 0.5 -60 24204.5`, `execute in minecraft:the_nether run forceload remove all`

### 10.13 legitMine turned on in the middle
CLEAN. **Console:** `tp @p 0.5 -60 24200.5`, (3 s), `fill 39 -60 24199 41 -58 24201 stone`, `setblock 40 -59 24200 diamond_ore`, `item replace entity @p hotbar.0 with iron_pickaxe`. **Client:** `#mine diamond_ore`, (1 s), `#legitMine true`, (30 s). **Console:** `execute if block 40 -59 24200 diamond_ore`
- **Check the set-up first:** he starts running towards x 40.
- **Pass:** "Test passed". **Before:** "Test failed", the ore is broken.
- **Fix:** mine2 37bf4194 (4).

### 10.14 #mine and a diamond that slides away (weak)
On ice and not on running water: he never steps into running water, so an item in there is out of reach before and after the fix, and he goes for something else. CLEAN. **Console:** `fill 0 -61 21299 40 -61 21301 packed_ice`, `setblock -40 -60 21300 diamond_ore`. 3 times, **console:** `clear @p`, `kill @e[type=item]`, `item replace entity @p hotbar.0 with iron_pickaxe`, `tp @p 2.5 -60 21300.5 -90 0`, (3 s), `summon item 6.5 -60 21300.5 {Item:{id:"minecraft:diamond",count:1},Motion:[0.6d,0.0d,0.0d]}`. **Client,** at once: `#mine diamond_ore`. Read X and `clear @p diamond 0` twice a second until he has it, at most 15 s, `#stop`
- **Check the set-up first:** without him the item slides about 15 blocks in 4 s.
- **Pass:** 3 of 3: he has the diamond within 15 s, and until then X never falls more than 3 below its highest. **Before:** my guess, not simulated: he turns to the ore and back as long as it slides. Report the X values.
- **Fix:** 446133f0. MineProcessTest is the proof.

### 10.15 Up through a carpet
CLEAN. **Console:**
```
tp @p 8.5 -60 25024.5
(3 s)
fill 10 -60 25000 18 -60 25008 red_carpet
fill 12 -56 25004 15 -56 25004 oak_planks
fill 10 -60 25020 18 -60 25028 red_carpet
setblock 12 -56 25024 oak_planks
item replace entity @p hotbar.0 with red_carpet 32
item replace entity @p hotbar.1 with cobblestone 64
item replace entity @p hotbar.2 with oak_planks 64
scoreboard players set @p mcarpet 0
```
**Client:** `#sel 1 10 -60 25000`, `#sel 2 18 -56 25008`, `#sel copy 10 -60 25000`, `#sel paste 10 -60 25020`, at most 120 s. **Console:** `scoreboard players get @p mcarpet`, `execute if blocks 10 -60 25000 18 -56 25008 10 -60 25020 all`
- **Pass:** "Done building", mcarpet at most 6, "Test passed". **Before:** not done, mcarpet above 10.
- **Fix:** builder2 f6cd6f0b (1).

### 10.16 Clearing an area with a pond in it
CLEAN. **Console:** `tp @p 7.5 -60 25051.5`, (3 s), `fill 10 -61 25050 13 -61 25053 water`, `item replace entity @p hotbar.0 with dirt 64`, `item replace entity @p hotbar.1 with iron_shovel`. **Client:** `#sel 1 9 -61 25049`, `#sel 2 14 -61 25054`, `#sel cleararea`, at most 120 s. **Console:** `fill 9 -61 25049 14 -61 25054 glass replace air`
- **Pass:** "Done building" and 36. **Before:** neither.
- **Fix:** builder2 9eddbb12 (2).

### 10.17 The rest is in the backpack
CLEAN. **Console:** `item replace entity @p hotbar.0 with red_carpet 20`, `item replace entity @p inventory.10 with red_carpet 64`, `tp @p 8.5 -60 25075.5`, (3 s). **Client:** `#sel 1 10 -60 25070`, `#sel 2 17 -60 25077`, `#sel set red_carpet`, at most 60 s. **Console:** `fill 10 -60 25070 17 -60 25077 glass replace red_carpet`
- **Pass:** 20 carpets, "44x", "in your inventory", "Pausing". **Before:** 20 carpets and no word.
- **Fix:** builder2 355975bb (3).

### 10.18 A porch
CLEAN. **Console:**
```
tp @p 11.5 -60 25116.5
(3 s)
fill 10 -60 25101 10 -59 25101 oak_log
fill 16 -60 25101 16 -59 25101 oak_log
fill 10 -58 25101 16 -58 25101 oak_log[axis=x]
fill 10 -58 25100 16 -58 25100 oak_slab[type=top]
fill 10 -58 25102 16 -58 25102 oak_stairs[facing=north,half=top]
fill 9 -60 25116 9 -54 25126 stone
item replace entity @p hotbar.0 with oak_log 64
item replace entity @p hotbar.1 with oak_slab 64
item replace entity @p hotbar.2 with oak_stairs 64
item replace entity @p hotbar.3 with cobblestone 64
```
**Client:** `#sel 1 10 -60 25100`, `#sel 2 16 -58 25102`, `#sel copy 10 -60 25100`, `#sel paste 10 -60 25120`, at most 120 s. **Console:** `execute if blocks 10 -60 25100 16 -58 25102 10 -60 25120 all`
- **Pass:** "Done building" and "Test passed". **Before:** "Missing materials", 4 of the 25 blocks.
- **Fix:** builder2 dcb8d797 (4).

### 10.19 A burning furnace
CLEAN. **Console:** `tp @p 8.5 -60 25171.5`, (3 s), `fill 10 -60 25150 14 -59 25154 cobblestone hollow`, `fill 11 -60 25151 13 -59 25153 air`, `setblock 11 -60 25151 furnace[facing=north]`, `setblock 11 -60 25171 furnace[facing=north,lit=true]`, `item replace entity @p hotbar.0 with cobblestone 64`, `scoreboard players set @p mfurnace 0`. **Client:** `#sel 1 10 -60 25150`, `#sel 2 14 -59 25154`, `#sel copy 10 -60 25150`, `#sel paste 10 -60 25170`, at most 60 s. **Console:** `scoreboard players get @p mfurnace`
- **Check the set-up first:** `execute if block 11 -60 25171 furnace[lit=true]` passes before the paste.
- **Pass:** "Done building", mfurnace 0. **Before:** mfurnace 1 or more.
- **Fix:** builder2 fe61e483 (5).

### 10.20 Two commands at once, 20 tries (weak)
CLEAN. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 10100.5`, (3 s), `setblock -20 -60 10100 diamond_ore`. Each try, **console:** `tp @p 0.5 -60 10100.5`, (2 s). **Client:** `#goto 500 10100`, (1 s), `#mine diamond_ore` and at once `#goto 90 10100`, (1 s), `#proc`, `#stop`
- **Pass:** `#proc` names "Custom Goal" 20 of 20. **Before:** "Mine" in some, or in none.
- **Fix:** orders fa41b97d (O2).

### 10.21 Hovering in creative, 3 rounds, Z = 10300, 10400, 10500
CLEAN. Each round, **console:** `gamemode creative @p`, `tp @p 0.5 -60 Z.5`, (3 s). Press the jump key twice within a quarter of a second. **Console:** `tp @p 0.5 -45 Z.5`, (2 s). **Client:** `#goto 30 -60 Z`, (20 s). **Console:** `data get entity @p Pos`
- **Check the set-up first:** Y is still -45 before the `#goto`.
- **Pass:** 3 of 3: X between 30 and 31, Y -60. **Before:** Y stays -45, "No path found".
- **Then over the void, once, still flying** (press the key again if not). **Console:** `execute in minecraft:the_end run tp @p 300.5 80 300.5`, (5 s; Y has to stay 80). **Client:** `#goto 0 300`, (5 s). **Pass:** Y is still 80. **Before:** the same.
- **Fix:** orders 34f72e2e (O4).
- **After it, client:** `#stop`. **Console:** `execute in minecraft:overworld run tp @p 0.5 -60 10600.5`, `gamemode survival @p`

### 10.22 disconnectOnArrival and #mine
CLEAN. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 10600.5`, (3 s), `setblock 5 -60 10600 diamond_ore`, the same at x 10, 15, 20 and 25. **Client:** `#disconnectOnArrival true`, `#mine diamond_ore`, (30 s). **Console:** `fill 5 -60 10600 25 -60 10600 stone replace diamond_ore`. **Client:** `#stop`, `#goto 60 10600`, (15 s). Join again
- **Pass:** still on the server after the 30 s, "No blocks were filled". Then the `#goto` does log off at X 60. **Before:** logged off after the first ores.
- **Fix:** orders 1cfae582 (O5).

### 10.23 A chest is open (leave out unless the program can send commands while a screen is open)
CLEAN, then **client:** `#allowInventory true`. **Console:** `tp @p 0.5 -60 10700.5`, (3 s), `item replace entity @p hotbar.N with ender_pearl 16` for N 0 to 8, `item replace entity @p inventory.0 with dirt 64`, `setblock 1 -60 10701 chest`. Open the chest with the use key, (2 s), with it open **client** `#goto 0 -50 10700`, (5 s), close it, (20 s)
- **Pass:** `execute if entity @e[type=ender_pearl]` never passes while it's open, `clear @p ender_pearl 0` finds 144 at the end, Y is -50. **Before:** one pearl is thrown.
- **Fix:** orders 7e88e20d (O6).

### 10.24 "reset" after a setting's name
CLEAN. **Client:** `#maxFallHeightNoWater 5`, `#maxFallHeightNoWater reset`, `#prefix reset`, `#goal 1 2`
- **Pass:** "Successfully reset maxFallHeightNoWater to 3", "Successfully reset prefix to #", "Goal: GoalXZ". **Before:** "Expected a valid value", then "Successfully set prefix to reset", and `#goal 1 2` goes to public chat. To get out: `resetprefix #`.
- **Fix:** orders 2c02031b (O7).

### 10.25 #sel on a path
CLEAN. **Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`, `tp @p 0.5 -60 10800.5`, (3 s), `fill 0 -61 10800 2 -61 10800 dirt_path`, `setblock 1 -60 10800 stone`, `tp @p 0.5 -60 10800.5`, (2 s). **Client:** `#sel 1`. **Console:** `tp @p 2.5 -60 10800.5`, (2 s). **Client:** `#sel 2`, `#sel cleararea`, (10 s). **Console:** `fill 0 -61 10800 2 -61 10800 stone replace dirt_path`, `execute if block 1 -60 10800 air`
- **Check the set-up first:** nothing but the stone is on the path. Under it the path turns into dirt.
- **Pass:** "Successfully filled 2 block(s)", "Test passed". **Before:** "No blocks were filled": the ground is gone.
- **Fix:** orders f6bb1a45 (O8).

### 10.26 Taking off after steps
Moved to z 26700. WALK, then **client:** `#elytraTermsAccepted true`, `#elytraAutoJump true`. **Console:** `fill 0 100 26698 40 110 26702 stone`, `fill 1 101 26699 40 110 26701 air`, `fill 5 101 26699 25 101 26701 stone`, `fill 6 102 26699 24 102 26701 stone`, `fill 7 103 26699 23 103 26701 stone`, `fill 8 104 26699 22 104 26701 stone`
5 times, **console:** `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 64`, `tp @p 2.5 101 26700.5`, (3 s). **Client:** `#goal 800 26700`, `#elytra`, at most 2 min, `#proc`
- **Check the set-up first:** he walks to the open end at x 41 and drops there.
- **Pass:** "Done :)" 5 of 5. **Before:** at least one stands at "Walking to takeoff" (`#proc`). If all 5 fly on the old build too, only the pass counts.
- **Fix:** flight2 2dcc59fb (V2), and 1d160bf1.

### 10.27 The server hangs in flight
SERVER is the server's process id. CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 64`, `scoreboard players set @p rockets 0`. **Client:** `#goal 6000 26600`. **Console:** `tp @p 0.5 100 26600.5`. **Client,** at once: `#elytra`
In flight, 6 times, 10 s apart: **console** `scoreboard players get @p rockets`, **shell** `kill -STOP $SERVER`, (5 s), `kill -CONT $SERVER`, (1 s), **console** `scoreboard players get @p rockets`. Add up the six differences. Then `#stop`, and one flight without hangs: the same start with `#goal 800 26600`, at most 2 min.
- **Pass:** 9 or fewer, and the second one says "Done :)". **Before:** 15 or more.
- **Fix:** flight2 2d6a078e (V3).

### 10.28 Eating in flight
CLEAN, then as 10.27 up to the `#elytra`, and before it **console:** `item replace entity @p hotbar.4 with golden_apple 16`, `scoreboard players set @p apples 0`. In flight, ten times, 10 s apart: select slot 5, hold the use key 2.5 s. Then **console:** `scoreboard players get @p apples`
- **Pass:** 9 or more. **Before:** 8 or fewer, and rockets used in the same second as a click.
- **Fix:** flight2 866b2492 (V4).

### 10.29 A second nether
The data pack's `test:second`. CLEAN, then **client:** `#elytraTermsAccepted true`. **Console:** `gamemode creative @p`, `item replace entity @p armor.chest with elytra`, `item replace entity @p hotbar.0 with firework_rocket 64`, `execute in test:second run tp @p 0 70 0` (air there, else the nearest), (10 s). **Client:** `#goal 0 200 1500`, `#elytra`, (3 s), `#goal 1500 0`, `#elytra`, (10 s), a picture that looks up, or the recorder's path
- **Pass:** "The goal must be within bounds to use elytra flight." at the first, and at the second the red path stays under the bedrock. **Before:** no such line, the path goes up through it.
- Without a picture and without the recorder only the first half counts.
- **Fix:** flight2 04ff929e (V5). Creative is mine: 0 70 0 can be inside rock.
- **After it, client:** `#stop`. **Console:** `execute in minecraft:overworld run tp @p 0 -60 0`, `gamemode survival @p`

### 10.30 What waiting for the server costs on a bridge
Compares with 2.6, the same lines: `python3 -I delay.py 50`, disconnect, join `127.0.0.1:25566`, then the scene and the five runs of 2.6. Afterwards disconnect, stop delay.py, join the usual address.
- **Pass:** the mean time is at most 0.5 s above 2.6's. If part 2 was left out, only note the times.
- **Fix:** bridges 11282c57 (3).

### 10.31 Nothing taken for a refusal (nothing got worse)
latest.log of the whole run:
- **Pass:** "The server puts back what I break or place here" only in 1.24 and 1.25, "I get put back here again and again" only in 10.5. If one of them comes in 9.4 or 10.27, where the server hangs, note it, it isn't a failure.
- **Fix:** refused fa64f9f6, c78ed395.

**Resets:** CLEAN. **Console:** `forceload remove all`, `worldborder get` (59999968), `tick rate 20`
<!-- ROUND 2 ENDS HERE -->

## Part 8: world border, portals, a mod's dimension (about 7 minutes, same start)

### 8.1 Outside the world border
Moved from z 0 to z 1200. WALK. **Console**, first go there, then set the border:
```
tp @p 0.5 -60 1200.5
(3 s)
worldborder center 0.0 1200.0
worldborder set 40
effect give @p resistance infinite 4 true
tp @p 30.5 -60 1225.5
```
(3 s)
- **a. Client:** `#goto 0 1200`, at most 30 s, `#stop`. **Pass:** at x 0, z 1200 within 30 s, never past x 31 or z 1226. **Before:** doesn't move, "No path found =(".
- **b, the block that the border cuts (nothing got worse). Console:** `tp @p 0.5 -60 1200.5`, `worldborder center 0.3 1200.3`, `worldborder set 20` (edges 10 away, inside a block). **Client:** `#goto 10 1200`, (15 s), `#goto -10 1200`, (15 s), `#goto 0 1210`, (15 s), `#goto 0 1190`, (15 s). **Pass:** 4 of 4 end in that column (x between 10 and 11, and so on) within 15 s each. **Before:** the same. If he's stopped at the border instead, upstream's 493b7772 was right and we weren't.
- **Fix:** distance 3eec5a9b (D2).
- **After it, console**, before he goes anywhere else: `worldborder center 0.0 0.0`, `worldborder set 59999968`, `effect clear @p`

### 8.2 Solid ground in a mod's dimension
The data pack's dimension: 124 layers of stone, its top at y 59. CLEAN. **Console:** `execute in test:hollow run tp @p 8 60 8`, (10 s), `execute in test:hollow run tp @p 400 60 8`, (10 s), `gamemode creative @p`, `item replace entity @p hotbar.0 with stone 64`. **Client:** `#sel 1 8 50 8`, `#sel 2 10 52 10`, `#sel copy 8 50 8`, `#sel paste 404 60 8`, at most 60 s. **Console:** `execute in test:hollow run fill 404 60 8 406 62 10 glass replace stone`
- **Check the set-up first:** he stands on stone, and 8 50 8 is out of view when he copies (render distance 8).
- **Pass:** 27 stone appear. **Before:** nothing is built.
- **Fix:** map 5d3a63c3 (6).
- **After it, console:** `execute in minecraft:overworld run tp @p 0 -60 0`

### Getting ready for 9.3 (no check)
If part 8 is left out, do this in start 4. **Console:**
```
execute in minecraft:the_nether run forceload add 496 -32 527 31
(5 s)
execute in minecraft:the_nether run fill 512 32 -32 512 127 31 stone
gamemode spectator @p
execute in minecraft:the_nether run tp @p 480 100 0
```
(20 s) **Client:** `#saveall`, (5 s). **Console:** `execute in minecraft:overworld run tp @p 0 -60 0`, `gamemode survival @p`

### 8.3 Thirty portals (nothing got worse), last because it closes the game
CLEAN. The set-up isn't quite the report's: he goes in creative, because 0 100 0 in the nether can be inside rock, and thirty times 2 s in there would kill him. **Console:** `gamemode creative @p`, then 30 times, 2 s apart: `execute in minecraft:the_nether run tp @p 0 100 0`, `execute in minecraft:overworld run tp @p 0 -60 0`. Then `gamemode survival @p`. **Client:** `#sethome`. Disconnect, (5 s), quit.
- **Pass:** every file in both cache folders gives a number (nether: `python3 -I count.py <file> 256`), r.0.0 in the overworld at least 50, home.mp4 changed in `overworld_384/waypoints` and not in the nether's. No "Exception" line that names baritone. **Before:** normally the same, the fault is too rare to see.
- **Fix:** map 8cf40c52 (2).

## Part 9: what needs its own start (about 43 minutes, starts 4 to 14)

**Auto-Jump, along the way (weak).** Before start 4 write `autoJump:true` into options.txt. In starts 4, 5, 6, 7, 8, 9, 11 and 12 the first thing after joining is **console** `tp @p 0.5 -60 4100.5`, (3 s), **client** as the first command `#goto 30 -60 4100`. When he has arrived, open and close Options. After quitting look at options.txt. Two empty starts at the very end (13 and 14) make it ten.
- **Pass:** `autoJump:true` after 10 of 10 starts. **Before:** false after some, my guess 0 to 2 of 10, so a pass is weak, AutoJumpTest is the proof.
- **Fix:** keys 3e95e13c (C). If anything else looks odd in part 9, repeat it once with `autoJump:false` before you call it a failure.

### 9.10 An empty list in settings.txt (starts 4 and 5)
Before start 4, game closed: add two lines at the end of `baritone/settings.txt`, `# no digging, but for these` and `allowBreakAnyway dirt`. In start 4, right after the Auto-Jump line, **client:** `#set reset allowBreakAnyway`. Quit as 9.1 a says. In start 5, right after the Auto-Jump line, **client:** `#set load`
- **Check the set-up first:** after start 4 the comment and an empty `allowBreakAnyway` are still in the file.
- **Pass:** no "Invalid syntax in setting file" in the log of start 5. **Before:** 199dbb39 says it at the start and at `#set load`.
- **Fix:** 9c07e3d4.

### 9.1 A map file that can't be read (starts 4 and 5)
Game closed. Note n = `python3 -I count.py <cache>/r.9.9.bcr` (the file from 1.27). If it's missing, do 1.27 again first.
- **a. Shell:** `chmod 000 <cache>/r.9.9.bcr`. Start 4: join, the Auto-Jump line, **console** `tp @p 0 -60 0`, (3 s), `tp @p 5050 -60 5050`, (10 s). **Shell:** `chmod 644 <cache>/r.9.9.bcr`. Disconnect, (5 s), quit. **Pass:** the count is at least n + 80. **Before:** under n + 80, only the chunks of the new corner (about 100 to 150) are left.
- **b. Shell**, in `<cache>`: `head -c 2000 r.9.9.bcr > x && cp x r.9.9.bcr`. Start 5: join, **console** `tp @p 5050 -60 5050`, (10 s), disconnect, (5 s), quit. (The Auto-Jump line and 9.2 go before the `tp`.) **Pass:** one `r.9.9.bcr.<digits>.bad` that `cmp` calls equal to x, and r.9.9.bcr counts at least 80. **Before:** no .bad.
- **Fix:** map ca36af97 (3).

### 9.2 #help on a Turkish computer (in start 5)
Start 5 with the Java options `-Duser.language=tr -Duser.country=TR`. **Client:** `#help FIND`
- **Pass:** the help of find. **Before:** command not found.
- **Fix:** upstream 3bcc414f (11). If 9.1 b fails, repeat it without these options first.

### 9.3 Saved terrain before invented terrain (starts 6, 7 and 8)
In the nether of this world, whose seed is 7770001. The scene was made ready before 8.3. One flight in each of the starts 6, 7 and 8, so that nothing is left in memory from the one before. After the Auto-Jump line: CLEAN, then **client:** `#allowBreak false`, `#allowPlace false`, `#elytraTermsAccepted true`, `#elytraChatSpam true`, `#elytraNetherSeed 7770001`, `#elytraPredictTerrain true`. **Console:** `effect give @p resistance infinite 4 true`, `item replace entity @p armor.chest with elytra[unbreakable={}]`, `item replace entity @p hotbar.0 with firework_rocket 64`, `execute in minecraft:the_nether run tp @p 300 100 0` (air there, else the nearest), (5 s). **Client:** `#goal 700 0`, `#elytra`, and glide off, at most 90 s. **Client:** `#stop`. **Console:** `execute in minecraft:overworld run tp @p 0.5 -60 4100.5`. Quit.
- **Look at:** "Recalculated segment around path blockage near X Y Z".
- **Pass:** none of the 3 has that line with X from 500 to 520. **Before:** at least 2 of 3 have it.
- **Fix:** elytra-path 16323ce1 (E).
- **After it, console:** `execute in minecraft:the_nether run forceload remove all`

### 9.4 Slow chunks (start 9)
Client render distance **3** (`renderDistance:3` in options.txt before this start). SERVER is the server's process id. After the Auto-Jump line: WALK, then **client:** `#allowParkour false`. Three tries, N = 1, 2, 3, each on land never seen before:
- **Console:** `effect give @p resistance infinite 4 true`, `tp @p 0.5 -60 N00000.5`, (5 s). **Client:** `#goto 5000 N00000`, (8 s; he runs). **Shell:** `kill -STOP $SERVER`, (22 s), `kill -CONT $SERVER`, (3 s; read x1, 20 s, read x2). **Client:** `#stop`
- **Check the set-up first:** he stood still before CONT, and wasn't disconnected (the client gives up after 30 s of silence). If he still ran after 22 s, take render distance 2.
- **Pass:** 3 of 3 have x2 - x1 > 50, and latest.log has "There's a chunk missing next to us" in each. **Before:** 0 of 3, x2 = x1, "No path found =(" and nothing after it.
- **Then, nothing got worse** (moved from z 0 to z 1100): **console** `forceload add -2 1098 2 1102`, `fill -2 -61 1098 2 -56 1102 bedrock hollow`, `tp @p 0.5 -60 1100.5`, (5 s), **client** `#goto 300 1100`, (5 s), `#proc`. **Pass:** `#proc` shows no process within 5 s and there's no "chunk missing" line. **Before:** the same.
- **Fix:** distance 2707abb0 (D1).
- **After it:** `renderDistance:8` again. **Console:** `fill -2 -61 1098 2 -56 1102 air`, `forceload remove all`

### 9.5 The one we follow logs in again (start 10, two windows)
Two windows from the **same** game folder, names A and B, same address. Check that both really run from one folder. In A: CLEAN, but with `A` in place of `@p`. **Console:** `tp A 0.5 -60 1760.5`, `tp B 0.5 -60 1760.5`, (3 s). In A, **client:** `#follow player B`, (2 s). B leaves, joins again. **Console:** `tp B 30.5 -60 1760.5`, (15 s), `data get entity A Pos`
- **Pass:** A is within 4 blocks of B. **Before:** he stays.
- **Fix:** commands 62e530c6 (11).

### 9.6 Two games, one folder (same two windows, then start 11)
In A, **client:** `#stop`. **Console:** `tp A 9800 -60 9800`, `tp B 10180 -60 10180`, (15 s). In A **client** `#sethome`, then in B **client** `#sethome`. **Console:** `kick @a`, (15 s). Quit both. Then start 11 (one window), join, **client:** `#wp list home`
- **Pass:** `python3 -I count.py <cache>/r.19.19.bcr` is at least 230. After the new start `#wp list home` lists both. **Before:** at most 180 or unreadable, one home.
- The home of 8.3 may be in the list too. What counts is that both new ones are.
- **Fix:** map 2563fab1 (4).

### 9.7 A new world with the name of a deleted one (start 11 goes on, single player)
Leave the server. Single player, new flat world "New World". **Client:** `#sethome`, (40 s). Save and quit to title, delete it, make "New World" again in the same session. **Client:** `#wp list home`
- **Check the set-up first:** the folder in saves is called "New World" both times.
- **Pass:** "No waypoints found by that tag". **Before:** lists the old home.
- **Fix:** map 4833c7ad (5).

### 9.8 The pause menu (same single player world)
**Client:** `#chatDebug true`. Go to 0 -60 0 (`#goto 0 -60 0`, or `/tp 0.5 -60 0.5` with cheats on). `#goto 200 -60 0`, after 3 s open the menu with Escape for 15 s, close it, let him arrive. Then `#goto 0 -60 0`, again the menu after 3 s, and this time "Save and Quit to Title", join again, `#goto 0 -60 0`.
- **Pass:** no "This movement has taken too long" in latest.log, he walks on by himself after the first pause and arrives, and after joining again he walks. **Before:** that line two or three times during each pause.
- **Then on the server, nothing got worse** (start 12, before the flights): **client** `#goto ~100 ~`, open the menu with Escape at once. **Pass:** he walks on with the menu open, as today.
- **Fix:** hands 2ef3e1f7 (8).

### 9.9 Two ordinary flights (start 12) (nothing got worse)
Part 5 of THIRD-BATCH.md, word for word: the nether world, recorder, render distance and settings of part 1a in WHOLE-FORK-RUN.md, `elytraFindWayOut true` included. Read the five settings back.

| | Route | Flights | Pass |
|---|---|---|---|
| a | S3-2 | 2 | all 4 land, nobody dies, at most 1 wall hit, no rocket hit |
| b | H1 | 2 | |

- **Before:** the same. Usual times are about 55 s for S3-2 and 85 s for H1. One miss out of 4 may be chance: fly that route 3 more times on this build before you call it a failure.
- **Fix:** none alone. If it fails, look at elytra-path first, then elytra-landing, then elytra-gear.

**Resets:** `#set reset all`, `autoJump:false`. Close the game and the server.

## Fixes without a check in the game, and why

| Commit | What | Why not |
|---|---|---|
| 90653b94 | An odd file name next to `#build` | Only happens on Linux without a language set. On the Mac there is nothing to see. RelativeFileTest is the proof |
| e72454eb | No bucket falls where water evaporates | The nether was right before; it's about other worlds that are "ultrawarm", which would need a second data pack |
| c3da2b92 | The price of wading with Depth Strider in the hand | Only changes what a path costs. Nothing to see |
| 698b0b40 | Honey and berry bushes aren't "free to jump through" | The report has no check for it. FullyPassableTest is the proof, and it fails on the old code. 3.2 and 3.3 go through the same rule |
| 8700a1d2, 103ded7e | Two wrong sums far out | No command gets there. Upstream's own tests are the proof |
| 7cf594e9 | Comments | Nothing changes |
| 836cf5f2 | A crash in the first tick of a build | Takes a backfill in the very tick of the first `#sel fill`. BuilderTickTest is the proof |
| e6408826 | `#sel replace` leaves the rest alone | One tick long. "Buried" in FLIGHTS.md b has to pass as before, up to 15 minutes: leave it out unless there is time. BuilderTickTest is the proof |
| 7d26d282 | A build that climbs on blocks it doesn't have | No scene for it. BuilderTickTest. 6.1, 6.13 and 10.17 have to pause as before |
| 78aab0eb | Half-done slabs, a roof out of slabs, snow under the feet | Only parts of it show in 6.16 and 10.18. The builder's tests are the proof |
| 29a652ea, b520e2f1 | Addons: silk touch drops, argument parsers | Only another mod's code gets there |
| daa9a1e2 | `#repack` with too many chunks | Needs single player at render distance 23 or more, and nothing to see. FasterWorldScannerTest |
| 5cb12a22 | A cancelled elytra search | Nothing to see. PathFindTest |
| fe17968d, 8832c810, d1c8ef01, 199dbb39, 2e0f1424, 97125235 | Tests only | Nothing changes in the game |

These have a check that can't prove them, only show that nothing broke: a614f4cb, c42d136f, 821d5e95, 69d7c187, 4c659628, 8cf40c52, 8571eaa9, 90c088ce, 1d160bf1 (its third part, a goal that is refused in flight). For them the unit test, or for 69d7c187 and 90c088ce the reading and the simulation, is the proof.

Not in here at all: the slow-connection change of the elytra (`ping/boost-wait.diff`, not taken, wants 120 flights a build at 150 ms), and the swarm's fixes, which have their own test.

Not possible on the Mac's plain server: single blocks refused in the middle of a bridge (only a plugin does that; the first one still drops him, that is known), a server that never answers a firework, and commands while a chest is open unless the program can do that (10.23).

## If something fails

- **A crash or a frozen game:** keep the crash report and latest.log, restart, go on with the next check. The same again: stop and report. An unexpected death in 1.9 to 1.12, 10.26 to 10.28 or part 4: go on; a second one in the same check: stop that check. If the game doesn't start at all, stop everything: 7.1's fix (b6954dcd) is the first suspect, then 2ef3e1f7.
- **Any other missed mark:** finish the part. Then run only that check, the same number of times, first on **c11cd653**, then on **the fix's own commit** from the table below. Take exactly that commit: it has the fixes of its branch that came before it, and nothing else.
- **Round 2** (1.12, 1.23 to 1.26, 9.10, part 10): the same, but with `199dbb39` in place of c11cd653. The own commits of round 2 stand on it, so they have the whole first round in them. For 10.31 there is nothing to repeat.
- **Digging:** see the top, `ef38202d` and `ac7a93cd` first.
- **Never change a mark after a run.** If a mark can't be met because of the scene, write that down instead.

| Old build | Own commit | What it means |
|---|---|---|
| fails | passes | two fixes get in each other's way in the joined build |
| fails | fails | the fix doesn't work in the real game, or the set-up is wrong. Look at the set-up once more |
| passes | passes | something in the joined build broke it |
| passes | fails | the fix itself makes it worse |

For checks marked "nothing got worse" only c11cd653 counts. A check that passes on the joined build isn't repeated, so a pass doesn't prove that the old build would have failed, except for those in part 2.

Where two commits share a check, take the later one of the two (dedd7a21, ec543db1, 1d160bf1 for 1.10, c884db34, b5710639, 7f101f5f, cb18f157, f0095c14). 5.13 is different: it says something only on ef38202d (passes) and on ac7a93cd (should fail).

Nothing is taken out of the joined branch by itself. Report first, and what comes out is decided after that.

## Every commit and its check

180 commits: `git log --no-merges c11cd653..446133f0`. 129 from the 18 branches of the first round, 199dbb39 (tests), 39 from the 6 branches of round 2, 11 on the joined branch itself.

| Branch | Commit | What it says | Check |
|---|---|---|---|
| builder-a | 113932ba | Don't plan to pillar up in a build with nothing to pillar with | 6.5 |
| builder-a | d1f00716 | Fill with furnaces, stairs and other blocks that turn | 6.15 |
| builder-a | 8e31ab2a | Go on building when something else can't be had at all | 6.13 |
| builder-a | 8ef0f82e | Finish lying logs, upper slabs and such instead of pausing next to them | 6.6 |
| builder-a | 8f8fc47e | Don't open the chest behind when placing a block against it | 6.4 |
| builder-b | b67b2acf | Build the rest when buildInLayers is turned off during a build | 6.7 |
| builder-b | 39307d60 | Take a layerHeight below 1 as 1 | 6.8 |
| builder-b | 25f7c09b | Leave slabs, fences and the like in water where they should be dry | 6.2 |
| builder-b | f76bdc94 | Don't place sand where it falls into the rest of the build | 6.1 |
| builder-b | 40aa2e06 | Stop at the top and bottom of the world when a build goes past it | 6.9 |
| builder-b | 069be26a | Leave a substitute that lies sideways where the original has no direction | 6.3 |
| builder-b | 87db53a4 | Don't freeze the game over two selections that are far apart | 3.22 |
| builder-b | d0b6e5ec | Build double slabs and more than one layer of snow | 6.16 |
| commands | b157e39c | Don't dig up the bed or chest that #wp goto and #find lead to | 1.16 |
| commands | b6954dcd | Save a bed as a waypoint on right click, as doBedWaypoints says | 7.1 |
| commands | 14ec332c | #surface: go up to the open sky, not to sea level | 7.4 |
| commands | 90653b94 | Don't crash while #build is typed next to a file with an odd name | none |
| commands | fab1a22b | #tunnel: refuse one or two numbers instead of ignoring them | 7.5 |
| commands | fb5deb7e | #goto <block>: don't pass by the ones that couldn't be mined | 7.6 |
| commands | e27c34b3 | censorCoordinates: censor what #follow, #explore and #build say too | 7.3 |
| commands | 09493485 | Don't crash on odd values of three settings | 7.2 |
| commands | a1a8851c | #goto: open a smoker, barrel or shulker box on arrival too | 7.7 |
| commands | 0d8f4c31 | #wp restore: don't fail on a negative number | 7.11 |
| commands | 62e530c6 | #follow player: go on after they log out and in again | 9.5 |
| commands | 6ff47c75 | #explorefilter: read the file from the game folder | 7.9 |
| commands | 93a87619 | #home: go to the home that was set last | 7.8 |
| commands | f90fb561 | #follow entity: complete the names of entities | 7.12 |
| control | 699de0f7 | Turn around after #pause and for #farm, not at the old path's end | 1.22, 5.1 |
| control | 95bb1dac | Turn around when #goto or #mine is given another block | 5.10 |
| control | 781c55bb | Don't let an old #pickup or #follow end the job that came after it | 5.2 |
| control | da707f93 | Do what was told last, also a tick after another command | 5.15 a |
| control | 689df36f | Keep following when the next #follow has a typo | 5.12 |
| control | a8a6b582 | Don't give a new #mine the ores of the last one | 5.16 (weak) |
| control | 90c088ce | Don't start another search for ores while one is running | 5.15 b (nothing got worse) |
| dimension | 0e945db1 | Pause a build when the player ends up in another dimension | 1.13 |
| dimension | f98aa5ab | Stop #mine when the player ends up in another dimension | 1.14 |
| dimension | 2aa12982 | Keep each #sel selection to the dimension it was made in | 1.15 |
| distance | 2707abb0 | Wait for slow chunks instead of dropping a long trip | 9.4 |
| distance | 3eec5a9b | Walk back in when the world border has shrunk past us | 8.1 |
| edges | d9d8bb99 | Don't fall off the edge behind the last step down | 1.1, 3.24 (with 2.1, 2.2) |
| elytra-gear | 39367df8 | Land in time when the last fireworks are out of reach | 1.9 |
| elytra-gear | 7e416771 | Stay afloat when an elytra flight comes down in the water | 1.10 |
| elytra-gear | f168000b | Swap a worn elytra in time with elytraMinimumDurability 0 or 1 | 4.2 |
| elytra-gear | 8ad0af07 | Land first when disconnectOnArrival meets an emergency landing | 4.5 |
| elytra-gear | 22ed469a | Do what is asked for after an elytra flight ended early | 4.4 |
| elytra-landing | 89cdae33 | Land the elytra on the floor of crimson and warped forests | 4.6 |
| elytra-landing | 0ed6af3e | Land the elytra on the basalt and blackstone of the deltas | 4.7 |
| elytra-landing | 70c34b23 | Don't stutter for as long as there is nowhere to land | 4.10 |
| elytra-landing | a614f4cb | Give a refused landing spot another chance | 4.6, third flight (nothing got worse) |
| elytra-landing | b183c2dc | Don't land the elytra right beside fire or a cactus | 4.1 |
| elytra-landing | 526a734f | Don't fly the elytra into the world border | 4.13 (with 2.5) |
| elytra-path | 51b0109d | Mend an elytra path that starts inside the ground | 4.8 |
| elytra-path | a62439f3 | Look for an elytra path again when the first search found none | 4.3 |
| elytra-path | 3fc1858e | Don't wait forever for an elytra path that is already there | 1.11 |
| elytra-path | 20c58c6f | End a failed elytra take-off on the game's own thread | 4.11 (weak) |
| elytra-path | c42d136f | Don't crash when the landing path arrives while in lava | 4.12 (nothing got worse) |
| elytra-path | 69d7c187 | Draw one simulated elytra line at a time | 4.12 (nothing got worse) |
| elytra-path | 821d5e95 | Don't lose a chunk with lava that changes as the elytra reads it | 4.12 (nothing got worse) |
| elytra-path | 16323ce1 | Don't put made-up terrain in the place of saved terrain | 9.3 |
| elytra-path | 72d93d60 | Don't fly towards 0, 0 for an elytra goal straight above | 4.9 |
| falls | 6da5588d | Pour the water bucket where the bot aims, not where the camera points | 1.2 |
| falls | 371c26b4 | Don't slide past the landing when falling off ice | 1.3 (with 2.3) |
| falls | b238f415 | Only pick up the water that we poured ourselves after a fall | 3.9 |
| falls | 3aab8c55 | Count a fall onto a repeater or two layers of snow as landed | 3.11 |
| falls | 19af31ae | Step off a bank into deep water two blocks below | 3.12 |
| hands | f6cde8f6 | Don't dig with a sword in creative, it never breaks anything | 6.11 |
| hands | f9121b5c | Leave the off hand alone when a block can't be placed right now | 3.8 |
| hands | ce6dd433 | Take the crack off a block when we stop breaking it | 5.14 |
| hands | 4c3734df | Walk diagonally across block 0 0 0 | 3.16 |
| hands | 97bd9e3f | Look for what to replace again when buildRepeatSneaky is off | 6.10 |
| hands | 5b892bbd | Don't break a torch or a flower to pillar up when that's not allowed | 3.7 |
| hands | 253fc394 | Don't jump through the vines of the nether and of caves | 3.2 |
| hands | 2ef3e1f7 | Stand still while a singleplayer game is paused | 9.8 |
| keys | 17500447 | Let go of the keys when a job ends in the middle of a click | 1.21 |
| keys | 7b732875 | Turn around at once when the one we follow has gone elsewhere | 5.11 |
| keys | 3e95e13c | Don't switch the player's Auto-Jump off for good | part 9, Auto-Jump (weak) |
| keys | 4c659628 | Walk again after a search that ran out of memory | 3.20, 3.21 (nothing got worse) |
| map | 05b759ae | Save the map when you leave a server | 1.27 |
| map | 8cf40c52 | Keep the overworld's map whole when you go through a portal | 8.3 (nothing got worse) |
| map | ca36af97 | Don't replace a region file that couldn't be read | 9.1 |
| map | 2563fab1 | Share the map and waypoints between games in one folder | 9.6 |
| map | 4833c7ad | Start a new world without the map of a deleted one | 9.7 |
| map | 5d3a63c3 | Remember solid ground in the dimensions of mods | 8.2 |
| map | 8571eaa9 | Keep saving every ten minutes after a save that went wrong | 3.23 (nothing got worse) |
| map | c884db34 | Save the last chunks too when you leave a world | 1.27 |
| mine-farm | 9c171791 | Don't dig out the chest or soul sand that a drop lies on | 1.17 |
| mine-farm | 98a4f85a | Don't stand for ever on an item that can't be picked up | 5.3 |
| mine-farm | 422460b5 | Don't destroy ores with a faster tool that gets nothing out of them | 1.18 |
| mine-farm | eb01331e | Find the ores that may be mined behind 64 that may not | 5.7 |
| mine-farm | aa91c8a0 | Let #mine count what the selected blocks drop, not their default state | 5.8 |
| mine-farm | f15c8ac6 | Replant all of a big cocoa farm, not only the nearest logs | 5.4 |
| mine-farm | b8324727 | Replant cocoa on stripped jungle logs and jungle wood | 5.5 |
| rules | 7ec013d7 | Don't get stuck at a candle, and don't step on a sculk shrieker | 1.6 |
| rules | a83bb099 | Don't break the tripwire of a trap | 1.5 |
| rules | 3fcb93b5 | Get down from scaffolding, and don't fall off it while placing | 1.4 |
| rules | 7942c0a5 | Don't jump into what we wouldn't walk into | 3.1 |
| rules | c38b7621 | Look for another way before stepping down onto farmland | 1.19 |
| rules | f1b8c727 | Avoid monsters only, not cows and villagers | 3.18 a, b |
| rules | 438e4dcb | Find the mob spawners that avoidance is to avoid | 3.18 c |
| upstream | a8962a2d | fix(selection): clamp contract at opposite face | 1.20 |
| upstream | e72454eb | Skip water bucket falls where water evaporates | none |
| upstream | 92c45657 | Skip bucket pickup in seagrass and flowing water | 3.10 |
| upstream | 69e4a77f | fix(pathing): block diagonal ascend through fire corners | 3.4 |
| upstream | db8ac064 | fix(pathing): clamp path history cutoff to path position | 3.19 |
| upstream | 1aa587b5 | fix(gettoblock): remove blacklisted block from known locations | 5.9 |
| upstream | afb0476b | fix(pathing): sneak on magma while mining | 3.5 |
| upstream | b5710639 | Fix waiting at the edge when stepping down from magma | 3.5 |
| upstream | c3da2b92 | fix(pathing): charge wading speed without Depth Strider | none |
| upstream | 504b93c9 | fix(parkour): allow sprint jumps off magma with Frost Walker | 3.17 |
| upstream | 698b0b40 | fix(pathing): don't treat damage blocks as fully passable | none |
| upstream | 7cf594e9 | docs(pathing): link the passability lists | none |
| upstream | 8700a1d2 | Fix GoalNear#isInGoal overflowing for far nodes | none |
| upstream | 103ded7e | Fix BetterBlockPos.equals throwing for unrelated objects | none |
| upstream | 21ecb5ff | Don't jump through powder snow either | 3.3 |
| upstream | 2d3da566 | Treat falling water as flowing when building | 6.12 |
| upstream | 7f101f5f | Still build through a waterfall whose source is outside | 6.12 |
| upstream | 75513688 | Make Waypoint hashCode consistent with equals | 7.10 |
| upstream | cb18f157 | Keep the newest of two waypoints in one place | 7.10 |
| upstream | 3bcc414f | Fold setting and command names with Locale.US | 9.2 |
| upstream | 5d9d42e8 | fix(farm): scan for crops even when rescan interval is 0 | 5.6 |
| upstream | f0095c14 | Test that #farm looks once without rescans | 5.6 |
| upstream | ac7a93cd | Fix blocks going in and out of reach while mining | 6.14 (with 2.4) |
| upstream | ef38202d | See ore along a tunnel again with legitMine | 5.13 |
| water | 8945ab59 | Don't jitter for ever on the stairs of a low, narrow stairwell | 3.14 |
| water | 0c3b9fa5 | Dig out of shallow water at full speed | 1.8 |
| water | 74c30357 | Get onto a bottom slab from soul sand, mud or a chest | 3.15 |
| water | 7bb77c02 | Get diagonal steps off slabs and magma right | 3.6 |
| water | fc49ced3 | Don't pillar straight up out of water | 3.13 |
| water | d23088f9 | Swim up out of a one wide water column | 1.7 |
| bridges | 42e1b730 | Bridge off stairs, chests and azaleas with a pickaxe in the hand | 10.1 |
| bridges | 11282c57 | Don't walk out onto a bridge block that the server refuses | 1.25, 10.30 (with 2.6) |
| bridges | 63602d5e | Don't walk off through the air when a shulker lifts us up | 10.2 |
| bridges | 123810d2 | Go round a shulker instead of pushing against it for ever | 10.3 |
| builder2 | d1c8ef01 | Let the builder's tests run again after joining the branches | none |
| builder2 | 836cf5f2 | Don't crash when something else has the first tick of a build | none |
| builder2 | e6408826 | Leave the rest of a #sel replace alone again right after a block | none |
| builder2 | fe7f963e | Don't tear down furnaces and stairs it has just placed right | 1.26 |
| builder2 | fe61e483 | Don't tear down a furnace because it's burning | 10.19 |
| builder2 | 355975bb | Say what's missing when the rest of it is only in the backpack | 10.17 |
| builder2 | f6cd6f0b | Don't pillar up on a carpet for ever | 10.15 |
| builder2 | 9eddbb12 | Finish clearing an area that has a pond in it | 10.16 |
| builder2 | dcb8d797 | Go and place lying logs, upper slabs, ladders and turned furnaces | 10.18, 6.6 |
| flight2 | 00d747a5 | Keep the elytra shut while walking | 1.12 |
| flight2 | 2dcc59fb | Don't wait at "Walking to takeoff" for ever | 10.26 |
| flight2 | 2d6a078e | Light no second firework while the server hasn't answered to the first | 10.27 |
| flight2 | 866b2492 | Let the player finish a meal in flight | 10.28 |
| flight2 | 04ff929e | Fly under the roof in a server's second nether as well | 10.29 |
| mine2 | fe17968d | Tell the mine tests which game mode it is | none |
| mine2 | e1f1b987 | Keep strip mining in deepslate instead of giving up at once | 10.11 |
| mine2 | 7ae29481 | Don't strip mine between the bedrock of the nether | 10.12 |
| mine2 | 37bf4194 | Forget the ores behind the walls when legitMine is turned on | 10.13 |
| mine2 | 29a652ea | Count silk touch drops when an addon starts the mine too | none |
| mine2 | daa9a1e2 | Remember the chunks around you when #repack finds too many | none |
| mine2 | 7e3dfa76 | Get from a flooded room into a lower flooded passage | 10.7 |
| mine2 | 5cb12a22 | Stop a cancelled elytra search even when its time is up as well | none |
| mine2 | 8832c810 | Give the test that mines something else a world with a depth | none |
| orders | fa41b97d | Do what was asked for last, also after a #pause | 1.23 a, 10.20 (weak) |
| orders | ec543db1 | End a #pause with #forcecancel and on leaving the server | 1.23 b |
| orders | 34f72e2e | Land first when a job starts high up in creative | 10.21 |
| orders | 1cfae582 | disconnectOnArrival: don't log off at the first ore of #mine | 10.22 |
| orders | 7e88e20d | Don't use the wrong item while a chest is open | 10.23 |
| orders | 2c02031b | "<setting> reset" resets the setting, as USAGE.md says | 10.24 |
| orders | f6bb1a45 | #sel on farmland, paths and soul sand: don't take the ground too | 10.25 |
| orders | b520e2f1 | Let addons replace an argument parser, as the registry says | none |
| refused | fa64f9f6 | Leave blocks alone that the server puts back | 1.24, 10.31 |
| refused | 76c2cbf5 | Don't plan to dig, build or pour water in adventure mode | 10.4 |
| refused | c78ed395 | Give up on a way where the server always puts us back | 10.5, 10.31 |
| refused | bbe2fd04 | Swim out of a lava lake instead of sinking in it | 10.6 |
| joined | 199dbb39 | Test what nothing guarded yet: builder clicks, gates, doors, rocket aim, find-way-out | none |
| joined | babf6bf5 | Keep the path while pillaring with allowBreak off | 10.8 |
| joined | 4363afb3 | Don't sneak in the air when we land on scaffolding | 10.9 |
| joined | 399c41e7 | #goto a block goes exploring again when there's no way to the nearest ones | 10.10 |
| joined | 78aab0eb | Builds: half-done slabs, a roof out of slabs and snow under our feet | none (6.16 and 10.18 in part) |
| joined | 1d160bf1 | Elytra: look for a jump again, leave the keyboard alone in water, keep the flight when a goal is refused | 1.10, 10.26 |
| joined | 2e0f1424 | Tests that didn't know of each other's fixes | none |
| joined | 7d26d282 | Pause a build that would climb on blocks we don't have, over and over | none |
| joined | dedd7a21 | End a bridge where the server takes every block back | 1.25 |
| joined | 97125235 | Tests that know of the second round | none |
| joined | 9c07e3d4 | Read an empty list in settings.txt again, as we write it | 9.10 |
| joined | 446133f0 | Go after an item that drifts away, and not back and forth | 10.14 (weak) |

## Where this list differs from the reports

The marks are the reports' own, word for word where possible. Changed are only places and set-ups:

| Check | Report | What changed | Why |
|---|---|---|---|
| 4.13 | elytra-landing L6 | z + 12000 | its wall stood across the flights of 4.1, 4.6 and 4.7 |
| 1.20 | upstream 1 | z + 40 | under the platform of 3.16 |
| 1.21 | keys A | z + 700 | on top of builder-a A and of 1.17 |
| 6.4, 6.5, 6.6, 6.13, 6.15 | builder-a A to E | z - 800 | on top of mine-farm 1 to 3 |
| 3.3, 3.17 | upstream 8 and 7 | z - 40 | over the steps of 1.1 |
| 3.8 | hands 2 | x + 200 | under the ice of 1.3 |
| 4.10 | elytra-landing L4 | z + 15000 | the stone of the water scenes stood in it |
| 8.1, 9.4 | distance D2, the box of D1 | z + 1200, z + 1100 | at 0 0 with 3.16 and 1.20 |
| 1.11, 4.3, 4.8, 4.9, 4.11 | elytra-path | `fallDamage` stays on | resistance 5 already does it, and a rule left off would hide falls in later checks |
| 4.13, 8.1 | L6, D2 | go there first, then set the border; its middle written as 0.0 | outside the border he dies on the way; without the point the game takes 0.5 |
| 1.18 | mine-farm 3 | one `tp` more | he may be exploring after the first run |
| 3.5 | upstream 6 | starts beside the magma, corridor closed behind him | the magma burns him before the command, and he could walk round outside |
| 3.18 | rules R6 | fire resistance for the zombie | it's noon, the zombie would burn |
| 4.4 | elytra-gear G5 | a `spawnpoint` | he would come back among the planks of 1.13 |
| 8.3 | map 2 | in creative | 0 100 0 in the nether can be inside rock |
| 1.12, 10.27, 10.28 | flight2 V1, V3, V4 | z + 24000 | the walls and the start of 1.9 and part 4 |
| 10.26 | flight2 V2 | z + 24100 | the start of V3 is in the stone of its tunnel |
| 1.25, 10.1, 10.2, 2.6 | bridges 1 to 4 | z + 20000 to 20300 | the platforms of 1.20 and 3.16, and each other |
| 1.25 | bridges 2 | joins again before each try | he would remember the refused blocks, and the other four would pass by themselves |
| 1.26, 10.15 to 10.19 | builder2 | z + 21000 | on top of mine2 and of the Auto-Jump walk at z 4100 |
| 10.7, 10.11, 10.13 | mine2 | z + 20000 | the same |
| 10.12 | mine2 2 | loads two chunks more, `#stop` before the way back | the scene lies across a chunk border |
| 1.24, 1.25 | X1, bridges 2 | `op Nobody1` turns the protection on | no restart of the server |

## What round 2 changed in the older checks

Changed before any run, because the code changed:

- **1.10:** "Air 250 or more" is now "Air 100 or more", and the chat line now says "Coming up for air until you stop me". Since 1d160bf1 he swims up when Air is down to 250 and not before.
- **1.27** was 1.25, **4.13** was 1.12, **6.15** was 1.23 and **6.16** was 1.24. They made room in the core for the worn elytra, the last order after a pause, and the three with the server's refusals and answers. Their marks are the same.

Read again against 446133f0 and left as they were: `#stop` in CLEAN ends a pause, as before (`#forcecancel` does so only now, 1.23 b). 4.5 still logs off (only `#mine`, `#build`, `#farm` and `#explore` don't any more). 5.13 turns legitMine on before the `#mine`, so nothing is forgotten. 6.1 and 6.13 lack blocks that he doesn't have at all, and those are still "Missing materials"; the new words "Have these, but found no way to place them like this" are for blocks he has, so in 6.6 they would be a failure. 5.15 a may now be 20 of 20, the mark stays 19.

## Marks to read with care

- **1.9 a, "69 found":** right only if he lights exactly 3 rockets. A 68 or 67 with every other point met isn't a fault of the fix.
- **6.14, 3.24:** need part 2. Without it they say little.
- **6.3:** says nothing if nothing gets laid sideways.
- **4.8:** says nothing if the chunks were there before the search.
- **1.3, 1.1, 4.13 b:** say nothing if 2.3, 2.1 or 2.5 pass on the old build.
- **5.16, 4.11, 10.20, 10.14 and Auto-Jump:** weak, as marked. Leave these out first if time is short; that saves about 15 minutes.
- **1.25, 1.26, 10.30:** say nothing if the 100 ms weren't there. Without them a bridge may still slip now and then, which isn't a failure.
- **10.8, 10.9, 10.10, 9.10, 10.14** and the second half of 1.25 are mine, not a fixer's. The numbers of 10.8 to 10.10 and 1.25 are from the simulations, 10.14's from nothing but reading.
- **10.29, second half:** needs eyes or the recorder.

## Please report

1. The build that ran (commit, unoptimized or not, recorder or not), and the old build's.
2. One line a check: its number, the numbers or yes/no against the mark, pass or fail, and the time it took. Checks that were left out, too.
3. Part 2: did the old build fail where it should, and the times of 2.2, 2.4 and 2.6.
4. Every set-up you had to change, and how.
5. For each failure: latest.log from its first command to `#stop`, the recording if there is one, and the results of the repeats.
6. For 9.9, the five settings as read back.
7. Anything odd that no mark asks about: long freezes, walking back and forth, repeated chat lines, damage, lines with "Exception".
