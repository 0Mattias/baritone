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

package baritone.api.utils;

import baritone.TestSettings;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * What blocks drop. It's loaded by whoever asks first, and everybody else waits for that, the game's thread too.
 */
public class BlockOptionalMetaTest {

    @Test
    public void loadingNeedsNothingOfTheGameThread() {
        TestSettings.get();
        // this game has no thread and nowhere to put work for one, so handing it some of the loading fails
        RegistryAccess registries = BlockOptionalMeta.ServerLevelStub.fastCreate().registryAccess();
        assertTrue(registries.lookupOrThrow(Registries.LOOT_TABLE).containsKey(Blocks.DIAMOND_ORE.getLootTable().get()));
    }

    // like the real ones, as far as it matters here
    private static List<Item> loot(BlockState state) {
        if (state.getBlock() == Blocks.WHEAT) {
            return state.getValue(CropBlock.AGE) == 7 ? List.of(Items.WHEAT, Items.WHEAT_SEEDS, Items.WHEAT_SEEDS) : List.of(Items.WHEAT_SEEDS);
        }
        if (state.getBlock() == Blocks.BEETROOTS) {
            return state.getValue(BeetrootBlock.AGE) == 3 ? List.of(Items.BEETROOT_SEEDS, Items.BEETROOT) : List.of(Items.BEETROOT_SEEDS);
        }
        if (state.getBlock() == Blocks.CARROTS) {
            return List.of(Items.CARROT);
        }
        if (state.getBlock() == Blocks.SWEET_BERRY_BUSH) {
            return state.getValue(SweetBerryBushBlock.AGE) > 1 ? List.of(Items.SWEET_BERRIES) : List.of();
        }
        if (state.getBlock() == Blocks.OAK_DOOR) {
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? List.of(Items.OAK_DOOR) : List.of();
        }
        throw new IllegalArgumentException(state.toString());
    }

    private static Set<Item> drops(String selector) {
        TestSettings.get();
        BlockOptionalMeta selected = new BlockOptionalMeta(selector);
        return new HashSet<>(BlockOptionalMeta.drops(selected.getBlock().defaultBlockState(), selected.getAllBlockStates(), BlockOptionalMetaTest::loot));
    }

    /**
     * What #mine picks up and counts. With seeds for ripe wheat it stopped at 64 of those, and left the wheat there. With
     * both it stopped at 64 of the two together
     */
    @Test
    public void theSelectedStatesSayWhatDrops() {
        assertEquals(Set.of(Items.WHEAT), drops("wheat[age=7]"));
        assertEquals(Set.of(Items.WHEAT_SEEDS), drops("wheat[age=3]"));
        assertEquals(Set.of(Items.BEETROOT), drops("beetroots[age=3]"));
        assertEquals("their seeds are what they're for", Set.of(Items.CARROT), drops("carrots[age=7]"));
        assertEquals("as ever", Set.of(Items.WHEAT_SEEDS), drops("wheat"));
        assertEquals(Set.of(Items.SWEET_BERRIES), drops("sweet_berry_bush"));
        assertEquals(Set.of(), drops("sweet_berry_bush[age=0]"));
        assertEquals("the other half drops it", Set.of(Items.OAK_DOOR), drops("oak_door[half=upper]"));
    }
}
