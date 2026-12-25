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

package baritone.process.elytra;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.process.ElytraProcess;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A nether that a server has beside the usual one isn't called the nether. It may have no roof, and then paths under it would never end.
 */
public class SecondNetherTest {

    private Settings settings;
    private ElytraTestGame game;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        settings.elytraUseCache.value = false; // there is no directory for a world here
    }

    @After
    public void restore() {
        settings.elytraUseCache.reset();
        settings.elytraAllowAboveRoof.reset();
        game.close();
    }

    // the name only has to be another one
    private void join(ResourceKey<Level> name, ResourceKey<DimensionType> type) {
        game = new ElytraTestGame(name, type);
        game.standAt(new Vec3(8.5, 70, 8.5));
    }

    private int height() {
        NetherPathfinderContext terrain = new NetherPathfinderContext(1, null, game.world());
        try {
            return terrain.getMaxHeight();
        } finally {
            terrain.destroy();
        }
    }

    private boolean fliesOverTheRoof() {
        NetherPathfinderContext terrain = new NetherPathfinderContext(1, null, game.world());
        ElytraBehavior flight = new ElytraBehavior(game.baritone, null, terrain, new BlockPos(1500, 64, 8), false);
        try {
            return flight.pathFinder != terrain;
        } finally {
            flight.destroy();
            terrain.destroy();
        }
    }

    @Test
    public void staysUnderTheRoof() {
        join(Level.NETHER, BuiltinDimensionTypes.NETHER);
        assertEquals(128, height());
        assertFalse("a path through the roof, up to above the build limit", fliesOverTheRoof());
        ElytraProcess process = (ElytraProcess) ElytraProcess.create(game.baritone);
        try {
            process.pathTo(new BlockPos(1500, 200, 8));
            fail("goes for something above the roof");
        } catch (IllegalArgumentException expected) {
            assertFalse(process.isActive());
        }
        settings.elytraAllowAboveRoof.value = true;
        assertEquals(256, height());
        assertTrue(fliesOverTheRoof());
    }

    @Test
    public void otherWorldsHaveNoRoof() {
        join(Level.OVERWORLD, BuiltinDimensionTypes.NETHER);
        assertEquals(256, height());
        assertTrue(fliesOverTheRoof());
        game.close();
        join(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        assertEquals(384, height());
        assertTrue(fliesOverTheRoof());
        game.close();
        join(Level.END, BuiltinDimensionTypes.END);
        assertEquals(256, height());
        assertTrue(fliesOverTheRoof());
    }
}
