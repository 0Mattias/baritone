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

package baritone.pathing.movement;

import baritone.TestSettings;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * In adventure mode nothing can be broken or placed, except with items that have a component for it. Here it's the one
 * that tools have, which is as good as any other.
 */
public class AdventureModeTest {

    private static boolean may(GameType mode, List<ItemStack> items) {
        return CalculationContext.mayChangeBlocks(mode, items, DataComponents.TOOL);
    }

    @Test
    public void onlyInSurvivalAndCreative() {
        List<ItemStack> nothing = Collections.emptyList();
        assertTrue(may(GameType.SURVIVAL, nothing));
        assertTrue(may(GameType.CREATIVE, nothing));
        assertFalse(may(GameType.ADVENTURE, nothing));
        assertFalse(may(GameType.SPECTATOR, nothing));
        assertTrue("not known yet", may(null, nothing));
    }

    @Test
    public void exceptWithTheRightItem() {
        TestSettings.get(); // before anything of the game is touched
        List<ItemStack> dirt = Arrays.asList(ItemStack.EMPTY, new ItemStack(Items.DIRT));
        List<ItemStack> pickaxe = Arrays.asList(ItemStack.EMPTY, new ItemStack(Items.DIAMOND_PICKAXE));
        assertFalse(may(GameType.ADVENTURE, dirt));
        assertTrue(may(GameType.ADVENTURE, pickaxe));
        assertFalse(may(GameType.SPECTATOR, pickaxe));
    }
}
