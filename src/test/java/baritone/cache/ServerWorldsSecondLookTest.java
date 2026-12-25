package baritone.cache;

import baritone.api.cache.IWaypoint;
import baritone.api.cache.Waypoint;
import baritone.api.utils.BetterBlockPos;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;

/**
 * FAILS on 11d196ba. A server with a plugin like AntiSeedCracker or SeedVeil sends another random hash of the seed with
 * every login and every change of the dimension.
 */
public class ServerWorldsSecondLookTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Path shared;

    @Before
    public void setUp() {
        shared = folder.getRoot().toPath().resolve("overworld_384");
    }

    private static WaypointCollection waypoints(Path directory) {
        return new WaypointCollection(directory.resolve("waypoints"));
    }

    private static Waypoint home(int number) {
        return new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(number * 100, 64, 0), number);
    }

    @Test
    public void theHomesOfTheFirstLoginsAreAllThereInTheEnd() {
        for (int login = 1; login <= 3; login++) {
            waypoints(ServerWorlds.directory(shared, login * 1000, true)).addWaypoint(home(login));
        }
        Path random = ServerWorlds.directory(shared, 4000, true);
        assertEquals(shared, random);
        assertEquals("the home of each login", 3, waypoints(random).getByTag(IWaypoint.Tag.HOME).size());
    }

    @Test
    public void aBotThatStaysOnlineKeepsItsHomeThroughThePortal() {
        waypoints(ServerWorlds.directory(shared, 1, true)).addWaypoint(home(1));
        int gone = 0;
        for (int trip = 2; trip <= 30; trip++) {
            WaypointCollection here = waypoints(ServerWorlds.directory(shared, trip * 7919, false));
            if (here.getByTag(IWaypoint.Tag.HOME).stream().noneMatch(home(1)::equals)) {
                gone++;
            }
        }
        assertEquals("trips after which #home finds nothing", 0, gone);
    }
}
