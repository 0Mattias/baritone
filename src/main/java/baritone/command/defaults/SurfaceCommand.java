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

    private static final int RADIUS = 48;
    // a block of height takes about as long as this many on the level
    private static final int CLIMB = 3;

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
            final Goal goal = daylight ? null : closestSurface(new BlockStateInterface(ctx), playerPos, surfaceLevel, maxY);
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
     * The closest place under the open sky, or null if we're in one. Out of a cave that's mostly straight up. Under a
     * platform, in a barn or below a branch it's beside that, and not on top.
     */
    static Goal closestSurface(BlockStateInterface bsi, BetterBlockPos feet, int seaLevel, int maxY) {
        final GoalBlock above = surfaceAbove(bsi, feet, maxY);
        if (above == null) {
            return null;
        }
        // the bottom of a ravine is under the sky too, but nobody wants to go there
        final int lowest = Math.min(above.y, seaLevel - 1);
        final int climb = CLIMB * Math.max(0, lowest - feet.y); // that much it takes anywhere
        GoalBlock closest = above;
        double least = canStandAt(bsi, above) ? CLIMB * (above.y - feet.y) : Double.MAX_VALUE; // the best there is, if it's lava
        for (int ring = 1; ring <= RADIUS && climb + ring < least; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz += Math.abs(dx) == ring ? 1 : 2 * ring) {
                    final double distance = Math.sqrt(dx * dx + dz * dz);
                    if (climb + distance >= least || !bsi.worldBorder.entirelyContains(feet.x + dx, feet.z + dz)) {
                        continue;
                    }
                    final GoalBlock goal = surfaceAbove(bsi, new BetterBlockPos(feet.x + dx, lowest - 2, feet.z + dz), maxY);
                    if (goal == null || goal.y < lowest) {
                        continue;
                    }
                    final double cost = distance + CLIMB * Math.abs(goal.y - feet.y);
                    if (cost < least && canStandAt(bsi, goal)) {
                        closest = goal;
                        least = cost;
                    }
                }
            }
        }
        return closest;
    }

    private static boolean canStandAt(BlockStateInterface bsi, GoalBlock goal) {
        return MovementHelper.isWater(bsi.get0(goal.x, goal.y, goal.z)) || MovementHelper.canWalkOn(bsi, goal.x, goal.y - 1, goal.z);
    }

    /**
     * Where the sky begins above those feet, or null if it already does right over their head. There can be rock,
     * caves and houses in between, so this looks from the top down.
     */
    static GoalBlock surfaceAbove(BlockStateInterface bsi, BetterBlockPos feet, int maxY) {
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
