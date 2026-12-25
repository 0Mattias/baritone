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

package baritone.behavior;

import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.phys.AABB;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * While we stand and think, in a pause, or in front of what we build or dig, lava can flow onto our block. A search from in
 * there takes its time and finds nothing, and three seconds are enough to die. So this looks for a dry place a few steps
 * away, to go to first. Never over an edge, one block down at the most
 */
final class LavaDodge {

    private static final int MOST_STEPS = 6;
    private static final int KEEP_AWAY = 3; // blocks to the next lava, if there's such a place

    private LavaDodge() {}

    /**
     * Whether there is any right beside us. Without that there's nothing to look into
     */
    static boolean isClose(IPlayerContext ctx) {
        BetterBlockPos feet = ctx.playerFeet();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = -1; y <= 2; y++) {
                    BlockPos pos = new BlockPos(feet.x + x, feet.y + y, feet.z + z);
                    if (isLava(ctx.world(), pos) || isFire(ctx.world(), pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Whether lava or fire touches us. That we burn from before is nothing that a step would change
     */
    static boolean burns(IPlayerContext ctx) {
        if (ctx.player().isInLava()) {
            return true;
        }
        AABB box = ctx.player().getBoundingBox().deflate(0.001);
        return BlockPos.betweenClosedStream(box).anyMatch(pos -> ctx.world().getBlockState(pos).getBlock() instanceof BaseFireBlock);
    }

    /**
     * Whether lava comes in there next, from the side or from above. It takes half a second in the nether, longer elsewhere
     */
    static boolean lavaIsComing(Level world, BlockPos feet) {
        if (letsLavaIn(world.getBlockState(feet.above())) && isLava(world, feet.above(2))) {
            return true;
        }
        for (BlockPos pos : new BlockPos[]{feet, feet.above()}) {
            if (!letsLavaIn(world.getBlockState(pos))) {
                continue;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (spreads(world, pos.relative(side))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean spreads(Level world, BlockPos pos) {
        FluidState fluid = world.getFluidState(pos);
        if (!(fluid.getType() instanceof LavaFluid) || !fluid.isSource() && fluid.getAmount() <= (world.dimensionType().ultraWarm() ? 1 : 2)) {
            return false;
        }
        BlockState below = world.getBlockState(pos.below());
        return !letsLavaIn(below) && (fluid.isSource() || !isLava(world, pos.below())); // it goes down first
    }

    private static boolean letsLavaIn(BlockState state) {
        return state.isAir() || !state.blocksMotion() && state.getFluidState().isEmpty()
                && !(state.getBlock() instanceof DoorBlock || state.getBlock() instanceof SignBlock || state.getBlock() instanceof LadderBlock);
    }

    private static boolean isLava(Level world, BlockPos pos) {
        return world.getFluidState(pos).getType() instanceof LavaFluid;
    }

    private static boolean isFire(Level world, BlockPos pos) {
        return world.getBlockState(pos).getBlock() instanceof BaseFireBlock;
    }

    private static boolean isHot(Level world, BlockPos feet) {
        return isLava(world, feet) || isFire(world, feet) || isLava(world, feet.above()) || isFire(world, feet.above());
    }

    static boolean isSafe(IPlayerContext ctx, BetterBlockPos feet) {
        return !isHot(ctx.world(), feet) && MovementHelper.canWalkOn(ctx, feet.below()) && MovementHelper.canWalkThrough(ctx, feet)
                && MovementHelper.canWalkThrough(ctx, feet.above()) && ctx.world().getBlockState(feet.below()).getBlock() != Blocks.MAGMA_BLOCK
                && !lavaIsComing(ctx.world(), feet);
    }

    /**
     * @return The blocks to walk through, without the first one unless that's where to stay. Empty if there's no way
     */
    static List<BetterBlockPos> findWay(IPlayerContext ctx, BetterBlockPos feet) {
        Map<BetterBlockPos, Double> costs = new HashMap<>();
        Map<BetterBlockPos, BetterBlockPos> cameFrom = new HashMap<>();
        PriorityQueue<BetterBlockPos> queue = new PriorityQueue<>(Comparator.comparingDouble(costs::get)); // a cost is final once it's in there
        costs.put(feet, 0D);
        queue.add(feet);
        BetterBlockPos best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        while (!queue.isEmpty()) {
            BetterBlockPos pos = queue.poll();
            double cost = costs.get(pos);
            if (cost >= bestCost) {
                break;
            }
            if (isSafe(ctx, pos) && cost + 2 * tooClose(ctx.world(), pos) < bestCost) {
                best = pos;
                bestCost = cost + 2 * tooClose(ctx.world(), pos);
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BetterBlockPos next = step(ctx, pos, pos.relative(side));
                if (next == null || costs.containsKey(next) || Math.abs(next.x - feet.x) + Math.abs(next.z - feet.z) > MOST_STEPS) {
                    continue;
                }
                costs.put(next, cost + 1 + Math.abs(next.y - pos.y) + (isHot(ctx.world(), next) ? 6 : 0));
                cameFrom.put(next, pos);
                queue.add(next);
            }
        }
        if (best == null) {
            return Collections.emptyList();
        }
        LinkedList<BetterBlockPos> way = new LinkedList<>();
        way.add(best);
        while (cameFrom.containsKey(way.getFirst()) && !cameFrom.get(way.getFirst()).equals(feet)) {
            way.addFirst(cameFrom.get(way.getFirst()));
        }
        return way;
    }

    private static int tooClose(Level world, BetterBlockPos feet) {
        int closest = KEEP_AWAY;
        for (int x = 1 - KEEP_AWAY; x < KEEP_AWAY; x++) {
            for (int z = 1 - KEEP_AWAY; z < KEEP_AWAY; z++) {
                for (int y = 0; y <= 2; y++) {
                    int distance = Math.abs(x) + Math.abs(z);
                    if (distance < closest && isLava(world, feet.offset(x, y, z))) {
                        closest = distance;
                    }
                }
            }
        }
        return KEEP_AWAY - closest;
    }

    // where we stand after a step to there, or null
    private static BetterBlockPos step(IPlayerContext ctx, BetterBlockPos from, BetterBlockPos to) {
        if (!isOpen(ctx, to.above())) {
            return null;
        }
        if (!isOpen(ctx, to)) {
            return isOpen(ctx, from.above(2)) && isOpen(ctx, to.above(2)) && MovementHelper.canWalkOn(ctx, to) ? to.above() : null;
        }
        if (MovementHelper.canWalkOn(ctx, to.below())) {
            return to;
        }
        return isOpen(ctx, to.below()) && MovementHelper.canWalkOn(ctx, to.below(2)) ? to.below() : null;
    }

    private static boolean isOpen(IPlayerContext ctx, BetterBlockPos pos) {
        return MovementHelper.canWalkThrough(ctx, pos) || isLava(ctx.world(), pos) || isFire(ctx.world(), pos);
    }
}
