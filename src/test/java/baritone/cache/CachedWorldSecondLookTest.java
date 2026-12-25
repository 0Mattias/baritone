package baritone.cache;

import baritone.TestSettings;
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

import static org.junit.Assert.assertTrue;

/**
 * FAILS on 11d196ba: with a full or read-only disk no region ever leaves the memory
 */
public class CachedWorldSecondLookTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void aFullDiskDoesNotFillTheMemory() throws IOException {
        TestSettings.get();
        Path cache = folder.getRoot().toPath().resolve("cache");
        Files.write(cache, new byte[1]); // a file where the folder should be, so nothing can be saved
        CachedWorld world = new CachedWorld(cache, WorldProviderTest.dimension());
        BlockState[] overview = new BlockState[256];
        Arrays.fill(overview, Blocks.STONE.defaultBlockState());
        for (int region = 0; region < 40; region++) { // a flight along x with an autosave in each region
            world.tryLoadFromDisk(region, 0);
            world.getRegion(region, 0).updateCachedChunk(0, 0, new CachedChunk(region * 32, 0, 384, new BitSet(), overview, new HashMap<>(), 1000L * region + System.currentTimeMillis()));
            world.save();
        }
        int left = 0;
        for (int region = 0; region < 40; region++) {
            if (world.getRegion(region, 0) != null) {
                left++;
            }
        }
        assertTrue(left + " of 40 regions are still in memory", left < 10);
    }
}
