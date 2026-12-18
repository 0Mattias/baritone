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
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalTwoBlocks;
import baritone.api.pathing.goals.GoalXZ;
import baritone.process.MineProcess.GoalOres;
import baritone.process.MineProcess.GoalThreeBlocks;
import net.minecraft.core.BlockPos;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * GoalOres has to answer what a GoalComposite of the same goals answers.
 * <p>
 * The heuristics read costHeuristic, so these tests set it, and put it back when they are done.
 */
public class GoalOresTest {

    private static final int FAR_XZ = 1 << 29;
    private static final int FAR_Y = 1 << 20;

    // the three goals that MineProcess.coalesce makes
    private static Goal goal(int kind, int x, int y, int z) {
        switch (kind) {
            case 0:
                return new GoalBlock(x, y, z);
            case 1:
                return new GoalTwoBlocks(x, y, z);
            default:
                return new GoalThreeBlocks(new BlockPos(x, y, z));
        }
    }

    @Test
    public void isInGoalWhereOneOfItsGoalsIs() {
        Random random = new Random(64);
        for (int round = 0; round < 300; round++) {
            Goal[] goals = new Goal[1 + random.nextInt(round % 5 == 0 ? 64 : 6)];
            int ox = random.nextInt(2001) - 1000;
            int oy = random.nextInt(300) - 64;
            int oz = random.nextInt(2001) - 1000;
            for (int i = 0; i < goals.length; i++) {
                goals[i] = goal(random.nextInt(3), ox + random.nextInt(9) - 4, oy + random.nextInt(9) - 4, oz + random.nextInt(9) - 4);
            }
            GoalComposite plain = new GoalComposite(goals);
            GoalComposite ores = GoalOres.of(goals);
            assertSame(GoalOres.class, ores.getClass());
            // every block the goals are in, and all the blocks around those
            int in = 0;
            for (int x = ox - 6; x <= ox + 6; x++) {
                for (int y = oy - 8; y <= oy + 6; y++) {
                    for (int z = oz - 6; z <= oz + 6; z++) {
                        boolean expected = plain.isInGoal(x, y, z);
                        assertEquals(expected, ores.isInGoal(x, y, z));
                        in += expected ? 1 : 0;
                    }
                }
            }
            assertTrue(in >= 1 && in <= 3 * goals.length);
        }
    }

