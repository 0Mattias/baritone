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
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.PathCalculationResult;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.Favoring;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WorldBorderTest {

    private boolean allowBreak;

    @Before
    public void walkOnly() {
        allowBreak = TestSettings.get().allowBreak.value;
        TestSettings.get().allowBreak.value = false; // there is no hotbar to look for a tool in
    }

    @After
    public void restore() {
        TestSettings.get().allowBreak.value = allowBreak;
    }

    private static WorldBorder border(double centerX, double centerZ, double size) {
        WorldBorder border = new WorldBorder();
        border.setCenter(centerX, centerZ);
        border.setSize(size);
        return border;
    }

    // on flat ground, 40 blocks wide
    private static PathCalculationResult search(int fromX, int fromZ, int toX, int toZ) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(border(0, 0, 40)), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return (y + this.minY < 64 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return Math.abs(x) <= 64 && Math.abs(z) <= 64;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return isLoaded(blockX, blockZ);
            }
        };
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        }));
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
        BetterBlockPos start = new BetterBlockPos(fromX, 64, fromZ);
        return new AStarPathFinder(start, start.x, start.y, start.z, new GoalXZ(toX, toZ), new Favoring((IPath) null, context), context).calculate(5000, 5000);
    }

    /**
     * As after a border that shrinks has gone past us, and out there it hurts
     */
    @Test
    public void walksBackInFromOutside() {
        int[][] starts = {{20, 3}, {21, 3}, {30, 3}, {-21, 3}, {-31, 3}, {3, 30}, {3, -31}, {30, -31}, {-31, 30}};
        for (int[] start : starts) {
            assertEquals("from " + start[0] + " " + start[1], PathCalculationResult.Type.SUCCESS_TO_GOAL, search(start[0], start[1], 0, 0).getType());
        }
    }

    @Test
    public void neverWalksOut() {
        PathCalculationResult result = search(10, 3, 30, 3);
        assertEquals(PathCalculationResult.Type.SUCCESS_SEGMENT, result.getType());
        for (BetterBlockPos pos : result.getPath().get().positions()) {
            assertTrue(pos.toString(), pos.x < 20);
        }
    }

    @Test
    public void walksNoFurtherAwayOutside() {
        BetterWorldBorder border = new BetterWorldBorder(border(0, 0, 40));
        assertTrue(border.canMoveTo(25, 3, 24, 3));
        assertTrue("around something", border.canMoveTo(25, 3, 25, 4));
        assertFalse(border.canMoveTo(25, 3, 26, 3));
        assertFalse(border.canMoveTo(25, 3, 26, 4));
        assertTrue("along the outside", border.canMoveTo(20, 3, 20, 4));
        assertFalse(border.canMoveTo(20, 19, 20, 21));
        assertFalse(border.canMoveTo(19, 3, 20, 3));
        assertFalse(border.canMoveTo(-20, 3, -21, 3));
    }

    /**
     * Right at the corner the game lets nobody in past either side, and he stood there for ever
     */
    @Test
    public void comesInAroundTheCorner() {
        for (int[] start : new int[][]{{20, 20}, {-21, 20}, {21, -21}, {30, 25}, {-22, -23}}) {
            PathCalculationResult result = search(start[0], start[1], 0, 0);
            assertEquals("from " + start[0] + " " + start[1], PathCalculationResult.Type.SUCCESS_TO_GOAL, result.getType());
            BetterBlockPos last = null;
            for (BetterBlockPos pos : result.getPath().get().positions()) {
                int outX = Math.max(-20 - pos.x, pos.x - 19);
                int outZ = Math.max(-20 - pos.z, pos.z - 19);
                assertTrue("at " + pos, last == null || outX > 1 || outZ > 1 || outX <= 0 || outZ <= 0);
                if (last != null) {
                    int lastOutX = Math.max(-20 - last.x, last.x - 19);
                    int lastOutZ = Math.max(-20 - last.z, last.z - 19);
                    if (lastOutX > 0 && lastOutZ > 0) {
                        assertTrue(last + " to " + pos, (outX > 0 || Math.min(outZ, lastOutZ) > 1) && (outZ > 0 || Math.min(outX, lastOutX) > 1));
                    }
                }
                last = pos;
            }
        }
        BetterWorldBorder border = new BetterWorldBorder(border(0, 0, 40));
        assertFalse(border.canMoveTo(20, 20, 19, 19));
        assertFalse(border.canMoveTo(20, 20, 20, 19));
        assertTrue(border.canMoveTo(20, 20, 21, 20));
        assertFalse("back again", border.canMoveTo(21, 20, 20, 20));
        assertFalse("cuts the corner", border.canMoveTo(21, 20, 20, 19));
        assertTrue(border.canMoveTo(21, 20, 21, 19));
        assertTrue(border.canMoveTo(21, 19, 20, 19));
        assertTrue(border.canMoveTo(20, 19, 19, 19));
        assertTrue("it doesn't walk, it climbs", border.canMoveTo(20, 20, 20, 20));
    }

    /**
     * A border can go through the middle of a block. What stops the player is made of whole blocks around that, so a
     * block that is only partly inside can be walked on
     */
    @Test
    public void aBlockOnTheBorderIsInsideWhenTheGameLetsUsInThere() {
        for (double center : new double[]{0, 0.3, 0.5, -0.7}) {
            for (double size : new double[]{20, 21, 20.4}) {
                WorldBorder border = border(center, -center, size);
                for (int i = -14; i <= 14; i++) {
                    checkBlock(border, i, 0);
                    checkBlock(border, 0, i);
                }
            }
        }
    }

    private static void checkBlock(WorldBorder border, int x, int z) {
        boolean blocked = Shapes.joinIsNotEmpty(border.getCollisionShape(), Shapes.box(x, 64, z, x + 1, 65, z + 1), BooleanOp.AND);
        assertEquals(x + " " + z + " with " + border.getCenterX() + " " + border.getSize(), !blocked, new BetterWorldBorder(border).entirelyContains(x, z));
    }
}
