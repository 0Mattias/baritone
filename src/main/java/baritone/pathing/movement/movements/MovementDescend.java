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

package baritone.pathing.movement.movements;

import baritone.Baritone;
import baritone.api.IBaritone;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.MutableMoveResult;
import com.google.common.collect.ImmutableSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

public class MovementDescend extends Movement {

    /**
     * Coming down on farmland turns it to dirt more often than not, already from one block up, and the crop is gone.
     * Worth a detour of about ten blocks, but not worth giving up a field that has no other way in.
     */
    static final double TRAMPLE_COST = 40;

    private int numTicks = 0;
    public boolean forceSafeMode = false;

    public MovementDescend(IBaritone baritone, BetterBlockPos start, BetterBlockPos end) {
        super(baritone, start, end, new BetterBlockPos[]{end.above(2), end.above(), end}, end.below());
    }

    @Override
    public void reset() {
        super.reset();
        numTicks = 0;
        forceSafeMode = false;
    }

    /**
     * Called by PathExecutor if needing safeMode can only be detected with knowledge about the next movement
     */
    public void forceSafeMode() {
        forceSafeMode = true;
    }

    @Override
    public double calculateCost(CalculationContext context) {
        MutableMoveResult result = new MutableMoveResult();
        cost(context, src.x, src.y, src.z, dest.x, dest.z, result);
        if (result.y != dest.y) {
            return COST_INF; // doesn't apply to us, this position is a fall not a descend
        }
        return result.cost;
    }

    @Override
    protected Set<BetterBlockPos> calculateValidPositions() {
        return ImmutableSet.of(src, dest.above(), dest);
    }

    public static void cost(CalculationContext context, int x, int y, int z, int destX, int destZ, MutableMoveResult res) {
        double totalCost = 0;
        BlockState destDown = context.get(destX, y - 1, destZ);
        totalCost += MovementHelper.getMiningDurationTicks(context, destX, y - 1, destZ, destDown, false);
        if (totalCost >= COST_INF) {
            return;
        }
        totalCost += MovementHelper.getMiningDurationTicks(context, destX, y, destZ, false);
        if (totalCost >= COST_INF) {
            return;
        }
        totalCost += MovementHelper.getMiningDurationTicks(context, destX, y + 1, destZ, true); // only the top block in the 3 we need to mine needs to consider the falling blocks above
        if (totalCost >= COST_INF) {
            return;
        }

        Block fromDown = context.get(x, y - 1, z).getBlock();
        if (MovementHelper.isClimbable(fromDown) || destDown.getBlock() == Blocks.SCAFFOLDING) { // we'd end up on top of that
            return;
        }

        // A
        //SA
        // A
        // B
        // C
        // D
        //if S is where you start, B needs to be air for a movementfall
        //A is plausibly breakable by either descend or fall
        //C, D, etc determine the length of the fall

        double lowObstacles = MovementHelper.costOfLowObstacles(context, x, y, z, destX, y - 1, destZ);
        if (lowObstacles >= COST_INF) {
            return;
        }

        BlockState below = context.get(destX, y - 2, destZ);
        if (!MovementHelper.canWalkOn(context, destX, y - 2, destZ, below)) {
            if (lowObstacles != 0) {
                return; // a fall doesn't break what we stand on
            }
            dynamicFallCost(context, x, y, z, destX, destZ, totalCost, below, res);
            if (context.mayPutStepsBelow && res.cost >= COST_INF && totalCost == 0) {
                costOfStepBelow(context, x, y, z, destX, destZ, below, res);
            }
            return;
        }

        if (destDown.getBlock() == Blocks.LADDER || destDown.getBlock() == Blocks.VINE) {
            return;
        }
        if (MovementHelper.canUseFrostWalker(context, destDown)) { // no need to check assumeWalkOnWater
            return; // the water will freeze when we try to walk into it
        }

        // we walk half the block plus 0.3 to get to the edge, then we walk the other 0.2 while simultaneously falling (math.max because of how it's in parallel)
        double walk = WALK_OFF_BLOCK_COST;
        if (fromDown == Blocks.SOUL_SAND) {
            // use this ratio to apply the soul sand speed penalty to our 0.8 block distance
            walk *= WALK_ONE_OVER_SOUL_SAND_COST / WALK_ONE_BLOCK_COST;
        }
        totalCost += lowObstacles + walk + Math.max(FALL_N_BLOCKS_COST[1], CENTER_AFTER_FALL_COST);
        if (below.getBlock() == Blocks.FARMLAND) {
            totalCost += TRAMPLE_COST;
        }
        res.x = destX;
        res.y = y - 1;
        res.z = destZ;
        res.cost = totalCost;
    }

