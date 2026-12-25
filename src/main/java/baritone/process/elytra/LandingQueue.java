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

package baritone.process.elytra;

import net.minecraft.core.BlockPos;

import java.util.Arrays;

/**
 * The positions that the search for a landing spot looks at next, nearest to its middle first and the highest of those.
 * <p>
 * This is a {@link java.util.PriorityQueue} that has numbers in it instead of objects, and hands out what is equally near
 * and equally high in the same order as that one does. The search puts six neighbours of every bit of air in here.
 */
public final class LandingQueue {

    private final int middleX;
    private final int middleZ;
    private long[] ranks = new long[1024];
    private long[] positions = new long[1024];
    private int size;

    public LandingQueue(int middleX, int middleZ) {
        this.middleX = middleX;
        this.middleZ = middleZ;
    }

    public boolean isEmpty() {
        return this.size == 0;
    }

    public void add(int x, int y, int z) {
        if (this.size == this.ranks.length) {
            this.ranks = Arrays.copyOf(this.ranks, this.size * 2);
            this.positions = Arrays.copyOf(this.positions, this.size * 2);
        }
        final int distance = (x - this.middleX) * (x - this.middleX) + (z - this.middleZ) * (z - this.middleZ);
        final long rank = ((long) distance << 32) - y;
        int at = this.size++;
        while (at > 0) {
            final int parent = (at - 1) >>> 1;
            if (rank >= this.ranks[parent]) {
                break;
            }
            this.ranks[at] = this.ranks[parent];
            this.positions[at] = this.positions[parent];
            at = parent;
        }
        this.ranks[at] = rank;
        this.positions[at] = BlockPos.asLong(x, y, z);
    }

    /**
     * @return The next one as in {@link BlockPos#asLong}, taken out
     */
    public long poll() {
        final long first = this.positions[0];
        final int count = --this.size;
        final long rank = this.ranks[count];
        final long position = this.positions[count];
        final int half = count >>> 1;
        int at = 0;
        while (at < half) {
            int child = 2 * at + 1;
            if (child + 1 < count && this.ranks[child] > this.ranks[child + 1]) {
                child++;
            }
            if (rank <= this.ranks[child]) {
                break;
            }
            this.ranks[at] = this.ranks[child];
            this.positions[at] = this.positions[child];
            at = child;
        }
        this.ranks[at] = rank;
        this.positions[at] = position;
        return first;
    }
}
