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
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.pathing.movement.MovementHelper;
import baritone.process.swarm.SwarmCast;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Fishes from one place for a bot of a swarm, see {@link SwarmProcess}.
 */
public final class SwarmFishProcess extends BaritoneProcessHelper {

    public enum State {
        /**
         * Not told to fish
         */
        NONE,
        FISHING,
        /**
         * It can't get there, or the line never lands in the water
         */
        NO_WAY,
        /**
         * No rod left that lasts
         */
        OUT,
        /**
         * No room for what it might catch
         */
        FULL,
        /**
         * Something else took over, like a command of the player
         */
        PUSHED_ASIDE
    }

    // the server's word on a new line takes a moment, and so does what was caught until it's here
    private static final int CAST_TICKS = 20;
    private static final int CATCH_TICKS = 20;
    // it's in the water by then, or it never will be
    private static final int LAND_TICKS = 60;
    // nothing takes longer to bite than this, with rain or without
    private static final int MAX_TICKS = 1200;
    // each a little different, in degrees
    private static final float[] AIMS = {0, 4, -4, 8, -8};
    // what an entity has to say about itself begins with these. what only a fishing line has comes after
    private static final int ENTITY_DATA = 8;

    private State state = State.NONE;
    private BlockPos stand;
    private BlockPos water;
    private boolean noWay;
    private int waiting;
    private boolean cast;
    private boolean mine; // a line that is out may be one that its player threw
    private int out;
    private int misses;
    private boolean biting;

    public SwarmFishProcess(final Baritone baritone) {
        super(baritone);
    }

    void fish(final BlockPos stand, final BlockPos water) {
        this.drop();
        this.stand = stand;
        this.water = water;
        this.state = State.FISHING;
    }

    /**
     * Stops, but for the line, see {@link #isLineIn}
     */
    void drop() {
        this.state = State.NONE;
        this.noWay = false;
        this.misses = 0;
        this.biting = false;
        this.out = 0;
    }

    public State state() {
        return this.state;
    }

    boolean pollNoWay() {
        final boolean noWay = this.noWay;
        this.noWay = false;
        return noWay;
    }

    /**
     * It's in another world, and so is the line
     */
    void left() {
        this.drop();
        this.mine = false;
        this.cast = false;
        this.waiting = 0;
    }

    /**
     * Reels in a line that is still out after {@link #drop}, once a tick
     *
     * @return whether there is none
     */
    boolean isLineIn() {
        if (!this.mine || ctx.player() == null) {
            return true;
        }
        if (this.waiting > 0) {
            this.waiting--;
            return false; // it may have been thrown out just now
        }
        final InteractionHand hand = this.handWithRod();
        if (ctx.player().fishing == null || hand == null) {
            this.mine = false;
            return true;
        }
        this.useRod(hand);
        return false;
    }

    @Override
    public boolean isActive() {
        return this.state == State.FISHING;
    }

