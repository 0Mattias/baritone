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
        for (BetterBlockPos pos : new BetterBlockPos[]{start, start.above()}) {
            for (AABB box : ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos).toAabbs()) {
                boxes.add(box.move(pos.x, pos.y, pos.z));
            }
        }
        if (boxes.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Moves> blocked = EnumSet.noneOf(Moves.class);
        int sides = 0;
        for (Moves move : Moves.values()) {
            int x = Integer.signum(move.xOffset);
            int z = Integer.signum(move.zOffset);
            // a step up goes over what's no higher than that
            if ((x != 0 || z != 0) && isBlockedTowards(ctx, boxes, start, x, z, move.yOffset > 0 ? 1.01D : 0.6D)) {
                blocked.add(move);
                if (move == Moves.TRAVERSE_NORTH || move == Moves.TRAVERSE_SOUTH || move == Moves.TRAVERSE_EAST || move == Moves.TRAVERSE_WEST) {
                    sides++;
                }
            }
        }
        return sides == 4 ? Collections.emptySet() : blocked; // scaffolding, for one, lets us out of its middle
    }

    /**
     * Whether one of these, higher than that, is between us and the middle of the next one
     */
    private static boolean isBlockedTowards(IPlayerContext ctx, List<AABB> boxes, BetterBlockPos start, int x, int z, double height) {
        AABB player = ctx.player().getBoundingBox();
        double feet = ctx.player().onGround() ? player.minY : start.y;
        AABB way = new AABB(player.minX, feet, player.minZ, player.maxX, feet + player.getYsize(), player.maxZ)
                .expandTowards(x == 0 ? 0 : start.x + x + 0.5D - ctx.player().position().x, 0, z == 0 ? 0 : start.z + z + 0.5D - ctx.player().position().z)
                .deflate(0.01D);
        for (AABB box : boxes) {
            if (box.maxY > feet + height && box.intersects(way)) {
                return true;
            }
        }
        return false;
    }
}
