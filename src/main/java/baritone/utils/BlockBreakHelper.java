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

import baritone.api.BaritoneAPI;
import baritone.api.utils.IPlayerContext;
import baritone.utils.accessor.IPlayerControllerMP;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * @author Brady
 * @since 8/25/2018
 */
public final class BlockBreakHelper {
    // base ticks between block breaks caused by tick logic
    private static final int BASE_BREAK_DELAY = 1;

    private final IPlayerContext ctx;
    private boolean wasHitting;
    private int breakDelayTimer = 0;

    private static final int TICKS_TO_TURN = 10; // to the next block
    private BlockPos digging; // what we've been at without a break
    private int ticksDigging;
    private double dug; // how much of it, 1 is all
    private int ticksSinceBroken = TICKS_TO_TURN;

    BlockBreakHelper(IPlayerContext ctx) {
        this.ctx = ctx;
    }

    public void stopBreakingBlock() {
        // The player controller will never be null, but the player can be
        if (ctx.player() != null && wasHitting) {
            // tick leaves this false between ticks, and then there's nothing to stop: the crack would stay for everybody to see
            ctx.playerController().setHittingBlock(true);
            ctx.playerController().resetBlockRemoving();
            wasHitting = false;
        }
        digging = null;
        ticksSinceBroken = TICKS_TO_TURN;
    }

    /**
     * Whether what we break is on its way, however slowly. Not when it should have been broken long ago, or when we turn
     * from one block to another and never get through any
     */
    public boolean isGettingThrough() {
        return ticksSinceBroken < TICKS_TO_TURN || digging != null && ticksDigging >= 5 && dug < 1.5;
    }

    private void dig(BlockPos pos) {
        if (!pos.equals(digging)) {
            digging = pos;
            ticksDigging = 0;
            dug = 0;
        }
        ticksDigging++;
        double perTick = ctx.world().getBlockState(pos).getDestroyProgress(ctx.player(), ctx.world(), pos);
        dug += perTick > 0 ? perTick : 2; // that one never breaks
    }

    public void tick(boolean isLeftClick) {
        ticksSinceBroken = Math.min(ticksSinceBroken + 1, TICKS_TO_TURN);
        if (breakDelayTimer > 0) {
            breakDelayTimer--;
            return;
        }
        HitResult trace = ctx.objectMouseOver();
        boolean isBlockTrace = trace != null && trace.getType() == HitResult.Type.BLOCK;

        if (isLeftClick && isBlockTrace) {
            ctx.playerController().setHittingBlock(wasHitting);
            if (ctx.playerController().hasBrokenBlock()) {
                ctx.playerController().syncHeldItem();
                ctx.playerController().clickBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection());
                ctx.player().swing(InteractionHand.MAIN_HAND);
            } else {
                dig(((BlockHitResult) trace).getBlockPos());
                if (ctx.playerController().onPlayerDamageBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection())) {
                    ctx.player().swing(InteractionHand.MAIN_HAND);
                }
                if (ctx.playerController().hasBrokenBlock()) { // block broken this tick
                    // break delay timer only applies for multi-tick block breaks like vanilla
                    breakDelayTimer = BaritoneAPI.getSettings().blockBreakSpeed.value - BASE_BREAK_DELAY;
                    // must reset controller's destroy delay to prevent the client from delaying itself unnecessarily
                    ((IPlayerControllerMP) ctx.minecraft().gameMode).setDestroyDelay(0);
                }
            }
            // if true, we're breaking a block. if false, we broke the block this tick
            wasHitting = !ctx.playerController().hasBrokenBlock();
            if (!wasHitting) {
                digging = null;
                ticksSinceBroken = 0;
            }
            // this value will be reset by the MC client handling mouse keys
            // since we're not spoofing the click keybind to the client, the client will stop the break if isDestroyingBlock is true
            // we store and restore this value on the next tick to determine if we're breaking a block
            ctx.playerController().setHittingBlock(false);
        } else {
            wasHitting = false;
            digging = null;
        }
    }
}
