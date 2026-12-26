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
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwarmTripTest {

    private static final double FLOOR = 64;
    private static final SwarmPlace NETHER = new SwarmPlace("test", "minecraft:the_nether", true);

    private final SwarmBot bot = new SwarmBot("a", 1);
    private final SwarmSky sky = new SwarmSky(FLOOR, 400, new Vec3(0, FLOOR, 0));
    private final List<JsonObject> said = new ArrayList<>();
    private long now = 1000;
    private long n = 1;

    /**
     * The planner says the same thing again four times a second, and an order is good for two seconds
     */
    private void run(final int ticks, final String act) {
        for (int i = 0; i < ticks; i++) {
            if (act != null && i % 5 == 0) {
                assertTrue(this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + this.n++ + ",\"t\":" + this.now + ",\"until\":" + (this.now + 40) + ",\"job\":\"1\",\"act\":" + act + "}", this.now));
            }
            this.sky.move(this.bot.tick(this.sky, this.now++));
            this.bot.lines().forEach(l -> this.said.add(JsonParser.parseString(l).getAsJsonObject()));
        }
    }

    private static String travel(final double x, final double y, final double z, final String more) {
        return "{\"do\":\"travel\",\"to\":[" + x + "," + y + "," + z + "]" + more + "}";
    }

    private List<JsonObject> lines(final String kind) {
        return this.said.stream().filter(l -> l.get("k").getAsString().equals(kind)).collect(Collectors.toList());
    }

    private String why() {
        final List<JsonObject> cannot = this.lines("cannot");
        assertEquals(1, cannot.size());
        return cannot.get(0).get("why").getAsString();
    }

    private String stage() {
        final List<JsonObject> states = this.lines("state");
        return states.get(states.size() - 1).get("trip").getAsString();
    }

    private double left(final double x, final double z) {
        return Math.hypot(this.sky.pos.x - x, this.sky.pos.z - z);
    }

    @Test
    public void takesOffLetsThePathfinderFlyAndCirclesAtTheEnd() {
        this.sky.fireworks = 200;
        this.bot.connected();
        this.run(100, travel(3000, 200, 400, ""));
        assertEquals("way", this.stage());
        this.run(2400, travel(3000, 200, 400, ""));
        assertEquals(1, this.sky.routesAsked);
        assertEquals("there", this.stage());
        assertTrue("at " + this.sky.pos, this.left(3000, 400) < 40 && Math.abs(this.sky.pos.y - 200) < 30 && this.sky.gliding);
        assertNull("the pathfinder would land there", this.sky.route);
        assertEquals(20, this.sky.health, 0);
        assertTrue(this.lines("cannot").isEmpty());
        // what is ahead was shown on the way, and nothing any more
        final List<JsonObject> routes = this.lines("route");
        assertEquals(48, routes.get(0).getAsJsonArray("at").size());
        assertEquals(0, routes.get(routes.size() - 1).getAsJsonArray("at").size());
    }

    /**
     * Where real bots took off at the foot of a mountain. The pathfinder had them a few blocks up, glided on, and hit the
     * slope 110 blocks further on
     */
    @Test
    public void climbsClearOfAMountainBeforeThePathfinderFlies() {
        for (int way = 0; way < 16; way++) {
            final SwarmTripTest it = new SwarmTripTest();
            final double angle = way * Math.PI / 8;
            final double x = Math.cos(angle);
            final double z = Math.sin(angle);
            it.sky.fireworks = 600;
            it.sky.coasts = 100;
            it.sky.pos = new Vec3(0.5, 88, 0.5);
            it.sky.ground = (a, b) -> {
                final double on = a * x + b * z; // towards where it goes
                return (int) (88 + Math.max(0, on - 60) * (on < 120 ? 0.2 : 0.55) - (on < 120 ? 0 : 21) - Math.max(0, on - 300));
            };
            double risen = Double.NaN;
            for (int i = 0; i < 4000 && !it.stageIs("there"); i++) {
                it.run(1, travel(1000 * x, 200, 1000 * z, ""));
                if (Double.isNaN(risen) && it.stageIs("way")) {
                    risen = it.sky.pos.y - 88;
                }
            }
            assertTrue(way + " at " + it.sky.pos, it.stageIs("there"));
            assertTrue(way + ": " + risen, risen >= 48);
            assertEquals(way + " after " + risen, 20, it.sky.health, 0);
            assertEquals(1, it.sky.routesAsked);
        }
    }

    @Test
    public void glidesClearOfAnyMountainAfterTheHandOver() {
        for (int seed = 0; seed < 200; seed++) {
            final Random r = new Random(seed);
            final SwarmTripTest it = new SwarmTripTest();
            it.sky.ground = (x, z) -> (int) (78 + 46 * Math.sin(x / 97.0) * Math.cos(z / 83.0) + 34 * Math.sin(x / 41.0 + z / 57.0) + 14 * Math.sin(z / 19.0));
            final int x = r.nextInt(6000) - 3000;
            final int z = r.nextInt(6000) - 3000;
            it.sky.pos = new Vec3(x + 0.5, Math.max(FLOOR, it.sky.ground.applyAsInt(x, z)) + 1, z + 0.5);
            it.sky.fireworks = 600;
            it.sky.coasts = 100;
            it.sky.searchTicks = 10 + r.nextInt(40);
            final double way = r.nextDouble() * 2 * Math.PI;
            it.run(300, travel(x + 3000 * Math.cos(way), 200, z + 3000 * Math.sin(way), ""));
            assertEquals("way", it.stage());
            assertEquals(seed + " at " + it.sky.pos, 20, it.sky.health, 0);
        }
    }

    private boolean stageIs(final String stage) {
        final List<JsonObject> states = this.lines("state");
        return !states.isEmpty() && states.get(states.size() - 1).has("trip") && this.stage().equals(stage);
    }

    /**
     * A wall that never ends is no reason to climb for ever
     */
    @Test
    public void letsThePathfinderTryWhenItNeverGetsClear() {
        this.sky.fireworks = 600;
        this.sky.wall = 100;
        this.sky.ground = (x, z) -> 64;
        this.run(700, travel(3000, 90, 0, ""));
        assertEquals(1, this.sky.routesAsked);
    }

    /**
     * In a cave it circled against the roof for half a minute, asked for a route, and did the same for another half
     */
    @Test
    public void climbsNoFurtherThanARoof() {
        for (int high = 12; high <= 72; high += 4) {
            final SwarmTripTest it = new SwarmTripTest();
            it.sky.fireworks = 200;
            it.sky.roof = FLOOR + high;
            int ticks = 0;
            for (; ticks < 2000 && !it.stageIs("way"); ticks++) {
                it.run(1, travel(3000, 80, 0, ""));
            }
            assertTrue(high + ": " + ticks + " ticks, " + it.sky.used + " fireworks", ticks < 300 && it.sky.used <= 12);
            assertEquals(1, it.sky.routesAsked);
            assertEquals(high + " high", 20, it.sky.health, 0);
        }
    }

    /**
     * Under a ledge two blocks up, a real bot jumped for over a minute, each time on the tick after its glide had ended
     */
    @Test
    public void getsOutFromUnderALedge() {
        this.sky.fireworks = 200;
        this.sky.ceiling = 2;
        this.sky.gliding = true;
        this.sky.pos = new Vec3(0, FLOOR + 0.05, 0);
        this.sky.motion = new Vec3(0.1, -0.1, 0);
        this.run(1, null); // comes down there
        this.run(200, travel(3000, 200, 0, ""));
        assertTrue("" + this.sky.pos, this.sky.gliding && this.sky.pos.x > 100);
    }

    @Test
    public void saysSoWhenItCantTakeOff() {
        this.sky.roof = FLOOR + 0.7; // no room at all
        this.run(1210, travel(3000, 200, 0, ""));
        assertEquals("can't take off here", this.why());
        assertFalse(this.bot.busy());
    }

    @Test
    public void aShortWayNeedsNoPathfinder() {
        this.run(600, travel(80, 110, 0, ""));
        assertEquals(0, this.sky.routesAsked);
        assertTrue(this.sky.gliding && this.left(80, 0) < 40);
    }

    @Test
    public void landsAtTheEndWhenToldToAndStaysThere() {
        this.sky.fireworks = 200;
        this.run(1500, travel(1500, 80, 0, ",\"land\":true"));
        assertFalse(this.sky.gliding);
        assertFalse("nothing holds the controls any more", this.bot.busy());
        assertTrue(this.left(1500, 0) < 20);
        assertEquals("down", this.stage());
        final Vec3 pos = this.sky.pos;
        this.run(200, travel(1500, 80, 0, ",\"land\":true"));
        assertEquals(0, pos.distanceTo(this.sky.pos), 1e-9);
        assertEquals(1, this.sky.routesAsked);
        // and goes on to somewhere else
        this.run(200, travel(0, 80, 0, ",\"land\":true"));
        assertTrue(this.sky.gliding);
        assertEquals(2, this.sky.routesAsked);
    }

    @Test
    public void nobodyCirclesInACave() {
        this.sky.place = NETHER;
        this.sky.fireworks = 200;
        this.run(1500, travel(1500, 80, 0, ""));
        assertFalse(this.sky.gliding);
        assertFalse(this.bot.busy());
    }

    @Test
    public void aStopOnTheWayLands() {
        for (final boolean cave : new boolean[]{false, true}) {
            for (final boolean told : new boolean[]{false, true}) {
                for (final int when : new int[]{5, 25, 32, 45, 300}) {
                    final SwarmTripTest it = new SwarmTripTest();
                    if (cave) {
                        it.sky.place = NETHER;
                    }
                    it.run(when, travel(3000, 90, 0, ""));
                    // or the planner is gone, and its last order runs out
                    it.run(1500, told ? "{\"do\":\"land\"}" : null);
                    assertFalse(cave + " " + told + " " + when + " at " + it.sky.pos, it.sky.gliding || it.bot.busy());
                    assertTrue(it.sky.landed);
                    assertTrue(it.sky.health >= 17);
                    assertTrue("flew on to " + it.sky.pos, it.left(0, 0) < 1300);
                }
            }
        }
    }

    @Test
    public void inACaveItLandsByItselfWhenThePathfinderFindsNothing() {
        this.sky.place = NETHER;
        this.run(200, travel(3000, 90, 0, ""));
        this.sky.searchTicks = 100_000;
        this.sky.route = null;
        this.run(2500, "{\"do\":\"land\"}");
        assertFalse(this.sky.gliding);
    }

    @Test
    public void givesUpWhereThereIsNoWay() {
        this.sky.searchTicks = 100_000;
        this.bot.connected();
        this.sky.fireworks = 400;
        while (this.lines("cannot").isEmpty()) {
            assertTrue(this.now < 3000);
            this.run(5, travel(3000, 200, 0, ""));
        }
        // the planner's last orders from before it knew
        this.run(20, travel(3000, 200, 0, ""));
        assertEquals("finds no way there", this.why());
        assertEquals(3, this.sky.routesAsked);
        assertEquals("landing", this.bot.doing());
        this.run(600, null);
        assertFalse(this.sky.gliding);
    }

    @Test
    public void saysWhyThePathfinderRefuses() {
        this.sky.refusal = "has no elytra pathfinder on this computer";
        this.run(60, travel(3000, 200, 0, ""));
        assertEquals(this.sky.refusal, this.why());
        // the planner takes it off its job. told once more later on, it tries again
        this.run(600, null);
        this.sky.refusal = null;
        this.run(100, travel(3000, 200, 0, ""));
        assertEquals("way", this.stage());
    }

    @Test
    public void asksAgainWhenTheRouteIsLost() {
        this.sky.routeBreaks = 150;
        this.sky.fireworks = 400;
        this.run(2600, travel(3000, 200, 0, ""));
        assertTrue(this.lines("cannot").isEmpty());
        assertEquals("there", this.stage());
        assertTrue(this.sky.routesAsked > 3);
    }

    @Test
    public void saysSoWhenThePathfinderHadToLandOnTheWay() {
        this.run(100, travel(3000, 200, 0, ""));
        this.sky.lowOnFireworks = true;
        this.run(80, travel(3000, 200, 0, ""));
        assertEquals("had to land on the way", this.said.stream().filter(l -> l.get("k").getAsString().equals("cannot")).findFirst().get().get("why").getAsString());
        assertFalse(this.sky.gliding);
    }

    @Test
    public void refusesAJourneyInAnotherDimension() {
        this.run(20, travel(3000, 200, 0, ",\"dim\":\"minecraft:the_nether\""));
        assertEquals("is in another dimension", this.why());
        assertFalse(this.sky.gliding);
    }

    /**
     * A place in the overworld is another one in the nether
     */
    @Test
    public void saysWhereItIsAndDropsItsOrderWhenThatChanges() {
        this.bot.connected();
        this.run(200, travel(3000, 200, 0, ""));
        assertEquals("way", this.stage());
        this.sky.place = NETHER;
        this.sky.route = null; // the game forgets it with the world
        this.run(1, null);
        assertEquals("landing", this.bot.doing());
        final List<JsonObject> where = this.lines("where");
        assertEquals(2, where.size());
        assertEquals("minecraft:overworld", where.get(0).get("dim").getAsString());
        assertEquals("test", where.get(0).get("server").getAsString());
        assertTrue(where.get(1).get("roof").getAsBoolean());
        // and again for a planner that is new
        this.bot.connected();
        this.run(10, null);
        assertEquals(3, this.lines("where").size());
    }

    /**
     * Dry ground on one server can be a lake of lava at the same numbers on the next
     */
    @Test
    public void looksForGroundAgainWhenThePlaceChangesDuringALanding() {
        this.bot.connected();
        this.run(200, travel(3000, 200, 0, ""));
        this.sky.route = null;
        this.sky.motion = new Vec3(1, 0, 0);
        this.sky.pos = new Vec3(0, 130, 0);
        this.run(20, "{\"do\":\"land\"}");
        this.sky.place = new SwarmPlace("next", "minecraft:overworld", false);
        this.sky.ground = (x, z) -> x >= 90 ? 72 : 50;
        this.sky.lava = (x, z) -> x >= 90 ? Integer.MIN_VALUE : 70;
        this.run(1500, null);
        assertFalse("" + this.sky.pos, this.sky.burnt);
        assertFalse(this.sky.gliding);
        assertTrue("" + this.sky.pos, this.sky.pos.x >= 90);
    }

    @Test
    public void aNewPlaceNeedsANewRoute() {
        for (final int when : new int[]{30, 33, 38, 300}) {
            final SwarmTripTest it = new SwarmTripTest();
            it.sky.fireworks = 200;
            it.run(when, travel(3000, 200, 0, ""));
            it.run(1500, travel(-1000, 200, 0, ""));
            assertTrue(when + " at " + it.sky.pos, it.left(-1000, 0) < 40);
        }
    }

    @Test
    public void anotherOrderTakesOver() {
        this.run(300, travel(3000, 200, 0, ""));
        final double x = this.sky.pos.x;
        this.run(400, "{\"do\":\"fly\",\"at\":[" + x + ",150,0],\"vel\":[0,0,0],\"from\":0}");
        assertNull(this.sky.route);
        assertTrue(this.left(x, 0) < 40);
        this.run(200, travel(-3000, 200, 0, ""));
        assertEquals("way", this.stage());
        assertTrue(this.sky.pos.x < x - 100);
    }

    /**
     * A server that can't keep up sets every game's clock back by a second or two, again and again
     */
    @Test
    public void goesOnWhenTheServerSetsTheClockBack() {
        this.sky.fireworks = 400;
        this.run(300, travel(3000, 200, 0, ""));
        for (int i = 0; i < 40 && !this.stageIs("there"); i++) {
            this.now -= 25 + i;
            this.run(100, travel(3000, 200, 0, ""));
        }
        assertEquals("there", this.stage());
        assertEquals(1, this.sky.routesAsked);
        assertTrue(this.lines("cannot").isEmpty());
    }
}
