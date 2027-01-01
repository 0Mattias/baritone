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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.IntBinaryOperator;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwarmBotTest {

    private static final double FLOOR = 32;
    private static final double ROOF = 120;

    private final SwarmBot bot = new SwarmBot("a", 1);
    private final SwarmSky sky = new SwarmSky(FLOOR, ROOF, new Vec3(0, FLOOR, 0));

    private static String order(final long n, final long until, final String act) {
        return "{\"k\":\"order\",\"bot\":\"a\",\"n\":" + n + ",\"t\":0,\"until\":" + until + ",\"job\":\"1\",\"act\":" + act + "}";
    }

    private static String fly(final double x, final double y, final double z, final double vx) {
        return "{\"do\":\"fly\",\"at\":[" + x + "," + y + "," + z + "],\"vel\":[" + vx + ",0,0],\"from\":0}";
    }

    private List<JsonObject> lines(final String kind) {
        return this.bot.lines().stream().map(l -> JsonParser.parseString(l).getAsJsonObject()).filter(l -> l.get("k").getAsString().equals(kind)).collect(Collectors.toList());
    }

    private void run(final long from, final long to) {
        for (long t = from; t < to; t++) {
            this.sky.move(this.bot.tick(this.sky, t));
        }
    }

    @Test
    public void aGlideLightsNoFireworks() {
        this.sky.pos = new Vec3(0, 100, 0);
        this.sky.gliding = true;
        this.bot.connected();
        this.bot.hear(order(1, 1000, fly(500, 100, 0, 1.6)), 0);
        this.run(0, 40);
        final int used = this.sky.used;
        final double speed = this.sky.motion.length();
        assertTrue(used > 0);
        this.bot.hear(order(2, 1000, "{\"do\":\"glide\",\"way\":[0.8,0.6,0]}"), 40);
        this.run(40, 100);
        assertEquals(used, this.sky.used);
        assertTrue(this.sky.motion.length() < speed / 2);
        assertEquals("gliding", this.bot.doing());
    }

    @Test
    public void takesOffFromTheGroundAndWaitsWhereItIsTold() {
        assertTrue(this.bot.hear(order(1, 10_000, fly(200, 80, 0, 0)), 0));
        this.run(0, 400);
        for (long t = 400; t < 1200; t++) {
            this.sky.move(this.bot.tick(this.sky, t));
            assertTrue("tick " + t + " at " + this.sky.pos, this.sky.gliding && this.sky.pos.distanceTo(new Vec3(200, 80, 0)) < 40);
        }
        assertEquals(0, this.sky.crashes);
        // circling needs far fewer fireworks than the 48 that burning all the time would
        assertTrue("used " + this.sky.used, this.sky.used < 36);
    }

    /**
     * Under a low ceiling a player that jumps never rises, so in the game its motion is always down. It used to hold on to jump
     * there, and one that a teleport put into the air like that fell all the way without a glide
     */
    @Test
    public void glidesWhenItIsPutIntoTheAirWhileItJumps() {
        for (int ticks = 1; ticks <= 4; ticks++) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, ROOF, new Vec3(0, FLOOR, 0));
            sky.motion = new Vec3(0, -0.0784, 0);
            bot.connected();
            bot.hear(order(1, 1000, fly(0, 100, 0, 0)), 0);
            for (int t = 0; t < ticks; t++) {
                sky.jumpHeld = bot.tick(sky, t).jump;
            }
            sky.pos = new Vec3(0, 100, 0);
            for (int t = ticks; t < ticks + 200; t++) {
                sky.move(bot.tick(sky, t));
            }
            assertTrue("after " + ticks, sky.gliding);
            assertEquals("after " + ticks, 20, sky.health, 0);
            assertEquals("after " + ticks, 0, sky.falls);
        }
    }

    /**
     * Somebody who was just put on the ground is not standing on it before the game has moved it once. A glide that starts right
     * then ends on the next tick, and leaves it not standing again. With the server on the same computer that went on for ever
     */
    @Test
    public void startsNoGlideOnTheGround() {
        this.sky.motion = new Vec3(0, -0.0784, 0);
        final boolean[] stands = {false};
        final SwarmSky put = new SwarmSky(FLOOR, ROOF, new Vec3(0, FLOOR, 0)) {
            @Override
            public boolean onGround() {
                return stands[0];
            }
        };
        put.motion = this.sky.motion;
        this.bot.hear(order(1, 1000, fly(0, 100, 0, 0)), 0);
        assertFalse(this.bot.tick(put, 0).jump);
        stands[0] = true;
        assertTrue(this.bot.tick(put, 1).jump);
        // but it does in the air, and in water it swims up, which is slower still
        stands[0] = false;
        long t = 2;
        for (final double sinks : new double[]{0.0754, 0.155, 0.025}) {
            put.motion = new Vec3(0, -sinks, 0);
            final boolean first = this.bot.tick(put, t++).jump;
            assertTrue("sinks " + sinks, first != this.bot.tick(put, t++).jump);
        }
    }

    /**
     * Between walls there is no room to glide, and a bot that came down there lost its speed and fell like a stone. It had
     * plenty of fireworks
     */
    @Test
    public void aFireworkStopsAFallBetweenWalls() {
        for (int wide = 3; wide <= 6; wide++) {
            for (int fall = 0; fall <= 20; fall += 5) {
                final SwarmBot bot = new SwarmBot("a", 1);
                final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, 150, 0.5));
                final int w = wide;
                sky.ground = (x, z) -> Math.abs(x) <= w && Math.abs(z) <= w ? 50 : 160;
                sky.gliding = true;
                sky.motion = new Vec3(0.1, -fall / 10., 0);
                bot.connected();
                bot.hear(order(1, 1000, fly(0, 150, 0, 0)), 0);
                bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
                for (int t = 0; t < 2000 && bot.busy(); t++) {
                    sky.move(bot.tick(sky, t));
                }
                assertFalse(bot.busy());
                assertTrue(wide + " wide, falls at " + fall / 10. + ": " + sky.health + " left", sky.health > 10);
            }
        }
    }

    /**
     * With its nose level it floats down so slowly that the game doesn't count it as a fall. Over lava that's no better
     */
    @Test
    public void aFireworkLiftsOneThatFloatsDownIntoLava() {
        for (int wide = 3; wide <= 8; wide++) {
            for (int side = 0; side < 4; side++) {
                final SwarmBot bot = new SwarmBot("a", 1);
                // right at a wall or in a corner, where every push against it hurts
                final SwarmSky sky = new SwarmSky(0, 400, new Vec3((side & 1) == 0 ? 0.5 : wide + 0.69, 110, (side & 2) == 0 ? 0.5 : wide + 0.69));
                final int w = wide;
                sky.ground = (x, z) -> Math.abs(x) <= w && Math.abs(z) <= w ? 50 : 130;
                sky.lava = (x, z) -> Math.abs(x) <= w && Math.abs(z) <= w ? 90 : 0;
                sky.gliding = true;
                sky.look = SwarmPilot.unit(new Vec3(1, 0, 1));
                bot.connected();
                bot.hear(order(1, 1000, fly(0, 150, 0, 0)), 0);
                bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
                for (int t = 0; t < 2000 && bot.busy() && !sky.burnt; t++) {
                    sky.move(bot.tick(sky, t));
                }
                assertFalse(wide + " wide, " + side + ": in the lava with " + sky.fireworks + " fireworks", sky.burnt);
                assertTrue(wide + " wide, " + side + ": " + sky.health + " left", sky.health > 15);
            }
        }
    }

    /**
     * Lands in a cave that is a lake of lava with pillars of rock in it, and every now and then a bank
     */
    private static SwarmSky landsUnderALowRoof(final int seed) {
        final SwarmBot bot = new SwarmBot("a", 1);
        final Random r = new Random(seed);
        final int high = 12 + r.nextInt(10);
        final IntBinaryOperator kind = (x, z) -> ((Math.floorDiv(x, 9) * 73428767 ^ Math.floorDiv(z, 9) * 912931 ^ seed * 19349663) * 0x9E3779B1 >>> 16) % 10;
        final SwarmSky sky = new SwarmSky(0, 40 + high, new Vec3(4.5, 40 + high / 2., 4.5));
        sky.ground = (x, z) -> Math.floorDiv(x, 9) == 0 && Math.floorDiv(z, 9) == 0 ? 20 : kind.applyAsInt(x, z) < 2 ? 200 : kind.applyAsInt(x, z) == 9 ? 42 : 20;
        sky.lava = (x, z) -> 40;
        sky.gliding = true;
        sky.burning = r.nextInt(25);
        final double way = r.nextDouble() * 2 * Math.PI;
        sky.motion = new Vec3(Math.cos(way), 0, Math.sin(way));
        sky.look = sky.motion;
        bot.connected();
        bot.hear(order(1, 1000, fly(0, 60, 0, 0)), 0);
        bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        for (int t = 0; t < 2400 && bot.busy() && !sky.burnt && sky.health > 0; t++) {
            sky.move(bot.tick(sky, t));
        }
        return sky;
    }

    /**
     * The way up along a wall ended at the roof. It pressed itself against that with one firework after another, and would rather
     * hit a wall for all its health than come out over lava
     */
    @Test
    public void nobodyDiesAtAWallUnderALowRoof() {
        for (int seed = 30; seed < 50; seed++) {
            final SwarmSky sky = landsUnderALowRoof(seed);
            assertTrue(seed + ": " + sky.health + " left at " + sky.pos, sky.health > 0);
        }
    }

    /**
     * It climbed to get higher over the lava than the roof let it, and hung there with one firework after another
     */
    @Test
    public void doesNotHangUnderALowRoof() {
        int used = 0;
        for (int seed = 0; seed < 50; seed++) {
            used += landsUnderALowRoof(seed).used;
        }
        assertTrue(used + " fireworks for 50 landings", used < 50 * 8);
    }

    /**
     * On its way to a bank that was out of reach it sank into the lava in front of that, so slowly that it didn't count as a fall
     */
    @Test
    public void nobodySinksIntoLavaWithFireworksLeft() {
        for (int seed = 0; seed < 50; seed++) {
            final SwarmSky sky = landsUnderALowRoof(seed);
            assertFalse(seed + ": in the lava with " + sky.fireworks + " fireworks", sky.burnt && sky.fireworks > 0);
        }
    }

    /**
     * It went back down the same hole after every firework, until none was left
     */
    @Test
    public void looksForAnotherPlaceAfterAFall() {
        int most = 0;
        int dead = 0;
        for (int seed = 0; seed < 60; seed++) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, 170, 0.5));
            final int s = seed;
            // pillars, six blocks wide
            sky.ground = (x, z) -> {
                final int h = (Math.floorDiv(x, 6) * 73428767 ^ Math.floorDiv(z, 6) * 912931 ^ s * 19349663) * 0x9E3779B1;
                return 40 + (h >>> 16) % 60;
            };
            sky.fireworks = 640;
            sky.gliding = true;
            sky.motion = new Vec3(1.5, 0, 0);
            bot.connected();
            bot.hear(order(1, 10_000, fly(0, 150, 0, 0)), 0);
            bot.hear(order(2, 10_000, "{\"do\":\"land\"}"), 0);
            int t = 0;
            for (; t < 6000 && bot.busy(); t++) {
                sky.move(bot.tick(sky, t));
            }
            assertFalse("still up after " + t + " ticks, " + seed, bot.busy());
            most = Math.max(most, sky.used);
            dead += sky.health <= 0 ? 1 : 0;
        }
        assertTrue("used " + most, most < 30);
        assertEquals(0, dead);
    }

    /**
     * In front of a steep ridge it went up on one tick and down on the next, until all fireworks were gone
     */
    @Test
    public void getsOverARidgeThatItIsStuckInFrontOf() {
        for (int seed = 0; seed < 40; seed++) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, 110, 0.5));
            final Random r = new Random(seed);
            final double steep = 2 + 3 * r.nextDouble();
            final int s = seed;
            // as rough as a stony peak, and a valley right in front of the bot
            sky.ground = (x, z) -> (int) (Math.min(230, 64 + Math.max(0, x - 30 + 0.02 * z * z) * steep) + ((x * 73428767 ^ z * 912931 ^ s * 19349663) * 0x9E3779B1 >>> 16) % 7);
            sky.gliding = true;
            sky.motion = new Vec3(1.5, 0, 0);
            sky.look = new Vec3(1, 0, 0);
            sky.fireworks = 200;
            bot.connected();
            int t = 0;
            for (; t < 1200 && Math.hypot(sky.pos.x - 250, sky.pos.z) > 30; t++) {
                if (t % 5 == 0) {
                    bot.hear(order(t + 1, t + 40, fly(250, 120, 0, 0)), t);
                }
                sky.move(bot.tick(sky, t));
            }
            assertTrue(seed + ": after " + t + " ticks at " + sky.pos, t < 500);
            assertEquals(seed + ": hit something", 20, sky.health, 0);
        }
    }

    @Test
    public void staysWithAPointThatMovesAtItsOwnSpeed() {
        this.sky.pos = new Vec3(150, 80, 40);
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1.6, 0, 0);
        this.bot.hear(order(1, 10_000, fly(0, 76, 0, 1.6)), 0);
        this.run(0, 300);
        assertTrue("at " + this.sky.pos, this.sky.pos.distanceTo(new Vec3(1.6 * 300, 76, 0)) < 20);
    }

    @Test
    public void turnsAwayFromAWallThatIsInTheWay() {
        this.sky.pos = new Vec3(0, 80, 0);
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1.6, 0, 0);
        this.sky.wall = 100;
        // behind the wall, below the floor and above the roof
        long t = 0;
        for (final double[] at : new double[][]{{400, 80}, {60, -300}, {60, 500}}) {
            this.bot.hear(order(t + 1, 100_000, fly(at[0], at[1], 0, 0)), t);
            this.sky.fireworks = 64;
            this.run(t, t + 600);
            t += 600;
            assertEquals(at[0] + " " + at[1], 0, this.sky.crashes);
            assertTrue(this.sky.gliding);
        }
    }

    @Test
    public void savesUpNoDeadlyFallAlongASlope() {
        // close along the side of a mountain, all the way down. one light touch hurts for as far as it has fallen
        final SwarmSky mountain = new SwarmSky(FLOOR, 400, new Vec3(0, 312, 0));
        mountain.ground = (x, z) -> 300 - x * 3 / 5;
        mountain.gliding = true;
        mountain.motion = new Vec3(1.2, -1.2, 0);
        this.bot.hear(order(1, 10_000, fly(380, 50, 0, 0)), 0);
        double worst = 0;
        for (long t = 0; mountain.pos.y > 70; t++) {
            assertTrue("still at " + mountain.pos, t < 600);
            mountain.move(this.bot.tick(mountain, t));
            if (mountain.pos.y - mountain.ground.applyAsInt((int) mountain.pos.x, 0) < 6) {
                worst = Math.max(worst, mountain.fallen);
            }
        }
        assertTrue("falls " + worst, worst < 15);
        assertEquals(20, mountain.health, 0);
    }

    @Test
    public void theMadeUpSkyCountsAFallAsTheGameDoes() {
        final double[] health = new double[2];
        for (int i = 0; i < 2; i++) {
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 60, 0));
            sky.gliding = true;
            sky.motion = new Vec3(1.2, -1.2, 0);
            final SwarmBot.Move down = new SwarmBot.Move();
            while (!sky.landed) {
                sky.burning = 2;
                // level for a moment on the way, or not
                down.look = i == 0 || Math.abs(sky.pos.y - 40) > 2 ? SwarmPilot.unit(new Vec3(1, -1, 0)) : new Vec3(1, 0, 0);
                sky.move(down);
            }
            health[i] = sky.health;
        }
        assertTrue("in one go " + health[0], health[0] <= 0);
        assertTrue("in two " + health[1], health[1] > 10);
    }

    @Test
    public void landsWhenToldAndWhenThePlannerGoesQuiet() {
        for (final boolean told : new boolean[]{true, false}) {
            final SwarmBotTest other = new SwarmBotTest();
            other.sky.pos = new Vec3(0, 90, 0);
            other.sky.gliding = true;
            other.sky.motion = new Vec3(1.6, 0, 0);
            other.bot.hear(order(1, 40, fly(5000, 90, 0, 0)), 0);
            other.run(0, 41);
            assertTrue(other.bot.busy());
            if (told) {
                other.bot.hear(order(2, 500, "{\"do\":\"land\"}"), 41);
            }
            long t = 41;
            double sinking = 0;
            while (other.bot.busy()) {
                other.sky.move(other.bot.tick(other.sky, t++));
                if (other.sky.gliding) {
                    sinking = other.sky.motion.y;
                }
                assertTrue("still up at " + other.sky.pos, t < 1500);
            }
            assertTrue("hits the ground at " + sinking, sinking > -0.5); // past this, the game counts the fall
            assertEquals(0, other.sky.crashes);
        }
    }

    /**
     * A game that gets through ten ticks a second was still in the air two minutes after everybody was told to land
     */
    @Test
    public void isDownSoonFromHighUp() {
        for (int way = 0; way < 12; way++) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, FLOOR + 230, 0));
            sky.gliding = true;
            sky.motion = SwarmPilot.unit(new Vec3(Math.cos(way * Math.PI / 6), 0.1 - 0.05 * way, Math.sin(way * Math.PI / 6))).scale(0.6 + 0.1 * way);
            bot.connected();
            bot.hear(order(1, 9000, fly(0, 200, 0, 0)), 0);
            bot.hear(order(2, 9000, "{\"do\":\"land\"}"), 0);
            int t = 0;
            double fallen = 0;
            for (; t < 2000 && !sky.landed; t++) {
                sky.move(bot.tick(sky, t));
                fallen = t < 100 ? 0 : Math.max(fallen, sky.fallen);
            }
            assertTrue("way " + way + " takes " + t + " ticks", t < 900);
            assertEquals(20, sky.health, 0);
            assertTrue("way " + way + " falls " + fallen, fallen < 2);
        }
    }

    private void lands(final double x, final double motion, final int fireworks) {
        final SwarmBot bot = new SwarmBot("a", 1);
        final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(x, 110, 0));
        // a lake of lava 300 blocks across, and dry land around it
        sky.ground = (bx, bz) -> Math.hypot(bx, bz) < 150 ? 50 : 65;
        sky.lava = (bx, bz) -> Math.hypot(bx, bz) < 150 ? 64 : Integer.MIN_VALUE;
        sky.gliding = true;
        sky.motion = new Vec3(motion, 0, 0);
        sky.fireworks = fireworks;
        bot.connected();
        bot.hear(order(1, 1000, fly(x, 110, 0, 0)), 0);
        bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        for (int t = 0; t < 2000 && bot.busy(); t++) {
            sky.move(bot.tick(sky, t));
        }
        for (int t = 0; t < 40; t++) {
            sky.move(new SwarmBot.Move());
        }
        assertFalse(bot.busy());
        assertFalse("from " + x + ", " + motion, sky.burnt);
        assertEquals(20, sky.health, 0);
    }

    /**
     * Lava used to count as ground
     */
    @Test
    public void landsBesideALakeOfLavaAndNotInIt() {
        for (int x = -200; x <= 200; x += 20) {
            this.lands(x, 1.5, 64);
            this.lands(x, -0.9, 64);
        }
    }

    @Test
    public void landsOnAnIslandWhenThatIsAllThereIs() {
        this.sky.ground = (x, z) -> Math.hypot(x - 90, z) < 30 ? 65 : 50;
        this.sky.lava = (x, z) -> 64;
        this.sky.pos = new Vec3(0, 75, 0);
        this.sky.gliding = true;
        this.sky.motion = new Vec3(-1.5, 0, 0);
        this.bot.connected();
        this.bot.hear(order(1, 0, fly(0, 80, 0, 0)), 0);
        this.run(1, 1000);
        assertFalse(this.bot.busy());
        assertFalse(this.sky.burnt);
        assertTrue(this.sky.landed && Math.hypot(this.sky.pos.x - 90, this.sky.pos.z) < 30);
    }

    /**
     * Told to land over a lake of lava at y 64, whose shores the sky has. In every direction it may be flying
     */
    private static void landsDry(final SwarmSky shores, final Vec3 from, final int fireworks) {
        for (int way = 0; way < 24; way++) {
            final double heading = way * Math.PI / 12;
            final SwarmBot bot = new SwarmBot("a", 1);
            shores.pos = from;
            shores.motion = new Vec3(1.5 * Math.cos(heading), 0, 1.5 * Math.sin(heading));
            shores.gliding = true;
            shores.landed = false;
            shores.burning = 0;
            shores.fallen = 0;
            shores.fireworks = fireworks;
            bot.connected();
            bot.hear(order(1, 1000, fly(from.x, from.y, from.z, 0)), 0);
            bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
            for (int t = 0; t < 2000 && bot.busy(); t++) {
                shores.move(bot.tick(shores, t));
            }
            for (int t = 0; t < 40; t++) {
                shores.move(new SwarmBot.Move());
            }
            assertFalse(bot.busy());
            assertFalse("way " + way + " ends at " + shores.pos, shores.burnt);
            assertEquals("way " + way, 20, shores.health, 0);
        }
    }

    /**
     * The inside of a cliff used to count as dry ground, and it was nearer than the shore
     */
    @Test
    public void aCliffIsNoGroundForSomebodyBelowItsTop() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
        sky.ground = (x, z) -> x >= 60 ? 120 : x <= -100 ? 65 : 50;
        sky.lava = (x, z) -> x < 60 && x > -100 ? 64 : Integer.MIN_VALUE;
        landsDry(sky, new Vec3(0, 90, 0), 0);
        landsDry(sky, new Vec3(0, 90, 0), 64);
    }

    @Test
    public void dryLandBehindARidgeIsOutOfReachWithoutFireworks() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
        sky.ground = (x, z) -> x >= 60 && x < 70 ? 120 : x >= 70 || x <= -100 ? 65 : 50;
        sky.lava = (x, z) -> x < 60 && x > -100 ? 64 : Integer.MIN_VALUE;
        landsDry(sky, new Vec3(0, 90, 0), 0);
        landsDry(sky, new Vec3(0, 90, 0), 64);
    }

    @Test
    public void aCaveInTheCliffIsOutOfReach() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO) {
            @Override
            public double dryGround(final Vec3 from) {
                return from.x > 65 && from.y > 80 && from.y < 110 ? 80 : super.dryGround(from);
            }
        };
        sky.ground = (x, z) -> x >= 60 ? 120 : x <= -100 ? 65 : 50;
        sky.lava = (x, z) -> x < 60 && x > -100 ? 64 : Integer.MIN_VALUE;
        landsDry(sky, new Vec3(0, 90, 0), 0);
    }

    @Test
    public void climbsOutOfACanyonFullOfLava() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
        sky.ground = (x, z) -> Math.abs(x) >= 50 ? 120 : 50;
        sky.lava = (x, z) -> Math.abs(x) < 50 ? 64 : Integer.MIN_VALUE;
        landsDry(sky, new Vec3(0, 85, 0), 4);
    }

    /**
     * A slope counted as a wall from as soon as it was as high as the bot, and there was nothing else
     */
    @Test
    public void landsOnAHillsideWithoutFireworks() {
        for (final int steep : new int[]{1, 2}) {
            final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
            sky.ground = (x, z) -> x >= 20 ? Math.min(65 + steep * (x - 20), 200) : 50;
            sky.lava = (x, z) -> x < 20 ? 64 : Integer.MIN_VALUE;
            landsDry(sky, new Vec3(0, 90, 0), 0);
            landsDry(sky, new Vec3(0, 90, 0), 2);
            assertTrue("" + sky.used, sky.used <= 2);
        }
    }

    /**
     * It circled above the edge, and came down on the wrong side of it
     */
    @Test
    public void landsOnACliffThatIsHardlyLower() {
        for (final int lower : new int[]{1, 5, 10}) {
            final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
            sky.ground = (x, z) -> x >= 60 ? 90 - lower : x <= -100 ? 65 : 50;
            sky.lava = (x, z) -> x < 60 && x > -100 ? 64 : Integer.MIN_VALUE;
            landsDry(sky, new Vec3(0, 90, 0), 0);
            landsDry(sky, new Vec3(0, 90, 0), 64);
        }
    }

    /**
     * No room for a circle. It flew on until all its fireworks were gone
     */
    @Test
    public void landsOnAStripThatIsTooNarrowForACircle() {
        for (final int wide : new int[]{16, 28, 44}) {
            final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
            sky.ground = (x, z) -> x >= 60 && x < 60 + wide ? 65 : 50;
            sky.lava = (x, z) -> x >= 60 && x < 60 + wide ? Integer.MIN_VALUE : 64;
            landsDry(sky, new Vec3(0, 110, 0), 64);
            // all 24 of them together
            assertTrue(sky.used + " fireworks for " + wide, sky.used <= 24);
        }
    }

    /**
     * The client counts 20 ticks a second, and a server that can't keep up sets that back every 20 ticks of its own. The bot
     * used to drop its order and land each time that was by more than a second
     */
    @Test
    public void aServerThatFallsBehindStopsNobody() {
        for (final int back : new int[]{1, 2, 3, 10, 25, 60, 199}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 150, 0));
            sky.gliding = true;
            sky.motion = new Vec3(1.6, 0, 0);
            bot.connected();
            bot.hear(order(1, 1100, "{\"do\":\"fly\",\"at\":[0,150,0],\"vel\":[1.6,0,0],\"from\":1000}"), 1000);
            long seen = 0;
            for (int i = 0; i < 100; i++) {
                final long clock = 1000 + i - (i < 50 ? 0 : back);
                sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3(1.6 * i, 200, 0), true, false));
                sky.move(bot.tick(sky, clock));
                assertEquals(back + " back, tick " + i, "getting into place", bot.doing());
                for (final String line : bot.lines()) {
                    final JsonObject said = JsonParser.parseString(line).getAsJsonObject();
                    if (said.get("k").getAsString().equals("saw")) {
                        assertEquals("by the server's clock, a tick old", clock - 1, said.get("t").getAsLong());
                        seen = i;
                    }
                }
                assertTrue(back + " back, tick " + i + ": sees nobody", i - seen <= 3);
            }
            assertTrue(back + " back, at " + sky.pos, sky.pos.distanceTo(new Vec3(1.6 * 100, 150, 0)) < 12);
        }
    }

    /**
     * A bot that glides beside a wall used to take the inside of it for dry ground, and pushed against it until its fireworks
     * were gone. In a cave there is no way over it
     */
    @Test
    public void looksForDryGroundOutsideTheStone() {
        for (int x = 0; x <= 60; x += 10) {
            for (final double motion : new double[]{1.4, -1.4}) {
                final SwarmBot bot = new SwarmBot("a", 1);
                final SwarmSky cave = new SwarmSky(FLOOR, ROOF, new Vec3(x, 80, 0));
                // lava up to the wall, and a shore on the other side
                cave.wall = 80;
                cave.lava = (bx, bz) -> bx > -40 ? 40 : Integer.MIN_VALUE;
                cave.gliding = true;
                cave.motion = new Vec3(motion, 0, 0);
                bot.connected();
                bot.hear(order(1, 5000, fly(x, 80, 0, 0)), 0);
                bot.hear(order(2, 5000, "{\"do\":\"land\"}"), 0);
                for (int t = 0; t < 1200 && bot.busy(); t++) {
                    cave.move(bot.tick(cave, t));
                }
                assertFalse("from " + x + ", " + motion + " at " + cave.pos, bot.busy());
                assertTrue("from " + x + ", " + motion + " at " + cave.pos, cave.landed && cave.pos.x < -40);
                assertFalse(cave.burnt);
                assertEquals(20, cave.health, 0);
            }
        }
    }

    /**
     * There can be a wall on the way to a dry spot as well
     */
    @Test
    public void looksForAnotherSpotWhenItCannotGetToOne() {
        final SwarmBot bot = new SwarmBot("a", 1);
        final SwarmSky cave = new SwarmSky(FLOOR, ROOF, new Vec3(0, 80, 0));
        // straight ahead dry land, behind a wall of stone up to the roof, and to the other side a shore further off
        cave.ground = (bx, bz) -> bx >= 40 && bx < 44 ? 200 : Integer.MIN_VALUE;
        cave.lava = (bx, bz) -> bx > -60 && bx < 40 ? 40 : Integer.MIN_VALUE;
        cave.gliding = true;
        cave.motion = new Vec3(1.4, 0, 0);
        bot.connected();
        bot.hear(order(1, 5000, fly(0, 80, 0, 0)), 0);
        bot.hear(order(2, 5000, "{\"do\":\"land\"}"), 0);
        for (int t = 0; t < 3000 && bot.busy(); t++) {
            cave.move(bot.tick(cave, t));
        }
        assertFalse("at " + cave.pos, bot.busy());
        assertTrue("at " + cave.pos, cave.landed && cave.pos.x < -60);
        assertFalse(cave.burnt);
    }

    /**
     * Magma and powder snow are dry, but nobody moves a player away once it has landed
     */
    @Test
    public void landsWhereItDoesNotHurtUnlessItHurtsEverywhere() {
        for (final int size : new int[]{60, 1_000_000}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 80, 0));
            sky.hot = (x, z) -> Math.hypot(x, z) < size;
            sky.gliding = true;
            sky.motion = new Vec3(1.5, 0, 0);
            bot.connected();
            bot.hear(order(1, 1000, fly(0, 80, 0, 0)), 0);
            bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
            for (int t = 0; t < 1000 && bot.busy(); t++) {
                sky.move(bot.tick(sky, t));
            }
            assertTrue("at " + sky.pos, sky.landed);
            assertEquals("at " + sky.pos, size > 60, sky.hurts(sky.pos));
            // magma does nothing to whoever sneaks, so there it doesn't let go
            assertEquals(size > 60, bot.busy());
            assertEquals(size > 60, bot.tick(sky, 1000).sneak);
        }
    }

    /**
     * Magma and fire in patches everywhere, so wherever it comes down some of the ground hurts
     */
    @Test
    public void walksOffGroundThatHurts() {
        int walks = 0;
        for (int i = 0; i < 80; i++) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(i * 1.7, 80, i * 0.9));
            sky.ground = (x, z) -> (int) FLOOR + 4;
            sky.hot = (x, z) -> Math.floorMod(x, 13) < 9 && Math.floorMod(z, 13) < 9;
            sky.magma = i % 2 == 0;
            sky.gliding = true;
            sky.motion = new Vec3(1.5, 0, 0);
            bot.connected();
            bot.hear(order(1, 2000, fly(0, 80, 0, 0)), 0);
            bot.hear(order(2, 2000, "{\"do\":\"land\"}"), 0);
            boolean walked = false;
            for (int t = 0; t < 1500 && bot.busy(); t++) {
                final SwarmBot.Move move = bot.tick(sky, t);
                walked |= move.walk;
                sky.move(move);
            }
            walks += walked ? 1 : 0;
            assertFalse(i + " at " + sky.pos, bot.busy() || sky.hurts(sky.pos));
            assertTrue(i + " hurt for " + sky.scorched, !sky.magma || sky.scorched < 10);
            assertEquals(20, sky.health, 0);
        }
        assertTrue("only " + walks, walks > 20);
    }

    /**
     * A shelf of magma with a wall on one side and a drop on the other. The good ground below is no way out, that along the shelf is
     */
    @Test
    public void walksNeitherOverAnEdgeNorIntoAWall() {
        for (final boolean out : new boolean[]{true, false}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, FLOOR + 20, 0.5));
            sky.ground = (x, z) -> x > 2 ? (int) FLOOR + 30 : x < -2 ? (int) FLOOR + 5 : (int) FLOOR + 20;
            sky.hot = (x, z) -> Math.abs(x) <= 2 && (!out || z < 6);
            sky.landed = true;
            bot.connected();
            bot.hear(order(1, 1000, fly(0, 80, 0, 0)), 0);
            bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
            for (int t = 0; t < 700 && bot.busy(); t++) {
                sky.move(bot.tick(sky, t));
                assertEquals("at " + sky.pos, FLOOR + 20, sky.pos.y, 0.1);
            }
            assertEquals("at " + sky.pos, out, !sky.hurts(sky.pos));
            assertEquals(!out, bot.busy());
            assertEquals(0, sky.scorched);
        }
    }

    /**
     * A server that stalls just then says nothing about the end of the glide. Afterwards it puts the player back to where it was
     * in the air, still gliding. Let go before that, it falls
     */
    @Test
    public void landsAgainWhenTheServerPutsItBackIntoTheAir() {
        for (final int stall : new int[]{5, 40, 100, 300}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 80, 0));
            sky.ground = (x, z) -> (int) FLOOR + 4;
            sky.gliding = true;
            sky.silent = true;
            sky.motion = new Vec3(1.5, 0, 0);
            bot.connected();
            bot.hear(order(1, 3000, fly(0, 80, 0, 0)), 0);
            bot.hear(order(2, 3000, "{\"do\":\"land\"}"), 0);
            int t = 0;
            for (; t < 1500 && !sky.onGround(); t++) {
                sky.move(bot.tick(sky, t));
            }
            for (int i = 0; i < stall; i++, t++) {
                sky.move(bot.tick(sky, t));
                assertTrue("let go " + i + " ticks into the stall", bot.busy());
            }
            sky.silent = false;
            sky.landed = false;
            sky.pos = sky.pos.add(-12, 60, 0);
            sky.motion = new Vec3(0.6, -0.2, 0);
            for (final int end = t + 1500; t < end && bot.busy(); t++) {
                sky.move(bot.tick(sky, t));
            }
            assertTrue("at " + sky.pos, !bot.busy() && sky.onGround() && !sky.gliding);
            assertEquals(20, sky.health, 0);
        }
    }

    /**
     * The next packet puts the clock right again, and then the bot mustn't be ahead of where it was told to be
     */
    @Test
    public void aPacketThatComesLateChangesNothing() {
        for (final int late : new int[]{3, 10, 25, 60}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 150, 0));
            sky.gliding = true;
            sky.motion = new Vec3(1.6, 0, 0);
            bot.connected();
            bot.hear(order(1, 1200, "{\"do\":\"fly\",\"at\":[0,150,0],\"vel\":[1.6,0,0],\"from\":1000}"), 1000);
            for (int i = 0; i < 160; i++) {
                sky.move(bot.tick(sky, 1000 + i - (i >= 50 && i < 70 ? late : 0)));
                assertEquals("getting into place", bot.doing());
            }
            assertTrue(late + " late, at " + sky.pos, sky.pos.distanceTo(new Vec3(1.6 * 160, 150, 0)) < 12);
        }
    }

    /**
     * The first touch isn't the end of it. Whoever lets go then slides on for a block or two, and here that's over an edge
     */
    @Test
    public void slidesOffNoLedgeAfterItTouchedDown() {
        for (int way = 0; way < 24; way++) {
            final double heading = way * Math.PI / 12;
            for (double speed = 0.2; speed < 1.5; speed += 0.2) {
                final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, 100.1, 0.5));
                sky.ground = (x, z) -> Math.abs(x) <= 2 && Math.abs(z) <= 2 ? 100 : 70;
                sky.motion = new Vec3(speed * Math.cos(heading), -0.15, speed * Math.sin(heading));
                final float health = lands(sky);
                assertEquals("way " + way + " at " + speed + " ends at " + sky.pos, 20, health, 0);
            }
        }
    }

    @Test
    public void glidesOnWhenItWentOverAnEdgeAfterAll() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, 110, 0));
        sky.ground = (x, z) -> 70;
        sky.motion = new Vec3(0.3, -0.1, 0);
        final SwarmBot bot = new SwarmBot("a", 1);
        bot.connected();
        bot.hear(order(1, 1000, fly(0, 110, 0, 0)), 0);
        bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        sky.gliding = false;
        for (int t = 0; t < 2000 && bot.busy(); t++) {
            sky.move(bot.tick(sky, t));
        }
        assertFalse(bot.busy());
        for (int t = 0; t < 60; t++) {
            sky.move(new SwarmBot.Move());
        }
        assertEquals(20, sky.health, 0);
    }

    /**
     * Rough hills are full of steps, and whoever runs into the side of one at full speed loses most of that in health
     */
    @Test
    public void slowsDownBeforeAStepInTheSlope() {
        float least = 20;
        float lost = 0;
        for (int i = 0; i < 200; i++) {
            final double heading = i * 2.4;
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(i * 37, 0, i * 53));
            sky.ground = (x, z) -> (int) (90 + 16 * Math.sin(x / 17.0) * Math.cos(z / 13.0) + 4 * Math.sin(x / 5.0 + z / 7.0) + 2 * Math.sin(x * 1.3) * Math.sin(z * 1.7));
            sky.pos = sky.pos.add(0, 116, 0);
            sky.motion = new Vec3(1.5 * Math.cos(heading), 0, 1.5 * Math.sin(heading));
            final float health = lands(sky);
            least = Math.min(least, health);
            lost += 20 - health;
        }
        assertTrue(least + " " + lost, least >= 17 && lost < 30);
    }

    /**
     * It was told to land in the middle of a firework, in a hollow with walls close by, and at times with a low roof on it.
     * It only used to brake once the firework was over, and that was too late
     */
    @Test
    public void brakesWhileAFireworkStillBurns() {
        float lost = 0;
        for (int i = 0; i < 600; i++) {
            final Random random = new Random(i);
            final int[] wide = new int[8];
            final int[] high = new int[8];
            for (int side = 0; side < 8; side++) {
                wide[side] = 3 + random.nextInt(9);
                high[side] = random.nextInt(4) == 0 ? 0 : 1 + random.nextInt(12);
            }
            final double heading = random.nextDouble() * 2 * Math.PI;
            final double speed = 0.9 + 0.7 * random.nextDouble();
            final SwarmSky sky = new SwarmSky(FLOOR, i % 2 == 0 ? 400 : 104 + 5 * random.nextDouble(), new Vec3(0.5, 101.2 + 2 * random.nextDouble(), 0.5));
            sky.ground = (x, z) -> {
                final int side = Math.floorMod((int) Math.floor(Math.atan2(z, x) / (Math.PI / 4)), 8);
                return Math.hypot(x, z) < wide[side] ? 100 : 100 + high[side];
            };
            sky.motion = new Vec3(speed * Math.cos(heading), -0.6 * random.nextDouble(), speed * Math.sin(heading));
            sky.burning = 1 + random.nextInt(12);
            if (SwarmAir.clearTicks(sky.pos, sky.motion, SwarmPilot.unit(sky.motion), true, sky) >= 3) {
                final float health = lands(sky);
                assertTrue(i + " has " + health, health >= 15);
                lost += 20 - health;
            }
        }
        assertTrue("" + lost, lost < 60);
    }

    /**
     * Without speed there's no way up any more. Whoever looks up then drops like a stone, and level it floats down
     */
    @Test
    public void floatsDownWhenItHasNoSpeedLeft() {
        for (int way = 0; way < 8; way++) {
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0.5, 113, 0.5));
            // a shaft
            sky.ground = (x, z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? 90 : 130;
            sky.motion = new Vec3(0.05 * Math.cos(way * Math.PI / 4), -0.1, 0.05 * Math.sin(way * Math.PI / 4));
            final float health = lands(sky);
            assertTrue("way " + way + " has " + health, health >= 17);
        }
    }

    /**
     * @return the health that it has left, a while after it let go
     */
    private static float lands(final SwarmSky sky) {
        final SwarmBot bot = new SwarmBot("a", 1);
        sky.gliding = true;
        sky.fireworks = 0;
        bot.connected();
        bot.hear(order(1, 1000, fly(0, 110, 0, 0)), 0);
        bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        for (int t = 0; t < 2000 && bot.busy(); t++) {
            sky.move(bot.tick(sky, t));
        }
        assertFalse(bot.busy());
        for (int t = 0; t < 40; t++) {
            sky.move(new SwarmBot.Move());
        }
        return sky.health;
    }

    @Test
    public void landsRightThereInADryValley() {
        final SwarmSky sky = new SwarmSky(FLOOR, 400, Vec3.ZERO);
        sky.ground = (x, z) -> Math.abs(x) >= 30 ? 160 : 65;
        landsDry(sky, new Vec3(0, 90, 0), 64);
        assertEquals(0, sky.used);
        assertTrue("" + sky.pos, Math.hypot(sky.pos.x, sky.pos.z) < 40);
    }

    /**
     * It used to be blind, and without fireworks, until the clock was back where it had been
     */
    @Test
    public void goesOnWhenTheClockStartsSomewhereElse() {
        this.sky.pos = new Vec3(0, 80, 0);
        this.sky.gliding = true;
        this.bot.connected();
        this.bot.hear(order(1, 5100, fly(500, 90, 0, 1.6)), 5000);
        this.sky.others = Collections.singletonList(new SwarmBot.Other("runner", new Vec3(100, 80, 0), true, false));
        this.run(5000, 5010);
        this.lines("saw");
        final int used = this.sky.used;
        this.run(100, 102);
        this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":2,\"t\":102,\"until\":1000,\"job\":\"1\",\"act\":{\"do\":\"fly\",\"at\":[500,90,0],\"vel\":[1.6,0,0],\"from\":102}}", 102);
        this.sky.others = Collections.singletonList(new SwarmBot.Other("runner", new Vec3(101, 80, 0), true, false));
        this.run(102, 160);
        assertTrue(this.sky.used > used);
        assertFalse(this.lines("saw").isEmpty());
        assertTrue(this.sky.gliding);
    }

    @Test
    public void saysHowOldASightingIs() {
        this.bot.connected();
        for (long t = 100; t < 120; t++) {
            // the server sends a place every other tick
            this.sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3((t / 2) * 2, 80, 0), true, false));
            this.bot.tick(this.sky, t);
        }
        final List<JsonObject> saw = this.lines("saw");
        assertEquals(10, saw.size());
        for (int i = 0; i < saw.size(); i++) {
            assertEquals(99 + 2 * i, saw.get(i).get("t").getAsLong());
            assertEquals(100 + 2 * i, saw.get(i).getAsJsonArray("p").get(0).getAsDouble(), 0);
        }
    }

    /**
     * Each hit is told once, by whoever sees it, also when nobody moves
     */
    @Test
    public void saysOnceWhoIsHurt() {
        this.bot.connected();
        for (long t = 100; t < 130; t++) {
            // red for ten ticks from 105 on, and again from 117 on
            final int red = (int) Math.max(0, t < 105 ? 0 : t < 117 ? 115 - t : 127 - t);
            this.sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3(5, 80, 0), false, false, red));
            this.bot.tick(this.sky, t);
            final List<JsonObject> saw = this.lines("saw");
            assertEquals("" + t, t == 105 || t == 117 || (t - 100) % 10 == 0 ? 1 : 0, saw.size());
            for (final JsonObject s : saw) {
                assertEquals("" + t, t == 105 || t == 117, s.has("hurt"));
            }
        }
    }

    @Test
    public void aNewSightDelayCountsFromTheNextSighting() {
        this.bot.connected();
        for (long t = 100; t < 104; t++) {
            this.bot.sightDelay(t < 102 ? 1 : 0);
            this.sky.others = Collections.singletonList(new SwarmBot.Other("r", new Vec3(t, 80, 0), true, false));
            this.bot.tick(this.sky, t);
        }
        assertEquals(Arrays.asList(99L, 100L, 102L, 103L), this.lines("saw").stream().map(l -> l.get("t").getAsLong()).collect(Collectors.toList()));
    }

    @Test
    public void hitsOnlyWhoItWasToldToAndNotOnEveryTick() {
        this.sky.pos = new Vec3(0, 80, 0);
        this.sky.gliding = true;
        this.bot.hear(order(1, 1000, "{\"do\":\"meet\",\"other\":\"r\",\"at\":[2,80,0],\"vel\":[0,0,0],\"from\":0}"), 0);
        final List<Long> hits = new ArrayList<>();
        for (long t = 0; t < 26; t++) {
            this.sky.others = Arrays.asList(new SwarmBot.Other("friend", this.sky.pos, true, true), new SwarmBot.Other("r", this.sky.pos, true, true));
            final SwarmBot.Move move = this.bot.tick(this.sky, t);
            if (move.hit != null) {
                assertEquals("r", move.hit);
                hits.add(t);
                if (hits.size() == 3) {
                    this.bot.touched("r", t);
                }
            }
        }
        // again soon after a miss, but not while the last one still protects it
        assertEquals(Arrays.asList(0L, 5L, 10L, 23L), hits);
        // and nobody at all on the way to a place
        this.bot.hear(order(2, 1000, fly(0, 80, 0, 0)), 26);
        for (long t = 26; t < 60; t++) {
            assertNull(this.bot.tick(this.sky, t).hit);
        }
    }

    @Test
    public void catchesAPlayerThatIsSlower() {
        // blocks per tick, and 0 for one that glides without fireworks
        for (final double speed : new double[]{0.5, 1, 1.5, 0}) {
            final SwarmBotTest other = new SwarmBotTest();
            other.sky.pos = new Vec3(-60, 84, 10);
            other.sky.gliding = true;
            other.sky.motion = new Vec3(1.6, 0, 0);
            other.sky.fireworks = 640;
            other.bot.hear(order(1, 10_000, "{\"do\":\"meet\",\"other\":\"r\",\"at\":[0,110,0],\"vel\":[0,0,0],\"from\":0}"), 0);
            final List<Vec3> trail = new ArrayList<>();
            Vec3 at = new Vec3(0, 110, 0);
            Vec3 motion = new Vec3(speed == 0 ? 1.2 : speed, 0, 0);
            long caught = -1;
            for (long t = 0; t < 900 && caught < 0; t++) {
                trail.add(at);
                // the server sends every second place, and it's a tick old by then
                final Vec3 seen = trail.get((int) Math.max(0, t - 1 - t % 2));
                other.sky.others = Collections.singletonList(new SwarmBot.Other("r", seen, true, seen.distanceTo(other.sky.pos) < 3));
                final SwarmBot.Move move = other.bot.tick(other.sky, t);
                if (move.hit != null && at.distanceTo(other.sky.pos) < 6) {
                    caught = t;
                }
                other.sky.move(move);
                if (speed == 0) {
                    motion = SwarmAir.glide(motion, new Vec3(1, 0, 0), false);
                }
                at = at.add(motion);
            }
            assertTrue("never caught at " + speed + ", the player is at " + at + " and the bot at " + other.sky.pos, caught > 0);
            assertEquals(0, other.sky.crashes);
        }
    }

    @Test
    public void oldBrokenAndStrangeOrdersChangeNothing() {
        assertTrue(this.bot.hear(order(5, 1000, fly(0, 80, 0, 0)), 0));
        assertTrue(this.bot.hear(order(4, 1000, "{\"do\":\"land\"}"), 0));
        assertTrue(this.bot.hear(order(6, 1000, fly(0, 80, 0, 0)).replace("\"a\"", "\"b\""), 0));
        assertTrue(this.bot.hear("{\"k\":\"party\"}", 0));
        for (final String line : new String[]{"", "{", "[]", "{}", "null", "{\"k\":\"order\",\"bot\":\"a\"}", order(9, 1000, "{\"do\":\"fly\"}"), order(9, 1000, fly(1e30, 80, 0, 0))}) {
            assertFalse(line, this.bot.hear(line, 0));
        }
        assertEquals("getting into place", this.bot.doing());
        assertTrue(this.lines("cannot").isEmpty());
        assertTrue(this.bot.hear(order(10, 1000, "{\"do\":\"fish\"}"), 0));
        final List<JsonObject> cannot = this.lines("cannot");
        assertEquals(1, cannot.size());
        assertEquals(10, cannot.get(0).get("n").getAsLong());
        assertEquals("getting into place", this.bot.doing());
    }

    @Test
    public void saysSoWhenItCannotFly() {
        this.sky.elytra = 0;
        this.bot.hear(order(1, 1000, fly(0, 80, 0, 0)), 0);
        assertFalse(this.bot.tick(this.sky, 0).jump);
        assertFalse(this.bot.busy());
        assertEquals("no elytra on", this.lines("cannot").get(0).get("why").getAsString());
        // the game never uses up the last point of an elytra, and won't glide on it. it used to jump up and down for good
        this.sky.elytra = 1;
        this.bot.hear(order(2, 1000, fly(0, 80, 0, 0)), 0);
        assertFalse(this.bot.tick(this.sky, 0).jump);
        assertFalse(this.bot.busy());
        assertEquals("elytra worn out", this.lines("cannot").get(0).get("why").getAsString());
    }

    @Test
    public void staysAfloatWhenThereIsOnlySea() {
        final SwarmSky ocean = new SwarmSky(30, 320, new Vec3(0, 90, 0));
        ocean.sea = 62.9;
        ocean.gliding = true;
        ocean.motion = new Vec3(1, 0, 0);
        this.bot.hear(order(1, 1000, fly(0, 90, 0, 0)), 0);
        this.bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        int longest = 0;
        long t = 0;
        for (; t < 6000; t++) {
            ocean.move(this.bot.tick(ocean, t));
            longest = Math.max(longest, ocean.held);
        }
        assertTrue("its breath lasts 300 ticks, and it held it for " + longest, longest < 100);
        assertTrue("it is at " + ocean.pos, ocean.pos.y > 60);
        assertFalse("a glide that goes on wears the elytra out", ocean.gliding);
        // with fireworks it could fly on, to nowhere
        ocean.fireworks = 64;
        for (final long until = t + 2000; t < until; t++) {
            ocean.move(this.bot.tick(ocean, t));
        }
        assertEquals(64, ocean.fireworks);
        assertFalse(ocean.gliding);
        // and from there it can still take off
        ocean.fireworks = 64;
        this.bot.hear(order(3, t + 1000, fly(ocean.pos.x, 100, 0, 0)), t);
        for (final long until = t + 400; t < until; t++) {
            ocean.move(this.bot.tick(ocean, t));
        }
        assertTrue("it is at " + ocean.pos, ocean.gliding && ocean.pos.y > 80);
        // worn out it can't, and floats
        ocean.elytra = 1;
        ocean.gliding = false;
        ocean.motion = Vec3.ZERO;
        ocean.pos = new Vec3(0, 50, 0);
        this.bot.hear(order(4, t + 1000, fly(0, 100, 0, 0)), t);
        for (final long until = t + 2000; t < until; t++) {
            ocean.move(this.bot.tick(ocean, t));
        }
        assertTrue("it is at " + ocean.pos, ocean.pos.y > 60 && ocean.held < 100);
        // whenever it's told to fly, or to go somewhere it can't
        for (int i = 0; i < 60; i++, t++) {
            this.bot.hear(order(5 + i, t + 1000, i % 2 == 0 ? fly(0, 100, 0, 0) : "{\"do\":\"travel\",\"to\":[900,70,0],\"dim\":\"minecraft:the_end\"}"), t);
            for (final long until = t + 60; t < until; t++) {
                ocean.move(this.bot.tick(ocean, t));
            }
            assertTrue(this.bot.busy());
        }
        assertTrue("it is at " + ocean.pos, ocean.pos.y > 60 && ocean.held < 100);
    }

    @Test
    public void standsInWaterThatIsShallow() {
        final SwarmSky pond = new SwarmSky(30, 320, new Vec3(0, 40, 0));
        pond.sea = 30.9;
        pond.gliding = true;
        pond.motion = new Vec3(1, 0, 0);
        this.bot.hear(order(1, 1000, fly(0, 90, 0, 0)), 0);
        this.bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        for (long t = 0; t < 8000 && this.bot.busy(); t++) {
            pond.move(this.bot.tick(pond, t));
        }
        assertFalse(this.bot.busy());
    }

    /**
     * Down in circles as gently as ever it was worn out halfway, and fell from there
     */
    @Test
    public void isDownBeforeItsElytraIsWornOut() {
        for (final int[] from : new int[][]{{60, 12}, {100, 15}, {180, 20}, {250, 30}}) {
            for (int way = 0; way < 12; way++) {
                final SwarmBot bot = new SwarmBot("a", 1);
                final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, FLOOR + from[0], 0));
                sky.gliding = true;
                sky.motion = SwarmPilot.unit(new Vec3(Math.cos(way * Math.PI / 6), 0.1 - 0.05 * way, Math.sin(way * Math.PI / 6))).scale(0.6 + 0.1 * way);
                sky.elytra = from[1];
                sky.wear = 20;
                sky.fireworks = way % 2 * 20;
                bot.connected();
                bot.hear(order(1, 9000, fly(0, 200, 0, 0)), 0);
                bot.hear(order(2, 9000, "{\"do\":\"land\"}"), 0);
                for (int t = 0; t < 2000 && (sky.gliding || !sky.landed); t++) {
                    sky.move(bot.tick(sky, t));
                }
                assertTrue(from[0] + " up with " + from[1] + " left, way " + way + ": health " + sky.health, sky.landed && sky.health == 20);
            }
        }
    }

    /**
     * With Unbreaking there is time for the gentle way down. Out of a dive that nobody needed it touched the top of a pillar, and
     * fell as far as all of the dive
     */
    @Test
    public void divesOnlyWhenItsElytraDoesNotLast() {
        for (int level = 0; level <= 3; level += 3) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, FLOOR + 180, 0));
            sky.gliding = true;
            sky.motion = new Vec3(1, 0, 0);
            sky.elytra = 20;
            sky.unbreaking = level;
            sky.wear = 20 * (level + 1);
            bot.connected();
            bot.hear(order(1, 9000, fly(0, 200, 0, 0)), 0);
            bot.hear(order(2, 9000, "{\"do\":\"land\"}"), 0);
            double deepest = 0;
            for (int t = 0; t < 4000 && (sky.gliding || !sky.landed); t++) {
                sky.move(bot.tick(sky, t));
                deepest = Math.max(deepest, sky.fallen);
            }
            assertTrue(sky.landed && sky.health == 20);
            assertEquals("falls " + deepest, level == 0, deepest > 5);
        }
    }

    /**
     * It used to press jump on every other tick there, which never got it out of the water
     */
    @Test
    public void takesOffOutOfWaterThatIsShallow() {
        for (final double deep : new double[]{0.3, 0.9, 1.4, 1.9, 5.9}) {
            final SwarmBot bot = new SwarmBot("a", 1);
            final SwarmSky pond = new SwarmSky(30, 320, new Vec3(0, 30, 0));
            pond.sea = 30 + deep;
            pond.landed = true;
            bot.connected();
            bot.hear(order(1, 1000, fly(0, 90, 0, 0)), 0);
            int t = 0;
            for (; t < 400 && !(pond.gliding && pond.pos.y > 60); t++) {
                pond.move(bot.tick(pond, t));
            }
            assertTrue(deep + " deep: at " + pond.pos + " after " + t, t < 200);
        }
    }

    @Test
    public void waitsForTheLandToLoadBeforeItLands() {
        this.sky.pos = new Vec3(0, 110, 0);
        this.sky.motion = Vec3.ZERO;
        this.bot.cutOff();
        long t = 0;
        for (; t < 200; t++) {
            this.bot.tick(this.sky, t); // the game doesn't move it yet
        }
        for (; t < 4000 && this.bot.busy(); t++) {
            this.sky.move(this.bot.tick(this.sky, t));
        }
        assertTrue(this.sky.landed && !this.bot.busy());
        assertEquals(20, this.sky.health, 0);
    }

    /**
     * The game goes on for that long, with somebody who touched the ground but still glides
     */
    @Test
    public void holdsOnUntilAServerThatStallsHasEndedTheGlide() {
        this.sky.gliding = true;
        this.sky.landed = true;
        this.bot.hear(order(1, 1000, fly(0, 80, 0, 0)), 0);
        this.bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        for (long t = 0; t < 200; t++) {
            assertTrue(this.bot.tick(this.sky, t).sneak); // nothing moves
        }
        // it slips off, and there is still a landing to finish
        this.sky.landed = false;
        this.sky.pos = new Vec3(0, 90, 0);
        this.sky.motion = new Vec3(0.5, 0, 0);
        for (long t = 200; t < 4000 && this.bot.busy(); t++) {
            this.sky.move(this.bot.tick(this.sky, t));
        }
        assertTrue(this.sky.landed && !this.sky.gliding && !this.bot.busy());
        assertEquals(20, this.sky.health, 0);
    }

    @Test
    public void landsWhenItIsBackAfterItWasCutOff() {
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1, 0, 0);
        this.bot.cutOff(); // and no word from a planner
        for (long t = 0; t < 4000 && this.bot.busy(); t++) {
            this.sky.move(this.bot.tick(this.sky, t));
        }
        assertTrue(this.sky.landed && !this.sky.gliding && !this.bot.busy());
        assertEquals(20, this.sky.health, 0);
        // on its feet already, it lets go
        final SwarmBot other = new SwarmBot("a", 0);
        other.cutOff();
        other.tick(this.sky, 0);
        assertFalse(other.busy());
    }

    @Test
    public void startsCountingAgainWithANewConnection() {
        this.bot.hear(order(50, 1000, fly(0, 80, 0, 0)), 0);
        this.bot.connected();
        assertTrue("keeps flying meanwhile", this.bot.busy());
        assertEquals(1, this.lines("hello").size());
        this.bot.hear(order(1, 1000, fly(0, 110, 0, 0)), 0);
        bot.hear(order(2, 1000, "{\"do\":\"land\"}"), 0);
        assertEquals("landing", this.bot.doing());
    }
}
