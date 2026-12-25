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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * One connection to the planner: lines in, lines out. Nothing here waits on the game's thread. When it breaks, it's over,
 * and the owner opens another.
 */
public final class SwarmLink {

    // more than a second of lines. a planner that far behind has no use for the rest
    private static final int QUEUE_LINES = 1000;
    private static final int ROOM_LINES = 20;
    private static final int MAX_LINE_LENGTH = 1 << 16;
    private static final int CONNECT_TIMEOUT_MS = 3000;

    private final BlockingQueue<String> in = new LinkedBlockingQueue<>(QUEUE_LINES);
    private final BlockingQueue<String> out = new LinkedBlockingQueue<>(QUEUE_LINES);
    private final Socket socket = new Socket();
    private volatile boolean open;
    private volatile boolean over;
    private volatile String problem;

    private SwarmLink() {}

    /**
     * @param address {@code host:port}
     * @throws IllegalArgumentException if it isn't one
     */
    public static SwarmLink open(final String address, final Executor executor) {
        final int colon = address.lastIndexOf(':');
        final int port;
        try {
            port = Integer.parseInt(address.substring(colon + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a host:port: " + address);
        }
        if (colon < 1 || port < 1 || port > 65535) {
            throw new IllegalArgumentException("not a host:port: " + address);
        }
        final SwarmLink link = new SwarmLink();
        executor.execute(() -> link.read(address.substring(0, colon), port, executor));
        return link;
    }

    private void read(final String host, final int port, final Executor executor) {
        try {
            this.socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            this.socket.setTcpNoDelay(true);
            this.open = true;
            executor.execute(this::write);
            final BufferedReader reader = new BufferedReader(new InputStreamReader(this.socket.getInputStream(), StandardCharsets.UTF_8));
            final StringBuilder line = new StringBuilder();
            for (int c = reader.read(); c != -1; c = reader.read()) {
                if (c != '\n') {
                    if (line.length() >= MAX_LINE_LENGTH) {
                        throw new IOException("a line without an end");
                    }
                    line.append((char) c);
                    continue;
                }
                if (!this.in.offer(line.toString())) {
                    // the game is stuck, and will want the newest when it goes on
                    this.in.clear();
                    this.in.offer(line.toString());
                }
                line.setLength(0);
            }
            this.problem = "the planner closed the connection";
        } catch (IOException e) {
            this.problem = String.valueOf(e.getMessage());
        } finally {
            this.close();
        }
    }

    private void write() {
        try {
            final Writer writer = new OutputStreamWriter(this.socket.getOutputStream(), StandardCharsets.UTF_8);
            while (true) {
                String line = this.out.take();
                while (line != null) {
                    if (line.isEmpty()) { // see close
                        writer.flush();
                        this.socket.close();
                        return;
                    }
                    writer.write(line);
                    writer.write('\n');
                    line = this.out.poll();
                }
                writer.flush();
            }
        } catch (IOException | InterruptedException e) {
            this.over = true; // the reader says why
        }
    }

    /**
     * Connected, and not over yet
     */
    public boolean isOpen() {
        return this.open && !this.over;
    }

    public boolean isOver() {
        return this.over;
    }

    /**
     * Why it is over, or {@code null}
     */
    public String problem() {
        return this.problem;
    }

    /**
     * The next line from the planner, or {@code null}
     */
    public String poll() {
        return this.in.poll();
    }

    public void send(final String line) {
        if (this.isOpen() && !this.out.offer(line)) {
            this.problem = "the planner stopped reading";
            this.close();
        }
    }

    /**
     * Whether something that can wait may go out now. What the planner needs to steer goes first
     */
    public boolean hasRoom() {
        return this.out.size() < ROOM_LINES;
    }

    /**
     * Closes it once the lines before this are sent
     */
    public void close() {
        final boolean wasOpen = this.isOpen();
        this.over = true;
        if (!wasOpen || !this.out.offer("")) {
            try {
                this.socket.close();
            } catch (IOException ignored) {}
        }
    }
}
