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
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.PathingCommand;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.process.swarm.SwarmTask;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything that a bot of a swarm does with one thing in its hand: eating, throwing, and using something on a block. Going to
 * bed and into a portal are here as well.
 */
public final class SwarmUseProcess extends SwarmSkillProcess {

    // the server knows where a player looks from the packet at the end of a tick
    private static final int AIM_TICKS = 2;
    // the client shows at once what it thinks will happen, and the server may take it back
    private static final int ANSWER_TICKS = 10;
    private static final int MAX_TRIES = 4;
    // it stands where it should reach the block, and doesn't. it may only not have come to rest yet
    private static final int SHUT_TICKS = 2;
    private static final int OUT_TICKS = 300;
    private static final int OUT_PLACES = 4000;
    // it swims a block in half a second, and each half second in lava costs as much as an arrow
    private static final int LONG_WAY = 3;
    private static final int BANK_TICKS = 100; // stone takes 40 to 60, with nothing under its feet
    private static final int BLIND_TICKS = 20;
    // a bite takes 32 ticks, and a slow server takes longer
    private static final int EAT_TICKS = 100;
    // an eye flies for 80, and by then it has long shown which way
    private static final int EYE_TICKS = 40;
    // waiting in a portal of the Nether takes 80
    private static final int STEP_TICKS = 200;
    private static final int STANDS_IN_IT_TICKS = 1200; // whoever is the first to go there waits until the server has made that world
    private static final int LIT_TICKS = 100; // a server that has a lot to do takes seconds to say that a portal is lit
    private static final int SEARCHES_TO_A_PORTAL = 3; // the land around it may still be on its way
    private static final int SEEN_TICKS = 20; // until the game has heard of a block that somebody else has placed
    private static final int FAR = 16;
    private static final int LIE_TICKS = 40;
    // the server wakes everybody up at once, and says what time it is once a second
    private static final int WAKE_TICKS = 30;
    private static final double REACH = 4;
    // where there was a wall in between
    private static final double CLOSE = 2.6;
    private static final double OFF_CENTER = 0.18;
    private static final double EYES = 1.62;
    private static final double SNEAKING_EYES = 1.27;
    // of a side, in both directions from its middle
    private static final double[][] POINTS = {{0, 0}, {0.35, 0.35}, {-0.35, -0.35}, {0.35, -0.35}, {-0.35, 0.35}, {0.35, 0}, {-0.35, 0}, {0, 0.35}, {0, -0.35}};
    // from here on one can go to bed, without a thunderstorm
    private static final long NIGHT = 12_542;
    private static final long DAY = 24_000;

    // a block of stone with a bare hand takes 150
    private static final int DIG_TICKS = 200;

    private BlockPos spot;
    private int aimed;
    private int waiting;
    private int tries;
    private int blind;
    private int since;
    private int searches; // for a way to a portal, that failed
    private int sinceFailed; // the first of those
    private int unlit;
    private BlockPos digs; // what it digs up right now
    private BlockPos bankPos;
    private int bank;
    private int before;
    private boolean clicked;
    private boolean underfoot; // it was told to do that right where it stood
    private BlockPos rushed; // where the water goes when there's no time to go back to where it should be
    private boolean lay;
    private boolean heard;
    private boolean closer;
    private int mayLie;
    private final Set<BlockPos> hopeless = new HashSet<>();
    private int misled; // stood where it should see it, and didn't
    private Set<BlockPos> sees; // where it can stand and see what to click on. null as long as nothing was in the way
    private boolean holdsKey;
    private ItemStack handBefore = ItemStack.EMPTY;
    private List<BlockState> blocksBefore = new ArrayList<>();
    private EyeOfEnder eye;
    private Vec3 eyeFrom;
    private JsonObject news;

    public SwarmUseProcess(final Baritone baritone) {
        super(baritone);
    }

