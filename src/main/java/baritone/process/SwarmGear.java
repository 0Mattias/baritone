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

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * What a bot of a swarm needs for itself. It never tells the planner of it, so that nobody has it put that in a chest.
 */
final class SwarmGear {

    // would be gear if it weren't for the farms and ponds that they come from
    private static final Set<Item> GOODS = new HashSet<>(Arrays.asList(
            Items.CARROT, Items.POTATO, Items.POISONOUS_POTATO, Items.BEETROOT, Items.MELON_SLICE, Items.SWEET_BERRIES, Items.GLOW_BERRIES,
            Items.COD, Items.SALMON, Items.TROPICAL_FISH, Items.PUFFERFISH, Items.ROTTEN_FLESH,
            Items.FISHING_ROD
    ));
    private static final Set<Item> GEAR = new HashSet<>(Arrays.asList(
            Items.FIREWORK_ROCKET, Items.TOTEM_OF_UNDYING, Items.ENDER_PEARL, Items.ENDER_CHEST, Items.BUCKET, Items.WATER_BUCKET,
            Items.ARROW, Items.SPECTRAL_ARROW, Items.TIPPED_ARROW
    ));

    private SwarmGear() {}

    /**
     * A fishing rod that is of no use any more
     */
    static boolean isWornOut(final ItemStack stack) {
        return stack.getItem() == Items.FISHING_ROD && !SwarmFishProcess.isRod(stack);
    }

    static boolean isGear(final ItemStack stack) {
        if (isWornOut(stack)) {
            return true; // or somebody would be sent to fish with it
        }
        if (GOODS.contains(stack.getItem())) {
            return false;
        }
        return GEAR.contains(stack.getItem()) || stack.isDamageableItem() || stack.has(DataComponents.FOOD)
                || stack.getItem() instanceof PotionItem && !stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER)
                || stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemCopyStream().findAny().isPresent(); // a shulker box with something in it
    }
}
