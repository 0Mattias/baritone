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
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.process.swarm.SwarmTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Everything that a bot of a swarm does by clicking in a window: crafting, smelting, putting things on and throwing them away.
 * <p>
 * It knows no recipes. The planner says what goes where, and what should come out.
 */
public final class SwarmBenchProcess extends SwarmSkillProcess {

    // the server's answer to a click takes a moment. it gets this long, and then there's another click
    private static final int OPEN_TICKS = 20;
    private static final int MAX_OPENS = 5;
    private static final int BLIND_TICKS = 60;
    private static final int LATE_TICKS = 20;
    // if the server doesn't agree with a click it sends the slots again
    private static final int SETTLE_TICKS = 5;
    /**
     * It looks every sixth tick, and a furnace needs 200 for one, on a server that keeps up
     */
    private static final int STALL_LOOKS = 200;
    // only the server knows what a grid makes
    private static final int RESULT_TICKS = 40;
    // after this many clicks that changed nothing for good, they never will
    private static final int MAX_TRIES = 8;
    private static final float THROW_PITCH = -15;
    private static final double THROW_FAR = 6;
    private static final int AIM_TICKS = 2;

    private static final int RESULT = 0; // in the grid of a table and in that of the bag
    private static final int INPUT = 0; // in a furnace
    private static final int FUEL = 1;
    private static final int OUTPUT = 2;

    private AbstractContainerMenu opened;
    private int opens;
    private int blind; // it's there, and something is in front of it
    private int unanswered; // for so long a window may still come from the last click
    private int waiting;
    private int stalled;
    private boolean loaded; // the furnace has what it was to get
    private int lastSum;
    private boolean untidy; // something may be left on the pointer or in the grid of the bag
    private int waited;
    private int before;
    private int tries;
    private boolean settled;
    private State outcome; // it has given up, and only puts things back
    private Map<String, Integer> toThrow;
    private int remaining;
    private Rotation away; // where it throws things
    private int aimed;

    public SwarmBenchProcess(final Baritone baritone) {
        super(baritone);
    }

    @Override
    protected void start() {
        this.opens = 0;
        this.blind = 0;
        this.waiting = 0;
        this.loaded = false;
        this.waited = 0;
        this.before = -1;
        this.tries = 0;
        this.settled = false;
        this.outcome = null;
        this.stalled = 0;
        this.toThrow = new TreeMap<>(this.task.goods);
        this.remaining = -1;
        this.away = null;
        this.aimed = 0;
        this.untidy = true; // whoever was here before may have left something
    }

    /**
     * What it still holds with the pointer, and what lies in a table's grid, goes back into the bag with that
     */
    @Override
    protected void stop() {
        if (this.opened != null && ctx.player() != null && ctx.player().containerMenu == this.opened) {
            ctx.player().closeContainer();
        }
        this.opened = null;
    }

    @Override
    boolean isTidy() {
        if (ctx.player() == null) {
            return true;
        }
        if (this.unanswered > 0) {
            this.unanswered--;
            if (ctx.player().containerMenu != ctx.player().inventoryMenu) {
                ctx.player().closeContainer();
                this.unanswered = 0;
            }
            return this.unanswered == 0;
        }
        if (!this.untidy || ctx.player().containerMenu != ctx.player().inventoryMenu) {
            return true;
        }
        if (this.waiting-- > 0) {
            return false;
        }
        this.untidy = this.tidyBag(ctx.player().inventoryMenu) == SwarmClicks.Result.CLICK;
        return !this.untidy;
    }

    @Override
    void left() {
        super.left();
        this.opened = null;
        this.unanswered = 0;
        this.untidy = false;
    }

    @Override
    int remaining() {
        return this.remaining;
    }

    /**
     * One click to get the pointer and the grid empty
     */
    private SwarmClicks.Result tidyBag(final AbstractContainerMenu menu) {
        final SwarmClicks clicks = new SwarmClicks(menu);
        SwarmClicks.Result result = clicks.layDown();
        final int fields = menu instanceof CraftingMenu ? 9 : menu instanceof InventoryMenu ? 4 : 0;
        for (int i = 1; i <= fields && result == SwarmClicks.Result.THERE; i++) {
            if (!menu.getSlot(i).getItem().isEmpty()) {
                result = clicks.clear(i);
            }
        }
        this.make(menu, clicks);
        return result;
    }

    private void make(final AbstractContainerMenu menu, final SwarmClicks clicks) {
        if (clicks.click != null) {
            ctx.playerController().windowClick(menu.containerId, clicks.click.slot, clicks.click.button, clicks.click.type, ctx.player());
            this.waiting = Baritone.settings().ticksBetweenInventoryMoves.value;
        }
    }

