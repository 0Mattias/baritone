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

import baritone.Baritone;
import baritone.api.event.events.TickEvent;
import baritone.api.utils.Helper;
import baritone.api.utils.VecUtils;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.precompute.Ternary;
import baritone.process.BuilderProcess;
import baritone.utils.ToolSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.function.Predicate;

public final class InventoryBehavior extends Behavior implements Helper {

    int ticksSinceLastInventoryMove;
    int[] lastTickRequestedMove; // not everything asks every tick, so remember the request while coming to a halt
    private static final int UNDONE_BEFORE_WAITING = 3;
    private static final int TICKS_AFTER_UNDONE = 200;
    private int[] lastMove; // the last one that was really made
    private Item lastMoved;
    private int timesUndone; // in a row the same item was back where it came from
    private boolean waitingForThrowaway; // it was selected, but the hotbar still has something else there

    public InventoryBehavior(Baritone baritone) {
        super(baritone);
    }

    @Override
    public void onTick(TickEvent event) {
        if (!mayMoveItems()) {
            return;
        }
        if (event.getType() == TickEvent.Type.OUT) {
            return;
        }
        if (ctx.player().containerMenu != ctx.player().inventoryMenu) {
            // we have a crafting table or a chest or something open
            lastTickRequestedMove = null; // by the time it's closed there can be something else in that slot, and nobody who wants it
            return;
        }
        ticksSinceLastInventoryMove++;
        if (baritone.getPathingBehavior().isPathing()) {
            if (firstValidThrowaway() >= 9) { // aka there are none on the hotbar, but there are some in main inventory
                requestSwapWithHotBar(firstValidThrowaway(), 8);
            }
            int pick = bestToolAgainst(Blocks.STONE);
            if (pick >= 9) {
                requestSwapWithHotBar(pick, 0);
            }
        }
        if (lastTickRequestedMove != null) {
            logDebug("Remembering to move " + lastTickRequestedMove[0] + " " + lastTickRequestedMove[1] + " from a previous tick");
            requestSwapWithHotBar(lastTickRequestedMove[0], lastTickRequestedMove[1]);
        }
    }

    public boolean attemptToPutOnHotbar(int inMainInvy, Predicate<Integer> disallowedHotbar) {
        OptionalInt destination = getTempHotbarSlot(disallowedHotbar);
        if (destination.isPresent()) {
            if (!requestSwapWithHotBar(inMainInvy, destination.getAsInt())) {
                return false;
            }
        }
        return true;
    }

    public OptionalInt getTempHotbarSlot(Predicate<Integer> disallowedHotbar) {
        // we're using 0 and 8 for pickaxe and throwaway
        ArrayList<Integer> candidates = new ArrayList<>();
        for (int i = 1; i < 8; i++) {
            if (ctx.player().getInventory().getNonEquipmentItems().get(i).isEmpty() && !disallowedHotbar.test(i)) {
                candidates.add(i);
            }
        }
        if (candidates.isEmpty()) {
            for (int i = 1; i < 8; i++) {
                if (!disallowedHotbar.test(i)) {
                    candidates.add(i);
                }
            }
        }
        if (candidates.isEmpty()) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(candidates.get(new Random().nextInt(candidates.size())));
    }

    /**
     * Something that nothing goes on without is in there. Ask again until it's on the hotbar
     *
     * @param wanted What would do
     * @param stays  What must not go into the bag for it
     * @return Whether there is such a thing, and we may move it
     */
    public boolean fetch(Predicate<? super ItemStack> wanted, Predicate<? super ItemStack> stays) {
        if (!mayMoveItems()) {
            return false;
        }
        NonNullList<ItemStack> items = ctx.player().getInventory().getNonEquipmentItems();
        for (int i = 9; i < items.size(); i++) {
            if (wanted.test(items.get(i))) {
                attemptToPutOnHotbar(i, slot -> stays.test(items.get(slot))); // not to the first slot, a pickaxe that is faster on stone would push it out again
                return true;
            }
        }
        return false;
    }

