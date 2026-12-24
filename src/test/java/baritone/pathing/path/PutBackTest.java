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
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.movements.MovementTraverse;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertTrue;

/**
 * A server can put us back whenever we walk into somebody's region. The path starts over from there, but not forever.
 */
public class PutBackTest {

    private static final BetterBlockPos START = new BetterBlockPos(4, 61, 5);

    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.standAt(4.9, 61, 5.5);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
    }

    /**
     * Put back from the second step to the first
     */
    private PathExecutor putBack(int timesBefore, int ticksBefore) {
        List<IMovement> movements = Arrays.asList(new MovementTraverse(baritone, START, START.east()),
                new MovementTraverse(baritone, START.east(), START.east(2)), new MovementTraverse(baritone, START.east(2), START.east(3)));
        IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "movements":
                    return movements;
                case "length":
                    return movements.size() + 1;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        PathExecutor executor = new PathExecutor(pathing, path);
        TestBaritone.set(PathExecutor.class, executor, "pathPosition", 1);
        TestBaritone.set(PathExecutor.class, executor, "furthestPosition", 1);
        TestBaritone.set(PathExecutor.class, executor, "setbacksAtProgress", 0);
        TestBaritone.set(PathExecutor.class, executor, "timesPutBack", timesBefore);
        TestBaritone.set(PathExecutor.class, executor, "ticksSinceProgress", ticksBefore);
        return executor;
    }

    @Test
    public void thePathEndsWhenItNeverGetsAnyFurther() {
        PathExecutor executor = putBack(20, 200);
        executor.onTick();
        assertTrue(executor.failed());
        assertTrue(executor.wasPutBackForGood());
    }
}
