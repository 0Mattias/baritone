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
import baritone.api.behavior.IPathingBehavior;
import baritone.api.event.events.*;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Helper;
import baritone.api.utils.Pair;
import baritone.api.utils.PathCalculationResult;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.VecUtils;
import baritone.api.utils.input.Input;
import baritone.api.utils.interfaces.IGoalRenderPos;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.calc.AbstractNodeCostSearch;
import baritone.pathing.calc.FirstSteps;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.LavaSwim;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementTraverse;
import baritone.pathing.path.PathExecutor;
import baritone.process.CustomGoalProcess;
import baritone.process.ElytraProcess;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathRenderer;
import baritone.utils.PathingCommandContext;
import baritone.utils.PlacedBlocks;
import baritone.utils.PlayerMovementInput;
import baritone.utils.pathing.Favoring;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.phys.Vec3;

public final class PathingBehavior extends Behavior implements IPathingBehavior, Helper {

    private PathExecutor current;
    private PathExecutor next;

    private Goal goal;
    private IBaritoneProcess goalFrom; // the process that wants to go there
    private CalculationContext context;

    /*eta*/
    private int ticksElapsedSoFar;
    private int ticks; // that one starts over with every path
    private BetterBlockPos startPosition;

    private boolean safeToCancel;
    private boolean pauseRequestedLastTick;
    private boolean unpausedLastTick;
    private boolean pausedThisTick;
    private boolean cancelRequested;
    private boolean calcFailedLastTick;
    // the goal of a search that failed, until the start of the next tick. the process that wants to go there hears of it then
    private Goal failedGoal;
    private IBaritoneProcess failedFor; // and that's the one
    private boolean failedInTick; // and not between two
    private boolean failedAtAStep; // there is a way, but something on it doesn't let us through
    private boolean calcFailedAtAStep;
    private boolean gotNowhere; // like failedGoal, for the next tick
    private boolean calcGotNowhere;

    // normally every chunk around the player is there. when one isn't, the server is slow, and a search that failed
    // because of that is tried again for half a minute before the process hears of it
    private static final int MAX_TICKS_WITHOUT_CHUNKS = 600;
    private static final int TICKS_BETWEEN_TRIES = 20;
    private int ticksWithoutChunks; // since the first of those searches, 0 if there was none. until there's a path
    private int ticksUntilNextTry;
    private Goal noWayAheadTo; // from the end of the path we're on
    private BetterBlockPos noWayAheadFrom;
    private int ticksUntilNextLookAhead;

    private int ticksLanding; // since we ended creative flight to have a place to start from, 0 if we didn't

    // a server can have a bad minute and put us back a lot for no reason, so try the same way a few times
    private static final int MAX_WAYS_PUT_BACK = 3;
    private volatile int setbacks; // how often the server has moved us
    private BetterBlockPos putBackAt;
    private long putBackMS;
    private int waysPutBack;

    // something we can't see, like a shulker in a passage, can be in the way for ever. or a cow, for a moment
    private static final int MAX_TRIES_AT_A_STEP = 8;
    private static final long FORGET_TRIES_AFTER_MS = 120_000L;
    private final Map<Pair<BetterBlockPos, BetterBlockPos>, long[]> triesAtStep = new HashMap<>(); // how many, and when the last was

    private boolean hadPath; // in the last tick
    private int ticksSliding; // since the path ended on ice with an edge ahead, 0 when we don't

    private List<BetterBlockPos> outOfLava = Collections.emptyList(); // when there's no path, see LavaSwim
    private int ticksLeftInLava;

    private List<BetterBlockPos> dodging = Collections.emptyList(); // lava or fire, see LavaDodge
    private int dodgingTo;
    private int lavaFlowedAt = -1000;
    private int holdingSince; // 0 when we aren't
    private int noHoldingUntil;
    private int ticksDodging; // left. below 0 until we try again
    private int ticksBurning;
    private final Map<BetterBlockPos, Integer> alarms = new HashMap<>(); // where lava seemed to come in, and when we'll look whether it did
    private final Map<BetterBlockPos, Integer> falseAlarms = new HashMap<>(); // until when

    private volatile AbstractNodeCostSearch inProgress;
    private final Object pathCalcLock = new Object();

    private final Object pathPlanLock = new Object();

    private boolean lastAutoJump;
    private boolean autoJumpOff; // by us, and lastAutoJump is what the player has

    private BetterBlockPos expectedSegmentStart;

    private boolean holdingOn; // sneaking on top of something that isn't a block
    private static final int MAX_FALL_OFF_A_CREATURE = 7; // four high itself, and that's two hearts
    private boolean floating; // from when we levitate until we're down again
    private Vec3 lastGround; // where that began

    private final PlacedBlocks placedBlocks = new PlacedBlocks(ctx, baritone::ticksPerServerTick);

    private final LinkedBlockingQueue<PathEvent> toDispatch = new LinkedBlockingQueue<>();

    public PathingBehavior(Baritone baritone) {
        super(baritone);
    }

    public PlacedBlocks getPlacedBlocks() {
        return placedBlocks;
    }

    @Override
    public void onSendPacket(PacketEvent event) {
        if (event.getState() == EventState.PRE && event.getPacket() instanceof ServerboundPlayerActionPacket && ((ServerboundPlayerActionPacket) event.getPacket()).getSequence() > 0) { // not when it drops something
            placedBlocks.onAsking(((ServerboundPlayerActionPacket) event.getPacket()).getSequence());
        }
        if (event.getState() == EventState.PRE && event.getPacket() instanceof ServerboundUseItemOnPacket) {
            placedBlocks.onAsking(((ServerboundUseItemOnPacket) event.getPacket()).getSequence());
            BetterBlockPos placed = placedBlocks.onClick(((ServerboundUseItemOnPacket) event.getPacket()).getSequence());
            if (placed != null && isPathing()) { // or it's the player who clicks, during a pause
                baritone.getBuilderProcess().onFooting(placed);
            }
        }
    }

    @Override
    public void onReceivePacket(PacketEvent event) {
        if (event.getState() == EventState.PRE && event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            setbacks++; // only the network thread writes this
        }
        // after the game has queued it for its own thread. so when it's our turn, the refused blocks are gone
        if (event.getState() == EventState.POST && event.getPacket() instanceof ClientboundBlockChangedAckPacket) {
            int sequence = ((ClientboundBlockChangedAckPacket) event.getPacket()).sequence();
            ctx.minecraft().execute(() -> placedBlocks.onAnswer(sequence));
        }
    }

    private void queuePathEvent(PathEvent event) {
        toDispatch.add(event);
    }

    private void dispatchEvents() {
        ArrayList<PathEvent> curr = new ArrayList<>();
        toDispatch.drainTo(curr);
        for (PathEvent event : curr) {
            baritone.getGameEventHandler().onPathEvent(event);
        }
    }

