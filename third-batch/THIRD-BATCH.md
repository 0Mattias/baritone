# Third batch: one run of everything joined

Marks set on December 24, 2026, before the run. The 28 fixes below have only ever run against stand-ins and unit tests, never in the real game. This is their first time in it, all together.

- **Build:** branch `claude/trial-batch-3` at `60451f56` (60451f5611541b33244b8424710c978855fe6f2a). If the branch has moved, still use this commit and say so. A build with the recorder in it is fine: exactly this commit plus the recorder.
- **Where:** the local 1.21.4 test server only, one game window, a test copy of the game folder. A program does everything. Nobody touches the window meanwhile.
- **Length:** parts 1 to 5 about 60 to 75 minutes. Part 6 is another build and world, about 20 minutes, and can wait.
- **No code changes, no merging, nothing public, nothing upstream.**
- **How it works:** run every check once on the joined build. Only a check that fails is repeated on other builds, see the end.

How to read it:

- Blocks marked **console** are server console commands, one a line, no slash. `@p` is the only player. Blocks marked **client** are typed into the client's chat.
- Times like `(1 s)` are waits. After a `tp` to a new place wait 3 s, so that the ground is there.
- "Chat" is `latest.log`. Many marks need lines that only `chatDebug` writes, so it stays on all the time.
- Counting: `fill A B stone replace dirt` answers "Successfully filled N block(s)", or "No blocks were filled" for 0. It changes the scene, so it always comes last. Reading the blocks with the recorder is just as good.
- **Check the set-up first** means that I'm not sure the set-up does in the real game what I think. Look at it before the check. If it's wrong, mend it and write down how. That is no failure of the bot.
- Every check ends with `#stop`. If a check runs past its limit, `#stop`, note it as failed, go on.

## The world and the files

A new flat world: standard superflat, overworld, no structures. The ground's top block is at y -61, so the player stands at y -60. If it's another height, add the difference to every y in parts 1 to 4 except the build limit check (y 318 to 320) and the take-off scene (y 30 to 61).

