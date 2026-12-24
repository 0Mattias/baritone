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
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.PathCalculationResult;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.movements.MovementParkour;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.Favoring;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * On top of the highest block that there can be, where the feet are one above the build limit.
 */
public class BuildLimitTest {

    private boolean allowBreak;
    private boolean allowParkour;
    private boolean allowJumpAtBuildLimit;

    @Before
    public void walkOnly() {
        Settings settings = TestSettings.get();
        allowBreak = settings.allowBreak.value;
        allowParkour = settings.allowParkour.value;
        allowJumpAtBuildLimit = settings.allowJumpAtBuildLimit.value;
        settings.allowBreak.value = false; // there is no hotbar to look for a tool in
    }

    @After
    public void restore() {
        Settings settings = TestSettings.get();
        settings.allowBreak.value = allowBreak;
        settings.allowParkour.value = allowParkour;
        settings.allowJumpAtBuildLimit.value = allowJumpAtBuildLimit;
    }

    /**
     * @param highest The y of the highest block at an x and z, everything below it is solid
     */
    private static CalculationContext context(int minY, int height, IntBinaryOperator highest) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState ground = Blocks.STONE.defaultBlockState();
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), minY, height) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return y + this.minY <= highest.applyAsInt(x, z) ? ground : air;
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return Math.abs(x) <= 32 && Math.abs(z) <= 32;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return isLoaded(blockX, blockZ);
            }
        };
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        }));
        return new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
    }

    private static void walks(CalculationContext context, BetterBlockPos from, BetterBlockPos to) {
        AStarPathFinder finder = new AStarPathFinder(from, from.x, from.y, from.z, new GoalBlock(to), new Favoring((IPath) null, context), context);
        PathCalculationResult result = finder.calculate(5000, 5000);
        assertEquals("from " + from + " to " + to, PathCalculationResult.Type.SUCCESS_TO_GOAL, result.getType());
        assertEquals(to, result.getPath().get().getDest());
    }

    @Test
    public void walksOnTopOfTheOverworld() {
        CalculationContext context = context(-64, 384, (x, z) -> 319);
        walks(context, new BetterBlockPos(0, 320, 0), new BetterBlockPos(8, 320, 3));
    }

    @Test
    public void walksOnTopOfTheEnd() {
        CalculationContext context = context(0, 256, (x, z) -> 255);
        walks(context, new BetterBlockPos(0, 256, 0), new BetterBlockPos(8, 256, 3));
    }

    @Test
    public void stepsUpOntoTheHighestBlockAndDown() {
        CalculationContext context = context(-64, 384, (x, z) -> x < 4 ? 318 : 319);
        walks(context, new BetterBlockPos(0, 319, 0), new BetterBlockPos(8, 320, 0));
        walks(context, new BetterBlockPos(8, 320, 0), new BetterBlockPos(0, 319, 0));
    }

    // over a gap one block wide
    private static boolean jumps(int feet) {
        CalculationContext context = context(-64, 384, (x, z) -> x == 1 ? 300 : feet - 1);
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        MovementParkour.cost(context, 0, feet, 0, Direction.EAST, result);
        return result.cost < ActionCosts.COST_INF;
    }

    @Test
    public void onlyJumpsOffTheHighestBlockWhenAllowed() {
        Settings settings = TestSettings.get();
        settings.allowParkour.value = true;
        settings.allowJumpAtBuildLimit.value = false;
        assertTrue(jumps(318));
        assertTrue("that isn't at the build limit yet", jumps(319));
        assertTrue("the setting is off", !jumps(320));
        settings.allowJumpAtBuildLimit.value = true;
        assertTrue(jumps(320));
    }
}
