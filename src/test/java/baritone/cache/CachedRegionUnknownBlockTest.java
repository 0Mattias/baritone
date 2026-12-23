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

import baritone.TestSettings;
import baritone.api.utils.BlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A region file can name blocks that this game doesn't have: from a mod that was removed, or from a newer version of
 * the game that uses the same folder. That is no reason to lose the other chunks of the region, which is what happens
 * if it doesn't load, as the next save replaces the file.
 */
public class CachedRegionUnknownBlockTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private DimensionType dimension;

    @Before
    public void setUp() {
        // loading and saving look at the setting for how long chunks are kept
        TestSettings.get();
        dimension = new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, MIN_Y, HEIGHT, HEIGHT, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0,
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
    }

    private static CachedChunk chunk(int x, Block top, Block tracked) {
        BitSet data = new BitSet(CachedChunk.size(HEIGHT));
        data.set(0, CachedChunk.getPositionIndex(0, 100, 0)); // solid up to there
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, top.defaultBlockState());
        Map<String, List<BlockPos>> special = new HashMap<>();
        special.put(BlockUtils.blockToString(tracked), Collections.singletonList(new BlockPos(5, 20, 5)));
        return new CachedChunk(x, 0, HEIGHT, data, overview, special, 1000 + x);
    }

    // the same file with one block name changed to another of the same length
    private void rename(String from, String to) throws IOException {
        Path file = folder.getRoot().toPath().resolve("r.0.0.bcr");
        String text;
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            in.transferTo(all);
            text = new String(all.toByteArray(), StandardCharsets.ISO_8859_1);
        }
        assertEquals(from.length(), to.length());
        assertTrue(text.contains(from));
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(file))) {
            out.write(text.replace(from, to).getBytes(StandardCharsets.ISO_8859_1));
        }
    }

    private CachedRegion load() {
        CachedRegion region = new CachedRegion(0, 0, dimension);
        region.load(folder.getRoot().toString());
        return region;
    }

    @Test
    public void theRestOfTheRegionIsKept() throws IOException {
        CachedRegion region = new CachedRegion(0, 0, dimension);
        region.updateCachedChunk(0, 0, chunk(0, Blocks.GRASS_BLOCK, Blocks.CHEST));
        region.updateCachedChunk(1, 0, chunk(1, Blocks.OAK_LEAVES, Blocks.CHEST));
        region.updateCachedChunk(2, 0, chunk(2, Blocks.SAND, Blocks.JUKEBOX));
        region.updateCachedChunk(3, 0, chunk(3, Blocks.SAND, Blocks.CHEST));
        region.save(folder.getRoot().toString());
        rename("oak_leaves", "new_leaves");
        rename("jukebox", "newtune");

        region = load();
        for (int x = 0; x < 4; x++) {
            assertTrue("chunk " + x, region.isCached(x << 4, 0));
        }
        assertEquals(Arrays.asList(new BlockPos(5, 20, 5), new BlockPos(16 + 5, 20, 5), new BlockPos(48 + 5, 20, 5)), region.getLocationsOf("chest"));
        assertTrue(region.getLocationsOf("newtune").isEmpty());
        assertSame(Blocks.GRASS_BLOCK, region.getBlock(0, 99 + MIN_Y, 0).getBlock());
        assertSame(Blocks.STONE, region.getBlock(16, 99 + MIN_Y, 0).getBlock());

        // and after the next chunk and save they are still there
        region.updateCachedChunk(4, 0, chunk(4, Blocks.SAND, Blocks.CHEST));
        region.save(folder.getRoot().toString());
        region = load();
        for (int x = 0; x < 5; x++) {
            assertTrue("chunk " + x, region.isCached(x << 4, 0));
        }
        // each with its own time, or the file wasn't read where it should have been
        for (int x = 4; x >= 0; x--) {
            assertEquals("chunk " + x, 1000 + x, region.mostRecentlyModified().cacheTimestamp);
            region.updateCachedChunk(x, 0, null);
        }
    }

    @Test
    public void aDamagedNameIsNotAnUnknownBlock() throws IOException {
        CachedRegion region = new CachedRegion(0, 0, dimension);
        region.updateCachedChunk(0, 0, chunk(0, Blocks.GRASS_BLOCK, Blocks.CHEST));
        region.save(folder.getRoot().toString());
        // everything in the file can be read, but it isn't what was saved: the checksum near its end doesn't fit
        Path file = folder.getRoot().toPath().resolve("r.0.0.bcr");
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 8] ^= 1;
        Files.write(file, bytes);
        assertFalse(load().isCached(0, 0));
    }

    @Test
    public void aFileThatWasCutOffIsStillRefused() throws IOException {
        CachedRegion region = new CachedRegion(0, 0, dimension);
        region.updateCachedChunk(0, 0, chunk(0, Blocks.GRASS_BLOCK, Blocks.CHEST));
        region.save(folder.getRoot().toString());
        Path file = folder.getRoot().toPath().resolve("r.0.0.bcr");
        Files.write(file, Arrays.copyOf(Files.readAllBytes(file), (int) Files.size(file) / 2));
        assertFalse(load().isCached(0, 0));
    }
}
