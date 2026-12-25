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

package baritone.process;

import baritone.Baritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.process.elytra.ElytraBehavior;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Goes to a chest for a bot of a swarm, see {@link SwarmProcess}, and takes things out or puts them in. A barrel and a
 * shulker box count as chests too.
 */
public final class SwarmChestProcess extends BaritoneProcessHelper {

    public enum State {
        /**
         * Not told to go to any
         */
        NONE,
        GOING,
        DONE,
        /**
         * It can't get there or can't open it, or it isn't a chest
         */
        NO_WAY,
        /**
         * It couldn't put in all that it should have
         */
        FULL,
        /**
         * Something else took over, like a command of the player
         */
        PUSHED_ASIDE
    }

    // the server's answer to a click takes a moment. it gets this long, and then there's another click
    private static final int OPEN_TICKS = 20;
    private static final int MAX_OPENS = 5;
    private static final int BLIND_TICKS = 60;
    // if the server doesn't agree with a click it sends all of the chest again
    private static final int SETTLE_TICKS = 20;

    private State state = State.NONE;
    private BlockPos chest;
    private boolean putting;
    // what to take, or what to keep
    private Map<String, Integer> goods;
    private Map<String, Integer> had; // of each of those when the first window opened
    private AbstractContainerMenu opened;
    private int opens;
    private int blind; // it's there, and something is in front of it
    private final LateWindows late = new LateWindows();
    private int waiting;
    private boolean noWay;
    // for moving one stack, or a part of it
    private final Deque<Click> clicks = new ArrayDeque<>();
    private int settling;
    private boolean full;
    private Map<String, Integer> holds;
    private int room;

    private static final class Click {
        private final int slot;
        private final int button;
        private final ContainerInput type;

        private Click(final int slot, final int button, final ContainerInput type) {
            this.slot = slot;
            this.button = button;
            this.type = type;
        }
    }

    public SwarmChestProcess(final Baritone baritone) {
        super(baritone);
    }

    /**
     * @param goods what to take, or what to keep and put in everything else
     */
    void go(final BlockPos chest, final boolean putting, final Map<String, Integer> goods) {
        this.drop();
        this.chest = chest;
        this.putting = putting;
        this.goods = new TreeMap<>(goods);
        this.had = null;
        this.state = State.GOING;
    }

    void drop() {
        this.close();
        this.state = State.NONE;
        this.chest = null;
        this.opens = 0;
        this.blind = 0;
        this.waiting = 0;
        this.noWay = false;
        this.full = false;
        this.holds = null;
    }

    /**
     * What it still holds with the pointer goes back to where there is room
     */
    private void close() {
        if (this.opened != null && ctx.player() != null && ctx.player().containerMenu == this.opened) {
            ctx.player().closeContainer();
        }
        this.opened = null;
        this.clicks.clear();
        this.settling = 0;
    }

    /**
     * Closes a window that comes after {@link #drop}, once a tick
     *
     * @return whether none will come any more
     */
    boolean isShut() {
        if (this.late.mayCome() && ctx.player() != null && ctx.player().containerMenu != ctx.player().inventoryMenu) {
            ctx.player().closeContainer();
            this.late.came();
        }
        return this.late.isOver();
    }

    /**
     * It's in another world, and nothing comes from the last one
     */
    void left() {
        this.drop();
        this.late.none();
    }

    public State state() {
        return this.state;
    }

    boolean isOpen() {
        return this.opened != null;
    }

    boolean pollNoWay() {
        final boolean noWay = this.noWay;
        this.noWay = false;
        return noWay;
    }

    /**
     * What is in the chest since it's done there, or {@code null}
     */
    Map<String, Integer> holds() {
        return this.holds;
    }

    /**
     * Empty slots in there
     */
    int room() {
        return this.room;
    }

    @Override
    public boolean isActive() {
        return this.state == State.GOING;
    }

