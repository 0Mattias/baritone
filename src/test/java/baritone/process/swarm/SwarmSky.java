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

/**
 * A player in an empty layer of air with a floor, a roof and maybe a wall, moved by the elytra step that {@link SwarmAir}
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
    Vec3 pos;
    Vec3 motion = Vec3.ZERO;
    Vec3 look = new Vec3(1, 0, 0);
    boolean gliding;
    boolean jumpHeld;
    int burning;
    int fireworks = 64;
    int elytra = 400;
    int used;
    int crashes;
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
        if (to.x + 0.3 > this.wall || to.y + 0.6 > this.roof) {
            this.crashes++;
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

    @Override
    public boolean touches(final Vec3 feet) {
        return feet.y < this.floor + 0.3 || feet.y + 0.9 > this.roof || feet.x + 0.6 > this.wall;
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
        return 20;
    }

    @Override
    public boolean gliding() {
        return this.gliding;
    }

    @Override
    public boolean onGround() {
        return this.pos.y <= this.floor;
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