    private boolean requestSwapWithHotBar(int inInventory, int inHotbar) {
        lastTickRequestedMove = new int[]{inInventory, inHotbar};
        if (ctx.player().containerMenu != ctx.player().inventoryMenu) {
            logDebug("Inventory move requested but delaying until the chest or whatever is open is closed");
            return false; // the game ignores clicks in any other menu than the open one
        }
        if (ticksSinceLastInventoryMove < Baritone.settings().ticksBetweenInventoryMoves.value) {
            logDebug("Inventory move requested but delaying " + ticksSinceLastInventoryMove + " " + Baritone.settings().ticksBetweenInventoryMoves.value);
            return false;
        }
        // there is no coming to a halt in the air. asking for it only takes the elytra process off the controls
        if (Baritone.settings().inventoryMoveOnlyIfStationary.value && !ctx.player().isFallFlying() && !baritone.getInventoryPauserProcess().stationaryForInventoryMove()) {
            logDebug("Inventory move requested but delaying until stationary");
            return false;
        }
        Item moving = ctx.player().getInventory().getNonEquipmentItems().get(inInventory).getItem();
        // servers that have a menu item in the hotbar put it back each time. nobody uses up a stack in a second
        boolean waits = timesUndone >= UNDONE_BEFORE_WAITING;
        boolean undone = lastMove != null && lastMove[0] == inInventory && lastMove[1] == inHotbar && lastMoved == moving
                && ticksSinceLastInventoryMove <= (waits ? TICKS_AFTER_UNDONE : 20);
        if (undone && waits && ticksSinceLastInventoryMove < TICKS_AFTER_UNDONE) {
            lastTickRequestedMove = null;
            return false;
        }
        ctx.playerController().windowClick(ctx.player().inventoryMenu.containerId, inInventory < 9 ? inInventory + 36 : inInventory, inHotbar, ContainerInput.SWAP, ctx.player());
        timesUndone = undone ? timesUndone + 1 : 0;
        lastMove = new int[]{inInventory, inHotbar};
        lastMoved = moving;
        ticksSinceLastInventoryMove = 0;
        lastTickRequestedMove = null;
        if (inHotbar == 7) {
            waitingForThrowaway = false;
        }
        return true;
    }

