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

import static org.junit.Assert.assertEquals;

/**
 * Holds {@link SwarmPilot} to the directions the planner's own pilot takes. The file is written by it, with
 * {@code swarm-try cases}.
 */
public class SwarmPilotTest {

    @Test
    public void sameAsThePlannersPilot() throws IOException {
        int cases = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(SwarmPilotTest.class.getResourceAsStream("/swarm/pilot-cases.jsonl"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                final JsonObject c = JsonParser.parseString(line).getAsJsonObject();
                final SwarmOrder order = SwarmOrder.readAct(1, 1000, c.getAsJsonObject("act"));
                final SwarmFix eye = c.get("eye").isJsonNull() ? null : SwarmOrder.readFix(c.getAsJsonObject("eye"), "t");
                final Vec3 look = SwarmPilot.steer(SwarmOrder.readVec(c.getAsJsonArray("me")), order, eye, c.get("now").getAsLong());
                final Vec3 want = SwarmOrder.readVec(c.getAsJsonArray("look"));
                assertEquals("case " + cases + ", " + line, 0, look.distanceTo(want), 3e-6);
                cases++;
            }
        }
        assertEquals(600, cases);
    }
}
