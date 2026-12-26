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

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.IntBinaryOperator;

/**
 * A player in a layer of air with a floor, a roof and maybe a wall or mountains, moved by the elytra step that {@link SwarmAir}
 * looks ahead with. So this can't show that the step is right, only what the bot does with it.
 */
class SwarmSky implements SwarmBot.Body {

    static final double GRAVITY = 0.08;

    final double floor;
    double roof;
    /**
     * Everything from this x on is stone
     */
    double wall = Double.POSITIVE_INFINITY;
    /**
     * How high the ground is in a column of blocks, where that is higher than the floor
     */
    IntBinaryOperator ground = (x, z) -> Integer.MIN_VALUE;
    /**
     * How high lava stands in a column of blocks. It holds nobody up, and it counts as something to stay clear of
     */
    IntBinaryOperator lava = (x, z) -> Integer.MIN_VALUE;
    /**
     * How high the water stands, everywhere that the ground is lower
     */
    double sea = Double.NEGATIVE_INFINITY;
    /**
     * Ticks with the eyes under water
     */
    int held;
    /**
     * Where the ground hurts
     */
    BiPredicate<Integer, Integer> hot = (x, z) -> false;
    boolean burnt;
    /**
     * Whether that is magma, which does nothing to whoever sneaks
     */
    boolean magma = true;
    int scorched;
    /**
     * Nothing from this x on is loaded
     */
    double edge = Double.POSITIVE_INFINITY;
    /**
     * How many ticks a point of the elytra lasts, 0 for good
     */
    int wear;
    int unbreaking;
    private int worn;
    Vec3 pos;
    Vec3 motion = Vec3.ZERO;
    Vec3 look = new Vec3(1, 0, 0);
    boolean gliding;
    boolean jumpHeld;
    int burning;
    int fireworks = 64;
    int elytra = 400;
    int used;
    boolean landed;
    /**
     * A glide goes on for a moment on the ground, until the server has seen that too
     */
    private int groundTicks;
    /**
     * The server says nothing, so a glide that has come to the ground goes on there
     */
    boolean silent;
    int crashes;
    float health = 20;
    double highest;
    /**
     * How far this has fallen, as the game counts it: a glide that sinks slower than half a block a tick starts it over, and
     * anything faster adds up until the feet touch something
     */
    double fallen;
    int falls;
    List<SwarmBot.Other> others = new ArrayList<>();
    SwarmPlace place = new SwarmPlace("test", "minecraft:overworld", false);
    /**
     * A block of air this high above the ground, and then stone, for whoever stands here. NaN for open sky
     */
    double ceiling = Double.NaN;
    private boolean lying;
    private boolean refused;
    /**
     * For this many ticks after it takes over, the pathfinder glides on level, and uses a firework only when it gets slow. That
     * is what flights in the real game did, and how they hit the slope in front of them
     */
    int coasts;
    /**
     * Baritone's pathfinder, or {@code null} while it has nothing to do. It goes along a line and never crashes, so it can't
     * show how a real one flies, only what the bot does before and after
     */
    Route route;
    int routesAsked;
    /**
     * What the next routes do: how long the search takes, and after how many ticks of flying the pathfinder is gone
     */
    int searchTicks = 10;
    int routeBreaks = Integer.MAX_VALUE;
    boolean lowOnFireworks;
    String refusal;

    static final class Route {
        Vec3 to;
        int searching;
        int breaks;
        int coasted;
        boolean here;
        boolean landing;
        int sitting = 5;
    }

    SwarmSky(final double floor, final double roof, final Vec3 pos) {
        this.floor = floor;
        this.roof = roof;
        this.pos = pos;
    }

