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
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.goals.GoalYLevel;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.SettingsUtil;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.process.swarm.SwarmBox;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Walks a bot of a swarm to where it's told to be, see {@link SwarmProcess}. Unlike {@link CustomGoalProcess} it tells
 * whether it got there. Or takes away one block that it reaches from where it stands.
 */
public final class SwarmWalkProcess extends BaritoneProcessHelper {

    public enum State {
        /**
         * Not told to go anywhere
         */
        NONE,
        GOING,
        ARRIVED,
        NO_WAY,
        /**
         * Something else took over, like a command of the player
         */
        PUSHED_ASIDE
    }

    private static final int MAX_TICKS_TAKING = 100; // cobblestone by hand takes longer, and isn't worth it

    private State state = State.NONE;
    private Goal goal;
    private BlockPos takes;
    private int ticksTaking;

    public SwarmWalkProcess(final Baritone baritone) {
        super(baritone);
    }

    void walk(final Goal goal) {
        this.takes = null;
        this.goal = goal;
        this.state = State.GOING;
    }

    /**
     * From right here, without a step
     */
    void take(final BlockPos pos) {
        this.goal = null;
        this.takes = pos;
        this.ticksTaking = 0;
        this.state = State.GOING;
    }

    void drop() {
        this.goal = null;
        this.takes = null;
        this.state = State.NONE;
    }

    public State state() {
        return this.state;
    }

    @Override
    public boolean isActive() {
        return this.state == State.GOING;
    }

    @Override
    public PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        if (this.takes != null) {
            return this.takesIt(isSafeToCancel);
        }
        final Goal goal = this.goal;
        if (goal.isInGoal(ctx.playerFeet()) && goal.isInGoal(baritone.getPathingBehavior().pathStart())) {
            this.drop();
            this.state = State.ARRIVED;
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (calcFailed) {
            this.drop();
            this.state = State.NO_WAY;
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        return new PathingCommand(goal, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH);
    }

    private PathingCommand takesIt(final boolean isSafeToCancel) {
        final BlockPos pos = this.takes;
        final BlockState there = ctx.world().getBlockState(pos);
        // on its way off one it came to stand on another, took that out, and fell from the top of a castle
        final Rotation look = there.isAir() || SwarmGround.needsItUnderFoot(ctx, pos) ? null : RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance()).orElse(null);
        if (look == null || ++this.ticksTaking > MAX_TICKS_TAKING) {
            baritone.getInputOverrideHandler().clearAllKeys();
            this.drop();
            this.state = there.isAir() ? State.ARRIVED : State.NO_WAY;
        } else if (isSafeToCancel) {
            MovementHelper.switchToBestToolFor(ctx, there);
            baritone.getLookBehavior().updateTarget(look, true);
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, ctx.isLookingAt(pos));
        }
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    @Override
    public void onLostControl() {
        if (this.isActive()) {
            this.drop();
            this.state = State.PUSHED_ASIDE;
        }
    }

    @Override
    public String displayName0() {
        return this.takes != null ? "Swarm - taking away " + this.takes : "Swarm - walking to " + this.goal;
    }

    /**
     * Out of a box, on whichever side it gets out first
     */
    static final class Outside implements Goal {

        private final SwarmBox box;
        private final int y;
        private final int high;

        Outside(final SwarmBox box, final int y, final int high) {
            this.box = box;
            this.y = y;
            this.high = high;
        }

        /**
         * To the nearest side, or 0 if it's out already
         */
        static int stepsOut(final SwarmBox box, final int x, final int z) {
            return Math.max(0, 1 + Math.min(Math.min(x - box.minX, box.maxX - x), Math.min(z - box.minZ, box.maxZ - z)));
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            return stepsOut(this.box, x, z) == 0 && Math.abs(y - this.y) <= this.high;
        }

        @Override
        public double heuristic(final int x, final int y, final int z) {
            final double flat = GoalXZ.calculate(stepsOut(this.box, x, z), 0);
            return Math.abs(y - this.y) <= this.high ? flat : flat + GoalYLevel.calculate(this.y, y);
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Outside && ((Outside) o).box.toString().equals(this.box.toString()) && ((Outside) o).y == this.y && ((Outside) o).high == this.high;
        }

        @Override
        public int hashCode() {
            return (this.box.toString().hashCode() * 31 + this.y) * 31 + this.high;
        }

        @Override
        public String toString() {
            return "out of " + SettingsUtil.maybeCensor(this.box.minX) + " " + SettingsUtil.maybeCensor(this.box.minZ) + " to " + SettingsUtil.maybeCensor(this.box.maxX) + " " + SettingsUtil.maybeCensor(this.box.maxZ);
        }
    }

    /**
     * About there. The planner knows no ground, so how high that is goes only for as much as a hill
     */
    static final class About implements Goal {

        private final int x;
        private final int y;
        private final int z;
        private final int near;
        private final int high;

        About(final int x, final int y, final int z, final int near, final int high) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.near = near;
            this.high = high;
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            final int dx = x - this.x;
            final int dz = z - this.z;
            return dx * dx + dz * dz <= this.near * this.near && Math.abs(y - this.y) <= this.high;
        }

        @Override
        public double heuristic(final int x, final int y, final int z) {
            final double flat = GoalXZ.calculate(x - this.x, z - this.z);
            return Math.abs(y - this.y) <= this.high ? flat : flat + GoalYLevel.calculate(this.y, y);
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof About && ((About) o).x == this.x && ((About) o).y == this.y && ((About) o).z == this.z && ((About) o).near == this.near && ((About) o).high == this.high;
        }

        @Override
        public int hashCode() {
            return ((this.x * 31 + this.y) * 31 + this.z) * 31 + this.near * 7 + this.high;
        }

        @Override
        public String toString() {
            return "about " + SettingsUtil.maybeCensor(this.x) + " " + SettingsUtil.maybeCensor(this.y) + " " + SettingsUtil.maybeCensor(this.z);
        }
    }
}
