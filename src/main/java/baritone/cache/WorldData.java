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
import baritone.api.cache.ICachedWorld;
import baritone.api.cache.IWaypointCollection;
import baritone.api.cache.IWorldData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

import java.nio.file.Path;

/**
 * Data about a world, from baritone's point of view. Includes cached chunks, waypoints, and map data.
 *
 * @author leijurv
 */
public class WorldData implements IWorldData {

    public final CachedWorld cache;
    private final WaypointCollection waypoints;
    //public final MapData map;
    public final Path directory;
    public final DimensionType dimension;

    private int players; // that are in there. there can be a few bots in one game
    private int saving;

    WorldData(Path directory, DimensionType dimension, ResourceKey<Level> dimensionId) {
        this.directory = directory;
        this.cache = new CachedWorld(directory.resolve("cache"), dimension, dimensionId);
        this.waypoints = new WaypointCollection(directory.resolve("waypoints"));
        this.dimension = dimension;
    }

    synchronized void onOpen() {
        players++;
    }

    public void onClose() {
        synchronized (this) {
            players = Math.max(0, players - 1);
            saving++;
        }
        Baritone.getExecutor().execute(() -> {
            System.out.println("Started saving the world in a new thread");
            try {
                cache.saveAfterLeaving();
            } finally {
                synchronized (this) {
                    saving--;
                }
            }
        });
    }

    /**
     * Whether nobody is in there, and all of it is saved
     */
    synchronized boolean isLeft() {
        return players == 0 && saving == 0;
    }

    /**
     * Whether somebody else has changed the files
     */
    final boolean isReplaced() {
        return cache.isReplaced() || waypoints.isReplaced();
    }

    @Override
    public ICachedWorld getCachedWorld() {
        return this.cache;
    }

    @Override
    public IWaypointCollection getWaypoints() {
        return this.waypoints;
    }
}
