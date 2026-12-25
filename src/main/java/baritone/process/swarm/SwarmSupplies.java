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

import java.util.HashMap;
import java.util.Map;

/**
 * What to do at the supplies, one thing after the other: put on the best elytra that is in the bag already, take what is still
 * missing out of the chest, and put that on. All of it is work that {@link SwarmWork} knows.
 */
final class SwarmSupplies {

    static final String ELYTRA = "elytra";
    static final String FIREWORKS = "firework_rocket";
    // it lands within this of the chest, see SwarmTrip, and walks the rest
    private static final double NEAR = 150;
    private static final String WEAR = "supplies: wear";
    private static final String TAKE = "supplies: take";
    private static final String WEAR_NEW = "supplies: wear new";

    /**
     * The newest one for these supplies
     */
    SwarmOrder order;
    // somebody may fill up the chest, so it looks again after a minute
    private static final int AGAIN_TICKS = 1200;
    // the pathfinder came down halfway, and there is enough left to go on. so it does, but not over and over again
    private static final int GO_ON_TICKS = 40;
    private static final int GO_ON_TIMES = 2;
    // a glide wears an elytra by one a second
    private static final double SPARE_SECONDS = 30;
    private static final double BLOCKS_A_SECOND = 25;
    private static final double BLOCKS_A_FIREWORK = 45;
    private static final int STAND_TICKS = 100;
    // when none of so many was good enough, no more of them are taken out
    private static final int MAX_ELYTRA = 3;

    /**
     * Why there is no more to get here, or {@code null}
     */
    private String problem;
    private long problemAt;
    private String said;
    private String stage;
    private int elytra;
    private long failedAt = Long.MIN_VALUE;
    private int cameDown;
    private long inAirSince;
    private long lastInAir = Long.MIN_VALUE / 2;

    SwarmSupplies(final SwarmOrder order) {
        this.order = order;
    }

    boolean goesOnWith(final SwarmOrder other) {
        return this.order.told.at.equals(other.told.at) && this.order.rockets == other.rockets && this.order.wing == other.wing;
    }

    boolean isThere(final SwarmBot.Body body) {
        return this.away(body) < NEAR;
    }

    private double away(final SwarmBot.Body body) {
        final double x = body.position().x - this.order.told.at.x;
        final double z = body.position().z - this.order.told.at.z;
        return Math.sqrt(x * x + z * z);
    }

    /**
     * Whether what it has lasts for the way: up, there, and down again. Better to stay on the ground than to fall halfway
     */
    boolean canFly(final SwarmBot.Body body) {
        final double away = this.away(body);
        return body.elytra() > 1 + SPARE_SECONDS + away / BLOCKS_A_SECOND && body.fireworks() > away / BLOCKS_A_FIREWORK;
    }

    /**
     * Whether it may soon stand on the ground, when it isn't there and doesn't fly
     */
    boolean waits(final long now) {
        if (now - this.lastInAir > 1) {
            this.inAirSince = now;
        }
        this.lastInAir = now;
        return now - this.inAirSince < STAND_TICKS;
    }

    /**
     * From the first thing on again, once it's there
     */
    void begin() {
        this.stage = null;
        this.problem = null;
    }

    /**
     * It couldn't fly there
     *
     * @param down whether it stands on the ground somewhere on the way
     */
    void noWay(final long now, final boolean down) {
        this.failedAt = now;
        this.cameDown = down ? this.cameDown + 1 : 0;
    }

    boolean mayFly(final long now) {
        return this.failedAt == Long.MIN_VALUE || now - this.failedAt >= (this.cameDown == 0 || this.cameDown > GO_ON_TIMES ? AGAIN_TICKS : GO_ON_TICKS);
    }

    void fail(final String problem, final long now) {
        this.problem = problem;
        this.problemAt = now;
    }

    /**
     * What it can't do and hasn't said yet, or {@code null}
     */
    String news() {
        if (this.problem == null || this.problem.equals(this.said)) {
            return null;
        }
        this.said = this.problem;
        return this.problem;
    }

    /**
     * @param job the work that is on or over, or {@code null}
     * @param end how it ended, or {@code null} while it hasn't
     * @return what to do now, which may be what it's doing already, or {@code null} for nothing
     */
    SwarmTask next(final SwarmBot.Body body, final String job, final JsonObject end, final long now) {
        final int rockets = this.order.rockets - body.fireworks();
        final boolean worn = body.elytra() < this.order.wing;
        if (rockets <= 0 && !worn) {
            this.begin(); // all there. what is used up later is fetched again
            this.said = null;
            this.elytra = 0;
            this.cameDown = 0;
            return null;
        }
        if (this.problem != null) {
            if (now - this.problemAt < AGAIN_TICKS) {
                return null;
            }
            this.begin();
        }
        final boolean over = this.stage != null && this.stage.equals(job) && end != null;
        if (this.stage == null) {
            this.stage = worn ? WEAR : TAKE;
        } else if (over && this.stage.equals(WEAR)) {
            this.stage = TAKE; // whether or not there was one
            this.elytra++;
        } else if (over && this.stage.equals(TAKE)) {
            if (!"done".equals(end.get("is").getAsString())) {
                final String why = end.has("why") ? end.get("why").getAsString() : "";
                this.fail(SwarmWork.FULL.equals(why) ? "no room for the supplies" : "can't get to the supplies", now);
                return null;
            }
            if (!worn) {
                this.fail("not enough fireworks at the supplies", now);
                return null;
            }
            this.stage = WEAR_NEW;
        } else if (over) {
            this.fail(worn ? "no good elytra at the supplies" : "not enough fireworks at the supplies", now);
            return null;
        }
        switch (this.stage) {
            case TAKE:
                final Map<String, Integer> goods = new HashMap<>();
                if (rockets > 0) {
                    goods.put(FIREWORKS, rockets);
                }
                if (worn && this.elytra <= MAX_ELYTRA) {
                    goods.put(ELYTRA, 1);
                }
                final int[] chest = {(int) Math.floor(this.order.told.at.x), (int) Math.floor(this.order.told.at.y), (int) Math.floor(this.order.told.at.z)};
                return SwarmTask.chest(TAKE, false, chest, goods);
            default:
                return SwarmTask.wearFresh(this.stage, ELYTRA, "chest");
        }
    }
}
