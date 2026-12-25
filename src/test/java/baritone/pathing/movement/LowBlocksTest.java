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
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDiagonal;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperChestBlock;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static baritone.pathing.movement.MadeUpWorld.FLOOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Some blocks aren't in the way of a mob's path, but we have to step onto them.
 */
public class LowBlocksTest {

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    private static void assertPassable(String what, boolean expected, MadeUpWorld world) {
        assertEquals(what, expected, MovementHelper.canWalkThrough(world, 0, FLOOR + 1, 0));
        assertEquals(what + " in a search", expected, MovementHelper.canWalkThrough(world.context(), 0, FLOOR + 1, 0));
    }

    private static MadeUpWorld with(Block block) {
        return new MadeUpWorld().with(0, FLOOR + 1, 0, block);
    }

    @Test
    public void steppingOntoThemTakesRoom() {
        for (Block block : new Block[]{Blocks.CANDLE, Blocks.DYED_CANDLE.red(), Blocks.DAYLIGHT_DETECTOR}) {
            assertPassable(block + " in the open", true, with(block));
            assertPassable(block + " beside a wall", true, with(block).with(1, FLOOR + 1, 0, Blocks.STONE).with(1, FLOOR + 2, 0, Blocks.STONE).with(1, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " under a low ceiling", false, with(block).with(0, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " beside a doorway", true, with(block).with(1, FLOOR + 3, 0, Blocks.STONE));
            assertPassable(block + " at the height of our head", false, with(block).with(0, FLOOR, 0, Blocks.AIR));
        }
        assertPassable("a carpet", true, with(Blocks.CARPET.white()).with(0, FLOOR + 3, 0, Blocks.STONE));
    }

    @Test
    public void copperChestsAreChests() {
        List<Block> chests = BuiltInRegistries.BLOCK.stream().filter(CopperChestBlock.class::isInstance).toList();
        assertEquals(8, chests.size());
        for (Block chest : chests) {
            assertTrue(chest + " belongs to somebody", TestSettings.get().blocksToAvoidBreaking.value.contains(chest));
            assertTrue(chest + " can be stood on", MovementHelper.canWalkOn(with(chest), 0, FLOOR + 1, 0));
        }
    }

    private static double diagonal(MadeUpWorld world, int destX, int destZ) {
        MutableMoveResult result = new MutableMoveResult();
        MovementDiagonal.cost(world.context(), 0, FLOOR + 1, 0, destX, destZ, result);
        return result.cost;
    }

    /**
     * There's a doorway to the east. Who comes from there or goes there has no room to stand on it
     */
    @Test
    public void onlyThoseWhoUseTheDoorwayHaveToBreakIt() {
        for (Block block : new Block[]{Blocks.CANDLE, Blocks.DAYLIGHT_DETECTOR}) {
            MadeUpWorld world = with(block).with(1, FLOOR + 3, 0, Blocks.STONE);
            CalculationContext context = world.context();
            double walking = MovementTraverse.cost(new MadeUpWorld().context(), 0, FLOOR + 1, 0, 0, 1);
            assertEquals(block + " past the door", walking, MovementTraverse.cost(context, 0, FLOOR + 1, -1, 0, 0), 0);
            assertEquals(block + " past the door", walking, MovementTraverse.cost(context, 0, FLOOR + 1, 0, 0, 1), 0);
            double in = MovementTraverse.cost(context, 1, FLOOR + 1, 0, 0, 0);
            double out = MovementTraverse.cost(context, 0, FLOOR + 1, 0, 1, 0);
            assertTrue(block + " from the door " + in, in > walking + 5 && in < ActionCosts.COST_INF);
            assertTrue(block + " to the door " + out, out > walking + 5 && out < ActionCosts.COST_INF);
            assertEquals(block + " around the corner of the door", ActionCosts.COST_INF, diagonal(world, 1, 1), 0);
            assertTrue(block + " on the other side", diagonal(world, -1, 1) < ActionCosts.COST_INF);

            BetterBlockPos candle = new BetterBlockPos(0, FLOOR + 1, 0);
            assertEquals(Collections.emptyList(), MovementHelper.lowObstaclesInTheWay(world, candle.north(), candle));
            assertEquals(Collections.emptyList(), MovementHelper.lowObstaclesInTheWay(world, candle, candle.south()));
            assertEquals(Collections.singletonList(candle), MovementHelper.lowObstaclesInTheWay(world, candle.east(), candle));
            assertEquals(Collections.singletonList(candle), MovementHelper.lowObstaclesInTheWay(world, candle, candle.east()));
        }
    }

    /**
     * A counter with a shelf over it, nobody comes from there
     */
    @Test
    public void aShelfIsNoDoorway() {
        MadeUpWorld world = with(Blocks.CANDLE).with(1, FLOOR + 1, 0, Blocks.STONE).with(1, FLOOR + 3, 0, Blocks.STONE);
        assertPassable("a candle beside a counter", true, world);
        assertEquals(Collections.emptyList(), MovementHelper.lowObstaclesInTheWay(world, new BetterBlockPos(0, FLOOR + 1, 1), new BetterBlockPos(0, FLOOR + 1, 0)));
    }

    @Test
    public void whereNothingMayBeBrokenTheyDontCloseTheWay() {
        boolean allowBreak = TestSettings.get().allowBreak.value;
        TestSettings.get().allowBreak.value = false;
        try {
            double walking = MovementTraverse.cost(new MadeUpWorld().context(), 0, FLOOR + 1, 0, 0, 1);
            for (Block block : new Block[]{Blocks.TURTLE_EGG, Blocks.SCULK_SHRIEKER}) {
                MadeUpWorld world = with(block);
                assertPassable(block + " with nothing to be broken", true, world);
                double onto = MovementTraverse.cost(world.context(), -1, FLOOR + 1, 0, 0, 0);
                assertTrue(block + " only if there's no other way, " + onto, onto > walking * 20 && onto < ActionCosts.COST_INF);
                assertEquals(block + " is too high to jump on", ActionCosts.COST_INF, MovementAscend.cost(with(Blocks.STONE).with(0, FLOOR + 2, 0, block).context(), -1, FLOOR + 1, 0, 0, 0), 0);
                assertEquals(block + " diagonally", ActionCosts.COST_INF, diagonal(new MadeUpWorld().with(1, FLOOR + 1, 1, block), 1, 1), 0);
                assertPassable(block + " under a low ceiling", false, with(block).with(0, FLOOR + 3, 0, Blocks.STONE));
            }
            MadeUpWorld doorway = with(Blocks.CANDLE).with(1, FLOOR + 3, 0, Blocks.STONE);
            assertEquals("past a doorway", walking, MovementTraverse.cost(doorway.context(), 0, FLOOR + 1, -1, 0, 0), 0);
            assertTrue("through it", MovementTraverse.cost(doorway.context(), 1, FLOOR + 1, 0, 0, 0) >= ActionCosts.COST_INF);
        } finally {
            TestSettings.get().allowBreak.value = allowBreak;
        }
    }

    @Test
    public void aStepUpWithADaylightDetectorOnItIsTooHigh() {
        for (Block block : new Block[]{Blocks.AIR, Blocks.CANDLE, Blocks.DAYLIGHT_DETECTOR}) {
            MadeUpWorld world = new MadeUpWorld().with(0, FLOOR + 1, 0, Blocks.STONE).with(0, FLOOR + 2, 0, block);
            assertEquals(block.toString(), block != Blocks.DAYLIGHT_DETECTOR, MovementAscend.cost(world.context(), -1, FLOOR + 1, 0, 0, 0) < ActionCosts.COST_INF);
        }
    }

    @Test
    public void someAreBetterNotSteppedOn() {
        assertPassable("sculk shrieker", false, with(Blocks.SCULK_SHRIEKER));
        assertPassable("turtle egg", false, with(Blocks.TURTLE_EGG));
        MutableMoveResult result = new MutableMoveResult();
        MovementDiagonal.cost(with(Blocks.SCULK_SHRIEKER).context(), -1, FLOOR + 1, 0, 0, 1, result);
        assertEquals("past the corner of a shrieker", ActionCosts.COST_INF, result.cost, 0);
    }

    /**
     * A bot of the swarm froze to death in powder snow, hopping
     */
    @Test
    public void digsItselfOutOfWhatItCannotJumpIn() {
        BetterBlockPos feet = new BetterBlockPos(0, FLOOR + 1, 0);
        for (Block block : new Block[]{Blocks.POWDER_SNOW, Blocks.COBWEB, Blocks.SWEET_BERRY_BUSH}) {
            MadeUpWorld world = with(block);
            assertEquals(Collections.singletonList(feet), MovementHelper.whatHoldsUsDown(world, feet, feet.east().above()));
            assertEquals("a pillar", Collections.singletonList(feet), MovementHelper.whatHoldsUsDown(world, feet, feet.above()));
            assertEquals("a wide jump", Collections.singletonList(feet), MovementHelper.whatHoldsUsDown(world, feet, feet.east(3)));
            assertEquals("we can walk out", Collections.emptyList(), MovementHelper.whatHoldsUsDown(world, feet, feet.east()));
            world.with(0, FLOOR + 2, 0, block);
            assertEquals("the upper one first", Arrays.asList(feet.above(), feet), MovementHelper.whatHoldsUsDown(world, feet, feet.above()));
        }
        assertEquals(Collections.emptyList(), MovementHelper.whatHoldsUsDown(with(Blocks.SHORT_GRASS), feet, feet.above()));
    }
}
