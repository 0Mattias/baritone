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
import java.util.function.IntBinaryOperator;

/**
 * A player in a layer of air with a floor, a roof and maybe a wall or mountains, moved by the elytra step that {@link SwarmAir}
 * looks ahead with. So this can't show that the step is right, only what the bot does with it.
 */
final class SwarmSky implements SwarmBot.Body {

    static final double GRAVITY = 0.08;

    final double floor;
    final double roof;
    /**
     * Everything from this x on is stone
     */
    double wall = Double.POSITIVE_INFINITY;
    /**
     * How high the ground is in a column of blocks, where that is higher than the floor
     */
    IntBinaryOperator ground = (x, z) -> Integer.MIN_VALUE;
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
    int crashes;
    float health = 20;
    List<SwarmBot.Other> others = new ArrayList<>();

    SwarmSky(final double floor, final double roof, final Vec3 pos) {
        this.floor = floor;
        this.roof = roof;
        this.pos = pos;
    }

    void move(final SwarmBot.Move move) {
        final boolean jump = move.jump && !this.jumpHeld;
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
        if (this.gliding) {
            this.motion = SwarmAir.glide(this.motion, this.look, this.burning > 0);
        } else {
            this.motion = new Vec3(this.motion.x * 0.91, (this.motion.y - GRAVITY) * 0.98, this.motion.z * 0.91);
        }
        this.burning = Math.max(0, this.burning - 1);
        Vec3 to = this.pos.add(this.motion);
        this.landed = false;
        if (this.motion.y < 0 && this.hits(this.pos, to) && !this.hits(this.pos, new Vec3(to.x, this.pos.y, to.z))) {
            // on top of it, not into the side
            to = new Vec3(to.x, this.pos.y, to.z);
            this.motion = new Vec3(this.motion.x * 0.5, 0, this.motion.z * 0.5);
            this.gliding = false;
            this.landed = true;
        } else if (to.x + 0.3 > this.wall || to.y + 0.6 > this.roof || this.hits(this.pos, to)) {
            this.crashes++;
            this.health -= Math.max(0, (float) Math.sqrt(this.motion.x * this.motion.x + this.motion.z * this.motion.z) * 10 - 3);
            to = this.pos;
            this.motion = Vec3.ZERO;
        }
        if (to.y <= this.floor) {
            to = new Vec3(to.x, this.floor, to.z);
            this.motion = new Vec3(this.motion.x * 0.5, 0, this.motion.z * 0.5);
            this.gliding = false;
        }
        this.pos = to;
    }

    /**
     * On the way there in small steps, the hitbox as it is
     */
    private boolean hits(final Vec3 from, final Vec3 to) {
        final Vec3 way = to.subtract(from);
        final int steps = (int) Math.ceil(way.length() / 0.25);
        for (int i = 1; i <= steps; i++) {
            if (this.inGround(from.add(way.scale((double) i / steps)), 0)) {
                return true;
            }
        }
        return false;
    }

    private boolean inGround(final Vec3 feet, final double clearance) {
        final double side = 0.3 + clearance;
        for (int x = (int) Math.floor(feet.x - side); x <= Math.floor(feet.x + side); x++) {
            for (int z = (int) Math.floor(feet.z - side); z <= Math.floor(feet.z + side); z++) {
                if (feet.y - clearance < this.ground.applyAsInt(x, z) - 1e-6) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean touches(final Vec3 feet) {
        return feet.y < this.floor + 0.3 || feet.y + 0.9 > this.roof || feet.x + 0.6 > this.wall || this.inGround(feet, 0.3);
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

    @Override
    public List<SwarmBot.Other> others() {
        return this.others;
    }
}