    @Override
    public void onTick(TickEvent event) {
        dispatchEvents();
        updateCalcFailed();
        if (event.getType() == TickEvent.Type.OUT) {
            ticksLeftInLava = 0;
            dodging = Collections.emptyList();
            alarms.clear();
            falseAlarms.clear();
            secretInternalSegmentCancel();
            baritone.getPathingControlManager().cancelEverything();
            return;
        }
        if (failedInTick && baritone.getElytraProcess().isActive() && !ctx.player().onGround()) {
            calcFailedLastTick = false; // it looked for a place to jump off, but someone has jumped by hand
        }

        if (calcFailedLastTick && ticksLeftInLava == 0 && (isSwimmingInLava() || isInAStream())) {
            startToSwimOutOfLava();
        }

        baritone.getBuilderProcess().forgetLostFooting();
        expectedSegmentStart = FirstSteps.beside(ctx, pathStart());
        baritone.getPathingControlManager().preTick();
        if (holdingOn) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, false); // if the path wants that it says so again
        }
        if (!dodgeLava() && (pauseRequestedLastTick || !floatBack())) {
            tickPath();
        }
        holdOn();
        keepElytraShut();
        ticksElapsedSoFar++;
        dispatchEvents();
        failedInTick = failedGoal != null;
    }

    /**
     * Space going down in mid-air opens an elytra, and it stays open until the server says otherwise. A movement can start
     * before the last one has landed, and wants a jump off the ground. It gets that when it's there
     */
    private void keepElytraShut() {
        if (current == null || !baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP)) {
            return;
        }
        LocalPlayer player = ctx.player();
        if (player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable()
                || player.getItemBySlot(EquipmentSlot.CHEST).getItem() != Items.ELYTRA) {
            return;
        }
        // held since the ground is fine. any other input is replaced by ours in this tick, with nothing held yet
        if (!(player.input instanceof PlayerMovementInput) || !player.input.keyPresses.jump()) {
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, false);
        }
    }

    private void updateCalcFailed() {
        Goal failed;
        IBaritoneProcess askedBy;
        synchronized (pathPlanLock) {
            failed = failedGoal;
            askedBy = failedFor;
            failedGoal = null;
            failedFor = null;
            calcFailedAtAStep = failedAtAStep;
            failedAtAStep = false;
            calcGotNowhere = gotNowhere;
            gotNowhere = false;
        }
        // that there's no way to one goal says nothing about another one that was given since, or about elytra flight,
        // which has no goal here. nor does it concern a process that has taken over since
        CustomGoalProcess custom = baritone.getCustomGoalProcess();
        calcFailedLastTick = failed != null && goal != null && askedBy != null
                && askedBy == baritone.getPathingControlManager().mostRecentInControl().orElse(null)
                && (askedBy.isTemporary() || !custom.isActive() || failed.equals(custom.getGoal()));
    }

    /**
     * When lava or fire touches us, or lava is about to, a few steps to a safe place come before anything else, also in a pause
     *
     * @return true if this tick is handled
     */
    private boolean dodgeLava() {
        ticks++;
        LocalPlayer player = ctx.player();
        if (ticksDodging < 0) {
            ticksDodging++;
        }
        // it can also stay where it is, and flow off to another side. then we may come back
        alarms.entrySet().removeIf(alarm -> {
            if (alarm.getValue() <= ticks && !LavaDodge.isLava(ctx.world(), alarm.getKey())) {
                falseAlarms.put(alarm.getKey(), ticks + 1200);
            }
            return alarm.getValue() <= ticks;
        });
        falseAlarms.values().removeIf(until -> until <= ticks);
        boolean flows = ticks - lavaFlowedAt < 45; // the slowest takes 30 for a block
        if (dodging.isEmpty() && !flows && !LavaDodge.isClose(ctx)) {
            ticksBurning = 0;
            holdingSince = 0;
            return false;
        }
        if (!baritone.getPathingControlManager().mostRecentInControl().isPresent() || ticksLeftInLava > 0 || player.isDeadOrDying()
                || player.getAbilities().invulnerable || player.getAbilities().flying || player.isPassenger() || player.isFallFlying()
                || player.hasEffect(MobEffects.FIRE_RESISTANCE) || ((ElytraProcess) baritone.getElytraProcess()).isTakingOff()
                || isLeftToThePlayer() || !dodging.isEmpty() && !isOnTheWay()) {
            holdingSince = 0;
            return stopDodging();
        }
        BetterBlockPos feet = ctx.playerFeet();
        boolean burns = LavaDodge.burns(ctx);
        ticksBurning = burns ? ticksBurning + 1 : 0;
        if (dodging.isEmpty()) {
            boolean stands = current == null || pausedThisTick;
            // while we wait for it to settle there can be a path already, which we don't walk yet
            BetterBlockPos where = !burns && (stands || holdingSince != 0) && player.onGround() ? LavaDodge.whereItComes(ctx) : null;
            if (where == null && flows && !burns && player.onGround() && ticks % 4 == 0) {
                Long2IntOpenHashMap arrival = LavaDodge.spread(ctx.world(), feet);
                if (!stands && safeToCancel && ticks > noHoldingUntil && isCutOff(arrival)) {
                    // the search didn't know of it, and wouldn't for as long as it flows
                    logDebug("Lava gets to the path before us, waiting for where it flows to");
                    secretInternalSegmentCancel();
                    safeToCancel = true;
                    holdingSince = holdingSince == 0 ? ticks : holdingSince; // a new path that is cut off too is no new wait
                    stands = true;
                }
                if (stands || holdingSince != 0) {
                    where = LavaDodge.whereItGetsTo(ctx, arrival, ctx.world().dimensionType().ultraWarm() ? 25 : 45);
                }
            }
            boolean comes = where != null && !falseAlarms.containsKey(where);
            // on a path that leads out of it we're better off
            if (ticksDodging < 0 || !comes && !(burns && (stands || holdingSince != 0 || ticksBurning > 10))) {
                return holdsOn(flows);
            }
            List<BetterBlockPos> way = LavaDodge.findWay(ctx, feet);
            if (comes) {
                alarms.putIfAbsent(where, ticks + 70);
            }
            if (way.isEmpty()) {
                ticksDodging = burns ? -5 : -20;
                if (burns && goal != null && isSwimmingInLava()) {
                    startToSwimOutOfLava();
                }
                return holdsOn(flows && !burns);
            }
            logDebug((burns ? "Out of the fire first, to " : "Lava is coming, off to ") + way.get(way.size() - 1));
            if (current != null || inProgress != null) {
                secretInternalSegmentCancel();
                safeToCancel = true;
            }
            dodging = way;
            dodgingTo = 0;
            ticksDodging = 40 + 30 * way.size();
        }
        BetterBlockPos last = dodging.get(dodging.size() - 1);
        for (int i = 0; i < dodging.size(); i++) {
            if (dodging.get(i).x == feet.x && dodging.get(i).z == feet.z) { // in a jump we're above it
                dodgingTo = Math.min(i + 1, dodging.size() - 1);
            }
        }
        BetterBlockPos next = dodging.get(dodgingTo);
        Vec3 middle = VecUtils.getBlockPosCenter(next);
        double x = middle.x - player.getX();
        double z = middle.z - player.getZ();
        double distance = Math.sqrt(x * x + z * z);
        if (--ticksDodging <= 0 || !LavaDodge.isDry(ctx, last) || feet.equals(last) && player.onGround() && !burns && distance < 0.18) {
            boolean late = ticksDodging <= 0;
            stopDodging();
            ticksDodging = late ? -20 : 0;
            return true;
        }
        pausedThisTick = false;
        unpausedLastTick = true;
        baritone.getInputOverrideHandler().clearAllKeys();
        Rotation there = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), new Vec3(middle.x, ctx.playerHead().y, middle.z), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(there.withPitch(ctx.playerRotations().getPitch()), false);
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, distance > 0.1);
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, next.y > feet.y || player.isInLava());
        baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, next.equals(last) && feet.equals(last) && !burns); // not over the edge behind it
        return true;
    }

    /**
     * Nobody is on the way anywhere, and whoever walks by hand sees the lava. #goal only marks a place, all the rest is theirs
     */
    private boolean isLeftToThePlayer() {
        if (current != null && !pausedThisTick) {
            return false;
        }
        if (ctx.minecraft().options != null && isWalkingByHand()) {
            return true;
        }
        return baritone.getPathingControlManager().mostRecentInControl().orElse(null) == baritone.getCustomGoalProcess()
                && baritone.getPathingControlManager().mostRecentCommand().filter(command -> command.commandType == PathingCommandType.CANCEL_AND_SET_GOAL).isPresent();
    }

    /**
     * A lag back, a push or a teleport takes us somewhere else, and straight on from there can be over an edge
     */
    private boolean isOnTheWay() {
        BetterBlockPos feet = ctx.playerFeet();
        for (int i = Math.max(0, dodgingTo - 1); i <= dodgingTo; i++) {
            BetterBlockPos pos = dodging.get(i);
            if (Math.abs(pos.x - feet.x) <= 1 && Math.abs(pos.z - feet.z) <= 1 && Math.abs(pos.y - feet.y) <= 2) {
                return true;
            }
        }
        return false;
    }

    private boolean isCutOff(Long2IntOpenHashMap arrival) {
        IPath path = current.getPath();
        int from = Math.max(0, Math.min(current.getPosition(), path.length() - 1));
        double[] times = new double[Math.min(path.length() - from, 16)];
        for (int i = 1; i < times.length; i++) {
            times[i] = times[i - 1] + path.movements().get(from + i - 1).getCost();
        }
        return LavaDodge.cutsOff(arrival, path.positions().subList(from, path.length()), times);
    }

    /**
     * After lava has cut us off, we stay where we are until it's settled, or we'd set out for the same place again
     */
    private boolean holdsOn(boolean flows) {
        if (holdingSince == 0) {
            return false;
        }
        if (!flows || ticks - holdingSince > 200) {
            if (flows) {
                noHoldingUntil = ticks + 600;
            }
            holdingSince = 0;
            return false;
        }
        baritone.getInputOverrideHandler().clearAllKeys();
        return true;
    }

    @Override
    public void onBlockChange(BlockChangeEvent event) {
        if (ctx.player() == null) {
            return;
        }
        BetterBlockPos feet = ctx.playerFeet();
        for (Pair<BlockPos, BlockState> change : event.getBlocks()) {
            BlockPos pos = change.first();
            // a block beside it that we've dug out lets it out, and it takes a second or two until the first of it moves
            if (Math.abs(pos.getX() - feet.x) <= 10 && Math.abs(pos.getZ() - feet.z) <= 10 && Math.abs(pos.getY() - feet.y) <= 10
                    && (change.second().getFluidState().getType() instanceof LavaFluid || LavaDodge.letsOut(ctx.world(), pos, change.second()))) {
                lavaFlowedAt = ticks;
            }
        }
    }

    /** Whether we walk out of the way of lava or fire. Nobody else should press a key then */
    public boolean isDodgingLava() {
        return !dodging.isEmpty();
    }

    private boolean stopDodging() {
        if (!dodging.isEmpty()) {
            dodging = Collections.emptyList();
            ticksDodging = 0;
            baritone.getInputOverrideHandler().clearAllKeys();
        }
        return false;
    }

    private boolean isWalkingByHand() {
        Options options = ctx.minecraft().options;
        return Stream.of(options.keyUp, options.keyDown, options.keyLeft, options.keyRight, options.keyJump).anyMatch(KeyMapping::isDown);
    }

    private boolean isSwimmingInLava() {
        if (ctx.player().getAbilities().flying) {
            return false; // in creative the same key only takes us up into the sky
        }
        BetterBlockPos feet = ctx.playerFeet();
        return MovementHelper.isLava(ctx.world().getBlockState(feet))
                || !ctx.player().onGround() && MovementHelper.isLava(ctx.world().getBlockState(feet.below())); // bobbing up and down
    }

    private boolean isInAStream() {
        return !ctx.player().getAbilities().flying && LavaSwim.isStream(ctx, ctx.playerFeet());
    }

    /**
     * There's no path from in there, but that's not the end of it
     */
    private void startToSwimOutOfLava() {
        outOfLava = LavaSwim.findShore(ctx);
        if (!outOfLava.isEmpty()) {
            logDebug("No path from in here, swimming out of the " + (isSwimmingInLava() ? "lava" : "water") + " first");
            ticksLeftInLava = 200 + 40 * outOfLava.size(); // it takes about 25 for a block
            calcFailedLastTick = false;
        }
    }

    private void swimOutOfLava() {
        if (ticksLeftInLava == 0) {
            return;
        }
        boolean out = !isSwimmingInLava() && !isInAStream() && (ctx.player().onGround() || ctx.player().getAbilities().flying
                || MovementHelper.isWater(ctx.world().getBlockState(ctx.playerFeet()))); // still water will do, a path goes on from there
        if (ticksLeftInLava < 0) {
            ticksLeftInLava = out ? 0 : -1;
            return;
        }
        if (goal == null || out || --ticksLeftInLava == 0) {
            if (goal != null && !out) {
                failedGoal = goal;
                failedFor = goalFrom;
                ticksLeftInLava = -1; // not again until we've been out
            } else {
                ticksLeftInLava = 0;
            }
            baritone.getInputOverrideHandler().clearAllKeys();
            return;
        }
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        BetterBlockPos feet = ctx.playerFeet();
        BetterBlockPos shore = outOfLava.get(outOfLava.size() - 1);
        if (feet.x == shore.x && feet.z == shore.z && ticksLeftInLava % 5 == 0 && isInAStream()) {
            List<BetterBlockPos> way = LavaSwim.findShore(ctx); // it was dry when we set out, and the water has run on since
            if (!way.isEmpty()) {
                outOfLava = way;
            }
        }
        BetterBlockPos surface = outOfLava.get(0);
        Vec3 ahead = LavaSwim.next(outOfLava, ctx.player().position());
        if (feet.y < surface.y && (isSwimmingInLava() || feet.x == surface.x && feet.z == surface.z && !LavaSwim.canWade(ctx, feet, ahead))) {
            return; // there can be anything around us down here
        }
        baritone.getLookBehavior().updateTarget(RotationUtils.calcRotationFromVec3d(ctx.playerHead(), ahead.add(0, ctx.playerHead().y, 0), ctx.playerRotations()), false);
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
    }

    @Override
    public void onPlayerSprintState(SprintStateEvent event) {
        if (isPathing()) {
            event.setState(current.isSprinting());
        }
    }

    /**
     * When we levitate, usually because of a shulker's bullet, the movements would walk on through the air, and we'd come
     * down wherever that is. So let go of the path, and stay above the place we were lifted from until we're down again
     *
     * @return true if this tick is handled
     */
    private boolean floatBack() {
        LocalPlayer player = ctx.player();
        // #goal only marks a place. whoever walks there by hand needs the keys, all the more with a shulker around
        boolean onlyMarked = baritone.getPathingControlManager().mostRecentCommand().filter(command -> command.commandType == PathingCommandType.CANCEL_AND_SET_GOAL).isPresent();
        if (goal == null || onlyMarked || player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable()
                || player.isFallFlying() || baritone.getElytraProcess().isActive()) {
            if (floating) {
                floating = false;
                baritone.getInputOverrideHandler().clearAllKeys();
            }
            if (player.onGround() && MovementHelper.canWalkOn(ctx, expectedSegmentStart.below())) {
                lastGround = VecUtils.getBlockPosCenter(expectedSegmentStart);
            }
            return false;
        }
        floating |= lastGround != null && player.hasEffect(MobEffects.LEVITATION) && !player.getAbilities().flying;
        if (!floating) {
            return false;
        }
        if (current != null || inProgress != null) {
            secretInternalSegmentCancel();
            safeToCancel = true;
        }
        pausedThisTick = false;
        unpausedLastTick = true;
        baritone.getInputOverrideHandler().clearAllKeys();
        // where we get to if we let go now. each tick in the air takes a bit less than a tenth of the speed
        Vec3 end = player.position().add(player.getDeltaMovement().multiply(10, 0, 10));
        if (Math.abs(end.x - lastGround.x) > 0.15 || Math.abs(end.z - lastGround.z) > 0.15) {
            Rotation back = RotationUtils.calcRotationFromVec3d(end, lastGround, ctx.playerRotations());
            baritone.getLookBehavior().updateTarget(back.withPitch(ctx.playerRotations().getPitch()), false);
            baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        }
        return true;
    }

    private void tickPath() {
        pausedThisTick = false;
        synchronized (pathPlanLock) { // in a pause as well: elytra flight stands still while it looks for a place to jump off
            ticksUntilNextTry--;
            ticksUntilNextLookAhead--;
            if (ticksWithoutChunks > 0) {
                ticksWithoutChunks++;
            }
        }
        // elytra flight pauses in every tick until it has a path, and only hears that there's none once we're out of the lava
        boolean swimsInThePause = current == null && ticksLeftInLava > 0
                && baritone.getPathingControlManager().mostRecentCommand().filter(command -> command.commandType == PathingCommandType.SET_GOAL_AND_PAUSE).isPresent();
        if (pauseRequestedLastTick && safeToCancel && !swimsInThePause) {
            pauseRequestedLastTick = false;
            if (unpausedLastTick) {
                baritone.getInputOverrideHandler().clearAllKeys();
                baritone.getInputOverrideHandler().getBlockBreakHelper().stopBreakingBlock();
            }
            unpausedLastTick = false;
            pausedThisTick = true;
            return;
        }
        unpausedLastTick = true;
        if (cancelRequested) {
            cancelRequested = false;
            baritone.getInputOverrideHandler().clearAllKeys();
        }
        synchronized (pathPlanLock) {
            synchronized (pathCalcLock) {
                if (inProgress != null) {
                    // we are calculating
                    // are we calculating the right thing though? 🤔
                    BetterBlockPos calcFrom = inProgress.getStart();
                    Optional<IPath> currentBest = inProgress.bestPathSoFar();
                    if ((current == null || !current.getPath().getDest().equals(calcFrom)) // if current ends in inProgress's start, then we're ok
                            && !calcFrom.equals(ctx.playerFeet()) && !calcFrom.equals(expectedSegmentStart) // if current starts in our playerFeet or pathStart, then we're ok
                            && (!currentBest.isPresent() || (!currentBest.get().positions().contains(ctx.playerFeet()) && !currentBest.get().positions().contains(expectedSegmentStart))) // if
                    ) {
                        // when it was *just* started, currentBest will be empty so we need to also check calcFrom since that's always present
                        inProgress.cancel(); // cancellation doesn't dispatch any events
                    }
                }
            }
            if (current == null) {
                swimOutOfLava();
                stopBeforeTheEdge(hadPath);
                hadPath = false;
                return;
            }
            hadPath = true;
            ticksSliding = 0;
            safeToCancel = current.onTick();
            if (current.failed() || current.finished()) {
                if (current.wasPutBackForGood() && noWayOnFromHere()) {
                    logDirect("I get put back here again and again, so there's no way on");
                    // the process knows what to do when there's no way
                    failedGoal = goal;
                    failedFor = goalFrom;
                    current = null;
                    next = null;
                    return;
                }
                if (current.gaveUpOn() != null && !ctx.player().isDeadOrDying() && triedOftenEnough(current.gaveUpOn())) {
                    logDirect("I get stuck at the same step again and again, so there's no way on");
                    failedGoal = goal;
                    failedFor = goalFrom;
                    failedAtAStep = true;
                    current = null;
                    next = null;
                    return;
                }
                current = null;
                if (goal == null || goal.isInGoal(ctx.playerFeet())) {
                    logDebug("All done. At " + goal);
                    triesAtStep.clear();
                    queuePathEvent(PathEvent.AT_GOAL);
                    next = null;
                    if (goal != null && Baritone.settings().disconnectOnArrival.value && !goesOnAfterwards() && !isInTheAir()) { // without a goal we were told to stop, and didn't arrive
                        if (ctx.world() instanceof ClientLevel clientLevel) {
                            clientLevel.disconnect(Component.literal("[Baritone] Arrived at goal!"));
                        }
                    }
                    return;
                }
                if (next != null && !next.getPath().positions().contains(ctx.playerFeet()) && !next.getPath().positions().contains(expectedSegmentStart)) { // can contain either one
                    // if the current path failed, we may not actually be on the next one, so make sure
                    logDebug("Discarding next path as it does not contain current position");
                    // for example if we had a nicely planned ahead path that starts where current ends
                    // that's all fine and good
                    // but if we fail in the middle of current
                    // we're nowhere close to our planned ahead path
                    // so need to discard it sadly.
                    queuePathEvent(PathEvent.DISCARD_NEXT);
                    next = null;
                }
                if (next != null) {
                    logDebug("Continuing on to planned next path");
                    queuePathEvent(PathEvent.CONTINUING_ONTO_PLANNED_NEXT);
                    current = next;
                    next = null;
                    current.onTick(); // don't waste a tick doing nothing, get started right away
                    return;
                }
                // at this point, current just ended, but we aren't in the goal and have no plan for the future
                synchronized (pathCalcLock) {
                    if (inProgress != null) {
                        queuePathEvent(PathEvent.PATH_FINISHED_NEXT_STILL_CALCULATING);
                        return;
                    }
                    if (isInTheAir()) {
                        return; // until we've landed, then the process asks for a path
                    }
                    // we aren't calculating
                    queuePathEvent(PathEvent.CALC_STARTED);
                    findPathInNewThread(expectedSegmentStart, true, context);
                }
                return;
            }
            // at this point, we know current is in progress
            if (safeToCancel && next != null && next.snipsnapifpossible()) {
                // a movement just ended; jump directly onto the next path
                logDebug("Splicing into planned next path early...");
                queuePathEvent(PathEvent.SPLICING_ONTO_NEXT_EARLY);
                current = next;
                next = null;
                current.onTick();
                return;
            }
            if (Baritone.settings().splicePath.value) {
                current = current.trySplice(next);
            }
            if (next != null && current.getPath().getDest().equals(next.getPath().getDest())) {
                next = null;
            }
            synchronized (pathCalcLock) {
                if (inProgress != null) {
                    // if we aren't calculating right now
                    return;
                }
                if (next != null) {
                    // and we have no plan for what to do next
                    return;
                }
                if (goal == null || goal.isInGoal(current.getPath().getDest())) {
                    // and this path doesn't get us all the way there
                    return;
                }
                if (foundNoWayAhead(goal, current.getPath().getDest())) {
                    return;
                }
                if (ticksRemainingInSegment(false).get() < Baritone.settings().planningTickLookahead.value) {
                    // and this path has 7.5 seconds or less left
                    // don't include the current movement so a very long last movement (e.g. descend) doesn't trip it up
                    // if we actually included current, it wouldn't start planning ahead until the last movement was done, if the last movement took more than 7.5 seconds on its own
                    logDebug("Path almost over. Planning ahead...");
                    queuePathEvent(PathEvent.NEXT_SEGMENT_CALC_STARTED);
                    findPathInNewThread(current.getPath().getDest(), false, context);
                }
            }
        }
    }

    /**
     * The same search, a tick later, finds nothing either. One that stood on a roof searched like that ten times a second
     */
    boolean foundNoWayAhead(Goal goal, BetterBlockPos from) {
        return ticksUntilNextLookAhead > 0 && goal.equals(noWayAheadTo) && from.equals(noWayAheadFrom);
    }

    /**
     * Whether where we were going was only the next ore, block or crop, a place to jump off, or a step of what a swarm
     * does together. Nobody arrives there
     */
    private boolean goesOnAfterwards() {
        return goalFrom != null && (goalFrom == baritone.getMineProcess() || goalFrom == baritone.getBuilderProcess()
                || goalFrom == baritone.getFarmProcess() || goalFrom == baritone.getExploreProcess() || goalFrom == baritone.getElytraProcess()
                || goalFrom == baritone.getSwarmWalkProcess() || goalFrom == baritone.getSwarmChestProcess() || goalFrom == baritone.getSwarmFishProcess()
                || goalFrom == baritone.getSwarmBenchProcess() || goalFrom == baritone.getSwarmUseProcess() || goalFrom == baritone.getSwarmHitProcess());
    }

    /**
     * A search finds the same way again as long as it doesn't see what's in it
     */
    boolean triedOftenEnough(IMovement step) {
        long time = System.currentTimeMillis();
        triesAtStep.values().removeIf(tries -> time - tries[1] > FORGET_TRIES_AFTER_MS);
        long[] tries = triesAtStep.computeIfAbsent(new Pair<>(step.getSrc(), step.getDest()), s -> new long[2]);
        tries[1] = time;
        if (++tries[0] < MAX_TRIES_AT_A_STEP) {
            return false;
        }
        triesAtStep.clear();
        return true;
    }

    /**
     * Whatever was in the way is gone, so what we tried until then no longer counts
     */
    public void gotThrough(IMovement step) {
        triesAtStep.remove(new Pair<>(step.getSrc(), step.getDest()));
    }

    /**
     * On ice we slide on for two or three blocks after we've arrived. Sneaking doesn't stop that, but it keeps us from
     * going over an edge. The same when a movement that leans out over one is cancelled there
     *
     * @param ended Whether a path has just ended. At any other time it's the player who walks there
     */
    void stopBeforeTheEdge(boolean ended) {
        LocalPlayer player = ctx.player();
        Vec3 speed = player.getDeltaMovement();
        // the game itself takes anything slower for standing. since 1.21.5 it goes by both directions together
        boolean slides = player.onGround() && speed.horizontalDistance() >= 0.003D && ticksSliding < 100
                && !player.getAbilities().flying && !player.isPassenger() && !baritone.getElytraProcess().isActive(); // that one wants to jump off
        if (slides && (ticksSliding > 0 || ended && (hangsOverAnEdge() || slidesOverAnEdge(speed)))) {
            ticksSliding++;
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        } else if (ticksSliding > 0) {
            ticksSliding = 0;
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, false);
        }
    }

    private boolean hangsOverAnEdge() {
        BetterBlockPos below = ctx.playerFeet().below();
        return !MovementHelper.canWalkOn(ctx, below) && PlacedBlocks.hurtsToFallPast(ctx, below);
    }

    /**
     * We can stand on some creatures, high up on a happy ghast for example, but a search doesn't know of them. It leads over
     * blocks that nothing is there to place against. Sneaking we can try that, and find another way or give up, without
     * walking off. Only where the path leads down onto a floor, or jumps to one, we have to let go
     */
    void holdOn() {
        LocalPlayer player = ctx.player();
        if (current == null || pausedThisTick) {
            holdingOn &= player.onGround() && player.getDeltaMovement().horizontalDistance() >= 0.003D; // until we stand
        } else {
            holdingOn = false;
            List<IMovement> steps = current.getPath().movements();
            if (current.getPosition() < steps.size() && player.onGround() && !player.isPassenger() && !player.getAbilities().flying
                    && !player.getAbilities().invulnerable // in creative no fall hurts
                    && !baritone.getElytraProcess().isActive() && !MovementHelper.canWalkOn(ctx, expectedSegmentStart.below())
                    && MovementHelper.canWalkThrough(ctx, ctx.playerFeet().below())) { // no block at all: on powder snow sneaking makes us sink
                IMovement step = steps.get(current.getPosition());
                holdingOn = (step instanceof MovementTraverse || !MovementHelper.canWalkOn(ctx, step.getDest().below())) && isHighUp();
            }
        }
        if (holdingOn) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        }
    }

    private boolean isHighUp() {
        BetterBlockPos below = ctx.playerFeet().below();
        int top = below.y;
        while (below.y >= ctx.world().getMinY() && MovementHelper.canWalkThrough(ctx, below) && !MovementHelper.isWater(ctx, below)) {
            below = below.below();
        }
        // from the back of a happy ghast that has landed we walk off, that costs half a heart
        return !MovementHelper.isWater(ctx, below) && (top - below.y > MAX_FALL_OFF_A_CREATURE || !MovementHelper.canWalkOn(ctx, below));
    }

    private boolean slidesOverAnEdge(Vec3 speed) {
        BetterBlockPos feet = ctx.playerFeet();
        float friction = ctx.world().getBlockState(feet.below()).getBlock().getFriction();
        if (friction <= 0.6F) {
            return false; // like most blocks. there we stop at once
        }
        double left = 1 / (1 - friction * 0.91D); // ticks at this speed until we stand
        for (double way = 0; way <= 1; way += 0.1D) {
            BetterBlockPos floor = new BetterBlockPos(ctx.player().position().x + speed.x * left * way, feet.y - 1, ctx.player().position().z + speed.z * left * way);
            if (!MovementHelper.canWalkThrough(ctx, floor.above())) {
                return false; // that stops us
            }
            if (!MovementHelper.canWalkOn(ctx, floor) && !MovementHelper.canWalkOn(ctx, floor.below())) {
                return true;
            }
        }
        return false;
    }

    private boolean noWayOnFromHere() {
        BetterBlockPos feet = ctx.playerFeet();
        long time = System.currentTimeMillis();
        if (putBackAt == null || putBackAt.distSqr(feet) > 25 || time - putBackMS > 60_000L) {
            putBackAt = feet;
            waysPutBack = 0;
        }
        putBackMS = time;
        if (++waysPutBack < MAX_WAYS_PUT_BACK) {
            return false;
        }
        putBackAt = null;
        return true;
    }

    public int getSetbacks() {
        return setbacks;
    }

    @Override
    public void onPlayerUpdate(PlayerUpdateEvent event) {
        switch (event.getState()) {
            case PRE:
                if (current != null && !autoJumpOff) {
                    lastAutoJump = ctx.minecraft().options.autoJump().get();
                    ctx.minecraft().options.autoJump().set(false);
                    autoJumpOff = true;
                }
                break;
            case POST:
                // not only with a path. a search can finish between the two, and nothing was saved then
                if (autoJumpOff) {
                    ctx.minecraft().options.autoJump().set(lastAutoJump);
                    autoJumpOff = false;
                }
                break;
            default:
                break;
        }
    }

    public void secretInternalSetGoal(Goal goal) {
        this.goal = goal;
        IBaritoneProcess from = baritone.getPathingControlManager().mostRecentInControl().orElse(null);
        if (from != this.goalFrom) {
            synchronized (pathPlanLock) {
                ticksWithoutChunks = 0;
                ticksUntilNextTry = 0;
            }
        }
        this.goalFrom = from;
    }

    public boolean secretInternalSetGoalAndPath(PathingCommand command) {
        secretInternalSetGoal(command.goal);
        if (command instanceof PathingCommandContext) {
            context = ((PathingCommandContext) command).desiredCalcContext;
        } else {
            context = new CalculationContext(baritone, true);
        }
        if (goal == null) {
            return false;
        }
        if (goal.isInGoal(ctx.playerFeet())) {
            return false;
        }
        synchronized (pathPlanLock) {
            if (current != null) {
                return false;
            }
            if (ticksLeftInLava > 0 || !dodging.isEmpty()) {
                return false; // out of the lava first
            }
            if (failedGoal != null) {
                return false; // the process has to hear of that first, or we'd search for the same path again
            }
            if (ticksUntilNextTry > 0) {
                return false;
            }
            synchronized (pathCalcLock) {
                if (inProgress != null) {
                    return false;
                }
                if (isInTheAir() || landsFirst()) {
                    return false;
                }
                queuePathEvent(PathEvent.CALC_STARTED);
                findPathInNewThread(expectedSegmentStart, true, context);
                return true;
            }
        }
    }

    /**
     * In creative, hovering higher up than we would let ourselves fall, there's no way to go anywhere, unless there is a
     * roof right beside us. The first movement of a path ends the flight in any case, so do that now, and look for the path
     * from where we land
     */
    private boolean landsFirst() {
        LocalPlayer player = ctx.player();
        if (player.onGround() || player.isInWater() || baritone.getElytraProcess().isActive()) { // that one can start in the air
            ticksLanding = 0;
            return false;
        }
        if (ticksLanding > 0 && !player.getAbilities().flying) {
            ticksLanding++;
            // or held up by something, like a cobweb
            if (ticksLanding < 20 || player.getDeltaMovement().y < -0.1) {
                return true;
            }
        }
        ticksLanding = 0;
        if (!hasToLand() || !player.getAbilities().flying || !ctx.playerController().getGameType().isCreative()) {
            return false;
        }
        logDebug("There's no way to walk from up here. Landing first...");
        player.getAbilities().flying = false;
        ticksLanding = 1;
        return true;
    }

    /**
     * Not over the void, lava or a chunk that isn't there. And not over water, there is a path down into that
     */
    private boolean hasToLand() {
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        BetterBlockPos feet = ctx.playerFeet();
        if (!bsi.worldContainsLoadedChunk(feet.x, feet.z)) {
            return false;
        }
        for (int y = feet.y - 1; y >= bsi.minY; y--) {
            if (MovementHelper.isLiquid(bsi.get0(feet.x, y, feet.z))) {
                return false;
            }
            if (MovementHelper.canWalkOn(bsi, feet.x, y, feet.z)) {
                return feet.y - 1 - y > Baritone.settings().maxFallHeightNoWater.value && !stepsDownBeside(bsi, feet, new BetterBlockPos(feet.x, y + 1, feet.z));
            }
        }
        return false;
    }

    /**
     * Whether we only have to step down onto a roof or a ledge beside us, and the goal is rather up there than on the ground.
     * From down there the way up may well go right through the building. A floor level with our feet is no good, by the time
     * we're over the edge we've dropped too far for it
     */
    private boolean stepsDownBeside(BlockStateInterface bsi, BetterBlockPos feet, BetterBlockPos ground) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos beside = feet.relative(side);
            if (!bsi.worldContainsLoadedChunk(beside.x, beside.z) || !MovementHelper.canWalkThrough(bsi, beside.x, beside.y + 1, beside.z)) {
                continue;
            }
            for (int fall = 0; fall <= Baritone.settings().maxFallHeightNoWater.value && MovementHelper.canWalkThrough(bsi, beside.x, beside.y - fall, beside.z); fall++) {
                if (MovementHelper.canWalkOn(bsi, beside.x, beside.y - fall - 1, beside.z)) {
                    if (fall > 0 && goal.heuristic(feet.x, feet.y - fall, feet.z) < goal.heuristic(ground.x, ground.y, ground.z)) {
                        return true;
                    }
                    break;
                }
            }
        }
        return false;
    }

    @Override
    public Goal getGoal() {
        return goal;
    }

    @Override
    public boolean isPathing() {
        return hasPath() && !pausedThisTick;
    }

    @Override
    public PathExecutor getCurrent() {
        return current;
    }

    @Override
    public PathExecutor getNext() {
        return next;
    }

    @Override
    public Optional<AbstractNodeCostSearch> getInProgress() {
        return Optional.ofNullable(inProgress);
    }

    public boolean isSafeToCancel() {
        if (current == null) {
            return !baritone.getElytraProcess().isActive() || baritone.getElytraProcess().isSafeToCancel();
        }
        return safeToCancel;
    }

    public void requestPause() {
        pauseRequestedLastTick = true;
    }

    public boolean cancelSegmentIfSafe() {
        if (isSafeToCancel()) {
            secretInternalSegmentCancel();
            return true;
        }
        return false;
    }

    @Override
    public boolean cancelEverything() {
        boolean doIt = isSafeToCancel();
        if (doIt) {
            secretInternalSegmentCancel();
        }
        baritone.getPathingControlManager().cancelEverything(); // regardless of if we can stop the current segment, we can still stop the processes
        return doIt;
    }

    public boolean calcFailedLastTick() { // NOT exposed on public api
        return calcFailedLastTick;
    }

    /**
     * Whether that wasn't a search, but the same step over and over
     */
    public boolean calcFailedAtAStep() {
        return calcFailedLastTick && calcFailedAtAStep;
    }

    /**
     * Whether it didn't find a single step from there
     */
    public boolean calcGotNowhere() {
        return calcFailedLastTick && calcGotNowhere;
    }

    public void softCancelIfSafe() {
        synchronized (pathPlanLock) {
            getInProgress().ifPresent(AbstractNodeCostSearch::cancel); // only cancel ours
            if (!isSafeToCancel()) {
                return;
            }
            current = null;
            next = null;
        }
        cancelRequested = true;
        // do everything BUT clear keys
    }

    // just cancel the current path
    public void secretInternalSegmentCancel() {
        queuePathEvent(PathEvent.CANCELED);
        synchronized (pathPlanLock) {
            getInProgress().ifPresent(AbstractNodeCostSearch::cancel);
            if (current != null) {
                current = null;
                next = null;
                baritone.getInputOverrideHandler().clearAllKeys();
                baritone.getInputOverrideHandler().getBlockBreakHelper().stopBreakingBlock();
            }
        }
    }

    @Override
    public void forceCancel() { // exposed on public api because :sob:
        cancelEverything();
        secretInternalSegmentCancel();
        synchronized (pathCalcLock) {
            inProgress = null;
        }
    }

    public CalculationContext secretInternalGetCalculationContext() {
        return context;
    }

    public Optional<Double> estimatedTicksToGoal() {
        BetterBlockPos currentPos = ctx.playerFeet();
        if (goal == null || currentPos == null || startPosition == null) {
            return Optional.empty();
        }
        if (goal.isInGoal(ctx.playerFeet())) {
            resetEstimatedTicksToGoal();
            return Optional.of(0.0);
        }
        if (ticksElapsedSoFar == 0) {
            return Optional.empty();
        }
        double current = goal.heuristic(currentPos.x, currentPos.y, currentPos.z);
        double start = goal.heuristic(startPosition.x, startPosition.y, startPosition.z);
        if (current == start) {// can't check above because current and start can be equal even if currentPos and startPosition are not
            return Optional.empty();
        }
        double eta = Math.abs(current - goal.heuristic()) * ticksElapsedSoFar / Math.abs(start - current);
        return Optional.of(eta);
    }

    private void resetEstimatedTicksToGoal() {
        resetEstimatedTicksToGoal(expectedSegmentStart);
    }

    private void resetEstimatedTicksToGoal(BlockPos start) {
        resetEstimatedTicksToGoal(new BetterBlockPos(start));
    }

    private void resetEstimatedTicksToGoal(BetterBlockPos start) {
        ticksElapsedSoFar = 0;
        startPosition = start;
    }

    /**
     * See issue #209
     *
     * @return The starting {@link BlockPos} for a new path
     */
    public BetterBlockPos pathStart() { // TODO move to a helper or util class
        BetterBlockPos feet = ctx.playerFeet();
        if (!MovementHelper.canWalkOn(ctx, feet.below()) || placedBlocks.isUncertain(feet.below())) {
            if (ctx.player().onGround()) {
                double playerX = ctx.player().position().x;
                double playerZ = ctx.player().position().z;
                ArrayList<BetterBlockPos> closest = new ArrayList<>();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        closest.add(new BetterBlockPos(feet.x + dx, feet.y, feet.z + dz));
                    }
                }
                closest.sort(Comparator.comparingDouble(pos -> ((pos.x + 0.5D) - playerX) * ((pos.x + 0.5D) - playerX) + ((pos.z + 0.5D) - playerZ) * ((pos.z + 0.5D) - playerZ)));
                for (int i = 0; i < 4; i++) {
                    BetterBlockPos possibleSupport = closest.get(i);
                    double xDist = Math.abs((possibleSupport.x + 0.5D) - playerX);
                    double zDist = Math.abs((possibleSupport.z + 0.5D) - playerZ);
                    if (xDist > 0.8 && zDist > 0.8) {
                        // can't possibly be sneaking off of this one, we're too far away
                        continue;
                    }
                    if (MovementHelper.canWalkOn(ctx, possibleSupport.below()) && !placedBlocks.isUncertain(possibleSupport.below()) && MovementHelper.canWalkThrough(ctx, possibleSupport) && MovementHelper.canWalkThrough(ctx, possibleSupport.above())) {
                        // this is plausible
                        //logDebug("Faking path start assuming player is standing off the edge of a block");
                        return possibleSupport;
                    }
                }

            } else {
                // !onGround
                // we're in the middle of a jump
                if (MovementHelper.canWalkOn(ctx, feet.below().below())) {
                    //logDebug("Faking path start assuming player is midair and falling");
                    return feet.below();
                }
            }
        }
        return feet;
    }

    /**
     * Whether we're falling, or levitating, with nothing under us. A path can't start there: it would lead across the drop
     * over blocks that nothing is there to place against
     */
    public boolean isInTheAir() {
        if (floating) {
            return true;
        }
        LocalPlayer player = ctx.player();
        return !player.onGround() && !MovementHelper.canWalkOn(ctx, pathStart().below())
                && !player.isInWater() && !player.isInLava() && !player.onClimbable()
                && !player.isPassenger() && !player.getAbilities().flying
                && !baritone.getElytraProcess().isActive(); // that one can take off from here
    }

    /**
     * In a new thread, pathfind to target blockpos
     *
     * @param start
     * @param talkAboutIt
     */
    private void findPathInNewThread(final BlockPos start, final boolean talkAboutIt, CalculationContext context) {
        // this must be called with synchronization on pathCalcLock!
        // actually, we can check this, muahaha
        if (!Thread.holdsLock(pathCalcLock)) {
            throw new IllegalStateException("Must be called with synchronization on pathCalcLock");
            // why do it this way? it's already indented so much that putting the whole thing in a synchronized(pathCalcLock) was just too much lol
        }
        if (inProgress != null) {
            throw new IllegalStateException("Already doing it"); // should have been checked by caller
        }
        if (!context.safeForThreadedUse) {
            throw new IllegalStateException("Improper context thread safety level");
        }
        Goal goal = this.goal;
        if (goal == null) {
            logDebug("no goal"); // TODO should this be an exception too? definitely should be checked by caller
            return;
        }
        IBaritoneProcess askedBy = this.goalFrom;
        long primaryTimeout;
        long failureTimeout;
        if (current == null) {
            primaryTimeout = Baritone.settings().primaryTimeoutMS.value;
            failureTimeout = Baritone.settings().failureTimeoutMS.value;
        } else {
            primaryTimeout = Baritone.settings().planAheadPrimaryTimeoutMS.value;
            failureTimeout = Baritone.settings().planAheadFailureTimeoutMS.value;
        }
        AbstractNodeCostSearch pathfinder = createPathfinder(start, goal, current == null ? null : current.getPath(), context);
        if (!Objects.equals(pathfinder.getGoal(), goal)) { // will return the exact same object if simplification didn't happen
            logDebug("Simplifying " + goal.getClass() + " to GoalXZ due to distance");
        }
        inProgress = pathfinder;
        Runnable search = () -> {
            if (talkAboutIt) {
                logDebug("Starting to search for path from " + start + " to " + goal);
            }

            PathCalculationResult calcResult;
            Error error = null;
            try {
                calcResult = pathfinder.calculate(primaryTimeout, failureTimeout);
            } catch (Error e) { // out of memory, or a method that another mod has changed
                error = e;
                // the process has to give up on it. searched for again right away, it would only run out of memory once more
                calcResult = new PathCalculationResult(PathCalculationResult.Type.FAILURE);
            }
            synchronized (pathPlanLock) {
                Optional<PathExecutor> executor = calcResult.getPath().map(p -> new PathExecutor(PathingBehavior.this, p));
                if (current == null) {
                    if (executor.isPresent()) {
                        if (executor.get().getPath().positions().contains(expectedSegmentStart)) {
                            queuePathEvent(PathEvent.CALC_FINISHED_NOW_EXECUTING);
                            current = executor.get();
                            ticksWithoutChunks = 0;
                            resetEstimatedTicksToGoal(start);
                        } else {
                            logDebug("Warning: discarding orphan path segment with incorrect start");
                        }
                    } else {
                        if (calcResult.getType() != PathCalculationResult.Type.CANCELLATION && calcResult.getType() != PathCalculationResult.Type.EXCEPTION) {
                            if (pathfinder.failedNextToMissingChunk() && ticksWithoutChunks < MAX_TICKS_WITHOUT_CHUNKS) {
                                logDebug("There's a chunk missing next to us. Trying again in a second...");
                                ticksWithoutChunks = Math.max(1, ticksWithoutChunks);
                                ticksUntilNextTry = TICKS_BETWEEN_TRIES;
                            } else {
                                if (pathfinder.failedNextToMissingChunk()) {
                                    logNotification("No path found =(", true); // the search has left that to us
                                }
                                // don't dispatch CALC_FAILED on cancellation
                                queuePathEvent(PathEvent.CALC_FAILED);
                                gotNowhere = pathfinder.gotNowhere();
                                failedGoal = goal;
                                failedFor = askedBy;
                            }
                        }
                    }
                } else {
                    if (next == null) {
                        if (executor.isPresent()) {
                            if (executor.get().getPath().getSrc().equals(current.getPath().getDest())) {
                                queuePathEvent(PathEvent.NEXT_SEGMENT_CALC_FINISHED);
                                next = executor.get();
                            } else {
                                logDebug("Warning: discarding orphan next segment with incorrect start");
                            }
                        } else {
                            queuePathEvent(PathEvent.NEXT_CALC_FAILED);
                            noWayAheadTo = goal;
                            noWayAheadFrom = current.getPath().getDest();
                            ticksUntilNextLookAhead = TICKS_BETWEEN_TRIES;
                        }
                    } else {
                        //throw new IllegalStateException("I have no idea what to do with this path");
                        // no point in throwing an exception here, and it gets it stuck with inProgress being not null
                        logDirect("Warning: PathingBehavior illegal state! Discarding invalid path!");
                    }
                }
                if (talkAboutIt && current != null && current.getPath() != null) {
                    if (goal.isInGoal(current.getPath().getDest())) {
                        logDebug("Finished finding a path from " + start + " to " + goal + ". " + current.getPath().getNumNodesConsidered() + " nodes considered");
                    } else {
                        logDebug("Found path segment from " + start + " towards " + goal + ". " + current.getPath().getNumNodesConsidered() + " nodes considered");
                    }
                }
                synchronized (pathCalcLock) {
                    inProgress = null;
                }
            }
            if (error != null) {
                error.printStackTrace();
                logDirect("Pathing error: " + error);
            }
        };
        Baritone.getExecutor().execute(() -> {
            try {
                search.run();
            } finally {
                // whatever went wrong. as long as it's in progress there is no other search
                synchronized (pathCalcLock) {
                    if (inProgress == pathfinder) {
                        inProgress = null;
                    }
                }
            }
        });
    }

    private AbstractNodeCostSearch createPathfinder(BlockPos start, Goal goal, IPath previous, CalculationContext context) {
        Goal transformed = goal;
        if (Baritone.settings().simplifyUnloadedYCoord.value && goal instanceof IGoalRenderPos) {
            BlockPos pos = ((IGoalRenderPos) goal).getGoalPos();
            if (!context.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ())) {
                transformed = new GoalXZ(pos.getX(), pos.getZ());
            }
        }
        Favoring favoring = new Favoring(context.getBaritone().getPlayerContext(), previous, context);
        BetterBlockPos feet = ctx.playerFeet();
        var realStart = new BetterBlockPos(start);
        var sub = feet.subtract(realStart);
        if (feet.getY() == realStart.getY() && Math.abs(sub.getX()) <= 1 && Math.abs(sub.getZ()) <= 1) {
            realStart = feet;
        }
        AStarPathFinder finder = new AStarPathFinder(realStart, start.getX(), start.getY(), start.getZ(), transformed, favoring, context);
        finder.setBlockedAtStart(FirstSteps.blocked(ctx, new BetterBlockPos(start)));
        return finder;
    }

    @Override
    public void onRenderPass(RenderEvent event) {
        PathRenderer.render(event, this);
    }
}
