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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * As {@link FenceGateTest}, for every way to go: with a shut fence gate in the way we open it and wait, and without one,
 * or once it's open, we go.
 */
public class GateOrWalkTest {

    private static final BetterBlockPos SRC = new BetterBlockPos(5, 61, 5);

    private Settings settings;
    private boolean allowPlace;
    private boolean allowSprint;
    private boolean allowWaterBucketFall;
    private boolean considerPotionEffects;
    private TestWorld world;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // the player has no food, no effects, and nothing to place
        allowPlace = settings.allowPlace.value;
        allowSprint = settings.allowSprint.value;
        allowWaterBucketFall = settings.allowWaterBucketFall.value;
        considerPotionEffects = settings.considerPotionEffects.value;
        settings.allowPlace.value = false;
        settings.allowSprint.value = false;
        settings.allowWaterBucketFall.value = false;
        settings.considerPotionEffects.value = false;
        world = new TestWorld();
        world.standAt(5.5, 61, 5.5);
        world.joinGame();
    }

    @After
    public void restore() {
        TestWorld.leaveGame();
        settings.allowPlace.value = allowPlace;
        settings.allowSprint.value = allowSprint;
        settings.allowWaterBucketFall.value = allowWaterBucketFall;
        settings.considerPotionEffects.value = considerPotionEffects;
    }

    private void floor(int x, int y, int z) {
        world.set(x, y, z, Blocks.STONE.defaultBlockState());
    }

    private interface Way {

        Movement make(Baritone baritone);
    }

    private void opensOrGoes(Way way, BlockPos gate, Direction facing) {
        BlockState shut = Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
        world.lookAt(gate);

        world.set(gate.getX(), gate.getY(), gate.getZ(), shut);
        MovementState state = tick(way);
        assertTrue("doesn't open it", has(state, Input.CLICK_RIGHT));
        assertFalse("runs into it", has(state, Input.MOVE_FORWARD));

        world.set(gate.getX(), gate.getY(), gate.getZ(), shut.setValue(BlockStateProperties.OPEN, true));
        state = tick(way);
        assertFalse("shuts it", has(state, Input.CLICK_RIGHT));
        assertTrue("doesn't go through it", has(state, Input.MOVE_FORWARD));

        world.set(gate.getX(), gate.getY(), gate.getZ(), Blocks.AIR.defaultBlockState());
        state = tick(way);
        assertFalse("clicks on nothing", has(state, Input.CLICK_RIGHT));
        assertTrue("doesn't go", has(state, Input.MOVE_FORWARD));
    }

    private MovementState tick(Way way) {
        return way.make(TestBaritone.with(world)).updateState(new MovementState().setStatus(MovementStatus.WAITING));
    }

    private static boolean has(MovementState state, Input input) {
        return state.getInputStates().getOrDefault(input, false);
    }

    @Test
    public void onTheLevel() {
        floor(5, 60, 5);
        floor(6, 60, 5);
        opensOrGoes(baritone -> new MovementTraverse(baritone, SRC, SRC.east()), new BlockPos(6, 61, 5), Direction.EAST);
    }

    @Test
    public void up() {
        floor(5, 60, 5);
        floor(6, 61, 5);
        opensOrGoes(baritone -> new MovementAscend(baritone, SRC, SRC.east().above()), new BlockPos(6, 62, 5), Direction.EAST);
    }

    @Test
    public void down() {
        floor(5, 60, 5);
        floor(6, 59, 5);
        opensOrGoes(baritone -> new MovementDescend(baritone, SRC, SRC.east().below()), new BlockPos(6, 61, 5), Direction.EAST);
    }

    @Test
    public void overTheEdge() {
        floor(5, 60, 5);
        floor(6, 57, 5);
        opensOrGoes(baritone -> new MovementFall(baritone, SRC, SRC.east().below(3)), new BlockPos(6, 61, 5), Direction.EAST);
    }

    @Test
    public void aroundTheCorner() {
        for (int x = 5; x <= 6; x++) {
            for (int z = 5; z <= 6; z++) {
                floor(x, 60, z);
            }
        }
        Way way = baritone -> new MovementDiagonal(baritone, SRC, Direction.SOUTH, Direction.EAST, 0);
        opensOrGoes(way, new BlockPos(6, 61, 6), Direction.SOUTH);
        // one corner is a wall, so it's past the gate at the other
        world.set(6, 61, 5, Blocks.STONE.defaultBlockState());
        opensOrGoes(way, new BlockPos(5, 61, 6), Direction.SOUTH);
        world.set(6, 61, 5, Blocks.AIR.defaultBlockState());
        world.set(5, 61, 6, Blocks.STONE.defaultBlockState());
        opensOrGoes(way, new BlockPos(6, 61, 5), Direction.EAST);
    }
}
