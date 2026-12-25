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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * What couldn't be saved is kept to try again, but a disk can be full for good.
 */
public class CachedWorldFullDiskTest {

    private static final int REGIONS = 40;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void onlyTheNearestStayInMemory() throws IOException {
        TestSettings.get();
        Path cache = folder.getRoot().toPath().resolve("cache");
        Files.write(cache, new byte[1]); // there can't be a folder of that name, so nothing can be saved
        CachedWorld world = new CachedWorld(cache, WorldProviderTest.dimension(), Level.OVERWORLD);
        try {
            BlockState[] overview = new BlockState[256];
            Arrays.fill(overview, Blocks.STONE.defaultBlockState());
            long time = System.currentTimeMillis();
            for (int region = 0; region < REGIONS; region++) { // travelling along x
                world.tryLoadFromDisk(region, 0);
                world.getRegion(region, 0).updateCachedChunk(0, 0, new CachedChunk(region * 32, 0, 384, new BitSet(), overview, new HashMap<>(), time + region));
                world.save();
            }
            int left = 0;
            for (int region = 0; region < REGIONS; region++) {
                if (world.getRegion(region, 0) != null) {
                    left++;
                }
            }
            assertTrue(left + " of " + REGIONS + " are still in memory", left <= 20);
            for (int region = REGIONS - 10; region < REGIONS; region++) {
                assertNotNull("the next save could work", world.getRegion(region, 0));
            }
        } finally {
            world.close();
        }
    }
}
