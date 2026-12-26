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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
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
        final int[] got = triesOneAfterTheOther(true);
        assertEquals(6, got[0]);
        // each search has 15 ms a tick, and that can run out on a busy computer. a rest is hundreds of these
        assertTrue(got[1] + " ticks without a spot", got[1] < 20);
    }

    private void floor(int fromX, int toX, BlockState state) {
        for (int x = fromX; x <= toX; x++) {
            for (int z = 0; z < 16; z++) {
                world.set(x, GROUND.y, z, state);
            }
        }
    }

    /**
     * The ground of the spot that a flight above x 2 decides on
     */
    private BetterBlockPos landsOn() throws Exception {
        TestBaritone.set(ChunkAccess.class, world.world().getChunk(0, 0), "heightmaps", new EnumMap<>(Heightmap.Types.class));
        Method search = ElytraProcess.class.getDeclaredMethod("findSafeLandingSpot", BetterBlockPos.class, BetterBlockPos.class, BetterBlockPos.class, boolean.class);
        search.setAccessible(true);
        BetterBlockPos start = new BetterBlockPos(2, 90, 8);
        BetterBlockPos top = null;
        for (int tick = 0; tick < 50 && top == null; tick++) {
            top = (BetterBlockPos) search.invoke(process, start, start, start, true);
        }
        return top == null ? null : new BetterBlockPos(top.x, GROUND.y, top.z);
    }

    /**
     * Without the rest that the search takes after it found nothing
     */
    private BetterBlockPos landsOnAfresh() throws Exception {
        process = (ElytraProcess) ElytraProcess.create(TestBaritone.with(world));
        return landsOn();
    }

    @Test
    public void onSomebodysFloor() throws Exception {
        for (Block block : new Block[]{Blocks.OAK_PLANKS, Blocks.BRICKS, Blocks.DIRT, Blocks.STONE_BRICKS, Blocks.COARSE_DIRT, Blocks.SNOW_BLOCK, Blocks.CONCRETE.white(), Blocks.GLASS,
                Blocks.SOUL_SAND, Blocks.MUD, Blocks.DIRT_PATH, Blocks.ANDESITE, Blocks.POLISHED_BLACKSTONE_BRICKS}) {
            floor(block);
            assertEquals(block.toString(), GROUND, spotBelow());
        }
    }

    @Test
    public void notOnWhatGivesWayOrBounces() throws Exception {
        for (Block block : new Block[]{Blocks.FARMLAND, Blocks.POWDER_SNOW, Blocks.SLIME_BLOCK, Blocks.HONEY_BLOCK, Blocks.WATER, Blocks.LAVA, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.CHEST, Blocks.PURPUR_BLOCK, Blocks.NETHER_BRICKS}) {
            floor(block);
            assertNull(block.toString(), spotBelow());
        }
    }

    @Test
    public void onLeavesThatStay() throws Exception {
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                world.set(GROUND.x + x, GROUND.y, GROUND.z + z, leaves.setValue(LeavesBlock.DISTANCE, 6));
            }
        }
        assertEquals(GROUND, spotBelow());
        world.set(GROUND.x + 1, GROUND.y, GROUND.z, leaves.setValue(LeavesBlock.DISTANCE, 7));
        assertNull("one of them is about to go", spotBelow());
        world.set(GROUND.x + 1, GROUND.y, GROUND.z, leaves.setValue(LeavesBlock.DISTANCE, 7).setValue(LeavesBlock.PERSISTENT, true));
        assertEquals(GROUND, spotBelow());
        world.set(GROUND.x + 1, GROUND.y, GROUND.z, Blocks.SNOW.defaultBlockState());
        world.set(GROUND.x + 1, GROUND.y - 1, GROUND.z, leaves.setValue(LeavesBlock.DISTANCE, 7));
        assertNull("nor on the snow on it", spotBelow());
    }

    @Test
    public void ratherOnTheGroundThanOnATree() throws Exception {
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1);
        floor(0, 9, leaves);
        floor(10, 15, Blocks.GRASS_BLOCK.defaultBlockState());
        assertEquals(new BetterBlockPos(11, GROUND.y, 8), landsOn());
        floor(10, 15, leaves);
        assertEquals("nothing else far and wide", new BetterBlockPos(2, GROUND.y, 8), landsOn());
    }

    @Test
    public void notBesideAField() throws Exception {
        floor(0, 15, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int z = 0; z < 16; z++) {
            world.set(0, GROUND.y, z, Blocks.FARMLAND.defaultBlockState());
        }
        assertEquals(new BetterBlockPos(7, GROUND.y, 8), landsOn());
    }

    /**
     * It can come down on a ledge up to six blocks off
     */
    @Test
    public void ratherNotNearFire() throws Exception {
        floor(0, 15, Blocks.NETHERRACK.defaultBlockState());
        world.set(0, GROUND.y + 2, 8, Blocks.FIRE.defaultBlockState());
        world.set(0, GROUND.y + 1, 8, Blocks.NETHERRACK.defaultBlockState());
        BetterBlockPos spot = landsOn();
        assertNotNull(spot);
        assertTrue(spot + " is too near", Math.hypot(spot.x, spot.z - 8) > 6);
        for (int x = 2; x < 16; x += 3) {
            for (int z = 2; z < 16; z += 3) {
                world.set(x, GROUND.y + 1, z, Blocks.FIRE.defaultBlockState());
            }
        }
        for (int x = 7; x <= 9; x++) {
            for (int z = 7; z <= 9; z++) {
                world.set(x, GROUND.y + 1, z, Blocks.AIR.defaultBlockState());
            }
        }
        spot = landsOnAfresh();
        assertNotNull("it has to be somewhere", spot);
        assertTrue(spot + " is in the fire", Math.abs(spot.x - 8) <= 1 && Math.abs(spot.z - 8) <= 1);
    }

    @Test
    public void notAmongPiglinBrutes() throws Exception {
        floor(0, 15, Blocks.BLACKSTONE.defaultBlockState());
        assertNotNull(landsOn());
        for (int i = 0; i < 100; i++) {
            world.set(i & 15, GROUND.y - 9 - (i >> 4), 0, (i % 3 == 0 ? Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS : Blocks.POLISHED_BLACKSTONE_BRICKS).defaultBlockState());
        }
        assertNotNull("in a world without bastions that's a house", landsOn());
        TestBaritone.set(Level.class, world.world(), "dimension", Level.NETHER);
        assertNull(landsOn());
        for (int i = 0; i < 48; i++) {
            world.set(i & 15, GROUND.y - 9 - (i >> 4), 0, Blocks.NETHERRACK.defaultBlockState());
        }
        assertNotNull("beside a ruined portal, which has a few of them", landsOnAfresh());
    }

    /**
     * Right after the land has come in there's often no way to the nearest spot yet, and a moment later there is
     */
    @Test
    public void triesTheOtherTreesNearbyFirst() throws Exception {
        floor(0, 15, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1));
        TestBaritone.set(ChunkAccess.class, world.world().getChunk(0, 0), "heightmaps", new EnumMap<>(Heightmap.Types.class));
        Method search = ElytraProcess.class.getDeclaredMethod("findSafeLandingSpot", BetterBlockPos.class, BetterBlockPos.class, BetterBlockPos.class, boolean.class);
        search.setAccessible(true);
        RefusedLandingSpots refused = (RefusedLandingSpots) TestBaritone.get(ElytraProcess.class, process, "badLandingSpots");
        BetterBlockPos start = new BetterBlockPos(1, 90, 1);
        Set<BetterBlockPos> tried = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            BetterBlockPos spot = null;
            for (int tick = 0; tick < 50 && spot == null; tick++) {
                spot = (BetterBlockPos) search.invoke(process, start, start, start, true);
            }
            assertNotNull(spot);
            assertTrue(spot + " after " + i + " others", Math.hypot(spot.x - 1, spot.z - 1) <= 6);
            assertTrue(tried.add(spot));
            refused.refuse(spot, System.nanoTime());
        }
    }
}
