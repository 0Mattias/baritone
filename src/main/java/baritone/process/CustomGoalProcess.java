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
import baritone.api.pathing.goals.Goal;
import baritone.api.process.ICustomGoalProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AbstractNodeCostSearch;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

import java.util.Objects;

/**
 * As set by ExampleBaritoneControl or something idk
 *
 * @author leijurv
 */
public final class CustomGoalProcess extends BaritoneProcessHelper implements ICustomGoalProcess {

    /**
     * How long a new goal waits before it cancels the path that the search for the last one came up with. Other mods
     * send a goal many times a second, and if each of them did that at once we would only ever search and never walk
     */
    private static final int TICKS_BEFORE_REVALIDATING = 20;

    /**
     * The current goal
     */
    private Goal goal;

    /**
     * The most recent goal. Not invalidated upon {@link #onLostControl()}
     */
    private Goal mostRecentGoal;

    /**
     * The current process state.
     *
     * @see State
     */
    private State state;

    /**
     * The search for another goal that was running when we were given this one, for as long as its path may be around
     */
    private AbstractNodeCostSearch oldSearch;

    private int ticksWithOldSearch;
    private AbstractNodeCostSearch lastSearch;
    private int ticksOfLastSearch;

    /**
     * The command to get rid of the path to the last goal, until we know that it was carried out
     */
    private PathingCommand revalidation;

    private final Death death;

    private static final int TIMES_UNTIL_REPEATED = 3;
    private Goal orderedGoal; // the last one we were told to walk to, also after it has ended
    private long orderedMS;
    private int timesOrdered; // in a row, with less than a second in between

    public CustomGoalProcess(Baritone baritone) {
        super(baritone);
        this.death = new Death(baritone);
    }

    @Override
    public void setGoal(Goal goal) {
        this.goal = goal;
        this.mostRecentGoal = goal;
        if (baritone.getElytraProcess().isActive()) {
            try {
                baritone.getElytraProcess().pathTo(goal);
            } catch (IllegalArgumentException e) {
                logDirect("Failed to update elytra goal because: " + e.getMessage(), ChatFormatting.RED);
                if (this.state == State.NONE) {
                    return; // it goes on to the last one. active, we would end it while it waits on the ground
                }
            }
        }
        if (this.state == State.NONE) {
            this.state = State.GOAL_SET;
        }
        if (this.state == State.EXECUTING) {
            this.state = State.PATH_REQUESTED;
        }
    }

    @Override
    public void path() {
        if (isRepeated()) {
            baritone.getPathingControlManager().orderRepeated(this);
        } else {
            baritone.getPathingControlManager().orderGiven(this);
        }
        if (baritone.getElytraProcess().isActive() && !Baritone.settings().elytraAutoJump.value
                && (ctx.player().isInWater() || ctx.player().onGround() && !ctx.player().isFallFlying())) {
            // it only waits for the player to jump off or to stop it, and would keep us from walking until then
            baritone.getElytraProcess().onLostControl();
        }
        this.death.forget();
        this.state = State.PATH_REQUESTED;
    }

    /**
     * Whether this goal is sent to us many times a second, as other mods do. Nobody types that fast
     */
    private boolean isRepeated() {
        long now = System.currentTimeMillis();
        this.timesOrdered = Objects.equals(this.goal, this.orderedGoal) && now - this.orderedMS < 1000 ? this.timesOrdered + 1 : 1;
        this.orderedGoal = this.goal;
        this.orderedMS = now;
        return this.timesOrdered > TIMES_UNTIL_REPEATED;
    }

    @Override
    public Goal getGoal() {
        return this.goal;
    }

    @Override
    public Goal mostRecentGoal() {
        return this.mostRecentGoal;
    }

    @Override
    public boolean isActive() {
        return this.state != State.NONE;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        AbstractNodeCostSearch running = baritone.getPathingBehavior().getInProgress().orElse(null);
        if (running != null) {
            this.ticksOfLastSearch = running == this.lastSearch ? this.ticksOfLastSearch + 1 : 0;
        }
        this.lastSearch = running; // not kept once it's done, it's big
        if (this.state != State.GOAL_SET && this.death.tookUsToAnotherDimension()) {
            logDirect("I died on the way and woke up in another dimension, so I stopped. Say path to go on here");
            onLostControl();
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        switch (this.state) {
            case GOAL_SET:
                return new PathingCommand(this.goal, PathingCommandType.CANCEL_AND_SET_GOAL);
            case PATH_REQUESTED:
                this.oldSearch = baritone.getPathingBehavior().getInProgress().filter(search -> !search.getGoal().equals(this.goal)).orElse(null);
                this.ticksWithOldSearch = 0;
                this.revalidation = new PathingCommand(this.goal, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH);
                this.state = State.EXECUTING;
                return this.revalidation;
            case EXECUTING:
                if (calcFailed && this.oldSearch == null) {
                    onLostControl();
                    return new PathingCommand(this.goal, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (this.goal == null || (this.goal.isInGoal(ctx.playerFeet()) && this.goal.isInGoal(baritone.getPathingBehavior().pathStart())
                        && !baritone.getPathingBehavior().isInTheAir())) { // falling past it isn't being there
                    final boolean arrived = this.goal != null; // or it was cleared
                    onLostControl(); // we're there xd
                    if (arrived && Baritone.settings().disconnectOnArrival.value) {
                        if (ctx.world() instanceof ClientLevel clientLevel) {
                            clientLevel.disconnect(Component.literal("[Baritone] Arrived at goal!"));
                        }
                    }
                    if (Baritone.settings().notificationOnPathComplete.value) {
                        logNotification("Pathing complete", false);
                    }
                    return new PathingCommand(this.goal, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (this.shouldRevalidate(isSafeToCancel)) {
                    this.revalidation = new PathingCommand(this.goal, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH);
                    return this.revalidation;
                }
                return new PathingCommand(this.goal, PathingCommandType.SET_GOAL_AND_PATH);
            default:
                throw new IllegalStateException("Unexpected state " + this.state);
        }
    }

    /**
     * FORCE_REVALIDATE_GOAL_AND_PATH once, when we get the goal, does nothing if there is no path yet because the
     * search is still running, or if it isn't safe to cancel the path in that tick
     */
    private boolean shouldRevalidate(boolean isSafeToCancel) {
        if (this.revalidation != null && isSafeToCancel && baritone.getPathingControlManager().mostRecentCommand().orElse(null) == this.revalidation) {
            this.revalidation = null; // it was safe after the last tick as well, so whatever had to go is gone
        }
        if (this.oldSearch != null) {
            PathingBehavior pathing = baritone.getPathingBehavior();
            this.ticksWithOldSearch++;
            if (pathing.getInProgress().orElse(null) != this.oldSearch) {
                if (pathing.getCurrent() == null) {
                    this.oldSearch = null; // it didn't find a path
                } else if (this.ticksWithOldSearch >= Math.max(TICKS_BEFORE_REVALIDATING, this.ticksOfLastSearch)) {
                    this.oldSearch = null;
                    return true;
                }
            }
        }
        return this.revalidation != null;
    }

    @Override
    public void onLostControl() {
        this.state = State.NONE;
        this.goal = null;
        this.oldSearch = null;
        this.lastSearch = null;
        this.revalidation = null;
    }

    @Override
    public String displayName0() {
        return "Custom Goal " + this.goal;
    }

    protected enum State {
        NONE,
        GOAL_SET,
        PATH_REQUESTED,
        EXECUTING
    }
}
