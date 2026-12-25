package baritone.cache;

import baritone.api.cache.IWaypoint;
import baritone.api.cache.Waypoint;
import baritone.api.utils.BetterBlockPos;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * A server with an anti seed cracker plugin: another number in every login AND every respawn packet, which is what the
 * client gets on each change of dimension
 */
public class ServerWorldsRandomSecondLookTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Random random = new Random(1);
    private Path overworld;
    private Path nether;

    @Before
    public void setUp() {
        overworld = folder.getRoot().toPath().resolve("overworld_384");
        nether = folder.getRoot().toPath().resolve("the_nether_128");
    }

    private Path join(Path shared) {
        return ServerWorlds.directory(shared, random.nextLong(), true);
    }

    private Path portal(Path shared) {
        return ServerWorlds.directory(shared, random.nextLong(), false);
    }

    /** Never ends: joined is false for all that we get to through a portal, so NONE_CAME_BACK is never reached there */
    @Test
    public void theNetherKeepsOneFolder() {
        Set<Path> used = new LinkedHashSet<>();
        for (int evening = 0; evening < 20; evening++) {
            join(overworld);
            used.add(portal(nether));
            portal(overworld);
        }
        assertEquals("folders for 20 visits to one nether", 1, used.size());
    }

    @Test
    public void aWaypointInTheNetherIsThereNextTime() {
        join(overworld);
        portal(nether);
        portal(overworld);
        for (int evening = 0; evening < 10; evening++) {
            join(overworld);
            new WaypointCollection(portal(nether).resolve("waypoints")).addWaypoint(new Waypoint("fortress", IWaypoint.Tag.HOME, new BetterBlockPos(evening, 64, 0)));
            portal(overworld);
        }
        join(overworld);
        assertNotNull("fortress", new WaypointCollection(portal(nether).resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME));
    }

    /** The one evening: sethome, through the portal and back */
    @Test
    public void homeIsThereAfterComingBackThroughThePortal() {
        new WaypointCollection(join(overworld).resolve("waypoints")).addWaypoint(new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(1, 64, 1)));
        portal(nether);
        assertNotNull("home", new WaypointCollection(portal(overworld).resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME));
    }

    /** aNumberThatIsAnotherOneEachTimeSaysNothing has another file name for each visit. With #sethome it's one file */
    @Test
    public void theHomeOfTheThirdVisitComesAlong() {
        for (int visit = 1; visit <= 3; visit++) {
            new WaypointCollection(join(overworld).resolve("waypoints")).addWaypoint(new Waypoint("", IWaypoint.Tag.HOME, new BetterBlockPos(visit, 64, 0), visit));
        }
        Path fourth = join(overworld);
        assertEquals(overworld, fourth);
        assertEquals("home set on visit", 3, new WaypointCollection(fourth.resolve("waypoints")).getMostRecentByTag(IWaypoint.Tag.HOME).getLocation().x);
        assertEquals(3, new WaypointCollection(fourth.resolve("waypoints")).getByTag(IWaypoint.Tag.HOME).size());
    }
}
