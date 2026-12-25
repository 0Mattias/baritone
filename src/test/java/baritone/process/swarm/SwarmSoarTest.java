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

package baritone.process.swarm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SwarmSoarTest {

    private static SwarmFix fix(final JsonObject from, final String name) {
        return from.get(name).isJsonNull() ? null : SwarmOrder.readFix(from.getAsJsonObject(name), "t");
    }

    /**
     * Holds {@link SwarmSoar} to what the planner's own rule does. The file is written by it, with {@code swarm-train cases}
     */
    @Test
    public void sameAsThePlannersPilot() throws IOException {
        int cases = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(SwarmSoarTest.class.getResourceAsStream("/swarm/soar-cases.jsonl"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                final JsonObject c = JsonParser.parseString(line).getAsJsonObject();
                final SwarmOrder order = SwarmOrder.readAct(1, 1000, c.getAsJsonObject("act"));
                final SwarmSoar.Me me = new SwarmSoar.Me(SwarmOrder.readVec(c.getAsJsonArray("me")), SwarmOrder.readVec(c.getAsJsonArray("vel")),
                        c.get("burning").getAsBoolean(), c.get("ground").getAsDouble(), c.get("room").getAsDouble());
                final SwarmSoar.Step step = SwarmSoar.steer(me, order, fix(c, "eye"), fix(c, "steady"), c.get("now").getAsLong());
                assertEquals("case " + cases + ", " + line, 0, step.look.distanceTo(SwarmOrder.readVec(c.getAsJsonArray("look"))), 3e-6);
                assertEquals("case " + cases + ", " + line, c.get("coast").getAsBoolean(), step.coast);
                cases++;
            }
        }
        assertEquals(400, cases);
    }

    /**
     * How many ticks it takes a bot that starts 150 blocks behind to hit somebody who flies straight away, or -1
     */
    private static int catchesFromBehind(final boolean soar, final double roof, final double speed) {
        final SwarmBot bot = new SwarmBot("a", 0, soar);
        final SwarmSky sky = new SwarmSky(32, roof, new Vec3(0, 80, 0));
        sky.gliding = true;
        sky.motion = new Vec3(1.6, 0, 0);
        sky.fireworks = 256;
        for (int t = 0; t < 2400; t++) {
            final Vec3 runner = new Vec3(150 + speed * t, 80, 10);
            if (t % 5 == 0) {
                assertTrue(bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + (t + 1) + ",\"t\":" + t + ",\"until\":" + (t + 40)
                        + ",\"act\":{\"do\":\"meet\",\"other\":\"r\",\"at\":[" + runner.x + ",80,10],\"vel\":[" + speed + ",0,0],\"from\":" + t + "}}", t));
            }
            sky.others = Collections.singletonList(new SwarmBot.Other("r", runner, true, runner.distanceTo(sky.pos) < 3.3));
            final SwarmBot.Move move = bot.tick(sky, t);
            bot.lines();
            if (move.hit != null) {
                assertEquals(0, sky.crashes);
                assertEquals(20, sky.health, 0);
                return t;
            }
            sky.move(move);
            assertTrue("came down after " + t, sky.gliding);
        }
        return -1;
    }

    @Test
    public void catchesUpWithSomebodyWhoFlees() {
        final int open = catchesFromBehind(true, 2000, SwarmPilot.CRUISE);
        assertTrue("after " + open, open > 0 && open < 1200);
        // under a roof there is less height to win, so one bot alone only catches somebody who isn't flying at top speed
        final int roofed = catchesFromBehind(true, 120, 1.6);
        assertTrue("after " + roofed, roofed > 0 && roofed < 1200);
        assertFalse(catchesFromBehind(false, 2000, SwarmPilot.CRUISE) > 0);
    }

    /**
     * Sends a bot after somebody who flies this way from there, for this long
     */
    private static void chase(final SwarmBot bot, final SwarmSky sky, final Vec3 from, final Vec3 way, final int ticks) {
        for (int t = 0; t < ticks; t++) {
            final Vec3 at = from.add(way.scale(t));
            if (t % 5 == 0) {
                assertTrue(bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + (t + 1) + ",\"t\":" + t + ",\"until\":" + (t + 40)
                        + ",\"act\":{\"do\":\"meet\",\"other\":\"r\",\"at\":[" + at.x + "," + at.y + "," + at.z + "],\"vel\":[" + way.x + "," + way.y + "," + way.z
                        + "],\"from\":" + t + "}}", t));
            }
            sky.move(bot.tick(sky, t));
            bot.lines();
            sky.highest = Math.max(sky.highest, sky.pos.y);
        }
    }

    private static SwarmSky sky(final double roof, final double y) {
        final SwarmSky sky = new SwarmSky(32, roof, new Vec3(0, y, 0));
        sky.gliding = true;
        sky.motion = new Vec3(1.6, 0, 0);
        sky.fireworks = 1000;
        return sky;
    }

    @Test
    public void climbsHighOnlyWithAnElytraThatLastsForTheWayDown() {
        for (final int left : new int[]{400, 45}) {
            final SwarmSky sky = sky(4000, 80);
            sky.elytra = left;
            sky.wear = 20;
            chase(new SwarmBot("a", 0, true), sky, new Vec3(300, 80, 0), new Vec3(1.68, 0, 0), 600);
            assertEquals("with " + left + " left it was at " + sky.highest, left > 100, sky.highest > 200);
            assertTrue(sky.gliding);
        }
    }

    @Test
    public void overLandThatIsNotLoadedItOnlyClimbsOverTheMountains() {
        for (final int left : new int[]{400, 90}) {
            final SwarmSky sky = sky(4000, 80);
            sky.edge = 0;
            sky.elytra = left;
            chase(new SwarmBot("a", 0, true), sky, new Vec3(300, 80, 0), new Vec3(1.68, 0, 0), 600);
            assertTrue("with " + left + " left up to " + sky.highest, left > 100 ? sky.highest > 190 && sky.highest < 215 : sky.highest < 100);
        }
    }
}
