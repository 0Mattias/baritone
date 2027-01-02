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

package baritone.process;

import baritone.process.swarm.SwarmBox;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * What a bot of a swarm leaves alone while it works on foot. Never changes once it's made, because paths are looked for on
 * another thread.
 */
public final class SwarmLimits {

    /**
     * What is right the way it is
     */
    public interface Plan {
        boolean isRight(int x, int y, int z, BlockState current);
    }

    /**
     * How much more it costs to dig what is spared. A block of the building costs less, that is put back
     */
    public static final double SPARED = 30;

    private final SwarmBox[] off;
    private final SwarmBox site;
    private final Plan plan;
    private final int fall;
    private final Plan ground;
    private final Plan free;
    private final SwarmBox under;

    /**
     * @param off  parts that others are at work on. nothing there is dug away, and nothing is put there
     * @param site where something to stand on may be put, because somebody takes it away again there. {@code null} for anywhere
     * @param plan what isn't dug away because it's right, or {@code null}
     */
    public SwarmLimits(final List<SwarmBox> off, final SwarmBox site, final Plan plan) {
        this(off.toArray(new SwarmBox[0]), site, plan, 0, null, null, null);
    }

    private SwarmLimits(final SwarmBox[] off, final SwarmBox site, final Plan plan, final int fall, final Plan ground, final Plan free, final SwarmBox under) {
        this.off = off;
        this.site = site;
        this.plan = plan;
        this.fall = fall;
        this.ground = ground;
        this.free = free;
        this.under = under;
    }

    /**
     * The same, but it may jump down this far, even if that hurts a little
     */
    SwarmLimits falling(final int blocks) {
        return new SwarmLimits(this.off, this.site, this.plan, blocks, this.ground, this.free, this.under);
    }

    /**
     * The same, but it digs in there only when any other way is much longer, because nobody fills that in again
     */
    SwarmLimits sparing(final Plan ground) {
        return new SwarmLimits(this.off, this.site, this.plan, this.fall, ground, this.free, this.under);
    }

    /**
     * The same, but it may put something to stand on into what stays free, also where others are at work, and nowhere else. At a
     * keep they stood in a corner of somebody else's part, with no way up, and dug one through the walls. And where a post was to
     * come somebody had put dirt, and whoever came with the post dug it out of the finished wall below that
     */
    SwarmLimits climbing(final Plan free) {
        return new SwarmLimits(this.off, this.site, this.plan, this.fall, this.ground, free, this.under);
    }

    /**
     * The same, but above that it puts nothing. With no other way two of them built a bridge from one tower of a castle to the other, in the
     * air above all of it. Nobody looks for steps up there, so seven of them stayed
     */
    SwarmLimits under(final SwarmBox building) {
        return new SwarmLimits(this.off, this.site, this.plan, this.fall, this.ground, this.free, building);
    }

    /**
     * Whether it's one of several that climb around at the same building, on each other's steps
     */
    public boolean climbs() {
        return this.free != null;
    }

    public boolean spares(final int x, final int y, final int z, final BlockState current) {
        return this.ground != null && this.ground.isRight(x, y, z, current);
    }

    /**
     * How far down it may jump, or 0 for as far as always
     */
    public int fall() {
        return this.fall;
    }

    /**
     * Whether others are at work there
     */
    public boolean isOff(final int x, final int y, final int z) {
        for (final SwarmBox box : this.off) {
            if (box.has(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    public boolean mayPlace(final int x, final int y, final int z) {
        if (this.under != null && y > this.under.maxY && this.under.has(x, this.under.maxY, z)) {
            return false;
        }
        return (this.site == null || this.site.has(x, y, z)) && (this.free == null ? !this.isOff(x, y, z) : this.free.isRight(x, y, z, Blocks.AIR.defaultBlockState()));
    }

    public boolean mayBreak(final int x, final int y, final int z, final BlockState current) {
        return !this.isOff(x, y, z) && (this.plan == null || !this.plan.isRight(x, y, z, current));
    }
}
