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

package baritone.process.elytra;

import baritone.TestBaritone;
import baritone.utils.accessor.IPalettedContainer;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Chunks are read for the elytra on another thread than the one on which the game places blocks in them.
 */
public class ChunkChangesWhilePackingTest {

    /**
     * What is read of a section. In the game it's a mixin that gives the palette and the storage. Here the palette is
     * older than the storage: the game has placed a block of a kind that is new to the section in between
     */
    private static final class States extends PalettedContainer<BlockState> implements IPalettedContainer<BlockState> {

        private final BlockState[] known;
        private final BitStorage indices = new SimpleBitStorage(4, 4096);

        private States(BlockState... known) {
            super(Blocks.AIR.defaultBlockState(), Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
            this.known = known;
        }

        private void put(int x, int y, int z, int index) {
            indices.set(y << 8 | z << 4 | x, index);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Palette<BlockState> getPalette() {
            return (Palette<BlockState>) Proxy.newProxyInstance(ChunkChangesWhilePackingTest.class.getClassLoader(), new Class[]{Palette.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getSize":
                        return known.length;
                    case "valueFor":
                        return known[(Integer) args[0]];
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
        }

        @Override
        public BitStorage getStorage() {
            return indices;
        }
    }

    private static final class Section extends LevelChunkSection {

        private final boolean empty;

        private Section(States states, boolean empty) {
            super(states, null);
            this.empty = empty;
        }

        @Override
        public boolean hasOnlyAir() {
            return empty;
        }
    }

    private ElytraTestGame game;
    private NetherPathfinderContext terrain;

    @Before
    public void setUp() {
        game = new ElytraTestGame(Level.NETHER, BuiltinDimensionTypes.NETHER);
        terrain = new NetherPathfinderContext(1, null, game.world());
    }

    @After
    public void tearDown() {
        terrain.destroy();
        game.close();
    }

    // a chunk with this in its second section and air in the rest. it is at 2, 3 afterwards, if it got there
    private boolean packs(States states) throws Exception {
        LevelChunkSection[] sections = new LevelChunkSection[16];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = i == 1 ? new Section(states, false) : new Section(new States(Blocks.AIR.defaultBlockState()), true);
        }
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(2, 3));
        terrain.queueForPacking(chunk);
        for (long end = System.nanoTime() + 5_000_000_000L; !terrain.hasChunk(new ChunkPos(2, 3)) && System.nanoTime() < end; ) {
            Thread.sleep(1);
        }
        return terrain.hasChunk(new ChunkPos(2, 3));
    }

    private boolean solid(int x, int y, int z) {
        return terrain.getBoi().get0(32 + x, y, 48 + z);
    }

    @Test
    public void inASectionWithAir() throws Exception {
        States states = new States(Blocks.AIR.defaultBlockState(), Blocks.LAVA.defaultBlockState());
        states.put(5, 7, 5, 1);
        states.put(9, 9, 9, 2);
        assertTrue("the chunk is lost", packs(states));
        assertTrue(solid(5, 23, 5));
        assertTrue("what the lava is about to fall through", solid(5, 3, 5));
        assertTrue("the new block", solid(9, 25, 9));
        assertFalse(solid(9, 24, 9));
        assertFalse(solid(1, 20, 1));
    }

    @Test
    public void inASectionWithNoAir() throws Exception {
        States states = new States(Blocks.NETHERRACK.defaultBlockState(), Blocks.LAVA.defaultBlockState());
        states.put(5, 0, 5, 1);
        states.put(9, 0, 9, 2);
        assertTrue("the chunk is lost", packs(states));
        assertTrue(solid(1, 20, 1));
        assertTrue("what the lava is about to fall through", solid(5, 3, 5));
        assertFalse(solid(9, 3, 9));
    }
}
