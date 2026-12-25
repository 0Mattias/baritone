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
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * A bottom slab is half a block up, which we just walk onto. From something lower than a full block it's a bit more than
 * a step, and we have to jump.
 */
public class StepOntoSlabTest {

    private static boolean jumps(Block floor, double height) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, floor.defaultBlockState());
        world.set(6, 61, 5, Blocks.OAK_SLAB.defaultBlockState());
        world.standAt(5.6, 60 + height, 5.5);
        BetterBlockPos src = new BetterBlockPos(5, 61, 5);
        MovementState state = new MovementAscend(TestBaritone.with(world), src, src.east().above())
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(floor.toString(), MovementStatus.RUNNING, state.getStatus());
        assertEquals(floor.toString(), true, state.getInputStates().get(Input.MOVE_FORWARD));
        return state.getInputStates().getOrDefault(Input.JUMP, false);
    }

    /**
     * Whether we jump on the way from this floor to what lies on the next block, at the same height for the movement
     */
    private static boolean jumpsOnto(BlockState floor, double height, BlockState there, double x) {
        TestWorld world = new TestWorld();
        world.set(5, 60, 5, floor);
        world.set(6, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(6, 61, 5, there);
        world.standAt(x, 60 + height, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        BetterBlockPos src = new BetterBlockPos(5, 61, 5);
        MovementState state = new MovementTraverse(TestBaritone.with(world), src, src.east())
                .updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        assertEquals(true, state.getInputStates().get(Input.MOVE_FORWARD));
        return state.getInputStates().getOrDefault(Input.JUMP, false);
    }

    @Test
    public void jumpsOntoWhatLiesHigherThanAStep() {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState snow = Blocks.SNOW.defaultBlockState();
        BlockState twoLayers = snow.setValue(SnowLayerBlock.LAYERS, 2);
        assertEquals("two layers", true, jumpsOnto(slab, 0.5, twoLayers, 5.7));
        assertEquals("a repeater", true, jumpsOnto(slab, 0.5, Blocks.REPEATER.defaultBlockState(), 5.7));
        assertEquals("one layer", false, jumpsOnto(slab, 0.5, snow, 5.7));
        assertEquals("a carpet", false, jumpsOnto(slab, 0.5, Blocks.CARPET.red().defaultBlockState(), 5.7));
        assertEquals("nothing there", false, jumpsOnto(slab, 0.5, Blocks.AIR.defaultBlockState(), 5.7));
        assertEquals("from a full block", false, jumpsOnto(stone, 1, twoLayers, 5.7));
        assertEquals("past an open door", false, jumpsOnto(stone, 1, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.OPEN, true), 5.7));
        assertEquals("past an open door", false, jumpsOnto(slab, 0.5, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.OPEN, true), 5.7));
        assertEquals("a ladder", false, jumpsOnto(stone, 1, Blocks.LADDER.defaultBlockState(), 5.7));
        assertEquals("not there yet", false, jumpsOnto(slab, 0.5, twoLayers, 5.2));
    }

    @Test
    public void walksUpFromAFullBlock() {
        assertEquals(false, jumps(Blocks.STONE, 1));
        assertEquals(false, jumps(Blocks.FARMLAND, 0.9375));
        assertEquals(false, jumps(Blocks.DIRT_PATH, 0.9375));
    }

    @Test
    public void jumpsFromALowerOne() {
        for (Block low : new Block[]{Blocks.SOUL_SAND, Blocks.MUD, Blocks.CHEST}) {
            assertEquals(low.toString(), true, jumps(low, 0.875));
        }
    }
}
