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

package baritone.behavior;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Pair;
import baritone.api.utils.input.Input;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.process.CustomGoalProcess;
import baritone.utils.PathingControlManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Fleeing from lava: whom it takes the keys from, and where to
 */
public class LavaDodgeKeysTest {

    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;
    private CustomGoalProcess goals;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.set(x, 60, z, Blocks.NETHERRACK.defaultBlockState());
            }
        }
        world.standAt(8.5, 61, 8.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        goals = new CustomGoalProcess(baritone);
        TestBaritone.set(Baritone.class, baritone, "customGoalProcess", goals);
        PathingControlManager manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        manager.registerProcess(goals);
    }

    private void tick() {
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
    }

    /**
     * #goal only marks a place, the player walks and digs by hand. Lava beside them is none of our business
     */
    @Test
    public void leavesTheKeysToAPlayerWithOnlyAGoalSet() {
        goals.setGoal(new GoalBlock(500, 61, 500));
        tick();
        tick();
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        world.set(9, 61, 8, Blocks.LAVA.defaultBlockState());
        tick();
        assertFalse("walks off with the player", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    private void waitForMaterials() {
        baritone.getPathingControlManager().registerProcess(new IBaritoneProcess() { // what BuilderProcess answers once it has paused
            public boolean isActive() { return true; }
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                baritone.getInputOverrideHandler().clearAllKeys();
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            public boolean isTemporary() { return false; }
            public void onLostControl() {}
            public String displayName0() { return "Build, paused"; }
        });
    }

    private void door(int x, int z, boolean open) {
        BlockState d = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST).setValue(DoorBlock.OPEN, open);
        world.set(x, 61, z, d.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        world.set(x, 62, z, d.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    /**
     * Nobody opens a door on the way there, so a way through a closed one is none
     */
    @Test
    public void doesNotFleeThroughAClosedDoor() {
        // a corridor from x 5 to 9, a door at 4
        for (int x = 0; x <= 12; x++) {
            for (int z : new int[]{7, 9}) {
                world.set(x, 61, z, Blocks.STONE.defaultBlockState());
                world.set(x, 62, z, Blocks.STONE.defaultBlockState());
            }
        }
        door(6, 8, false);
        world.set(9, 61, 8, Blocks.LAVA.defaultBlockState());
        List<BetterBlockPos> way = LavaDodge.findWay(world, new BetterBlockPos(8, 61, 8));
        assertTrue("walks against the door: " + way, way.stream().noneMatch(p -> p.x <= 6));
    }

    /**
     * Out of materials the builder pauses, and the player walks off to fetch some. It stays in control meanwhile
     */
    @Test
    public void leavesTheKeysToAPlayerWhileABuildWaitsForThem() {
        waitForMaterials();
        tick();
        Options options = TestBaritone.allocate(Options.class);
        KeyMapping forward = TestBaritone.allocate(KeyMapping.class);
        for (String key : new String[]{"keyUp", "keyDown", "keyLeft", "keyRight", "keyJump"}) {
            TestBaritone.set(Options.class, options, key, key.equals("keyUp") ? forward : TestBaritone.allocate(KeyMapping.class));
        }
        TestBaritone.set(Minecraft.class, world.minecraft(), "options", options);
        try {
            TestBaritone.set(KeyMapping.class, forward, "isDown", true);
            world.set(9, 61, 8, Blocks.LAVA.defaultBlockState());
            tick();
            assertFalse("walks off with the player", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
            TestBaritone.set(KeyMapping.class, forward, "isDown", false);
            tick();
            assertTrue("nobody else gets us out", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
            TestBaritone.set(KeyMapping.class, forward, "isDown", true);
            tick();
            assertFalse("now they do", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        } finally {
            TestBaritone.set(Minecraft.class, world.minecraft(), "options", null);
        }
    }

    /**
     * The server puts us somewhere else on the way (a lag back, /home, a push off the ledge)
     */
    @Test
    public void stopsWhenItIsNoLongerOnTheWay() {
        waitForMaterials();
        tick();
        world.set(9, 61, 8, Blocks.LAVA.defaultBlockState());
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        world.set(1, 80, 1, Blocks.STONE.defaultBlockState()); // a pillar 20 high, and we're on it
        world.standAt(1.5, 81, 1.5);
        int ticks = 0;
        for (; ticks < 500 && baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD); ticks++) {
            tick();
        }
        assertTrue("walks on over the edge for " + ticks + " ticks", ticks <= 1);
    }

    /**
     * We dig out the last block in front of a pool. It flows only a second later, and by then we're on the way past
     */
    @Test
    public void digsALavaPoolOpenAndLooksOut() {
        world.set(5, 61, 8, Blocks.LAVA.defaultBlockState());
        BlockPos stone = new BlockPos(6, 61, 8);
        waitForMaterials();
        for (int i = 0; i < 60; i++) {
            tick();
        }
        change(new BlockPos(6, 61, 9));
        assertEquals("nothing flows from there", -1000, TestBaritone.get(PathingBehavior.class, pathing, "lavaFlowedAt"));
        change(stone);
        assertEquals(TestBaritone.get(PathingBehavior.class, pathing, "ticks"), TestBaritone.get(PathingBehavior.class, pathing, "lavaFlowedAt"));
    }

    private void change(BlockPos pos) {
        pathing.onBlockChange(new BlockChangeEvent(ChunkPos.containing(pos), List.of(new Pair<>(pos, Blocks.AIR.defaultBlockState()))));
    }
}
