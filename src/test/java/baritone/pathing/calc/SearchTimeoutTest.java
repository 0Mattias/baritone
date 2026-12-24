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
import baritone.api.pathing.goals.GoalComposite;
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
import static org.junit.Assert.assertTrue;

/**
 * A search ends at the primary timeout if it has a path by then, and otherwise goes on up to the failure timeout.
 * <p>
 * The primary timeout is over right away here, and the other one is far off, so this doesn't depend on the computer.
 */
public class SearchTimeoutTest {

    private static final int FEET = 64;
    private static final int LONG = 200;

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

    /**
     * Three corridors in solid stone that start at 0 0: 6 blocks to the west, 5 blocks to the east with a step in the
     * middle, and a long one to the south
     */
    private static BlockState block(int x, int y, int z) {
        boolean corridor = z == 0 && x >= -6 && x <= 5 || x == 0 && z >= 0 && z <= LONG;
        int floor = x == 3 ? FEET : FEET - 1;
        return corridor && y > floor && y < FEET + 6 ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    private static PathCalculationResult search(Goal goal) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return block(x, y + this.minY, z);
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
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
        BetterBlockPos start = new BetterBlockPos(0, FEET, 0);
        return new AStarPathFinder(start, start.x, start.y, start.z, goal, new Favoring((IPath) null, context), context).calculate(0, 60_000);
    }

    @Test
    public void goesOnWithoutAPath() {
        // the first two are behind the ends of their corridors, there's no way to those. the end of the west corridor is
        // far enough to be a path. then the end of the east one turns out to be better, and that isn't
        Goal goal = new GoalComposite(new GoalBlock(-8, FEET, 0), new GoalBlock(6, FEET, 0), new GoalBlock(0, FEET, LONG));
        PathCalculationResult result = search(goal);
        assertEquals(PathCalculationResult.Type.SUCCESS_TO_GOAL, result.getType());
        assertEquals(new BetterBlockPos(0, FEET, LONG), result.getPath().get().getDest());
    }

    @Test
    public void stopsWithAPath() {
        PathCalculationResult result = search(new GoalBlock(0, FEET, LONG));
        assertEquals(PathCalculationResult.Type.SUCCESS_SEGMENT, result.getType());
        assertTrue(result.getPath().get().getDest().z < LONG);
    }
}
