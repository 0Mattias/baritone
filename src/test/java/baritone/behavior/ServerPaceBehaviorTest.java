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

package baritone.behavior;

import baritone.TestBaritone;
import baritone.api.event.events.TickEvent;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ServerPaceBehaviorTest {

    private ServerPaceBehavior pace;
    private long time;

    @Before
    public void setUp() {
        pace = TestBaritone.allocate(ServerPaceBehavior.class);
        pace.serverSays(time = 1000);
    }

    /**
     * So many of our ticks, and then the server says that it has done so many
     */
    private double after(int ours, int servers) {
        for (int i = 0; i < ours; i++) {
            pace.onTick(new TickEvent(baritone.api.event.events.type.EventState.PRE, TickEvent.Type.IN, i));
        }
        pace.serverSays(time += servers);
        return pace.ticksPerServerTick();
    }

    @Test
    public void bothAsFast() {
        for (int ours : new int[]{20, 21, 18, 23, 20, 17}) { // packets are early and late
            assertEquals("exactly", 1, after(ours, 20), 0);
        }
    }

    @Test
    public void threeTimesAsFastAndBack() {
        after(20, 20);
        after(60, 20);
        assertEquals(3, after(60, 20), 1e-9);
        after(20, 20);
        assertEquals("exactly", 1, after(20, 20), 0);
    }

    @Test
    public void aServerThatCannotKeepUp() {
        after(40, 20);
        assertEquals(2, after(40, 20), 1e-9);
    }

    @Test
    public void aServerThatRacesToCatchUpIsNotAhead() {
        after(10, 20);
        assertEquals(1, after(10, 20), 0);
    }

    @Test
    public void anotherClock() {
        after(60, 20);
        after(60, 20);
        assertEquals("another world", 1, after(5, -900), 0);
        assertEquals("nothing for too long", 1, after(60, 5000), 0);
    }

    @Test
    public void whatIsSaidOutOfTurnChangesNothing() {
        after(60, 20);
        assertEquals(3, after(60, 20), 1e-9);
        assertEquals("time set noon", 3, after(9, 3), 1e-9);
        assertEquals("the rest of the twenty", 3, after(51, 17), 0.01);
    }

    @Test
    public void oneLatePacketIsNoSlowServer() {
        after(20, 20);
        assertEquals("half a second late", 1, after(30, 20), 0);
        assertEquals("and the next in time", 1, after(10, 20), 0);
        assertEquals("the server hung for two seconds", 1, after(60, 20), 0);
        assertEquals("and goes on", 1, after(20, 20), 0);
    }
}
