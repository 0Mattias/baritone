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

import baritone.TestBaritone;
import baritone.api.utils.BetterBlockPos;
import baritone.process.elytra.ElytraBehavior;
import baritone.process.elytra.NetherPathfinderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.EnumMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Where a flight comes down when the land around its goal hasn't come in yet. Only the chunk at 0, 0 has.
 */
public class ElytraLateLandTest {

    private TestYard yard;
    private ElytraProcess process;

    @Before
    public void setUp() {
        yard = new TestYard();
        yard.set(yard.settings.elytraUseCache, false);
        process = (ElytraProcess) ElytraProcess.create(yard.baritone);
        yard.stand(5, 100, 8);
        for (int x = 12; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                yard.put(x, 63, z, Blocks.AIR); // so that no way down reaches over the edge of what's loaded
            }
        }
        TestBaritone.set(ChunkAccess.class, yard.world().getChunk(0, 0), "heightmaps", new EnumMap<>(Heightmap.Types.class));
    }

    @After
    public void tearDown() {
        process.onLostControl();
        yard.close();
    }

    private void flyTo(int x) {
        NetherPathfinderContext terrain = new NetherPathfinderContext(yard.settings.elytraNetherSeed.value, null, yard.world());
        TestBaritone.set(ElytraProcess.class, process, "npfContext", terrain);
        ElytraBehavior flight = new ElytraBehavior(yard.baritone, process, terrain, new BlockPos(x, 80, 8), false);
        flight.pathManager.setLastPath(Arrays.asList(new BetterBlockPos(5, 100, 8), new BetterBlockPos(x, 80, 8)));
        TestBaritone.set(ElytraProcess.class, process, "behavior", flight);
    }

    /**
     * The x of the first spot it goes for within so many ticks
     */
    private Integer headsFor(int goal, int ticks, boolean emergency) throws Exception {
        Method search = ElytraProcess.class.getDeclaredMethod("tickLandingSearch", BetterBlockPos.class, boolean.class);
        search.setAccessible(true);
        for (int tick = 0; tick < ticks; tick++) {
            search.invoke(process, new BetterBlockPos(goal, 80, 8), emergency);
            BetterBlockPos spot = (BetterBlockPos) TestBaritone.get(ElytraProcess.class, process, "landingCandidate");
            if (spot != null) {
                return spot.x;
            }
        }
        return null;
    }

    @Test
    public void waitsForTheLandAroundTheGoal() throws Exception {
        flyTo(60);
        assertNull("so far from the goal", headsFor(60, 190, false));
        assertEquals("it may never come", Integer.valueOf(5), headsFor(60, 60, false));
    }

    @Test
    public void landsRightAwayWhereTheRestCouldNotBeMuchNearer() throws Exception {
        flyTo(20);
        assertEquals(Integer.valueOf(5), headsFor(20, 5, false));
    }

    @Test
    public void doesNotWaitInAnEmergency() throws Exception {
        flyTo(60);
        assertNull(headsFor(60, 20, false));
        assertEquals("right below", Integer.valueOf(5), headsFor(60, 5, true));
    }
}
