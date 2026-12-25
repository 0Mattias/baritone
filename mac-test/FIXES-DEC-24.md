# Two fixes of December 24, checks for the Mac

Marks set before any run. Style, words and settings (WALK, CLEAN, **console**, **client**) as in FOURTH-BATCH.md. Nothing merged, nothing upstream.

| Fix | Branch | Commit |
|---|---|---|
| Building doesn't dig up the ground | claude/build-no-digging (on claude/swarm-storm-joined 22830b26) | 8786527b |
| Falls off ice | claude/ice-falls (on claude/joined a34e0fa4) | df91afdc |

## A. Off the ice into a pool (8 minutes)
Check 1.3 of FOURTH-BATCH.md word for word, the same ten starts, then the same ten once more.
- **Pass:** 20.0f and in the water, 20 of 20.
- **Before:** f851166a 6 of 10, the misses from starts 2, 6, 7 and 8.
- With the recorder: x is at most 406.7 and z between 400.3 and 400.7 when y goes below -48.

## B. A stair nobody can place (2 minutes)
CLEAN. **Console:**
```
forceload add 0 27000 47 27047
(5 s)
fill 0 -63 27000 47 -61 27047 stone
setblock 10 -60 27010 cobblestone
setblock 10 -60 27011 oak_stairs[facing=south,half=top]
item replace entity @p hotbar.0 with cobblestone 64
item replace entity @p hotbar.1 with oak_stairs 64
item replace entity @p hotbar.2 with diamond_pickaxe
tp @p 17.5 -60 27020.5
```
(3 s) **Client:** `#sel 1 10 -60 27010`, `#sel 2 10 -60 27011`, `#sel copy 10 -60 27010`, `#sel paste 20 -60 27020`, at most 60 s. **Console:** `fill 0 -63 27000 47 -61 27047 glass replace air`
- **Pass:** pauses with "found no way to place them", and the last line says "No blocks were filled".
- **Before (22830b26):** about 6 to 8 blocks dug.

## C. A block of furnaces (at most 5 minutes)
CLEAN. The floor of B, `fill 0 -63 27000 47 -61 27047 stone` again. **Console:** `item replace entity @p hotbar.N with furnace 64` for N 0 to 3, `item replace entity @p hotbar.7 with cobblestone 64`, `item replace entity @p hotbar.8 with diamond_pickaxe`, `tp @p 27.5 -60 27027.5`, (3 s). **Client:** `#sel 1 30 -60 27030`, `#sel 2 35 -58 27034`, `#sel set furnace`, at most 240 s, `#stop`. **Console:** `fill 0 -63 27000 47 -61 27047 glass replace air`, `fill 30 -60 27030 35 -58 27034 stone replace furnace`
- **Pass:** first line "No blocks were filled"; the second at least 86 of 90. (Some cobblestone he stood on may be left outside.)
- **Before (22830b26):** 15 or more floor blocks dug, in simulation in 15 of 15.

## D. A block of cobblestone (3 minutes)
As C with cobblestone 64 in hotbar 0 to 2 and `#sel set cobblestone`, after `fill 20 -60 27020 45 -50 27045 air` and the floor again.
- **Pass:** "Done building", 90 of 90, "No blocks were filled" for the floor.
- **Before:** 1.21.4 tunnels in from below in 27 of 30 in simulation.

**After it, console:** `fill 0 -60 27000 47 -50 27047 air`, `forceload remove all`