    @Test
    public void isInGoalIsTheSameAtTheEndsOfTheNumbers() {
        int[] ends = {Integer.MIN_VALUE, Integer.MIN_VALUE + 1, Integer.MIN_VALUE + 2, -1, 0, 1, Integer.MAX_VALUE - 2, Integer.MAX_VALUE - 1, Integer.MAX_VALUE};
        int[] heights = {-FAR_Y, -FAR_Y + 1, -1, 0, 1, 2, FAR_Y - 2, FAR_Y - 1};
        for (int kind = 0; kind < 3; kind++) {
            for (int goalY : heights) {
                Goal[] goals = {goal(kind, 5, goalY, -7)};
                GoalComposite plain = new GoalComposite(goals);
                GoalComposite ores = GoalOres.of(goals);
                assertSame(GoalOres.class, ores.getClass());
                for (int x : new int[]{5, 4, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                    for (int z : new int[]{-7, -6, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                        for (int y : ends) {
                            assertEquals(plain.isInGoal(x, y, z), ores.isInGoal(x, y, z));
                        }
                        for (int y = goalY - 4; y <= goalY + 2; y++) {
                            assertEquals(plain.isInGoal(x, y, z), ores.isInGoal(x, y, z));
                        }
                    }
                }
                // its own blocks, counted from the top one down
                for (int below = -1; below <= 3; below++) {
                    assertEquals(below >= 0 && below <= kind, ores.isInGoal(5, goalY - below, -7));
                }
            }
        }
    }

    @Test
    public void goalsItCannotAnswerForStayInAPlainComposite() {
        Goal known = new GoalBlock(1, 2, 3);
        assertSame(GoalOres.class, GoalOres.of(known, goal(1, 4, 5, 6), goal(2, 7, 8, 9)).getClass());
        assertSame(GoalOres.class, GoalOres.of().getClass());
        // a goal of another kind
        assertSame(GoalComposite.class, GoalOres.of(known, new GoalXZ(1, 2)).getClass());
        // a subclass can answer whatever it likes
        assertSame(GoalComposite.class, GoalOres.of(known, new GoalBlock(1, 2, 3) {}).getClass());
        assertSame(GoalComposite.class, GoalOres.of(new GoalTwoBlocks(1, 2, 3) {}, known).getClass());
        assertSame(GoalComposite.class, GoalOres.of(new GoalThreeBlocks(new BlockPos(1, 2, 3)) {}).getClass());
        // and so far out that the difference to another position might not fit in an int
        for (int kind = 0; kind < 3; kind++) {
            assertSame(GoalOres.class, GoalOres.of(known, goal(kind, FAR_XZ - 1, FAR_Y - 1, -FAR_XZ)).getClass());
            assertSame(GoalOres.class, GoalOres.of(known, goal(kind, -FAR_XZ, -FAR_Y, FAR_XZ - 1)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, FAR_XZ, 0, 0)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, -FAR_XZ - 1, 0, 0)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, 0, FAR_Y, 0)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, 0, -FAR_Y - 1, 0)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, 0, 0, FAR_XZ)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(known, goal(kind, 0, 0, -FAR_XZ - 1)).getClass());
            assertSame(GoalComposite.class, GoalOres.of(goal(kind, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE), known).getClass());
        }
    }

    @Test
    public void isACompositeOfTheGoalsItWasGiven() {
        Goal[] goals = {goal(0, 1, 2, 3), goal(1, 4, 5, 6), goal(2, 7, 8, 9)};
        GoalComposite ores = GoalOres.of(goals);
        assertSame(goals, ores.goals());
        GoalComposite same = GoalOres.of(goal(0, 1, 2, 3), goal(1, 4, 5, 6), goal(2, 7, 8, 9));
        assertTrue(ores.equals(same));
        assertTrue(ores.hashCode() == same.hashCode());
        assertFalse(ores.equals(GoalOres.of(goal(0, 1, 2, 3), goal(1, 4, 5, 6), goal(2, 7, 8, 10))));
        assertFalse(ores.equals(GoalOres.of(goal(0, 1, 2, 3), goal(1, 4, 5, 6), goal(1, 7, 8, 9))));
    }

    // the bits of what a goal's heuristic comes to, or what it throws
    private static String answer(Goal goal, int x, int y, int z) {
        try {
            return Long.toHexString(Double.doubleToLongBits(goal.heuristic(x, y, z)));
        } catch (RuntimeException e) {
            return e.getClass().getName();
        }
    }

    @Test
    public void theHeuristicIsTheCompositesWhateverTheSettingIs() {
        Settings.Setting<Double> setting = TestSettings.get().costHeuristic;
        // what #set or an addon can make it. the ones that the scan can't use are handed to the plain composite,
        // and so is a position so far out that its differences to the goals might not fit in an int
        Double[] costs = {3.563, 1.0, 0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, -1.0, 1e300, Double.MAX_VALUE,
                -Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN, null};
        int[] farXZ = {FAR_XZ - 1, FAR_XZ, -FAR_XZ, -FAR_XZ - 1, Integer.MAX_VALUE, Integer.MIN_VALUE};
        int[] farY = {FAR_Y - 1, FAR_Y, -FAR_Y, -FAR_Y - 1, Integer.MAX_VALUE, Integer.MIN_VALUE};
        Random random = new Random(17);
        try {
            for (int round = 0; round < 400; round++) {
                // and now and then no goals at all, which is what a mine has left once every ore it knew of is gone
                Goal[] goals = new Goal[round % 50 == 0 ? 0 : 1 + random.nextInt(round % 4 == 0 ? 64 : 8)];
                int ox = random.nextInt(2001) - 1000;
                int oy = random.nextInt(300) - 64;
                int oz = random.nextInt(2001) - 1000;
                for (int i = 0; i < goals.length; i++) {
                    goals[i] = goal(random.nextInt(3), ox + random.nextInt(41) - 20, oy + random.nextInt(21) - 10, oz + random.nextInt(41) - 20);
                }
                GoalComposite plain = new GoalComposite(goals);
                GoalComposite ores = GoalOres.of(goals);
                assertSame(GoalOres.class, ores.getClass());
                for (Double cost : costs) {
                    setting.value = cost;
                    for (int question = 0; question < 40; question++) {
                        int x = ox + random.nextInt(81) - 40;
                        int y = oy + random.nextInt(61) - 30;
                        int z = oz + random.nextInt(81) - 40;
                        switch (question % 8) {
                            case 5:
                                x = farXZ[random.nextInt(farXZ.length)];
                                break;
                            case 6:
                                z = farXZ[random.nextInt(farXZ.length)];
                                break;
                            case 7:
                                y = farY[random.nextInt(farY.length)];
                                break;
                            default:
                                break;
                        }
                        assertEquals("at " + x + " " + y + " " + z + " with a costHeuristic of " + cost + " and " + goals.length + " goals",
                                answer(plain, x, y, z), answer(ores, x, y, z));
                    }
                }
            }
        } finally {
            setting.reset();
        }
    }

    @Test
    public void theHeuristicIsThatOfTheNearestGoal() {
        Settings.Setting<Double> setting = TestSettings.get().costHeuristic;
        Random random = new Random(11);
        double[] costs = {3.563, 4.6, 0.5, 1, 2, 0, Double.MIN_VALUE, 1e-300, 1e300, Double.MAX_VALUE};
        int left = 0;
        try {
            for (int round = 0; round < 3000; round++) {
                int count = random.nextInt(round % 10 == 0 ? 200 : 65);
                int[] xs = new int[count];
                int[] zs = new int[count];
                Goal[] goals = new Goal[count];
                // ores in a vein, in a cave, across a whole area, and right out at the far end of where it skips goals
                int spread = round % 4 == 0 ? 3 : round % 4 == 1 ? 30 : round % 4 == 2 ? 300 : FAR_XZ - 1;
                int ox = spread == FAR_XZ - 1 ? 0 : random.nextInt(20001) - 10000;
                int oz = spread == FAR_XZ - 1 ? 0 : random.nextInt(20001) - 10000;
                int oy = random.nextInt(300) - 64;
                for (int i = 0; i < count; i++) {
                    xs[i] = ox + random.nextInt(2 * spread + 1) - spread;
                    zs[i] = oz + random.nextInt(2 * spread + 1) - spread;
                    // goals at the same place along x or z, or at the same distance, so some come to the same
                    if (i > 0 && random.nextInt(4) == 0) {
                        xs[i] = xs[i - 1];
                    }
                    if (i > 0 && random.nextInt(4) == 0) {
                        zs[i] = random.nextBoolean() ? zs[i - 1] : 2 * oz - zs[i - 1];
                    }
                    goals[i] = goal(random.nextInt(3), xs[i], oy + random.nextInt(21) - 10, zs[i]);
                }
                GoalComposite plain = new GoalComposite(goals);
                GoalOres ores = (GoalOres) GoalOres.of(goals);
                for (int question = 0; question < 50; question++) {
                    int near = question % 2 == 0 ? Math.min(spread, 40) : spread;
                    int x = ox + random.nextInt(2 * near + 1) - near;
                    int y = oy + random.nextInt(61) - 30;
                    int z = oz + random.nextInt(2 * near + 1) - near;
                    double cost = question % 3 == 0 ? costs[random.nextInt(costs.length)] : random.nextDouble() * 6;
                    // what the goals themselves say, through the composite
                    setting.value = cost;
                    double expected = plain.heuristic(x, y, z);
                    double nearest = ores.nearest(x, y, z, cost);
                    if (Double.doubleToLongBits(expected) != Double.doubleToLongBits(nearest)) {
                        fail("at " + x + " " + y + " " + z + " with a cost of " + cost + ": " + nearest + " where the nearest goal is " + expected);
                    }
                    if (count > 1 && cost > 0 && GoalOres.reach(expected, cost) < spread) {
                        left++;
                    }
                }
            }
        } finally {
            setting.reset();
        }
        // or the goals far enough away to leave out were never there
        assertTrue(left > 10000);
    }

    @Test
    public void aGoalBeyondTheReachCannotBeNearer() {
        // the heuristic of a goal is never less than costHeuristic for every block that it is away along x or along z
        // (see GoalXZ.calculate), so with one goal known to come to min, the ones this many blocks away can be left out
        Random random = new Random(7);
        int checked = 0;
        for (int i = 0; i < 2000000; i++) {
            // costs and distances of every size, but mostly the ones a search has
            double cost = i % 4 == 0 ? Math.exp(random.nextDouble() * 80 - 40) : i % 4 == 1 ? 3.563 : 0.5 + random.nextDouble() * 6;
            double min = i % 3 == 0 ? Math.exp(random.nextDouble() * 80 - 40) : random.nextDouble() * 400;
            if (i % 5 == 0) {
                // right on the line: a whole number of blocks
                min = random.nextInt(200) * cost;
            }
            int reach = GoalOres.reach(min, cost);
            assertTrue(reach >= 0);
            if (reach == Integer.MAX_VALUE) {
                // no position is this far from another, so nothing gets left out
                continue;
            }
            checked++;
            // a block past the reach is already at least min, and it only goes up from there
            assertTrue((reach + 1.0) * cost >= min);
            assertTrue((reach + 1.0 + random.nextInt(1000)) * cost >= min);
            // and the reach is as short as that allows: a goal at it could still be nearer (or a rounding error away from it)
            assertTrue(reach * cost <= Math.nextUp(min));
        }
        assertTrue(checked > 1500000);

        assertEquals(2, GoalOres.reach(7, 3.5));
        assertEquals(1, GoalOres.reach(6.99, 3.5));
        assertEquals(0, GoalOres.reach(3.49, 3.5));
        assertEquals(0, GoalOres.reach(0, 3.5));
        assertEquals(0, GoalOres.reach(1, Double.MAX_VALUE));
        // a free heuristic says nothing about how far away anything is
        assertEquals(Integer.MAX_VALUE, GoalOres.reach(5, 0));
        assertEquals(Integer.MAX_VALUE, GoalOres.reach(Double.MIN_VALUE, 0));
        // unless there is already a goal that costs nothing. nothing is less than that
        assertEquals(0, GoalOres.reach(0, 0));
        // further than there are blocks
        assertEquals(Integer.MAX_VALUE, GoalOres.reach(1e10, 1));
        assertEquals(Integer.MAX_VALUE, GoalOres.reach(Double.MAX_VALUE, 1));
        assertEquals(Integer.MAX_VALUE, GoalOres.reach(1, Double.MIN_VALUE));
    }
}
