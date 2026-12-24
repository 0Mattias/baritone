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
import baritone.process.elytra.pathfinder.Chunk;
import baritone.process.elytra.pathfinder.NetherPathfinder;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The settings of the elytra path finder get to it.
 */
public class FindWayOutSettingTest {

    private Settings settings;
    private NetherPathfinderContext context;

    /**
     * Solid rock with a room in it, x and z 16 to 47, y 48 to 79, and a tunnel that is 4 wide out of it to the open at
     * x 96. It's off the grid that the usual search goes by, which so finds no way out
     */
    @Before
    public void setUp() {
        settings = TestSettings.get();
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, world, "dimension", Level.NETHER);
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.NETHER));
        TestBaritone.set(ClientLevel.class, world, "worldBorder", new WorldBorder());
        context = new NetherPathfinderContext(1, null, world);
        NetherPathfinder finder = context.context;
        for (int cx = -1; cx <= 12; cx++) {
            for (int cz = -2; cz <= 5; cz++) {
                Chunk chunk = finder.allocateAndInsertChunk(cx, cz);
                for (int section = 0; cx < 6 && section < 8; section++) {
                    chunk.fillSection(section, true);
                }
            }
        }
        clear(finder, 16, 48, 16, 32, 32, 32);
        clear(finder, 48, 62, 28, 48, 4, 4);
    }

    private static void clear(NetherPathfinder finder, int x0, int y0, int z0, int dx, int dy, int dz) {
        for (int x = x0; x < x0 + dx; x++) {
            for (int y = y0; y < y0 + dy; y++) {
                for (int z = z0; z < z0 + dz; z++) {
                    finder.getChunk(x >> 4, z >> 4).setBlock(x & 15, y, z & 15, false);
                }
            }
        }
    }

    @After
    public void restore() {
        settings.elytraFindWayOut.reset();
        context.destroy();
    }

    private boolean getsThere() throws Exception {
        return context.pathFindAsync(new BlockPos(30, 64, 30), new BlockPos(180, 64, 30)).get(60, TimeUnit.SECONDS).isFinished();
    }

    @Test
    public void elytraFindWayOutIsHeeded() throws Exception {
        settings.elytraFindWayOut.value = false;
        assertFalse(getsThere());
        settings.elytraFindWayOut.value = true;
        assertTrue(getsThere());
    }
}
