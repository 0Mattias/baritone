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
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

import static baritone.cache.TestMaps.HOUR;
import static baritone.cache.TestMaps.has;
import static baritone.cache.TestMaps.see;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * An old map that is copied for each server behind the address, on a disk that can't link files. While the game waits, only a
 * part of it is.
 */
public class ServerWorldsRestTest {

    private static final long HUB = 1;
    private static final long SURVIVAL = 2;
    private static final int REGIONS = 5;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Path shared;
    private Path elsewhere;
    private long now;

    /**
     * What today's and every other Baritone has: one folder, with a map of 300 MB
     */
    @Before
    public void setUp() throws IOException {
        TestSettings.get();
        now = System.currentTimeMillis();
        shared = folder.getRoot().toPath().resolve("overworld_384");
        Path otherDisk = Paths.get("/dev/shm");
        assumeTrue(Files.isDirectory(otherDisk) && !Files.getFileStore(otherDisk).equals(Files.getFileStore(folder.getRoot().toPath())));
        elsewhere = Files.createTempDirectory(otherDisk, "baritone");
        Files.createDirectories(shared);
        Files.createSymbolicLink(shared.resolve("cache"), elsewhere); // no file can be linked from one disk to another
        for (int region = 0; region < REGIONS; region++) {
            see(shared, region, 0, now - HOUR);
            Path file = elsewhere.resolve("r." + region + ".0.bcr");
            try (RandomAccessFile large = new RandomAccessFile(file.toFile(), "rw")) {
                large.setLength(60_000_000); // what comes after the end of the zip doesn't matter
            }
            assertTrue(file.toFile().setLastModified(now - HOUR + region * 1000));
        }
    }

    @After
    public void delete() throws IOException {
        if (elsewhere == null) {
            return;
        }
        for (Path file : CacheFiles.files(elsewhere)) {
            Files.delete(file);
        }
        Files.delete(elsewhere);
    }

    private Path join(long world) {
        return ServerWorlds.directory(shared, world, true);
    }

    private Path moveTo(long world) {
        return ServerWorlds.directory(shared, world, false);
    }

    private static void bringTheRest(Path world) {
        CachedWorld cache = new CachedWorld(world.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
        cache.bringTheRest();
        cache.close();
    }

    private static int regions(Path world) throws IOException {
        try (Stream<Path> files = Files.list(world.resolve("cache"))) {
            return (int) files.filter(file -> file.toString().endsWith(".bcr")).count();
        }
    }

    @Test
    public void allOfTheOldMapComesAlong() throws IOException {
        join(HUB);
        Path survival = moveTo(SURVIVAL);
        assertNotEquals(shared, survival);
        assertEquals("the game waits for 100 MB", 1, regions(survival));
        assertTrue("where we were last", has(survival, REGIONS - 1, 0));

        bringTheRest(survival);

        for (int region = 0; region < REGIONS; region++) {
            assertTrue("region " + region, has(survival, region, 0));
        }
        assertTrue("it's done", ServerWorlds.rest(survival).isEmpty());
        assertEquals("the hub still has all of it", REGIONS, regions(shared));
    }

    @Test
    public void whatWeSeeInTheMeantimeStays() {
        join(HUB);
        Path survival = moveTo(SURVIVAL);
        see(survival, 0, 3, now); // before the old part of that region is there
        see(shared, 1, 3, System.currentTimeMillis() + HOUR); // and somebody goes on in the hub

        bringTheRest(survival);

        assertTrue(has(survival, 0, 0));
        assertTrue(has(survival, 0, 3));
        assertTrue(has(survival, 1, 0));
        assertFalse("that's the hub", has(survival, 1, 3));
    }

    @Test
    public void aGameThatEndsBeforeItIsDoneGoesOnTheNextTime() {
        join(HUB);
        Path survival = moveTo(SURVIVAL);
        CachedWorld left = new CachedWorld(survival.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
        left.close();
        left.bringTheRest();
        assertFalse(has(survival, 0, 0));
        assertEquals(1, ServerWorlds.rest(survival).size());

        assertEquals(survival, moveTo(SURVIVAL));
        bringTheRest(survival);
        assertTrue(has(survival, 0, 0));
    }

    @Test
    public void aFolderThatCannotBeReadRightNowIsNotEmpty() throws IOException {
        join(HUB);
        Path survival = moveTo(SURVIVAL);
        Path cache = shared.resolve("cache");
        Files.delete(cache); // the link
        Files.createFile(cache);
        bringTheRest(survival);
        assertEquals(1, ServerWorlds.rest(survival).size());
        Files.delete(cache);
        Files.createSymbolicLink(cache, elsewhere);
        bringTheRest(survival);
        assertTrue(has(survival, 0, 0));
        assertTrue(ServerWorlds.rest(survival).isEmpty());
    }

    /**
     * A server that makes the numbers up gets a copy of the last one each time
     */
    @Test
    public void aCopyOfOneThatIsNotDoneIsNotDoneEither() {
        join(HUB);
        Path second = join(SURVIVAL);
        Path third = join(3);
        assertNotEquals(second, third);
        bringTheRest(third);
        for (int region = 0; region < REGIONS; region++) {
            assertTrue("region " + region, has(third, region, 0));
        }
    }

    @Test
    public void twoGamesAtOnce() throws InterruptedException {
        join(HUB);
        Path survival = moveTo(SURVIVAL);
        CachedWorld one = new CachedWorld(survival.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
        CachedWorld two = new CachedWorld(survival.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
        one.tryLoadFromDisk(0, 0); // it's in memory already, without the old part
        one.getRegion(0, 0).updateCachedChunk(3, 0, TestMaps.chunk(3, now));
        Thread other = new Thread(two::bringTheRest);
        other.start();
        one.bringTheRest();
        other.join();
        one.save();
        assertTrue("in memory as well", one.isCached(0, 0));
        one.close();
        two.close();
        for (int region = 0; region < REGIONS; region++) {
            assertTrue("region " + region, has(survival, region, 0));
        }
        assertTrue(has(survival, 0, 3));
        assertTrue(ServerWorlds.rest(survival).isEmpty());
    }

    /**
     * A virus scanner that holds it, or a network drive that is gone for a moment
     */
    @Test
    public void aFileThatCannotBeReadForAMomentComesTheNextTime() throws IOException {
        Path from = folder.getRoot().toPath().resolve("overworld_384");
        Path to = from.resolveSibling("overworld_384_0000000000000002");
        for (int region = 0; region < 3; region++) {
            see(from, region, 0, System.currentTimeMillis() - HOUR);
        }
        Files.createDirectories(to);
        Files.createFile(to.resolve("rest." + System.currentTimeMillis() + ".overworld_384"));
        Path file = from.resolve("cache/r.1.0.bcr");
        Path away = from.resolve("away");
        Files.move(file, away);
        Files.createDirectory(file); // reading it throws
        bring(to);
        Files.delete(file);
        Files.move(away, file);
        assertTrue(has(to, 0, 0));
        assertEquals(1, ServerWorlds.rest(to).size());
        bring(to);
        assertTrue(has(to, 1, 0));
    }

    private static void bring(Path world) {
        CachedWorld cache = new CachedWorld(world.resolve("cache"), WorldProviderTest.dimension(), net.minecraft.world.level.Level.OVERWORLD);
        cache.bringTheRest();
        cache.close();
    }
}
