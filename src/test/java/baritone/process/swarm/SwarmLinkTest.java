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

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SwarmLinkTest {

    private static void until(final BooleanSupplier done) throws InterruptedException {
        final long start = System.nanoTime();
        while (!done.getAsBoolean()) {
            assertTrue("took too long", System.nanoTime() - start < 10_000_000_000L);
            Thread.sleep(1);
        }
    }

    @Test
    public void linesGoBothWaysAndTheLastOnesBeforeItCloses() throws Exception {
        final ExecutorService executor = Executors.newCachedThreadPool();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            final SwarmLink link = SwarmLink.open("127.0.0.1:" + server.getLocalPort(), executor);
            try (Socket planner = server.accept()) {
                until(link::isOpen);
                planner.getOutputStream().write("{\"k\":\"wél\"}\nhalf".getBytes(StandardCharsets.UTF_8));
                final String[] got = new String[1];
                until(() -> (got[0] = link.poll()) != null);
                assertEquals("{\"k\":\"wél\"}", got[0]);
                link.send("one");
                link.send("bye");
                link.close();
                assertFalse(link.isOpen());
                final BufferedReader reader = new BufferedReader(new InputStreamReader(planner.getInputStream(), StandardCharsets.UTF_8));
                assertEquals("one", reader.readLine());
                assertEquals("bye", reader.readLine());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void saysWhyWhenThereIsNobody() throws Exception {
        final ExecutorService executor = Executors.newCachedThreadPool();
        try {
            final int port;
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                port = server.getLocalPort();
            }
            final SwarmLink link = SwarmLink.open("127.0.0.1:" + port, executor);
            until(link::isOver);
            assertNotNull(link.problem());
            assertFalse(link.isOpen());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void onlyTakesAnAddress() {
        for (final String address : new String[]{"", "planner", "planner:", ":4747", "planner:0", "planner:70000", "planner:x"}) {
            try {
                SwarmLink.open(address, Runnable::run);
            } catch (IllegalArgumentException e) {
                continue;
            }
            throw new AssertionError(address);
        }
    }
}