    void move(final SwarmBot.Move move) {
        if (this.route != null && --this.route.searching < 0 && move.hands == SwarmBot.Hands.ROUTE) {
            this.follow();
            return;
        }
        if (move.hands == SwarmBot.Hands.ROUTE) {
            throw new AssertionError("nobody flies");
        }
        if (move.hands == SwarmBot.Hands.OWN) {
            this.route = null;
        }
        if (this.inWater()) {
            this.swim(move);
            return;
        }
        this.held = 0;
        final boolean jump = move.jump && !this.jumpHeld;
        final boolean low = !Double.isNaN(this.ceiling);
        if (low && this.refused) {
            this.refused = false;
            this.gliding = false;
            this.lying = true;
            this.jumpHeld = move.jump;
            return;
        }
        if (low && this.onGround() && !this.gliding) {
            final boolean lay = this.lying;
            this.lying = false; // it stands up at the end of the tick
            this.jumpHeld = move.jump;
            // jumps as low as it lay, and the server puts it back. the glide that starts then ends at once, with no firework
            this.refused = jump && lay;
            this.gliding = this.refused;
            if (!jump || lay) {
                return;
            }
            this.pos = this.pos.add(0, this.ceiling - 1.8, 0); // as high as it gets. out of there it's in the air
            this.motion = new Vec3(0, -GRAVITY, 0);
            this.landed = false;
            return;
        }
        if (low && jump) {
            this.ceiling = Double.NaN; // a glide gets out at the side
        }
        if (jump && this.onGround()) {
            this.motion = new Vec3(this.motion.x, 0.42, this.motion.z);
        } else if (jump && !this.gliding && this.elytra > 0) {
            this.gliding = true;
        }
        this.jumpHeld = move.jump;
        if (move.look != null) {
            this.look = move.look;
        }
        if (move.firework && this.gliding && this.fireworks > 0) {
            this.fireworks--;
            this.used++;
            this.burning = 25;
        }
        if (move.walk && this.onGround()) {
            // at three tenths of the speed for whoever sneaks
            this.motion = this.motion.add(SwarmPilot.unit(new Vec3(this.look.x, 0, this.look.z)).scale(move.sneak ? 0.0294 : 0.098));
        }
        final boolean glides = this.gliding;
        if (glides) {
            if (this.motion.y > -0.5 && this.fallen > 1) {
                this.fallen = 1;
            }
            this.motion = SwarmAir.glide(this.motion, this.look, this.burning > 0);
        } else {
            // the ground holds back what slides on it. nobody holds it back in the air, over an edge for instance
            final double slows = this.onGround() ? 0.6 * 0.91 : 0.91;
            this.motion = new Vec3(this.motion.x * slows, (this.motion.y - GRAVITY) * 0.98, this.motion.z * slows);
        }
        this.burning = Math.max(0, this.burning - 1);
        if (this.gliding && this.wear > 0 && ++this.worn % this.wear == 0) {
            this.elytra--;
            this.gliding = this.elytra > 1;
        }
        // as the game does it: up or down first, then along the longer of x and z, then along the other
        final Vec3 before = move.sneak && this.motion.y <= 0 && this.holds(this.pos) ? this.keptFromTheEdge(this.motion) : this.motion;
        final Vec3 lower = this.slide(this.pos, new Vec3(0, before.y, 0));
        this.landed = lower == null && before.y < 0 || this.pos.y + before.y <= this.floor;
        if (this.landed) {
            final int damage = (int) Math.ceil(this.fallen - 3);
            if (damage > 0) {
                this.falls++;
                this.health -= damage;
            }
            this.fallen = 0;
        } else {
            this.fallen = Math.max(0, this.fallen - Math.min(0, before.y));
        }
        Vec3 to = lower == null ? this.pos : lower;
        final boolean zFirst = Math.abs(before.x) < Math.abs(before.z);
        double x = before.x;
        double z = before.z;
        for (int leg = 0; leg < 2; leg++) {
            final boolean alongZ = zFirst == (leg == 0);
            final Vec3 slid = this.slide(to, alongZ ? new Vec3(0, 0, z) : new Vec3(x, 0, 0));
            if (slid != null) {
                to = slid;
            } else if (alongZ) {
                z = 0;
            } else {
                x = 0;
            }
        }
        // only a wall takes speed. whoever is kept from an edge still has it, until the ground has slowed it down
        final Vec3 stopped = new Vec3(x == before.x ? this.motion.x : 0, 0, z == before.z ? this.motion.z : 0);
        final double lost = Math.sqrt(this.motion.x * this.motion.x + this.motion.z * this.motion.z) - Math.sqrt(stopped.x * stopped.x + stopped.z * stopped.z);
        this.motion = new Vec3(still(stopped.x), lower == null ? 0 : before.y, still(stopped.z));
        this.groundTicks = !glides ? 0 : this.landed ? this.groundTicks + 1 : this.groundTicks > 0 ? 2 : 0;
        if (this.groundTicks > 1 && !this.silent) {
            this.lying = this.gliding;
            this.gliding = false;
            this.groundTicks = 0;
        }
        if (glides && lost > 0) {
            this.crashes++;
            this.health -= (float) Math.max(0, lost * 10 - 3);
        }
        if (to.y <= this.floor) {
            to = new Vec3(to.x, this.floor, to.z);
            this.motion = new Vec3(this.motion.x * 0.5, 0, this.motion.z * 0.5);
            this.lying |= this.gliding;
            this.gliding = false;
        }
        this.pos = to;
        this.scorched += this.onGround() && this.hurts(this.pos) && !(this.magma && move.sneak) ? 1 : 0;
        this.burnt |= to.y < this.lava.applyAsInt((int) Math.floor(to.x), (int) Math.floor(to.z));
    }

