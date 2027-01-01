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
import baritone.api.IBaritone;
import baritone.api.event.events.*;
import baritone.api.event.events.type.EventState;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.pathing.goals.GoalYLevel;
import baritone.api.pathing.movement.IMovement;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.IElytraProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.path.PathExecutor;
import baritone.process.elytra.*;
import baritone.process.elytra.pathfinder.FlightBounds;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static baritone.api.pathing.movement.ActionCosts.COST_INF;

public class ElytraProcess extends BaritoneProcessHelper implements IBaritoneProcess, IElytraProcess, AbstractGameEventListener {
    public State state;
    private boolean goingToLandingSpot;
    private BetterBlockPos landingSpot;
    private boolean reachedGoal; // this basically just prevents potential notification spam
    private Goal goal;
    private ElytraBehavior behavior;
    private NetherPathfinderContext npfContext;
    private boolean predictingTerrain;
    private boolean allowTight;
    private boolean allowAboveBuildLimit;
    private boolean allowAboveRoof;
    private final Semaphore npfSema = new Semaphore(1);

    private static final int SHORT_LANDING_COLUMN_HEIGHT = 15;
    private static final int LONG_LANDING_COLUMN_HEIGHT = 39;
    // we don't drop straight down the landing column, we circle down it, so all of it needs the room that hasAirBubble
    // checks for around its top
    private static final int LANDING_CIRCLE_RADIUS = 4;
    // an elytra glides further than this for each block it sinks, even from a slow start
    private static final int LANDING_GLIDE_RATIO = 5;
    private static final int LANDING_GLIDE_MAX_DISTANCE = 32;
    // how far ahead the glide is followed to see it arrive at the landing column, see aboutToReachLandingSpot
    private static final int LANDING_ARRIVAL_TICKS = 8;
    private static final int LANDING_SEARCH_DISTANCE = 96;
    // except the last couple of blocks above the ground, which only need the column itself and safe ground around it,
    // otherwise any bump in the floor nearby would rule the spot out
    private static final int LANDING_CIRCLE_MIN_HEIGHT = 3;
    // how far above those last blocks the landing can start from, see isInLandingColumn
    private static final int LANDING_ENTRY_CLEARANCE = 2;
    private static final int LANDING_DURABILITY = 30;
    private static final int AFLOAT_TICKS = 40; // longer than it takes to brush over the water
    private static final int AUTO_JUMP_AIR_TICKS = 200; // of 300, enough to get up again from as deep as it sinks meanwhile
    private static final int AFLOAT_AIR_TICKS = 250; // sooner, there's nothing on the bottom to go for
    private static final long LANDING_SEARCH_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(15); // it starts over every ten ticks or so while the player flies on, and has to get through by then
    // so much further away a landing spot may be if nothing burns around that one and no lava can flow onto it
    private static final int FURTHER_FOR_SAFETY = 32;
    // or if it isn't on a tree or beside a field
    private static final int FURTHER_FOR_OPEN_GROUND = 16;
    // so much further from the goal than land that hasn't come in yet, a spot is worth waiting for a better one
    private static final int FURTHER_THAN_UNKNOWN_LAND = 16;
    private static final int MAX_TICKS_WAITING_FOR_LAND = 200;
    // now and then the way down ends on a ledge beside the shaft, this far from the middle of it
    private static final int LANDING_DRIFT = 6;
    private static final int LANDING_DRIFT_DOWN = 2;
    private static final int[] NO_LAVA = new int[0];
    private static final int BASTION_BRICKS = 32;
    private int landingColumnHeight = SHORT_LANDING_COLUMN_HEIGHT;
    private final RefusedLandingSpots badLandingSpots = new RefusedLandingSpots();
    private LandingSearchState landingSearchState;
    private LandingTerrain landingTerrain; // only while the search is at it
    private final LandingSearchRest landingSearchRest = new LandingSearchRest();
    // so "searching for safe landing spot" is said once per search, not every tick the search starts over
    private boolean landingSearchAnnounced;
    // a spot the search found, and the path to it being looked for. we keep flying the path we're on until we know
    // the spot can be reached, so we're never in the air without a path
    private BetterBlockPos landingCandidate;
    private CompletableFuture<UnpackedSegment> landingCandidatePath;
    private boolean landingCandidateForSafety;
    private boolean waitingForLand; // around the goal, see tooFarFromTheGoal
    private int ticksWaitingForLand;
    // where we're landing was picked in an emergency, so getting there isn't arriving at the goal
    private boolean landingShort;
    // so the emergency landing message is said once, not every tick
    private boolean safetyLandingAnnounced;

    // the health on the last tick that the flight had nowhere to go, to see it being hurt. -1 before one
    private float healthWithNowhereToGo = -1;
    // told to land now, wherever this is, see landHere()
    private boolean landHere;

    // flew into a wall with nowhere to go, see orbitTooTight()
    private boolean hitWallWithNowhereToGo;
    // how long the player has stood on the ground with nowhere to go, see isStuckOnGround()
    private int ticksOnGroundWithNowhereToGo;
    private static final int STUCK_ON_GROUND_TICKS = 60;
    // circling in the air with nowhere to go, see tickDeadEnd()
    private final DeadEnd deadEnd = new DeadEnd();
    private DeadEnd.Verdict deadEndVerdict = DeadEnd.Verdict.CIRCLE;
    // where to come down when giving up, see tickComingDown()
    private DryGround dryGroundSearch;
    private boolean comingDown;
    // whether the rest of the way down goes without fireworks. once it did, it stays that way
    private boolean glidingDown;
    private int ticksComingDown;
    private boolean nothingDryBelow;
    private int ticksUntilDryGroundSearch;
    private static final int DRY_GROUND_SEARCH_INTERVAL = 100;
    private static final long DRY_GROUND_SEARCH_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(10);
    // that's from anywhere in the search's range, with time to spare
    private static final int COMING_DOWN_TIMEOUT_TICKS = 400;
    private Vec3 onTheWayDownAt; // in the last tick
    private static final double PUT_ELSEWHERE_DISTANCE = 16; // nobody flies that far in a tick
    // with elytraAutoJump it takes off again after giving up, which can be the way out, but not for ever
    private Vec3 cameDownAt;
    private int timesCameDown;
    private static final int MAX_TIMES_DOWN = 3;
    private static final double SAME_PLACE_DISTANCE = 128;

    // touched down on the way and stood there, see tickHop()
    private boolean hasFlown;
    private Hop hop = new Hop();
    private boolean jumpedInLava;
    private boolean jumpWasDown; // in the last tick, see tapJump()
    private boolean saidHealing; // since the last time in the air

    private WayOut wayOut; // on foot, see walkOut()
    private boolean walkedOutFromUnder; // or tried to, since the last time in the air
    private static final int MIN_TAKEOFF_FALL = 8;
    private static final double FALL_OFF_THE_WAY_SPEED = 0.6; // after more than two blocks, no step or jump on the way gets there

    // see watchForWayOn()
    private int ticksWithWayOn;
    private static final int WAY_ON_TICKS = 100;
    // see isWaitingForChunks(), asked once a tick
    private boolean waitingForChunks;

    // on the ground, waiting for the player to jump off. whatever else is asked for from then on goes first
    private boolean waitingOnGround;

    // how long the player has been in the water, up to AFLOAT_TICKS, when that was said in chat
    private int ticksInWater;
    private boolean noJumpFromWater; // there's no way to one from in here, so stay up instead of looking for it again

    @Override
    public void onLostControl() {
        this.safetyLandingAnnounced = false;
        this.ticksInWater = 0;
        this.noJumpFromWater = false;
        onLostControl(true);
    }

    public void onLostControl(boolean destroyNpf) {
        this.state = State.START_FLYING; // TODO: null state?
        this.goingToLandingSpot = false;
        this.landingSpot = null;
        this.landingSearchState = null;
        this.landingSearchRest.end();
        this.forgetDeadEnd();
        this.landingCandidate = null;
        this.landingCandidatePath = null;
        this.waitingForLand = false;
        this.ticksWaitingForLand = 0;
        this.landingShort = false;
        this.waitingOnGround = false;
        this.hasFlown = false;
        this.wayOut = null;
        this.reachedGoal = false;
        this.landHere = false;
        this.goal = null;
        destroyBehaviorAsync();
        if (destroyNpf) {
            destroyNpfContextAsync();
        }
    }

    private void forgetDeadEnd() {
        this.landingSearchAnnounced = false;
        this.healthWithNowhereToGo = -1;
        this.hitWallWithNowhereToGo = false;
        this.ticksOnGroundWithNowhereToGo = 0;
        this.deadEnd.reset();
        this.deadEndVerdict = DeadEnd.Verdict.CIRCLE;
        this.dryGroundSearch = null;
        this.comingDown = false;
        this.glidingDown = false;
        this.nothingDryBelow = false;
        this.ticksUntilDryGroundSearch = 0;
    }

    private ElytraProcess(Baritone baritone) {
        super(baritone);
        baritone.getGameEventHandler().registerEventListener(this);
    }

    public static IElytraProcess create(final Baritone baritone) {
        return new ElytraProcess(baritone);
    }

    @Override
    public boolean isActive() {
        return this.behavior != null;
    }

    @Override
    public void resetState() {
        BlockPos destination = this.currentDestination();
        this.onLostControl();
        if (destination != null) {
            this.pathTo(destination);
            this.repackChunks();
        }
    }

