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

import java.util.function.BooleanSupplier;

/**
 * Gets a player who touched down on the way into the air again from where they stand: a jump, and the elytra opens as
 * soon as it goes down again.
 */
public final class Hop {

    static final int STANDING_TICKS = 40;
    // lava flows a block in half a second there. it's no place to stand around
    static final int NEAR_LAVA_STANDING_TICKS = 5;
    static final int MAX_HOPS = 3;
    // it can touch down again right after, and that's still the same place
    static final double AWAY_DISTANCE = 48;
    // most walls that a flight brushes take less than this
    public static final float ENOUGH_HEALTH = 8;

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
    private float healing = -1; // the most health since it began to wait for more, -1 if it doesn't
    private boolean noPlaceToHeal;
    private int ticksNotHealing;
    static final int NOT_HEALING_TICKS = 200; // on a full stomach it takes 80 for each

    /**
     * @param wanted   Whether the player should be flying from here
     * @param standing Whether the player stands still on dry ground
     * @param down     Whether the player is on the ground or in a liquid
     * @param falling  Whether the player is on the way down
     * @param nearLava Whether there's lava that could reach the player, only asked for once each time they stand
     */
    public Action tick(boolean wanted, boolean standing, boolean down, boolean falling, Vec3 pos, BooleanSupplier nearLava) {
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
        if (this.place == null || this.place.distanceToSqr(pos) > AWAY_DISTANCE * AWAY_DISTANCE) {
            this.place = pos;
            this.hops = 0;
            this.gaveUp = false;
        }
        // the last try gets its time either way, the way on may only come up then
        final boolean inHurry = ++this.ticksStanding == NEAR_LAVA_STANDING_TICKS && this.hops < MAX_HOPS - 1 && nearLava.getAsBoolean();
        if (this.ticksStanding < STANDING_TICKS && !inHurry) {
            return Action.NOTHING;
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

    /**
     * Whether the player should get some health back first, down here. Not where something goes on hurting them, or
     * where lava could come
     */
    public boolean waitsToHeal(float health, float enough, BooleanSupplier nearLava) {
        if (health >= enough) {
            this.healing = -1;
            this.noPlaceToHeal = false;
            return false;
        }
        this.ticksNotHealing = health > this.healing ? 0 : this.ticksNotHealing + 1;
        this.noPlaceToHeal |= health < this.healing || this.healing < 0 && nearLava.getAsBoolean() || this.ticksNotHealing > NOT_HEALING_TICKS;
        this.healing = Math.max(this.healing, health);
        return !this.noPlaceToHeal;
    }

    /** The elytra is open, or something else walks the player away from here first */
    public void letGo() {
        this.inHop = false;
        this.ticksStanding = 0;
        this.healing = -1;
        this.noPlaceToHeal = false;
    }

    public boolean isInHop() {
        return this.inHop;
    }

    /** Whether this is the first try at this place */
    public boolean isFirst() {
        return this.hops == 1;
    }
}