    /**
     * Two down on a block that we put there from the edge, against the wall that we stand on or one beside it. See
     * {@link MovementFall}
     */
    private static void costOfStepBelow(CalculationContext context, int x, int y, int z, int destX, int destZ, BlockState below, MutableMoveResult res) {
        if (y - 4 < context.minY || !(below.getBlock() instanceof AirBlock) || !MovementHelper.canPlaceAgainst(context, x, y - 1, z)) {
            return;
        }
        BlockState there = context.get(destX, y - 3, destZ);
        if (!(there.getBlock() instanceof AirBlock)) {
            return;
        }
        boolean holds = false;
        for (Direction side : Direction.values()) {
            holds |= side != Direction.UP && MovementHelper.canPlaceAgainst(context, destX + side.getStepX(), y - 3 + side.getStepY(), destZ + side.getStepZ());
        }
        if (holds) {
            res.x = destX;
            res.y = y - 2;
            res.z = destZ;
            res.cost = context.costOfPlacingAt(destX, y - 3, destZ, there) + WALK_OFF_BLOCK_COST + SNEAK_ONE_BLOCK_COST / 2 + FALL_N_BLOCKS_COST[2];
        }
    }

    public static boolean dynamicFallCost(CalculationContext context, int x, int y, int z, int destX, int destZ, double frontBreak, BlockState below, MutableMoveResult res) {
        if (frontBreak != 0 && context.get(destX, y + 2, destZ).getBlock() instanceof FallingBlock) {
            // if frontBreak is 0 we can actually get through this without updating the falling block and making it actually fall
            // but if frontBreak is nonzero, we're breaking blocks in front, so don't let anything fall through this column,
            // and potentially replace the water we're going to fall into
            return false;
        }
        if (!MovementHelper.canWalkThrough(context, destX, y - 2, destZ, below) || MovementHelper.isBetterNotSteppedOn(below.getBlock())) {
            return false;
        }
        if (frontBreak == 0 && context.minFallHeight <= 3 && MovementHelper.isWater(below) && y - 3 >= context.minY && MovementHelper.isWater(context.get(destX, y - 3, destZ)) && MovementHelper.canWalkOn(context, destX, y - 3, destZ)) {
            // the surface of deep water, that's as far as we fall. from the next block down it looks like there's no way in
            // but not through something that we'd have to break. that can be the lid of a pool, with no way out of there
            res.x = destX;
            res.y = y - 2;
            res.z = destZ;
            res.cost = WALK_OFF_BLOCK_COST + FALL_N_BLOCKS_COST[2] + frontBreak;
            return false;
        }
        double costSoFar = 0;
        int effectiveStartHeight = y;
        for (int fallHeight = 3; true; fallHeight++) {
            int newY = y - fallHeight;
            if (newY < context.minY) {
                // when pathing in the end, where you could plausibly fall into the void
                // this check prevents it from getting the block at y=(below whatever the minimum height is) and crashing
                return false;
            }
            boolean reachedMinimum = fallHeight >= context.minFallHeight;
            BlockState ontoBlock = context.get(destX, newY, destZ);
            int unprotectedFallHeight = fallHeight - (y - effectiveStartHeight); // equal to fallHeight - y + effectiveFallHeight, which is equal to -newY + effectiveFallHeight, which is equal to effectiveFallHeight - newY
            double tentativeCost = WALK_OFF_BLOCK_COST + FALL_N_BLOCKS_COST[unprotectedFallHeight] + frontBreak + costSoFar;
            if (ontoBlock.getBlock() == Blocks.FARMLAND) {
                tentativeCost += TRAMPLE_COST;
            }
            if (reachedMinimum && MovementHelper.isWater(ontoBlock) && !MovementHelper.isWaterloggedSolidTop(ontoBlock) && !MovementHelper.isWaterloggedObstacle(ontoBlock)) {
                if (!MovementHelper.canWalkThrough(context, destX, newY, destZ, ontoBlock)) {
                    return false;
                }
                if (context.assumeWalkOnWater) {
                    return false; // TODO fix
                }
                if (MovementHelper.isFlowing(destX, newY, destZ, ontoBlock, context.bsi)) {
                    return false; // TODO flowing check required here?
                }
                if (!MovementHelper.canWalkOn(context, destX, newY - 1, destZ)) {
                    // we could punch right through the water into something else
                    return false;
                }
                // found a fall into water
                res.x = destX;
                res.y = newY;
                res.z = destZ;
                res.cost = tentativeCost;// TODO incorporate water swim up cost?
                return false;
            }
            if (reachedMinimum && context.allowFallIntoLava && MovementHelper.isLava(ontoBlock)) {
                // found a fall into lava
                res.x = destX;
                res.y = newY;
                res.z = destZ;
                res.cost = tentativeCost;
                return false;
            }
            if (unprotectedFallHeight <= 11 && MovementHelper.isClimbable(ontoBlock.getBlock())) {
                // if fall height is greater than or equal to 11, we don't actually grab on to vines or ladders. the more you know
                // this effectively "resets" our falling speed
                costSoFar += FALL_N_BLOCKS_COST[unprotectedFallHeight - 1];// we fall until the top of this block (not including this block)
                costSoFar += LADDER_DOWN_ONE_COST;
                effectiveStartHeight = newY;
                continue;
            }
            if (MovementHelper.isBetterNotSteppedOn(ontoBlock.getBlock())) {
                return false;
            }
            if (ontoBlock.getBlock() != Blocks.SCAFFOLDING && MovementHelper.canWalkThrough(context, destX, newY, destZ, ontoBlock)) {
                continue;
            }
            if (!MovementHelper.canWalkOn(context, destX, newY, destZ, ontoBlock)) {
                return false;
            }
            if (MovementHelper.isBottomSlab(ontoBlock)) {
                return false; // falling onto a half slab is really glitchy, and can cause more fall damage than we'd expect
            }
            if (reachedMinimum && unprotectedFallHeight <= context.maxFallHeightNoWater + 1) {
                // fallHeight = 4 means onto.up() is 3 blocks down, which is the max
                res.x = destX;
                res.y = newY + 1;
                res.z = destZ;
                res.cost = tentativeCost;
                return false;
            }
            if (reachedMinimum && context.hasWaterBucket && unprotectedFallHeight <= context.maxFallHeightBucket + 1 && MovementHelper.canPourWaterOnto(ontoBlock) && canUseBucket(context, y, destX, newY + 1, destZ)) {
                res.x = destX;
                res.y = newY + 1;// this is the block we're falling onto, so dest is +1
                res.z = destZ;
                res.cost = tentativeCost + context.placeBucketCost();
                return true;
            } else {
                return false;
            }
        }
    }

