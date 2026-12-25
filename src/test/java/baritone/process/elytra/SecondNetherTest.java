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

import baritone.TestWorld;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.process.ElytraProcess;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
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
 * A nether that a server has beside the usual one isn't called the nether, but has a roof at the same height.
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
        roof(true);
        game.standAt(new Vec3(8.5, 70, 8.5));
    }

    private void roof(boolean there) {
        TestWorld blocks = new TestWorld();
        for (int i = 0; there && i < 256; i++) {
            if (i % 3 != 0) { // people have dug through it here and there
                blocks.set(i & 15, 127, i >> 4, Blocks.BEDROCK.defaultBlockState());
            }
        }
        TestBaritone.set(ClientLevel.class, game.world(), "chunkSource", TestBaritone.get(ClientLevel.class, blocks.world(), "chunkSource"));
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
        join(Level.OVERWORLD, BuiltinDimensionTypes.NETHER);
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

    private void assertSees(boolean expected, double fromY, double toY) {
        NetherPathfinderContext terrain = new NetherPathfinderContext(1, null, game.world());
        ElytraBehavior flight = new ElytraBehavior(game.baritone, null, terrain, new BlockPos(1500, 64, 8), false);
        try {
            assertEquals(fromY + " to " + toY, expected, flight.raytrace(new Vec3(7.3, fromY, 8.4), new Vec3(8.2, toY, 8.6)));
            assertEquals(toY + " to " + fromY, expected, flight.raytrace(8.2, toY, 8.6, 7.3, fromY, 8.4));
            assertEquals("eight at once", expected, flight.raytrace(1, new double[]{7.3, fromY, 8.4}, new double[]{8.2, toY, 8.6}, NetherPathfinderContext.Visibility.ALL));
        } finally {
            flight.destroy();
            terrain.destroy();
        }
    }

    /**
     * Asking the world for thousands of lines a tick made the game stand still on a climb. What we haven't seen of the
     * terrain counts as solid
     */
    @Test
    public void whatIsAboveTheBuildLimitIsAirAndTheRestComesFromTheTerrain() {
        join(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        assertSees(true, 340, 321);
        assertSees(true, 340, 320);
        assertSees(false, 340, 318);
    }

    @Test
    public void overTheRoofThereAreBlocks() {
        join(Level.NETHER, BuiltinDimensionTypes.NETHER);
        game.player.input = new ClientInput();
        TestBaritone.set(Player.class, game.player, "inventory", new Inventory(game.player));
        TestWorld blocks = new TestWorld();
        blocks.set(7, 140, 8, Blocks.STONE.defaultBlockState());
        blocks.set(8, 140, 8, Blocks.STONE.defaultBlockState());
        TestBaritone.set(ClientLevel.class, game.world(), "chunkSource", TestBaritone.get(ClientLevel.class, blocks.world(), "chunkSource"));
        assertSees(true, 170, 150);
        assertSees(false, 150, 130);
    }

    @Test
    public void otherWorldsHaveNoRoof() {
        join(Level.OVERWORLD, BuiltinDimensionTypes.OVERWORLD);
        assertEquals(384, height());
        assertTrue(fliesOverTheRoof());
        game.close();
        join(Level.END, BuiltinDimensionTypes.END);
        assertEquals(256, height());
        assertTrue(fliesOverTheRoof());
    }

    /**
     * Islands in the sky, in a world of the nether's type
     */
    @Test
    public void aSecondNetherCanHaveNoRoof() {
        for (boolean roof : new boolean[]{true, false}) {
            join(Level.OVERWORLD, BuiltinDimensionTypes.NETHER);
            roof(roof);
            NetherPathfinderContext.lookForRoof(game);
            assertEquals(roof, NetherPathfinderContext.isNether(game.world()));
            assertEquals(roof ? 128 : 256, height());
            game.close();
        }
    }
}
