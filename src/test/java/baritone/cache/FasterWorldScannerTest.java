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

package baritone.cache;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.cache.ICachedWorld;
import baritone.api.cache.IWorldData;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The scan starts at the player's height, which can be above or below everything there is.
 */
public class FasterWorldScannerTest {

    @Test
    public void theScanStartsAtAnyHeight() throws Exception {
        TestSettings.get();
        BlockState air = Blocks.AIR.defaultBlockState();
        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(air, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
        }
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));

        Method scan = FasterWorldScanner.class.getDeclaredMethod("collectChunkSections", BlockOptionalMetaLookup.class, LevelChunk.class, long.class, long.class, int.class, int.class);
        scan.setAccessible(true);
        BlockOptionalMetaLookup lookup = new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE);
        for (int y : new int[]{64, 319, 320, 336, 352, 1000, -64, -65, -80, -81, -200}) {
            assertEquals("scanning from y " + y, Collections.emptyList(), scan.invoke(FasterWorldScanner.INSTANCE, lookup, chunk, 0L, 0L, (y + 64) >> 4, 64));
        }
    }

    /**
     * Never made with this constructor. Every chunk is loaded
     */
    private static final class Chunks extends ClientChunkCache {

        private Chunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
            TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(x, z));
            return chunk;
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(FasterWorldScannerTest.class.getClassLoader(), new Class[]{type}, handler));
    }

    /**
     * The packer leaves out the oldest ones when there are too many in its queue
     */
    @Test
    public void repackQueuesTheNearestChunksLast() {
        TestSettings.get();
        List<ChunkPos> queued = new ArrayList<>();
        ICachedWorld cachedWorld = proxy(ICachedWorld.class, (self, method, args) -> {
            assertEquals("queueForPacking", method.getName());
            queued.add(((LevelChunk) args[0]).getPos());
            return null;
        });
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(ClientLevel.class, world, "chunkSource", TestBaritone.allocate(Chunks.class));
        IPlayerContext ctx = TestBaritone.context((self, method, args) -> {
            switch (method.getName()) {
                case "world":
                    return world;
                case "worldData":
                    return proxy(IWorldData.class, (data, asked, none) -> cachedWorld);
                case "playerFeet":
                    return new BetterBlockPos(-100, 64, 1000);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        assertEquals(11 * 11, FasterWorldScanner.INSTANCE.repack(ctx, 5));
        assertEquals("some twice", 11 * 11, new HashSet<>(queued).size());
        int before = 5;
        for (ChunkPos pos : queued) {
            int distance = Math.max(Math.abs(pos.x() - (-100 >> 4)), Math.abs(pos.z() - (1000 >> 4)));
            assertTrue(pos + " comes after one that is nearer", distance <= before);
            before = distance;
        }
        assertEquals(0, before);
    }
}
