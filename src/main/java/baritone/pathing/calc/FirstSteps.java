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

package baritone.pathing.calc;

import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.Moves;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Close to a glass pane, an open trapdoor or a shelf we're in its block already, on one side of it. A search knows only
 * that we're in there, so it would lead us straight through to the other side
 */
public final class FirstSteps {

    private FirstSteps() {}

    /**
     * @param start Where the search begins
     * @return The steps from there that would run into the block we're in
     */
    public static Set<Moves> blocked(IPlayerContext ctx, BetterBlockPos start) {
        BetterBlockPos feet = ctx.playerFeet();
        if (start.x != feet.x || start.z != feet.z || Math.abs(start.y - feet.y) > 1 // it goes on from the end of a path
                || MovementHelper.canWalkThrough(ctx, start) && MovementHelper.canWalkThrough(ctx, start.above())) {
            return Collections.emptySet();
        }
        List<AABB> boxes = new ArrayList<>();
        addBoxes(ctx, start, boxes);
        addBoxes(ctx, start.above(), boxes);
        if (boxes.isEmpty()) {
            return Collections.emptySet();
        }
        List<AABB> ceiling = new ArrayList<>();
        for (int x = -1; x <= 1; x++) { // also where we lean out of, like under the top of a doorway, and where we come down again
            for (int z = -1; z <= 1; z++) {
                addBoxes(ctx, new BetterBlockPos(start.x + x, start.y + 2, start.z + z), ceiling);
            }
        }
        Set<Moves> blocked = EnumSet.noneOf(Moves.class);
        int sides = 0;
        for (Moves move : Moves.values()) {
            int x = Integer.signum(move.xOffset);
            int z = Integer.signum(move.zOffset);
            // a step up goes over what's no higher than that
            if ((x != 0 || z != 0) && isBlockedTowards(ctx, boxes, ceiling, start, x, z, move.yOffset > 0 ? 1.01D : 0.6D)) {
                blocked.add(move);
                if (move == Moves.TRAVERSE_NORTH || move == Moves.TRAVERSE_SOUTH || move == Moves.TRAVERSE_EAST || move == Moves.TRAVERSE_WEST) {
                    sides++;
                }
            }
        }
        if (sides < 4 && isBlockedToTheMiddle(ctx, boxes, ceiling, start)) {
            blocked.add(Moves.DOWNWARD); // the floor beside it would still hold us over the hole
            blocked.add(Moves.PILLAR); // and nothing can be placed where the pane is
        }
        return sides == 4 ? Collections.emptySet() : blocked; // scaffolding, for one, lets us out of its middle
    }

    private static void addBoxes(IPlayerContext ctx, BetterBlockPos pos, List<AABB> boxes) {
        for (AABB box : ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos).toAabbs()) {
            boxes.add(box.move(pos.x, pos.y, pos.z));
        }
    }

    /**
     * Whether one of these is higher than that, or we'd hit our head stepping up onto it
     */
    private static boolean isInTheWay(AABB way, List<AABB> boxes, List<AABB> ceiling, double height) {
        double up = boxes.stream().filter(box -> box.intersects(way)).mapToDouble(box -> box.maxY - way.minY).max().orElse(0);
        return up > height || up > 0 && ceiling.stream().anyMatch(box -> box.intersects(way.move(0, up, 0)));
    }

    private static boolean isBlockedToTheMiddle(IPlayerContext ctx, List<AABB> boxes, List<AABB> ceiling, BetterBlockPos start) {
        AABB way = ctx.player().getBoundingBox().expandTowards(start.x + 0.5D - ctx.player().position().x, 0, start.z + 0.5D - ctx.player().position().z).deflate(0.01D);
        return ctx.player().onGround() && isInTheWay(way, boxes, ceiling, 0.6D);
    }

    /**
     * Right against a pane most of us is over the block next to it. From there a search can go through the pane as well, by breaking it
     */
    public static BetterBlockPos beside(IPlayerContext ctx, BetterBlockPos start) {
        Set<Moves> blocked = blocked(ctx, start);
        if (!blocked.contains(Moves.DOWNWARD)) {
            return start;
        }
        for (Moves move : new Moves[]{Moves.TRAVERSE_NORTH, Moves.TRAVERSE_SOUTH, Moves.TRAVERSE_EAST, Moves.TRAVERSE_WEST}) {
            BetterBlockPos next = new BetterBlockPos(start.x + move.xOffset, start.y, start.z + move.zOffset);
            if (!blocked.contains(move) && ctx.player().getBoundingBox().deflate(0.05D).intersects(new AABB(next)) && MovementHelper.canWalkOn(ctx, next.below())
                    && MovementHelper.canWalkThrough(ctx, next) && MovementHelper.canWalkThrough(ctx, next.above())) {
                return next;
            }
        }
        return start;
    }

    /**
     * Whether that's a block next to a pane that we're right against, so that a path may begin there. Also once its floor is gone
     */
    public static boolean isBeside(IPlayerContext ctx, BetterBlockPos pos) {
        BetterBlockPos feet = ctx.playerFeet();
        return pos.y == feet.y && Math.abs(pos.x - feet.x) + Math.abs(pos.z - feet.z) == 1
                && ctx.player().getBoundingBox().deflate(0.05D).intersects(new AABB(pos)) && blocked(ctx, feet).contains(Moves.DOWNWARD);
    }

    /**
     * Whether one of these is between us and the middle of the next one
     */
    private static boolean isBlockedTowards(IPlayerContext ctx, List<AABB> boxes, List<AABB> ceiling, BetterBlockPos start, int x, int z, double height) {
        AABB player = ctx.player().getBoundingBox();
        double feet = ctx.player().onGround() ? player.minY : start.y;
        AABB way = new AABB(player.minX, feet, player.minZ, player.maxX, feet + player.getYsize(), player.maxZ)
                .expandTowards(x == 0 ? 0 : start.x + x + 0.5D - ctx.player().position().x, 0, z == 0 ? 0 : start.z + z + 0.5D - ctx.player().position().z)
                .deflate(0.01D);
        return isInTheWay(way, boxes, ceiling, height - 0.01D);
    }
}
