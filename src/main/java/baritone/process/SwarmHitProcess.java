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

import baritone.Baritone;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.pathing.goals.GoalRunAway;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.PolarBear;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Goes after a mob or an animal for a bot of a swarm and hits it until it's gone. An item frame counts too, because that is how
 * one gets what is in it. A player never does: that's what the planner's {@code meet} is for.
 */
public final class SwarmHitProcess extends SwarmSkillProcess {

    // further away than this the server stops telling about many of them. one that is gone was not killed then
    private static final double GONE = 24;
    private static final float DOWN = 70;
    // without this it would hit with a sword that isn't ready, which does next to nothing
    private static final float READY = 0.95F;
    private static final double MARGIN = 0.2;
    // the server says what a hit did, and until then nothing has to change
    private static final int HITS_WITHOUT_EFFECT = 12;
    // an enderman takes its time to come back
    private static final int QUIET_TICKS = 100;

    // a creeper goes off a second and a half after it has come this near, unless somebody gets far enough away
    private static final double CREEPER_FAR = 8;
    private static final float SHIELD_UP = 0.4F;
    private static final float SHIELD_DOWN = 0.85F;

    private static final int DRAW_TICKS = 3;
    private static final double LET_COME = 6;
    private static final int WAIT_TICKS = 60;
    private static final double SHORT_ARMS = 2.4;

    private double last;
    private int drawn;
    private boolean backsOff;
    private boolean blocks;
    private float health;
    private int hits;
    private double nearest;
    private int quiet;

    public SwarmHitProcess(final Baritone baritone) {
        super(baritone);
    }

    @Override
    protected void start() {
        this.last = Double.MAX_VALUE;
        this.health = Float.MAX_VALUE;
        this.hits = 0;
        this.nearest = Double.MAX_VALUE;
        this.quiet = 0;
        this.backsOff = false;
        this.drawn = 0;
    }

    @Override
    protected void stop() {
        this.shield(false);
    }

    @Override
    boolean isGettingOn() {
        return this.isActive() && this.quiet < QUIET_TICKS;
    }

    /**
     * Why it won't, or {@code null}
     */
    String refuses(final int id) {
        final Entity target = ctx.world().getEntity(id);
        return target instanceof Player ? "doesn't hit players like this" : target == null || mayHit(target) ? null : "doesn't hit that";
    }

    /**
     * Not a player, and no animal of somebody's. A server throws out whoever hits a thing that lies on the ground
     */
    private static boolean mayHit(final Entity target) {
        return target instanceof ItemFrame || target instanceof LivingEntity && !(target instanceof Player) && !isSomebodys(target);
    }

    static boolean isSomebodys(final Entity entity) {
        return entity.hasCustomName() || entity instanceof TamableAnimal && ((TamableAnimal) entity).isTame() || entity instanceof AbstractHorse && ((AbstractHorse) entity).isTamed();
    }

