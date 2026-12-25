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
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SwarmNoteTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private SwarmNote game(final String player) {
        return new SwarmNote(this.folder.getRoot().toPath().resolve("baritone"), player);
    }

    private Path file() throws IOException {
        try (Stream<Path> files = Files.list(this.folder.getRoot().toPath().resolve("baritone"))) {
            return files.findFirst().get();
        }
    }

    private static SwarmSky sky(final String server) {
        final SwarmSky sky = new SwarmSky(30, 320, new Vec3(0, 110, 0));
        sky.place = new SwarmPlace(server, "minecraft:overworld", false);
        sky.gliding = true;
        sky.motion = new Vec3(1, 0, 0);
        return sky;
    }

    /**
     * A bot that has been told to fly, a tick ago
     */
    private static SwarmBot flying(final SwarmSky sky) {
        final SwarmBot bot = new SwarmBot("a", 1);
        bot.hear("{\"k\":\"order\",\"bot\":\"a\",\"n\":1,\"t\":0,\"until\":100,\"job\":\"1\",\"act\":{\"do\":\"fly\",\"at\":[900,110,0],\"vel\":[0,0,0],\"from\":0}}", 0);
        sky.move(bot.tick(sky, 0));
        return bot;
    }

    @Test
    public void theGameAfterACrashBringsItDownWithoutAPlanner() {
        final SwarmSky sky = sky("here:25565");
        final SwarmNote first = this.game("a");
        assertNull(first.read());
        first.keep(flying(sky));

        final SwarmNote note = this.game("a");
        assertEquals("here:25565", note.read());
        final SwarmBot bot = new SwarmBot("a", 1);
        bot.cutOff();
        for (long t = 1; t < 4000 && bot.busy(); t++) {
            sky.move(bot.tick(sky, t));
            note.keep(bot);
        }
        assertTrue(sky.landed && !bot.busy());
        assertEquals(20, sky.health, 0);
        assertNull("it's down, so there is nothing left to tell", this.game("a").read());
    }

    /**
     * Whoever flies by hand has a bot as well, that waits for the planner
     */
    @Test
    public void aPersonWhoFliesIsNotTakenForTheSwarm() {
        final SwarmSky sky = sky("here");
        final SwarmBot bot = flying(sky);
        final SwarmNote note = this.game("a");
        note.keep(bot);
        bot.stop("stopped by its player", 1);
        note.keep(bot);
        assertNull(this.game("a").read());

        note.keep(flying(sky));
        assertNull("that was another player", this.game("b").read());
        final SwarmNote next = this.game("a"); // which is on another server, for instance
        assertEquals("here", next.read());
        next.keep(null);
        assertNull(this.game("a").read());
    }

    @Test
    public void saysNothingOfAServerThatHasNoAddress() {
        this.game("a").keep(flying(sky("")));
        assertNull(this.game("a").read());
    }

    @Test
    public void takesAwayWhatItCannotRead() throws IOException {
        this.game("a").keep(flying(sky("here")));
        final Path file = this.file();
        Files.write(file, new byte[]{(byte) 0xff});
        final SwarmNote note = this.game("a");
        assertNull(note.read());
        note.keep(null);
        assertFalse(Files.exists(file));
    }

    @Test
    public void triesAgainToTakeItAway() throws IOException {
        final SwarmNote note = this.game("a");
        note.keep(flying(sky("here")));
        final Path file = this.file();
        // a folder that isn't empty can't be deleted
        Files.delete(file);
        Files.createDirectory(file);
        final Path inside = Files.createFile(file.resolve("x"));
        note.keep(null);
        Files.delete(inside);
        note.keep(null);
        assertFalse(Files.exists(file));
    }
}