    private void swim(final SwarmBot.Move move) {
        this.held = this.pos.y + (this.gliding ? 0.4 : 1.62) < this.sea ? this.held + 1 : 0;
        this.jumpHeld = move.jump;
        // up to there the game takes it for a puddle, and jumps
        final boolean puddle = this.onGround() && this.sea - this.pos.y <= 0.4;
        final Vec3 way = this.motion.add(0, !move.jump ? 0 : puddle ? 0.42 : 0.04, 0);
        final Vec3 to = this.slide(this.pos, way);
        this.landed = to == null || to.y <= this.floor;
        this.gliding &= !this.landed && !move.fold;
        this.pos = this.landed ? new Vec3(this.pos.x, Math.max(this.pos.y, this.floor), this.pos.z) : to;
        this.motion = this.landed ? Vec3.ZERO : way.scale(0.8).subtract(0, 0.005, 0);
        this.fallen = 0;
    }

    private void follow() {
        if (this.gliding && !this.route.landing && this.route.coasted++ < this.coasts) {
            final SwarmBot.Move on = new SwarmBot.Move();
            on.hands = SwarmBot.Hands.MEANWHILE;
            on.look = SwarmPilot.unit(new Vec3(this.route.to.x - this.pos.x, 0, this.route.to.z - this.pos.z));
            on.firework = this.burning == 0 && Math.hypot(this.motion.x, this.motion.z) < 1.2;
            this.move(on);
            return;
        }
        final Vec3 before = this.pos;
        this.jumpHeld = false;
        this.burning = 0;
        if (!this.gliding) {
            this.motion = Vec3.ZERO;
            if (!this.route.landing || --this.route.sitting == 0) {
                this.route = null;
            }
            return;
        }
        if (--this.route.breaks < 0) {
            this.route = null;
            return;
        }
        final double left = Math.hypot(this.route.to.x - this.pos.x, this.route.to.z - this.pos.z);
        this.route.landing |= this.route.here || this.lowOnFireworks || left < 3;
        Vec3 way = new Vec3(this.route.to.x - this.pos.x, 0, this.route.to.z - this.pos.z);
        way = left < 1.6 ? way : way.scale(1.6 / left);
        double top = this.floor;
        for (int i = 0; i < 40; i++) {
            final Vec3 there = this.pos.add(way.scale(i));
            top = Math.max(top, this.ground.applyAsInt((int) Math.floor(there.x), (int) Math.floor(there.z)));
        }
        if (this.route.landing) {
            final double ground = this.dryGround(this.pos);
            if (Double.isNaN(ground) && left < 3) {
                this.route.to = this.route.to.add(48, 0, 0); // on until there is something dry
            }
            this.landed = !Double.isNaN(ground) && this.pos.y - 0.4 <= ground;
            this.pos = this.landed ? new Vec3(this.pos.x, ground, this.pos.z) : Double.isNaN(ground) ? this.pos.add(way) : this.pos.add(0, -0.4, 0);
            this.gliding = !this.landed;
        } else {
            this.pos = this.pos.add(way.x, Math.max(-1, Math.min(1, Math.min(top + 20, this.roof - 5) - this.pos.y)), way.z);
            if (++this.used % 30 == 0) {
                this.fireworks--;
            }
        }
        this.motion = this.pos.subtract(before);
        this.look = SwarmPilot.unit(this.motion);
        this.fallen = 0;
    }

    /**
     * Whoever sneaks doesn't walk or slide over an edge, only up to it
     */
    private Vec3 keptFromTheEdge(final Vec3 way) {
        double x = way.x;
        double z = way.z;
        while (x != 0 && !this.holds(this.pos.add(x, 0, 0))) {
            x = shorter(x);
        }
        while (z != 0 && !this.holds(this.pos.add(0, 0, z))) {
            z = shorter(z);
        }
        while (x != 0 && z != 0 && !this.holds(this.pos.add(x, 0, z))) {
            x = shorter(x);
            z = shorter(z);
        }
        return new Vec3(x, way.y, z);
    }

    /**
     * The game takes anything this slow for standing
     */
    private static double still(final double speed) {
        return Math.abs(speed) < 0.003 ? 0 : speed;
    }

    private static double shorter(final double way) {
        return Math.abs(way) < 0.05 ? 0 : way - Math.copySign(0.05, way);
    }

    /**
     * Whether there is ground no deeper than a step under these feet
     */
    private boolean holds(final Vec3 feet) {
        return this.inGround(feet.subtract(0, 0.6, 0), 0) || feet.y - 0.6 < this.floor;
    }