    @Override
    protected PathingCommand work(final boolean isSafeToCancel) {
        final Entity target = ctx.world().getEntity(this.task.id);
        if (target == null || target.isRemoved() || target instanceof LivingEntity && ((LivingEntity) target).isDeadOrDying()
                || target instanceof ItemFrame && ((ItemFrame) target).getItem().isEmpty()) {
            return this.end(this.last < GONE ? State.DONE : State.NO_WAY);
        }
        if (!mayHit(target)) {
            return this.end(State.NO_WAY);
        }
        this.last = target.distanceTo(ctx.player());
        this.quiet++;
        if (this.last < this.nearest - 1) {
            this.nearest = this.last;
            this.quiet = 0;
        }
        if (target instanceof LivingEntity && ((LivingEntity) target).getHealth() < this.health) {
            this.health = ((LivingEntity) target).getHealth();
            this.hits = 0;
            this.quiet = 0;
        }
        if (this.hits > HITS_WITHOUT_EFFECT) {
            return this.end(State.NOTHING);
        }
        if (this.task.what != null) {
            final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
            final ItemStack before = ctx.player().getMainHandItem();
            this.take(what); // and with bare hands if it has none, because standing there is worse
            if (!ItemStack.isSameItem(before, ctx.player().getMainHandItem())) {
                this.drawn = DRAW_TICKS; // the server takes the next hit for one with what it had before
            }
        }
        this.drawn--;
        if (target instanceof Creeper) {
            final PathingCommand careful = this.mind((Creeper) target, isSafeToCancel);
            if (careful != null) {
                return careful;
            }
        }
        final Vec3 eyes = ctx.player().getEyePosition(1);
        final AABB box = target.getBoundingBox();
        final Vec3 nearest = new Vec3(clamp(eyes.x, box.minX, box.maxX), clamp(eyes.y, box.minY, box.maxY), clamp(eyes.z, box.minZ, box.maxZ));
        final double reach = ctx.player().entityInteractionRange() - MARGIN;
        final Vec3 aim = nearest.distanceTo(eyes) >= reach ? null : target instanceof ItemFrame ? nearest.lerp(box.getCenter(), 0.5) : this.see(eyes, box, nearest, reach);
        final boolean inReach = aim != null;
        final PathingCommand after = new PathingCommand(new GoalNear(target.blockPosition(), target instanceof ItemFrame ? 2 : 1), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        if (!inReach) {
            this.shield(false);
        }
        // whoever has to come close to hurt it can be left to come, and every blow throws it back again
        final boolean waits = !this.task.stay && isSafeToCancel && isMelee(target) && this.last < LET_COME && this.quiet < WAIT_TICKS && !this.hasShield();
        if (waits && (!inReach || ctx.player().getAttackStrengthScale(0) < READY)) {
            final Rotation at = RotationUtils.calcRotationFromVec3d(eyes, target.getBoundingBox().getCenter(), ctx.playerRotations());
            baritone.getLookBehavior().updateTarget(at, true);
            this.stepBack(at);
            return STAY;
        }
        if (!inReach && this.task.stay) {
            if (isSafeToCancel) {
                final Rotation at = RotationUtils.calcRotationFromVec3d(eyes, target.getEyePosition(), ctx.playerRotations());
                // that's what makes an enderman angry. but it stands still for as long as somebody looks at it, and from close by it
                // goes somewhere else, so then this looks at the ground until it's here
                final boolean comes = target instanceof EnderMan && ((EnderMan) target).isCreepy();
                baritone.getLookBehavior().updateTarget(comes ? new Rotation(at.getYaw(), DOWN) : at, true);
            }
            return STAY;
        }
        if (!inReach) {
            return after;
        }
        final Rotation look = RotationUtils.calcRotationFromVec3d(eyes, aim, ctx.playerRotations());
        if (isSafeToCancel) {
            baritone.getLookBehavior().updateTarget(look, true);
        }
        final float strength = ctx.player().getAttackStrengthScale(0);
        // between two blows there is time to hold up the shield, against whoever hits or shoots back
        final boolean covers = target instanceof Enemy && this.hasShield() && strength < SHIELD_DOWN;
        this.shield(covers);
        if (!covers && strength >= READY && this.drawn <= 0) {
            this.looking(look, () -> {
                ctx.minecraft().gameMode.attack(ctx.player(), target);
                ctx.player().swing(InteractionHand.MAIN_HAND);
            });
            this.hits++;
            this.backsOff = target instanceof Creeper && !this.hasShield();
        }
        return isSafeToCancel || this.task.stay ? STAY : after;
    }

    /**
     * It goes off when somebody stays close to it for long enough. Behind a shield that does nothing. Without one the only way is to
     * hit it, get away until it has calmed down, and come back
     *
     * @return {@code null} when it's safe to go for it
     */
    private PathingCommand mind(final Creeper creeper, final boolean isSafeToCancel) {
        final boolean shield = this.hasShield();
        final float swelling = creeper.getSwelling(1);
        if (shield && swelling > SHIELD_UP && this.last < CREEPER_FAR) {
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(ctx.player().getEyePosition(1), creeper.getBoundingBox().getCenter(), ctx.playerRotations()), true);
            this.shield(true);
            this.quiet = 0;
            return STAY;
        }
        this.backsOff |= !shield && swelling > SHIELD_UP;
        if (this.backsOff && (this.last >= CREEPER_FAR || shield)) {
            this.backsOff = false;
        }
        if (this.backsOff) {
            this.shield(false);
            this.quiet = 0;
            return new PathingCommand(new GoalRunAway(CREEPER_FAR + 1, creeper.blockPosition()), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        }
        return null;
    }

    private static boolean isMelee(final Entity entity) {
        return entity instanceof Zombie || entity instanceof Spider || entity instanceof WitherSkeleton || entity instanceof AbstractPiglin && !((AbstractPiglin) entity).isHolding(Items.CROSSBOW) || entity instanceof PolarBear;
    }

    /**
     * Their arms are shorter than its own. So with a step back between two blows nobody gets to hit it, as long as there is somewhere
     * to step
     */
    private void stepBack(final Rotation look) {
        if (ctx.entitiesStream().noneMatch(other -> isMelee(other) && other.isAlive() && other.distanceTo(ctx.player()) < SHORT_ARMS)) {
            return;
        }
        final Vec3 back = RotationUtils.calcLookDirectionFromRotation(new Rotation(look.getYaw(), 0)).scale(-0.8);
        final BlockPos to = BlockPos.containing(ctx.playerFeetAsVec().add(back).add(0, 0.1, 0));
        final BlockState floor = ctx.world().getBlockState(to.below());
        if (ctx.world().getBlockState(to).getCollisionShape(ctx.world(), to).isEmpty() && ctx.world().getFluidState(to).isEmpty() && !MovementHelper.avoidWalkingInto(ctx.world().getBlockState(to))
                && ctx.world().getBlockState(to.above()).getCollisionShape(ctx.world(), to.above()).isEmpty()
                && floor.isFaceSturdy(ctx.world(), to.below(), Direction.UP) && !MovementHelper.avoidWalkingInto(floor)) {
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_BACK, true);
        }
    }