`server.properties`: `level-type=minecraft\:flat`, `generate-structures=false`, `gamemode=survival`, `difficulty=peaceful`, `spawn-protection=0` (else doors near 0, 0 don't open), `allow-flight=true`, `view-distance=12`. Client: render distance 8, `pauseOnLostFocus:false`.

**console**, once:
```
gamerule randomTickSpeed 0
gamerule doDaylightCycle false
gamerule doWeatherCycle false
gamerule doMobSpawning false
gamerule naturalRegeneration false
gamerule keepInventory true
time set noon
weather clear
scoreboard objectives add chests minecraft.custom:minecraft.open_chest
```

Four files go into `schematics` in the test copy's game folder. They are in the folder `schematics` beside this list. If they aren't, make the folder, save this as `make_files.py` and run `python3 -I make_files.py <game folder>/schematics`:
```python
#!/usr/bin/env python3
"""python3 -I make_files.py <minecraft>/schematics : the four files for the checks in the game"""
import gzip, os, struct, sys
def s(x): b = x.encode(); return struct.pack('>H', len(b)) + b
def tag(v):
    if isinstance(v, dict): return 10, b''.join(bytes([tag(w)[0]]) + s(k) + tag(w)[1] for k, w in v.items()) + b'\0'
    if isinstance(v, str): return 8, s(v)
    if isinstance(v, bytes): return 7, struct.pack('>i', len(v)) + v
    if isinstance(v, tuple): return 2, struct.pack('>h', v[0])
    return 3, struct.pack('>i', v)
def write(name, root, v): open(os.path.join(sys.argv[1], name), 'wb').write(gzip.compress(b'\x0a' + s(root) + tag(v)[1]))
# x 0..5: red wool, spruce planks, diorite, top half cobblestone slab, a skull (left alone), stone
old = [(35, 14), (5, 1), (1, 3), (44, 11), (144, 1), (1, 0)]
write('old.schematic', 'Schematic', {'Width': (6,), 'Height': (1,), 'Length': (1,), 'Materials': 'Alpha', 'Blocks': bytes(i & 255 for i, _ in old), 'Data': bytes(d for _, d in old)})
# the same first three, as version 3
write('v3.schem', '', {'Schematic': {'Version': 3, 'DataVersion': 4189, 'Width': (3,), 'Height': (1,), 'Length': (1,), 'Blocks': {'Palette': {'minecraft:red_wool': 0, 'minecraft:spruce_planks': 1, 'minecraft:diorite': 2}, 'Data': bytes([0, 1, 2])}}})
write('v9.schem', '', {'Schematic': {'Version': 9}})

write('cobble6.schem', 'Schematic', {'Version': 2, 'DataVersion': 4189, 'Width': (6,), 'Height': (1,), 'Length': (2,), 'PaletteMax': 1, 'Palette': {'minecraft:cobblestone': 0}, 'BlockData': bytes(12)})
```

## Part 0: settings and the first command (about 4 minutes, start 1)

### 0.1 What settings.txt says (settings-off-words, settings-keep-lines)
Game closed. Write exactly this to `baritone/settings.txt` in the test copy, with a line end after the last line, and keep a copy as `before.txt`:
```
# mine

# not in my base
allowBreak=false
allowPlace flase
allowSprint false # slow is fine
```
Start the game and join. **Do 0.2 first, it needs the very first commands.** Then, **client**:
```
#set allowBreak
#set allowPlace
#set allowSprint
#set load
#set sprintJumping true
```
- **Look at:** the three values in chat, the line after `#set load`, and settings.txt.
- **Pass, all three:** (a) false, false, false. (b) `#set load` writes exactly one "Unable to parse line", and it is `Unable to parse line allowPlace flase. It has to be true or false. allowPlace is off`. (c) settings.txt is `before.txt` plus one last line `sprintJumping true`, nothing else changed (`diff`).
- **Before:** true, true, true, and the comments are gone from the file.
- **Branch:** (a) `allowPlace` and `allowSprint`, and (b): settings-off-words. (a) `allowBreak` and (c): settings-keep-lines.

### 0.2 Two commands right after the start (block-lookup-hang)
The first two commands after joining, nothing before them, **client**:
```
#farm
(250 ms)
#mine sponge
(10 s)
#stop
```
- **Look at:** whether the client still ticks, and chat.
- **Pass:** 10 s later the client still ticks, "Mining [" is in chat, and `#stop` answers "ok canceled".
- **Before:** the client can freeze for good. It hits only if the second command falls into the moment in which the first one loads its tables, so a pass here is weak. The unit test is the real proof. Part 2 tries again with 500 ms.
- **Branch:** block-lookup-hang.

**Resets, client:** `#set reset all`.

## Part 1: walking (about 15 minutes, same start)

**client**, for the whole part unless a check says otherwise:
```
#chatDebug true
#allowBreak false
#allowPlace false
```

All scenes at once, **console**. First the ring of tables, whose chunks must be loaded before anything can be set there:
```
forceload add 2300 2000
forceload add 2295 2052
forceload add 2282 2103
forceload add 2260 2150
forceload add 2230 2193
forceload add 2193 2230
forceload add 2150 2260
forceload add 2103 2282
forceload add 2052 2295
forceload add 2000 2300
forceload add 1948 2295
forceload add 1897 2282
forceload add 1850 2260
forceload add 1807 2230
forceload add 1770 2193
forceload add 1740 2150
forceload add 1718 2103
forceload add 1705 2052
forceload add 1700 2000
forceload add 1705 1948
forceload add 1718 1897
forceload add 1740 1850
forceload add 1770 1807
forceload add 1807 1770
forceload add 1850 1740
forceload add 1897 1718
forceload add 1948 1705
forceload add 2000 1700
forceload add 2052 1705
forceload add 2103 1718
forceload add 2150 1740
forceload add 2193 1770
forceload add 2230 1807
forceload add 2260 1850
forceload add 2282 1897
forceload add 2295 1948
```
(5 s)
```
setblock 2300 -60 2000 crafting_table
setblock 2295 -60 2052 crafting_table
setblock 2282 -60 2103 crafting_table
setblock 2260 -60 2150 crafting_table
setblock 2230 -60 2193 crafting_table
setblock 2193 -60 2230 crafting_table
setblock 2150 -60 2260 crafting_table
setblock 2103 -60 2282 crafting_table
setblock 2052 -60 2295 crafting_table
setblock 2000 -60 2300 crafting_table
setblock 1948 -60 2295 crafting_table
setblock 1897 -60 2282 crafting_table
setblock 1850 -60 2260 crafting_table
setblock 1807 -60 2230 crafting_table
setblock 1770 -60 2193 crafting_table
setblock 1740 -60 2150 crafting_table
setblock 1718 -60 2103 crafting_table
setblock 1705 -60 2052 crafting_table
setblock 1700 -60 2000 crafting_table
setblock 1705 -60 1948 crafting_table
setblock 1718 -60 1897 crafting_table
setblock 1740 -60 1850 crafting_table
setblock 1770 -60 1807 crafting_table
setblock 1807 -60 1770 crafting_table
setblock 1850 -60 1740 crafting_table
setblock 1897 -60 1718 crafting_table
setblock 1948 -60 1705 crafting_table
setblock 2000 -60 1700 crafting_table
setblock 2052 -60 1705 crafting_table
setblock 2103 -60 1718 crafting_table
setblock 2150 -60 1740 crafting_table
setblock 2193 -60 1770 crafting_table
setblock 2230 -60 1807 crafting_table
setblock 2260 -60 1850 crafting_table
setblock 2282 -60 1897 crafting_table
setblock 2295 -60 1948 crafting_table
forceload remove all
forceload add 0 0 207 111
```
(5 s) Then the rest:
```
fill 4 -61 3 43 -57 11 stone
fill 5 -60 4 42 -57 10 air
fill 9 -63 4 38 -61 10 mud
fill 0 -40 16 4 -40 16 mud
fill 9 -40 16 12 -40 16 stone
fill 0 -40 22 4 -40 22 farmland
fill 9 -40 22 12 -40 22 stone
fill 0 -40 28 4 -40 28 dirt_path
fill 9 -40 28 12 -40 28 stone
fill 0 -61 39 38 -55 41 stone
fill 1 -60 40 37 -56 40 air
fill 6 -60 40 13 -60 40 stone
fill 20 -60 40 25 -60 40 stone
setblock 6 -59 40 oak_fence_gate[facing=east]
setblock 14 -59 40 oak_fence_gate[facing=east]
setblock 26 -60 40 oak_fence_gate[facing=east]
setblock 32 -60 40 oak_fence_gate[facing=east]
fill 0 -61 44 10 -57 52 stone
fill 1 -60 48 9 -58 48 air
fill 2 -60 49 2 -58 49 air
fill 2 -59 50 2 -58 50 air
setblock 2 -59 50 chest[facing=north]
setblock 3 -60 48 oak_door[facing=east,half=lower]
setblock 3 -59 48 oak_door[facing=east,half=upper]
fill 0 -63 59 18 -57 63 stone
fill 1 -60 60 17 -57 62 air
fill 4 -63 60 14 -61 62 water
fill 9 -61 60 9 -61 61 oak_fence[waterlogged=true]
fill 59 -60 99 61 -55 101 stone
fill 60 -60 100 60 -55 100 air
setblock 100 -42 100 stone
fill 160 319 80 190 319 100 stone
```

### 1.1 A field of mud (mud)
- **Console:** `tp @p 6.5 -60 7.5`. **Client:** `#goto 41 -60 7`
- **Look at:** the position, then `fill 9 -63 4 38 -61 10 packed_mud replace mud`.
- **Pass:** at 41 -60 7 within 20 s, and the count says 630.
- **Before:** "No path found =(", it stays.

### 1.2 Bridging off mud, farmland and a dirt path (mud, farmland-edge)
Three ledges, a gap of 4, 20 blocks up. **Client** first: `#allowPlace true`. Then for each row, with `clear @p`, `item replace entity @p hotbar.0 with dirt 64` and the `tp` in the **console**:

| | Off | Console | Client | Branch |
|---|---|---|---|---|
| a | mud | `tp @p 1.5 -39 16.5` | `#goto 11 -39 16` | mud |
| b | farmland | `tp @p 1.5 -39 22.5` | `#goto 11 -39 22` | farmland-edge |
| c | dirt path | `tp @p 1.5 -39 28.5` | `#goto 11 -39 28` | farmland-edge |

- **Look at:** position, chat.
- **Pass, each:** there within 30 s, no "taken too long" in chat, not fallen.
- **Before:** a: it never gets over. b and c: it hangs at the edge and "This movement has taken too long" comes again and again.

### 1.3 Doors (door-click)
`allowPlace` stays on. **Console**, before each of 6 tries:
```
item replace entity @p hotbar.0 with dirt 64
setblock 3 -60 48 oak_door[facing=east,half=lower,open=false]
setblock 3 -59 48 oak_door[facing=east,half=upper,open=false]
tp @p 2.5 -60 48.5 0 0
```
(1 s) **Client:** `#goto 7 -60 48`
- **Check the set-up first:** after the `tp` the crosshair is on the chest, the door is shut, and hotbar slot 1 is selected.
- **Look at:** position, `scoreboard players get @p chests` (it answers with an error while the score is 0), dirt left.
- **Pass:** 6 of 6 at 7 -60 48 within 10 s, the chest never opened, 64 dirt each time.
- **Before:** the chest opens in the first tick, or dirt is placed.

**Then, client:** `#allowPlace false`. **Console:** `clear @p`

### 1.4 Fence gates on steps (gates)
- **a. Console:** `tp @p 2.5 -60 40.5`. **Client:** `#goto 30 -60 40`. It leads through a gate on a step up, one at the edge of a step down and one at the bottom of a step down.
- **b. Console:** `tp @p 32.075 -60 40.5` (pressed against the fourth gate). **Client:** `#goto 36 -60 40`
- **Look at:** position, gates with `execute if block 6 -59 40 oak_fence_gate[open=true]`, the same at 14 -59 40, 26 -60 40 and 32 -60 40.
- **Pass:** a within 40 s, b within 15 s, "Test passed" for all four gates.
- **Before:** stuck for good at the first gate, and b stuck too.

### 1.5 A canal with a waterlogged fence (waterlogged)
A canal 3 wide, the fence blocks 2 of the 3.
- **Console:** `tp @p 2.5 -60 60.5`. **Client:** `#goto 16 -60 60`
- **Look at:** position, chat.
- **Pass:** there within 30 s, no "taken too long".
- **Before:** it swims into the fence and "This movement has taken too long" comes at least once.
- If it fails, try twice more and give all three results: in simulation it sometimes hops out while swimming past a block, with and without the fix.

### 1.6 The tower: falls (waterlogged, bucket-sponge)
One stone block in the air at 100 -42 100. The player stands on it, the ground is 19 blocks below his feet, and the only way is to drop. Nothing can be broken or placed, so there is no other way down.

Start: **console** `clear @p` and `tp @p 100.5 -41 100.5`. For each row: the console commands, (1 s), then **client** `#goto 106 -60 100`, (4 s), then `data get entity @p Health`.

Refused falls. He stays up there, so no new `tp` in between:

| | On the ground | Console | Branch |
|---|---|---|---|
| a | waterlogged leaves, **no bucket** | `fill 97 -61 97 103 -61 103 oak_leaves[persistent=true,waterlogged=true]` | waterlogged |
| b | oak leaves | `item replace entity @p hotbar.0 with water_bucket`, `fill 97 -61 97 103 -61 103 oak_leaves[persistent=true]` | improve-bucket-falls (in the fork already) |
| c | redstone ore | `fill 97 -61 97 103 -61 103 redstone_ore` | the same |
| d | sponge | `fill 97 -61 97 103 -61 103 sponge` | bucket-sponge |
| e | stone with a sponge beside each landing | `fill 97 -61 97 103 -61 103 stone`, `setblock 99 -60 99 sponge`, `setblock 101 -60 99 sponge`, `setblock 99 -60 101 sponge`, `setblock 101 -60 101 sponge` | bucket-sponge |
| f | stone buttons | `fill 97 -60 97 103 -60 103 air`, `fill 97 -60 97 103 -60 103 stone_button[face=floor]` | bucket-sponge |
| g | tall grass | `fill 97 -60 97 103 -60 103 air`, `fill 97 -61 97 103 -61 103 grass_block`, `fill 98 -60 98 102 -60 102 tall_grass[half=lower]`, `fill 98 -59 98 102 -59 102 tall_grass[half=upper]` | bucket-sponge |

- **Check the set-up first** in f and g: the buttons and both halves of the grass stand there.
- **Pass, each:** "No path found =(" in chat, still at y -41, Health 20.0f, and from b on `execute if items entity @p hotbar.0 water_bucket` says "Test passed".
- b and c are the two falls from FLIGHTS.md that ended on a stair the last time. The mark is "No path", not a soft landing: the planner refuses to pour water onto leaves (it goes into them) and onto redstone ore (the click lights it), in this build and in the fork.
- **Before:** a: falls 19 blocks, 16 of 20 health lost. b and c: refused in the fork too, so these two only show that nothing got worse. d to g: he drops and takes the full damage.

Falls that must work. Before each: `clear @p`, `item replace entity @p hotbar.0 with water_bucket`, `effect give @p instant_health 1 4 true`, `fill 97 -60 97 103 -58 103 air`, the row's command, `tp @p 100.5 -41 100.5`:

| | On the ground | Console |
|---|---|---|
| h | stone | `fill 97 -61 97 103 -61 103 stone` |
| i | double slabs | `fill 97 -61 97 103 -61 103 smooth_stone_slab[type=double]` |

- **Pass, both:** at 106 -60 100 within 20 s, Health 20.0f.
- **Before:** h works. i: "No path found =(".
- **Branch:** bucket-sponge.

**After it, console:** `fill 97 -60 97 103 -58 103 air` and `clear @p`

### 1.7 At the build limit (build-limit)
- **Console:** `tp @p 161.5 320 90.5`. **Client:** `#goto 171 320 95`
- When there, **console:** `fill 185 319 80 190 319 100 air` and `fill 185 318 80 190 318 100 stone`. **Client:** `#goto 188 319 90`, and when there `#goto 170 320 90`
- **Pass:** all three reached, 15 s each.
- **Before:** the first says "No path found =(".

### 1.8 A new goal while it walks or searches (new-goal, lost-failure)
Open ground. Before every try, **console:** `tp @p 0.5 -60 160.5`

**a. The first search is still running.** **Client:**
```
#slowPathTimeDelayMS 20
#slowPathTimeoutMS 3000
#slowPath true
#goto 3000 160
(1 s)
#slowPath false
#goto -30 160
```
- **Pass:** x never goes above 9, and x -30 is reached within 25 s. **Before:** it walks tens of blocks towards 3000 first.
- **Reset, client:** `#set reset slowPathTimeDelayMS`, `#set reset slowPathTimeoutMS`

**b. In the middle of a jump.** **Client:** `#sprintJumping true`. 8 tries: `#goto 3000 160`, after 1.00, 1.05, 1.10 ... 1.35 s `#goto -10 160`. Note x when the second command goes out.
- **Pass:** in 8 of 8 x never gets more than 8 above the noted one, and x -10 is reached. **Before:** in some of them it runs on for much longer.
- **Reset, client:** `#sprintJumping false`

**c. The first search fails.** **Client:** `#failureTimeoutMS 5000`. 4 tries: `#goto ~ ~40 ~`, (1 s), `#goto ~30 ~`
- **Pass:** 4 of 4 at x 30 within 20 s. **Before:** when the first search fails, the new goal is dropped and he stays.
- **Reset, client:** `#set reset failureTimeoutMS`
- **Branch:** a and b new-goal. c both, so repeat it on both.

### 1.9 No way out of a hole (lost-failure)
- **Console:** `tp @p 60.5 -60 100.5`. **Client:** 30 times, 1 s apart: `#goto ~ ~40 ~`
- **Look at:** the lines "Starting to search for path" and "No path found =(" since the first command.
- **Pass:** exactly 30 of each.
- **Before:** more than 30, because some failures are not heard of and it searches again (39 for 30 in simulation, on a busy machine). On an idle Mac it may well be 30 there too.

### 1.10 A typo in a coordinate (coordinate-typos)
- **Console:** `tp @p 0.5 -60 160.5`. **Client:** `#goto 1000 64, 2000` (with the comma), (3 s), then `#goto ~ ~ ~20`
- **Pass:** the first writes "Error at argument", no "Going to:", and he doesn't move. The second gets to 0 -60 180 within 10 s.
- **Before:** "Going to: GoalYLevel{y=1000}".

### 1.11 It finds the block behind it (goto-turn-now)
- **Console:** `tp @p 0.5 -60 160.5`. **Client:** `#goto gold_block`
- After 5 s, while it runs, **console:** `execute as @p at @p rotated ~ 0 run setblock ^ ^ ^-10 gold_block`
- **Check the set-up first:** the block is about 10 blocks behind him.
- **Pass:** beside the block within 8 s after it was set, and never more than 20 blocks from it. **Before:** about 100 blocks the wrong way first.
- **After it, console:** `execute at @p run fill ~-3 ~-1 ~-3 ~3 ~1 ~3 air replace gold_block`

### 1.12 The ring of tables again (nothing got worse)
36 crafting tables in a circle, 300 blocks out, in a place he has never been.
- **Console:** `tp @p 2000.5 -60 2000.5`. **Client:** `#goto crafting_table`
- **Pass:** beside a table within 5 minutes (57 s the last time), the game stays open. Close the table's screen afterwards.
- **Branch:** none of these alone. goto-turn-now and lost-failure touch the same code.

### 1.13 Logging off on arrival (stop-logout), last because it ends the connection
- **Console:** `tp @p 0.5 -60 160.5`. **Client:** `#disconnectOnArrival true`, `#goto 3000 160`, (2 s), `#goal clear`, (5 s). **Console:** `list`
- Then **client:** `#goto ~10 ~ ~`
- **Pass:** still connected after the first, logged off within 10 s after the second. **Before:** logged off by `#goal clear` already.

**Resets:** close the game. Write a new `baritone/settings.txt` with only these two lines, it starts the next part:
```
chatDebug true
legitMineYLevel -60
```

## Part 2: mining and farming (about 14 minutes, start 2)

Start the game and join. First 0.2 again with **500 ms** in place of 250. Same mark.

**Console:**
```
clear @p
forceload remove all
forceload add 0 1184 47 1551
```
(5 s)
```
fill 10 -61 1200 14 -61 1204 farmland[moisture=7]
fill 10 -60 1200 14 -60 1204 carrots[age=7]
fill 9 -62 1299 30 -57 1303 stone
fill 10 -60 1300 29 -58 1302 air
setblock 27 -57 1301 glowstone
fill 10 -61 1400 12 -61 1402 farmland[moisture=7]
fill 10 -60 1400 12 -60 1402 wheat[age=7]
fill 10 -61 1420 12 -61 1422 farmland[moisture=7]
fill 10 -60 1420 12 -60 1422 wheat[age=7]
fill 0 -61 1500 31 -61 1531 farmland[moisture=7]
fill 0 -60 1500 31 -60 1531 wheat[age=7]
```
(3 s, for the light in the closed room)
```
fill 10 -61 1300 12 -61 1302 farmland[moisture=7]
fill 26 -61 1300 28 -61 1302 farmland[moisture=7]
fill 26 -60 1300 28 -60 1302 wheat[age=7]
```
**Check the set-up first:** all of it still stands, above all the 9 wheat in the closed room.

### 2.1 After the last ore (mine-explore, goto-turn-now)
**Console:** `item replace entity @p hotbar.0 with diamond_pickaxe`. 3 rounds with Z = 800, 900, 1000: **console** `tp @p 0.5 -60 Z.5`, (3 s), `setblock 8 -60 Z diamond_ore`, (1 s). **Client:** `#mine diamond_ore`, (25 s), then `#stop`, but in round 3 don't stop. Instead, **console:** `execute as @p at @p rotated ~ 0 run setblock ^ ^ ^-10 diamond_ore`, and after 15 s `#stop` and `clear @p diamond 0`
- **Look at:** chat, position 20 s after the pickup, diamonds.
- **Pass:** (a) 3 of 3 with no "canceling mine", and more than 40 blocks from the ore 20 s after the pickup. (b) After round 3 "Found 4 matching item(s)".
- **Before:** (a) "Unable to find any path to ..., canceling mine" 1 or 2 ticks after the pickup. (b) It runs on for about 100 blocks first.
- **Branch:** (a) mine-explore, (b) goto-turn-now.

### 2.2 The sword stays clean (tool-tie-swords)
**Console:**
```
clear @p
tp @p 2.5 -60 1100.5
```
(3 s)
```
fill 5 -60 1098 9 -60 1102 dirt
item replace entity @p hotbar.0 with diamond_pickaxe
item replace entity @p hotbar.1 with diamond_pickaxe
item replace entity @p hotbar.2 with diamond_pickaxe
item replace entity @p hotbar.3 with diamond_pickaxe
item replace entity @p hotbar.4 with diamond_axe
item replace entity @p hotbar.5 with diamond_axe
item replace entity @p hotbar.6 with diamond_axe
item replace entity @p hotbar.7 with diamond_axe
item replace entity @p hotbar.8 with iron_sword
```
**Client:** `#mine 10 dirt`
- **Pass:** "valid items" in chat within 60 s, and `execute if items entity @p hotbar.8 iron_sword[damage=0]` says "Test passed".
- **Before:** the sword digs and loses 2 a block.

### 2.3 The Fortune hoe harvests (tool-tie-instant)
25 ripe carrots. **Console:**
```
clear @p
item replace entity @p hotbar.0 with netherite_hoe[enchantments={levels:{"minecraft:fortune":3}}]
item replace entity @p hotbar.1 with carrot 2
item replace entity @p hotbar.2 with bread 3
tp @p 8.5 -60 1202.5
```
(3 s) **Client:** `#farm 10`, until "Farm failed" (that is how it says it's done), at most 90 s. **Console:** `clear @p carrot 0`
- **Look at:** the count. If the recorder has it, also the selected slot in each tick in which a carrot plant breaks.
- **Pass:** 92 or more carrots in the inventory. With slots: slot 1 at 25 of 25.
- **Before:** about 70. With Fortune about 113 are to be expected, give or take 12.

### 2.4 It doesn't leave for something outside its range (farm)
Same place, the carrots are now unripe. **Console:** `tp @p 8.5 -60 1202.5`. **Client:** `#farmWaitForGrowth true`. **Console:** `summon item 50 -60 1202 {Item:{id:"minecraft:wheat",count:1}}`, (2 s). **Client:** `#farm 10`, (20 s), `#stop`
- **Pass:** x never above 22 and no "Farm failed". **Before:** it walks to the wheat at x 50.
- **Reset, client:** `#farmWaitForGrowth false`

### 2.5 Soil that is too dark (farm)
A closed room: 9 bare farmland in the dark, 9 ripe wheat under a lamp at the other end. **Console:** `clear @p`, `item replace entity @p hotbar.0 with wheat_seeds 16`, `tp @p 14.5 -60 1301.5`, (3 s). **Client:** `#farm 30`
- **Look at:** after 60 s `#stop`, then `fill 26 -60 1300 28 -60 1302 glass replace wheat[age=7]`
- **Pass:** "No blocks were filled". **Before:** it clicks on the dark soil for good, and 9 are left.

### 2.6 Pearls stay in the bag (inventory-wait)
**Client:**
```
#allowInventory true
#inventoryMoveOnlyIfStationary true
#ticksBetweenInventoryMoves 10
```
2 rounds, Z = 1400 and 1420. **Console:**
```
clear @p
item replace entity @p hotbar.0 with stick
item replace entity @p hotbar.1 with stick
item replace entity @p hotbar.2 with stick
item replace entity @p hotbar.3 with stick
item replace entity @p hotbar.4 with stick
item replace entity @p hotbar.5 with stick
item replace entity @p hotbar.6 with stick
item replace entity @p hotbar.7 with ender_pearl 16
item replace entity @p hotbar.8 with stick
item replace entity @p inventory.0 with wheat_seeds 64
tp @p 8.5 -60 1401.5
```
(1421.5 in round 2, 3 s) **Client:** `#farm 10`, (30 s), `#stop`. **Console:** `clear @p ender_pearl 0`, then `fill 10 -60 1400 12 -60 1402 air replace wheat[age=0]` (1420 to 1422 in round 2)
- **Pass, both rounds:** "Found 16 matching item(s)", and 9 blocks filled. **Before:** 1 or 2 pearls thrown at the first planting.
- **Reset, client:** `#allowInventory false`, `#inventoryMoveOnlyIfStationary false`, `#set reset ticksBetweenInventoryMoves`

### 2.7 A big field, 4 minutes of it (farm)
32 x 32 ripe wheat, 1024 plants. **Console:** `clear @p`, `item replace entity @p hotbar.0 with wheat_seeds 64`, `tp @p 1.5 -60 1501.5`, (3 s). **Client:** `#farm`, (4 min), `#stop`. **Console**, in this order:
```
fill 0 -60 1500 31 -60 1531 glass replace air
fill 0 -60 1500 31 -60 1531 stone replace wheat[age=7]
```
- **Pass:** no "Farm failed" within the 4 minutes, at most 50 bare (first number), at most 824 still ripe (second number, so 200 or more harvested).
- **Before:** "Farm failed" within a minute with nearly all of it still ripe.

**Resets, console:** `clear @p`. **Client:** `#stop`

## Part 3: building (about 15 minutes, same start)

Settings as they are now: `chatDebug` on, everything else at its default. **Console:**
```
forceload remove all
forceload add 0 1600 47 1711
```
(5 s)
```
fill 10 -60 1600 15 -60 1605 dirt
setblock 12 -60 1602 bedrock
setblock 14 -60 1604 chest
fill 10 -60 1620 15 -60 1624 oak_fence
fill 11 -60 1621 14 -60 1623 air
fill 18 -60 1620 23 -60 1624 cobblestone_wall
fill 19 -60 1621 22 -60 1623 air
fill 10 -60 1650 15 -60 1650 dirt
setblock 14 -60 1650 gold_block
```

### 3.1 What it may not break (builder-breaking)
34 dirt, one bedrock, one chest. **Console:** `item replace entity @p hotbar.0 with diamond_shovel`, `tp @p 8.5 -60 1602.5`, (3 s). **Client:**
```
#blocksToDisallowBreaking chest
#sel 1 10 -60 1600
#sel 2 15 -60 1605
#sel cleararea
```
- **Look at:** chat, then `execute if block 12 -60 1602 bedrock`, `execute if block 14 -60 1604 chest`, `fill 10 -60 1600 15 -60 1605 stone replace dirt`
- **Pass, a:** within 2 minutes "Not allowed or unable to break at least:" with a line for bedrock and a line for chest, then "Unable to do it. Pausing". Both blocks still there, "No blocks were filled".
- **Before:** the chest is broken, and it hits the bedrock for good.

Then the same without breaking at all. **Client:** `#stop`. **Console:** `fill 10 -60 1600 15 -60 1605 air`, `fill 10 -60 1600 15 -60 1605 dirt`, `tp @p 8.5 -60 1602.5`. **Client:** `#allowBreak false`, `#sel cleararea`, (10 s), `#stop`. **Console:** `fill 10 -60 1600 15 -60 1605 stone replace dirt`
- **Pass, b:** "Unable to do it. Pausing" within 10 s, and 36 blocks filled. **Before:** it breaks them although it may not.
- **Resets, client:** `#allowBreak true`, `#set reset blocksToDisallowBreaking`, `#sel clear`

### 3.2 Fences and walls (builder-fences)
A ring of 18 oak fences and one of 18 cobblestone walls, copied 12 blocks further. The originals stay, to compare with. **Console:**
```
clear @p
item replace entity @p hotbar.0 with oak_fence 64
item replace entity @p hotbar.1 with cobblestone_wall 64
item replace entity @p hotbar.2 with cobblestone 64
item replace entity @p hotbar.3 with diamond_pickaxe
tp @p 8.5 -60 1630.5
```
(3 s) **Client:**
```
#sel 1 10 -60 1620
#sel 2 23 -60 1624
#sel copy 10 -60 1620
#sel paste 10 -60 1632
```
- **Look at:** chat, then `execute if blocks 10 -60 1620 23 -60 1624 10 -60 1632 all`
- **Pass:** "Done building" within 3 minutes, and "Test passed, count: 70".
- **Before:** none is placed, and what stands is torn down.
- **Reset, client:** `#sel clear`

### 3.3 Old and new schematic files (schematic-files)
Creative from here to 3.6. **Console:**
```
gamemode creative @p
clear @p
item replace entity @p hotbar.0 with red_wool
item replace entity @p hotbar.1 with spruce_planks
item replace entity @p hotbar.2 with diorite
item replace entity @p hotbar.3 with cobblestone_slab
item replace entity @p hotbar.4 with stone
tp @p 8.5 -60 1652.5
```
(3 s) **a. Client:** `#build old.schematic 10 -60 1650`, at most 60 s. Then **console:**
```
execute if block 10 -60 1650 red_wool
execute if block 11 -60 1650 spruce_planks
execute if block 12 -60 1650 diorite
execute if block 13 -60 1650 cobblestone_slab[type=top]
execute if block 14 -60 1650 gold_block
execute if block 15 -60 1650 stone
```
- **Pass:** chat has "1x minecraft:skull" and "Done building", and all six say "Test passed". **Before:** the gold block is broken, there is nothing about the skull.

**b. Client:** `#build v3.schem 10 -60 1655`, at most 40 s, then `#build v9.schem 10 -60 1655`
- **Pass:** "Done building" with red_wool, spruce_planks and diorite at x 10, 11 and 12. For v9 "Can't read v9.schem: Unsupported Version of a Sponge Schematic: 9". **Before:** v3 is refused.

**Check the set-up first:** the player stands on the ground and doesn't fly in creative.

### 3.4 Where a schematic ends up (schematic-placement)
`cobble6.schem` is 6 x 1 x 2 cobblestone. **Console:** `clear @p`, `item replace entity @p hotbar.0 with cobblestone 64`, `tp @p 8.5 -60 1658.5`. **a. Client:**
```
#buildOnlySelection true
#buildSchematicRotation CLOCKWISE_180
#sel 1 10 -60 1660
#sel 2 11 -60 1661
#build cobble6.schem 10 -60 1660
```
After "Done building" (at most 40 s), **console:** `fill 10 -60 1660 11 -60 1661 glass replace cobblestone`, then `fill 0 -60 1658 30 -59 1664 glass replace cobblestone`
- **Pass:** 4, then "No blocks were filled". **Before:** the 4 blocks are at x 14 and 15.

**b. Client:**
```
#set reset buildOnlySelection
#set reset buildSchematicRotation
#sel clear
#schematicOrientationX true
#build cobble6.schem 10 -60 1670
```
After "Done building" (at most 60 s), **console:** `fill 5 -60 1670 10 -60 1671 glass replace cobblestone`, then `fill 0 -60 1666 30 -59 1674 glass replace cobblestone`
- **Pass:** 12, then "No blocks were filled". **Before:** they are at x 16 to 21.

### 3.5 #sel stays where it is (sel-orientation)
`schematicOrientationX` stays on from 3.4. **Console:** `tp @p 8.5 -60 1678.5`. **Client:**
```
#buildSchematicRotation CLOCKWISE_90
#sel 1 10 -60 1680
#sel 2 13 -60 1681
#sel set cobblestone
```
After "Done building" (at most 40 s), **console:** `fill 10 -60 1680 13 -60 1681 glass replace cobblestone`, then `fill 0 -60 1676 30 -59 1686 glass replace cobblestone`
- **Pass:** 8, then "No blocks were filled". **Before:** some or all of them stand beside the selection.
- **Resets, client:** `#set reset schematicOrientationX`, `#set reset buildSchematicRotation`, `#sel clear`

### 3.6 A round one (sel-cylinder)
**Console:** `clear @p`, `item replace entity @p hotbar.0 with glass 64`, `tp @p 8.5 -60 1688.5`. **Client:**
```
#sel 1 10 -60 1690
#sel 2 14 -60 1694
#sel cyl glass
```
After "Done building" (at most 60 s), **console:** `fill 10 -60 1690 14 -60 1694 air replace glass`
- **Pass:** 21. **Before:** 9.
- **Reset, client:** `#sel clear`

### 3.7 A tall build that is already there (builder-breaking)
Stone 64 x 128 x 64. Still in creative. **Console:** `forceload add 0 1904 63 1967`, (5 s), then:
```
fill 0 -60 1904 31 -29 1935 stone
fill 0 -60 1936 31 -29 1967 stone
fill 32 -60 1904 63 -29 1935 stone
fill 32 -60 1936 63 -29 1967 stone
fill 0 -28 1904 31 3 1935 stone
fill 0 -28 1936 31 3 1967 stone
fill 32 -28 1904 63 3 1935 stone
fill 32 -28 1936 63 3 1967 stone
fill 0 4 1904 31 35 1935 stone
fill 0 4 1936 31 35 1967 stone
fill 32 4 1904 63 35 1935 stone
fill 32 4 1936 63 35 1967 stone
fill 0 36 1904 31 67 1935 stone
fill 0 36 1936 31 67 1967 stone
fill 32 36 1904 63 67 1935 stone
fill 32 36 1936 63 67 1967 stone
clear @p
item replace entity @p hotbar.0 with stone 64
tp @p -2.5 -60 1930.5
```
(5 s, until the client shows it) **Client:**
```
#buildInLayers true
#sel 1 0 -60 1904
#sel 2 63 67 1967
#sel set stone
```
- **Look at:** the clock times in latest.log of "Starting layer 0" and "Done building", or better the recorder's longest gap between two ticks.
- **Pass:** at most 3 s. **Before:** 8 s or more frozen in one tick (simulated on a slower machine, with a build 1.1 times as big).
- **Resets, client:** `#set reset buildInLayers`, `#sel clear`. **Console:** `gamemode survival @p`, `clear @p`

### 3.8 The 300 long wall again (nothing got worse)
Check 2a of WHOLE-FORK-RUN.md once more. **Use the same script, wall, tools and render distance 8 as that time.** Only if you no longer have them, **console:** `forceload remove all`, `forceload add -16 1776 319 1823`, (5 s), then:
```
fill 0 -60 1800 299 -57 1801 stone
setblock 7 -60 1800 dirt
setblock 22 -59 1800 dirt
setblock 37 -58 1801 dirt
setblock 52 -57 1801 dirt
setblock 67 -60 1800 dirt
setblock 82 -59 1800 dirt
setblock 97 -58 1801 dirt
setblock 112 -57 1801 dirt
setblock 127 -60 1800 dirt
setblock 142 -59 1800 dirt
setblock 157 -58 1801 dirt
setblock 172 -57 1801 dirt
setblock 187 -60 1800 dirt
setblock 202 -59 1800 dirt
setblock 217 -58 1801 dirt
setblock 232 -57 1801 dirt
setblock 247 -60 1800 dirt
setblock 262 -59 1800 dirt
setblock 277 -58 1801 dirt
setblock 292 -57 1801 dirt
item replace entity @p hotbar.0 with diamond_pickaxe
item replace entity @p hotbar.1 with diamond_shovel
item replace entity @p hotbar.2 with glass 64
item replace entity @p hotbar.3 with cobblestone 64
tp @p -2.5 -60 1799.5
```
**Client:** `#sel 1 0 -60 1800`, `#sel 2 299 -57 1801`, `#sel replace dirt glass`
- **Look at:** chat, the way he walks, then with my wall, **console:**
```
fill 0 -60 1800 299 -57 1801 bricks replace glass
fill 0 -60 1800 299 -57 1801 andesite replace stone
fill -5 -60 1790 100 -50 1811 air replace cobblestone
fill 101 -60 1790 205 -50 1811 air replace cobblestone
fill 206 -60 1790 304 -50 1811 air replace cobblestone
fill 0 -62 1795 299 -61 1806 glass replace air
```
- **Pass:** "Done building" within 4 minutes (103 s the last time), 20 glass, 2380 stone, and he never walks back more than 40 blocks. **Only to report:** blocks left standing beside the wall (11 the last time) and blocks missing from the ground (4 tunnels the last time).
- **Before (1b651277):** the same.
- **Branch:** improve-sel-replace is in the fork already. If it fails, try builder-breaking.
- **Reset, client:** `#sel clear`, `#stop`

## Part 4: walking up to a take-off (about 8 minutes, same start) (elytra-start)

A plateau 30 above a floor, with three bumps. The heights matter: the bot looks for a jump down to y 31. **Console:**
```
forceload remove all
forceload add 0 2400 95 2415
```
(5 s)
```
fill 0 30 2400 80 30 2414 stone
fill 0 60 2400 40 60 2414 stone
fill 10 61 2400 11 61 2414 stone
fill 20 61 2400 21 61 2414 stone
fill 30 61 2400 31 61 2414 stone
clear @p
item replace entity @p armor.chest with elytra[unbreakable={}]
item replace entity @p hotbar.0 with firework_rocket 64
effect give @p resistance infinite 4 true
```
**Client:**
```
#allowBreak false
#allowPlace false
#elytraTermsAccepted true
#elytraAutoJump true
```
Before every try, **console:** `tp @p 1.5 61 2407.5`, (2 s). Every 5 tries the rockets again. "Gliding" is `data get entity @p FallFlying` = 1b, or the recorder. As soon as he glides the try is over: `#stop`, next `tp`. If he doesn't within 30 s, write down what `#proc` says as its display name.

**First, check the set-up: client** `#goal 3000 2407`, `#elytra`. He must walk to an edge, jump and glide within 30 s. If this plain one fails, the scene is wrong and the rest says nothing.

| | Tries | Client | Pass | Before |
|---|---|---|---|---|
| 4a | 8 | `#goto 3000 2407`, after 1.2, 1.5, 1.8 ... 3.3 s `#elytra` | 8 of 8 glide | hangs at "Finding spot to jump off" if it falls into a step, perhaps 1 in 10 |
| 4b | 10 | `#goto 3000 2407`, (1 s), `#elytra`, after 0.1, 0.3, 0.5 ... 1.9 s `#elytra` again | 9 of 10 glide, and nobody is at "Finding spot to jump off" after 30 s | about half hang there |
| 4c | 3 | `#goto 3000 2407`, (1 s), `#pause`, `#elytra`, (0.5 s), `#resume` | 3 of 3 glide | nearly all hang |

4b allows one because about 1 in 100 can still end at "Walking to takeoff", with and without the fix.

**Resets, client:** `#stop`, `#set reset all`. **Console:** `effect clear @p`, `clear @p`. Close the game and the server.

## Part 5: two ordinary flights (about 10 minutes, start 3) (nothing got worse)

The nether world, recorder, render distance and settings of part 1a in WHOLE-FORK-RUN.md, `elytraFindWayOut true` included. Read the five settings back.

| | Route | Flights | Pass |
|---|---|---|---|
| 5a | S3-2 | 2 | all 4 land, nobody dies, at most 1 wall hit, no rocket hit |
| 5b | H1 | 2 | |

- **Before (1b651277):** the same. Usual times are about 55 s for S3-2 and 85 s for H1.
- One miss out of 4 may be chance: fly that route 3 more times on this build before you call it a failure.
- **Branch if it fails:** none of the 28 changes how the bot steers. elytra-start, lost-failure and new-goal change when a flight starts or ends, so look at those first.
- **Resets:** `#set reset all`.

## Part 6: a start beside a closed hole (another build, about 20 minutes, can be another day)

**Not part of the joined branch.** Build `claude/improve-way-out-start` at `25c5ef62`, and `1b651277` for "before".

- **World:** seed 7770001, nether, as for H4. **Start** 230.5 76 913.5, **goal** 556 247. Recorder, time limit, gear and settings as for H4 in `baritone-cave/FLIGHT-TEST.md`: `elytraFindWayOut true`, `elytraAllowTightSpaces false`, typed as `true` and `false` and read back.
- **Check the set-up first:** the start is air, with a pocket around x 227 to 236, y 72 to 80, z 912 to 920. Its way out goes north past z 912, where the saved file had no blocks. So the simulation used rebuilt ones there, and the real ones can differ.

| | Build | Flights | Pass |
|---|---|---|---|
| 6a | 1b651277 | 3 | at most 1 gets out (0 of 16 in simulation) |
| 6b | the branch | 10 | 8 of 10 get more than 150 blocks away from the start and land, at most 1 dies |

- If 2 or 3 get out in 6a, this start doesn't show the fault, and 6b says nothing about the fix. Stop there and tell me.
- If 6b gets out but some don't land, give both numbers: the simulation only looked at getting out (16 of 16).

## Left out on purpose
- **search-timeout:** its unit test is the proof. In the game it depends on how fast the computer is, and the scene that shows it for sure needs three goals at once, which no command gives.
- block-lookup-hang is in here (0.2 and the start of part 2), but its unit test is the real proof too.

## If something fails
- **A crash or a frozen game:** keep the crash report and latest.log, restart, go on with the next check. The same again: stop and report. Two deaths in part 5 or 6: stop that part.
- **Any other missed mark:** finish the part. Then run only that check, the same number of times, first on **1b651277**, then on **the fix's own branch** at the commit below.

| 1b651277 | Own branch | What it means |
|---|---|---|
| fails | passes | two fixes get in each other's way in the joined build |
| fails | fails | the fix doesn't work in the real game, or the set-up is wrong. Look at the set-up once more |
| passes | passes | something in the joined build broke it |
| passes | fails | the fix itself makes it worse |

For checks marked "nothing got worse" only 1b651277 counts. A check that passes on the joined build isn't repeated, so a pass doesn't prove that the old build would have failed.

| Branch `claude/improve-...` | Commit | Checks |
|---|---|---|
| mud | d13714ee | 1.1, 1.2a |
| farmland-edge | 00d68fe2 | 1.2b, 1.2c |
| door-click | f4848003 | 1.3 |
| gates | 7a23cb8a | 1.4 |
| waterlogged | 28e5b74d | 1.5, 1.6a |
| bucket-sponge | a7b2a276 | 1.6d to i |
| build-limit | 6eca4a55 | 1.7 |
| new-goal | 9028e6ac | 1.8 |
| lost-failure | 2f49cf33 | 1.8c, 1.9 |
| coordinate-typos | 9d2d4e88 | 1.10 |
| goto-turn-now | 613f7840 | 1.11, 2.1b (for 2.1b it needs mine-explore too, so the joined build is the only fair test) |
| stop-logout | c8c04513 | 1.13 |
| settings-off-words | f48c1221 | 0.1a, 0.1b |
| settings-keep-lines | 9359b102 | 0.1a, 0.1c |
| block-lookup-hang | 6732dc29 | 0.2 |
| mine-explore | 2854cb0a | 2.1a |
| tool-tie-swords | 4b7096da | 2.2 |
| tool-tie-instant | f51b4fbf | 2.3 |
| farm | a9707e3d | 2.4, 2.5, 2.7 |
| inventory-wait | 9c3daa73 | 2.6 |
| builder-breaking | 3bd563b9 | 3.1, 3.7 |
| builder-fences | 445f70d4 | 3.2 |
| schematic-files | 62403d60 | 3.3 |
| schematic-placement | 14235807 | 3.4 |
| sel-orientation | 59dbe1f7 | 3.5 |
| sel-cylinder | 78a52d3c | 3.6 |
| elytra-start | 3ac07aec | part 4 |
| search-timeout | 02fddee0 | none |
| way-out-start | 25c5ef62 | part 6, not in the joined build |

## Please report
1. The build that ran (commit) and, for part 5, the settings as read back.
2. One line a check: its number, the numbers or yes/no against the mark, pass or fail, and the time it took.
3. Every set-up you had to change, and how.
4. For each failure: latest.log from its first command to `#stop`, the recording if there is one, and the results of the repeats.
5. Anything odd that no mark asks about: long freezes, walking back and forth, repeated chat lines, damage.
