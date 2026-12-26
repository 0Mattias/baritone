# Pictures and numbers for the fork's README

This branch only holds the pictures, so that cloning the code stays quick.

## The pictures

All of them are real Minecraft 1.21.4 on a private server, with the fork at `746863876`, filmed by a small camera mod that isn't in the jars. The computer has no graphics card, so the game ran slowed down while filming and the clips are sped back up. The flight was filmed with `elytraFreeLook` off, so that the player looks where it flies, and without the lines that Baritone draws.

The temple took the bot 21 minutes in one go, with `buildInLayers` on and in creative mode, so it never ran out of blocks. The meadow was made level first. At the end every block was counted: 3,294 of 3,294 right, and none left over.

## The numbers

Measured on December 25, 2026, both builds on Minecraft 1.21.4, in turns on the same machines of GitHub. The fork got one small update since, to `#mine` without a tool and to building under water.

- **This fork:** `746863876767c63feedf60f0326c8f4b0082c361`
- **Upstream:** `1119b73b46bd0bb0e3184b01b8d8f6382e94cdd9`, its newest that day

A number is on the chart when the fork is ahead by 15% or more in the middle run, and at least 80% of all pairs of runs, one of the fork and one of upstream, agree. That rule was set after the first runs, and it only takes numbers off. The rest is here and not on the chart.

### Speed

What Baritone itself takes, not all of Minecraft. One frozen, peaceful world with the same settings for both: `allowInventory` and `elytraAutoJump` on, and `renderPath` off except where drawing is measured. It's the middle of five runs a job, and of three for standing still, waits and drawing. The lowest and highest run are in parentheses. Standing still was measured with a view of 16 chunks and nothing to do. The first `#mine` was typed into the chat, with three seconds from `#` to Enter, because the fork gets ready while you type. Started another way, it takes as long as upstream's.

**Of each game tick**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Walking | 0.40 ms (0.27 to 0.43) | 1.39 ms (0.94 to 1.51) | 3.44× | yes |
| Mining | 0.47 ms (0.39 to 0.56) | 1.54 ms (0.90 to 1.67) | 3.26× | yes |
| Farming | 0.36 ms (0.21 to 0.37) | 1.18 ms (0.79 to 1.23) | 3.30× | yes |
| Building | 0.69 ms (0.44 to 0.70) | 1.28 ms (0.93 to 1.55) | 1.86× | yes |
| Exploring | 0.40 ms (0.36 to 0.44) | 1.45 ms (1.30 to 1.67) | 3.62× | yes |
| Flying out | 0.49 ms (0.48 to 0.62) | 1.12 ms (1.01 to 1.12) | 2.30× | yes |
| Flying back | 0.38 ms (0.36 to 0.45) | 1.02 ms (0.83 to 1.57) | 2.68× | yes |
| Standing still | 0.22 ms (0.13 to 0.23) | 1.32 ms (1.20 to 1.58) | 6.05× | yes |

**The slowest tick in a hundred**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Walking | 1.33 ms (1.00 to 2.51) | 4.36 ms (3.39 to 5.75) | 3.29× | yes |
| Mining | 1.10 ms (0.87 to 1.22) | 2.37 ms (1.99 to 2.78) | 2.14× | yes |
| Farming | 0.75 ms (0.60 to 0.87) | 2.37 ms (1.73 to 2.49) | 3.14× | yes |
| Building | 3.30 ms (1.58 to 3.86) | 4.20 ms (2.03 to 5.31) | 1.27× | yes |
| Exploring | 2.64 ms (1.65 to 4.50) | 5.04 ms (4.62 to 6.89) | 1.91× | yes |
| Flying out | 3.29 ms (3.07 to 6.34) | 4.98 ms (3.31 to 6.09) | 1.51× | no |
| Flying back | 2.42 ms (2.32 to 3.67) | 4.60 ms (4.11 to 33.7) | 1.90× | yes |
| Standing still | 0.95 ms (0.91 to 1.19) | 4.87 ms (3.49 to 5.25) | 5.12× | yes |

**Memory thrown away each tick, all of Baritone**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Walking | 245 KB (217 to 259) | 791 KB (789 to 793) | 3.23× | yes |
| Mining | 223 KB (220 to 229) | 882 KB (875 to 886) | 3.95× | yes |
| Farming | 547 KB (446 to 573) | 1130 KB (1085 to 1231) | 2.07× | yes |
| Building | 439 KB (409 to 515) | 1002 KB (563 to 1046) | 2.28× | yes |
| Exploring | 411 KB (331 to 509) | 914 KB (890 to 1033) | 2.22× | yes |
| Flying out | 919 KB (842 to 1100) | 900 KB (886 to 919) | 0.98× | no |
| Flying back | 1631 KB (1527 to 1874) | 4090 KB (3874 to 4707) | 2.51× | yes |
| Standing still | 39 KB (35 to 44) | 609 KB (609 to 610) | 15.53× | yes |

**Memory thrown away each tick, by the game's own thread**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Walking | 27 KB (26 to 27) | 644 KB (644 to 644) | 24.18× | no |
| Mining | 70 KB (69 to 70) | 725 KB (722 to 726) | 10.43× | no |
| Farming | 65 KB (64 to 71) | 707 KB (654 to 733) | 10.87× | no |
| Building | 103 KB (101 to 111) | 688 KB (443 to 693) | 6.68× | no |
| Exploring | 27 KB (27 to 28) | 640 KB (640 to 640) | 23.38× | no |
| Flying out | 49 KB (47 to 51) | 353 KB (351 to 357) | 7.15× | no |
| Flying back | 59 KB (51 to 68) | 435 KB (336 to 1080) | 7.37× | no |
| Standing still | 9 KB (9 to 9) | 576 KB (571 to 577) | 60.88× | no |