    private boolean hasShield() {
        final ItemStack held = ctx.player().getOffhandItem();
        return held.getItem() == Items.SHIELD && !ctx.player().getCooldowns().isOnCooldown(held);
    }

    /**
     * The game lowers it as soon as nobody holds down the key for it
     */
    private void shield(final boolean up) {
        if (up && !ctx.player().isUsingItem()) {
            ctx.minecraft().gameMode.useItem(ctx.player(), InteractionHand.OFF_HAND);
        }
        if (up || this.blocks) {
            ctx.minecraft().options.keyUse.setDown(up);
        }
        if (!up && this.blocks && ctx.player() != null && ctx.player().isUsingItem()) {
            ctx.minecraft().gameMode.releaseUsingItem(ctx.player());
        }
        this.blocks = up;
    }

    /**
     * Any part of it that nothing is in front of, or {@code null}. Its eyes alone don't say: those of an enderman are above the
     * roof that keeps it away
     */
    private Vec3 see(final Vec3 eyes, final AABB box, final Vec3 nearest, final double reach) {
        final Vec3 center = box.getCenter();
        if (nearest.distanceTo(eyes) < 0.1) {
            return center;
        }
        final List<Vec3> points = new ArrayList<>();
        points.add(nearest.lerp(center, 0.5));
        points.add(nearest.lerp(center, 0.1));
        for (final double up : new double[]{0.5, 0.25, 0.75, 0.05, 0.95}) {
            final double y = box.minY + up * box.getYsize();
            points.add(new Vec3(center.x, y, center.z));
            for (final double x : new double[]{0.1, 0.9}) {
                for (final double z : new double[]{0.1, 0.9}) {
                    points.add(new Vec3(box.minX + x * box.getXsize(), y, box.minZ + z * box.getZsize()));
                }
            }
        }
        for (final Vec3 point : points) {
            final Vec3 side = box.clip(eyes, point).orElse(point);
            if (side.distanceTo(eyes) < reach && ctx.world().clip(new ClipContext(eyes, side, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx.player())).getType() == HitResult.Type.MISS) {
                return point;
            }
        }
        return null;
    }

    private static double clamp(final double v, final double min, final double max) {
        return Math.max(min, Math.min(max, v));
    }
}
