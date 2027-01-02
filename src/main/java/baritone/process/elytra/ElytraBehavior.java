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

package baritone.process.elytra;

import baritone.Baritone;
import baritone.api.Settings;
import baritone.api.behavior.look.IAimProcessor;
import baritone.api.behavior.look.ITickableAimProcessor;
import baritone.api.event.events.*;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementHelper;
import baritone.process.ElytraProcess;
import baritone.process.elytra.pathfinder.FlightBounds;
import baritone.utils.BlockStateInterface;
import baritone.utils.IRenderer;
import baritone.utils.PathRenderer;
import baritone.utils.accessor.IFireworkRocketEntity;
import com.mojang.blaze3d.vertex.BufferBuilder;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.floats.FloatIterator;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.*;
import java.util.List;
import java.util.Queue;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static baritone.utils.BaritoneMath.fastCeil;
import static baritone.utils.BaritoneMath.fastFloor;

public final class ElytraBehavior implements Helper {
    private final Baritone baritone;
    private final IPlayerContext ctx;

    // Render stuff
    private final List<Pair<Vec3, Vec3>> clearLines;
    private final List<Pair<Vec3, Vec3>> blockedLines;
    private List<Vec3> simulationLine;
    private BlockPos aimPos;
    private List<BetterBlockPos> visiblePath;

    // :sunglasses:
    public NetherPathfinderContext npfContext;
    public IElytraPathFinder pathFinder;

    public final PathManager pathManager;
    private final ElytraProcess process;

    /**
     * Remaining cool-down ticks between firework usage
     */
    private int remainingFireworkTicks;

    /**
     * Remaining ticks to wait for the server's answer to the last firework. While it hangs or is far away nothing shows
     * that one was used, and all that are used until then go off at once
     */
    private int unansweredFireworkTicks;
    private static final int FIREWORK_ANSWER_TICKS = 60;

    /**
     * Ticks since the server sent anything at all. It says what time it is every second, so much more than that means that
     * it hangs
     */
    private volatile int silentTicks;
    private static final int SILENT_TICKS = 40;

    /**
     * Remaining cool-down ticks after the player's position and rotation are reset by the server
     */
    private int remainingSetBackTicks;

    public boolean landingMode;

    /**
     * The most recent minimum number of firework boost ticks, equivalent to {@code 10 * (1 + Flight)}
     * <p>
     * Updated every time a firework is automatically used
     */
    private int minimumBoostTicks;

    /**
     * How fast the server's copy of the player is after a firework was used, or {@code null} once the player is as fast.
     * It is pushed from the tick on in which the server hears of the firework, the player only when the answer is here
     */
    private Vec3 pushedMotion;
    private int ticksSinceAnswer;
    // every tick of a firework takes away half of what the two differ by
    private static final int CATCH_UP_TICKS = 5;

    private boolean deployedFireworkLastTick;
    private final int[] nextTickBoostCounter;

    private BlockStateInterface bsi;
    public final BetterBlockPos destination;
    private final boolean appendDestination;

    private final ExecutorService solverExecutor;
    private Future<Solution> solver;
    private Solution pendingSolution;
    // The rotation of the last solution, to hold on a tick that has none
    private Rotation lastRotation;
    // Where the last solution would look on the ticks after it, see followTicks
    private List<Rotation> plan = Collections.emptyList();
    // For how many ticks in a row it hasn't turned around for what it has just passed
    private int turnPutOff;
    private boolean solveNextTick;

    private long timeLastCacheCull = 0L;

    // auto swap
    private int invTickCountdown = 0;
    private final Queue<Runnable> invTransactionQueue = new LinkedList<>();

    public ElytraBehavior(Baritone baritone, ElytraProcess process, NetherPathfinderContext npf, BlockPos destination, boolean appendDestination) {
        this.baritone = baritone;
        this.ctx = baritone.getPlayerContext();
        this.clearLines = new CopyOnWriteArrayList<>();
        this.blockedLines = new CopyOnWriteArrayList<>();
        this.pathManager = this.new PathManager();
        this.process = process;
        this.destination = new BetterBlockPos(destination);
        this.appendDestination = appendDestination;
        this.solverExecutor = Executors.newSingleThreadExecutor();
        this.nextTickBoostCounter = new int[2];

        this.npfContext = npf;

        final boolean aboveBuildLimit = Baritone.settings().elytraAllowAboveBuildLimit.value
                && (Baritone.settings().elytraAllowAboveRoof.value || !NetherPathfinderContext.isNether(ctx.world()))
                && BuildLimitPathFinder.reachesBuildLimit(npfContext, ctx.world());
        this.pathFinder = aboveBuildLimit ? new BuildLimitPathFinder(ctx, npfContext) : npfContext;
    }

    private static final int MIN_CACHE_CULL_DISTANCE = 1024; // the corner of 32 chunks view distance is at 724

    private static final long SEGMENT_RETRY_DELAY_NANOS = TimeUnit.SECONDS.toNanos(1);
    // no flight strays this far from its path by itself
    private static final double LOST_DISTANCE = 192;
    private static final double NEAR_GOAL_DISTANCE = 192;

    public final class PathManager {

        public NetherPath path;
        private boolean completePath;
        private boolean recalculating;
        // where the last next segment failed to start from, and when to try from there again. a search that fails
        // there fails the same way until the chunks around change (the goal can be in a pocket of air we can't reach,
        // which it floods for 300ms before giving up), so asking again every tick is just chat spam and a busy core
        private volatile BetterBlockPos failedSegmentStart;
        private volatile long retryFailedSegmentAt;
        // set when there is no path at all because the search for the first one failed, see retryFirstPath
        private volatile boolean firstPathFailed;
        private volatile long retryFirstPathAt;

        private int maxPlayerNear;
        private int ticksNearUnchanged;
        // like ticksNearUnchanged, but asking for a new segment or touching the ground doesn't start it over
        private int ticksWithoutProgress;
        private long saidRecomputeFailedAt;
        // see lookFromHereWhenLost
        private boolean lost;
        private long lookFromHereAt = System.nanoTime();
        private int playerNear;
        // see setLastPath
        private boolean lastPath;

        public PathManager() {
            // lol imagine initializing fields normally
            this.clear();
        }

        public void tick() {
            // Recalculate closest path node
            this.updatePlayerNear();
            final int prevMaxNear = this.maxPlayerNear;
            this.maxPlayerNear = Math.max(this.maxPlayerNear, this.playerNear);

            if (this.maxPlayerNear == prevMaxNear && ctx.player().isFallFlying()) {
                this.ticksNearUnchanged++;
                this.ticksWithoutProgress++;
            } else {
                this.ticksNearUnchanged = 0;
                // only getting further along the path is progress: not the first node of a path that was just
                // swapped in, and not standing on the ground for a moment
                if (this.maxPlayerNear > prevMaxNear && prevMaxNear > 0) {
                    this.ticksWithoutProgress = 0;
                }
            }

            if (this.lastPath) {
                return;
            }
            if (this.lookFromHereWhenLost()) {
                return;
            }

            int minY = ctx.world().dimensionType().minY();
            int y = ctx.playerFeet().y;

            npfContext.acquireReadLock();
            try {
                // Obstacles are more important than an incomplete path, handle those first.
                this.pathfindAroundObstacles();
            } finally {
                npfContext.releaseReadLock();
            }
            this.attemptNextSegment();

        }

        public CompletableFuture<Void> pathToDestination() {
            return this.pathToDestination(ctx.playerFeet());
        }

        public CompletableFuture<Void> pathToDestination(final BlockPos from) {
            final long start = System.nanoTime();
            final boolean again = this.firstPathFailed;
            this.firstPathFailed = false;
            return this.path0(from, destinationFixed(), UnaryOperator.identity())
                    .thenRun(() -> {
                        final double distance = this.path.get(0).distanceTo(this.path.get(this.path.size() - 1));
                        if (this.completePath) {
                            logVerbose(String.format("Computed path (%.1f blocks in %.4f seconds)", distance, (System.nanoTime() - start) / 1e9d));
                        } else {
                            logVerbose(String.format("Computed segment (Next %.1f blocks in %.4f seconds)", distance, (System.nanoTime() - start) / 1e9d));
                        }
                    })
                    .whenComplete((result, ex) -> {
                        this.recalculating = false;
                        if (ex != null) {
                            final Throwable cause = ex.getCause();
                            if (cause instanceof PathCalculationException) {
                                this.retryFirstPathAt = System.nanoTime() + SEGMENT_RETRY_DELAY_NANOS;
                                this.firstPathFailed = true;
                                if (again) {
                                    logVerbose("Failed to compute path to destination again");
                                } else {
                                    logDirect("Failed to compute path to destination");
                                }
                            } else {
                                logUnhandledException(cause);
                            }
                        }
                    });
        }

        /**
         * The server can put the player somewhere else altogether, and the path stays where it was: with a home or a
         * warp, or because it had something to say about where they are. Nothing else here asks for another one then. The
         * chunks around the old one aren't there any more, which looks like they aren't there yet.
         *
         * @return Whether the path is somewhere else
         */
        private boolean lookFromHereWhenLost() {
            final BetterBlockPos nearest = this.path.get(this.playerNear);
            final BetterBlockPos feet = ctx.playerFeet();
            // not the height: a path above the build limit is that far above somebody who fell off it
            final double x = nearest.x - feet.x;
            final double z = nearest.z - feet.z;
            if (process.state == ElytraProcess.State.LANDING || process.state == ElytraProcess.State.GET_TO_JUMP || process.state == ElytraProcess.State.PAUSE
                    || x * x + z * z < LOST_DISTANCE * LOST_DISTANCE) {
                this.lost = false;
                return false;
            }
            if (!this.recalculating && System.nanoTime() - this.lookFromHereAt >= 0) {
                this.lookFromHereAt = System.nanoTime() + SEGMENT_RETRY_DELAY_NANOS;
                if (!this.lost) {
                    logDirect("A long way off the path, looking for a new one from here");
                    this.lost = true;
                }
                this.recalculating = true;
                this.pathToDestination();
            }
            return true;
        }

        /**
         * With no path, nothing else here would ever ask for one, and the player would open the elytra and glide into
         * the ground. The first search can fail in a narrow place that they have flown or walked out of since.
         */
        private void retryFirstPath() {
            if (this.firstPathFailed && ctx.player().isFallFlying() && System.nanoTime() - this.retryFirstPathAt >= 0) {
                this.pathToDestination();
            }
        }

        public CompletableFuture<Void> pathRecalcSegment(final OptionalInt upToIncl) {
            if (this.recalculating) {
                throw new IllegalStateException("already recalculating");
            }

            this.recalculating = true;
            final List<BetterBlockPos> after = upToIncl.isPresent() ? this.path.subList(upToIncl.getAsInt() + 1, this.path.size()) : Collections.emptyList();
            final boolean complete = this.completePath;

            return this.path0(ctx.playerFeet(), upToIncl.isPresent() ? fixDestination(this.path.get(upToIncl.getAsInt())) : destinationFixed(), segment -> upToIncl.isPresent()
                    ? segment.rejoin(after.stream(), complete)
                    : segment)
                    .whenComplete((result, ex) -> {
                        this.recalculating = false;
                        if (ex != null) {
                            final Throwable cause = ex.getCause();
                            if (cause instanceof PathCalculationException) {
                                // this is asked again every tick for as long as the way ahead stays blocked
                                final long now = System.nanoTime();
                                if (now - this.saidRecomputeFailedAt > SEGMENT_RETRY_DELAY_NANOS) {
                                    this.saidRecomputeFailedAt = now;
                                    logDirect("Failed to recompute segment");
                                } else {
                                    logVerbose("Failed to recompute segment again");
                                }
                            } else {
                                logUnhandledException(cause);
                            }
                        }
                    });
        }

        public void pathNextSegment(final int afterIncl) {
            if (this.recalculating) {
                return;
            }

            this.recalculating = true;
            final List<BetterBlockPos> before = this.path.subList(0, afterIncl + 1);
            final long start = System.nanoTime();
            final BetterBlockPos pathStart = this.path.get(afterIncl);

            this.path0(pathStart, destinationFixed(), segment -> segment.prepend(before.stream()))
                    .thenRun(() -> {
                        final int recompute = this.path.size() - before.size() - 1;
                        final double distance = recompute > 0 ? this.path.get(0).distanceTo(this.path.get(recompute)) : 0;

                        if (this.completePath) {
                            logVerbose(String.format("Computed path (%.1f blocks in %.4f seconds)", distance, (System.nanoTime() - start) / 1e9d));
                        } else {
                            logVerbose(String.format("Computed segment (Next %.1f blocks in %.4f seconds)", distance, (System.nanoTime() - start) / 1e9d));
                        }
                    })
                    .whenComplete((result, ex) -> {
                        this.recalculating = false;
                        if (ex != null) {
                            final Throwable cause = ex.getCause();
                            if (cause instanceof PathCalculationException) {
                                final double x = pathStart.x - ElytraBehavior.this.destination.x;
                                final double z = pathStart.z - ElytraBehavior.this.destination.z;
                                if (x * x + z * z < NEAR_GOAL_DISTANCE * NEAR_GOAL_DISTANCE) {
                                    // the goal itself is often in rock, or the way to it is too narrow. it lands beside it
                                    logVerbose("Failed to compute the last segment");
                                } else if (pathStart.equals(this.failedSegmentStart)) {
                                    logVerbose("Failed to compute next segment again");
                                } else {
                                    logDirect("Failed to compute next segment");
                                }
                                this.failedSegmentStart = pathStart;
                                this.retryFailedSegmentAt = System.nanoTime() + SEGMENT_RETRY_DELAY_NANOS;
                                if (ctx.player().distanceToSqr(pathStart.getCenter()) < 16 * 16) {
                                    logVerbose("Player is near the segment start, therefore repeating this calculation is pointless. Marking as complete");
                                    completePath = true;
                                }
                            } else {
                                logUnhandledException(cause);
                            }
                        }
                    });
        }

        public void clear() {
            this.path = NetherPath.emptyPath();
            this.lastPath = false;
            this.completePath = true;
            this.recalculating = false;
            this.failedSegmentStart = null;
            this.playerNear = 0;
            this.ticksNearUnchanged = 0;
            this.maxPlayerNear = 0;
        }

