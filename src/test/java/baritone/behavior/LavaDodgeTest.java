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

package baritone.behavior;

import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Where to go when lava flows onto the block that we stand and think on.
 */
public class LavaDodgeTest {

    private static final int FEET = 64;
    private static final BetterBlockPos HERE = new BetterBlockPos(8, FEET, 8);

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.standAt(8.5, FEET, 8.5);
    }

    private void floor(int fromX, int toX, int fromZ, int toZ) {
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                world.set(x, FEET - 1, z, Blocks.NETHERRACK.defaultBlockState());
            }
        }
    }

    // so that it has no hole to flow into, and we have none to step over
    private void walls(int fromX, int toX) {
        for (int x = fromX; x <= toX; x++) {
            for (int z : new int[]{7, 9}) {
                world.set(x, FEET, z, Blocks.STONE.defaultBlockState());
                world.set(x, FEET + 1, z, Blocks.STONE.defaultBlockState());
            }
        }
    }

    // 0 is a source, 7 the thinnest. 8 falls
    private static BlockState lava(int level) {
        return Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, level);
    }

    private boolean comes() {
        return LavaDodge.lavaIsComing(world.world(), HERE);
    }

    private BetterBlockPos goesTo() {
        List<BetterBlockPos> way = LavaDodge.findWay(world, HERE);
        BetterBlockPos before = HERE;
        for (BetterBlockPos pos : way) {
            assertTrue("over the edge " + way, Math.abs(pos.y - before.y) <= 1 && Math.abs(pos.x - before.x) + Math.abs(pos.z - before.z) <= 1);
            before = pos;
        }
        return way.isEmpty() ? null : before;
    }

    @Test
    public void knowsWhenLavaComes() {
        floor(0, 15, 0, 15);
        assertFalse(comes());
        world.set(10, FEET, 8, lava(0));
        assertFalse("two away", comes());
        world.set(9, FEET, 8, lava(2));
        assertTrue(comes());
        world.set(9, FEET, 8, lava(6));
        assertFalse("too thin to go on", comes());
        world.set(9, FEET, 8, lava(8));
        assertTrue("falls down there", comes());
        world.set(9, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        assertFalse("falls on, past us", comes());
        world.set(9, FEET, 8, Blocks.AIR.defaultBlockState());
        assertFalse(comes());
        world.set(8, FEET + 2, 8, lava(8));
        assertTrue("from above", comes());
        world.set(8, FEET + 1, 8, Blocks.GLASS.defaultBlockState());
        assertFalse("through the glass", comes());
    }

    @Test
    public void goesAwayFromIt() {
        floor(0, 15, 0, 15);
        world.set(10, FEET, 8, lava(0));
        world.set(9, FEET, 8, lava(2));
        BetterBlockPos to = goesTo();
        assertTrue("goes to " + to, to.x < 8 && to.y == FEET);
        assertTrue(LavaDodge.isDry(world, to) && !LavaDodge.lavaIsComing(world.world(), to));
    }

    @Test
    public void goesWhereItDoesNotGetTo() {
        floor(0, 15, 0, 15);
        world.set(9, FEET, 8, lava(0));
        BetterBlockPos to = goesTo(); // four blocks far, that's 8 6 4 2
        assertTrue("goes to " + to, Math.abs(to.x - 9) + Math.abs(to.z - 8) == 4);
        // a wall right behind us with a way around it, past the lava. it's shorter to the end of the pocket
        for (int z = 5; z <= 11; z++) {
            world.set(6, FEET, z, Blocks.STONE.defaultBlockState());
            world.set(6, FEET + 1, z, Blocks.STONE.defaultBlockState());
        }
        to = goesTo();
        assertTrue("goes to " + to, to.x >= 7 && Math.abs(to.x - 9) + Math.abs(to.z - 8) == 4);
    }

    @Test
    public void toTheEndOfADeadEnd() {
        floor(0, 9, 8, 8);
        walls(0, 10);
        world.set(10, FEET, 8, Blocks.STONE.defaultBlockState());
        world.set(6, FEET, 8, Blocks.STONE.defaultBlockState());
        world.set(6, FEET + 1, 8, Blocks.STONE.defaultBlockState());
        world.set(6, FEET + 2, 8, Blocks.STONE.defaultBlockState());
        world.set(9, FEET, 8, lava(0));
        assertEquals("the last to get wet", new BetterBlockPos(7, FEET, 8), goesTo());
        world.set(7, FEET, 8, Blocks.STONE.defaultBlockState());
        world.set(7, FEET + 1, 8, Blocks.STONE.defaultBlockState());
        world.set(7, FEET + 2, 8, Blocks.STONE.defaultBlockState());
        assertEquals("nowhere to go", null, goesTo());
    }

    /**
     * Touching it burns us for fifteen seconds, so at the edge of our block the next one counts too
     */
    @Test
    public void looksAtTheBlockThatWeStickOutInto() {
        floor(0, 15, 0, 15);
        world.set(10, FEET, 8, lava(2));
        world.standAt(8.6, FEET, 8.5);
        assertEquals(null, LavaDodge.whereItComes(world));
        world.standAt(8.86, FEET, 8.5);
        assertEquals(new BetterBlockPos(9, FEET, 8), LavaDodge.whereItComes(world));
        world.set(10, FEET, 8, Blocks.AIR.defaultBlockState());
        world.set(12, FEET, 8, lava(0)); // two more until it's there, and it gets no further
        Long2IntOpenHashMap arrival = LavaDodge.spread(world.world(), HERE);
        assertEquals(null, LavaDodge.whereItGetsTo(world, arrival, 45));
        assertEquals(new BetterBlockPos(9, FEET, 8), LavaDodge.whereItGetsTo(world, arrival, 90));
        world.standAt(8.6, FEET, 8.5);
        assertEquals(null, LavaDodge.whereItGetsTo(world, arrival, 90));
    }

    @Test
    public void knowsWhetherItGetsToTheWayFirst() {
        floor(0, 15, 0, 15);
        world.set(12, FEET, 8, lava(0));
        List<BetterBlockPos> past = Arrays.asList(HERE, HERE.north(), HERE.north().east(), HERE.north().east(2)); // the last is three from it
        List<BetterBlockPos> away = Arrays.asList(HERE, HERE.west(), HERE.west(2));
        Long2IntOpenHashMap arrival = LavaDodge.spread(world.world(), HERE); // 30 for a block, and it gets three far
        assertFalse("we're there long before", LavaDodge.cutsOff(arrival, past, new double[]{0, 5, 10}));
        assertTrue(LavaDodge.cutsOff(arrival, past, new double[]{0, 5, 10, 15}));
        assertFalse(LavaDodge.cutsOff(arrival, away, new double[]{0, 60, 120}));
        assertFalse("settled", LavaDodge.cutsOff(arrival, Arrays.asList(HERE.north(4).east(4)), new double[]{0}));
        world.set(9, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        world.set(9, FEET + 1, 8, lava(8));
        assertTrue("falls right past us", LavaDodge.cutsOff(LavaDodge.spread(world.world(), HERE), away, new double[]{0, 60, 120}));
    }

    @Test
    public void ratherWaitsThanGoThroughIt() {
        floor(0, 15, 8, 8);
        walls(0, 15);
        world.set(6, FEET, 8, lava(0));
        world.set(9, FEET, 8, Blocks.STONE.defaultBlockState());
        world.set(9, FEET + 1, 8, Blocks.STONE.defaultBlockState());
        assertEquals(null, goesTo());
    }

    @Test
    public void getsOutOfIt() {
        floor(0, 15, 0, 15);
        for (int x = 7; x <= 12; x++) {
            for (int z = 7; z <= 9; z++) {
                world.set(x, FEET, z, lava(2));
            }
        }
        BetterBlockPos to = goesTo();
        assertTrue("goes to " + to, LavaDodge.isDry(world, to) && !LavaDodge.lavaIsComing(world.world(), to));
        assertTrue("goes to " + to, to.x < 7 || to.z < 7 || to.z > 9);
    }

    @Test
    public void neverGoesOverTheEdge() {
        floor(8, 15, 8, 8); // over a deep hole, and the lava comes along them. on our block it has the hole on every side
        walls(9, 15);
        world.set(10, FEET, 8, lava(0));
        world.set(9, FEET, 8, lava(2));
        assertTrue(comes());
        assertEquals(null, goesTo());
        world.set(8, FEET - 3, 7, Blocks.STONE.defaultBlockState()); // that's two down
        assertEquals(null, goesTo());
        world.set(8, FEET - 2, 9, Blocks.STONE.defaultBlockState());
        assertEquals(new BetterBlockPos(8, FEET - 1, 9), goesTo());
    }

    @Test
    public void stepsUpWhereThatIsSafe() {
        floor(8, 15, 8, 8);
        walls(9, 15);
        world.set(9, FEET, 8, lava(2));
        world.set(7, FEET, 8, Blocks.STONE.defaultBlockState());
        assertEquals(new BetterBlockPos(7, FEET + 1, 8), goesTo());
        world.set(8, FEET + 2, 8, Blocks.STONE.defaultBlockState());
        assertEquals("no room to jump", null, goesTo());
    }

    /**
     * It takes the shortest way down and leaves the other sides dry, for as long as the hole is there
     */
    @Test
    public void isNotAfraidOfLavaThatRunsIntoAHole() {
        floor(0, 15, 0, 15);
        world.set(9, FEET, 8, lava(0));
        world.set(11, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        assertFalse("two past it", comes());
        assertEquals("it stays where it is", Integer.MAX_VALUE, LavaDodge.spread(world.world(), HERE).get(HERE.asLong()));
        world.set(11, FEET - 1, 8, Blocks.NETHERRACK.defaultBlockState());
        assertTrue("it was closed", comes());
        world.set(13, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        assertTrue("too far, unless we're in the nether", comes());
        world.set(13, FEET - 1, 8, Blocks.NETHERRACK.defaultBlockState());
        world.set(7, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        assertTrue("past us", comes());
        world.set(10, FEET, 9, Blocks.STONE.defaultBlockState());
        world.set(10, FEET - 1, 8, Blocks.AIR.defaultBlockState());
        assertFalse("the nearer one", comes());
        world.set(10, FEET - 1, 8, lava(8));
        assertFalse("it's running already", comes());
        world.set(10, FEET, 8, Blocks.STONE.defaultBlockState());
        assertTrue("a wall before it", comes());
    }

    @Test
    public void staysWhereItIsWhenOnlyItsEdgeBurns() {
        floor(0, 15, 0, 15);
        assertEquals(HERE, goesTo());
    }

    @Test
    public void walksOnWhereThatLeadsAwayFromIt() {
        floor(0, 15, 0, 15);
        world.set(12, FEET, 8, lava(0));
        Long2IntOpenHashMap arrival = LavaDodge.spread(world.world(), HERE);
        List<BetterBlockPos> away = Arrays.asList(HERE, HERE.west(), HERE.west(2), HERE.west(3), HERE.west(4), HERE.west(5));
        assertFalse(LavaDodge.cutsOff(arrival, away, new double[]{0, 5, 10, 15, 20, 25}));
        List<BetterBlockPos> towards = Arrays.asList(HERE, HERE.east(), HERE.east(2), HERE.east(3));
        assertTrue(LavaDodge.cutsOff(arrival, towards, new double[]{0, 5, 10, 15}));
    }
}
