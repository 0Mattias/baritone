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

package baritone.pathing.movement;

import baritone.TestSettings;
import baritone.api.Settings;
import baritone.utils.BlockStateInterface;
import baritone.utils.ToolSet;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A search remembers what mining each place costs in tables that the search after it gets. These check that a search
 * answers what it would have with tables nobody had used, which is what every search had before.
 */
public class SearchTablesTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    private static BlockState[] blocks;
    private static ToolSet tools;

    @BeforeClass
    public static void setUp() {
        Settings settings = TestSettings.get();
        // air, things to mine, things that fall, fluids and things next to fluids, things that are never broken, and
        // things that can be walked through in some places and not in others
        Block[] kinds = {Blocks.AIR, Blocks.CAVE_AIR, Blocks.STONE, Blocks.DIRT, Blocks.DEEPSLATE, Blocks.OBSIDIAN,
                Blocks.BEDROCK, Blocks.SAND, Blocks.GRAVEL, Blocks.RED_SAND, Blocks.WATER, Blocks.LAVA, Blocks.ICE,
                Blocks.INFESTED_STONE, Blocks.SNOW, Blocks.WHITE_CARPET, Blocks.SHORT_GRASS, Blocks.TORCH, Blocks.COBWEB,
                Blocks.OAK_DOOR, Blocks.IRON_DOOR, Blocks.OAK_SLAB, Blocks.LADDER, Blocks.VINE, Blocks.OAK_LEAVES,
                Blocks.SCAFFOLDING, Blocks.KELP, Blocks.SEAGRASS};
        blocks = new BlockState[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            blocks[i] = kinds[i].defaultBlockState();
        }
        // a ToolSet looks through the player's hotbar, and there is no player. this one goes by how hard the block is,
        // and would ask the player about potions as it is made unless told not to
        boolean potions = settings.considerPotionEffects.value;
        settings.considerPotionEffects.value = false;
        try {
            tools = new ToolSet(null) {
                @Override
                public double getStrVsBlock(BlockState state) {
                    float hardness = state.getDestroySpeed(null, null);
                    return hardness < 0 ? 0 : 1 / (hardness * 30 + 1);
                }
            };
        } finally {
            settings.considerPotionEffects.value = potions;
        }
    }

    /**
     * A world with a block made up for every place.
     */
    private static class World extends BlockStateInterface {

        private final int seed;

        World(int seed) {
            super(new BetterWorldBorder(new WorldBorder()), MIN_Y, HEIGHT);
            this.seed = seed;
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            return blockAt(x, y + minY, z);
        }

        BlockState blockAt(int x, int y, int z) {
            long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ seed * 0xD6E8FEB86659FD93L;
            h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
            return blocks[(int) ((h >>> 33) % blocks.length)];
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return true;
        }

        @Override
        public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
            return true;
        }
    }

    /**
     * The same, except that at y 64 and z 0 every fourth block along x is the next of the given states.
     */
    private static final class Probes extends World {

        private final List<BlockState> states;

        Probes(int seed, List<BlockState> states) {
            super(seed);
            this.states = states;
        }

        @Override
        BlockState blockAt(int x, int y, int z) {
            if (y == 64 && z == 0 && x >= 0 && (x & 3) == 0 && x >> 2 < states.size()) {
                return states.get(x >> 2);
            }
            return super.blockAt(x, y, z);
        }
    }

    private static CalculationContext context(World world) {
        return new CalculationContext(null, true, null, null, world, tools, false, false, true, 0, 1.0f);
    }

    private static void assertSameCost(String what, double expected, double actual) {
        if (Double.doubleToRawLongBits(expected) != Double.doubleToRawLongBits(actual)) {
            fail(what + ": expected " + expected + " but got " + actual);
        }
    }

    /**
     * A search's worth of questions: places next to places it has been, and places further away. What mining each one
     * costs has to be what working it out in full says.
     */
    private static void ask(CalculationContext search, CalculationContext workedOut, Random random, int questions) {
        List<int[]> seen = new ArrayList<>();
        for (int i = 0; i < questions; i++) {
            int[] pos;
            if (i > 0 && random.nextInt(3) != 0) {
                int[] old = seen.get(random.nextInt(i));
                pos = new int[]{old[0] + random.nextInt(5) - 2, old[1] + random.nextInt(5) - 2, old[2] + random.nextInt(5) - 2};
            } else {
                pos = new int[]{random.nextInt(400) - 200, MIN_Y - 2 + random.nextInt(HEIGHT + 4), random.nextInt(400) - 200};
            }
            seen.add(pos);
            boolean includeFalling = random.nextBoolean();
            BlockState state = workedOut.get(pos[0], pos[1], pos[2]);
            assertSameCost("mining " + state + " at " + Arrays.toString(pos) + (includeFalling ? " and what falls" : ""),
                    MovementHelper.getMiningDurationTicks0(workedOut, pos[0], pos[1], pos[2], state, includeFalling),
                    MovementHelper.getMiningDurationTicks(search, pos[0], pos[1], pos[2], includeFalling));
        }
    }

    /**
     * Somewhere that {@link #ask} doesn't go whose entry in the tables is the entry of the key that says "empty".
     */
    private static int[] placeInTheEntryOfTheEmptyKey() {
        int entry = BlockStateInterface.columnSlot(-1L, CalculationContext.MINING_CACHE_BITS);
        int y = MIN_Y + 7; // the same height in its column of eight as the key -1
        for (int x = 10000; ; x++) {
            for (int z = 0; z < 64; z++) {
                long key = ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((y - MIN_Y) & 0xFFF);
                if (BlockStateInterface.columnSlot(key, CalculationContext.MINING_CACHE_BITS) == entry) {
                    return new int[]{x, y, z};
                }
            }
        }
    }

    @Test
    public void aSearchGetsTheTablesOfTheSearchBeforeWithNothingInThem() {
        CalculationContext first = context(new World(1));
        first.claimSearchCaches();
        ask(first, context(new World(1)), new Random(1), 50000);
        long[] keys = first.miningKeys;
        long[] keysFalling = first.miningKeysFalling;
        double[] vals = first.miningVals;
        double[] valsFalling = first.miningValsFalling;
        // and whatever it left in the entry of the key that says "empty"
        int empty = BlockStateInterface.columnSlot(-1L, CalculationContext.MINING_CACHE_BITS);
        vals[empty] = 5;
        valsFalling[empty] = 7;
        first.releaseSearchCaches();
        assertNull(first.miningOwner);
        assertNull(first.miningKeys);
        assertNull(first.miningKeysFalling);
        assertNull(first.miningVals);
        assertNull(first.miningValsFalling);

        CalculationContext second = context(new World(2));
        second.claimSearchCaches();
        // the same tables, so this search doesn't wait for new ones
        assertSame(keys, second.miningKeys);
        assertSame(keysFalling, second.miningKeysFalling);
        assertSame(vals, second.miningVals);
        assertSame(valsFalling, second.miningValsFalling);
        // with every key saying "empty", as in a new table
        for (int i = 0; i < keys.length; i++) {
            assertEquals(-1L, keys[i]);
            assertEquals(-1L, keysFalling[i]);
        }
        // and in the entry of that key, the 0 of a new table: the key is a place's too, and its answer comes from there
        assertEquals(0L, Double.doubleToRawLongBits(vals[empty]));
        assertEquals(0L, Double.doubleToRawLongBits(valsFalling[empty]));
        second.releaseSearchCaches();
    }

    @Test
    public void eachSearchAnswersForItsOwnWorld() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        int[] place = placeInTheEntryOfTheEmptyKey();
        // each search's world is different from the one before's, and each gets the tables the one before left
        for (int search = 0; search < 4; search++) {
            CalculationContext context = context(new World(search));
            context.claimSearchCaches();
            // x = z = -1 below the world has the key that says "empty", so asking about stone there gets what is in
            // the entry, as the key matches. with new tables that was a 0
            assertSameCost("the place with the empty key", 0, MovementHelper.getMiningDurationTicks(context, -1, MIN_Y - 1, -1, stone, false));
            assertSameCost("the place with the empty key", 0, MovementHelper.getMiningDurationTicks(context, -1, MIN_Y - 1, -1, stone, true));
            ask(context, context(new World(search)), new Random(search), 100000);
            // leave a cost in that entry for the next search to find, if it can
            assertTrue(MovementHelper.getMiningDurationTicks(context, place[0], place[1], place[2], stone, false) > 0);
            assertTrue(MovementHelper.getMiningDurationTicks(context, place[0], place[1], place[2], stone, true) > 0);
            context.releaseSearchCaches();
        }
    }

    @Test
    public void searchesAtTheSameTimeEachHaveTheirOwnTables() throws Exception {
        // two searches could only be handed the same tables if a search before them had left some, so one does, whatever
        // ran before this
        CalculationContext before = context(new World(6));
        before.claimSearchCaches();
        long[] left = before.miningKeys;
        before.releaseSearchCaches();
        CalculationContext first = context(new World(7));
        first.claimSearchCaches();
        assertSame(left, first.miningKeys);
        Object[] theirs = new Object[4];
        Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                CalculationContext second = context(new World(8));
                second.claimSearchCaches();
                theirs[0] = second.miningKeys;
                theirs[1] = second.miningKeysFalling;
                theirs[2] = second.miningVals;
                theirs[3] = second.miningValsFalling;
                ask(second, context(new World(8)), new Random(8), 20000);
                second.releaseSearchCaches();
            } catch (Throwable t) {
                failed[0] = t;
            }
        });
        other.start();
        other.join();
        if (failed[0] != null) {
            throw new AssertionError("the other search", failed[0]);
        }
        assertNotSame(first.miningKeys, theirs[0]);
        assertNotSame(first.miningKeysFalling, theirs[1]);
        assertNotSame(first.miningVals, theirs[2]);
        assertNotSame(first.miningValsFalling, theirs[3]);
        ask(first, context(new World(7)), new Random(7), 20000);
        first.releaseSearchCaches();
    }

    @Test
    public void onlyTheSearchUsesItsTables() throws Exception {
        CalculationContext context = context(new World(5));
        context.claimSearchCaches();
        ask(context, context(new World(5)), new Random(5), 20000);
        long[] keys = context.miningKeys.clone();
        long[] keysFalling = context.miningKeysFalling.clone();
        double[] vals = context.miningVals.clone();
        double[] valsFalling = context.miningValsFalling.clone();
        Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                // the main thread checks the costs of the path with the context of the search that is running. it
                // gets them worked out in full
                ask(context, context(new World(5)), new Random(6), 20000);
                // and can't take the tables, or give them back
                context.claimSearchCaches();
                context.releaseSearchCaches();
            } catch (Throwable t) {
                failed[0] = t;
            }
        });
        other.start();
        other.join();
        if (failed[0] != null) {
            throw new AssertionError("the other thread", failed[0]);
        }
        assertSame(Thread.currentThread(), context.miningOwner);
        assertTrue("nothing was written to the tables", Arrays.equals(keys, context.miningKeys));
        assertTrue(Arrays.equals(keysFalling, context.miningKeysFalling));
        assertTrue(Arrays.equals(vals, context.miningVals));
        assertTrue(Arrays.equals(valsFalling, context.miningValsFalling));
        // the search claiming them again changes nothing either
        context.claimSearchCaches();
        assertTrue("the tables weren't emptied", Arrays.equals(keys, context.miningKeys));
        assertTrue(Arrays.equals(keysFalling, context.miningKeysFalling));
        context.releaseSearchCaches();
        assertNull(context.miningOwner);
        assertNull(context.miningKeys);
    }

    @Test
    public void everyStateCostsWhatWorkingItOutInFullSays() {
        // the states that can always be walked through are answered before the tables are even looked at. so every
        // state there is, with different things around it, against the cost worked out in full
        List<BlockState> states = new ArrayList<>();
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            states.add(state);
        }
        int walkedThrough = 0;
        for (int seed = 0; seed < 3; seed++) {
            CalculationContext context = context(new Probes(seed, states));
            context.claimSearchCaches();
            CalculationContext workedOut = context(new Probes(seed, states));
            for (int i = 0; i < states.size(); i++) {
                BlockState state = states.get(i);
                for (boolean includeFalling : new boolean[]{false, true}) {
                    double cost = MovementHelper.getMiningDurationTicks0(workedOut, 4 * i, 64, 0, state, includeFalling);
                    assertSameCost("mining " + state + " in world " + seed + (includeFalling ? " and what falls" : ""),
                            cost, MovementHelper.getMiningDurationTicks(context, 4 * i, 64, 0, includeFalling));
                    walkedThrough += cost == 0 ? 1 : 0;
                }
            }
            context.releaseSearchCaches();
        }
        // and plenty of them were the ones answered first, or this shows nothing about them
        assertTrue(walkedThrough > 1000);
    }
}