    @Override
    public PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        this.noWay |= calcFailed;
        final GoalBlock goal = new GoalBlock(this.stand);
        if (!goal.isInGoal(ctx.playerFeet()) || !ctx.player().onGround() || !isSafeToCancel) {
            this.isLineIn(); // somebody has pushed it
            return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
        }
        final PathingCommand stay = new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        final Rotation aim = this.aim();
        baritone.getLookBehavior().updateTarget(aim, true);
        final FishingHook line = ctx.player().fishing;
        if (this.waiting > 0) {
            this.waiting--;
            this.out++;
            return stay;
        }
        if (line == null) {
            if (this.cast) {
                this.cast = false; // it's in, or there never was one
                if (this.out > 0) {
                    this.misses++;
                }
            }
            if (ctx.player().getInventory().getFreeSlot() == -1) {
                return this.end(State.FULL);
            }
            if (this.misses >= AIMS.length) {
                return this.end(State.NO_WAY);
            }
            if (!baritone.getInventoryBehavior().throwaway(true, SwarmFishProcess::isRod)) {
                return this.end(State.OUT);
            }
        }
        final InteractionHand hand = this.handWithRod();
        if (hand == null) {
            return stay; // it's on its way to the hotbar
        }
        if (line == null) {
            this.biting = false;
            this.useRod(hand);
            this.cast = true;
            this.mine = true;
            this.out = 1;
            this.waiting = CAST_TICKS;
            return stay;
        }
        this.out++;
        if (this.biting) {
            this.biting = false;
            this.misses = 0;
            this.useRod(hand);
            this.waiting = CATCH_TICKS;
            this.out = 0;
            this.cast = false;
        } else if (line.getHookedIn() != null || line.onGround() || this.out > LAND_TICKS && !this.isInWater(line) || this.out > MAX_TICKS) {
            this.misses += this.out > MAX_TICKS ? 0 : 1;
            this.useRod(hand);
            this.waiting = CATCH_TICKS;
            this.out = 0;
            this.cast = false;
        }
        return stay;
    }

    /**
     * It bobs up and down, and half of the time it's above the water by a hair
     */
    private boolean isInWater(final FishingHook line) {
        return MovementHelper.isWater(ctx.world().getBlockState(line.blockPosition())) || MovementHelper.isWater(ctx.world().getBlockState(line.blockPosition().below()));
    }

    private PathingCommand end(final State state) {
        this.state = state;
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    /**
     * On the thread of the game, for every such packet
     */
    void heard(final ClientboundSetEntityDataPacket packet) {
        if (!this.isActive() || ctx.player() == null || ctx.player().fishing == null || packet.id() != ctx.player().fishing.getId()) {
            return;
        }
        for (final SynchedEntityData.DataValue<?> value : packet.packedItems()) {
            // the only yes or no that a line has
            if (value.id() >= ENTITY_DATA && value.serializer() == EntityDataSerializers.BOOLEAN) {
                this.biting = (Boolean) value.value();
            }
        }
    }

    private Rotation aim() {
        final double x = this.water.getX() + 0.5 - ctx.player().getX();
        final double z = this.water.getZ() + 0.5 - ctx.player().getZ();
        final double down = ctx.player().getEyeY() - this.water.getY() - 0.9;
        final Rotation straight = RotationUtils.calcRotationFromVec3d(Vec3.ZERO, new Vec3(x, 0, z), ctx.playerRotations());
        return new Rotation(straight.getYaw(), (float) Math.max(0, Math.min(80, SwarmCast.pitch(Math.hypot(x, z), down) + AIMS[Math.min(this.misses, AIMS.length - 1)])));
    }

    /**
     * One that doesn't break the next time. A fish costs one use, and somebody on the hook five
     */
    static boolean isRod(final ItemStack stack) {
        return stack.getItem() == Items.FISHING_ROD && usesLeft(stack) > 5;
    }

    static int usesLeft(final ItemStack rod) {
        return rod.getMaxDamage() - rod.getDamageValue();
    }

    private InteractionHand handWithRod() {
        return isRod(ctx.player().getMainHandItem()) ? InteractionHand.MAIN_HAND : isRod(ctx.player().getOffhandItem()) ? InteractionHand.OFF_HAND : null;
    }

    /**
     * Throws the line out or reels it in. The server goes by where the player looks in that very moment
     */
    private void useRod(final InteractionHand hand) {
        final float yaw = ctx.player().getYRot();
        final float pitch = ctx.player().getXRot();
        if (this.isActive()) {
            final Rotation aim = baritone.getLookBehavior().getAimProcessor().peekRotation(this.aim());
            ctx.player().setYRot(aim.getYaw());
            ctx.player().setXRot(aim.getPitch());
        }
        try {
            ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand);
        } finally {
            ctx.player().setYRot(yaw);
            ctx.player().setXRot(pitch);
        }
        ctx.player().swing(hand);
        this.waiting = CATCH_TICKS;
    }

    @Override
    public void onLostControl() {
        if (this.isActive()) {
            this.drop();
            this.state = State.PUSHED_ASIDE;
        }
    }

    @Override
    public String displayName0() {
        return "Swarm - fishing";
    }
}
