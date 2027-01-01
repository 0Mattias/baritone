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

package baritone.pathing.movement.movements;

import baritone.api.IBaritone;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.MutableMoveResult;
import com.google.common.collect.ImmutableSet;
import java.util.Set;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public class MovementDownward extends Movement {

    private int numTicks = 0;

    public MovementDownward(IBaritone baritone, BetterBlockPos start, BetterBlockPos end) {
        super(baritone, start, end, new BetterBlockPos[]{start.below()});
    }

    @Override
    public void reset() {
        super.reset();
        numTicks = 0;
    }

    @Override
    public double calculateCost(CalculationContext context) {
        MutableMoveResult result = new MutableMoveResult();
        cost(context, src.x, src.y, src.z, result);
        return result.y == dest.y ? result.cost : COST_INF;
    }

    @Override
    protected Set<BetterBlockPos> calculateValidPositions() {
        ImmutableSet.Builder<BetterBlockPos> valid = ImmutableSet.builder();
        for (int y = src.y; y >= dest.y; y--) {
            valid.add(new BetterBlockPos(src.x, y, src.z));
        }
        return valid.build();
    }

    public static void cost(CalculationContext context, int x, int y, int z, MutableMoveResult res) {
        res.x = x;
        res.y = y - 1;
        res.z = z;
        res.cost = cost(context, x, y, z);
        if (res.cost >= COST_INF && context.allowDownward) {
            dropOffLadder(context, x, y, z, res);
            if (res.cost >= COST_INF) {
                dropThrough(context, x, y, z, res);
            }
        }
    }

    /**
     * Out of the block below us with nothing right under it, for the last ones of many that were climbed on
     */
    private static void dropThrough(CalculationContext context, int x, int y, int z, MutableMoveResult res) {
        BlockState down = context.get(x, y - 1, z);
        if (!context.dropsThrough(x, y - 1, z, down)) {
            return;
        }
        for (int fall = 2; fall <= context.maxFallHeightNoWater && y - fall > context.minY; fall++) {
            if (!MovementHelper.canWalkThrough(context, x, y - fall, z)) {
                return;
            }
            BlockState onto = context.get(x, y - fall - 1, z);
            if (MovementHelper.canWalkOn(context, x, y - fall - 1, z, onto)) {
                if (!MovementHelper.isBetterNotSteppedOn(onto.getBlock()) && !MovementHelper.isBottomSlab(onto) && onto.getBlock() != Blocks.FARMLAND) {
                    res.y = y - fall;
                    res.cost = FALL_N_BLOCKS_COST[fall] + MovementHelper.getMiningDurationTicks(context, x, y - 1, z, down, false);
                }
                return;
            }
        }
    }

    /**
     * Where a ladder or a vine ends above the floor. It holds us until our feet are below it, so only the rest is a fall
     */
    private static void dropOffLadder(CalculationContext context, int x, int y, int z, MutableMoveResult res) {
        int end = y;
        double cost = 0;
        if (MovementHelper.isClimbable(context.getBlock(x, y - 1, z))) {
            end--;
            cost = LADDER_DOWN_ONE_COST;
        } else if (!MovementHelper.isClimbable(context.getBlock(x, y, z))) {
            return;
        }
        for (int fall = 0; fall <= context.maxFallHeightNoWater && end - fall > context.minY; fall++) {
            BlockState onto = context.get(x, end - fall - 1, z);
            if (MovementHelper.isBetterNotSteppedOn(onto.getBlock()) || MovementHelper.isBottomSlab(onto)) {
                return;
            }
            if (MovementHelper.canWalkOn(context, x, end - fall - 1, z, onto)) {
                if (fall > 0) {
                    res.y = end - fall;
                    res.cost = cost + FALL_N_BLOCKS_COST[fall] + (onto.getBlock() == Blocks.FARMLAND ? MovementDescend.TRAMPLE_COST : 0);
                }
                return;
            }
            if (!MovementHelper.canWalkThrough(context, x, end - fall - 1, z, onto)) {
                return;
            }
        }
    }

    public static double cost(CalculationContext context, int x, int y, int z) {
        if (!context.allowDownward) {
            return COST_INF;
        }
        if (!MovementHelper.canWalkOn(context, x, y - 2, z)) {
            return COST_INF;
        }
        BlockState down = context.get(x, y - 1, z);
        Block downBlock = down.getBlock();
        if (downBlock == Blocks.LADDER || downBlock == Blocks.VINE || downBlock == Blocks.SCAFFOLDING) {
            return LADDER_DOWN_ONE_COST;
        } else if (!context.digsDown(x, y - 1, z, down)) {
            return COST_INF;
        } else {
            // we're standing on it, while it might be block falling, it'll be air by the time we get here in the movement
            return FALL_N_BLOCKS_COST[1] + MovementHelper.getMiningDurationTicks(context, x, y - 1, z, down, false);
        }
    }

    @Override
    public MovementState updateState(MovementState state) {
        super.updateState(state);
        if (state.getStatus() != MovementStatus.RUNNING) {
            return state;
        }

        boolean drops = dest.y < src.y - 1;
        if (ctx.playerFeet().equals(dest) && (!drops || ctx.player().onGround() || MovementHelper.isLiquid(ctx, dest) || MovementHelper.isClimbable(BlockStateInterface.getBlock(ctx, dest)))) {
            return state.setStatus(MovementStatus.SUCCESS);
        } else if (!playerInValidPosition()) {
            return state.setStatus(MovementStatus.UNREACHABLE);
        }
        double diffX = ctx.player().position().x - (dest.getX() + 0.5);
        double diffZ = ctx.player().position().z - (dest.getZ() + 0.5);
        double ab = Math.sqrt(diffX * diffX + diffZ * diffZ);

        // as long as we're partly over the block next to it, sneaking would keep us there
        state.setInput(Input.SNEAK, ab < 0.2 && BlockStateInterface.getBlock(ctx, dest) == Blocks.SCAFFOLDING);

        // walking against the ladder would take us up again
        if ((numTicks++ < 10 || drops && !ctx.player().onGround()) && ab < 0.2) {
            return state;
        }
        MovementHelper.moveTowards(ctx, state, positionsToBreak[0]);
        return state;
    }
}
