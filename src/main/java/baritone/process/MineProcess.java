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
import baritone.api.BaritoneAPI;
import baritone.api.pathing.goals.*;
import baritone.api.process.IMineProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.*;
import baritone.api.utils.input.Input;
import baritone.api.utils.interfaces.IGoalRenderPos;
import baritone.cache.CachedChunk;
import baritone.cache.FasterWorldScanner;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.BlockStateInterface;
import baritone.utils.ToolSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static baritone.api.pathing.movement.ActionCosts.COST_INF;

/**
 * Mine blocks of a certain type
 *
 * @author leijurv
 */
public final class MineProcess extends BaritoneProcessHelper implements IMineProcess {

    private static final int MAX_LOOKED_AT = 50000;
    private static final int TICKS_WITHOUT_TOOL = 40; // it may only be on its way from one slot to another

    private BlockOptionalMetaLookup filter;
    private BlockOptionalMetaLookup lastFilter;
    private List<BlockPos> knownOreLocations;
    private List<BlockPos> blacklist; // inaccessible
    private Map<BlockPos, Long> anticipatedDrops;
    private final DroppedItems drops = new DroppedItems();
    private final Set<Block> withoutTool = new HashSet<>(); // those we said so about
    // of what we're after, what no tool on the hotbar gets anything out of. replaced and never changed, scans read it
    private volatile Set<Block> outOfReach = Collections.emptySet();
    private int ticksWithoutTool; // for any of it
    private int ticksFetching; // one out of the bag, for some of it
    private final Death death;
    private BlockPos branchPoint;
    private GoalRunAway branchPointRunaway;
    private volatile int offLevel; // the closest we've been to the level that we explore on. paths are calculated on other threads
    private boolean failedWithoutOres;
    // stops when there are none in the loaded chunks, whatever exploreForBlocks says
    private boolean onlyKnown;
    // what it leaves alone although it would do
    private volatile Predicate<BlockPos> off = pos -> false;
    private volatile int emptyScans;
    private boolean exploreAtAnyCost;
    private boolean leavesLevel; // with legitMine, as there's no way on around it
    private boolean wasLegit;
    private int desiredQuantity;
    private ResourceKey<Level> dimension; // the one we were told to mine in
    private int tickCount;
    private volatile boolean rescanning;
    private volatile LongScan longScan = new LongScan();

    public MineProcess(Baritone baritone) {
        super(baritone);
        this.death = new Death(baritone);
    }

