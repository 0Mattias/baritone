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

package baritone.utils;

import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class BlockStateInterfaceTest {

    private static BlockState[] states;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Block[] blocks = {Blocks.STONE, Blocks.DIRT, Blocks.SAND, Blocks.GRAVEL, Blocks.OAK_LOG, Blocks.WATER, Blocks.LAVA, Blocks.COAL_ORE, Blocks.GLASS, Blocks.AIR, Blocks.CAVE_AIR};
        states = new BlockState[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            states[i] = blocks[i].defaultBlockState();
        }
    }

    /**
     * A world with a block made up for every position, that counts how often it is asked for one.
     */
    private static final class World extends BlockStateInterface {

        private final int seed;
        private int asked;

        private World(int minY, int height) {
            this(minY, height, 0);
        }

        private World(int minY, int height, int seed) {
            super(new BetterWorldBorder(new WorldBorder()), minY, height);
            this.seed = seed;
        }

        @Override
        protected BlockState getUncached(int x, int y, int z) {
            asked++;
            return blockAt(x, y + minY, z, seed);
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return true;
        }

        @Override
        public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
            return true;
        }

        private static BlockState blockAt(int x, int y, int z) {
            return blockAt(x, y, z, 0);
        }

        private static BlockState blockAt(int x, int y, int z, int seed) {
            long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ seed * 0xD6E8FEB86659FD93L;
            h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
            return states[(int) ((h >>> 33) % states.length)];
        }
    }

    @Test
    public void aSearchReadsWhatTheWorldHas() {
        Random random = new Random(5);
        // the overworld, the nether, and the tallest and lowest world there can be
        int[][] worlds = {{-64, 384}, {0, 256}, {-2032, 4064}};
        // places a search could be: around the origin, across it, and out at the world border in every direction
        int[] far = {0, -1, 17, -300, 1 << 20, -(1 << 20) - 1, 29999900, -29999900};
        for (int[] bounds : worlds) {
            int minY = bounds[0];
            int height = bounds[1];
            World world = new World(minY, height);
            world.claimCache();
            int[][] seen = new int[150000][];
            for (int i = 0; i < seen.length; i++) {
                int[] pos;
                if (i > 0 && random.nextInt(3) != 0) {
                    // somewhere it has been before, or next to there: what a search mostly does
                    int[] old = seen[random.nextInt(i)];
                    pos = new int[]{old[0] + random.nextInt(5) - 2, old[1] + random.nextInt(9) - 4, old[2] + random.nextInt(5) - 2};
                } else {
                    pos = new int[]{far[random.nextInt(far.length)] + random.nextInt(64), minY - 8 + random.nextInt(height + 16), far[random.nextInt(far.length)] + random.nextInt(64)};
                }
                seen[i] = pos;
                BlockState expected = pos[1] < minY || pos[1] >= minY + height ? Blocks.AIR.defaultBlockState() : World.blockAt(pos[0], pos[1], pos[2]);
                assertSame("the block at " + pos[0] + " " + pos[1] + " " + pos[2], expected, world.get0(pos[0], pos[1], pos[2]));
            }
            // again, now that most of them have been pushed out of the cache by something else
            for (int i = seen.length - 1; i >= 0; i -= 7) {
                int[] pos = seen[i];
                BlockState expected = pos[1] < minY || pos[1] >= minY + height ? Blocks.AIR.defaultBlockState() : World.blockAt(pos[0], pos[1], pos[2]);
                assertSame("the block at " + pos[0] + " " + pos[1] + " " + pos[2], expected, world.get0(pos[0], pos[1], pos[2]));
            }
            world.releaseCache();
        }
    }

    @Test
    public void aSearchDoesNotSeeTheBlocksOfTheOneBefore() {
        // searches hand their tables on to the next one. what was in them must not come along
        int different = 0;
        for (int search = 0; search < 6; search++) {
            World world = new World(-64, 384, search);
            world.claimCache();
            int blocks = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (int x = -20; x < 20; x++) {
                    for (int z = 40; z < 60; z++) {
                        for (int y = 56; y < 72; y++) {
                            blocks += pass == 0 ? 1 : 0;
                            assertSame(World.blockAt(x, y, z, search), world.get0(x, y, z));
                            different += World.blockAt(x, y, z, search) != World.blockAt(x, y, z, search + 1) ? 1 : 0;
                        }
                    }
                }
            }
            // this search's own world was asked about every block, none was answered from what an earlier search had read
            assertTrue(world.asked >= blocks);
            world.releaseCache();
        }
        // and the worlds really did differ, or this shows nothing
        assertTrue(different > 100000);
    }

    @Test
    public void aSearchInAWorld4096HighReadsTheBlockWithTheEmptyKeyAsWithNewTables() {
        // x = z = -1 at shifted y 4095 packs to -1, the key that says an entry is empty. no world is that high, but the
        // cache would take one, and then the block there is read from its entry for as long as the entry is empty
        int minY = -2048;
        int top = minY + 4095;
        assertEquals(-1L, key(-1, 4095, -1));
        int entry = BlockStateInterface.columnSlot(-1L, 16);
        // a place whose block goes in that same entry
        int[] other = null;
        for (int x = 0; other == null; x++) {
            for (int z = 0; z < 64 && other == null; z++) {
                if (BlockStateInterface.columnSlot(key(x, 7, z), 16) == entry) {
                    other = new int[]{x, minY + 7, z};
                }
            }
        }

        // what that read gets with new tables. the first search takes what an earlier one left, so the second gets new ones
        World holder = new World(minY, 4096, 1);
        holder.claimCache();
        World fresh = new World(minY, 4096, 2);
        fresh.claimCache();
        BlockState withNewTables = fresh.get0(-1, top, -1);
        fresh.releaseCache();
        holder.releaseCache();

        // a search that reads the other place, so its block is what it leaves in the entry
        World first = new World(minY, 4096, 3);
        first.claimCache();
        assertSame(World.blockAt(other[0], other[1], other[2], 3), first.get0(other[0], other[1], other[2]));
        first.releaseCache();
        // the next search gets those tables, and reads what it would have read with new ones (nothing, not the block)
        World second = new World(minY, 4096, 4);
        second.claimCache();
        assertSame(withNewTables, second.get0(-1, top, -1));
        second.releaseCache();
    }

    @Test
    public void searchesAtTheSameTimeEachHaveTheirOwnTables() throws Exception {
        // two searches could only be handed the same tables if a search before them had left some, so one does, whatever
        // ran before this. the first search below takes them
        World before = new World(-64, 384, 0);
        before.claimCache();
        before.releaseCache();
        World first = new World(-64, 384, 1);
        World second = new World(-64, 384, 2);
        first.claimCache();
        Thread other = new Thread(() -> {
            second.claimCache();
            for (int i = 0; i < 2000; i++) {
                second.get0(i % 50, 64 + i % 7, i / 50);
            }
        });
        other.start();
        other.join();
        // the second search is still holding its tables. the first one's reads are its own
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 2000; i++) {
                assertSame(World.blockAt(i % 50, 64 + i % 7, i / 50, 1), first.get0(i % 50, 64 + i % 7, i / 50));
            }
        }
        assertTrue(first.asked >= 2000);
        assertEquals(2000, second.asked);
        first.releaseCache();
    }

    @Test
    public void anotherThreadLeavesTheCacheOfASearchAlone() throws Exception {
        // PathExecutor checks costs on the main thread with the context of the search that is planning the next segment.
        // two threads writing one open addressed table can leave the key of one block with the state of another
        World world = new World(-64, 384, 1);
        world.claimCache();
        for (int y = 64; y < 72; y++) {
            assertSame(World.blockAt(-1000, y, 2000, 1), world.get0(-1000, y, 2000));
        }
        assertEquals(8, world.asked);
        Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                // the blocks the search has read, and a column it hasn't
                for (int y = 64; y < 72; y++) {
                    assertSame(World.blockAt(-1000, y, 2000, 1), world.get0(-1000, y, 2000));
                    assertSame(World.blockAt(500, y, -500, 1), world.get0(500, y, -500));
                }
                // and it can't take the cache, or give it back
                world.claimCache();
                world.releaseCache();
            } catch (Throwable t) {
                failed[0] = t;
            }
        });
        other.start();
        other.join();
        if (failed[0] != null) {
            throw new AssertionError("the other thread", failed[0]);
        }
        // every one of its reads went to the world, none came out of the search's cache
        assertEquals(24, world.asked);
        // it put nothing in there, as the column it read is still new to the search, and the search still has its cache
        for (int y = 64; y < 72; y++) {
            assertSame(World.blockAt(500, y, -500, 1), world.get0(500, y, -500));
            assertSame(World.blockAt(-1000, y, 2000, 1), world.get0(-1000, y, 2000));
        }
        assertEquals(32, world.asked);
        world.releaseCache();
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | y;
    }

    @Test
    public void blocksOnTopOfEachOtherAreNextToEachOtherInTheTable() {
        Random random = new Random(7);
        for (int bits : new int[]{16, 12, 20}) {
            for (int i = 0; i < 100000; i++) {
                int x = random.nextInt(60000000) - 30000000;
                int z = random.nextInt(60000000) - 30000000;
                int y = random.nextInt(4064) & ~7;
                int first = BlockStateInterface.columnSlot(key(x, y, z), bits);
                assertTrue("in the table", first >= 0 && first < 1 << bits);
                assertEquals("the bottom of a column of eight starts a run of eight", 0, first & 7);
                for (int up = 1; up < 8; up++) {
                    assertEquals(first + up, BlockStateInterface.columnSlot(key(x, y + up, z), bits));
                }
            }
        }
    }

    @Test
    public void columnsAreSpreadOverTheTable() {
        // the columns a search would touch around a few places: next to each other, 64 by 64 of them and two high
        for (int[] around : new int[][]{{0, 0, 60}, {-3000, 12345, 0}, {29999000, -29999000, 300}}) {
            Set<Integer> runs = new HashSet<>();
            for (int x = -32; x < 32; x++) {
                for (int z = -32; z < 32; z++) {
                    for (int y = 0; y < 16; y += 8) {
                        runs.add(BlockStateInterface.columnSlot(key(around[0] + x, around[2] + y, around[1] + z), 16) >> 3);
                    }
                }
            }
            // 8192 columns thrown at 8192 runs at random would land on about 5200 different ones
            assertTrue("8192 columns landed on only " + runs.size() + " runs of the table", runs.size() > 4500);
        }
    }

    @Test
    public void aSearchAsksTheWorldOncePerBlock() {
        World world = new World(-64, 384);
        // nobody has asked for a cache: every read goes to the world
        world.get0(10, 70, -20);
        world.get0(10, 70, -20);
        assertEquals(2, world.asked);

        world.claimCache();
        world.asked = 0;
        // the blocks around a place to stand, read the way the movements read them: over and over
        int blocks = 0;
        for (int pass = 0; pass < 4; pass++) {
            for (int y = 60; y < 68; y++) {
                blocks += pass == 0 ? 1 : 0;
                assertSame(World.blockAt(-1000, y, 2000), world.get0(-1000, y, 2000));
            }
        }
        assertEquals(blocks, world.asked);
        // outside the world there is nothing to ask about
        assertSame(Blocks.AIR.defaultBlockState(), world.get0(0, -65, 0));
        assertSame(Blocks.AIR.defaultBlockState(), world.get0(0, 320, 0));
        assertEquals(blocks, world.asked);

        world.releaseCache();
        world.get0(-1000, 60, 2000);
        assertEquals(blocks + 1, world.asked);
    }
}
