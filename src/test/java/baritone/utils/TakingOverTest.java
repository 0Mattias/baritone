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
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.path.PathExecutor;
import baritone.process.FollowProcess;
import baritone.process.GetToBlockProcess;
import baritone.process.MineProcess;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Giving Baritone something else to do: it has to do that, at once, and not go on with what it was told before.
 */
public class TakingOverTest {

    private int intervalBefore;
    private Baritone baritone;
    private PathingBehavior pathing;
    private PathingControlManager manager;
    private LocalPlayer player; // nobody, unless the test says so

    // looking for a block needs a player, and there is none. the world only knows which dimension it is
    private static final class Looking extends RuntimeException {}

    private static final class Process implements IBaritoneProcess {

        private final boolean temporary;
        private PathingCommand command;
        private boolean active;

        private Process(boolean temporary) {
            this.temporary = temporary;
        }

        private void asks(Goal goal, PathingCommandType type) {
            // nothing here gets as far as using the context
            command = new PathingCommandContext(goal, type, null);
            active = true;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            return command;
        }

        @Override
        public boolean isTemporary() {
            return temporary;
        }

        @Override
        public double priority() {
            return temporary ? 0 : -1;
        }

        @Override
        public void onLostControl() {
            if (!temporary) { // like #pause
                active = false;
            }
        }

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    @Before
    public void setUp() {
        Settings settings = TestSettings.get();
        intervalBefore = settings.mineGoalUpdateInterval.value;
        settings.mineGoalUpdateInterval.value = 0;
        settings.mineScanDroppedItems.value = false; // nothing lies around
        settings.considerPotionEffects.value = false; // the player is never made, so there's no telling
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, world, "dimension", Level.OVERWORLD);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "world":
                    return world;
                case "playerFeet":
                    return new BetterBlockPos(0, 64, 0);
                case "playerController":
                    return TestBaritone.controller(GameType.SURVIVAL);
                case "player":
                    if (player == null) {
                        throw new Looking();
                    }
                    return player;
                case "getSelectedBlock":
                    return Optional.empty();
                default:
                    throw new Looking();
            }
        });
        baritone = TestBaritone.with(ctx);
        pathing = baritone.getPathingBehavior();
        manager = baritone.getPathingControlManager();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
        TestBaritone.set(PathingBehavior.class, pathing, "safeToCancel", true);
        // as long as there is one, no other search is started
        TestBaritone.set(PathingBehavior.class, pathing, "inProgress", new AStarPathFinder(new BetterBlockPos(50, 64, 0), 50, 64, 0, new GoalXZ(1000, 0), null, null));
        TestBaritone.set(BaritoneProcessHelper.class, baritone.getGetToBlockProcess(), "ctx", ctx);
        TestBaritone.set(BaritoneProcessHelper.class, baritone.getMineProcess(), "ctx", ctx);
    }

    @After
    public void restore() {
        TestSettings.get().mineGoalUpdateInterval.value = intervalBefore;
        TestSettings.get().mineScanDroppedItems.reset();
        TestSettings.get().considerPotionEffects.reset();
    }

    private Process process(boolean temporary) {
        Process process = new Process(temporary);
        manager.registerProcess(process);
        return process;
    }

    // the first segment of a long way, so it doesn't end in the goal
    private PathExecutor pathTo(Goal goal) {
        PathExecutor path = new PathExecutor(pathing, new IPath() {
            @Override
            public List<IMovement> movements() {
                return Collections.emptyList();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return Collections.singletonList(new BetterBlockPos(50, 64, 0));
            }

            @Override
            public Goal getGoal() {
                return goal;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        });
        TestBaritone.set(PathingBehavior.class, pathing, "current", path);
        return path;
    }

    private PathExecutor walk(Process process) {
        Goal goal = new GoalXZ(1000, 0);
        process.asks(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        PathExecutor path = pathTo(goal);
        manager.preTick();
        assertSame(path, pathing.getCurrent());
        return path;
    }

    private void inControl(IBaritoneProcess process) {
        assertSame(process, manager.mostRecentInControl().orElse(null));
    }

    @Test
    public void thePathFromBeforeAPauseIsNotWalkedToItsEnd() {
        walk(process(false));
        Process pause = process(true);
        pause.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        inControl(pause);
        Process next = process(false);
        next.asks(new GoalXZ(-1000, 0), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.preTick();
        pause.active = false;
        manager.preTick();
        inControl(next);
        assertNull("walks on where the last process wanted to go", pathing.getCurrent());
    }

    @Test
    public void aPauseAloneKeepsThePath() {
        Process walking = process(false);
        PathExecutor path = walk(walking);
        Process pause = process(true);
        pause.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        manager.preTick();
        pause.active = false;
        manager.preTick();
        inControl(walking);
        assertSame(path, pathing.getCurrent());
    }

    @Test
    public void aProcessThatStartsWithAPauseGetsItsOwnPath() {
        walk(process(false));
        // like #farm, until it knows what there is
        Process next = process(false);
        next.asks(null, PathingCommandType.REQUEST_PAUSE);
        manager.preTick();
        next.asks(new GoalXZ(-1000, 0), PathingCommandType.SET_GOAL_AND_PATH);
        manager.preTick();
        inControl(next);
        assertNull("walks on where the last process wanted to go", pathing.getCurrent());
    }

    private void lookFor(Runnable command) {
        try {
            command.run();
        } catch (Looking expected) {}
    }

    private GetToBlockProcess goingTo(Block block) {
        GetToBlockProcess process = baritone.getGetToBlockProcess();
        lookFor(() -> process.getToBlock(new BlockOptionalMeta(block)));
        TestBaritone.set(GetToBlockProcess.class, process, "knownLocations", new ArrayList<>(Collections.singletonList(new BlockPos(20, 64, 0))));
        manager.preTick();
        inControl(process);
        return process;
    }

    @Test
    public void goingToAnotherBlockTurnsAround() {
        goingTo(Blocks.CRAFTING_TABLE);
        PathExecutor path = pathTo(new GoalXZ(1000, 0));
        goingTo(Blocks.CRAFTING_TABLE);
        assertSame("it's the same block, so there's no need to", path, pathing.getCurrent());
        goingTo(Blocks.FURNACE);
        assertNull("walks on to the last block", pathing.getCurrent());
    }

    @Test
    public void theLastBlockBeingOutOfReachSaysNothingAboutThisOne() {
        goingTo(Blocks.CRAFTING_TABLE);
        TestBaritone.set(PathingBehavior.class, pathing, "calcFailedLastTick", true);
        GetToBlockProcess process = goingTo(Blocks.FURNACE);
        assertTrue(((Collection<?>) TestBaritone.get(GetToBlockProcess.class, process, "blacklist")).isEmpty());
    }

    @Test
    public void miningSomethingElseTurnsAround() {
        MineProcess process = baritone.getMineProcess();
        // whether the game lets it break anything depends on the mode, and on what there is in the inventory
        player = TestBaritone.allocate(LocalPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        player.getInventory().setItem(0, TestBaritone.toolFor(net.minecraft.world.item.Items.IRON_PICKAXE, Blocks.IRON_ORE, Blocks.DIAMOND_ORE));
        // it explores, and how deep depends on how deep the world is
        Level world = ((IPlayerContext) TestBaritone.get(BaritoneProcessHelper.class, process, "ctx")).world();
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", net.minecraft.data.registries.VanillaRegistries.createLookup()
                .lookupOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE).getOrThrow(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD));
        lookFor(() -> process.mine(0, new BlockOptionalMetaLookup(Blocks.IRON_ORE)));
        manager.preTick();
        inControl(process);
        PathExecutor path = pathTo(new GoalXZ(1000, 0));
        lookFor(() -> process.mine(0, new BlockOptionalMetaLookup(Blocks.IRON_ORE)));
        manager.preTick();
        assertSame("it's the same ore, so there's no need to", path, pathing.getCurrent());
        lookFor(() -> process.mine(0, new BlockOptionalMetaLookup(Blocks.DIAMOND_ORE)));
        manager.preTick();
        inControl(process);
        assertNull("walks on to the last ore", pathing.getCurrent());
    }

    @Test
    public void followingEndsWithTheNextJobEvenWhenNobodyIsInSight() {
        FollowProcess follow = baritone.getFollowProcess();
        TestBaritone.set(BaritoneProcessHelper.class, follow, "ctx", TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("entitiesStream")) {
                return Collections.emptyList().stream();
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        follow.follow(entity -> true);
        manager.preTick();
        assertNotNull("waits for someone to follow", follow.currentFilter());

        Process job = process(false);
        walk(job);
        assertNull("would end the job as soon as there is someone", follow.currentFilter());

        // but when it's told to follow after that, it's meant to
        follow.follow(entity -> true);
        manager.preTick();
        inControl(job);
        assertNotNull(follow.currentFilter());
    }

    @Test
    public void whatWasToldLastIsDoneAlsoRightAfterAnotherCommand() {
        Goal goal = new GoalXZ(1000, 0);
        Process first = process(false);
        Process second = process(false);
        first.asks(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.preTick();
        second.asks(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.preTick();
        inControl(second);
        assertFalse(first.active);
        manager.orderGiven(first); // as all of ours do
        first.asks(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        manager.preTick();
        inControl(first);
        assertFalse(second.active);
    }
}