    @Override
    protected PathingCommand work(final boolean isSafeToCancel) {
        final AbstractContainerMenu menu = ctx.player().containerMenu;
        if (this.opened != null && menu != this.opened) {
            this.opened = null; // somebody closed it, or the server did
            this.waiting = 0;
        }
        if (this.task.to == null) {
            return menu != ctx.player().inventoryMenu ? STAY : this.workIn(menu); // its player looks into something
        }
        if (menu != ctx.player().inventoryMenu) {
            if (this.opened == null && this.opens > 0) {
                this.opened = menu;
                this.unanswered = 0;
                this.waiting = OPEN_TICKS;
            }
            if (this.opened == null) {
                return STAY;
            }
            if (!this.isRightWindow(menu)) {
                return this.end(State.NO_WAY);
            }
            if (menu.getStateId() == 0) { // the window is there, and what's in it comes right after
                if (this.waiting-- <= 0) {
                    this.stop();
                }
                return STAY;
            }
            this.opens = 1;
            return this.workIn(menu);
        }
        if (this.waiting > 0) {
            this.waiting--;
            return STAY;
        }
        final BlockPos at = new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2]);
        if (ctx.playerFeet().distSqr(at) < 256 && ctx.world().getBlockState(at).isAir()) {
            return this.end(State.NO_WAY); // it isn't there any more
        }
        final Optional<Rotation> look = isSafeToCancel && ctx.player().onGround() && ctx.playerFeet().distSqr(at) < 36 ? RotationUtils.reachable(ctx, at) : Optional.empty();
        if (!look.isPresent()) {
            final Goal goal = new GoalGetToBlock(at);
            this.blind = isSafeToCancel && goal.isInGoal(ctx.playerFeet()) ? this.blind + 1 : 0;
            return this.blind > BLIND_TICKS ? this.end(State.NO_WAY) : walk(goal);
        }
        if (this.opens >= MAX_OPENS) {
            return this.end(State.NO_WAY);
        }
        baritone.getLookBehavior().updateTarget(look.get(), true);
        if (ctx.isLookingAt(at)) {
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
            this.opens++;
            this.waiting = OPEN_TICKS;
            this.unanswered = LATE_TICKS;
        }
        return STAY;
    }

    /**
     * A furnace takes its time, and it says so itself when nothing comes of that
     */
    @Override
    boolean isGettingOn() {
        return this.task != null && this.task.kind == SwarmTask.Kind.SMELT && this.opened instanceof AbstractFurnaceMenu;
    }

    private boolean isRightWindow(final AbstractContainerMenu menu) {
        return this.task.kind == SwarmTask.Kind.SMELT ? menu instanceof AbstractFurnaceMenu : menu instanceof CraftingMenu;
    }

    private PathingCommand workIn(final AbstractContainerMenu menu) {
        if (this.waiting > 0) {
            this.waiting--;
            return STAY;
        }
        final State over;
        switch (this.outcome == null ? this.task.kind : SwarmTask.Kind.HALT) {
            case HALT:
                over = this.clean(menu, this.outcome);
                break;
            case CRAFT:
                over = this.craft(menu);
                break;
            case SMELT:
                over = this.task.leave > 0 ? this.load((AbstractFurnaceMenu) menu) : this.smelt((AbstractFurnaceMenu) menu);
                break;
            case WEAR:
                over = this.wear(menu);
                break;
            default:
                over = this.toss(menu);
        }
        if (over == null) {
            return STAY;
        }
        // that is how it looks here. a server that sees it in another way says so within a moment
        if (!this.settled) {
            this.settled = true;
            this.waiting = SETTLE_TICKS;
            return STAY;
        }
        return this.end(over);
    }

    /**
     * Makes a click, or says that there is none to make
     */
    private State click(final AbstractContainerMenu menu, final SwarmClicks clicks, final SwarmClicks.Result result) {
        this.settled &= result != SwarmClicks.Result.CLICK;
        this.make(menu, clicks);
        switch (result) {
            case OUT:
                return State.OUT;
            case FULL:
                return State.FULL;
            default:
                return null;
        }
    }

    /**
     * The end of something with a grid: first everything out of it
     */
    private State clean(final AbstractContainerMenu menu, final State over) {
        this.outcome = over == State.DONE ? null : over; // or it would lay all of it out again
        final SwarmClicks.Result result = this.tidyBag(menu);
        this.settled &= result != SwarmClicks.Result.CLICK;
        return result == SwarmClicks.Result.CLICK ? null : over;
    }

    /**
     * How often a click like the last one was made without anything to show for it
     */
    private boolean isHopeless(final int now) {
        this.tries = now == this.before ? this.tries + 1 : 0;
        this.before = now;
        return this.tries > MAX_TRIES;
    }

    private State craft(final AbstractContainerMenu menu) {
        final Predicate<ItemStack> made = SwarmClicks.named(this.task.what);
        final int have = SwarmClicks.count(menu, made);
        this.remaining = Math.max(0, this.task.count - have);
        if (this.remaining == 0) {
            return this.clean(menu, State.DONE);
        }
        final ItemStack result = menu.getSlot(RESULT).getItem();
        // one of them first, and the server says how many that makes
        final int gives = made.test(result) ? result.getCount() : this.remaining;
        final int sets = Math.min((this.remaining + gives - 1) / gives, this.setsLeft(menu));
        if (sets == 0) {
            return this.clean(menu, State.OUT);
        }
        final List<SwarmClicks.Want> wants = new ArrayList<>();
        for (int i = 0; i < this.task.names.size(); i++) {
            final String name = this.task.names.get(i);
            wants.add(new SwarmClicks.Want(i + 1, name.isEmpty() ? stack -> false : SwarmClicks.named(name), name.isEmpty() ? 0 : sets));
        }
        final SwarmClicks clicks = new SwarmClicks(menu);
        final SwarmClicks.Result next = clicks.toward(wants);
        // two kinds of planks don't go into one field, so there may be enough for all of it and not lie right. then one at a time
        final boolean some = next == SwarmClicks.Result.OUT && made.test(result) && menu.getCarried().isEmpty();
        if (next != SwarmClicks.Result.THERE && !some) {
            this.waited = 0;
            final State over = this.click(menu, clicks, next);
            return over == null ? null : this.clean(menu, over);
        }
        if (made.test(result)) {
            this.waited = 0;
            if (this.isHopeless(have)) {
                return this.clean(menu, State.FULL);
            }
            // takes it as often as there are sets in the grid
            this.click(menu, clicks, clicks.click(RESULT, 0, ClickType.QUICK_MOVE));
            this.waiting = SETTLE_TICKS;
            return null;
        }
        return ++this.waited < RESULT_TICKS ? null : this.clean(menu, State.NOTHING);
    }

    /**
     * How often what it carries and what lies in the grid is enough for all of it
     */
    private int setsLeft(final AbstractContainerMenu menu) {
        final Map<String, Integer> fields = new HashMap<>();
        for (final String name : this.task.names) {
            if (!name.isEmpty()) {
                fields.merge(name, 1, Integer::sum);
            }
        }
        int sets = 64;
        for (final Map.Entry<String, Integer> field : fields.entrySet()) {
            final Predicate<ItemStack> what = SwarmClicks.named(field.getKey());
            int count = SwarmClicks.count(menu, what);
            for (int i = 0; i < this.task.names.size(); i++) {
                final ItemStack there = menu.getSlot(i + 1).getItem();
                count += this.task.names.get(i).equals(field.getKey()) && what.test(there) ? there.getCount() : 0;
                sets = what.test(there) ? Math.min(sets, there.getMaxStackSize()) : sets;
            }
            for (final Slot slot : SwarmClicks.bag(menu)) {
                sets = what.test(slot.getItem()) ? Math.min(sets, slot.getItem().getMaxStackSize()) : sets;
            }
            sets = Math.min(sets, count / field.getValue());
        }
        return sets;
    }

    /**
     * The fuel first, because it begins to burn as soon as there is something to smelt
     */
    private State load(final AbstractFurnaceMenu menu) {
        final Predicate<ItemStack> from = SwarmClicks.named(this.task.from);
        final ItemStack input = menu.getSlot(INPUT).getItem();
        this.remaining = this.task.count - (from.test(input) ? input.getCount() : 0);
        this.loaded |= this.remaining <= 0;
        if (this.loaded) {
            this.remaining = 0;
            return this.clean(menu, State.DONE);
        }
        final SwarmClicks clicks = new SwarmClicks(menu);
        final List<SwarmClicks.Want> wants = new ArrayList<>();
        wants.add(new SwarmClicks.Want(FUEL, SwarmClicks.named(this.task.fuel), menu.isLit() ? 0 : this.task.leave));
        wants.add(new SwarmClicks.Want(INPUT, from, this.task.count));
        final SwarmClicks.Result next = clicks.toward(wants);
        return next == SwarmClicks.Result.OUT ? this.clean(menu, State.OUT) : this.click(menu, clicks, next);
    }

    private State smelt(final AbstractFurnaceMenu menu) {
        final SwarmClicks clicks = new SwarmClicks(menu);
        final Predicate<ItemStack> made = SwarmClicks.named(this.task.what);
        final ItemStack output = menu.getSlot(OUTPUT).getItem();
        final ItemStack input = menu.getSlot(INPUT).getItem();
        final int have = SwarmClicks.count(menu, made);
        this.remaining = Math.max(0, this.task.count - have);
        final int sum = have + output.getCount() - input.getCount();
        this.stalled = sum == this.lastSum ? this.stalled + 1 : 0;
        this.lastSum = sum;
        if (this.stalled > STALL_LOOKS && output.isEmpty() && this.remaining > 0 && menu.getCarried().isEmpty()) {
            return State.NOTHING; // nothing comes of that in here
        }
        if (!output.isEmpty()) { // also somebody else's, or nothing would ever come out
            return this.isHopeless(have) ? State.FULL : this.click(menu, clicks, clicks.clear(OUTPUT));
        }
        if (!menu.getCarried().isEmpty() && this.remaining == 0) {
            return this.click(menu, clicks, clicks.layDown());
        }
        if (this.remaining == 0) {
            // what is left over is of more use in the bag. if that's full it stays
            for (final int slot : new int[]{INPUT, FUEL}) {
                if (!menu.getSlot(slot).getItem().isEmpty() && clicks.clear(slot) == SwarmClicks.Result.CLICK) {
                    return this.click(menu, clicks, SwarmClicks.Result.CLICK);
                }
            }
            return State.DONE;
        }
        final Predicate<ItemStack> from = SwarmClicks.named(this.task.from);
        final Predicate<ItemStack> fuel = SwarmClicks.named(this.task.fuel);
        final int inside = from.test(input) ? input.getCount() : 0;
        final int raw = Math.min(Math.min(64, this.remaining), inside + SwarmClicks.count(menu, from));
        if (raw == 0) {
            return State.OUT;
        }
        final boolean cold = !menu.isLit() && menu.getSlot(FUEL).getItem().isEmpty();
        if (cold && SwarmClicks.count(menu, fuel) == 0) { // then nobody waits for what is in there
            return !input.isEmpty() && clicks.clear(INPUT) == SwarmClicks.Result.CLICK ? this.click(menu, clicks, SwarmClicks.Result.CLICK) : this.clean(menu, State.OUT);
        }
        final List<SwarmClicks.Want> wants = new ArrayList<>();
        wants.add(new SwarmClicks.Want(INPUT, from, raw));
        // one after the other. it burns whether there is anything to smelt or not, so nothing goes to waste
        wants.add(new SwarmClicks.Want(FUEL, fuel, cold || !menu.getSlot(FUEL).getItem().isEmpty() ? 1 : 0));
        final SwarmClicks.Result next = clicks.toward(wants);
        if (next == SwarmClicks.Result.OUT && !cold) {
            return null; // what is in there goes on, and what doesn't stack with it follows
        }
        if (next == SwarmClicks.Result.THERE) {
            this.settled = false;
            this.waiting = SETTLE_TICKS;
            return null;
        }
        final State over = this.click(menu, clicks, next);
        if (next == SwarmClicks.Result.CLICK && cold) {
            this.waiting = Math.max(this.waiting, SETTLE_TICKS); // it takes the fuel at once, and here that shows a little later
        }
        return over;
    }

    private State wear(final AbstractContainerMenu menu) {
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        final SwarmClicks clicks = new SwarmClicks(menu);
        final int place = this.place(menu, what);
        this.remaining = 1;
        if (place >= 0 && what.test(menu.getSlot(place).getItem()) && !(this.task.fresh && isBetter(menu, what, menu.getSlot(place).getItem()))) {
            this.remaining = 0;
            return this.clean(menu, State.DONE);
        }
        final ItemStack held = menu.getCarried();
        if (what.test(held)) {
            if (place < 0 || this.isHopeless(1)) {
                return this.clean(menu, State.NOTHING);
            }
            return this.click(menu, clicks, clicks.click(place, 0, ClickType.PICKUP)); // and what it wore comes up in its place
        }
        if (!held.isEmpty()) {
            return this.click(menu, clicks, clicks.layDown());
        }
        final Slot best = best(menu, what, false);
        return best == null ? State.OUT : place < 0 || this.isHopeless(1) ? State.NOTHING : this.click(menu, clicks, clicks.click(best.index, 0, ClickType.PICKUP));
    }

    /**
     * Whether it carries one that is less worn out than this
     */
    private static boolean isBetter(final AbstractContainerMenu menu, final Predicate<ItemStack> what, final ItemStack worn) {
        final Slot best = best(menu, what, false);
        return best != null && best.getItem().getDamageValue() < worn.getDamageValue()
                || what.test(menu.getCarried()) && menu.getCarried().getDamageValue() < worn.getDamageValue();
    }

    /**
     * The slot of the bag's window that this is worn in, or -1 if it isn't
     */
    private int place(final AbstractContainerMenu menu, final Predicate<ItemStack> what) {
        if (this.task.side != null) {
            return slotOf(EquipmentSlot.byName(this.task.side));
        }
        final ItemStack held = menu.getCarried();
        final Slot slot = what.test(held) ? null : best(menu, what, false);
        final Equippable equippable = (slot == null ? held : slot.getItem()).get(DataComponents.EQUIPPABLE);
        if (equippable != null) {
            return slotOf(equippable.slot());
        }
        for (int i = InventoryMenu.ARMOR_SLOT_START; i < InventoryMenu.ARMOR_SLOT_END; i++) {
            if (what.test(menu.getSlot(i).getItem())) {
                return i; // it has it on
            }
        }
        return what.test(menu.getSlot(InventoryMenu.SHIELD_SLOT).getItem()) ? InventoryMenu.SHIELD_SLOT : -1;
    }

    private static int slotOf(final EquipmentSlot slot) {
        switch (slot) {
            case HEAD:
                return InventoryMenu.ARMOR_SLOT_START;
            case CHEST:
                return InventoryMenu.ARMOR_SLOT_START + 1;
            case LEGS:
                return InventoryMenu.ARMOR_SLOT_START + 2;
            case FEET:
                return InventoryMenu.ARMOR_SLOT_START + 3;
            case OFFHAND:
                return InventoryMenu.SHIELD_SLOT;
            default:
                return -1;
        }
    }

    /**
     * The one that is the least worn out, or the most
     */
    private static Slot best(final AbstractContainerMenu menu, final Predicate<ItemStack> what, final boolean worst) {
        Slot best = null;
        for (final Slot slot : SwarmClicks.bag(menu)) {
            if (what.test(slot.getItem()) && (best == null || slot.getItem().getDamageValue() != best.getItem().getDamageValue() && slot.getItem().getDamageValue() > best.getItem().getDamageValue() == worst)) {
                best = slot;
            }
        }
        return best;
    }

    /**
     * The way in which it is furthest to the next wall
     */
    private float widest() {
        final Vec3 eyes = ctx.player().getEyePosition(1);
        double best = -1;
        float widest = 0;
        for (int yaw = 0; yaw < 360; yaw += 15) {
            final Vec3 to = eyes.add(RotationUtils.calcLookDirectionFromRotation(new Rotation(yaw, 0)).scale(THROW_FAR));
            final double far = ctx.world().clip(new ClipContext(eyes, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx.player())).getLocation().distanceTo(eyes);
            if (far > best + 0.1) {
                best = far;
                widest = yaw;
            }
        }
        return widest;
    }

    private State toss(final AbstractContainerMenu menu) {
        final SwarmClicks clicks = new SwarmClicks(menu);
        if (!menu.getCarried().isEmpty()) {
            return this.click(menu, clicks, clicks.layDown());
        }
        this.remaining = 0;
        for (final Map.Entry<String, Integer> goods : this.toThrow.entrySet()) {
            final Predicate<ItemStack> what = SwarmClicks.named(goods.getKey());
            final Slot slot = goods.getValue() == 0 ? null : best(menu, what, true);
            if (slot == null) {
                continue;
            }
            this.remaining += goods.getValue();
            // right in front of a wall it would lie at its feet and be back at once
            if (this.away == null) {
                this.away = new Rotation(this.widest(), THROW_PITCH);
            }
            baritone.getLookBehavior().updateTarget(this.away, true);
            if (++this.aimed <= AIM_TICKS) {
                this.settled = false;
                return null;
            }
            final boolean all = slot.getItem().getCount() <= goods.getValue();
            goods.setValue(goods.getValue() - (all ? slot.getItem().getCount() : 1));
            return this.click(menu, clicks, clicks.click(slot.index, all ? 1 : 0, ClickType.THROW));
        }
        return State.DONE;
    }
}
