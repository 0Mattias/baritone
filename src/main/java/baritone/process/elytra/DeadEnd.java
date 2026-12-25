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

package baritone.process.elytra;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Circling in one place with no way on and no safe landing spot. A flight that gets out of such a place
 * does so within seconds, so after half a minute there is no way, and circling on only uses up the fireworks. Then the
 * flight comes down where it is, unless there is lava or water below.
 */
public final class DeadEnd {

    static final int GIVE_UP_TICKS = 600;
    // the path is looked for again and again and changes each time, so what counts is whether the player gets away
    static final double AWAY_DISTANCE = 48;
    static final int LAVA_CHECK_INTERVAL = 100;
    // a glide without fireworks drifts, so what's a few blocks to the side counts as below as well
    static final int LAVA_CHECK_RADIUS = 8;

    public enum Verdict {
        /** Keep circling, there may still be a way on */
        CIRCLE,
        /** There is no way on, and it's safe to come down here */
        GLIDE_DOWN,
        /** There is no way on, and there is lava or water below */
        NOT_DRY_BELOW
    }

    private Vec3 start;
    private int ticksInAir;
    private Verdict verdict = Verdict.CIRCLE;

    /**
     * @param canGoOn   Whether the path ahead is loaded, and no landing spot is known that the player is on the way to
     * @param flying    Whether the player is flying. Touching the ground for a moment is not a way out
     * @param pos       Where the player is
     * @param lavaBelow Only asked now and then, once it matters
     */
    public Verdict tick(boolean canGoOn, boolean flying, Vec3 pos, BooleanSupplier lavaBelow) {
        if (!canGoOn || this.start == null || this.start.distanceToSqr(pos) > AWAY_DISTANCE * AWAY_DISTANCE) {
            this.reset();
            this.start = pos;
        }
        if (!canGoOn) {
            return this.verdict;
        }
        if (!flying || this.verdict == Verdict.GLIDE_DOWN) {
            return this.verdict;
        }
        final int over = ++this.ticksInAir - GIVE_UP_TICKS;
        if (over >= 0 && over % LAVA_CHECK_INTERVAL == 0) {
            this.verdict = lavaBelow.getAsBoolean() ? Verdict.NOT_DRY_BELOW : Verdict.GLIDE_DOWN;
        }
        return this.verdict;
    }

    public void reset() {
        this.start = null;
        this.ticksInAir = 0;
        this.verdict = Verdict.CIRCLE;
    }

    /** Whether a player coming down somewhere around here could end up in lava, or in the void */
    public static boolean lavaBelow(BlockPos from, int minY, Predicate<BlockPos> air, Predicate<BlockPos> lava) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = -LAVA_CHECK_RADIUS; x <= LAVA_CHECK_RADIUS; x++) {
            for (int z = -LAVA_CHECK_RADIUS; z <= LAVA_CHECK_RADIUS; z++) {
                pos.set(from.getX() + x, from.getY(), from.getZ() + z);
                while (pos.getY() >= minY && air.test(pos)) {
                    pos.setY(pos.getY() - 1);
                }
                if (pos.getY() < minY || lava.test(pos)) {
                    return true;
                }
            }
        }
        return false;
    }
}
