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
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.VecUtils;
import baritone.api.utils.input.Input;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.pathing.movement.MovementState.MovementTarget;
import baritone.utils.PlacedBlocks;
import baritone.utils.pathing.MutableMoveResult;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.WaterFluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

public class MovementFall extends Movement {

    private static final ItemStack STACK_BUCKET_WATER = new ItemStack(Items.WATER_BUCKET);
    private static final ItemStack STACK_BUCKET_EMPTY = new ItemStack(Items.BUCKET);

    // whether the water at dest is out of our bucket. a reset doesn't change that
    private boolean poured = false;
    // what we poured out runs off to the sides, and no way goes through it until it has dried up. that takes a moment after
    // the bucket is full again, and is never long
    private static final int DRIES_UP_TICKS = 40;
    // our click takes the water away here at once. only the server knows whether that worked, and what ran off before it did
    private static final int HEAR_BACK_TICKS = 4;
    private int ticksDryingUp = 0;

    private static final double FAR_OUT = 0.72; // from the middle of the block. sneaking holds us at 0.8
    private static final int MAX_IN_VAIN = 20;
    private int ticksInVain;

    public MovementFall(IBaritone baritone, BetterBlockPos src, BetterBlockPos dest) {
        super(baritone, src, dest, MovementFall.buildPositionsToBreak(src, dest), dest.below());
    }

    @Override
    public double calculateCost(CalculationContext context) {
        MutableMoveResult result = new MutableMoveResult();
        MovementDescend.cost(context, src.x, src.y, src.z, dest.x, dest.z, result);
        if (result.y != dest.y) {
            return COST_INF; // doesn't apply to us, this position is a descend not a fall
        }
        return result.cost;
    }

    @Override
    protected Set<BetterBlockPos> calculateValidPositions() {
        Set<BetterBlockPos> set = new HashSet<>();
        set.add(src);
        for (int y = src.y - dest.y; y >= 0; y--) {
            set.add(dest.above(y));
        }
        return set;
    }

    private boolean willPlaceBucket() {
        CalculationContext context = new CalculationContext(baritone);
        MutableMoveResult result = new MutableMoveResult();
        return MovementDescend.dynamicFallCost(context, src.x, src.y, src.z, dest.x, dest.z, 0, context.get(dest.x, src.y - 2, dest.z), result);
    }

