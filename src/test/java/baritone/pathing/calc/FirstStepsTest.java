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

package baritone.pathing.calc;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.Moves;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Close to a window our feet are in the pane's block already, and a path from there would lead out through the glass
 */
public class FirstStepsTest {

    static {
        TestSettings.get(); // before anything of the game is touched
    }

    private static final BlockState PANE = Blocks.GLASS_PANE.defaultBlockState().setValue(IronBarsBlock.EAST, true).setValue(IronBarsBlock.WEST, true);
    private static final BlockState TRAPDOOR = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true); // at the south end

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.set(x, 60, z, Blocks.STONE.defaultBlockState());
            }
        }
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
    }

    private Set<Moves> blockedAt(double x, double y, double z) {
        world.standAt(x, y, z);
        world.player().setBoundingBox(new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3));
        return FirstSteps.blocked(world, new BetterBlockPos(5, 61, 5));
    }

    private void inTheMiddle(BlockState state) {
        world.set(5, 61, 5, state);
        world.set(5, 62, 5, state);
    }

    @Test
    public void notThroughThePane() {
        inTheMiddle(PANE);
        Set<Moves> fromTheNorth = blockedAt(5.5, 61, 5.1);
        assertTrue(fromTheNorth.containsAll(EnumSet.of(Moves.TRAVERSE_SOUTH, Moves.ASCEND_SOUTH, Moves.DESCEND_SOUTH, Moves.DIAGONAL_SOUTHEAST, Moves.PARKOUR_SOUTH)));
        assertFalse(fromTheNorth.contains(Moves.TRAVERSE_NORTH));
        Set<Moves> fromTheSouth = blockedAt(5.5, 61, 5.9);
        assertTrue(fromTheSouth.contains(Moves.TRAVERSE_NORTH));
        assertFalse(fromTheSouth.contains(Moves.TRAVERSE_SOUTH));
    }

    @Test
    public void onAlongAnOpenTrapdoor() {
        inTheMiddle(TRAPDOOR);
        Set<Moves> blocked = blockedAt(5.5, 61, 5.4);
        assertTrue(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_NORTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
        assertFalse(blocked.contains(Moves.TRAVERSE_WEST));
        assertFalse(blocked.contains(Moves.DOWNWARD)); // a hatch above a ladder
    }

    @Test
    public void alongATrapdoorThatWeTouch() {
        inTheMiddle(TRAPDOOR);
        Set<Moves> blocked = blockedAt(5.5, 61, 5.5125);
        assertTrue(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
        inTheMiddle(PANE);
        blocked = blockedAt(5.5, 61, 5.1375);
        assertTrue(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
    }

    @Test
    public void overWhatIsOneBlockHigh() {
        world.set(5, 61, 5, PANE);
        Set<Moves> blocked = blockedAt(5.5, 61, 5.1);
        assertTrue(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.ASCEND_SOUTH));
    }

    @Test
    public void offABed() {
        world.set(5, 61, 5, Blocks.BED.red().defaultBlockState());
        assertEquals(EnumSet.noneOf(Moves.class), blockedAt(5.5, 61.5625, 5.5));
    }

    /**
     * The pane and the floor behind us would hold us over the hole, and nothing goes where the pane is
     */
    @Test
    public void notDownUnderThePane() {
        inTheMiddle(PANE);
        Set<Moves> blocked = blockedAt(5.5, 61, 5.1);
        assertTrue(blocked.contains(Moves.DOWNWARD));
        assertTrue(blocked.contains(Moves.PILLAR));
        world.set(5, 61, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 62, 5, Blocks.AIR.defaultBlockState());
        assertFalse(blockedAt(5.5, 61, 5.1).contains(Moves.DOWNWARD));
    }

    @Test
    public void startsFromTheBlockThatMostOfUsIsOver() {
        inTheMiddle(PANE);
        blockedAt(5.5, 61, 5.1);
        BetterBlockPos feet = new BetterBlockPos(5, 61, 5);
        assertEquals(new BetterBlockPos(5, 61, 4), FirstSteps.beside(world, feet));
        blockedAt(5.5, 61, 5.9);
        assertEquals(new BetterBlockPos(5, 61, 6), FirstSteps.beside(world, feet));
        world.set(5, 60, 6, Blocks.AIR.defaultBlockState());
        assertEquals("nothing to stand on there", feet, FirstSteps.beside(world, feet));
        inTheMiddle(TRAPDOOR); // on its open side
        blockedAt(5.5, 61, 5.4);
        assertEquals(feet, FirstSteps.beside(world, feet));
    }

    /**
     * Beside a door he stood on the edge of a lantern that hung from a fence, and walked against it for minutes
     */
    @Test
    public void notThroughALantern() {
        world.set(5, 61, 5, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        world.set(5, 62, 5, Blocks.OAK_FENCE.defaultBlockState());
        Set<Moves> blocked = blockedAt(5.5, 61.5, 5.925);
        assertTrue(blocked.containsAll(EnumSet.of(Moves.TRAVERSE_NORTH, Moves.DIAGONAL_NORTHEAST, Moves.DIAGONAL_NORTHWEST, Moves.DESCEND_NORTH)));
        assertFalse(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
        assertFalse(blocked.contains(Moves.TRAVERSE_WEST));
        assertEquals(new BetterBlockPos(5, 61, 6), FirstSteps.beside(world, new BetterBlockPos(5, 61, 5)));
    }

    @Test
    public void notThroughALanternAtHisHead() {
        world.set(5, 62, 5, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        Set<Moves> blocked = blockedAt(5.5, 61, 5.9875);
        assertTrue(blocked.contains(Moves.TRAVERSE_NORTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertEquals(new BetterBlockPos(5, 61, 6), FirstSteps.beside(world, new BetterBlockPos(5, 61, 5)));
    }

    /**
     * Under a ceiling two high there's no room to step up onto it
     */
    @Test
    public void notOverALanternUnderALowCeiling() {
        world.set(5, 61, 5, Blocks.LANTERN.defaultBlockState());
        assertEquals("over it", EnumSet.noneOf(Moves.class), blockedAt(5.5, 61, 5.9875));
        world.set(5, 63, 5, Blocks.STONE.defaultBlockState());
        Set<Moves> blocked = blockedAt(5.5, 61, 5.9875);
        assertTrue(blocked.contains(Moves.TRAVERSE_NORTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_SOUTH));
        assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
        world.set(5, 61, 5, Blocks.REPEATER.defaultBlockState()); // low enough
        assertEquals(EnumSet.noneOf(Moves.class), blockedAt(5.5, 61, 5.9875));
    }

    /**
     * In a doorway, with a lantern on the floor right behind it: it's the top of the door that he hits his head on
     */
    @Test
    public void notOverALanternBehindADoorway() {
        world.set(5, 61, 5, Blocks.LANTERN.defaultBlockState());
        for (int z : new int[]{6, 4}) { // the one he stands in, or the next one
            world.set(5, 63, z, Blocks.STONE.defaultBlockState());
            Set<Moves> blocked = blockedAt(5.5, 61, 5.9875);
            assertTrue(blocked.contains(Moves.TRAVERSE_NORTH));
            assertFalse(blocked.contains(Moves.TRAVERSE_SOUTH));
            assertFalse(blocked.contains(Moves.TRAVERSE_EAST));
            world.set(5, 63, z, Blocks.AIR.defaultBlockState());
        }
        world.set(5, 63, 3, Blocks.STONE.defaultBlockState()); // that's further on
        assertEquals(EnumSet.noneOf(Moves.class), blockedAt(5.5, 61, 5.9875));
    }
}
