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
import baritone.api.Settings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Without depth strider, water is slower than land, and the pathfinder has to know that or it wades across lakes that
 * are quicker to walk around.
 */
public class WaterSpeedTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static CalculationContext context(boolean canSprint) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {};
        return new CalculationContext(null, true, null, null, bsi, null, false, false, canSprint, 0, CalculationContext.waterSpeedMultiplier(slot -> ItemStack.EMPTY));
    }

    @Test
    public void nothingWornIsNoHelpInWater() {
        assertEquals(0, CalculationContext.waterSpeedMultiplier(slot -> ItemStack.EMPTY), 0);
    }

    @Test
    public void waterIsSlowerThanLand() {
        Settings settings = TestSettings.get();
        boolean swimming = settings.allowSwimming.value;
        try {
            settings.allowSwimming.value = false;
            assertEquals(ActionCosts.WALK_ONE_IN_WATER_COST, context(true).waterWalkSpeed, 0);
            settings.allowSwimming.value = true;
            // swims, which is still slower than sprinting around
            assertEquals(ActionCosts.SWIM_ONE_BLOCK_COST, context(true).waterWalkSpeed, 0);
            assertTrue(context(true).waterWalkSpeed > ActionCosts.SPRINT_ONE_BLOCK_COST);
            // too hungry to sprint is too hungry to swim
            assertEquals(ActionCosts.WALK_ONE_IN_WATER_COST, context(false).waterWalkSpeed, 0);
        } finally {
            settings.allowSwimming.value = swimming;
        }
    }
}
