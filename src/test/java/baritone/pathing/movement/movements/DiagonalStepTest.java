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

package baritone.pathing.movement.movements;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MadeUpWorld;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.MutableMoveResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Diagonally up and down a block, both off by default.
 */
public class DiagonalStepTest {

    private Settings settings;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        settings.allowDiagonalAscend.value = true;
        settings.allowWalkOnMagmaBlocks.value = true;
    }

    @After
    public void putBack() {
        settings.allowDiagonalAscend.value = false;
        settings.allowWalkOnMagmaBlocks.value = false;
    }

    /**
     * What it costs to go from this floor onto that block, one up around the corner, with nothing else around
     */
    private static double ascend(Block from, Block onto) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                Block block = x == 0 && z == 0 && y + minY == 60 ? from : x == 1 && z == 1 && y + minY == 61 ? onto : Blocks.AIR;
                return block.defaultBlockState();
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return true;
            }
        };
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        MovementDiagonal.cost(new CalculationContext(null, true, null, null, bsi, null, false, false, true, 0, 0) {}, 0, 61, 0, 1, 1, result);
        return result.cost;
    }

    /**
     * What it costs to go around the corner of a wall, with this beside it and that below us
     */
    private static double aroundTheCorner(BlockState from, Block beside) {
        MutableMoveResult result = new MutableMoveResult();
        result.reset();
        MovementDiagonal.cost(new MadeUpWorld().with(0, MadeUpWorld.FLOOR, 0, from).with(1, MadeUpWorld.FLOOR, 0, beside).with(0, MadeUpWorld.FLOOR + 1, 1, Blocks.STONE).context(), 0, MadeUpWorld.FLOOR + 1, 0, 1, 1, result);
        return result.cost;
    }

    /**
     * He stepped down on the low side of the stairs and fell into the hole there, climbed up again, and so on for ever
     */
    @Test
    public void notFromTheLowSideOfStairsPastAHole() {
        BlockState low = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST);
        assertEquals(ActionCosts.COST_INF, aroundTheCorner(low, Blocks.AIR), 0);
        assertTrue("no hole", aroundTheCorner(low, Blocks.STONE) < ActionCosts.COST_INF);
        assertTrue("from the high side", aroundTheCorner(low.setValue(StairBlock.FACING, Direction.EAST), Blocks.AIR) < ActionCosts.COST_INF);
        assertTrue("from a full block", aroundTheCorner(Blocks.STONE.defaultBlockState(), Blocks.AIR) < ActionCosts.COST_INF);
    }

    /**
     * One further down around the corner, where the low side is halfway there. He never fell there, and without anything to
     * dig or place with there was no other way
     */
    @Test
    public void downFromTheLowSideOfStairsPastAHole() {
        settings.allowDiagonalDescend.value = true;
        try {
            for (Direction high : Direction.Plane.HORIZONTAL) {
                MutableMoveResult result = new MutableMoveResult();
                result.reset();
                int floor = MadeUpWorld.FLOOR + 5;
                MovementDiagonal.cost(new MadeUpWorld().with(0, floor, 0, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, high)).with(0, floor + 1, 1, Blocks.STONE)
                        .with(1, floor - 1, 1, Blocks.STONE).context(), 0, floor + 1, 0, 1, 1, result);
                assertTrue(high + "", result.cost < ActionCosts.COST_INF);
                assertEquals(floor, result.y);
            }
        } finally {
            settings.allowDiagonalDescend.value = false;
        }
    }

    @Test
    public void notAFullBlockUpFromABottomSlab() {
        assertTrue(ascend(Blocks.STONE, Blocks.STONE) < ActionCosts.COST_INF);
        assertTrue(ascend(Blocks.STONE, Blocks.OAK_SLAB) < ActionCosts.COST_INF);
        assertTrue(ascend(Blocks.OAK_SLAB, Blocks.OAK_SLAB) < ActionCosts.COST_INF);
        assertEquals("one and a half up", ActionCosts.COST_INF, ascend(Blocks.OAK_SLAB, Blocks.STONE), 0);
    }

    /**
     * Whether we sneak this far along the diagonal from the middle of a magma block
     */
    private static boolean sneaks(int dy, double along) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, Blocks.MAGMA_BLOCK.defaultBlockState());
        world.set(6, 60 + dy, 6, Blocks.STONE.defaultBlockState());
        double pos = 5.5 + along;
        world.standAt(pos, 61, pos);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", BlockPos.containing(pos, 61, pos));
        world.player().setBoundingBox(new AABB(pos - 0.3, 61, pos - 0.3, pos + 0.3, 62.8, pos + 0.3));
        MovementState state = new MovementDiagonal(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), Direction.SOUTH, Direction.EAST, dy)
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        return state.getInputStates().getOrDefault(Input.SNEAK, false);
    }

    /**
     * Round the corner of a wall high up, with nothing at the other corner. At a castle he stopped there to place a block, slid on
     * off the last one, and fell 13 blocks
     */
    @Test
    public void doesNotStopWhereHeWouldSlideOffTheCorner() {
        TestWorld world = new TestWorld();
        for (int x = 3; x <= 5; x++) {
            world.set(x, 60, 5, Blocks.STONE.defaultBlockState());
        }
        world.set(6, 60, 6, Blocks.STONE.defaultBlockState());
        world.set(5, 60, 6, Blocks.STONE.defaultBlockState());
        world.set(5, 61, 6, Blocks.STONE.defaultBlockState());
        world.set(5, 62, 6, Blocks.STONE.defaultBlockState());
        world.standAt(6.23, 61, 5.7);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", new BlockPos(6, 61, 5));
        MovementDiagonal corner = new MovementDiagonal(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), Direction.SOUTH, Direction.EAST, 0);
        MovementState running = new MovementState().setStatus(MovementStatus.RUNNING);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.05, -0.08, 0));
        assertFalse("slides off it", corner.safeToCancel(running));
        world.standAt(6.05, 61, 5.7);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", Vec3.ZERO);
        assertTrue("stands there", corner.safeToCancel(running));
    }

    /**
     * Whoever asks lets go of the keys in the tick after that. So he takes one more step with them, and along the wall that
     * goes all out over the hole. The same on slabs, where his feet are in the block below as soon as they are past the edge
     */
    @Test
    public void countsTheStepThatHeStillTakes() {
        for (Block floor : new Block[]{Blocks.STONE, Blocks.STONE_SLAB}) {
            TestWorld world = new TestWorld();
            world.set(5, 60, 5, floor.defaultBlockState());
            world.set(6, 60, 6, floor.defaultBlockState());
            for (int y = 60; y < 63; y++) {
                world.set(5, y, 6, Blocks.STONE.defaultBlockState());
            }
            double height = floor == Blocks.STONE ? 61 : 60.5;
            world.standAt(6.15, height, 5.7);
            TestBaritone.set(Entity.class, world.player(), "blockPosition", BlockPos.containing(6.15, height, 5.7));
            TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0.04, -0.08, 0));
            MovementDiagonal corner = new MovementDiagonal(TestBaritone.with(world), new BetterBlockPos(5, 61, 5), Direction.SOUTH, Direction.EAST, 0);
            assertFalse(floor + "", corner.safeToCancel(new MovementState().setStatus(MovementStatus.RUNNING)));
            assertTrue("still on its way", corner.getValidPositions().contains(world.playerFeet()));
        }
    }

    @Test
    public void letsGoOfTheEdgeOfMagma() {
        assertTrue("on it", sneaks(-1, 0.2));
        assertEquals("over the edge, where sneaking holds us", false, sneaks(-1, 0.7));
    }

    @Test
    public void sneaksOffMagmaOnTheLevel() {
        assertTrue(sneaks(0, 0.2));
        assertTrue("touching it", sneaks(0, 0.45));
    }
}
