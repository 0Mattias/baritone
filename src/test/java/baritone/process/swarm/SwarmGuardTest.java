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
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The orders to sweep and to guard
 */
public class SwarmGuardTest {

    private final SwarmBot bot = new SwarmBot("a", 0, true, true, null);
    private final SwarmSky sky = new SwarmSky(0, 1000, new Vec3(0, 200, 0));

    private static SwarmFix fix(final JsonObject from) {
        return SwarmOrder.readFix(from, "t");
    }

    private static String order(final long n, final long until, final String act) {
        return "{\"k\":\"order\",\"bot\":\"a\",\"n\":" + n + ",\"t\":0,\"until\":" + until + ",\"job\":\"1\",\"act\":" + act + "}";
    }

    private static String guard(final Vec3 at, final double speed, final long from, final String foes) {
        return "{\"do\":\"guard\",\"other\":\"friend\",\"off\":[0,1,3],\"at\":[" + at.x + "," + at.y + "," + at.z + "],\"vel\":[" + speed + ",0,0],\"from\":" + from + ",\"foes\":[" + foes + "],\"out\":15}";
    }

    private List<JsonObject> lines(final String kind) {
        return this.bot.lines().stream().map(l -> JsonParser.parseString(l).getAsJsonObject()).filter(l -> l.get("k").getAsString().equals(kind)).collect(Collectors.toList());
    }

    /**
     * Holds this to what the planner's own rule does. The file is written by it, with {@code swarm-train more-cases}
     */
    @Test
    public void sameAsThePlannersPilot() throws IOException {
        int cases = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(SwarmGuardTest.class.getResourceAsStream("/swarm/moves-cases.jsonl"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                final JsonObject c = JsonParser.parseString(line).getAsJsonObject();
                final SwarmOrder order = SwarmOrder.readAct(1, 1000, c.getAsJsonObject("act"));
                final SwarmSoar.Me me = new SwarmSoar.Me(SwarmOrder.readVec(c.getAsJsonArray("me")), SwarmOrder.readVec(c.getAsJsonArray("vel")),
                        c.get("burning").getAsBoolean(), c.get("ground").getAsDouble(), c.get("room").getAsDouble());
                final List<SwarmFix> foes = new ArrayList<>();
                c.getAsJsonArray("foes").forEach(foe -> foes.add(foe.isJsonNull() ? null : fix(foe.getAsJsonObject())));
                final long now = c.get("now").getAsLong();
                final SwarmSoar.Step step = order.kind == SwarmOrder.Kind.SWEEP ? SwarmSoar.sweep(me, order, now)
                        : SwarmGuard.steer(me, order, c.get("eye").isJsonNull() ? null : fix(c.getAsJsonObject("eye")), foes, now);
                assertEquals("case " + cases + ", " + line, 0, step.look.distanceTo(SwarmOrder.readVec(c.getAsJsonArray("look"))), 3e-6);
                assertEquals("case " + cases + ", " + line, c.get("coast").getAsBoolean(), step.coast);
                cases++;
            }
        }
        assertEquals(560, cases);
    }

    /**
     * How far it is from its place, on average, beside somebody who flies on at this speed
     */
    private double off(final double speed) {
        this.sky.gliding = true;
        this.sky.fireworks = 640;
        this.sky.motion = new Vec3(speed, 0, 0);
        double off = 0;
        for (int t = 0; t < 600; t++) {
            final Vec3 friend = new Vec3(10 + speed * t, 200, 5);
            this.sky.others = List.of(new SwarmBot.Other("friend", friend, true, false));
            if (t % 5 == 0) {
                assertTrue(this.bot.hear(order(t + 1, t + 40, guard(friend, speed, t, "")), t));
            }
            final SwarmBot.Move move = this.bot.tick(this.sky, t);
            assertNull(move.hit);
            this.sky.move(move);
            off += t < 200 ? 0 : this.sky.pos.distanceTo(new Vec3(friend.x + speed, 201, 8)) / 400;
        }
        assertEquals(0, this.sky.crashes);
        return off;
    }

    @Test
    public void staysBesideAPlayerOnFireworks() {
        final double off = this.off(1.6);
        assertTrue("" + off, off < 8);
    }

    @Test
    public void staysBesideASlowPlayer() {
        final double off = this.off(1.3);
        assertTrue("" + off, off < 8);
    }

    @Test
    public void hitsAFoeAndNobodyElse() {
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1.6, 0, 0);
        this.bot.hear(order(1, 400, guard(new Vec3(3, 200, 0), 1.6, 0, "\"bad\",\"worse\"")), 0);
        int hits = 0;
        for (int t = 0; t < 40; t++) {
            this.sky.others = List.of(new SwarmBot.Other("friend", this.sky.pos.add(1, 0, 0), true, true), new SwarmBot.Other("somebody", this.sky.pos.add(0, 1, 0), true, true));
            assertNull("nobody it was told to hit is there", this.bot.tick(this.sky, t).hit);
        }
        for (int t = 40; t < 80; t++) {
            this.sky.others = List.of(new SwarmBot.Other("friend", this.sky.pos.add(1, 0, 0), true, true), new SwarmBot.Other("worse", this.sky.pos.add(0, 1, 0), true, true));
            final String hit = this.bot.tick(this.sky, t).hit;
            if (hit != null) {
                assertEquals("worse", hit);
                hits++;
            }
        }
        assertTrue("" + hits, hits >= 5 && hits <= 9);
    }

    @Test
    public void sweepsThereAndGoesOnWithIt() {
        this.sky.gliding = true;
        this.sky.fireworks = 640;
        this.sky.motion = new Vec3(1.6, 0, 0);
        for (int t = 0; t < 1200; t++) {
            if (t % 20 == 0) {
                this.bot.hear(order(t + 1, t + 40, "{\"do\":\"sweep\",\"at\":[" + (300 + 1.2 * t) + ",220,100],\"vel\":[1.2,0,0],\"from\":" + t + "}"), t);
            }
            this.sky.move(this.bot.tick(this.sky, t));
        }
        final double off = this.sky.pos.distanceTo(new Vec3(300 + 1.2 * 1200, 220, 100));
        assertTrue("" + off, off < 45);
        assertEquals(0, this.sky.crashes);
    }

    @Test
    public void saysWhoHurtWhomAndThatItKnowsHow() {
        this.bot.connected();
        assertTrue(this.lines("hello").get(0).get("can").toString().contains("\"sweep\",\"guard\",\"hurt\""));
        this.bot.hurt("friend", "bad", 12);
        final JsonObject hurt = this.lines("hurt").get(0);
        assertEquals("friend", hurt.get("other").getAsString());
        assertEquals("bad", hurt.get("by").getAsString());
        assertEquals(12, hurt.get("t").getAsLong());
    }

    @Test
    public void withoutTheSettingItKnowsNoneOfThis() {
        final SwarmBot plain = new SwarmBot("a", 0, true, null);
        plain.connected();
        plain.hurt("friend", "bad", 12);
        assertEquals(1, plain.lines().size());
        this.sky.gliding = true;
        for (final String act : new String[]{guard(Vec3.ZERO, 1, 0, ""), "{\"do\":\"sweep\",\"at\":[0,0,0],\"vel\":[1,0,0],\"from\":0}", "{\"do\":\"refill\",\"at\":[0,0,0],\"rockets\":64,\"wing\":400}"}) {
            plain.connected();
            plain.lines();
            assertTrue(plain.hear(order(1, 400, act), 0));
            assertFalse(plain.busy());
            assertTrue(plain.lines().get(0).contains("don't know how"));
        }
    }
}
