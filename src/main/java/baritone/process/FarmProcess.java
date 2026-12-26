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
import baritone.api.cache.IWorldScanner;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.process.IFarmProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.selection.ISelection;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.RayTraceUtils;
import baritone.api.utils.Rotation;
import baritone.api.utils.RotationUtils;
import baritone.api.utils.input.Input;
import baritone.cache.FasterWorldScanner;
import baritone.pathing.movement.MovementHelper;
import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.Refused;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public final class FarmProcess extends BaritoneProcessHelper implements IFarmProcess {

    private boolean active;

    private List<BlockPos> locations;
    private CompletableFuture<List<BlockPos>> scan; // the one that is still running, if any
    private int tickCount;

    // how long we have been trying to plant on something, since it last had a crop. the scan reads it too
    private final Map<BlockPos, Integer> plantingTicks = new ConcurrentHashMap<>();

    private final Set<BlockPos> cocoaAround = ConcurrentHashMap.newKeySet(); // boxes of 4 blocks with a pod in them since we've been here

    private final DroppedItems drops = new DroppedItems();
    // where they lay when the first search since the last failed one can have started, by entity id. null before that
    private Map<Integer, BlockPos> lookedFor;

    private final InTheWay inTheWay;

    private int range;
    private BlockPos center;

    private SwarmBox part; // what one of several bots farms. see farmPart
    private Item seeds; // the only ones it plants there, or null for any
    private boolean pushedAside; // the part was dropped, and not by whoever wanted it
    private boolean noWayForPart;
    private final Map<Integer, Integer> pickupTicks = new HashMap<>(); // how long it has stood at an item that it doesn't get

    private static final int NEAR_PART = 8;
    // an item can be picked up after half a second. another bot may have been faster, or the server doesn't let it
    private static final int MAX_PICKUP_TICKS = 40;

    private static final List<Item> FARMLAND_PLANTABLE = Arrays.asList(
            Items.BEETROOT_SEEDS,
            Items.MELON_SEEDS,
            Items.WHEAT_SEEDS,
            Items.PUMPKIN_SEEDS,
            Items.POTATO,
            Items.CARROT
    );

    // the tag jungle_logs, but the scan wants to have the blocks
    private static final List<Block> COCOA_LOGS = Arrays.asList(
            Blocks.JUNGLE_LOG,
            Blocks.JUNGLE_WOOD,
            Blocks.STRIPPED_JUNGLE_LOG,
            Blocks.STRIPPED_JUNGLE_WOOD
    );

    private static final List<Item> PICKUP_DROPPED = Arrays.asList(
            Items.BEETROOT_SEEDS,
            Items.BEETROOT,
            Items.MELON_SEEDS,
            Items.MELON_SLICE,
            Blocks.MELON.asItem(),
            Items.WHEAT_SEEDS,
            Items.WHEAT,
            Items.PUMPKIN_SEEDS,
            Blocks.PUMPKIN.asItem(),
            Items.POTATO,
            Items.CARROT,
            Items.NETHER_WART,
            Items.COCOA_BEANS,
            Blocks.SUGAR_CANE.asItem(),
            Blocks.BAMBOO.asItem(),
            Blocks.CACTUS.asItem(),
            Blocks.CACTUS_FLOWER.asItem()
    );

    public FarmProcess(Baritone baritone) {
        super(baritone);
        inTheWay = new InTheWay(baritone);
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    public void farm(int range, BlockPos pos) {
        baritone.getPathingControlManager().orderGiven(this);
        if (pos == null) {
            center = baritone.getPlayerContext().playerFeet();
        } else {
            center = pos;
        }
        this.range = range;
        pushedAside = part != null;
        part = null;
        seeds = null;
        noWayForPart = false;
        pickupTicks.clear();
        active = true;
        locations = null;
        scan = null; // that one was for the previous range
        plantingTicks.clear();
        cocoaAround.clear();
        drops.clear();
        inTheWay.forget();
        lookedFor = null;
    }

    /**
     * One bot's plot of a field, for {@link SwarmProcess}. It never leaves for another one, uses no bone meal, waits for
     * nothing to grow, and says nothing in chat: the planner hears of all of it. It goes on until {@link #dropPart}.
     *
     * @param seeds the only thing to plant, or {@code null} for whatever there is
     */
    void farmPart(SwarmBox area, Item seeds) {
        farm(0, new BlockPos((area.minX + area.maxX) / 2, area.maxY, (area.minZ + area.maxZ) / 2));
        this.part = area;
        this.seeds = seeds;
        this.pushedAside = false;
        List<BlockPos> all = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(area.minX, area.minY, area.minZ, area.maxX, area.maxY, area.maxZ)) {
            all.add(pos.immutable());
        }
        this.locations = all; // so few that nothing has to look for them
    }

    /**
     * Forgets the part, if it has one
     */
    void dropPart() {
        if (part != null) {
            onLostControl();
        }
        pushedAside = false;
    }

    boolean isFarmingPart() {
        return part != null;
    }

    /**
     * Whether something else took over since the last {@link #farmPart}, like a command of the player
     */
    boolean wasPushedAside() {
        return pushedAside;
    }

    /**
     * Whether a search has found no way since the last call
     */
    boolean pollNoWayForPart() {
        boolean noWay = noWayForPart;
        noWayForPart = false;
        return noWay;
    }

    /**
     * What there is on a field
     */
    static final class Crops {
        int ripe;
        int growing;
        int bare;
        int plantable; // of those, where planting hasn't turned out to be of no use
        Block most; // of what grows there
    }

    /**
     * @return {@code null} if some of it isn't loaded
     */
    Crops look(SwarmBox area) {
        Level world = ctx.world();
        Crops crops = new Crops();
        int bareSand = 0;
        int plantableSand = 0;
        Map<Block, Integer> kinds = new HashMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(area.minX, area.minY, area.minZ, area.maxX, area.maxY, area.maxZ)) {
            if (!world.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                return null;
            }
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() == Blocks.FARMLAND || state.getBlock() == Blocks.SOUL_SAND) {
                if (pos.getY() < area.maxY && world.getBlockState(pos.above()).getBlock() instanceof AirBlock) {
                    boolean sand = state.getBlock() == Blocks.SOUL_SAND;
                    crops.bare += sand ? 0 : 1;
                    bareSand += sand ? 1 : 0;
                    if (canPlantOn(pos)) {
                        crops.plantable += sand ? 0 : 1;
                        plantableSand += sand ? 1 : 0;
                    }
                }
                continue;
            }
            boolean grows = state.getBlock() instanceof StemBlock || state.getBlock() instanceof AttachedStemBlock;
            for (Harvest harvest : Harvest.values()) {
                grows |= harvest.block == state.getBlock();
            }
            if (!grows) {
                continue;
            }
            kinds.merge(state.getBlock(), 1, Integer::sum);
            if (readyForHarvest(world, pos, state)) {
                crops.ripe++;
            } else {
                crops.growing++;
            }
        }
        crops.most = kinds.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        if (crops.most == Blocks.NETHER_WART || seeds == Items.NETHER_WART) { // else it's only sand
            crops.bare += bareSand;
            crops.plantable += plantableSand;
        }
        return crops;
    }

    boolean canPlantPart() {
        return baritone.getInventoryBehavior().throwaway(false, this::isPlantable) || baritone.getInventoryBehavior().throwaway(false, this::isNetherWart);
    }

    /**
     * What came off the crops of the part and lies there or is still falling
     *
     * @param room whether to count what there is room for, or what there is none for
     */
    int itemsAtPart(boolean room) {
        int items = 0;
        for (Entity entity : ctx.entities()) {
            if (entity instanceof ItemEntity && isWanted((ItemEntity) entity) && hasRoomFor(((ItemEntity) entity).getItem()) == room) {
                items++;
            }
        }
        return items;
    }

    /**
     * There's no way to those that lie there now
     */
    void giveUpItems() {
        for (Entity entity : ctx.entities()) {
            if (entity instanceof ItemEntity) {
                pickupTicks.put(entity.getId(), MAX_PICKUP_TICKS);
            }
        }
    }

    /**
     * For when there is no way to anything that we want. What fell over the edge of the field is no reason to leave the
     * field. One after the other, as the search may only not have got to the others
     *
     * @return Whether there's still something to try
     */
    private boolean giveUpClosestDrop() {
        ItemEntity closest = null;
        boolean justFell = false; // a search takes up to two seconds to fail, so it wasn't about these. the next one is
        for (Entity entity : ctx.entities()) {
            if (!(entity instanceof ItemEntity) || !entity.onGround() || !isWanted((ItemEntity) entity) || drops.givenUp(entity.getId())) {
                continue;
            }
            if (lookedFor == null || !DroppedItems.whereItLies(ctx.world(), entity.position()).equals(lookedFor.get(entity.getId()))) {
                justFell = true;
            } else if (closest == null || ctx.playerFeet().distSqr(entity.blockPosition()) < ctx.playerFeet().distSqr(closest.blockPosition())) {
                closest = (ItemEntity) entity;
            }
        }
        lookedFor = null;
        if (closest == null) {
            return justFell;
        }
        logDirect("No way to " + closest.getItem().getHoverName().getString() + ", leaving it there");
        drops.giveUp(closest.getId());
        return true;
    }

    private boolean hasRoomFor(ItemStack stack) {
        return ctx.player().getInventory().getFreeSlot() != -1 || ctx.player().getInventory().getSlotWithRemainingSpace(stack) != -1;
    }

    private boolean isWanted(ItemEntity item) {
        if (!PICKUP_DROPPED.contains(item.getItem().getItem())) {
            return false;
        }
        BlockPos pos = item.blockPosition();
        if (part != null) {
            // + 1 because what falls off a crop at the edge can land outside. further than that it's on somebody else's
            return part.withRim(1, 1).has(pos.getX(), Math.max(pos.getY(), part.minY), pos.getZ()) && pos.getY() >= part.minY - 1
                    && pickupTicks.getOrDefault(item.getId(), 0) < MAX_PICKUP_TICKS;
        }
        // + 3 because what falls off a crop at the edge can land that far outside
        return range == 0 || pos.distSqr(center) <= (range + 3) * (range + 3);
    }

    private enum Harvest {
        WHEAT((CropBlock) Blocks.WHEAT),
        CARROTS((CropBlock) Blocks.CARROTS),
        POTATOES((CropBlock) Blocks.POTATOES),
        BEETROOT((CropBlock) Blocks.BEETROOTS),
        PUMPKIN(Blocks.PUMPKIN, state -> true),
        MELON(Blocks.MELON, state -> true),
        NETHERWART(Blocks.NETHER_WART, state -> state.getValue(NetherWartBlock.AGE) >= 3),
        COCOA(Blocks.COCOA, state -> state.getValue(CocoaBlock.AGE) >= 2),
        SUGARCANE(Blocks.SUGAR_CANE, null) {
            @Override
            public boolean readyToHarvest(Level world, BlockPos pos, BlockState state) {
                if (Baritone.settings().replantCrops.value) {
                    return world.getBlockState(pos.below()).getBlock() instanceof SugarCaneBlock;
                }
                return true;
            }
        },
        BAMBOO(Blocks.BAMBOO, null) {
            @Override
            public boolean readyToHarvest(Level world, BlockPos pos, BlockState state) {
                if (Baritone.settings().replantCrops.value) {
                    return world.getBlockState(pos.below()).getBlock() instanceof BambooStalkBlock;
                }
                return true;
            }
        },
        CACTUS(Blocks.CACTUS, null) {
            @Override
            public boolean readyToHarvest(Level world, BlockPos pos, BlockState state) {
                if (Baritone.settings().replantCrops.value) {
                    return world.getBlockState(pos.below()).getBlock() instanceof CactusBlock;
                }
                return true;
            }
        },
        CACTUS_FLOWER(Blocks.CACTUS_FLOWER, null) {
            @Override
            public boolean readyToHarvest(Level world, BlockPos pos, BlockState state) {
                // a cactus doesn't grow any more with one of those on top. elsewhere it's only there to look nice
                return world.getBlockState(pos.below()).getBlock() instanceof CactusBlock;
            }
        };
        public final Block block;
        public final Predicate<BlockState> readyToHarvest;

        Harvest(CropBlock blockCrops) {
            this(blockCrops, blockCrops::isMaxAge);
            // max age is 7 for wheat, carrots, and potatoes, but 3 for beetroot
        }

        Harvest(Block block, Predicate<BlockState> readyToHarvest) {
            this.block = block;
            this.readyToHarvest = readyToHarvest;
        }

        public boolean readyToHarvest(Level world, BlockPos pos, BlockState state) {
            return readyToHarvest.test(state);
        }
    }

    private boolean readyForHarvest(Level world, BlockPos pos, BlockState state) {
        for (Harvest harvest : Harvest.values()) {
            if (harvest.block == state.getBlock()) {
                return harvest.readyToHarvest(world, pos, state);
            }
        }
        return false;
    }

    private boolean isPlantable(ItemStack stack) {
        return FARMLAND_PLANTABLE.contains(stack.getItem()) && (seeds == null || seeds == stack.getItem());
    }

    private boolean isBoneMeal(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().equals(Items.BONE_MEAL) && part == null;
    }

    private boolean isNetherWart(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().equals(Items.NETHER_WART) && (seeds == null || seeds == Items.NETHER_WART);
    }

    private boolean isCocoa(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem().equals(Items.COCOA_BEANS) && part == null;
    }

    private boolean inRange(BlockPos pos) {
        return part != null ? part.has(pos.getX(), pos.getY(), pos.getZ()) : range == 0 || pos.distSqr(center) <= range * range;
    }

    /**
     * The selection that farming is restricted to, or null when it isn't
     */
    private ISelection farmedSelection() {
        return Baritone.settings().farmUsingSelection.value ? baritone.getSelectionManager().getLastSelection() : null;
    }

    private static boolean isSelected(ISelection selection, ChunkPos chunk) {
        return selection == null || selection.max().x >= chunk.getMinBlockX() && selection.min().x <= chunk.getMaxBlockX()
                && selection.max().z >= chunk.getMinBlockZ() && selection.min().z <= chunk.getMaxBlockZ();
    }

    private static boolean isSelected(ISelection selection, BlockPos pos) {
        return selection == null || selection.aabb().contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * Wheat can't be planted in the dark, and nothing can in somebody else's claim, so give up after about five clicks
     */
    private boolean canPlantOn(BlockPos pos) {
        return plantingTicks.getOrDefault(pos, 0) < Math.max(20, 5 * Baritone.settings().rightClickSpeed.value);
    }

    /**
     * Most logs of a cocoa farm have a pod on every side. There's nothing to do on those until one gets harvested
     */
    private static boolean hasRoomForCocoa(Level world, BlockPos log) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            if (world.getBlockState(log.relative(direction)).getBlock() instanceof AirBlock) {
                return true;
            }
        }
        return false;
    }

    /**
     * All of them but the plain log are building blocks, and somebody's house isn't a cocoa farm. That one has pods, or had
     * some until we came. Or it's what is meant by a range
     */
    private boolean mayPlantCocoaOn(BlockPos log, Block kind) {
        if (kind == Blocks.JUNGLE_LOG || range != 0) {
            return true;
        }
        for (BlockPos box : BlockPos.betweenClosed((log.getX() >> 2) - 1, (log.getY() >> 2) - 1, (log.getZ() >> 2) - 1, (log.getX() >> 2) + 1, (log.getY() >> 2) + 1, (log.getZ() >> 2) + 1)) {
            if (cocoaAround.contains(box)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds up to farmMaxScanSize blocks to farm. What can be harvested or planted right now goes first, because most of a
     * field is unripe crops and the farmland under them, and one chunk of those is enough to use up the limit
     */
    private List<BlockPos> scan(Level world, List<Block> blocks, BetterBlockPos feet, ISelection selection, boolean hasPlantable, boolean hasNetherWart, boolean hasCocoa, boolean hasBoneMeal) {
        IWorldScanner scanner = BaritoneAPI.getProvider().getWorldScanner();
        BlockOptionalMetaLookup filter = new BlockOptionalMetaLookup(blocks);
        int max = Baritone.settings().farmMaxScanSize.value < 0 ? Integer.MAX_VALUE : Baritone.settings().farmMaxScanSize.value;
        List<BlockPos> workable = new ArrayList<>();
        // something to do for the cocoa beans or the bone meal that we have
        List<BlockPos> useful = new ArrayList<>();
        // where there can be something to do before the next scan, once the crop on it is harvested or we have seeds
        List<BlockPos> soon = new ArrayList<>();
        List<BlockPos> rest = new ArrayList<>();
        List<BlockPos> doubtful = new ArrayList<>();
        boolean foundImmatureCrop = false;
        for (ChunkPos chunk : FasterWorldScanner.getChunkRange(feet.x >> 4, feet.z >> 4, 10)) {
            BlockPos closest = new BlockPos(Mth.clamp(center.getX(), chunk.getMinBlockX(), chunk.getMaxBlockX()), center.getY(), Mth.clamp(center.getZ(), chunk.getMinBlockZ(), chunk.getMaxBlockZ()));
            if (!inRange(closest) || !isSelected(selection, chunk)) {
                continue; // then nothing in this chunk is
            }
            for (BlockPos pos : scanner.scanChunk(ctx, filter, chunk, Integer.MAX_VALUE, 10)) {
                if (!inRange(pos) || !isSelected(selection, pos)) {
                    continue; // or what isn't farmed could use up the limit
                }
                BlockState state = world.getBlockState(pos);
                if (state.getBlock() == Blocks.CACTUS_FLOWER && !readyForHarvest(world, pos, state)) {
                    continue; // in a garden. no crop, however long farmWaitForGrowth waits for it
                }
                if (state.getBlock() == Blocks.COCOA) {
                    cocoaAround.add(new BlockPos(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2));
                } else if (COCOA_LOGS.contains(state.getBlock()) && !mayPlantCocoaOn(pos, state.getBlock())) {
                    doubtful.add(pos); // the pods can come later
                    continue;
                }
                if (state.getBlock() == Blocks.FARMLAND || state.getBlock() == Blocks.SOUL_SAND) {
                    BlockState above = world.getBlockState(pos.above());
                    if (above.getBlock() instanceof AirBlock) {
                        if (!canPlantOn(pos)) {
                            continue;
                        }
                        boolean canPlant = state.getBlock() == Blocks.FARMLAND ? hasPlantable : hasNetherWart;
                        (canPlant ? workable : soon).add(pos);
                    } else if (readyForHarvest(world, pos.above(), above)) {
                        soon.add(pos);
                    } else if (rest.size() < max) {
                        rest.add(pos);
                    }
                } else if (readyForHarvest(world, pos, state)) {
                    workable.add(pos);
                } else if (!foundImmatureCrop && !COCOA_LOGS.contains(state.getBlock()) && filter.has(state)) {
                    // farmWaitForGrowth has to know that there is one, however much else there is
                    foundImmatureCrop = true;
                    useful.add(0, pos);
                } else if (useful.size() < max && (COCOA_LOGS.contains(state.getBlock()) ? hasCocoa && hasRoomForCocoa(world, pos) : hasBoneMeal && state.getBlock() instanceof BonemealableBlock)) {
                    useful.add(pos);
                } else if (rest.size() < max) {
                    rest.add(pos);
                }
            }
            if (workable.size() >= max) {
                break;
            }
            // don't look for what can't get into the list anymore. a jungle can have hundreds of thousands of logs
            if (rest.size() >= max && blocks.removeIf(block -> COCOA_LOGS.contains(block) ? !hasCocoa || useful.size() >= max : soon.size() >= max && (block == Blocks.FARMLAND ? !hasPlantable : block == Blocks.SOUL_SAND && !hasNetherWart))) {
                filter = new BlockOptionalMetaLookup(blocks);
            }
        }
        for (BlockPos pos : doubtful) {
            if (mayPlantCocoaOn(pos, world.getBlockState(pos).getBlock())) {
                (hasCocoa && hasRoomForCocoa(world, pos) ? useful : rest).add(pos);
            }
        }
        workable.addAll(useful);
        workable.addAll(soon);
        workable.addAll(rest);
        return workable.size() > max ? new ArrayList<>(workable.subList(0, max)) : workable;
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        if (calcFailed && part == null && giveUpClosestDrop()) {
            calcFailed = false; // it may only be about that one, and the crops don't wait for it
        }
        boolean waits = part == null && inTheWay.waits(calcFailed); // what's in reach can be done meanwhile
        if (scan != null && scan.isDone()) {
            List<BlockPos> found = scan.join();
            if (found != null) {
                locations = found;
            }
            scan = null;
        }
        // a scan can take longer than the interval, so don't start another one on top of it
        if (part == null && (locations == null || (Baritone.settings().mineGoalUpdateInterval.value != 0 && tickCount++ % Baritone.settings().mineGoalUpdateInterval.value == 0)) && scan == null) {
            ArrayList<Block> blocks = new ArrayList<>();
            for (Harvest harvest : Harvest.values()) {
                blocks.add(harvest.block);
            }
            if (Baritone.settings().replantCrops.value) {
                blocks.add(Blocks.FARMLAND);
                blocks.addAll(COCOA_LOGS);
                if (Baritone.settings().replantNetherWart.value) {
                    blocks.add(Blocks.SOUL_SAND);
                }
            }

            Level world = ctx.world();
            BetterBlockPos feet = ctx.playerFeet();
            boolean hasPlantable = baritone.getInventoryBehavior().throwaway(false, this::isPlantable);
            boolean hasNetherWart = baritone.getInventoryBehavior().throwaway(false, this::isNetherWart);
            boolean hasCocoa = baritone.getInventoryBehavior().throwaway(false, this::isCocoa);
            boolean hasBoneMeal = baritone.getInventoryBehavior().throwaway(false, this::isBoneMeal);
            ISelection selection = farmedSelection();
            scan = CompletableFuture.supplyAsync(() -> scan(world, blocks, feet, selection, hasPlantable, hasNetherWart, hasCocoa, hasBoneMeal), Baritone.getExecutor()).exceptionally(e -> {
                e.printStackTrace();
                return null; // keep what the previous scan found
            });
        }
        if (locations == null) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        ISelection selected = farmedSelection();
        if (selected != null) {
            locations.removeIf(pos -> !isSelected(selected, pos));
        }
        List<BlockPos> toBreak = new ArrayList<>();
        List<BlockPos> openFarmland = new ArrayList<>();
        List<BlockPos> bonemealable = new ArrayList<>();
        List<BlockPos> openSoulsand = new ArrayList<>();
        List<BlockPos> openLog = new ArrayList<>();
        boolean hasImmatureCrop = false;
        Refused.Known refused = baritone.getInputOverrideHandler().getRefused().known();
        for (BlockPos pos : locations) {
            //check if the target block is out of range.
            if (!inRange(pos)) {
                continue;
            }

            BlockState state = ctx.world().getBlockState(pos);
            boolean airAbove = ctx.world().getBlockState(pos.above()).getBlock() instanceof AirBlock;
            if (state.getBlock() == Blocks.FARMLAND) {
                if (airAbove && canPlantOn(pos)) {
                    openFarmland.add(pos);
                }
                continue;
            }
            if (state.getBlock() == Blocks.SOUL_SAND) {
                if (airAbove && canPlantOn(pos) && (part == null || seeds == Items.NETHER_WART || Baritone.settings().replantNetherWart.value)) {
                    openSoulsand.add(pos);
                }
                continue;
            }
            if (COCOA_LOGS.contains(state.getBlock())) {
                if (hasRoomForCocoa(ctx.world(), pos)) {
                    openLog.add(pos);
                }
                continue;
            }
            if (readyForHarvest(ctx.world(), pos, state)) {
                if (refused == null || !refused.contains(pos.getX(), pos.getY(), pos.getZ())) {
                    toBreak.add(pos);
                }
                plantingTicks.remove(pos.below()); // it did grow there
                continue;
            }
            for (Harvest harvest : Harvest.values()) {
                if (harvest.block == state.getBlock()) {
                    hasImmatureCrop = true;
                    break;
                }
            }
            if (state.getBlock() instanceof BonemealableBlock) {
                BonemealableBlock ig = (BonemealableBlock) state.getBlock();
                if (ig.isValidBonemealTarget(ctx.world(), pos, state) && ig.isBonemealSuccess(ctx.world(), ctx.world().getRandom(), pos, state)) {
                    bonemealable.add(pos);
                }
            }
        }

        baritone.getInputOverrideHandler().clearAllKeys();
        BetterBlockPos playerPos = ctx.playerFeet();
        double blockReachDistance = ctx.playerController().getBlockReachDistance();
        for (BlockPos pos : toBreak) {
            if (playerPos.distSqr(pos) > blockReachDistance * blockReachDistance) {
                continue;
            }
            Optional<Rotation> rot = RotationUtils.reachable(ctx, pos);
            if (rot.isPresent() && isSafeToCancel) {
                baritone.getLookBehavior().updateTarget(rot.get(), true);
                MovementHelper.switchToBestToolFor(ctx, ctx.world().getBlockState(pos));
                if (ctx.isLookingAt(pos)) {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                }
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
        }
        ArrayList<BlockPos> both = new ArrayList<>(openFarmland);
        both.addAll(openSoulsand);
        for (BlockPos pos : both) {
            if (playerPos.distSqr(pos) > blockReachDistance * blockReachDistance) {
                continue;
            }
            Predicate<ItemStack> plant = openSoulsand.contains(pos) ? this::isNetherWart : this::isPlantable;
            Optional<Rotation> rot = RotationUtils.reachableOffset(ctx, pos, new Vec3(pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5), blockReachDistance, false);
            if (rot.isPresent() && isSafeToCancel && baritone.getInventoryBehavior().throwaway(true, plant)) {
                HitResult result = RayTraceUtils.rayTraceTowards(ctx.player(), rot.get(), blockReachDistance);
                if (result instanceof BlockHitResult && ((BlockHitResult) result).getDirection() == Direction.UP) {
                    baritone.getLookBehavior().updateTarget(rot.get(), true);
                    if (ctx.isLookingAt(pos)) {
                        baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                        // it can take a while to get to the hotbar
                        if (plant.test(ctx.player().getMainHandItem()) || plant.test(ctx.player().getOffhandItem())) {
                            plantingTicks.merge(pos, 1, Integer::sum);
                        }
                    }
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
            }
        }
        for (BlockPos pos : openLog) {
            if (playerPos.distSqr(pos) > blockReachDistance * blockReachDistance) {
                continue;
            }
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                if (!(ctx.world().getBlockState(pos.relative(dir)).getBlock() instanceof AirBlock)) {
                    continue;
                }
                Vec3 faceCenter = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(dir.getUnitVec3i()).scale(0.5));
                Optional<Rotation> rot = RotationUtils.reachableOffset(ctx, pos, faceCenter, blockReachDistance, false);
                if (rot.isPresent() && isSafeToCancel && baritone.getInventoryBehavior().throwaway(true, this::isCocoa)) {
                    HitResult result = RayTraceUtils.rayTraceTowards(ctx.player(), rot.get(), blockReachDistance);
                    if (result instanceof BlockHitResult && ((BlockHitResult) result).getDirection() == dir) {
                        baritone.getLookBehavior().updateTarget(rot.get(), true);
                        if (ctx.isLookingAt(pos)) {
                            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                        }
                        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                    }
                }
            }
        }
        for (BlockPos pos : bonemealable) {
            if (playerPos.distSqr(pos) > blockReachDistance * blockReachDistance) {
                continue;
            }
            Optional<Rotation> rot = RotationUtils.reachable(ctx, pos);
            if (rot.isPresent() && isSafeToCancel && baritone.getInventoryBehavior().throwaway(true, this::isBoneMeal)) {
                baritone.getLookBehavior().updateTarget(rot.get(), true);
                if (ctx.isLookingAt(pos)) {
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
                }
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
        }

        if (waits) {
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (calcFailed && part != null) {
            noWayForPart = true;
        } else if (calcFailed) {
            logDirect("Farm failed");
            if (Baritone.settings().notificationOnFarmFail.value) {
                logNotification("Farm failed", true);
            }
            onLostControl();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }

        List<Goal> goalz = new ArrayList<>();
        for (BlockPos pos : toBreak) {
            goalz.add(new BuilderProcess.GoalBreak(pos));
        }
        if (baritone.getInventoryBehavior().throwaway(false, this::isPlantable)) {
            for (BlockPos pos : openFarmland) {
                goalz.add(new GoalBlock(pos.above()));
            }
        }
        if (baritone.getInventoryBehavior().throwaway(false, this::isNetherWart)) {
            for (BlockPos pos : openSoulsand) {
                goalz.add(new GoalBlock(pos.above()));
            }
        }
        if (baritone.getInventoryBehavior().throwaway(false, this::isCocoa)) {
            for (BlockPos pos : openLog) {
                for (Direction direction : Direction.Plane.HORIZONTAL) {
                    if (ctx.world().getBlockState(pos.relative(direction)).getBlock() instanceof AirBlock) {
                        goalz.add(new GoalGetToBlock(pos.relative(direction)));
                    }
                }
            }
        }
        if (baritone.getInventoryBehavior().throwaway(false, this::isBoneMeal)) {
            for (BlockPos pos : bonemealable) {
                goalz.add(new GoalBlock(pos));
            }
        }
        Map<Integer, BlockPos> lying = new HashMap<>();
        for (Entity entity : ctx.entities()) {
            if (part != null && entity instanceof ItemEntity && isWanted((ItemEntity) entity) && hasRoomFor(((ItemEntity) entity).getItem())) {
                // it's within reach, or still falling, and that doesn't take long either
                if (entity.distanceToSqr(ctx.player().position()) < (entity.onGround() ? 1 : 4) || !entity.onGround() && !entity.isInWater()) {
                    pickupTicks.merge(entity.getId(), 1, Integer::sum);
                }
                if (!entity.onGround() && entity.isInWater()) {
                    goalz.add(new GoalNear(entity.blockPosition(), 1)); // it floats, and nobody has to get wet for it
                    continue;
                }
            }
            if (entity instanceof ItemEntity && entity.onGround()) {
                ItemEntity ei = (ItemEntity) entity;
                if (isWanted(ei) && (part == null || hasRoomFor(ei.getItem()))) {
                    BlockPos lies = DroppedItems.whereItLies(ctx.world(), entity.position());
                    // a part has its own way to give up on one, and says nothing in chat
                    if (part == null && drops.standsOnFull(entity.getId(), lies, playerPos, ctx.player().getInventory(), ei.getItem())) {
                        logDirect("No room in the inventory for " + ei.getItem().getHoverName().getString() + ", waiting here until there is");
                    }
                    if (part != null || !drops.givenUp(entity.getId())) {
                        goalz.add(new GoalBlock(lies));
                        lying.put(entity.getId(), lies);
                    }
                }
            }
        }
        if (lookedFor == null) {
            lookedFor = lying;
        }
        if (goalz.isEmpty() && part != null) {
            if (part.away(ctx.player().getX(), ctx.player().getY(), ctx.player().getZ()) > NEAR_PART) {
                // too far away to see what there is
                return new PathingCommand(new SwarmWalkProcess.About(center.getX(), center.getY(), center.getZ(), NEAR_PART, SwarmTask.HILL), PathingCommandType.SET_GOAL_AND_PATH);
            }
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (goalz.isEmpty()) {
            if (hasImmatureCrop && Baritone.settings().farmWaitForGrowth.value) {
                return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            }
            logDirect("Farm failed");
            if (Baritone.settings().notificationOnFarmFail.value) {
                logNotification("Farm failed", true);
            }
            onLostControl();
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        return new PathingCommand(new GoalComposite(goalz.toArray(new Goal[0])), PathingCommandType.SET_GOAL_AND_PATH);
    }

    @Override
    public void onLostControl() {
        active = false;
        pushedAside |= part != null;
        part = null;
        seeds = null;
    }

    @Override
    public String displayName0() {
        return "Farming";
    }
}
