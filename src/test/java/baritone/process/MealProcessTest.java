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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import baritone.TestSettings;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * When a bot that builds stops for a meal, and what it takes for that. How it eats is tried in the game.
 */
public class MealProcessTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get(); // and the game's items with them
    }

    @Test
    public void eatsBeforeItStopsHealing() {
        assertFalse("full", MealProcess.isHungry(20, 20, 20));
        assertFalse("that heals by itself", MealProcess.isHungry(18, 10, 20));
        assertTrue("it doesn't any more", MealProcess.isHungry(17, 10, 20));
        assertFalse("not for a scratch", MealProcess.isHungry(17, 16, 20));
        assertTrue(MealProcess.isHungry(14, 20, 20));
    }

    @Test
    public void takesWhatDoesItGood() {
        assertTrue(MealProcess.isMeal(new ItemStack(Items.BREAD)));
        assertTrue(MealProcess.isMeal(new ItemStack(Items.COOKED_BEEF)));
        assertFalse(MealProcess.isMeal(new ItemStack(Items.ROTTEN_FLESH)));
        assertFalse("for worse days", MealProcess.isMeal(new ItemStack(Items.GOLDEN_APPLE)));
        assertFalse(MealProcess.isMeal(new ItemStack(Items.DIRT)));
        assertFalse(MealProcess.isMeal(ItemStack.EMPTY));
    }
}
