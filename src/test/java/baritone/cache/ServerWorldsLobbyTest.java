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
import baritone.api.cache.IWaypoint;
import baritone.api.cache.Waypoint;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.world.level.Level;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.Assert.assertEquals;

/**
 * A server that sends another random hash each time, where the first of a session isn't
 * the first login (a lobby in front of it), or that only began with it when we had been there already.
 */
public class ServerWorldsLobbyTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Random random = new Random(1);
    private Path parent;
    private Path overworld;

    @Before
    public void setUp() {
        parent = folder.getRoot().toPath().resolve("example.com");
        overworld = parent.resolve("minecraft").resolve("overworld_384");
    }

    // a new one for each server that the proxy moves us to: it forgets the numbers with the old ClientPacketListener
    private Path go(long seed, boolean joined) {
        return new WorldProvider(TestBaritone.with(TestBaritone.context((proxy, method, args) -> null)))
                .folderFor(parent, overworld, Level.OVERWORLD, seed, joined);
    }

    private static boolean homeOf(int evening, Path directory) {
        WaypointCollection waypoints = new WaypointCollection(directory.resolve("waypoints"));
        IWaypoint home = waypoints.getMostRecentByTag(IWaypoint.Tag.HOME);
        boolean there = evening == 0 || home != null && home.getLocation().x == evening;
        waypoints.addWaypoint(new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(evening + 1, 64, 0), evening + 1));
        return there;
    }

    @Test
    public void behindALobby() {
        int gone = 0;
        for (int evening = 0; evening < 9; evening++) {
            go(42, true); // the lobby
            gone += homeOf(evening, go(random.nextLong(), false)) ? 0 : 1;
        }
        assertEquals("the second one can be another server, all the others have the home of the last one", 1, gone);
    }

    @Test
    public void switchedOnLater() {
        go(42, true);
        go(42, true); // it came back once, so it's no server that makes them up
        int gone = 0;
        for (int evening = 0; evening < 9; evening++) {
            gone += homeOf(evening, go(random.nextLong(), true)) ? 0 : 1;
        }
        assertEquals("the second one can be another server, all the others have the home of the last one", 1, gone);
    }

    /**
     * The number is made up when we log in, and stays the same until we leave
     */
    @Test
    public void madeUpOnlyForEachLogin() throws IOException {
        for (boolean lobby : new boolean[]{false, true}) {
            parent = folder.getRoot().toPath().resolve("lobby " + lobby);
            overworld = parent.resolve("minecraft").resolve("overworld_384");
            Path nether = overworld.resolveSibling("the_nether_128");
            int gone = 0;
            for (int evening = 0; evening < 12; evening++) {
                if (lobby) {
                    go(42, true);
                }
                long seed = random.nextLong();
                WorldProvider game = new WorldProvider(TestBaritone.with(TestBaritone.context((proxy, method, args) -> null)));
                Path first = game.folderFor(parent, overworld, Level.OVERWORLD, seed, !lobby);
                Files.createDirectories(first); // the game does that when it goes there
                game.folderFor(parent, nether, Level.NETHER, seed, false);
                assertEquals("evening " + evening, first, game.folderFor(parent, overworld, Level.OVERWORLD, seed, false));
                gone += homeOf(evening, first) ? 0 : 1;
            }
            assertEquals("lobby " + lobby, lobby ? 1 : 0, gone);
        }
    }

    @Test
    public void afterMoreThanAnyoneKeepsApart() {
        go(42, true);
        int gone = 0;
        for (int evening = 0; evening < 80; evening++) {
            go(42, true);
            gone += homeOf(evening, go(random.nextLong(), false)) ? 0 : 1;
        }
        assertEquals(1, gone);
    }

    @Test
    public void aRealmStartsWithoutTheHomeOfTheLastOne() {
        for (int realm = 0; realm < 5; realm++) {
            Path folder = ServerWorlds.realm(overworld, 100 + realm);
            assertEquals("realm " + realm, null, new WaypointCollection(folder.resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME));
            homeOf(realm, folder);
        }
        for (int realm = 0; realm < 5; realm++) {
            Path folder = ServerWorlds.realm(overworld, 100 + realm);
            assertEquals(realm + 1, new WaypointCollection(folder.resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME).getLocation().x);
        }
    }

    /**
     * The first evening on a network: hub, survival, the nether and back, creative
     */
    @Test
    public void theNextServerDoesNotHaveTheHomeOfTheLastOne() throws IOException {
        for (boolean trip : new boolean[]{false, true}) {
            parent = folder.getRoot().toPath().resolve("network" + trip);
            overworld = parent.resolve("minecraft").resolve("overworld_384");
            Path nether = overworld.resolveSibling("the_nether_128");
            Files.createDirectories(go(1, true));
            WorldProvider survival = new WorldProvider(TestBaritone.with(TestBaritone.context((proxy, method, args) -> null)));
            Path home = Files.createDirectories(survival.folderFor(parent, overworld, Level.OVERWORLD, 2, false));
            homeOf(1, home);
            if (trip) {
                Files.createDirectories(survival.folderFor(parent, nether, Level.NETHER, 2, false));
                assertEquals(home, survival.folderFor(parent, overworld, Level.OVERWORLD, 2, false));
            }
            assertEquals(null, new WaypointCollection(go(3, false).resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME));
        }
    }
}
