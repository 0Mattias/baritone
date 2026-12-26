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
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.polarbear.PolarBear;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.cubemob.Slime;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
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
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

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
    // the server allows for much more. and whoever hits a creeper a tick earlier does it before the fuse burns
    private static final double MARGIN = 0.05;
    // the server says what a hit did, and until then nothing has to change
    private static final int HITS_WITHOUT_EFFECT = 12;
    // an enderman takes its time to come back
    private static final int QUIET_TICKS = 100;

    // a creeper goes off a second and a half after somebody was within three blocks, unless they get further away than seven
    private static final double CREEPER_FAR = 8;
    // a shield takes a moment, and nobody runs behind one. so that's for the end of it
    private static final float SHIELD_UP = 0.7F;
    private static final float SHIELD_DOWN = 0.85F;

    private static final int DRAW_TICKS = 3;
    private static final double LET_COME = 6;
    private static final int WAIT_TICKS = 60;
    private static final double SHORT_ARMS = 2.4;
    private static final double CREEPER_ARMS = 4;

    private static final double SIGHT = 16;
    // about what a stone sword takes off a zombie
    private static final float BLOW = 4;
    // from here on it runs at whoever shoots, and a path would only follow
    private static final double RUN = 8;
    private static final double NEAR = 2;
    private static final double STEP = 0.8;
    // a step has to be good for something
    private static final double WORTH = 0.1;
    private static final double ROOM = 0.5;
    private static final double DEAD_END = 0.3;
    private static final double SEEN = 1;
    private static final double EYES = 1.62;
    // a blow on the way down does half as much again. the way up takes this long
    private static final int RISE_TICKS = 7;
    private static final double LEAP = 4;
    private static final int HUNGRY = 6;
    // a skeleton draws its bow for 20, and then its arrow flies
    private static final int DRAWN = 10;
    // the drowned throw one every two seconds, and hold it up all the time
    private static final int TRIDENT_TICKS = 40;
    private static final int ARROW_TICKS = 8;

    // a sword that is all ready also hits whoever stands beside its target, up to three blocks from the one who holds it.
    // the server counts half a tick more than this, and one or two more or less on the way
    private static final double SWEEP = 3.5;
    private static final float SOFT_FROM = 0.68F;
    private static final float SOFT_TO = 0.8F;
    private static final float SOFT_DOWN = 0.58F; // the shield, as long before that blow as before a hard one

    private enum Ground {
        /**
         * A wall, an edge, or something that nobody should step into
         */
        NONE,
        LEVEL,
        UP
    }

    /**
     * Which keys take it there
     */
    private static final class Step {
        final int forward;
        final int left;
        final Vec3 way;
        final boolean up;

        Step(final int forward, final int left, final Vec3 way, final boolean up) {
            this.forward = forward;
            this.left = left;
            this.way = way;
            this.up = up;
        }
    }

    private double last;
    private int drawn;
    private boolean blocks;
    private boolean cornered;
    private boolean moves;
    private int leap;
    private LivingEntity archer;
    private int arrow;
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
        this.drawn = 0;
        this.cornered = false;
        this.moves = false;
        this.leap = 0;
        this.archer = null;
        this.arrow = 0;
    }

    @Override
    protected void stop() {
        this.shield(false);
        if (this.moves) {
            this.moves = false;
            for (final Input key : new Input[]{Input.MOVE_FORWARD, Input.MOVE_BACK, Input.MOVE_LEFT, Input.MOVE_RIGHT, Input.SPRINT, Input.JUMP}) {
                baritone.getInputOverrideHandler().setInputForceState(key, false);
            }
        }
        this.archer = null;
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
        return target instanceof ItemFrame || target instanceof LivingEntity && !(target instanceof Player) && !(target instanceof ArmorStand) && !isSomebodys(target);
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
        this.leap--;
        this.moves = false;
        final Vec3 eyes = ctx.player().getEyePosition(1);
        final double reach = ctx.player().entityInteractionRange() - MARGIN;
        final float strength = ctx.player().getAttackStrengthScale(0);
        final List<LivingEntity> foes = this.foes(target);
        final boolean soft = this.wouldSweepSomebody();
        if (soft && strength > SOFT_TO && (this.last < LEAP || foes.stream().anyMatch(foe -> foe.distanceTo(ctx.player()) < LEAP))) {
            ctx.player().swing(InteractionHand.MAIN_HAND); // through the air, and from the start again
            ctx.player().resetAttackStrengthTicker();
        }
        final boolean ready = this.drawn <= 0 && (soft ? strength >= SOFT_FROM && strength <= SOFT_TO : strength >= READY);
        final PathingCommand careful = this.mind(foes, eyes, reach, ready, isSafeToCancel);
        if (careful != null) {
            return careful;
        }
        // whoever else is in reach may be the one that hurts it, and the one that is nearly gone is the quickest to be rid of
        Entity prey = target;
        Vec3 aim = this.aimAt(target, eyes, reach);
        int blows = aim != null && target instanceof LivingEntity && target instanceof Enemy ? blows((LivingEntity) target) : Integer.MAX_VALUE;
        for (final LivingEntity foe : foes) {
            final Vec3 at = foe == target || blows(foe) >= blows ? null : this.aimAt(foe, eyes, reach);
            if (at != null) {
                prey = foe;
                aim = at;
                blows = blows(foe);
            }
        }
        final boolean inReach = aim != null;
        final PathingCommand after = new PathingCommand(new GoalNear(target.blockPosition(), target instanceof ItemFrame ? 2 : 1), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        if (!inReach) {
            final LivingEntity archer = isSafeToCancel && this.hasShield() && this.quiet < WAIT_TICKS ? this.archer(foes, eyes) : null;
            this.shield(archer != null);
            if (archer != null) {
                this.lookAt(archer, eyes);
                return STAY;
            }
        }
        final boolean mayStep = !this.task.stay && isSafeToCancel;
        if (mayStep && !(inReach && ready) && this.isBetweenBlows(target, prey, inReach, ready, foes, eyes, strength)) {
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
        // somebody with a bow walks backwards, and every blow throws them out of reach. the path is always where they were
        final boolean runs = mayStep && isShooter(target) && this.last < RUN && (!inReach || prey == target && this.last > NEAR) && this.runAt(target, eyes, !inReach);
        if (!inReach) {
            return runs ? STAY : after;
        }
        if (isSafeToCancel) {
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(eyes, aim, ctx.playerRotations()), true);
        }
        // between two blows there is time to hold up the shield, against whoever hits or shoots back
        final boolean covers = prey instanceof Enemy && this.hasShield() && strength < (soft ? SOFT_DOWN : SHIELD_DOWN);
        this.shield(covers);
        final boolean rises = this.leap > 0 && !ctx.player().onGround() && ctx.player().fallDistance <= 0;
        if (!covers && ready && !rises) {
            this.strike(prey, eyes, aim);
            if (prey == target) {
                this.hits++;
            } else {
                this.quiet = 0;
            }
        }
        return isSafeToCancel || this.task.stay ? STAY : after;
    }

    /**
     * Whether there is a player near, or an animal of somebody's, that its sword would hit along with a mob
     */
    private boolean wouldSweepSomebody() {
        return ctx.player().getMainHandItem().is(ItemTags.SWORDS) && ctx.entitiesStream().anyMatch(other -> other != ctx.player()
                && (other instanceof Player || other instanceof LivingEntity && isSomebodys(other)) && other.isAlive() && other.distanceTo(ctx.player()) < SWEEP);
    }

    private void strike(final Entity prey, final Vec3 eyes, final Vec3 aim) {
        this.looking(RotationUtils.calcRotationFromVec3d(eyes, aim, ctx.playerRotations()), () -> {
            ctx.minecraft().gameMode.attack(ctx.player(), prey);
            ctx.player().swing(InteractionHand.MAIN_HAND);
        });
    }

    private Rotation lookAt(final Entity whom, final Vec3 eyes) {
        final Rotation at = RotationUtils.calcRotationFromVec3d(eyes, whom.getBoundingBox().getCenter(), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(at, true);
        return at;
    }

    /**
     * Where to hit it, or {@code null} if that's out of reach
     */
    private Vec3 aimAt(final Entity whom, final Vec3 eyes, final double reach) {
        final AABB box = whom.getBoundingBox();
        final Vec3 nearest = new Vec3(clamp(eyes.x, box.minX, box.maxX), clamp(eyes.y, box.minY, box.maxY), clamp(eyes.z, box.minZ, box.maxZ));
        return nearest.distanceTo(eyes) >= reach ? null : whom instanceof ItemFrame ? nearest.lerp(box.getCenter(), 0.5) : this.see(eyes, box, nearest, reach);
    }

    /**
     * Whoever is after it, from the nearest on, and the one that it's after itself. Those that only stand about are left alone
     */
    private List<LivingEntity> foes(final Entity target) {
        return ctx.entitiesStream()
                .filter(other -> other instanceof LivingEntity && (other instanceof Enemy || isMelee(other)) && other.isAlive() && other.distanceTo(ctx.player()) < SIGHT && mayHit(other) && (other == target || isAfterIt(other)))
                .map(other -> (LivingEntity) other)
                .sorted(Comparator.comparingDouble(other -> other.distanceTo(ctx.player())))
                .collect(Collectors.toList());
    }

    private static boolean isAfterIt(final Entity other) {
        // a zombie lowers its arms between two blows, and a slime has none
        return other instanceof Zombie && !(other instanceof ZombifiedPiglin) && !(other instanceof Drowned) || other instanceof Slime
                || other instanceof Creeper && ((Creeper) other).getSwellDir() > 0 || other instanceof Mob && ((Mob) other).isAggressive();
    }

    /**
     * How many more it takes, about. A creeper goes before all others, because each blow keeps it away for a while
     */
    private static int blows(final LivingEntity foe) {
        return foe instanceof Creeper ? 0 : Mth.ceil(foe.getHealth() / BLOW);
    }

    /**
     * A creeper goes off when somebody stays close to it for long enough, and a path away from it is found too late. So this runs
     * from the first moment on, wherever there is room
     *
     * @return {@code null} when no fuse burns
     */
    private PathingCommand mind(final List<LivingEntity> foes, final Vec3 eyes, final double reach, final boolean ready, final boolean isSafeToCancel) {
        final Creeper creeper = foes.stream()
                .filter(foe -> foe instanceof Creeper && ((Creeper) foe).getSwellDir() > 0 && foe.distanceTo(ctx.player()) < CREEPER_FAR)
                .map(foe -> (Creeper) foe)
                .findFirst().orElse(null);
        if (creeper == null) {
            this.cornered = false;
            return null;
        }
        this.quiet = 0;
        if (this.hasShield() && creeper.getSwelling(1) > SHIELD_UP) {
            this.lookAt(creeper, eyes);
            this.shield(true);
            return STAY;
        }
        this.shield(false);
        if (ready) {
            Entity prey = creeper; // that's another block between them, or the end of it
            Vec3 aim = this.aimAt(creeper, eyes, reach);
            for (final LivingEntity foe : foes) { // or whoever stands in its way
                if (aim == null) {
                    prey = foe;
                    aim = this.aimAt(foe, eyes, reach);
                }
            }
            if (aim != null) {
                this.strike(prey, eyes, aim);
            }
        }
        final Vec3 off = ctx.playerFeetAsVec().subtract(creeper.position());
        final float yaw = RotationUtils.calcRotationFromVec3d(Vec3.ZERO, new Vec3(off.x, 0, off.z), ctx.playerRotations()).getYaw();
        final Step step = isSafeToCancel && !this.cornered ? this.step(yaw, List.of(creeper), CREEPER_FAR) : null;
        if (step == null) {
            this.cornered |= isSafeToCancel; // and not back into the same corner as soon as there is a path
            return new PathingCommand(new GoalRunAway(CREEPER_FAR + 1, creeper.blockPosition()), PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        }
        this.run(step.way, step.up, true);
        return STAY;
    }

    /**
     * Steps back, or waits for somebody who comes anyway. Whoever has to come close to hurt it can be left to come, and every blow
     * throws it back again
     *
     * @return {@code false} if it has to go there itself
     */
    private boolean isBetweenBlows(final Entity target, final Entity prey, final boolean inReach, final boolean ready, final List<LivingEntity> foes, final Vec3 eyes, final float strength) {
        final long near = foes.stream().filter(foe -> foe.distanceTo(ctx.player()) < LEAP).count();
        final boolean shield = this.hasShield() && near < 2; // it covers one side
        final boolean close = !ready && foes.stream().anyMatch(foe -> foe.distanceTo(ctx.player()) < arms(foe) && (!shield || foe instanceof Creeper));
        final boolean comes = (target instanceof Creeper || isMelee(target) && !shield) && this.last < LET_COME && this.quiet < WAIT_TICKS;
        if (!close && !comes) {
            return false;
        }
        final Rotation at = this.lookAt(prey, eyes);
        final boolean shotAt = foes.stream().anyMatch(foe -> isShooter(foe) && this.sees(foe.getEyePosition(), eyes));
        final Step step = close || shotAt ? this.step(at.getYaw(), foes, ROOM) : null;
        final boolean cornered = close && step == null;
        this.shield(cornered && this.hasShield());
        if (step != null) {
            this.moves = true;
            this.press(step.forward > 0, Input.MOVE_FORWARD);
            this.press(step.forward < 0, Input.MOVE_BACK);
            this.press(step.left > 0, Input.MOVE_LEFT);
            this.press(step.left < 0, Input.MOVE_RIGHT);
            this.press(step.up, Input.JUMP);
        } else if (!close && !inReach && shotAt && !(target instanceof Creeper)) {
            return false; // the longer it takes, the more arrows
        }
        // it can't steer up there. against several that costs more than the harder blow is worth, unless there is nowhere to go
        if (!this.blocks && (cornered || near == 1)) {
            this.leap(strength, foes);
        }
        return true;
    }

    private void press(final boolean down, final Input key) {
        if (down) {
            baritone.getInputOverrideHandler().setInputForceState(key, true);
        }
    }

    /**
     * Up now, so that it comes down when it can hit again
     */
    private void leap(final float strength, final List<LivingEntity> foes) {
        final double ticks = (READY - strength) * ctx.player().getCurrentItemAttackStrengthDelay();
        if (ticks <= RISE_TICKS && ctx.player().onGround() && !ctx.player().isInWater() && ctx.player().getFoodData().getFoodLevel() > HUNGRY
                && foes.stream().noneMatch(foe -> foe instanceof Creeper && foe.distanceTo(ctx.player()) < CREEPER_FAR)
                && this.isRoom(ctx.playerFeetAsVec().add(0, 1, 0))) {
            this.moves = true;
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
            this.leap = RISE_TICKS + 1;
        }
    }

    /**
     * Straight at it, if there is ground all the way that it can see
     */
    private boolean runAt(final Entity target, final Vec3 eyes, final boolean sprints) {
        final Vec3 here = ctx.playerFeetAsVec();
        final Vec3 there = target.position().subtract(here);
        final Vec3 flat = new Vec3(there.x, 0, there.z);
        if (flat.length() < STEP || Math.abs(there.y) > 1.5 || !this.sees(eyes, target.getEyePosition())) {
            return false;
        }
        final Vec3 way = flat.normalize();
        final Ground ground = this.ground(here, way);
        if (ground == Ground.NONE || flat.length() > 2 * STEP && this.ground(here.add(way.scale(STEP)).add(0, ground == Ground.UP ? 1 : 0, 0), way) == Ground.NONE) {
            return false;
        }
        this.run(way, ground == Ground.UP, sprints);
        return true;
    }

    private void run(final Vec3 way, final boolean up, final boolean sprints) {
        this.moves = true;
        baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(Vec3.ZERO, way, ctx.playerRotations()), true);
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        this.press(up, Input.JUMP);
        if (sprints && Baritone.settings().allowSprint.value && ctx.player().getFoodData().getFoodLevel() > HUNGRY) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SPRINT, true);
            ctx.player().setSprinting(true);
        }
    }

    /**
     * The skeleton that is about to shoot at it, or has only just done so. A blaze burns while it does, and what it throws sets
     * nothing on fire that a shield stops
     */
    private LivingEntity archer(final List<LivingEntity> foes, final Vec3 eyes) {
        final LivingEntity draws = foes.stream()
                .filter(foe -> (foe instanceof AbstractSkeleton && foe.isUsingItem() && foe.getTicksUsingItem() >= DRAWN || foe instanceof Blaze && foe.isOnFire()
                        || foe instanceof Drowned && foe.isUsingItem() && foe.getTicksUsingItem() % TRIDENT_TICKS >= TRIDENT_TICKS - DRAWN) && this.sees(foe.getEyePosition(), eyes))
                .min(Comparator.comparingDouble(foe -> foe.distanceToSqr(ctx.player()))).orElse(null);
        if (draws != null) {
            this.archer = draws;
            this.arrow = ARROW_TICKS;
        }
        return this.arrow-- > 0 && this.archer != null && this.archer.isAlive() ? this.archer : null;
    }

    private static boolean isShooter(final Entity entity) {
        return entity instanceof RangedAttackMob && !isMelee(entity);
    }

    private static boolean isMelee(final Entity entity) {
        return entity instanceof Zombie || entity instanceof Spider || entity instanceof WitherSkeleton || entity instanceof AbstractPiglin && !((AbstractPiglin) entity).isHolding(Items.CROSSBOW) || entity instanceof PolarBear;
    }

    /**
     * Those of most are shorter than its own. So with a step back between two blows nobody gets to hit it, as long as there is
     * somewhere to step. A creeper has none, but its fuse begins to burn three blocks away
     */
    private static double arms(final Entity foe) {
        return foe instanceof Creeper ? CREEPER_ARMS : isMelee(foe) || foe instanceof Slime || foe instanceof EnderMan ? SHORT_ARMS : 0;
    }

    /**
     * The step out of eight that takes it furthest from all of them, and out of sight of those who shoot
     *
     * @param enough further away than this from everybody's arms is no better
     * @return {@code null} if it's best off where it is
     */
    private Step step(final float yaw, final List<? extends LivingEntity> foes, final double enough) {
        final Vec3 here = ctx.playerFeetAsVec();
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(new Rotation(yaw, 0));
        final Vec3 ahead = new Vec3(look.x, 0, look.z);
        final Vec3 left = new Vec3(look.z, 0, -look.x);
        Step best = null;
        double most = this.room(here, foes, enough) + WORTH;
        for (int f = -1; f <= 1; f++) {
            for (int l = -1; l <= 1; l++) {
                if (f == 0 && l == 0) {
                    continue;
                }
                final Vec3 way = ahead.scale(f).add(left.scale(l)).normalize();
                final Ground ground = this.ground(here, way);
                if (ground == Ground.NONE) {
                    continue;
                }
                final Vec3 to = here.add(way.scale(STEP)).add(0, ground == Ground.UP ? 1 : 0, 0);
                final double room = this.room(to, foes, enough) - (this.ground(to, way) == Ground.NONE ? DEAD_END : 0);
                if (room > most) {
                    most = room;
                    best = new Step(f, l, way, ground == Ground.UP);
                }
            }
        }
        return best;
    }

    private double room(final Vec3 at, final List<? extends LivingEntity> foes, final double enough) {
        double room = enough;
        int seen = 0;
        for (final LivingEntity foe : foes) {
            if (arms(foe) > 0) {
                room = Math.min(room, at.distanceTo(foe.position()) - arms(foe));
            } else if (isShooter(foe) && this.sees(foe.getEyePosition(), at.add(0, EYES, 0))) {
                seen++;
            }
        }
        return room - seen * SEEN;
    }

    private boolean sees(final Vec3 from, final Vec3 to) {
        return ctx.world().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx.player())).getType() == HitResult.Type.MISS;
    }

    /**
     * Whether it can take a step that way, also one block up or down
     */
    private Ground ground(final Vec3 from, final Vec3 way) {
        final Vec3 to = from.add(way.scale(STEP));
        final BlockPos feet = BlockPos.containing(to.x, to.y + 0.1, to.z);
        if (this.isRoom(from.add(way.scale(STEP / 2))) && this.isRoom(to)) {
            return this.holds(feet.below()) || this.isRoom(to.add(0, -1, 0)) && this.holds(feet.below(2)) ? Ground.LEVEL : Ground.NONE;
        }
        return this.holds(feet) && this.isRoom(from.add(0, 1, 0)) && this.isRoom(to.add(0, 1, 0)) ? Ground.UP : Ground.NONE;
    }

    private boolean holds(final BlockPos floor) {
        final BlockState state = ctx.world().getBlockState(floor);
        return state.isFaceSturdy(ctx.world(), floor, Direction.UP) && !MovementHelper.avoidWalkingInto(state);
    }

    /**
     * Whether its body fits in there, and nothing burns or stings
     */
    private boolean isRoom(final Vec3 at) {
        final AABB body = new AABB(at.x - 0.3, at.y, at.z - 0.3, at.x + 0.3, at.y + 1.8, at.z + 0.3).deflate(1e-3);
        return BlockPos.betweenClosedStream(body).allMatch(pos -> {
            final BlockState state = ctx.world().getBlockState(pos);
            return !MovementHelper.avoidWalkingInto(state) && state.getCollisionShape(ctx.world(), pos).toAabbs().stream().noneMatch(box -> box.move(pos).intersects(body));
        });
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
