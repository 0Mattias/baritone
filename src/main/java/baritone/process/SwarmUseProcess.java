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
import baritone.api.process.PathingCommand;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.process.swarm.SwarmTask;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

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
    private static final int BLIND_TICKS = 20;
    // a bite takes 32 ticks, and a slow server takes longer
    private static final int EAT_TICKS = 100;
    // an eye flies for 80, and by then it has long shown which way
    private static final int EYE_TICKS = 40;
    // waiting in a portal of the Nether takes 80
    private static final int STEP_TICKS = 200;
    private static final int LIE_TICKS = 40;
    private static final double REACH = 4;
    private static final double OFF_CENTER = 0.18;
    private static final double EYES = 1.62;
    private static final long NIGHT = 12_000;
    private static final long DAY = 24_000;

    private int aimed;
    private int waiting;
    private int tries;
    private int blind;
    private int since;
    private int before;
    private boolean clicked;
    private boolean lay;
    private boolean heard;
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
        this.aimed = 0;
        this.waiting = 0;
        this.tries = 0;
        this.blind = 0;
        this.since = 0;
        this.before = -1;
        this.clicked = false;
        this.lay = false;
        this.heard = false;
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
        if (this.lay && ctx.player().isSleeping()) {
            ctx.player().connection.send(new ServerboundPlayerCommandPacket(ctx.player(), ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
        }
        if (this.clicked && ctx.player().containerMenu != ctx.player().inventoryMenu) {
            ctx.player().closeContainer(); // that was no thing to use, but a chest for instance
        }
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
            case SLEEP:
                if (ctx.player().isSleeping()) {
                    this.lay = true;
                    return STAY;
                }
                if (this.lay) {
                    final long time = Math.floorMod(ctx.world().getDayTime(), DAY);
                    return this.end(time < NIGHT ? State.DONE : State.NOTHING); // or something woke it up
                }
                return this.use(isSafeToCancel);
            default:
                return this.use(isSafeToCancel);
        }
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
            if (this.since < (this.eyeFrom == null ? ANSWER_TICKS : EYE_TICKS)) {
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
                    .filter(e -> e instanceof EyeOfEnder && e.tickCount <= ANSWER_TICKS && e.distanceToSqr(ctx.player()) < 64)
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
        final BlockPos on = new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2]);
        final Direction side = this.task.side == null ? null : Direction.byName(this.task.side);
        final Predicate<ItemStack> what = this.task.what == null ? stack -> stack.isEmpty() || stack.getItem() instanceof PickaxeItem : SwarmClicks.named(this.task.what);
        if (this.clicked && this.waiting-- > 0) {
            return STAY;
        }
        if (this.clicked) {
            if (this.task.kind == SwarmTask.Kind.SLEEP) {
                this.clicked = false;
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
        if (this.task.kind == SwarmTask.Kind.SLEEP && near && !(ctx.world().getBlockState(on).getBlock() instanceof BedBlock)) {
            return this.end(State.NO_WAY);
        }
        if (this.task.what != null && !this.take(what)) {
            return this.end(State.OUT);
        }
        final InteractionHand inHand = this.handWith(what);
        final boolean isBucket = this.task.what != null && inHand != null && ctx.player().getItemInHand(inHand).getItem() instanceof BucketItem;
        final boolean isBlock = this.task.what != null && inHand != null && ctx.player().getItemInHand(inHand).getItem() instanceof BlockItem;
        final Reach goal = new Reach(on, side, isBlock && side != null ? on.relative(side) : null);
        if (!isSafeToCancel || !ctx.player().onGround()) {
            return walk(goal);
        }
        final BlockHitResult hit = near ? this.see(on, side, isBucket) : null;
        if (hit == null) {
            if (!goal.isInGoal(ctx.playerFeet())) {
                this.blind = 0;
                return walk(goal);
            }
            return ++this.blind > BLIND_TICKS ? this.end(State.NO_WAY) : walk(goal);
        }
        this.blind = 0;
        final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(look, true);
        if (this.task.what == null) {
            this.take(what); // or a block in its hand would land on top of it. without a free hand it's worth a try
        }
        final InteractionHand hand = this.task.what == null ? InteractionHand.MAIN_HAND : inHand;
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
        final BlockState state = ctx.world().getBlockState(on);
        final boolean scoops = isBucket && this.handWith(SwarmClicks.named(this.task.what)) != null && ctx.player().getItemInHand(this.handWith(SwarmClicks.named(this.task.what))).getItem() == Items.BUCKET;
        final VoxelShape shape = state.getShape(ctx.world(), on);
        final AABB box = shape.isEmpty() ? new AABB(0, 0, 0, 1, 0.8, 1) : shape.bounds();
        final Vec3 eyes = ctx.player().getEyePosition(1);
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
     * Places on the sides of a box, their middles first. A hair inside, so that the look doesn't miss them
     */
    private static List<Vec3> points(final AABB box, final Direction side) {
        final List<Vec3> points = new ArrayList<>();
        for (final double off : new double[]{0, 0.35, -0.35}) {
            for (final Direction face : Direction.values()) {
                if (side != null && side != face) {
                    continue;
                }
                final Vec3 middle = box.getCenter();
                final double x = face.getStepX() == 0 ? middle.x + off * box.getXsize() : face.getStepX() > 0 ? box.maxX - 1e-3 : box.minX + 1e-3;
                final double y = face.getStepY() == 0 ? middle.y + off * box.getYsize() : face.getStepY() > 0 ? box.maxY - 1e-3 : box.minY + 1e-3;
                final double z = face.getStepZ() == 0 ? middle.z + off * box.getZsize() : face.getStepZ() > 0 ? box.maxZ - 1e-3 : box.minZ + 1e-3;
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
        return !this.around(on).equals(this.blocksBefore) || !ItemStack.matches(now, this.handBefore) && !ItemStack.matches(off, this.handBefore);
    }

    /**
     * Where it can click on a side of a block: near enough, in front of that side, and not where the new block goes
     */
    static final class Reach implements Goal {

        private final BlockPos on;
        private final Direction side;
        private final BlockPos free;

        Reach(final BlockPos on, final Direction side, final BlockPos free) {
            this.on = on;
            this.side = side;
            this.free = free;
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            if (x == this.on.getX() && z == this.on.getZ() && (y == this.on.getY() || y + 1 == this.on.getY())) {
                return false;
            }
            if (this.free != null && x == this.free.getX() && z == this.free.getZ() && (y == this.free.getY() || y + 1 == this.free.getY())) {
                return false;
            }
            final double dx = x - this.on.getX();
            final double dy = y + EYES - 0.5 - this.on.getY();
            final double dz = z - this.on.getZ();
            if (dx * dx + dy * dy + dz * dz > REACH * REACH) {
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
            return o instanceof Reach && ((Reach) o).on.equals(this.on) && ((Reach) o).side == this.side && java.util.Objects.equals(((Reach) o).free, this.free);
        }

        @Override
        public int hashCode() {
            return this.on.hashCode() * 31 + java.util.Objects.hash(this.side, this.free);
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
            for (final Direction side : Direction.values()) {
                final BlockPos on = opening.relative(side);
                final BlockState state = ctx.world().getBlockState(on);
                if (state.getShape(ctx.world(), on).isEmpty() || state.canBeReplaced() || state.getMenuProvider(ctx.world(), on) != null) {
                    continue; // or it would open that
                }
                final BlockHitResult hit = this.see(on, side.getOpposite(), false);
                if (hit == null) {
                    continue;
                }
                if (this.tries >= MAX_TRIES) {
                    return this.end(State.NOTHING);
                }
                final Rotation look = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), hit.getLocation(), ctx.playerRotations());
                baritone.getLookBehavior().updateTarget(look, true);
                if (++this.aimed <= AIM_TICKS) {
                    return STAY;
                }
                this.aimed = 0;
                this.tries++;
                this.waiting = ANSWER_TICKS / 2;
                this.looking(look, () -> this.rightClick(hand, hit, false));
                return STAY;
            }
        }
        return this.end(State.NO_WAY); // nothing to put a block against
    }

    // into a portal

    static boolean isPortal(final Block block) {
        return block == Blocks.END_PORTAL || block == Blocks.NETHER_PORTAL || block == Blocks.END_GATEWAY;
    }

    /**
     * Baritone keeps out of the portal to the End, and rightly so. So it goes to the edge, and from there on by hand
     */
    private PathingCommand step(final boolean isSafeToCancel) {
        final BlockPos to = new BlockPos(this.task.to[0], this.task.to[1], this.task.to[2]);
        final Vec3 feet = ctx.playerFeetAsVec();
        final double x = to.getX() + 0.5 - feet.x;
        final double z = to.getZ() + 0.5 - feet.z;
        final double away = Math.hypot(x, z);
        if (away < 16 && !isPortal(ctx.world().getBlockState(to).getBlock())) {
            return this.end(State.NO_WAY); // into nothing else, whoever asks
        }
        final Edge goal = new Edge(to);
        if (!this.clicked) {
            if (!goal.isInGoal(ctx.playerFeet()) || !isSafeToCancel) {
                return walk(goal);
            }
            this.clicked = true;
        }
        if (++this.since > STEP_TICKS || away > 3) {
            return this.end(State.NO_WAY);
        }
        if (away > 0.2) {
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(Vec3.ZERO, new Vec3(x, 0, z), ctx.playerRotations()), false);
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        }
        return STAY; // in another dimension this is forgotten
    }

    /**
     * Right beside a block, or one higher
     */
    static final class Edge implements Goal {

        private final BlockPos at;

        Edge(final BlockPos at) {
            this.at = at;
        }

        @Override
        public boolean isInGoal(final int x, final int y, final int z) {
            return Math.abs(x - this.at.getX()) + Math.abs(z - this.at.getZ()) == 1 && (y == this.at.getY() || y == this.at.getY() + 1);
        }

        @Override
        public double heuristic(final int x, final int y, final int z) {
            return GoalBlock.calculate(x - this.at.getX(), y - this.at.getY(), z - this.at.getZ());
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Edge && ((Edge) o).at.equals(this.at);
        }

        @Override
        public int hashCode() {
            return this.at.hashCode() * 7;
        }

        @Override
        public String toString() {
            return "at the edge of a portal";
        }
    }
}
