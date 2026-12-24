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
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.Assert.assertEquals;

/**
 * Two deaths on one block are one waypoint, and it has the time of the last one: the link in chat finds it by that.
 */
public class WaypointCollectionTest {

    private static final BetterBlockPos BRIDGE = new BetterBlockPos(10, 64, -10);
    private static final BetterBlockPos ELSEWHERE = new BetterBlockPos(500, 64, 0);

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path directory;

    @Before
    public void setUp() throws IOException {
        directory = folder.newFolder().toPath();
    }

    private static Waypoint death(BetterBlockPos pos, long time) {
        return new Waypoint("death", IWaypoint.Tag.DEATH, pos, time);
    }

    private static void assertLastDeathOnTheBridge(WaypointCollection waypoints, long time) {
        Set<IWaypoint> deaths = waypoints.getByTag(IWaypoint.Tag.DEATH);
        assertEquals(2, deaths.size());
        assertEquals(1, deaths.stream().filter(death -> death.getCreationTimestamp() == time).count());
        assertEquals(BRIDGE, waypoints.getMostRecentByTag(IWaypoint.Tag.DEATH).getLocation());
    }

    @Test
    public void dyingAgainOnTheSameBlock() {
        WaypointCollection waypoints = new WaypointCollection(directory);
        waypoints.addWaypoint(death(BRIDGE, 1000));
        waypoints.addWaypoint(death(ELSEWHERE, 2000));
        waypoints.addWaypoint(death(BRIDGE, 3000));
        assertLastDeathOnTheBridge(waypoints, 3000);
        assertLastDeathOnTheBridge(new WaypointCollection(directory), 3000);
    }

    @Test
    public void fileWithBothInIt() throws IOException {
        long[] times = {1000, 2000, 4000, 3000};
        BetterBlockPos[] places = {BRIDGE, ELSEWHERE, BRIDGE, BRIDGE};
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(directory.resolve("death.mp4")))) {
            out.writeLong(121977993584L);
            out.writeLong(times.length);
            for (int i = 0; i < times.length; i++) {
                out.writeUTF("death");
                out.writeLong(times[i]);
                out.writeInt(places[i].x);
                out.writeInt(places[i].y);
                out.writeInt(places[i].z);
            }
        }
        assertLastDeathOnTheBridge(new WaypointCollection(directory), 4000);
    }
}
