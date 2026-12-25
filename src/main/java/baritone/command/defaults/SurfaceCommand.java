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

package baritone.command.defaults;

import baritone.api.IBaritone;
import baritone.api.command.Command;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.exception.CommandException;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BlockStateInterface;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

public class SurfaceCommand extends Command {

    protected SurfaceCommand(IBaritone baritone) {
        super(baritone, "surface", "top");
    }

    @Override
    public void execute(String label, IArgConsumer args) throws CommandException {
        final BetterBlockPos playerPos = ctx.playerFeet();
        final int surfaceLevel = ctx.world().getSeaLevel();
        final int maxY = ctx.world().getMaxY();

        if (!ctx.world().dimensionType().hasCeiling()) {
            // near a window, a door or the mouth of a cave there is daylight, and nothing to get out of
            final boolean daylight = playerPos.getY() >= surfaceLevel && ctx.world().getBrightness(LightLayer.SKY, playerPos.above()) >= 8;
            final Goal goal = daylight ? null : surfaceAbove(new BlockStateInterface(ctx), playerPos, maxY);
            if (goal != null) {
                logDirect(String.format("Going to: %s", goal.toString()));
                baritone.getCustomGoalProcess().setGoalAndPath(goal);
            } else {
                // swimming in the sea counts, the bottom of a ravine doesn't
                logDirect(playerPos.getY() >= surfaceLevel - 1 ? "Already at surface" : "No higher location found");
            }
            return;
        }

        // Ensure this command will not run if you are above the surface level and the block above you is air
        // As this would imply that your are already on the open surface
        if (playerPos.getY() > surfaceLevel && ctx.world().getBlockState(playerPos.above()).getBlock() instanceof AirBlock) {
            logDirect("Already at surface");
            return;
        }

        final int startingYPos = Math.max(playerPos.getY(), surfaceLevel);

        for (int currentIteratedY = startingYPos; currentIteratedY <= maxY; currentIteratedY++) {
            final BetterBlockPos newPos = new BetterBlockPos(playerPos.getX(), currentIteratedY, playerPos.getZ());

            if (!(ctx.world().getBlockState(newPos).getBlock() instanceof AirBlock) && newPos.getY() > playerPos.getY()) {
                Goal goal = new GoalBlock(newPos.above());
                logDirect(String.format("Going to: %s", goal.toString()));
                baritone.getCustomGoalProcess().setGoalAndPath(goal);
                return;
            }
        }
        logDirect("No higher location found");
    }

    /**
     * Where the sky begins above the player, or null if it already does right over their head. There can be rock,
     * caves and houses in between, so this looks from the top down.
     */
    static Goal surfaceAbove(BlockStateInterface bsi, BetterBlockPos feet, int maxY) {
        for (int y = maxY; y > feet.y; y--) {
            BlockState state = bsi.get0(feet.x, y, feet.z);
            if (state.getBlock() instanceof LeavesBlock) {
                continue; // under a tree is outside too
            }
            if (!MovementHelper.canWalkThrough(bsi, feet.x, y, feet.z, state)) {
                return new GoalBlock(feet.x, y + 1, feet.z);
            }
            if (MovementHelper.isWater(state)) {
                return new GoalBlock(feet.x, y, feet.z); // swimming in the top layer, there's no standing above it
            }
        }
        return null;
    }

    @Override
    public Stream<String> tabComplete(String label, IArgConsumer args) {
        return Stream.empty();
    }

    @Override
    public String getShortDesc() {
        return "Used to get out of caves, mines, ...";
    }

    @Override
    public List<String> getLongDesc() {
        return Arrays.asList(
                "The surface/top command tells Baritone to head towards the closest surface-like area.",
                "",
                "This can be the surface or the highest available air space, depending on circumstances.",
                "",
                "Usage:",
                "> surface - Used to get out of caves, mines, ...",
                "> top - Used to get out of caves, mines, ..."
        );
    }
}
