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

package baritone.utils;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.schematic.FillSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Of two things that Baritone is told to do, it does the last. During a pause both of them stay active, and in the same
 * tick both of them are new, so neither says which one that was.
 */
public class LastOrderTest {

    private static final Goal GOAL = new GoalXZ(1000, 0);

    private Baritone baritone;
    private PathingControlManager manager;
    private Consumer<Component> logger;

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerFeet")) {
                return new BetterBlockPos(0, 64, 0);
            }
            throw new UnsupportedOperationException(method.getName());
        });
        baritone = TestBaritone.with(ctx);
        manager = baritone.getPathingControlManager();
        PathingBehavior pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, GOAL, null, null));
    }

    @After
    public void restore() {
        TestSettings.get().logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void say(String command) {
        assertTrue(baritone.getCommandManager().execute(command));
    }

    private void walk() {
        baritone.getCustomGoalProcess().setGoalAndPath(GOAL);
    }

    private void farm() {
        baritone.getFarmProcess().farm(0, BlockPos.ZERO);
    }

    private void explore() {
        baritone.getExploreProcess().explore(0, 0);
    }

    private void build() {
        baritone.getBuilderProcess().build("test", new FillSchematic(1, 1, 1, Blocks.AIR.defaultBlockState()), new Vec3i(0, 64, 0));
    }

    private void inControl(IBaritoneProcess process) {
        assertSame(process, manager.mostRecentInControl().orElse(null));
    }

    // the first job is told to do something once more, after the second one was
    private void isDoneAfterAPause(Runnable first, IBaritoneProcess process, Runnable second) {
        first.run();
        say("pause");
        manager.preTick();
        second.run();
        manager.preTick();
        first.run();
        manager.preTick();
        assertSame("the last order is lost", process, firstBehindThePause());
        say("cancel");
    }

    // the one that gets control after it. it isn't ticked here, most of them would want a world
    private IBaritoneProcess firstBehindThePause() {
        return ((List<?>) TestBaritone.get(PathingControlManager.class, manager, "active")).stream()
                .map(IBaritoneProcess.class::cast)
                .filter(process -> !process.isTemporary())
                .findFirst().orElse(null);
    }

    @Test
    public void theLastOrderDuringAPauseCounts() {
        isDoneAfterAPause(this::walk, baritone.getCustomGoalProcess(), this::farm);
        isDoneAfterAPause(this::farm, baritone.getFarmProcess(), this::walk);
        isDoneAfterAPause(this::explore, baritone.getExploreProcess(), this::build);
        isDoneAfterAPause(this::build, baritone.getBuilderProcess(), this::explore);
    }

    @Test
    public void itIsWhatHappensAfterResume() {
        walk();
        manager.preTick();
        inControl(baritone.getCustomGoalProcess());
        say("pause");
        manager.preTick();
        farm();
        manager.preTick();
        walk();
        manager.preTick();
        say("resume");
        manager.preTick();
        inControl(baritone.getCustomGoalProcess());
        assertFalse("told to do something else", baritone.getFarmProcess().isActive());
        assertEquals(GOAL, baritone.getCustomGoalProcess().getGoal());
    }

    @Test
    public void ofTwoOrdersInTheSameTickTheLastCounts() {
        // which of them comes first in the set of processes is chance
        isLastInTheSameTick(this::walk, this::farm, baritone.getFarmProcess());
        isLastInTheSameTick(this::farm, this::walk, baritone.getCustomGoalProcess());
        isLastInTheSameTick(this::explore, this::walk, baritone.getCustomGoalProcess());
        isLastInTheSameTick(this::walk, this::explore, baritone.getExploreProcess());
    }

    private void isLastInTheSameTick(Runnable first, Runnable second, IBaritoneProcess last) {
        say("pause");
        manager.preTick();
        first.run();
        second.run();
        manager.preTick();
        assertSame("the last order is lost", last, firstBehindThePause());
        say("cancel");
    }
}