    /**
     * To the end of a way along one axis, or null when there is something in between
     */
    private Vec3 slide(final Vec3 from, final Vec3 way) {
        final int steps = (int) Math.ceil(way.length() / 0.25);
        for (int i = 1; i <= steps; i++) {
            final Vec3 at = from.add(way.scale((double) i / steps));
            if (at.x + 0.3 > this.wall || at.y + 0.6 > this.roof || this.inGround(at, 0)) {
                return null;
            }
        }
        return from.add(way);
    }

    private boolean inGround(final Vec3 feet, final double clearance) {
        return under(this.ground, feet, clearance);
    }

    private static boolean under(final IntBinaryOperator top, final Vec3 feet, final double clearance) {
        final double side = 0.3 + clearance;
        for (int x = (int) Math.floor(feet.x - side); x <= Math.floor(feet.x + side); x++) {
            for (int z = (int) Math.floor(feet.z - side); z <= Math.floor(feet.z + side); z++) {
                if (feet.y - clearance < top.applyAsInt(x, z) - 1e-6) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean touches(final Vec3 feet, final Vec3 way) {
        final int steps = (int) Math.ceil(way.length() / 0.25);
        for (int i = 1; i <= steps; i++) {
            if (this.touches(feet.add(way.scale((double) i / steps)), Vec3.ZERO)) {
                return true;
            }
        }
        return feet.y < Math.max(this.floor, this.sea) + 0.3 || feet.y + 0.9 > this.roof || feet.x + 0.6 > this.wall || this.inGround(feet, 0.3) || under(this.lava, feet, 0.3);
    }

    @Override
    public Vec3 position() {
        return this.pos;
    }

    @Override
    public Vec3 motion() {
        return this.motion;
    }

    @Override
    public float[] rotation() {
        return new float[]{(float) Math.toDegrees(Math.atan2(-this.look.x, this.look.z)), (float) Math.toDegrees(-Math.asin(this.look.y))};
    }

    @Override
    public float health() {
        return this.health;
    }

    @Override
    public boolean gliding() {
        return this.gliding;
    }

    @Override
    public boolean onGround() {
        return this.landed || this.pos.y <= this.floor;
    }

    @Override
    public boolean inDeepWater() {
        return this.inWater() && this.sea - this.floor > 1.5;
    }

    @Override
    public boolean inWater() {
        return this.pos.y < this.sea;
    }

    @Override
    public boolean onMagma() {
        return this.magma && this.onGround() && this.hurts(this.pos);
    }

    @Override
    public boolean boosted() {
        return this.burning > 0;
    }

    @Override
    public int fireworks() {
        return this.fireworks;
    }

    @Override
    public int elytra() {
        return this.elytra;
    }

    public int unbreaking() {
        return this.unbreaking;
    }

    @Override
    public List<SwarmBot.Other> others() {
        return this.others;
    }

    @Override
    public boolean hurts(final Vec3 feet) {
        return this.hot.test((int) Math.floor(feet.x), (int) Math.floor(feet.z));
    }

    @Override
    public boolean loaded(final Vec3 at) {
        return at.x < this.edge;
    }

    @Override
    public double dryGround(final Vec3 from) {
        final int x = (int) Math.floor(from.x);
        final int z = (int) Math.floor(from.z);
        final double top = Math.max(this.floor, this.ground.applyAsInt(x, z));
        if (from.x >= this.wall) {
            return Math.floor(from.y) + 1; // in the rock
        }
        return Math.max(this.sea, this.lava.applyAsInt(x, z)) > top ? Double.NaN : top;
    }

    @Override
    public SwarmPlace place() {
        return this.place;
    }

    @Override
    public SwarmBot.Route route() {
        return this.route == null ? SwarmBot.Route.NONE : this.route.searching > 0 ? SwarmBot.Route.SEARCHING
                : this.route.landing ? SwarmBot.Route.LANDING : SwarmBot.Route.READY;
    }

    @Override
    public String findRoute(final Vec3 to) {
        this.routesAsked++;
        if (this.refusal != null) {
            return this.refusal;
        }
        this.route = new Route();
        this.route.to = to;
        this.route.searching = this.searchTicks;
        this.route.breaks = this.routeBreaks;
        return null;
    }

    @Override
    public void landByRoute() {
        this.route.here = true;
    }

    @Override
    public List<Vec3> routeAhead() {
        final List<Vec3> ahead = new ArrayList<>();
        for (int i = 0; i <= 100; i++) {
            ahead.add(this.pos.add(this.route.to.subtract(this.pos).scale(i / 100.0)));
        }
        return ahead;
    }
}
