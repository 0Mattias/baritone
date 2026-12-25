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

import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A lake of lava with its surface at y 61, and everything around it is higher than anyone can climb out of there.
 */
public class LavaSwimTest {

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean lake = x > 2 && x < 12 && z > 2 && z < 12;
                for (int y = 58; y < 64; y++) {
                    set(x, y, z, !lake || y == 58 ? Blocks.STONE : y < 62 ? Blocks.LAVA : Blocks.AIR);
                }
            }
        }
        world.standAt(5.5, 61.3, 7.5);
    }

    private void set(int x, int y, int z, Block block) {
        world.set(x, y, z, block.defaultBlockState());
    }

    // a place to stand on, one up from the surface
    private void shoreAt(int x, int z) {
        set(x, 62, z, Blocks.AIR);
        set(x, 63, z, Blocks.AIR);
    }

    private static BetterBlockPos at(int x, int y, int z) {
        return new BetterBlockPos(x, y, z);
    }

    @Test
    public void swimsToTheNearestShore() {
        shoreAt(12, 7);
        shoreAt(2, 7);
        List<BetterBlockPos> way = Arrays.asList(at(5, 61, 7), at(4, 61, 7), at(3, 61, 7), at(2, 62, 7));
        assertEquals(way, LavaSwim.findShore(world));
        world.standAt(5.5, 59, 7.5); // on the ground
        assertEquals(way, LavaSwim.findShore(world));
        world.standAt(5.5, 61.95, 7.5); // jumps out of it now and then
        assertEquals(way, LavaSwim.findShore(world));
    }

    @Test
    public void swimsAroundWhatIsInTheWay() {
        shoreAt(2, 7);
        for (int z = 3; z < 9; z++) {
            set(4, 61, z, Blocks.STONE);
            set(4, 62, z, Blocks.STONE);
            set(4, 63, z, Blocks.STONE);
        }
        List<BetterBlockPos> way = LavaSwim.findShore(world);
        assertEquals(at(2, 62, 7), way.get(way.size() - 1));
        assertTrue(way.contains(at(4, 61, 9)));
        assertEquals(8, way.size());
    }

    @Test
    public void thereIsNoShoreInAPit() {
        assertTrue(LavaSwim.findShore(world).isEmpty());
        // nor under a roof right on top of it
        shoreAt(2, 7);
        for (int x = 3; x < 12; x++) {
            for (int z = 3; z < 12; z++) {
                set(x, 62, z, Blocks.STONE);
            }
        }
        assertTrue(LavaSwim.findShore(world).isEmpty());
    }

    @Test
    public void wadesOutOfASpringThatRunsOffToAllSides() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                set(x, 60, z, Blocks.STONE);
            }
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        world.standAt(7.5, 61, 7.5);
        assertFalse("dry", LavaSwim.isStream(world, world.playerFeet()));
        world.set(7, 61, 7, water);
        assertFalse("nothing flows", LavaSwim.isStream(world, world.playerFeet()));
        for (int x = 5; x < 10; x++) {
            for (int z = 5; z < 10; z++) {
                int far = Math.abs(x - 7) + Math.abs(z - 7);
                if (far != 0 && far < 3) {
                    world.set(x, 61, z, water.setValue(LiquidBlock.LEVEL, 2 * far));
                }
            }
        }
        assertTrue(LavaSwim.isStream(world, world.playerFeet()));
        List<BetterBlockPos> way = LavaSwim.findShore(world);
        assertEquals(4, way.size());
        assertEquals(at(7, 61, 7), way.get(0));
        BetterBlockPos shore = way.get(3);
        assertEquals(61, shore.y);
        assertEquals(3, Math.abs(shore.x - 7) + Math.abs(shore.z - 7));
    }

    @Test
    public void wadesDownTheHillToo() {
        world = new TestWorld();
        // a step down on one side, and walls on all the others
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 60; y < 66; y++) {
                    set(x, y, z, z != 7 || x < 7 || y == 60 || y == 61 && x == 7 ? Blocks.STONE : Blocks.AIR);
                }
            }
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        world.set(7, 62, 7, water);
        world.set(8, 62, 7, water.setValue(LiquidBlock.LEVEL, 1));
        world.set(8, 61, 7, water.setValue(LiquidBlock.LEVEL, 8));
        world.set(9, 61, 7, water.setValue(LiquidBlock.LEVEL, 1));
        world.standAt(7.5, 62, 7.5);
        assertEquals(Arrays.asList(at(7, 62, 7), at(8, 62, 7), at(9, 61, 7), at(10, 61, 7)), LavaSwim.findShore(world));
    }

    @Test
    public void wadesAwayFromTheFootOfAWaterfall() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                set(x, 60, z, Blocks.STONE);
            }
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        // from a spring in mid-air it comes down in five columns
        for (int[] side : new int[][]{{7, 7}, {6, 7}, {8, 7}, {7, 6}, {7, 8}}) {
            for (int y = 61; y < 70; y++) {
                world.set(side[0], y, side[1], water.setValue(LiquidBlock.LEVEL, 8));
            }
        }
        world.standAt(7.5, 61, 7.5);
        List<BetterBlockPos> way = LavaSwim.findShore(world);
        assertEquals("up there he'd only fall down again", at(7, 61, 7), way.get(0));
        assertEquals(3, way.size());
        assertEquals(61, way.get(2).y);
    }

    @Test
    public void stillWaterIsFarEnough() {
        world = new TestWorld();
        // a ditch that runs into a deep pond
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 58; y < 64; y++) {
                    set(x, y, z, y == 58 || x < 3 || x < 6 && z != 7 ? Blocks.STONE : y > 61 ? Blocks.AIR : Blocks.WATER);
                }
            }
        }
        for (int x = 3; x < 6; x++) {
            set(x, 60, 7, Blocks.STONE);
            world.set(x, 61, 7, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, x == 3 ? 2 : 1));
        }
        world.standAt(3.5, 61, 7.5);
        List<BetterBlockPos> way = LavaSwim.findShore(world);
        assertEquals(Arrays.asList(at(3, 61, 7), at(4, 61, 7), at(5, 61, 7), at(6, 61, 7)), way.subList(0, 4));
        BetterBlockPos last = way.get(way.size() - 1);
        assertEquals(5, way.size());
        world.standAt(last.x + 0.5, 61, last.z + 0.5);
        assertFalse("there it's still", LavaSwim.isStream(world, last));
    }

    @Test
    public void wadesOnBelowTheSurface() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                set(x, 60, z, Blocks.STONE);
            }
        }
        // poured out one block up, it falls through whoever stands below
        BlockState water = Blocks.WATER.defaultBlockState();
        world.set(7, 62, 7, water);
        world.set(7, 61, 7, water.setValue(LiquidBlock.LEVEL, 8));
        world.set(8, 61, 7, water.setValue(LiquidBlock.LEVEL, 1));
        world.standAt(7.5, 61, 7.5);
        BetterBlockPos feet = world.playerFeet();
        assertTrue("through water", LavaSwim.canWade(world, feet, new Vec3(8.5, 0, 7.5)));
        assertTrue("over dry ground", LavaSwim.canWade(world, feet, new Vec3(6.5, 0, 7.5)));
        set(6, 60, 7, Blocks.AIR);
        assertFalse("into a hole", LavaSwim.canWade(world, feet, new Vec3(6.5, 0, 7.5)));
        set(8, 62, 7, Blocks.STONE);
        assertFalse("against a wall", LavaSwim.canWade(world, feet, new Vec3(8.5, 0, 7.5)));
        set(7, 61, 8, Blocks.LAVA);
        assertFalse("into lava", LavaSwim.canWade(world, feet, new Vec3(7.5, 0, 8.5)));
        set(7, 61, 6, Blocks.CACTUS);
        assertFalse("into a cactus", LavaSwim.canWade(world, feet, new Vec3(7.5, 0, 6.5)));
    }

    @Test
    public void goesFromBlockToBlock() {
        List<BetterBlockPos> way = Arrays.asList(at(5, 61, 7), at(4, 61, 7), at(4, 61, 8), at(4, 62, 9));
        assertEquals(new Vec3(4.5, 0, 7.5), LavaSwim.next(way, new Vec3(5.9, 61, 7.9)));
        assertEquals(new Vec3(4.5, 0, 8.5), LavaSwim.next(way, new Vec3(4.9, 61, 7.5)));
        assertEquals(new Vec3(4.5, 0, 9.5), LavaSwim.next(way, new Vec3(4.5, 61, 8.1)));
        assertEquals("not further than the shore", new Vec3(4.5, 0, 9.5), LavaSwim.next(way, new Vec3(4.5, 61, 9.1)));
        assertEquals("carried off to the side", new Vec3(4.5, 0, 8.5), LavaSwim.next(way, new Vec3(3.8, 61, 8.4)));
    }
}
