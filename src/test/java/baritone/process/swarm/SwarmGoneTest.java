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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SwarmGoneTest {

    private static final class Sky extends SwarmSky {
        private final Set<String> listed = new HashSet<>(Set.of("Dev", "Runner", "Friend"));
        private final Set<String> dying = new HashSet<>();
        private int silence;

        private Sky() {
            super(64, 400, new Vec3(0, 200, 0));
            this.gliding = true;
        }

        @Override
        public Set<String> listed() {
            return new HashSet<>(this.listed);
        }

        @Override
        public Set<String> dying() {
            return this.dying;
        }

        @Override
        public int silence() {
            return this.silence;
        }
    }

    private final Sky sky = new Sky();
    private final SwarmBot bot = new SwarmBot("Dev", 0);
    private long now = 100;

    /**
     * What it says of others who are gone or back, while the runner is in sight or not
     */
    private List<JsonObject> run(final int ticks, final double from) {
        final List<JsonObject> said = new ArrayList<>();
        for (int i = 0; i < ticks; i++) {
            this.now++;
            this.sky.others.clear();
            if (!Double.isNaN(from)) {
                this.sky.others.add(new SwarmBot.Other("Runner", new Vec3(from + 1.5 * this.now, 180, 0), true, false));
            }
            this.bot.tick(this.sky, this.now);
            for (final String line : this.bot.lines()) {
                final JsonObject o = JsonParser.parseString(line).getAsJsonObject();
                if (Set.of("gone", "back").contains(o.get("k").getAsString())) {
                    said.add(o);
                }
            }
        }
        return said;
    }

    private String how(final List<JsonObject> said) {
        assertEquals(said.toString(), 1, said.size());
        return said.get(0).get("k").getAsString().equals("back") ? "back" : said.get(0).get("how").getAsString();
    }

    @Test
    public void oneWhoLogsOutIsGoneWhereItWasAndComesBack() {
        assertEquals(List.of(), this.run(20, -150));
        this.sky.listed.remove("Runner");
        final JsonObject gone = this.run(5, Double.NaN).get(0);
        assertEquals("left", gone.get("how").getAsString());
        assertEquals("Runner", gone.get("other").getAsString());
        assertEquals(120, gone.get("t").getAsLong());
        assertEquals(121, gone.get("at").getAsLong());
        assertEquals(30, gone.getAsJsonArray("p").get(0).getAsDouble(), 1e-9);
        assertEquals(1.5, gone.getAsJsonArray("v").get(0).getAsDouble(), 1e-9);
        assertEquals(64, gone.get("ground").getAsDouble(), 1e-9);
        assertEquals(List.of(), this.run(50, Double.NaN));
        this.sky.listed.add("Runner");
        assertEquals("back", this.how(this.run(5, Double.NaN)));
    }

    @Test
    public void whoIsStillOnTheListHasNotLeft() {
        this.run(20, -150);
        assertEquals("jumped", this.how(this.run(30, Double.NaN)));
        this.run(20, 100); // in sight again, 280 blocks away
        assertEquals("far", this.how(this.run(30, Double.NaN)));
        // and logs out later, out of sight. the place it was last seen at is old then, and says so
        this.sky.listed.remove("Runner");
        final List<JsonObject> left = this.run(5, Double.NaN);
        assertEquals("left", this.how(left));
        assertEquals(31, left.get(0).get("at").getAsLong() - left.get(0).get("t").getAsLong());
    }

    @Test
    public void whoDiesHasNotLeftEither() {
        this.run(20, -150);
        this.sky.dying.add("Runner");
        assertEquals("died", this.how(this.run(20, -150)));
        this.sky.dying.clear();
        this.sky.listed.remove("Runner"); // from the screen that says so
        assertEquals(List.of(), this.run(20, Double.NaN));
    }

    @Test
    public void aServerThatStandsStillOrSendsUsAwayTellsNothing() {
        this.run(20, -150);
        this.sky.silence = 30;
        this.sky.listed.clear();
        assertEquals(List.of(), this.run(20, Double.NaN));
        this.sky.silence = 0;
        assertEquals(List.of(), this.run(20, Double.NaN)); // everybody at once
        this.sky.listed.addAll(Set.of("Dev", "Runner", "Friend"));
        assertEquals(List.of(), this.run(20, Double.NaN));
    }

    @Test
    public void inAnotherDimensionNobodyIsMissed() {
        this.run(20, -150);
        this.sky.place = new SwarmPlace("test", "minecraft:the_nether", true);
        assertEquals(List.of(), this.run(20, Double.NaN));
    }

    @Test
    public void aGameThatHasNoListSaysOnlyWhatItSees() {
        final SwarmSky plain = new SwarmSky(64, 400, new Vec3(0, 200, 0));
        plain.others.add(new SwarmBot.Other("Runner", new Vec3(10, 200, 0), true, false));
        this.bot.tick(plain, 1);
        plain.others.clear();
        this.bot.tick(plain, 2);
        assertFalse(this.bot.lines().stream().anyMatch(l -> l.contains("\"gone\"")));
    }
}
