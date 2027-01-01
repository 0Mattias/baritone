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
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.DoubleSupplier;

/**
 * The client shows a block that it places right away. A server that doesn't allow it takes it back with its answer, and
 * whoever has walked onto the block by then falls. So over a drop that hurts we only step on it once the server has agreed.
 * <p>
 * For each of them, though that takes a ping: that one was accepted says nothing of the one next to it. Somebody's land or
 * the spawn protection can begin anywhere, and whoever finds that out on top of the first block of it is dead.
 * <p>
 * All of this happens on the game's thread
 */
public final class PlacedBlocks {

    /**
     * Ticks after which we go on without an answer
     */
    static final int LONGEST_WAIT = 20;

    /**
     * The same at the end of it all, when nothing else is waiting for us. A server can stand still for seconds
     */
    static final int LONGEST_WAIT_AT_THE_END = 200;

    /**
     * How many blocks the server has to accept after one it took back, until we trust it again
     */
    static final int BLOCKS_IN_DOUBT = 32;

    private final IPlayerContext ctx;

    private BetterBlockPos wanted; // where a movement is about to place one

    private BetterBlockPos placed; // the last one that was there right after our click
    private int click; // the number that the game gave that click. they start over in every world
    private boolean answered;
    private int ticksWaited;

    private int inDoubt;

    private int asked = -1; // the number of our last click, whatever it was for
    private int answeredUpTo = -1;
    private int ticksWithoutAnswer;

    private final DoubleSupplier ticksPerServerTick; // ours, that is

    public PlacedBlocks(IPlayerContext ctx) {
        this(ctx, () -> 1);
    }

    public PlacedBlocks(IPlayerContext ctx, DoubleSupplier ticksPerServerTick) {
        this.ctx = ctx;
        this.ticksPerServerTick = ticksPerServerTick;
    }

    /**
     * An answer takes as long as it takes, however fast our ticks go by meanwhile
     */
    private boolean hasWaitedLongEnough() {
        return ticksWaited >= LONGEST_WAIT * ticksPerServerTick.getAsDouble();
    }

    /**
     * To be called by a movement while the block that it wants to step on isn't there yet
     */
    public void aboutToPlace(BetterBlockPos pos) {
        wanted = pos;
    }

    /**
     * We've clicked on a block, and the client has already done what it thinks will come of it
     *
     * @return Where the one that a movement wanted is there now, or {@code null}
     */
    public BetterBlockPos onClick(int sequence) {
        if (wanted != null && MovementHelper.canWalkOn(ctx, wanted)) {
            placed = wanted;
            click = sequence;
            answered = false;
            ticksWaited = 0;
            wanted = null;
            return placed;
        }
        return null;
    }

    /**
     * The server is about to hear of a block that we've broken or placed
     */
    public void onAsking(int sequence) {
        if (sequence < asked) {
            answeredUpTo = -1; // another world
        }
        asked = sequence;
        ticksWithoutAnswer = 0;
    }

    /**
     * For whoever asks in every tick before it says that everything is done. What we've just broken may come back, when the
     * server finds that we were too quick
     */
    public boolean waitsForAnswer() {
        return asked > answeredUpTo && ++ticksWithoutAnswer <= LONGEST_WAIT_AT_THE_END * ticksPerServerTick.getAsDouble();
    }

    /**
     * The server has dealt with all clicks up to this one, and the world shows what became of them
     */
    public void onAnswer(int sequence) {
        answeredUpTo = Math.max(answeredUpTo, sequence);
        if (placed == null || answered || sequence < click || ctx.player() == null) {
            return;
        }
        answered = true;
        if (MovementHelper.canWalkOn(ctx, placed)) {
            inDoubt = Math.max(0, inDoubt - 1);
        } else {
            inDoubt = BLOCKS_IN_DOUBT;
        }
    }

    /**
     * @param pos A block that's there
     * @return Whether we've only just placed it, the server may still take it back, and falling down there would hurt. If it
     * has just taken one back, a step up on solid ground counts too: with that gone we can slip over the edge beside it
     */
    public boolean isUncertain(BetterBlockPos pos) {
        return !answered && pos.equals(placed) && !hasWaitedLongEnough() && isDoubtful(pos);
    }

    /**
     * @param pos Where we're about to place a block
     * @return Whether we'll have to wait there until the server has answered
     */
    public boolean isDoubtful(BetterBlockPos pos) {
        return inDoubt > 0 || hurtsToFallPast(ctx, pos);
    }

    /**
     * Like {@link #isUncertain}, for a movement that asks in every tick before it steps on it. If no answer comes, it
     * can go on at some point
     */
    public boolean mustWaitFor(BetterBlockPos pos) {
        if (!isUncertain(pos)) {
            return false;
        }
        ticksWaited++;
        return true;
    }

    /**
     * The same for a step that we're about to drop two onto. Without it we'd fall from up here, so only what is right
     * below it would do
     */
    public boolean mustWaitForStepBelow(BetterBlockPos pos) {
        if (answered || !pos.equals(placed) || hasWaitedLongEnough() || ctx.player().getAbilities().invulnerable
                || inDoubt == 0 && MovementHelper.canWalkOn(ctx, pos.below())) {
            return false;
        }
        ticksWaited++;
        return true;
    }

    /**
     * For a movement that asks in every tick before it leans out from the block below us, the top of a pillar mostly. We'd
     * only land on the one under it, but not when we're half over the edge
     */
    public boolean mustWaitOn(BetterBlockPos below, BetterBlockPos next) {
        if (answered || !below.equals(placed) || hasWaitedLongEnough() || !isDoubtful(next)) {
            return false;
        }
        ticksWaited++;
        return true;
    }

    /**
     * Whether we'd get hurt if we were on top of this block and it wasn't there
     */
    public static boolean hurtsToFallPast(IPlayerContext ctx, BetterBlockPos pos) {
        if (ctx.player().getAbilities().invulnerable) {
            return false; // creative
        }
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        for (int i = 1; i <= Baritone.settings().maxFallHeightNoWater.value; i++) {
            BlockState state = bsi.get0(pos.x, pos.y - i, pos.z);
            if (MovementHelper.isWater(state) || MovementHelper.canWalkOn(bsi, pos.x, pos.y - i, pos.z, state)) {
                return false;
            }
            if (!MovementHelper.canWalkThrough(bsi, pos.x, pos.y - i, pos.z, state)) {
                return true; // lava, a cactus, fire
            }
        }
        return true;
    }
}
