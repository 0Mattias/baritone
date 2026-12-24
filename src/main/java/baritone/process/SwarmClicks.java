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

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Works out one click after the other to get certain things into certain slots of a window. It goes by what is there right now
 * and not by what it has clicked before, so a click that the server takes back is just made again.
 */
final class SwarmClicks {

    static final class Click {
        final int slot;
        final int button;
        final ContainerInput type;

        Click(final int slot, final int button, final ContainerInput type) {
            this.slot = slot;
            this.button = button;
            this.type = type;
        }
    }

    /**
     * What a slot should hold, at least so many of it
     */
    static final class Want {
        final int slot;
        final Predicate<ItemStack> what;
        final int count;

        Want(final int slot, final Predicate<ItemStack> what, final int count) {
            this.slot = slot;
            this.what = what;
            this.count = count;
        }
    }

    enum Result {
        /**
         * There is a click to make
         */
        CLICK,
        /**
         * Everything is where it should be, and nothing is on the pointer
         */
        THERE,
        /**
         * It doesn't carry enough of something
         */
        OUT,
        /**
         * What is on the pointer or in the way has nowhere to go
         */
        FULL
    }

    private final AbstractContainerMenu menu;
    Click click;

    SwarmClicks(final AbstractContainerMenu menu) {
        this.menu = menu;
    }

    /**
     * Those of the bag, without what is worn and without the off hand
     */
    static List<Slot> bag(final AbstractContainerMenu menu) {
        final List<Slot> bag = new ArrayList<>();
        for (final Slot slot : menu.slots) {
            if (slot.container instanceof Inventory && slot.getContainerSlot() < 36) {
                bag.add(slot);
            }
        }
        return bag;
    }

    /**
     * Whether something goes by this name, as the planner has it. One with a {@code #} in front is a tag
     */
    static Predicate<ItemStack> named(final String name) {
        if (!name.startsWith("#")) {
            return stack -> !stack.isEmpty() && SwarmPlan.name(stack.getItem()).equals(name);
        }
        final Identifier id = Identifier.tryParse(name.substring(1));
        if (id == null) {
            return stack -> false;
        }
        final TagKey<Item> tag = TagKey.create(Registries.ITEM, id);
        return stack -> !stack.isEmpty() && stack.is(tag);
    }

    static int count(final AbstractContainerMenu menu, final Predicate<ItemStack> what) {
        int count = what.test(menu.getCarried()) ? menu.getCarried().getCount() : 0;
        for (final Slot slot : bag(menu)) {
            count += what.test(slot.getItem()) ? slot.getItem().getCount() : 0;
        }
        return count;
    }

    /**
     * What to do next. {@link #click} has the click, if there is one
     */
    Result toward(final List<Want> wants) {
        this.click = null;
        final ItemStack held = this.menu.getCarried();
        if (held.isEmpty()) {
            for (final Want want : wants) {
                final ItemStack there = this.menu.getSlot(want.slot).getItem();
                if (!there.isEmpty() && !want.what.test(there)) {
                    return this.clear(want.slot);
                }
            }
        }
        for (final Want want : wants) {
            final ItemStack there = this.menu.getSlot(want.slot).getItem();
            final int lacks = want.count - there.getCount();
            if (lacks <= 0 || !there.isEmpty() && !want.what.test(there)) {
                continue;
            }
            if (held.isEmpty()) {
                final Slot from = find(bag(this.menu), slot -> want.what.test(slot.getItem()) && (there.isEmpty() || ItemStack.isSameItemSameComponents(there, slot.getItem())));
                return from == null ? Result.OUT : this.click(from.index, 0, ContainerInput.PICKUP);
            }
            if (want.what.test(held) && (there.isEmpty() || ItemStack.isSameItemSameComponents(there, held))) {
                return this.click(want.slot, held.getCount() <= lacks ? 0 : 1, ContainerInput.PICKUP);
            }
        }
        return held.isEmpty() ? Result.THERE : this.layDown();
    }

    /**
     * Back into the bag with what a slot holds
     */
    Result clear(final int slot) {
        final ItemStack there = this.menu.getSlot(slot).getItem();
        return this.placeFor(there) == null ? Result.FULL : this.click(slot, 0, ContainerInput.QUICK_MOVE);
    }

    /**
     * Back into the bag with what is on the pointer
     */
    Result layDown() {
        final ItemStack held = this.menu.getCarried();
        if (held.isEmpty()) {
            return Result.THERE;
        }
        final Slot to = this.placeFor(held);
        return to == null ? Result.FULL : this.click(to.index, 0, ContainerInput.PICKUP);
    }

    /**
     * Another stack like it with room for more, or an empty slot
     */
    private Slot placeFor(final ItemStack stack) {
        final List<Slot> bag = bag(this.menu);
        final Slot like = find(bag, slot -> !slot.getItem().isEmpty() && ItemStack.isSameItemSameComponents(slot.getItem(), stack) && slot.getItem().getCount() < slot.getMaxStackSize(slot.getItem()));
        return like != null ? like : find(bag, slot -> slot.getItem().isEmpty());
    }

    Result click(final int slot, final int button, final ContainerInput type) {
        this.click = new Click(slot, button, type);
        return Result.CLICK;
    }

    static Slot find(final List<Slot> slots, final Predicate<Slot> what) {
        return slots.stream().filter(what).findFirst().orElse(null);
    }
}
