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

package baritone.cache;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;

/**
 * The hub, the survival and the creative server behind one address.
 */
public class ServerWorldsTest {

    private static final long HUB = 0xfedcba9876543210L;
    private static final long SURVIVAL = 12345;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private Path shared;

    @Before
    public void setUp() {
        shared = folder.getRoot().toPath().resolve("overworld_384");
    }

    @Test
    public void eachWorldHasItsOwn() {
        assertEquals("nobody loses the one they have", shared, ServerWorlds.directory(shared, SURVIVAL));
        assertEquals(shared, ServerWorlds.directory(shared, SURVIVAL));
        Path hub = ServerWorlds.directory(shared, HUB);
        assertNotEquals(shared, hub);
        assertEquals(shared.getParent(), hub.getParent());
        assertEquals(shared, ServerWorlds.directory(shared, SURVIVAL));
        assertEquals(hub, ServerWorlds.directory(shared, HUB));
        for (int other = 1; other < 20; other++) { // they do come back here, so any number of them is fine
            assertNotEquals(shared, ServerWorlds.directory(shared, other));
        }
        assertEquals(shared, ServerWorlds.directory(shared, SURVIVAL));
        assertEquals(hub, ServerWorlds.directory(shared, HUB));
    }

    @Test
    public void homesFromBeforeAreInAllOfThem() throws IOException {
        Files.createDirectories(shared.resolve("cache"));
        Path home = Files.createDirectories(shared.resolve("waypoints")).resolve("home.mp4");
        Files.write(home, "my house".getBytes(StandardCharsets.US_ASCII));
        assertEquals(shared, ServerWorlds.directory(shared, HUB));
        Path copy = ServerWorlds.directory(shared, SURVIVAL).resolve("waypoints").resolve("home.mp4");
        assertArrayEquals(Files.readAllBytes(home), Files.readAllBytes(copy));

        Files.write(copy, "moved".getBytes(StandardCharsets.US_ASCII));
        ServerWorlds.directory(shared, HUB);
        ServerWorlds.directory(shared, SURVIVAL);
        assertEquals("only once", "moved", new String(Files.readAllBytes(copy), StandardCharsets.US_ASCII));
    }

    @Test
    public void homesFromAfterStayWhereTheyAre() throws IOException {
        ServerWorlds.directory(shared, SURVIVAL);
        Files.createDirectories(shared.resolve("cache"));
        Files.write(Files.createDirectories(shared.resolve("waypoints")).resolve("home.mp4"), new byte[10]);
        assertFalse(Files.exists(ServerWorlds.directory(shared, HUB).resolve("waypoints")));
    }

    @Test
    public void aNumberThatIsAnotherOneEachTimeSaysNothing() {
        for (int visit = 1; visit <= 3; visit++) {
            ServerWorlds.directory(shared, visit * 1000);
        }
        for (int visit = 4; visit < 200; visit++) {
            assertEquals("visit " + visit, shared, ServerWorlds.directory(shared, visit * 1000));
            assertEquals("back from the nether", shared, ServerWorlds.directory(shared, visit * 1000));
        }
    }

    @Test
    public void aFileThatCannotBeReadChangesNothing() throws IOException {
        Files.createDirectories(shared);
        byte[] damaged = "what is this".getBytes(StandardCharsets.US_ASCII);
        Files.write(shared.resolve(ServerWorlds.FILE), damaged);
        assertEquals(shared, ServerWorlds.directory(shared, HUB));
        assertArrayEquals(damaged, Files.readAllBytes(shared.resolve(ServerWorlds.FILE)));
    }
}
