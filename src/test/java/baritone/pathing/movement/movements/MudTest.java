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
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Mud is a floor like any other, but it's two pixels lower, as soul sand is. So a player at the edge of it is in the way
 * of the block that would go next to it.
 */
public class MudTest {

    private static final int FLOOR = 60;

    @BeforeClass
    public static void setUp() {
        TestSettings.get();
    }

    /**
     * A floor of this up to x = 0, and nothing after that but a wall along z = 1
     */
    private static CalculationContext context(Block floor, Block wall) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                Block block = y + minY != FLOOR ? Blocks.AIR : x <= 0 ? floor : z == 1 ? wall : Blocks.AIR;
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
        return new CalculationContext(null, true, null, null, bsi, null, true, false, true, 0, 0) {};
    }

    @Test
    public void mudIsAFloor() {
        CalculationContext mud = context(Blocks.MUD, Blocks.AIR);
        assertTrue(MovementHelper.canWalkOn(mud, 0, FLOOR, 0));
        // and not a slow one
        CalculationContext stone = context(Blocks.STONE, Blocks.AIR);
        assertEquals(MovementTraverse.cost(stone, -1, FLOOR + 1, 0, 0, 0), MovementTraverse.cost(mud, -1, FLOOR + 1, 0, 0, 0), 0);
    }

    @Test
    public void aBridgeDoesNotStartAgainstIt() {
        assertTrue(MovementTraverse.cost(context(Blocks.STONE, Blocks.AIR), 0, FLOOR + 1, 0, 1, 0) < ActionCosts.COST_INF);
        assertEquals(ActionCosts.COST_INF, MovementTraverse.cost(context(Blocks.SOUL_SAND, Blocks.AIR), 0, FLOOR + 1, 0, 1, 0), 0);
        assertEquals(ActionCosts.COST_INF, MovementTraverse.cost(context(Blocks.MUD, Blocks.AIR), 0, FLOOR + 1, 0, 1, 0), 0);
        // against something else it can
        assertTrue(MovementTraverse.cost(context(Blocks.MUD, Blocks.STONE), 0, FLOOR + 1, 0, 1, 0) < ActionCosts.COST_INF);
    }

    @Test
    public void itStepsBackToMakeRoomForTheBlock() {
        TestWorld world = new TestWorld();
        world.set(5, FLOOR, 5, Blocks.MUD.defaultBlockState());
        world.set(6, FLOOR, 6, Blocks.STONE.defaultBlockState());
        world.standAt(5.9, FLOOR + 0.875, 5.5);
        MovementTraverse bridge = new MovementTraverse(TestBaritone.with(world), new BetterBlockPos(5, FLOOR + 1, 5), new BetterBlockPos(6, FLOOR + 1, 5));
        MovementState state = bridge.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(MovementStatus.RUNNING, state.getStatus());
        assertEquals(true, state.getInputStates().get(Input.MOVE_BACK));
    }
}
