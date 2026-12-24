# Known gaps: a short check in the real game

Marks set on December 24, 2026, before any run. About 35 minutes, 13 checks, two starts of the game and three of the server. It is part F of [JOINED-2-TEST.md](JOINED-2-TEST.md).

- **Build:** the commit that the message to you names. The **old build**, for repeats, is `22830b26`.
- **World, files, words:** as in [FOURTH-BATCH.md](FOURTH-BATCH.md): superflat, the player stands at y -60, `CLEAN`, `WALK`, **console**, **client**, waits in brackets, chat is `latest.log`. Coordinates here start at z 5000 so that nothing overlaps.
- Every check ends with `#stop`. A check past its limit has failed, go on with the next. A death that no mark expects is a failure.
- Only a check that fails is repeated, once on this build and once on the old one. **No code changes, no merging, nothing upstream.**

| # | What | Pass | On the old build |
|---|---|---|---|
| 1 | Stone by hand while floating | there within 150 s | never, "This movement has taken too long" |
| 2 | From a slab onto two layers of snow | there within 10 s | pushes against it for ever |
| 3 | Stop on ice before a drop | 6 of 6 still up there | 0 of 6 |
| 4 | A shulker on a bridge, no way round | says so and stops within 120 s | pushes for ever |
| 5 | Candles, doors, chests and the like | "Done building", 1 mismatch at most | "Missing materials" |
| 6 | Clearing beside still water | "Left 14 blocks standing", then "Done building", within 6 min | never ends |
| 7 | #pickup, item out of reach | "No way to" within 60 s, then idle | looks for a way for ever |
| 8 | #pickup, item that can't be picked up | "I can't pick up" within 25 s | stands there for ever |
| 9 | Out of solid deepslate | 25 blocks from the start within 5 min | "canceling GetToBlock" at once |
| 10 | Elytra, no place to jump off, under water | alive after 90 s | drowned |
| 11 | Two worlds behind one address | each its own home | they share it |
| 12 | A long bridge high up, 100 ms | nobody falls, at most 15% slower than old | |
| 13 | Planks up high in a carpeted room | "Done building" within 60 s | up and down its scaffold, then "Unable to do it" |

**1. CLEAN.** Console: `fill 0 -60 5000 8 -53 5004 bedrock`, `fill 1 -59 5001 7 -56 5003 water`, `fill 1 -55 5001 7 -53 5003 air`, `fill 4 -59 5001 4 -53 5003 stone`, `tp @p 2.5 -56 5002.5`, (3 s). Client: `#goto 6 -56 5002`, at most 150 s.

**2. WALK.** Console: `fill 0 -60 5019 8 -57 5021 glass`, `fill 0 -59 5020 8 -57 5020 air`, `fill 0 -60 5020 3 -60 5020 oak_slab`, `fill 4 -60 5020 8 -60 5020 stone`, `fill 4 -59 5020 8 -59 5020 snow[layers=2]`, `tp @p 0.5 -59.5 5020.5`, (3 s). Client: `#goto 8 -59 5020`, at most 10 s. The same with `repeater` in place of the snow.

**3. WALK.** Console: `fill 0 -50 5040 11 -50 5040 packed_ice`. Six times: `tp @p 0.5 -49 5040.5`, (2 s), client `#goto 11 -49 5040`, (8 s), read y. Pass: y is -49 each time.

**4. WALK.** Difficulty is peaceful. Console: `fill 0 -50 5060 20 -50 5060 stone`, `summon shulker 10.5 -49 5060.5 {NoAI:1b,PersistenceRequired:1b}`, `tp @p 0.5 -49 5060.5`, (3 s). Client: `#goto 20 -49 5060`, at most 120 s. Pass: "I get stuck at the same step again and again" and he stands still, not fallen. **Check the set-up first:** if the shulker is gone, peaceful has removed it. Then difficulty easy for this check.

**5. CLEAN.** Console, on the floor at z 5080: `setblock 0 -60 5080 candle[candles=3]`, `setblock 2 -60 5080 turtle_egg[eggs=4]`, `setblock 4 -60 5080 pink_petals[flower_amount=3]`, `setblock 6 -60 5080 oak_door[half=lower,hinge=right,facing=east]`, `setblock 6 -59 5080 oak_door[half=upper,hinge=right,facing=east]`, `setblock 8 -60 5080 stone_button[face=floor]`, `fill 10 -60 5081 12 -58 5081 stone`, `setblock 10 -59 5080 wall_torch[facing=north]`, `setblock 12 -59 5080 ladder[facing=north]`, `setblock 14 -60 5080 chest[type=left,facing=north]`, `setblock 15 -60 5080 chest[type=right,facing=north]`, `fill 0 -60 5095 15 -58 5096 air`. Items: `candle 8`, `turtle_egg 8`, `pink_petals 8`, `oak_door 2`, `stone_button 2`, `stone 16`, `torch 4`, `ladder 4`, `chest 4`, and `dirt 32` in the bag. `tp @p 7.5 -60 5090.5`. Client: `#allowInventory true`, `#sel 1 0 -60 5080`, `#sel 2 15 -58 5081`, `#sel copy 0 -60 5080`, `#sel paste 0 -60 5095`, at most 240 s. Pass: "Done building", and `execute if blocks 0 -60 5080 15 -58 5081 0 -60 5095 all` passes. One block that differs is still a pass, two are not. **Check the set-up first:** if the two chests aren't one big chest after the setblocks, swap left and right.

