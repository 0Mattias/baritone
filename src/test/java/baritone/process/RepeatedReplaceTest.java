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
import baritone.api.schematic.FillSchematic;
import baritone.api.schematic.ISchematic;
import baritone.api.schematic.MaskSchematic;
import baritone.api.schematic.ReplaceSchematic;
import baritone.api.schematic.SubstituteSchematic;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * With buildRepeatSneaky off, #sel replace has to look for what it replaces again wherever buildRepeat moves it. The
 * builder always wraps what it's given at least once, and only tells the outermost that it was moved.
 */
public class RepeatedReplaceTest {

    @Before
    public void setUp() {
        TestSettings.get();
    }

    private static boolean replaces(ISchematic schematic, Block current) {
        return schematic.inSchematic(0, 0, 0, current.defaultBlockState());
    }

    private static void looksAgain(ISchematic schematic) {
        assertTrue(replaces(schematic, Blocks.STONE));
        assertTrue("remembers what was there, or it would never be done", replaces(schematic, Blocks.DIRT));
        schematic.reset();
        assertFalse("there never was stone at the new place", replaces(schematic, Blocks.DIRT));
    }

    private static ISchematic replaceStone() {
        return new ReplaceSchematic(new FillSchematic(1, 1, 1, Blocks.DIRT.defaultBlockState()), new BlockOptionalMetaLookup(new BlockOptionalMeta(Blocks.STONE)));
    }

    @Test
    public void looksAgainInsideAMask() {
        looksAgain(replaceStone());
        looksAgain(new MaskSchematic(replaceStone()) {
            @Override
            protected boolean partOfMask(int x, int y, int z, BlockState currentState) {
                return true;
            }
        });
    }

    @Test
    public void looksAgainInsideSubstitutes() {
        looksAgain(new SubstituteSchematic(replaceStone(), Collections.singletonMap(Blocks.DIRT, Arrays.asList(Blocks.COARSE_DIRT))));
    }
}
