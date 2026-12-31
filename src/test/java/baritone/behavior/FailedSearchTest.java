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
import net.minecraft.core.BlockPos;
import baritone.api.utils.BetterBlockPos;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.calc.IPath;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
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
public class FailedSearchTest {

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

    private void isHeardOf(boolean inTheTick) {
        goals.setGoalAndPath(FIRST);
        tick();
        tick();
        tickInWhichItFails(inTheTick);
        assertFalse("searches for the same path again", pathing.getInProgress().isPresent());
        tick();
        assertFalse("there's no way there", goals.isActive());
        assertFalse(pathing.getInProgress().isPresent());
    }

    @Test
    public void aSearchThatFailsBetweenTwoTicksIsHeardOf() {
        isHeardOf(false);
    }

    @Test
    public void aSearchThatFailsInATickIsHeardOf() {
        isHeardOf(true);
    }

    /**
     * As when the memory runs out, or another mod has changed a method that we call
     */
    @Test
    public void aSearchThatEndsInAnErrorIsHeardOf() {
        goals.setGoalAndPath(new GoalBlock(5, 90, 5) {
            @Override
            public double heuristic(int x, int y, int z) {
                throw new OutOfMemoryError("thrown by the test");
            }
        });
        tick();
        awaitEnd();
        tick();
        assertFalse("runs out of memory again and again", goals.isActive());
        assertFalse(pathing.getInProgress().isPresent());
        // the next one is searched for as always
        isHeardOf(false);
    }

    /**
     * While we're still on the way to the end of a path that doesn't get us all the way there
     */
    @Test
    public void looksForTheNextPathAgainOnlyAfterASecond() throws Exception {
        BetterBlockPos end = new BetterBlockPos(5, 61, 5);
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return new ArrayList<>();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return List.of(end);
            }

