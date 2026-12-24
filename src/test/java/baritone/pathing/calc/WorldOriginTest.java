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
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.PathCalculationResult;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.movements.MovementDiagonal;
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
 * A move that isn't possible says that it goes to 0 0 0. A path that really goes there still has to take one that is.
 */
public class WorldOriginTest {

    private boolean allowBreak;

    @Before
    public void noDigging() {
        allowBreak = TestSettings.get().allowBreak.value;
        TestSettings.get().allowBreak.value = false; // so there's no way down through the floor
    }

    @After
    public void restore() {
        TestSettings.get().allowBreak.value = allowBreak;
    }

    // a floor to walk on, with the feet at y 0
    private static IPath cross(BetterBlockPos from, BetterBlockPos to) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return (y + this.minY < 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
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
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
        AStarPathFinder finder = new AStarPathFinder(from, from.x, from.y, from.z, new GoalBlock(to), new Favoring((IPath) null, context), context);
        PathCalculationResult result = finder.calculate(5000, 5000);
        assertEquals("from " + from + " to " + to, PathCalculationResult.Type.SUCCESS_TO_GOAL, result.getType());
        return result.getPath().get();
    }

    @Test
    public void walksDiagonallyAcrossIt() {
        for (int x = -2; x <= 2; x += 4) {
            for (int z = -2; z <= 2; z += 4) {
                IPath path = cross(new BetterBlockPos(x, 0, z), new BetterBlockPos(-x, 0, -z));
                assertTrue(path.positions().contains(new BetterBlockPos(0, 0, 0)));
                for (IMovement movement : path.movements()) {
                    assertTrue(movement.getClass().getSimpleName() + " from " + movement.getSrc() + " to " + movement.getDest(), movement instanceof MovementDiagonal);
                }
            }
        }
    }
}
