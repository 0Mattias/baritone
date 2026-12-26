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

package baritone.process;

import baritone.TestSettings;
import baritone.api.Settings;
import baritone.cache.CachedChunk;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.precompute.Ternary;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * There is a chest of copper in eight kinds. We go about them as about the wooden one: over them, not through them, and
 * open them when we're sent to one
 */
public class CopperChestsTest {

    @Test
    public void aChestIsAChest() {
        Settings settings = TestSettings.get();
        List<Block> chests = BuiltInRegistries.BLOCK.stream()
                .filter(block -> BuiltInRegistries.BLOCK.getKey(block).getPath().endsWith("chest"))
                .collect(Collectors.toList());
        assertEquals(chests.toString(), 11, chests.size());
        for (Block chest : chests) {
            assertEquals("walks on " + chest, Ternary.YES, MovementHelper.canWalkOnBlockState(chest.defaultBlockState()));
            assertTrue("opens " + chest, GetToBlockProcess.rightClickOnArrival(chest));
            assertTrue("remembers " + chest, CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(chest));
            assertEquals("would rather not break " + chest, chest != Blocks.ENDER_CHEST, settings.blocksToAvoidBreaking.defaultValue.contains(chest));
        }
    }
}
