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

import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A bot on its way as a scout: far, high, and with hardly any fireworks
 */
public class SwarmScoutTest {

    private static final int TICKS = 6000;

    private static SwarmSky sky(final double floor) {
        final SwarmSky sky = new SwarmSky(floor, 100000, new Vec3(0.5, floor + 180, 0.5)) {
            @Override
            public double top(final Vec3 at) {
                return Math.max(this.floor, this.ground.applyAsInt((int) Math.floor(at.x), (int) Math.floor(at.z)));
            }
        };
        sky.gliding = true;
        sky.motion = new Vec3(1.2, 0, 0);
        sky.elytra = 432;
        sky.wear = 80;
        return sky;
    }

    private static String fly(final SwarmBot bot, final SwarmSky sky, final int ticks) {
        bot.scouts(true);
        final StringBuilder said = new StringBuilder();
        for (int t = 1; t <= ticks; t++) {
            if (t % 5 == 1) {
                bot.hear("{\"k\":\"order\",\"bot\":\"b\",\"n\":" + t + ",\"t\":" + t + ",\"until\":" + (t + 40) + ",\"job\":\"1\",\"act\":{\"do\":\"scout\",\"to\":[1000000,0,0]}}", t);
            }
            sky.move(bot.tick(sky, t));
            bot.lines().forEach(line -> said.append(line).append('\n'));
        }
        return said.toString();
    }

    @Test
    public void farOverFlatLandWithFewFireworks() {
        final SwarmSky sky = sky(70);
        fly(new SwarmBot("b", 0), sky, TICKS);
        assertTrue("" + sky.pos, sky.gliding && sky.pos.x / TICKS * 20 > 29);
        assertTrue("" + sky.used, sky.used <= 12);
        assertEquals(20, sky.health, 0);
    }

    @Test
    public void overHillsWithoutTouchingThem() {
        final SwarmSky sky = sky(63);
        sky.ground = (x, z) -> (int) (95 + 45 * Math.sin(x / 130.) + 12 * Math.sin(x / 31.));
        fly(new SwarmBot("b", 0), sky, TICKS);
        assertTrue("" + sky.pos, sky.gliding && sky.pos.x / TICKS * 20 > 27);
        assertTrue("" + sky.used, sky.used <= 20);
        assertEquals(0, sky.crashes);
        assertEquals(20, sky.health, 0);
    }

    @Test
    public void putsOnTheSpareInTheAir() {
        final SwarmBot bot = new SwarmBot("b", 0);
        final int[] changed = new int[1];
        final SwarmSky sky = new SwarmSky(70, 100000, new Vec3(0.5, 250, 0.5)) {
            @Override
            public double top(final Vec3 at) {
                return this.floor;
            }

            @Override
            public int spareElytra() {
                return changed[0] == 0 ? 400 : 0;
            }

            @Override
            public void changeElytra() {
                changed[0]++;
                this.elytra = 400;
            }
        };
        sky.gliding = true;
        sky.motion = new Vec3(1.2, 0, 0);
        sky.elytra = 30;
        sky.wear = 20;
        fly(bot, sky, 2000);
        assertEquals(1, changed[0]);
        assertTrue(sky.gliding && sky.elytra > 200);
    }

    @Test
    public void onlyWhoIsToldToKnowsHow() {
        final SwarmBot bot = new SwarmBot("b", 0);
        final SwarmSky sky = sky(70);
        bot.tick(sky, 1);
        bot.hear("{\"k\":\"order\",\"bot\":\"b\",\"n\":1,\"t\":1,\"until\":41,\"job\":\"1\",\"act\":{\"do\":\"scout\",\"to\":[1000,0,0]}}", 1);
        assertTrue(bot.lines().stream().anyMatch(line -> line.contains("\"cannot\"")));
    }
}
