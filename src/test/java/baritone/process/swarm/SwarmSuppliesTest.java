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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A bot that flies to a chest, takes fireworks and an elytra there, and goes on
 */
public class SwarmSuppliesTest {

    private final SwarmSky sky = new SwarmSky(32, 400, new Vec3(0, 200, 0));

    /**
     * A chest with these in it, and a bot that gets there and back in a second
     */
    private final class Chest implements SwarmWork.Ground {
        final List<String> did = new ArrayList<>();
        int fireworks = 1000;
        int elytra = 5;
        // in the bot's own bag
        int spares;
        boolean noWay;
        boolean wornOut;
        private SwarmTask on;
        private int ticks;

        @Override
        public boolean canWork() {
            return !SwarmSuppliesTest.this.sky.gliding;
        }

        @Override
        public boolean isDead() {
            return false;
        }

        @Override
        public String begin(final SwarmTask task) {
            this.on = task;
            this.ticks = 0;
            this.did.add(task.kind.name().toLowerCase());
            return null;
        }

        @Override
        public void update(final SwarmTask task) {}

        @Override
        public SwarmWork.Progress look(final SwarmTask task) {
            final SwarmWork.Progress progress = new SwarmWork.Progress();
            if (++this.ticks < 20) {
                return progress;
            }
            if (task.kind == SwarmTask.Kind.TAKE) {
                assertEquals(1000, task.to[0]);
                progress.noWay = this.noWay;
                if (this.noWay) {
                    return progress;
                }
                final int rockets = Math.min(this.fireworks, task.goods.getOrDefault("firework_rocket", 0));
                this.fireworks -= rockets;
                SwarmSuppliesTest.this.sky.fireworks += rockets;
                final int wings = Math.min(this.elytra, task.goods.getOrDefault("elytra", 0));
                this.elytra -= wings;
                this.spares += wings;
                progress.done = true;
                return progress;
            }
            assertTrue(task.fresh);
            if (this.spares > 0) {
                this.spares--;
                SwarmSuppliesTest.this.sky.elytra = this.wornOut ? 100 : 432;
            }
            progress.done = true;
            return progress;
        }

        @Override
        public void drop() {
            this.on = null;
        }

        @Override
        public boolean quiet() {
            return true;
        }

        @Override
        public void force() {}

        @Override
        public Map<String, Integer> bag() {
            return Collections.emptyMap();
        }

        @Override
        public int room() {
            return 20;
        }

        @Override
        public int rod() {
            return 0;
        }

        @Override
        public String ask(final long id, final JsonObject what) {
            return null;
        }

        @Override
        public JsonObject answer() {
            return null;
        }
    }

    private final Chest chest = new Chest();
    private final SwarmBot bot = new SwarmBot("a", 1, false, true, this.chest);
    private final List<JsonObject> said = new ArrayList<>();
    private long now = 100;
    private long n;

