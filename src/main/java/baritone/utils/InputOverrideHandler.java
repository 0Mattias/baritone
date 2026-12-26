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

package baritone.utils;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.utils.Helper;
import baritone.api.utils.IInputOverrideHandler;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * An interface with the game's control system allowing the ability to
 * force down certain controls, having the same effect as if we were actually
 * physically forcing down the assigned key.
 *
 * @author Brady
 * @since 7/31/2018
 */
public final class InputOverrideHandler extends Behavior implements IInputOverrideHandler {

    /**
     * Maps inputs to whether or not we are forcing their state down.
     */
    private final Map<Input, Boolean> inputForceStateMap = new HashMap<>();

    private final BlockBreakHelper blockBreakHelper;
    private final BlockPlaceHelper blockPlaceHelper;
    private final Refused refused = new Refused();

    // a block that we may not place comes back into the bag as well
    private static final int TICKS_TO_GET_BACK = 40;
    private long now;
    private long placed = -TICKS_TO_GET_BACK;
    private long gained = Long.MIN_VALUE / 2; // when something last came into the bag
    private int items; // in the bag

    public InputOverrideHandler(Baritone baritone) {
        super(baritone);
        this.blockBreakHelper = new BlockBreakHelper(baritone.getPlayerContext(), baritone::ticksPerDig, (pos, was) -> baritone.getBuilderProcess().onBroke(BetterBlockPos.from(pos), was));
        this.blockPlaceHelper = new BlockPlaceHelper(baritone.getPlayerContext());
    }

    /**
     * Returns whether or not we are forcing down the specified {@link Input}.
     *
     * @param input The input
     * @return Whether or not it is being forced down
     */
    @Override
    public final boolean isInputForcedDown(Input input) {
        return input == null ? false : this.inputForceStateMap.getOrDefault(input, false);
    }

    /**
     * Sets whether or not the specified {@link Input} is being forced down.
     *
     * @param input  The {@link Input}
     * @param forced Whether or not the state is being forced
     */
    @Override
    public final void setInputForceState(Input input, boolean forced) {
        this.inputForceStateMap.put(input, forced);
    }

    /**
     * Clears the override state for all keys
     */
    @Override
    public final void clearAllKeys() {
        this.inputForceStateMap.clear();
    }

    @Override
    public final void onTick(TickEvent event) {
        if (event.getType() == TickEvent.Type.OUT) {
            return;
        }
        if (isInputForcedDown(Input.CLICK_LEFT)) {
            setInputForceState(Input.CLICK_RIGHT, false);
        }
        if (baritone.getInventoryBehavior().pollWaitingForThrowaway()) {
            // this would use whatever is in its place until then, and throw it if that's an ender pearl
            setInputForceState(Input.CLICK_RIGHT, false);
        }
        baritone.getSwarmProcess().guardClicks();
        Level world = ctx.world();
        lookIntoTheBag();
        if (refused.tick(pos -> world.getBlockState(pos), this::hasOtherReason)) {
            Helper.HELPER.logDirect("The server puts back what I break or place here, so I'll leave that alone for five minutes");
        }
        boolean breaks = isInputForcedDown(Input.CLICK_LEFT);
        boolean places = isInputForcedDown(Input.CLICK_RIGHT);
        HitResult aim = breaks || places ? ctx.objectMouseOver() : null;
        if (world != null && aim != null && aim.getType() == HitResult.Type.BLOCK) {
            // a click changes the block itself, or puts something in front of it
            BlockPos clicked = ((BlockHitResult) aim).getBlockPos();
            BlockPos inFront = clicked.relative(((BlockHitResult) aim).getDirection());
            BlockState clickedBefore = world.getBlockState(clicked);
            BlockState inFrontBefore = world.getBlockState(inFront);
            click(breaks, places);
            noteChange(world, clicked, clickedBefore);
            noteChange(world, inFront, inFrontBefore);
        } else {
            click(breaks, places);
        }

        if (inControl()) {
            if (ctx.player().input.getClass() != PlayerMovementInput.class) {
                ctx.player().input = new PlayerMovementInput(this);
            }
        } else {
            if (ctx.player().input.getClass() == PlayerMovementInput.class) { // allow other movement inputs that aren't this one, e.g. for a freecam
                ctx.player().input = new KeyboardInput(ctx.minecraft().options);
            }
        }
        // only set it if it was previously incorrect
        // gotta do it this way, or else it constantly thinks you're beginning a double tap W sprint lol
    }

