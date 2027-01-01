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
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.MutableMoveResult;
import com.google.common.collect.ImmutableSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MovementDiagonal extends Movement {

    private static final double SQRT_2 = Math.sqrt(2);

    public MovementDiagonal(IBaritone baritone, BetterBlockPos start, Direction dir1, Direction dir2, int dy) {
        this(baritone, start, start.relative(dir1), start.relative(dir2), dir2, dy);
        // super(start, start.offset(dir1).offset(dir2), new BlockPos[]{start.offset(dir1), start.offset(dir1).up(), start.offset(dir2), start.offset(dir2).up(), start.offset(dir1).offset(dir2), start.offset(dir1).offset(dir2).up()}, new BlockPos[]{start.offset(dir1).offset(dir2).down()});
    }

    private MovementDiagonal(IBaritone baritone, BetterBlockPos start, BetterBlockPos dir1, BetterBlockPos dir2, Direction drr2, int dy) {
        this(baritone, start, dir1.relative(drr2).above(dy), dir1, dir2);
    }

    private MovementDiagonal(IBaritone baritone, BetterBlockPos start, BetterBlockPos end, BetterBlockPos dir1, BetterBlockPos dir2) {
        super(baritone, start, end, new BetterBlockPos[]{dir1, dir1.above(), dir2, dir2.above(), end, end.above()});
    }

    @Override
    protected boolean safeToCancel(MovementState state) {
        //too simple. backfill does not work after cornering with this
        //return context.precomputedData.canWalkOn(ctx, ctx.playerFeet().down());
        LocalPlayer player = ctx.player();
        double offset = 0.25;
        double x = player.position().x;
        double y = player.position().y - 1;
        double z = player.position().z;
        //standard
        if (ctx.playerFeet().equals(src)) {
            return true;
        }
        //both corners are walkable
        if (MovementHelper.canWalkOn(ctx, new BlockPos(src.x, src.y - 1, dest.z))
                && MovementHelper.canWalkOn(ctx, new BlockPos(dest.x, src.y - 1, src.z))) {
            return true;
        }
        //we are in a likely unwalkable corner, check for a supporting block
        if (ctx.playerFeet().equals(new BetterBlockPos(src.x, src.y, dest.z))
                || ctx.playerFeet().equals(new BetterBlockPos(dest.x, src.y, src.z))) {
            return (MovementHelper.canWalkOn(ctx, new BetterBlockPos(x + offset, y, z + offset))
                    || MovementHelper.canWalkOn(ctx, new BetterBlockPos(x + offset, y, z - offset))
                    || MovementHelper.canWalkOn(ctx, new BetterBlockPos(x - offset, y, z + offset))
                    || MovementHelper.canWalkOn(ctx, new BetterBlockPos(x - offset, y, z - offset)));
        }
        return true;
    }

    @Override
    public double calculateCost(CalculationContext context) {
        MutableMoveResult result = new MutableMoveResult();
        cost(context, src.x, src.y, src.z, dest.x, dest.z, result);
        if (result.y != dest.y) {
            return COST_INF; // doesn't apply to us, this position is incorrect
        }
        return result.cost;
    }

    @Override
    protected Set<BetterBlockPos> calculateValidPositions() {
        BetterBlockPos diagA = new BetterBlockPos(src.x, src.y, dest.z);
        BetterBlockPos diagB = new BetterBlockPos(dest.x, src.y, src.z);
        if (dest.y < src.y) {
            return ImmutableSet.of(src, dest.above(), diagA, diagB, dest, diagA.below(), diagB.below());
        }
        if (dest.y > src.y) {
            return ImmutableSet.of(src, src.above(), diagA, diagB, dest, diagA.above(), diagB.above());
        }
        return ImmutableSet.of(src, dest, diagA, diagB);
    }

    /**
     * Whether we'd step onto something like a candle at this height, on any of the four blocks that we touch, with one of
     * them only two high
     */
    private static boolean hitsHeadOnLowObstacle(CalculationContext context, int x, int y, int z, int destX, int destZ) {
        if (!MovementHelper.isLowObstacle(context.getBlock(x, y, z)) && !MovementHelper.isLowObstacle(context.getBlock(destX, y, destZ))
                && !MovementHelper.isLowObstacle(context.getBlock(x, y, destZ)) && !MovementHelper.isLowObstacle(context.getBlock(destX, y, z))) {
            return false;
        }
        return MovementHelper.isTooLowToStepUp(context.bsi, x, y, z) || MovementHelper.isTooLowToStepUp(context.bsi, destX, y, destZ)
                || MovementHelper.isTooLowToStepUp(context.bsi, x, y, destZ) || MovementHelper.isTooLowToStepUp(context.bsi, destX, y, z);
    }

    public static void cost(CalculationContext context, int x, int y, int z, int destX, int destZ, MutableMoveResult res) {
        BlockState destIntoUpper = context.get(destX, y + 1, destZ);
        if (!MovementHelper.canWalkThrough(context, destX, y + 1, destZ, destIntoUpper)) {
            return;
        }
        BlockState destInto = context.get(destX, y, destZ);
        BlockState fromDown;
        boolean ascend = false;
        BlockState destWalkOn;
        boolean descend = false;
        boolean frostWalker = false;
        boolean sneaking = false;
        if (!MovementHelper.canWalkThrough(context, destX, y, destZ, destInto)) {
            ascend = true;
            if (!context.allowDiagonalAscend || !MovementHelper.canWalkThrough(context, x, y + 2, z) || !MovementHelper.canWalkOn(context, destX, y, destZ, destInto) || !MovementHelper.canWalkThrough(context, destX, y + 2, destZ)) {
                return;
            }
            destWalkOn = destInto;
            fromDown = context.get(x, y - 1, z);
            if (MovementHelper.isBottomSlab(fromDown) && !MovementHelper.isBottomSlab(destInto)) {
                return; // same as MovementAscend, that's one and a half up
            }
        } else {
            destWalkOn = context.get(destX, y - 1, destZ);
            fromDown = context.get(x, y - 1, z);
            boolean standingOnABlock = MovementHelper.mustBeSolidToWalkOn(context, x, y - 1, z, fromDown);
            frostWalker = standingOnABlock && MovementHelper.canUseFrostWalker(context, destWalkOn);
            if (!frostWalker && !MovementHelper.canWalkOn(context, destX, y - 1, destZ, destWalkOn)) {
                descend = true;
                if (!context.allowDiagonalDescend || !MovementHelper.canWalkOn(context, destX, y - 2, destZ) || !MovementHelper.canWalkThrough(context, destX, y - 1, destZ, destWalkOn)) {
                    return;
                }
            }
            frostWalker &= !context.assumeWalkOnWater; // do this after checking for descends because jesus can't prevent the water from freezing, it just prevents us from relying on the water freezing
        }
        BlockState startState = context.get(x, y, z);
        if (isBlockingDoor(startState, x, z, destX, destZ) || isBlockingDoor(ascend ? destIntoUpper : destInto, destX, destZ, x, z)) {
            return; // Easier to just traverse instead
        }
        double multiplier = WALK_ONE_BLOCK_COST;
        // For either possible soul sand, that affects half of our walking
        if (destWalkOn.is(Blocks.SOUL_SAND)) {
            multiplier += (WALK_ONE_OVER_SOUL_SAND_COST - WALK_ONE_BLOCK_COST) / 2;
        } else if (context.allowWalkOnMagmaBlocks && destWalkOn.is(Blocks.MAGMA_BLOCK)) {
            if (context.frostWalker == 0) {
                sneaking = true;
            }
            multiplier += sneaking ? (SNEAK_ONE_BLOCK_COST - WALK_ONE_BLOCK_COST) / 2 : 0;
        } else if (frostWalker) {
            // frostwalker lets us walk on water without the penalty
        } else if (destWalkOn.getBlock() == Blocks.WATER) {
            multiplier += context.walkOnWaterOnePenalty * SQRT_2;
        }
        Block fromDownBlock = fromDown.getBlock();
        if (MovementHelper.isClimbable(fromDownBlock)) {
            return;
        }
        if (fromDownBlock == Blocks.SOUL_SAND) {
            multiplier += (WALK_ONE_OVER_SOUL_SAND_COST - WALK_ONE_BLOCK_COST) / 2;
        } else if (context.allowWalkOnMagmaBlocks && fromDownBlock.equals(Blocks.MAGMA_BLOCK)) {
            if (context.frostWalker == 0) {
                sneaking = true;
            }
            multiplier += sneaking ? (SNEAK_ONE_BLOCK_COST - WALK_ONE_BLOCK_COST) / 2 : 0;
        }
        BlockState cuttingOver1 = context.get(x, y - 1, destZ);
        if ((!context.allowWalkOnMagmaBlocks && cuttingOver1.is(Blocks.MAGMA_BLOCK)) || MovementHelper.isLava(cuttingOver1)) {
            return;
        }
        BlockState cuttingOver2 = context.get(destX, y - 1, z);
        if ((!context.allowWalkOnMagmaBlocks && cuttingOver2.is(Blocks.MAGMA_BLOCK)) || MovementHelper.isLava(cuttingOver2)) {
            return;
        }
        boolean water = false;
        Block startIn = startState.getBlock();
        if (MovementHelper.isWater(startState) || MovementHelper.isWater(destInto)) {
            if (ascend) {
                return;
            }
            // Ignore previous multiplier
            // Whatever we were walking on (possibly soul sand) doesn't matter as we're actually floating on water
            // Not even touching the blocks below
            multiplier = context.waterWalkSpeed;
            water = true;
        }
        BlockState pb0 = context.get(x, y, destZ);
        BlockState pb2 = context.get(destX, y, z);
        if (MovementHelper.isTrap(context.bsi, x, y, destZ, pb0) || MovementHelper.isTrap(context.bsi, destX, y, z, pb2)) {
            return;
        }
        if (MovementHelper.isBetterNotSteppedOn(destInto.getBlock())) {
            return;
        }
        if (hitsHeadOnLowObstacle(context, x, y, z, destX, destZ)
                || ascend && hitsHeadOnLowObstacle(context, x, y + 1, z, destX, destZ)
                || descend && hitsHeadOnLowObstacle(context, x, y - 1, z, destX, destZ)) {
            return; // going straight breaks it first
        }
        if (ascend) {
            boolean ATop = MovementHelper.canWalkThrough(context, x, y + 2, destZ);
            boolean AMid = MovementHelper.canWalkThrough(context, x, y + 1, destZ);
            boolean ALow = MovementHelper.canWalkThrough(context, x, y, destZ, pb0);
            boolean BTop = MovementHelper.canWalkThrough(context, destX, y + 2, z);
            boolean BMid = MovementHelper.canWalkThrough(context, destX, y + 1, z);
            boolean BLow = MovementHelper.canWalkThrough(context, destX, y, z, pb2);
            ALow &= !isBlockingDoor(pb0, x, destZ, destX, z);
            BLow &= !isBlockingDoor(pb2, destX, z, x, destZ);
            BlockState pb1Ascend = context.get(x, y + 1, destZ);
            BlockState pb3Ascend = context.get(destX, y + 1, z);
            if ((!(ATop && AMid && ALow) && !(BTop && BMid && BLow)) // no option
                    || MovementHelper.avoidWalkingInto(pb0) // bad
                    || MovementHelper.avoidWalkingInto(pb2) // bad
                    || MovementHelper.avoidWalkingInto(pb1Ascend) // bad
                    || MovementHelper.avoidWalkingInto(pb3Ascend) // bad
                    || (ATop && AMid && MovementHelper.canWalkOn(context, x, y, destZ, pb0)) // we could just ascend
                    || (BTop && BMid && MovementHelper.canWalkOn(context, destX, y, z, pb2)) // we could just ascend
                    || (!ATop && AMid && ALow) // head bonk A
                    || (!BTop && BMid && BLow)) { // head bonk B
                return;
            }
            res.cost = multiplier * SQRT_2 + JUMP_ONE_BLOCK_COST + context.jumpPenalty;
            res.x = destX;
            res.z = destZ;
            res.y = y + 1;
            return;
        }
        double optionA = MovementHelper.getMiningDurationTicks(context, x, y, destZ, pb0, false);
        double optionB = MovementHelper.getMiningDurationTicks(context, destX, y, z, pb2, false);
        optionA += isBlockingDoor(pb0, x, destZ, destX, z) ? 1 : 0;
        optionB += isBlockingDoor(pb2, destX, z, x, destZ) ? 1 : 0;
        if (optionA != 0 && optionB != 0) {
            // check these one at a time -- if pb0 and pb2 were nonzero, we already know that (optionA != 0 && optionB != 0)
            // so no need to check pb1 as well, might as well return early here
            return;
        }
        BlockState pb1 = context.get(x, y + 1, destZ);
        optionA += MovementHelper.getMiningDurationTicks(context, x, y + 1, destZ, pb1, true);
        if (optionA != 0 && optionB != 0) {
            // same deal, if pb1 makes optionA nonzero and option B already was nonzero, pb3 can't affect the result
            return;
        }
        BlockState pb3 = context.get(destX, y + 1, z);
        if (optionA == 0 && ((MovementHelper.avoidWalkingInto(pb2) && pb2.getBlock() != Blocks.WATER) || MovementHelper.avoidWalkingInto(pb3))) {
            // at this point we're done calculating optionA, so we can check if it's actually possible to edge around in that direction
            return;
        }
        optionB += MovementHelper.getMiningDurationTicks(context, destX, y + 1, z, pb3, true);
        if (optionA != 0 && optionB != 0) {
            // and finally, if the cost is nonzero for both ways to approach this diagonal, it's not possible
            return;
        }
        if (optionB == 0 && ((MovementHelper.avoidWalkingInto(pb0) && pb0.getBlock() != Blocks.WATER) || MovementHelper.avoidWalkingInto(pb1))) {
            // and now that option B is fully calculated, see if we can edge around that way
            return;
        }
        if (optionA != 0 || optionB != 0) {
            multiplier *= SQRT_2 - 0.001; // TODO tune
            if (MovementHelper.isClimbable(startIn)) {
                // edging around doesn't work if doing so would climb a ladder or vine instead of moving sideways
                return;
            }
            boolean overX = optionA != 0; // the way that we lean out before we're past the corner
            // where we go one down anyway the low side is only halfway there
            if (!descend && fromDownBlock instanceof StairBlock && !MovementHelper.canWalkOn(context, overX ? destX : x, y - 1, overX ? z : destZ, overX ? cuttingOver2 : cuttingOver1)
                    && !MovementHelper.isFullAtTheEdge(fromDown, overX ? destX - x : 0, overX ? 0 : destZ - z)) {
                return; // we'd step down on the low side of the stairs, and from there into the hole
            }
        } else {
            // only can sprint if not edging around
            if (context.canSprint && !water && !sneaking) {
                // If we aren't edging around anything, and we aren't in water
                // We can sprint =D
                // Don't check for soul sand, since we can sprint on that too
                multiplier *= SPRINT_MULTIPLIER;
            }
        }
        res.cost = multiplier * SQRT_2;
        if (descend) {
            res.cost += Math.max(FALL_N_BLOCKS_COST[1], CENTER_AFTER_FALL_COST);
            res.y = y - 1;
        } else {
            res.y = y;
        }
        res.x = destX;
        res.z = destZ;
    }

    @Override
    public MovementState updateState(MovementState state) {
        super.updateState(state);
        if (state.getStatus() != MovementStatus.RUNNING) {
            return state;
        }

        if (ctx.playerFeet().equals(dest)) {
            return state.setStatus(MovementStatus.SUCCESS);
        } else if (!playerInValidPosition() && !(MovementHelper.isLiquid(ctx, src) && getValidPositions().contains(ctx.playerFeet().above()))) {
            return state.setStatus(MovementStatus.UNREACHABLE);
        }

        if (!isBlockingDoor(BlockStateInterface.get(ctx, new BetterBlockPos(src.x, src.y, dest.z)), src.x, dest.z, dest.x, src.z)
            && (!MovementHelper.openDoors(ctx, state, src, new BetterBlockPos(src.x, src.y, dest.z))
                || !MovementHelper.openDoors(ctx, state, new BetterBlockPos(src.x, dest.y, dest.z), dest)
        )) {
            return state;
        }
        if (!isBlockingDoor(BlockStateInterface.get(ctx, new BetterBlockPos(dest.x, src.y, src.z)), dest.x, src.z, src.x, dest.z)
            && (!MovementHelper.openDoors(ctx, state, src, new BetterBlockPos(dest.x, src.y, src.z))
                || !MovementHelper.openDoors(ctx, state, new BetterBlockPos(dest.x, dest.y, src.z), dest)
        )) {
            return state;
        }

        int cornerY = Math.max(src.y, dest.y);
        BetterBlockPos cornerA = new BetterBlockPos(src.x, cornerY, dest.z);
        BetterBlockPos cornerB = new BetterBlockPos(dest.x, cornerY, src.z);
        // a shut gate at one corner doesn't stop us, we slide past it, unless something is at the other corner too
        if (!MovementHelper.openGates(ctx, state, src, dest)
            || !isCornerClear(cornerB) && !MovementHelper.openGates(ctx, state, src, cornerA)
            || !isCornerClear(cornerA) && !MovementHelper.openGates(ctx, state, src, cornerB)) {
            return state;
        }

        if (dest.y > src.y && ctx.player().position().y < src.y + 0.1 && ctx.player().horizontalCollision) {
            state.setInput(Input.JUMP, true);
        }
        if (dest.y == src.y && MovementHelper.mustJumpOnto(ctx, dest)) {
            state.setInput(Input.JUMP, true);
        }
        if (sprint()) {
            state.setInput(Input.SPRINT, true);
        }
        state.setInput(Input.SNEAK, Baritone.settings().allowWalkOnMagmaBlocks.value && isOnMagma() && !MovementHelper.hasFrostWalker(ctx));
        MovementHelper.moveTowards(ctx, state, dest);
        if (dest.y == src.y) {
            goRoundTheCorner(state);
        }
        return state;
    }

    /**
     * With a wall at one corner and nothing to stand on at the other we slide along the wall, out over the edge. Where the wall
     * ends our last block does too, and the next one begins as far in as the wall did. The game moves us along the longer way
     * first: only when that's the one along the wall are we on the next block in the tick in which we leave the last one.
     * Straight at the middle of the next one it was the other, and we fell
     */
    private void goRoundTheCorner(MovementState state) {
        boolean wallInX = !isCornerClear(new BetterBlockPos(dest.x, src.y, src.z));
        BetterBlockPos open = wallInX ? new BetterBlockPos(src.x, src.y, dest.z) : new BetterBlockPos(dest.x, src.y, src.z);
        if (!wallInX && isCornerClear(new BetterBlockPos(src.x, src.y, dest.z)) || MovementHelper.canWalkOn(ctx, open.below())) {
            return;
        }
        Vec3 pos = ctx.player().position();
        int dx = dest.x - src.x;
        int dz = dest.z - src.z;
        double x = (pos.x - (src.x + 0.5D)) * dx;
        double z = (pos.z - (src.z + 0.5D)) * dz;
        double along = wallInX ? z : x;
        double against = wallInX ? x : z;
        if (along > 0.82) {
            return; // past it
        }
        // as long as there's some way to the wall left we don't go out over the edge
        double out = against < 0.18 && along > 0.5 ? 0 : 1;
        Vec3 head = ctx.playerHead();
        Rotation there = RotationUtils.calcRotationFromVec3d(head, head.add(dx * (wallInX ? 0.6 : out), 0, dz * (wallInX ? out : 0.6)), ctx.playerRotations());
        float pitch = state.getTarget().getRotation().orElse(there).getPitch();
        state.setTarget(new MovementState.MovementTarget(there.withPitch(pitch), false));
    }

    private boolean isOnMagma() {
        if (dest.y < src.y) {
            // sneaking holds us on the edge, so to get down we have to let go of it while we still touch the magma
            return ctx.world().getBlockState(ctx.player().blockPosition().below()).is(Blocks.MAGMA_BLOCK);
        }
        return MovementHelper.steppingOnBlocks(ctx).stream().anyMatch(block -> ctx.world().getBlockState(block).is(Blocks.MAGMA_BLOCK));
    }

    private boolean isCornerClear(BetterBlockPos corner) {
        for (BetterBlockPos pos = new BetterBlockPos(corner.x, src.y, corner.z); pos.y <= corner.y + 1; pos = pos.above()) {
            if (!MovementHelper.canWalkThrough(ctx, pos) || !MovementHelper.isGatePassable(ctx, pos, src)) {
                return false;
            }
        }
        return true;
    }

    private boolean sprint() {
        if (MovementHelper.isLiquid(ctx, ctx.playerFeet()) && !Baritone.settings().sprintInWater.value) {
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (!MovementHelper.canWalkThrough(ctx, positionsToBreak[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected boolean prepared(MovementState state) {
        return true;
    }

    @Override
    public List<BlockPos> toBreak(BlockStateInterface bsi) {
        if (toBreakCached != null) {
            return toBreakCached;
        }
        List<BlockPos> result = new ArrayList<>();
        for (int i = 4; i < 6; i++) {
            if (!MovementHelper.canWalkThrough(bsi, positionsToBreak[i].x, positionsToBreak[i].y, positionsToBreak[i].z)) {
                result.add(positionsToBreak[i]);
            }
        }
        toBreakCached = result;
        return result;
    }

    @Override
    public List<BlockPos> toWalkInto(BlockStateInterface bsi) {
        if (toWalkIntoCached == null) {
            toWalkIntoCached = new ArrayList<>();
        }
        List<BlockPos> result = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            if (!MovementHelper.canWalkThrough(bsi, positionsToBreak[i].x, positionsToBreak[i].y, positionsToBreak[i].z)) {
                result.add(positionsToBreak[i]);
            }
        }
        toWalkIntoCached = result;
        return toWalkIntoCached;
    }

    /**
     * We can always pass wooden doors in src or dest and we can also pass
     * wooden doors in the A or B columns, unless their hinge points towards
     * the other column.
     * This function checks whether {@code other} is the diagonal neighbor of
     * {@code door} in the direction of the hinge of {@code state}.
     */
    private static boolean isBlockingDoor(BlockState state, int doorX, int doorZ, int otherX, int otherZ) {
        if (!(state.getBlock() instanceof DoorBlock)) {
            return false;
        }

        Vec3i offset = state.getValue(HorizontalDirectionalBlock.FACING).getUnitVec3i();
        int ox = offset.getX();
        int oz = offset.getZ();

        int nbrX, nbrZ;
        if (state.getValue(DoorBlock.HINGE) == DoorHingeSide.LEFT) {
            nbrX = doorX - ox + oz;
            nbrZ = doorZ - oz - ox;
        } else {
            nbrX = doorX - ox - oz;
            nbrZ = doorZ - oz + ox;
        }

        return nbrX == otherX && nbrZ == otherZ;
    }
}