    /**
     * Whether a water bucket used while falling from startY down to this position leaves water here, or right above
     */
    private static boolean canUseBucket(CalculationContext context, int startY, int x, int y, int z) {
        BlockState state = context.get(x, y, z);
        Block block = state.getBlock();
        if (state.hasBlockEntity()
                || block instanceof ButtonBlock
                || block instanceof LeverBlock
                || block instanceof DiodeBlock
                || block instanceof RedStoneWireBlock
                || block instanceof FenceGateBlock) {
            return false; // the click presses or opens that, and the bucket stays full
        }
        // sugar cane, tall grass: that's all we'd see when looking down, until it's too late. from startY - 1 up we break
        // whatever is there. and a ladder stops the fall
        for (int above = y + 1; above <= y + 3 && above < startY - 1; above++) {
            Block hiding = context.getBlock(x, above, z);
            if (!(hiding instanceof AirBlock) && !MovementHelper.isClimbable(hiding)) {
                return false;
            }
        }
        // if there is a flower here, the water goes on top of that
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (context.getBlock(x + side.getStepX(), y, z + side.getStepZ()) == Blocks.SPONGE
                    || context.getBlock(x + side.getStepX(), y + 1, z + side.getStepZ()) == Blocks.SPONGE) {
                return false; // soaks it up
            }
        }
        return true;
    }

    @Override
    public MovementState updateState(MovementState state) {
        super.updateState(state);
        if (state.getStatus() != MovementStatus.RUNNING) {
            return state;
        }

        BlockPos playerFeet = ctx.playerFeet();
        BlockPos fakeDest = new BlockPos(dest.getX() * 2 - src.getX(), dest.getY(), dest.getZ() * 2 - src.getZ());
        if ((playerFeet.equals(dest) || playerFeet.equals(fakeDest)) && (MovementHelper.isLiquid(ctx, dest) || ctx.player().position().y - dest.getY() < 0.5) // lilypads
                && (ctx.player().onGround() || MovementHelper.isLiquid(ctx, dest) || !hurtsBehindDest() && !(forceSafeMode && edgeAfterDest()))) { // until we stand there's still some braking to do. but in deep water we never do
            // Wait until we're actually on the ground before saying we're done because sometimes we continue to fall if the next action starts immediately
            return state.setStatus(MovementStatus.SUCCESS);
            /* else {
                // System.out.println(player().position().y + " " + playerFeet.getY() + " " + (player().position().y - playerFeet.getY()));
            }*/
        }

        if (!MovementHelper.openDoors(ctx, state, src, dest.above()) || !MovementHelper.openGates(ctx, state, src, dest)) {
            return state;
        }

        if (playerFeet.getX() == src.x && playerFeet.getZ() == src.z && ctx.player().position().y > src.y + 0.1 && !ctx.player().onGround() && !ctx.player().isInWater()
                && (MovementHelper.isClimbable(BlockStateInterface.getBlock(ctx, src)) || MovementHelper.isClimbable(BlockStateInterface.getBlock(ctx, src.above())))) {
            return state; // up here our head hits the roof over the step, and whoever pushes against something climbs the vine, for ever
        }

        if (playerFeet.equals(src) && ctx.player().onGround() && MovementHelper.wouldBrush(ctx, src, dest, 3)) {
            MovementHelper.moveTowards(ctx, state, src);
            return state;
        }

        // sneaking holds us at the edge until we're nearly over it, and then we speed up right where safe mode has to turn around.
        // and it would hold us for ever above magma that we have yet to come down on
        state.setInput(Input.SNEAK, Baritone.settings().allowWalkOnMagmaBlocks.value && ctx.player().onGround() && ctx.world().getBlockState(ctx.playerFeet().below()).is(Blocks.MAGMA_BLOCK)
                && !MovementHelper.hasFrostWalker(ctx) && !somethingBadBehindDest());

        if (safeMode()) {
            double destX = (src.getX() + 0.5) * 0.17 + (dest.getX() + 0.5) * 0.83;
            double destZ = (src.getZ() + 0.5) * 0.17 + (dest.getZ() + 0.5) * 0.83;
            state.setTarget(new MovementState.MovementTarget(
                    RotationUtils.calcRotationFromVec3d(ctx.playerHead(),
                            new Vec3(destX, dest.getY(), destZ),
                            ctx.playerRotations()).withPitch(ctx.playerRotations().getPitch()),
                    false
            ));
            // off the edge at a walk we get a quarter of a block past the middle however hard we brake, and as we're wide
            // that's enough to touch what is behind there. so only a tap at a time
            Vec3 motion = ctx.player().getDeltaMovement();
            double ahead = motion.x * (dest.getX() - src.getX()) + motion.z * (dest.getZ() - src.getZ());
            state.setInput(Input.MOVE_FORWARD, !ctx.player().onGround() || ahead < 0.02 || !hurtsBehindDest());
            return state;
        }
        double diffX = ctx.player().position().x - (dest.getX() + 0.5);
        double diffZ = ctx.player().position().z - (dest.getZ() + 0.5);
        double ab = Math.sqrt(diffX * diffX + diffZ * diffZ);
        double x = ctx.player().position().x - (src.getX() + 0.5);
        double z = ctx.player().position().z - (src.getZ() + 0.5);
        double fromStart = Math.sqrt(x * x + z * z);

        if (!playerFeet.equals(dest) || ab > 0.25) {
            if (numTicks++ < 20 && fromStart < 1.25) {
                MovementHelper.moveTowards(ctx, state, fakeDest);
            } else {
                MovementHelper.moveTowards(ctx, state, dest);
            }
        }
        return state;
    }

    @Override
    protected boolean safeToCancel(MovementState state) {
        // with the keys let go in the air we'd slide on and over that edge
        return state.getStatus() != MovementStatus.RUNNING || ctx.player().onGround() || MovementHelper.isLiquid(ctx, ctx.playerFeet()) || !edgeAfterDest();
    }

    /**
     * Whether we'd fall, or walk into something bad, if we went on in the same direction after dest. One more step down
     * or water is fine
     */
    public boolean edgeAfterDest() {
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        int x = dest.x * 2 - src.x;
        int z = dest.z * 2 - src.z;
        for (int y = dest.y - 1; y >= dest.y - 2; y--) {
            BlockState floor = bsi.get0(x, y, z);
            if (MovementHelper.canWalkOn(bsi, x, y, z, floor) || MovementHelper.isWater(floor)) {
                return false;
            }
            if (!MovementHelper.canWalkThrough(bsi, x, y, z, floor)) {
                return true;
            }
        }
        return true;
    }

    public boolean safeMode() {
        if (forceSafeMode) {
            return true;
        }
        if (skipToAscend()) {
            // if dest extends into can't walk through, but the two above are can walk through, then we can overshoot and glitch in that weird way
            return true;
        }
        return somethingBadBehindDest();
    }

    private boolean somethingBadBehindDest() {
        // (dest - src) + dest is offset 1 more in the same direction
        // so it's the block we'd need to worry about running into if we decide to sprint straight through this descend
        BlockPos into = dest.subtract(src.below()).offset(dest);
        for (int y = 0; y <= 2; y++) { // we could hit any of the three blocks
            if (MovementHelper.avoidWalkingInto(BlockStateInterface.get(ctx, into.above(y)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The same without water, which most lakes have behind their first block. To touch that does no harm
     */
    private boolean hurtsBehindDest() {
        BlockPos into = dest.subtract(src.below()).offset(dest);
        for (int y = 0; y <= 2; y++) {
            BlockState state = BlockStateInterface.get(ctx, into.above(y));
            if (MovementHelper.avoidWalkingInto(state) && !MovementHelper.isWater(state)) {
                return true;
            }
        }
        return false;
    }

    public boolean skipToAscend() {
        BlockPos into = dest.subtract(src.below()).offset(dest);
        return !MovementHelper.canWalkThrough(ctx, new BetterBlockPos(into)) && MovementHelper.canWalkThrough(ctx, new BetterBlockPos(into).above()) && MovementHelper.canWalkThrough(ctx, new BetterBlockPos(into).above(2));
    }
}
