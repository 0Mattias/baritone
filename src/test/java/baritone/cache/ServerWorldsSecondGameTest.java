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
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;

import static baritone.cache.TestMaps.HOUR;
import static baritone.cache.TestMaps.has;
import static baritone.cache.TestMaps.see;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Two games with one folder, on a server that sends another random hash each time. When the first one finds that out, the
 * second one goes on in a folder of its own until its next trip.
 */
public class ServerWorldsSecondGameTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Path server;
    private Path overworld;
    private Path nether;
    private long made = 100;
    private long now;

    @Before
    public void setUp() {
        TestSettings.get();
        server = folder.getRoot().toPath().resolve("example.com");
        overworld = server.resolve("minecraft").resolve("overworld_384");
        nether = server.resolve("minecraft").resolve("the_nether_128");
        now = System.currentTimeMillis();
    }

    private static WorldProvider game() {
        return new WorldProvider(TestBaritone.with(TestBaritone.context((proxy, method, args) -> null)));
    }

    private Path join(WorldProvider game) {
        return game.folderFor(server, overworld, Level.OVERWORLD, made++, true);
    }

    private Path trip(WorldProvider game) {
        game.folderFor(server, nether, Level.NETHER, made++, false);
        return game.folderFor(server, overworld, Level.OVERWORLD, made++, false);
    }

    private static Waypoint home(int x, long time) {
        return new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(x, 64, 0), time);
    }

    private static WaypointCollection waypoints(Path world) {
        return new WaypointCollection(world.resolve("waypoints"));
    }

    private static IWaypoint home(Path world) {
        return waypoints(world).getMostRecentByTag(IWaypoint.Tag.HOME);
    }

    private static void bringTheRest(Path world) {
        CachedWorld cache = new CachedWorld(world.resolve("cache"), WorldProviderTest.dimension(), Level.OVERWORLD);
        cache.bringTheRest();
        cache.close();
        assertTrue(ServerWorlds.rest(world).isEmpty());
    }

    /**
     * @return The folder that the second game is still in when the first one has found out
     */
    private Path firstOneFindsOut() {
        WorldProvider first = game();
        assertEquals(overworld, join(first));
        waypoints(overworld).addWaypoint(home(1, now - HOUR));
        see(overworld, 0, 1, now - HOUR);
        second = game();
        Path own = join(second);
        assertNotEquals(overworld, own);
        see(own, 0, 2, now - HOUR);
        assertEquals(overworld, trip(first));
        return own;
    }

    private WorldProvider second;

    @Test
    public void whatTheSecondSavesUntilItsNextTripComesAlong() {
        Path own = firstOneFindsOut();
        waypoints(own).addWaypoint(home(2, System.currentTimeMillis()));
        see(own, 0, 3, now);

        assertEquals(overworld, trip(second));

        assertEquals(2, home(overworld).getLocation().x);
        bringTheRest(overworld);
        assertTrue("what the first one had seen", has(overworld, 0, 1));
        assertTrue(has(overworld, 0, 2));
        assertTrue(has(overworld, 0, 3));
    }

    @Test
    public void alsoWhenItQuitsAndSomebodyElseComesBack() {
        Path own = firstOneFindsOut();
        waypoints(own).addWaypoint(home(2, System.currentTimeMillis()));
        assertEquals(overworld, join(game()));
        assertEquals(2, home(overworld).getLocation().x);
    }

    @Test
    public void whatWasDeletedSinceStaysDeleted() {
        Path own = firstOneFindsOut();
        assertNotEquals(null, home(overworld));
        waypoints(overworld).removeWaypoint(home(1, 0));
        assertNull(home(overworld));
        waypoints(own).addWaypoint(new Waypoint("mine", IWaypoint.Tag.USER, new BetterBlockPos(5, 64, 5), System.currentTimeMillis()));

        assertEquals(overworld, trip(second));

        assertNull("the second one's copy of it", home(overworld));
        assertEquals(1, waypoints(overworld).getAllWaypoints().size());
    }

    /**
     * Four logins without a trip, the other way to find out
     */
    @Test
    public void whereItWasFoundOutByLoggingIn() {
        join(game());
        Path own = join(game());
        join(game());
        assertEquals(overworld, join(game()));
        waypoints(own).addWaypoint(home(2, System.currentTimeMillis()));
        see(own, 0, 3, now);
        assertEquals(overworld, join(game()));
        assertEquals(2, home(overworld).getLocation().x);
        bringTheRest(overworld);
        assertTrue(has(overworld, 0, 3));
    }

    @Test
    public void partsOfTheMapThatAreInBothArePutTogether() {
        for (int evening = 0; evening < 3; evening++) {
            see(join(game()), 0, evening, now + evening);
        }
        Path all = join(game());
        assertEquals(overworld, all);
        bringTheRest(all);
        for (int evening = 0; evening < 3; evening++) {
            assertTrue("evening " + evening, has(all, 0, evening));
        }
    }

    /**
     * There it has been left behind already
     */
    @Test
    public void aFolderOfTheForkAsItWas() throws IOException {
        Path own = overworld.resolveSibling("overworld_384_0000000000000005");
        waypoints(own).addWaypoint(home(1, now - 3 * HOUR));
        waypoints(own).addWaypoint(home(2, now - HOUR));
        see(own, 0, 3, now - HOUR);
        see(overworld, 0, 1, now - 3 * HOUR);
        Path file = overworld.resolve(ServerWorlds.FILE);
        Files.write(file, Arrays.asList("0000000000000001 joined", "0000000000000005 joined", "last 0000000000000005", "together"), StandardCharsets.US_ASCII);
        Files.setLastModifiedTime(file, FileTime.fromMillis(now - 2 * HOUR));
        Files.write(server.resolve(ServerWorlds.RANDOM), Collections.emptyList());

        assertEquals(overworld, join(game()));

        assertEquals("only what was made since", 1, waypoints(overworld).getAllWaypoints().size());
        assertEquals(2, home(overworld).getLocation().x);
        bringTheRest(overworld);
        assertTrue(has(overworld, 0, 1));
        assertTrue(has(overworld, 0, 3));
        FileTime changed = Files.getLastModifiedTime(file);
        assertEquals(overworld, trip(game()));
        assertEquals("only once", changed, Files.getLastModifiedTime(file));
    }

    /**
     * It has one folder for all, and nothing beside it
     */
    @Test
    public void aFolderOfAnotherBaritone() {
        waypoints(overworld).addWaypoint(home(1, now - HOUR));
        see(overworld, 0, 1, now - HOUR);
        WorldProvider game = game();
        assertEquals(overworld, join(game));
        assertEquals(overworld, trip(game));
        assertEquals(1, home(overworld).getLocation().x);
        assertTrue(has(overworld, 0, 1));
        assertTrue(ServerWorlds.rest(overworld).isEmpty());
        assertFalse(Files.exists(overworld.resolveSibling("overworld_384_other")));
    }
}
