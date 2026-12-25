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

package baritone.utils.pathing;

import net.minecraft.world.level.border.WorldBorder;

/**
 * Essentially, a "rule" for the path finder, prevents proposed movements from attempting to venture
 * into the world border, and prevents actual movements from placing blocks in the world border.
 */
public class BetterWorldBorder {

    /**
     * How far outside the game stops nobody anymore, a block, and some more for not being right in the middle of ours
     */
    private static final double PAST_ITS_REACH = 1.4;

    private final double minX;
    private final double maxX;
    private final double minZ;
    private final double maxZ;

    public BetterWorldBorder(WorldBorder border) {
        this.minX = border.getMinX();
        this.maxX = border.getMaxX();
        this.minZ = border.getMinZ();
        this.maxZ = border.getMaxZ();
    }

    public boolean entirelyContains(int x, int z) {
        return x + 1 > minX && x < maxX && z + 1 > minZ && z < maxZ;
    }

    /**
     * Never out of the border. But when it has shrunk and we're outside already, anywhere that isn't further away from it.
     * The game stops whoever is outside past two sides at once, and near the corner, from coming in past either of them. It
     * only does that within a block of it though, so further out one of the two can be passed
     */
    public boolean canMoveTo(int fromX, int fromZ, int x, int z) {
        double fromOutX = blocksOutside(fromX, minX, maxX);
        double fromOutZ = blocksOutside(fromZ, minZ, maxZ);
        double outX = blocksOutside(x, minX, maxX);
        double outZ = blocksOutside(z, minZ, maxZ);
        if (fromOutX <= 0 || fromOutZ <= 0) {
            return outX <= 0 && outZ <= 0 || (fromOutX > 0 || fromOutZ > 0) && Math.max(0, outX) + Math.max(0, outZ) <= Math.max(0, fromOutX) + Math.max(0, fromOutZ);
        }
        boolean stopped = fromOutX < PAST_ITS_REACH && fromOutZ < PAST_ITS_REACH;
        if (stopped) {
            return outX >= fromOutX && outZ >= fromOutZ;
        }
        if (outX <= 0 && Math.min(fromOutZ, outZ) < PAST_ITS_REACH || outZ <= 0 && Math.min(fromOutX, outX) < PAST_ITS_REACH) {
            return false;
        }
        return (outX >= PAST_ITS_REACH || outZ >= PAST_ITS_REACH) && Math.max(0, outX) + Math.max(0, outZ) <= fromOutX + fromOutZ;
    }

    /**
     * How far the middle of the block is outside, when no part of the block is inside. 0 or less otherwise
     */
    private static double blocksOutside(int pos, double min, double max) {
        return pos + 1 > min && pos < max ? 0 : Math.max(min - (pos + 0.5), pos + 0.5 - max);
    }

    public boolean canPlaceAt(int x, int z) {
        // move it in 1 block on all sides
        // because we can't place a block at the very edge against a block outside the border
        // it won't let us right click it
        return x > minX && x + 1 < maxX && z > minZ && z + 1 < maxZ;
    }
}
