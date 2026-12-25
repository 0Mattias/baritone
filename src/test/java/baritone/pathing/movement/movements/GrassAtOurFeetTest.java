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

package baritone.pathing.movement.movements;

import baritone.TestSettings;
import baritone.api.Settings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * To step up onto a block that isn't there yet we click right past our own feet, and grass is in the way there.
 */
public class GrassAtOurFeetTest {

    private final Settings settings = TestSettings.get();
    private boolean allowBreak;
    private List<Block> blocksToDisallowBreaking;

    @Before
    public void setUp() {
        allowBreak = settings.allowBreak.value;
        blocksToDisallowBreaking = settings.blocksToDisallowBreaking.value;
    }

    @After
    public void restore() {
        settings.allowBreak.value = allowBreak;
        settings.blocksToDisallowBreaking.value = blocksToDisallowBreaking;
    }

    private static boolean breaks(Block block) {
        return MovementAscend.isPlantInTheWay(block.defaultBlockState());
    }

    @Test
    public void onlyWhatGoesWithOneClickAndMayGo() {
        settings.allowBreak.value = true;
        assertTrue(breaks(Blocks.SHORT_GRASS));
        assertTrue(breaks(Blocks.POPPY));
        assertFalse("steps back then", breaks(Blocks.AIR));
        assertFalse(breaks(Blocks.WATER));
        assertFalse(breaks(Blocks.STONE_PRESSURE_PLATE));
        settings.blocksToDisallowBreaking.value = Collections.singletonList(Blocks.POPPY);
        assertFalse(breaks(Blocks.POPPY));
        settings.allowBreak.value = false;
        assertFalse(breaks(Blocks.SHORT_GRASS));
    }
}
