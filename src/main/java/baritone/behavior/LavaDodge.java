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
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.stream.Collectors;

/**
 * While we stand and think, in a pause, or in front of what we build or dig, lava can flow onto our block. A search from in
 * there takes its time and finds nothing, two seconds are enough to die, and we swim slower than it flows. So this looks for
 * a place that it doesn't get to, to go to before it's here. Never over an edge, one block down at the most
 */
final class LavaDodge {

    private static final int MOST_STEPS = 14;
    private static final int FAR = MOST_STEPS + 7; // lava from there gets to where we'd go
    private static final int HIGH = 12;
    private static final int STEP = 6; // ticks
    private static final int NEVER = Integer.MAX_VALUE;
    private static final int MARGIN = 60; // ticks, too
    private static final byte OPEN = 2; // lava can flow through there
    private static final byte HOLE = 4; // and down from there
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
     * Where lava comes in next and touches us, which can be the block beside our own when we stand at the edge
     */
    static BetterBlockPos whereItComes(IPlayerContext ctx) {
        for (BetterBlockPos pos : whereWeStand(ctx)) {
            if (lavaIsComing(ctx.world(), pos)) {
                return pos;
            }
        }
        return null;
    }

    /**
     * The same, but a while before
     */
    static BetterBlockPos whereItGetsTo(IPlayerContext ctx, Long2IntOpenHashMap arrival, int ticks) {
        for (BetterBlockPos pos : whereWeStand(ctx)) {
            if (comesTo(arrival, pos) <= ticks) {
                return pos;
            }
        }
        return null;
    }

    private static List<BetterBlockPos> whereWeStand(IPlayerContext ctx) {
        AABB box = ctx.player().getBoundingBox().deflate(0.001);
        BetterBlockPos feet = ctx.playerFeet();
        return BlockPos.betweenClosedStream(BlockPos.containing(box.minX, feet.y, box.minZ), BlockPos.containing(box.maxX, feet.y, box.maxZ))
                .map(BetterBlockPos::new).collect(Collectors.toList());
    }

    /**
     * @param times when we get to each of these
     * @return Whether lava is there first, or soon after us. We may be slower than we think, or have to wait at the end
     */
    static boolean cutsOff(Long2IntOpenHashMap arrival, List<BetterBlockPos> way, double[] times) {
        int here = comesNear(arrival, way.get(0), false);
        for (int i = 0; i < times.length; i++) {
            int comes = comesNear(arrival, way.get(i), i == way.size() - 1);
            // on a way that leads off from it we're better off than here
            boolean leaves = i < times.length - 1 && comes - times[i] >= here && comes > times[i + 1] + MARGIN / 3;
            if (comes <= times[i] + MARGIN && !leaves) {
                return true;
            }
        }
        return false;
    }

