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
import baritone.api.event.events.TickEvent;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.pathing.calc.IPathingControlManager;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.input.Input;
import baritone.api.utils.interfaces.IGoalRenderPos;
import baritone.behavior.PathingBehavior;
import baritone.pathing.path.PathExecutor;
import baritone.pathing.path.SplicedPath;
import baritone.process.CustomGoalProcess;
import net.minecraft.core.BlockPos;

import java.util.*;

public class PathingControlManager implements IPathingControlManager {

    private final Baritone baritone;
    private final HashSet<IBaritoneProcess> processes; // unGh
    private final List<IBaritoneProcess> active;
    private final Set<IBaritoneProcess> ordered = new LinkedHashSet<>(); // told to do something since the last tick, the last one at the end
    private final Set<IBaritoneProcess> repeated = new HashSet<>(); // told the same thing since the last tick that they hear all the time
    private static final int TICKS_PUSHED_ASIDE = 20; // nobody asks for another thing and then for the first one again that fast
    private final Map<IBaritoneProcess, Integer> pushedAside = new HashMap<>(); // when they lost control to another one
    private int ticks;
    private final Set<IBaritoneProcess> deferring = new HashSet<>(); // active, but in their last tick they had nothing to do
    private IBaritoneProcess inControlLastTick;
    private IBaritoneProcess inControlThisTick;
    private IBaritoneProcess inCharge; // the last one in control that wasn't temporary. the path there is, is for that one
    private boolean startedOver; // or it's for something that this one doesn't want anymore
    private PathingCommand command;
    private boolean oldPathRemains; // it wasn't safe to cancel the path of the last process in control when that changed
    private IBaritoneProcess keysFrom; // the last one in control since the keys were released, it can have left some held down

    public PathingControlManager(Baritone baritone) {
        this.baritone = baritone;
        this.processes = new HashSet<>();
        this.active = new ArrayList<>();
        baritone.getGameEventHandler().registerEventListener(new AbstractGameEventListener() { // needs to be after all behavior ticks
            @Override
            public void onTick(TickEvent event) {
                if (event.getType() == TickEvent.Type.IN) {
                    postTick();
                }
            }
        });
    }

    @Override
    public void registerProcess(IBaritoneProcess process) {
        process.onLostControl(); // make sure it's reset
        processes.add(process);
    }

    public void cancelEverything() { // called by PathingBehavior on TickEvent Type OUT
        inControlLastTick = null;
        inControlThisTick = null;
        inCharge = null;
        command = null;
        active.clear();
        pushedAside.clear();
        synchronized (ordered) {
            ordered.clear();
            repeated.clear();
        }
        releaseKeys();
        for (IBaritoneProcess proc : processes) {
            proc.onLostControl();
            if (proc.isActive() && !proc.isTemporary()) { // it's okay only for a temporary thing (like combat pause) to maintain control even if you say to cancel
                throw new IllegalStateException(proc.displayName() + " stayed active after being cancelled");
            }
        }
    }

    @Override
    public Optional<IBaritoneProcess> mostRecentInControl() {
        return Optional.ofNullable(inControlThisTick);
    }

    @Override
    public Optional<PathingCommand> mostRecentCommand() {
        return Optional.ofNullable(command);
    }

