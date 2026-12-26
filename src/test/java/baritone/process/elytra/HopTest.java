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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HopTest {

    private static final Vec3 LEDGE = new Vec3(100, 70, 100);

    private static Hop.Action stand(Hop hop, Vec3 pos) {
        for (int i = 1; i < Hop.STANDING_TICKS; i++) {
            assertEquals(Hop.Action.NOTHING, hop.tick(true, true, true, false, pos, () -> false));
        }
        return hop.tick(true, true, true, false, pos, () -> false);
    }

    @Test
    public void jumpsAndOpensTheElytraOnTheWayDown() {
        final Hop hop = new Hop();
        assertEquals(Hop.Action.JUMP, stand(hop, LEDGE));
        assertEquals(true, hop.isFirst());
        assertEquals("the key has to be up in between", Hop.Action.WAIT, hop.tick(true, false, false, false, LEDGE, () -> false));
        assertEquals(Hop.Action.OPEN_ELYTRA, hop.tick(true, false, false, true, LEDGE, () -> false));
        hop.letGo();
        assertEquals(Hop.Action.NOTHING, hop.tick(true, false, false, true, LEDGE, () -> false));
    }

    @Test
    public void waitsWhileThePlayerMovesOrHasNowhereToGo() {
        final Hop hop = new Hop();
        for (int i = 0; i < 10 * Hop.STANDING_TICKS; i++) {
            assertEquals(Hop.Action.NOTHING, hop.tick(true, i % 30 != 0, true, false, LEDGE, () -> false));
            assertEquals(Hop.Action.NOTHING, new Hop().tick(false, true, true, false, LEDGE, () -> false));
        }
    }

    @Test
    public void givesUpWhereItDoesNotWork() {
        final Hop hop = new Hop();
        for (int i = 0; i < Hop.MAX_HOPS; i++) {
            assertEquals(Hop.Action.JUMP, stand(hop, LEDGE.add(i, 0, 0)));
            assertEquals(Hop.Action.NOTHING, hop.tick(true, true, true, false, LEDGE, () -> false));
        }
        assertEquals(Hop.Action.GIVE_UP, stand(hop, LEDGE));
        assertEquals("said once", Hop.Action.NOTHING, hop.tick(true, true, true, false, LEDGE, () -> false));
        assertEquals(Hop.Action.NOTHING, hop.tick(true, false, false, true, LEDGE, () -> false)); // on to another place
        assertEquals("another place, another try", Hop.Action.JUMP, stand(hop, LEDGE.add(60, 0, 0)));
        assertEquals(true, hop.isFirst());
    }

    @Test
    public void leavesSoonerWhereLavaIsClose() {
        final Hop hop = new Hop();
        for (int i = 1; i < Hop.MAX_HOPS; i++) {
            for (int t = 1; t < Hop.NEAR_LAVA_STANDING_TICKS; t++) {
                assertEquals(Hop.Action.NOTHING, hop.tick(true, true, true, false, LEDGE, () -> true));
            }
            assertEquals(Hop.Action.JUMP, hop.tick(true, true, true, false, LEDGE, () -> true));
            assertEquals(Hop.Action.NOTHING, hop.tick(true, true, true, false, LEDGE, () -> true));
        }
        for (int t = 1; t < Hop.STANDING_TICKS; t++) {
            assertEquals("the last try takes its time", Hop.Action.NOTHING, hop.tick(true, true, true, false, LEDGE, () -> true));
        }
        assertEquals(Hop.Action.JUMP, hop.tick(true, true, true, false, LEDGE, () -> true));
    }

    @Test
    public void healsFirst() {
        final Hop hop = new Hop();
        assertEquals(false, hop.waitsToHeal(20, 8, () -> false));
        for (float health : new float[]{2, 2, 3, 7.5F}) {
            assertEquals(true, hop.waitsToHeal(health, 8, () -> false));
        }
        assertEquals(false, hop.waitsToHeal(8, 8, () -> false));
    }

    @Test
    public void doesNotWaitWhereItIsHurt() {
        final Hop hop = new Hop();
        assertEquals(true, hop.waitsToHeal(4, 8, () -> false));
        assertEquals(true, hop.waitsToHeal(5, 8, () -> false));
        assertEquals("something is after them", false, hop.waitsToHeal(4.5F, 8, () -> false));
        assertEquals("healing a bit in between is no better place", false, hop.waitsToHeal(5, 8, () -> false));
        hop.letGo();
        assertEquals("another place", true, hop.waitsToHeal(3, 8, () -> false));
        hop.letGo();
        assertEquals("lava comes", false, hop.waitsToHeal(3, 8, () -> true));
        assertEquals(false, hop.waitsToHeal(3, 8, () -> false));
    }
}
