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

package baritone.pathing.movement;

import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * No path ever goes through lava, so from the middle of a lava lake there is none, and a player who stops there sinks.
 * One who doesn't burn right away can swim: this is the way over the surface to the nearest place to stand on.
 */
public final class LavaSwim {

    private static final int MAX_CELLS = 4096;

    private LavaSwim() {}

    /**
     * @return The blocks at the surface to swim through, from above the player on, with the one on the shore at the end.
     * Empty if there isn't any
     */
    public static List<BetterBlockPos> findShore(IPlayerContext ctx) {
        BetterBlockPos surface = ctx.playerFeet();
        if (!MovementHelper.isLava(ctx.world().getBlockState(surface))) {
            surface = surface.below(); // bobbing up and down
        }
        while (MovementHelper.isLava(ctx.world().getBlockState(surface.above()))) {
            surface = surface.above();
        }
        if (!isOpen(ctx, surface)) {
            return Collections.emptyList();
        }
        Map<BetterBlockPos, BetterBlockPos> cameFrom = new HashMap<>();
        ArrayDeque<BetterBlockPos> queue = new ArrayDeque<>();
        cameFrom.put(surface, surface);
        queue.add(surface);
        while (!queue.isEmpty() && cameFrom.size() < MAX_CELLS) {
            BetterBlockPos cell = queue.poll();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BetterBlockPos next = cell.relative(direction);
                BetterBlockPos shore = canStandAt(ctx, next) ? next : canStandAt(ctx, next.above()) ? next.above() : null;
                if (shore != null) {
                    LinkedList<BetterBlockPos> way = new LinkedList<>();
                    way.add(shore);
                    for (BetterBlockPos pos = cell; !pos.equals(surface); pos = cameFrom.get(pos)) {
                        way.addFirst(pos);
                    }
                    way.addFirst(surface);
                    return way;
                }
                if (isOpen(ctx, next) && cameFrom.putIfAbsent(next, cell) == null) {
                    queue.add(next);
                }
            }
        }
        return Collections.emptyList();
    }

    /**
     * @return Where to swim to from here, with a y of 0. The current can have carried us off to the side
     */
    public static Vec3 next(List<BetterBlockPos> way, Vec3 from) {
        int nearest = 0;
        for (int i = 1; i < way.size(); i++) {
            if (middleOf(way.get(i)).distanceToSqr(from.x, 0, from.z) <= middleOf(way.get(nearest)).distanceToSqr(from.x, 0, from.z)) {
                nearest = i;
            }
        }
        boolean there = way.get(nearest).x == Math.floor(from.x) && way.get(nearest).z == Math.floor(from.z);
        return middleOf(way.get(there ? Math.min(nearest + 1, way.size() - 1) : nearest));
    }

    private static Vec3 middleOf(BetterBlockPos pos) {
        return new Vec3(pos.x + 0.5, 0, pos.z + 0.5);
    }

    private static boolean isOpen(IPlayerContext ctx, BetterBlockPos cell) {
        return MovementHelper.isLava(ctx.world().getBlockState(cell))
                && MovementHelper.canWalkThrough(ctx, cell.above()) && MovementHelper.canWalkThrough(ctx, cell.above(2));
    }

    private static boolean canStandAt(IPlayerContext ctx, BetterBlockPos feet) {
        return MovementHelper.canWalkOn(ctx, feet.below())
                && MovementHelper.canWalkThrough(ctx, feet) && MovementHelper.canWalkThrough(ctx, feet.above());
    }
}