            @Override
            public Goal getGoal() {
                return FIRST;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        }));
        TestBaritone.set(PathingBehavior.class, pathing, "goal", FIRST);
        assertFalse(pathing.foundNoWayAhead(FIRST, end));
        Method search = PathingBehavior.class.getDeclaredMethod("findPathInNewThread", BlockPos.class, boolean.class, CalculationContext.class);
        search.setAccessible(true);
        synchronized (TestBaritone.get(PathingBehavior.class, pathing, "pathCalcLock")) {
            search.invoke(pathing, end, false, hole(baritone));
        }
        fail();
        assertTrue("searches again in every tick", pathing.foundNoWayAhead(FIRST, end));
        assertFalse(pathing.foundNoWayAhead(SECOND, end));
        assertFalse(pathing.foundNoWayAhead(FIRST, end.above()));
        TestBaritone.set(PathingBehavior.class, pathing, "current", null);
        for (int i = 0; i < 20; i++) {
            tick();
        }
        assertFalse("never looks again", pathing.foundNoWayAhead(FIRST, end));
    }

    private void isNotTheFailureOfTheNextGoal(boolean inTheTick, int ticksBefore) {
        goals.setGoalAndPath(FIRST);
        tick();
        tick();
        goals.setGoalAndPath(SECOND);
        for (int i = 0; i < ticksBefore; i++) {
            tick();
        }
        tickInWhichItFails(inTheTick);
        for (int i = 0; i < 3; i++) {
            tick();
        }
        assertTrue("gave up on a goal it never searched for", goals.isActive());
        assertSame(SECOND, goals.getGoal());
        assertEquals(SECOND, pathing.getInProgress().get().getGoal());
        // and this one counts
        fail();
        tick();
        assertFalse(goals.isActive());
    }

    @Test
    public void theSearchForTheLastGoalFailingIsNotTheFailureOfTheNextGoal() {
        for (int ticksBefore = 0; ticksBefore < 4; ticksBefore++) {
            isNotTheFailureOfTheNextGoal(false, ticksBefore);
            isNotTheFailureOfTheNextGoal(true, ticksBefore);
        }
    }

    /**
     * As #elytra while gliding, with a search for a way to walk still running. It can't be cancelled there
     */
    @Test
    public void aProcessThatHasNoGoalHereIsNotTold() {
        goals.setGoalAndPath(FIRST);
        tick();
        boolean[] told = {false};
        manager.registerProcess(new TestProcess(true) {
            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                told[0] |= calcFailed;
                pathing.secretInternalSetGoal(null);
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
        });
        tick();
        fail();
        tick();
        tick();
        assertFalse(told[0]);
    }

    private void isNotToldOfTheSearchBefore(boolean inTheTick) {
        Traveller next = new Traveller(false, SECOND);
        goals.setGoalAndPath(FIRST);
        tick();
        tick();
        next.active = true;
        tickInWhichItFails(inTheTick);
        for (int i = 0; i < 3; i++) {
            tick();
        }
        assertFalse(goals.isActive());
        assertEquals("told of a search that wasn't its own", 0, next.told);
        // and this one is
        fail();
        tick();
        assertEquals(1, next.told);
    }

    @Test
    public void aSearchThatFailsBetweenTwoTicksIsNothingToTheProcessThatTakesOver() {
        isNotToldOfTheSearchBefore(false);
    }

    @Test
    public void aSearchThatFailsInATickIsNothingToTheProcessThatTakesOver() {
        isNotToldOfTheSearchBefore(true);
    }

    @Test
    public void aTemporaryProcessHearsOfItsOwnSearchWhileAGoalWaits() {
        Traveller above = new Traveller(true, SECOND);
        goals.setGoalAndPath(FIRST);
        above.active = true;
        tick();
        for (int i = 1; i < 4; i++) {
            tick();
            tickInWhichItFails(i == 2);
            tick();
            assertEquals(i, above.told);
        }
        assertTrue(goals.isActive());
    }

    /**
     * #elytra looks for a place to jump off, and someone jumps off by hand. Up there it isn't told of a search that
     * failed in a tick, because it would give up the flight
     */
    @Test
    public void elytraGoesOnWhenThePlayerIsInTheAirAlready() {
        TestBaritone.set(Baritone.class, baritone, "elytraProcess", Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IElytraProcess.class}, (proxy, method, args) -> {
            if (method.getName().equals("isActive") || method.getName().equals("isSafeToCancel")) {
                return true;
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        Traveller elytra = new Traveller(false, FIRST); // and the player never stood on the ground
        elytra.active = true;
        tick();
        tick();
        tickInWhichItFails(true);
        tick();
        assertEquals(0, elytra.told);
        fail();
        tick();
        assertEquals(1, elytra.told);
    }

    /**
     * The end of a path on which the server has put us back all the time, after a few others that ended like that
     */
    private void isPutBack(int waysBefore) {
        goals.setGoalAndPath(FIRST);
        tick();
        fail();
        TestBaritone.set(PathingBehavior.class, pathing, "failedGoal", null); // as if it had found the path
        TestBaritone.set(PathingBehavior.class, pathing, "context", hole(baritone)); // and the next one waits
        TestBaritone.set(PathingBehavior.class, pathing, "putBackAt", baritone.getPlayerContext().playerFeet());
        TestBaritone.set(PathingBehavior.class, pathing, "putBackMS", System.currentTimeMillis());
        TestBaritone.set(PathingBehavior.class, pathing, "waysPutBack", waysBefore);
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, null) {
            @Override
            public boolean onTick() {
                return true;
            }

            @Override
            public boolean failed() {
                return true;
            }

            @Override
            public boolean wasPutBackForGood() {
                return true;
            }
        });
        tick();
    }

    @Test
    public void beingPutBackAgainAndAgainIsNoWayEither() {
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Consumer<Component> logger = TestSettings.get().logger.value;
        List<Component> said = new ArrayList<>();
        TestSettings.get().logger.value = said::add;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        try {
            isPutBack(2);
            assertFalse("tries it once more", pathing.getInProgress().isPresent());
            tick();
            assertFalse("the process wasn't told", goals.isActive());
            assertEquals(1, said.size());
        } finally {
            TestSettings.get().logger.value = logger;
            TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
        }
    }

    @Test
    public void theServerCanHaveABadMinute() {
        isPutBack(1);
        assertTrue("doesn't try it again", pathing.getInProgress().isPresent());
        tick();
        assertTrue(goals.isActive());
    }

    /**
     * No path goes through lava, but that's no reason to sink in it
     */
    @Test
    public void swimsOutOfTheLavaFirst() {
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        world.set(5, 61, 5, Blocks.LAVA.defaultBlockState());
        world.set(4, 61, 5, Blocks.LAVA.defaultBlockState());
        world.set(3, 61, 5, Blocks.STONE.defaultBlockState());
        goals.setGoalAndPath(FIRST);
        tick();
        fail();
        for (int i = 0; i < 3; i++) {
            tick();
            assertTrue("gave up", goals.isActive());
            assertFalse("searches in there", pathing.getInProgress().isPresent());
            assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
            assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        }
        world.standAt(3.7, 62, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        tick();
        assertFalse("runs on", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        tick();
        assertTrue("doesn't look for a path from the shore", pathing.getInProgress().isPresent());
    }

    /**
     * While it still looks for the way, lava flows up to the block it stands on
     */
    @Test
    public void stepsAsideFromLavaBeforeItLooksOn() {
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        for (int x = 2; x <= 8; x++) {
            world.set(x, 60, 5, Blocks.NETHERRACK.defaultBlockState());
        }
        betweenWalls();
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        goals.setGoalAndPath(FIRST);
        tick();
        assertTrue(pathing.getInProgress().isPresent());
        world.set(6, 61, 5, Blocks.LAVA.defaultBlockState());
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        world.standAt(4.5, 61, 5.5);
        tick();
        assertTrue("it gets to the next two as well", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        world.standAt(2.5, 61, 5.5);
        tick();
        assertFalse("runs on", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
        assertTrue(goals.isActive());
    }

    // or the lava would run down there, and not to us
    private void betweenWalls() {
        for (int x = 0; x <= 7; x++) {
            for (int z = 4; z <= 6; z++) {
                if (z != 5 || x == 7) {
                    world.set(x, 61, z, Blocks.NETHERRACK.defaultBlockState());
                    world.set(x, 62, z, Blocks.NETHERRACK.defaultBlockState());
                }
            }
        }
    }

    @Test
    public void jumpsAwayFromLavaOntoALedge() {
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        world.set(6, 60, 5, Blocks.NETHERRACK.defaultBlockState());
        world.set(5, 60, 5, Blocks.NETHERRACK.defaultBlockState());
        world.set(4, 60, 5, Blocks.NETHERRACK.defaultBlockState());
        world.set(3, 61, 5, Blocks.NETHERRACK.defaultBlockState());
        betweenWalls();
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        goals.setGoalAndPath(FIRST);
        tick();
        world.set(6, 61, 5, Blocks.LAVA.defaultBlockState());
        tick();
        world.standAt(4.4, 61, 5.5);
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        world.standAt(4.4, 62.1, 5.5);
        tick();
        assertTrue("jumps up and down in front of it", baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    @Test
    public void inLavaWithoutAShoreItIsHeardOf() {
        world.set(5, 61, 5, Blocks.LAVA.defaultBlockState());
        isHeardOf(false);
    }

    private void lavaWithAShore(int y) {
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", world);
        world.set(5, y, 5, Blocks.LAVA.defaultBlockState());
        world.set(4, y, 5, Blocks.LAVA.defaultBlockState());
        world.set(3, y, 5, Blocks.STONE.defaultBlockState());
    }

    /**
     * In creative, right above the lava. Space is no swimming there, it takes us up as long as it's held
     */
    @Test
    public void whoFliesOverLavaDoesNotSwim() {
        lavaWithAShore(60);
        world.standAt(5.5, 61.4, 5.5);
        world.player().getAbilities().flying = true;
        isHeardOf(false);
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
    }

    @Test
    public void whoStartsToFlyStopsSwimming() {
        lavaWithAShore(61);
        goals.setGoalAndPath(FIRST);
        tick();
        fail();
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
        world.player().getAbilities().flying = true;
        tick();
        assertFalse("goes up and up", baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
    }

    /**
     * As #elytra on the bottom of lava, looking for a place to jump off: it pauses in every tick, until it hears that
     * there's none
     */
    @Test
    public void aProcessThatWaitsInAPauseSwimsToo() {
        lavaWithAShore(61);
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true); // as after any path that has ended
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        int[] told = {0};
        manager.registerProcess(new TestProcess(false) {
            @Override
            public double priority() {
                return 1;
            }

            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                if (calcFailed) {
                    told[0]++;
                }
                return new PathingCommandContext(FIRST, PathingCommandType.SET_GOAL_AND_PAUSE, hole(baritone));
            }
        });
        tick();
        fail();
        tick();
        assertTrue("waits on the bottom", baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
        for (int i = 0; i < 1000 && told[0] == 0; i++) { // it never gets out
            tick();
        }
        assertEquals(1, told[0]);
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
    }

    @Test
    public void aPauseStopsItInLavaToo() {
        lavaWithAShore(61);
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true);
        goals.setGoalAndPath(FIRST);
        tick();
        fail();
        tick();
        assertTrue(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
        manager.registerProcess(new TestProcess(true) { // #pause
            @Override
            public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
        });
        tick();
        assertFalse(baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
    }
}