        public void setPath(final UnpackedSegment segment) {
            List<BetterBlockPos> path = segment.collect();
            if (ElytraBehavior.this.appendDestination) {
                BlockPos dest = destinationFixed();
                BlockPos last = !path.isEmpty() ? path.get(path.size() - 1) : null;
                if (last != null && ElytraBehavior.this.clearView(Vec3.atLowerCornerOf(dest), Vec3.atLowerCornerOf(last), false)) {
                    path.add(new BetterBlockPos(dest));
                } else {
                    logDirect("unable to land at " + dest);
                    process.landingSpotIsBad(new BetterBlockPos(dest));
                }
            }
            this.path = new NetherPath(path);
            this.lastPath = false;
            this.completePath = segment.isFinished();
            this.playerNear = 0;
            this.ticksNearUnchanged = 0;
            this.maxPlayerNear = 0;
        }

        /**
         * Fly this path as it is, wherever it ends. It's for places that the pathfinder can't fly in, so it would only
         * put its own path in the place of this one
         */
        public void setLastPath(final List<BetterBlockPos> path) {
            this.clear();
            this.path = new NetherPath(path);
            this.lastPath = true;
        }

        /** Let the pathfinder have its way again */
        public void dropLastPath() {
            if (this.lastPath) {
                this.lastPath = false;
                this.completePath = false; // it wasn't one to the goal
            }
        }

        public NetherPath getPath() {
            return this.path;
        }

        /** In flight and no further along the path than five seconds ago */
        public boolean isStalled() {
            return this.ticksWithoutProgress > 100;
        }

        /** It's waiting for something that isn't its fault */
        public void forgetStall() {
            this.ticksWithoutProgress = 0;
        }

        public int getNear() {
            return this.playerNear;
        }

        // mickey resigned
        private CompletableFuture<Void> path0(BlockPos src, BlockPos dst, UnaryOperator<UnpackedSegment> operator) {
            return ElytraBehavior.this.pathFinder.pathFindAsync(src, dst)
                    .thenApply(operator)
                    .thenAcceptAsync(segment -> {
                        if (!this.lastPath) { // may have been set while this was being looked for
                            this.setPath(segment);
                        }
                    }, ctx.minecraft()::execute);
        }

        // required read lock to be held
        private void pathfindAroundObstacles() {
            if (this.recalculating) {
                return;
            }

            int rangeStartIncl = playerNear;
            int rangeEndExcl = playerNear;
            while (rangeEndExcl < path.size() && npfContext.hasChunk(new ChunkPos(path.get(rangeEndExcl)))) {
                rangeEndExcl++;
            }
            // rangeEndExcl now represents an index either not in the path, or just outside render distance
            if (rangeStartIncl >= rangeEndExcl) {
                // not loaded yet?
                return;
            }
            final BetterBlockPos rangeStart = path.get(rangeStartIncl);
            if (!ElytraBehavior.this.passable(ElytraBehavior.this.npfContext.getBoi(), rangeStart.x, rangeStart.y, rangeStart.z, false)) {
                // the terrain here came after the path did, as it does for the ground under a player who types #elytra,
                // or for a chunk that loads late. every check below starts from this node, so this has to be mended first.
                // on the way to a jump it can wait: the path starts in mid-air, and a new one would start from here
                if (process.state != ElytraProcess.State.GET_TO_JUMP && (ctx.player().isFallFlying() || System.nanoTime() - this.saidRecomputeFailedAt > SEGMENT_RETRY_DELAY_NANOS)) {
                    this.pathRecalcSegment(this.rejoinMainPathAt(rangeEndExcl))
                            .thenRun(() -> logVerbose("Recalculated segment since the nearest path point was in a block"));
                }
                return;
            }

            if (ElytraBehavior.this.process.state != ElytraProcess.State.LANDING && this.ticksNearUnchanged > 100) {
                this.pathRecalcSegment(OptionalInt.of(rangeEndExcl - 1))
                        .thenRun(() -> {
                            logVerbose("Recalculating segment, no progress in last 100 ticks");
                        });
                this.ticksNearUnchanged = 0;
                return;
            }

            boolean canSeeAny = false;
            for (int i = rangeStartIncl; i < rangeEndExcl - 1; i++) {
                // once we can see one node there's no point casting two more rays to every node after it, and those rays
                // get longer the further along the path we go. the range runs as far as the npf has chunks, which
                // includes regions it read off disk, so this could be thousands of rays a tick
                if (!canSeeAny && (ElytraBehavior.this.clearView(ctx.playerFeetAsVec(), this.path.getVec(i), false) || ElytraBehavior.this.clearView(ctx.playerHead(), this.path.getVec(i), false))) {
                    canSeeAny = true;
                }
                if (!ElytraBehavior.this.clearView(this.path.getVec(i), this.path.getVec(i + 1), false)) {
                    final OptionalInt rejoinMainPathAt = this.rejoinMainPathAt(rangeEndExcl); // obstacle. where do we return to pathing?

                    final BetterBlockPos blockage = this.path.get(i);
                    final double distance = ctx.playerFeet().distanceTo(this.path.get(rejoinMainPathAt.orElse(path.size() - 1)));

                    final long start = System.nanoTime();
                    this.pathRecalcSegment(rejoinMainPathAt)
                            .thenRun(() -> {
                                logVerbose(String.format("Recalculated segment around path blockage near %s %s %s (next %.1f blocks in %.4f seconds)",
                                        SettingsUtil.maybeCensor(blockage.x),
                                        SettingsUtil.maybeCensor(blockage.y),
                                        SettingsUtil.maybeCensor(blockage.z),
                                        distance,
                                        (System.nanoTime() - start) / 1e9d
                                ));
                            });
                    return;
                }
            }
            if (!canSeeAny && rangeStartIncl < rangeEndExcl - 2 && process.state != ElytraProcess.State.GET_TO_JUMP) {
                this.pathRecalcSegment(OptionalInt.of(rangeEndExcl - 1)).thenRun(() -> logVerbose("Recalculated segment since no path points were visible"));
            }
        }

        // if the end of render distance is closer to goal, then that's fine, otherwise we'd be "digging our hole deeper" and making an already bad backtrack worse
        private OptionalInt rejoinMainPathAt(final int rangeEndExcl) {
            final BetterBlockPos dest = destinationFixed();
            if (this.path.get(rangeEndExcl - 1).distanceSq(dest) < ctx.playerFeet().distanceSq(dest)) {
                return OptionalInt.of(rangeEndExcl - 1); // rejoin after current render distance
            }
            return OptionalInt.empty(); // large backtrack detected. ignore render distance, rejoin later on
        }

        private void attemptNextSegment() {
            if (this.recalculating) {
                return;
            }

            final int last = this.path.size() - 1;
            final BetterBlockPos lastPos = this.path.get(this.path.size() - 1);
            // `ctx.world().isLoaded` cannot be used here as it returns false is the y-value is beyond the build limits.
            if (!this.completePath && ctx.world().getChunkSource().hasChunk(lastPos.x >> 4,lastPos.z >> 4)) {
                if (lastPos.equals(this.failedSegmentStart) && System.nanoTime() < this.retryFailedSegmentAt) {
                    // it just failed from here. still give up on it once we're close, as pathNextSegment does
                    if (ctx.player().distanceToSqr(lastPos.getCenter()) < 16 * 16) {
                        logVerbose("Player is near the segment start, therefore repeating this calculation is pointless. Marking as complete");
                        this.completePath = true;
                    }
                    return;
                }
                this.pathNextSegment(last);
            }
        }

        public void updatePlayerNear() {
            if (this.path.isEmpty()) {
                return;
            }

            int index = this.playerNear;
            final BetterBlockPos pos = ctx.playerFeet();
            for (int i = index; i >= Math.max(index - 1000, 0); i -= 10) {
                if (path.get(i).distanceSq(pos) < path.get(index).distanceSq(pos)) {
                    index = i; // intentional: this changes the bound of the loop
                }
            }
            for (int i = index; i < Math.min(index + 1000, path.size()); i += 10) {
                if (path.get(i).distanceSq(pos) < path.get(index).distanceSq(pos)) {
                    index = i; // intentional: this changes the bound of the loop
                }
            }
            for (int i = index; i >= Math.max(index - 50, 0); i--) {
                if (path.get(i).distanceSq(pos) < path.get(index).distanceSq(pos)) {
                    index = i; // intentional: this changes the bound of the loop
                }
            }
            for (int i = index; i < Math.min(index + 50, path.size()); i++) {
                if (path.get(i).distanceSq(pos) < path.get(index).distanceSq(pos)) {
                    index = i; // intentional: this changes the bound of the loop
                }
            }
            this.playerNear = index;
        }

        public boolean isComplete() {
            return this.completePath;
        }
    }

    public void onRenderPass(RenderEvent event) {

        final Settings settings = Baritone.settings();
        if (this.visiblePath != null) {
            PathRenderer.drawPath(event.getModelViewStack(), this.visiblePath, 0, Color.RED, false, 0, 0, 0.0D);
        }
        if (this.aimPos != null) {
            PathRenderer.drawGoal(event.getModelViewStack(), ctx, new GoalBlock(this.aimPos), event.getPartialTicks(), Color.GREEN);
        }
        if (!this.clearLines.isEmpty() && settings.elytraRenderRaytraces.value) {
            BufferBuilder bufferBuilder = IRenderer.startLines(Color.GREEN, settings.pathRenderLineWidthPixels.value, settings.renderPathIgnoreDepth.value);
            for (Pair<Vec3, Vec3> line : this.clearLines) {
                IRenderer.emitLine(bufferBuilder, event.getModelViewStack(), line.first(), line.second());
            }
            IRenderer.endLines(bufferBuilder, settings.renderPathIgnoreDepth.value);
        }
        if (!this.blockedLines.isEmpty() && Baritone.settings().elytraRenderRaytraces.value) {
            BufferBuilder bufferBuilder = IRenderer.startLines(Color.BLUE, settings.pathRenderLineWidthPixels.value, settings.renderPathIgnoreDepth.value);
            for (Pair<Vec3, Vec3> line : this.blockedLines) {
                IRenderer.emitLine(bufferBuilder, event.getModelViewStack(), line.first(), line.second());
            }
            IRenderer.endLines(bufferBuilder, settings.renderPathIgnoreDepth.value);
        }
        final List<Vec3> simulationLine = this.simulationLine; // the solver's thread puts another one there at any time
        if (simulationLine != null && Baritone.settings().elytraRenderSimulation.value) {
            BufferBuilder bufferBuilder = IRenderer.startLines(new Color(0x36CCDC), settings.pathRenderLineWidthPixels.value, settings.renderPathIgnoreDepth.value);
            final Vec3 offset = ctx.player().getPosition(event.getPartialTicks());
            for (int i = 0; i < simulationLine.size() - 1; i++) {
                final Vec3 src = simulationLine.get(i).add(offset);
                final Vec3 dst = simulationLine.get(i + 1).add(offset);
                IRenderer.emitLine(bufferBuilder, event.getModelViewStack(), src, dst);
            }
            IRenderer.endLines(bufferBuilder, settings.renderPathIgnoreDepth.value);
        }
    }

    public void onChunkEvent(ChunkEvent event) {
        if (event.isPostPopulate() && this.npfContext != null) {
            final long key = ChunkPos.asLong(event.getX(), event.getZ());
            final long now = System.nanoTime();
            SEEN.put(key, new long[]{now});
            npfContext.lookPacked = SEEN;
            final LevelChunk chunk = ctx.world().getChunk(event.getX(), event.getZ());
            npfContext.queueForPacking(chunk);
        }
    }

    public void onBlockChange(BlockChangeEvent event) {
        npfContext.queueBlockUpdate(event);
    }

    public void onReceivePacket(PacketEvent event) {
        this.silentTicks = 0;
        final long nanos = System.nanoTime();
        this.worstGap = Math.max(this.worstGap, nanos - this.lastPacketNanos);
        this.lastPacketNanos = nanos;
        if (event.getPacket() instanceof net.minecraft.network.protocol.game.ClientboundSetTimePacket t && t.gameTime() != this.timeTicks) {
            this.tps = String.format("SERVER %d ticks in %d ms", t.gameTime() - this.timeTicks, (nanos - this.timeNanos) / 1000000);
            this.timeTicks = t.gameTime();
            this.timeNanos = nanos;
        }
        if (event.getPacket() instanceof ClientboundBlockChangedAckPacket) {
            // comes for every item that is used, right after what it did. so either the firework is there, or it won't be
            ctx.minecraft().execute(() -> this.unansweredFireworkTicks = 0);
        }
        if (event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            ctx.minecraft().execute(() -> {
                this.remainingSetBackTicks = Baritone.settings().elytraFireworkSetbackUseDelay.value;
            });
        }
    }

    public void pathTo() {
        if (!Baritone.settings().elytraAutoJump.value || ctx.player().isFallFlying()) {
            this.pathManager.pathToDestination();
        }
    }

    /**
     * Looks for a path from the player to a landing spot without touching the path we're flying, which keeps steering
     * while this runs. Completes with that path if its end can see the spot, which is what {@link PathManager#setPath}
     * needs to land there, and with {@code null} if not
     */
    public CompletableFuture<UnpackedSegment> pathToLandingSpot(final BlockPos spot) {
        final BetterBlockPos dest = fixDestination(new BetterBlockPos(spot));
        return this.pathFinder.pathFindAsync(ctx.playerFeet(), dest)
                .thenApplyAsync(segment -> {
                    final List<BetterBlockPos> path = segment.collect();
                    if (path.isEmpty() || !this.clearView(Vec3.atLowerCornerOf(dest), Vec3.atLowerCornerOf(path.get(path.size() - 1)), false)) {
                        return null;
                    }
                    return new UnpackedSegment(path.stream(), segment.isFinished());
                }, ctx.minecraft()::execute)
                .exceptionally(ex -> null);
    }

    public void destroy() {
        if (this.solver != null) {
            this.solver.cancel(true);
        }
        this.solverExecutor.shutdown();
        try {
            while (!this.solverExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS)) {}
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }

    public void onTick() {
        if (npfContext.tryAcquireReadLock()) {
            try {
                this.onTick0();
            } finally {
                npfContext.releaseReadLock();
            }
        }
        final long now = System.currentTimeMillis();
        if ((now - this.timeLastCacheCull) / 1000 > Baritone.settings().elytraTimeBetweenCacheCullSecs.value) {
            // chunks are only written into it when they load. what is culled while it's still loaded would stay unknown
            npfContext.queueCacheCulling(ctx.player().chunkPosition().x, ctx.player().chunkPosition().z, Math.max(Baritone.settings().elytraCacheCullDistance.value, MIN_CACHE_CULL_DISTANCE));
            this.timeLastCacheCull = now;
        }
    }