    @Override
    protected void start() {
        this.rushed = null;
        this.underfoot = this.task.to != null && ctx.playerFeet().distSqr(new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2])) <= 2;
        this.aimed = 0;
        this.waiting = 0;
        this.tries = 0;
        this.blind = 0;
        this.searches = 0;
        this.sinceFailed = 0;
        this.unlit = 0;
        this.since = 0;
        this.digs = null;
        this.before = -1;
        this.clicked = false;
        this.lay = false;
        this.heard = false;
        this.closer = false;
        this.sees = null;
        this.misled = 0;
        this.hopeless.clear();
        this.eye = null;
        this.eyeFrom = null;
        this.news = null;
    }

    @Override
    protected void stop() {
        this.letGoOfKey();
        if (ctx.player() == null) {
            return;
        }
        if (ctx.player().isUsingItem() && this.task.kind == SwarmTask.Kind.EAT) {
            ctx.minecraft().gameMode.releaseUsingItem(ctx.player());
        }
        if (this.task.kind == SwarmTask.Kind.SLEEP && (this.lay || this.clicked)) {
            this.mayLie = LIE_TICKS; // also when it lies down only now
            this.isTidy();
        }
        if (this.clicked && ctx.player().containerMenu != ctx.player().inventoryMenu) {
            ctx.player().closeContainer(); // that was no thing to use, but a chest for instance
        }
    }

    /**
     * Out of the bed, when it was called off
     */
    @Override
    boolean isTidy() {
        if (this.mayLie <= 0 || ctx.player() == null) {
            return true;
        }
        this.mayLie--;
        if (ctx.player().isSleeping()) {
            ctx.player().connection.send(new ServerboundPlayerCommandPacket(ctx.player(), ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
            this.mayLie = Math.min(this.mayLie, 1);
            return false;
        }
        return this.mayLie == 0;
    }

    @Override
    void left() {
        super.left();
        this.mayLie = 0;
    }

    /**
     * What it has to say besides how it went, once, or {@code null}
     */
    JsonObject pollNews() {
        final JsonObject news = this.news;
        this.news = null;
        return news;
    }

    /**
     * The server says that this bed is where the bot comes back after dying. In the daytime that's the only thing that a click
     * on one does
     */
    void bedIsHome() {
        this.heard = true;
    }

    @Override
    protected PathingCommand work(final boolean isSafeToCancel) {
        switch (this.task.kind) {
            case EAT:
                return this.eat(isSafeToCancel);
            case THROW:
                return this.throwIt(isSafeToCancel);
            case STEP:
                return this.step(isSafeToCancel);
            case SHUT:
                return this.shut(isSafeToCancel);
            case OUT:
                return this.getOut();
            case SLEEP:
                if (ctx.player().isSleeping()) {
                    this.lay = true;
                    return STAY;
                }
                if (this.lay) {
                    if (this.isDay() || ++this.since > WAKE_TICKS) {
                        this.lay = false;
                        this.clicked = false;
                        return this.end(this.isDay() ? State.DONE : State.NOTHING); // or something woke it up
                    }
                    return STAY;
                }
                return this.use(isSafeToCancel);
            default:
                return this.use(isSafeToCancel);
        }
    }

    private boolean isDay() {
        return Math.floorMod(ctx.world().getOverworldClockTime(), DAY) < NIGHT;
    }

    // eating

    private PathingCommand eat(final boolean isSafeToCancel) {
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        final int left = this.carries(what);
        if (this.before == -1) {
            this.before = left;
        }
        if (left < this.before) {
            return this.end(State.DONE);
        }
        if (ctx.player().isUsingItem() && this.clicked) {
            if (++this.since > EAT_TICKS) {
                return this.end(State.NOTHING);
            }
            this.holdKey();
            return STAY;
        }
        this.letGoOfKey();
        if (!isSafeToCancel || this.waiting-- > 0) {
            return STAY;
        }
        if (!this.take(what)) {
            return this.end(State.OUT);
        }
        final InteractionHand hand = this.handWith(what);
        if (hand == null) {
            return STAY;
        }
        final FoodProperties food = ctx.player().getItemInHand(hand).get(DataComponents.FOOD);
        if (food != null && !ctx.player().canEat(food.canAlwaysEat())) {
            return this.end(State.DONE); // it's full
        }
        if (food == null || this.tries++ >= MAX_TRIES) {
            return this.end(State.NOTHING);
        }
        this.clicked = true;
        this.since = 0;
        this.waiting = ANSWER_TICKS;
        ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand);
        this.holdKey();
        return STAY;
    }

    /**
     * The game stops eating as soon as nobody holds down the key for it
     */
    private void holdKey() {
        if (ctx.player().isUsingItem()) { // or it would use whatever is in front of it, over and over
            ctx.minecraft().options.keyUse.setDown(true);
            this.holdsKey = true;
        }
    }

    private void letGoOfKey() {
        if (this.holdsKey) {
            ctx.minecraft().options.keyUse.setDown(false);
            this.holdsKey = false;
        }
    }

    // throwing

    private PathingCommand throwIt(final boolean isSafeToCancel) {
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        if (this.clicked) {
            this.since++;
            this.followEye();
            if (this.since < (this.eyeFrom == null ? 2 * ANSWER_TICKS : EYE_TICKS)) {
                return STAY;
            }
            if (this.eyeFrom != null) {
                final Vec3 to = this.eye.position();
                this.news = new JsonObject();
                this.news.addProperty("k", "eye");
                this.news.add("from", spot(this.eyeFrom));
                this.news.add("to", spot(to));
                return this.end(State.DONE);
            }
            return this.end(this.carries(what) < this.before ? State.DONE : State.NOTHING);
        }
        if (!isSafeToCancel) {
            return STAY;
        }
        if (!this.take(what)) {
            return this.end(State.OUT);
        }
        final Rotation look = this.task.look == null ? null : new Rotation(this.task.look[0], this.task.look[1]);
        if (look != null) {
            baritone.getLookBehavior().updateTarget(look, true);
        }
        final InteractionHand hand = this.handWith(what);
        if (hand == null || ++this.aimed <= AIM_TICKS) {
            return STAY;
        }
        this.before = this.carries(what);
        this.looking(look, () -> ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand));
        ctx.player().swing(hand);
        this.clicked = true;
        return STAY;
    }

    private void followEye() {
        if (this.eyeFrom == null) {
            ctx.entitiesStream()
                    .filter(e -> e instanceof EyeOfEnder && e.tickCount <= 2 * ANSWER_TICKS && e.distanceToSqr(ctx.player()) < 64)
                    .findFirst()
                    .ifPresent(e -> {
                        this.eye = (EyeOfEnder) e;
                        this.eyeFrom = e.position();
                    });
        }
    }

    private static JsonArray spot(final Vec3 at) {
        final JsonArray spot = new JsonArray();
        spot.add(Math.round(at.x * 100) / 100.0);
        spot.add(Math.round(at.y * 100) / 100.0);
        spot.add(Math.round(at.z * 100) / 100.0);
        return spot;
    }

    // using something on a block

    private PathingCommand use(final boolean isSafeToCancel) {
        if (this.task.to == null) {
            return this.putNear(isSafeToCancel);
        }
        final BlockPos on = this.rushed != null ? this.rushed : new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2]);
        final Direction side = this.task.side == null ? null : Direction.byName(this.task.side);
        if (!this.clicked && this.isRush(side)) {
            return this.rush();
        }
        final Predicate<ItemStack> what = this.task.what == null ? stack -> stack.isEmpty() || stack.is(ItemTags.PICKAXES) : SwarmClicks.named(this.task.what);
        if (this.clicked && this.waiting-- > 0) {
            return STAY;
        }
        if (this.clicked) {
            if (this.task.kind == SwarmTask.Kind.SLEEP) {
                if (this.heard || this.isDay() && !ctx.world().isThundering()) {
                    this.clicked = false;
                    return this.end(State.DONE); // the server says so only when that is news
                }
            } else if (this.heard || this.hasChanged(on)) {
                return this.end(State.DONE);
            }
            this.clicked = false;
            if (++this.tries >= MAX_TRIES) {
                return this.end(State.NOTHING);
            }
        }
        final boolean near = ctx.playerFeet().distSqr(on) < 49;
        if (near && ctx.world().getBlockState(on).isAir()) {
            return this.end(State.NO_WAY); // nothing there to click on
        }
        if (this.task.kind == SwarmTask.Kind.SLEEP && MovementHelper.bedsExplode(ctx.world())) {
            return this.end(State.NO_WAY); // it would blow up
        }
        if (this.task.kind == SwarmTask.Kind.SLEEP && near && !(ctx.world().getBlockState(on).getBlock() instanceof BedBlock)) {
            return this.end(State.NO_WAY);
        }
        if (this.task.what != null && !this.take(what)) {
            return this.end(State.OUT);
        }
        final InteractionHand inHand = this.handWith(what);
        final boolean isBucket = this.task.what != null && inHand != null && ctx.player().getItemInHand(inHand).getItem() instanceof BucketItem;
        final boolean isBlock = this.task.what != null && inHand != null && ctx.player().getItemInHand(inHand).getItem() instanceof BlockItem;
        // a bed takes nobody who is more than three blocks away
        final double reach = this.closer || this.task.kind == SwarmTask.Kind.SLEEP ? CLOSE : REACH;
        // nor does it stand where a fire or lava is about to be
        final boolean burns = this.task.what != null && inHand != null && burns(ctx.player().getItemInHand(inHand));
        final Reach goal = new Reach(on, side, side != null && burns ? this.fire(on, on.relative(side)) : side != null && isBlock ? Set.of(on.relative(side)) : Set.of(), reach, this.sees);
        if (!isSafeToCancel || !ctx.player().onGround()) {
            return walk(goal);
        }
        final BetterBlockPos feet = ctx.playerFeet();
        final boolean there = this.task.kind == SwarmTask.Kind.SLEEP ? goal.isInGoal(feet) : !goal.isTaken(feet.x, feet.y, feet.z);
        // it sneaks to put a block somewhere, and from down there it sees less
        final BlockHitResult hit = near && there ? this.see(on, side, isBucket, isBlock ? ctx.playerFeetAsVec().add(0, SNEAKING_EYES, 0) : ctx.player().getEyePosition(1)) : null;
        if (hit == null) {
            if (!goal.isInGoal(ctx.playerFeet())) {
                this.blind = 0;
                return walk(goal);
            }
            if (++this.blind > BLIND_TICKS) {
                this.blind = 0;
                // there's a wall in between, or a corner, like the side of the frame that it wants to light
                final Set<BlockPos> sees = this.sees == null ? this.placesToSee(on, side, isBucket, goal, isBlock ? SNEAKING_EYES : EYES) : new HashSet<>(this.sees);
                sees.remove(new BlockPos(ctx.playerFeet()));
                if (!sees.isEmpty() && this.misled++ < MAX_TRIES) {
                    this.sees = sees;
                    return STAY;
                }
                if (this.closer) {
                    return this.end(State.NO_WAY);
                }
                this.sees = null;
                this.misled = 0;
                this.closer = true;
            }
            return walk(goal);
        }
        this.blind = 0;
        final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(look, true);
        if (this.task.what == null) {
            this.take(what); // or a block in its hand would land on top of it. without a free hand it's worth a try
        }
        final InteractionHand hand = this.task.what == null ? InteractionHand.MAIN_HAND : inHand;
        this.sneak(isBlock);
        if (hand == null || ++this.aimed <= AIM_TICKS) {
            return STAY;
        }
        this.aimed = 0;
        this.handBefore = ctx.player().getItemInHand(hand).copy();
        this.blocksBefore = this.around(on);
        this.heard = false;
        this.clicked = true;
        this.waiting = this.task.kind == SwarmTask.Kind.SLEEP ? LIE_TICKS : ANSWER_TICKS;
        this.looking(look, () -> this.rightClick(hand, hit, isBucket));
        return STAY;
    }

    /**
     * Whether it needs the water right where it is: somebody hits it, and it hardly ever gets both feet on the ground, nor back
     * to where it was. Water for another place, like a field, still goes there and nowhere else
     */
    private boolean isRush(final Direction side) {
        return side == Direction.UP && this.underfoot && ctx.player().hurtTime > 0
                && ("water_bucket".equals(this.task.what) || "minecraft:water_bucket".equals(this.task.what))
                && ctx.playerFeet().distSqr(new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2])) < 100;
    }

    /**
     * Onto whatever is below it, in the air too
     */
    private PathingCommand rush() {
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        if (!this.take(what)) {
            return this.end(State.OUT);
        }
        final InteractionHand hand = this.handWith(what);
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        for (int down = 0; hand != null && down <= 3; down++) {
            final BlockPos on = feet.below(down);
            final BlockHitResult hit = ctx.world().getBlockState(on).isAir() ? null : this.see(on, Direction.UP, true);
            if (hit != null) {
                final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
                baritone.getLookBehavior().updateTarget(look, true);
                this.rushed = on;
                this.handBefore = ctx.player().getItemInHand(hand).copy();
                this.blocksBefore = this.around(on);
                this.heard = false;
                this.clicked = true;
                this.waiting = ANSWER_TICKS;
                this.looking(look, () -> this.rightClick(hand, hit, true));
                return STAY;
            }
        }
        return STAY;
    }

    /**
     * Puts a block down where there's room for it, and says where that was. In a tunnel it digs the room first
     */
    private PathingCommand putNear(final boolean isSafeToCancel) {
        if (this.clicked && this.waiting-- > 0) {
            return STAY;
        }
        if (this.clicked) {
            this.clicked = false;
            final Block now = ctx.world().getBlockState(this.spot).getBlock();
            if (SwarmPlan.name(now.asItem()).equals(this.task.what)) {
                this.news = new JsonObject();
                this.news.addProperty("k", "put");
                this.news.addProperty("what", this.task.what);
                this.news.add("at", spot(Vec3.atLowerCornerOf(this.spot)));
                return this.end(State.DONE);
            }
            this.hopeless.add(this.spot);
        }
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        if (!isSafeToCancel || !ctx.player().onGround()) {
            return STAY;
        }
        if (this.carries(what) == 0) {
            return this.end(State.OUT);
        }
        if (Stream.concat(ctx.player().getInventory().getNonEquipmentItems().stream(), Stream.of(ctx.player().getOffhandItem())).filter(what).noneMatch(stack -> stack.getItem() instanceof BlockItem)) {
            return this.end(State.NO_WAY); // flint and steel would set fire to everything around it
        }
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        final List<BlockPos> around = new ArrayList<>();
        for (final BlockPos pos : BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 2, 3))) {
            if (!this.hopeless.contains(pos)) {
                around.add(pos.immutable());
            }
        }
        around.sort(Comparator.comparingDouble(pos -> pos.distToCenterSqr(ctx.player().position().add(0, 0.5, 0))));
        final Vec3 eyes = ctx.playerFeetAsVec().add(0, SNEAKING_EYES, 0);
        for (final BlockPos pos : around) {
            final BlockHitResult hit = this.hasRoom(pos) ? this.see(pos.below(), Direction.UP, false, eyes) : null;
            if (hit == null) {
                continue;
            }
            final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
            if (this.task.what.endsWith("_bed") && !this.hasRoomForBed(pos, Direction.fromYRot(look.getYaw()))) {
                continue;
            }
            if (!this.take(what)) {
                return this.end(State.OUT);
            }
            final InteractionHand hand = this.handWith(what);
            baritone.getLookBehavior().updateTarget(look, true);
            this.sneak(true);
            if (hand == null || ++this.aimed <= AIM_TICKS) {
                return STAY;
            }
            this.aimed = 0;
            this.spot = pos;
            this.clicked = true;
            this.waiting = ANSWER_TICKS;
            this.looking(look, () -> this.rightClick(hand, hit, false));
            return STAY;
        }
        return this.task.what.endsWith("_bed") ? this.digRoomForBed(feet) : this.digRoom(feet);
    }

    /**
     * For its other half too, and above both, or nobody can lie down in it
     */
    private boolean hasRoomForBed(final BlockPos pos, final Direction to) {
        return this.isRoomFor(pos.relative(to)) && !ctx.world().getBlockState(pos.above()).isSuffocating(ctx.world(), pos.above())
                && !ctx.world().getBlockState(pos.relative(to).above()).isSuffocating(ctx.world(), pos.relative(to).above());
    }

    private boolean isRoomFor(final BlockPos pos) {
        final BlockState state = ctx.world().getBlockState(pos);
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    private boolean hasRoom(final BlockPos pos) {
        final BlockState under = ctx.world().getBlockState(pos.below());
        return this.isRoomFor(pos) && under.isFaceSturdy(ctx.world(), pos.below(), Direction.UP) && !isOfUse(under) && !ctx.player().getBoundingBox().intersects(new AABB(pos));
    }

    /**
     * Things that somebody has put there, and would miss
     */
    private static boolean isOfUse(final BlockState state) {
        return state.hasBlockEntity() || state.getBlock() == Blocks.CRAFTING_TABLE || state.getBlock() instanceof BedBlock;
    }

    /**
     * Beside its feet or its head, wherever nothing flows out of it
     */
    private PathingCommand digRoom(final BlockPos feet) {
        for (final BlockPos base : new BlockPos[]{feet, feet.above()}) {
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                final BlockPos pos = base.relative(side);
                final BlockState state = ctx.world().getBlockState(pos);
                final BlockState under = ctx.world().getBlockState(pos.below());
                if (this.hopeless.contains(pos) || state.isAir() || !state.getFluidState().isEmpty() || isOfUse(state) || state.getDestroySpeed(ctx.world(), pos) < 0
                        || !under.isFaceSturdy(ctx.world(), pos.below(), Direction.UP) || isOfUse(under) || this.isWetAround(pos)) {
                    continue;
                }
                if (this.dig(pos)) {
                    return STAY;
                }
            }
        }
        return this.end(this.hopeless.isEmpty() ? State.NO_WAY : State.NOTHING);
    }

    /**
     * Whether it is at it. After too long that place counts as hopeless
     */
    private boolean dig(final BlockPos pos) {
        if (!pos.equals(this.digs)) {
            this.digs = pos;
            this.since = 0;
        }
        if (++this.since > DIG_TICKS) {
            this.hopeless.add(pos);
            return true;
        }
        final Rotation look = RotationUtils.reachable(ctx, pos).orElse(null);
        if (look == null) {
            return false;
        }
        if (Baritone.settings().autoTool.value) {
            MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(pos));
        }
        baritone.getLookBehavior().updateTarget(look, true);
        if (ctx.isLookingAt(pos)) {
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
        }
        return true;
    }

    /**
     * Two long and two high, straight away from its feet
     */
    private PathingCommand digRoomForBed(final BlockPos feet) {
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final BlockPos near = feet.relative(side);
            final BlockPos far = near.relative(side);
            final BlockPos[] room = {near.above(), near, far.above(), far};
            if (Stream.of(near, far).anyMatch(pos -> !ctx.world().getBlockState(pos.below()).isFaceSturdy(ctx.world(), pos.below(), Direction.UP) || isOfUse(ctx.world().getBlockState(pos.below())))
                    || Stream.of(room).anyMatch(pos -> this.hopeless.contains(pos) || isOfUse(ctx.world().getBlockState(pos)) || ctx.world().getBlockState(pos).getDestroySpeed(ctx.world(), pos) < 0
                    || this.isWetAround(pos) || !ctx.world().getFluidState(pos).isEmpty())) {
                continue;
            }
            for (final BlockPos pos : room) {
                if (!this.isRoomFor(pos) && this.dig(pos)) {
                    return STAY;
                }
            }
        }
        return this.end(this.hopeless.isEmpty() ? State.NO_WAY : State.NOTHING);
    }

    private boolean isWetAround(final BlockPos pos) {
        for (final Direction side : Direction.values()) {
            if (!ctx.world().getFluidState(pos.relative(side)).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * So that a block is put against a chest, and doesn't open it
     */
    private void sneak(final boolean isBlock) {
        if (isBlock) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        }
    }

    /**
     * What the game does when a player clicks: first something with the block, and if that's nothing, with what is in the hand
     */
    private void rightClick(final InteractionHand hand, final BlockHitResult hit, final boolean isBucket) {
        // a bucket looks for itself what it's used on, and to click on water does nothing
        InteractionResult result = isBucket && !ctx.world().getFluidState(hit.getBlockPos()).isEmpty() ? InteractionResult.PASS
                : ctx.playerController().processRightClickBlock(ctx.player(), ctx.world(), hand, hit);
        if (!result.consumesAction() && !(result instanceof InteractionResult.Fail) && this.task.what != null) {
            result = ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand);
        }
        if (result.consumesAction()) {
            ctx.player().swing(hand);
        }
    }

    /**
     * The point on the block that it can click on from here, or {@code null}
     */
    private BlockHitResult see(final BlockPos on, final Direction side, final boolean isBucket) {
        return this.see(on, side, isBucket, ctx.player().getEyePosition(1));
    }

    private BlockHitResult see(final BlockPos on, final Direction side, final boolean isBucket, final Vec3 eyes) {
        final BlockState state = ctx.world().getBlockState(on);
        final boolean scoops = isBucket && this.handWith(SwarmClicks.named(this.task.what)) != null && ctx.player().getItemInHand(this.handWith(SwarmClicks.named(this.task.what))).getItem() == Items.BUCKET;
        final VoxelShape shape = state.getShape(ctx.world(), on);
        final AABB box = shape.isEmpty() ? new AABB(0, 0, 0, 1, 0.8, 1) : shape.bounds();
        final double reach = Math.min(REACH + 0.4, ctx.player().blockInteractionRange());
        for (final Vec3 point : points(box, side)) {
            final Vec3 at = point.add(on.getX(), on.getY(), on.getZ());
            final Vec3 way = at.subtract(eyes);
            final Vec3 end = eyes.add(way.normalize().scale(reach));
            final HitResult hit = ctx.world().clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, scoops ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE, ctx.player()));
            if (hit.getType() == HitResult.Type.BLOCK && ((BlockHitResult) hit).getBlockPos().equals(on) && (side == null || ((BlockHitResult) hit).getDirection() == side)) {
                return (BlockHitResult) hit;
            }
        }
        return null;
    }

    /**
     * All that a goal takes from where it would see what to click on, standing in the middle of it
     */
    private Set<BlockPos> placesToSee(final BlockPos on, final Direction side, final boolean isBucket, final Reach goal, final double eyes) {
        final Set<BlockPos> places = new HashSet<>();
        final int far = (int) Math.ceil(goal.reach + EYES);
        for (final BlockPos feet : BlockPos.betweenClosed(on.offset(-far, -far, -far), on.offset(far, far, far))) {
            if (!goal.isInGoal(feet.getX(), feet.getY(), feet.getZ()) || !ctx.world().getChunkSource().hasChunk(feet.getX() >> 4, feet.getZ() >> 4)) {
                continue;
            }
            final double floor = this.floor(feet);
            if (!Double.isNaN(floor) && this.see(on, side, isBucket, new Vec3(feet.getX() + 0.5, floor + eyes, feet.getZ() + 0.5)) != null) {
                places.add(feet.immutable());
            }
        }
        return places;
    }

    /**
     * How high it would stand there, or not a number if there's no room
     */
    private double floor(final BlockPos feet) {
        if (!ctx.world().getBlockState(feet.above()).getCollisionShape(ctx.world(), feet.above()).isEmpty()) {
            return Double.NaN;
        }
        final VoxelShape in = ctx.world().getBlockState(feet).getCollisionShape(ctx.world(), feet);
        if (!in.isEmpty()) {
            return in.max(Direction.Axis.Y) > 0.6 ? Double.NaN : feet.getY() + in.max(Direction.Axis.Y);
        }
        final VoxelShape below = ctx.world().getBlockState(feet.below()).getCollisionShape(ctx.world(), feet.below());
        return below.isEmpty() ? Double.NaN : feet.getY() - 1 + Math.min(1, below.max(Direction.Axis.Y));
    }

    /**
     * Where the fire goes. In the frame of a portal that's all of it
     */
    private Set<BlockPos> fire(final BlockPos on, final BlockPos at) {
        final Set<BlockPos> taken = new HashSet<>();
        taken.add(at);
        if (ctx.world().getBlockState(on).getBlock() == Blocks.OBSIDIAN) {
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                if (ctx.world().getBlockState(at.relative(side).below()).getBlock() == Blocks.OBSIDIAN) {
                    taken.add(at.relative(side));
                }
            }
        }
        return taken;
    }

    @Override
    boolean triesOtherwise() {
        if (this.task.kind == SwarmTask.Kind.STEP) {
            // with nothing around it three of them are over in a moment, and the land is still not there
            return ++this.searches < SEARCHES_TO_A_PORTAL || this.sinceFailed < LIT_TICKS;
        }
        if (this.sees == null || this.closer) {
            return false;
        }
        this.sees = null; // all of those are walled in
        this.closer = true;
        return true;
    }

    private static boolean burns(final ItemStack stack) {
        return stack.getItem() == Items.FLINT_AND_STEEL || stack.getItem() == Items.FIRE_CHARGE || stack.getItem() == Items.LAVA_BUCKET;
    }

    /**
     * Places on the sides of a box, their middles first. A hair inside, so that the look doesn't miss them
     */
    private static List<Vec3> points(final AABB box, final Direction side) {
        final List<Vec3> points = new ArrayList<>();
        final Vec3 middle = box.getCenter();
        for (final double[] off : POINTS) {
            for (final Direction face : Direction.values()) {
                if (side != null && side != face) {
                    continue;
                }
                // the first goes along x, or along y on a side that looks that way
                final double x = face.getStepX() == 0 ? middle.x + off[0] * box.getXsize() : face.getStepX() > 0 ? box.maxX - 1e-3 : box.minX + 1e-3;
                final double y = face.getStepY() == 0 ? middle.y + off[face.getStepX() == 0 ? 1 : 0] * box.getYsize() : face.getStepY() > 0 ? box.maxY - 1e-3 : box.minY + 1e-3;
                final double z = face.getStepZ() == 0 ? middle.z + off[1] * box.getZsize() : face.getStepZ() > 0 ? box.maxZ - 1e-3 : box.minZ + 1e-3;
                points.add(new Vec3(x, y, z));
            }
        }
        return points;
    }

    private List<BlockState> around(final BlockPos on) {
        final List<BlockState> states = new ArrayList<>();
        states.add(ctx.world().getBlockState(on));
        for (final Direction side : Direction.values()) {
            states.add(ctx.world().getBlockState(on.relative(side)));
        }
        return states;
    }

    /**
     * Whether something came of the last click: what is in its hand is another thing or less of it, or a block there is
     */
    private boolean hasChanged(final BlockPos on) {
        final ItemStack now = ctx.player().getMainHandItem();
        final ItemStack off = ctx.player().getOffhandItem();
        final List<BlockState> around = this.around(on);
        if (!around.get(0).equals(this.blocksBefore.get(0)) || !ItemStack.matches(now, this.handBefore) && !ItemStack.matches(off, this.handBefore)) {
            return true;
        }
        // water that runs by changes something as well. only who has everything keeps what is in the hand
        return (this.task.what == null || ctx.player().getAbilities().instabuild) && !around.equals(this.blocksBefore);
    }

    /**
     * Where it can click on a side of a block: near enough, in front of that side, and not where the new block goes
     */
    static final class Reach implements Goal {

        private final BlockPos on;
        private final Direction side;
        private final Set<BlockPos> taken;
        private final double reach;
        private final Set<BlockPos> only;

        /**
         * @param only the places that count, or {@code null} for all of them. Nobody changes it any more
         */
        Reach(final BlockPos on, final Direction side, final Set<BlockPos> taken, final double reach, final Set<BlockPos> only) {
            this.on = on;
            this.side = side;
            this.taken = taken;
            this.reach = reach;
            this.only = only;
        }

        boolean isTaken(final int x, final int y, final int z) {
            return !this.taken.isEmpty() && (this.taken.contains(new BlockPos(x, y, z)) || this.taken.contains(new BlockPos(x, y + 1, z)));
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            if (this.only != null && !this.only.contains(new BlockPos(x, y, z))) {
                return false;
            }
            if (x == this.on.getX() && z == this.on.getZ() && (y == this.on.getY() || y + 1 == this.on.getY())) {
                return false;
            }
            if (this.isTaken(x, y, z)) {
                return false;
            }
            final double dx = x - this.on.getX();
            final double dy = y + EYES - 0.5 - this.on.getY();
            final double dz = z - this.on.getZ();
            if (dx * dx + dy * dy + dz * dz > this.reach * this.reach) {
                return false;
            }
            return this.side == null || dx * this.side.getStepX() + dy * this.side.getStepY() + dz * this.side.getStepZ() > 0.6;
        }

        @Override
        public double heuristic(final int x, final int y, final int z) {
            return GoalBlock.calculate(x - this.on.getX(), y - this.on.getY(), z - this.on.getZ());
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Reach && ((Reach) o).on.equals(this.on) && ((Reach) o).side == this.side && ((Reach) o).reach == this.reach && ((Reach) o).taken.equals(this.taken) && java.util.Objects.equals(((Reach) o).only, this.only);
        }

        @Override
        public int hashCode() {
            return this.on.hashCode() * 31 + java.util.Objects.hash(this.side, this.taken);
        }

        @Override
        public String toString() {
            return "within reach of something";
        }
    }

    // closing itself in

    /**
     * The openings around it that something could come through, the lowest first: what is put there holds the next one
     */
    static List<BlockPos> openings(final Level world, final BlockPos feet) {
        final List<BlockPos> openings = new ArrayList<>();
        for (final BlockPos body : new BlockPos[]{feet, feet.above()}) {
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                openings.add(body.relative(side));
            }
        }
        openings.add(feet.above(2));
        openings.removeIf(pos -> !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty());
        return openings;
    }

    private PathingCommand shut(final boolean isSafeToCancel) {
        final List<BlockPos> openings = openings(ctx.world(), new BlockPos(ctx.playerFeet()));
        if (openings.isEmpty()) {
            return this.end(State.DONE);
        }
        // where somebody comes from goes first, from the ground up
        final List<Entity> foes = ctx.entitiesStream().filter(other -> other instanceof Enemy && other.isAlive() && other.distanceTo(ctx.player()) < 16).collect(Collectors.toList());
        if (!foes.isEmpty()) {
            openings.sort(Comparator.comparingDouble(pos -> foes.stream().mapToDouble(foe -> foe.position().distanceToSqr(pos.getX() + 0.5, ctx.playerFeet().getY(), pos.getZ() + 0.5)).min().orElse(0)));
        }
        if (openings.size() != this.before) {
            this.before = openings.size();
            this.tries = 0;
        }
        if (!isSafeToCancel || !ctx.player().onGround() || this.waiting-- > 0) {
            return STAY;
        }
        final Vec3 feet = ctx.playerFeetAsVec();
        final Vec3 off = new Vec3(ctx.playerFeet().x + 0.5 - feet.x, 0, ctx.playerFeet().z + 0.5 - feet.z);
        if (off.length() > OFF_CENTER && this.blind < BLIND_TICKS) {
            this.blind++; // no block goes where a part of it is
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(Vec3.ZERO, off, ctx.playerRotations()), false);
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
            return STAY;
        }
        final Predicate<ItemStack> what = SwarmClicks.named(this.task.what);
        if (!this.take(what)) {
            return this.end(State.OUT);
        }
        final InteractionHand hand = this.handWith(what);
        if (hand == null) {
            return STAY;
        }
        for (final BlockPos opening : openings) {
            if (this.hopeless.contains(opening)) {
                continue;
            }
            for (final Direction side : Direction.values()) {
                final BlockPos on = opening.relative(side);
                final BlockState state = ctx.world().getBlockState(on);
                if (state.getShape(ctx.world(), on).isEmpty() || state.canBeReplaced() || state.getBlock() instanceof BedBlock) {
                    continue;
                }
                final BlockHitResult hit = this.see(on, side.getOpposite(), false);
                if (hit == null) {
                    continue;
                }
                if (this.tries >= MAX_TRIES) { // somebody stands there. the others get closed first
                    this.hopeless.add(opening);
                    this.tries = 0;
                    return STAY;
                }
                final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
                baritone.getLookBehavior().updateTarget(look, true);
                this.sneak(true);
                if (++this.aimed <= 1) {
                    return STAY;
                }
                this.aimed = 0;
                this.tries++;
                this.clicked = true;
                this.waiting = SHUT_TICKS;
                this.looking(look, () -> this.rightClick(hand, hit, false));
                return STAY;
            }
        }
        return this.end(this.hopeless.isEmpty() ? State.NO_WAY : State.NOTHING); // nothing to put a block against, or somebody in it
    }

    // out of lava, and up for air

    /**
     * No path begins in there, so this swims by hand
     */
    private PathingCommand getOut() {
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        // it bobs up and down, and out of it for a moment, but what it digs has to be dug in one go
        final boolean lava = ctx.player().isInLava() || !ctx.player().onGround() && MovementHelper.isLava(ctx.world().getBlockState(feet.below()));
        // with its head out of the water it can wait for whatever comes next
        // but no path begins where water runs downhill, and nothing else gets it away from there
        final boolean runs = ctx.player().isInWater() && isWet(ctx.world(), feet) && !ctx.world().getFluidState(feet).isSource() && !wayOut(ctx.world(), feet, false).isEmpty();
        if (!lava && !runs && (ctx.player().onGround() || ctx.player().isInWater()) && !ctx.player().isUnderWater() && !isWet(ctx.world(), feet.above())) {
            return this.end(State.DONE);
        }
        if (++this.since > OUT_TICKS) {
            return this.end(State.NO_WAY);
        }
        List<BlockPos> way = wayOut(ctx.world(), feet, !lava && ctx.player().isUnderWater());
        // with nowhere to go the top is still the best place
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        if (lava && (way.isEmpty() || way.size() > LONG_WAY)) {
            // whoever fell in from a bank that is too high to climb gets out sooner through the bank
            final BlockPos cut = bankToCut(ctx.world(), feet, this.hopeless);
            if (cut != null) {
                final int before = this.since;
                final boolean digs = this.dig(cut);
                this.bank = cut.equals(this.bankPos) ? this.bank + 1 : 0;
                this.bankPos = cut;
                if (this.bank > BANK_TICKS) {
                    this.hopeless.add(cut);
                }
                this.since = before;
                if (digs) {
                    // whoever floats digs five times as slowly, and here each second counts
                    baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, isFree(ctx.world(), feet.below()));
                    return STAY;
                }
            } else if (way.isEmpty()) {
                way = wayToBank(ctx.world(), feet, this.hopeless); // in the middle of it there is nothing to dig
            }
        }
        if (!lava && way.isEmpty()) {
            // a hole that has run full, with a lid on it. it digs five times as fast with its feet on the ground
            for (int up = 2; up <= 4; up++) {
                final BlockPos lid = feet.above(up);
                if (!isFree(ctx.world(), lid) && !this.hopeless.contains(lid)) {
                    final int before = this.since;
                    final boolean digs = this.dig(lid);
                    this.since = before;
                    if (digs) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, up > 3);
                        return STAY;
                    }
                    break;
                }
            }
        }
        if (way.size() > 1) {
            final BlockPos next = way.get(1).getX() == feet.getX() && way.get(1).getZ() == feet.getZ() && way.size() > 2 && way.get(2).getY() <= way.get(1).getY() ? way.get(2) : way.get(1);
            final Vec3 to = Vec3.atBottomCenterOf(next).subtract(ctx.playerFeetAsVec()).multiply(1, 0, 1);
            if (to.length() > OFF_CENTER) {
                baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(Vec3.ZERO, to, ctx.playerRotations()), true);
                baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
            }
            if (next.getY() < feet.getY()) {
                baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, false);
            }
        }
        return STAY;
    }

    /**
     * What to dig away beside it so that there is something to climb onto: a floor just above the lava, with room for it
     */
    static BlockPos bankToCut(final Level world, final BlockPos feet, final Set<BlockPos> hopeless) {
        // it bobs up and down in there, and has to stay at the same block all the while
        for (int up = 0; up <= 2; up++) {
            final BlockPos level = feet.above(up);
            if (!isFree(world, level)) {
                break;
            }
            if (isWet(world, level)) {
                continue; // further down it would only run in there
            }
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                final BlockPos floor = level.relative(side).below();
                final BlockPos[] room = {level.relative(side).above(), level.relative(side)};
                if (isFree(world, floor) || !world.getFluidState(floor).isEmpty() || !isFree(world, level.above()) || Stream.of(room).anyMatch(pos -> hopeless.contains(pos)
                        || !world.getFluidState(pos).isEmpty() || !isFree(world, pos) && world.getBlockState(pos).getDestroySpeed(world, pos) < 0)) {
                    continue;
                }
                for (final BlockPos pos : room) {
                    if (!isFree(world, pos)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Through the lava to where it can dig its way into the bank, or nothing if there is no such place near
     */
    static List<BlockPos> wayToBank(final Level world, final BlockPos from, final Set<BlockPos> hopeless) {
        return way(from, at -> bankToCut(world, at, hopeless) != null, (at, next) -> isWet(world, next) && isFree(world, next.above()));
    }

    /**
     * From there to the nearest place to stand on that nothing burns at, or nothing if there is none near
     *
     * @param forAir any place will do where its head is out of the water
     */
    static List<BlockPos> wayOut(final Level world, final BlockPos from, final boolean forAir) {
        return way(from, at -> forAir ? isDry(world, at.above()) : isDry(world, at) && isDry(world, at.above()) && world.getFluidState(at.below()).isEmpty() && !isFree(world, at.below()),
                // it doesn't fly: up only where there is something to swim in, or one block higher at the shore
                (at, next) -> isFree(world, next) && isFree(world, next.above()) && (next.getY() <= at.getY() || isWet(world, at)));
    }

    /**
     * The shortest one, with where it is as the first
     */
    private static List<BlockPos> way(final BlockPos from, final Predicate<BlockPos> isThere, final BiPredicate<BlockPos, BlockPos> isOpen) {
        final Map<BlockPos, BlockPos> before = new HashMap<>();
        final Deque<BlockPos> open = new ArrayDeque<>();
        before.put(from, null);
        open.add(from);
        while (!open.isEmpty() && before.size() < OUT_PLACES) {
            final BlockPos at = open.poll();
            if (!at.equals(from) && isThere.test(at)) {
                final LinkedList<BlockPos> way = new LinkedList<>();
                for (BlockPos pos = at; pos != null; pos = before.get(pos)) {
                    way.addFirst(pos);
                }
                return way;
            }
            for (final Direction side : Direction.values()) {
                final BlockPos next = at.relative(side);
                if (!before.containsKey(next) && isOpen.test(at, next)) {
                    before.put(next, at);
                    open.add(next);
                }
            }
        }
        return List.of();
    }

    private static boolean isWet(final Level world, final BlockPos pos) {
        return !world.getFluidState(pos).isEmpty();
    }

    private static boolean isFree(final Level world, final BlockPos pos) {
        return world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }

    private static boolean isDry(final Level world, final BlockPos pos) {
        return isFree(world, pos) && world.getFluidState(pos).isEmpty() && !(world.getBlockState(pos).getBlock() instanceof BaseFireBlock);
    }

    // into a portal

    static boolean isPortal(final Block block) {
        return block == Blocks.END_PORTAL || block == Blocks.NETHER_PORTAL || block == Blocks.END_GATEWAY;
    }

    /**
     * Baritone keeps out of the portal to the End, and rightly so. So it goes to the edge, and from there on by hand
     */
    private PathingCommand step(final boolean isSafeToCancel) {
        this.sinceFailed += this.searches > 0 ? 1 : 0;
        BlockPos to = new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2]);
        if (ctx.playerFeet().distSqr(to) > FAR * FAR || !ctx.world().getChunkSource().hasChunk(to.getX() >> 4, to.getZ() >> 4)) {
            return walk(new GoalNear(to, FAR - 4)); // from there it can see how the portal stands
        }
        if (!isPortal(ctx.world().getBlockState(to).getBlock())) {
            // into nothing else, whoever asks. but somebody may have lit it a moment ago
            return ++this.unlit > LIT_TICKS ? this.end(State.NO_WAY) : STAY;
        }
        while (isPortal(ctx.world().getBlockState(to.below()).getBlock())) {
            to = to.below();
        }
        final Edge goal = Edge.of(ctx.world(), to);
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        if (goal.isInGoal(feet)) {
            this.clicked |= isSafeToCancel;
        } else if (!this.isPartOfIt(feet) && !this.isPartOfIt(feet.below())) { // an eye in a frame is so high that its feet are above that
            this.clicked = false; // something has pushed it away
        }
        if (!this.clicked) {
            return walk(goal);
        }
        if (++this.since > (isPortal(ctx.world().getBlockState(feet).getBlock()) ? STANDS_IN_IT_TICKS : STEP_TICKS)) {
            return this.end(State.NO_WAY);
        }
        final Vec3 me = ctx.playerFeetAsVec();
        final BlockPos in = goal.nearest(me);
        final Vec3 way = new Vec3(in.getX() + 0.5 - me.x, 0, in.getZ() + 0.5 - me.z);
        if (way.length() > 0.2) {
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(Vec3.ZERO, way, ctx.playerRotations()), false);
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
            if (ctx.player().horizontalCollision && ctx.player().onGround()) {
                baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true); // the frame stands on the ground, and not in it
            }
        }
        return STAY; // in another dimension this is forgotten
    }

    private boolean isPartOfIt(final BlockPos pos) {
        final Block block = ctx.world().getBlockState(pos).getBlock();
        return isPortal(block) || block == Blocks.END_PORTAL_FRAME;
    }

    /**
     * Right beside a portal, one higher, or one lower where its frame stands on the ground. Around the one to the End are frames, which nobody can stand on for long: there it's
     * right behind one
     */
    static final class Edge implements Goal {

        private final BlockPos at;
        private final Set<BlockPos> portal;
        private final Set<BlockPos> places;

        private Edge(final BlockPos at, final Set<BlockPos> portal, final Set<BlockPos> places) {
            this.at = at;
            this.portal = portal;
            this.places = places;
        }

        static Edge of(final Level world, final BlockPos at) {
            final Set<BlockPos> portal = new HashSet<>();
            final Set<BlockPos> places = new HashSet<>();
            for (final BlockPos pos : BlockPos.betweenClosed(at.offset(-2, 0, -2), at.offset(2, 0, 2))) {
                if (world.getBlockState(pos).getBlock() == world.getBlockState(at).getBlock()) {
                    portal.add(pos.immutable());
                }
            }
            for (final BlockPos in : portal) {
                for (final Direction side : Direction.Plane.HORIZONTAL) {
                    final BlockPos beside = in.relative(side);
                    if (world.getBlockState(beside).getBlock() == Blocks.END_PORTAL_FRAME) {
                        places.add(beside.relative(side).above());
                        addIfOpen(world, places, beside.relative(side));
                    } else if (!isPortal(world.getBlockState(beside).getBlock())) {
                        places.add(beside);
                        places.add(beside.above());
                        if (isOpen(world, beside)) {
                            addIfOpen(world, places, beside.below());
                        }
                    }
                }
            }
            places.removeIf(place -> isPortal(world.getBlockState(place).getBlock()));
            return new Edge(at, portal, places);
        }

        private static void addIfOpen(final Level world, final Set<BlockPos> places, final BlockPos place) {
            if (isOpen(world, place)) {
                places.add(place);
            }
        }

        private static boolean isOpen(final Level world, final BlockPos place) {
            return world.getBlockState(place).getCollisionShape(world, place).isEmpty();
        }

        BlockPos nearest(final Vec3 to) {
            return this.portal.stream().min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(to))).orElse(this.at);
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            return this.places.contains(new BlockPos(x, y, z));
        }

        @Override
        public double heuristic(final int x, final int y, final int z) {
            return GoalBlock.calculate(x - this.at.getX(), y - this.at.getY(), z - this.at.getZ());
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Edge && ((Edge) o).places.equals(this.places);
        }

        @Override
        public int hashCode() {
            return this.places.hashCode() * 7;
        }

        @Override
        public String toString() {
            return "at the edge of a portal";
        }
    }
}
