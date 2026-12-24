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
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.process.swarm.SwarmTask;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/**
 * What the skills of a bot in a swarm have in common, see {@link SwarmProcess}: one thing to do at a time, and a word on how
 * that went. None of them does anything unless the planner has asked for it.
 */
abstract class SwarmSkillProcess extends BaritoneProcessHelper {

    public enum State {
        /**
         * Not told to do anything
         */
        NONE,
        GOING,
        DONE,
        /**
         * It can't get there
         */
        NO_WAY,
        /**
         * It doesn't have what it needs
         */
        OUT,
        /**
         * No room for what comes of it
         */
        FULL,
        /**
         * It did what it was told, and nothing came of it
         */
        NOTHING,
        /**
         * Something else took over, like a command of the player
         */
        PUSHED_ASIDE
    }

    protected static final PathingCommand STAY = new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);

    protected SwarmTask task;
    private State state = State.NONE;
    private boolean noWay;

    protected SwarmSkillProcess(final Baritone baritone) {
        super(baritone);
    }

    final void begin(final SwarmTask task) {
        this.drop();
        this.task = task;
        this.state = State.GOING;
        this.start();
    }

    /**
     * Forgets everything about the last task
     */
    protected abstract void start();

    /**
     * One tick of it, when nobody else has the controls
     */
    protected abstract PathingCommand work(boolean isSafeToCancel);

    /**
     * Lets go of everything as far as that's possible at once
     */
    protected abstract void stop();

    final void drop() {
        if (this.state == State.GOING) {
            this.stop();
        }
        this.state = State.NONE;
        this.noWay = false;
    }

    /**
     * Puts away what is left of the last task, once a tick also when nothing goes on any more
     *
     * @return whether nothing is
     */
    boolean isTidy() {
        return true;
    }

    /**
     * It's in another world, and whatever it left open or lying about isn't there
     */
    void left() {
        this.drop();
    }

    final State state() {
        return this.state;
    }

    final boolean pollNoWay() {
        final boolean noWay = this.noWay;
        this.noWay = false;
        return noWay;
    }

    /**
     * When there's no way to where it wanted to go
     *
     * @return whether it knows of somewhere else
     */
    boolean triesOtherwise() {
        return false;
    }

    /**
     * Whether something has come of it lately, although it may only stand there
     */
    boolean isGettingOn() {
        return false;
    }

    /**
     * How many are still to be made, or -1 if there is nothing to count
     */
    int remaining() {
        return -1;
    }

    @Override
    public final boolean isActive() {
        return this.state == State.GOING;
    }

    @Override
    public final PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        this.noWay |= calcFailed && !this.triesOtherwise();
        return this.work(isSafeToCancel);
    }

    protected final PathingCommand end(final State state) {
        this.stop();
        this.state = state;
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    protected static PathingCommand walk(final Goal goal) {
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * Takes something in its hand
     *
     * @return {@code false} if it doesn't carry any
     */
    protected final boolean take(final Predicate<ItemStack> what) {
        return baritone.getInventoryBehavior().throwaway(true, what);
    }

    /**
     * The hand that has it, or {@code null} while it's still on its way to the hotbar
     */
    protected final InteractionHand handWith(final Predicate<ItemStack> what) {
        return what.test(ctx.player().getMainHandItem()) ? InteractionHand.MAIN_HAND : what.test(ctx.player().getOffhandItem()) ? InteractionHand.OFF_HAND : null;
    }

    protected final int carries(final Predicate<ItemStack> what) {
        int count = what.test(ctx.player().getOffhandItem()) ? ctx.player().getOffhandItem().getCount() : 0;
        for (final ItemStack stack : ctx.player().getInventory().getNonEquipmentItems()) {
            count += what.test(stack) ? stack.getCount() : 0;
        }
        return count;
    }

    /**
     * Does something while looking somewhere. The server goes by where the player looks in that very moment
     */
    protected final void looking(final Rotation look, final Runnable what) {
        final float yaw = ctx.player().getYRot();
        final float pitch = ctx.player().getXRot();
        if (look != null) {
            final Rotation aim = baritone.getLookBehavior().getAimProcessor().peekRotation(look);
            ctx.player().setYRot(aim.getYaw());
            ctx.player().setXRot(aim.getPitch());
        }
        try {
            what.run();
        } finally {
            ctx.player().setYRot(yaw);
            ctx.player().setXRot(pitch);
        }
    }

    @Override
    public final void onLostControl() {
        if (this.isActive()) {
            this.drop();
            this.state = State.PUSHED_ASIDE;
        }
    }

    @Override
    public final String displayName0() {
        return "Swarm - " + (this.task == null ? "nothing" : this.task.kind.name().toLowerCase(java.util.Locale.ROOT));
    }
}
