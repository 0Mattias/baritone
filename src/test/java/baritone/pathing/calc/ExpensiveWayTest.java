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

package baritone.pathing.calc;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.PathCalculationResult;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.Favoring;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A way that costs more than ten times what it gets him closer, like digging up through deepslate, is still a way.
 */
public class ExpensiveWayTest {

    private static final int FEET = 64;

    private boolean allowBreak;
    private double jumpPenalty;

    @Before
    public void stairsAreExpensive() {
        allowBreak = TestSettings.get().allowBreak.value;
        jumpPenalty = TestSettings.get().jumpPenalty.value;
        TestSettings.get().allowBreak.value = false; // there is no hotbar to look for a tool in
        TestSettings.get().jumpPenalty.value = 120D; // a step costs as much as digging one up through deepslate
    }

    @After
    public void restore() {
        TestSettings.get().allowBreak.value = allowBreak;
        TestSettings.get().jumpPenalty.value = jumpPenalty;
    }

    /**
     * Stairs up to the south in solid stone, that end after so many steps. The goal is further up
     */
    private static PathCalculationResult search(int steps) {
        return search(steps, false);
    }

    private static PathCalculationResult search(int steps, boolean isOneOfSeveral) {
        return search(steps, isOneOfSeveral, 0);
    }

    /**
     * With a distance that is open land instead, as far as it goes at most, and the goal is up in the air
     */
    private static PathCalculationResult search(int steps, boolean isOneOfSeveral, int far) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                y += this.minY;
                if (far > 0) {
                    return y >= FEET ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState();
                }
                boolean stairs = x == 0 && z >= 0 && z <= steps && y >= FEET + z && y < FEET + z + 4;
                return stairs ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState();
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
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        }));
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {
            @Override
            public boolean isOneOfSeveral() {
                return isOneOfSeveral;
            }

            @Override
            public boolean isTooFarOff(int x, int y, int z) {
                return far > 0 && Math.max(Math.abs(x), Math.abs(z)) > far;
            }
        };
        BetterBlockPos start = new BetterBlockPos(0, FEET, 0);
        Goal goal = far > 0 ? new GoalBlock(0, FEET + 30, 10) : new GoalBlock(0, FEET + 100, 100);
        return new AStarPathFinder(start, start.x, start.y, start.z, goal, new Favoring((IPath) null, context), context).calculate(far > 0 ? 1_000 : 5_000, far > 0 ? 1_000 : 5_000);
    }

    @Test
    public void takesIt() {
        PathCalculationResult result = search(40);
        assertEquals(PathCalculationResult.Type.SUCCESS_SEGMENT, result.getType());
        BetterBlockPos dest = result.getPath().get().getDest(); // the last steps can lead away from the end again
        assertTrue(dest.toString(), dest.z > 30);
    }

    @Test
    public void saysNoWhereThereIsNone() {
        assertFalse(search(2).getPath().isPresent());
    }

    /**
     * From a keep's roof one of several jumped onto a step that hung outside, because that was nearer, and had no way on or back from there
     */
    @Test
    public void oneOfSeveralStaysWhereItIsWhenThereIsNoWay() {
        PathCalculationResult result = search(40, true);
        assertEquals(PathCalculationResult.Type.FAILURE, result.getType());
        assertFalse(result.getPath().isPresent());
    }

    /**
     * With the land all around open it looked until its time was up, and then went to where it was nearest all the same
     */
    @Test
    public void looksNoFurtherThanItsWorkIs() {
        for (final int far : new int[]{12, Integer.MAX_VALUE}) {
            PathCalculationResult result = search(40, true, far);
            assertEquals("" + far, far == 12 ? PathCalculationResult.Type.FAILURE : PathCalculationResult.Type.SUCCESS_SEGMENT, result.getType());
        }
    }
}
