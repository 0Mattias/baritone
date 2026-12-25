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

package baritone.behavior;

import baritone.Baritone;
import baritone.api.event.events.TickEvent;
import baritone.api.pathing.movement.IMovement;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.path.PathExecutor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Falls that nobody has planned, like the one after a shulker has let it float up to the sky: with water in a bucket
 * it pours that right before it lands, and takes it along again. Only while it has something to do or belongs to a swarm:
 * somebody who plays by hand wants their bucket left alone
 */
public final class FallBehavior extends Behavior {

    private static final double DEEP = 4.5;
    private static final double REACH = 4.4;
    private static final int GIVE_UP = 60;
    /** Nobody falls that far in a tick, so somebody has put it there, and the server counts from there on */
    private static final double MOVED = 5;

    private BlockPos poured;
    private int since;
    // from where it falls. the game counts that for the player itself only from 1.21.5 on
    private double top = Double.NEGATIVE_INFINITY;
    private double last;

    public FallBehavior(final Baritone baritone) {
        super(baritone);
    }

    @Override
    public void onTick(final TickEvent event) {
        final LocalPlayer me = ctx.player();
        if (event.getType() == TickEvent.Type.OUT || me == null || ctx.world() == null || !Baritone.settings().allowWaterBucketFall.value) {
            this.poured = null;
            this.top = Double.NEGATIVE_INFINITY;
            return;
        }
        final double y = me.getY();
        if (y > this.top || Math.abs(y - this.last) > MOVED || me.onGround() || me.isInWater() || me.isFallFlying() || me.onClimbable() || me.isPassenger()) {
            this.top = y;
        }
        this.last = y;
        if (this.poured != null) {
            if (++this.since > GIVE_UP || !me.isAlive()) {
                this.poured = null;
            } else if (this.since > 6 && (me.onGround() || me.isInWater()) && me.getEyePosition().distanceTo(Vec3.atCenterOf(this.poured)) < REACH && this.take(Items.BUCKET)) {
                final Vec3 way = Vec3.atCenterOf(this.poured).subtract(me.getEyePosition());
                this.use(me, (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())), (float) Math.toDegrees(Math.atan2(-way.x, way.z)));
                this.poured = null;
            }
            return;
        }
        if (this.top - y < DEEP || me.getDeltaMovement().y > -0.6 || me.onGround() || me.isInWater() || me.isFallFlying() || MovementHelper.waterEvaporates(ctx.world())
                || me.hasEffect(MobEffects.LEVITATION) || me.hasEffect(MobEffects.SLOW_FALLING) || me.getAbilities().flying || me.getAbilities().invulnerable
                || !this.isAtWork() || this.isPlanned()) {
            return;
        }
        // in its hand some time before, because taking it out of the bag takes a moment
        if (!this.take(Items.WATER_BUCKET)) {
            return;
        }
        final Vec3 eyes = me.getEyePosition();
        final Vec3 on = me.getDeltaMovement().multiply(1, 0, 1);
        // what is below it now, or where it will be in a moment when it falls at a slant
        for (int ahead = 0; ahead <= 2; ahead++) {
            final Vec3 way = on.scale(ahead).add(0, -REACH, 0).normalize().scale(REACH);
            final BlockHitResult below = ctx.world().clip(new ClipContext(eyes, eyes.add(way), ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, me));
            if (!ctx.world().getFluidState(below.getBlockPos()).isEmpty()) {
                return; // that breaks the fall already, or water is no help
            }
            if (below.getType() == HitResult.Type.BLOCK && below.getDirection() == Direction.UP) {
                this.use(me, (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())), way.horizontalDistance() < 0.01 ? me.getYRot() : (float) Math.toDegrees(Math.atan2(-way.x, way.z)));
                this.poured = below.getBlockPos().above();
                this.since = 0;
                return;
            }
        }
    }

    private boolean isAtWork() {
        return baritone.getSwarmProcess().isInSwarm() || baritone.getPathingControlManager().mostRecentInControl().isPresent();
    }

    /**
     * Whether a path has this fall in it, and it is where that goes down. It pours its own water then, or needs none
     */
    private boolean isPlanned() {
        final PathExecutor path = baritone.getPathingBehavior().getCurrent();
        if (path == null || path.getPosition() >= path.getPath().movements().size()) {
            return false;
        }
        final IMovement step = path.getPath().movements().get(path.getPosition());
        final BlockPos feet = ctx.playerFeet();
        return step instanceof MovementFall && feet.getX() == step.getDest().x && feet.getZ() == step.getDest().z;
    }

    private void use(final LocalPlayer me, final float pitch, final float yaw) {
        final float wasPitch = me.getXRot();
        final float wasYaw = me.getYRot();
        me.setXRot(pitch);
        me.setYRot(yaw);
        try {
            ctx.playerController().syncHeldItem();
            ctx.playerController().processRightClick(me, ctx.world(), InteractionHand.MAIN_HAND);
        } finally {
            me.setXRot(wasPitch);
            me.setYRot(wasYaw);
        }
    }

    /**
     * Whether it has that in its hand now
     */
    private boolean take(final Item item) {
        final Inventory bag = ctx.player().getInventory();
        final int slot = bag.findSlotMatchingItem(new ItemStack(item));
        if (slot < 0) {
            return false;
        }
        if (!Inventory.isHotbarSlot(slot)) {
            if (ctx.player().containerMenu != ctx.player().inventoryMenu || !Baritone.settings().allowInventory.value && !baritone.getSwarmProcess().isInSwarm()) {
                return false;
            }
            ctx.playerController().windowClick(ctx.player().inventoryMenu.containerId, slot, bag.getSelectedSlot(), ContainerInput.SWAP, ctx.player());
            return bag.getSelectedItem().is(item);
        }
        bag.setSelectedSlot(slot);
        return true;
    }
}
