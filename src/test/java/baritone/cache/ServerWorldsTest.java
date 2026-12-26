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

import baritone.api.cache.IWaypoint;
import baritone.api.cache.Waypoint;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.world.level.Level;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * The hub, the survival and the creative server behind one address.
 */
public class ServerWorldsTest {

    private static final long HUB = 0xfedcba9876543210L;
    private static final long SURVIVAL = 12345;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Path shared;

    @Before
    public void setUp() {
        shared = folder.getRoot().toPath().resolve("overworld_384");
    }

    private Path join(long world) {
        return ServerWorlds.directory(shared, world, true);
    }

    private Path moveTo(long world) {
        return ServerWorlds.directory(shared, world, false);
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.US_ASCII);
    }

    private static void write(Path directory, String name, String content) throws IOException {
        Files.write(Files.createDirectories(directory).resolve(name), content.getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    public void eachWorldHasItsOwn() {
        assertEquals("nobody loses the one they have", shared, join(SURVIVAL));
        assertEquals(shared, join(SURVIVAL));
        Path hub = moveTo(HUB);
        assertNotEquals(shared, hub);
        assertEquals(shared.getParent(), hub.getParent());
        assertEquals(shared, moveTo(SURVIVAL));
        assertEquals(hub, moveTo(HUB));
        for (int other = 1; other < 20; other++) { // they do come back here, so any number of them is fine
            assertNotEquals(shared, moveTo(other));
        }
        assertEquals(shared, moveTo(SURVIVAL));
        assertEquals(hub, moveTo(HUB));
    }

    /**
     * Everyone comes in through the hub, and the map that is there from before is mostly that of the survival server
     */
    @Test
    public void whatWasThereBeforeIsInAllOfThem() throws IOException {
        write(shared.resolve("cache"), "r.0.0.bcr", "my map");
        write(shared.resolve("waypoints"), "home.mp4", "my house");
        assertEquals(shared, join(HUB));
        Path survival = moveTo(SURVIVAL);
        assertEquals("my house", read(survival.resolve("waypoints").resolve("home.mp4")));
        assertEquals("my map", read(survival.resolve("cache").resolve("r.0.0.bcr")));

        // from here on they're on their own
        write(survival.resolve("waypoints"), "home.mp4", "moved");
        Path saved = survival.resolve("cache").resolve("r.0.0.bcr");
        write(survival, "tmp", "new map");
        CacheFiles.moveIntoPlace(survival.resolve("tmp"), saved);
        assertEquals("my map", read(shared.resolve("cache").resolve("r.0.0.bcr")));
        assertEquals("my house", read(shared.resolve("waypoints").resolve("home.mp4")));
        join(HUB);
        moveTo(SURVIVAL);
        assertEquals("only once", "moved", read(survival.resolve("waypoints").resolve("home.mp4")));
        assertEquals("only once", "new map", read(saved));
    }

    @Test
    public void whatComesAfterStaysWhereItIs() throws IOException {
        join(SURVIVAL);
        write(shared.resolve("cache"), "r.0.0.bcr", "my map");
        write(shared.resolve("waypoints"), "home.mp4", "my house");
        Path hub = moveTo(HUB);
        assertFalse(Files.exists(hub.resolve("waypoints")));
        assertFalse(Files.exists(hub.resolve("cache")));
    }

    @Test
    public void aNumberThatIsAnotherOneEachTimeSaysNothing() throws IOException {
        for (int visit = 1; visit <= 3; visit++) {
            write(join(visit * 1000).resolve("waypoints"), "user" + visit + ".mp4", "set in " + visit);
        }
        for (int visit = 4; visit < 200; visit++) {
            assertEquals("visit " + visit, shared, join(visit * 1000));
            assertEquals("back from the nether", shared, moveTo(visit * 1000));
        }
        for (int visit = 1; visit <= 3; visit++) {
            assertEquals("set in " + visit, read(shared.resolve("waypoints").resolve("user" + visit + ".mp4")));
        }
    }

    private static WaypointCollection waypoints(Path directory) {
        return new WaypointCollection(directory.resolve("waypoints"));
    }

    private static Waypoint home(int number) {
        return new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(number * 100, 64, 0), number);
    }

    @Test
    public void theHomeIsThereAtEveryLogin() throws IOException {
        for (int login = 1; login <= 6; login++) {
            Path world = join(login * 1000);
            if (login > 1) {
                assertEquals("at login " + login, home(login - 1), waypoints(world).getMostRecentByTag(IWaypoint.Tag.HOME));
                CachedWorld cache = new CachedWorld(world.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
                cache.bringTheRest();
                cache.close();
                for (int before = 1; before < login; before++) {
                    assertTrue("at login " + login + " what was seen in " + before, TestMaps.has(world, 0, before));
                }
            }
            waypoints(world).addWaypoint(home(login));
            TestMaps.see(world, 0, login, login);
        }
        assertEquals(6, waypoints(shared).getByTag(IWaypoint.Tag.HOME).size());
    }

    @Test
    public void whatWasSavedBesideItComesBackTogether() {
        Path first = join(1);
        waypoints(first).addWaypoint(home(1));
        Path second = join(2);
        assertNotEquals(first, second);
        waypoints(second).addWaypoint(home(2));
        assertEquals(shared, ServerWorlds.together(shared));
        assertEquals(home(2), waypoints(shared).getMostRecentByTag(IWaypoint.Tag.HOME));
        assertEquals(2, waypoints(shared).getByTag(IWaypoint.Tag.HOME).size());
        waypoints(shared).removeWaypoint(home(1));
        assertEquals("only once", 1, waypoints(ServerWorlds.together(shared)).getByTag(IWaypoint.Tag.HOME).size());
    }

    @Test
    public void whereWorldsComeBackANewOneIsEmpty() throws IOException {
        join(SURVIVAL);
        write(shared.resolve("cache"), "r.0.0.bcr", "my map");
        assertEquals(shared, join(SURVIVAL));
        assertFalse(Files.exists(join(HUB).resolve("cache")));
    }

    @Test
    public void aNewWorldEachSeasonIsNotRandom() {
        assertEquals(shared, join(1));
        assertEquals("the next evening", shared, join(1));
        for (int season = 2; season < 10; season++) {
            Path folder = join(season);
            assertNotEquals("season " + season, shared, folder);
            assertEquals(folder, join(season));
        }
    }

    @Test
    public void aTourOfTheNetworkIsNotRandom() {
        join(HUB);
        for (int world = 1; world < 10; world++) {
            assertNotEquals("world " + world, shared, moveTo(world));
        }
    }

    /**
     * A few ones that nobody went back to, and then somebody does
     */
    @Test
    public void nothingIsLostWhenTheFirstComesBackLate() throws IOException {
        for (int world = 1; world <= 5; world++) {
            join(world);
        }
        write(join(6).resolve("waypoints"), "home.mp4", "in the sixth");
        assertEquals(shared, join(1));
        Path sixth = join(6);
        assertNotEquals(shared, sixth);
        assertEquals("in the sixth", read(sixth.resolve("waypoints").resolve("home.mp4")));
    }

    @Test
    public void aFileThatCannotBeReadChangesNothing() throws IOException {
        Files.createDirectories(shared);
        byte[] damaged = "what is this".getBytes(StandardCharsets.US_ASCII);
        Files.write(shared.resolve(ServerWorlds.FILE), damaged);
        assertEquals(shared, join(HUB));
        assertArrayEquals(damaged, Files.readAllBytes(shared.resolve(ServerWorlds.FILE)));
    }
}
