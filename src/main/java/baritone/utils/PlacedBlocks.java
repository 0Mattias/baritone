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

/**
 * The client shows a block that it places right away. A server that doesn't allow it takes it back with its answer, and
 * whoever has walked onto the block by then falls. So over a drop that hurts we only step on it once the server has agreed.
 * <p>
 * That takes a ping, so not for each block: where one was accepted, the ones next to it are too. But not in the next chunk,
 * where somebody else's land can begin: towns and factions own whole chunks. Only after one was taken back do we wait for
 * each of them for a while, or when the answers come so quickly that it takes hardly any time.
 * <p>
 * All of this happens on the game's thread
 */
public final class PlacedBlocks {

    /**
     * Ticks after which we go on without an answer
     */
    static final int LONGEST_WAIT = 20;

    /**
     * How many blocks the server has to accept after one it took back, until we trust it again
     */
    static final int BLOCKS_IN_DOUBT = 32;

    /**
     * When an answer was there with no more than that many ticks between, so within about 100 ms, we wait for each one over
     * a drop that hurts. That makes a bridge take a tenth longer. At twice that it would be a third
     */
    static final int QUICK_ANSWER = 1;

    private final IPlayerContext ctx;

    private BetterBlockPos wanted; // where a movement is about to place one

    private BetterBlockPos placed; // the last one that was there right after our click
    private int click; // the number that the game gave that click. they start over in every world
    private boolean answered;
    private int ticksWaited;

    private BetterBlockPos accepted; // the last one that was still there after the server's answer
    private int inDoubt;

    private int ticksSinceClick;
    private int ticksToAnswer = Integer.MAX_VALUE; // for the last one

    public PlacedBlocks(IPlayerContext ctx) {
        this.ctx = ctx;
    }

    public void onTick() {
        ticksSinceClick++;
    }

    /**
     * To be called by a movement while the block that it wants to step on isn't there yet
     */
    public void aboutToPlace(BetterBlockPos pos) {
        wanted = pos;
    }

    /**
     * We've clicked on a block, and the client has already done what it thinks will come of it
     */
    public void onClick(int sequence) {
        if (wanted != null && MovementHelper.canWalkOn(ctx, wanted)) {
            placed = wanted;
            click = sequence;
            answered = false;
            ticksWaited = 0;
            ticksSinceClick = 0;
            wanted = null;
        }
    }

    /**
     * The server has dealt with all clicks up to this one, and the world shows what became of them
     */
    public void onAnswer(int sequence) {
        if (placed == null || answered || sequence < click || ctx.player() == null) {
            return;
        }
        answered = true;
        ticksToAnswer = ticksSinceClick;
        if (MovementHelper.canWalkOn(ctx, placed)) {
            accepted = placed;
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
        return !answered && pos.equals(placed) && ticksWaited < LONGEST_WAIT && isDoubtful(pos);
    }

    /**
     * @param pos Where we're about to place a block
     * @return Whether we'll have to wait there until the server has answered
     */
    public boolean isDoubtful(BetterBlockPos pos) {
        return inDoubt > 0 || (!isLike(accepted, pos) || ticksToAnswer <= QUICK_ANSWER) && hurtsToFallPast(ctx, pos);
    }

    private static boolean isLike(BetterBlockPos accepted, BetterBlockPos pos) {
        return accepted != null && accepted.distSqr(pos) <= 9 && accepted.x >> 4 == pos.x >> 4 && accepted.z >> 4 == pos.z >> 4;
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
     * Whether we'd get hurt if we were on top of this block and it wasn't there
     */
    static boolean hurtsToFallPast(IPlayerContext ctx, BetterBlockPos pos) {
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
