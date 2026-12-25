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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A file that is there for as long as the swarm flies a player. A game that crashes leaves it behind, and that's how the next
 * one knows that it was the swarm and not a person who left the player in the air. The planner may have forgotten it as well.
 */
public final class SwarmNote {

    private final Path file;
    private String server;

    /**
     * @param player games that share a folder have one each
     */
    public SwarmNote(final Path folder, final String player) {
        this.file = folder.resolve("swarm-flies-" + player.replaceAll("\\W", "_") + ".txt");
    }

    /**
     * @return the server that the game before this one left in the middle of an order, or {@code null}
     */
    public String read() {
        try {
            this.server = Files.readString(this.file);
            return this.server;
        } catch (IOException e) {
            this.server = Files.exists(this.file) ? "" : null; // nearly always there is none. one that can't be read has to go
            return null;
        }
    }

    /**
     * To be called on every tick. It only writes when something changes
     *
     * @param bot {@code null} when there is none, or when the next game couldn't tell that it's in the same world
     */
    public void keep(final SwarmBot bot) {
        // without an order it may be a person who flies. and a server without an address could be another one next time
        final String server = bot == null || !bot.busy() || "".equals(bot.server()) ? null : bot.server();
        if (server == null ? this.server == null : server.equals(this.server)) {
            return;
        }
        try {
            if (server == null) {
                Files.deleteIfExists(this.file);
            } else {
                this.server = server; // even if that fails. it would again on the next tick
                Files.createDirectories(this.file.getParent());
                Files.writeString(this.file, server);
            }
            this.server = server;
        } catch (IOException ignored) {
            // one that can't be deleted has to go, or a person who flies later on would be taken for the swarm. so it's tried again
        }
    }
}
