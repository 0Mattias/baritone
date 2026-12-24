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

package baritone.process.elytra;

import net.minecraft.world.phys.Vec3;

/**
 * Gets a player who touched down on the way into the air again from where they stand: a jump, and the elytra opens as
 * soon as it goes down again.
 */
public final class Hop {

    static final int STANDING_TICKS = 40;
    static final int MAX_HOPS = 3;
    // it can touch down again right after, and that's still the same place
    static final double AWAY_DISTANCE = 48;

    public enum Action {
        NOTHING,
        JUMP,
        /** On the way up. The jump key has to be up in between, or pressing it again wouldn't open the elytra */
        WAIT,
        OPEN_ELYTRA,
        /** Said once a place: this was the last try, and somebody has to help */
        GIVE_UP
    }

    private int ticksStanding;
    private Vec3 place;
    private int hops;
    private boolean inHop;
    private boolean gaveUp;

    /**
     * @param wanted   Whether the player should be flying from here
     * @param standing Whether the player stands still on dry ground
     * @param down     Whether the player is on the ground or in a liquid
     * @param falling  Whether the player is on the way down
     */
    public Action tick(boolean wanted, boolean standing, boolean down, boolean falling, Vec3 pos) {
        if (this.inHop) {
            if (!down) {
                return falling ? Action.OPEN_ELYTRA : Action.WAIT;
            }
            this.inHop = false; // the elytra didn't open
            this.ticksStanding = 0;
            return Action.NOTHING;
        }
        if (!wanted || !standing) {
            this.ticksStanding = 0;
            return Action.NOTHING;
        }
        if (++this.ticksStanding < STANDING_TICKS) {
            return Action.NOTHING;
        }
        if (this.place == null || this.place.distanceToSqr(pos) > AWAY_DISTANCE * AWAY_DISTANCE) {
            this.place = pos;
            this.hops = 0;
            this.gaveUp = false;
        }
        if (this.hops >= MAX_HOPS) {
            final boolean said = this.gaveUp;
            this.gaveUp = true;
            return said ? Action.NOTHING : Action.GIVE_UP;
        }
        this.hops++;
        this.inHop = true;
        return Action.JUMP;
    }

    /** The elytra is open */
    public void flying() {
        this.inHop = false;
        this.ticksStanding = 0;
    }

    public boolean isInHop() {
        return this.inHop;
    }

    /** Whether this is the first try at this place */
    public boolean isFirst() {
        return this.hops == 1;
    }
}
