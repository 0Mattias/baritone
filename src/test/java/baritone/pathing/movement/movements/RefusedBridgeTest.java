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
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementState;
import baritone.utils.PlacedBlocks;
import baritone.utils.Refused;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The block we've just bridged with can be gone again when the server has answered. Until then we stay on the last one.
 */
public class RefusedBridgeTest {

    private static final int FLOOR = 60;
    private static final BetterBlockPos SRC = new BetterBlockPos(5, FLOOR + 1, 5);

    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;
    private PlacedBlocks blocks;

    @Before
    public void setUp() {
        world = new TestWorld();
        // at the edge of a path we step back first, and don't look for something to place a block against yet
        set(5, FLOOR, Blocks.DIRT_PATH);
        world.standAt(6.2, FLOOR + 0.9375, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        blocks = new PlacedBlocks(world);
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        TestBaritone.set(PathingBehavior.class, pathing, "placedBlocks", blocks);
    }

    private void set(int x, int y, Block block) {
        world.set(x, y, 5, block.defaultBlockState());
    }

    private MovementStatus update(Movement movement, boolean waits) {
        MovementState state = movement.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals("sneaks", waits, state.getInputStates().getOrDefault(Input.SNEAK, false));
        return state.getStatus();
    }

    @Test
    public void bridging() {
        Movement bridge = new MovementTraverse(baritone, SRC, SRC.east());
        update(bridge, false);
        set(6, FLOOR, Blocks.DIRT);
        blocks.onClick(1);
        assertEquals(MovementStatus.RUNNING, update(bridge, true));
        // a path that was made in the meantime doesn't know that the block is new
        assertEquals(MovementStatus.RUNNING, update(new MovementTraverse(baritone, SRC, SRC.east()), true));
        assertEquals("and doesn't start on it", SRC, pathing.pathStart());
        blocks.onAnswer(1);
        assertEquals(MovementStatus.SUCCESS, update(bridge, false));
        assertEquals(SRC.east(), pathing.pathStart());
    }

    /**
     * @param speed Away from the last one
     * @return Whether it goes back, which is forward since we look back at what we've placed the block against. Null when it
     * does neither
     */
    private Boolean goesBack(Movement bridge, double x, double speed) {
        world.standAt(x, FLOOR + 0.9375, 5.5);
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(speed, 0, 0));
        MovementState state = bridge.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertTrue(state.getInputStates().getOrDefault(Input.SNEAK, false));
        boolean forward = state.getInputStates().getOrDefault(Input.MOVE_FORWARD, false);
        return forward == state.getInputStates().getOrDefault(Input.MOVE_BACK, false) ? null : forward;
    }

    /**
     * Any further out and we fall when the block is taken back. Any further in and we lose time on the way out again
     */
    @Test
    public void staysAtTheVeryEdgeMeanwhile() {
        world.player().setYRot(90); // west
        Movement bridge = new MovementTraverse(baritone, SRC, SRC.east());
        update(bridge, false);
        set(6, FLOOR, Blocks.DIRT);
        blocks.onClick(1);
        assertEquals(true, goesBack(bridge, 6.29, 0));
        assertEquals("slides out too far", true, goesBack(bridge, 6.22, 0.05));
        assertEquals("already on the way back", null, goesBack(bridge, 6.29, -0.02));
        assertEquals(null, goesBack(bridge, 6.24, 0));
        assertEquals(false, goesBack(bridge, 6.1, 0));
    }

    /**
     * After the last movement had to give up we can lean out over the drop beside this one, and not with a slanted step
     */
    @Test
    public void doesNotSlipOffOnTheOtherSide() {
        world.player().setYRot(90); // west, so north is to the right
        Movement bridge = new MovementTraverse(baritone, SRC, SRC.east());
        update(bridge, false);
        set(6, FLOOR, Blocks.DIRT);
        blocks.onClick(1);
        world.standAt(5.8, FLOOR + 0.9375, 6.28);
        MovementState state = bridge.updateState(new MovementState().setStatus(MovementStatus.WAITING));
        assertEquals(true, state.getInputStates().getOrDefault(Input.MOVE_RIGHT, false));
        assertEquals(false, state.getInputStates().getOrDefault(Input.MOVE_LEFT, false));
    }

    /**
     * The one below us is still there then, but it takes only a hop to get to the side of it
     */
    @Test
    public void doesNotHopWhereItsPillarWasTakenBack() {
        set(5, FLOOR, Blocks.AIR);
        set(5, FLOOR - 1, Blocks.STONE);
        world.standAt(6.2, FLOOR, 5.5);
        assertEquals(MovementStatus.UNREACHABLE, update(new MovementTraverse(baritone, SRC, SRC.east()), false));
    }

    @Test
    public void sneaksWhereItStillLeansOutBesideTheBridge() {
        world.standAt(5.7, FLOOR + 0.9375, 6.28);
        update(new MovementTraverse(baritone, SRC, SRC.east()), true);
        world.standAt(5.7, FLOOR + 0.9375, 5.7);
        update(new MovementTraverse(baritone, SRC, SRC.east()), false);
    }

    @Test
    public void aStepUp() {
        world.standAt(5.5, FLOOR + 0.9375, 5.5);
        Movement climb = new MovementAscend(baritone, SRC, SRC.east().above());
        set(6, FLOOR + 1, Blocks.DIRT);
        blocks.aboutToPlace(new BetterBlockPos(6, FLOOR + 1, 5));
        blocks.onClick(1);
        update(climb, true);
        blocks.onAnswer(1);
        update(climb, false);
    }

    /**
     * A search can start while the block is still to be seen. The path from there can't be cancelled at the edge, so the
     * movement itself has to end it, or it clicks there for ever
     */
    @Test
    public void givesUpWhereItIsTakenBackEveryTime() {
        BlockState air = Blocks.AIR.defaultBlockState();
        Refused refused = baritone.getInputOverrideHandler().getRefused();
        for (int y : new int[]{FLOOR, FLOOR + 1}) {
            for (int i = 0; i < 2; i++) {
                refused.changed(new BlockPos(6, y, 5), air);
                for (int j = 0; j < 10; j++) {
                    refused.tick(pos -> air, (pos, ticks) -> false);
                }
            }
        }
        assertEquals(MovementStatus.UNREACHABLE, update(new MovementTraverse(baritone, SRC, SRC.east()), false));
        world.standAt(5.5, FLOOR + 0.9375, 5.5);
        assertEquals(MovementStatus.UNREACHABLE, update(new MovementAscend(baritone, SRC, SRC.east().above()), false));
    }
}
