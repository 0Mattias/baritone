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
import baritone.api.Settings;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.VecUtils;
import baritone.api.utils.input.Input;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.PlacedBlocks;
import com.google.common.collect.ImmutableSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class MovementAscend extends Movement {

    private int ticksWithoutPlacement = 0;

    public MovementAscend(IBaritone baritone, BetterBlockPos src, BetterBlockPos dest) {
        super(baritone, src, dest, new BetterBlockPos[]{dest, src.above(2), dest.above()}, dest.below());
    }

    @Override
    public void reset() {
        super.reset();
        ticksWithoutPlacement = 0;
    }

    @Override
    public double calculateCost(CalculationContext context) {
        return cost(context, src.x, src.y, src.z, dest.x, dest.z);
    }

    @Override
    protected Set<BetterBlockPos> calculateValidPositions() {
        BetterBlockPos prior = new BetterBlockPos(src.subtract(getDirection()).above()); // sometimes we back up to place the block, also sprint ascends, also skip descend to straight ascend
        return ImmutableSet.of(src,
                src.above(),
                dest,
                prior,
                prior.above()
        );
    }

    @Override
    public Set<BetterBlockPos> getValidPositions() {
        Set<BetterBlockPos> valid = super.getValidPositions();
        BetterBlockPos feet = ctx.playerFeet();
        if (!inStairBelow(feet, src) && !inStairBelow(feet, dest)) {
            return valid;
        }
        // or else the path goes back to where it left that stair, and has us climb it again, for ever
        return ImmutableSet.<BetterBlockPos>builder().addAll(valid).add(feet).build();
    }

    /**
     * Whether the feet are in the stair that is the floor of pos. That's where the low half of a stair has them
     */
    private boolean inStairBelow(BetterBlockPos feet, BetterBlockPos pos) {
        return feet.y == pos.y - 1 && feet.x == pos.x && feet.z == pos.z
                && BlockStateInterface.getBlock(ctx, feet) instanceof StairBlock;
    }

    public static double cost(CalculationContext context, int x, int y, int z, int destX, int destZ) {
        BlockState toPlace = context.get(destX, y, destZ);
        double additionalPlacementCost = 0;
        if (toPlace.getBlock() == Blocks.SCAFFOLDING) {
            return COST_INF; // it only holds us from above. from the side we'd walk into it
        }
        if (!MovementHelper.canWalkOn(context, destX, y, destZ, toPlace)) {
            additionalPlacementCost = context.costOfPlacingAhead(destX, y, destZ, toPlace);
            if (additionalPlacementCost >= COST_INF) {
                return COST_INF;
            }
            if (!MovementHelper.isReplaceable(destX, y, destZ, toPlace, context.bsi)) {
                return COST_INF;
            }
            boolean foundPlaceOption = false;
            for (int i = 0; i < 5; i++) {
                int againstX = destX + HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP[i].getStepX();
                int againstY = y + HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP[i].getStepY();
                int againstZ = destZ + HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP[i].getStepZ();
                if (againstX == x && againstZ == z) { // we might be able to backplace now, but it doesn't matter because it will have been broken by the time we'd need to use it
                    continue;
                }
                if (MovementHelper.canPlaceAgainst(context, againstX, againstY, againstZ)) {
                    foundPlaceOption = true;
                    break;
                }
            }
            if (!foundPlaceOption) { // didn't find a valid place =(
                return COST_INF;
            }
        }
        BlockState srcUp2 = context.get(x, y + 2, z); // used lower down anyway
        if (context.get(x, y + 3, z).getBlock() instanceof FallingBlock && (MovementHelper.canWalkThrough(context, x, y + 1, z) || !(srcUp2.getBlock() instanceof FallingBlock))) {//it would fall on us and possibly suffocate us
            // HOWEVER, we assume that we're standing in the start position
            // that means that src and src.up(1) are both air
            // maybe they aren't now, but they will be by the time this starts
            // if the lower one is can't walk through and the upper one is falling, that means that by standing on src
            // (the presupposition of this Movement)
            // we have necessarily already cleared the entire FallingBlock stack
            // on top of our head

            // as in, if we have a block, then two FallingBlocks on top of it
            // and that block is x, y+1, z, and we'd have to clear it to even start this movement
            // we don't need to worry about those FallingBlocks because we've already cleared them
            return COST_INF;
            // you may think we only need to check srcUp2, not srcUp
            // however, in the scenario where glitchy world gen where unsupported sand / gravel generates
            // it's possible srcUp is AIR from the start, and srcUp2 is falling
            // and in that scenario, when we arrive and break srcUp2, that lets srcUp3 fall on us and suffocate us
        }
        BlockState srcDown = context.get(x, y - 1, z);
        if (MovementHelper.isClimbable(srcDown.getBlock()) || srcDown.getBlock() == Blocks.SCAFFOLDING && !MovementHelper.canWalkOn(context, destX, y, destZ, toPlace)) { // we sneak to place, and sink into that
            return COST_INF;
        }
        // we can jump from soul sand, but not from a bottom slab
        boolean jumpingFromBottomSlab = MovementHelper.isBottomSlab(srcDown);
        boolean jumpingToBottomSlab = MovementHelper.isBottomSlab(toPlace);
        if (jumpingFromBottomSlab && !jumpingToBottomSlab) {
            return COST_INF;// the only thing we can ascend onto from a bottom slab is another bottom slab
        }
        double walk;
        if (jumpingToBottomSlab) {
            if (jumpingFromBottomSlab) {
                walk = Math.max(JUMP_ONE_BLOCK_COST, WALK_ONE_BLOCK_COST); // we hit space immediately on entering this action
                walk += context.jumpPenalty;
            } else {
                walk = WALK_ONE_BLOCK_COST; // we don't hit space we just walk into the slab
            }
        } else {
            // jumpingFromBottomSlab must be false
            if (toPlace.is(Blocks.SOUL_SAND)) {
                walk = WALK_ONE_OVER_SOUL_SAND_COST;
            } else if (toPlace.is(Blocks.MAGMA_BLOCK)) {
                if (context.frostWalker == 0) {
                    walk = SNEAK_ONE_BLOCK_COST;
                } else {
                    walk = WALK_ONE_BLOCK_COST;
                }
            } else {
                walk = Math.max(JUMP_ONE_BLOCK_COST, WALK_ONE_BLOCK_COST);
            }
            walk += context.jumpPenalty;
        }

        if (context.getBlock(destX, y + 1, destZ) == Blocks.DAYLIGHT_DETECTOR && context.getBlock(x, y, z) != Blocks.DAYLIGHT_DETECTOR) {
            return COST_INF; // that's 1.375 up, too high to jump
        }
        if (MovementHelper.isBetterNotSteppedOn(context.getBlock(destX, y + 1, destZ)) && MovementHelper.canWalkThrough(context, destX, y + 1, destZ)) {
            return COST_INF; // as high as that, and it stays there
        }

        double totalCost = walk + additionalPlacementCost;
        totalCost += MovementHelper.costOfLowObstacles(context, x, y, z, destX, y + 1, destZ);
        // start with srcUp2 since we already have its state
        // includeFalling isn't needed because of the falling check above -- if srcUp3 is falling we will have already exited with COST_INF if we'd actually have to break it
        totalCost += MovementHelper.getMiningDurationTicks(context, x, y + 2, z, srcUp2, false);
        if (MovementHelper.isLidOnWater(srcUp2.getBlock()) && MovementHelper.isWater(context.get(x, y + 1, z)) && MovementHelper.isWater(context.get(x, y, z))) {
            totalCost += MovementHelper.costOfLid(context, x, y + 2, z, srcUp2);
        }
        if (totalCost >= COST_INF) {
            return COST_INF;
        }
        totalCost += MovementHelper.getMiningDurationTicks(context, destX, y + 1, destZ, false);
        if (totalCost >= COST_INF) {
            return COST_INF;
        }
        totalCost += MovementHelper.getMiningDurationTicks(context, destX, y + 2, destZ, true);
        return totalCost;
    }

    @Override
    public MovementState updateState(MovementState state) {
        BetterBlockPos feet = ctx.playerFeet();
        if (feet.y < src.y && !inStairBelow(feet, src)) {
            // this check should run even when in preparing state (breaking blocks)
            return state.setStatus(MovementStatus.UNREACHABLE);
        }
        super.updateState(state);
        // TODO incorporate some behavior from ActionClimb (specifically how it waited until it was at most 1.2 blocks away before starting to jump
        // for efficiency in ascending minimal height staircases, which is just repeated MovementAscend, so that it doesn't bonk its head on the ceiling repeatedly)
        if (state.getStatus() != MovementStatus.RUNNING) {
            return state;
        }

        if (ctx.playerFeet().equals(dest) || ctx.playerFeet().equals(dest.offset(getDirection().below()))) {
            return state.setStatus(MovementStatus.SUCCESS);
        }

        if (!MovementHelper.openDoors(ctx, state, src.above(), dest) || !MovementHelper.openGates(ctx, state, src, dest)) {
            return state;
        }

        PlacedBlocks placedBlocks = ((PathingBehavior) baritone.getPathingBehavior()).getPlacedBlocks();
        BlockState jumpingOnto = BlockStateInterface.get(ctx, positionToPlace);
        if (!MovementHelper.canWalkOn(ctx, positionToPlace, jumpingOnto)) {
            if (isRefused(positionToPlace)) {
                return state.setStatus(MovementStatus.UNREACHABLE);
            }
            ticksWithoutPlacement++;
            placedBlocks.aboutToPlace(positionToPlace);
            if (MovementHelper.attemptToPlaceABlock(state, baritone, dest.below(), false, true) == PlaceResult.READY_TO_PLACE) {
                state.setInput(Input.SNEAK, true);
                if (ctx.player().isCrouching()) {
                    state.setInput(Input.CLICK_RIGHT, true);
                }
            }
            if (ticksWithoutPlacement > 10) {
                // After 10 ticks without placement, we might be standing in the way, move back
                Optional<Rotation> plant = plantInTheWay();
                if (plant.isPresent()) {
                    state.setTarget(new MovementState.MovementTarget(plant.get(), true));
                    state.setInput(Input.CLICK_RIGHT, false);
                    state.setInput(Input.CLICK_LEFT, ctx.isLookingAt(src));
                    return state;
                }
                state.setInput(Input.MOVE_BACK, true);
                state.setInput(Input.SNEAK, true); // there can be a drop behind us
            }

            return state;
        }
        if (placedBlocks.mustWaitFor(positionToPlace)) {
            return state.setInput(Input.SNEAK, true); // so far only we say that it's there, the server may take it back
        }
        if (ctx.playerFeet().equals(src) && ctx.player().onGround()) {
            double drift = driftTowardsLava();
            if (drift > 0.17) {
                MovementHelper.moveTowards(ctx, state, src);
                return state;
            }
            if (drift > -1 && lateralMotionTowardsLava() > 0.03) {
                return state; // comes to a stop first. in the air it would go on and on
            }
        }
        MovementHelper.moveTowards(ctx, state, dest);

        // the magma that we jump off burns us too, and once more if we fall back onto it
        state.setInput(Input.SNEAK, Baritone.settings().allowWalkOnMagmaBlocks.value && !ctx.player().isInWater() // there it takes the lift of the jump away
                && (jumpingOnto.is(Blocks.MAGMA_BLOCK) || (ctx.player().onGround() || ctx.player().getDeltaMovement().y < 0) && MovementHelper.isSteppingOnMagma(ctx))
                && !MovementHelper.hasFrostWalker(ctx));

        // off soul sand, mud or a chest the slab is higher than the 0.6 we can step up
        if (MovementHelper.isBottomSlab(jumpingOnto) && !MovementHelper.isBottomSlab(BlockStateInterface.get(ctx, src.below())) && ctx.player().position().y >= src.y - 0.1) {
            return state; // don't jump while walking from a non double slab into a bottom slab
        }

        if (Baritone.settings().assumeStep.value || ctx.playerFeet().equals(src.above())) {
            // no need to hit space if we're already jumping
            return state;
        }

        int xAxis = Math.abs(src.getX() - dest.getX()); // either 0 or 1
        int zAxis = Math.abs(src.getZ() - dest.getZ()); // either 0 or 1
        double flatDistToNext = xAxis * Math.abs((dest.getX() + 0.5D) - ctx.player().position().x) + zAxis * Math.abs((dest.getZ() + 0.5D) - ctx.player().position().z);
        double sideDist = zAxis * Math.abs((dest.getX() + 0.5D) - ctx.player().position().x) + xAxis * Math.abs((dest.getZ() + 0.5D) - ctx.player().position().z);

        double lateralMotion = xAxis * ctx.player().getDeltaMovement().z + zAxis * ctx.player().getDeltaMovement().x;
        if (Math.abs(lateralMotion) > 0.1) {
            return state;
        }

        if (headBonkClear()) {
            return state.setInput(Input.JUMP, true);
        }

        if (flatDistToNext > 1.2 || sideDist > 0.2) {
            return state;
        }

        // Once we are pointing the right way and moving, start jumping
        // This is slightly more efficient because otherwise we might start jumping before moving, and fall down without moving onto the block we want to jump onto
        // Also wait until we are close enough, because we might jump and hit our head on an adjacent block
        return state.setInput(Input.JUMP, true);
    }

    /**
     * How far over on the side of lava or the like we'd come to a stop, measured from the middle of our own block. Around a
     * corner we get here with the speed of the way before, and a jump takes that along
     *
     * @return -1 if there's nothing like that beside the step
     */
    private double driftTowardsLava() {
        double drift = -1;
        Vec3 offset = ctx.player().position().subtract(VecUtils.getBlockPosCenter(src));
        for (Direction side : sidesWithLava()) {
            drift = Math.max(drift, (offset.x + 1.2 * ctx.player().getDeltaMovement().x) * side.getStepX() + (offset.z + 1.2 * ctx.player().getDeltaMovement().z) * side.getStepZ());
        }
        return drift;
    }

    private double lateralMotionTowardsLava() {
        double fastest = 0;
        for (Direction side : sidesWithLava()) {
            fastest = Math.max(fastest, ctx.player().getDeltaMovement().x * side.getStepX() + ctx.player().getDeltaMovement().z * side.getStepZ());
        }
        return fastest;
    }

    private List<Direction> sidesWithLava() {
        List<Direction> sides = new ArrayList<>(2);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (side.getStepX() != 0 == (dest.x == src.x) && Stream.of(src.above(), src.above(2), dest, dest.above()).anyMatch(pos -> MovementHelper.hurtsToTouch(ctx, pos.relative(side)))) {
                sides.add(side);
            }
        }
        return sides;
    }

    public boolean headBonkClear() {
        BetterBlockPos startUp = src.above(2);
        for (int i = 0; i < 4; i++) {
            BetterBlockPos check = startUp.relative(Direction.from2DDataValue(i));
            if (!MovementHelper.canWalkThrough(ctx, check)) {
                // We might bonk our head
                return false;
            }
        }
        return true;
    }

    /**
     * We don't notice the grass that we stand in, but all we look at down there is behind it
     */
    private Optional<Rotation> plantInTheWay() {
        if (!isPlantInTheWay(BlockStateInterface.get(ctx, src))) {
            return Optional.empty();
        }
        return RotationUtils.reachable(ctx, src, ctx.playerController().getBlockReachDistance());
    }

    static boolean isPlantInTheWay(BlockState atOurFeet) {
        Settings settings = Baritone.settings();
        return settings.allowBreak.value && atOurFeet.getBlock() instanceof VegetationBlock && atOurFeet.getBlock().defaultDestroyTime() == 0
                && !settings.blocksToAvoidBreaking.value.contains(atOurFeet.getBlock()) && !settings.blocksToDisallowBreaking.value.contains(atOurFeet.getBlock());
    }

    @Override
    public boolean safeToCancel(MovementState state) {
        // if we had to place, don't allow pause
        return state.getStatus() != MovementStatus.RUNNING || ticksWithoutPlacement == 0;
    }
}
