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

package baritone.pathing.path;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.VecUtils;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDescend;
import baritone.pathing.movement.movements.MovementTraverse;
import net.minecraft.core.BlockPos;
import baritone.api.utils.Pair;
import net.minecraft.world.level.block.Blocks;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ClosestPathPosTest {

    private static final BetterBlockPos START = new BetterBlockPos(4, 61, 5);

    // through every movement's own positions, as it was always done
    private static Pair<Double, BlockPos> theSlowWay(TestWorld world, List<IMovement> movements) {
        double best = -1;
        BlockPos bestPos = null;
        for (IMovement movement : movements) {
            for (BlockPos pos : ((Movement) movement).getValidPositions()) {
                double dist = VecUtils.entityDistanceToCenter(world.player(), pos);
                if (dist < best || best == -1) {
                    best = dist;
                    bestPos = pos;
                }
            }
        }
        return new Pair<>(best, bestPos);
    }

    @Test
    public void findsWhatTheSlowWayFinds() {
        TestWorld world = new TestWorld();
        world.standAt(4.5, 61, 5.5);
        Baritone baritone = TestBaritone.with(world);
        PathingBehavior pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        world.set(4, 60, 5, Blocks.OAK_STAIRS.defaultBlockState());
        world.set(6, 61, 5, Blocks.OAK_STAIRS.defaultBlockState());
        BetterBlockPos second = START.east();
        BetterBlockPos third = second.east().above();
        List<IMovement> movements = Arrays.asList(new MovementTraverse(baritone, START, second), new MovementAscend(baritone, second, third),
                new MovementAscend(baritone, third, third.east().above()), new MovementDescend(baritone, third.east().above(), third.east(2)));
        IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            if (method.getName().equals("movements")) {
                return movements;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        Random random = new Random(61);
        int stairs = 0;
        for (int i = 0; i < 300; i++) {
            PathExecutor executor = new PathExecutor(pathing, path);
            for (int tick = 0; tick < 12; tick++) {
                if (random.nextInt(4) == 0) { // the low half of the stair that the second step goes up on
                    world.standAt(6.1 + 0.3 * random.nextDouble(), 61.5, 5.5);
                    stairs++;
                } else if (random.nextInt(4) == 0) { // as near to one as to the other
                    world.standAt(4 + random.nextInt(5), 61, 5.5);
                } else {
                    world.standAt(2 + 8 * random.nextDouble(), 58 + 7 * random.nextDouble(), 4 + 3 * random.nextDouble());
                }
                Pair<Double, BlockPos> expected = theSlowWay(world, movements);
                Pair<Double, BlockPos> found = executor.closestPathPos();
                assertEquals(expected.first(), found.first());
                assertEquals(expected.second(), found.second());
            }
        }
        assertTrue(stairs > 100);
    }
}
