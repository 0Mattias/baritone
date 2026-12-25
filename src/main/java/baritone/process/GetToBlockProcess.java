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
import baritone.api.pathing.goals.*;
import baritone.api.process.IGetToBlockProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MovementHelper;
import baritone.utils.BaritoneProcessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.stream.Collectors;

public final class GetToBlockProcess extends BaritoneProcessHelper implements IGetToBlockProcess {

    private BlockOptionalMeta gettingTo;
    private List<BlockPos> knownLocations;
    private List<BlockPos> blacklist; // locations we failed to calc to
    private BlockPos start;

    private int tickCount = 0;
    private int arrivalTickCount = 0;
    private ResourceKey<Level> dimension; // where the known locations are
    private boolean exploreAtAnyCost; // as in MineProcess
    private volatile boolean rescanning; // on another thread
    private volatile LongScan longScan = new LongScan(); // as in MineProcess
    private final Death death;

    public GetToBlockProcess(Baritone baritone) {
        super(baritone);
        death = new Death(baritone);
    }

    @Override
    public void getToBlock(BlockOptionalMeta block) {
        baritone.getPathingControlManager().orderGiven(this);
        if (!String.valueOf(gettingTo).equals(String.valueOf(block))) {
            baritone.getPathingControlManager().startOver(this);
        }
        onLostControl();
        longScan = new LongScan();
        gettingTo = block;
        death.forget();
        start = ctx.playerFeet();
        blacklist = new ArrayList<>();
        arrivalTickCount = 0;
        dimension = ctx.world().dimension();
        exploreAtAnyCost = false;
        rescan(new ArrayList<>(), new GetToBlockCalculationContext(false));
    }

    @Override
    public boolean isActive() {
        return gettingTo != null;
    }

