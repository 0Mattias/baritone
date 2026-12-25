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
import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import baritone.process.elytra.RefusedLandingSpots;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Where an elytra flight looks for a place to come down.
 */
public class ElytraLandingSpotTest {

    private static final BetterBlockPos GROUND = new BetterBlockPos(8, 60, 8);

    private TestWorld world;
    private ElytraProcess process;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.standAt(8.5, 90, 8.5);
        process = (ElytraProcess) ElytraProcess.create(TestBaritone.with(world));
    }

    private void floor(Block block) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(GROUND.x + x, GROUND.y, GROUND.z + z, block.defaultBlockState());
            }
        }
    }

    /**
     * What the search finds looking down from high above the floor
     */
    private Object spotBelow() throws Exception {
        Method check = ElytraProcess.class.getDeclaredMethod("checkLandingSpot", BlockPos.class, LongOpenHashSet.class);
        check.setAccessible(true);
        return check.invoke(process, GROUND.above(20), new LongOpenHashSet());
    }

    private boolean canComeDown() throws Exception {
        Method check = ElytraProcess.class.getDeclaredMethod("hasRoomToCircleDown", BlockPos.class, BlockPos.class);
        check.setAccessible(true);
        return (boolean) check.invoke(process, GROUND, GROUND.above(15));
    }

    @Test
    public void onTheFloorOfANetherForest() throws Exception {
        floor(Blocks.CRIMSON_NYLIUM);
        assertEquals(GROUND, spotBelow());
        floor(Blocks.WARPED_NYLIUM);
        assertEquals(GROUND, spotBelow());
    }

    @Test
    public void inTheBasaltDeltas() throws Exception {
        floor(Blocks.BASALT);
        assertEquals(GROUND, spotBelow());
        floor(Blocks.BLACKSTONE);
        assertEquals(GROUND, spotBelow());
        world.set(GROUND.x, GROUND.y, GROUND.z + 1, Blocks.LAVA.defaultBlockState());
        assertNull("with one of their lava pools in it", spotBelow());
    }

    @Test
    public void notOnMagma() throws Exception {
        floor(Blocks.MAGMA_BLOCK);
        assertNull(spotBelow());
        floor(Blocks.CRIMSON_NYLIUM);
        world.set(GROUND.x + 1, GROUND.y, GROUND.z + 1, Blocks.MAGMA_BLOCK.defaultBlockState());
        assertNull("with a corner of it", spotBelow());
    }

    @Test
    public void notAgainstTheWorldBorder() throws Exception {
        floor(Blocks.NETHERRACK);
        // four blocks to every side is what the way down takes
        world.world().getWorldBorder().setSize(2 * (GROUND.x + 5));
        assertTrue(canComeDown());
        world.world().getWorldBorder().setSize(2 * (GROUND.x + 4));
        assertFalse(canComeDown());
        world.standAt(100, 90, 8.5);
        assertTrue("from outside it stops nobody", canComeDown());
    }

    @Test
    public void notToAGoalOutsideTheWorldBorder() {
        world.world().getWorldBorder().setSize(1000);
        try {
            process.pathTo(new BlockPos(600, 64, 0));
            fail("flies at it");
        } catch (IllegalArgumentException e) {
            assertEquals("The goal is outside the world border.", e.getMessage());
        }
        assertFalse(process.isActive());
    }

    @Test
    public void notBesideAFire() throws Exception {
        floor(Blocks.NETHERRACK);
        assertTrue(canComeDown());
        world.set(GROUND.x + 1, GROUND.y + 1, GROUND.z, Blocks.FIRE.defaultBlockState());
        assertFalse(canComeDown());
        world.set(GROUND.x + 1, GROUND.y + 1, GROUND.z, Blocks.AIR.defaultBlockState());
        world.set(GROUND.x + 2, GROUND.y + 1, GROUND.z, Blocks.FIRE.defaultBlockState());
        assertTrue("two blocks away", canComeDown());
    }

    @Test
    public void notBesideACactus() throws Exception {
        floor(Blocks.SAND);
        world.set(GROUND.x - 1, GROUND.y + 1, GROUND.z + 1, Blocks.CACTUS.defaultBlockState());
        assertFalse(canComeDown());
    }

    @Test
    public void besideGrassAndLowWalls() throws Exception {
        floor(Blocks.GRASS_BLOCK);
        world.set(GROUND.x + 1, GROUND.y + 1, GROUND.z, Blocks.SHORT_GRASS.defaultBlockState());
        world.set(GROUND.x - 1, GROUND.y + 1, GROUND.z, Blocks.STONE.defaultBlockState());
        assertTrue(canComeDown());
    }

    /**
     * Six landing spots in a row, and the flight can't get to any of them. How many of them it tries in as many goes, and
     * how many ticks the search has to rest in between
     */
    private int[] triesOneAfterTheOther(boolean lava) throws Exception {
        for (int x = 4; x <= 11; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(x, GROUND.y, GROUND.z + z, Blocks.NETHERRACK.defaultBlockState());
            }
            if (lava) {
                world.set(x, GROUND.y + 10, GROUND.z + 5, Blocks.LAVA.defaultBlockState());
            }
        }
        TestBaritone.set(ChunkAccess.class, world.world().getChunk(0, 0), "heightmaps", new EnumMap<>(Heightmap.Types.class));
        Method search = ElytraProcess.class.getDeclaredMethod("findSafeLandingSpot", BetterBlockPos.class, BetterBlockPos.class, BetterBlockPos.class, boolean.class);
        search.setAccessible(true);
        RefusedLandingSpots refused = (RefusedLandingSpots) TestBaritone.get(ElytraProcess.class, process, "badLandingSpots");
        BetterBlockPos start = new BetterBlockPos(8, 90, 8);
        Set<BetterBlockPos> tried = new HashSet<>();
        int rests = 0;
        for (int i = 0; i < 6; i++) {
            BetterBlockPos spot = (BetterBlockPos) search.invoke(process, start, start, start, true);
            for (int ticks = 0; spot == null && ticks < 400; ticks++) {
                spot = (BetterBlockPos) search.invoke(process, start, start, start, true);
                rests++;
            }
            assertNotNull(spot);
            tried.add(spot);
            refused.refuse(spot, System.nanoTime() - TimeUnit.SECONDS.toNanos(11)); // so long it took to find out
        }
        return new int[]{tried.size(), rests};
    }

    @Test
    public void triesTheNextSpotRightAway() throws Exception {
        assertArrayEquals(new int[]{6, 0}, triesOneAfterTheOther(false));
    }

    @Test
    public void triesTheNextSpotRightAwayBesideLava() throws Exception {
        assertArrayEquals(new int[]{6, 0}, triesOneAfterTheOther(true));
    }
}
