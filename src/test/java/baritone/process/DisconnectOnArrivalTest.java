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

package baritone.process;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.path.PathExecutor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * With disconnectOnArrival on, only arriving logs off. Having no goal any more isn't arriving.
 */
public class DisconnectOnArrivalTest {

    private static final BetterBlockPos FEET = new BetterBlockPos(0, 64, 0);
    private static final Goal HERE = new GoalXZ(0, 0);
    private static final Goal FAR = new GoalXZ(1000, 0);

    // the world is only asked for to disconnect from it
    private static final class Disconnected extends RuntimeException {}

    private boolean disconnectOnArrival;
    private Baritone baritone;

    @Before
    public void setUp() {
        disconnectOnArrival = TestSettings.get().disconnectOnArrival.value;
        TestSettings.get().disconnectOnArrival.value = true;
        LocalPlayer player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.set(Entity.class, player, "onGround", true);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "playerFeet":
                    return FEET;
                case "player":
                    return player;
                case "world":
                    throw new Disconnected();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
    }

    @After
    public void restore() {
        TestSettings.get().disconnectOnArrival.value = disconnectOnArrival;
    }

    /**
     * A path of which the last movement has just ended
     */
    private static final class WalkedPath implements IPath {

        @Override
        public List<IMovement> movements() {
            return Collections.emptyList();
        }

        @Override
        public List<BetterBlockPos> positions() {
            return Collections.singletonList(FEET);
        }

        @Override
        public Goal getGoal() {
            return HERE;
        }

        @Override
        public int getNumNodesConsidered() {
            return 0;
        }
    }

    private boolean disconnectsAtTheEndOfThePath(Goal goal) throws Exception {
        return disconnectsAtTheEndOfThePath(goal, null);
    }

    private boolean disconnectsAtTheEndOfThePath(Goal goal, IBaritoneProcess from) throws Exception {
        PathingBehavior pathing = baritone.getPathingBehavior();
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, new WalkedPath()));
        pathing.secretInternalSetGoal(goal);
        TestBaritone.set(PathingBehavior.class, pathing, "goalFrom", from);
        Method tickPath = PathingBehavior.class.getDeclaredMethod("tickPath");
        tickPath.setAccessible(true);
        try {
            tickPath.invoke(pathing);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Disconnected) {
                return true;
            }
            throw e;
        }
        assertFalse("the path is over", pathing.hasPath());
        return false;
    }

    @Test
    public void stoppingDuringTheLastMovementIsNotArriving() throws Exception {
        // #stop can't cancel a fall, but there is no goal from then on
        assertFalse(disconnectsAtTheEndOfThePath(null));
        assertTrue(disconnectsAtTheEndOfThePath(HERE));
    }

    @Test
    public void theNextOreIsNotWhereWeWantToArrive() throws Exception {
        assertFalse("logs off in the middle of #mine", disconnectsAtTheEndOfThePath(HERE, baritone.getMineProcess()));
        assertFalse(disconnectsAtTheEndOfThePath(HERE, baritone.getBuilderProcess()));
        assertFalse(disconnectsAtTheEndOfThePath(HERE, baritone.getFarmProcess()));
        assertFalse(disconnectsAtTheEndOfThePath(HERE, baritone.getExploreProcess()));
        assertFalse("before the flight", disconnectsAtTheEndOfThePath(HERE, baritone.getElytraProcess()));
        for (IBaritoneProcess swarm : Arrays.asList(baritone.getSwarmWalkProcess(), baritone.getSwarmChestProcess(), baritone.getSwarmFishProcess(),
                baritone.getSwarmBenchProcess(), baritone.getSwarmUseProcess(), baritone.getSwarmHitProcess())) {
            assertFalse("logs off in the middle of what a swarm does", disconnectsAtTheEndOfThePath(HERE, swarm));
        }
        assertTrue(disconnectsAtTheEndOfThePath(HERE, baritone.getCustomGoalProcess()));
        assertTrue(disconnectsAtTheEndOfThePath(HERE, baritone.getGetToBlockProcess()));
    }

    private boolean disconnects(CustomGoalProcess process) {
        try {
            process.onTick(false, true);
            return false;
        } catch (Disconnected e) {
            return true;
        }
    }

    @Test
    public void clearingTheGoalIsNotArriving() {
        CustomGoalProcess process = new CustomGoalProcess(baritone);
        process.setGoalAndPath(FAR);
        assertFalse(disconnects(process));
        assertFalse(disconnects(process));
        process.setGoal(null);
        assertFalse(disconnects(process));
        assertFalse("#goal clear", disconnects(process));
        assertFalse(process.isActive());
    }
}
