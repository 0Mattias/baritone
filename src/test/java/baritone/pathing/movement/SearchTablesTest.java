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
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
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

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A search remembers what mining each place costs in tables that keep a column of blocks together, and answers the
 * places that can always be walked through without them. These check that it answers what working it out in full says.
 */
public class SearchTablesTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    private static BlockState[] blocks;
    private static ToolSet tools;

    @BeforeClass
    public static void setUp() {
        Settings settings = TestSettings.get();
        // a CalculationContext keeps a water bucket, and an item gets its components from the data packs, which
        // aren't loaded here
        Holder.Reference<Item> bucket = Items.WATER_BUCKET.builtInRegistryHolder();
        if (!bucket.areComponentsBound()) {
            bucket.bindComponents(DataComponentMap.EMPTY);
        }
        // air, things to mine, things that fall, fluids and things next to fluids, things that are never broken, and
        // things that can be walked through in some places and not in others
        Block[] kinds = {Blocks.AIR, Blocks.CAVE_AIR, Blocks.STONE, Blocks.DIRT, Blocks.DEEPSLATE, Blocks.OBSIDIAN,
                Blocks.BEDROCK, Blocks.SAND, Blocks.GRAVEL, Blocks.RED_SAND, Blocks.WATER, Blocks.LAVA, Blocks.ICE,
                Blocks.INFESTED_STONE, Blocks.SNOW, Blocks.CARPET.white(), Blocks.SHORT_GRASS, Blocks.TORCH, Blocks.COBWEB,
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

    @Test
    public void eachSearchAnswersForItsOwnWorld() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        // each search's world is different from the one before's
        for (int search = 0; search < 4; search++) {
            CalculationContext context = context(new World(search));
            context.claimSearchCaches();
            // x = z = -1 below the world has the key that says "empty", so asking about stone there gets what is in
            // the entry, as the key matches. in a new table that is a 0, as it always was
            assertSameCost("the place with the empty key", 0, MovementHelper.getMiningDurationTicks(context, -1, MIN_Y - 1, -1, stone, false));
            assertSameCost("the place with the empty key", 0, MovementHelper.getMiningDurationTicks(context, -1, MIN_Y - 1, -1, stone, true));
            ask(context, context(new World(search)), new Random(search), 100000);
            context.releaseSearchCaches();
        }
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
