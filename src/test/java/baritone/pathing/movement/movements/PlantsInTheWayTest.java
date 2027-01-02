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
import baritone.api.pathing.movement.ActionCosts;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Things that can be walked through, but are still in the way of a block or of a jump.
 */
public class PlantsInTheWayTest {

    private static final int FLOOR = 60;

    private boolean allowBreak;
    private boolean allowParkour;
    private List<Block> allowBreakAnyway;
    private List<Block> blocksToDisallowBreaking;

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        allowBreak = settings.allowBreak.value;
        allowParkour = settings.allowParkour.value;
        allowBreakAnyway = settings.allowBreakAnyway.value;
        blocksToDisallowBreaking = settings.blocksToDisallowBreaking.value;
    }

    @After
    public void restore() {
        Settings settings = TestSettings.get();
        settings.allowBreak.value = allowBreak;
        settings.allowParkour.value = allowParkour;
        settings.allowBreakAnyway.value = allowBreakAnyway;
        settings.blocksToDisallowBreaking.value = blocksToDisallowBreaking;
    }

    /**
     * Stone to stand on up to x = 0 and again from x = 4, and one column of blocks that stands or hangs on that height
     */
    private static CalculationContext context(Block block, int column) {
        return context(block, column, true);
    }

    private static CalculationContext context(Block block, int column, boolean mayPlace) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                boolean stone = y + minY <= FLOOR && (x <= 0 || x >= 4);
                boolean there = x == column && y + minY == FLOOR + 1;
                return (stone ? Blocks.STONE : there ? block : Blocks.AIR).defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        return new CalculationContext(null, true, null, null, bsi, null, true, false, true, 0, 0) {
            @Override
            public double costOfPlacingAt(int x, int y, int z, BlockState current) {
                return mayPlace || current.isAir() ? super.costOfPlacingAt(x, y, z, current) : ActionCosts.COST_INF;
            }
        };
    }

    private static boolean pillarsOutOf(Block block) {
        return MovementPillar.cost(context(block, 0), 0, FLOOR + 1, 0) < ActionCosts.COST_INF;
    }

    /**
     * With several bots no block may go where one of their steps is. Each that they pillared up on was one as soon as it was
     * there, so they stopped on top of it and looked for a way again
     */
    @Test
    public void goesOnUpFromTheBlockItHasJustPlaced() {
        assertTrue(MovementPillar.cost(context(Blocks.DIRT, 0, false), 0, FLOOR + 1, 0, true) < ActionCosts.COST_INF);
        assertFalse("but not through a torch", MovementPillar.cost(context(Blocks.TORCH, 0, false), 0, FLOOR + 1, 0, true) < ActionCosts.COST_INF);
    }

    /**
     * A search asks for it while the rock is still there that he has yet to dig out. With nothing to place he was sent up through
     * that for free, found out once he was in there, and dug up and down in the same rock for ever
     */
    @Test
    public void doesNotCountOnTheRockThatItDigsOut() {
        assertFalse(MovementPillar.cost(context(Blocks.STONE, 0, false), 0, FLOOR + 1, 0) < ActionCosts.COST_INF);
    }

    @Test
    public void whatHasToBeBrokenForAPillarMayHaveToStay() {
        Settings settings = TestSettings.get();
        settings.allowBreak.value = true;
        assertTrue(pillarsOutOf(Blocks.TORCH));
        assertTrue(pillarsOutOf(Blocks.POPPY));

        settings.blocksToDisallowBreaking.value = Collections.singletonList(Blocks.TORCH);
        assertFalse(pillarsOutOf(Blocks.TORCH));
        assertTrue(pillarsOutOf(Blocks.POPPY));
        settings.blocksToDisallowBreaking.value = blocksToDisallowBreaking;

        settings.allowBreak.value = false;
        settings.allowBreakAnyway.value = Collections.emptyList();
        assertFalse(pillarsOutOf(Blocks.TORCH));
        assertFalse(pillarsOutOf(Blocks.POPPY));
        // a block goes right into these
        assertTrue(pillarsOutOf(Blocks.AIR));
        assertTrue(pillarsOutOf(Blocks.SHORT_GRASS));

        settings.allowBreakAnyway.value = Arrays.asList(Blocks.POPPY);
        assertFalse(pillarsOutOf(Blocks.TORCH));
        assertTrue(pillarsOutOf(Blocks.POPPY));
    }

    // over a gap of three
    private static boolean jumpsThrough(Block block, int column) {
        MutableMoveResult result = new MutableMoveResult();
        MovementParkour.cost(context(block, column), 0, FLOOR + 1, 0, Direction.EAST, result);
        return result.cost < ActionCosts.COST_INF;
    }

    @Test
    public void everyVineStopsAJump() {
        TestSettings.get().allowParkour.value = true;
        for (int column = 1; column <= 4; column++) {
            assertTrue(jumpsThrough(Blocks.AIR, column));
            for (Block vine : new Block[]{Blocks.VINE, Blocks.WEEPING_VINES, Blocks.WEEPING_VINES_PLANT, Blocks.TWISTING_VINES,
                    Blocks.TWISTING_VINES_PLANT, Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT}) {
                assertFalse(vine + " at " + column, jumpsThrough(vine, column));
            }
        }
    }
}