**Work on other cores, per tick**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Walking | 1.84 ms (1.46 to 2.52) | 2.64 ms (2.20 to 3.53) | 1.44× | yes |
| Mining | 0.22 ms (0.18 to 0.26) | 0.47 ms (0.39 to 0.56) | 2.15× | yes |
| Farming | 0.37 ms (0.35 to 0.44) | 0.99 ms (0.72 to 1.52) | 2.66× | yes |
| Building | 0.31 ms (0.27 to 0.52) | 0.59 ms (0.41 to 1.12) | 1.91× | yes |
| Exploring | 6.30 ms (4.73 to 6.36) | 6.69 ms (5.97 to 7.78) | 1.06× | no |
| Flying out | 2.81 ms (2.62 to 3.52) | 8.49 ms (6.58 to 10.3) | 3.02× | yes |
| Flying back | 4.32 ms (4.04 to 5.08) | 17.9 ms (14.4 to 21.7) | 4.15× | yes |
| Standing still | 0.14 ms (0.10 to 0.18) | 0.51 ms (0.41 to 0.79) | 3.67× | yes |

**Work on other cores, once**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| Remembering 289 new chunks | 42.1 ms (41.5 to 43.8) | 184 ms (175 to 212) | 4.37× | yes |

**Waits and drawing**

| | This fork | Upstream | Fork ahead by | On the chart |
|---|---|---|---|---|
| First #mine of a game | 55.2 ms (41.3 to 58.7) | 382 ms (328 to 497) | 6.92× | yes |
| Drawing a farm, per frame | 112 µs (95 to 112) | 218 µs (177 to 226) | 1.96× | yes |
| Drawing while mining, per frame | 92 µs (78 to 94) | 110 µs (90 to 117) | 1.20× | no |
| Drawing while building, per frame | 45 µs (36 to 79) | 31 µs (30 to 47) | 0.69× | no |
| Drawing a path, per frame | 150 µs (101 to 168) | 124 µs (77 to 146) | 0.83× | no |
| Search setup | 0.28 ms (0.26 to 0.32) | 4.45 ms (4.31 to 6.98) | 15.89× | yes |
| Loading the map | 31.9 ms (30.9 to 32.8) | 30.9 ms (30.9 to 39.8) | 0.97× | no |
| Saving the map | 1574 ms (1569 to 1585) | 1572 ms (1572 to 1573) | 1.00× | no |
| Finding ore | 0.88 ms (0.67 to 1.04) | 0.80 ms (0.80 to 0.84) | 0.91× | no |
| Finding every ore | 13.1 ms (10.3 to 16.3) | 14.0 ms (12.4 to 16.4) | 1.07× | no |
| Search on the surface | 2297 ms (2153 to 2455) | 2320 ms (2199 to 2386) | 1.01× | no |
| Search in caves | 5495 ms (5341 to 6208) | 5738 ms (5441 to 6095) | 1.04× | no |
| Short search | 1049 ms (1028 to 1256) | 1127 ms (1085 to 1203) | 1.07× | no |

On its other threads the fork throws away somewhat more memory than upstream, so the chart counts all of Baritone and not only the game's own thread.

### Trips in random worlds

24 worlds (seeds 14000001 to 14000024, one for each of 24 biomes), picked before the flights and never seen by either. Up to ten trips in each, with no monsters and the same diamond tools for both, and with default settings. Only trips that both could begin count: 229. A trip has trouble when the bot loses 6 health or more, dies, gets stuck, gives up, circles in the air for a minute, ends in the wrong place, takes too long or holds the game up for a second.

| Trips without trouble | This fork | Upstream |
|---|---|---|
| Walk to a place | 14 of 24 | 15 of 24 |
| Dig down | 22 of 24 | 21 of 24 |
| Dig back up | 22 of 24 | 20 of 24 |
| Mine | 23 of 23 | 23 of 23 |
| Chop wood | 22 of 22 | 22 of 22 |
| Build a small house | 22 of 22 | 16 of 22 |
| Farm | 24 of 24 | 24 of 24 |
| Fly in the overworld | 18 of 22 | 18 of 22 |
| Fly in the Nether | 22 of 24 | 22 of 24 |
| Walk in the Nether | 19 of 20 | 15 of 20 |
| **All** | **208 of 229** | **196 of 229** |

Only upstream had trouble on 17 trips, only the fork on 5. That's unlikely to be luck (sign test, p = 0.017). One bot of each died, on the same trip and in the same lava. Where both got through, they took about the same time. Most walks with trouble ran out of time.

### Nether routes

36 routes, twice each. They were used while the fork was made, so they favor it. The fork landed 72 of 72 and upstream 68 of 72: three flights were still going after five minutes, and one died. The fork flew 69 without losing any health, and upstream 64. The middle flight took 60 seconds in both.

### Other rounds

An earlier round that day, with the fork at `4fcb1e154` and other worlds, came out much the same: 197 against 185 of 213 trips, and 72 against 69 of 72 Nether flights. The very first round was thrown away, because the test typed commands in a way that froze upstream, which doesn't happen when a person types.
