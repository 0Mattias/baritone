/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.process.swarm;

/**
 * What the world is made of where nobody has been and where nothing was built, see {@link SwarmSigns}. Found by counting the
 * blocks of worlds that nobody ever played in
 */
final class SwarmPlain {

    static final String NAMES = ""
            + "stone granite diorite andesite deepslate tuff calcite dripstone_block pointed_dripstone "
            + "bedrock dirt coarse_dirt podzol rooted_dirt mud grass_block mycelium gravel "
            + "sand red_sand sandstone red_sandstone clay snow snow_block powder_snow ice "
            + "packed_ice blue_ice water lava air cave_air void_air bubble_column coal_ore "
            + "iron_ore copper_ore gold_ore redstone_ore lapis_ore diamond_ore emerald_ore deepslate_coal_ore deepslate_iron_ore "
            + "deepslate_copper_ore deepslate_gold_ore deepslate_redstone_ore deepslate_lapis_ore deepslate_diamond_ore deepslate_emerald_ore raw_iron_block raw_copper_block infested_stone "
            + "infested_deepslate oak_log spruce_log birch_log jungle_log acacia_log dark_oak_log mangrove_log cherry_log "
            + "pale_oak_log oak_leaves spruce_leaves birch_leaves jungle_leaves acacia_leaves dark_oak_leaves mangrove_leaves cherry_leaves "
            + "pale_oak_leaves azalea_leaves flowering_azalea_leaves mangrove_roots muddy_mangrove_roots mangrove_propagule pale_moss_block pale_moss_carpet pale_hanging_moss "
            + "creaking_heart resin_clump short_grass tall_grass fern large_fern dead_bush seagrass tall_seagrass "
            + "kelp kelp_plant sugar_cane cactus bamboo bamboo_sapling vine lily_pad cocoa "
            + "sweet_berry_bush pumpkin melon brown_mushroom red_mushroom brown_mushroom_block red_mushroom_block mushroom_stem bee_nest "
            + "dandelion poppy blue_orchid allium azure_bluet red_tulip orange_tulip white_tulip pink_tulip "
            + "oxeye_daisy cornflower lily_of_the_valley sunflower lilac rose_bush peony pink_petals open_eyeblossom "
            + "closed_eyeblossom moss_block moss_carpet azalea flowering_azalea big_dripleaf big_dripleaf_stem small_dripleaf spore_blossom "
            + "cave_vines cave_vines_plant hanging_roots glow_lichen sculk sculk_vein sculk_catalyst sculk_sensor sculk_shrieker "
            + "smooth_basalt amethyst_block budding_amethyst small_amethyst_bud medium_amethyst_bud large_amethyst_bud amethyst_cluster tube_coral_block brain_coral_block "
            + "bubble_coral_block fire_coral_block horn_coral_block tube_coral brain_coral bubble_coral fire_coral horn_coral tube_coral_fan "
            + "brain_coral_fan bubble_coral_fan fire_coral_fan horn_coral_fan tube_coral_wall_fan brain_coral_wall_fan bubble_coral_wall_fan fire_coral_wall_fan horn_coral_wall_fan "
            + "sea_pickle terracotta white_terracotta orange_terracotta yellow_terracotta brown_terracotta red_terracotta light_gray_terracotta magma_block "
            + "netherrack soul_sand soul_soil basalt blackstone glowstone nether_quartz_ore nether_gold_ore "
            + "ancient_debris crimson_nylium warped_nylium crimson_stem warped_stem nether_wart_block warped_wart_block shroomlight crimson_fungus "
            + "warped_fungus crimson_roots warped_roots nether_sprouts weeping_vines weeping_vines_plant twisting_vines twisting_vines_plant fire "
            + "soul_fire end_stone chorus_plant chorus_flower "
            + "leaf_litter wildflowers bush firefly_bush short_dry_grass tall_dry_grass cactus_flower "; // since 1.21.5

    private SwarmPlain() {}
}
