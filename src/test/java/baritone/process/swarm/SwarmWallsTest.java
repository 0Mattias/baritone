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

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertTrue;

/**
 * Bots that chase somebody over steep mountains, on a server that keeps a copy of them. It has a firework a few ticks before the
 * player feels it, and the damage of a wall comes from that copy
 */
public class SwarmWallsTest {

    private static final int FLIGHTS = 10;

    private static double noise(final double x, final double z, final int seed) {
        final int a = (int) Math.floor(x);
        final int b = (int) Math.floor(z);
        final double u = (x - a) * (x - a) * (3 - 2 * (x - a));
        final double v = (z - b) * (z - b) * (3 - 2 * (z - b));
        return (hash(a, b, seed) * (1 - u) + hash(a + 1, b, seed) * u) * (1 - v) + (hash(a, b + 1, seed) * (1 - u) + hash(a + 1, b + 1, seed) * u) * v;
    }

    private static double hash(final int x, final int z, final int seed) {
        long h = x * 374761393L ^ z * 668265263L ^ seed * 2147483647L;
        h = (h ^ h >>> 13) * 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 29) * 0xBF58476D1CE4E5B9L;
        return (h >>> 20 & 0xfffff) / 1048576.0;
    }

    private static final class Mountains extends SwarmSky {
        private final Map<Long, Integer> heights = new HashMap<>();
        private final int late;
        private int due = -1;
        private int pushed;
        private Vec3 copy;
        int hits;
        double lost;

        Mountains(final int seed, final int late, final Vec3 pos) {
            super(-64, 1000, pos);
            this.late = late;
            this.ground = (x, z) -> this.heights.computeIfAbsent((long) x << 32 | z & 0xffffffffL, k -> {
                final double ridge = 1 - Math.abs(2 * noise(x / 110.0, z / 110.0, seed) - 1);
                return (int) (70 + 95 * ridge * ridge + 45 * noise(x / 32.0, z / 32.0, seed + 1) + 14 * noise(x / 9.0, z / 9.0, seed + 2));
            });
            this.fireworks = Integer.MAX_VALUE;
            this.elytra = 432;
            this.gliding = true;
            this.motion = this.copy = new Vec3(1.6, 0, 0);
        }

        private boolean inWall(final Vec3 at, final Vec3 way) {
            for (int x = (int) Math.floor(at.x - 0.3 + Math.min(way.x, 0)); x <= (int) Math.floor(at.x + 0.3 + Math.max(way.x, 0)); x++) {
                for (int z = (int) Math.floor(at.z - 0.3 + Math.min(way.z, 0)); z <= (int) Math.floor(at.z + 0.3 + Math.max(way.z, 0)); z++) {
                    if (this.ground.applyAsInt(x, z) > at.y) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean touches(final Vec3 feet, final Vec3 way) {
            return feet.x + way.x < this.edge && super.touches(feet, way);
        }

        @Override
        public boolean boosted() {
            return this.burning > 0 || this.due == 1; // it's there one move before it shows
        }

        @Override
        void move(final SwarmBot.Move move) {
            if (move.firework && this.gliding) {
                move.firework = false;
                this.due = this.late;
                this.pushed = this.late + 25;
            }
            if (this.due-- == 0) {
                this.burning = 25;
            }
            super.move(move);
            // from where the player is now, the copy goes on once more
            this.copy = SwarmAir.glide(this.copy, this.look, this.pushed-- > 0);
            final double speed = Math.hypot(this.copy.x, this.copy.z);
            final boolean x = this.inWall(this.pos, new Vec3(this.copy.x, 0, 0));
            final boolean z = this.inWall(this.pos, new Vec3(0, 0, this.copy.z));
            this.copy = new Vec3(x ? 0 : this.copy.x, this.copy.y, z ? 0 : this.copy.z);
            final double hurts = (speed - Math.hypot(this.copy.x, this.copy.z)) * 10 - 3;
            if (hurts > 0) {
                this.hits++;
                this.lost += hurts;
            }
        }
    }

    @Test
    public void nobodyFliesIntoAMountain() {
        for (final boolean soar : new boolean[]{false, true}) {
            for (final int late : new int[]{2, 5}) {
                int hits = 0;
                int down = 0;
                double lost = 0;
                double off = 0;
                for (int flight = 0; flight < FLIGHTS; flight++) {
                    final Random random = new Random(flight);
                    final Mountains sky = new Mountains(flight * 7 + 3, late, new Vec3(-100, 235, 0));
                    final SwarmBot bot = new SwarmBot("a", 0, soar);
                    Vec3 other = new Vec3(0, 200, 0);
                    Vec3 way = Vec3.ZERO;
                    for (int t = 0; t < 600 && sky.gliding; t++) {
                        if (t % 60 == 0) {
                            final double turn = random.nextDouble() * 2 - 1;
                            way = new Vec3(1.6 * Math.cos(turn), 0, 1.6 * Math.sin(turn));
                        }
                        other = other.add(way);
                        other = new Vec3(other.x, Math.max(other.y - 1, sky.ground.applyAsInt((int) other.x, (int) other.z) + 12), other.z);
                        if (t % 5 == 0) {
                            bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + (t + 1) + ",\"t\":" + t + ",\"until\":" + (t + 40) + ",\"act\":{\"do\":\"meet\",\"other\":\"r\",\"at\":["
                                    + other.x + "," + other.y + "," + other.z + "],\"vel\":[" + way.x + ",0," + way.z + "],\"from\":" + t + "}}", t);
                        }
                        sky.others = Collections.singletonList(new SwarmBot.Other("r", other, true, false));
                        sky.health = 20;
                        sky.move(bot.tick(sky, t));
                        bot.lines();
                    }
                    hits += sky.hits + sky.crashes;
                    lost += sky.lost;
                    down += sky.gliding ? 0 : 1;
                    off += other.distanceTo(sky.pos) / FLIGHTS;
                }
                // before the bots looked after the server's copy it was 9 to 16 hits
                assertTrue(hits + " hits, " + lost + " health, " + down + " down, " + off + " blocks off", hits <= 3 && down == 0 && off < (soar ? 80 : 160));
            }
        }
    }

    @Test
    public void nobodyFliesIntoAMountainThatIsNotLoadedYet() {
        // the server sends the land slower than they fly, a chunk at a time
        int hits = 0;
        double lost = 0;
        double off = 0;
        for (int flight = 0; flight < 2 * FLIGHTS; flight++) {
            final Mountains sky = new Mountains(flight * 7 + 3, 2, new Vec3(-100, 235, 0));
            final SwarmBot bot = new SwarmBot("a", 0, flight % 2 == 0);
            for (int t = 0; t < 500 && sky.gliding; t++) {
                sky.edge = Math.floor((150 + 1.1 * t) / 16) * 16;
                final double x = 150 + 1.6 * t;
                if (t % 5 == 0) {
                    bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + (t + 1) + ",\"t\":" + t + ",\"until\":" + (t + 40)
                            + ",\"act\":{\"do\":\"meet\",\"other\":\"r\",\"at\":[" + x + ",150,0],\"vel\":[1.6,0,0],\"from\":" + t + "}}", t);
                }
                sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3(x, 150, 0), true, false));
                sky.health = 20;
                sky.move(bot.tick(sky, t));
                bot.lines();
            }
            hits += sky.hits + sky.crashes;
            lost += sky.lost;
            off += (950 - sky.pos.x) / FLIGHTS / 2;
        }
        assertTrue(hits + " hits, " + lost + " health, " + off + " blocks behind", hits <= 2 && off < 250);
    }

    /**
     * Land that is still to come ahead of both is no reason to leave whoever it touches or guards
     */
    @Test
    public void staysWithThemWhereTheLandAheadIsNotLoaded() {
        for (final boolean soar : new boolean[]{false, true}) {
            for (final int ahead : new int[]{100, 60, 40}) {
                final Mountains sky = new Mountains(1, 2, new Vec3(-30, 95, 0));
                sky.ground = (x, z) -> 70;
                final SwarmBot bot = new SwarmBot("a", 0, soar);
                double off = 0;
                for (int t = 0; t < 600; t++) {
                    final double x = 1.5 * t;
                    sky.edge = x + ahead;
                    if (t % 5 == 0) {
                        bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + (t + 1) + ",\"t\":" + t + ",\"until\":" + (t + 40)
                                + ",\"act\":{\"do\":\"meet\",\"other\":\"r\",\"at\":[" + x + ",90,0],\"vel\":[1.5,0,0],\"from\":" + t + "}}", t);
                    }
                    sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3(x, 90, 0), true, false));
                    sky.health = 20;
                    sky.move(bot.tick(sky, t));
                    bot.lines();
                    off += t < 200 ? 0 : sky.pos.distanceTo(new Vec3(x, 90, 0)) / 400;
                }
                assertTrue("land for " + ahead + " blocks, " + (soar ? "climbs and dives, " : "") + off + " from them", off < 25);
            }
        }
    }
}