**6. CLEAN.** Console: `fill 0 -62 5120 10 -61 5126 water`, `give @p dirt 64`, `give @p iron_shovel`, `tp @p 2.5 -60 5117.5`, (3 s). Client: `#sel 1 0 -62 5120`, `#sel 2 4 -61 5126`, `#sel cleararea`, at most 360 s. Pass: the two lines in chat, and nothing outside was touched: `fill 5 -62 5120 10 -61 5126 air replace water` answers 84. 14 blocks is the exact number for this pond, 12 to 16 still passes.

**7. WALK.** Console: `fill 9 -60 5139 11 -57 5141 iron_bars`, `setblock 10 -60 5140 air`, `setblock 10 -59 5140 air`, `summon item 10.5 -60 5140.5 {Item:{id:"diamond",count:1},Age:-32768}`, `tp @p 0.5 -60 5140.5`, (3 s). Client: `#pickup diamond`, at most 60 s.

**8. WALK.** Console: `summon item 10.5 -60 5160.5 {Item:{id:"diamond",count:1},Age:-32768,PickupDelay:32767}`, `tp @p 0.5 -60 5160.5`, (3 s). Client: `#pickup diamond`, at most 25 s.

**9. CLEAN.** Console: `fill 0 -60 5180 30 -40 5220 deepslate`, `fill 14 -52 5199 16 -50 5201 air`, `give @p iron_pickaxe`, `effect give @p night_vision infinite 0 true`, `tp @p 15.5 -52 5200.5`, (3 s). Client: `#goto crying_obsidian` (there is none), at most 300 s. Pass: he digs and gets 25 blocks away.

**10. CLEAN.** Console: `fill 0 -60 5240 10 -50 5250 bedrock`, `fill 1 -59 5241 9 -55 5249 water`, `fill 1 -54 5241 9 -50 5249 air`, `item replace entity @p armor.chest with elytra`, `give @p firework_rocket 64`, `tp @p 5.5 -59 5245.5`. Client: `#elytraAutoJump true`, `#allowBreak false`, `#allowPlace false`, `#goal 3000 5245`, `#elytra`, (90 s). Pass: alive, and "Failed to compute a walking path to a spot to jump off" stands in the chat at most once.

**11. New server start.** Close the game, move the folder of the address `localhost:25565` in the game's `baritone` folder away if there is one. Join `localhost:25565`, client `#sethome`, (5 s). Stop the server, set another `level-name` and `level-seed`, start, join again: client `#home` finds no home. Pass if so. Then back to the first world: `#home` finds it. Put the folder back.

**12. A bridge.** Through `delay.py 50`. Console: `fill 0 -40 5270 2 -40 5272 stone`, `fill 50 -40 5270 52 -40 5272 stone`, `clear @p`, `give @p cobblestone 128`, `tp @p 1.5 -39 5271.5`, (3 s). Client: `#goto 51 -39 5271`. Time from the first placed block to arrival, 3 runs here and 3 on the old build. Pass: nobody falls, and the mean here is at most 15% above the old one. It waits for the server's answer at each block over a drop that hurts, so about 10% slower is what we expect. That is the price for not falling when a block is refused. **Optional, only if a plugin or a claim that refuses blocks is there already:** a claimed chunk across the middle of the bridge, he stops at its edge and doesn't fall.

**13. CLEAN.** The model first, on console: `fill 0 -60 5300 8 -56 5308 air`, `fill 0 -60 5300 8 -60 5308 red_carpet`, `setblock 4 -60 5304 air`, `fill 3 -56 5304 5 -56 5304 oak_planks`. Then the place: `fill 0 -60 5320 8 -56 5328 air`, `fill 0 -60 5320 8 -60 5328 red_carpet`, `setblock 4 -60 5324 air`, `setblock 2 -56 5324 oak_planks`, `fill 2 -60 5330 2 -56 5330 stone`. Items: `cobblestone 64`, `oak_planks 64`, `red_carpet 32` on the hotbar, `tp @p -0.5 -60 5324.5`. Client: `#sel 1 0 -60 5300`, `#sel 2 8 -56 5308`, `#sel copy 0 -60 5300`, `#sel paste 0 -60 5320`, at most 60 s. Pass: "Done building", and `execute if blocks 0 -60 5300 8 -56 5308 0 -60 5320 all` passes. Three times, 3 of 3.
