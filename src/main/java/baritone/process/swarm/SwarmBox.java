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

package baritone.process.swarm;

import com.google.gson.JsonArray;

/**
 * A box of blocks. Both corners belong to it.
 */
public final class SwarmBox {

    // a corner further out than this is a mistake, and sums of them stay whole numbers
    private static final int FAR = 100_000_000;

    public final int minX;
    public final int minY;
    public final int minZ;
    public final int maxX;
    public final int maxY;
    public final int maxZ;

    public SwarmBox(final int x1, final int y1, final int z1, final int x2, final int y2, final int z2) {
        this.minX = Math.min(x1, x2);
        this.minY = Math.min(y1, y2);
        this.minZ = Math.min(z1, z2);
        this.maxX = Math.max(x1, x2);
        this.maxY = Math.max(y1, y2);
        this.maxZ = Math.max(z1, z2);
    }

    public int widthX() {
        return this.maxX - this.minX + 1;
    }

    public int heightY() {
        return this.maxY - this.minY + 1;
    }

    public int lengthZ() {
        return this.maxZ - this.minZ + 1;
    }

    public long volume() {
        return (long) this.widthX() * this.heightY() * this.lengthZ();
    }

    public boolean has(final int x, final int y, final int z) {
        return x >= this.minX && x <= this.maxX && y >= this.minY && y <= this.maxY && z >= this.minZ && z <= this.maxZ;
    }

    /**
     * Larger by this much on every side, and above, but not below
     */
    public SwarmBox withRim(final int side, final int above) {
        return new SwarmBox(this.minX - side, this.minY, this.minZ - side, this.maxX + side, this.maxY + above, this.maxZ + side);
    }

    /**
     * How far it is from here to the nearest block of it
     */
    public double away(final double x, final double y, final double z) {
        final double dx = Math.max(0, Math.max(this.minX - x, x - this.maxX - 1));
        final double dy = Math.max(0, Math.max(this.minY - y, y - this.maxY - 1));
        final double dz = Math.max(0, Math.max(this.minZ - z, z - this.maxZ - 1));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * @throws RuntimeException if it isn't two places
     */
    public static SwarmBox read(final JsonArray corners) {
        final int[] a = readSpot(corners.get(0).getAsJsonArray());
        final int[] b = readSpot(corners.get(1).getAsJsonArray());
        return new SwarmBox(a[0], a[1], a[2], b[0], b[1], b[2]);
    }

    /**
     * @throws RuntimeException if it isn't a place
     */
    public static int[] readSpot(final JsonArray spot) {
        final int[] read = new int[3];
        for (int i = 0; i < 3; i++) {
            read[i] = spot.get(i).getAsBigDecimal().intValueExact();
            if (Math.abs((long) read[i]) > FAR) {
                throw new IllegalArgumentException("a place outside the world");
            }
        }
        return read;
    }

    @Override
    public String toString() {
        return this.minX + " " + this.minY + " " + this.minZ + " to " + this.maxX + " " + this.maxY + " " + this.maxZ;
    }

    @Override
    public String toString() {
        return minX + "," + minY + "," + minZ + ".." + maxX + "," + maxY + "," + maxZ;
    }
}