    /**
     * Whether something that only ever pauses, like #pause, would get its turn if this process let it. For what works
     * during a pause of its own. Not those that are always active and only pause now and then, as long as they don't
     */
    public boolean isPausedBehind(IBaritoneProcess process) {
        for (IBaritoneProcess other : active) {
            if (other != process && other.isTemporary() && other.isActive() && !deferring.contains(other) && other.priority() < process.priority()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Called by a process that wants something else from now on: the path and the search from before are of no use to it
     */
    public void startOver(IBaritoneProcess process) {
        startedOver |= process == inCharge;
    }

    /**
     * Called by a process that was told to do something. What was told last is what counts, also when the process has been
     * active all along and only didn't get its turn, during a pause for example. Other mods call this from other threads
     */
    public void orderGiven(IBaritoneProcess process) {
        synchronized (ordered) {
            ordered.remove(process);
            ordered.add(process);
        }
    }

    /**
     * Called instead of {@link #orderGiven} for one that comes again and again. Other mods do that on every tick, and what
     * the player asks for in between would be over right away. So that waits until everything else is done
     */
    public void orderRepeated(IBaritoneProcess process) {
        synchronized (ordered) {
            repeated.add(process);
        }
    }

    public void preTick() {
        inControlLastTick = inControlThisTick;
        inControlThisTick = null;
        PathingBehavior p = baritone.getPathingBehavior();
        Set<Input> heldBefore = heldKeys();
        command = executeProcesses();
        if (command == null) {
            oldPathRemains = !p.cancelSegmentIfSafe();
            releaseKeys();
            p.secretInternalSetGoal(null);
            inCharge = null;
            startedOver = false;
            return;
        }
        if (inControlThisTick.isTemporary()) {
            if (command.commandType != PathingCommandType.REQUEST_PAUSE && inControlLastTick != null && !inControlLastTick.isTemporary()) {
                oldPathRemains = !p.cancelSegmentIfSafe();
            }
        } else if (inControlThisTick != inCharge || startedOver) {
            // control has changed from one real process to another. maybe with a pause in between, or the new one starts
            // with a pause, but the old one has lost control for good and nobody wants to go where it was going
            if (inCharge != null) {
                oldPathRemains = !p.cancelSegmentIfSafe();
                // get rid of the in progress stuff from the last process
            }
            if (inControlThisTick != baritone.getFollowProcess()) {
                // that one is inactive while nothing it follows is in sight, and would take over as soon as something is
                baritone.getFollowProcess().onLostControl();
            }
            inCharge = inControlThisTick;
            startedOver = false;
        }
        if (keysFrom == null || !inControlThisTick.isTemporary()) {
            if (keysFrom != inControlThisTick && command.goal != null) {
                releaseKeys(); // it only wants to walk, and it can be there already or not find a path
            }
            if (keysFrom != null || command.goal == null || !heldBefore.containsAll(heldKeys())) { // one that only walks presses none without a path
                keysFrom = inControlThisTick;
            }
        }
        switch (command.commandType) {
            case SET_GOAL_AND_PAUSE:
                if (hasPathToOtherGoal(command.goal)) {
                    p.cancelSegmentIfSafe();
                }
                p.secretInternalSetGoalAndPath(command);
            case REQUEST_PAUSE:
                p.requestPause();
                break;
            case CANCEL_AND_SET_GOAL:
                p.secretInternalSetGoal(command.goal);
                p.cancelSegmentIfSafe();
                break;
            case FORCE_REVALIDATE_GOAL_AND_PATH:
            case REVALIDATE_GOAL_AND_PATH:
                if (!p.isPathing() && !p.getInProgress().isPresent()) {
                    p.secretInternalSetGoalAndPath(command);
                }
                break;
            case SET_GOAL_AND_PATH:
                // now this i can do
                if (command.goal != null) {
                    p.secretInternalSetGoalAndPath(command);
                }
                break;
            default:
                throw new IllegalStateException("Unexpected command type " + command.commandType);
        }
    }

    private void postTick() {
        // if we did this in pretick, it would suck
        // we use the time between ticks as calculation time
        // therefore, we only cancel and recalculate after the tick for the current path has executed
        // "it would suck" means it would actually execute a path every other tick
        if (command == null) {
            return;
        }
        if (keysFrom != null && keysFrom == inControlThisTick && !keysFrom.isTemporary() && !keysFrom.isActive()) {
            releaseKeys(); // its last click is done. whoever waited for the end can press something before the next tick
        }
        PathingBehavior p = baritone.getPathingBehavior();
        if (oldPathRemains && command.goal != null && command.commandType != PathingCommandType.SET_GOAL_AND_PAUSE) {
            // the new process has somewhere to walk to, and that path isn't for it
            // elytra flight never gets here. it has no goal, or it pauses to look for a place to jump off
            p.softCancelIfSafe();
        }
        oldPathRemains &= p.getCurrent() != null;
        switch (command.commandType) {
            case FORCE_REVALIDATE_GOAL_AND_PATH:
                if (command.goal == null || forceRevalidate(command.goal) || revalidateGoal(command.goal)) {
                    // pwnage
                    p.softCancelIfSafe();
                }
                p.secretInternalSetGoalAndPath(command);
                break;
            case REVALIDATE_GOAL_AND_PATH:
                if (Baritone.settings().cancelOnGoalInvalidation.value && (command.goal == null || revalidateGoal(command.goal))) {
                    p.softCancelIfSafe();
                }
                p.secretInternalSetGoalAndPath(command);
                break;
            default:
        }
    }

    public boolean forceRevalidate(Goal newGoal) {
        PathExecutor current = baritone.getPathingBehavior().getCurrent();
        if (current != null) {
            if (newGoal.isInGoal(current.getPath().getDest())) {
                return false;
            }
            return !newGoal.equals(current.getPath().getGoal());
        }
        return false;
    }

    public boolean revalidateGoal(Goal newGoal) {
        PathExecutor current = baritone.getPathingBehavior().getCurrent();
        if (current != null) {
            Goal intended = current.getPath().getGoal();
            BlockPos end = current.getPath().getDest();
            if (intended.isInGoal(end) && !newGoal.isInGoal(end)) {
                // this path used to end in the goal
                // but the goal has changed, so there's no reason to continue...
                return !(current.getPath() instanceof SplicedPath && leadsTowards(newGoal, end));
            }
            if (intended instanceof GoalRunAway && !(newGoal instanceof GoalRunAway) && !newGoal.isInGoal(end)) {
                // this path was only exploring, and that never ends in the goal
                // but now we know where to go, and that may well be the other way
                return true;
            }
        }
        return false;
    }

    /**
     * Two joined paths mean that the goal is far away. Following someone who walks on from there, the way to where they
     * were is still the right one for the most part. Without it we'd stand still until the next search is done, over and
     * over. Not when they turn round, then it takes us away from them
     */
    private boolean leadsTowards(Goal goal, BlockPos end) {
        return goal.heuristic(end) < goal.heuristic(baritone.getPlayerContext().playerFeet()) / 2;
    }

    /**
     * Whether the path we're about to pause on goes to some other goal than the one that is asked for. That's the case
     * if it wasn't safe to cancel it when control changed, if control changed during a pause, or if the process started
     * over with a new goal. No path to this goal is looked for while there is one, so it would stay paused forever
     */
    private boolean hasPathToOtherGoal(Goal goal) {
        PathingBehavior p = baritone.getPathingBehavior();
        PathExecutor current = p.getCurrent();
        if (current == null || goal == null || goal != p.getGoal()) {
            return false; // wait until it's the same goal twice, a new one in every tick would never get a path
        }
        Goal other = current.getPath().getGoal();
        // the path to a goal that's far away can have the simplified goal
        return other != goal && !(goal instanceof IGoalRenderPos && other instanceof GoalXZ);
    }

    /**
     * A process can break and place blocks without a path, and nobody else lets go of its keys when it ends in the
     * middle of that. With a path they are the path's, and released together with it. What was pressed while no process
     * was in control isn't ours
     */
    private void releaseKeys() {
        if (keysFrom == null || baritone.getPathingBehavior().getCurrent() != null) {
            return;
        }
        keysFrom = null;
        baritone.getInputOverrideHandler().clearAllKeys();
        baritone.getInputOverrideHandler().getBlockBreakHelper().stopBreakingBlock();
    }

    private Set<Input> heldKeys() {
        Set<Input> held = EnumSet.noneOf(Input.class);
        for (Input input : Input.values()) {
            if (baritone.getInputOverrideHandler().isInputForcedDown(input)) {
                held.add(input);
            }
        }
        return held;
    }

    /**
     * Some processes of other mods go on by themselves when they lose control, and would end what the player has just asked
     * for. Ours don't, and say so when they are told to do something, see {@link #orderGiven}
     */
    private boolean startsItselfAgain(IBaritoneProcess process) {
        return !(process instanceof BaritoneProcessHelper) && pushedAside.containsKey(process);
    }

    public PathingCommand executeProcesses() {
        ticks++;
        pushedAside.values().removeIf(tick -> ticks - tick > TICKS_PUSHED_ASIDE);
        Set<IBaritoneProcess> waiting;
        synchronized (ordered) {
            waiting = repeated.isEmpty() ? Collections.emptySet() : new HashSet<>(repeated);
            repeated.clear();
        }
        for (IBaritoneProcess process : processes) {
            if (process.isActive()) {
                if (!active.contains(process) && (waiting.contains(process) || startsItselfAgain(process))) {
                    active.add(process);
                } else if (!active.contains(process)) {
                    // put a newly active process at the very front of the queue
                    active.add(0, process);
                }
            } else {
                active.remove(process);
                deferring.remove(process);
            }
        }
        synchronized (ordered) {
            for (IBaritoneProcess process : ordered) {
                if (active.remove(process)) {
                    active.add(0, process);
                }
            }
            ordered.clear();
        }
        // ties are broken by which was added to the beginning of the list first
        active.sort(Comparator.comparingDouble(IBaritoneProcess::priority).reversed());

        // each of them can cancel everything in its tick, and that empties the list
        List<IBaritoneProcess> queue = new ArrayList<>(active);
        for (int i = 0; i < queue.size(); i++) {
            IBaritoneProcess proc = queue.get(i);
            if (!active.contains(proc)) {
                continue;
            }

            // if it started over, that search was for what it wanted before
            boolean ownSearch = Objects.equals(proc, inControlLastTick) && !(startedOver && proc == inCharge);
            PathingCommand exec = proc.onTick(ownSearch && baritone.getPathingBehavior().calcFailedLastTick(), baritone.getPathingBehavior().isSafeToCancel());
            if (exec == null) {
                if (proc.isActive()) {
                    throw new IllegalStateException(proc.displayName() + " actively returned null PathingCommand");
                }
                // no need to call onLostControl; they are reporting inactive.
            } else if (exec.commandType == PathingCommandType.DEFER) {
                deferring.add(proc);
            } else {
                deferring.remove(proc);
                inControlThisTick = proc;
                if (!proc.isTemporary()) {
                    for (IBaritoneProcess lost : queue.subList(i + 1, queue.size())) {
                        lost.onLostControl();
                        if (lost.isTemporary()) {
                            continue; // a pause comes and goes, and is meant to come before what's being done
                        }
                        if (!(proc instanceof CustomGoalProcess && exec.commandType == PathingCommandType.CANCEL_AND_SET_GOAL)) { // #goal only marks a place
                            pushedAside.put(lost, ticks);
                        }
                        if (!lost.isActive()) {
                            active.remove(lost); // so that it's newly active if it's given something to do before the next tick
                        }
                    }
                }
                return exec;
            }
        }
        return null;
    }
}
