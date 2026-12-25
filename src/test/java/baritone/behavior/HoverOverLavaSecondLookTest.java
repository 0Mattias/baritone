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
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.IElytraProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.path.PathExecutor;
import baritone.process.CustomGoalProcess;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import baritone.utils.PathingControlManager;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A search runs on another thread, so it can end at any moment, also in the middle of a tick. That it failed has to
 * reach the process that asked for it, before the same search is started again, and only that one.
 */
public class HoverOverLavaSecondLookTest {

    // nothing can be reached from where we stand
    private static final Goal FIRST = new GoalBlock(5, 90, 5);
    private static final Goal SECOND = new GoalBlock(5, 80, 5);

    private boolean allowBreak;
    private TestWorld world;
    private Baritone baritone;
    private PathingBehavior pathing;
    private PathingControlManager manager;
    private CustomGoalProcess goals;
    private boolean failInThisTick;
    private final List<CountDownLatch> held = new CopyOnWriteArrayList<>();

    @Before
    public void setUp() {
        allowBreak = TestSettings.get().allowBreak.value;
        TestSettings.get().allowBreak.value = false; // there is no hotbar to look for a tool in

        world = new TestWorld();
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.standAt(5.5, 61, 5.5);
        baritone = TestBaritone.with(world);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        goals = new CustomGoalProcess(baritone);
        TestBaritone.set(Baritone.class, baritone, "customGoalProcess", goals);
        manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        // comes first, and only looks on
        manager.registerProcess(new TestProcess(true) {
            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                if (failInThisTick) {
                    fail();
                }
                return new PathingCommand(null, PathingCommandType.DEFER);
            }
        });
        // the real process, but searching in a hole in the ground
        manager.registerProcess(new TestProcess(false) {
            @Override
            public boolean isActive() {
                return goals.isActive();
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                PathingCommand command = goals.onTick(calcFailed, isSafeToCancel);
                return new PathingCommandContext(command.goal, command.commandType, hole(baritone));
            }

            @Override
            public void onLostControl() {
                goals.onLostControl();
            }
        });
    }

    @After
    public void restore() {
        held.forEach(CountDownLatch::countDown);
        TestSettings.get().allowBreak.value = allowBreak;
    }

    private abstract static class TestProcess implements IBaritoneProcess {

        private final boolean temporary;

        TestProcess(boolean temporary) {
            this.temporary = temporary;
        }

        @Override
        public boolean isActive() {
            return true;
        }

        @Override
        public boolean isTemporary() {
            return temporary;
        }

        @Override
        public double priority() {
            return temporary ? 5 : 0;
        }

        @Override
        public void onLostControl() {}

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    /**
     * Wants to go somewhere, and counts how often it hears that there's no way
     */
    private final class Traveller extends TestProcess {

        private final Goal goal;
        private boolean active;
        private int told;

        private Traveller(boolean temporary, Goal goal) {
            super(temporary);
            this.goal = goal;
            manager.registerProcess(this);
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public double priority() {
            return 1; // above the one with the goal
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            if (calcFailed) {
                told++;
            }
            return new PathingCommandContext(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH, hole(baritone));
        }
    }

    /**
     * A search in there waits before it looks at the first block, until the test lets it fail
     */
    private CalculationContext hole(Baritone baritone) {
        CountDownLatch hold = new CountDownLatch(1);
        held.add(hold);
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                try {
                    hold.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                boolean air = x == 5 && z == 5 && y + this.minY > 60 && y + this.minY < 65;
                return (air ? Blocks.AIR : Blocks.STONE).defaultBlockState();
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
        return new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
    }

    private void fail() {
        assertTrue("nothing is searched for", pathing.getInProgress().isPresent());
        held.forEach(CountDownLatch::countDown);
        awaitEnd();
    }

    private void awaitEnd() {
        long giveUp = System.nanoTime() + 30_000_000_000L;
        while (pathing.getInProgress().isPresent()) {
            assertTrue("the search doesn't end", System.nanoTime() < giveUp);
            Thread.yield();
        }
    }

    private void tick() {
        pathing.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
    }

    private void tickInWhichItFails(boolean inTheTick) {
        if (inTheTick) {
            failInThisTick = true;
            tick();
            failInThisTick = false;
        } else {
            fail();
        }
    }

    /**
     * In creative, flying one block above a lava lake. Space held down there is no swimming, it flies the player up
     */
    @Test
    public void doesNotFlyUpFromAboveTheLava() {
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        Abilities abilities = new Abilities();
        abilities.flying = true;
        abilities.mayfly = true;
        TestBaritone.set(Player.class, world.player(), "abilities", abilities);
        world.set(5, 60, 5, Blocks.LAVA.defaultBlockState());
        world.set(4, 60, 5, Blocks.LAVA.defaultBlockState());
        world.set(3, 60, 5, Blocks.STONE.defaultBlockState());
        world.standAt(5.5, 61.4, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        goals.setGoalAndPath(FIRST);
        tick();
        fail();
        int ticks = 0;
        for (int i = 0; i < 400; i++) {
            tick();
            if (baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP)) {
                ticks++;
                world.standAt(5.5, 61.4 + 0.375 * ticks, 5.5); // what creative flight does with that
            }
        }
        assertEquals("ticks with space held down", 0, ticks);
    }
}