    @Override
    public MovementState updateState(MovementState state) {
        super.updateState(state);
        if (state.getStatus() != MovementStatus.RUNNING) {
            return state;
        }
        if (lacksTheStep()) {
            putStepBelow(state);
            return state;
        }
        if (isStepUncertain()) {
            return state.setInput(Input.SNEAK, true);
        }

        if (isStillInTheAirAboveIt()) {
            MovementHelper.moveTowards(ctx, state, src);
            return state;
        }

        BlockPos playerFeet = ctx.playerFeet();
        Vec3 destCenter = VecUtils.getBlockPosCenter(dest); // we are moving to the 0.5 center not the edge (like if we were falling on a ladder)
        Direction ladder = avoid();
        // where to push to end up in the middle
        Vec3 push = push(destCenter, ladder != null);
        Vec3 aim = ladder == null ? new Vec3(ctx.player().position().x + push.x, destCenter.y, ctx.player().position().z + push.z) : destCenter;
        Rotation toDest = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), aim, ctx.playerRotations());
        Rotation targetRotation = null;
        BlockState destState = ctx.world().getBlockState(dest);
        Block destBlock = destState.getBlock();

        if (ctx.world().getBlockState(dest.below()).is(Blocks.MAGMA_BLOCK)  && !MovementHelper.hasFrostWalker(ctx) && MovementHelper.steppingOnBlocks(ctx).stream().allMatch(block -> MovementHelper.canWalkThrough(ctx, block))) {
            state.setInput(Input.SNEAK, true);
        }

        // a flat plant keeps the water off the ground, then it's one block higher and comes down to dest only later
        boolean isWater = destState.getFluidState().getType() instanceof WaterFluid || poured && isWaterOnTop();
        if (!isWater && willPlaceBucket() && !playerFeet.equals(dest)) {
            if (!Inventory.isHotbarSlot(ctx.player().getInventory().findSlotMatchingItem(STACK_BUCKET_WATER)) || MovementHelper.waterEvaporates(ctx.world())) {
                return state.setStatus(MovementStatus.UNREACHABLE);
            }

            if (ctx.player().position().y - dest.getY() < ctx.playerController().getBlockReachDistance() && !ctx.player().onGround()) {
                ctx.player().getInventory().setSelectedSlot(ctx.player().getInventory().findSlotMatchingItem(STACK_BUCKET_WATER));

                targetRotation = new Rotation(toDest.getYaw(), 90.0F);

                if (ctx.isLookingAt(dest) || ctx.isLookingAt(dest.below())) {
                    state.setInput(Input.CLICK_RIGHT, true);
                    poured = true;
                }
            }
        }

        if (!MovementHelper.openDoors(ctx, state, src, new BetterBlockPos(dest.x, src.y, dest.z)) || !MovementHelper.openGates(ctx, state, src, dest)) {
            return state;
        }

        if (targetRotation != null) {
            state.setTarget(new MovementTarget(targetRotation, true));
        } else {
            state.setTarget(new MovementTarget(toDest, false));
        }
        if (playerFeet.equals(dest) && (ctx.player().position().y - playerFeet.getY() < 0.094 || ctx.player().onGround() || isWater)) { // 0.094 because lilypads. a repeater is higher
            if (isWater) { // only match water, not flowing water (which we cannot pick up with a bucket)
                if (poured && Inventory.isHotbarSlot(ctx.player().getInventory().findSlotMatchingItem(STACK_BUCKET_EMPTY))) {
                    ctx.player().getInventory().setSelectedSlot(ctx.player().getInventory().findSlotMatchingItem(STACK_BUCKET_EMPTY));
                    if (ctx.player().getDeltaMovement().y >= 0) {
                        return state.setInput(Input.CLICK_RIGHT, true);
                    } else {
                        return state;
                    }
                } else {
                    if (ctx.player().getDeltaMovement().y >= 0 && !isDryingUp()) {
                        return state.setStatus(MovementStatus.SUCCESS);
                    } // don't else return state; we need to stay centered because this water might be flowing under the surface
                }
            } else if (!isDryingUp()) {
                return state.setStatus(MovementStatus.SUCCESS);
            }
        }
        if (isFar(push)) {
            if (!ctx.player().onGround() && Math.abs(ctx.player().getDeltaMovement().y) > 0.4
                    && (ladder != null || isInColumn(destCenter)) // sneaking we push with a third of the strength only
                    && !ctx.world().getBlockState(dest.below()).is(Blocks.SCAFFOLDING)) { // sneaking we'd sink into that
                state.setInput(Input.SNEAK, true);
            }
            state.setInput(Input.MOVE_FORWARD, true);
        }
        if (ladder != null) {
            Vec3i avoid = ladder.getUnitVec3i();
            double dist = Math.abs(avoid.getX() * (destCenter.x - avoid.getX() / 2.0 - ctx.player().position().x)) + Math.abs(avoid.getZ() * (destCenter.z - avoid.getZ() / 2.0 - ctx.player().position().z));
            if (dist < 0.6) {
                state.setInput(Input.MOVE_FORWARD, true);
            } else if (!ctx.player().onGround()) {
                state.setInput(Input.SNEAK, false);
            }
            aim = new Vec3(aim.x + 0.125 * avoid.getX(), aim.y, aim.z + 0.125 * avoid.getZ());
        }
        if (targetRotation == null) {
            state.setTarget(new MovementTarget(RotationUtils.calcRotationFromVec3d(ctx.playerHead(), aim, ctx.playerRotations()), false));
        }
        return state;
    }

    private boolean lacksTheStep() {
        return dest.y == src.y - 2 && ctx.playerFeet().y == src.y && ctx.player().onGround() && ctx.world().getBlockState(positionToPlace).getBlock() instanceof AirBlock;
    }

    /**
     * Not while only we say so. The server may still take it back, and we'd better be up here then
     */
    private boolean isStepUncertain() {
        return dest.y == src.y - 2 && ctx.playerFeet().y == src.y && ctx.player().onGround() && ((PathingBehavior) baritone.getPathingBehavior()).getPlacedBlocks().mustWaitForStepBelow(positionToPlace);
    }

    /**
     * From as far out over the edge as we get while sneaking
     */
    private void putStepBelow(MovementState state) {
        PlacedBlocks placedBlocks = ((PathingBehavior) baritone.getPathingBehavior()).getPlacedBlocks();
        state.setInput(Input.SNEAK, true);
        if (!Baritone.settings().allowPlace.value || isRefused(positionToPlace) || !((Baritone) baritone).getInventoryBehavior().selectThrowawayForLocation(true, positionToPlace.x, positionToPlace.y, positionToPlace.z)) {
            state.setStatus(MovementStatus.UNREACHABLE);
            return;
        }
        if (placedBlocks.mustWaitOn(src.below(), positionToPlace)) {
            return;
        }
        placedBlocks.aboutToPlace(positionToPlace);
        double out = howFarOut();
        Vec3 pos = ctx.player().position();
        double aside = Math.abs(dest.x == src.x ? pos.x - src.x - 0.5 : pos.z - src.z - 0.5);
        if (out < FAR_OUT || aside > 0.2) {
            MovementHelper.moveTowards(ctx, state, dest);
            return;
        }
        for (Direction side : Direction.values()) {
            BetterBlockPos against = positionToPlace.relative(side);
            if (side == Direction.UP || !MovementHelper.canPlaceAgainst(ctx, against)) {
                continue;
            }
            for (double height : side == Direction.DOWN ? new double[]{0} : new double[]{0.75, 0.9, 0.5}) {
                Vec3 face = new Vec3(positionToPlace.x + 0.5 + side.getStepX() * 0.5, positionToPlace.y + height, positionToPlace.z + 0.5 + side.getStepZ() * 0.5);
                Rotation look = RotationUtils.calcRotationFromVec3d(RayTraceUtils.inferSneakingEyePosition(ctx.player()), face, ctx.playerRotations());
                HitResult hit = RayTraceUtils.rayTraceTowards(ctx.player(), baritone.getLookBehavior().getAimProcessor().peekRotation(look), ctx.playerController().getBlockReachDistance(), true);
                if (isOn(hit, against, side.getOpposite())) {
                    state.setTarget(new MovementTarget(look, true));
                    if (ctx.player().isCrouching() && isOn(ctx.objectMouseOver(), against, side.getOpposite())) {
                        state.setInput(Input.CLICK_RIGHT, true);
                    }
                    return;
                }
            }
        }
        if (++ticksInVain > MAX_IN_VAIN) {
            state.setStatus(MovementStatus.UNREACHABLE);
        }
    }

    private double howFarOut() {
        Vec3 pos = ctx.player().position();
        return (pos.x - src.x - 0.5) * (dest.x - src.x) + (pos.z - src.z - 0.5) * (dest.z - src.z);
    }

    private static boolean isOn(HitResult hit, BlockPos pos, Direction side) {
        return hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK && ((BlockHitResult) hit).getBlockPos().equals(pos) && ((BlockHitResult) hit).getDirection() == side;
    }

    private boolean isWaterOnTop() {
        return ctx.world().getBlockState(dest.above()).getFluidState().getType() == Fluids.WATER;
    }

    /**
     * Whether what's left of our own water still flows where the way goes on, or may yet turn up there. The next step would
     * be impossible, and there'd be no other way either
     */
    private boolean isDryingUp() {
        if (!poured || ++ticksDryingUp > DRIES_UP_TICKS) {
            return false;
        }
        PlayerInfo info = ctx.player().connection == null ? null : ctx.player().connection.getPlayerInfo(ctx.player().getUUID());
        if (ticksDryingUp <= HEAR_BACK_TICKS + (info == null ? 0 : info.getLatency() / 50)) {
            return true;
        }
        for (BlockPos pos : BlockPos.betweenClosed(dest.offset(-2, 0, -2), dest.offset(2, 1, 2))) {
            if (ctx.world().getBlockState(pos).getFluidState().getType() == Fluids.FLOWING_WATER) {
                return true;
            }
        }
        return false;
    }

    /**
     * What keeps us from ending up in the middle, sideways. Nothing to do when that's {@link #isFar not far}.
     */
    private Vec3 push(Vec3 center, boolean ladder) {
        Vec3 pos = ctx.player().position();
        Vec3 motion = ctx.player().getDeltaMovement();
        Vec3 left = new Vec3(center.x - pos.x, 0, center.z - pos.z);
        Vec3 next = left.add(-motion.x, 0, -motion.z);
        if (ladder || ctx.player().isInWater()) {
            return next;
        }
        double friction = 1; // of the air
        double strength = 0.02;
        if (ctx.player().onGround()) {
            // out over the edge it's still the block behind us that we stand on
            BetterBlockPos feet = ctx.playerFeet();
            boolean overTheEdge = feet.x == dest.x && feet.y == src.y && feet.z == dest.z;
            friction = ctx.world().getBlockState(overTheEdge ? src.below() : feet.below()).getBlock().getFriction();
            if (friction <= 0.6F) {
                return next; // as good as standing still
            }
            strength = 0.1 * 0.216 / (friction * friction * friction);
        }
        // the air and ice take only a tenth of our speed a tick. coming off ice that carries us past the column,
        // and onto whatever sticks up beside it
        double speed = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
        double braking = speed == 0 ? 0 : slide(speed, friction * 0.91, strength * 0.7) / speed; // 0.98 at best, and not always right against it
        double coasting = 1 / (1 - friction * 0.91);
        Vec3 push = left.add(-motion.x * braking, 0, -motion.z * braking);
        if (ctx.player().onGround()) {
            // first get straight in front of the column, there's time for that only up here
            if (dest.x == src.x && Math.abs(push.x) > 0.1) {
                push = new Vec3(push.x, 0, 0);
            } else if (dest.z == src.z && Math.abs(push.z) > 0.1) {
                push = new Vec3(0, 0, push.z);
            }
        }
        return isFar(push) ? push : left.add(-motion.x * coasting, 0, -motion.z * coasting);
    }

    /**
     * How far we still go when we push against it from now on
     */
    private static double slide(double speed, double drag, double strength) {
        double far = 0;
        for (double left = speed - strength; left > 0; left = left * drag - strength) {
            far += left;
        }
        return far;
    }

    private static boolean isFar(Vec3 push) {
        return Math.abs(push.x) > 0.1 || Math.abs(push.z) > 0.1;
    }

    private boolean isInColumn(Vec3 center) {
        // half a block less half of our width
        return Math.abs(ctx.player().position().x - center.x) < 0.2 && Math.abs(ctx.player().position().z - center.z) < 0.2;
    }

    private Direction avoid() {
        for (int i = 0; i < 15; i++) {
            BlockState state = ctx.world().getBlockState(ctx.playerFeet().below(i));
            if (state.getBlock() == Blocks.LADDER) {
                return state.getValue(LadderBlock.FACING);
            }
        }
        return null;
    }

    @Override
    public boolean safeToCancel(MovementState state) {
        // if we haven't started walking off the edge yet, or if we're in the process of breaking blocks before doing the fall
        // then it's safe to cancel this
        // whoever asks may only do it a tick later, and by then we'd be out over the edge where the step goes
        return ctx.playerFeet().equals(src) && (!lacksTheStep() || howFarOut() < 0.2) || state.getStatus() != MovementStatus.RUNNING;
    }

    private static BetterBlockPos[] buildPositionsToBreak(BetterBlockPos src, BetterBlockPos dest) {
        BetterBlockPos[] toBreak;
        int diffX = src.getX() - dest.getX();
        int diffZ = src.getZ() - dest.getZ();
        int diffY = Math.abs(src.getY() - dest.getY());
        toBreak = new BetterBlockPos[diffY + 2];
        for (int i = 0; i < toBreak.length; i++) {
            toBreak[i] = new BetterBlockPos(src.getX() - diffX, src.getY() + 1 - i, src.getZ() - diffZ);
        }
        return toBreak;
    }

    @Override
    protected boolean prepared(MovementState state) {
        if (state.getStatus() == MovementStatus.WAITING) {
            return true;
        }
        // only break if one of the first three needs to be broken
        // specifically ignore the last one which might be water
        for (int i = 0; i < 4 && i < positionsToBreak.length; i++) {
            if (!MovementHelper.canWalkThrough(ctx, positionsToBreak[i])) {
                return super.prepared(state);
            }
        }
        return true;
    }

    /**
     * A new way began while he was jumping for the one before, and from up there he went over the edge of a wall. Three times in a
     * row that was four blocks instead of three, and half a heart each
     */
    private boolean isStillInTheAirAboveIt() {
        BetterBlockPos feet = ctx.playerFeet();
        return src.y - dest.y >= Baritone.settings().maxFallHeightNoWater.value && feet.x == src.x && feet.z == src.z && feet.y >= src.y
                && !ctx.player().onGround() && ctx.player().position().y - src.y > 0.1 && !ctx.player().isInWater() && !ctx.player().onClimbable()
                && MovementHelper.canWalkOn(ctx, src.below());
    }
}
