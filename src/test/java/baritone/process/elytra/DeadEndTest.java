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

import baritone.process.elytra.DeadEnd.Verdict;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.*;

public class DeadEndTest {

    private static final Vec3 HERE = new Vec3(130, 85, 870);
    private final DeadEnd deadEnd = new DeadEnd();

    private static Vec3 circlePos(int tick) {
        return HERE.add(6 * Math.cos(tick * 0.2), Math.sin(tick * 0.05), 6 * Math.sin(tick * 0.2));
    }

    private Verdict circle(int ticks, boolean lava) {
        Verdict verdict = Verdict.CIRCLE;
        for (int i = 0; i < ticks; i++) {
            verdict = this.deadEnd.tick(true, true, circlePos(i), () -> lava);
        }
        return verdict;
    }

    @Test
    public void comesDownAfterHalfAMinute() {
        assertEquals(Verdict.CIRCLE, circle(DeadEnd.GIVE_UP_TICKS - 1, false));
        assertEquals(Verdict.GLIDE_DOWN, circle(1, false));
        assertEquals("stays decided on the way down", Verdict.GLIDE_DOWN, circle(500, true));
    }

    @Test
    public void aWayOnStartsItOver() {
        circle(DeadEnd.GIVE_UP_TICKS - 1, false);
        // a landing spot was found, or the path goes on
        assertEquals(Verdict.CIRCLE, this.deadEnd.tick(false, true, HERE, () -> false));
        assertEquals(Verdict.CIRCLE, circle(DeadEnd.GIVE_UP_TICKS - 1, false));
        assertEquals(Verdict.GLIDE_DOWN, circle(1, false));
        assertEquals("also on the way down", Verdict.CIRCLE, this.deadEnd.tick(false, true, HERE, () -> false));
    }

    @Test
    public void gettingAwayStartsItOver() {
        // slower than any flight, with the end of a short path always near
        for (int i = 0; i < 5000; i++) {
            assertEquals(Verdict.CIRCLE, this.deadEnd.tick(true, true, HERE.add(i * 0.1, 0, 0), () -> false));
        }
    }

    @Test
    public void touchingTheGroundDoesNotStartItOver() {
        circle(DeadEnd.GIVE_UP_TICKS - 1, false);
        assertEquals(Verdict.CIRCLE, this.deadEnd.tick(true, false, HERE, () -> false));
        assertEquals(Verdict.GLIDE_DOWN, circle(1, false));
    }

    @Test
    public void keepsCirclingAboveLavaUntilItIsPastIt() {
        assertEquals(Verdict.NOT_DRY_BELOW, circle(DeadEnd.GIVE_UP_TICKS, true));
        assertEquals(Verdict.NOT_DRY_BELOW, circle(DeadEnd.LAVA_CHECK_INTERVAL - 1, false));
        assertEquals(Verdict.GLIDE_DOWN, circle(1, false));
    }

    @Test
    public void looksForLavaWhereAGlideCouldComeDown() {
        final BlockPos from = new BlockPos(100, 80, -100);
        // a floor at y 60 with a wall next to us
        assertFalse(DeadEnd.lavaBelow(from, 0, pos -> pos.getY() > 60 && pos.getX() < 103, pos -> false));
        // one block of lava in that floor, as far to the side as we look
        final BlockPos pool = new BlockPos(100 - DeadEnd.LAVA_CHECK_RADIUS, 60, -100);
        assertTrue(DeadEnd.lavaBelow(from, 0, pos -> pos.getY() > 60, pool::equals));
        assertFalse("too far to the side", DeadEnd.lavaBelow(from.east(), 0, pos -> pos.getY() > 60, pool::equals));
        assertFalse("under the floor", DeadEnd.lavaBelow(from, 0, pos -> pos.getY() > 60, pos -> pos.getY() < 60));
        assertTrue("nothing below at all", DeadEnd.lavaBelow(from, 0, pos -> true, pos -> false));
    }
}
