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

import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.utils.BetterBlockPos;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Whether a path is still worth walking is asked of its goal, and whether it ends in there. So that has to be the goal
 * its end was looked for with.
 */
public class SplicedPathTest {

    // straight along the x axis
    private static IPath path(int from, int to, Goal goal) {
        List<BetterBlockPos> positions = new ArrayList<>();
        List<IMovement> movements = new ArrayList<>();
        for (int x = from; x <= to; x++) {
            positions.add(new BetterBlockPos(x, 64, 0));
        }
        for (int i = 1; i < positions.size(); i++) {
            BetterBlockPos src = positions.get(i - 1);
            BetterBlockPos dest = positions.get(i);
            movements.add((IMovement) Proxy.newProxyInstance(SplicedPathTest.class.getClassLoader(), new Class[]{IMovement.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getSrc":
                        return src;
                    case "getDest":
                        return dest;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            }));
        }
        return new IPath() {
            @Override
            public List<IMovement> movements() {
                return movements;
            }

            @Override
            public List<BetterBlockPos> positions() {
                return positions;
            }

            @Override
            public Goal getGoal() {
                return goal;
            }

            @Override
            public int getNumNodesConsidered() {
                return 1;
            }
        };
    }

    @Test
    public void hasTheGoalThatItsEndIsIn() {
        // following someone who has walked on since the first part was found, which got only half way there
        Goal then = new GoalXZ(20, 0);
        Goal now = new GoalXZ(25, 0);
        SplicedPath spliced = SplicedPath.trySplice(path(0, 10, then), path(10, 25, now), false).get();
        assertEquals(26, spliced.length());
        assertSame(now, spliced.getGoal());
        BetterBlockPos end = spliced.getDest();
        assertTrue("nobody would notice when that goal is gone", spliced.getGoal().isInGoal(end.x, end.y, end.z));
    }
}