    @Override
    public boolean isActive() {
        return filter != null;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        if (ctx.world().dimension() != dimension) { // died, or went through a portal
            logDirect("I was mining in another dimension, so I stopped. Say mine again to go on here");
            baritone.getInputOverrideHandler().clearAllKeys();
            cancel();
            return null;
        }
        // from a bed it would go on without its tools. whoever gives a swarm its work decides about that
        if (death.isBehindUs() && !onlyKnown) {
            logDirect("I died, so I stopped mining. Say mine again to go on once you have your things back");
            baritone.getInputOverrideHandler().clearAllKeys();
            cancel();
            return null;
        }
        if (desiredQuantity > 0) {
            int curr = carries();
            if (curr >= desiredQuantity) {
                logDirect("Have " + curr + " valid items");
                cancel();
                return null;
            }
        }
        boolean nothingToGoTo = knownOreLocations.stream().noneMatch(this::isWithinReach); // what we have no tool for stays on the list
        if (calcFailed) {
            if (!nothingToGoTo && Baritone.settings().blacklistClosestOnFailure.value) {
                logDirect("Unable to find any path to " + filter + ", blacklisting presumably unreachable closest instance...");
                if (Baritone.settings().notificationOnMineFail.value) {
                    logNotification("Unable to find any path to " + filter + ", blacklisting presumably unreachable closest instance...", true);
                }
                knownOreLocations.stream().filter(this::isWithinReach).min(Comparator.comparingDouble(ctx.playerFeet()::distSqr)).ifPresent(blacklist::add);
                knownOreLocations.removeIf(blacklist::contains);
            } else if (nothingToGoTo && !failedWithoutOres) {
                failedWithoutOres = true; // that search can still have been for the last ore, which is gone by now. look once more
                exploreAtAnyCost = true; // or it was exploring, and a tunnel is too expensive for that. so ask for more this time
                branchPointRunaway = null;
            } else if (nothingToGoTo && wasLegit && !leavesLevel) {
                leavesLevel = true; // between bedrock, lava and water the only way on can be up
                branchPointRunaway = null;
            } else {
                logDirect("Unable to find any path to " + filter + ", canceling mine");
                if (Baritone.settings().notificationOnMineFail.value) {
                    logNotification("Unable to find any path to " + filter + ", canceling mine", true);
                }
                cancel();
                return null;
            }
        }

        if (Baritone.settings().legitMine.value != wasLegit) {
            changedLegitMine();
        }
        checkDropsWeStandOn();
        checkTools();
        failedWithoutOres &= knownOreLocations.stream().noneMatch(this::isWithinReach);
        updateLoucaSystem();
        int mineGoalUpdateInterval = Baritone.settings().mineGoalUpdateInterval.value;
        List<BlockPos> curr = new ArrayList<>(knownOreLocations);
        // rescan does nothing in legit mode, so don't copy the chunk provider and spin up a thread for it to do nothing
        LongScan longScan = this.longScan;
        if (!isToolOnItsWay() && (mineGoalUpdateInterval != 0 && tickCount++ % mineGoalUpdateInterval == 0 || longScan.isDue()) && !Baritone.settings().legitMine.value && !rescanning) { // big brain
            CalculationContext context = new CalculationContext(baritone, true);
            rescanning = true; // it can take longer than the interval, so don't start another one on top of it
            Baritone.getExecutor().execute(() -> {
                try {
                    rescan(curr, context);
                } finally {
                    longScan.lookedAround();
                    rescanning = false;
                }
            });
        }
        if (Baritone.settings().legitMine.value) {
            if (!addNearby()) {
                cancel();
                return null;
            }
        }
        Optional<BlockPos> shaft = curr.stream()
                .filter(pos -> pos.getX() == ctx.playerFeet().getX() && pos.getZ() == ctx.playerFeet().getZ())
                .filter(pos -> pos.getY() >= ctx.playerFeet().getY())
                .filter(this::isWithinReach)
                .filter(pos -> !(BlockStateInterface.get(ctx, pos).getBlock() instanceof AirBlock)) // after breaking a block, it takes mineGoalUpdateInterval ticks for it to actually update this list =(
                .min(Comparator.comparingDouble(ctx.playerFeet().above()::distSqr));
        baritone.getInputOverrideHandler().clearAllKeys();
        if (shaft.isPresent() && ctx.player().onGround()) {
            BlockPos pos = shaft.get();
            BlockState state = baritone.bsi.get0(pos);
            if (!MovementHelper.avoidBreaking(baritone.bsi, pos.getX(), pos.getY(), pos.getZ(), state)) {
                Optional<Rotation> rot = RotationUtils.reachable(ctx, pos);
                if (rot.isPresent() && isSafeToCancel) {
                    baritone.getLookBehavior().updateTarget(rot.get(), true);
                    MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(pos));
                    if (ctx.isLookingAt(pos) || ctx.playerRotations().isReallyCloseTo(rot.get())) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                    }
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
            }
        }
        PathingCommand command = updateGoal();
        if (command == null) {
            // none in range
            // maybe say something in chat? (ahem impact)
            cancel();
            return null;
        }
        return command;
    }


    /**
     * How much of what it digs for is in the inventory. Still knows that when it has stopped
     */
    int carries() {
        BlockOptionalMetaLookup filter = this.filter == null ? lastFilter : this.filter;
        return filter == null ? 0 : ctx.player().getInventory().getNonEquipmentItems().stream()
                .filter(filter::has)
                .mapToInt(ItemStack::getCount).sum();
    }

    // synchronized as a rescan can still run, see there
    private synchronized void changedLegitMine() {
        wasLegit = Baritone.settings().legitMine.value;
        branchPointRunaway = null; // it keeps to its level only with this on
        if (wasLegit && !knownOreLocations.isEmpty()) {
            // those were found through the walls, and so was the way that we're on
            knownOreLocations = new ArrayList<>();
            baritone.getPathingControlManager().startOver(this);
        }
    }

    private void checkDropsWeStandOn() {
        BlockOptionalMetaLookup filter = this.filter;
        if (!Baritone.settings().mineScanDroppedItems.value || filter == null) {
            return;
        }
        for (Entity entity : ctx.entities()) {
            if (entity instanceof ItemEntity) {
                ItemStack stack = ((ItemEntity) entity).getItem();
                if (filter.has(stack) && drops.standsOnFull(entity.getId(), DroppedItems.whereItLies(ctx.world(), entity.position()), ctx.playerFeet(), ctx.player().getInventory(), stack)) {
                    logDirect("No room in the inventory for " + stack.getHoverName().getString() + ", waiting here until there is");
                }
            }
        }
    }

    private void updateLoucaSystem() {
        Map<BlockPos, Long> copy = new HashMap<>(anticipatedDrops);
        ctx.getSelectedBlock().ifPresent(pos -> {
            if (knownOreLocations.contains(pos)) {
                copy.put(pos, System.currentTimeMillis() + Baritone.settings().mineDropLoiterDurationMSThanksLouca.value);
            }
        });
        // elaborate dance to avoid concurrentmodificationexcepption since rescan thread reads this
        // don't want to slow everything down with a gross lock do we now
        for (BlockPos pos : anticipatedDrops.keySet()) {
            if (copy.get(pos) < System.currentTimeMillis()) {
                copy.remove(pos);
            }
        }
        anticipatedDrops = copy;
    }

    /**
     * #pause and #resume. Whoever says so knows of a death in between, as with a build
     */
    public void resume() {
        death.forget();
    }

    @Override
    public void onLostControl() {
        mine(0, (BlockOptionalMetaLookup) null);
    }

    @Override
    public String displayName0() {
        return "Mine " + filter;
    }

    // synchronized as a rescan can find nothing and end this in the middle of it, and then there's no filter
    private synchronized PathingCommand updateGoal() {
        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return null;
        }

        boolean legit = Baritone.settings().legitMine.value;
        LongScan longScan = this.longScan;
        boolean onlyLookedNearby = longScan.isDue(); // before asking what it has found
        // an item can fall or drift away on water. where it was when we last looked for ores there's nothing now, and until
        // we look again we'd turn round for something else
        List<BlockPos> dropped = droppedItemsScan();
        List<BlockPos> locs = new ArrayList<>(knownOreLocations);
        locs.addAll(dropped);
        if (!locs.isEmpty()) {
            CalculationContext context = new CalculationContext(baritone);
            knownOreLocations = pruneKnown(context, locs, filter, dropped);
            // it still knows of the others, a tool can come back
            List<BlockPos> locs2 = knownOreLocations.stream().filter(this::isWithinReach).collect(Collectors.toList());
            // when that was the last of them there is nothing to path to. a search with no goals fails, and that cancels the mine
            if (!locs2.isEmpty()) {
                checkTool(context, locs2.get(0));
                // can't reassign locs, gotta make a new var locs2, because we use it in a lambda right here, and variables you use in a lambda must be effectively final
                LongOpenHashSet wanted = new LongOpenHashSet(locs2.size()); // each of them asks about its neighbours
                locs2.forEach(loc -> wanted.add(loc.asLong()));
                Goal goal = GoalOres.of(locs2.stream().map(loc -> coalesce(loc, wanted, context)).toArray(Goal[]::new));
                return new PathingCommand(goal, legit ? PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH : PathingCommandType.REVALIDATE_GOAL_AND_PATH);
            }
        }
        if (ticksWithoutTool > 0) {
            // what it got before that has been picked up by now
            if (ticksWithoutTool < TICKS_WITHOUT_TOOL) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            sayNoTool("I stopped mining. Put one there and say mine again to go on");
            return null;
        }
        if (isToolOnItsWay()) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        // we don't know any ore locations at the moment
        if (!legit && onlyKnown) {
            // what is in this chunk may have come only now, and what was dug up may still be falling
            return emptyScans < 3 ? new PathingCommand(null, PathingCommandType.REQUEST_PAUSE) : null;
        }
        if (!legit && onlyLookedNearby) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (!legit && !Baritone.settings().exploreForBlocks.value) {
            if (longScan.isPutOff()) {
                longScan.hurry(); // that would be the end of it, so it can't wait
            }
            // digging the last one can have laid others open, and there can be some behind those that it has no tool for. the
            // next scan finds them, or ends it
            boolean scansAgain = longScan.isDue() || Baritone.settings().mineGoalUpdateInterval.value != 0;
            return scansAgain ? new PathingCommand(null, PathingCommandType.REQUEST_PAUSE) : null;
        }
        // only when we should explore for blocks or are in legit mode we do this
        int y = exploringLevel(Baritone.settings().legitMineYLevel.value, ctx.world().dimensionType().minY());
        if (branchPoint == null) {
            /*if (!baritone.getPathingBehavior().isPathing() && playerFeet().y == y) {
                // cool, path is over and we are at desired y
                branchPoint = playerFeet();
                branchPointRunaway = null;
            } else {
                return new GoalYLevel(y);
            }*/
            branchPoint = ctx.playerFeet();
            offLevel = Integer.MAX_VALUE;
        }
        offLevel = Math.min(offLevel, Math.abs(ctx.playerFeet().y - y));
        // TODO shaft mode, mine 1x1 shafts to either side
        // TODO also, see if the GoalRunAway with maintain Y at 11 works even from the surface
        if (branchPointRunaway == null) {
            // this goal is never reached. the search takes the best way that it has found, but only one where every block
            // costs less than ten times (AbstractNodeCostSearch.COEFFICIENTS) what it gets us closer. that's 21 at first,
            // and a tunnel through deepslate costs 39 a block with an iron pickaxe and 99 with a wooden one
            double weight = exploreAtAnyCost ? 5 : 1;
            int level = y;
            boolean staysOnLevel = legit && !leavesLevel;
            branchPointRunaway = new GoalRunAway(1, y, branchPoint) {
                @Override
                public boolean isInGoal(int x, int y, int z) {
                    return false;
                }

                @Override
                public double heuristic(int x, int y, int z) {
                    return super.heuristic(x, y, z) * weight + (staysOnLevel ? leavingLevel(Math.abs(y - level), offLevel) : 0);
                }

                @Override
                public double heuristic() {
                    return Double.NEGATIVE_INFINITY;
                }
            };
        }
        return new PathingCommand(branchPointRunaway, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * The usual level is the one for diamonds in the overworld. The nether and the end stop far above that, so going for
     * it there means digging along between the bedrock. 15 above the bottom is where the nether has its ancient debris
     */
    static int exploringLevel(int wanted, int bottom) {
        return wanted < bottom ? bottom + 15 : wanted;
    }

    /**
     * A tunnel costs a lot, and a cave nothing. So with enough time to search, on a fast computer, the way up from the
     * bottom of the nether to its open caves looked better than any tunnel, and there's nothing to find up there. Only for
     * legitMine: who sees through walls finds as much on the way through a cave
     *
     * @param off     How far from the level a place is
     * @param closest How far from it we've been at the closest
     * @return What it takes to make up for going there: nothing for a few blocks around lava or bedrock
     */
    static double leavingLevel(int off, int closest) {
        return Math.max(0, off - closest - 5) * 40D;
    }

    /**
     * Whether this is one of the blocks that we're after
     */
    public boolean isMining(Block block) {
        BlockOptionalMetaLookup filter = this.filter; // paths are calculated on other threads
        return filter != null && filter.has(block);
    }

    /**
     * Every block can be broken with any tool, or with none. It takes longer, and there's just nothing left of it then. So
     * what we have no tool for is left alone, until there is one
     */
    private void checkTools() {
        BlockOptionalMetaLookup filter = this.filter;
        // whoever gives a swarm its work sees what it carries, and what comes of it
        if (filter == null || onlyKnown || Baritone.settings().assumeExternalAutoTool.value || ctx.playerController().getGameType().isCreative()) {
            outOfReach = Collections.emptySet();
            ticksWithoutTool = 0;
            ticksFetching = 0;
            return;
        }
        ToolSet tools = new ToolSet(ctx.player());
        Set<Block> without = new LinkedHashSet<>();
        boolean any = false;
        for (BlockOptionalMeta bom : filter.blocks()) {
            Block block = bom.getBlock();
            if (!allowsBreaking(block)) {
                continue; // it isn't after that one, with a tool or without, and may well be after nothing else
            }
            if (block.defaultBlockState().requiresCorrectToolForDrops()
                    && !hasToolFor(tools, block)) {
                without.add(block);
            } else {
                any = true;
            }
        }
        outOfReach = without;
        withoutTool.retainAll(without);
        boolean comes = !without.isEmpty() && baritone.getInventoryBehavior().fetch(stack -> isToolForOneOf(without, stack),
                stack -> filter.blocks().stream().map(BlockOptionalMeta::getBlock).anyMatch(block -> isToolForOneOf(Collections.singleton(block), stack)));
        ticksFetching = comes ? ticksFetching + 1 : 0;
        if (any) {
            ticksWithoutTool = 0;
            if (!isToolOnItsWay() && withoutTool.addAll(without)) {
                sayNoTool("I'm leaving that alone");
            }
        } else {
            ticksWithoutTool++;
            if (comes) {
                ticksWithoutTool = Math.min(ticksWithoutTool, TICKS_WITHOUT_TOOL - 1); // it can take a while, like until a chest is closed
            }
        }
    }

    private static boolean isToolForOneOf(Set<Block> blocks, ItemStack stack) {
        return !ToolSet.isSaved(stack) && blocks.stream().anyMatch(block -> stack.isCorrectToolForDrops(block.defaultBlockState()));
    }

    // it can take long, like until a chest is closed. the other kinds don't wait for that
    private boolean isToolOnItsWay() {
        return ticksFetching > 0 && ticksFetching < TICKS_WITHOUT_TOOL;
    }

    private boolean hasToolFor(ToolSet tools, Block block) {
        BlockState state = block.defaultBlockState();
        if (Baritone.settings().autoTool.value) {
            return ctx.player().getInventory().getItem(tools.getBestSlot(block, Baritone.settings().preferSilkTouch.value, true)).isCorrectToolForDrops(state);
        }
        // whoever plays, or another mod, takes it into the hand. right now there may be something to place in there
        return ctx.player().getInventory().getNonEquipmentItems().stream().limit(9).anyMatch(stack -> !ToolSet.isSaved(stack) && stack.isCorrectToolForDrops(state));
    }

    private void sayNoTool(String so) {
        String what = outOfReach.stream().map(block -> block.getName().getString()).distinct().collect(Collectors.joining(", "));
        logDirect("No usable tool on the hotbar gets anything out of " + what + ", so " + so);
        if (Baritone.settings().notificationOnMineFail.value && ticksWithoutTool > 0) {
            logNotification("No usable tool on the hotbar gets anything out of " + what + ", so " + so, true);
        }
    }

    private boolean isWithinReach(BlockPos pos) {
        return outOfReach.isEmpty() || !outOfReach.contains(baritone.bsi.get0(pos).getBlock());
    }

    private static BlockOptionalMetaLookup withinReach(BlockOptionalMetaLookup filter, Set<Block> without) {
        return without.isEmpty() ? filter : new BlockOptionalMetaLookup(filter.blocks().stream()
                .filter(bom -> !without.contains(bom.getBlock()))
                .toArray(BlockOptionalMeta[]::new));
    }

    // whoever has a bot in a swarm wants to know at least
    private void checkTool(CalculationContext context, BlockPos nearest) {
        BlockState state = context.bsi.get0(nearest);
        if (!onlyKnown || !state.requiresCorrectToolForDrops() || !isMining(state.getBlock()) || Baritone.settings().assumeExternalAutoTool.value || ctx.playerController().getGameType().isCreative()) {
            return;
        }
        int slot = context.toolSet.getBestSlot(state.getBlock(), Baritone.settings().preferSilkTouch.value, true);
        if (ctx.player().getInventory().getItem(slot).isCorrectToolForDrops(state)) {
            withoutTool.remove(state.getBlock());
        } else if (withoutTool.add(state.getBlock())) {
            logDirect("No usable tool on the hotbar gets anything out of " + state.getBlock().getName().getString() + ", so it will only be destroyed");
        }
    }

    private void rescan(List<BlockPos> already, CalculationContext context) {
        LongScan longScan = this.longScan; // before the filter, as mine() sets it last
        BlockOptionalMetaLookup lookedFor = this.filter;
        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return;
        }
        if (Baritone.settings().legitMine.value) {
            return;
        }
        Set<Block> without = outOfReach; // the pickaxe can break while this looks, and the next tick says so
        filter = withinReach(filter, without);
        if (filter.blocks().isEmpty()) {
            return; // the next tick says so
        }
        List<BlockPos> dropped = droppedItemsScan();
        List<BlockPos> locs = searchWorld(context, filter, Baritone.settings().mineMaxOreLocationsCount.value, already, blacklist, dropped, longScan);
        leaveOut(locs, dropped);
        // only those that the next tick will go to, or it waits for ever for one that there's no way to
        locs.addAll(prune(context, new ArrayList<>(dropped), filter, Integer.MAX_VALUE, blacklist, dropped));
        locs.removeIf(pos -> without.contains(context.bsi.get0(pos).getBlock())); // an item can lie in snow that there's no shovel for
        synchronized (this) {
            if (this.filter != lookedFor) {
                return; // we're mining something else now (or nothing), this answer is for the old one
            }
            if (Baritone.settings().legitMine.value) {
                return; // turned on in the meantime
            }
            emptyScans = locs.isEmpty() ? emptyScans + 1 : 0;
            boolean onlyLookedNearby = !context.safeForThreadedUse && longScan.isDue() || longScan.isPutOff();
            if (!locs.isEmpty() || Baritone.settings().exploreForBlocks.value || onlyLookedNearby) {
                knownOreLocations = locs;
                return;
            }
            cancel();
        }
        logDirect("No locations for " + filter + " known, cancelling");
        if (Baritone.settings().notificationOnMineFail.value) {
            logNotification("No locations for " + filter + " known, cancelling", true);
        }
    }

    private boolean internalMiningGoal(BlockPos pos, CalculationContext context, LongOpenHashSet locs) {
        // Here, BlockStateInterface is used because the position may be in a cached chunk (the targeted block is one that is kept track of)
        if (locs.contains(pos.asLong())) {
            return true;
        }
        BlockState state = context.bsi.get0(pos);
        if (Baritone.settings().internalMiningAirException.value && state.getBlock() instanceof AirBlock) {
            return true;
        }
        return filter.has(state) && !outOfReach.contains(state.getBlock()) && plausibleToBreak(context, pos);
    }

    private Goal coalesce(BlockPos loc, LongOpenHashSet locs, CalculationContext context) {
        boolean assumeVerticalShaftMine = !(baritone.bsi.get0(loc.above()).getBlock() instanceof FallingBlock);
        if (!Baritone.settings().forceInternalMining.value) {
            if (assumeVerticalShaftMine) {
                // we can get directly below the block
                return new GoalThreeBlocks(loc);
            } else {
                // we need to get feet or head into the block
                return new GoalTwoBlocks(loc);
            }
        }
        boolean upwardGoal = internalMiningGoal(loc.above(), context, locs);
        boolean downwardGoal = internalMiningGoal(loc.below(), context, locs);
        boolean doubleDownwardGoal = internalMiningGoal(loc.below(2), context, locs);
        if (upwardGoal == downwardGoal) { // symmetric
            if (doubleDownwardGoal && assumeVerticalShaftMine) {
                // we have a checkerboard like pattern
                // this one, and the one two below it
                // therefore it's fine to path to immediately below this one, since your feet will be in the doubleDownwardGoal
                // but only if assumeVerticalShaftMine
                return new GoalThreeBlocks(loc);
            } else {
                // this block has nothing interesting two below, but is symmetric vertically so we can get either feet or head into it
                return new GoalTwoBlocks(loc);
            }
        }
        if (upwardGoal) {
            // downwardGoal known to be false
            // ignore the gap then potential doubleDownward, because we want to path feet into this one and head into upwardGoal
            return new GoalBlock(loc);
        }
        // upwardGoal known to be false, downwardGoal known to be true
        if (doubleDownwardGoal && assumeVerticalShaftMine) {
            // this block and two below it are goals
            // path into the center of the one below, because that includes directly below this one
            return new GoalTwoBlocks(loc.below());
        }
        // upwardGoal false, downwardGoal true, doubleDownwardGoal false
        // just this block and the one immediately below, no others
        return new GoalBlock(loc.below());
    }

    static class GoalThreeBlocks extends GoalTwoBlocks {

        public GoalThreeBlocks(BlockPos pos) {
            super(pos);
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return x == this.x && (y == this.y || y == this.y - 1 || y == this.y - 2) && z == this.z;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            int xDiff = x - this.x;
            int yDiff = y - this.y;
            int zDiff = z - this.z;
            return GoalBlock.calculate(xDiff, yDiff < -1 ? yDiff + 2 : yDiff == -1 ? 0 : yDiff, zDiff);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 393857768;
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalThreeBlocks{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }
    }

    // a search asks its goal for the heuristic of every node it makes, and the goal of a mine is a GoalComposite of
    // up to mineMaxOreLocationsCount of the goals above. asking them one by one was a quarter of a short search.
    // this is still a GoalComposite of the same goals and answers what one answers, but it has their blocks in arrays,
    // and only works out the heuristic of the goals that are near enough to matter
    static final class GoalOres extends GoalComposite {

        // coordinates within these can be subtracted from each other without overflowing. the world is a lot smaller
        private static final int FAR_XZ = 1 << 29;
        private static final int FAR_Y = 1 << 20;

        // what coalesce makes is always some blocks on top of each other. this is the top one, and how many there are
        private final int[] xs;
        private final int[] ys;
        private final int[] zs;
        private final int[] tall;

        private GoalOres(Goal[] goals, int[] xs, int[] ys, int[] zs, int[] tall) {
            super(goals);
            this.xs = xs;
            this.ys = ys;
            this.zs = zs;
            this.tall = tall;
        }

        static GoalComposite of(Goal... goals) {
            int[] xs = new int[goals.length];
            int[] ys = new int[goals.length];
            int[] zs = new int[goals.length];
            int[] tall = new int[goals.length];
            for (int i = 0; i < goals.length; i++) {
                Class<?> type = goals[i].getClass();
                if (type == GoalBlock.class) {
                    tall[i] = 1;
                } else if (type == GoalTwoBlocks.class) {
                    tall[i] = 2;
                } else if (type == GoalThreeBlocks.class) {
                    tall[i] = 3;
                } else {
                    // some other goal, or a subclass that could answer anything. those get asked the normal way
                    return new GoalComposite(goals);
                }
                BlockPos pos = ((IGoalRenderPos) goals[i]).getGoalPos();
                if (isFar(pos.getX(), pos.getY(), pos.getZ())) {
                    return new GoalComposite(goals);
                }
                xs[i] = pos.getX();
                ys[i] = pos.getY();
                zs[i] = pos.getZ();
            }
            return new GoalOres(goals, xs, ys, zs, tall);
        }

        private static boolean isFar(int x, int y, int z) {
            return x < -FAR_XZ || x >= FAR_XZ || z < -FAR_XZ || z >= FAR_XZ || y < -FAR_Y || y >= FAR_Y;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            for (int i = 0; i < xs.length; i++) {
                if (x == xs[i] && z == zs[i]) {
                    // the top block, or one of the tall - 1 under it
                    int below = ys[i] - y;
                    if (below >= 0 && below < tall[i]) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // read once, for the goals and for how far away one can be alike. read again for each goal, a change in the
            // middle of this could leave out a goal that is nearer at the new cost than the ones looked at
            Double setting = Baritone.settings().costHeuristic.value;
            if (setting == null) {
                // nobody's setting, but the plain composite had an answer for it: Double.MAX_VALUE with no goals,
                // which never read it, and the first goal's NullPointerException otherwise. so it gives that again
                return super.heuristic(x, y, z);
            }
            double costHeuristic = setting;
            // skipping goals needs a cost that isn't negative (not even -0.0), infinite or NaN, and differences that
            // don't overflow (a y difference of -2^31 makes a goal's heuristic negative, and then the nearest one can't
            // be told by how far away it is). nobody has anything else, but if they do they get the answer they got before
            if (!(Double.compare(costHeuristic, 0) >= 0 && costHeuristic <= Double.MAX_VALUE) || isFar(x, y, z)) {
                return super.heuristic(x, y, z);
            }
            return nearest(x, y, z, costHeuristic);
        }

        /**
         * The heuristic of the nearest goal, which is what {@link GoalComposite#heuristic} says
         *
         * @param costHeuristic Not negative, infinite or NaN
         * @return The same as GoalComposite gives with costHeuristic in the settings, for a position that isn't far
         */
        double nearest(int x, int y, int z, double costHeuristic) {
            double min = Double.MAX_VALUE;
            // a goal further away than this along x or along z can't come to less than min
            int reach = Integer.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) {
                int xDiff = x - xs[i];
                int zDiff = z - zs[i];
                if (Math.max(Math.abs(xDiff), Math.abs(zDiff)) > reach) {
                    continue;
                }
                int yDiff = y - ys[i];
                if (yDiff < 0) {
                    // under the top block: we're level with one of the blocks under it, or it's the lowest one we climb to
                    yDiff = Math.min(yDiff + tall[i] - 1, 0);
                }
                double heuristic = GoalBlock.calculate(xDiff, yDiff, zDiff, costHeuristic);
                if (heuristic < min) {
                    min = heuristic;
                    reach = reach(min, costHeuristic);
                }
            }
            return min;
        }

        // GoalBlock.calculate adds the way up or down to what GoalXZ.calculate says, and that is at least costHeuristic
        // for every block of the longer of the two ways, along x or along z (the diagonal blocks cost sqrt(2) of that).
        // so a goal that is more blocks away than min / costHeuristic, rounded down, can't come to less than min.
        // too many for an int and a cost of zero both come out as "any distance", and 0 / 0 as none, which is right
        // because min is zero then and nothing is less
        static int reach(double min, double costHeuristic) {
            return (int) (min / costHeuristic);
        }
    }

    public List<BlockPos> droppedItemsScan() {
        if (!Baritone.settings().mineScanDroppedItems.value) {
            return Collections.emptyList();
        }
        List<BlockPos> ret = new ArrayList<>();
        for (Entity entity : ctx.entities()) {
            if (entity instanceof ItemEntity) {
                ItemEntity ei = (ItemEntity) entity;
                if (filter.has(ei.getItem()) && !drops.givenUp(entity.getId())) {
                    ret.add(DroppedItems.whereItLies(ctx.world(), entity.position()));
                }
            }
        }
        ret.addAll(anticipatedDrops.keySet());
        return ret;
    }

    public static List<BlockPos> searchWorld(CalculationContext ctx, BlockOptionalMetaLookup filter, int max, List<BlockPos> alreadyKnown, List<BlockPos> blacklist, List<BlockPos> dropped) {
        return searchWorld(ctx, filter, max, alreadyKnown, blacklist, dropped, null);
    }

    // without a LongScan it looks at everything there is, whatever that takes
    static List<BlockPos> searchWorld(CalculationContext ctx, BlockOptionalMetaLookup filter, int max, List<BlockPos> alreadyKnown, List<BlockPos> blacklist, List<BlockPos> dropped, LongScan longScan) {
        List<BlockPos> locs = new ArrayList<>();
        List<Block> untracked = new ArrayList<>();
        for (BlockOptionalMeta bom : filter.blocks()) {
            Block block = bom.getBlock();
            if (CachedChunk.BLOCKS_TO_KEEP_TRACK_OF.contains(block)) {
                BetterBlockPos pf = ctx.baritone.getPlayerContext().playerFeet();

                // maxRegionDistanceSq 2 means adjacent directly or adjacent diagonally; nothing further than that
                locs.addAll(ctx.worldData.getCachedWorld().getLocationsOf(
                        BlockUtils.blockToString(block),
                        Baritone.settings().maxCachedWorldScanCount.value,
                        pf.x,
                        pf.z,
                        2
                ));
            } else {
                untracked.add(block);
            }
        }

        locs = prune(ctx, locs, filter, max, blacklist, dropped);

        if (!untracked.isEmpty() || (Baritone.settings().extendCacheOnThreshold.value && locs.size() < max)) {
            List<BlockPos> hits = BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(
                    ctx.getBaritone().getPlayerContext(),
                    filter,
                    max,
                    10,
                    32
            ); // maxSearchRadius is NOT sq
            // the scan ends at max hits. when most of those may not be mined there can be others further away that may.
            // the blacklist doesn't count here: once there's no way to any of the nearest, it's time to look elsewhere,
            // and not to go through all the others down there, one failed search after another
            boolean hides = max > 0 && hits.size() >= max && prune(ctx, hits, filter, max, Collections.emptyList(), Collections.emptyList()).size() < max / 2.0;
            if (!hides && longScan != null) {
                longScan.notNeeded();
            }
            if (hides && (longScan == null || longScan.mayStart(!ctx.safeForThreadedUse))) {
                hits = scanForPlausible(ctx, filter, max);
                if (longScan != null) {
                    longScan.ended();
                }
            }
            locs.addAll(hits);
        }

        locs.addAll(alreadyKnown);

        return prune(ctx, locs, filter, max, blacklist, dropped);
    }

    /**
     * Chunk by chunk, until there are max that may be mined, or until too many were looked at. That is a chunk or two of
     * plain stone, and more ores than there are in render distance, unless the server makes them up
     */
    private static List<BlockPos> scanForPlausible(CalculationContext ctx, BlockOptionalMetaLookup filter, int max) {
        List<BlockPos> found = new ArrayList<>();
        BetterBlockPos feet = ctx.getBaritone().getPlayerContext().playerFeet();
        int left = MAX_LOOKED_AT;
        for (ChunkPos chunk : FasterWorldScanner.getChunkRange(feet.x >> 4, feet.z >> 4, 32)) {
            List<BlockPos> hits = BaritoneAPI.getProvider().getWorldScanner().scanChunk(ctx.getBaritone().getPlayerContext(), filter, chunk, left, 10);
            left -= hits.size();
            found.addAll(prune(ctx, hits, filter, max, Collections.emptyList(), Collections.emptyList()));
            if (found.size() >= max || left <= 0) {
                break;
            }
        }
        return found;
    }

    private boolean addNearby() {
        List<BlockPos> dropped = droppedItemsScan();
        knownOreLocations.addAll(dropped);
        BlockPos playerFeet = ctx.playerFeet();
        BlockStateInterface bsi = new BlockStateInterface(ctx);


        BlockOptionalMetaLookup filter = filterFilter();
        if (filter == null) {
            return false;
        }

        int searchDist = 10;
        double fakedBlockReachDistance = 20; // at least 10 * sqrt(3) with some extra space to account for positioning within the block
        // ores we already know about were getting raytraced again every tick (up to 7 rays each) just to be added a
        // second time and deduplicated by prune. longs because BetterBlockPos and BlockPos don't agree on hashCode
        LongOpenHashSet alreadyKnown = new LongOpenHashSet();
        for (BlockPos known : knownOreLocations) {
            alreadyKnown.add(known.asLong());
        }
        for (int x = playerFeet.getX() - searchDist; x <= playerFeet.getX() + searchDist; x++) {
            for (int y = playerFeet.getY() - searchDist; y <= playerFeet.getY() + searchDist; y++) {
                for (int z = playerFeet.getZ() - searchDist; z <= playerFeet.getZ() + searchDist; z++) {
                    // crucial to only add blocks we can see because otherwise this
                    // is an x-ray and it'll get caught
                    if (filter.has(bsi.get0(x, y, z)) && !alreadyKnown.contains(BlockPos.asLong(x, y, z))) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if ((Baritone.settings().legitMineIncludeDiagonals.value && knownOreLocations.stream().anyMatch(ore -> ore.distSqr(pos) <= 2 /* sq means this is pytha dist <= sqrt(2) */)) || RotationUtils.reachable(ctx, pos, fakedBlockReachDistance).isPresent()) {
                            knownOreLocations.add(pos);
                        }
                    }
                }
            }
        }
        knownOreLocations = pruneKnown(new CalculationContext(baritone), knownOreLocations, filter, dropped);
        leaveOut(knownOreLocations, dropped);
        return true;
    }

    /**
     * As many as there may be of those that it has a tool for, and then of the others, which must not take their place
     */
    private List<BlockPos> pruneKnown(CalculationContext context, List<BlockPos> locs, BlockOptionalMetaLookup filter, List<BlockPos> dropped) {
        int max = Baritone.settings().mineMaxOreLocationsCount.value;
        List<BlockPos> all = prune(context, locs, filter, Integer.MAX_VALUE, blacklist, dropped);
        List<BlockPos> known = all.stream().filter(this::isWithinReach).limit(max).collect(Collectors.toList());
        all.stream().filter(pos -> !isWithinReach(pos)).limit(max).forEach(known::add);
        return known;
    }

    private static List<BlockPos> prune(CalculationContext ctx, List<BlockPos> locs2, BlockOptionalMetaLookup filter, int max, List<BlockPos> blacklist, List<BlockPos> dropped) {
        dropped.removeIf(drop -> {
            for (BlockPos pos : locs2) {
                if (pos.distSqr(drop) <= 9 && filter.has(ctx.get(pos.getX(), pos.getY(), pos.getZ())) && MineProcess.plausibleToBreak(ctx, pos)) { // TODO maybe drop also has to be supported? no lava below?
                    return true;
                }
            }
            return false;
        });
        List<BlockPos> locs = locs2
                .stream()
                .distinct()

                // remove any that are within loaded chunks that aren't actually what we want
                .filter(pos -> !ctx.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ()) || filter.has(ctx.get(pos.getX(), pos.getY(), pos.getZ())) || dropped.contains(pos))

                .filter(pos -> pos.getY() >= Baritone.settings().minYLevelWhileMining.value + ctx.world.dimensionType().minY())

                .filter(pos -> pos.getY() <= Baritone.settings().maxYLevelWhileMining.value)

                .filter(pos -> {
                    if (Baritone.settings().allowOnlyExposedOres.value) {
                        return isNextToAir(ctx, pos);
                    } else {
                        return true;
                    }
                })

                // remove any that are implausible to mine (encased in bedrock, or touching lava)
                .filter(pos -> MineProcess.plausibleToBreak(ctx, pos))

                .filter(pos -> !blacklist.contains(pos))

                .sorted(Comparator.comparingDouble(ctx.getBaritone().getPlayerContext().player().blockPosition()::distSqr))
                .collect(Collectors.toList());

        if (locs.size() > max) {
            return locs.subList(0, max);
        }
        return locs;
    }

    public static boolean isNextToAir(CalculationContext ctx, BlockPos pos) {
        int radius = Baritone.settings().allowOnlyExposedOresDistance.value;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= radius
                            && MovementHelper.isTransparent(ctx.getBlock(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }


    public static boolean plausibleToBreak(CalculationContext ctx, BlockPos pos) {
        if (ctx instanceof GetToBlockProcess.GetToBlockCalculationContext) {
            return true; // #goto only wants to stand next to it
        }
        BlockState state = ctx.bsi.get0(pos);
        if (MovementHelper.getMiningDurationTicks(ctx, pos.getX(), pos.getY(), pos.getZ(), state, true) >= COST_INF) {
            return false;
        }
        if (MovementHelper.avoidBreaking(ctx.bsi, pos.getX(), pos.getY(), pos.getZ(), state)) {
            return false;
        }

        // bedrock above and below makes it implausible, otherwise we're good
        return !(ctx.bsi.get0(pos.above()).getBlock() == Blocks.BEDROCK && ctx.bsi.get0(pos.below()).getBlock() == Blocks.BEDROCK);
    }

    @Override
    public void mineByName(int quantity, String... blocks) {
        mine(quantity, Stream.of(blocks).map(BlockOptionalMeta::new).toArray(BlockOptionalMeta[]::new));
    }

    @Override
    public synchronized void mine(int quantity, BlockOptionalMetaLookup filter) {
        if (filter != null && !filter.toString().equals(String.valueOf(this.filter))) {
            baritone.getPathingControlManager().startOver(this);
        }
        this.filter = filter;
        if (this.filterFilter() == null) {
            this.filter = null;
        }
        this.lastFilter = filter == null ? this.lastFilter : filter;
        this.desiredQuantity = quantity;
        this.knownOreLocations = new ArrayList<>();
        this.blacklist = new ArrayList<>();
        this.branchPoint = null;
        this.branchPointRunaway = null;
        this.failedWithoutOres = false;
        this.onlyKnown = false;
        this.off = pos -> false;
        this.emptyScans = 0;
        this.exploreAtAnyCost = false;
        this.leavesLevel = false;
        this.anticipatedDrops = new HashMap<>();
        this.drops.clear();
        this.withoutTool.clear();
        this.outOfReach = Collections.emptySet();
        this.ticksWithoutTool = 0;
        this.ticksFetching = 0;
        this.death.forget();
        this.longScan = new LongScan();
        if (filter != null) {
            baritone.getPathingControlManager().orderGiven(this);
            this.dimension = ctx.world().dimension();
            this.wasLegit = Baritone.settings().legitMine.value;
            rescan(new ArrayList<>(), new CalculationContext(baritone));
        }
    }

    /**
     * The same, but it never goes looking for some where none is loaded
     */
    synchronized void mineKnown(int quantity, BlockOptionalMetaLookup filter, Predicate<BlockPos> off) {
        mine(quantity, filter);
        this.onlyKnown = true;
        this.off = off;
        leaveOut(this.knownOreLocations, new ArrayList<>());
    }

    void leaveOut(List<BlockPos> locs, List<BlockPos> dropped) {
        Predicate<BlockPos> off = this.off;
        locs.removeIf(pos -> off.test(pos) && !dropped.contains(pos));
    }

    private static boolean allowsBreaking(Block block) {
        return Baritone.settings().allowBreak.value || Baritone.settings().allowBreakAnyway.value.contains(block);
    }

    private BlockOptionalMetaLookup filterFilter() {
        if (this.filter == null) {
            return null;
        }
        if (!CalculationContext.gameLetsUsBreak(ctx)) {
            logDirect("Unable to mine in " + ctx.playerController().getGameType().getName() + " mode");
            return null;
        }
        if (!Baritone.settings().allowBreak.value) {
            BlockOptionalMetaLookup f = new BlockOptionalMetaLookup(this.filter.blocks()
                    .stream()
                    .filter(e -> allowsBreaking(e.getBlock()))
                    .toArray(BlockOptionalMeta[]::new));
            if (f.blocks().isEmpty()) {
                logDirect("Unable to mine when allowBreak is false and target block is not in allowBreakAnyway!");
                return null;
            }
            return f;
        }
        return filter;
    }
}