    @Override
    public synchronized PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        if (death.tookUsToAnotherDimension()) {
            logDirect("I died on the way and woke up in another dimension, so I stopped. Say goto again to look for " + gettingTo.getBlock().getName().getString() + " here");
            onLostControl();
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (knownLocations == null) {
            rescan(new ArrayList<>(), new GetToBlockCalculationContext(false));
        }
        // before the check for none, or exploring never finds what it is looking for
        int mineGoalUpdateInterval = Baritone.settings().mineGoalUpdateInterval.value;
        LongScan longScan = this.longScan;
        boolean onlyLookedNearby = longScan.isDue(); // before asking what it has found
        if (mineGoalUpdateInterval != 0 && tickCount++ % mineGoalUpdateInterval == 0 || onlyLookedNearby && !rescanning) { // big brain
            CalculationContext context = new GetToBlockCalculationContext(true);
            forgetOtherDimension(context.world.dimension());
            if (!rescanning) { // it can take longer than the interval, so don't start another one on top of it
                List<BlockPos> current = new ArrayList<>(knownLocations);
                rescanning = true;
                Baritone.getExecutor().execute(() -> {
                    try {
                        rescan(current, context);
                    } finally {
                        longScan.lookedAround();
                        rescanning = false;
                    }
                });
            }
        }
        if (mineGoalUpdateInterval == 0) {
            forgetOtherDimension(ctx.world().dimension());
        }
        if (knownLocations.isEmpty() && onlyLookedNearby) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (knownLocations.isEmpty()) {
            if (Baritone.settings().exploreForBlocks.value && (!calcFailed || !exploreAtAnyCost)) {
                exploreAtAnyCost |= calcFailed; // a tunnel was too expensive for it. so ask for more, see MineProcess.updateGoal
                double weight = exploreAtAnyCost ? 5 : 1;
                return new PathingCommand(new GoalRunAway(1, start) {
                    @Override
                    public boolean isInGoal(int x, int y, int z) {
                        return false;
                    }

                    @Override
                    public double heuristic(int x, int y, int z) {
                        return super.heuristic(x, y, z) * weight;
                    }

                    @Override
                    public double heuristic() {
                        return Double.NEGATIVE_INFINITY;
                    }
                }, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH);
            }
            logDirect("No known locations of " + gettingTo + ", canceling GetToBlock");
            if (isSafeToCancel) {
                onLostControl();
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        Goal goal = new GoalComposite(knownLocations.stream().map(this::createGoal).toArray(Goal[]::new));
        if (calcFailed) {
            if (Baritone.settings().blacklistClosestOnFailure.value) {
                logDirect("Unable to find any path to " + gettingTo + ", blacklisting presumably unreachable closest instances...");
                blacklistClosest();
                return onTick(false, isSafeToCancel); // gamer moment
            } else {
                logDirect("Unable to find any path to " + gettingTo + ", canceling GetToBlock");
                if (isSafeToCancel) {
                    onLostControl();
                }
                return new PathingCommand(goal, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
        }
        if (goal.isInGoal(ctx.playerFeet()) && goal.isInGoal(baritone.getPathingBehavior().pathStart()) && isSafeToCancel) {
            // we're there
            if (rightClickOnArrival(gettingTo.getBlock())) {
                if (rightClick()) {
                    onLostControl();
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
            } else {
                onLostControl();
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
        }
        return new PathingCommand(goal, PathingCommandType.REVALIDATE_GOAL_AND_PATH);
    }

    /**
     * After a portal or a death the places are at the same numbers in another world. Until their chunks load here we'd take
     * them for ones that are there
     */
    private void forgetOtherDimension(ResourceKey<Level> now) {
        if (now == dimension) {
            return;
        }
        start = ctx.playerFeet();
        dimension = now;
        knownLocations = new ArrayList<>();
        blacklist.clear();
    }

    // blacklist the closest block and its adjacent blocks
    public synchronized boolean blacklistClosest() {
        List<BlockPos> newBlacklist = new ArrayList<>();
        knownLocations.stream().min(Comparator.comparingDouble(ctx.playerFeet()::distSqr)).ifPresent(closest -> {
            newBlacklist.add(closest);
            knownLocations.remove(closest);
        });
        outer:
        while (true) {
            for (BlockPos known : knownLocations) {
                for (BlockPos blacklist : newBlacklist) {
                    if (areAdjacent(known, blacklist)) { // directly adjacent
                        newBlacklist.add(known);
                        knownLocations.remove(known);
                        continue outer;
                    }
                }
            }
            // i can't do break; (codacy gets mad), and i can't do if(true){break}; (codacy gets mad)
            // so i will do this
            switch (newBlacklist.size()) {
                default:
                    break outer;
            }
        }
        logDebug("Blacklisting unreachable locations " + newBlacklist.stream().map(BetterBlockPos::from).collect(Collectors.toList()));
        blacklist.addAll(newBlacklist);
        return !newBlacklist.isEmpty();
    }

    // this is to signal to MineProcess that we don't care about the allowBreak setting
    // it is NOT to be used to actually calculate a path
    public class GetToBlockCalculationContext extends CalculationContext {

        public GetToBlockCalculationContext(boolean forUseOnAnotherThread) {
            super(GetToBlockProcess.super.baritone, forUseOnAnotherThread);
        }

        @Override
        public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
            return 1;
        }
    }

    // safer than direct double comparison from distanceSq
    private boolean areAdjacent(BlockPos posA, BlockPos posB) {
        int diffX = Math.abs(posA.getX() - posB.getX());
        int diffY = Math.abs(posA.getY() - posB.getY());
        int diffZ = Math.abs(posA.getZ() - posB.getZ());
        return (diffX + diffY + diffZ) == 1;
    }

    @Override
    public synchronized void onLostControl() {
        gettingTo = null;
        knownLocations = null;
        start = null;
        blacklist = null;
        baritone.getInputOverrideHandler().clearAllKeys();
    }

    @Override
    public String displayName0() {
        if (knownLocations.isEmpty()) {
            return "Exploring randomly to find " + gettingTo + ", no known locations";
        }
        return "Get To " + gettingTo + ", " + knownLocations.size() + " known locations";
    }

    private void rescan(List<BlockPos> known, CalculationContext context) {
        BlockOptionalMeta target;
        List<BlockPos> blacklistSnapshot;
        LongScan longScan;
        synchronized (this) {
            target = gettingTo;
            if (target == null) {
                return; // cancelled before the executor got to us
            }
            blacklistSnapshot = new ArrayList<>(blacklist);
            longScan = this.longScan;
        }
        // the scan is the slow part, and it used to run while holding the lock that onTick also takes
        // so every mineGoalUpdateInterval ticks the client thread sat and waited for a whole world scan to finish
        List<BlockPos> positions = MineProcess.searchWorld(context, new BlockOptionalMetaLookup(target), 64, known, blacklistSnapshot, Collections.emptyList(), longScan);
        synchronized (this) {
            if (gettingTo != target || context.world.dimension() != dimension) {
                return; // we're getting to something else now (or nothing), or somewhere else, this answer is for the old one
            }
            positions.removeIf(blacklist::contains);
            knownLocations = positions;
        }
    }

    private Goal createGoal(BlockPos pos) {
        if (walkIntoInsteadOfAdjacent(gettingTo.getBlock())) {
            return new GoalTwoBlocks(pos);
        }
        if (blockOnTopMustBeRemoved(gettingTo.getBlock()) && MovementHelper.isBlockNormalCube(baritone.bsi.get0(pos.above()))) { // TODO this should be the check for chest openability
            return new GoalBlock(pos.above());
        }
        return new GoalGetToBlock(pos);
    }

    private boolean rightClick() {
        for (BlockPos pos : knownLocations) {
            Optional<Rotation> reachable = RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance());
            if (reachable.isPresent()) {
                baritone.getLookBehavior().updateTarget(reachable.get(), true);
                if (knownLocations.contains(ctx.getSelectedBlock().orElse(null))) {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true); // TODO find some way to right click even if we're in an ESC menu
                    System.out.println(ctx.player().containerMenu);
                    if (!(ctx.player().containerMenu instanceof InventoryMenu)) {
                        return true;
                    }
                }
                if (arrivalTickCount++ > 20) {
                    logDirect("Right click timed out");
                    return true;
                }
                return false; // trying to right click, will do it next tick or so
            }
        }
        logDirect("Arrived but failed to right click open");
        return true;
    }

    private boolean walkIntoInsteadOfAdjacent(Block block) {
        if (!Baritone.settings().enterPortal.value) {
            return false;
        }
        return block == Blocks.NETHER_PORTAL;
    }

    static boolean rightClickOnArrival(Block block) {
        if (!Baritone.settings().rightClickContainerOnArrival.value) {
            return false;
        }
        return block == Blocks.CRAFTING_TABLE || block == Blocks.FURNACE || block == Blocks.BLAST_FURNACE || block == Blocks.SMOKER || block == Blocks.ENDER_CHEST || block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block instanceof CopperChestBlock || block == Blocks.BARREL || block instanceof ShulkerBoxBlock;
    }

    private boolean blockOnTopMustBeRemoved(Block block) {
        if (!rightClickOnArrival(block)) { // only if we plan to actually open it on arrival
            return false;
        }
        // only these chests; you can open a crafting table or furnace even with a block on top
        return block == Blocks.ENDER_CHEST || block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block instanceof CopperChestBlock;
    }
}
