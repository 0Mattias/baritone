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
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/**
 * Where a bot sinks or burns when it does nothing, no order may leave it doing nothing
 */
public class SwarmShoreTest {

    private static final String REFILL = "{\"do\":\"refill\",\"at\":[%s,33,0.5],\"rockets\":320,\"wing\":400}";
    private static final String HALT = "{\"do\":\"halt\"}";
    private static final String GO = "{\"do\":\"go\",\"to\":[50,100,50],\"near\":2}";

    /**
     * Never gets anywhere on foot
     */
    private static final class Lost implements SwarmWork.Ground {
        SwarmSky sky;
        private int left;

        @Override
        public boolean canWork() {
            return !this.sky.gliding;
        }

        @Override
        public boolean isDead() {
            return false;
        }

        @Override
        public String begin(final SwarmTask task) {
            this.left = 100;
            return null;
        }

        @Override
        public void update(final SwarmTask task) {}

        @Override
        public SwarmWork.Progress look(final SwarmTask task) {
            final SwarmWork.Progress progress = new SwarmWork.Progress();
            progress.away = 50;
            progress.noWay = --this.left <= 0;
            return progress;
        }

        @Override
        public void drop() {}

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

    private long n;

    private void order(final SwarmBot bot, final String act, final long now) {
        assertTrue(act, bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":" + ++this.n + ",\"t\":" + now + ",\"until\":" + (now + 40) + ",\"job\":\"j1\",\"act\":" + act + "}", now));
    }

    private static SwarmBot bot(final SwarmSky sky) {
        final Lost ground = new Lost();
        ground.sky = sky;
        final SwarmBot bot = new SwarmBot("a", 1, false, true, ground);
        bot.connected();
        bot.cutOff(); // so that it lands where it is
        return bot;
    }

    /**
     * It gets the order again and again, and in the end nothing more
     */
    private void stays(final boolean sea, final String act) {
        final SwarmSky sky = sea ? new SwarmSky(32, 400, new Vec3(0, 62.5, 0)) : new SwarmSky(100, 400, new Vec3(0, 100, 0));
        if (sea) {
            sky.sea = 62.9;
        } else {
            sky.hot = (x, z) -> true;
            sky.landed = true;
        }
        sky.fireworks = 0;
        final SwarmBot bot = bot(sky);
        int held = 0;
        int burns = 0;
        for (int t = 0; t < 2000; t++) {
            if (t >= 600 && t < 1400 && t % 5 == 0) {
                this.order(bot, act, t);
            }
            final SwarmBot.Move move = bot.tick(sky, t);
            burns += sky.onMagma() && (move.done || !move.sneak) ? 1 : 0;
            sky.move(move);
            held = Math.max(held, sky.held);
        }
        // on foot it is somebody else's, who has to get there. nobody works for more than these 100 ticks here
        assertTrue(act + ": held its breath for " + held, held < 200);
        assertTrue(act + ": stood on magma for " + burns, burns < 200);
    }

    @Test
    public void neitherSinksNorBurnsForWantOfSupplies() {
        for (final String at : new String[]{"1000.5", "10.5"}) {
            this.stays(true, String.format(REFILL, at));
            this.stays(false, String.format(REFILL, at));
        }
    }

    @Test
    public void neitherSinksNorBurnsWhenItsWorkIsOver() {
        for (final String act : new String[]{HALT, GO}) {
            this.stays(true, act);
            this.stays(false, act);
        }
    }

    /**
     * It has too little to fly to the supplies, and the land around it is still loading
     */
    @Test
    public void landsWhenItIsSentForSuppliesInTheAir() {
        for (final int fireworks : new int[]{0, 5}) {
            final SwarmSky sky = new SwarmSky(64, 400, new Vec3(0, 150, 0));
            sky.fireworks = fireworks;
            sky.elytra = 300;
            final SwarmBot bot = bot(sky);
            for (int t = 0; t < 3000; t++) {
                if (t >= 10 && t % 5 == 0) {
                    this.order(bot, String.format(REFILL, "1000.5"), t);
                }
                final SwarmBot.Move move = bot.tick(sky, t);
                if (t >= 40) {
                    sky.move(move);
                }
            }
            assertTrue("with " + fireworks + " fireworks: " + sky.health + " left", sky.health > 15);
        }
    }
}