    private static final String AUTO_JUMP_FAILURE_MSG = "Failed to compute a walking path to a spot to jump off from. Consider starting from a higher location, near an overhang. Or, you can disable elytraAutoJump and just manually begin gliding.";

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        final boolean waitedOnGround = this.waitingOnGround;
        this.waitingOnGround = false;
        this.jumpWasDown = baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP);
        try {
            final long seedSetting = Baritone.settings().elytraNetherSeed.value;
            if (seedSetting != this.behavior.npfContext.getSeed()) {
                logDirect("Nether seed changed, recalculating path");
                this.resetState();
            }
            if (predictingTerrain != Baritone.settings().elytraPredictTerrain.value && ctx.player().level().dimension() == Level.NETHER) {
                logDirect("elytraPredictTerrain setting changed, recalculating path from scratch");
                predictingTerrain = Baritone.settings().elytraPredictTerrain.value;
                this.resetState();
            }
            if (allowTight != Baritone.settings().elytraAllowTightSpaces.value) {
                logDirect("elytraAllowTightSpaces setting changed, recalculating path from scratch");
                allowTight = Baritone.settings().elytraAllowTightSpaces.value;
                this.resetState();
            }
            if (allowAboveBuildLimit != Baritone.settings().elytraAllowAboveBuildLimit.value) {
                logDirect("elytraAllowAboveBuildLimit setting changed, recalculating path from scratch");
                allowAboveBuildLimit = Baritone.settings().elytraAllowAboveBuildLimit.value;
                this.resetState();
            }
            if (allowAboveRoof != Baritone.settings().elytraAllowAboveRoof.value && NetherPathfinderContext.isNether(ctx.player().level())) {
                logDirect("elytraAllowAboveRoof setting changed, recalculating path from scratch");
                allowAboveRoof = Baritone.settings().elytraAllowAboveRoof.value;
                this.resetState();
            }
            if (NetherPathfinderContext.lookForRoof(ctx)) { // our own chunk wasn't there yet when the flight was planned
                this.resetState();
            }
        } catch (IllegalArgumentException e) {
            logDirect(e.getMessage(), ChatFormatting.RED);
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }

        this.behavior.onTick();
        this.waitingForChunks = this.isWaitingForChunks();
        if (this.waitingForChunks) {
            this.behavior.pathManager.forgetStall();
        }
        this.watchForWayOn();
        this.watchForWallHitWithNowhereToGo();
        this.tickDeadEnd();
        this.tickComingDown();

        if (this.isStuckOnGround()) {
            final boolean there = this.isThere();
            logDirect(there ? "Down near the goal. There was no safe landing spot, so look around you" : "Stuck: found no way on from here and no safe landing spot, stopping. Try again from a more open place");
            if (Baritone.settings().notificationOnPathComplete.value) {
                logNotification(there ? "Down near the goal" : "Stuck, no way on from here", true);
            }
            final boolean disconnect = !isForSwarm() && Baritone.settings().disconnectOnArrival.value;
            this.onLostControl();
            if (disconnect && ctx.world() instanceof ClientLevel clientLevel) { // as after landing short of the goal
                clientLevel.disconnect(Component.literal("[Baritone] Came down early!"));
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }

        if (calcFailed && this.wayOut != null && !this.wayOut.isOutOfSnow()) {
            this.wayOut = null; // then it can only try from here
            this.state = State.START_FLYING;
        } else if (calcFailed) {
            return this.wayOut != null ? noWayOut() : noSpotToJumpOff();
        }

        boolean safetyLanding = false;
        if (ctx.player().isFallFlying() && this.landHere) {
            safetyLanding = true;
        } else if (ctx.player().isFallFlying() && shouldLandForSafety()) {
            safetyLanding = Baritone.settings().elytraAllowEmergencyLand.value;
            if (!this.safetyLandingAnnounced) {
                if (safetyLanding) {
                    logDirect("Emergency landing - almost out of elytra durability or fireworks");
                } else {
                    logDirect("almost out of elytra durability or fireworks, but I'm going to continue since elytraAllowEmergencyLand is false");
                }
                logFireworksOutOfReach();
                this.safetyLandingAnnounced = true;
            }
        }
        if (ctx.player().isFallFlying() && this.state != State.LANDING && (this.behavior.pathManager.isComplete() || safetyLanding)) {
            final BetterBlockPos last = this.behavior.pathManager.path.getLast();
            // the end of the path is as far as the pathfinder got towards the goal, often a dead end, and no place
            // to arrive at flying speed with nowhere to go on to. so start looking while there is still time to
            // find a spot before the path runs out, as soon as the terrain there is loaded
            final int searchDistance = last != null && isChunkLoaded(last) ? LANDING_SEARCH_DISTANCE : 48;
            if (last != null && (ctx.player().position().distanceToSqr(last.getCenter()) < (searchDistance * searchDistance) || safetyLanding) && (!goingToLandingSpot || (safetyLanding && this.landingSpot == null))) {
                this.tickLandingSearch(last, safetyLanding);
            }

            // the search may have just switched us to the path to a landing spot, and "above the landing spot" is
            // about the end of that path, not the one we were on
            final BetterBlockPos end = this.behavior.pathManager.path.getLast();
            // having given up, or at the end of a path that never got there, it has yet to come down
            final boolean atDeadEnd = !this.goingToLandingSpot && (this.comingDown || this.waitingForLand || end != null && this.endsShort(end));
            if (end != null && !atDeadEnd && (ctx.player().position().distanceToSqr(end.getCenter()) < 1 || isInLandingColumn(ctx.player().position()))) {
                if (Baritone.settings().notificationOnPathComplete.value && !reachedGoal) {
                    logNotification(this.landingShort && !this.landHere ? "Emergency landing" : "Pathing complete", false);
                }
                if (Baritone.settings().disconnectOnArrival.value && !reachedGoal && !this.landingShort && !isForSwarm() && !(this.goingToLandingSpot && this.landingSpot != null)) {
                    // there's nowhere to land. everybody else logs off once down, or they'd fall when they come back
                    // don't be active when the user logs back in
                    this.onLostControl();
                    if (ctx.world() instanceof ClientLevel clientLevel) {
                        clientLevel.disconnect(Component.literal("[Baritone] Arrived at goal!"));
                    }
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                reachedGoal = true;

                // we are goingToLandingSpot and we are in the last node of the path
                if (this.goingToLandingSpot && landingSpot != null) {
                    this.state = State.LANDING;
                    logDirect("Above the landing spot, landing...");
                }
            }
        }

        if (this.state == State.LANDING) {
            final BetterBlockPos endPos = this.landingSpot != null ? this.landingSpot : behavior.pathManager.path.getLast();
            if (ctx.player().isFallFlying() && endPos != null) {
                Vec3 from = ctx.player().position();
                Vec3 to = new Vec3(((double) endPos.x) + 0.5, from.y, ((double) endPos.z) + 0.5);
                Rotation rotation = RotationUtils.calcRotationFromVec3d(from, to, ctx.playerRotations());
                baritone.getLookBehavior().updateTarget(new Rotation(rotation.getYaw(), 0), false); // this will be overwritten, probably, by behavior tick

                if (ctx.player().position().y < endPos.y - this.landingColumnHeight) {
                    logDirect("bad landing spot, trying again...");
                    landingSpotIsBad(endPos);
                }
            }
        }

        if (ctx.player().isFallFlying()) {
            this.hasFlown = true;
            this.hop.letGo();
            this.saidHealing = false;
            this.walkedOutFromUnder = false;
            this.wayOut = null;
            if (this.state == State.PAUSE || this.state == State.GET_TO_JUMP) {
                this.state = State.FLYING; // before it got to the jump. back on the ground it has to look for one again
            }
            behavior.landingMode = this.state == State.LANDING;
            this.goal = null;
            baritone.getInputOverrideHandler().clearAllKeys();
            this.stayAfloat();
            // while a chunk is being written into the pathfinder's copy of the world nothing can be solved against it,
            // but the tick still has to say where to look
            final boolean canSolve = this.behavior.npfContext.tryAcquireReadLock();
            try {
                behavior.tick(canSolve);
            } finally {
                if (canSolve) {
                    this.behavior.npfContext.releaseReadLock();
                }
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        } else if (this.state == State.LANDING) {
            if (ctx.playerMotion().multiply(1, 0, 1).length() > 0.001) {
                logDirect("Landed, but still moving, waiting for velocity to die down... ");
                baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            if (Baritone.settings().disconnectOnArrival.value && !ctx.player().onGround() && !ctx.player().isInWater()) {
                baritone.getInputOverrideHandler().clearAllKeys();
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE); // the glide can end a block above the ground
            }
            logDirect("Done :)");
            baritone.getInputOverrideHandler().clearAllKeys();
            this.logOffOnceDown();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (this.walkOut()) {
            if (this.wayOut == null) {
                return noWayOut();
            }
            return new PathingCommandContext(this.wayOut, PathingCommandType.SET_GOAL_AND_PATH, this.wayOut.isOutOfSnow() ? new CalculationContext(baritone, true) : new OnlyWalkCalculationContext(baritone));
        }

        // the last steps of a path that is of no use anymore, or somebody else, took us over an edge meanwhile
        // TODO 1.21.5: replace `ctx.player().getDeltaMovement().y < -0.377` with `ctx.player().fallDistance > 1.0f`
        if ((this.state == State.LOCATE_JUMP || this.state == State.PAUSE) && !ctx.player().onGround() && ctx.player().getDeltaMovement().y < -0.377) {
            this.state = State.START_FLYING;
        }

        if (this.state == State.FLYING || this.state == State.START_FLYING) {
            if (this.reachedGoal && ctx.player().onGround() && Baritone.settings().disconnectOnArrival.value && !isForSwarm()) {
                this.logOffOnceDown(); // came down beside the landing spot
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (this.noJumpFromWater && ctx.player().onGround() && !ctx.player().isInWater()) {
                baritone.getInputOverrideHandler().clearAllKeys();
                onLostControl(); // we've said that there's no way on. the player has got us out
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            this.state = ctx.player().onGround() && Baritone.settings().elytraAutoJump.value && !this.noJumpFromWater
                    ? State.LOCATE_JUMP
                    : State.START_FLYING;
            this.goal = null; // down from here, it can be a lot lower than the last time
        }

        if (this.state == State.LOCATE_JUMP) {
            if (hasTooLittleToTakeOff()) {
                logDirect(Baritone.settings().elytraAllowEmergencyLand.value
                        ? "Not taking off, because elytra durability or fireworks are so low that I would immediately emergency land anyway."
                        : "Not taking off, because there is no elytra left that can fly, or no fireworks.");
                logFireworksOutOfReach();
                return stayDown();
            }
            if (this.goal == null || this.goal.isInGoal(ctx.playerFeet())) { // it can be from higher up
                this.goal = new GoalWayDown(ctx.playerFeet().y);
            }
            final IPathExecutor executor = baritone.getPathingBehavior().getCurrent();
            if (executor != null && executor.getPath().getGoal() == this.goal) {
                final IMovement fall = executor.getPath().movements().stream()
                        .filter(movement -> movement instanceof MovementFall)
                        .findFirst().orElse(null);

                if (fall != null) {
                    final BetterBlockPos from = new BetterBlockPos(
                            (fall.getSrc().x + fall.getDest().x) / 2,
                            (fall.getSrc().y + fall.getDest().y) / 2,
                            (fall.getSrc().z + fall.getDest().z) / 2
                    );
                    this.waitForTakeoffPath(from);
                } else {
                    return noSpotToJumpOff();
                }
            }
            return new PathingCommandContext(this.goal, PathingCommandType.SET_GOAL_AND_PAUSE, new WalkOffCalculationContext(baritone));
        }

        // yucky
        if (this.state == State.PAUSE) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        if (this.state == State.GET_TO_JUMP) {
            final IPathExecutor executor = baritone.getPathingBehavior().getCurrent();
            // TODO 1.21.5: replace `ctx.player().getDeltaMovement().y < -0.377` with `ctx.player().fallDistance > 1.0f`
            final boolean canStartFlying = ctx.player().getDeltaMovement().y < -0.377
                    && !isSafeToCancel
                    && executor != null
                    && executor.getPath().movements().get(executor.getPosition()) instanceof MovementFall;

            // knocked off somewhere else, or its path has ended in a fall and nobody else asks for a new one
            final boolean offTheWay = !ctx.player().onGround() && ctx.player().getDeltaMovement().y < -FALL_OFF_THE_WAY_SPEED
                    || ctx.player().onGround() && executor == null && baritone.getPathingBehavior().getInProgress().isEmpty();

            if (canStartFlying || offTheWay) {
                this.state = State.START_FLYING;
            } else {
                return new PathingCommand(null, PathingCommandType.SET_GOAL_AND_PATH);
            }
        }

        if (this.state == State.START_FLYING) {
            if (!isSafeToCancel) {
                // owned
                baritone.getPathingBehavior().secretInternalSegmentCancel();
            }
            baritone.getInputOverrideHandler().clearAllKeys();
            this.stayAfloat();
            if (this.tickHop()) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            // TODO 1.21.5: replace `ctx.player().getDeltaMovement().y < -0.377` with `ctx.player().fallDistance > 1.0f`
            if (ctx.player().getDeltaMovement().y < -0.377) {
                this.tapJump();
            }
            this.waitingOnGround = ctx.player().onGround();
            if (waitedOnGround && this.waitingOnGround) {
                // anything still active was started after this, see onPostTick
                return new PathingCommand(null, PathingCommandType.DEFER);
            }
        }
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    private void logOffOnceDown() {
        final boolean disconnect = Baritone.settings().disconnectOnArrival.value && !isForSwarm();
        this.onLostControl(); // don't be active when the user logs back in
        if (disconnect && ctx.world() instanceof ClientLevel clientLevel) { // nobody may be there to look after the player, wherever this is
            clientLevel.disconnect(Component.literal("[Baritone] Landed early!"));
        }
    }

    /**
     * Knocked over an edge on the way out, so that it's time for the elytra. fallDistance stays 0 on 1.21.4
     */
    private boolean fallsOffTheWay() {
        if (ctx.player().onGround() || ctx.player().getDeltaMovement().y > -0.7) { // that's more than 3 blocks
            return false;
        }
        final PathExecutor current = baritone.getPathingBehavior().getCurrent();
        return current == null || current.getPosition() >= current.getPath().movements().size()
                || !(current.getPath().movements().get(current.getPosition()) instanceof MovementFall);
    }

    /**
     * Powder snow holds on to whoever stands in it. A jump goes half a block up, and the way to a place to jump off from
     * can't lead out of there, since nothing gets broken on it. So first get out as anybody on foot would
     *
     * @return Whether we want to. There can be no way out
     */
    private boolean walkOut() {
        final boolean pathing = baritone.getPathingBehavior().getCurrent() != null;
        if (this.wayOut == null) {
            if (!this.isStuckInSnow() || pathing && !baritone.getPathingBehavior().cancelSegmentIfSafe()) {
                return false; // the path is from before this #elytra, and a search on top of it would fail in here
            }
            logDirect("In powder snow, getting out of it first");
            this.startWalkingOut(WayOut.ofSnow(ctx.playerFeet(), this::isPowderSnow, this.canStand()));
        } else if (!pathing && this.wayOut.isInGoal(ctx.playerFeet()) || this.fallsOffTheWay()) {
            this.wayOut = null;
            this.state = State.START_FLYING;
            return false;
        }
        return true;
    }

    private void startWalkingOut(WayOut wayOut) {
        this.wayOut = wayOut;
        this.state = State.LOCATE_JUMP;
        this.goal = null;
        baritone.getInputOverrideHandler().clearAllKeys();
    }

    private boolean isStuckInSnow() {
        return ctx.player().isInPowderSnow && ctx.player().onGround() && (this.hasFlown || Baritone.settings().elytraAutoJump.value) && !isForSwarm()
                && (this.isPowderSnow(ctx.playerFeet()) || this.isPowderSnow(ctx.playerFeet().above()));
    }

    private Predicate<BlockPos> canStand() {
        final BlockStateInterface bsi = new BlockStateInterface(ctx); // asked thousands of times
        return feet -> MovementHelper.canWalkThrough(bsi, feet.getX(), feet.getY(), feet.getZ())
                && MovementHelper.canWalkThrough(bsi, feet.getX(), feet.getY() + 1, feet.getZ())
                && MovementHelper.canWalkOn(bsi, feet.getX(), feet.getY() - 1, feet.getZ())
                && !this.isHotOrWet(feet.below());
    }

    private boolean isPowderSnow(BlockPos pos) {
        return ctx.world().getBlockState(pos).is(Blocks.POWDER_SNOW);
    }

    private PathingCommand noWayOut() {
        logDirect("Found no way out of the powder snow, stopping. Dig yourself out, or you'll freeze");
        if (Baritone.settings().notificationOnPathComplete.value) {
            logNotification("Stuck in powder snow", true);
        }
        onLostControl();
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    private PathingCommand noSpotToJumpOff() {
        logDirect(AUTO_JUMP_FAILURE_MSG);
        return stayDown();
    }

    /**
     * That's the end of it, unless we stand at the bottom of the water. Nobody else would press a key there and we'd drown
     */
    private PathingCommand stayDown() {
        if (ctx.player().isUnderWater()) {
            this.goal = null;
            this.state = State.START_FLYING;
            this.noJumpFromWater = true;
        } else {
            onLostControl();
        }
        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
    }

    /**
     * Swims up when the flight has ended in the water. There is no way on through it for the pathfinder, so nothing else
     * would press a key, and the player would sink and drown. But it only comes up for air. With elytraAutoJump it can
     * walk out of shallow water and take off again once it's on the bottom. Without it the player has to get to somewhere
     * high and jump off, and the keyboard does nothing while we hold a key down.
     */
    private void stayAfloat() {
        if (!ctx.player().isInWater()) {
            if (this.ticksInWater > 0 && this.ticksInWater < AFLOAT_TICKS) {
                this.ticksInWater--;
            }
            return;
        }
        if (ctx.player().getAirSupply() > (Baritone.settings().elytraAutoJump.value && !this.noJumpFromWater ? AUTO_JUMP_AIR_TICKS : AFLOAT_AIR_TICKS)) {
            return;
        }
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        if (this.ticksInWater < AFLOAT_TICKS && ++this.ticksInWater == AFLOAT_TICKS) {
            logDirect("In the water, and I can't take off from here. Coming up for air until you stop me");
        }
    }

    /**
     * Only pressing the key opens the elytra, not holding it. The server can refuse the first time, when it doesn't know yet
     * that we're off the ground, and it can be shut again before we've seen it open. So on and off until it stays open
     */
    private void tapJump() {
        baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, !this.jumpWasDown);
    }

    /**
     * Brushing over a ledge closes the elytra, and then the player stands there with a good path ahead, waiting for
     * someone to jump off something high. A jump on the spot is enough to open it again, and the firework does the
     * rest. Only for a flight that came down by itself, and not over and over where it doesn't work.
     *
     * @return Whether we're jumping, and nothing else should press a key
     */
    private boolean tickHop() {
        if (!this.hasFlown || Baritone.settings().elytraAutoJump.value) { // which walks to a place to jump off instead
            return false;
        }
        final LocalPlayer player = ctx.player();
        if (baritone.getPathingBehavior().isDodgingLava()) {
            this.hop.letGo(); // on foot to where there's no lava. from there it takes off
            return false;
        }
        final boolean wet = player.isInWater() || player.isInLava();
        final boolean standing = player.onGround() && !wet && ctx.playerMotion().multiply(1, 0, 1).length() < 0.001;
        // looking into a chest, mining or eating, they're busy here
        final boolean busy = player.isUsingItem() || player.swinging || player.containerMenu != player.inventoryMenu;
        // the menu that comes up when the window loses focus is no reason to wait
        final Screen screen = ctx.minecraft().screen;
        final boolean inChatOrBag = screen instanceof ChatScreen || screen instanceof AbstractContainerScreen;
        boolean wanted = !busy && !inChatOrBag && !isForSwarm() && !this.hasGivenUp()
                && !this.waitingForChunks // in the air there would be nothing to steer by
                && !this.behavior.pathManager.getPath().isEmpty() && !shouldLandForSafety();
        if (player.isInLava() && !busy && !isForSwarm() && !this.hasGivenUp() && !this.behavior.pathManager.getPath().isEmpty()) {
            // nothing here is worth waiting for. on and off, since pressing the key off the ground opens the elytra, and
            // the flight takes it from there
            this.jumpedInLava = !this.jumpedInLava;
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, this.jumpedInLava);
            return true;
        }
        if (wanted && standing && !this.hop.isInHop() && this.healsFirst(player)) {
            wanted = false;
        }
        final Hop.Action action = this.hop.tick(wanted, standing, player.onGround() || wet, player.getDeltaMovement().y < 0, player.position(), this::isLavaClose);
        if (action == Hop.Action.JUMP && !this.walkedOutFromUnder && !this.hasRoomToHop()) {
            this.walkedOutFromUnder = true;
            final WayOut open = WayOut.toOpenRoom(ctx.playerFeet(), this::isLoadedAir, this.canStand());
            if (open != null) {
                logDirect("Touched down where it's too low to take off, walking out from under it");
                this.hop.letGo();
                this.startWalkingOut(open);
                return true;
            }
        }
        if (action == Hop.Action.JUMP && this.hop.isFirst()) {
            logDirect("Touched down on the way, taking off again");
        } else if (action == Hop.Action.GIVE_UP) {
            logDirect("Can't take off from here. Jump off somewhere higher and I'll fly on");
            if (Baritone.settings().notificationOnPathComplete.value) {
                logNotification("Can't take off from here", true);
            }
        }
        if (action == Hop.Action.JUMP) {
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        } else if (action == Hop.Action.OPEN_ELYTRA) {
            this.tapJump();
        }
        return this.hop.isInHop();
    }

    private boolean healsFirst(LocalPlayer player) {
        final float enough = Math.min(Hop.ENOUGH_HEALTH, player.getMaxHealth());
        if (!this.hop.waitsToHeal(player.getHealth(), enough, this::isLavaClose)) {
            return false;
        }
        if (!this.saidHealing) {
            this.saidHealing = true;
            logDirect("Touched down with " + Mth.ceil(player.getHealth()) + " health left. Taking off again once it's " + Mth.ceil(enough) + ", or jump yourself");
            if (Baritone.settings().notificationOnPathComplete.value) {
                logNotification("Waiting on the ground, low on health", true);
            }
        }
        return true;
    }

    /** Whether we're in the middle of a jump to take off again. Nobody else should press a key then */
    public boolean isTakingOff() {
        return this.isActive() && this.hop.isInHop();
    }

    // a jump goes 1.25 blocks up
    private boolean hasRoomToHop() {
        return ctx.world().noBlockCollision(ctx.player(), ctx.player().getBoundingBox().expandTowards(0, 1.1, 0));
    }

    // lava in the nether flows 7 blocks to the side of where it comes from, and more on the way down
    private boolean isLavaClose() {
        final BlockPos feet = ctx.playerFeet();
        for (final BlockPos pos : BlockPos.betweenClosed(feet.offset(-8, -1, -8), feet.offset(8, 6, 8))) {
            if (ctx.world().getFluidState(pos).is(FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasNowhereToGo() {
        return this.hasGivenUp() || !this.goingToLandingSpot && this.behavior.pathManager.isStalled();
    }

    // being held up for a while isn't that, there's still somewhere to go
    private boolean hasGivenUp() {
        return !this.goingToLandingSpot && (this.landingSearchAnnounced || this.comingDown);
    }

    /**
     * Whether the flight has come down with nowhere to go and stayed there. It would wait on the ground for the
     * player to take off again, into the same place with the same path. With elytraAutoJump it walks to another
     * place to take off from instead, which can be a way out. But only so often.
     */
    private boolean isStuckOnGround() {
        if (this.wayOut != null || this.isStuckInSnow()) {
            this.ticksOnGroundWithNowhereToGo = 0; // not in the middle of the snow
            return false;
        }
        if (this.comingDown && ctx.player().onGround() && Baritone.settings().elytraAutoJump.value
                && !ctx.player().isUnderWater() && ctx.playerMotion().multiply(1, 0, 1).length() < 0.05) { // or he'd drown, or slide over an edge
            return true; // see cameDownTooOften
        }
        if (ctx.player().onGround() && this.hasGivenUp() && !Baritone.settings().elytraAutoJump.value
                && ctx.playerMotion().multiply(1, 0, 1).length() < 0.05) { // or they walk on by themselves
            this.ticksOnGroundWithNowhereToGo++;
        } else {
            this.ticksOnGroundWithNowhereToGo = 0;
        }
        return this.ticksOnGroundWithNowhereToGo >= STUCK_ON_GROUND_TICKS;
    }

    /**
     * Circling in the air doesn't touch the ground, so isStuckOnGround() never sees it: it would go on until the
     * fireworks run out. Come down first, then that says so and stops.
     */
    private void tickDeadEnd() {
        final DeadEnd.Verdict verdict = this.deadEnd.tick(!this.goingToLandingSpot && !this.hitWallWithNowhereToGo && !this.waitingForChunks, ctx.player().isFallFlying(), ctx.player().position(), () -> DeadEnd.lavaBelow(
                ctx.playerFeet(),
                ctx.world().dimensionType().minY(),
                pos -> ctx.world().getBlockState(pos).getBlock() instanceof AirBlock,
                pos -> !ctx.world().getFluidState(pos).isEmpty()
        ));
        if (verdict != this.deadEndVerdict) {
            if (verdict == DeadEnd.Verdict.GLIDE_DOWN) {
                logDirect(this.isThere() ? "Found no safe landing spot here, gliding down" : "Found no way on from here and no safe landing spot, gliding down");
            } else if (verdict == DeadEnd.Verdict.ABOVE_LAVA) {
                logDirect((this.isThere() ? "Found no safe landing spot here" : "Found no way on from here and no safe landing spot") + ", and there is lava or water below. Looking for dry ground");
            }
        }
        this.deadEndVerdict = verdict;
    }

    /**
     * Having given up, don't come down on whatever is below the end of the path, which can be lava. Look for dry ground
     * nearby and circle down there. With nothing but lava around there is nowhere to come down, so keep flying.
     */
    private void tickComingDown() {
        if (this.comingDown) {
            this.tickOnTheWayDown();
            return;
        }
        final boolean gaveUp = this.deadEndVerdict != DeadEnd.Verdict.CIRCLE || (this.hitWallWithNowhereToGo && this.landingSearchAnnounced);
        if (!gaveUp || this.goingToLandingSpot) {
            // there may be a way on, and what's below was about another place
            this.dryGroundSearch = null;
            this.nothingDryBelow = false;
            this.ticksUntilDryGroundSearch = 0;
            return;
        }
        if (!ctx.player().isFallFlying() || --this.ticksUntilDryGroundSearch > 0) {
            return;
        }
        if (this.dryGroundSearch == null) {
            this.dryGroundSearch = new DryGround(ctx.playerFeet(), ctx.world().dimensionType().minY(), this::isLoadedAir, this::isHotOrWet);
        }
        if (!this.dryGroundSearch.advance(DRY_GROUND_SEARCH_BUDGET_NANOS)) {
            return;
        }
        final List<BetterBlockPos> path = this.dryGroundSearch.getPath();
        this.dryGroundSearch = null;
        this.ticksUntilDryGroundSearch = DRY_GROUND_SEARCH_INTERVAL;
        if (!path.isEmpty()) {
            this.comingDown = true;
            this.onTheWayDownAt = ctx.player().position();
            this.glidingDown = DryGround.canGlide(ctx.playerFeet(), path);
            this.ticksComingDown = 0;
            this.nothingDryBelow = false;
            this.behavior.pathManager.setLastPath(path);
            return;
        }
        // there's no taking off from the water either
        final boolean wet = DeadEnd.lavaBelow(ctx.playerFeet(), ctx.world().dimensionType().minY(), this::isLoadedAir, this::isHotOrWet);
        if (wet && !this.nothingDryBelow) {
            logDirect((this.isThere() ? "Found nowhere" : "Stuck: found no way on from here and nowhere") + " to come down but in lava or water. Circling until you take over or the fireworks run out");
        }
        this.nothingDryBelow = wet;
    }

    private void tickOnTheWayDown() {
        final Vec3 pos = ctx.player().position();
        if (this.onTheWayDownAt.distanceToSqr(pos) > PUT_ELSEWHERE_DISTANCE * PUT_ELSEWHERE_DISTANCE) {
            // by the server, with a home or a warp. what we gave up on was about another place
            this.behavior.pathManager.dropLastPath();
            this.forgetDeadEnd();
            return;
        }
        this.onTheWayDownAt = pos;
        if (ctx.player().onGround()) {
            if (Baritone.settings().elytraAutoJump.value && !this.cameDownTooOften(pos)) {
                // it walks to another place to take off from, and gets a new path from there
                this.forgetDeadEnd();
                this.behavior.pathManager.clear();
            }
            return;
        }
        if (++this.ticksComingDown > COMING_DOWN_TIMEOUT_TICKS) {
            // something is in the way that we didn't see. look again from here
            this.stopComingDown();
            return;
        }
        final NetherPath path = this.behavior.pathManager.getPath();
        this.glidingDown |= DryGround.canGlide(ctx.playerFeet(), path.subList(this.behavior.pathManager.getNear(), path.size()));
    }

    private boolean cameDownTooOften(Vec3 pos) {
        if (this.cameDownAt == null || this.cameDownAt.distanceToSqr(pos) > SAME_PLACE_DISTANCE * SAME_PLACE_DISTANCE) {
            this.cameDownAt = pos;
            this.timesCameDown = 0;
        }
        return ++this.timesCameDown >= MAX_TIMES_DOWN || this.isThere();
    }

    private void stopComingDown() {
        this.comingDown = false;
        this.glidingDown = false;
        this.ticksUntilDryGroundSearch = 0;
        this.behavior.pathManager.dropLastPath();
    }

    // unloaded blocks and those outside the world are air too, but nothing we know anything about
    private boolean isLoadedAir(BlockPos pos) {
        final Block block = ctx.world().getBlockState(pos).getBlock();
        return block instanceof AirBlock && block != Blocks.VOID_AIR;
    }

    private boolean isHot(BlockPos pos) {
        return isHot(ctx.world().getBlockState(pos).getBlock()) || ctx.world().getFluidState(pos).is(FluidTags.LAVA);
    }

    private boolean isHotOrWet(BlockPos pos) {
        return this.isHot(pos) || ctx.world().getFluidState(pos).is(FluidTags.WATER);
    }

    private boolean isLavaBelow() {
        return DeadEnd.lavaBelow(ctx.playerFeet(), ctx.world().dimensionType().minY(), this::isLoadedAir, this::isHot);
    }

    private static boolean isHot(Block block) {
        return block == Blocks.MAGMA_BLOCK || block == Blocks.FIRE || block == Blocks.SOUL_FIRE || block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE;
    }

    // the path just ahead isn't loaded yet, or what's around the player, so circling is waiting for the server
    private boolean isWaitingForChunks() {
        final NetherPath path = this.behavior.pathManager.getPath();
        if (path.isEmpty()) {
            return false;
        }
        final BetterBlockPos feet = ctx.playerFeet();
        for (int x = -16; x <= 16; x += 16) {
            for (int z = -16; z <= 16; z += 16) {
                if (!isChunkLoaded(new BetterBlockPos(feet.x + x, feet.y, feet.z + z))) {
                    return true;
                }
            }
        }
        // from the nearest of it on, which can be a long way off by now
        final int near = Math.min(this.behavior.pathManager.getNear(), path.size() - 1);
        for (int i = near; i < path.size() && path.get(i).distanceSq(path.get(near)) < 48 * 48; i++) {
            if (!isChunkLoaded(path.get(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The search for a landing spot can start at the end of a path that turns out to go on, as more of the world loads.
     * Then the flight has somewhere to go again, and one bump into a wall is no reason to give up.
     */
    private void watchForWayOn() {
        final boolean wayOn = this.landingSearchAnnounced && !this.goingToLandingSpot && !this.comingDown
                && !this.safetyLandingAnnounced && !this.behavior.pathManager.isComplete() && !this.behavior.pathManager.isStalled();
        this.ticksWithWayOn = wayOn ? this.ticksWithWayOn + 1 : 0;
        if (this.ticksWithWayOn > WAY_ON_TICKS) {
            this.landingSearchAnnounced = false;
        }
    }

    private void watchForWallHitWithNowhereToGo() {
        if (!this.hasNowhereToGo()) {
            this.healthWithNowhereToGo = -1;
            this.hitWallWithNowhereToGo = false;
            return;
        }
        if (!ctx.player().isFallFlying()) {
            // on the ground for now. what was learned about this place stays learned, see orbitTooTight
            this.healthWithNowhereToGo = -1;
            return;
        }
        final float health = ctx.player().getHealth();
        if (this.healthWithNowhereToGo >= 0 && health < this.healthWithNowhereToGo && this.lastHurtByWall()) {
            if (!this.hitWallWithNowhereToGo) {
                // as long as there is still a path to follow, don't stop flying above lava. tickDeadEnd() sees to it if
                // that goes on
                if (this.landingSearchAnnounced || !this.isLavaBelow()) {
                    logDirect("No room to circle here, gliding down");
                    this.hitWallWithNowhereToGo = true;
                }
            } else if (this.comingDown && !this.glidingDown) {
                // there may be a way without fireworks from here
                this.stopComingDown();
            }
        }
        this.healthWithNowhereToGo = health;
    }

    // a ghast or a fire hurts as well, and says nothing about how much room there is
    private boolean lastHurtByWall() {
        final DamageSource source = ctx.player().getLastDamageSource();
        return source != null && source.is(DamageTypes.FLY_INTO_WALL);
    }

    /**
     * Whether the flight flew into a wall while it had nowhere to go: circling the end of its path with no landing
     * spot found yet, or getting no further along the path for five seconds. The path ends where the pathfinder could
     * get no further, which can be a closed cave a few blocks across, and circling that at firework speed is flying
     * into its walls until the player is dead. Or it circled there for half a minute, see tickDeadEnd(). With nowhere
     * to go on to there is nothing to keep the speed up for, so the fireworks stop and the glide comes down, on dry
     * ground if there is any, see tickComingDown().
     */
    public boolean orbitTooTight() {
        if (this.goingToLandingSpot) {
            return false;
        }
        if (this.comingDown) {
            return this.glidingDown;
        }
        if (this.hitWallWithNowhereToGo) {
            return !this.nothingDryBelow || !this.isLavaBelow(); // a swim is better than flying into walls until we're dead
        }
        return this.deadEndVerdict == DeadEnd.Verdict.GLIDE_DOWN && !this.nothingDryBelow;
    }

    private void tickLandingSearch(BetterBlockPos pathEnd, boolean safetyLanding) {
        if (this.landingCandidatePath != null && this.landingCandidateForSafety != safetyLanding) {
            // found for an emergency that's over now (a spare elytra got swapped in), or the other way round
            this.landingCandidatePath = null;
            this.landingCandidate = null;
        }
        if (this.landingCandidatePath != null) {
            if (!this.landingCandidatePath.isDone()) {
                return;
            }
            final UnpackedSegment path = this.landingCandidatePath.join();
            final BetterBlockPos spot = this.landingCandidate;
            this.landingCandidatePath = null;
            this.landingCandidate = null;
            if (path != null) {
                final boolean landingShort = this.landingShort || this.landingCandidateForSafety || this.endsShort(spot);
                if (this.newBehavior(spot, true)) {
                    this.landingShort = landingShort;
                    logDirect("Found potential landing spot.");
                    this.landingSpot = spot;
                    this.goingToLandingSpot = true;
                    this.healthWithNowhereToGo = -1;
                    this.hitWallWithNowhereToGo = false;
                    // switch straight to the path we found, the old one steers until this tick
                    this.behavior.pathManager.setPath(path);
                }
                return;
            }
            // can't get there from here, keep looking
            this.badLandingSpots.refuse(spot, System.nanoTime());
        }
        if (!this.landingSearchAnnounced) {
            logDirect(this.endsShort(pathEnd, 2 * LANDING_SEARCH_DISTANCE) // a landing spot nearer than that can still be at the goal
                    ? "Found no way on from here, searching for safe landing spot..."
                    : "Path complete, searching for safe landing spot...");
            this.landingSearchAnnounced = true;
        }
        final NetherPath path = this.behavior.pathManager.getPath();
        final BetterBlockPos nearest = path.get(Math.min(this.behavior.pathManager.getNear(), path.size() - 1));
        BetterBlockPos spot = findSafeLandingSpot(ctx.playerFeet(), nearest, pathEnd, safetyLanding);
        if (safetyLanding) {
            this.waitingForLand = false;
        } else if (spot != null) {
            this.waitingForLand = this.tooFarFromTheGoal(spot);
        }
        if (this.waitingForLand) {
            spot = null;
            if (++this.ticksWaitingForLand >= MAX_TICKS_WAITING_FOR_LAND) {
                this.waitingForLand = false;
                this.landingSearchRest.end();
            }
        }
        // if this fails we will just keep orbiting the last node until we run out of rockets or the user intervenes
        if (spot != null) {
            this.landingCandidate = spot;
            this.landingCandidatePath = this.behavior.pathToLandingSpot(spot);
            this.landingCandidateForSafety = safetyLanding;
        }
        this.goingToLandingSpot = false;
    }

    /**
     * With a slow server the land around the goal comes in when we're nearly there. Whatever is good enough to land on is
     * behind us then, so fly on and circle at the goal until the rest is there. It may never come
     */
    private boolean tooFarFromTheGoal(BetterBlockPos spot) {
        final LandingSearchState search = this.landingSearchState;
        if (this.ticksWaitingForLand >= MAX_TICKS_WAITING_FOR_LAND || search == null || !search.mayBeNearer(spot)) {
            return false;
        }
        if (!isChunkLoaded(search.unloaded)) { // or it has come in meanwhile
            this.landingSearchRest.foundNothing(search.useHeightmap, search.nearPlayer, search.nanos);
        }
        this.landingSearchState = null;
        return true;
    }

    private boolean isThere() {
        return this.behavior.destination != null && !this.endsShort(ctx.playerFeet());
    }

    // a path can be as long as it will ever get and still end in a dead end far from the goal. that's no arrival
    private boolean endsShort(final BetterBlockPos end) {
        return this.endsShort(end, LANDING_SEARCH_DISTANCE);
    }

    private boolean endsShort(final BetterBlockPos end, final double distance) {
        final BlockPos goal = this.behavior.destination;
        final double x = end.x - goal.getX();
        final double z = end.z - goal.getZ();
        return x * x + z * z > distance * distance;
    }

    /**
     * Whether a position is inside the landing column: the air bubble at its top, or the room to circle down below
     * it, which is as wide. The path ends at the center of the bubble, but at flying speed we pass within a block of
     * that only by luck, and anywhere in the column is as good a place to start circling down. Missing it meant
     * flying on, turning round and coming back with another firework. A glide also sinks, so it often arrives under
     * the bubble, where the last of the path climbs steeper than an elytra can without a firework.
     */
    private boolean isInLandingColumn(final Vec3 pos) {
        if (!this.goingToLandingSpot || this.landingSpot == null) {
            return false;
        }
        final Vec3 center = this.landingSpot.getCenter();
        final double reach = LANDING_CIRCLE_RADIUS - 0.5; // hasAirBubble checked this far, less the player's own width
        // hasRoomToCircleDown checked the same width from LANDING_CIRCLE_MIN_HEIGHT above the ground up
        final int floor = this.landingSpot.y - this.landingColumnHeight + LANDING_CIRCLE_MIN_HEIGHT + LANDING_ENTRY_CLEARANCE;
        return Math.abs(pos.x - center.x) <= reach
                && Math.abs(pos.z - center.z) <= reach
                && pos.y <= center.y + reach
                && pos.y >= floor;
    }

    /**
     * Whether the player is above the top of the landing column and near enough to glide into it. A firework from
     * here only carries us past the column, to turn round and come back.
     */
    public boolean canGlideToLandingSpot() {
        if (!this.goingToLandingSpot || this.landingSpot == null) {
            return false;
        }
        final Vec3 pos = ctx.player().position();
        final Vec3 center = this.landingSpot.getCenter();
        final double above = pos.y - center.y;
        if (above < 0) {
            return false;
        }
        final double horizontal = Math.sqrt((pos.x - center.x) * (pos.x - center.x) + (pos.z - center.z) * (pos.z - center.z));
        return horizontal <= Math.min(LANDING_GLIDE_MAX_DISTANCE, LANDING_CIRCLE_RADIUS + LANDING_GLIDE_RATIO * above);
    }

    /**
     * Whether the glide, going on as it is, is inside the landing column within a few ticks. The speed has usually
     * just dropped under elytraFireworkSpeed by then, and a firework lit there burns through the column and into the
     * landing at full speed for nothing.
     */
    public boolean aboutToReachLandingSpot() {
        if (!this.goingToLandingSpot || this.landingSpot == null) {
            return false;
        }
        final Vec3 motion = ctx.player().getDeltaMovement();
        Vec3 pos = ctx.player().position();
        for (int tick = 0; tick < LANDING_ARRIVAL_TICKS; tick++) {
            pos = pos.add(motion);
            if (this.isInLandingColumn(pos)) {
                return true;
            }
        }
        return false;
    }

    public void landingSpotIsBad(BetterBlockPos endPos) {
        badLandingSpots.refuse(endPos, System.nanoTime());
        goingToLandingSpot = false;
        this.landingSpot = null;
        this.landingSearchState = null;
        this.state = State.FLYING;
    }

    /**
     * A swarm has something else to do for a bot that has landed, or wants to know that it had to land on the way
     */
    private boolean isForSwarm() {
        return this.landHere || baritone.getSwarmProcess() != null && baritone.getSwarmProcess().isActive();
    }

    /**
     * Lands at the nearest safe spot instead of flying on, the way it does when it's nearly out of fireworks. Has to be
     * asked again after the path was changed, so whoever wants this asks on every tick.
     */
    public void landHere() {
        this.landHere = true;
    }

    /**
     * Looks for the path to fly from the middle of the fall we're about to walk into, and goes there once it's found
     */
    void waitForTakeoffPath(final BetterBlockPos from) {
        final ElytraBehavior asking = this.behavior;
        // before asking, since a path above the build limit is there at once
        this.state = State.PAUSE;
        // a search that fails completes on the pathfinder's thread, and all of this is the game's
        asking.pathManager.pathToDestination(from).whenCompleteAsync((result, ex) -> {
            if (this.behavior != asking) {
                return; // stopped, or sent somewhere else since. that flight asks for its own path
            }
            if (ex == null) {
                if (this.state == State.PAUSE) { // or it's in the air already
                    this.state = State.GET_TO_JUMP;
                }
            } else {
                onLostControl();
            }
        }, ctx.minecraft()::execute);
    }

    private void destroyBehaviorAsync() {
        ElytraBehavior behavior = this.behavior;
        if (behavior != null) {
            this.behavior = null;
            Baritone.getExecutor().execute(() -> {
                behavior.destroy();
            });
        }
    }

    @Override
    public double priority() {
        return 0; // higher priority than CustomGoalProcess
    }

    @Override
    public String displayName0() {
        return "Elytra - " + this.state.description;
    }

    @Override
    public void repackChunks() {
        if (this.npfContext == null) return;

        ChunkSource chunkProvider = ctx.world().getChunkSource();
        BetterBlockPos playerPos = ctx.playerFeet();

        int playerChunkX = playerPos.getX() >> 4;
        int playerChunkZ = playerPos.getZ() >> 4;

        int minX = playerChunkX - 40;
        int minZ = playerChunkZ - 40;
        int maxX = playerChunkX + 40;
        int maxZ = playerChunkZ + 40;

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                LevelChunk chunk = chunkProvider.getChunk(x, z, false);

                if (chunk != null && !chunk.isEmpty()) {
                    npfContext.queueForPacking(chunk);
                }
            }
        }
    }

    @Override
    public BlockPos currentDestination() {
        return this.behavior != null ? this.behavior.destination : null;
    }

    @Override
    public List<BetterBlockPos> getPath() {
        return this.behavior != null ? behavior.pathManager.getPath() : Collections.emptyList();
    }

    @Override
    public void pathTo(BlockPos destination) {
        NetherPathfinderContext.lookForRoof(ctx);
        if (!isSupportedPos(destination)) {
            throw new IllegalArgumentException("The goal must be within bounds to use elytra flight.");
        }

        if (!NetherPathfinderContext.boundsOf(ctx.world().getWorldBorder()).contains(destination.getX(), destination.getZ())) {
            throw new IllegalArgumentException("The goal is outside the world border.");
        }

        if (ctx.player() != null && !isSupportedPos(ctx.playerFeet())) {
            throw new IllegalArgumentException("The player must be within bounds to use elytra flight.");
        }

        this.badLandingSpots.clear();
        this.noJumpFromWater = false; // that was said about the last flight
        this.hop = new Hop();
        this.cameDownAt = null;
        this.pathTo0(destination, false);
    }

    private void pathTo0(BlockPos destination, boolean appendDestination) {
        if (this.newBehavior(destination, appendDestination)) {
            this.behavior.pathTo();
        }
    }

    private boolean newBehavior(BlockPos destination, boolean appendDestination) {
        if (ctx.player() == null) {
            return false;
        }
        final ElytraBehavior previous = this.behavior;
        final boolean hadFlown = previous != null && this.hasFlown;
        this.onLostControl(false);
        this.hasFlown = hadFlown; // #elytra once more, while it waits to take off again
        this.predictingTerrain = ctx.player().level().dimension() == Level.NETHER && Baritone.settings().elytraPredictTerrain.value;
        this.allowTight = Baritone.settings().elytraAllowTightSpaces.value;
        this.allowAboveBuildLimit = Baritone.settings().elytraAllowAboveBuildLimit.value;
        this.allowAboveRoof = Baritone.settings().elytraAllowAboveRoof.value;
        this.behavior = new ElytraBehavior(this.baritone, this, getNpfContext(), destination, appendDestination);
        if (previous != null) {
            this.behavior.takeInventoryTransactions(previous);
        }

        if (ctx.world() != null) {
            this.repackChunks();
        }
        return true;
    }

    @Override
    public void pathTo(Goal iGoal) {
        NetherPathfinderContext.lookForRoof(ctx);
        final int x;
        final int y;
        final int z;
        if (iGoal instanceof GoalXZ) {
            GoalXZ goal = (GoalXZ) iGoal;
            x = goal.getX();
            // ElytraBehavior will automatically change the destination height depending on if we're above or below the roof
            y = 64;
            z = goal.getZ();
        } else if (iGoal instanceof GoalBlock) {
            GoalBlock goal = (GoalBlock) iGoal;
            x = goal.x;
            y = goal.y;
            z = goal.z;
        } else {
            throw new IllegalArgumentException("The goal must be a GoalXZ or GoalBlock");
        }

        this.pathTo((new BlockPos(x, y, z)));
    }

    private boolean isSupportedPos(BlockPos pos) {
        final boolean isNether = NetherPathfinderContext.isNether(ctx.world());
        final int minY = ctx.world().dimensionType().minY();
        final int maxY = (isNether && !Baritone.settings().elytraAllowAboveRoof.value) ? 127 : Math.min(minY + 384, ctx.world().dimensionType().height() + minY);

        final boolean aboveRoof = Baritone.settings().elytraAllowAboveRoof.value;
        // in a higher world the pathfinder's paths don't get up there, see BuildLimitPathFinder.reachesBuildLimit
        final boolean aboveBuild = Baritone.settings().elytraAllowAboveBuildLimit.value && ctx.world().dimensionType().height() <= 384;

        final boolean enforceMaxY = isNether ? !(aboveRoof && aboveBuild) : !aboveBuild;

        if (pos.getY() < minY) {
            return false;
        }

        return !enforceMaxY || pos.getY() < maxY;
    }

    private boolean shouldLandForSafety() {
        ItemStack chest = ctx.player().getItemBySlot(EquipmentSlot.CHEST);
        if (chest.getItem() != Items.ELYTRA) {
            return true;
        }
        // elytrabehavior swaps to a spare when durability <= minimumDurability, and we fly on. with nothing to swap to,
        // that's only seconds of flight though (an elytra loses one durability a second), and finding a spot and
        // getting down to it takes longer, so land while there is still enough left to make it
        final int durability = chest.getMaxDamage() - chest.getDamageValue();
        if (!hasSpareElytra() && (durability < Baritone.settings().elytraMinimumDurability.value || durability < LANDING_DURABILITY)) {
            return true;
        }

        return countFireworks(Baritone.settings().allowInventory.value) <= Baritone.settings().elytraMinFireworksBeforeLanding.value;
    }

    /**
     * With elytraAllowEmergencyLand off it flies on until nothing is left, so only having nothing left is too little
     */
    private boolean hasTooLittleToTakeOff() {
        if (Baritone.settings().elytraAllowEmergencyLand.value) {
            return shouldLandForSafety();
        }
        final ItemStack chest = ctx.player().getItemBySlot(EquipmentSlot.CHEST);
        if (chest.getItem() != Items.ELYTRA) {
            return true;
        }
        // the last one is what's left of a broken elytra
        return chest.getMaxDamage() - chest.getDamageValue() <= 2 && !hasSpareElytra() || countFireworks(Baritone.settings().allowInventory.value) == 0;
    }

    /**
     * @param mainInventory whether to count the ones that aren't on the hotbar or in the off hand. Without allowInventory
     *                      nothing gets those out
     */
    private int countFireworks(boolean mainInventory) {
        final NonNullList<ItemStack> inv = ctx.player().getInventory().getNonEquipmentItems();
        final ItemStack offhand = ctx.player().getOffhandItem();
        int qty = ElytraBehavior.isFireworks(offhand) ? offhand.getCount() : 0;
        for (int i = 0; i < (mainInventory ? 36 : 9); i++) {
            if (ElytraBehavior.isFireworks(inv.get(i))) {
                qty += inv.get(i).getCount();
            }
        }
        return qty;
    }

    private void logFireworksOutOfReach() {
        final int fireworks = countFireworks(Baritone.settings().allowInventory.value);
        final int outOfReach = countFireworks(true) - fireworks;
        if (outOfReach > 0 && fireworks <= Baritone.settings().elytraMinFireworksBeforeLanding.value) {
            logDirect("There are " + outOfReach + " more fireworks in the inventory. With allowInventory on, I could use those as well");
        }
    }

    private boolean hasSpareElytra() {
        if (!Baritone.settings().elytraAutoSwap.value) {
            return false;
        }
        // one elytrabehavior would swap to, with enough on it to land after. while it swaps, the spare is on the cursor
        final int minimum = Math.max(Baritone.settings().elytraMinimumDurability.value + 1, LANDING_DURABILITY);
        final List<ItemStack> stacks = new ArrayList<>(ctx.player().getInventory().getNonEquipmentItems());
        if (this.behavior != null && this.behavior.isMovingItems()) {
            stacks.add(ctx.player().containerMenu.getCarried());
        }
        for (ItemStack stack : stacks) {
            if (stack.getItem() == Items.ELYTRA && stack.getMaxDamage() - stack.getDamageValue() >= minimum) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isLoaded() {
        return true;
    }

    @Override
    public boolean isSafeToCancel() {
        return !this.isActive() || this.waitingOnGround || !(this.state == State.FLYING || this.state == State.START_FLYING);
    }

    public enum State {
        LOCATE_JUMP("Finding spot to jump off"),
        PAUSE("Waiting for elytra path"),
        GET_TO_JUMP("Walking to takeoff"),
        START_FLYING("Begin flying"),
        FLYING("Flying"),
        LANDING("Landing");

        public final String description;

        State(String desc) {
            this.description = desc;
        }
    }

    @Override
    public void onRenderPass(RenderEvent event) {
        if (this.behavior != null) this.behavior.onRenderPass(event);
    }

    @Override
    public void onWorldEvent(WorldEvent event) {
        if (event.getWorld() != null && event.getState() == EventState.POST) {
            // Exiting the world, just destroy
            destroyBehaviorAsync();
            // it holds the terrain of the world we were in, and counts heights from the bottom of that one
            destroyNpfContextAsync();
        }
    }

    @Override
    public void onChunkEvent(ChunkEvent event) {
        if (event.isPostPopulate()) {
            this.landingSearchRest.end();
        }
        if (this.behavior != null) this.behavior.onChunkEvent(event);
    }

    @Override
    public void onBlockChange(BlockChangeEvent event) {
        if (this.behavior != null) this.behavior.onBlockChange(event);
    }

    @Override
    public void onReceivePacket(PacketEvent event) {
        if (this.behavior != null) this.behavior.onReceivePacket(event);
    }

    @Override
    public void onPostTick(TickEvent event) {
        IBaritoneProcess procThisTick = baritone.getPathingControlManager().mostRecentInControl().orElse(null);
        if (this.behavior != null && procThisTick == this) this.behavior.onPostTick(event);
        if (this.waitingOnGround && procThisTick != null && procThisTick != this && !procThisTick.isTemporary()) {
            this.onLostControl(); // the player wants something else now
        }
    }

    /**
     * Down to the lava of the nether, or further. From there on it takes a drop of its own: standing right at the level
     * that we want to get to, no way would ever be looked for, and nobody would hear of it
     */
    static final class GoalWayDown extends GoalYLevel {

        private static final int LAVA_LEVEL = 31;

        GoalWayDown(int feetY) {
            super(feetY > LAVA_LEVEL ? LAVA_LEVEL : feetY - MIN_TAKEOFF_FALL);
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return y <= this.level;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return super.heuristic(x, Math.max(y, this.level), z);
        }
    }

    /**
     * Custom calculation context which makes the player fall into lava
     */
    public static final class WalkOffCalculationContext extends OnlyWalkCalculationContext {

        public WalkOffCalculationContext(IBaritone baritone) {
            super(baritone);
            this.allowFallIntoLava = true;
            this.minFallHeight = MIN_TAKEOFF_FALL;
            this.maxFallHeightNoWater = 10000;
        }
    }

    /**
     * Breaks and places nothing on the way
     */
    private static class OnlyWalkCalculationContext extends CalculationContext {

        private OnlyWalkCalculationContext(IBaritone baritone) {
            super(baritone, true);
        }

        @Override
        public double costOfPlacingAt(int x, int y, int z, BlockState current) {
            return COST_INF;
        }

        @Override
        public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
            return COST_INF;
        }

        @Override
        public double placeBucketCost() {
            return COST_INF;
        }
    }

    private static boolean isInBounds(Level dim, BlockPos pos) {
        DimensionType dimType = dim.dimensionType();
        int minY = dimType.minY();
        int maxY = (NetherPathfinderContext.isNether(dim) && !Baritone.settings().elytraAllowAboveRoof.value) ? 127 : Math.min(minY + 384, dimType.height() + minY);
        return pos.getY() >= minY && pos.getY() < maxY;
    }

    /**
     * Ground to come down on: anything solid that fills its block, so that it's the same whether that's a meadow, a cave
     * or somebody's floor, but for what hurts, gives way or has something dangerous living in it
     */
    private boolean isSafeBlock(BlockPos pos) {
        final BlockState state = blockState(pos);
        final Block block = state.getBlock();
        if (block instanceof AirBlock) {
            return false; // that's what it mostly gets asked about
        }
        if (block == Blocks.SNOW) {
            return !isDecaying(blockState(pos.below()));
        }
        if (block == Blocks.NETHER_BRICKS) {
            return Baritone.settings().elytraAllowLandOnNetherFortress.value;
        }
        if (block == Blocks.SOUL_SAND || block == Blocks.MUD || block == Blocks.DIRT_PATH) {
            return true; // a bit lower than a whole block
        }
        if (block == Blocks.MAGMA_BLOCK || block == Blocks.SLIME_BLOCK || block == Blocks.FROSTED_ICE
                || block == Blocks.SCULK || block == Blocks.REINFORCED_DEEPSLATE // the warden's
                || block == Blocks.PURPUR_BLOCK || block == Blocks.PURPUR_PILLAR || block == Blocks.END_STONE_BRICKS) { // the shulkers'
            return false;
        }
        return !state.hasBlockEntity() && !isDecaying(state) && state.isCollisionShapeFullBlock(ctx.world(), pos);
    }

    // leaves with no tree left to hold them, which are gone any moment
    private static boolean isDecaying(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.DISTANCE) == LeavesBlock.DECAY_DISTANCE;
    }

    // up on a tree or a huge fungus. that's better than nowhere, but there's no way on from there on foot
    private static boolean isTreetop(BlockState state) {
        final Block block = state.getBlock();
        return block instanceof LeavesBlock || block == Blocks.NETHER_WART_BLOCK || block == Blocks.WARPED_WART_BLOCK || block == Blocks.SHROOMLIGHT
                || block == Blocks.RED_MUSHROOM_BLOCK || block == Blocks.BROWN_MUSHROOM_BLOCK;
    }

    private boolean hurtsToTouch(BlockState state) {
        final Block block = state.getBlock();
        return isHot(block) || state.getFluidState().is(FluidTags.LAVA) || block == Blocks.CACTUS || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.WITHER_ROSE || block == Blocks.POWDER_SNOW || block == Blocks.POINTED_DRIPSTONE;
    }

    private BlockState blockState(BlockPos pos) {
        return this.landingTerrain != null ? this.landingTerrain.getBlockState(pos) : ctx.world().getBlockState(pos);
    }

    private boolean isAtEdge(BlockPos pos) {
        return !isSafeBlock(pos.north())
                || !isSafeBlock(pos.south())
                || !isSafeBlock(pos.east())
                || !isSafeBlock(pos.west())
                // corners
                || !isSafeBlock(pos.north().west())
                || !isSafeBlock(pos.north().east())
                || !isSafeBlock(pos.south().west())
                || !isSafeBlock(pos.south().east());
    }

    private boolean isColumnAir(BlockPos landingSpot, int minHeight) {
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos(landingSpot.getX(), landingSpot.getY(), landingSpot.getZ());
        final int maxY = mut.getY() + minHeight;
        for (int y = mut.getY() + 1; y <= maxY; y++) {
            mut.set(mut.getX(), y, mut.getZ());
            if (!(blockState(mut).getBlock() instanceof AirBlock)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasAirBubble(BlockPos pos) {
        final int radius = 4; // Half of the full width, rounded down, as we're counting blocks in each direction from the center
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    mut.set(pos.getX() + x, pos.getY() + y, pos.getZ() + z);
                    if (!(blockState(mut).getBlock() instanceof AirBlock)) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    /**
     * Whether there is something right beside the block we're landing on that would hurt. We don't always come down in
     * the middle of it, and fire a block away is close enough to touch then. Grass or a low wall there is no harm
     */
    private boolean isBesideDanger(BlockPos ground) {
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        for (int y = 1; y < LANDING_CIRCLE_MIN_HEIGHT; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    mut.set(ground.getX() + x, ground.getY() + y, ground.getZ() + z);
                    if (MovementHelper.avoidWalkingInto(blockState(mut))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Whether there is room to circle down the landing column from the air bubble at its top to the ground, as wide
     * as the bubble all the way down, but for the last {@link #LANDING_CIRCLE_MIN_HEIGHT} blocks.
     *
     * @param ground The block we're landing on
     * @param top    The center of the air bubble at the top of the column
     */
    private boolean hasRoomToCircleDown(BlockPos ground, BlockPos top) {
        if (this.isBesideDanger(ground)) {
            return false;
        }
        final int radius = LANDING_CIRCLE_RADIUS;
        final FlightBounds border = NetherPathfinderContext.boundsOf(ctx.world().getWorldBorder());
        final Vec3 player = ctx.player().position();
        // from outside there is nothing in the way
        if (border.contains(player.x, player.z, player.x, player.z)
                && !border.contains(ground.getX() - radius, ground.getZ() - radius, ground.getX() + radius + 1, ground.getZ() + radius + 1)) {
            return false;
        }
        final int maxY = top.getY() - radius - 1; // hasAirBubble has checked the rest
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        // from the bottom up, as that's where the floor's bumps and the cave walls are
        for (int y = ground.getY() + LANDING_CIRCLE_MIN_HEIGHT; y <= maxY; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    mut.set(ground.getX() + x, y, ground.getZ() + z);
                    if (!(blockState(mut).getBlock() instanceof AirBlock)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private BetterBlockPos checkLandingSpot(BlockPos pos, LongOpenHashSet checkedSpots) {
        BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos(pos.getX(), pos.getY(), pos.getZ());
        while (mut.getY() >= ctx.world().dimensionType().minY()) {
            if (checkedSpots.contains(mut.asLong())) {
                return null;
            }
            checkedSpots.add(mut.asLong());
            Block block = blockState(mut).getBlock();

            if (isSafeBlock(mut)) {
                if (!isAtEdge(mut)) {
                    return new BetterBlockPos(mut);
                }
                return null;
            } else if (!(block instanceof AirBlock)) {
                return null;
            }
            mut.set(mut.getX(), mut.getY() - 1, mut.getZ());
        }
        return null; // void
    }

    private BetterBlockPos findSafeLandingSpot(BetterBlockPos start, BetterBlockPos nearestPathNode, BetterBlockPos pathEnd, boolean nearPlayer) {
        final boolean useHeightmap = ctx.player().getY() > ctx.world().getHeight(Heightmap.Types.MOTION_BLOCKING, start.getX(), start.getZ());
        if (this.landingSearchRest.isResting(useHeightmap, nearPlayer)) {
            return null;
        }
        if (this.landingSearchState == null || !this.landingSearchState.isCompatible(start, useHeightmap, nearPlayer)) {
            if (this.landingSearchState != null && nearPlayer && this.landingSearchState.nearPlayer && this.landingSearchState.useHeightmap == useHeightmap) {
                // we've flown on before it was done, and so on for as long as there's something wrong with every spot. so take that
                final BetterBlockPos spot = this.landingSearchState.takeBestFlawed();
                if (spot != null) {
                    this.landingSearchState = null;
                    return spot;
                }
            }
            // in an emergency, land near where we are instead of near the goal
            this.landingSearchState = new LandingSearchState(start, nearestPathNode, pathEnd, nearPlayer ? start : this.behavior.destination, useHeightmap, nearPlayer);
        } else {
            this.landingSearchState.updateStartPosition(start);
            this.landingSearchState.updateStartPosition(nearestPathNode);
        }

        final long before = System.nanoTime();
        BetterBlockPos landingSpot = this.landingSearchState.advance();
        this.landingSearchState.nanos += System.nanoTime() - before;
        // a spot we can't get to is skipped and the search goes on from where it was
        if (this.landingSearchState.exhausted) {
            this.landingSearchRest.foundNothing(useHeightmap, nearPlayer, this.landingSearchState.nanos);
            if (this.badLandingSpots.foundNothingElse(System.nanoTime())) {
                this.landingSearchRest.end(); // those are worth a look right away
            }
            this.landingSearchState = null;
        }
        return landingSpot;
    }

    private boolean isChunkLoaded(BetterBlockPos pos) {
        return ctx.world().getChunkSource().hasChunk(pos.x >> 4, pos.z >> 4);
    }

    // the least of them first
    private enum Flaw {
        /** On a tree, or beside somebody's field */
        TREADS_ON_SOMETHING(FURTHER_FOR_OPEN_GROUND),
        /** Fire or the like where he touches down if he misses the middle */
        DANGER_AROUND(FURTHER_FOR_SAFETY),
        LAVA_FLOWS(FURTHER_FOR_SAFETY);

        /** How much further away a better spot may be */
        private final int further;

        Flaw(int further) {
            this.further = further;
        }
    }

    private record FlawedSpot(BetterBlockPos top, int column, double distance, Flaw flaw) {}

    private final class LandingSearchState {
        private final BetterBlockPos origin;
        private final boolean useHeightmap;
        private final boolean nearPlayer;
        private final LandingQueue queue;
        private final LongOpenHashSet visited = new LongOpenHashSet();
        private final LongOpenHashSet checkedPositions = new LongOpenHashSet();
        private final Long2BooleanOpenHashMap flyable = new Long2BooleanOpenHashMap();
        private final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        // the elytra pathfinder only flies through cubes this wide that are all air
        private final int cubeShift = Baritone.settings().elytraAllowTightSpaces.value ? 1 : 2;
        private boolean exhausted;
        private long nanos; // spent on it so far
        // whether the search spreads out from where the player is, rather than from the goal
        private final boolean aroundOrigin;
        // whether it passed over a position because its chunk wasn't loaded yet
        private boolean skippedUnloaded;
        private BetterBlockPos unloaded; // the nearest of those
        private double unloadedDistance = Double.MAX_VALUE;
        // spots with something wrong with them, for when there's no better one nearby. the nearest first, and all of them:
        // often there's no way to the first only because the land around it has just come in
        private final Map<Flaw, Deque<FlawedSpot>> flawed = new EnumMap<>(Flaw.class);
        private FlawedSpot bestFlawed;
        private final BetterBlockPos target;
        private final Long2ObjectOpenHashMap<int[]> lava = new Long2ObjectOpenHashMap<>(); // by chunk, see looseLava
        private final Long2IntOpenHashMap bastionBricks = new Long2IntOpenHashMap(); // by chunk section

        private LandingSearchState(BetterBlockPos origin, BetterBlockPos nearestPathNode, BetterBlockPos pathEnd, BetterBlockPos dest, boolean useHeightmap, boolean nearPlayer) {
            this.origin = origin;
            this.useHeightmap = useHeightmap;
            this.nearPlayer = nearPlayer;

            // the goal is still the place to look around when its chunk is yet to come, unless we only got to a dead end
            final BetterBlockPos target = nearPlayer || isChunkLoaded(dest) || !endsShort(pathEnd) ? dest : origin;
            this.target = target;
            this.aroundOrigin = target.equals(origin);
            this.queue = new LandingQueue(target.x, target.z);
            // the goal itself is often inside the ground (#goal x z in the nether), and the underground search only
            // spreads out from air. so also start from the path and from where we are, which are air we can fly in,
            // or the search ran out at once and started over every tick without ever finding anything. underground,
            // don't start from the goal at all: it can be in a cave we can't fly into
            final BetterBlockPos[] starts = useHeightmap
                    ? new BetterBlockPos[]{target, pathEnd, nearestPathNode, origin}
                    : new BetterBlockPos[]{pathEnd, nearestPathNode, origin};
            for (BetterBlockPos start : starts) {
                this.visit(start.x, start.y, start.z);
            }
        }

        private void visit(int x, int y, int z) {
            if (this.visited.add(BlockPos.asLong(x, y, z))) {
                this.queue.add(x, y, z);
            }
        }

        private boolean isCompatible(BetterBlockPos start, boolean useHeightmap, boolean nearPlayer) {
            // Restart if we've moved more than a chunk so the priority adjusts and newly loaded chunks get revisited.
            // But only if either of those can happen: at flying speed that is a restart every ten ticks, and a search
            // that needs longer than that never finished until the player was circling the end of the path
            return this.useHeightmap == useHeightmap && this.nearPlayer == nearPlayer
                    && (this.origin.distanceSq(start) <= (16 * 16) || (!this.aroundOrigin && !this.skippedUnloaded));
        }

        private void updateStartPosition(BetterBlockPos start) {
            this.visit(start.x, start.y, start.z);
        }

        private BetterBlockPos advance() {
            final long deadline = System.nanoTime() + LANDING_SEARCH_BUDGET_NANOS;
            landingTerrain = new LandingTerrain(ctx.world());
            try {
                while (!this.queue.isEmpty()) {
                    if (System.nanoTime() >= deadline) {
                        return null;
                    }
                    final long next = this.queue.poll();
                    final int x = BlockPos.getX(next);
                    final int z = BlockPos.getZ(next);
                    final double distance = Math.hypot(x - this.target.x, z - this.target.z);
                    if (this.bestFlawed != null && distance > this.bestFlawed.distance + this.bestFlawed.flaw.further) {
                        this.visited.remove(next); // for when that spot is refused
                        this.visit(x, BlockPos.getY(next), z);
                        final BetterBlockPos spot = this.takeBestFlawed();
                        if (spot != null) {
                            return spot;
                        }
                        continue;
                    }
                    if (!landingTerrain.isLoaded(x >> 4, z >> 4)) {
                        this.skippedUnloaded = true;
                        if (distance < this.unloadedDistance) {
                            this.unloadedDistance = distance;
                            this.unloaded = new BetterBlockPos(x, BlockPos.getY(next), z);
                        }
                        continue;
                    }
                    BetterBlockPos landing = this.useHeightmap ? this.advanceHeightmap(x, z) : this.advanceUnderground(x, BlockPos.getY(next), z);
                    if (landing != null) {
                        return landing;
                    }
                }
            } finally {
                landingTerrain = null; // the blocks can change until we're here again
            }
            final BetterBlockPos spot = this.takeBestFlawed();
            this.exhausted = spot == null;
            return spot;
        }

        private boolean mayBeNearer(BetterBlockPos spot) {
            return Math.hypot(spot.x - this.target.x, spot.z - this.target.z) > this.unloadedDistance + FURTHER_THAN_UNKNOWN_LAND;
        }

        private BetterBlockPos advanceUnderground(int x, int y, int z) {
            // only spread through space the elytra pathfinder can fly through, starting from where it has flown, so
            // that it can get to any spot found here. a spot found by looking down a column from here could be in a
            // cave below that is only joined to ours by a gap too small to fly through, so pos itself has to be the spot
            final BlockPos.MutableBlockPos mut = this.mut.set(x, y, z);
            if (!this.canFlyThrough(x, y, z) || !isInBounds(ctx.world(), mut)) {
                return null;
            }
            this.visit(x, y, z - 1);
            this.visit(x + 1, y, z);
            this.visit(x, y, z + 1);
            this.visit(x - 1, y, z);
            this.visit(x, y + 1, z);
            this.visit(x, y - 1, z);

            if (!isSafeBlock(mut.setY(y - SHORT_LANDING_COLUMN_HEIGHT))) {
                return null; // nearly always
            }
            final BetterBlockPos pos = new BetterBlockPos(x, y, z);
            final BetterBlockPos ground = pos.below(SHORT_LANDING_COLUMN_HEIGHT);
            if (!isAtEdge(ground) && isColumnAir(ground, SHORT_LANDING_COLUMN_HEIGHT) && hasAirBubble(pos) && hasRoomToCircleDown(ground, pos) && !this.isAtBastion(ground) && !badLandingSpots.contains(pos)) {
                return this.unlessFlawed(ground, pos, SHORT_LANDING_COLUMN_HEIGHT);
            }
            return null;
        }

        /**
         * Whether lava near the spot, higher than its ground, may flow onto it. From a spring in the roof it falls and
         * then runs down whatever steps there are, so it gets further than over flat ground
         */
        private boolean canLavaFlowTo(BetterBlockPos ground) {
            final int reach = ctx.world().dimensionType().ultraWarm() ? 12 : 6;
            for (int x = ground.x - reach; x <= ground.x + reach; x++) {
                final int left = reach - Math.abs(x - ground.x);
                for (int z = ground.z - left; z <= ground.z + left; z++) {
                    final int[] lava = this.lava.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), key -> {
                        final int[] found = landingTerrain.looseLava(ChunkPos.getX(key), ChunkPos.getZ(key));
                        return found == null ? NO_LAVA : found;
                    });
                    if (lava != NO_LAVA && lava[(x & 15) * 16 + (z & 15)] > ground.y) {
                        return true;
                    }
                }
            }
            return false;
        }

        private BetterBlockPos takeBestFlawed() {
            while (this.bestFlawed != null) {
                final FlawedSpot spot = this.flawed.get(this.bestFlawed.flaw).poll();
                this.bestFlawed = this.flawed.values().stream().map(Deque::peek).filter(Objects::nonNull).findFirst().orElse(null);
                if (!badLandingSpots.contains(spot.top)) {
                    landingColumnHeight = spot.column;
                    return spot.top;
                }
            }
            return null;
        }

        /**
         * Whether this is in a bastion or right outside of one, where the piglin brutes attack on sight. A ruined portal
         * has a few of the same bricks
         */
        private boolean isAtBastion(BetterBlockPos ground) {
            if (!NetherPathfinderContext.isNether(ctx.world())) {
                return false;
            }
            int bricks = 0;
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        bricks += this.bastionBricks.computeIfAbsent(SectionPos.asLong((ground.x >> 4) + x, (ground.y >> 4) + y, (ground.z >> 4) + z),
                                key -> landingTerrain.count(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key), Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS));
                    }
                }
            }
            return bricks >= BASTION_BRICKS;
        }

        /**
         * What's wrong with a spot that would do otherwise, or null if nothing is
         */
        private Flaw flawOf(BetterBlockPos ground) {
            if (this.canLavaFlowTo(ground)) {
                return Flaw.LAVA_FLOWS;
            }
            boolean treads = false;
            final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
            for (int x = -LANDING_DRIFT; x <= LANDING_DRIFT; x++) {
                for (int z = -LANDING_DRIFT; z <= LANDING_DRIFT; z++) {
                    if (x * x + z * z > LANDING_DRIFT * LANDING_DRIFT) {
                        continue;
                    }
                    for (int y = -LANDING_DRIFT_DOWN; y < SHORT_LANDING_COLUMN_HEIGHT; y++) {
                        final BlockState state = blockState(mut.set(ground.x + x, ground.y + y, ground.z + z));
                        if (state.isAir()) {
                            continue;
                        }
                        treads |= state.is(Blocks.FARMLAND) || y == 0 && Math.abs(x) <= 1 && Math.abs(z) <= 1 && this.isOnTreetop(state, mut);
                        if (hurtsToTouch(state) && !blockState(mut.move(0, 1, 0)).isSolidRender()) {
                            return Flaw.DANGER_AROUND;
                        }
                    }
                }
            }
            return treads ? Flaw.TREADS_ON_SOMETHING : null;
        }

        private boolean isOnTreetop(BlockState state, BlockPos pos) {
            return isTreetop(state.getBlock() == Blocks.SNOW ? blockState(pos.below()) : state);
        }

        /**
         * The spot, or null to look on because there's something wrong with it. If there's nothing better nearby the
         * nearest of those with the least wrong is it
         */
        private BetterBlockPos unlessFlawed(BetterBlockPos ground, BetterBlockPos top, int column) {
            final Flaw flaw = this.flawOf(ground);
            if (flaw != null) {
                final FlawedSpot spot = new FlawedSpot(top, column, Math.hypot(top.x - this.target.x, top.z - this.target.z), flaw);
                this.flawed.computeIfAbsent(flaw, key -> new ArrayDeque<>()).add(spot);
                if (this.bestFlawed == null || flaw.compareTo(this.bestFlawed.flaw) < 0) {
                    this.bestFlawed = spot;
                }
                return null;
            }
            landingColumnHeight = column;
            return top;
        }

        private boolean canFlyThrough(int posX, int posY, int posZ) {
            final int cx = posX >> this.cubeShift, cy = posY >> this.cubeShift, cz = posZ >> this.cubeShift;
            final long key = BetterBlockPos.longHash(cx, cy, cz);
            if (this.flyable.containsKey(key)) {
                return this.flyable.get(key);
            }
            final int width = 1 << this.cubeShift;
            final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
            boolean air = true;
            for (int x = 0; x < width && air; x++) {
                for (int y = 0; y < width && air; y++) {
                    for (int z = 0; z < width && air; z++) {
                        mut.set((cx << this.cubeShift) + x, (cy << this.cubeShift) + y, (cz << this.cubeShift) + z);
                        air = blockState(mut).getBlock() instanceof AirBlock;
                    }
                }
            }
            this.flyable.put(key, air);
            return air;
        }

        private BetterBlockPos advanceHeightmap(int x, int z) {
            int height = ctx.world().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BetterBlockPos pos = new BetterBlockPos(x, height + 1, z);
            if (isInBounds(ctx.world(), pos) && blockState(pos).getBlock() instanceof AirBlock) {
                this.visit(pos.x, pos.y, pos.z - 1);
                this.visit(pos.x + 1, pos.y, pos.z);
                this.visit(pos.x, pos.y, pos.z + 1);
                this.visit(pos.x - 1, pos.y, pos.z);
                BetterBlockPos actualLandingSpot = checkLandingSpot(pos, this.checkedPositions);
                if (actualLandingSpot != null) {
                    final int column = ctx.playerFeet().y - actualLandingSpot.y < LONG_LANDING_COLUMN_HEIGHT ? SHORT_LANDING_COLUMN_HEIGHT : LONG_LANDING_COLUMN_HEIGHT;
                    final BetterBlockPos top = actualLandingSpot.above(column);
                    if (hasAirBubble(top) && hasRoomToCircleDown(actualLandingSpot, top) && !this.isAtBastion(actualLandingSpot) && !badLandingSpots.contains(top)) {
                        return this.unlessFlawed(actualLandingSpot, top, column);
                    }
                }
            }
            return null;
        }
    }

    private NetherPathfinderContext getNpfContext() {
        if(this.npfContext == null) {
            npfSema.acquireUninterruptibly();
            this.npfContext = new NetherPathfinderContext(
                    Baritone.settings().elytraNetherSeed.value,
                    Baritone.settings().elytraUseCache.value ? baritone.getWorldProvider().getCurrentWorld().directory.resolve("cache") : null,
                    ctx.world()
            );
        }
        return this.npfContext;
    }

    private void destroyNpfContextAsync() {
        NetherPathfinderContext npf = this.npfContext;
        if (npf != null) {
            this.npfContext = null;
            Baritone.getExecutor().execute(() -> {
                npf.destroy();
                npfSema.release();
            });
        }
    }
}
