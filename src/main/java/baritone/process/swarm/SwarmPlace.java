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

/**
 * Where in the world a bot is, as far as that decides which bots can meet: two in different ones never do
 */
public final class SwarmPlace {

    /**
     * The server's address as this game has it, or empty when that isn't known
     */
    public final String server;
    /**
     * For instance {@code minecraft:the_nether}
     */
    public final String dimension;
    /**
     * Whether there is rock overhead everywhere, as in the nether. Nobody flies straight at anything there
     */
    public final boolean roof;

    public SwarmPlace(final String server, final String dimension, final boolean roof) {
        this.server = server;
        this.dimension = dimension;
        this.roof = roof;
    }

    boolean isSame(final SwarmPlace other) {
        return other != null && this.server.equals(other.server) && this.dimension.equals(other.dimension);
    }
}
