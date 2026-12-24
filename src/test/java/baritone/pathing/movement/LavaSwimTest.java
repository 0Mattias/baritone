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
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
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
    public void goesFromBlockToBlock() {
        List<BetterBlockPos> way = Arrays.asList(at(5, 61, 7), at(4, 61, 7), at(4, 61, 8), at(4, 62, 9));
        assertEquals(new Vec3(4.5, 0, 7.5), LavaSwim.next(way, new Vec3(5.9, 61, 7.9)));
        assertEquals(new Vec3(4.5, 0, 8.5), LavaSwim.next(way, new Vec3(4.9, 61, 7.5)));
        assertEquals(new Vec3(4.5, 0, 9.5), LavaSwim.next(way, new Vec3(4.5, 61, 8.1)));
        assertEquals("not further than the shore", new Vec3(4.5, 0, 9.5), LavaSwim.next(way, new Vec3(4.5, 61, 9.1)));
        assertEquals("carried off to the side", new Vec3(4.5, 0, 8.5), LavaSwim.next(way, new Vec3(3.8, 61, 8.4)));
    }
}
