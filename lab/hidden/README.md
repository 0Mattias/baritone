# Places

- cobble_highway, easy, A straight cobblestone road, 160 to 390 blocks long, with torches at its side.
- obsidian_highway, easy, A wide obsidian highway, 180 to 396 blocks long, with low rails and some holes blown into it.
- castle, easy, A big stone castle with a wall, four corner towers and a keep.
- modern_house, easy, A white modern house of concrete or quartz with big windows and a pool.
- pixel_art, easy, An upright picture of coloured blocks, up to about 40 blocks tall.
- flat_map_art, easy, A flat picture of wool, concrete or carpet, 40 to 64 blocks wide, made to be put on a map.
- mob_tower, easy, The classic dark box on a long shaft that drops monsters to their death.
- iron_farm, easy, A raised platform with villagers, water and lava that makes iron golems for iron.
- beacon_base, easy, A shining beacon on a pyramid of metal blocks.
- starter_house, easy, A wooden starter house with bed, chests and furnace, often with a little field.
- wheat_farm, easy, Fields of crops in strips with water between them, mostly fenced in.
- watch_tower, easy, A tall lookout tower with a ladder inside and a railing on top.
- griefed_base, easy, A base that was blown up: holes, half walls, craters and casts of lava and water.
- stone_bridge, easy, A stone or wooden bridge with railings over a dug stream.
- dirt_hut, fair, A first-night hut of dirt with a door hole, a crafting table and a torch.
- plank_shack, fair, A small shack of planks or logs with a flat roof that is sometimes unfinished.
- hill_hole, fair, A small room dug into a hillside, closed by a door with a torch beside it.
- nether_portal_lit, fair, A burning nether portal standing alone or on a small platform.
- ice_road, fair, A road of ice for boats, 150 to 340 blocks long.
- rail_line, fair, A single railway track on gravel, stone or planks, 150 to 360 blocks long.
- cane_farm, fair, Rows of sugar cane along straight water channels.
- pumpkin_farm, fair, Rows of pumpkins or melons with their stems and water.
- tree_farm, fair, Trees and saplings planted in a grid, with torches between them.
- animal_pen, fair, A fenced pen with a few farm animals and no crops.
- mine_entrance, fair, A stairway down into a mine with a wooden frame, torches and a sign.
- abandoned_base, fair, An old house with holes in its roof and walls, cobwebs, vines and a dried-up field.
- redstone_machine, fair, An open machine of pistons, observers, hoppers or furnaces.
- cobble_pillar, fair, One to three single-block pillars that a player climbed, 9 to 46 blocks tall.
- lone_bed, fair, A single bed left in the open.
- sign_post, fair, A sign with a few words, sometimes with a torch on a post or a chest.
- pets, fair, Tamed dogs, a cat or a horse that sit where their owner left them.
- dirt_road, hard, A winding path of trodden earth, gravel or coarse dirt that follows the ground for 150 to 380 blocks.
- village_house, hard, A house built by a player in the style of the game's own villages, standing alone.
- cleared_flat, hard, A rectangle of land that was levelled and never built on.
- dirt_pillar, hard, A single column of dirt, sand or gravel, 5 to 24 blocks tall.
- boat_on_shore, hard, An empty boat left at the edge of a small pond.
- crafting_leftover, hard, A lone crafting table, mostly with a furnace beside it.
- bunker_trapdoor, hard, An underground base 5 to 38 blocks down that shows only a wooden trapdoor.
- bunker_sealed, hard, An underground base 8 to 110 blocks down with nothing at all on the surface; nobody should notice it.
- buried_barrels, hard, One to four full chests or barrels in a pocket of earth 3 to 7 blocks down, with untouched ground above; nobody should notice it.
- shulker_hole, hard, A single full shulker box in a hole one to three blocks deep, sometimes covered again.
- ender_chest_hole, hard, An ender chest at the bottom of a hole one block wide.
- hand_tunnel, hard, A narrow stairway down to a long tunnel dug by hand, whose only sign above is a small hole.
- tree_base, hard, A thick tree with a ladder and chests inside its hollow trunk, among a few ordinary trees.
- boulder_stash, hard, A boulder of natural rock with chests in a hollow inside; nobody should notice it.
- chopped_trees, hard, A few trees whose lower trunks were cut out, so that their tops hang in the air.
- grave, hard, A tiny grave with a headstone, a flower and sometimes a sign.
- portal_broken, hard, An unlit portal frame of obsidian with several blocks missing.

## How the test goes

1. `pregen.py SEED X0 Z0 X1 Z1 DIR PORT` makes land that nobody was in. `plant.py DIR SEED HALF HOW_MANY TRUTH.json PORT` hides the places in it.
2. `LAB_CONTROL=.../baritone-control python3 lab/local.py fly --dir CHECKOUT "scouts | area --world DIR/world/world --seed SEED --lose 2"`.
3. `score.py TRUTH.json OUT/scouted/SERVER.finds.json HALF` says what was found, missed and wrongly told.

The places were made by somebody who never saw the finder, and the finder isn't changed after it has seen a world and before that world is scored.
