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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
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
 * <p>
 * Nor does one go through water that flows, so whoever stands in a spring that runs off to all sides has none either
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
        boolean water = isStream(ctx, surface);
        if (!water && !MovementHelper.isLava(ctx.world().getBlockState(surface))) {
            surface = surface.below(); // bobbing up and down
        }
        if (water) {
            List<BetterBlockPos> way = search(ctx, surface, true); // at the foot of a waterfall there's no need to climb it
            if (!way.isEmpty()) {
                return way;
            }
        }
        while (isLiquid(ctx, surface.above(), water)) {
            surface = surface.above();
        }
        return isOpen(ctx, surface, water) ? search(ctx, surface, water) : Collections.emptyList();
    }

    private static List<BetterBlockPos> search(IPlayerContext ctx, BetterBlockPos surface, boolean water) {
        Map<BetterBlockPos, BetterBlockPos> cameFrom = new HashMap<>();
        ArrayDeque<BetterBlockPos> queue = new ArrayDeque<>();
        cameFrom.put(surface, surface);
        queue.add(surface);
        while (!queue.isEmpty() && cameFrom.size() < MAX_CELLS) {
            BetterBlockPos cell = queue.poll();
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BetterBlockPos next = cell.relative(direction);
                BetterBlockPos shore = canStandAt(ctx, next) ? next : canStandAt(ctx, next.above()) ? next.above() : null;
                if (water && shore == null && MovementHelper.canWalkThrough(ctx, next) && MovementHelper.canWalkThrough(ctx, next.above())) {
                    if (isLiquid(ctx, next, true)) {
                        shore = next; // nothing flows any more, and from there a path goes on
                    } else {
                        next = next.below(); // it runs down the hill
                        shore = canStandAt(ctx, next) ? next : null;
                    }
                }
                if (shore != null) {
                    LinkedList<BetterBlockPos> way = new LinkedList<>();
                    way.add(shore);
                    for (BetterBlockPos pos = cell; !pos.equals(surface); pos = cameFrom.get(pos)) {
                        way.addFirst(pos);
                    }
                    way.addFirst(surface);
                    return way;
                }
                if (isOpen(ctx, next, water) && cameFrom.putIfAbsent(next, cell) == null) {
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

    /**
     * Water falls straight through whoever stands below it, and holds nobody up who has to jump against it. So go on
     * down here if there's room, and don't wait to be at the top
     *
     * @return Whether there's nothing in the way at this height, on the way to there
     */
    public static boolean canWade(IPlayerContext ctx, BetterBlockPos feet, Vec3 ahead) {
        BetterBlockPos next = new BetterBlockPos((int) Math.floor(ahead.x), feet.y, (int) Math.floor(ahead.z));
        return isFree(ctx, next) && isFree(ctx, next.above())
                && (MovementHelper.isWater(ctx.world().getBlockState(next)) || MovementHelper.canWalkOn(ctx, next.below()));
    }

    private static boolean isFree(IPlayerContext ctx, BetterBlockPos cell) {
        BlockState state = ctx.world().getBlockState(cell);
        return (MovementHelper.isWater(state) || !MovementHelper.avoidWalkingInto(state)) && state.getCollisionShape(ctx.world(), cell).isEmpty();
    }

    private static Vec3 middleOf(BetterBlockPos pos) {
        return new Vec3(pos.x + 0.5, 0, pos.z + 0.5);
    }

    /**
     * @return Whether there's water that flows here, which no path goes through
     */
    public static boolean isStream(IPlayerContext ctx, BetterBlockPos cell) {
        BlockState state = ctx.world().getBlockState(cell);
        return isLiquid(ctx, cell, true) && (state.getFluidState().getAmount() != 8 || isFalling(state.getFluidState())
                || Direction.Plane.HORIZONTAL.stream().anyMatch(side -> MovementHelper.possiblyFlowing(ctx.world().getBlockState(cell.relative(side)))));
    }

    private static boolean isLiquid(IPlayerContext ctx, BetterBlockPos cell, boolean water) {
        BlockState state = ctx.world().getBlockState(cell);
        return water ? MovementHelper.isWater(state) && !MovementHelper.isWaterloggedObstacle(state) : MovementHelper.isLava(state);
    }

    private static boolean isOpen(IPlayerContext ctx, BetterBlockPos cell, boolean water) {
        return isLiquid(ctx, cell, water)
                && isRoom(ctx, cell.above(), water) && isRoom(ctx, cell.above(2), water);
    }

    /**
     * Behind a waterfall there may be more of it. One can wade through that, if not for long
     */
    private static boolean isRoom(IPlayerContext ctx, BetterBlockPos cell, boolean water) {
        return MovementHelper.canWalkThrough(ctx, cell) || water && isLiquid(ctx, cell, true) && isFalling(ctx.world().getBlockState(cell).getFluidState());
    }

    private static boolean isFalling(FluidState fluid) {
        return fluid.hasProperty(FlowingFluid.FALLING) && fluid.getValue(FlowingFluid.FALLING);
    }

    private static boolean canStandAt(IPlayerContext ctx, BetterBlockPos feet) {
        return MovementHelper.canWalkOn(ctx, feet.below())
                && MovementHelper.canWalkThrough(ctx, feet) && MovementHelper.canWalkThrough(ctx, feet.above());
    }
}
