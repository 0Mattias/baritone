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

import baritone.api.pathing.goals.Goal;
import baritone.api.utils.BetterBlockPos;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.Predicate;

/**
 * Where to walk before a take-off that can't work from where the player stands. The blocks are looked at once, when it's
 * made, so the search can ask it from its own thread, and it stays the same while they get dug away.
 */
public final class WayOut implements Goal {

    private static final int MAX_SNOW = 5_000;
    private static final int ROOM_DISTANCE = 16;
    private static final int ROOM_HEIGHT_DIFFERENCE = 5;
    private static final int ROOM = 4; // to jump, and for the start of the flight

    private final LongOpenHashSet spots;
    private final boolean outOfSnow;

    private WayOut(LongOpenHashSet spots, boolean outOfSnow) {
        this.spots = spots;
        this.outOfSnow = outOfSnow;
    }

    /**
     * Out of the powder snow that somebody stands in, to where they can stand beside it or on its edge. Not into a hole
     * dug in its side, there's no taking off from there
     *
     * @param canStand Whether somebody can stand there as it is
     * @return null if there's no such place
     */
    public static WayOut ofSnow(BetterBlockPos feet, Predicate<BlockPos> isSnow, Predicate<BlockPos> canStand) {
        final LongOpenHashSet spots = new LongOpenHashSet();
        final LongOpenHashSet snow = new LongOpenHashSet();
        final Queue<BlockPos> queue = new ArrayDeque<>();
        queue.add(feet);
        queue.add(feet.above());
        while (!queue.isEmpty() && snow.size() < MAX_SNOW) {
            final BlockPos pos = queue.remove();
            if (!isSnow.test(pos) || !snow.add(BlockPos.asLong(pos.getX(), pos.getY(), pos.getZ()))) {
                continue;
            }
            for (Direction side : Direction.values()) {
                queue.add(new BlockPos(pos.getX() + side.getStepX(), pos.getY() + side.getStepY(), pos.getZ() + side.getStepZ()));
            }
            for (int y = pos.getY(); y <= pos.getY() + 1; y++) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    final BlockPos beside = new BlockPos(pos.getX() + side.getStepX(), y, pos.getZ() + side.getStepZ());
                    if (canStand.test(beside)) {
                        spots.add(BlockPos.asLong(beside.getX(), beside.getY(), beside.getZ()));
                    }
                }
            }
        }
        return spots.isEmpty() ? null : new WayOut(spots, true);
    }

    /**
     * Out from under a ceiling, to anywhere close by with the sky or a high ceiling above it
     *
     * @return null if there's no such place
     */
    public static WayOut toOpenRoom(BetterBlockPos feet, Predicate<BlockPos> air, Predicate<BlockPos> canStand) {
        final LongOpenHashSet spots = new LongOpenHashSet();
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = feet.x - ROOM_DISTANCE; x <= feet.x + ROOM_DISTANCE; x++) {
            for (int z = feet.z - ROOM_DISTANCE; z <= feet.z + ROOM_DISTANCE; z++) {
                for (int y = feet.y - ROOM_HEIGHT_DIFFERENCE; y <= feet.y + ROOM_HEIGHT_DIFFERENCE; y++) {
                    if (hasRoom(x, y, z, air, pos) && canStand.test(pos.set(x, y, z))) {
                        spots.add(BlockPos.asLong(x, y, z));
                    }
                }
            }
        }
        return spots.isEmpty() ? null : new WayOut(spots, false);
    }

    private static boolean hasRoom(int x, int y, int z, Predicate<BlockPos> air, BlockPos.MutableBlockPos pos) {
        for (int up = 1; up <= ROOM; up++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (!air.test(pos.set(x + dx, y + up, z + dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public boolean isOutOfSnow() {
        return this.outOfSnow;
    }

    @Override
    public boolean isInGoal(int x, int y, int z) {
        return this.spots.contains(BlockPos.asLong(x, y, z));
    }

    @Override
    public double heuristic(int x, int y, int z) {
        return 0; // it can be to any side
    }

    @Override
    public String toString() {
        return "WayOut{" + (this.outOfSnow ? "out of the powder snow" : "to an open place") + ", " + this.spots.size() + " spots}";
    }
}
