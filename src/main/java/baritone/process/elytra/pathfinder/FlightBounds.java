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

package baritone.process.elytra.pathfinder;

/** The world border as the flight sees it: a wall around a rectangle, from the bottom of the world to the top. */
public final class FlightBounds {

    private final double minX;
    private final double minZ;
    private final double maxX;
    private final double maxZ;

    public FlightBounds(double minX, double minZ, double maxX, double maxZ) {
        this.minX = minX;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxZ = maxZ;
    }

    /** Whether all of the given rectangle is inside. */
    public boolean contains(double x0, double z0, double x1, double z1) {
        return x0 >= this.minX && z0 >= this.minZ && x1 <= this.maxX && z1 <= this.maxZ;
    }

    /** Whether all of the block column at (x, z) is inside. */
    public boolean contains(int x, int z) {
        return contains(x, z, x + 1, z + 1);
    }
}