    private void click(boolean left, boolean right) {
        blockBreakHelper.tick(left);
        blockPlaceHelper.tick(right);
    }

    void noteChange(Level world, BlockPos pos, BlockState before) {
        BlockState after = world.getBlockState(pos);
        // a plant that the server doesn't want there says nothing about the place, it can be too dark for it. #farm counts those
        if (after != before && !(after.getBlock() instanceof VegetationBlock)) {
            if (before.canBeReplaced()) {
                placed = now;
            }
            if (!refused.isWaiting()) {
                items = countItems();
            }
            refused.changed(pos, before);
        }
    }

    void lookIntoTheBag() {
        now++;
        if (!refused.isWaiting()) {
            return;
        }
        int count = countItems();
        if (count > items && now - placed > TICKS_TO_GET_BACK) {
            gained = now;
        }
        items = count;
    }

    private int countItems() {
        Inventory bag = ctx.player().getInventory();
        return IntStream.range(0, bag.getContainerSize()).map(slot -> bag.getItem(slot).getCount()).sum();
    }

    /**
     * Whether a block can be back for some reason that has nothing to do with who may build there
     */
    boolean hasOtherReason(BlockPos pos, long ticks) {
        return wasDroppedAt(pos, ticks) || cameIntoTheBag(pos, ticks) || isSomebodyInTheWay(pos);
    }

    // a generator or a mine can put the block back before anybody sees a hole, and what it drops right into the bag
    private boolean cameIntoTheBag(BlockPos pos, long ticks) {
        return now - gained <= ticks && !ctx.world().getBlockState(pos).canBeReplaced();
    }

    private boolean wasDroppedAt(BlockPos pos, long ticks) {
        return ctx.entitiesStream().anyMatch(entity -> entity instanceof ItemEntity && entity.tickCount <= ticks && entity.distanceToSqr(Vec3.atCenterOf(pos)) < 4);
    }

    // nothing can be placed into somebody, and where they are we see a moment later than the server does. where several
    // build together that happens all the time
    private boolean isSomebodyInTheWay(BlockPos pos) {
        if (!ctx.world().getBlockState(pos).canBeReplaced()) {
            return false; // something was broken here
        }
        AABB around = new AABB(pos).inflate(1);
        return ctx.entitiesStream().anyMatch(entity -> entity instanceof Player && entity != ctx.player() && entity.blocksBuilding && entity.getBoundingBox().intersects(around));
    }

    @Override
    public void onBlockChange(BlockChangeEvent event) {
        event.getBlocks().forEach(change -> refused.serverSays(change.first(), change.second()));
    }

    @Override
    public void onWorldEvent(WorldEvent event) {
        refused.clear();
    }

    /**
     * What the server doesn't let us break or place
     */
    public Refused getRefused() {
        return refused;
    }

    private boolean inControl() {
        for (Input input : new Input[]{Input.MOVE_FORWARD, Input.MOVE_BACK, Input.MOVE_LEFT, Input.MOVE_RIGHT, Input.SNEAK, Input.JUMP}) {
            if (isInputForcedDown(input)) {
                return true;
            }
        }
        // if we are not primary (a bot) we should set the movementinput even when idle (not pathing)
        return baritone.getPathingBehavior().isPathing() || baritone != BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    public BlockBreakHelper getBlockBreakHelper() {
        return blockBreakHelper;
    }
}