    private void onTick0() {
        // Fetch the previous solution, regardless of if it's going to be used
        this.pendingSolution = null;
        if (this.solver != null) {
            if (this.solver.isDone()) {
                try {
                    this.pendingSolution = this.solver.get();
                } catch (Exception ignored) {
                    // it doesn't matter if get() fails since the solution can just be recalculated synchronously
                } finally {
                    this.solver = null;
                }
            } else {
                // avoid wasting more cycles on a hard solution, we'll do the work synchronously
                this.solver.cancel(true);
                this.solver = null;
            }
        }

        tickInventoryTransactions();

        // Certified mojang employee incident
        if (this.remainingFireworkTicks > 0) {
            this.remainingFireworkTicks--;
        }
        this.silentTicks++;
        if (this.unansweredFireworkTicks > 0 && !this.serverHangs()) {
            this.unansweredFireworkTicks--;
        }
        if (this.remainingSetBackTicks > 0) {
            this.remainingSetBackTicks--;
        }
        if (this.getAttachedFirework().isPresent()) {
            this.unansweredFireworkTicks = 0;
        } else if (this.unansweredFireworkTicks <= 0) { // or it's on its way here, and will burn for that long
            this.minimumBoostTicks = 0;
            this.pushedMotion = null;
        }

        // Reset rendered elements
        this.clearLines.clear();
        this.blockedLines.clear();
        this.visiblePath = null;
        this.simulationLine = null;
        this.aimPos = null;

        final List<BetterBlockPos> path = this.pathManager.getPath();
        if (path.isEmpty()) {
            this.pathManager.retryFirstPath();
            return;
        } else if (this.destination == null) { // null check why????
            this.pathManager.clear();
            return;
        }

        // ctx AND context???? :DDD
        this.bsi = new BlockStateInterface(ctx, true);

        this.pathManager.tick();

        final int playerNear = this.pathManager.getNear();
        this.visiblePath = path.subList(
                Math.max(playerNear - 30, 0),
                Math.min(playerNear + 100, path.size())
        );
    }

    /**
     * Called by {@link baritone.process.ElytraProcess#onTick(boolean, boolean)} when the process is in control and the player is flying
     */
    public void tick(final boolean canSolve) {
        if (this.pathManager.getPath().isEmpty()) {
            this.lastRotation = null;
            return;
        }
        trySwapElytra();

        if (this.bsi == null) {
            // onTick0 makes one, but the path can have come after it: the one to a landing spot is there from its first tick
            this.bsi = new BlockStateInterface(ctx, true);
        }

        if (ctx.player().horizontalCollision) {
            logVerbose("hbonk");
        }
        if (ctx.player().verticalCollision) {
            logVerbose("vbonk");
        }

        final SolverContext solverContext = this.new SolverContext(false);
        final boolean gotLast = this.pendingSolution != null;
        this.solveNextTick = true;

        // If there's no previously calculated solution to use, or the context used at the end of last tick doesn't match this tick
        final Solution solution;
        if (this.pendingSolution != null && this.pendingSolution.context.equals(solverContext)) {
            solution = this.pendingSolution;
        } else if (canSolve) {
            solution = this.solveAngles(solverContext);
        } else {
            solution = null;
        }

        this.plan = solution != null ? solution.plan : this.plan.isEmpty() ? this.plan : this.plan.subList(1, this.plan.size());
        this.look(solverContext, solution, gotLast, canSolve);
        this.turnPutOff = solution != null && solution.putsOffTurn ? this.turnPutOff + 1 : 0;

        if (this.deployedFireworkLastTick) {
            this.nextTickBoostCounter[solverContext.boost.isBoosted() ? 1 : 0]++;
            this.deployedFireworkLastTick = false;
        }

        final boolean inLava = ctx.player().isInLava();
        if (inLava) {
            baritone.getInputOverrideHandler().setInputForceState(Input.JUMP, true);
        }

        // in lava this looks at the world itself, which takes no lock
        if ((solution == null || !solution.solvedPitch) && !landingMode
                && (inLava || canSolve && !this.process.orbitTooTight() && this.isSinkingIntoLava())) { // gliding down it lights none
            // nothing leads to the path, so nothing below would light a firework. but in lava any way up is a way on
            final Rotation up = solverContext.boost.isBoosted() ? this.lastRotation : this.solveClimb(solverContext);
            if (up != null) {
                logVerbose("climbing out of the lava");
                baritone.getLookBehavior().updateTarget(up, false);
                this.lastRotation = up;
                this.tickUseFireworks(solverContext, ctx.playerHead(), up, !solverContext.boost.isBoosted(), true);
                return;
            }
        }

        if (canSolve && !inLava && !landingMode && this.process.orbitTooTight()) {
            // straight down its path it dives, and even faster with the rest of a firework. nobody pulls it up at the end
            final Rotation brake = this.solveBrake(solverContext);
            if (brake != null) {
                logVerbose("coming down too fast, pulling up");
                baritone.getLookBehavior().updateTarget(brake, false);
                this.lastRotation = brake;
                return;
            }
        }

        if (solution != null && !solution.solvedPitch && !solution.escape && this.lastRotation != null && !landingMode) {
            // no pitch gets the flight to the path without hitting something, and no direction at all is clear even
            // for a tick. the yaw this comes with points at whichever path node was looked at last, often one behind
            // the player, and turning the flight around on the spot has never got it out. hold the heading instead
            baritone.getLookBehavior().updateTarget(this.lastRotation, false);
            return;
        }

        if (solution == null) {
            // with no look target the player flies this tick facing wherever the camera points, and a firework drags
            // half of its speed that way in that one tick. hold the heading the last solution chose instead
            if (this.lastRotation != null) {
                baritone.getLookBehavior().updateTarget(this.lastRotation, false);
            }
            if (canSolve) {
                logVerbose("no solution");
            }
            return;
        }

        baritone.getLookBehavior().updateTarget(solution.rotation, false);
        this.lastRotation = solution.rotation;

        if (!solution.solvedPitch) {
            logVerbose("no pitch solution, probably gonna crash in a few ticks LOL!!!");
            return;
        } else {
            this.aimPos = new BetterBlockPos(solution.goingTo.x, solution.goingTo.y, solution.goingTo.z);
        }

        this.tickUseFireworks(
                solution.context,
                solution.goingTo,
                solution.rotation,
                solution.forceUseFirework || inLava,
                canSolve
        );
    }

    private static final Map<Long, long[]> SEEN = new ConcurrentHashMap<>();
    private Vec3 expected;
    private float lastHealth = 20;
    private long lastPacketNanos = System.nanoTime();
    private long worstGap;
    private long timeNanos;
    private long timeTicks;
    private String tps = "";

