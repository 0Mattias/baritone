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

    private static final int MAX_SNOW = 20_000;

    private final LongOpenHashSet snow;

    private WayOut(LongOpenHashSet snow) {
        this.snow = snow;
    }

    /** Out of the powder snow that somebody stands in, all of it that hangs together */
    public static WayOut ofSnow(BetterBlockPos feet, Predicate<BlockPos> isSnow) {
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
        }
        return new WayOut(snow);
    }

    @Override
    public boolean isInGoal(int x, int y, int z) {
        return !this.snow.contains(BlockPos.asLong(x, y, z)) && !this.snow.contains(BlockPos.asLong(x, y + 1, z));
    }

    @Override
    public double heuristic(int x, int y, int z) {
        return 0; // it can be to any side
    }

    @Override
    public String toString() {
        return "WayOut{out of " + this.snow.size() + " powder snow}";
    }
}