    private void order(final String act) {
        assertTrue(this.bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + ++this.n + ",\"t\":" + this.now + ",\"until\":" + (this.now + 40) + ",\"job\":\"supplies\",\"act\":" + act + "}", this.now));
    }

    private void refill() {
        this.order("{\"do\":\"refill\",\"at\":[1000.5,33,0.5],\"rockets\":320,\"wing\":400}");
    }

    private void tick() {
        this.sky.move(this.bot.tick(this.sky, this.now));
        this.bot.lines().forEach(l -> this.said.add(JsonParser.parseString(l).getAsJsonObject()));
        this.now++;
    }

    /**
     * With an order every quarter of a second, as the planner sends them
     */
    private void run(final int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (i % 5 == 0) {
                this.refill();
            }
            this.tick();
        }
    }

    private List<String> refusals() {
        return this.said.stream().filter(l -> l.get("k").getAsString().equals("cannot")).map(l -> l.get("why").getAsString()).collect(Collectors.toList());
    }

    private void inTheAir() {
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1.5, 0, 0);
        this.sky.fireworks = 40;
        this.sky.elytra = 60;
    }

    @Test
    public void fliesThereTakesWhatIsMissingAndGoesOn() {
        this.inTheAir();
        this.run(3000);
        assertEquals("[]", this.refusals().toString());
        assertEquals("[wear, take, wear]", this.chest.did.toString());
        assertTrue("" + this.sky.pos, Math.abs(this.sky.pos.x - 1000) < 150);
        assertEquals(320, this.sky.fireworks);
        assertEquals(432, this.sky.elytra);
        assertFalse(this.bot.busy());
        assertEquals(20, this.sky.health, 0.01);
        // and off again
        for (int i = 0; i < 200; i++) {
            if (i % 5 == 0) {
                this.order("{\"do\":\"sweep\",\"at\":[" + (1400 + i) + ",200,0],\"vel\":[1,0,0],\"from\":" + this.now + "}");
            }
            this.tick();
        }
        assertTrue(this.sky.gliding);
        assertTrue(this.sky.pos.y > 60);
    }

    @Test
    public void takesNothingThatItHasAlready() {
        this.sky.pos = new Vec3(990, 32, 0);
        this.sky.fireworks = 320;
        this.sky.elytra = 10;
        this.chest.spares = 1;
        this.run(200);
        assertEquals("[wear]", this.chest.did.toString());
        assertEquals(1000, this.chest.fireworks);
        this.chest.did.clear();
        this.run(200);
        assertEquals("it has all of it", "[]", this.chest.did.toString());
        this.sky.fireworks = 100;
        this.run(200);
        assertEquals("[take]", this.chest.did.toString());
        assertEquals(320, this.sky.fireworks);
    }

    @Test
    public void saysOnceWhatIsNotThere() {
        this.sky.pos = new Vec3(990, 32, 0);
        this.sky.fireworks = 10;
        this.sky.elytra = 10;
        this.chest.elytra = 0;
        this.run(600);
        assertEquals("[no good elytra at the supplies]", this.refusals().toString());
        assertEquals(320, this.sky.fireworks);
    }

    @Test
    public void saysOnceThatItCannotGetThere() {
        this.sky.pos = new Vec3(990, 32, 0);
        this.sky.fireworks = 10;
        this.chest.noWay = true;
        this.run(600);
        assertEquals("[can't get to the supplies]", this.refusals().toString());
        this.sky.pos = new Vec3(0, 32, 0);
        this.sky.fireworks = 0;
        this.run(300);
        assertEquals("[can't get to the supplies, can't fly to the supplies]", this.refusals().toString());
    }

    @Test
    public void doesNotTakeOffWithAWornElytra() {
        // it joins a little above the ground, beside the chest
        this.sky.pos = new Vec3(990, 33, 0);
        this.sky.fireworks = 100;
        this.sky.elytra = 8;
        for (int i = 0; i < 100; i++) {
            if (i % 5 == 0) {
                this.refill();
            }
            this.tick();
            assertFalse("after " + i, this.sky.gliding);
        }
        this.run(200);
        assertEquals(432, this.sky.elytra);
        // and far away it wouldn't last
        this.sky.pos = new Vec3(0, 32, 0);
        this.sky.fireworks = 100;
        this.sky.elytra = 60;
        this.run(300);
        assertFalse(this.sky.gliding);
        assertEquals("[can't fly to the supplies]", this.refusals().toString());
    }

    @Test
    public void landsWhenThePlannerIsGoneOnTheWay() {
        this.inTheAir();
        this.run(200);
        for (int i = 0; i < 1500; i++) {
            this.tick();
        }
        assertFalse(this.sky.gliding);
        assertFalse(this.bot.busy());
        assertEquals("[]", this.chest.did.toString());
    }

    @Test
    public void anotherOrderEndsIt() {
        this.sky.pos = new Vec3(990, 32, 0);
        this.sky.fireworks = 10;
        this.run(10);
        assertTrue(this.bot.working());
        this.order("{\"do\":\"land\"}");
        this.tick();
        this.tick();
        assertFalse(this.bot.working());
        this.run(10);
        this.order("{\"do\":\"halt\"}");
        for (int i = 0; i < 30; i++) {
            this.tick();
        }
        assertEquals("[take, take]", this.chest.did.toString());
        assertEquals(10, this.sky.fireworks);
    }

    @Test
    public void comesDownWhenThereIsNoWayThere() {
        this.inTheAir();
        this.sky.fireworks = 200;
        this.sky.elytra = 300;
        this.sky.refusal = "has no elytra pathfinder on this computer";
        this.run(1100);
        assertFalse(this.sky.gliding);
        assertTrue("" + this.sky.fireworks, this.sky.fireworks > 150);
        assertEquals("[has no elytra pathfinder on this computer]", this.refusals().toString());
        assertEquals(20, this.sky.health, 0.01);
        // and after a while once more
        this.sky.refusal = null;
        this.run(3000);
        assertEquals(320, this.sky.fireworks);
    }

    @Test
    public void goesOnWhenThePathfinderCameDownHalfway() {
        this.inTheAir();
        this.sky.fireworks = 100;
        this.sky.elytra = 300;
        this.run(60);
        this.sky.lowOnFireworks = true; // or whatever else makes it land
        int ticks = 60;
        while (this.sky.gliding && ticks++ < 1000) {
            this.run(1);
        }
        assertFalse(this.sky.gliding);
        this.sky.lowOnFireworks = false;
        this.run(1000);
        assertEquals("[had to land on the way]", this.refusals().toString());
        assertEquals(320, this.sky.fireworks);
        assertEquals(20, this.sky.health, 0.01);
    }

    @Test
    public void doesNotGoOnForEver() {
        this.inTheAir();
        this.sky.fireworks = 100;
        this.sky.elytra = 300;
        this.sky.lowOnFireworks = true;
        this.run(3000);
        assertFalse(this.sky.gliding);
        assertTrue("" + this.refusals(), this.refusals().size() <= 5);
        assertTrue("" + this.sky.fireworks, this.sky.fireworks > 60);
    }

    @Test
    public void doesNotEmptyTheChestForAGoodElytra() {
        this.sky.pos = new Vec3(990, 32, 0);
        this.sky.fireworks = 320;
        this.sky.elytra = 10;
        this.chest.wornOut = true;
        this.run(12_000);
        assertEquals(2, this.chest.elytra);
        assertEquals("[no good elytra at the supplies]", this.refusals().toString());
    }

    @Test
    public void withoutTheRestOfItsBagItFetchesNothing() {
        this.bot.refills(false);
        this.bot.connected();
        this.bot.lines();
        this.refill();
        this.tick();
        assertEquals("[don't know how]", this.refusals().toString());
        assertEquals("[]", this.chest.did.toString());
    }

    @Test
    public void suppliesInAnotherDimensionAreNotThere() {
        this.sky.fireworks = 200;
        this.sky.gliding = true;
        this.sky.motion = new Vec3(1.5, 0, 0);
        for (int i = 0; i < 900; i++) {
            if (i % 5 == 0) {
                this.order("{\"do\":\"refill\",\"at\":[1000.5,33,0.5],\"rockets\":320,\"wing\":400,\"dim\":\"minecraft:the_nether\"}");
            }
            this.tick();
        }
        assertEquals("[is in another dimension]", this.refusals().toString());
        assertFalse(this.sky.gliding);
    }
}
