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
import baritone.api.event.events.ChunkEvent;
import baritone.api.event.events.PacketEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.IElytraProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.process.elytra.ElytraBehavior;
import baritone.process.swarm.SwarmBot;
import baritone.process.swarm.SwarmLand;
import baritone.process.swarm.SwarmLink;
import baritone.process.swarm.SwarmNote;
import baritone.process.swarm.SwarmPlace;
import baritone.process.swarm.SwarmSigns;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.InputOverrideHandler;
import baritone.utils.accessor.IFireworkRocketEntity;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets a swarm planner fly this player, see {@link baritone.api.Settings#swarmPlanner}. Does nothing at all while that is
 * empty. What to do on a tick is up to {@link SwarmBot}; this gives it the game to look at and presses the buttons.
 */
public final class SwarmProcess extends BaritoneProcessHelper implements AbstractGameEventListener, SwarmBot.Body {

    private static final int RECONNECT_TICKS = 100;
    private static final int FOLD_TICKS = 10;
    private static final int AFLOAT_TICKS = 100;
    // how close to a block counts as touching it, on every side of the hitbox
    private static final double CLEARANCE = 0.3;
    private static final double GLIDING_WIDTH = 0.6;
    private static final double GLIDING_HEIGHT = 0.6;

    private static final int PAUSED_TICKS = 40;
    private static final int MEET_TICKS = 10;
    // of the player's own inventory
    private static final int CHEST_SLOT = 6;
    // a spare elytra with less than this isn't worth putting on
    private static final int WORN_OUT = 30;
    private static final String BED_IS_HOME = "block.minecraft.set_spawn";

    private final SwarmGround ground;
    private int heldTicks;
    private SwarmBot bot;
    private SwarmLink link;
    // null unless the planner may ask for the land
    private SwarmLand land;
    // null unless this one is a scout
    private SwarmSigns signs;
    private final SwarmMet met = new SwarmMet();
    private String address = "";
    // the last link's trouble is said once, and not again on every try
    private boolean saidTrouble;
    private boolean greeted;
    private int ticksToReconnect;
    private int afloatTicks; // without a planner
    // the player said stop. that holds until the setting changes, or the planner would take over again on the next tick
    private boolean stopped;
    // the server that it left in the middle of an order, until it's back there
    private String cutOff;
    // tells the same to the next game, should this one crash. there is one from when it joins until it leaves
    private SwarmNote note;
    private boolean steppedThisTick;
    private SwarmBot.Hands hands = SwarmBot.Hands.OWN;
    // the elytra process is flying, or about to, because the bot asked it to
    private boolean routeAsked;

    public SwarmProcess(final Baritone baritone) {
        super(baritone);
        this.ground = new SwarmGround(baritone);
        baritone.getGameEventHandler().registerEventListener(this);
    }

    @Override
    public boolean isActive() {
        final SwarmBot bot = this.bot; // also asked on the network's thread, and #stop takes the bot away on the game's
        return bot != null && bot.busy();
    }

    /**
     * Whether a swarm's planner has this player, also while there is nothing to do
     */
    public boolean isInSwarm() {
        return this.bot != null;
    }

    /**
     * Whether the bot builds or walks somewhere for the planner. That's done by other processes, this one isn't active then
     */
    public boolean isWorkingOnFoot() {
        return this.ground.isWorking();
    }

    /**
     * What a path has to leave alone because of other bots, or {@code null}
     */
    public SwarmLimits limits() {
        return this.ground.limits();
    }

    /**
     * Whether it has to climb on that for want of anything better
     */
    public boolean mayClimbOn(final ItemStack stack) {
        return this.ground.mayClimbOn(stack);
    }

    /**
     * The builder found no way that leaves everything else as it is
     *
     * @return Whether it may jump down further now, which is worth another look before it digs
     */
    boolean jumpsDownFirst() {
        return this.ground.jumpsDownFirst();
    }

    /**
     * A movement clicks on whatever is in front of it when it's in a hurry. Here is where that ends if it's somebody else's
     */
    public void guardClicks() {
        final SwarmLimits limits = this.limits();
        final InputOverrideHandler input = baritone.getInputOverrideHandler();
        final boolean dig = input.isInputForcedDown(Input.CLICK_LEFT);
        if (limits == null || !dig && !input.isInputForcedDown(Input.CLICK_RIGHT)) {
            return;
        }
        final HitResult looking = ctx.objectMouseOver();
        if (looking == null || looking.getType() != HitResult.Type.BLOCK) {
            return;
        }
        final BlockPos on = ((BlockHitResult) looking).getBlockPos();
        if (dig) {
            if (limits.isOff(on.getX(), on.getY(), on.getZ())) {
                input.setInputForceState(Input.CLICK_LEFT, false);
            }
            return;
        }
        final ItemStack stack = ctx.player().getMainHandItem();
        if (!(stack.getItem() instanceof BlockItem)) {
            return; // it opens a door
        }
        if (BuilderProcess.opensByHand(ctx.world().getBlockState(on)) && !input.isInputForcedDown(Input.SNEAK)) {
            return; // and with a block in the hand too. one stood in front of its own house for minutes, as somebody else had the place beside the door
        }
        final BlockPos at = ctx.world().getBlockState(on).canBeReplaced() ? on : on.relative(((BlockHitResult) looking).getDirection());
        if (limits.isOff(at.getX(), at.getY(), at.getZ()) && !(limits.climbs() && limits.mayPlace(at.getX(), at.getY(), at.getZ()))) {
            input.setInputForceState(Input.CLICK_RIGHT, false);
        } else {
            this.ground.isPlacing(at, stack);
        }
    }

    @Override
    public double priority() {
        return 1; // over the elytra process, which can't share the controls with this
    }

    /**
     * Only while the elytra process looks for a route: whoever isn't temporary makes it forget what it was asked
     */
    @Override
    public boolean isTemporary() {
        return this.hands == SwarmBot.Hands.MEANWHILE;
    }

    @Override
    public PathingCommand onTick(final boolean calcFailed, final boolean isSafeToCancel) {
        final SwarmBot.Move move = this.step();
        baritone.getInputOverrideHandler().clearAllKeys();
        this.hands = move == null ? SwarmBot.Hands.OWN : move.hands;
        if (this.hands == SwarmBot.Hands.ROUTE) {
            return new PathingCommand(null, PathingCommandType.DEFER); // the elytra process is next
        }
        if (this.hands == SwarmBot.Hands.OWN) {
            this.routeAsked = false; // and it loses what it had, because this one takes the controls
        }
        if (move == null || move.done) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (move.jump) {
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        }
        if (move.sneak) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        }
        if (move.walk) {
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        }
        if (move.fold && ctx.player().tickCount % FOLD_TICKS == 0) {
            // the server ends a glide when it's asked to start one that is on already, or in water
            ctx.player().connection.send(new ServerboundPlayerCommandPacket(ctx.player(), ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
        if (move.look != null) {
            final Vec3 from = ctx.player().position();
            baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(from, from.add(move.look), ctx.playerRotations()), false);
        }
        if (move.hit != null) {
            this.hit(move.hit);
        }
        if (move.firework) {
            this.useFirework(move.look);
        }
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    @Override
    public void onTick(final TickEvent event) {
        if (event.getType() != TickEvent.Type.IN) {
            this.leftServer();
            this.ground.left();
            this.stopped = false;
            return;
        }
        // without an order this process isn't asked for a command, but the planner still wants to know where we are
        if (!this.steppedThisTick) {
            this.step();
        }
        if (!this.ground.isWorking()) {
            this.ground.tidy();
        }
        this.steppedThisTick = false;
        if (this.note != null) {
            this.note.keep(ctx.minecraft().hasSingleplayerServer() ? null : this.bot); // that could be another world next time
        }
    }

    /**
     * Something like #pause has held up the work for a while. What Baritone itself waits for is over sooner
     */
    private boolean isPausedByPlayer() {
        final IBaritoneProcess process = baritone.getPathingControlManager().mostRecentInControl().orElse(null);
        final boolean held = this.ground.isWorking() && process != null && process != this && process.isTemporary()
                && process != baritone.getInventoryPauserProcess() && !(process instanceof BackfillProcess) && !(process instanceof MealProcess);
        this.heldTicks = held ? this.heldTicks + 1 : 0;
        return this.heldTicks > PAUSED_TICKS;
    }

    private SwarmBot.Move step() {
        this.steppedThisTick = true;
        if (this.ground.wasPushedAside()) {
            this.ground.forget(); // whoever that was has the controls now
            this.leave("its player had something else to do"); // or the next order would take over again
            return null;
        }
        if (this.isPausedByPlayer()) {
            this.leave("paused by its player");
            return null;
        }
        this.ground.tick();
        this.connect();
        if (this.note == null) {
            this.note = new SwarmNote(baritone.getDirectory(), ctx.player().getGameProfile().name());
            final String left = this.note.read();
            if (left != null && !this.address.isEmpty() && !this.stopped) {
                this.cutOff = left;
            }
        }
        if (this.cutOff != null && !this.address.isEmpty()) {
            if (this.bot == null && this.place().server.equals(this.cutOff)) {
                this.newBot();
                this.bot.cutOff(); // the planner may take a while to be back, or not know this bot any more
                logDirect("Back from being cut off in the middle of a flight for the swarm, so I land. #stop ends that");
            }
            this.cutOff = null;
        }
        if (this.link == null || !this.link.isOpen()) {
            // the last order still counts until it runs out, and then the bot lands
            if (this.bot == null) {
                return null;
            }
            final SwarmBot.Move move = this.bot.tick(this, ctx.world().getGameTime());
            this.bot.lines(); // for nobody. kept, they'd pile up until the planner is back
            if (move != null && move.jump && ctx.player().isInWater() && !ctx.player().isFallFlying()) {
                if (++this.afloatTicks == AFLOAT_TICKS) {
                    logDirect("The swarm's planner is gone, and I keep this player afloat. #stop ends that");
                }
            }
            return move;
        }
        this.afloatTicks = 0;
        final long now = ctx.world().getGameTime();
        if (!this.greeted) {
            this.greeted = true;
            this.saidTrouble = false;
            if (this.bot == null) { // else it's in the air with an order, and stays there while the planner comes back
                this.newBot();
            }
            this.bot.refills(Baritone.settings().allowInventory.value);
            this.forgetLand();
            this.land = Baritone.settings().swarmLand.value ? new SwarmLand(Baritone.getExecutor()) : null;
            this.bot.scans(this.land != null);
            this.signs = Baritone.settings().swarmScout.value ? new SwarmSigns(Baritone.getExecutor(), Baritone.settings().swarmScoutDeep.value) : null;
            this.bot.scouts(this.signs != null);
            this.met.forget();
            this.bot.connected();
            logDirect("Joined the swarm at " + this.address);
            if (this.signs != null) {
                this.spyAround();
            }
        }
        this.bot.sightDelay(Baritone.settings().swarmSightDelay.value);
        this.bot.pace(baritone.ticksPerServerTick());
        for (String line = this.link.poll(); line != null; line = this.link.poll()) {
            if (this.land != null && this.land.hear(line, ctx.player().getGameProfile().name(), ctx.world(), this.link::send, this.link::hasRoom)) {
                continue;
            }
            if (!this.bot.hear(line, now)) {
                logDebug("can't read what the planner said: " + line);
            }
        }
        final SwarmBot.Move move = this.bot.tick(this, now);
        this.bot.lines().forEach(this.link::send);
        if (this.signs != null && Math.floorMod(now, MEET_TICKS) == 0 && this.link.hasRoom()) {
            final String line = this.met.look(ctx, ctx.player().getGameProfile().name());
            if (line != null) {
                this.link.send(line);
            }
        }
        return move;
    }

    private void newBot() {
        this.bot = new SwarmBot(ctx.player().getGameProfile().name(), Baritone.settings().swarmSightDelay.value, Baritone.settings().swarmSoar.value, Baritone.settings().swarmMoves.value, this.ground);
    }

    private void connect() {
        final String wanted = Baritone.settings().swarmPlanner.value.trim();
        if (!wanted.equals(this.address)) {
            this.disconnect();
            this.cutOff = null;
            this.address = wanted;
            this.stopped = false;
        }
        if (this.stopped || wanted.isEmpty()) {
            return;
        }
        if (this.link != null && this.link.isOver()) {
            if (!this.saidTrouble) {
                logDirect("No swarm planner at " + this.address + ": " + this.link.problem() + ". I'll keep trying");
                this.saidTrouble = true;
            }
            this.link = null;
            this.ticksToReconnect = RECONNECT_TICKS;
        }
        if (this.link == null && this.ticksToReconnect-- <= 0) {
            this.greeted = false;
            try {
                this.link = SwarmLink.open(this.address, Baritone.getExecutor());
            } catch (IllegalArgumentException e) {
                logDirect("swarmPlanner is " + e.getMessage());
                this.stopped = true;
            }
        }
    }

    private void forgetLand() {
        if (this.land != null) {
            this.land.stop();
            this.land = null;
        }
        if (this.signs != null) {
            this.signs.stop();
            this.signs = null;
        }
    }

    private void disconnect() {
        this.forgetLand();
        if (this.link != null) {
            this.link.close();
            this.link = null;
        }
        if (this.ground.isWorking()) {
            this.ground.drop();
            if (!this.ground.quiet()) {
                this.ground.forget(); // it finishes its jump, and then nobody wants that path any more
            }
        }
        this.bot = null;
        this.hands = SwarmBot.Hands.OWN;
        this.routeAsked = false;
        this.greeted = false;
        this.saidTrouble = false;
        this.ticksToReconnect = 0;
        this.afloatTicks = 0;
    }

    @Override
    public void onLostControl() {
        // also asked of every process that isn't doing anything, and when the game starts
        if (this.address.isEmpty() || this.stopped) {
            return;
        }
        if (ctx.player() == null || ctx.world() == null) {
            this.leftServer(); // that is no word on the swarm
            return;
        }
        // without an order as well: the next one would take over again
        this.leave("stopped by its player");
    }

    private void leftServer() {
        if (this.isActive()) {
            this.cutOff = this.bot.server();
        }
        this.note = null; // the file stays, for when it's back
        this.disconnect();
    }

    private void leave(final String why) {
        this.cutOff = null;
        final boolean flying = this.isActive();
        if (this.bot != null && this.link != null) {
            this.bot.stop(why, ctx.world().getGameTime());
            this.bot.lines().forEach(this.link::send);
        }
        this.disconnect();
        this.stopped = true;
        if (flying) {
            baritone.getInputOverrideHandler().clearAllKeys();
        }
        logDirect("Left the swarm. To go back, reset swarmPlanner and set it again");
    }

    @Override
    public void onChunkEvent(final ChunkEvent event) {
        if (this.signs != null && event.getState() == EventState.POST && event.getType() == ChunkEvent.Type.POPULATE_FULL && this.link != null) {
            this.spy(event.getX(), event.getZ());
        }
    }

    private void spy(final int x, final int z) {
        this.signs.loaded(x, z, ctx.world(), ctx.player().getGameProfile().name(), this.link::send, this.link::hasRoom);
    }

    /**
     * What was there already before it was a scout
     */
    private void spyAround() {
        final int far = ctx.minecraft().options.getEffectiveRenderDistance() + 1;
        final BlockPos feet = ctx.player().blockPosition();
        for (int x = -far; x <= far; x++) {
            for (int z = -far; z <= far; z++) {
                if (ctx.world().getChunkSource().hasChunk((feet.getX() >> 4) + x, (feet.getZ() >> 4) + z)) {
                    this.spy((feet.getX() >> 4) + x, (feet.getZ() >> 4) + z);
                }
            }
        }
    }

    @Override
    public String displayName0() {
        return "Swarm - " + this.bot.doing();
    }

    @Override
    public void onReceivePacket(final PacketEvent event) {
        if (event.getState() == EventState.PRE && event.getPacket() instanceof ClientboundSetEntityDataPacket && baritone.getSwarmFishProcess().isActive()) {
            // the server says when something bites, as one of the things that change about a line
            final ClientboundSetEntityDataPacket packet = (ClientboundSetEntityDataPacket) event.getPacket();
            ctx.minecraft().execute(() -> baritone.getSwarmFishProcess().heard(packet));
            return;
        }
        if (event.getState() == EventState.PRE && event.getPacket() instanceof ClientboundSystemChatPacket && baritone.getSwarmUseProcess().isActive()) {
            final ComponentContents said = ((ClientboundSystemChatPacket) event.getPacket()).content().getContents();
            if (said instanceof TranslatableContents && BED_IS_HOME.equals(((TranslatableContents) said).getKey())) {
                ctx.minecraft().execute(baritone.getSwarmUseProcess()::bedIsHome);
            }
            return;
        }
        if (event.getState() != EventState.PRE || !(event.getPacket() instanceof ClientboundDamageEventPacket) || !this.isActive() && !Baritone.settings().swarmMoves.value) {
            return;
        }
        // the server says who was hurt by whom, which is the only word on whether a hit counted
        final ClientboundDamageEventPacket packet = (ClientboundDamageEventPacket) event.getPacket();
        ctx.minecraft().execute(() -> {
            if (this.bot != null && ctx.player() != null && ctx.world() != null && packet.sourceCauseId() != ctx.player().getId()) {
                final Entity hurt = ctx.world().getEntity(packet.entityId());
                final Entity by = ctx.world().getEntity(packet.sourceCauseId());
                if (hurt instanceof Player && by instanceof Player) {
                    this.bot.hurt(((Player) hurt).getGameProfile().name(), ((Player) by).getGameProfile().name(), ctx.world().getGameTime());
                }
                return;
            }
            if (!this.isActive() || ctx.player() == null || packet.sourceCauseId() != ctx.player().getId()) {
                return;
            }
            final Entity hurt = ctx.world().getEntity(packet.entityId());
            if (hurt instanceof Player && hurt != ctx.player()) {
                this.bot.touched(((Player) hurt).getGameProfile().name(), ctx.world().getGameTime());
            }
        });
    }

    private void hit(final String name) {
        for (final Player player : ctx.world().players()) {
            if (player != ctx.player() && player.getGameProfile().name().equals(name)) {
                ctx.minecraft().gameMode.attack(ctx.player(), player);
                ctx.player().swing(InteractionHand.MAIN_HAND);
                return;
            }
        }
    }

    /**
     * Facing the way this flies: the packet says where the player looks, and the server pushes its copy of the player that
     * way until the next movement packet. With elytraFreeLook that would be where the camera points.
     */
    private void useFirework(final Vec3 look) {
        // from the off hand if they're there, so that the main hand is free for something to hit with
        final InteractionHand hand;
        if (ElytraBehavior.isFireworks(ctx.player().getOffhandItem())) {
            hand = InteractionHand.OFF_HAND;
        } else if (baritone.getInventoryBehavior().throwaway(true, ElytraBehavior::isFireworks)
                && ElytraBehavior.isFireworks(ctx.player().getMainHandItem())) { // it may still be on its way to the hotbar
            hand = InteractionHand.MAIN_HAND;
        } else {
            return;
        }
        final float yaw = ctx.player().getYRot();
        final float pitch = ctx.player().getXRot();
        if (look != null) {
            final Vec3 from = ctx.player().position();
            final Rotation flight = baritone.getLookBehavior().getAimProcessor().peekRotation(RotationUtils.calcRotationFromVec3d(from, from.add(look), ctx.playerRotations()));
            ctx.player().setYRot(flight.getYaw());
            ctx.player().setXRot(flight.getPitch());
        }
        try {
            ctx.playerController().processRightClick(ctx.player(), ctx.world(), hand);
        } finally {
            ctx.player().setYRot(yaw);
            ctx.player().setXRot(pitch);
        }
    }

    // what the bot can see of the game

    @Override
    public Vec3 position() {
        return ctx.player().position();
    }

    @Override
    public Vec3 motion() {
        return ctx.playerMotion();
    }

    @Override
    public float[] rotation() {
        return new float[]{ctx.playerRotations().getYaw(), ctx.playerRotations().getPitch()};
    }

    @Override
    public float health() {
        return ctx.player().getHealth();
    }

    @Override
    public boolean gliding() {
        return ctx.player().isFallFlying();
    }

    @Override
    public boolean onGround() {
        return ctx.player().onGround();
    }

    @Override
    public boolean inDeepWater() {
        if (!ctx.player().isInWater()) {
            return false;
        }
        final BlockPos feet = ctx.player().blockPosition();
        return isWater(feet) && (isWater(feet.above()) || isWater(feet.below()));
    }

    @Override
    public boolean inWater() {
        return ctx.player().isInWater();
    }

    private boolean isWater(final BlockPos pos) {
        return ctx.world().getFluidState(pos).is(FluidTags.WATER);
    }

    @Override
    public boolean onMagma() {
        return ctx.world().getBlockState(ctx.player().getOnPos()).is(Blocks.MAGMA_BLOCK);
    }

    @Override
    public boolean boosted() {
        return ctx.entitiesStream().anyMatch(e -> e instanceof FireworkRocketEntity && ((IFireworkRocketEntity) e).getBoostedEntity() == ctx.player());
    }

    @Override
    public int fireworks() {
        final List<ItemStack> inventory = ctx.player().getInventory().getNonEquipmentItems();
        final int reachable = Baritone.settings().allowInventory.value ? inventory.size() : 9;
        final ItemStack offhand = ctx.player().getOffhandItem();
        int count = ElytraBehavior.isFireworks(offhand) ? offhand.getCount() : 0;
        for (int i = 0; i < reachable; i++) {
            if (ElytraBehavior.isFireworks(inventory.get(i))) {
                count += inventory.get(i).getCount();
            }
        }
        return count;
    }

    @Override
    public int elytra() {
        final ItemStack chest = ctx.player().getItemBySlot(EquipmentSlot.CHEST);
        return chest.getItem() == Items.ELYTRA ? chest.getMaxDamage() - chest.getDamageValue() : 0;
    }

    @Override
    public int unbreaking() {
        final ItemEnchantments enchantments = ctx.player().getItemBySlot(EquipmentSlot.CHEST).getEnchantments();
        for (final Holder<Enchantment> enchantment : enchantments.keySet()) {
            if (enchantment.is(Enchantments.UNBREAKING)) {
                return enchantments.getLevel(enchantment);
            }
        }
        return 0;
    }

    @Override
    public int spareElytra() {
        final List<ItemStack> inventory = ctx.player().getInventory().getNonEquipmentItems();
        int left = 0;
        for (int i = 0; i < inventory.size() && this.mayChangeElytra(); i++) {
            left += this.lasts(inventory.get(i));
        }
        return left;
    }

    private int lasts(final ItemStack stack) {
        final int left = stack.getItem() == Items.ELYTRA ? stack.getMaxDamage() - stack.getDamageValue() : 0;
        return left > WORN_OUT ? left : 0;
    }

    private boolean mayChangeElytra() {
        return Baritone.settings().elytraAutoSwap.value && ctx.player().containerMenu == ctx.player().inventoryMenu && ctx.player().inventoryMenu.getCarried().isEmpty();
    }

    @Override
    public void changeElytra() {
        final List<ItemStack> inventory = ctx.player().getInventory().getNonEquipmentItems();
        int best = -1;
        for (int i = 0; i < inventory.size() && this.mayChangeElytra(); i++) {
            if (this.lasts(inventory.get(i)) > (best < 0 ? 0 : this.lasts(inventory.get(best)))) {
                best = i;
            }
        }
        if (best < 0) {
            return;
        }
        // the two change places in one click, so there is no moment without any
        final int slot = best < 9 ? best + 36 : best;
        for (final int click : new int[]{slot, CHEST_SLOT, slot}) {
            ctx.playerController().windowClick(ctx.player().inventoryMenu.containerId, click, 0, ContainerInput.PICKUP, ctx.player());
        }
    }

    @Override
    public int red() {
        return ctx.player().hurtTime;
    }

    @Override
    public List<SwarmBot.Other> others() {
        final List<SwarmBot.Other> others = new ArrayList<>();
        for (final Player player : ctx.world().players()) {
            if (player == ctx.player()) {
                continue;
            }
            // decoding no movement gives the last place the server sent. position() is up to three ticks behind that
            final Vec3 at = player.getPositionCodec().decode(0, 0, 0);
            final AABB box = player.getBoundingBox().move(at.subtract(player.position()));
            final double reach = ctx.player().entityInteractionRange();
            others.add(new SwarmBot.Other(player.getGameProfile().name(), at, player.isFallFlying(), box.distanceToSqr(ctx.player().getEyePosition()) < reach * reach, player.hurtTime));
        }
        return others;
    }

    @Override
    public double dryGround(final Vec3 from) {
        return dryGround(ctx.world(), from);
    }

    @Override
    public boolean loaded(final Vec3 at) {
        final BlockPos pos = BlockPos.containing(at);
        return ctx.world().getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    @Override
    public double top(final Vec3 at) {
        return this.loaded(at) ? ctx.world().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z)) : Double.NaN;
    }

    static double dryGround(final Level world, final Vec3 from) {
        final BlockPos.MutableBlockPos pos = BlockPos.containing(from).mutable();
        for (int y = pos.getY(); y >= world.getMinY(); y--) {
            final BlockState state = world.getBlockState(pos.setY(y)); // air where nothing is loaded
            if (state.isAir()) {
                continue;
            }
            if (!state.getFluidState().isEmpty()) {
                return Double.NaN;
            }
            final VoxelShape shape = state.getCollisionShape(world, pos);
            if (!shape.isEmpty()) {
                return y + shape.max(Direction.Axis.Y); // above where this started, if that was inside of it
            }
        }
        return Double.NaN;
    }

    @Override
    public SwarmPlace place() {
        final String server;
        if (ctx.minecraft().hasSingleplayerServer()) {
            // a world of its own, unless it's open to others. what address they have for it isn't known here
            server = ctx.minecraft().getSingleplayerServer().isPublished() ? "" : "singleplayer of " + ctx.player().getGameProfile().name();
        } else {
            final ServerData data = ctx.minecraft().getCurrentServer();
            server = data == null || data.ip == null ? "" : data.ip;
        }
        return new SwarmPlace(server, ctx.world().dimension().identifier().toString(), ctx.world().dimensionType().hasCeiling());
    }

    @Override
    public SwarmBot.Route route() {
        final ElytraProcess elytra = (ElytraProcess) baritone.getElytraProcess();
        if (!this.routeAsked || !elytra.isActive()) {
            return SwarmBot.Route.NONE;
        }
        if (elytra.state == ElytraProcess.State.LANDING) {
            return SwarmBot.Route.LANDING;
        }
        return elytra.getPath().isEmpty() ? SwarmBot.Route.SEARCHING : SwarmBot.Route.READY;
    }

    @Override
    public String findRoute(final Vec3 to) {
        final IElytraProcess elytra = baritone.getElytraProcess();
        if (!elytra.isLoaded()) {
            return "has no elytra pathfinder on this computer";
        }
        try {
            elytra.pathTo(BlockPos.containing(to));
        } catch (IllegalArgumentException e) { // the goal or the player is above or below the world
            return "can't fly there: " + e.getMessage();
        }
        this.routeAsked = true;
        return null;
    }

    @Override
    public void landByRoute() {
        ((ElytraProcess) baritone.getElytraProcess()).landHere();
    }

    @Override
    public List<Vec3> routeAhead() {
        final List<BetterBlockPos> path = baritone.getElytraProcess().getPath();
        final BetterBlockPos feet = ctx.playerFeet();
        int nearest = 0;
        for (int i = 1; i < path.size(); i++) {
            if (path.get(i).distanceSq(feet) < path.get(nearest).distanceSq(feet)) {
                nearest = i;
            }
        }
        final List<Vec3> ahead = new ArrayList<>();
        for (int i = nearest; i < path.size(); i++) {
            ahead.add(Vec3.atCenterOf(path.get(i)));
        }
        return ahead;
    }

    @Override
    public boolean hurts(final Vec3 feet) {
        return hurts(ctx.world(), feet);
    }

    /**
     * Nobody moves the player any more once it has landed, so even what hurts slowly kills
     */
    static boolean hurts(final Level world, final Vec3 feet) {
        final BlockPos pos = BlockPos.containing(feet);
        return hurts(world.getBlockState(pos)) || hurts(world.getBlockState(pos.below()));
    }

    private static boolean hurts(final BlockState state) {
        final Block block = state.getBlock();
        return block == Blocks.MAGMA_BLOCK || block == Blocks.POWDER_SNOW || block == Blocks.CACTUS || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.WITHER_ROSE || block instanceof BaseFireBlock || block instanceof CampfireBlock;
    }

    @Override
    public boolean touches(final Vec3 feet, final Vec3 way) {
        final double side = GLIDING_WIDTH / 2 + CLEARANCE;
        final AABB box = new AABB(feet.x - side, feet.y - CLEARANCE, feet.z - side, feet.x + side, feet.y + GLIDING_HEIGHT + CLEARANCE, feet.z + side)
                .expandTowards(way.x, way.y, way.z);
        return !ctx.world().noCollision(ctx.player(), box) || catches(ctx.world(), box);
    }

    /**
     * Whether there is something in there that a player goes into, and that doesn't let it fly on: a liquid, powder snow or a cobweb.
     * Powder snow only counts as solid for the game when somebody falls into it, so a glide goes in, stands still and freezes
     */
    private static boolean catches(final Level world, final AABB box) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = Mth.floor(box.minX); x < Mth.ceil(box.maxX); x++) {
            for (int z = Mth.floor(box.minZ); z < Mth.ceil(box.maxZ); z++) {
                for (int y = Mth.floor(box.minY); y < Mth.ceil(box.maxY); y++) {
                    final BlockState state = world.getBlockState(pos.set(x, y, z));
                    if (!state.getFluidState().isEmpty() || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB) || state.is(BlockTags.CLIMBABLE) && !state.is(BlockTags.CAN_GLIDE_THROUGH)) { // since 1.21.5 a glide ends in vines and on ladders
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
