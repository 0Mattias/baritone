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

import baritone.TestSettings;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Between tools that are as fast as each other at a block, such as a sword and a pickaxe at dirt, the one that costs
 * the least gets used. And anything that isn't worn out by it, such as an empty hand, before all of them.
 */
public class ToolSetTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static int cost(Item item) {
        return ToolSet.getMaterialCost(new ItemStack(item));
    }

    @Test
    public void betterMaterialsCostMore() {
        Item[][] kinds = {
                {Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE},
                {Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD}
        };
        for (Item[] kind : kinds) {
            for (int i = 1; i < kind.length; i++) {
                assertTrue(kind[i - 1] + " and " + kind[i], cost(kind[i - 1]) < cost(kind[i]));
            }
        }
    }

    @Test
    public void whatDoesNotWearOutComesFirst() {
        int hand = ToolSet.getMaterialCost(ItemStack.EMPTY);
        assertTrue(hand < cost(Items.WOODEN_PICKAXE));
        assertTrue(hand < cost(Items.GOLDEN_SHOVEL));
        assertTrue(hand < cost(Items.DIAMOND_SWORD));
        assertTrue(cost(Items.COBBLESTONE) < cost(Items.WOODEN_PICKAXE));
    }
}
