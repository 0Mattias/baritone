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
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.function.Supplier;

public class BlockPlaceHelper {
    // base ticks between places caused by tick logic
    private static final int BASE_PLACE_DELAY = 1;

    private final IPlayerContext ctx;
    private int rightClickTimer;

    BlockPlaceHelper(IPlayerContext playerContext) {
        this.ctx = playerContext;
    }

    public void tick(boolean rightClickRequested) {
        if (rightClickTimer > 0) {
            rightClickTimer--;
            return;
        }
        HitResult mouseOver = ctx.objectMouseOver();
        if (!rightClickRequested || ctx.player().isHandsBusy() || mouseOver == null || mouseOver.getType() != HitResult.Type.BLOCK) {
            return;
        }
        rightClickTimer = Baritone.settings().rightClickSpeed.value - BASE_PLACE_DELAY;
        for (InteractionHand hand : InteractionHand.values()) {
            // not == SUCCESS: a success that changes what is in the hand, like emptying a bucket, is a Success of its own.
            // taking that for a failure went on to use the off hand too, and a torch there replaced the water right away
            InteractionResult onBlock = whereWeAim(() -> ctx.playerController().processRightClickBlock(ctx.player(), ctx.world(), hand, (BlockHitResult) mouseOver));
            if (onBlock instanceof InteractionResult.Success) {
                ctx.player().swing(hand);
                return;
            }
            if (onBlock instanceof InteractionResult.Fail) {
                return; // the block can't go there now, somebody's in the way. the game doesn't try the off hand then either
            }
            if (!ctx.player().getItemInHand(hand).isEmpty()
                    && whereWeAim(() -> ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand)) instanceof InteractionResult.Success) {
                return;
            }
        }
    }

    /**
     * Uses an item where we aim. The game takes the rotation of the player itself for that, which with freeLook or a
     * quick mouse isn't what the server was last told and what the click was decided with. A bucket goes somewhere else
     * then, and a furnace looks turned the wrong way until the server's answer is there
     */
    private InteractionResult whereWeAim(Supplier<InteractionResult> click) {
        Rotation aim = ctx.playerRotations();
        float yaw = ctx.player().getYRot();
        float pitch = ctx.player().getXRot();
        ctx.player().setYRot(aim.getYaw());
        ctx.player().setXRot(aim.getPitch());
        try {
            return click.get();
        } finally {
            ctx.player().setYRot(yaw);
            ctx.player().setXRot(pitch);
        }
    }
}