    private static int comesNear(Long2IntOpenHashMap arrival, BetterBlockPos pos, boolean stops) {
        int first = comesTo(arrival, pos);
        for (Direction side : Direction.Plane.HORIZONTAL) { // it can fall down right beside us, and we stick out
            for (BetterBlockPos beside : new BetterBlockPos[]{pos.relative(side), pos.relative(side).above()}) {
                int comes = arrival.get(beside.asLong());
                if (comes > 0 || stops) { // past what is there already we do walk, but we don't stop there
                    first = Math.min(first, comes);
                }
            }
        }
        return first;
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
                if (spreads(world, pos.relative(side)) && goesTo(world, pos.relative(side), side.getOpposite())) {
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

    /**
     * With a hole close by it only flows there and stays that way, however long we wait on its other sides
     */
    private static boolean goesTo(Level world, BlockPos lava, Direction to) {
        return (sidesToFlowTo(lava, world.dimensionType().ultraWarm() ? 4 : 2, new Long2ByteOpenHashMap(), world) & 1 << to.get2DDataValue()) != 0;
    }

    /**
     * As the game does it: of the sides that it can flow to, those with the shortest way to a hole. All of them if there's none
     *
     * @param known what was asked about already
     * @return a bit for each of the four sides
     */
    private static int sidesToFlowTo(BlockPos lava, int farthest, Long2ByteOpenHashMap known, Level world) {
        int open = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if ((look(world, lava.relative(side), known) & OPEN) != 0) {
                open |= 1 << side.get2DDataValue();
            }
        }
        if (Integer.bitCount(open) < 2) {
            return open;
        }
        // all four at once, a step at a time, each with a bit for the side that it set out to
        Map<BlockPos, Integer> edge = new HashMap<>();
        Map<BlockPos, Integer> seen = new HashMap<>();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if ((open & 1 << side.get2DDataValue()) != 0) {
                edge.put(lava.relative(side), 1 << side.get2DDataValue());
            }
        }
        for (int steps = 0; steps <= farthest && !edge.isEmpty(); steps++) {
            int found = 0;
            Map<BlockPos, Integer> next = new HashMap<>();
            for (Map.Entry<BlockPos, Integer> entry : edge.entrySet()) {
                BlockPos pos = entry.getKey();
                int fresh = entry.getValue() & ~seen.getOrDefault(pos, 0);
                if (fresh == 0) {
                    continue;
                }
                seen.merge(pos, fresh, (a, b) -> a | b);
                if ((look(world, pos, known) & HOLE) != 0) {
                    found |= fresh;
                }
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if ((look(world, pos.relative(side), known) & OPEN) != 0) {
                        next.merge(pos.relative(side), fresh, (a, b) -> a | b);
                    }
                }
            }
            if (found != 0) {
                return found;
            }
            edge = next;
        }
        return open;
    }

    private static int look(Level world, BlockPos pos, Long2ByteOpenHashMap known) {
        long key = pos.asLong();
        byte is = known.get(key);
        if (is == 0) {
            BlockState state = world.getBlockState(pos);
            is = 1;
            if (letsLavaIn(state) || isLava(world, pos) && !world.getFluidState(pos).isSource()) {
                is |= OPEN;
                if (letsLavaIn(world.getBlockState(pos.below())) || isLava(world, pos.below())) {
                    is |= HOLE;
                }
            }
            known.put(key, is);
        }
        return is;
    }

    private static boolean letsLavaIn(BlockState state) {
        return state.isAir() || !state.blocksMotion() && state.getFluidState().isEmpty()
                && !(state.getBlock() instanceof DoorBlock || state.getBlock() instanceof SignBlock || state.getBlock() instanceof LadderBlock);
    }

    private static boolean isFire(Level world, BlockPos pos) {
        return world.getBlockState(pos).getBlock() instanceof BaseFireBlock;
    }

    private static boolean isHot(Level world, BlockPos feet) {
        return isLava(world, feet) || isFire(world, feet) || isLava(world, feet.above()) || isFire(world, feet.above());
    }

    /**
     * Whether we can stand there without burning, for now
     */
    static boolean isDry(IPlayerContext ctx, BetterBlockPos feet) {
        return !isHot(ctx.world(), feet) && MovementHelper.canWalkOn(ctx, feet.below()) && MovementHelper.canWalkThrough(ctx, feet)
                && MovementHelper.canWalkThrough(ctx, feet.above()) && ctx.world().getBlockState(feet.below()).getBlock() != Blocks.MAGMA_BLOCK;
    }

    /**
     * Whether lava beside there can flow in now, or down from above
     */
    static boolean letsOut(Level world, BlockPos pos, BlockState now) {
        if (!letsLavaIn(now)) {
            return false;
        }
        for (Direction side : Direction.values()) {
            if (side != Direction.DOWN && isLava(world, pos.relative(side))) {
                return true;
            }
        }
        return false;
    }

    static boolean isLava(Level world, BlockPos pos) {
        return world.getFluidState(pos).getType() instanceof LavaFluid;
    }

    /**
     * Where the lava around here gets to in what time, as it flows by itself
     *
     * @return Ticks by position, 0 where it already is
     */
    static Long2IntOpenHashMap spread(Level world, BlockPos feet) {
        boolean fast = world.dimensionType().ultraWarm();
        int dropOff = fast ? 1 : 2;
        Long2IntOpenHashMap arrival = new Long2IntOpenHashMap();
        arrival.defaultReturnValue(NEVER);
        Long2IntOpenHashMap amounts = new Long2IntOpenHashMap();
        Long2ByteOpenHashMap known = new Long2ByteOpenHashMap();
        int farthest = fast ? 4 : 2;
        int lowest = feet.getY() - 3 * MOST_STEPS; // whatever is down there, we don't go there
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-FAR, -MOST_STEPS / 2, -FAR), feet.offset(FAR, HIGH, FAR))) {
            FluidState fluid = world.getFluidState(pos);
            if (fluid.getType() instanceof LavaFluid) {
                arrival.put(pos.asLong(), 0);
                amounts.put(pos.asLong(), fluid.isSource() ? 8 : fluid.getValue(FlowingFluid.FALLING) ? 7 + dropOff : fluid.getAmount());
                queue.add(pos.immutable());
            }
        }
        while (!queue.isEmpty()) {
            BlockPos pos = queue.poll();
            int then = arrival.get(pos.asLong()) + (fast ? 10 : 30);
            int amount = amounts.get(pos.asLong());
            BlockPos below = pos.below();
            boolean falls = letsLavaIn(world.getBlockState(below));
            if (falls && below.getY() >= lowest) {
                flowTo(below, 7 + dropOff, then, arrival, amounts, queue);
            }
            if (falls || amount <= dropOff || isLava(world, below) && !world.getFluidState(pos).isSource()) {
                continue;
            }
            int sides = sidesToFlowTo(pos, farthest, known, world);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(side);
                if ((sides & 1 << side.get2DDataValue()) != 0 && Math.abs(next.getX() - feet.getX()) <= FAR && Math.abs(next.getZ() - feet.getZ()) <= FAR && letsLavaIn(world.getBlockState(next))) {
                    flowTo(next, amount - dropOff, then, arrival, amounts, queue);
                }
            }
        }
        return arrival;
    }

    private static void flowTo(BlockPos pos, int amount, int then, Long2IntOpenHashMap arrival, Long2IntOpenHashMap amounts, ArrayDeque<BlockPos> queue) {
        long key = pos.asLong();
        if (amounts.get(key) < amount) {
            amounts.put(key, amount);
            arrival.put(key, Math.min(then, arrival.get(key)));
            queue.add(pos);
        }
    }

    private static int comesTo(Long2IntOpenHashMap arrival, BetterBlockPos feet) {
        return Math.min(arrival.get(feet.asLong()), arrival.get(feet.above().asLong()));
    }

    /**
     * To the nearest place that no lava gets to, and out of its way in time. If it gets everywhere, to where that takes it
     * longest
     *
     * @return The blocks to walk through, without the first one unless that's where to stay. Empty if there's no way
     */
    static List<BetterBlockPos> findWay(IPlayerContext ctx, BetterBlockPos feet) {
        Long2IntOpenHashMap arrival = spread(ctx.world(), feet);
        Map<BetterBlockPos, Integer> costs = new HashMap<>();
        Map<BetterBlockPos, BetterBlockPos> cameFrom = new HashMap<>();
        PriorityQueue<BetterBlockPos> queue = new PriorityQueue<>(Comparator.comparingInt(costs::get)); // a cost is final once it's in there
        costs.put(feet, 0);
        queue.add(feet);
        BetterBlockPos best = null;
        int bestCost = Integer.MAX_VALUE;
        boolean inIt = isHot(ctx.world(), feet) || burns(ctx);
        while (!queue.isEmpty()) {
            BetterBlockPos pos = queue.poll();
            int cost = costs.get(pos);
            if (cost >= bestCost) {
                break;
            }
            int comes = comesTo(arrival, pos);
            int toStay = cost + 2 * STEP * tooClose(ctx.world(), pos) + (comes == NEVER ? 0 : 1000 - Math.min(comes, 500));
            if (toStay < bestCost && comes > cost && isDry(ctx, pos)) {
                best = pos;
                bestCost = toStay;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BetterBlockPos next = step(ctx, pos, pos.relative(side));
                if (next == null || costs.containsKey(next) || Math.abs(next.x - feet.x) + Math.abs(next.z - feet.z) > MOST_STEPS) {
                    continue;
                }
                int there = cost + STEP * (1 + Math.abs(next.y - pos.y));
                boolean burns = isHot(ctx.world(), next) || comesTo(arrival, next) <= there;
                if (burns && !inIt) {
                    continue; // to touch it once is nearly enough to die
                }
                costs.put(next, there + (burns ? 6 * STEP : 0));
                cameFrom.put(next, pos);
                queue.add(next);
            }
        }
        if (best == null || best.equals(feet) && bestCost >= 500) { // no use in going anywhere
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

    // doors and gates get opened on a path, not by just walking there
    private static boolean isOpen(IPlayerContext ctx, BetterBlockPos pos) {
        BlockState state = ctx.world().getBlockState(pos);
        if ((state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock) && !state.getValue(BlockStateProperties.OPEN)) {
            return false;
        }
        return MovementHelper.canWalkThrough(ctx, pos) || isLava(ctx.world(), pos) || isFire(ctx.world(), pos);
    }
}
