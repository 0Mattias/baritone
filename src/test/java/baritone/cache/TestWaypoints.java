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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.cache.IWaypointCollection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The saved places of a world, for a Baritone from {@link TestBaritone#with} that isn't in one. Nothing else of what is
 * saved with a world is there.
 */
public final class TestWaypoints {

    private TestWaypoints() {}

    public static IWaypointCollection give(Baritone baritone) throws IOException {
        Path directory = Files.createTempDirectory("baritone-waypoints");
        directory.toFile().deleteOnExit();
        WaypointCollection waypoints = new WaypointCollection(directory);
        WorldData data = TestBaritone.allocate(WorldData.class);
        TestBaritone.set(WorldData.class, data, "waypoints", waypoints);
        WorldProvider provider = new WorldProvider(baritone);
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", data);
        TestBaritone.set(WorldProvider.class, provider, "mcWorld", baritone.getPlayerContext().world());
        TestBaritone.set(Baritone.class, baritone, "worldProvider", provider);
        return waypoints;
    }
}