    private void look(final SolverContext c, final Solution s, final boolean gotLast, final boolean canSolve) {
        final var p = ctx.player();
        final Vec3 v = c.motion;
        final AABB b = c.boundingBox;
        final BlockTest world = (x, y, z) -> this.bsi.get0(x, y, z).getBlock() instanceof AirBlock;
        final BlockTest known = (x, y, z) -> !c.boi.get0(x, y, z);
        final String copy = (canSolve ? stoppedSideways(b, v, 0, known) ? "K" : stoppedSideways(b, v, SERVER_COPY_MARGIN, known) ? "k" : "-" : "?") + (stoppedSideways(b, v, 0, world) ? "W" : "-");
        final double err = this.expected == null ? -1 : this.expected.distanceTo(c.start);
        String next = "";
        this.expected = null;
        if (s != null) {
            final Vec3 look = RotationUtils.calcLookDirectionFromRotation(s.rotation);
            this.expected = c.start.add(step(v, look, s.rotation.getPitch()));
            next = String.format("%.0f/%.0f %s%s%s to %s", s.rotation.getYaw(), s.rotation.getPitch(), s.solvedPitch ? "" : "NOPITCH ", s.escape ? "ESCAPE " : "", (s.putsOffTurn ? "PUTOFF " : "") + s.how, s.goingTo == null ? "-" : String.format("%.0f %.0f %.0f", s.goingTo.x, s.goingTo.y, s.goingTo.z));
        }
        System.out.println(String.format("EL %d %.3f %.3f %.3f v %.3f %.3f %.3f sp %.2f boost %s/%d copy %s err %.3f %s%s %s near %d of %d%s path %x fw %d gap %d ms %s", p.tickCount, c.start.x, c.start.y, c.start.z, v.x, v.y, v.z, v.length(),
                c.boost.fireworkTicksExisted, c.boost.minimumBoostTicks, copy, err, canSolve ? "" : "NOLOCK ", gotLast ? "" : "nolast", next, c.playerNear, c.path.size(), this.pathManager.recalculating ? " recalc" : "",
                System.identityHashCode(c.path) & 0xffff, this.remainingFireworkTicks, this.worstGap / 1000000, this.tps));
        this.worstGap = 0;
        this.tps = "";
        if (p.getHealth() < this.lastHealth) {
            final StringBuilder o = new StringBuilder(String.format("ELHIT %d lost %.1f %s%s;", p.tickCount, this.lastHealth - p.getHealth(), p.horizontalCollision ? "h" : "", p.verticalCollision ? "v" : ""));
            final int x = fastFloor(c.start.x);
            final int y = fastFloor(c.start.y);
            final int z = fastFloor(c.start.z);
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    final int cx = (x >> 4) + i;
                    final int cz = (z >> 4) + k;
                    final long[] seen = SEEN.get(ChunkPos.asLong(cx, cz));
                    o.append(" ").append(cx).append(',').append(cz).append(seen == null ? ":never" : ":" + (System.nanoTime() - seen[0]) / 50000000 + (seen.length > 1 ? "/" + (System.nanoTime() - seen[1]) / 50000000 : "/unpacked"));
                }
            }
            int off = 0;
            for (int i = -24; i <= 24; i++) for (int j = -12; j <= 12; j++) for (int k = -24; k <= 24; k++) if (known.passable(x + i, y + j, z + k) != world.passable(x + i, y + j, z + k)) off++;
            o.append(" differs ").append(off).append(" blocks around, z down x right from ").append(x - 5).append(' ').append(z - 5);
            for (int j = -2; j <= 3; j++) {
                o.append(" y").append(y + j).append(' ');
                for (int k = -5; k <= 5; k++) {
                    for (int i = -5; i <= 5; i++) o.append(world.passable(x + i, y + j, z + k) ? '.' : '#');
                    o.append('/');
                }
            }
            System.out.println(o);
        }
        this.lastHealth = p.getHealth();
    }

    public void onPostTick(TickEvent event) {
        if (event.getType() == TickEvent.Type.IN && this.solveNextTick) {
            // We're at the end of the tick, the player's position likely updated and the closest path node could've
            // changed. Updating it now will avoid unnecessary recalculation on the main thread.
            this.pathManager.updatePlayerNear();
            this.pushServerCopy();

            final SolverContext context = this.new SolverContext(true);
            this.solver = this.solverExecutor.submit(() -> {
                // a path search holds the read lock for up to 10 seconds, and a chunk waiting to be packed queues for
                // the write lock behind it. lock() won't cut in front of a queued writer, so this used to sit here for
                // the whole search while every tick cancelled it and did the full solve on the main thread instead
                // tryLock does cut in line, and the writer is stuck behind the search either way so it loses nothing
                while (!npfContext.tryAcquireReadLock()) {
                    if (Thread.interrupted()) {
                        return null; // the tick gave up on us
                    }
                    LockSupport.parkNanos(100_000L);
                }
                try {
                    return this.solveAngles(context);
                } finally {
                    npfContext.releaseReadLock();
                }
            });
            this.solveNextTick = false;
        }
    }

    // The server makes the player's move of this tick once more, with the firework
    private void pushServerCopy() {
        if (this.pushedMotion == null) {
            return;
        }
        if (this.lastRotation == null || this.getAttachedFirework().isPresent() && ++this.ticksSinceAnswer > CATCH_UP_TICKS) {
            this.pushedMotion = null;
            return;
        }
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(this.lastRotation);
        this.pushedMotion = step(boost(this.pushedMotion, look), look, this.lastRotation.getPitch());
    }

    // calls passable which requires a read lock
    private Solution solveAngles(final SolverContext context) {
        final boolean[] putsOff = new boolean[1];
        final Solution solution = this.solveAngles(context, putsOff);
        if (solution != null) {
            solution.putsOffTurn = putsOff[0];
        }
        return solution;
    }

    private Solution solveAngles(final SolverContext context, final boolean[] putsOff) {
        final NetherPath path = context.path;
        final int playerNear = landingMode ? path.size() - 1 : context.playerNear;
        final Vec3 start = context.start;
        final List<Rotation> plan = this.plan;
        Boolean goesOn = null; // whether the plan does for a while, found out once it matters
        Solution solution = null;

        // first try for a strict solution that the flight can also carry on from (see canFollowPath), then for any
        // strict one, then relax more and more (if we're in a corner or near some blocks, it will have to relax its constraints a bit)
        // each pass is an attempt and whether the server's copy of the player has to stay clear of walls as well
        // (see serverCopyHitsWall). that is a preference: a move that only the copy might hit still beats a less
        // strict one. what a firework that isn't here yet does to the copy is sure to happen, so that comes before how
        // strict it is, except where a few ticks are all it can see
        final int[][] passes = landingMode
                ? new int[][]{{0, 0}, {1, 0}, {2, 0}, {3, 0}}
                : context.pushedMotion == null
                ? new int[][]{{0, 2}, {0, 0}, {0, 1}, {1, 1}, {1, 0}, {2, 0}, {3, 0}}
                : new int[][]{{0, 2, 1}, {0, 0, 1}, {0, 1, 1}, {1, 1, 1}, {1, 0, 1}, {0, 0}, {1, 0}, {2, 0}, {3, 0}};
        Solution strict = null; // the one of {0, 0}, unless {0, 1} right after it has another
        nextPass:
        for (final int[] pass : passes) {
            final boolean pushed = pass.length > 2;
            final int attempt = pass[0];
            final int copyTicks = pass[1];
            if (attempt == 0 && copyTicks == 1 && strict == null) {
                continue; // with nothing for the player alone there's nothing for the copy as well, and it's a long search
            }
            if (landingMode && attempt == 1) {
                final Rotation brake = this.solveLandingBrake(context);
                if (brake != null) {
                    return new Solution(context, brake, null, false, false, true);
                }
            }
            // with nothing that the flight can carry on from for as long as canFollowPath asks, the next best is
            // whatever it can carry on from for longest
            final boolean bySurvival = attempt == 1 && !landingMode;
            Solution longest = null;
            int longestTicks = -1;
            // slower than that it needs a firework, and not the rest of a glide
            if (bySurvival && !plan.isEmpty() && (context.boost.isBoosted() || context.motion.length() >= Baritone.settings().elytraFireworkSpeed.value)) {
                // the last solution had a way on from here. it can lead round a corner to where nothing can be aimed at yet
                final int planTicks = this.planSurvival(context, plan, copyTicks);
                if (planTicks >= MIN_PLAN_TICKS && !(pushed && this.pushedIntoWall(context, plan.get(0)))) {
                    longestTicks = planTicks;
                    longest = new Solution(context, plan.get(0), null, false, false, true);
                    longest.plan = plan.subList(1, plan.size());
                    if (planTicks >= Baritone.settings().elytraSimulationTicks.value) {
                        return longest;
                    }
                }
            }
            final int relaxation = Math.max(attempt - 1, 0);
            final boolean mustFollow = attempt == 0;
            int[] heights = context.boost.isBoosted() ? new int[]{20, 10, 5, 0} : new int[]{0}; // attempt to gain height, if we can, so as not to waste the boost
            int lookahead = relaxation == 0 ? 2 : 3; // ideally this would be expressed as a distance in blocks, rather than a number of voxel steps
            //int minStep = Math.max(0, playerNear - relaxation);
            int minStep = playerNear;

            for (int i = Math.min(playerNear + 20, path.size() - 1); i >= minStep; i--) {
                if (Thread.interrupted()) return null; // cancelled by the game thread
                final List<Pair<Vec3, Integer>> candidates = new ArrayList<>();
                for (int dy : heights) {
                    if (relaxation == 0 || i == minStep) {
                        // no interp
                        candidates.add(new Pair<>(path.getVec(i), dy));
                    } else if (relaxation == 1) {
                        final double[] interps = new double[]{1.0, 0.75, 0.5, 0.25};
                        for (double interp : interps) {
                            final Vec3 dest = interp == 1.0
                                    ? path.getVec(i)
                                    : path.getVec(i).scale(interp).add(path.getVec(i - 1).scale(1.0 - interp));
                            candidates.add(new Pair<>(dest, dy));
                        }
                    } else {
                        // Create a point along the segment every block
                        final Vec3 delta = path.getVec(i).subtract(path.getVec(i - 1));
                        final int steps = fastFloor(delta.length());
                        final Vec3 step = delta.normalize();
                        Vec3 stepped = path.getVec(i);
                        for (int interp = 0; interp < steps; interp++) {
                            candidates.add(new Pair<>(stepped, dy));
                            stepped = stepped.subtract(step);
                        }
                    }
                }

                for (final Pair<Vec3, Integer> candidate : candidates) {
                    final Integer augment = candidate.second();
                    Vec3 dest = candidate.first().add(0, augment, 0);
                    if (landingMode) {
                        dest = dest.add(0.5, 0.5, 0.5);
                    } else if (attempt <= 1 && turnsAround(context, dest)) {
                        // close to a wall there can be nothing ahead for a tick that it can carry on from, only what it has just passed. with
                        // a firework burning it turned around for that at full speed, and hit one wall after the other
                        if (goesOn == null) {
                            goesOn = this.turnPutOff < MAX_TURN_PUT_OFF && !plan.isEmpty() && this.planSurvival(context, plan, 0) >= TURN_AROUND_TICKS;
                        }
                        if (goesOn) {
                            putsOff[0] = true;
                            continue;
                        }
                    }

                    if (augment != 0) {
                        if (i + lookahead >= path.size() || !canAimAbove(start, candidate.first(), augment)) {
                            continue;
                        }
                        if (start.distanceTo(dest) < 40) {
                            if (!this.clearView(dest, path.getVec(i + lookahead).add(0, augment, 0), false)
                                    || !this.clearView(dest, path.getVec(i + lookahead), false)) {
                                // aka: don't go upwards if doing so would prevent us from being able to see the next position **OR** the modified next position
                                continue;
                            }
                        } else {
                            // but if it's far away, allow gaining altitude if we could lose it again by the time we get there
                            if (!this.clearView(dest, path.getVec(i), false)) {
                                continue;
                            }
                        }
                    }

                    final double minAvoidance = Baritone.settings().elytraMinimumAvoidance.value;
                    final Double growth = relaxation == 2 ? null
                            : relaxation == 0 ? 2 * minAvoidance : minAvoidance;

                    if (this.isHitboxClear(context, dest, growth)) {
                        // Yaw is trivial, just calculate the rotation required to face the destination
                        final float yaw = RotationUtils.calcRotationFromVec3d(start, dest, ctx.playerRotations()).getYaw();

                        final SolvedPitch pitch = this.solvePitch(context, dest, relaxation, mustFollow || bySurvival ? i : -1, copyTicks, bySurvival, pushed);
                        if (pitch == null) {
                            solution = new Solution(context, new Rotation(yaw, ctx.playerRotations().getPitch()), null, false, false);
                            continue;
                        }

                        if (bySurvival) {
                            if (pitch.survival > longestTicks) {
                                longestTicks = pitch.survival;
                                longest = new Solution(context, new Rotation(yaw, pitch.pitch), dest, true, pitch.forceUseFirework);
                                longest.plan = this.planOf(context, i, dest, pitch.pitch);
                                longest.how = attempt + "," + pass[1] + " i" + (i - playerNear) + " surv" + pitch.survival;
                            }
                            continue;
                        }

                        // A solution was found with yaw AND pitch, so just immediately return it.
                        final Solution found = new Solution(context, new Rotation(yaw, pitch.pitch), dest, true, pitch.forceUseFirework);
                        if (mustFollow && !landingMode) {
                            found.how = attempt + "," + pass[1] + " i" + (i - playerNear) + " strict";
                            found.plan = this.planOf(context, i, dest, pitch.pitch);
                            if (copyTicks == 0 && pushed == (context.pushedMotion != null)) {
                                strict = found;
                                continue nextPass;
                            }
                        }
                        found.how = (found.how == null ? "" : found.how + " ") + attempt + "," + pass[1] + " i" + (i - playerNear);
                        putsOff[0] &= attempt > 0;
                        return found;
                    }
                }
            }
            if (strict != null) {
                putsOff[0] = false; // there is something ahead
                return strict;
            }
            if (longest != null) {
                return longest;
            }
        }
        if (!landingMode) {
            final Solution escape = this.solveEscape(context);
            if (escape != null) {
                return escape;
            }
        }
        return solution;
    }

    /**
     * Whether to aim this much above a point of the path to make use of a firework. Not where the path goes down and the
     * height would have to be gained on the spot: above the bottom of a shaft is where the flight came in, and aiming
     * there kept it going round in circles at the top for as long as the firework lasted
     *
     * @param start Where the player is
     * @param point The point of the path, without the height
     */
    static boolean canAimAbove(final Vec3 start, final Vec3 point, final int height) {
        final double x = point.x - start.x;
        final double z = point.z - start.z;
        return point.y >= start.y || x * x + z * z >= height * height;
    }

    // How far a firework carries the flight at least
    private static final double FIREWORK_REACH = 34;
    // The least drop that gives a glide the speed of elytraFireworkSpeed, and how steep it has to be to keep that
    private static final double MIN_DROP = 10;
    private static final double MIN_DROP_SLOPE = 0.4;

    /**
     * Whether the path goes down so far for as long as a firework would burn that the glide gets its speed from that. With a
     * firework it can't slow down before it's burnt out, and flies into whatever is at the bottom of the shaft
     *
     * @param near  The index of the point of the path that is closest to the player
     * @param start Where the player is
     * @param aim   Where the flight goes now. Below a mountain with a drop behind it that's up, and it takes a firework
     */
    static boolean dropsAhead(final NetherPath path, final int near, final Vec3 start, final Vec3 aim) {
        if (aim.y >= start.y) {
            return false;
        }
        Vec3 last = start;
        double length = 0;
        double flat = 0;
        for (int i = near + 1; i < path.size() && length < FIREWORK_REACH; i++) {
            final Vec3 next = path.getVec(i);
            length += next.distanceTo(last);
            flat += Math.sqrt((next.x - last.x) * (next.x - last.x) + (next.z - last.z) * (next.z - last.z));
            last = next;
        }
        final double drop = start.y - last.y;
        return drop >= MIN_DROP && drop >= flat * MIN_DROP_SLOPE;
    }

    private void tickUseFireworks(final SolverContext context, final Vec3 goingTo, final Rotation rotation,
                                  final boolean forceUseFirework, final boolean canSolve) {
        if (this.remainingSetBackTicks > 0) {
            logDebug("waiting for elytraFireworkSetbackUseDelay: " + this.remainingSetBackTicks);
            return;
        }
        if (this.landingMode) {
            return;
        }
        if (this.process.orbitTooTight() && !ctx.player().isInLava()) {
            return;
        }
        final boolean useOnDescend = !Baritone.settings().elytraConserveFireworks.value || ctx.player().position().y < goingTo.y + 5;
        final double currentSpeed = new Vec3(
                ctx.player().getDeltaMovement().x,
                // ignore y component if we are BOTH below where we want to be AND descending
                ctx.player().position().y < goingTo.y ? Math.max(0, ctx.player().getDeltaMovement().y) : ctx.player().getDeltaMovement().y,
                ctx.player().getDeltaMovement().z
        ).lengthSqr();

        final double elytraFireworkSpeed = Baritone.settings().elytraFireworkSpeed.value;
        if (this.remainingFireworkTicks <= 0 && this.unansweredFireworkTicks <= 0 && !this.serverHangs() && (forceUseFirework || (!context.boost.isBoosted()
                && useOnDescend
                && !this.process.canGlideToLandingSpot()
                && !this.process.aboutToReachLandingSpot()
                && !dropsAhead(context.path, context.playerNear, context.start, goingTo)
                && (ctx.player().position().y < goingTo.y - 5 || context.start.distanceTo(new Vec3(goingTo.x + 0.5, ctx.player().position().y, goingTo.z + 0.5)) > 5) // UGH!!!!!!!
                && currentSpeed < elytraFireworkSpeed * elytraFireworkSpeed))
        ) {
            // the glide gets there without this one, so it can wait for a tick where it hits nothing. a forced one is
            // the only way on that the solver found
            if (!forceUseFirework && (!canSolve || this.fireworkHitsWall(context, rotation))) {
                logVerbose("holding a firework that would fly into a wall");
                return;
            }
            if (!forceUseFirework && this.isEating()) {
                logVerbose("holding a firework until the player has eaten");
                return;
            }
            final InteractionHand hand = this.selectFirework();
            if (hand == null) {
                return;
            }
            logVerbose("attempting to use firework" + (forceUseFirework ? " (forced)" : ""));
            System.out.println("ELROCKET " + ctx.player().tickCount + (forceUseFirework ? " forced" : "") + " at " + rotation.getYaw() + " " + rotation.getPitch() + " hits " + this.fireworkHitsWall(context, rotation));
            this.useFirework(rotation, hand);
            // it burns for the server's ticks, not for ours
            this.minimumBoostTicks = (int) (10 * (1 + getFireworkBoost(ctx.player().getItemInHand(hand)).orElse(0)) * this.baritone.ticksPerServerTick());
            this.remainingFireworkTicks = 10;
            this.unansweredFireworkTicks = (int) (FIREWORK_ANSWER_TICKS * this.baritone.ticksPerServerTick());
            this.pushedMotion = ctx.player().getDeltaMovement();
            this.ticksSinceAnswer = 0;
            this.deployedFireworkLastTick = true;
        }
    }

    /**
     * Whether the server sends nothing at all. Then a firework does nothing before it's back, and all that are used until
     * then burn at once. Whoever waits loses no more than the way there and back
     */
    private boolean serverHangs() {
        return this.silentTicks > SILENT_TICKS * this.baritone.ticksPerServerTick();
    }

    /**
     * Whether the player is in the middle of using what the firework would take the place of. That ends it, and a right
     * click that is still held then uses one firework after the other. Not for longer than a meal takes, up to 40 ticks
     * and the server's word that it's done, as a shield can be up for any time
     */
    private boolean isEating() {
        final LocalPlayer player = ctx.player();
        return player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND && player.getTicksUsingItem() < 45;
    }

    /**
     * @return the hand that has a firework now, or {@code null} if there is none, or it's still on its way to the hotbar
     */
    private InteractionHand selectFirework() {
        // Prioritize boosting fireworks over regular ones
        // TODO: Take the minimum boost time into account?
        final boolean found = baritone.getInventoryBehavior().throwaway(true, ElytraBehavior::isBoostingFireworks)
                || baritone.getInventoryBehavior().throwaway(true, ElytraBehavior::isFireworks);
        if (isFireworks(ctx.player().getItemInHand(InteractionHand.MAIN_HAND))) {
            return InteractionHand.MAIN_HAND;
        }
        if (isFireworks(ctx.player().getItemInHand(InteractionHand.OFF_HAND))) {
            return InteractionHand.OFF_HAND;
        }
        if (!found) {
            logDirect("no fireworks");
        }
        return null;
    }

    /**
     * Uses the firework in the given hand while the player faces the way it flies. The packet for it says where the player
     * looks, and the server turns its copy of the player there and pushes it that way until the next movement packet.
     * With elytraFreeLook that is where the camera points, which can be straight at a wall beside the flight.
     */
    private void useFirework(final Rotation rotation, final InteractionHand hand) {
        final var player = ctx.player();
        final Rotation flight = baritone.getLookBehavior().getAimProcessor().peekRotation(rotation);
        final float yaw = player.getYRot();
        final float pitch = player.getXRot();
        player.setYRot(flight.getYaw());
        player.setXRot(flight.getPitch());
        try {
            ctx.playerController().processRightClick(player, ctx.world(), hand);
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    private final class SolverContext {

        public final NetherPath path;
        public final int playerNear;
        public final Vec3 start;
        public final Vec3 motion;
        public final AABB boundingBox;
        public final boolean ignoreLava;
        public final FireworkBoost boost;
        // see ElytraBehavior.pushedMotion
        public final Vec3 pushedMotion;
        public final IAimProcessor aimProcessor;
        public final BlockStateOctreeInterface boi;
        // the world border, or null while we aren't inside of it, where it stops nobody
        public final FlightBounds bounds;

        /**
         * Creates a new SolverContext using the current state of the path, player, and firework boost at the time of
         * construction.
         *
         * @param async Whether the computation is being done asynchronously at the end of a game tick.
         */
        public SolverContext(boolean async) {
            this.path = ElytraBehavior.this.pathManager.getPath();
            this.playerNear = ElytraBehavior.this.pathManager.getNear();

            this.start = ctx.playerFeetAsVec();
            this.motion = ctx.playerMotion();
            this.boundingBox = ctx.player().getBoundingBox();
            this.ignoreLava = ctx.player().isInLava();

            final Integer fireworkTicksExisted;
            if (async && ElytraBehavior.this.deployedFireworkLastTick) {
                final int[] counter = ElytraBehavior.this.nextTickBoostCounter;
                fireworkTicksExisted = counter[1] > counter[0] ? 0 : null;
            } else {
                fireworkTicksExisted = ElytraBehavior.this.getAttachedFirework().map(e -> e.tickCount).orElse(null);
            }
            this.boost = new FireworkBoost(fireworkTicksExisted, ElytraBehavior.this.minimumBoostTicks,
                    (int) Math.ceil(11 * ElytraBehavior.this.baritone.ticksPerServerTick()));

            this.pushedMotion = ElytraBehavior.this.pushedMotion;

            ITickableAimProcessor aim = ElytraBehavior.this.baritone.getLookBehavior().getAimProcessor().fork();
            if (async) {
                // async computation is done at the end of a tick, advance by 1 to prepare for the next tick
                aim.advance(1);
            }
            this.aimProcessor = aim;

            this.boi = ElytraBehavior.this.npfContext.getBoi();

            final FlightBounds border = ElytraBehavior.this.npfContext.getBounds();
            this.bounds = border.contains(this.boundingBox.minX, this.boundingBox.minZ, this.boundingBox.maxX, this.boundingBox.maxZ) ? border : null;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || o.getClass() != SolverContext.class) {
                return false;
            }

            SolverContext other = (SolverContext) o;
            return this.path == other.path  // Contents aren't modified, just compare by reference
                    && this.playerNear == other.playerNear
                    && Objects.equals(this.start, other.start)
                    && Objects.equals(this.motion, other.motion)
                    && Objects.equals(this.boundingBox, other.boundingBox)
                    && this.ignoreLava == other.ignoreLava
                    && Objects.equals(this.pushedMotion, other.pushedMotion)
                    && Objects.equals(this.boost, other.boost);
        }
    }

    private static final class FireworkBoost {

        private final Integer fireworkTicksExisted;
        private final int minimumBoostTicks;
        private final int maximumBoostTicks;

        /**
         * @param fireworkTicksExisted The ticksExisted of the attached firework entity, or {@code null} if no entity.
         * @param minimumBoostTicks    The minimum number of boost ticks that the attached firework entity, if any, will
         *                             provide.
         */
        public FireworkBoost(final Integer fireworkTicksExisted, final int minimumBoostTicks, final int latestEnd) {
            this.fireworkTicksExisted = fireworkTicksExisted;

            // this.lifetime = 10 * i + this.rand.nextInt(6) + this.rand.nextInt(7);
            this.minimumBoostTicks = minimumBoostTicks;
            this.maximumBoostTicks = minimumBoostTicks + latestEnd;
        }

        public boolean isBoosted() {
            return this.fireworkTicksExisted != null;
        }

        /**
         * @return The guaranteed number of remaining ticks with boost
         */
        public int getGuaranteedBoostTicks() {
            return this.isBoosted() ? Math.max(0, this.minimumBoostTicks - this.fireworkTicksExisted) : 0;
        }

        /**
         * @return The maximum number of remaining ticks with boost
         */
        public int getMaximumBoostTicks() {
            return this.isBoosted() ? Math.max(0, this.maximumBoostTicks - this.fireworkTicksExisted) : 0;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || o.getClass() != FireworkBoost.class) {
                return false;
            }

            FireworkBoost other = (FireworkBoost) o;
            if (!this.isBoosted() && !other.isBoosted()) {
                return true;
            }

            return Objects.equals(this.fireworkTicksExisted, other.fireworkTicksExisted)
                    && this.minimumBoostTicks == other.minimumBoostTicks
                    && this.maximumBoostTicks == other.maximumBoostTicks;
        }
    }

    // How far ahead along the path canFollowPath aims
    private static final double FOLLOW_PATH_DISTANCE = 8;
    // With less than this left of the last solution's plan, what only looks a few ticks ahead is as good
    private static final int MIN_PLAN_TICKS = 5;
    private static final int TURN_AROUND_TICKS = 10;
    // it's for a moment only. where the path does go back, every tick takes it further away, and there may be a wall at the end
    private static final int MAX_TURN_PUT_OFF = 5;
    // How many of a destination's pitches are tried for how long the flight could carry on from them, and how far
    // apart in the order they come in
    private static final int SURVIVAL_PITCHES = 10;
    private static final int SURVIVAL_PITCH_STRIDE = 4;

    private static final class PitchResult {

        public final float pitch;
        public final double dot;
        public final List<Vec3> steps;

        // for how many ticks the flight could carry on from this, where that was asked for. see followSurvival
        public int survival = -1;

        public PitchResult(float pitch, double dot, List<Vec3> steps) {
            this.pitch = pitch;
            this.dot = dot;
            this.steps = steps;
        }
    }

    private static final class SolvedPitch {

        public final float pitch;
        public final boolean forceUseFirework;
        public final int survival;

        public SolvedPitch(PitchResult result, boolean forceUseFirework) {
            this.pitch = result.pitch;
            this.forceUseFirework = forceUseFirework;
            this.survival = result.survival;
        }
    }

    private static final class Solution {
        String how = "";

        public final SolverContext context;
        public final Rotation rotation;
        public final Vec3 goingTo;
        public final boolean solvedPitch;
        public final boolean forceUseFirework;
        // a rotation from solveEscape, which leads nowhere but keeps the flight clear of blocks
        public final boolean escape;
        // where it would look on the ticks after this one
        public List<Rotation> plan = Collections.emptyList();
        // see turnsAround
        public boolean putsOffTurn;

        public Solution(SolverContext context, Rotation rotation, Vec3 goingTo, boolean solvedPitch, boolean forceUseFirework) {
            this(context, rotation, goingTo, solvedPitch, forceUseFirework, false);
        }

        public Solution(SolverContext context, Rotation rotation, Vec3 goingTo, boolean solvedPitch, boolean forceUseFirework, boolean escape) {
            this.context = context;
            this.rotation = rotation;
            this.goingTo = goingTo;
            this.solvedPitch = solvedPitch;
            this.forceUseFirework = forceUseFirework;
            this.escape = escape;
        }
    }

    public static boolean isFireworks(final ItemStack itemStack) {
        if (itemStack.getItem() != Items.FIREWORK_ROCKET) {
            return false;
        }
        Fireworks fw = itemStack.get(DataComponents.FIREWORKS);
        return fw != null && fw.explosions().isEmpty();
    }

    private static boolean isBoostingFireworks(final ItemStack itemStack) {
        return getFireworkBoost(itemStack).isPresent();
    }

    private static OptionalInt getFireworkBoost(final ItemStack itemStack) {
        Fireworks fw = itemStack.get(DataComponents.FIREWORKS);
        if (fw != null && fw.explosions().isEmpty()) {
            return OptionalInt.of(fw.flightDuration());
        }
        return OptionalInt.empty();
    }

    private Optional<FireworkRocketEntity> getAttachedFirework() {
        return ctx.entitiesStream()
                .filter(x -> x instanceof FireworkRocketEntity)
                .filter(x -> Objects.equals(((IFireworkRocketEntity) x).getBoostedEntity(), ctx.player()))
                .map(x -> (FireworkRocketEntity) x)
                .findFirst();
    }

    private boolean isHitboxClear(final SolverContext context, final Vec3 dest, final Double growAmount) {
        final Vec3 start = context.start;
        final boolean ignoreLava = context.ignoreLava;

        if (!this.clearView(start, dest, ignoreLava)) {
            return false;
        }
        if (growAmount == null) {
            return true;
        }

        final AABB bb = context.boundingBox.inflate(growAmount);

        final double ox = dest.x - start.x;
        final double oy = dest.y - start.y;
        final double oz = dest.z - start.z;

        final double[] src = new double[]{
                bb.minX, bb.minY, bb.minZ,
                bb.minX, bb.minY, bb.maxZ,
                bb.minX, bb.maxY, bb.minZ,
                bb.minX, bb.maxY, bb.maxZ,
                bb.maxX, bb.minY, bb.minZ,
                bb.maxX, bb.minY, bb.maxZ,
                bb.maxX, bb.maxY, bb.minZ,
                bb.maxX, bb.maxY, bb.maxZ,
        };
        final double[] dst = new double[]{
                bb.minX + ox, bb.minY + oy, bb.minZ + oz,
                bb.minX + ox, bb.minY + oy, bb.maxZ + oz,
                bb.minX + ox, bb.maxY + oy, bb.minZ + oz,
                bb.minX + ox, bb.maxY + oy, bb.maxZ + oz,
                bb.maxX + ox, bb.minY + oy, bb.minZ + oz,
                bb.maxX + ox, bb.minY + oy, bb.maxZ + oz,
                bb.maxX + ox, bb.maxY + oy, bb.minZ + oz,
                bb.maxX + ox, bb.maxY + oy, bb.maxZ + oz,
        };

        // Use non-batching method without early failure
        if (Baritone.settings().elytraRenderHitboxRaytraces.value) {
            boolean clear = true;
            for (int i = 0; i < 8; i++) {
                final Vec3 s = new Vec3(src[i * 3], src[i * 3 + 1], src[i * 3 + 2]);
                final Vec3 d = new Vec3(dst[i * 3], dst[i * 3 + 1], dst[i * 3 + 2]);
                // Don't forward ignoreLava since the batch call doesn't care about it
                if (!this.clearView(s, d, false)) {
                    clear = false;
                }
            }
            return clear;
        }


        return raytrace(8, src, dst, NetherPathfinderContext.Visibility.ALL);
    }

    public boolean clearView(Vec3 start, Vec3 dest, boolean ignoreLava) {
        final boolean clear;
        if (!ignoreLava) {
            // if start == dest then the cpp raytracer dies
            clear = start.equals(dest) || raytrace(start, dest);
        } else {
            clear = ctx.world().clip(new ClipContext(start, dest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx.player())).getType() == HitResult.Type.MISS;
        }

        if (Baritone.settings().elytraRenderRaytraces.value) {
            (clear ? this.clearLines : this.blockedLines).add(new Pair<>(start, dest));
        }
        return clear;
    }

    private static FloatArrayList pitchesToSolveFor(final float goodPitch, final boolean desperate) {
        final float minPitch = desperate ? -90 : Math.max(goodPitch - Baritone.settings().elytraPitchRange.value, -89);
        final float maxPitch = desperate ? 90 : Math.min(goodPitch + Baritone.settings().elytraPitchRange.value, 89);

        final FloatArrayList pitchValues = new FloatArrayList(fastCeil(maxPitch - minPitch) + 1);
        for (float pitch = goodPitch; pitch <= maxPitch; pitch++) {
            pitchValues.add(pitch);
        }
        for (float pitch = goodPitch - 1; pitch >= minPitch; pitch--) {
            pitchValues.add(pitch);
        }

        return pitchValues;
    }

    @FunctionalInterface
    private interface IntTriFunction<T> {
        T apply(int first, int second, int third);
    }

    private static final class IntTriple {
        public final int first;
        public final int second;
        public final int third;

        public IntTriple(int first, int second, int third) {
            this.first = first;
            this.second = second;
            this.third = third;
        }
    }

    private static final int FORCED_FIREWORK_TICKS = 8;

    private SolvedPitch solvePitch(final SolverContext context, final Vec3 goal, final int relaxation, final int followFrom,
                                   final int copyTicks, final boolean bySurvival, final boolean pushed) {
        final boolean desperate = relaxation == 2;
        final float goodPitch = RotationUtils.calcRotationFromVec3d(context.start, goal, ctx.playerRotations()).getPitch();
        final FloatArrayList pitches = pitchesToSolveFor(goodPitch, desperate);

        final IntTriFunction<PitchResult> solve = (ticks, ticksBoosted, ticksBoostDelay) ->
                this.solvePitch(context, goal, relaxation, followFrom, copyTicks, bySurvival, pushed, pitches.iterator(), ticks, ticksBoosted, ticksBoostDelay);

        final List<IntTriple> tests = new ArrayList<>();

        if (context.boost.isBoosted()) {
            final int guaranteed = context.boost.getGuaranteedBoostTicks();
            if (guaranteed == 0) {
                // uncertain when boost will run out
                final int lookahead = Math.max(4, 10 - context.boost.getMaximumBoostTicks());
                tests.add(new IntTriple(lookahead, 1, 0));
            } else if (guaranteed <= 5) {
                // boost will run out within 5 ticks
                tests.add(new IntTriple(guaranteed + 5, guaranteed, 0));
            } else {
                // there's plenty of guaranteed boost
                tests.add(new IntTriple(guaranteed + 1, guaranteed, 0));
            }
        }

        // Standard test, assume (not) boosted for entire duration
        final int ticks = desperate ? 3 : context.boost.isBoosted() ? Math.max(5, context.boost.getGuaranteedBoostTicks()) : Baritone.settings().elytraSimulationTicks.value;
        tests.add(new IntTriple(ticks, context.boost.isBoosted() ? ticks : 0, 0));

        final Optional<PitchResult> result = tests.stream()
                .map(i -> solve.apply(i.first, i.second, i.third))
                .filter(Objects::nonNull)
                .findFirst();
        if (result.isPresent()) {
            return new SolvedPitch(result.get(), false);
        }

        // If we used a firework would we be able to get out of the current situation??? perhaps
        if (desperate) {
            final List<IntTriple> testsBoost = new ArrayList<>();
            // it burns for a second and more, and a few ticks of that say little about what it flies into
            for (final int lookahead : new int[]{FORCED_FIREWORK_TICKS, ticks}) {
                for (int delay = 3; delay > 0; delay--) {
                    testsBoost.add(new IntTriple(lookahead, 10, delay));
                }
            }

            final Optional<PitchResult> resultBoost = testsBoost.stream()
                    .map(i -> solve.apply(i.first, i.second, i.third))
                    .filter(Objects::nonNull)
                    .findFirst();
            if (resultBoost.isPresent()) {
                return new SolvedPitch(resultBoost.get(), true);
            }
        }

        return null;
    }

    private PitchResult solvePitch(final SolverContext context, final Vec3 goal, final int relaxation,
                                   final int followFrom, final int copyTicks, final boolean bySurvival, final boolean pushed,
                                   final FloatIterator pitches, final int ticks, final int ticksBoosted,
                                   final int ticksBoostDelay) {
        // we are at a certain velocity, but we have a target velocity
        // what pitch would get us closest to our target velocity?
        // yaw is easy so we only care about pitch

        final Vec3 goalDelta = goal.subtract(context.start);
        final Vec3 goalDirection = goalDelta.normalize();

        final Deque<PitchResult> bestResults = new ArrayDeque<>();
        // The best pitch may be one the flight can't carry on from, so then every pitch is a candidate
        final List<PitchResult> allResults = followFrom >= 0 ? new ArrayList<>() : null;

        while (pitches.hasNext()) {
            final float pitch = pitches.nextFloat();
            final List<Vec3> displacement = this.simulate(
                    context,
                    goalDelta,
                    pitch,
                    ticks,
                    ticksBoosted,
                    ticksBoostDelay,
                    copyTicks
            );
            if (displacement == null) {
                continue;
            }
            final Vec3 last = displacement.get(displacement.size() - 1);
            double goodness = goalDirection.dot(last.normalize());
            if (landingMode) {
                goodness = -goalDelta.subtract(last).length();
            }
            final PitchResult bestSoFar = bestResults.peek();
            if (allResults != null) {
                allResults.add(new PitchResult(pitch, goodness, displacement));
            } else if (bestSoFar == null || goodness > bestSoFar.dot) {
                bestResults.push(new PitchResult(pitch, goodness, displacement));
            }
        }
        if (allResults != null) {
            // best first, and the sort is stable, so the first is the one bestResults would have had on top
            allResults.sort(Comparator.comparingDouble((PitchResult result) -> -result.dot));
        }

        final float yaw = RotationUtils.calcRotationFromVec3d(context.start, goal, ctx.playerRotations()).getYaw();
        PitchResult longest = null;
        int seen = 0;
        outer:
        for (final PitchResult result : allResults != null ? allResults : bestResults) {
            if (relaxation < 2) {
                // Ensure that the goal is visible along the entire simulated path
                // Reverse order iteration since the last position is most likely to fail
                for (int i = result.steps.size() - 1; i >= 1; i--) {
                    if (!clearView(context.start.add(result.steps.get(i)), goal, context.ignoreLava)) {
                        continue outer;
                    }
                }
            } else {
                // Ensure that the goal is visible from the final position
                if (!clearView(context.start.add(result.steps.get(result.steps.size() - 1)), goal, context.ignoreLava)) {
                    continue;
                }
            }

            if (ticksBoosted > 0 && !context.boost.isBoosted() && this.fireworkHitsWall(context, new Rotation(yaw, result.pitch))) {
                continue;
            }
            if (pushed && this.pushedIntoWall(context, new Rotation(yaw, result.pitch))) {
                continue;
            }

            if (bySurvival) {
                // every pitch would take as long as all the rest of the solve, so some of them, spread out
                if (seen++ % SURVIVAL_PITCH_STRIDE != 0) {
                    continue;
                }
                result.survival = this.followSurvival(context, followFrom, goal, result.pitch, copyTicks);
                if (longest == null || result.survival > longest.survival) {
                    longest = result;
                }
                if (result.survival >= Baritone.settings().elytraSimulationTicks.value || seen > SURVIVAL_PITCHES * SURVIVAL_PITCH_STRIDE) {
                    break;
                }
                continue;
            }
            if (followFrom >= 0 && !(landingMode ? this.canArrive(context, goal, result.pitch)
                    : this.canFollowPath(context, followFrom, goal, result.pitch, copyTicks))) {
                continue;
            }

            this.simulationLine = result.steps;
            return result;
        }
        if (longest != null) {
            this.simulationLine = longest.steps;
        }
        return longest;
    }

    private List<Vec3> simulate(final SolverContext context, final Vec3 goalDelta, final float pitch, final int ticks,
                                final int ticksBoosted, final int ticksBoostDelay, final int copyTicks) {
        final ITickableAimProcessor aimProcessor = context.aimProcessor.fork();
        Vec3 delta = goalDelta;
        Vec3 motion = context.motion;
        AABB hitbox = context.boundingBox;
        List<Vec3> displacement = new ArrayList<>(ticks + 1);
        displacement.add(Vec3.ZERO);
        int remainingTicksBoosted = ticksBoosted;

        for (int i = 0; i < ticks; i++) {
            final double cx = hitbox.minX + (hitbox.maxX - hitbox.minX) * 0.5D;
            final double cz = hitbox.minZ + (hitbox.maxZ - hitbox.minZ) * 0.5D;
            // the first tick is the one that is really flown, so it is always simulated, however close the goal is.
            // stopping before it used to pass any pitch at all for a goal under a block away, unchecked
            if (delta.lengthSqr() < 1 && (i > 0 || landingMode)) {
                break;
            }
            final Rotation rotation = aimProcessor.nextRotation(
                    RotationUtils.calcRotationFromVec3d(Vec3.ZERO, delta, ctx.playerRotations()).withPitch(pitch)
            );
            final Vec3 lookDirection = RotationUtils.calcLookDirectionFromRotation(rotation);

            motion = step(motion, lookDirection, rotation.getPitch());
            delta = delta.subtract(motion);

            if (!this.canMove(context, hitbox, motion)) {
                return null;
            }

            hitbox = hitbox.move(motion);
            if (copyTicks > 0 && !landingMode && this.serverCopyHitsWall(context, hitbox, motion, copyTicks)) {
                return null;
            }
            displacement.add(displacement.get(displacement.size() - 1).add(motion));

            if (i >= ticksBoostDelay && remainingTicksBoosted-- > 0) {
                motion = boost(motion, lookDirection);
            }
        }

        return displacement;
    }

    // How much wider than the player the server's copy of it is taken to be, on each side. Its speed is the player's
    // of a tick ago, give or take a little
    private static final double SERVER_COPY_MARGIN = 0.1;
    // A box side this close to a block boundary is on it. fastFloor can't tell apart anything finer than about 1e-7
    private static final double SIDE_EPSILON = 1.0E-5;

    @FunctionalInterface
    interface BlockTest {
        boolean passable(int x, int y, int z);
    }

    // any call to this must be done with the lock held
    private boolean serverCopyHitsWall(final SolverContext context, final AABB hitbox, final Vec3 motion, final int ticks) {
        return serverCopyHitsWall(hitbox, motion, SERVER_COPY_MARGIN, ticks, (x, y, z) -> this.passable(context, x, y, z));
    }

    /**
     * Whether the server's copy of the player would hit a wall if the player went straight on for so many ticks, see
     * {@link #stoppedSideways}. The server puts the copy back to where the player last was on every tick, but its speed is
     * its own, and a few ticks old when the two clocks run apart. So a tick after a turn it still makes the move from
     * before the turn, which ends about where two ticks straight on do
     */
    static boolean serverCopyHitsWall(final AABB hitbox, final Vec3 motion, final double margin, final int ticks, final BlockTest blocks) {
        AABB copy = hitbox;
        for (int i = 0; i < ticks; i++) {
            if (stoppedSideways(copy, motion, margin, blocks)) {
                return true;
            }
            copy = copy.move(motion.x, moveUpOrDown(copy, motion.y, blocks), motion.z);
        }
        return false;
    }

    // any call to this must be done with the lock held
    private boolean fireworkHitsWall(final SolverContext context, final Rotation rotation) {
        return fireworkHitsWall(context.boundingBox, context.motion, context.motion, rotation, SERVER_COPY_MARGIN,
                (x, y, z) -> this.passable(context, x, y, z));
    }

    // Whether a firework that was used before flies the server's copy into a wall if the player looks there now
    private boolean pushedIntoWall(final SolverContext context, final Rotation look) {
        return fireworkHitsWall(context.boundingBox, context.motion, context.pushedMotion, context.aimProcessor.fork().nextRotation(look), SERVER_COPY_MARGIN,
                (x, y, z) -> this.passable(context, x, y, z));
    }

    /**
     * Whether a firework would fly the server's copy of the player into a wall, see {@link #stoppedSideways}.
     * The server has the firework first: it speeds up the copy on the tick it is lit, while the player still glides
     * through that tick and maybe the next. So the copy's move is not the player's last one but a faster one, that
     * none of the simulated flights had in them. After those two ticks the player has the speed as well.
     *
     * @param hitbox   The hitbox before the move the player makes this tick
     * @param motion   The motion before that move
     * @param pushed   The motion of the copy, the same one if the firework is lit now
     * @param rotation Where the player looks this tick
     * @param margin   How much to widen the hitbox by on each side
     */
    static boolean fireworkHitsWall(final AABB hitbox, final Vec3 motion, final Vec3 pushed, final Rotation rotation, final double margin, final BlockTest blocks) {
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(rotation);
        final float pitch = rotation.getPitch();

        final Vec3 glide = step(motion, look, pitch);
        final AABB next = hitbox.move(glide);
        final Vec3 copy = step(boost(pushed, look), look, pitch);
        if (stoppedSideways(next, copy, margin, blocks)) {
            return true;
        }
        // whether the player has the firework by the second tick depends on the connection
        final Vec3 copyAfter = step(boost(copy, look), look, pitch);
        return stoppedSideways(next.move(step(glide, look, pitch)), copyAfter, margin, blocks)
                || stoppedSideways(next.move(step(boost(glide, look), look, pitch)), copyAfter, margin, blocks);
    }

    /**
     * Whether the server would deal fly into wall damage after a move. The server flies its own copy of the player,
     * and that is the one the damage comes from: each tick it starts where the player's last movement packet put it
     * and flies on at its own speed, which lags the player's by a tick, so its move is the player's last one made
     * once more. A move that turns away from a wall just in time is clear for the player and a hit for the copy.
     * Only being stopped sideways counts, a floor or a ceiling does no damage, and the axes are resolved one at a
     * time in the game's order.
     *
     * @param hitbox The hitbox after the move
     * @param motion The move
     * @param margin How much to widen the hitbox by on each side
     */
    static boolean stoppedSideways(final AABB hitbox, final Vec3 motion, final double margin, final BlockTest blocks) {
        // y first, stopping at the first floor or ceiling. not with the margin: next to a wall that would stand on it
        final AABB box = hitbox.move(0, moveUpOrDown(hitbox, motion.y, blocks), 0);

        // then the longer of x and z, then the other
        if (Math.abs(motion.x) < Math.abs(motion.z)) {
            return stoppedAlong(box, 0, motion.z, margin, blocks)
                    || stoppedAlong(box.move(0, 0, motion.z), motion.x, 0, margin, blocks);
        }
        return stoppedAlong(box, motion.x, 0, margin, blocks)
                || stoppedAlong(box.move(motion.x, 0, 0), 0, motion.z, margin, blocks);
    }

    // How far a move up or down gets before a floor or a ceiling
    private static double moveUpOrDown(final AABB hitbox, final double dy, final BlockTest blocks) {
        final double eps = SIDE_EPSILON;
        final int x0 = fastFloor(hitbox.minX + eps);
        final int x1 = fastFloor(hitbox.maxX - eps);
        final int z0 = fastFloor(hitbox.minZ + eps);
        final int z1 = fastFloor(hitbox.maxZ - eps);
        if (dy < 0) {
            final int end = fastFloor(hitbox.minY + dy);
            for (int y = fastCeil(hitbox.minY + eps) - 1; y >= end; y--) {
                if (!allPassable(blocks, x0, x1, y, y, z0, z1)) {
                    return Math.min(0, y + 1 - hitbox.minY);
                }
            }
        } else if (dy > 0) {
            final int end = fastFloor(hitbox.maxY + dy);
            for (int y = fastCeil(hitbox.maxY - eps); y <= end; y++) {
                if (!allPassable(blocks, x0, x1, y, y, z0, z1)) {
                    return Math.max(0, y - hitbox.maxY);
                }
            }
        }
        return dy;
    }

    // Whether a move along x or along z, with 0 for the other one, runs into a block. The margin is on the sides of the
    // box and on how far it gets, but the blocks are looked at from the box itself on: a wall closer than the margin
    // would be behind the front of a wider box, and never seen
    private static boolean stoppedAlong(final AABB box, final double dx, final double dz, final double margin, final BlockTest blocks) {
        final double eps = SIDE_EPSILON;
        final int y0 = fastFloor(box.minY + eps);
        final int y1 = fastFloor(box.maxY - eps);
        if (dx != 0) {
            final int from = dx > 0 ? fastCeil(box.maxX - eps) : fastFloor(box.minX - margin + dx);
            final int to = dx > 0 ? fastFloor(box.maxX + margin + dx) : fastCeil(box.minX + eps) - 1;
            return !allPassable(blocks, from, to, y0, y1, fastFloor(box.minZ - margin + eps), fastFloor(box.maxZ + margin - eps));
        }
        if (dz != 0) {
            final int from = dz > 0 ? fastCeil(box.maxZ - eps) : fastFloor(box.minZ - margin + dz);
            final int to = dz > 0 ? fastFloor(box.maxZ + margin + dz) : fastCeil(box.minZ + eps) - 1;
            return !allPassable(blocks, fastFloor(box.minX - margin + eps), fastFloor(box.maxX + margin - eps), y0, y1, from, to);
        }
        return false;
    }

    private static boolean allPassable(final BlockTest blocks, final int x0, final int x1, final int y0, final int y1,
                                       final int z0, final int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (!blocks.passable(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // The pitches tried when no way to the path is left, see solveEscape
    private static final float[] ESCAPE_PITCHES = {-10, 10, -30, 30, -60};

    /**
     * The last resort, for a tick on which nothing leads to the path without hitting something: the rotation that
     * keeps the flight clear of walls the longest, and of those the one that stays clear of the ceiling, which does
     * no harm, the longest. Without it the tick was flown anyway, facing the path, with nothing checked. A tick later
     * there may be a way to the path again.
     *
     * @return {@code null} if every direction hits something this very tick, and still would up against it
     */
    private Solution solveEscape(final SolverContext context) {
        final Solution clear = this.solveEscape(context, context.motion);
        if (clear != null) {
            return clear;
        }
        // whatever it does, it hits something this tick, and that takes the speed towards it. what's left to choose is
        // where it goes from there. a firework would push it into the same wall for as long as it looks that way
        final Vec3 motion = context.motion;
        final AABB hitbox = context.boundingBox;
        return this.solveEscape(context, new Vec3(
                this.canMove(context, hitbox, new Vec3(motion.x, 0, 0), 0) ? motion.x : 0,
                this.canMove(context, hitbox, new Vec3(0, motion.y, 0), 0) ? motion.y : 0,
                this.canMove(context, hitbox, new Vec3(0, 0, motion.z), 0) ? motion.z : 0
        ));
    }

    private Solution solveEscape(final SolverContext context, final Vec3 motion) {
        final Solution clear = context.pushedMotion == null ? null : this.solveEscape(context, motion, true);
        return clear != null ? clear : this.solveEscape(context, motion, false);
    }

    private Solution solveEscape(final SolverContext context, final Vec3 motion, final boolean pushed) {
        final int ticks = Baritone.settings().elytraSimulationTicks.value;
        final float heading = RotationUtils.calcRotationFromVec3d(Vec3.ZERO, context.motion, ctx.playerRotations()).getYaw();
        Rotation best = null;
        int bestTicks = 0;
        int bestBelowCeiling = 0;
        float bestTurn = 0;
        for (int turn = 0; turn <= 180; turn += 20) {
            for (int side = -1; side <= 1; side += 2) {
                if (side > 0 && (turn == 0 || turn == 180)) {
                    continue; // the same as the other side
                }
                final float yaw = heading + side * turn;
                for (final float pitch : ESCAPE_PITCHES) {
                    if (Thread.interrupted()) {
                        return null; // cancelled by the game thread
                    }
                    final Rotation hold = new Rotation(yaw, pitch);
                    if (pushed && this.pushedIntoWall(context, hold)) {
                        continue;
                    }
                    final int clear = this.clearTicks(context, motion, hold, ticks, true);
                    if (clear == 0 || clear < bestTicks) {
                        continue;
                    }
                    final int belowCeiling = this.clearTicks(context, motion, hold, ticks, false);
                    // of two that stay clear as long, the one that turns the least
                    if (clear > bestTicks || belowCeiling > bestBelowCeiling || (belowCeiling == bestBelowCeiling && turn < bestTurn)) {
                        best = hold;
                        bestTicks = clear;
                        bestBelowCeiling = belowCeiling;
                        bestTurn = turn;
                    }
                }
            }
        }
        return best == null ? null : new Solution(context, best, null, false, false, true);
    }

    // The pitches tried to get away from lava, see solveClimb
    private static final float[] CLIMB_PITCHES = {-45, -65, -85};
    private static final int CLIMB_TICKS = 12;
    private static final int MIN_CLIMB_TICKS = 4;

    /** Whether the player is about to come down in lava right below with no speed to get away, like after a jump beside it */
    private boolean isSinkingIntoLava() {
        final Vec3 motion = ctx.playerMotion();
        if (motion.y > 0 || motion.length() > 0.4) {
            return false;
        }
        final AABB below = ctx.player().getBoundingBox().inflate(0.5, 0, 0.5).expandTowards(0, -2.5, 0);
        for (final BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(below.minX, below.minY, below.minZ), BlockPos.containing(below.maxX, below.maxY, below.maxZ))) {
            if (MovementHelper.isLava(this.bsi.get0(pos))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The rotation in which a firework lit now takes the player up and away for the longest without hitting something
     *
     * @return {@code null} if there's no room for it
     */
    private Rotation solveClimb(final SolverContext context) {
        final float heading = this.lastRotation != null ? this.lastRotation.getYaw() : ctx.playerRotations().getYaw();
        Rotation best = null;
        int bestTicks = MIN_CLIMB_TICKS - 1;
        for (int turn = 0; turn <= 180; turn += 30) {
            for (int side = -1; side <= 1; side += 2) {
                for (final float pitch : CLIMB_PITCHES) {
                    final Rotation up = new Rotation(heading + side * turn, pitch);
                    final int clear = this.climbTicks(context, up);
                    if (clear > bestTicks) {
                        best = up;
                        bestTicks = clear;
                    }
                }
            }
        }
        return best;
    }

    // How many ticks a firework takes the player this way before it hits something. Unlike clearTicks it's also for a
    // player who lies on the floor of the lava or right up against a wall. That only stops them for the first tick
    private int climbTicks(final SolverContext context, final Rotation up) {
        final Vec3 look = RotationUtils.calcLookDirectionFromRotation(up);
        AABB hitbox = context.boundingBox.inflate(-0.02);
        Vec3 motion = Vec3.ZERO; // lava leaves nothing of what was before
        for (int i = 0; i < CLIMB_TICKS; i++) {
            motion = boost(i == 0 ? motion : step(motion, look, up.getPitch()), look);
            if (!this.canMove(context, hitbox, motion, 0)) {
                return i;
            }
            hitbox = hitbox.move(motion);
        }
        return CLIMB_TICKS;
    }

    // slower than half a block a tick the game forgets about the fall
    private static final double SAFE_FALL_SPEED = 0.4;
    // level flight takes off about a tenth of the fall speed a tick, so 0.07 or so for each block down. with a margin
    private static final double BRAKING_PER_BLOCK = 0.045;
    private static final int BRAKING_TICKS = 12;
    // a firework gets a glide that looks down from slow to far too fast within a tick or two
    private static final double NO_BOOSTED_DIVE_HEIGHT = 10;

    /** Whether a glide at this speed has to pull up now to touch down unhurt */
    static boolean isFallingTooFast(final double motionY, final double height, final boolean boosted) {
        return boosted && motionY < 0 && height < NO_BOOSTED_DIVE_HEIGHT
                || -motionY > SAFE_FALL_SPEED + Math.max(0, height - 1) * BRAKING_PER_BLOCK;
    }

    /**
     * The level rotation with the most room, for a glide without a landing spot that comes down too fast for its height
     *
     * @return {@code null} if it's slow enough, or there's no room for it
     */
    private Rotation solveBrake(final SolverContext context) {
        if (context.motion.y >= 0) {
            return null;
        }
        final BlockPos feet = ctx.playerFeet();
        int ground = feet.getY();
        while (ground > feet.getY() - 40 && ground > ctx.world().getMinY() && this.bsi.get0(feet.getX(), ground - 1, feet.getZ()).getBlock() instanceof AirBlock) {
            ground--;
        }
        if (!isFallingTooFast(context.motion.y, context.start.y - ground, context.boost.isBoosted())) {
            return null;
        }
        // pulling up takes it to the side, and it's the end of the path that has no lava around it. so that way if there's a choice
        final Vec3 end = context.path.getVec(context.path.size() - 1);
        final double x = end.x - context.start.x;
        final double z = end.z - context.start.z;
        final double distance = Math.sqrt(x * x + z * z);
        final float heading = this.lastRotation != null ? this.lastRotation.getYaw() : ctx.playerRotations().getYaw();
        Rotation best = null;
        double bestScore = 0;
        for (int turn = 0; turn < 360; turn += 20) {
            final Rotation level = new Rotation(heading + turn, 0);
            final int clear = this.clearTicks(context, context.motion, level, BRAKING_TICKS, false);
            if (clear < 3) {
                continue;
            }
            final Vec3 look = RotationUtils.calcLookDirectionFromRotation(level);
            final double towardsEnd = distance == 0 ? 0 : (look.x * x + look.z * z) / distance * Math.min(1, distance / 4);
            final double score = clear + 4 * towardsEnd + (turn == 0 ? 0.5 : 0); // and it doesn't turn for nothing
            if (score > bestScore) {
                best = level;
                bestScore = score;
            }
        }
        return best;
    }

    private static final double CEILING_GAP = 0.05;

    // How many ticks the flight stays clear of blocks while it holds this rotation. With alongCeiling a ceiling
    // doesn't count, it only takes the way up
    private int clearTicks(final SolverContext context, final Vec3 start, final Rotation hold, final int ticks, final boolean alongCeiling) {
        final ITickableAimProcessor aimProcessor = context.aimProcessor.fork();
        Vec3 motion = start;
        AABB hitbox = context.boundingBox;
        int remainingTicksBoosted = context.boost.isBoosted() ? context.boost.getGuaranteedBoostTicks() : 0;

        for (int i = 0; i < ticks; i++) {
            final Rotation rotation = aimProcessor.nextRotation(hold);
            final Vec3 lookDirection = RotationUtils.calcLookDirectionFromRotation(rotation);

            motion = step(motion, lookDirection, rotation.getPitch());
            // with the usual padding a player that is right up against a block could not move at all, not even away
            final double padding = i == 0 ? 0 : 0.01;
            if (!this.canMove(context, hitbox, motion, padding)) {
                if (!alongCeiling || motion.y <= 0) {
                    return i;
                }
                motion = new Vec3(motion.x, 0, motion.z);
                if (!this.canMove(context, hitbox.contract(0, CEILING_GAP, 0), motion, padding)) {
                    return i;
                }
            }
            hitbox = hitbox.move(motion);
            if (remainingTicksBoosted-- > 0) {
                motion = boost(motion, lookDirection);
            }
        }
        return ticks;
    }

    /**
     * Whether the flight can go on along the path after aiming at {@code dest} with this pitch. {@link #simulate}
     * stops where it reaches the point it aims at, and says nothing about what comes after: a turn right behind it
     * that can't be made at this speed, a floor or a ceiling. This flies on from there towards the path nodes that
     * follow, each in turn, for as many ticks as an unboosted simulation looks ahead.
     *
     * @param index The index in the path of the node that {@code dest} was made from
     */
    private boolean canFollowPath(final SolverContext context, final int index, final Vec3 dest, final float pitch, final int copyTicks) {
        return this.followSurvival(context, index, dest, pitch, copyTicks) >= Baritone.settings().elytraSimulationTicks.value;
    }

    // For how many ticks the flight could carry on along the path, as in canFollowPath, before it hits something
    private int followSurvival(final SolverContext context, final int index, final Vec3 dest, final float pitch, final int copyTicks) {
        if (!context.boost.isBoosted()) {
            return this.followTicks(context, index, dest, pitch, 0, copyTicks, Collections.emptyList(), null);
        }
        // a firework steers far better than a glide at the same speed, and when it burns out isn't known in advance.
        // whichever tick that is, the flight has to cope
        final int guaranteed = context.boost.getGuaranteedBoostTicks();
        final int maximum = context.boost.getMaximumBoostTicks();
        final int ticks = this.followTicks(context, index, dest, pitch, guaranteed, copyTicks, Collections.emptyList(), null);
        return maximum == guaranteed ? ticks : Math.min(ticks, this.followTicks(context, index, dest, pitch, maximum, copyTicks, Collections.emptyList(), null));
    }

    // Where the flight would look on the ticks after the next one, as followSurvival flew it
    private List<Rotation> planOf(final SolverContext context, final int index, final Vec3 dest, final float pitch) {
        final List<Rotation> looks = new ArrayList<>();
        this.followTicks(context, index, dest, pitch, context.boost.getGuaranteedBoostTicks(), 0, Collections.emptyList(), looks);
        return looks.isEmpty() ? looks : looks.subList(1, looks.size());
    }

    private static boolean turnsAround(final SolverContext context, final Vec3 dest) {
        final Vec3 motion = context.motion.multiply(1, 0, 1);
        return context.boost.isBoosted() && motion.lengthSqr() > 1 && dest.subtract(context.start).dot(motion) < 0;
    }

    // For how many ticks the flight could carry on with the plan of the last solution, and along the path after that
    private int planSurvival(final SolverContext context, final List<Rotation> plan, final int copyTicks) {
        final Vec3 near = context.path.getVec(context.playerNear);
        final int guaranteed = context.boost.getGuaranteedBoostTicks();
        final int maximum = context.boost.getMaximumBoostTicks();
        final int ticks = this.followTicks(context, context.playerNear, near, 0, guaranteed, copyTicks, plan, null);
        return maximum == guaranteed ? ticks : Math.min(ticks, this.followTicks(context, context.playerNear, near, 0, maximum, copyTicks, plan, null));
    }

    // held is where it looks for the first ticks, whatever dest is, and looks takes down where it looked on each
    private int followTicks(final SolverContext context, final int index, final Vec3 dest, final float pitch, final int ticksBoosted, final int copyTicks,
                            final List<Rotation> held, final List<Rotation> looks) {
        final NetherPath path = context.path;
        final int last = path.size() - 1;
        final int ticks = Baritone.settings().elytraSimulationTicks.value;
        final ITickableAimProcessor aimProcessor = context.aimProcessor.fork();
        Vec3 pos = context.start;
        Vec3 motion = context.motion;
        AABB hitbox = context.boundingBox;
        int remainingTicksBoosted = ticksBoosted;
        // first towards dest with the pitch that was solved for, as simulate did, then along the path
        boolean aiming = held.isEmpty();
        int next = index;
        Vec3 target = dest;

        for (int i = 0; i < ticks; i++) {
            Vec3 delta = target.subtract(pos);
            if (aiming && (delta.lengthSqr() < 1 || (i > 0 && delta.dot(motion) < 0))) {
                aiming = false; // there, or past it
            }
            if (!aiming) {
                // aim some way ahead rather than at the very next node, as the real thing does
                while (next < last && path.getVec(next).distanceToSqr(pos) < FOLLOW_PATH_DISTANCE * FOLLOW_PATH_DISTANCE) {
                    next++;
                }
                target = path.getVec(next);
                delta = target.subtract(pos);
                if (delta.lengthSqr() < 1 && i >= held.size()) {
                    break; // the end of the path
                }
            }
            final Rotation toTarget = i < held.size() ? held.get(i) : RotationUtils.calcRotationFromVec3d(Vec3.ZERO, delta, ctx.playerRotations());
            final Rotation look = aiming ? toTarget.withPitch(pitch) : toTarget;
            if (looks != null) {
                looks.add(look);
            }
            final Rotation rotation = aimProcessor.nextRotation(look);
            final Vec3 lookDirection = RotationUtils.calcLookDirectionFromRotation(rotation);

            motion = step(motion, lookDirection, rotation.getPitch());
            if (!this.canMove(context, hitbox, motion)) {
                return i;
            }

            hitbox = hitbox.move(motion);
            pos = pos.add(motion);
            if (copyTicks > 0 && this.serverCopyHitsWall(context, hitbox, motion, copyTicks)) {
                return i;
            }

            if (remainingTicksBoosted-- > 0) {
                motion = boost(motion, lookDirection);
            }
        }
        return ticks;
    }

    // For how many ticks the flight is turned round before a landing spot, and the pitches for that, see solveLandingBrake
    private static final int[] LANDING_BRAKE_TICKS = {1, 2, 4, 8};
    private static final float[] LANDING_BRAKE_PITCHES = {0, 40, -40};

    /**
     * With no pitch that {@link #canArrive} at the landing spot, the flight comes too fast for the room behind it. It has
     * to turn round before it's there and not after, which with a firework burning is a brake as good as any
     *
     * @return {@code null} if there's no need for it, or it wouldn't help either
     */
    private Rotation solveLandingBrake(final SolverContext context) {
        final Vec3 spot = context.path.getVec(context.path.size() - 1).add(0.5, 0.5, 0.5);
        final Rotation toSpot = RotationUtils.calcRotationFromVec3d(context.start, spot, ctx.playerRotations());
        for (final float pitch : pitchesToSolveFor(toSpot.getPitch(), false)) {
            if (this.canArrive(context, spot, pitch)) {
                return null;
            }
        }
        for (final int ticks : LANDING_BRAKE_TICKS) {
            for (final float pitch : LANDING_BRAKE_PITCHES) {
                final Rotation brake = new Rotation(toSpot.getYaw() + 180, pitch);
                if (this.canArrive(context, spot, toSpot.getPitch(), brake, ticks)) {
                    return brake;
                }
            }
        }
        return null;
    }

    /**
     * Whether the flight still gets away from the walls behind a landing spot after aiming at the spot with this pitch.
     * {@link #simulate} is content with reaching it, at any speed. From there the flight turns back to it, which slows it
     * down, but with the rest of a firework or on the way up that takes more room than there is behind most ledges. The
     * ground and a ceiling do no harm.
     */
    private boolean canArrive(final SolverContext context, final Vec3 spot, final float pitch) {
        return this.canArrive(context, spot, pitch, null, 0);
    }

    // brake is where it looks for the first ticks
    private boolean canArrive(final SolverContext context, final Vec3 spot, final float pitch, final Rotation brake, final int ticksBraking) {
        return this.canArrive(context, spot, pitch, brake, ticksBraking, context.boost.getGuaranteedBoostTicks())
                && (!context.boost.isBoosted() || this.canArrive(context, spot, pitch, brake, ticksBraking, context.boost.getMaximumBoostTicks()));
    }

    private boolean canArrive(final SolverContext context, final Vec3 spot, final float pitch, final Rotation brake, final int ticksBraking, final int ticksBoosted) {
        final ITickableAimProcessor aimProcessor = context.aimProcessor.fork();
        final BlockTest blocks = (x, y, z) -> this.passable(context, x, y, z);
        Vec3 pos = context.start;
        Vec3 motion = context.motion;
        AABB hitbox = context.boundingBox;
        boolean aiming = true;
        for (int i = 0; i < Baritone.settings().elytraSimulationTicks.value; i++) {
            final Vec3 delta = spot.subtract(pos);
            aiming &= delta.lengthSqr() >= 1 && (i <= ticksBraking || delta.dot(motion) >= 0);
            final Rotation toSpot = RotationUtils.calcRotationFromVec3d(Vec3.ZERO, delta, ctx.playerRotations());
            final Rotation rotation = aimProcessor.nextRotation(i < ticksBraking ? brake : aiming ? toSpot.withPitch(pitch) : toSpot);
            final Vec3 lookDirection = RotationUtils.calcLookDirectionFromRotation(rotation);

            motion = step(motion, lookDirection, rotation.getPitch());
            if (stoppedSideways(hitbox, motion, 0, blocks)) {
                return false;
            }
            if (!this.canMove(context, hitbox, new Vec3(0, motion.y, 0), 0)) {
                if (motion.y <= 0) {
                    return true; // down
                }
                motion = new Vec3(motion.x, 0, motion.z);
            }
            hitbox = hitbox.move(motion);
            pos = pos.add(motion);
            if (i < ticksBoosted) {
                motion = boost(motion, lookDirection);
            }
        }
        return true;
    }

    // any call to this must be done with the lock held
    private boolean canMove(final SolverContext context, final AABB hitbox, final Vec3 motion) {
        return this.canMove(context, hitbox, motion, 0.01);
    }

    // any call to this must be done with the lock held
    private boolean canMove(final SolverContext context, final AABB hitbox, final Vec3 motion, final double padding) {
        // Collision box while the player is in motion, with additional padding for safety
        // Use expandTowards for directional swept volume (fixes #5049)
        // expandTowards handles negative vectors correctly (unlike inflate)
        // and provides full swept volume coverage (unlike move)
        final AABB inMotion = hitbox.expandTowards(motion.x, motion.y, motion.z).inflate(padding);
        if (context.bounds != null && !context.bounds.contains(inMotion.minX, inMotion.minZ, inMotion.maxX, inMotion.maxZ)) {
            return false; // the world border is as hard as any wall
        }

        int xmin = fastFloor(inMotion.minX);
        int xmax = fastCeil(inMotion.maxX);
        int ymin = fastFloor(inMotion.minY);
        int ymax = fastCeil(inMotion.maxY);
        int zmin = fastFloor(inMotion.minZ);
        int zmax = fastCeil(inMotion.maxZ);
        for (int x = xmin; x < xmax; x++) {
            for (int y = ymin; y < ymax; y++) {
                for (int z = zmin; z < zmax; z++) {
                    if (!this.passable(context.boi, x, y, z, context.ignoreLava)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // See EntityFireworkRocket
    static Vec3 boost(final Vec3 motion, final Vec3 lookDirection) {
        return motion.add(
                lookDirection.x * 0.1 + (lookDirection.x * 1.5 - motion.x) * 0.5,
                lookDirection.y * 0.1 + (lookDirection.y * 1.5 - motion.y) * 0.5,
                lookDirection.z * 0.1 + (lookDirection.z * 1.5 - motion.z) * 0.5
        );
    }

    static Vec3 step(final Vec3 motion, final Vec3 lookDirection, final float pitch) {
        double motionX = motion.x;
        double motionY = motion.y;
        double motionZ = motion.z;

        float pitchRadians = pitch * RotationUtils.DEG_TO_RAD_F;
        double pitchBase2 = Math.sqrt(lookDirection.x * lookDirection.x + lookDirection.z * lookDirection.z);
        double flatMotion = Math.sqrt(motionX * motionX + motionZ * motionZ);
        double thisIsAlwaysOne = lookDirection.length();
        float pitchBase3 = Mth.cos(pitchRadians);
        //System.out.println("always the same lol " + -pitchBase + " " + pitchBase3);
        //System.out.println("always the same lol " + Math.abs(pitchBase3) + " " + pitchBase2);
        //System.out.println("always 1 lol " + thisIsAlwaysOne);
        pitchBase3 = (float) ((double) pitchBase3 * (double) pitchBase3 * Math.min(1, thisIsAlwaysOne / 0.4));
        motionY += -0.08 + (double) pitchBase3 * 0.06;
        if (motionY < 0 && pitchBase2 > 0) {
            double speedModifier = motionY * -0.1 * (double) pitchBase3;
            motionY += speedModifier;
            motionX += lookDirection.x * speedModifier / pitchBase2;
            motionZ += lookDirection.z * speedModifier / pitchBase2;
        }
        if (pitchRadians < 0) { // if you are looking down (below level)
            double anotherSpeedModifier = flatMotion * (double) (-Mth.sin(pitchRadians)) * 0.04;
            motionY += anotherSpeedModifier * 3.2;
            motionX -= lookDirection.x * anotherSpeedModifier / pitchBase2;
            motionZ -= lookDirection.z * anotherSpeedModifier / pitchBase2;
        }
        if (pitchBase2 > 0) { // this is always true unless you are looking literally straight up (let's just say the bot will never do that)
            motionX += (lookDirection.x / pitchBase2 * flatMotion - motionX) * 0.1;
            motionZ += (lookDirection.z / pitchBase2 * flatMotion - motionZ) * 0.1;
        }
        motionX *= 0.99f;
        motionY *= 0.98f;
        motionZ *= 0.99f;
        //System.out.println(motionX + " " + motionY + " " + motionZ);

        return new Vec3(motionX, motionY, motionZ);
    }

    // any call to this must be done with the lock held
    private boolean passable(final SolverContext context, final int x, final int y, final int z) {
        return (context.bounds == null || context.bounds.contains(x, z)) && this.passable(context.boi, x, y, z, context.ignoreLava);
    }

    // any call to this must be done with the lock held
    private boolean passable(BlockStateOctreeInterface boi, int x, int y, int z, boolean ignoreLava) {
        if (ignoreLava) {
            final BlockState state = this.bsi.get0(x, y, z);
            return state.getBlock() instanceof AirBlock || MovementHelper.isLava(state);
        } else {
            if (y >= ctx.world().getMaxY() || y < ctx.world().getMinY()) {
                return true;
            }
            return !boi.get0(x, y, z);
        }
    }

    private void tickInventoryTransactions() {
        if (invTickCountdown <= 0) {
            Runnable r = invTransactionQueue.poll();
            if (r != null) {
                r.run();
                invTickCountdown = Baritone.settings().ticksBetweenInventoryMoves.value;
            }
        }
        if (invTickCountdown > 0) invTickCountdown--;
    }

    public boolean isMovingItems() {
        return !this.invTransactionQueue.isEmpty();
    }

    /**
     * Takes over the inventory clicks {@code previous} hasn't made yet. Dropping them halfway through an elytra swap
     * leaves the spare elytra on the cursor, where nothing will swap to it
     */
    public void takeInventoryTransactions(ElytraBehavior previous) {
        this.invTransactionQueue.addAll(previous.invTransactionQueue);
        previous.invTransactionQueue.clear();
        this.invTickCountdown = previous.invTickCountdown;
    }

    private void queueWindowClick(int windowId, int slotId, int button, ClickType type) {
        invTransactionQueue.add(() -> ctx.playerController().windowClick(windowId, slotId, button, type, ctx.player()));
    }

    // with one durability left it doesn't fly any more, and nothing is swapped once the flight is over
    private static int minimumDurability() {
        return Math.max(Baritone.settings().elytraMinimumDurability.value, 2);
    }

    private int findGoodElytra() {
        NonNullList<ItemStack> invy = ctx.player().getInventory().items;
        for (int i = 0; i < invy.size(); i++) {
            ItemStack slot = invy.get(i);
            if (slot.getItem() == Items.ELYTRA && (slot.getMaxDamage() - slot.getDamageValue()) > minimumDurability()) {
                return i;
            }
        }
        return -1;
    }

    private void trySwapElytra() {
        if (!Baritone.settings().elytraAutoSwap.value || !invTransactionQueue.isEmpty()) {
            return;
        }

        ItemStack chest = ctx.player().getItemBySlot(EquipmentSlot.CHEST);
        if (chest.getItem() != Items.ELYTRA
                || chest.getMaxDamage() - chest.getDamageValue() > minimumDurability()) {
            return;
        }

        int goodElytraSlot = findGoodElytra();
        if (goodElytraSlot != -1) {
            final int CHEST_SLOT = 6;
            final int slotId = goodElytraSlot < 9 ? goodElytraSlot + 36 : goodElytraSlot;
            queueWindowClick(ctx.player().inventoryMenu.containerId, slotId, 0, ClickType.PICKUP);
            queueWindowClick(ctx.player().inventoryMenu.containerId, CHEST_SLOT, 0, ClickType.PICKUP);
            queueWindowClick(ctx.player().inventoryMenu.containerId, slotId, 0, ClickType.PICKUP);
        }
    }

    void logVerbose(String message) {
        if (Baritone.settings().elytraChatSpam.value) {
            logDebug(message);
        }
    }

    // so we don't get stuck trying to pathfind through the roof
    private BetterBlockPos fixDestination(BetterBlockPos dst) {
        if (NetherPathfinderContext.isNether(ctx.world())) {
            if (ctx.player().getY() >= 128 && dst.y < 128) {
                return new BetterBlockPos(dst.x, 128, dst.z);
            }
            else if (ctx.player().getY() < 128 && dst.y >= 128) {
                return new BetterBlockPos(dst.x, 64, dst.z);
            }
        }
        return dst;
    }

    private BetterBlockPos destinationFixed() {
        return fixDestination(this.destination);
    }

    public boolean raytrace(double startX, double startY, double startZ, double endX, double endY, double endZ) {
        return this.raytrace(new Vec3(startX, startY, startZ), new Vec3(endX, endY, endZ));
    }

    public boolean raytrace(Vec3 start, Vec3 end) {
        final int maxHeight = npfContext.getMaxHeight() + ctx.world().getMinY();
        final int minHeight = ctx.world().getMinY();
        // up there is nothing but air, unless we fly under the roof of the nether or the world is very high. so only the part of
        // the line below counts. asking the world costs many times as much, and a flight near the top asks thousands of times a tick
        if ((start.y >= maxHeight || end.y >= maxHeight) && maxHeight >= ctx.world().getMinY() + ctx.world().getHeight()) {
            if (start.y >= maxHeight && end.y >= maxHeight) {
                return true;
            }
            final double top = maxHeight - 1.0E-6;
            final double part = (top - start.y) / (end.y - start.y);
            final Vec3 cut = new Vec3(start.x + (end.x - start.x) * part, top, start.z + (end.z - start.z) * part);
            return start.y >= maxHeight ? this.raytrace(cut, end) : this.raytrace(start, cut);
        }
        final boolean isOOB = start.y >= maxHeight || end.y >= maxHeight || start.y < minHeight || end.y < minHeight;
        if (isOOB) {
            return ctx.world().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ctx.player())).getType() == HitResult.Type.MISS;
        }
        return npfContext.raytrace(start.x, start.y, start.z, end.x, end.y, end.z);
    }

    public boolean raytrace(int count, double[] src, double[] dst, int visibility) {
        if (src.length != count * 3 || src.length != dst.length) {
            throw new IllegalArgumentException("Expected source and dst to have length of " + (count * 3));
        }
        final int maxHeight = npfContext.getMaxHeight() + ctx.world().getMinY();

        boolean isOOB = false;
        for(int i = 1; i < src.length; i += 3) {
            if (src[i] >= maxHeight || src[i] < ctx.world().getMinY() ||
                    dst[i] >= maxHeight || dst[i] < ctx.world().getMinY()) {
                isOOB = true;
                break;
            }
        }

        if(isOOB) {
            for (int i = 0; i < count; i++) {
                Vec3 start = new Vec3(src[i * 3], src[i * 3 + 1], src[i * 3 + 2]);
                Vec3 end = new Vec3(dst[i * 3], dst[i * 3 + 1], dst[i * 3 + 2]);
                if (!this.raytrace(start, end)) {
                    return false;
                }
            }
            return true;
        }

        return npfContext.raytrace(count, src, dst, visibility);
    }
}