    @Override
    public PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        this.noWay |= calcFailed;
        final AbstractContainerMenu menu = ctx.player().containerMenu;
        if (this.opened != null && menu != this.opened) {
            this.opened = null; // somebody closed it, or the server did
            this.clicks.clear();
            this.settling = 0;
        }
        if (menu != ctx.player().inventoryMenu) {
            if (this.opened == null && this.opens > 0) {
                this.opened = menu;
                this.late.came();
                this.full = false;
                this.waiting = OPEN_TICKS;
                if (this.had == null) {
                    this.had = new TreeMap<>();
                    this.goods.keySet().forEach(name -> this.had.put(name, this.has(name)));
                }
            }
            if (this.opened != null) {
                this.work();
            } // else its player looks into something
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (this.waiting > 0) {
            this.waiting--;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (ctx.world().getChunkSource().hasChunk(this.chest.getX() >> 4, this.chest.getZ() >> 4) && !isChest(ctx.world().getBlockState(this.chest).getBlock())) {
            return this.end(State.NO_WAY);
        }
        final Optional<Rotation> look = isSafeToCancel && ctx.player().onGround() && ctx.playerFeet().distSqr(this.chest) < 36 ? RotationUtils.reachable(ctx, this.chest) : Optional.empty();
        if (look.isPresent()) {
            if (this.opens >= MAX_OPENS) {
                return this.end(State.NO_WAY); // something on top of it, or somebody else's
            }
            baritone.getLookBehavior().updateTarget(look.get(), true);
            if (ctx.isLookingAt(this.chest)) {
                baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                this.opens++;
                this.waiting = OPEN_TICKS;
                this.late.click();
            }
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        final Goal goal = new GoalGetToBlock(this.chest);
        this.blind = isSafeToCancel && goal.isInGoal(ctx.playerFeet()) ? this.blind + 1 : 0;
        if (this.blind > BLIND_TICKS) {
            return this.end(State.NO_WAY);
        }
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    private PathingCommand end(final State state) {
        this.close();
        this.state = state;
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    static boolean isChest(final Block block) {
        return block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock;
    }

    /**
     * With the window open: a click every few ticks, and then a look at what's in there
     */
    private void work() {
        if (this.opened.getStateId() == 0) {
            // the window is there, and what's in it comes right after
            if (this.waiting-- <= 0) {
                this.close();
            }
            return;
        }
        if (this.settling > 0) {
            if (--this.settling == 0) {
                if (!this.full && this.next()) {
                    return; // the server didn't agree, or somebody else was faster
                }
                this.look();
                this.end(this.full ? State.FULL : State.DONE);
            }
            return;
        }
        if (--this.waiting > 0) {
            return;
        }
        if (this.clicks.isEmpty() && !this.next()) {
            this.settling = SETTLE_TICKS;
            return;
        }
        final Click click = this.clicks.poll();
        ctx.playerController().windowClick(this.opened.containerId, click.slot, click.button, click.type, ctx.player());
        this.waiting = Baritone.settings().ticksBetweenInventoryMoves.value;
    }

    private void look() {
        this.holds = new TreeMap<>();
        this.room = 0;
        for (final Slot slot : this.slots(true)) {
            if (slot.getItem().isEmpty()) {
                this.room++;
            } else if (!SwarmGear.isWornOut(slot.getItem())) {
                this.holds.merge(SwarmPlan.name(slot.getItem().getItem()), slot.getItem().getCount(), Integer::sum);
            }
        }
    }

    /**
     * Those of the chest, or the bot's own with the hotbar last
     */
    private List<Slot> slots(final boolean ofChest) {
        final List<Slot> slots = new ArrayList<>();
        for (final Slot slot : this.opened.slots) {
            if (slot.container instanceof Inventory != ofChest) {
                slots.add(slot);
            }
        }
        return slots;
    }

    /**
     * Works out the clicks for one more stack, or a part of one
     *
     * @return whether there is one
     */
    private boolean next() {
        for (final Slot from : this.slots(!this.putting)) {
            final ItemStack stack = from.getItem();
            if (stack.isEmpty() || SwarmGear.isWornOut(stack) || this.putting && SwarmGear.isGear(stack)) {
                continue;
            }
            final String name = SwarmPlan.name(stack.getItem());
            final int wanted = this.putting ? this.carries(name) - this.goods.getOrDefault(name, 0) : this.goods.getOrDefault(name, 0) + this.had.getOrDefault(name, 0) - this.has(name);
            if (wanted <= 0) {
                continue;
            }
            final boolean toHotbar = !this.putting && !Baritone.settings().allowInventory.value && ElytraBehavior.isFireworks(stack);
            if (toHotbar && this.makeRoomInHotbar(stack)) {
                return true;
            }
            final List<Slot> to = this.slots(this.putting);
            if (toHotbar && to.stream().anyMatch(slot -> isHotbar(slot) && takes(slot, stack))) {
                to.removeIf(slot -> !isHotbar(slot));
            }
            // another stack like it first, and only as many as fit there
            Slot into = find(to, slot -> !slot.getItem().isEmpty() && ItemStack.isSameItemSameComponents(slot.getItem(), stack) && slot.getItem().getCount() < slot.getMaxStackSize(slot.getItem()));
            int fits = into == null ? 0 : into.getMaxStackSize(into.getItem()) - into.getItem().getCount();
            if (into == null) {
                into = find(to, slot -> slot.getItem().isEmpty() && slot.mayPlace(stack));
                fits = into == null ? 0 : into.getMaxStackSize(stack);
            }
            if (into == null) {
                this.full = this.putting; // a bag that is full has taken as many as there was room for
                continue; // of something else there may be room
            }
            final int count = Math.min(Math.min(wanted, fits), stack.getCount());
            this.move(from.index, into.index, count, stack.getCount(), count == fits);
            return true;
        }
        return false;
    }

    /**
     * Without allowInventory a flight only gets at the fireworks in the hotbar. If nothing more fits there, whatever is neither
     * gear nor a firework gives up its place, as long as there is another one for it
     *
     * @return whether that takes some clicks first
     */
    private boolean makeRoomInHotbar(final ItemStack stack) {
        final List<Slot> own = this.slots(false);
        if (own.stream().anyMatch(slot -> isHotbar(slot) && takes(slot, stack))) {
            return false;
        }
        final Slot from = find(own, slot -> isHotbar(slot) && !ElytraBehavior.isFireworks(slot.getItem()) && !SwarmGear.isGear(slot.getItem()));
        final Slot into = find(own, slot -> !isHotbar(slot) && slot.getItem().isEmpty());
        if (from == null || into == null) {
            return false;
        }
        this.move(from.index, into.index, from.getItem().getCount(), from.getItem().getCount(), false);
        return true;
    }

    private static boolean isHotbar(final Slot slot) {
        return slot.container instanceof Inventory && slot.getContainerSlot() < 9;
    }

    private static boolean takes(final Slot slot, final ItemStack stack) {
        return slot.getItem().isEmpty() || ItemStack.isSameItemSameComponents(slot.getItem(), stack) && slot.getItem().getCount() < slot.getMaxStackSize(slot.getItem());
    }

    private static Slot find(final List<Slot> slots, final Predicate<Slot> what) {
        return slots.stream().filter(what).findFirst().orElse(null);
    }

    // without its gear, which it doesn't put away
    private int carries(final String name) {
        return this.count(name, stack -> !SwarmGear.isGear(stack));
    }

    private int has(final String name) {
        return this.count(name, stack -> !SwarmGear.isWornOut(stack));
    }

    private int count(final String name, final Predicate<ItemStack> which) {
        int count = 0;
        for (final Slot slot : this.slots(false)) {
            final ItemStack stack = slot.getItem();
            if (!stack.isEmpty() && which.test(stack) && SwarmPlan.name(stack.getItem()).equals(name)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /**
     * Takes the whole stack up and lays it down over there. If only some of it goes there, either lays down one after the
     * other, or gives back one after the other until only as many are left
     *
     * @param fills whether no more fit there. Then the rest stays with the pointer by itself
     */
    private void move(final int from, final int to, final int count, final int of, final boolean fills) {
        this.clicks.add(new Click(from, 0, ContainerInput.PICKUP));
        if (count < of && !fills && count <= of - count) {
            for (int i = 0; i < count; i++) {
                this.clicks.add(new Click(to, 1, ContainerInput.PICKUP));
            }
            this.clicks.add(new Click(from, 0, ContainerInput.PICKUP));
            return;
        }
        for (int i = count; i < of && !fills; i++) {
            this.clicks.add(new Click(from, 1, ContainerInput.PICKUP));
        }
        this.clicks.add(new Click(to, 0, ContainerInput.PICKUP));
        if (count < of && fills) {
            this.clicks.add(new Click(from, 0, ContainerInput.PICKUP));
        }
    }

    @Override
    public void onLostControl() {
        if (this.isActive()) {
            this.drop();
            this.state = State.PUSHED_ASIDE;
        }
    }

    @Override
    public String displayName0() {
        return "Swarm - at a chest";
    }
}