    int firstValidThrowaway() { // TODO offhand idk
        NonNullList<ItemStack> invy = ctx.player().getInventory().getNonEquipmentItems();
        if (baritone.getBuilderProcess().isActive()) {
            // the cobblestone for the walls lay on the hotbar and the dirt in the bag. so they climbed on that, some of it fell where nobody
            // got to it, and at the end a keep was one short
            for (Item item : toClimbOn()) {
                for (int i = 0; i < invy.size(); i++) {
                    if (item.equals(invy.get(i).getItem())) {
                        return i;
                    }
                }
            }
        }
        for (int i = 0; i < invy.size(); i++) {
            if (Baritone.settings().acceptableThrowawayItems.value.contains(invy.get(i).getItem())) {
                return i;
            }
        }
        for (int i = 0; i < invy.size(); i++) {
            if (isLastResort(invy.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * With a plan of dirt and cobblestone to spare it climbed on the dirt, and at the end some of that was missing
     */
    private List<Item> toClimbOn() {
        List<Item> items = Baritone.settings().acceptableThrowawayItems.value;
        if (!baritone.getBuilderProcess().isActive()) {
            return items;
        }
        List<Item> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparing(baritone.getBuilderProcess()::isInThePlan)); // stays in order otherwise
        return sorted;
    }

    private boolean isLastResort(ItemStack stack) {
        return baritone.getSwarmProcess() != null && baritone.getSwarmProcess().mayClimbOn(stack);
    }

    private int bestToolAgainst(Block against) {
        NonNullList<ItemStack> invy = ctx.player().getInventory().getNonEquipmentItems();
        int bestInd = -1;
        double bestSpeed = -1;
        for (int i = 0; i < invy.size(); i++) {
            ItemStack stack = invy.get(i);
            if (stack.isEmpty()) {
                continue;
            }
            if (Baritone.settings().itemSaver.value && (stack.getDamageValue() + Baritone.settings().itemSaverThreshold.value) >= stack.getMaxDamage() && stack.getMaxDamage() > 1) {
                continue;
            }
            if (stack.is(ItemTags.PICKAXES)) {
                double speed = ToolSet.calculateSpeedVsBlock(stack, against.defaultBlockState()); // takes into account enchants
                if (speed > bestSpeed) {
                    bestSpeed = speed;
                    bestInd = i;
                }
            }
        }
        return bestInd;
    }

    public boolean hasGenericThrowaway() {
        for (Item item : Baritone.settings().acceptableThrowawayItems.value) {
            if (throwaway(false, stack -> item.equals(stack.getItem()))) {
                return true;
            }
        }
        return throwaway(false, this::isLastResort);
    }

    public boolean selectThrowawayForLocation(boolean select, int x, int y, int z) {
        BlockState belongs = baritone.getBuilderProcess().placeAt(x, y, z, baritone.bsi.get0(x, y, z));
        // a carpet or a torch wouldn't hold us, nor would sand that falls into the lava below, and this is about having something to stand on
        BlockState maybe = belongs == null || MovementHelper.canWalkOnBlockState(belongs) == Ternary.NO || MovementHelper.fallsAway(belongs, baritone.bsi.get0(x, y - 1, z)) ? null : belongs;
        if (maybe != null && throwaway(select, stack -> stack.getItem() instanceof BlockItem && maybe.equals(this.stateFromHere(stack, x, y, z)))) {
            return true; // gotem
        }
        Predicate<ItemStack> sameBlock = stack -> stack.getItem() instanceof BlockItem && ((BlockItem) stack.getItem()).getBlock().equals(maybe.getBlock());
        // a chest that looks the wrong way takes longer to take out again than some dirt
        if (maybe != null && throwaway(select, stack -> sameBlock.test(stack) && !BuilderProcess.isTurnedWrong(this.stateFromHere(stack, x, y, z), maybe))) {
            return true;
        }
        // one that can be placed right now goes before one that still has to be moved to the hotbar. a jump can't wait for that
        for (Item item : toClimbOn()) {
            if (throwaway(select, stack -> item.equals(stack.getItem()), false)) {
                return true;
            }
        }
        for (Item item : toClimbOn()) {
            if (throwaway(select, stack -> item.equals(stack.getItem()))) {
                return true;
            }
        }
        return maybe != null && throwaway(select, sameBlock) || throwaway(select, this::isLastResort);
    }

    /**
     * About what this places there while he looks the way he does: on the ground below it, or against what he stands on when
     * it goes in front of his feet
     */
    private BlockState stateFromHere(ItemStack stack, int x, int y, int z) {
        BlockPos feet = ctx.playerFeet();
        Direction face = Direction.UP;
        BlockPos clicked = feet;
        Vec3 hit = ctx.player().position();
        if (y < feet.getY() && (x != feet.getX() || z != feet.getZ())) {
            face = Direction.getApproximateNearest(x - feet.getX(), 0, z - feet.getZ());
            clicked = new BlockPos(x, y, z).relative(face.getOpposite());
            hit = VecUtils.getBlockPosCenter(clicked);
        }
        return ((BlockItem) stack.getItem()).getBlock().getStateForPlacement(new BlockPlaceContext(new UseOnContext(ctx.world(), ctx.player(), InteractionHand.MAIN_HAND, stack, new BlockHitResult(hit, face, clicked, false)) {}));
    }

    /**
     * Whether what {@link #throwaway} selected this tick is still on its way to the hotbar, so what's in the hand now is
     * something else that nobody wants to use. For {@link baritone.utils.InputOverrideHandler} once a tick, forgets it
     */
    public boolean pollWaitingForThrowaway() {
        boolean waiting = waitingForThrowaway;
        waitingForThrowaway = false;
        return waiting;
    }

    public boolean throwaway(boolean select, Predicate<? super ItemStack> desired) {
        return throwaway(select, desired, mayMoveItems());
    }

    /**
     * A bot that works in a swarm carries more than fits in the hotbar
     */
    private boolean mayMoveItems() {
        return Baritone.settings().allowInventory.value || baritone.getSwarmProcess() != null && baritone.getSwarmProcess().isWorkingOnFoot();
    }

    public boolean throwaway(boolean select, Predicate<? super ItemStack> desired, boolean allowInventory) {
        LocalPlayer p = ctx.player();
        NonNullList<ItemStack> inv = p.getInventory().getNonEquipmentItems();
        if (select) {
            waitingForThrowaway = false;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack item = inv.get(i);
            // this usage of settings() is okay because it's only called once during pathing
            // (while creating the CalculationContext at the very beginning)
            // and then it's called during execution
            // since this function is never called during cost calculation, we don't need to migrate
            // acceptableThrowawayItems to the CalculationContext
            if (desired.test(item)) {
                if (select) {
                    p.getInventory().setSelectedSlot(i);
                }
                return true;
            }
        }
        if (desired.test(p.getItemBySlot(EquipmentSlot.OFFHAND))) {
            // main hand takes precedence over off hand
            // that means that if we have block A selected in main hand and block B in off hand, right clicking places block B
            // we've already checked above ^ and the main hand can't possible have an acceptablethrowawayitem
            // so we need to select in the main hand something that doesn't right click
            // so not a shovel, not a hoe, not a block, etc
            for (int i = 0; i < 9; i++) {
                ItemStack item = inv.get(i);
                if (item.isEmpty() || item.is(ItemTags.PICKAXES)) {
                    if (select) {
                        p.getInventory().setSelectedSlot(i);
                    }
                    return true;
                }
            }
        }

        if (allowInventory) {
            for (int i = 9; i < 36; i++) {
                if (desired.test(inv.get(i))) {
                    if (select) {
                        waitingForThrowaway = !requestSwapWithHotBar(i, 7);
                        p.getInventory().setSelectedSlot(7);
                    }
                    return true;
                }
            }
        }

        return false;
    }
}
