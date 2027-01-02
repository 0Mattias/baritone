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
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.process.IBuilderProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.schematic.*;
import baritone.api.schematic.format.ISchematicFormat;
import baritone.api.utils.*;
import baritone.api.utils.Rotation;
import baritone.api.utils.VecUtils;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.MovementHelper;
import baritone.process.elytra.ElytraBehavior;
import baritone.pathing.precompute.Ternary;
import baritone.utils.BaritoneProcessHelper;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import baritone.utils.schematic.MapArtSchematic;
import baritone.utils.schematic.SchematicSystem;
import baritone.utils.schematic.SelectionSchematic;
import baritone.utils.schematic.litematica.LitematicaHelper;
import baritone.utils.schematic.schematica.SchematicaHelper;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.Tuple;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.io.File;
import java.io.FileInputStream;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static baritone.api.pathing.movement.ActionCosts.COST_INF;

public final class BuilderProcess extends BaritoneProcessHelper implements IBuilderProcess {

    private static final Set<Property<?>> ORIENTATION_PROPS =
            ImmutableSet.of(
                    RotatedPillarBlock.AXIS, HorizontalDirectionalBlock.FACING,
                    StairBlock.FACING, StairBlock.HALF, StairBlock.SHAPE,
                    PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP,
                    TrapDoorBlock.OPEN, TrapDoorBlock.HALF
            );

    // what the game works out by itself from the blocks around it, so it can only be right once those stand
    private static final Set<Property<?>> CONNECTION_PROPS =
            ImmutableSet.of(
                    PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST,
                    BlockStateProperties.NORTH_WALL, BlockStateProperties.EAST_WALL, BlockStateProperties.SOUTH_WALL, BlockStateProperties.WEST_WALL, PipeBlock.UP,
                    BlockStateProperties.IN_WALL, StairBlock.SHAPE, LeavesBlock.DISTANCE, SnowyDirtBlock.SNOWY, NoteBlock.INSTRUMENT,
                    RedStoneWireBlock.NORTH, RedStoneWireBlock.EAST, RedStoneWireBlock.SOUTH, RedStoneWireBlock.WEST
            );

    private static final Set<String> TURNS = ImmutableSet.of("facing", "axis", "half");

    // names of what depends on where somebody stands and clicks
    private static final Set<String> TURNED_PROPS = ImmutableSet.of("facing", "axis", "half", "type", "hinge", "rotation", "face", "vertical_direction", "orientation");
    private static final int TURNED_PER_TICK = 4;
    private static final int TURNED_TICKS = 40;
    private static final int TURNED_STANDS = 12;
    private static final int FAR_OFF = 16;
    private static final int ABOVE_ALL = 3;
    private static final int ENOUGH_SHORT_WAYS = 3; // to take it that there's none further round either
    private static final int A_ROW = 4;
    private static final double OPENS_AGAIN = 4; // the last steps lie all over a keep, and on their way from one to the next they went down through floor after floor. somebody had to come back to each of those holes
    private static final double OPENS_AT_A_BIG_ONE = 2.5; // four of them broke two hundred blocks of a castle while they built it, and a tenth of those was never found again. still less than the ground around it
    private static final double ALONG_THE_WALL = 4; // each step out there is one more to take away, by somebody who gets to it
    private static final double HARD_TO_PUT_BACK = 2.5; // and four of them went out through the logs in the corner of a keep, and then nobody found a spot to put those back upright from. still less than the ground, see SwarmLimits.SPARED
    private static final double NO_OTHER_ONE = 10; // at two and a half times as much a castle still ended eleven panes short
    private static final int IN_VAIN_TICKS = 400;
    private static final int MOST_TO_LOOK_THROUGH = 2_000_000; // blocks of a plan, in one go
    private static final int MAX_AT_ONCE = 8;
    private static final Set<Block> GROUND = ImmutableSet.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.CLAY, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL,
            Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE, Blocks.DEEPSLATE, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.TERRACOTTA, Blocks.SNOW_BLOCK, Blocks.NETHERRACK, Blocks.SOUL_SAND, Blocks.SOUL_SOIL, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.END_STONE);
    private static final int MAX_LOOK_DOWN = 3; // from the edge of a hole, with the reach that there is
    private static final double LEAN_OVER = 0.4; // still in the block that we stand on

    // what a block does by itself, or while somebody uses it. nobody can place it like that, and it goes back by itself too
    private static final Set<Property<?>> IN_USE_PROPS =
            ImmutableSet.of(
                    BlockStateProperties.LIT, BlockStateProperties.POWERED, BlockStateProperties.POWER, BlockStateProperties.TRIGGERED,
                    BlockStateProperties.ENABLED, BlockStateProperties.OCCUPIED, BlockStateProperties.MOISTURE
            );

    // the same, by name: shelves with a signal join up with those beside them, a creaking heart wakes up at night (and only
    // one that grew is natural), a dried ghast gets wet in water
    private static final Set<String> IN_USE_NAMES = ImmutableSet.of("side_chain", "hydration", "creaking_heart_state", "natural");

    // what depends on where we stand and what we click on when we place it, and not on the item
    private static final Set<Property<?>> CLICK_PROPS =
            ImmutableSet.of(
                    RotatedPillarBlock.AXIS, HorizontalDirectionalBlock.FACING, BlockStateProperties.FACING, StairBlock.HALF, SlabBlock.TYPE,
                    DoorBlock.HINGE, BlockStateProperties.ATTACH_FACE, BlockStateProperties.HANGING, BlockStateProperties.FACING_HOPPER,
                    BlockStateProperties.ROTATION_16
            );

    // how many of them are in one block, which takes that many items. unlike slabs and snow, a sneaking player puts the
    // next one beside it
    private static final List<IntegerProperty> COUNT_PROPS =
            ImmutableList.of(
                    BlockStateProperties.CANDLES, BlockStateProperties.PICKLES, BlockStateProperties.EGGS, BlockStateProperties.FLOWER_AMOUNT,
                    BlockStateProperties.SEGMENT_AMOUNT // leaf litter
            );

    private static final int MAX_WAIT_TO_PLACE = 100; // we never land while flying or swimming
    private static final int DRY_LOOK_TICKS = 15;
    private static final int MAX_WAIT_TO_DRY = 150; // water: seven blocks at 5 ticks each. lava: three or four at 30
    private static final int MAX_STAND_IN_VAIN = 10;
    private static final int MAX_WAITS_FOR_OTHERS = 4; // that often in a row
    private static final int MAX_WAY_TO_THE_MIDDLE = 20;
    private static final double LEAN_ON_THE_WALL = 0.3; // with nothing there it's only a step to the side
    private static final double LEAN_FORWARD = 0.2; // or we'd be in the way of what we place
    private static final double TO_THE_EDGE = 0.45; // from the middle of a block, and still on it
    private static final int MAX_CUT_FREE = 20; // ticks to break the plant that we stand in, see isBlindedByAPlant
    private static final int TICKS_BETWEEN_ROOMS = 5;
    private static final int MAX_SPOTS = 8;
    private static final int MAX_HOLE = 64;
    private static final int MAX_LAST_HOLES = 8;
    private static final int MAX_ROOM = 2048; // more than that isn't somewhere we'd be shut in
    private static final int MAX_TICKS_PRETENDING = 60;

    private HashSet<BetterBlockPos> incorrectPositions;
    private final Map<BetterBlockPos, Integer> undone = new HashMap<>(); // how often it was right already, and then wrong again as we had to get through there
    private final Long2IntOpenHashMap bent = new Long2IntOpenHashMap(); // how often a rail turned to the one beside it, see staysBent
    private final LongOpenHashSet bentNow = new LongOpenHashSet();
    private volatile LongOpenHashSet undoneTooOften = new LongOpenHashSet(); // replaced and never changed, searches read it
    private volatile LongOpenHashSet laidWrong = new LongOpenHashSet(); // on our way, where something else goes. replaced and never changed, searches read it
    private static final int UNDONE_TOO_OFTEN = 4;
    private int newOnes; // that were right for the first time
    private int leastLeft; // since so many of those
    private int leastLeftWith = -1;
    private int newOnesThen; // when the first of those was undone too often
    private int leastLeftThen;
    private final Long2IntOpenHashMap unturned = new Long2IntOpenHashMap(); // since when a rail lies wrong though both ends have another one, see waitsForItsTurn
    private static final int TICKS_TO_TURN = 20; // only the server turns it
    private final Map<BetterBlockPos, Integer> opened = new HashMap<>(); // doors that are right but for being open or shut, and how often we've clicked on them for that
    private final Set<BlockPos> smallChests = new HashSet<>(); // two of them where a big one goes
    private boolean setsWhatOpens; // everything else is done
    private final Map<BetterBlockPos, Block> footing = new HashMap<>(); // what we've put down beside the build to climb on, see takeDownFooting
    private final Set<BetterBlockPos> stepsDown = new HashSet<>(); // of those, what we've put at a wall below us
    private boolean takesFootingDown;
    private boolean climbsToFooting; // there was no other way to it
    private boolean opensToGetOut; // see isShutIn. until we're out of there
    private boolean keepsRows; // see FootingRows. until there's no way up onto one, or along it
    private boolean goesByRows; // that's why it didn't go to the nearest one
    private final Set<BetterBlockPos> stepsBackTo = new HashSet<>(); // along the row, before it takes the next few
    private final Set<BetterBlockPos> climbedOn = new HashSet<>(); // on that way. it goes last
    private int climbs;
    private static final int MAX_CLIMBS = 8;
    private final Set<BetterBlockPos> outOfReach = new HashSet<>(); // for a part, the ones that climbing up to didn't help with
    private Set<BetterBlockPos> climbsFor = Collections.emptySet();
    private final Set<BetterBlockPos> onItsWay = new HashSet<>(); // for a part, what it has put down since it last placed something
    private int leftOnlyThose; // so often only what we'd climbed on to take down the others was left
    private static final int MAX_LEFT_ONLY_THOSE = 5; // or for each new one there'd be another one, for ever
    private boolean comesDownAgain; // from what we climbed on
    private int climbedOnBefore; // when the last one was gone
    private static final int MAX_CLIMBED_ON = 32; // for the next one
    private int ticksTakingDown; // since the last one
    private int footingLeft;
    private final Map<BetterBlockPos, Block> leftFooting = new HashMap<>(); // the same ones, beside the build
    private int timesStopped; // see stopsTakingDown
    private static final int MAX_TIMES_STOPPED = 5; // or it'd try for ones out of reach again after each
    private boolean stepsStay = true; // see staysForNow. until that's what keeps us from getting on
    private boolean enoughToClimbOn; // in survival, without those that stand there already
    private static final int RUNS_LOW = 32;
    private static final int ENOUGH_AGAIN = 96;
    private boolean leftSteps; // of those, when we took them down
    private boolean allStepsStay; // see turnsToHisSteps
    private boolean climbsForTheLast; // see climbsForTheLastSteps
    private int ticksNothingBuilt;
    private int newBefore;
    private int fewestLeft; // since so many were right, see getsToNoMoreSteps
    private int fewestLeftWith = -1;
    private int ticksFewestLeft;
    private int fewestSteps = Integer.MAX_VALUE; // see takesNewOnesAway
    private final Set<BetterBlockPos> stepsBefore = new HashSet<>();
    private final Set<BetterBlockPos> newPlaces = new HashSet<>();
    private int timesMoreAgain;
    private static final int TAKES_NEW_ONES_AWAY = 3; // in as many places
    private static final int TAKES_IT_AWAY_AGAIN = 6; // and in one place it looks for another way before that
    private static final int MAX_TICKS_TO_A_STEP = 900; // across a big castle and up its tower
    private static final int TICKS_TO_THE_NEXT_STEP = 100; // there are mostly more of them in there
    private boolean hasShutStepsIn;
    private int ticksNothingNew; // what's put back into a hole he has made isn't, see lacksFew
    private int builtBefore;
    private static final int TOO_LONG = 600;
    private PlanTops planTops; // null until there's something to ask about this plan
    private int ticksLookingPast;
    private final Map<BlockPos, Boolean> getsAway = new HashMap<>(); // by column, see getsAwayFrom
    private BetterBlockPos cameFrom; // where we stood when the build began
    private static final int FOOTING_BESIDE = 16;
    private static final int NEAR_ENOUGH_TO_CLIMB = 8;
    private static final int FAR_ENOUGH_AWAY = 12;
    private static final int MAX_LOOK_ROUND = 400;
    private static final int MAX_LOOKING_PAST = 10;
    private String givesUpWith; // what there is to say once that is done
    private int stepsGone; // since then
    private boolean looksOnceMore; // when some went, see pauseGoingRound
    private boolean lookedOnceMore; // since the last block that hadn't been right before
    private final Set<Block> lacking = new HashSet<>(); // what was missing when we last found nothing more to do
    private int lacks; // how many of those
    private boolean saidItLeavesOne; // once is enough, in a tower there are a lot of layers
    private boolean lacksOnlyAWay; // has all of them, and knows no spot to place them from
    private boolean takesBack; // see takeBackWhatWeLack
    private int lackedBefore = Integer.MAX_VALUE; // when we last did that
    private int ticksTakingBack; // since the last block we climbed on is gone
    private boolean goesToDrops;
    private int lastBroke = -100; // in turnedTicks
    private final DroppedItems drops = new DroppedItems();
    private static final int TICKS_TO_DROP = 15; // until the client knows of the item
    private static final int MAX_TICKS_TAKING_BACK = 400;
    private static final int DROP_DISTANCE = 6; // from the build
    private static final int MAX_TICKS_TAKING_DOWN = 400;
    private static final int MAX_DROP = 3;
    private int ticksToClick; // until the last click on one of them has shown
    private int ticksSetting; // since the last one
    private static final int TICKS_BETWEEN_TWO = 5;
    private static final int MAX_CLICKS = 3; // somebody or something may want it the other way
    private static final int MAX_TICKS_SETTING = 1200;
    private static final int MAX_TICKS_AT_THE_DOOR = 40;
    private int ticksAtTheDoor; // two stood in front of it side by side, a hair over its edge, and each waited a minute for the other to go on
    private final Map<BetterBlockPos, Integer> setBehindUs = new HashMap<>(); // how often, see setsOneBehindUs
    private BetterBlockPos behindUs; // the one that we're turning to for that, we stop for it
    private int turnsSince; // in turnedTicks
    private static final int TICKS_TO_LOOK_BACK = 10;
    private int lastPlaced = -100; // in turnedTicks
    private static final int PART_UNDONE_TOO_OFTEN = 2; // others wait for it, and there may be a whole roof of them to try
    private static final int MAX_GAP = 8;
    private static final int MAX_WAY_TO_A_GAP = 3;
    private boolean closesGaps; // whatever is left to be done in there, see waitsForAGap
    private boolean closesHoleAbove; // what we could place in this tick is one of those, and we're below it
    private boolean breaksSneaking; // what we found to break is only in sight from lower down
    private int noWayRound; // those, in a row
    private static final int NO_WAY_TICKS = 200; // it may only be for a moment, like in water that still runs
    private static final int NO_WAY_YET_TICKS = 60;
    private int ticksWithoutPath; // and without anything done
    private static final int GOING_ROUND_TICKS = 1200;
    private static final int CHANGED_TOO_OFTEN = 3;
    private static final int STAYS_OPEN = 4; // so much more for what isn't in the plan than for what is, which he puts back
    private static final int OPENED_OFTEN = 8; // blocks of the wall in all
    private static final int LAID_WRONG = 3; // there, gone and there again
    private static final int GOING_ROUND_DISTANCE = 8;
    private static final int STEP_TAKEN_DOWN = 2;
    private static final int HIGH_ABOVE = 4;
    private static final int NEAR_BY = 200; // squared
    private static final int NEAR_BY_UP_THERE = 5; // to the side
    private final Set<BetterBlockPos> staysUpOn = new HashSet<>(); // of our steps, see waitsForOneAbove
    private boolean keepsSteps; // as of the last tick, there was something to place then
    private List<BetterBlockPos> goFirst = Collections.emptyList(); // to break as of the last tick, see waitsForOneAbove
    private volatile Long2IntOpenHashMap comesBack = new Long2IntOpenHashMap(); // see noteWhatComesBack. replaced and never changed, searches read it
    private final Map<BetterBlockPos, Integer> cameBack = new HashMap<>(); // of those the steps, since the last block that hadn't been right before
    private int stepsCameBack; // all together
    private final Map<BetterBlockPos, Integer> cameBackBefore = new HashMap<>(); // when he last started on those beside the build. or he'd give up right away, each time
    private int stepsNoted;
    private boolean notedToPlace;
    private static final int NEAR_A_STEP = 2;
    private static final int COMES_BACK_WHEN_PLACING = 5;
    private static final double COMES_BACK_COST = 100;
    private static final double COMES_BACK_TO_CLOSE = 10; // together with the step itself still less than a block of the wall
    private static final int COMES_BACK_FOR_EVER = 3;
    private boolean stepsWait = true; // until there's no way to those
    private boolean someStepsWait;
    private Set<BetterBlockPos> laterDown = Collections.emptySet(); // of a part's steps, see goesFromTheTop
    private List<BetterBlockPos> rowsFrom = Collections.emptyList(); // where it has begun with those that hang in a row
    private Set<BetterBlockPos> nowDown = Collections.emptySet();
    private final Set<BetterBlockPos> noWayDown = new HashSet<>(); // that he found no way to when it was their turn
    private boolean digsToSteps; // as there's no way to any of them without going through what's built
    private boolean triedAll; // not through that either, without taking anything more away
    private int stepsToGo;
    private static final int TICKS_IN_FRONT = 60;
    private final Set<BlockPos> endsShort = new HashSet<>(); // where ways to them ended that don't get there, since there were fewer of them
    private IPath wayShort; // that he's on, if it doesn't get there
    private Set<BetterBlockPos> wayShortTo = Collections.emptySet();
    private int fewestToGo; // so far
    private int stoodAt = Integer.MAX_VALUE; // how high, before he jumped. with what depends on that he'd turn round in the middle of each jump, and never get up
    private final Map<List<Object>, Integer> turnedRoundTo = new HashMap<>(); // where it was, and what it wanted from there on, see seesItThrough
    private Goal wantedLast;
    private Goal seesThrough;
    private int seesThroughFor;
    private Set<BetterBlockPos> turnedRoundWith = Collections.emptySet(); // what was wrong then
    private static final int TURNS_ROUND_TOO_OFTEN = 3;
    private static final int TICKS_TO_GO_THROUGH = 200;
    private final Set<BetterBlockPos> closesUpThere = new HashSet<>(); // holes that have been further up than it stood
    private final Set<BlockPos> beenTakingDown = new HashSet<>();
    private int ticksNowhereNew; // where to go to depends on where he stands, and between two blocks he went to and fro
    private static final int MAX_TICKS_NOWHERE_NEW = 200; // half a minute without any fewer, and whoever gave him that part takes it away
    private static final int GOES_BACK_AND_FORTH = 2; // as often as that one and the same step has come back, with no fewer of them in between
    private static final int STEPS_AT_ONCE = 3; // so many layers of them
    // that was only what we've broken on the way to something else, like to a step in the room below. if that were no reason
    // to go on, we'd turn round, close it, and break it again
    private boolean onlyCloses;
    private final Map<BetterBlockPos, BlockState> wrong = new HashMap<>(); // what was there when we last looked
    private final Map<BetterBlockPos, Integer> changed = new HashMap<>(); // how often that got better or at least different, see noteGettingOn
    private final Set<BetterBlockPos> beenAt = new HashSet<>(); // since we last got on
    private int ticksGoingRound; // where we've been before, without getting on
    private static final int REACH = 5;
    private static final int TICKS_ON_NEW_GROUND = 60; // it takes a few to get across a block, and more to put up the next one
    private BetterBlockPos lastNew;
    private int ticksOnNewGround;
    private int ticksDigging; // without getting on
    private static final String GOING_ROUND = "I keep going back and forth here and get nothing more done. Pausing. resume to try once more, cancel to cancel";
    private static final String BREAKS_TOO_MUCH = "I can't get to the rest without breaking a lot that is to stay. Pausing. resume to try once more, cancel to cancel";
    private static final int MAX_BROKEN_OTHER = 96;
    private static final int MAX_BROKEN_GROUND = 128;
    private static final double BESIDE_THE_BUILD = 16; // on the way there from far away he may have to go through hills
    private int brokenOther; // of what is to stay, see onBroke, since the last one that hadn't been right before
    private int brokenGround;
    private final LongOpenHashSet everRight = new LongOpenHashSet();
    private String whyClosesUp; // what we've opened for that, before we give up. until another one gets right that never was
    private double ticksToDig; // for the one that we're at
    private final Set<BetterBlockPos> leftForLater = new HashSet<>(); // until everything else is done
    private boolean leftSome; // and haven't got on since
    private LongOpenHashSet observedCompleted; // positions that are completed even if they're out of render distance and we can't make sure right now
    private String name;
    private ISchematic realSchematic;
    private Set<Item> climbedOnInThePlan; // of what there is to climb on, null until somebody asks
    private ISchematic schematic;
    private Vec3i origin;
    private ResourceKey<Level> dimension; // the one that origin is in, from the first tick on
    private int ticks;
    private int waitedToDry;
    private List<BetterBlockPos> wetNow = Collections.emptyList(); // as of the last look, see isDrying
    private final Set<BetterBlockPos> staysWet = new HashSet<>(); // of those, what a stream runs through however long we wait
    private List<Item> hotbarThatLacksIt; // while we wait for something that is only in the backpack
    private boolean saidItsInTheBackpack;
    private boolean fillsWater; // there was some to fill in right around us, when we last looked for something to do
    private boolean isDrying; // there was water that runs, when we last looked for something to do
    private int waitedToPlace; // ticks since the last time we could, with something to place from here
    private boolean paused;
    private int layer;
    private int numRepeats;
    private boolean againAfterThisPath; // then it's to leave the others alone again
    private boolean mayBreakKept; // see ISchematic.isKept. only while there is no way to get on without
    private int noWayAround; // how often that was
    private boolean goesStraight; // see GoalStraight
    private Goal straightFor;
    private boolean noWayEvenSo; // to what's still to be placed
    private int finished;
    private List<BlockState> approxPlaceable = Collections.emptyList(); // nothing we know of before the first tick
    private Set<Block> carried = Collections.emptySet(); // every block we have an item of, whichever way it would be placed
    private Map<Item, Set<BlockItemStateProperties>> kept = Collections.emptyMap(); // what those keep of their state, for each kind that has any
    private Long2ObjectOpenHashMap<BlockState> hopeless = new Long2ObjectOpenHashMap<>(); // see isHopeless, with what was there when we saw it
    private final Map<BlockState, Integer> missing = new HashMap<>(); // of those, what we don't have
    private final Map<BlockState, Integer> inTheWay = new HashMap<>(); // and what has to stay, as of the last fullRecalc
    private int outsideWorld; // and what's too high up or too far down for any block
    private final Map<BlockState, Integer> wouldNotStay = new HashMap<>(); // and what has nothing to hold it, see hasNothingToHoldIt
    private boolean saidItWouldNotStay;
    private final Set<BetterBlockPos> open = new HashSet<>(); // see isOpen, for this tick
    private final Set<BetterBlockPos> closed = new HashSet<>(); // and what isn't. a room is asked about once for every place in it
    private Set<BetterBlockPos> goingToPlace = Collections.emptySet(); // as of the last tick
    private final Set<BetterBlockPos> turning = new HashSet<>(); // the same, with those of a part that have to be turned
    private boolean footingInVain; // for a part, see isOnlyFooting
    private int footingBefore; // as of the last tick, for that
    private boolean keepsFooting; // on the way to put something beside one of those
    private List<BetterBlockPos> nothingToClickOn = Collections.emptyList(); // when that's all there is left to place
    private static final int MAX_STEPS_UP = 8; // he climbs up to those beside it
    private volatile LongOpenHashSet onlyOnesToClickOn = new LongOpenHashSet(); // see findOnlyOnesToClickOn. replaced and never changed, searches read it
    private BetterBlockPos lastOne; // to place, and there's nothing to break either. as of the last tick
    private final Map<BetterBlockPos, Attempts> attempts = new HashMap<>(); // of those, see mayDependOnTheSpot
    private final LongOpenHashSet ours = new LongOpenHashSet(); // what has been placed since the start
    private final LongOpenHashSet furnacesToCome = new LongOpenHashSet(); // we've seen that there was none yet
    private final LongOpenHashSet newFurnaces = new LongOpenHashSet(); // nobody can have put anything in there since
    private int lookedAfterFurnaces; // when
    private WayIn wayIn; // to one that was left over, see opensAWayIn
    private volatile LongOpenHashSet takenOut; // for that, null if there's none. replaced and never changed, searches read it
    private final Map<BetterBlockPos, Integer> waysIn = new HashMap<>(); // how often there was one to that block
    private final Map<BetterBlockPos, Integer> wentThrough = new HashMap<>(); // and how often that one was taken out for it
    private final Set<BetterBlockPos> noWaysIn = new HashSet<>(); // where we've stood for that already
    private int ticksOnTheWayIn;
    private int ticksAtTheWayIn;
    private static final int MAX_WAYS_IN = 3;
    private static final int MAX_CLOSED_ROOM = 4000;
    private static final int MAX_THROUGH = 2;
    private static final int MAX_TAKEN_OUT = 3;
    private static final int TICKS_AWAY = 20;
    private static final double NEAR_ENOUGH_TO_USE = 8; // and a few steps
    private static final int MAX_LEFT_OVER = 12; // to look for a way in to at a time
    private static final int MAX_TO_CHOOSE = 3;
    private static final int MAX_HOLES_TOGETHER = 6; // closed in, with nothing but each other to go to
    private static final int MAX_LOOKS = 12; // at what would follow
    private static final int MAX_TICKS_ON_THE_WAY_IN = 400;
    private static final int MAX_TICKS_AT_THE_WAY_IN = 40;
    private static final double NO_WAY_IN = 100;
    private static final double LEAVES_A_STEP = 20;
    private int noWayInWith = -1; // so many built
    private int noStepsInWith = -1; // the same, when one had nothing to climb on and couldn't get there
    private int hangingLookedAt = -1; // with so many built and so many in hand, see startsWithWhatHangs
    private static final int MAX_HANGING = 16; // looking for a way to them takes a moment
    private static final int MAX_ON_FOOT = 4096;
    private long nanosToLook = 25_000_000; // in a tick
    private final Map<List<BetterBlockPos>, Optional<WayIn>> lookedFor = new HashMap<>(); // the one, and which one is there by then
    private boolean looksOn; // for that, in the next tick
    private boolean lookedOnce; // in this tick, so that it gets somewhere on a slow computer too
    private boolean looksForHanging; // see startsWithWhatHangs
    private boolean looksForAll; // when it began there was no way to any of them
    private int noWayToAllWith = -1; // like noWayInWith, once such a look is over
    private int lookedAt; // in turnedTicks
    private static final double ROUGHLY = 0.06; // as near as we get to it
    private static final double ASIDE = 0.2; // from the middle of a block, and in nobody's way yet
    private int built; // since the start, not counting what's only cleared away
    private int stoodInVain; // ticks in a row in our goal, with nothing to do from there
    private int waitedForOthers; // how often that was with somebody else beside us
    private int ticksToTheMiddle;
    private boolean noWayToAny; // to any part of the goal, whatever we break. as of this tick
    private boolean mayPretend = true; // see costOfPlacingAt. until that has got us nowhere
    private BetterBlockPos pretendingAt; // where we've been for so many ticks since we do that
    private int ticksPretending;
    private boolean leftHoles; // some of what's missing is a hole already, so breaking more would only leave more of them
    private boolean onlyNewLayer; // the ones before it have just been gone over in this same tick, all there is to say is in the two above
    private final LongOpenHashSet wet = new LongOpenHashSet(); // where there is to be air, and still water has been seen
    private volatile LongOpenHashSet dams = new LongOpenHashSet(); // of those, what is left standing. replaced and never changed, searches read it
    private final LongOpenHashSet wentBackTo = new LongOpenHashSet(); // dams out of sight
    private boolean part; // of what several bots build together. see buildPart
    private boolean tidies; // all of it stands and nobody else is at work on it, so this one clears up like one that is alone
    private boolean leavesSteps; // for now, see SwarmTask.leave
    private boolean fencesWait; // as of the last tick, see shutsOut
    private boolean fencesFromAnywhere; // there was no way to them from inside. for the rest of the part, or he'd turn round for each way he finds
    private SwarmPlan partOf; // the plan of that part
    private SwarmPlan rooms; // the same, once it's nearly done and has rooms without a way out. see closesFromOutside
    private boolean closesOverSteps; // as nobody came to take them out
    private int openForSteps; // without one of them less
    private int fewestInside;
    private static final int MAX_TICKS_WITHOUT_ONE_LESS = 1200;
    private boolean closesFromOutside;
    private LastHoles lastHoles; // as of the last tick. null when there's more to do than those
    private final Set<BetterBlockPos> digsFor = new HashSet<>(); // what there was no room for, see waitsForWorkInside
    private int ticksOpenForSteps; // what he broke to get to them
    private static final int MAX_TICKS_OPEN_FOR_STEPS = 600;
    private Set<BetterBlockPos> goesThrough = Collections.emptySet(); // as of this tick, see brokenOnOurWay
    private int wentThroughAt;
    private static final int TICKS_TO_GO_ON = 40;
    private static final double HIGH_OUTSIDE = 40; // for a step that somebody has to climb out there for again at the end
    private static final double SHUT_IN = 200; // for a step in the room that gets closed from outside
    private static final double HIGH_OUTSIDE_AT_THE_END = 200; // it may as well open the wall from inside, and close it again
    private static final int FROM_THERE = 5;
    private LongOpenHashSet waitsForBelow; // see waitsForTheLayerBelow, and comesWithTheLayerBelow when it goes up
    private int waitsAt;
    private ISchematic waitsIn;
    private List<Goal> onlyToBreak = Collections.emptyList(); // where we've been going as of the last tick, when there's nothing to place
    private boolean onlyFromOutside; // as of the last tick, some of the last holes
    private boolean mayShutIn; // there was no way that would have left us outside
    private boolean leavesAWayOut; // see waitsToClose
    private int ticksLeftOpen;
    private static final int MAX_TICKS_LEFT_OPEN = 200;
    private int stayedOpenFor;
    private static final int MAX_TICKS_STAYED_OPEN = 600;
    private static final int MAX_DEPTH_FROM_THE_EDGE = 3; // below our feet, and we just get to the ground of it
    private static final int MAX_STEP_BELOW = 4; // from the eyes to the top of it that is less than the reach
    private final Set<BlockPos> standsAboveSteps = new HashSet<>();
    private final Set<BlockPos> standsBeforeGaps = new HashSet<>(); // see goalsThroughAGap
    private int ticksUntilRooms;
    private boolean pushedAside; // the part was dropped, and not by whoever wanted it
    private boolean noWayForPart; // not even one that breaks what is kept
    private boolean foundNoWayRound; // a search all over the land found none
    private boolean waysLeadRound; // the only gate may be far round. kept to what is near, it went through the finished wall instead, or dug below it
    private int waysThatEndShort; // in a row
    private IPath wayLookedAt;
    private final Map<Long, Map<Long, Vec3>> leans = new HashMap<>(); // where in the block we stand on, for some of those
    private final Map<BetterBlockPos, Optional<Goal>> turned = new HashMap<>(); // for a part: where to stand to place it the right way round
    private final Map<BetterBlockPos, Integer> turnedAt = new HashMap<>(); // when that was worked out
    private int turnedTicks;
    private final Set<BlockPos> standsInVain = new HashSet<>(); // of those, where we've stood and there was no way after all
    private int inVainFor;
    private int turnedThisTick;
    private boolean turnedUnknown;
    private boolean lookForStandsAgain;
    private boolean turnedWasUnknown;
    private final Death death;
    public int stopAtHeight = 0;

    public BuilderProcess(Baritone baritone) {
        super(baritone);
        this.death = new Death(baritone);
    }

    @Override
    public void build(String name, ISchematic schematic, Vec3i origin) {
        build(name, schematic, origin, false, false);
    }

    @Override
    public void buildInPlace(String name, ISchematic schematic, Vec3i origin) {
        build(name, schematic, origin, true, false);
    }

    /**
     * One bot's part of a building, for {@link SwarmProcess}. The settings on how to go about a whole build, like layers and
     * repeats, don't apply to it, and neither does allowInventory: with blocks that it may not take into its hand it would
     * stand still for ever. It says nothing in chat, the planner hears of all of it.
     */
    void buildPart(String name, ISchematic schematic, Vec3i origin) {
        build(name, schematic, origin, true, false);
        this.part = true;
        this.pushedAside = false;
        this.layer = 0;
        this.partOf = schematic instanceof SwarmPlan ? (SwarmPlan) schematic : null;
        this.rooms = this.partOf;
        this.closesOverSteps = false;
        this.openForSteps = 0;
        this.fewestInside = Integer.MAX_VALUE;
        this.closesFromOutside = false;
        this.ticksUntilRooms = 0;
    }

    /**
     * For the part that it's at now, when that is all of it and nobody else has one
     */
    void tidiesUp(boolean alone) {
        tidies = alone;
    }

    /**
     * Whether it has had nowhere to go for a while, and hasn't got anything done from where it is either
     */
    boolean waitsInFront() {
        return part && ticksWithoutPath > TICKS_IN_FRONT;
    }

    /**
     * For the part that it's at now. While a last block of it waited for something it went for its steps, and dug its way there
     */
    void leavesSteps(boolean leave) {
        leavesSteps = leave;
    }

    /**
     * Forgets the part, if it has one
     */
    void dropPart() {
        if (part) {
            onLostControl();
        }
        pushedAside = false;
    }

    boolean isBuildingPart() {
        return part;
    }

    /**
     * Whether something else took over since the last {@link #buildPart}, like a command of the player
     */
    boolean wasPushedAside() {
        return pushedAside;
    }

    /**
     * Whether a search has found no way since the last call, not even with everything allowed that ever is
     */
    boolean pollNoWayForPart() {
        boolean noWay = noWayForPart;
        noWayForPart = false;
        return noWay;
    }

    private boolean inLayers() {
        return Baritone.settings().buildInLayers.value && !part;
    }

    private List<Item> hotbar() {
        return ctx.player().getInventory().getNonEquipmentItems().stream().limit(9).map(ItemStack::getItem).collect(Collectors.toList());
    }

    private void say(String message) {
        if (part) {
            logDebug(message);
        } else {
            logDirect(message);
        }
    }

    private void build(String name, ISchematic schematic, Vec3i origin, boolean inPlace, boolean onlySelection) {
        this.pushedAside = this.part;
        this.part = false;
        this.tidies = false;
        this.leavesSteps = false; // or the next build that the player asks for would leave its steps too
        this.fencesWait = false;
        this.fencesFromAnywhere = false;
        this.partOf = null;
        this.rooms = null;
        this.closesFromOutside = false;
        this.lastHoles = null;
        this.mayShutIn = false;
        this.noWayForPart = false;
        this.foundNoWayRound = false;
        this.waysLeadRound = false;
        this.waysThatEndShort = 0;
        this.wayLookedAt = null;
        rowsFrom = Collections.emptyList();
        laterDown = Collections.emptySet();
        nowDown = Collections.emptySet();
        noWayDown.clear();
        digsToSteps = false;
        stepsToGo = 0;
        endsShort.clear();
        wayShort = null;
        fewestToGo = Integer.MAX_VALUE;
        baritone.getPathingControlManager().orderGiven(this);
        this.name = name;
        this.dimension = null;
        this.schematic = schematic;
        this.realSchematic = null;
        this.climbedOnInThePlan = null;
        if (!Baritone.settings().buildSubstitutes.value.isEmpty()) {
            this.schematic = new SubstituteSchematic(this.schematic, Baritone.settings().buildSubstitutes.value);
        }
        if (!inPlace && Baritone.settings().buildSchematicMirror.value != net.minecraft.world.level.block.Mirror.NONE) {
            this.schematic = new MirroredSchematic(this.schematic, Baritone.settings().buildSchematicMirror.value);
        }
        if (!inPlace && Baritone.settings().buildSchematicRotation.value != net.minecraft.world.level.block.Rotation.NONE) {
            this.schematic = new RotatedSchematic(this.schematic, Baritone.settings().buildSchematicRotation.value);
        }
        int x = origin.getX();
        int y = origin.getY();
        int z = origin.getZ();
        if (!inPlace && Baritone.settings().schematicOrientationX.value) {
            x -= this.schematic.widthX() - 1;
        }
        if (!inPlace && Baritone.settings().schematicOrientationY.value) {
            y -= this.schematic.heightY() - 1;
        }
        if (!inPlace && Baritone.settings().schematicOrientationZ.value) {
            z -= this.schematic.lengthZ() - 1;
        }
        this.origin = new Vec3i(x, y, z);
        this.waitsForBelow = null;
        if (onlySelection) { // once we know where everything ends up
            this.schematic = new SelectionSchematic(this.schematic, this.origin, baritone.getSelectionManager().getSelections());
        }
        // TODO this preserves the old behavior, but maybe we should bake the setting value right here
        this.schematic = new MaskSchematic(this.schematic) {
            @Override
            public boolean partOfMask(int x, int y, int z, BlockState current) {
                // partOfMask is only called inside the schematic so desiredState is not null
                return !Baritone.settings().buildSkipBlocks.value.contains(this.desiredState(x, y, z, current, Collections.emptyList()).getBlock());
            }
        };
        this.paused = false;
        this.death.forget();
        this.layer = Baritone.settings().startAtLayer.value;
        this.stopAtHeight = schematic.heightY();
        if (onlySelection) {
            if (baritone.getSelectionManager().getSelections().length == 0) {
                logDirect("Poor little kitten forgot to set a selection while BuildOnlySelection is true");
                this.stopAtHeight = 0;
            } else if (Baritone.settings().buildInLayers.value) {
                OptionalInt minim = Stream.of(baritone.getSelectionManager().getSelections()).mapToInt(sel -> sel.min().y).min();
                OptionalInt maxim = Stream.of(baritone.getSelectionManager().getSelections()).mapToInt(sel -> sel.max().y).max();
                if (minim.isPresent() && maxim.isPresent()) {
                    int startAtHeight = Baritone.settings().layerOrder.value ? y + schematic.heightY() - maxim.getAsInt() : minim.getAsInt() - y;
                    this.stopAtHeight = (Baritone.settings().layerOrder.value ? y + schematic.heightY() - minim.getAsInt() : maxim.getAsInt() - y) + 1;
                    this.layer = Math.max(this.layer, startAtHeight / layerHeight());  // startAtLayer or startAtHeight, whichever is highest
                    logDebug(String.format("Schematic starts at y=%s with height %s", y, schematic.heightY()));
                    logDebug(String.format("Selection starts at y=%s and ends at y=%s", minim.getAsInt(), maxim.getAsInt()));
                    logDebug(String.format("Considering relevant height %s - %s", startAtHeight, this.stopAtHeight));
                }
            }
        }

        this.waitedToPlace = 0;
        this.waitedToDry = 0;
        this.hotbarThatLacksIt = null;
        this.saidItsInTheBackpack = false;
        this.numRepeats = 0;
        this.mayBreakKept = false;
        this.noWayAround = 0;
        this.goesStraight = false;
        this.straightFor = null;
        this.finished = 0;
        this.hopeless = new Long2ObjectOpenHashMap<>();
        this.attempts.clear();
        this.built = 0;
        this.allStepsStay = false;
        this.climbsForTheLast = false;
        this.fewestSteps = Integer.MAX_VALUE;
        this.lookedOnceMore = false;
        this.ticksNothingBuilt = 0;
        this.newBefore = 0;
        this.ticksNothingNew = 0;
        this.fewestLeftWith = -1;
        this.hasShutStepsIn = false;
        this.ours.clear();
        this.furnacesToCome.clear();
        this.newFurnaces.clear();
        this.waysIn.clear();
        this.wentThrough.clear();
        this.noWaysIn.clear();
        this.noWayInWith = -1;
        this.noStepsInWith = -1;
        noWayToAllWith = -1;
        this.hangingLookedAt = -1;
        this.closesWayIn();
        this.forgetStands();
        this.stoodInVain = 0;
        this.waitedForOthers = 0;
        this.mayPretend = true;
        this.ticksPretending = 0;
        this.leftHoles = false;
        this.saidItWouldNotStay = false;
        this.saidItLeavesOne = false;
        this.forgetWater();
        this.forgetFooting();
        this.cameFrom = null;
        this.observedCompleted = new LongOpenHashSet();
        this.opened.clear(); // the one before may not be over
        this.smallChests.clear();
        forgetUndone();
        this.incorrectPositions = null;
    }

    private void forgetStands() {
        turned.clear();
        turnedAt.clear();
        standsInVain.clear();
    }

    private static int layerHeight() {
        return Math.max(1, Baritone.settings().layerHeight.value); // layers of nothing would never get anywhere
    }

    private void forgetUndone() {
        closesGaps = false;
        digsFor.clear();
        undone.clear();
        closesUpThere.clear();
        turnedRoundTo.clear();
        seesThrough = null;
        bent.clear();
        bentNow.clear();
        unturned.clear();
        opened.replaceAll((pos, clicks) -> 0);
        setBehindUs.clear();
        behindUs = null;
        setsWhatOpens = false;
        undoneTooOften = new LongOpenHashSet();
        laidWrong = new LongOpenHashSet();
        noWayRound = 0;
        ticksWithoutPath = 0;
        wrong.clear();
        changed.clear();
        comesBack = new Long2IntOpenHashMap();
        cameBack.clear();
        stepsCameBack = 0;
        stepsNoted = 0;
        stepsWait = true;
        leftForLater.clear();
        everRight.clear();
        newOnes = 0;
        leastLeftWith = -1;
        whyClosesUp = null;
        brokenOther = 0;
        brokenGround = 0;
        getsOn();
    }

    public void resume() {
        attempts.clear();
        waysIn.clear();
        wentThrough.clear();
        noWaysIn.clear();
        noWayInWith = -1;
        hangingLookedAt = -1;
        noStepsInWith = -1;
        noWayToAllWith = -1;
        closesWayIn();
        forgetUndone();
        mayPretend = true;
        hotbarThatLacksIt = null;
        saidItsInTheBackpack = false;
        paused = false;
        stopsTakingDown();
        givesUpWith = null;
        stepsStay = true;
        takesBack = false;
        lackedBefore = Integer.MAX_VALUE;
        death.forget(); // whoever says so knows of it
    }

    public void pause() {
        paused = true;
    }

    @Override
    public boolean isPaused() {
        return paused;
    }

    public boolean isWaitingForTheHotbar() {
        return hotbarThatLacksIt != null;
    }

    @Override
    public boolean build(String name, File schematic, Vec3i origin) {
        Optional<ISchematicFormat> format = SchematicSystem.INSTANCE.getByFile(schematic);
        if (!format.isPresent()) {
            return false;
        }
        IStaticSchematic parsed;
        try {
            parsed = format.get().parse(new FileInputStream(schematic));
        } catch (Exception e) {
            e.printStackTrace();
            logDirect("Can't read " + schematic.getName() + ": " + (e.getMessage() == null ? e : e.getMessage()));
            return false;
        }
        build(name, applyMapArt(parsed), origin, false, Baritone.settings().buildOnlySelection.value);
        return true;
    }

    private ISchematic applyMapArt(IStaticSchematic parsed) {
        return Baritone.settings().mapArtMode.value ? new MapArtSchematic(parsed) : parsed;
    }

    @Override
    public void buildOpenSchematic() {
        if (SchematicaHelper.isSchematicaPresent()) {
            Optional<Tuple<IStaticSchematic, BlockPos>> schematic = SchematicaHelper.getOpenSchematic();
            if (schematic.isPresent()) {
                IStaticSchematic raw = schematic.get().getA();
                BlockPos origin = schematic.get().getB();
                build(raw.toString(), applyMapArt(raw), origin, false, Baritone.settings().buildOnlySelection.value);
            } else {
                logDirect("No schematic currently open");
            }
        } else {
            logDirect("Schematica is not present");
        }
    }

    @Override
    public void buildOpenLitematic(int i) {
        if (LitematicaHelper.isLitematicaPresent()) {
            //if java.lang.NoSuchMethodError is thrown see comment in SchematicPlacementManager
            if (LitematicaHelper.hasLoadedSchematic(i)) {
                Tuple<IStaticSchematic, Vec3i> schematic = LitematicaHelper.getSchematic(i);
                Vec3i correctedOrigin = schematic.getB();
                build(schematic.getA().toString(), applyMapArt(schematic.getA()), correctedOrigin, false, Baritone.settings().buildOnlySelection.value);
            } else {
                logDirect(String.format("List of placements has no entry %s", i + 1));
            }
        } else {
            logDirect("Litematica is not present");
        }
    }

    public void clearArea(BlockPos corner1, BlockPos corner2) {
        BlockPos origin = new BlockPos(Math.min(corner1.getX(), corner2.getX()), Math.min(corner1.getY(), corner2.getY()), Math.min(corner1.getZ(), corner2.getZ()));
        int widthX = Math.abs(corner1.getX() - corner2.getX()) + 1;
        int heightY = Math.abs(corner1.getY() - corner2.getY()) + 1;
        int lengthZ = Math.abs(corner1.getZ() - corner2.getZ()) + 1;
        buildInPlace("clear area", new FillSchematic(widthX, heightY, lengthZ, Blocks.AIR.defaultBlockState()), origin);
    }

    @Override
    public List<BlockState> getApproxPlaceable() {
        return new ArrayList<>(approxPlaceable);
    }

    @Override
    public boolean isActive() {
        return schematic != null;
    }

    /**
     * Whether what it climbs on is also something that it builds with. What the plan has nothing of goes first then
     */
    public boolean isInThePlan(Item item) {
        if (climbedOnInThePlan == null) {
            climbedOnInThePlan = new HashSet<>();
            ISchematic whole = realSchematic != null ? realSchematic : schematic;
            List<Item> toClimbOn = Baritone.settings().acceptableThrowawayItems.value;
            if (whole instanceof SwarmPlan) {
                toClimbOn.stream().filter(((SwarmPlan) whole)::isInThePlan).forEach(climbedOnInThePlan::add);
            } else if (whole != null && (long) whole.widthX() * whole.heightY() * whole.lengthZ() <= MOST_TO_LOOK_THROUGH) {
                BlockState air = Blocks.AIR.defaultBlockState();
                for (int y = 0; y < whole.heightY(); y++) {
                    for (int z = 0; z < whole.lengthZ(); z++) {
                        for (int x = 0; x < whole.widthX(); x++) {
                            if (whole.inSchematic(x, y, z, air)) {
                                Item there = whole.desiredState(x, y, z, air, Collections.emptyList()).getBlock().asItem();
                                if (toClimbOn.contains(there)) {
                                    climbedOnInThePlan.add(there);
                                }
                            }
                        }
                    }
                }
            }
        }
        return climbedOnInThePlan.contains(item);
    }

    public BlockState placeAt(int x, int y, int z, BlockState current) {
        if (!isActive()) {
            return null;
        }
        if (!schematic.inSchematic(x - origin.getX(), y - origin.getY(), z - origin.getZ(), current)) {
            return null;
        }
        BlockState state = schematic.desiredState(x - origin.getX(), y - origin.getY(), z - origin.getZ(), current, this.approxPlaceable);
        if (state.getBlock() instanceof AirBlock || wouldFallWrong(baritone.bsi, schematic, origin, x, y, z, state)) {
            return null;
        }
        return state;
    }

    /**
     * Whether it's sand or the like and would fall to where the build wants something else, or out of the world. It would
     * only be dug out and dropped again, as long as there is any, so it has to wait for what goes below it
     */
    private boolean wouldFallWrong(BlockStateInterface bsi, ISchematic schematic, Vec3i origin, int x, int y, int z, BlockState state) {
        if (!(state.getBlock() instanceof FallingBlock) || !bsi.worldContainsLoadedChunk(x, z)) {
            return false;
        }
        for (int below = y - 1; below >= bsi.minY; below--) {
            BlockState there = bsi.get0(x, below, z);
            if (!(there.getBlock() instanceof AirBlock) && !there.canBeReplaced()) { // the game also asks for liquids and fire, which are replaceable
                return false; // that's what it lands on
            }
            if (schematic.inSchematic(x - origin.getX(), below - origin.getY(), z - origin.getZ(), there)
                    && !valid(state, schematic.desiredState(x - origin.getX(), below - origin.getY(), z - origin.getZ(), there, approxPlaceable), false)) {
                return true;
            }
        }
        return true;
    }

    private boolean mayBreak(BuilderCalculationContext bcc, BlockState state) {
        Block block = state.getBlock();
        return !bcc.breaksNothing
                && (Baritone.settings().allowBreak.value || Baritone.settings().allowBreakAnyway.value.contains(block))
                && !Baritone.settings().blocksToDisallowBreaking.value.contains(block)
                // bedrock and the like, which creative mode does break
                && (state.getDestroySpeed(bcc.world, BlockPos.ZERO) >= 0 || ctx.playerController().getGameType().isCreative());
    }

    /**
     * Whether a block can just be put there. Grass and a layer of snow are gone then, whether we may break them or not
     */
    private boolean makesWay(BuilderCalculationContext bcc, int x, int y, int z, BlockState state) {
        return state.getBlock() instanceof AirBlock
                || MovementHelper.isReplaceable(x, y, z, state, bcc.bsi) && state.getDestroySpeed(bcc.world, BlockPos.ZERO) >= 0;
    }

    /**
     * A torch in the bag is also one for the wall. Which of the two it gets to be is up to where it's placed
     */
    private boolean carries(Block block) {
        return carried.contains(block) || carried.contains(Block.byItem(block.asItem()));
    }

    /**
     * A rail that lies beside the end of another track turns to it as soon as it's there. We'd take it out and place it
     * again for ever, so after a few times it stays as it is
     */
    private boolean staysBent(int x, int y, int z, BlockState current, BlockState desired) {
        return isBent(current, desired) && bent.get(BetterBlockPos.longHash(x, y, z)) >= UNDONE_TOO_OFTEN;
    }

    private static boolean isBent(BlockState current, BlockState desired) {
        return desired.getBlock() instanceof BaseRailBlock && current.getBlock() == desired.getBlock();
    }

    static RailShape railShape(BlockState rail) {
        return rail.getValue(((BaseRailBlock) rail.getBlock()).getShapeProperty());
    }

    static List<BlockPos> endsOf(RailShape shape, BlockPos pos) {
        switch (shape) {
            case NORTH_SOUTH:
                return ImmutableList.of(pos.north(), pos.south());
            case EAST_WEST:
                return ImmutableList.of(pos.east(), pos.west());
            case ASCENDING_EAST:
                return ImmutableList.of(pos.east().above(), pos.west());
            case ASCENDING_WEST:
                return ImmutableList.of(pos.west().above(), pos.east());
            case ASCENDING_NORTH:
                return ImmutableList.of(pos.north().above(), pos.south());
            case ASCENDING_SOUTH:
                return ImmutableList.of(pos.south().above(), pos.north());
            case SOUTH_EAST:
                return ImmutableList.of(pos.south(), pos.east());
            case SOUTH_WEST:
                return ImmutableList.of(pos.south(), pos.west());
            case NORTH_WEST:
                return ImmutableList.of(pos.north(), pos.west());
            default:
                return ImmutableList.of(pos.north(), pos.east());
        }
    }

    /**
     * Whether there is a rail at both ends of this one, each the way it should be, so that this one would have turned by now
     */
    private boolean hasBothEnds(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        for (BlockPos end : endsOf(railShape(desired), pos)) {
            BlockPos there = bcc.bsi.get0(end).getBlock() instanceof BaseRailBlock ? end : end.below(); // that one comes up to us
            BlockState rail = bcc.bsi.get0(there);
            if (!(rail.getBlock() instanceof BaseRailBlock) || !bcc.bsi.worldContainsLoadedChunk(there.getX(), there.getZ())) {
                return false;
            }
            BlockState wanted = partOf != null ? partOf.planned(there.getX(), there.getY(), there.getZ(), rail) // the other end may be in somebody else's part
                    : bcc.getSchematic(there.getX(), there.getY(), there.getZ(), rail);
            if (wanted != null && !valid(rail, wanted, false)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Out of the hand every rail is flat, and those round a corner or up a slope turn once there's one at both of their
     * ends. Until then any way is right. If it still lies wrong after that, laying it once more turns it to the others
     */
    private boolean isRight(BuilderCalculationContext bcc, int x, int y, int z, BlockState current, BlockState desired) {
        if (!valid(current, desired, false)) {
            unturned.remove(BetterBlockPos.longHash(x, y, z)); // the next one there gets its time to turn as well
            return false;
        }
        if (desired == null || !(desired.getBlock() instanceof BaseRailBlock)) {
            return true;
        }
        long hash = BetterBlockPos.longHash(x, y, z);
        if (current.getBlock() != desired.getBlock() || railShape(current) == railShape(desired) || Baritone.settings().buildIgnoreExisting.value
                || Baritone.settings().buildIgnoreProperties.value.contains("shape") || !hasBothEnds(bcc, new BlockPos(x, y, z), desired)) {
            unturned.remove(hash);
            return true;
        }
        unturned.putIfAbsent(hash, turnedTicks);
        return turnedTicks - unturned.get(hash) < TICKS_TO_TURN;
    }

    private boolean waitsForItsTurn() {
        return unturned.values().intStream().anyMatch(since -> turnedTicks - since < TICKS_TO_TURN);
    }

    /**
     * What makes way is still in the way of where we'd click, so where a block of ours goes it may be broken in any case
     */
    private boolean mayBreakFor(BuilderCalculationContext bcc, int x, int y, int z, BlockState state, BlockState desired) {
        return !staysBent(x, y, z, state, desired) && (mayBreak(bcc, state) || carries(desired.getBlock()) && makesWay(bcc, x, y, z, state));
    }

    private static boolean isOutsideWorld(BuilderCalculationContext bcc, int y) {
        return y < bcc.bsi.minY || y > bcc.bsi.maxY;
    }

    /**
     * Whether there is nothing we can do about a wrong position for now: we have no block to put there, or what's there
     * has to stay, or no block can be there. On the list it would only take up the room of one we can do something about.
     * Out of sight it's still what it was, or we'd walk back and forth between two of them
     */
    private boolean isHopeless(BuilderCalculationContext bcc, int x, int y, int z, BlockState current, BlockState desired) {
        if (isOutsideWorld(bcc, y)) {
            return true;
        }
        long hash = BetterBlockPos.longHash(x, y, z);
        BlockState there = bcc.bsi.worldContainsLoadedChunk(x, z) ? current : hopeless.get(hash);
        if (there != null && there.getBlock() instanceof AirBlock && hasNothingToHoldIt(bcc, new BlockPos(x, y, z), desired)) {
            hopeless.put(hash, there);
            return true;
        }
        if (there == null || !bcc.isPossiblyProtected(x, y, z) && (there.getBlock() instanceof LiquidBlock || (there.getBlock() instanceof AirBlock || isPartOf(there, desired) ? carries(desired.getBlock()) : mayBreakFor(bcc, x, y, z, there, desired)))) {
            hopeless.remove(hash);
            return false;
        }
        if (there.getBlock() instanceof AirBlock) {
            leftHoles = true;
        }
        hopeless.put(hash, there);
        return true;
    }

    /**
     * From top to bottom, the upper half of a door, a torch or sand would come before what it stands on. It pauses then, with
     * everything below still to build. So those come with the next layer
     */
    private LongOpenHashSet waitsForTheLayerBelow(ISchematic plan, int bottom) {
        if (!Baritone.settings().layerOrder.value || bottom <= 0) {
            return new LongOpenHashSet();
        }
        if (waitsForBelow != null && waitsAt == ~bottom && waitsIn == plan) {
            return waitsForBelow;
        }
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        LongOpenHashSet waits = new LongOpenHashSet();
        for (int x = 0; x < plan.widthX(); x++) {
            for (int z = 0; z < plan.lengthZ(); z++) {
                // and what stands on one of those, up to the first that doesn't
                for (int y = bottom; y < plan.heightY() && hasNoStand(bsi, plan, x, y, z, bottom); y++) {
                    waits.add(BetterBlockPos.longHash(x, y, z));
                }
            }
        }
        waitsForBelow = waits;
        waitsAt = ~bottom; // the other way it's the highest one, as it is
        waitsIn = plan;
        return waits;
    }

    /**
     * From bottom to top, a door needs room for its upper half too. In a hill there was still dirt in it, which was to go only
     * with the next layer
     */
    private LongOpenHashSet comesWithTheLayerBelow(ISchematic plan, int top) {
        if (Baritone.settings().layerOrder.value || top < 0 || top + 1 >= plan.heightY()) {
            return new LongOpenHashSet();
        }
        if (waitsForBelow != null && waitsAt == top && waitsIn == plan) {
            return waitsForBelow;
        }
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        LongOpenHashSet along = new LongOpenHashSet();
        for (int x = 0; x < plan.widthX(); x++) {
            for (int z = 0; z < plan.lengthZ(); z++) {
                BlockState lower = desiredAt(bsi, plan, x, top, z);
                BlockState upper = lower == null || !isHalf(lower, DoubleBlockHalf.LOWER) ? null : desiredAt(bsi, plan, x, top + 1, z);
                if (upper != null && upper.getBlock() == lower.getBlock() && isHalf(upper, DoubleBlockHalf.UPPER)) {
                    along.add(BetterBlockPos.longHash(x, top + 1, z));
                }
            }
        }
        waitsForBelow = along;
        waitsAt = top;
        waitsIn = plan;
        return along;
    }

    private static boolean isHalf(BlockState state, DoubleBlockHalf half) {
        return state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == half;
    }

    private BlockState desiredAt(BlockStateInterface bsi, ISchematic plan, int x, int y, int z) {
        BlockPos pos = new BlockPos(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
        BlockState current = bsi.get0(pos);
        return plan.inSchematic(x, y, z, current) ? plan.desiredState(x, y, z, current, approxPlaceable) : null;
    }

    private boolean hasNoStand(BlockStateInterface bsi, ISchematic plan, int x, int y, int z, int bottom) {
        BlockPos pos = new BlockPos(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
        BlockState desired = desiredAt(bsi, plan, x, y, z);
        if (desired != null && !bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ())) {
            return isHalf(desired, DoubleBlockHalf.UPPER) || !desired.canOcclude() && y == bottom && !(desired.getBlock() instanceof AirBlock);
        }
        if (y == bottom && desired != null && (isHalf(desired, DoubleBlockHalf.LOWER) || whatHolds(desired) == Direction.DOWN)) { // dirt holds a door too, until the next layer digs it out
            BlockState under = desiredAt(bsi, plan, x, y - 1, z);
            if (under != null && !(under.getBlock() instanceof AirBlock) && under.getBlock() != bsi.get0(pos.below()).getBlock()) {
                return true;
            }
        }
        return desired != null && !(desired.getBlock() instanceof AirBlock) && (!desired.canSurvive(ctx.world(), pos)
                || desired.getBlock() instanceof FallingBlock && FallingBlock.isFree(bsi.get0(pos.below())));
    }

    // where the only block is that keeps it from falling off, for some of those that do
    private static Direction whatHolds(BlockState state) {
        if (state.getBlock() instanceof LanternBlock) {
            return state.getValue(LanternBlock.HANGING) ? Direction.UP : Direction.DOWN;
        }
        return state.getBlock() instanceof CarpetBlock || state.getBlock() instanceof BaseTorchBlock && !state.hasProperty(HorizontalDirectionalBlock.FACING) ? Direction.DOWN : null;
    }

    /**
     * Whether it would fall off with everything around it as it should be, like a lantern on top of another one. Only a
     * command can put it there
     */
    private static boolean hasNothingToHoldIt(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        boolean hangs = desired.getBlock() instanceof LanternBlock && desired.getValue(LanternBlock.HANGING);
        boolean isCarpet = desired.getBlock() instanceof CarpetBlock;
        boolean isDoor = desired.getBlock() instanceof DoorBlock;
        if (isDoor && isHalf(desired, DoubleBlockHalf.UPPER)) {
            BlockState lower = bcc.getSchematic(pos.getX(), pos.getY() - 1, pos.getZ(), bcc.bsi.get0(pos.below()));
            return lower != null && lower.getBlock() == desired.getBlock() && isHalf(lower, DoubleBlockHalf.LOWER) && hasNothingToHoldIt(bcc, pos.below(), lower);
        }
        Direction from = isDoor ? Direction.DOWN : whatHolds(desired);
        if (from == null) {
            return false;
        }
        BlockPos holder = pos.relative(from);
        BlockState there = bcc.bsi.get0(holder);
        BlockState wanted = bcc.getSchematic(holder.getX(), holder.getY(), holder.getZ(), there);
        if (wanted == null) { // he doesn't put anything there, and over a lake nothing else would build then either
            return bcc.bsi.worldContainsLoadedChunk(holder.getX(), holder.getZ()) && (there.getBlock() instanceof AirBlock || !isCarpet && there.getBlock() instanceof LiquidBlock); // a carpet does lie on water
        }
        if (!(there.getBlock() instanceof AirBlock) && valid(there, wanted, false)) {
            wanted = there; // buildIgnoreExisting and the like leave that as it is
        }
        return isCarpet ? wanted.getBlock() instanceof AirBlock || hasNothingToHoldIt(bcc, holder, wanted)
                : !wanted.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, hangs ? Direction.DOWN : Direction.UP, isDoor ? SupportType.FULL : SupportType.CENTER);
    }

    private boolean hangsFromTheNextLayer(int x, int y, int z, BlockState desired) {
        if (!inLayers() || realSchematic == null || whatHolds(desired) != Direction.UP || layer * layerHeight() >= stopAtHeight) {
            return false;
        }
        BlockState holder = desiredAt(new BlockStateInterface(ctx), realSchematic, x - origin.getX(), y + 1 - origin.getY(), z - origin.getZ());
        return holder != null && !(holder.getBlock() instanceof AirBlock);
    }

    /**
     * Whether there is still water beside or above it that has to go too. It would only run back in here, so fill that in
     * first. Without anything to fill it with, there's nothing to wait for
     */
    private boolean waterFirst(BuilderCalculationContext bcc, int x, int y, int z) {
        if (!bcc.hasThrowaway) {
            return false;
        }
        for (Direction side : Direction.values()) {
            if (side == Direction.DOWN) {
                continue;
            }
            if (isToBeFilled(bcc, x + side.getStepX(), y + side.getStepY(), z + side.getStepZ())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Water gets filled in from the top down, standing on what is above it. Below a dam that's no way in: the dam stays, and
     * with it gone there would be more water. So this has to be filled in from the side, and from the bottom up, because it
     * takes something to click on
     */
    private boolean isUnderDam(BuilderCalculationContext bcc, int x, int y, int z) {
        if (dams.isEmpty() || !isToBeFilled(bcc, x, y, z) || isToBeFilled(bcc, x, y - 1, z)) {
            return false;
        }
        int up = y + 1;
        while (isToBeFilled(bcc, x, up, z)) {
            up++;
        }
        return isDam(dams, x, up, z, bcc.bsi.get0(x, up, z));
    }

    /**
     * Whether we stand right in front of the last block between us and water under a dam, so that we can fill that in as soon
     * as this is gone. From further away it would run all over the place first, and there's no walking through that
     */
    private boolean opensWayUnderDam(BuilderCalculationContext bcc, BetterBlockPos feet, int x, int y, int z) {
        return y == feet.y && Math.abs(x - feet.x) + Math.abs(z - feet.z) == 1 && isUnderDam(bcc, 2 * x - feet.x, y, 2 * z - feet.z);
    }

    /**
     * Whether something stands on water that has yet to be filled in, and has to go for that
     */
    private boolean isLid(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return MovementHelper.isBlockNormalCube(bcc.bsi.get0(pos)) && isToBeFilled(bcc, pos.x, pos.y - 1, pos.z);
    }

    private boolean isOpenOnTop(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return isToBeFilled(bcc, pos.x, pos.y, pos.z) && !isToBeFilled(bcc, pos.x, pos.y + 1, pos.z) && !MovementHelper.isBlockNormalCube(bcc.bsi.get0(pos.above()));
    }

    /**
     * Whether that one goes from above. There's no ground below it to climb down to, so it's that where there's no other way
     */
    private boolean opensFromAbove(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return isLid(bcc, pos) && (mayBreakKept || isPit(bcc, pos.x, pos.y - 1, pos.z)) && !isSomebodyAt(pos); // or they'd fall in
    }

    /**
     * The same hole once it's filled in. If we went in there to dig that up again, we'd leave the next one behind to climb out
     */
    private boolean isBottomOfPit(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (dams.isEmpty() || !MovementHelper.isBlockNormalCube(bcc.bsi.get0(pos)) || !(bcc.bsi.get0(pos.above()).getBlock() instanceof AirBlock)) {
            return false;
        }
        boolean room = false;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos edge = pos.relative(side).above();
            if (!MovementHelper.isBlockNormalCube(bcc.bsi.get0(edge))) { // open below that it's still too low for us
                return false;
            }
            room |= isRoomForUs(bcc, edge.above());
        }
        return room;
    }

    /**
     * A hole with nothing but walls around it and water at the bottom, open or with a lid. In there we'd have no ground to jump
     * from and nothing to climb up on, so that's opened and filled in from the edge
     */
    private boolean isPit(BuilderCalculationContext bcc, int x, int y, int z) {
        if (!bcc.hasThrowaway) {
            return false;
        }
        while (isToBeFilled(bcc, x, y + 1, z)) {
            y++;
        }
        if (!isToBeFilled(bcc, x, y, z) || bcc.getSchematic(x, y + 1, z, bcc.bsi.get0(x, y + 1, z)) == null) {
            return false;
        }
        int walls = 0; // to click on. from any edge we see one of two
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (!MovementHelper.isBlockNormalCube(bcc.bsi.get0(x + side.getStepX(), y + 1, z + side.getStepZ()))) {
                return false;
            }
            walls += MovementHelper.isBlockNormalCube(bcc.bsi.get0(x + side.getStepX(), y, z + side.getStepZ())) ? 1 : 0;
        }
        return walls > 1 || isOnlyGroundToClickOn(bcc, x, y, z);
    }

    /**
     * With water all around it that stays. The ground can be seen from the edge
     */
    private boolean isOnlyGroundToClickOn(BuilderCalculationContext bcc, int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (isToBeFilled(bcc, x + side.getStepX(), y, z + side.getStepZ())) {
                return false;
            }
        }
        int bottom = y;
        while (y - bottom < MAX_DEPTH_FROM_THE_EDGE && isToBeFilled(bcc, x, bottom - 1, z)) {
            bottom--;
        }
        return y + 2 - bottom <= MAX_DEPTH_FROM_THE_EDGE && canBeClicked(bcc.bsi, new BlockPos(x, bottom - 1, z));
    }

    /**
     * Where to stand for {@link #opensWayUnderDam}, or beside the water when there is nothing in between
     */
    private List<Goal> goalsUnderDam(BuilderCalculationContext bcc, BetterBlockPos pos) {
        List<Goal> goals = new ArrayList<>();
        List<Goal> digging = new ArrayList<>(); // to where there is ground now
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos beside = pos.relative(side);
            BlockState there = bcc.bsi.get0(beside);
            if (there.getFluidState().isSource()) {
                continue; // that's the water outside, or the next one to fill in
            }
            if (there.getBlock() instanceof AirBlock || there.getBlock() instanceof LiquidBlock) {
                goals.add(new GoalBlock(beside));
                goals.add(new GoalBlock(beside.relative(side)));
                continue;
            }
            BlockState desired = bcc.getSchematic(beside.x, beside.y, beside.z, there);
            if (desired != null && !valid(there, desired, false)) { // a wall of ours that stands there already is no way in
                BetterBlockPos stand = beside.relative(side);
                boolean room = MovementHelper.canWalkThrough(bcc.bsi, stand.x, stand.y, stand.z) && MovementHelper.canWalkThrough(bcc.bsi, stand.x, stand.y + 1, stand.z);
                (room ? goals : digging).add(new GoalBlock(stand));
            }
        }
        return goals.isEmpty() ? digging : goals;
    }

    // with a throwaway that we take out again later. a block of ours goes right into the water, and stays
    private static boolean isToBeFilled(BuilderCalculationContext bcc, int x, int y, int z) {
        BlockState there = bcc.bsi.get0(x, y, z);
        if (!(there.getBlock() instanceof LiquidBlock) || !there.getFluidState().isSource() || bcc.isPossiblyProtected(x, y, z)) {
            return false;
        }
        BlockState desired = bcc.getSchematic(x, y, z, there);
        return desired != null && desired.getBlock() instanceof AirBlock && !valid(there, desired, false);
    }

    // and what a block of ours goes right into, that doesn't have to be turned some way
    private boolean goesIntoWater(BuilderCalculationContext bcc, int x, int y, int z) {
        BlockState there = bcc.bsi.get0(x, y, z);
        if (!MovementHelper.isWater(there) || !(there.getBlock() instanceof LiquidBlock) || !there.getFluidState().isSource() && MovementHelper.possiblyFlowing(there) || bcc.isPossiblyProtected(x, y, z)) {
            return false;
        }
        BlockState desired = bcc.getSchematic(x, y, z, there);
        return desired != null && !valid(there, desired, false) && MovementHelper.isBlockNormalCube(desired) && !isTurned(desired) && carries(desired.getBlock());
    }

    /**
     * Where blocks of ours go into water, one above the other. With the top one there first nothing gets to those below it any
     * more, and down there we'd drown. So they go in from the bottom up, from the edge of a block beside them. In the middle
     * of what's built already there's only the way in from above, and we'd close that behind us to get out again. That holds
     * as well when we've broken one of the blocks around it on our way there
     *
     * @return The lowest one, or {@code null} if that can't be done here
     */
    private BetterBlockPos bottomOfColumn(BuilderCalculationContext bcc, int x, int y, int z) {
        if (!goesIntoWater(bcc, x, y, z)) {
            return null;
        }
        int top = topOfColumn(bcc, x, y, z);
        int bottom = y;
        while (top - bottom < MAX_DEPTH_FROM_THE_EDGE && goesIntoWater(bcc, x, bottom - 1, z)) {
            bottom--;
        }
        return top - bottom < MAX_DEPTH_FROM_THE_EDGE && bcc.bsi.get0(x, top + 1, z).getBlock() instanceof AirBlock && canBeClicked(bcc.bsi, new BlockPos(x, bottom - 1, z))
                && isOpenBeside(bcc, new BetterBlockPos(x, top + 1, z)) ? new BetterBlockPos(x, bottom, z) : null;
    }

    private boolean isOpenBeside(BuilderCalculationContext bcc, BetterBlockPos pos) {
        boolean open = false;
        boolean built = false;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos beside = pos.relative(side);
            BlockState there = bcc.bsi.get0(beside);
            BlockState desired = bcc.getSchematic(beside.x, beside.y, beside.z, there);
            if (MovementHelper.canWalkThrough(bcc.bsi, beside.x, beside.y, beside.z)) {
                if (desired == null || desired.getBlock() instanceof AirBlock) {
                    return true; // and it stays that way
                }
                open = true;
            } else if (desired != null && valid(there, desired, false)) {
                built = true;
            }
        }
        return open && !built;
    }

    private int topOfColumn(BuilderCalculationContext bcc, int x, int y, int z) {
        int top = y;
        while (top - y < MAX_DEPTH_FROM_THE_EDGE && goesIntoWater(bcc, x, top + 1, z)) {
            top++;
        }
        return top;
    }

    private boolean closesWater(BuilderCalculationContext bcc, int x, int y, int z) {
        return closesColumn(bcc, x, y, z) || closesStream(bcc, x, y, z);
    }

    /**
     * With that there, nobody gets to where a stream runs through below it any more. We don't walk in running water, so that
     * is filled in from above. It may still dry up as well
     */
    private boolean closesStream(BuilderCalculationContext bcc, int x, int y, int z) {
        BlockState below = bcc.bsi.get0(x, y - 1, z);
        if (part || !(below.getBlock() instanceof LiquidBlock) || !MovementHelper.isWater(below) || below.getFluidState().isSource() || !MovementHelper.possiblyFlowing(below) || !(bcc.bsi.get0(x, y, z).getBlock() instanceof AirBlock)) {
            return false;
        }
        BlockState desired = bcc.getSchematic(x, y - 1, z, below);
        return desired != null && carries(desired.getBlock()) && containsBlockState(approxPlaceable, desired) && !gaveUpOn(new BetterBlockPos(x, y - 1, z));
    }

    private boolean closesColumn(BuilderCalculationContext bcc, int x, int y, int z) {
        BetterBlockPos bottom = bottomOfColumn(bcc, x, bcc.bsi.get0(x, y, z).getBlock() instanceof AirBlock ? y - 1 : y, z);
        return bottom != null && bottom.y < y;
    }

    /**
     * Where to stand to fill in such a column, on all sides of it where there's ground or we may put some
     */
    private List<BetterBlockPos> standsBesideColumn(BuilderCalculationContext bcc, BetterBlockPos bottom) {
        List<BetterBlockPos> stands = new ArrayList<>();
        int top = topOfColumn(bcc, bottom.x, bottom.y, bottom.z);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = top + 1; y <= bottom.y + MAX_DEPTH_FROM_THE_EDGE && bcc.bsi.get0(bottom.x, y, bottom.z).getBlock() instanceof AirBlock; y++) {
                BetterBlockPos stand = new BetterBlockPos(bottom.x + side.getStepX(), y, bottom.z + side.getStepZ());
                if (MovementHelper.canWalkThrough(bcc.bsi, stand.x, y, stand.z) && MovementHelper.canWalkThrough(bcc.bsi, stand.x, y + 1, stand.z)) {
                    if (!MovementHelper.isLiquid(bcc.bsi.get0(stand)) && !standsInVain.contains(stand) && !closesColumn(bcc, stand.x, y - 1, stand.z)) {
                        stands.add(stand);
                    }
                    break;
                }
            }
        }
        return stands;
    }

    /**
     * The column or the pit beside us that we've come for. From the middle of the block we stand on, that is in the way of
     * its bottom
     */
    private Optional<BetterBlockPos> columnBeside(BuilderCalculationContext bcc, BetterBlockPos feet) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int down = 1; down < MAX_DEPTH_FROM_THE_EDGE; down++) {
                BetterBlockPos bottom = bottomOfColumn(bcc, feet.x + side.getStepX(), feet.y - down, feet.z + side.getStepZ());
                if (bottom != null && closesColumn(bcc, bottom.x, bottom.y + 1, bottom.z) && standsBesideColumn(bcc, bottom).contains(feet)) {
                    return Optional.of(bottom);
                }
            }
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (isPit(bcc, feet.x + side.getStepX(), feet.y - 2, feet.z + side.getStepZ())) {
                return Optional.of(new BetterBlockPos(feet.x + side.getStepX(), feet.y - 2, feet.z + side.getStepZ()));
            }
        }
        return Optional.empty();
    }

    /**
     * Where the area ends in the middle of still water, what we take out again after filling it in is full of water right
     * away: that comes from outside, and there is no end to it. So what we've filled in next to that stays
     *
     * @return Whether that has just happened here
     */
    private boolean becomesDam(BuilderCalculationContext bcc, int x, int y, int z, BlockState current, BlockState desired) {
        if (part || !(desired.getBlock() instanceof AirBlock)) {
            return false; // what's outside of our part of it may be for somebody else to fill in
        }
        long pos = BlockPos.asLong(x, y, z);
        if (current.getBlock() instanceof LiquidBlock) {
            if (current.getFluidState().isSource() && !valid(current, desired, false)) {
                wet.add(pos);
            }
        } else if (!(current.getBlock() instanceof AirBlock) && (wet.remove(pos) ? isHeldBack(bcc, x, y, z) : holdsBackTheLake(bcc, x, y, z, current, desired) || isShutOff(bcc, x, y, z))) {
            LongOpenHashSet more = new LongOpenHashSet(dams);
            more.add(pos);
            // we only fill in from above, and what's below a dam has just lost its way in. so that stays water
            for (int below = y - 1; isToBeFilled(bcc, x, below, z); below--) {
                more.add(BlockPos.asLong(x, below, z));
            }
            dams = more;
            return true;
        }
        return false;
    }

    /**
     * The same goes for the ground that is already there: with that gone, water from beyond the edge, or from below a dam, runs
     * into all that we've dug out, and there's nothing to be done about it any more
     */
    private boolean holdsBackTheLake(BuilderCalculationContext bcc, int x, int y, int z, BlockState current, BlockState desired) {
        for (Direction side : Direction.values()) {
            int sideX = x + side.getStepX();
            int sideY = y + side.getStepY();
            int sideZ = z + side.getStepZ();
            BlockState there = bcc.bsi.get0(sideX, sideY, sideZ);
            if (side != Direction.DOWN && there.getFluidState().isSource() && (bcc.isBeyondTheEdge(sideX, sideY, sideZ) || isDam(dams, sideX, sideY, sideZ, there))
                    && !valid(there.getFluidState().createLegacyBlock(), desired, false)) {
                return MovementHelper.isBlockNormalCube(current); // water runs through anything else
            }
        }
        return false;
    }

    /**
     * Rock with nothing but dams and the lake around it. There's no way to that without opening one of them
     */
    private boolean isShutOff(BuilderCalculationContext bcc, int x, int y, int z) {
        if (dams.isEmpty()) {
            return false;
        }
        boolean behindDams = false;
        for (Direction side : Direction.values()) {
            int sideX = x + side.getStepX();
            int sideY = y + side.getStepY();
            int sideZ = z + side.getStepZ();
            BlockState there = bcc.bsi.get0(sideX, sideY, sideZ);
            boolean isDam = isDam(dams, sideX, sideY, sideZ, there);
            if (!isDam && !(bcc.isBeyondTheEdge(sideX, sideY, sideZ) && (there.getFluidState().isSource() || !(there.getBlock() instanceof AirBlock) && MovementHelper.avoidBreaking(bcc.bsi, sideX, sideY, sideZ, there)))) {
                return false;
            }
            behindDams |= isDam;
        }
        return behindDams;
    }

    /**
     * Whether there's still water beside or above it that nobody is going to fill in
     */
    private static boolean isHeldBack(BuilderCalculationContext bcc, int x, int y, int z) {
        for (Direction side : Direction.values()) {
            int sideX = x + side.getStepX();
            int sideY = y + side.getStepY();
            int sideZ = z + side.getStepZ();
            if (side != Direction.DOWN && bcc.bsi.get0(sideX, sideY, sideZ).getFluidState().isSource() && !isToBeFilled(bcc, sideX, sideY, sideZ)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether that's one of them, or still the water that it stands on
     */
    private static boolean isDam(LongOpenHashSet dams, int x, int y, int z, BlockState current) {
        return !dams.isEmpty() && dams.contains(BlockPos.asLong(x, y, z)) && !(current.getBlock() instanceof AirBlock)
                && (!(current.getBlock() instanceof LiquidBlock) || dams.contains(BlockPos.asLong(x, y + 1, z)));
    }

    private void forgetWater() {
        wet.clear();
        wentBackTo.clear();
        staysWet.clear();
        dams = new LongOpenHashSet();
    }

    /**
     * When everything else is done: a dam with no water behind it, for example because somebody has drained it, can go. Out
     * of sight that's as we've last seen it, so go back there once and look
     *
     * @return Whether there is more to do now
     */
    private boolean takeOutDryDams(BuilderCalculationContext bcc) {
        LongOpenHashSet needed = new LongOpenHashSet(dams);
        needed.removeIf((long there) -> {
            BlockPos pos = BlockPos.of(there);
            boolean isDry = !isHeldBack(bcc, pos.getX(), pos.getY(), pos.getZ()) && !isShutOff(bcc, pos.getX(), pos.getY(), pos.getZ())
                    && !(bcc.bsi.get0(pos).getBlock() instanceof LiquidBlock); // for as long as the one above it is needed
            if (!isDry || bcc.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ())) {
                return isDry;
            }
            if (wentBackTo.add(there)) {
                wet.add(there); // if there's water after all, it becomes one again
                return true;
            }
            return false;
        });
        boolean less = needed.size() < dams.size();
        dams = needed;
        return less;
    }

    private Optional<Tuple<BetterBlockPos, Rotation>> toBreakNearPlayer(BuilderCalculationContext bcc) {
        BetterBlockPos center = ctx.playerFeet();
        BetterBlockPos pathStart = baritone.getPathingBehavior().pathStart();
        Tuple<BetterBlockPos, Rotation> whileSneaking = null;
        breaksSneaking = false;
        Optional<Tuple<BetterBlockPos, Rotation>> stepAbove = stepWeCameDownOn(bcc, center);
        if (stepAbove.isPresent()) {
            return stepAbove;
        }
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -2; dy <= 5; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    int x = center.x + dx;
                    int y = center.y + dy;
                    int z = center.z + dz;
                    if (dy == -1 && x == pathStart.x && z == pathStart.z) {
                        continue; // dont mine what we're supported by, but not directly standing on
                    }
                    if (dy == -2 && !isBottomOfPit(bcc, new BetterBlockPos(x, y, z))) {
                        continue;
                    }
                    if (dy == -1 && !Baritone.settings().breakFromAbove.value && (dx == 0 && dz == 0 || !opensFromAbove(bcc, new BetterBlockPos(x, y, z)))) {
                        continue;
                    }
                    BlockState desired = bcc.getSchematic(x, y, z, bcc.bsi.get0(x, y, z));
                    if (desired == null || leftForLater.contains(new BetterBlockPos(x, y, z))) {
                        continue; // irrelevant
                    }
                    BlockState curr = bcc.bsi.get0(x, y, z);
                    if (!(curr.getBlock() instanceof AirBlock) && !(curr.getBlock() == Blocks.WATER || curr.getBlock() == Blocks.LAVA) && !isRight(bcc, x, y, z, curr, desired) && !isPartOf(curr, desired) && mayBreakFor(bcc, x, y, z, curr, desired) && (!waterFirst(bcc, x, y, z) || opensWayUnderDam(bcc, center, x, y, z)) && !bcc.isPossiblyProtected(x, y, z) && !onlyOnesToClickOn.contains(BetterBlockPos.longHash(x, y, z))) {
                        BetterBlockPos pos = new BetterBlockPos(x, y, z);
                        if (staysForNow(bcc, pos, curr, desired) || keepsSteps && isStep(pos, curr, desired) || waitsForOneAbove(pos, curr, desired) || keepsFooting && isFooting(curr, desired) || holdsSomebody(pos)) {
                            continue;
                        }
                        Optional<Rotation> rot = RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance());
                        if (rot.isPresent()) {
                            return Optional.of(new Tuple<>(pos, rot.get()));
                        }
                        if (whileSneaking == null) {
                            rot = RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance(), true);
                            whileSneaking = rot.isPresent() ? new Tuple<>(pos, rot.get()) : null;
                        }
                    }
                }
            }
        }
        if (whileSneaking == null) {
            whileSneaking = stepBelow(bcc, center);
        }
        // on a bridge we sneak and see it, stop for it, stand up and don't see it any more, and so on for ever
        breaksSneaking = whileSneaking != null;
        return Optional.ofNullable(whileSneaking);
    }

    /**
     * It's no use for the way up, and later on there's nowhere to take it out from
     */
    private Optional<Tuple<BetterBlockPos, Rotation>> stepWeCameDownOn(BuilderCalculationContext bcc, BetterBlockPos feet) {
        stepsDown.removeIf(pos -> {
            BlockState there = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
            return desired == null ? !Baritone.settings().acceptableThrowawayItems.value.contains(there.getBlock().asItem()) : !isThrowawayInTheWay(there, desired);
        });
        return stepsDown.stream().filter(pos -> pos.y >= feet.y && pos.y <= feet.y + 3 && !onlyOnesToClickOn.contains(BetterBlockPos.longHash(pos)) && !bcc.isPossiblyProtected(pos.x, pos.y, pos.z)
                        && (bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) != null || footing.containsKey(pos) && !holdsSomething(bcc, pos))) // or it may be somebody's by now
                .map(pos -> new Tuple<>(pos, RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance()).orElse(null)))
                .filter(step -> step.getB() != null).findFirst();
    }

    /**
     * What somebody has stood on in a room that is about to be closed, from the edge of the hole above it. Going in there for
     * it takes another step to get out again
     */
    private Tuple<BetterBlockPos, Rotation> stepBelow(BuilderCalculationContext bcc, BetterBlockPos feet) {
        if (rooms == null && keepsSteps || !isAboveARoom(bcc, feet)) {
            return null;
        }
        BetterBlockPos holdsUs = baritone.getPathingBehavior().pathStart().below(); // a hair over the edge, and our feet are beside it
        for (int down = 1; down <= MAX_STEP_BELOW; down++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BetterBlockPos pos = new BetterBlockPos(feet.x + dx, feet.y - down, feet.z + dz);
                    if (dx == 0 && dz == 0 || pos.equals(holdsUs) || onlyOnesToClickOn.contains(BetterBlockPos.longHash(pos)) || !isStepToTakeOut(bcc, pos)) {
                        continue;
                    }
                    if (ctx.world().players().stream().anyMatch(player -> player.getBlockX() == pos.x && player.getBlockZ() == pos.z && player.getY() > pos.y)) {
                        continue; // that's the way out for somebody
                    }
                    Optional<Rotation> rot = RotationUtils.reachable(ctx, pos, ctx.playerController().getBlockReachDistance(), true);
                    if (rot.isPresent()) {
                        return new Tuple<>(pos, rot.get());
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether what lies below there may be a room and we're outside of it. Alone we don't know the rooms, but on top of a
     * wall that is right we aren't in one
     */
    private boolean isAboveARoom(BuilderCalculationContext bcc, BetterBlockPos feet) {
        if (rooms != null) {
            return !rooms.isInRoom(feet.x, feet.y, feet.z);
        }
        BlockState wall = bcc.bsi.get0(feet.below());
        BlockState desired = bcc.getSchematic(feet.x, feet.y - 1, feet.z, wall);
        return desired != null && !(desired.getBlock() instanceof AirBlock) && valid(wall, desired, false);
    }

    private boolean isStepToTakeOut(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        if (there.getBlock() instanceof AirBlock || there.getBlock() instanceof LiquidBlock || rooms != null && !rooms.isInRoom(pos.x, pos.y, pos.z)) {
            return false;
        }
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        if (rooms == null && !isStep(pos, there, desired) && hasRoomBeside(bcc, pos) && !holdsTheWayOut(bcc, pos)) {
            return false; // the first time it goes on the way
        }
        return desired != null && desired.getBlock() instanceof AirBlock && !valid(there, desired, false) && mayBreakFor(bcc, pos.x, pos.y, pos.z, there, desired) && !bcc.isPossiblyProtected(pos.x, pos.y, pos.z);
    }

    /**
     * Whether the only room beside it is down in a hole that he gets out of over that one. With it gone he'd be shut in
     */
    private boolean holdsTheWayOut(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (part || incorrectPositions.size() > MAX_LEFT_OVER || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
            return false;
        }
        BlockGetter without = with(cell -> cell.equals(pos) ? Blocks.AIR.defaultBlockState() : bcc.bsi.get0(cell));
        boolean hasRoom = false;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = pos.y - 1; y <= pos.y + 1; y++) {
                BetterBlockPos stand = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (isRoomForUs(bcc, stand) && MovementHelper.canWalkOn(bcc.bsi, stand.x, stand.y - 1, stand.z)) {
                    if (stand.y > pos.y || canWalkOut(bcc, stand, without)) {
                        return false; // on a level with its top that's no hole, but a walkway high up for instance
                    }
                    hasRoom = true;
                }
            }
        }
        return hasRoom;
    }

    /**
     * Where to stand outside to take that out from above. Empty if it isn't below a hole
     */
    private List<Goal> standsAbove(BuilderCalculationContext bcc, BetterBlockPos pos) {
        List<Goal> stands = new ArrayList<>();
        BetterBlockPos feet = ctx.playerFeet();
        if (rooms != null && rooms.isInRoom(feet.x, feet.y, feet.z) || !isStepToTakeOut(bcc, pos)) {
            return stands;
        }
        for (int up = 1; up <= MAX_STEP_BELOW && MovementHelper.fullyPassable(bcc, pos.x, pos.y + up, pos.z); up++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos stand = pos.offset(dx, up, dz);
                    if ((dx != 0 || dz != 0) && isAboveARoom(bcc, new BetterBlockPos(stand)) && !standsInVain.contains(stand)
                            && MovementHelper.canWalkOn(bcc.bsi, stand.getX(), stand.getY() - 1, stand.getZ())
                            && MovementHelper.canWalkThrough(bcc.bsi, stand.getX(), stand.getY(), stand.getZ()) && MovementHelper.canWalkThrough(bcc.bsi, stand.getX(), stand.getY() + 1, stand.getZ())) {
                        stands.add(new GoalBlock(stand));
                        standsAboveSteps.add(stand);
                    }
                }
            }
        }
        return stands;
    }

    /**
     * Whether a hole in the ceiling of such a room has to stay for a moment: somebody is in there and would dig their way
     * out, or there is something to be taken out through it. At a big build nobody does that before all of it stands: the last
     * block of a keep's roof stayed off for good because of somebody's step below it
     */
    private boolean waitsToClose(BuilderCalculationContext bcc, int x, int y, int z) {
        return rooms != null && (leavesAWayOut && rooms.isOutside(x, y, z) || !(part && leavesSteps) && rooms.isAboveAStep(x, y, z, bcc.bsi::get0) && !takesAStep(bcc, new BetterBlockPos(x, y, z)) && !closesFromBelow(x, y, z))
                || bcc.staysInside && !closesOverSteps && partOf.isOutside(x, y, z) && Direction.Plane.HORIZONTAL.stream().anyMatch(side -> bcc.roomsToClear().test(BlockPos.asLong(x + side.getStepX(), y, z + side.getStepZ()))
                || bcc.roomsToClear().test(BlockPos.asLong(x + side.getStepX(), y - 1, z + side.getStepZ())));
    }

    /**
     * A step that nobody gets to would keep the wall open for good, and a hole is worse than a step behind it
     */
    private void seesHowLongTheyStayOpen(BuilderCalculationContext bcc, List<BetterBlockPos> stayOpen) {
        if (!bcc.staysInside || closesOverSteps || stayOpen.isEmpty()) {
            openForSteps = 0;
            return;
        }
        int steps = (int) stepsInside().count();
        openForSteps = steps < fewestInside ? 0 : openForSteps + 1;
        fewestInside = Math.min(steps, fewestInside);
        closesOverSteps = openForSteps > MAX_TICKS_WITHOUT_ONE_LESS;
    }

    /**
     * Between two rooms without a way out it has to stand on something down there, and it's the one to take that out then
     */
    private boolean closesFromBelow(int x, int y, int z) {
        BetterBlockPos feet = ctx.playerFeet();
        return tidies && feet.y < y && rooms.isInRoom(feet.x, feet.y, feet.z) && !rooms.isOutside(x, y, z);
    }

    /**
     * An upright log above a room has nothing to be clicked onto but what we put in there. Neither has the ball on top of a
     * spire, which hangs free over it: he put his step there, took it out again, and never got to the flag on top of that
     */
    private boolean takesAStep(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
        return desired != null && carries(desired.getBlock()) && sidesToClickOn(bcc, pos, desired).stream().allMatch(side -> isToGo(bcc, pos.relative(side)));
    }

    public static class Placement {

        private final int hotbarSelection;
        private final BlockPos placeAgainst;
        private final Direction side;
        private final Rotation rot;
        private final boolean sneaks;

        public Placement(int hotbarSelection, BlockPos placeAgainst, Direction side, Rotation rot) {
            this(hotbarSelection, placeAgainst, side, rot, true);
        }

        private Placement(int hotbarSelection, BlockPos placeAgainst, Direction side, Rotation rot, boolean sneaks) {
            this.hotbarSelection = hotbarSelection;
            this.placeAgainst = placeAgainst;
            this.side = side;
            this.rot = rot;
            this.sneaks = sneaks;
        }
    }

    private Optional<Placement> searchForPlacables(BuilderCalculationContext bcc, List<BlockState> desirableOnHotbar) {
        BetterBlockPos center = ctx.playerFeet();
        boolean swimming = MovementHelper.isLiquid(bcc.bsi.get0(center)); // there's no climbing out through what we close above us
        boolean climbing = isClimbing() && !isLastOneAbove(center); // or that's what we'd climb up there for
        closesHoleAbove = false;
        if (lastHoles == null && !part && !mayShutIn && incorrectPositions.size() <= MAX_LAST_HOLES) {
            lastHoles = holesOnTheWayIn(bcc);
        }
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -5; dy <= 5; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    int x = center.x + dx;
                    int y = center.y + dy;
                    int z = center.z + dz;
                    // up there we'd only wall ourselves in. but what we've broken on the way down we close from below, or we'd
                    // climb up there once more, and have to get down through it again
                    boolean wasRight = dy > 0 && !climbing && !swimming && undone.containsKey(new BetterBlockPos(x, y, z));
                    boolean fromBelow = part && dy >= 2 && dy <= 3 && Math.abs(dx) + Math.abs(dz) <= 1 && !climbing && !swimming;
                    if (dy > 2 && !wasRight && !fromBelow || swimming && dy > 0 && dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockState desired = bcc.getSchematic(x, y, z, bcc.bsi.get0(x, y, z));
                    if (desired == null || leftForLater.contains(new BetterBlockPos(x, y, z))) {
                        continue; // irrelevant
                    }
                    BlockState curr = bcc.bsi.get0(x, y, z);
                    if ((MovementHelper.isReplaceable(x, y, z, curr, bcc.bsi) || isPartOf(curr, desired)) && !valid(curr, desired, false) && !isOutsideWorld(bcc, y) && !bcc.wouldFallWrong(x, y, z, desired) && !bcc.isPossiblyProtected(x, y, z)) {
                        fromBelow &= isInCeiling(bcc, new BlockPos(x, y, z), desired);
                        if (dy > 2 && !wasRight && !fromBelow) {
                            continue;
                        }
                        if ((dy == 2 || dy == 1 && bcc.bsi.get0(x, y + 1, z).getBlock() instanceof AirBlock) && !wasRight && !fromBelow
                                && !isUpToTheClick(bcc.bsi, new BetterBlockPos(x, y, z), desired) && !onlyHangs(bcc.bsi, new BlockPos(x, y, z), desired)) {
                            continue; // see GoalBeside for those
                        }
                        if (dy > 0 && wouldKeepUsDown(desired, x, y, z)) {
                            continue; // from beside it
                        }
                        if (!mayBreakKept && closesWater(bcc, x, y, z)) {
                            continue;
                        }
                        if (waitsForAGap(bcc, new BetterBlockPos(x, y, z)) || shutsOut(bcc, new BetterBlockPos(x, y, z), desired) && partOf.isHighOutside(center.x, center.y, center.z)) {
                            continue;
                        }
                        if (hangsOnWhatComesOut(bcc, new BetterBlockPos(x, y, z), desired)) {
                            continue;
                        }
                        if (waitsForTheOneBelow(bcc.bsi, new BetterBlockPos(x, y, z))) {
                            continue; // with this above it, and others around it, we'd have to dig our way to that one
                        }
                        if (closesFromOutside && rooms.isShutIn(center.x, center.y, center.z) && rooms.isOutside(x, y, z)) {
                            continue; // that would shut us in, and we'd break it again to get out
                        }
                        if (goesThrough.contains(new BetterBlockPos(x, y, z)) || waitsToClose(bcc, x, y, z) || waitsForWorkInside(new BetterBlockPos(x, y, z)) || lastHoles != null && (lastHoles.shutsIn(center) && lastHoles.isOutside(new BetterBlockPos(x, y, z)) || lastHoles.waits(new BetterBlockPos(x, y, z)))) {
                            continue;
                        }
                        desirableOnHotbar.add(desired);
                        Optional<Placement> opt = possibleToPlace(desired, x, y, z, bcc.bsi);
                        if (opt.isPresent()) {
                            closesHoleAbove = wasRight;
                            return opt;
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * With only something to take out left there are no holes, until we've just broken one to get in there
     */
    private LastHoles holesOnTheWayIn(BuilderCalculationContext bcc) {
        Map<Boolean, List<BetterBlockPos>> isHole = incorrectPositions.stream()
                .filter(pos -> !leftForLater.contains(pos) && bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) != null) // that was a guess, as long as it was out of sight
                .collect(Collectors.partitioningBy(pos -> bcc.bsi.get0(pos).getBlock() instanceof AirBlock));
        return isHole.get(true).isEmpty() || isHole.get(false).isEmpty() || isHole.get(false).stream().anyMatch(pos -> !bcc.bsi.get0(pos).getFluidState().isEmpty())
                ? null : new LastHoles(bcc, new HashSet<>(isHole.get(true)), isHole.get(false));
    }

    /**
     * What we've broken to get to a place stays open until we've been there, however many blocks thick the wall is. We'd
     * stand before a closed wall again, and break the next one
     */
    private boolean waitsForWorkInside(BetterBlockPos pos) {
        return !digsFor.isEmpty() && undone.containsKey(pos) && !digsFor.contains(pos);
    }

    /**
     * What was right and has been broken for the way to something else, as far as we haven't come through yet. Closed as soon
     * as it's open, that way would only lead through the next block of the wall
     */
    private Set<BetterBlockPos> brokenOnOurWay() {
        IPathExecutor current = baritone.getPathingBehavior().getCurrent();
        if (part && !tidies || undone.isEmpty()) {
            return Collections.emptySet();
        }
        if (current == null || current.getPosition() < 0) {
            // he took out his step on the way through, and that was the end of the path. the next one starts right here
            return !(onlyToBreak.isEmpty() && goesThrough.containsAll(goingToPlace)) && turnedTicks - wentThroughAt <= TICKS_TO_GO_ON && goesThrough.stream().anyMatch(pos -> pos.distSqr(ctx.playerFeet()) <= 5) ? goesThrough : Collections.emptySet();
        }
        List<BetterBlockPos> positions = current.getPath().positions();
        BetterBlockPos end = positions.get(positions.size() - 1);
        // where a long way was cut off he only goes on from
        boolean placesThere = (current.getPath().getGoal() == null || current.getPath().getGoal().isInGoal(end.x, end.y, end.z)) && onlyToBreak.stream().noneMatch(goal -> goal.isInGoal(end.x, end.y, end.z));
        Set<BetterBlockPos> broken = new HashSet<>();
        for (int i = current.getPosition(); i < positions.size(); i++) {
            for (int up = 0; up <= 2; up++) {
                BetterBlockPos pos = positions.get(i).above(up);
                if (undone.containsKey(pos) && !(placesThere && pos.distSqr(end) <= FROM_THERE * FROM_THERE)) { // or that's where it is placed from
                    broken.add(pos);
                }
            }
        }
        return broken;
    }

    /**
     * The last holes in a building without a door are closed from outside. From inside we'd shut ourselves in, break out again,
     * and leave the next hole
     */
    private Goal fromOutside(BetterBlockPos pos, Goal goal) {
        if (lastHoles != null && lastHoles.isOutside(pos)) {
            onlyFromOutside = true;
            return new GoalOutside(goal, lastHoles.shutIn(pos), lastHoles);
        }
        return closesFromOutside && rooms.isOutside(pos.x, pos.y, pos.z) ? new GoalOutside(goal, rooms::isShutIn, rooms) : goal;
    }

    /**
     * A log above or beside a gap may need something in there to be clicked onto, and that has to go again. With the last
     * block around the gap in place we could only dig for it from below, so that one waits
     */
    private boolean waitsForAGap(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (!bcc.keepsGapsOpen) {
            return false;
        }
        if (waitsForWhatIsFurtherOut(bcc, pos)) {
            return true;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos gap = pos;
            for (int i = 0; i < MAX_WAY_TO_A_GAP; i++) {
                gap = gap.relative(side);
                if (staysFull(bcc, gap)) {
                    if (!MovementHelper.isReplaceable(gap.x, gap.y, gap.z, bcc.bsi.get0(gap), bcc.bsi)) {
                        break;
                    }
                } else if (hasWorkIn(bcc, gap)) {
                    Set<BetterBlockPos> closed = closedGap(bcc, gap);
                    if (closed != null && wayToGap(bcc, gap, closed).contains(pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * The fence of a balcony, and the wall behind it. Once that wall stands there's no getting at the fence from inside, and one
     * of them put twenty steps all around the keep for it
     */
    private boolean waitsForWhatIsFurtherOut(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (!part || !leavesSteps || fencesFromAnywhere || partOf.isAtTheEdge(pos.x, pos.y, pos.z)) {
            return false;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos out = pos.relative(side);
            BlockState there = bcc.bsi.get0(out);
            BlockState wanted = bcc.getSchematic(out.x, out.y, out.z, there);
            if (wanted != null && !(wanted.getBlock() instanceof AirBlock) && there.getBlock() instanceof AirBlock && carries(wanted.getBlock()) && partOf.isAtTheEdge(out.x, out.y, out.z)
                    && Stream.of(Direction.DOWN, side, side.getClockWise(), side.getCounterClockWise()).anyMatch(next -> !MovementHelper.isReplaceable(out.x + next.getStepX(), out.y + next.getStepY(), out.z + next.getStepZ(), bcc.bsi.get0(out.relative(next)), bcc.bsi))) {
                fencesWait = true;
                return true;
            }
        }
        return false;
    }

    private boolean staysFull(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState wanted = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        return !(wanted == null ? there : wanted).getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    private boolean hasWorkIn(BuilderCalculationContext bcc, BetterBlockPos gap) {
        BlockState there = bcc.bsi.get0(gap);
        BlockState wanted = bcc.getSchematic(gap.x, gap.y, gap.z, there);
        if (wanted == null) {
            return false;
        }
        if (!MovementHelper.isReplaceable(gap.x, gap.y, gap.z, there, bcc.bsi)) {
            return !valid(there, wanted, false);
        }
        for (Direction side : Direction.values()) {
            BetterBlockPos pos = gap.relative(side);
            BlockState now = bcc.bsi.get0(pos);
            BlockState log = bcc.getSchematic(pos.x, pos.y, pos.z, now);
            if (side != Direction.DOWN && log != null && log.hasProperty(RotatedPillarBlock.AXIS) && log.getValue(RotatedPillarBlock.AXIS) == side.getAxis() && !valid(now, log, false)
                    && (side == Direction.UP || !staysFull(bcc, pos.relative(side)) && closedGap(bcc, pos.relative(side)) != null)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What that gap is part of. Null if it stays open, or is big enough to be a room
     */
    private Set<BetterBlockPos> closedGap(BuilderCalculationContext bcc, BetterBlockPos gap) {
        Set<BetterBlockPos> seen = new HashSet<>();
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        seen.add(gap);
        next.add(gap);
        while (!next.isEmpty()) {
            BetterBlockPos pos = next.poll();
            if (seen.size() > MAX_GAP || bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) == null) {
                return null;
            }
            for (Direction side : Direction.values()) {
                BetterBlockPos beside = pos.relative(side);
                if (!seen.contains(beside) && !staysFull(bcc, beside)) {
                    seen.add(beside);
                    next.add(beside);
                }
            }
        }
        return seen;
    }

    /**
     * What goes in last on the shortest straight way out, and can still be placed from out there then
     */
    private Set<BetterBlockPos> wayToGap(BuilderCalculationContext bcc, BetterBlockPos gap, Set<BetterBlockPos> closed) {
        Set<BetterBlockPos> best = Collections.emptySet();
        int least = Integer.MAX_VALUE;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            Set<BetterBlockPos> way = new HashSet<>();
            int cost = 0;
            BetterBlockPos pos = gap.relative(side);
            for (; way.size() <= MAX_WAY_TO_A_GAP && (closed.contains(pos) || staysFull(bcc, pos)); pos = pos.relative(side)) {
                if (closed.contains(pos)) {
                    continue;
                }
                if (!canGoInLast(bcc, pos, side)) {
                    cost = Integer.MAX_VALUE;
                    break;
                }
                way.add(pos);
                cost += 4 + (isTurned(bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))) ? 2 : 0) + (staysFull(bcc, pos.above()) ? 1 : 0);
            }
            if (way.size() <= MAX_WAY_TO_A_GAP && cost < least) {
                best = way;
                least = cost;
            }
        }
        return best;
    }

    private boolean canGoInLast(BuilderCalculationContext bcc, BetterBlockPos pos, Direction out) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState wanted = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        if (wanted == null || !MovementHelper.isReplaceable(pos.x, pos.y, pos.z, there, bcc.bsi)) {
            return false;
        }
        for (Direction side : Direction.values()) {
            if (side != Direction.UP && side.getAxis() != out.getAxis() && isRightSide(side, wanted) && staysFull(bcc, pos.relative(side))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Dirt behind a ladder that is still to become stone. With the ladder on it he doesn't see it any more, and a door would
     * fall off
     */
    private boolean hangsOnWhatComesOut(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        Direction holder = desired.getBlock() instanceof LadderBlock || desired.getBlock() instanceof WallTorchBlock ? desired.getValue(HorizontalDirectionalBlock.FACING).getOpposite()
                : isHalf(desired, DoubleBlockHalf.LOWER) && desired.getBlock() instanceof DoorBlock ? Direction.DOWN : whatHolds(desired);
        if (holder == null || !Baritone.settings().allowBreak.value) {
            return false;
        }
        BetterBlockPos on = pos.relative(holder);
        if (!bcc.bsi.worldContainsLoadedChunk(on.x, on.z)) {
            return false; // what's there is a guess then, and nobody would go there to see
        }
        BlockState there = bcc.bsi.get0(on);
        BlockState wanted = bcc.getSchematic(on.x, on.y, on.z, there);
        return wanted != null && !(wanted.getBlock() instanceof AirBlock) && !MovementHelper.isReplaceable(on.x, on.y, on.z, there, bcc.bsi) && !isRight(bcc, on.x, on.y, on.z, there, wanted)
                && !isPartOf(there, wanted) && mayBreakFor(bcc, on.x, on.y, on.z, there, wanted) && carries(wanted.getBlock()) && !leftForLater.contains(on);
    }

    private boolean waitsForTheOneBelow(BlockStateInterface bsi, BetterBlockPos pos) {
        return goingToPlace.contains(pos.below()) && bsi.get0(pos.x, pos.y - 1, pos.z).getBlock() instanceof AirBlock;
    }

    /**
     * Water under a dam or in a pit that we can see, and any throwaway in the hotbar for it
     */
    private Optional<Tuple<Placement, BlockState>> searchUnderDam(BuilderCalculationContext bcc) {
        BetterBlockPos center = ctx.playerFeet();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -4; dy <= 1; dy++) {
                for (int dz = -4; dz <= 4; dz++) {
                    if (!(dy >= -1 && isUnderDam(bcc, center.x + dx, center.y + dy, center.z + dz)) && !(dy < -1 && isPit(bcc, center.x + dx, center.y + dy, center.z + dz))) {
                        continue;
                    }
                    for (int slot = 0; slot < 9; slot++) {
                        Item item = ctx.player().getInventory().getNonEquipmentItems().get(slot).getItem();
                        if (item instanceof BlockItem && Baritone.settings().acceptableThrowawayItems.value.contains(item)) {
                            BlockState fill = ((BlockItem) item).getBlock().defaultBlockState();
                            Optional<Placement> placement = possibleToPlace(fill, center.x + dx, center.y + dy, center.z + dz, bcc.bsi);
                            if (placement.isPresent()) {
                                return Optional.of(new Tuple<>(placement.get(), fill));
                            }
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Whether all there's left to do is to close what we've broken on the way down here
     */
    private boolean isLastOneAbove(BetterBlockPos feet) {
        return lastOne != null && lastOne.y > feet.y + 1 && undone.containsKey(lastOne);
    }

    /**
     * Then what's broken above us is the way we're about to take
     */
    private boolean isClimbing() {
        IPathExecutor current = baritone.getPathingBehavior().getCurrent();
        if (current == null || current.getPosition() < 0) {
            return false;
        }
        List<BetterBlockPos> positions = current.getPath().positions();
        for (int i = current.getPosition(); i < positions.size() - 1; i++) {
            if (positions.get(i + 1).y != positions.get(i).y) {
                return positions.get(i + 1).y > positions.get(i).y;
            }
        }
        return false;
    }

    public boolean placementPlausible(BlockPos pos, BlockState state) {
        VoxelShape voxelshape = asPlaced(state).getCollisionShape(ctx.world(), pos);
        return voxelshape.isEmpty() || ctx.world().isUnobstructed(null, voxelshape.move(pos.getX(), pos.getY(), pos.getZ()));
    }

    private boolean isRoomFor(BlockPos pos, BlockState state, AABB us) {
        if (us == null) {
            return placementPlausible(pos, state);
        }
        VoxelShape voxelshape = asPlaced(state).getCollisionShape(ctx.world(), pos).move(pos.getX(), pos.getY(), pos.getZ());
        return voxelshape.isEmpty() || ctx.world().isUnobstructed(ctx.player(), voxelshape) && voxelshape.toAabbs().stream().noneMatch(us::intersects);
    }

    /**
     * The same, but we're on our way from there. If we counted, it would be another goal each time we climb past it, and we'd
     * go back down to dig up what we've just climbed on
     */
    private boolean isFreeButForUs(BlockPos pos, BlockState state) {
        if (fillsWater) {
            return placementPlausible(pos, state); // a wall that we're in the middle of is a good place to stop, before we get into the water
        }
        VoxelShape voxelshape = asPlaced(state).getCollisionShape(ctx.world(), pos);
        return voxelshape.isEmpty() || ctx.world().isUnobstructed(ctx.player(), voxelshape.move(pos.getX(), pos.getY(), pos.getZ()));
    }

    /**
     * We sneak to place things, and an upper slab fits right above us then. But we couldn't stand up any more, or jump
     */
    private boolean wouldKeepUsDown(BlockState state, int x, int y, int z) {
        VoxelShape voxelshape = asPlaced(state).getCollisionShape(ctx.world(), new BlockPos(x, y, z));
        if (voxelshape.isEmpty()) {
            return false;
        }
        AABB body = ctx.player().getBoundingBox();
        AABB standing = new AABB(body.minX, body.minY, body.minZ, body.maxX, body.minY + 1.8, body.maxZ);
        return voxelshape.bounds().move(x, y, z).intersects(standing);
    }

    private Optional<Placement> possibleToPlace(BlockState toPlace, int x, int y, int z, BlockStateInterface bsi) {
        // these two don't care which face we're placing against, but they were asked for every face
        // placementPlausible is an entity collision query, so that's up to six of those per position per tick
        // still only asked once we've found something solid to place against, like before
        boolean checkedPlaceable = false;
        BlockState current = bsi.get0(x, y, z);
        if (isPartOf(current, toPlace)) { // another one goes on what is there
            BetterBlockPos pos = new BetterBlockPos(x, y, z);
            if (!placementPlausible(pos, toPlace)) {
                return Optional.empty();
            }
            checkedPlaceable = true;
            Optional<Placement> placement = possibleToClick(toPlace, pos, current, Direction.UP, countOf(current) == null);
            if (placement.isPresent()) {
                return placement;
            }
        }
        for (Direction against : Direction.values()) {
            BetterBlockPos placeAgainstPos = new BetterBlockPos(x, y, z).relative(against);
            BlockState placeAgainstState = bsi.get0(placeAgainstPos);
            if (MovementHelper.isReplaceable(placeAgainstPos.x, placeAgainstPos.y, placeAgainstPos.z, placeAgainstState, bsi)) {
                continue;
            }
            if (isPartOf(placeAgainstState, toPlace)) {
                continue; // it could go into that one instead
            }
            if (!checkedPlaceable) {
                BetterBlockPos pos = new BetterBlockPos(x, y, z);
                if (!toPlace.canSurvive(ctx.world(), pos) || !placementPlausible(pos, toPlace)) {
                    return Optional.empty();
                }
                checkedPlaceable = true;
            }
            Optional<Placement> placement = possibleToClick(toPlace, placeAgainstPos, placeAgainstState, against.getOpposite(), true);
            if (placement.isPresent()) {
                return placement;
            }
        }
        return Optional.empty();
    }

    private Optional<Placement> possibleToClick(BlockState toPlace, BetterBlockPos placeAgainstPos, BlockState placeAgainstState, Direction side, boolean sneaks) {
        VoxelShape shape = placeAgainstState.getShape(ctx.world(), placeAgainstPos);
        if (shape.isEmpty()) {
            return Optional.empty();
        }
        AABB aabb = shape.bounds();
        // from where we'll see it when we click. if we sneak now and won't then, that's higher up than now, and what can only be
        // clicked on from down here would have us stand up and sneak again for ever
        double eyeHeight = !sneaks && !ctx.player().isShiftKeyDown() ? ctx.player().getEyeHeight() : ctx.player().getEyeHeight(sneaks ? Pose.CROUCHING : Pose.STANDING);
        Vec3 eyes = new Vec3(ctx.player().getX(), ctx.player().getY() + eyeHeight, ctx.player().getZ());
        for (Vec3 placementMultiplier : whereToClick(shape, side.getOpposite())) {
            double placeX = placeAgainstPos.x + aabb.minX * placementMultiplier.x + aabb.maxX * (1 - placementMultiplier.x);
            double placeY = placeAgainstPos.y + aabb.minY * placementMultiplier.y + aabb.maxY * (1 - placementMultiplier.y);
            double placeZ = placeAgainstPos.z + aabb.minZ * placementMultiplier.z + aabb.maxZ * (1 - placementMultiplier.z);
            Rotation rot = RotationUtils.calcRotationFromVec3d(eyes, new Vec3(placeX, placeY, placeZ), ctx.playerRotations());
            Rotation actualRot = baritone.getLookBehavior().getAimProcessor().peekRotation(rot);
            HitResult result = RayTraceUtils.rayTraceTowards(ctx.player(), eyes, actualRot, ctx.playerController().getBlockReachDistance());
            if (result != null && result.getType() == HitResult.Type.BLOCK && ((BlockHitResult) result).getBlockPos().equals(placeAgainstPos) && ((BlockHitResult) result).getDirection() == side) {
                OptionalInt hotbar = hasAnyItemThatWouldPlace(toPlace, result, actualRot, 9, sneaks);
                if (hotbar.isPresent()) {
                    return Optional.of(new Placement(hotbar.getAsInt(), placeAgainstPos, side, rot, sneaks));
                }
            }
        }
        return Optional.empty();
    }

    private OptionalInt hasAnyItemThatWouldPlace(BlockState desired, HitResult result, Rotation rot, int slots, boolean sneaks) {
        return hasAnyItemThatWouldPlace(desired, result, rot, slots, sneaks, false, null);
    }

    /**
     * @param us What we'd take up there, null for where we are. What we're in the middle of on our way there will be free by
     *           then. If we counted, it would be another goal each time we jump, and we'd dig up what we've just climbed on
     */
    private OptionalInt hasAnyItemThatWouldPlace(BlockState desired, HitResult result, Rotation rot, int slots, boolean sneaks, boolean onceItIsFree, AABB us) {
        for (int i = 0; i < slots; i++) {
            ItemStack stack = ctx.player().getInventory().getNonEquipmentItems().get(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
                continue;
            }
            if (onceItIsFree && stack.getItem() != desired.getBlock().asItem()) {
                continue;
            }
            Block block = ((BlockItem) stack.getItem()).getBlock();
            if (stack.getItem() instanceof StandingAndWallBlockItem) {
                // which of the two it is goes by what was clicked on
                if (block != desired.getBlock() && stack.getItem() == desired.getBlock().asItem()) {
                    block = desired.getBlock();
                }
                if ((block == ((BlockItem) stack.getItem()).getBlock()) == ((BlockHitResult) result).getDirection().getAxis().isHorizontal()) {
                    continue;
                }
            }
            float originalYaw = ctx.player().getYRot();
            float originalPitch = ctx.player().getXRot();
            // the state depends on the facing of the player sometimes
            ctx.player().setYRot(rot.getYaw());
            ctx.player().setXRot(rot.getPitch());
            BlockPlaceContext meme = new BlockPlaceContext(new UseOnContext(
                    ctx.world(),
                    ctx.player(),
                    InteractionHand.MAIN_HAND,
                    stack,
                    (BlockHitResult) result
            ) {}) { // that {} gives us access to a protected constructor lmfao
                @Override
                public boolean isSecondaryUseActive() {
                    return sneaks; // as we will when we click, whether we already do or not
                }
            };
            BlockState wouldBePlaced = withWhatItKeeps(stack, block.getStateForPlacement(meme));
            ctx.player().setYRot(originalYaw);
            ctx.player().setXRot(originalPitch);
            if (wouldBePlaced == null) {
                continue;
            }
            if (onceItIsFree) {
                if (wouldBePlaced.hasProperty(SlabBlock.TYPE)) { // it would be a double one with what is there now
                    Direction side = meme.getClickedFace();
                    boolean top = side == Direction.DOWN || side != Direction.UP && result.getLocation().y - Math.floor(result.getLocation().y) > 0.5D;
                    wouldBePlaced = wouldBePlaced.setValue(SlabBlock.TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
                }
            } else if (!meme.canPlace() || connectsByItself(wouldBePlaced) && !isRoomFor(meme.getClickedPos(), wouldBePlaced, us)) {
                continue; // a fence reaches over to what we stand on, and half a block up beside us
            }
            if (staysAnotherChest(wouldBePlaced, desired, meme.getClickedPos())) {
                continue; // it has to be placed against that one
            }
            // of a block that may face any way, desired is only how it would face from where we look right now
            // not into the block we click on, like the second half of a slab, that isn't the place we're asked about
            if (valid(wouldBePlaced, desired, true) || isPartOf(wouldBePlaced, desired)
                    || !meme.replacingClickedOnBlock() && isAlsoRight(wouldBePlaced, desired, meme.getClickedPos())) {
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }

    /**
     * On the ground, or holding on to a ladder or a vine. The game doesn't call it ground when we sneak in one, even with
     * a block under our feet, and we sneak for every block we place
     */
    boolean standsStill() {
        return ctx.player().onGround() || (ctx.player().onClimbable() || isOnLadder()) && ctx.player().isSuppressingSlidingDownLadder();
    }

    /**
     * Whether we can click now, or first have to finish turning. Already looking at the right side isn't enough, from
     * there it may still become the other half of a slab, or face another way
     */
    boolean mayClick(Placement placement, BlockState desired) {
        if (ctx.player().isShiftKeyDown() != placement.sneaks) {
            return false; // we've only just asked for it. a chest or a crafting table would open
        }
        if (ctx.playerRotations().isReallyCloseTo(placement.rot)) {
            return true;
        }
        return ctx.isLookingAt(placement.placeAgainst) && ((BlockHitResult) ctx.objectMouseOver()).getDirection().equals(placement.side)
                && hasAnyItemThatWouldPlace(desired, ctx.objectMouseOver(), ctx.playerRotations(), 9, placement.sneaks).equals(OptionalInt.of(placement.hotbarSelection));
    }

    /**
     * Whether the schematic would leave a block as it is once it's there, though it asked for another state of it
     */
    private boolean isAlsoRight(BlockState placed, BlockState desired, BlockPos pos) {
        return placed.getBlock() == desired.getBlock()
                && valid(placed, schematic.desiredState(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ(), placed, approxPlaceable), true);
    }

    /**
     * The upper half of stairs ends in the middle of their side, so a click there may go past it
     */
    private Vec3[] whereToClick(VoxelShape shape, Direction side) {
        Vec3[] middle = aabbSideMultipliers(side);
        if (part && side.getAxis().isVertical()) { // the corners too, for what is placed beside a wall, see leansToPlace
            return Stream.concat(Arrays.stream(middle), Stream.of(0.05, 0.95).flatMap(x -> Stream.of(new Vec3(x, middle[0].y, 0.05), new Vec3(x, middle[0].y, 0.95)))).toArray(Vec3[]::new);
        }
        if (side.getAxis().isVertical() || Block.isShapeFullBlock(shape)) {
            return middle;
        }
        double x = side.getStepX() == 0 ? 0.25 : 0;
        double z = side.getStepZ() == 0 ? 0.25 : 0;
        return Stream.concat(Arrays.stream(middle), Arrays.stream(middle).flatMap(at -> Stream.of(at.add(x, 0, z), at.subtract(x, 0, z)))).toArray(Vec3[]::new);
    }

    private static Vec3[] aabbSideMultipliers(Direction side) {
        switch (side) {
            case UP:
                return new Vec3[]{new Vec3(0.5, 1, 0.5), new Vec3(0.1, 1, 0.5), new Vec3(0.9, 1, 0.5), new Vec3(0.5, 1, 0.1), new Vec3(0.5, 1, 0.9)};
            case DOWN:
                return new Vec3[]{new Vec3(0.5, 0, 0.5), new Vec3(0.1, 0, 0.5), new Vec3(0.9, 0, 0.5), new Vec3(0.5, 0, 0.1), new Vec3(0.5, 0, 0.9)};
            case NORTH:
            case SOUTH:
            case EAST:
            case WEST:
                double x = side.getStepX() == 0 ? 0.5 : (1 + side.getStepX()) / 2D;
                double z = side.getStepZ() == 0 ? 0.5 : (1 + side.getStepZ()) / 2D;
                return new Vec3[]{new Vec3(x, 0.25, z), new Vec3(x, 0.75, z)};
            default: // null
                throw new IllegalStateException("Unexpected side " + side);
        }
    }

    @Override
    public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        boolean wentStraight = goesStraight;
        ticksWithoutPath = paused || baritone.getPathingBehavior().getCurrent() != null ? 0 : ticksWithoutPath + 1;
        boolean onlyWalked = part && takesFootingDown; // that found no way says nothing about the others
        if (againAfterThisPath && !calcFailed && baritone.getPathingBehavior().getCurrent() == null) {
            againAfterThisPath = false;
            mayBreakKept = false;
        }
        noteWaysThatEndShort(onlyWalked);
        noteWhereWaysLead(calcFailed && !onlyWalked);
        if (fencesWait && (calcFailed && !onlyWalked || ticksWithoutPath > TICKS_TO_GO_ON)) {
            fencesFromAnywhere = true;
            calcFailed = false;
        }
        fencesWait = false;
        if (calcFailed && !onlyWalked && !nowDown.isEmpty() && (!digsToSteps || !laterDown.isEmpty()) && !triedAll) {
            if (tidies && !mayBreakKept && areShutIn(nowDown)) {
                logDebug("They are in there without a way in, so it goes through the wall");
                mayBreakKept = true;
                digsToSteps = true;
                goesStraight = true;
            } else if (tidies && !digsToSteps && baritone.getPathingBehavior().calcGotNowhere()) {
                // it had taken the one that it came over, and hung on the outside of a tower. so it tried them all in turn from there, and went all
                // the way down for the first that it found a way to. beside the ten up there, which it then had to climb up for again
                logDebug("It can't get away from here without a new step");
                digsToSteps = true;
            } else {
                noWayDown.addAll(nowDown); // then the others first
            }
            calcFailed = false;
        }
        noWayToAny = calcFailed && mayBreakKept && !onlyWalked;
        if (noWayToAny) {
            noWayForPart = true;
            rooms = null; // then it has to be from in there after all
            noWayToAny = !onlyFromOutside; // what that kept from going in may still do so from in there
            mayShutIn = true;
        }
        if (rooms == null) {
            closesFromOutside = false;
        } else if (--ticksUntilRooms <= 0) {
            ticksUntilRooms = TICKS_BETWEEN_ROOMS;
            BlockStateInterface bsi = new BlockStateInterface(ctx);
            closesFromOutside = rooms.isClosing(bsi::get0);
        }
        boolean isSomebodyInThere = closesFromOutside && ctx.world().players().stream().anyMatch(player -> player != ctx.player() && !player.isSpectator()
                && rooms.isShutIn(player.getBlockX(), Mth.floor(player.getY() + 0.1251), player.getBlockZ()));
        ticksLeftOpen = isSomebodyInThere ? ticksLeftOpen + 1 : 0;
        leavesAWayOut = isSomebodyInThere && ticksLeftOpen < MAX_TICKS_LEFT_OPEN;
        if (calcFailed && tidies && !goesStraight && !mayBreakKept && !onlyWalked) {
            logDebug("Looks for a way again, straight for it");
            goesStraight = true;
            calcFailed = false;
        }
        noWayEvenSo = mayBreakKept && (calcFailed && !onlyWalked || noWayEvenSo);
        if (calcFailed && !mayBreakKept && !onlyWalked && !(part && baritone.getSwarmProcess().jumpsDownFirst())) {
            logDebug("Found no way that leaves everything else as it is");
            mayBreakKept = true;
            noWayAround++;
        }
        onlyNewLayer = false;
        lookAfterFurnaces();
        stoodAt = standsStill() ? ctx.playerFeet().y : Math.min(stoodAt, ctx.playerFeet().y);
        PathingCommand command = onTick(calcFailed, isSafeToCancel, 0);
        if (command == null || command.goal == null) {
            return command; // it may only be digging on that way, and looked again everywhere else each time
        }
        if (straightFor != null && !straightFor.equals(command.goal) && wentStraight == goesStraight) {
            goesStraight = false;
        }
        straightFor = command.goal;
        if (!goesStraight && !(tidies && takesFootingDown && climbsToFooting)) {
            return command;
        }
        Goal straight = new GoalStraight(command.goal);
        return command instanceof PathingCommandContext ? new PathingCommandContext(straight, command.commandType, ((PathingCommandContext) command).desiredCalcContext) : new PathingCommand(straight, command.commandType);
    }

    /**
     * Whoever plays may have put something in there while we weren't at it, and so may anybody who was near enough
     */
    private void lookAfterFurnaces() {
        int now = ctx.player().tickCount;
        if (paused || Math.abs(now - lookedAfterFurnaces) > TICKS_AWAY || ctx.player().containerMenu != ctx.player().inventoryMenu) {
            newFurnaces.clear();
        }
        lookedAfterFurnaces = now;
        if (!newFurnaces.isEmpty()) {
            ctx.world().players().stream().filter(player -> player != ctx.player() && !player.isSpectator())
                    .forEach(player -> newFurnaces.removeIf((long pos) -> player.distanceToSqr(Vec3.atCenterOf(BlockPos.of(pos))) < NEAR_ENOUGH_TO_USE * NEAR_ENOUGH_TO_USE));
        }
    }

    private PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel, int recursions) {
        if (recursions > 100) { // onTick calls itself, don't crash
            return new PathingCommand(null, PathingCommandType.SET_GOAL_AND_PATH);
        }
        int usable = Baritone.settings().allowInventory.value || part ? 36 : 9; // without it, nothing gets to the hotbar
        approxPlaceable = approxPlaceable(usable);
        int toClimbOn = ctx.player().getInventory().getNonEquipmentItems().stream().limit(usable).filter(stack -> Baritone.settings().acceptableThrowawayItems.value.contains(stack.getItem())).mapToInt(ItemStack::getCount).sum();
        enoughToClimbOn = toClimbOn >= (enoughToClimbOn ? RUNS_LOW : ENOUGH_AGAIN);
        turnedThisTick = 0;
        turnedWasUnknown = turnedUnknown; // most of the time goes to those then
        turnedUnknown = false;
        turnedTicks++;
        if (++inVainFor >= IN_VAIN_TICKS) {
            standsInVain.clear();
            inVainFor = 0; // or they'd be forgotten in every tick from now on
        }
        carried = ctx.player().getInventory().getNonEquipmentItems().stream().limit(usable)
                .filter(stack -> stack.getItem() instanceof BlockItem)
                .map(stack -> ((BlockItem) stack.getItem()).getBlock())
                .collect(Collectors.toSet());
        kept = whatItemsKeep(ctx.player().getInventory().getNonEquipmentItems());
        if (baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT)) {
            ticks = 5;
            lastBroke = turnedTicks;
        } else {
            ticks--;
        }
        baritone.getInputOverrideHandler().clearAllKeys();
        if (dimension == null) {
            dimension = ctx.world().dimension();
        }
        if (!paused && ctx.world().dimension() != dimension) { // died, or went through a portal
            say("I was building in another dimension. Pausing. resume to resume once you're back there, cancel to cancel");
            paused = true;
        }
        // from a bed it would go on without its blocks and tools. whoever gave us a part decides about that
        if (death.isBehindUs() && !paused && !part) {
            say("I died, so I paused the build. resume to go on once you have your things back, cancel to cancel");
            paused = true;
        }
        if (paused) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (hotbarThatLacksIt != null) {
            if (hotbarThatLacksIt.equals(hotbar()) && !Baritone.settings().allowInventory.value) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            hotbarThatLacksIt = null;
        }
        if (inLayers()) {
            if (realSchematic == null) {
                realSchematic = schematic;
            }
            ISchematic realSchematic = this.realSchematic; // wrap this properly, dont just have the inner class refer to the builderprocess.this
            int minYInclusive;
            int maxYInclusive;
            // layer = 0 should be nothing
            // layer = realSchematic.heightY() should be everything
            if (Baritone.settings().layerOrder.value) { // top to bottom
                maxYInclusive = realSchematic.heightY() - 1;
                minYInclusive = realSchematic.heightY() - layer * layerHeight();
            } else {
                maxYInclusive = layer * layerHeight() - 1;
                minYInclusive = 0;
            }
            LongOpenHashSet waits = waitsForTheLayerBelow(realSchematic, minYInclusive);
            LongOpenHashSet comesAlong = comesWithTheLayerBelow(realSchematic, maxYInclusive);
            schematic = new ISchematic() {
                @Override
                public BlockState desiredState(int x, int y, int z, BlockState current, List<BlockState> approxPlaceable) {
                    return realSchematic.desiredState(x, y, z, current, BuilderProcess.this.approxPlaceable);
                }

                @Override
                public boolean inSchematic(int x, int y, int z, BlockState currentState) {
                    return ISchematic.super.inSchematic(x, y, z, currentState) && y >= minYInclusive
                            && (y <= maxYInclusive || y == maxYInclusive + 1 && comesAlong.contains(BetterBlockPos.longHash(x, y, z)))
                            && !waits.contains(BetterBlockPos.longHash(x, y, z)) && realSchematic.inSchematic(x, y, z, currentState);
                }

                @Override
                public boolean isKept(int x, int y, int z, BlockState current) {
                    return realSchematic.isKept(x, y, z, current);
                }

                @Override
                public int nextX(int x, int y, int z) {
                    return realSchematic.nextX(x, y, z);
                }

                @Override
                public void reset() {
                    realSchematic.reset();
                }

                @Override
                public int widthX() {
                    return realSchematic.widthX();
                }

                @Override
                public int heightY() {
                    return realSchematic.heightY();
                }

                @Override
                public int lengthZ() {
                    return realSchematic.lengthZ();
                }
            };
        } else if (realSchematic != null) { // it was on until now, so this is only the layers up to the current one
            schematic = realSchematic;
            realSchematic = null;
        }
        BuilderCalculationContext bcc = new BuilderCalculationContext();
        if (recursions == 0) {
            turnsToHisSteps(bcc);
            countNothingNew();
        }
        if (cameFrom == null) {
            cameFrom = ctx.playerFeet();
        }
        if (takesBack) {
            PathingCommand back = takeBackWhatWeLack(bcc, calcFailed, isSafeToCancel);
            if (back != null) {
                return back;
            }
            takesBack = false;
            incorrectPositions = null;
            return onTick(false, isSafeToCancel, recursions + 1);
        }
        if (givesUpWith != null) {
            PathingCommand tidiesUp = part ? null : tidyUp(bcc, calcFailed, isSafeToCancel);
            if (tidiesUp != null) {
                return tidiesUp;
            }
            if (looksOnceMore && (stepsGone > 0 || leftSteps)) {
                looksOnceMore = false;
                lookedOnceMore = true;
                givesUpWith = null;
                stepsStay &= !leftSteps;
                leftSteps = false;
                incorrectPositions = null;
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            say(givesUpWith);
            givesUpWith = null;
            leftSteps = false;
            waitedToPlace = 0;
            waitedToDry = 0;
            paused = true;
            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
        }
        if (wayIn != null) {
            PathingCommand toWayIn = goesIn(bcc, calcFailed, isSafeToCancel);
            if (toWayIn != null) {
                return toWayIn;
            }
            closesWayIn();
            bcc = new BuilderCalculationContext(); // what was taken out goes back
        }
        if (looksOn) {
            if (looksForHanging ? startsWithWhatHangs(bcc) : opensAWayIn(bcc)) {
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            if (looksOn) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
        }
        if (!recalc(bcc)) {
            climbsForTheLast = false;
            if (waitsForItsTurn()) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (inLayers() && layer * layerHeight() < stopAtHeight) {
                logDirect("Starting layer " + layer);
                layer++;
                closesGaps = false;
                onlyNewLayer = waitsForBelow == null || waitsForBelow.isEmpty(); // those come with it, and lie outside of it
                return onTick(calcFailed, isSafeToCancel, recursions + 1);
            }
            if (takeOutDryDams(bcc)) {
                incorrectPositions = null;
                return onTick(calcFailed, isSafeToCancel, recursions + 1);
            }
            PathingCommand tidiesUp = tidyUp(bcc, calcFailed, isSafeToCancel);
            if (tidiesUp != null) {
                return tidiesUp;
            }
            if (!incorrectPositions.isEmpty()) { // there was no way out after all, so close it again
                opensToGetOut = false;
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            if (leftSteps) {
                leftSteps = false;
                stepsStay = false;
                incorrectPositions = null;
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            // not before the steps are gone. digging is a click as well, and he let go of each of them until that was answered, and began it anew
            if (baritone.getPathingBehavior().getPlacedBlocks().waitsForAnswer()) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (!dams.isEmpty()) {
                BlockStateInterface bsi = bcc.bsi;
                long standing = dams.stream().filter(there -> !(bsi.get0(BlockPos.of(there)).getBlock() instanceof LiquidBlock)).count();
                say(String.format("Left %s blocks standing at the edge, or the water from outside would run back in", standing));
                forgetWater();
            }
            if (!smallChests.isEmpty()) {
                say("Left small chests side by side where big ones go. Break one of each two and place it against the other to join them, I don't, as what's in it would fall out: "
                        + smallChests.stream().map(pos -> String.format("%s %s %s", SettingsUtil.maybeCensor(pos.getX()), SettingsUtil.maybeCensor(pos.getY()), SettingsUtil.maybeCensor(pos.getZ()))).collect(Collectors.joining(", ")));
                smallChests.clear();
            }
            Vec3i repeat = Baritone.settings().buildRepeat.value;
            int max = Baritone.settings().buildRepeatCount.value;
            numRepeats++;
            if (part) {
                onLostControl();
                pushedAside = false;
                return null;
            }
            if (repeat.equals(new Vec3i(0, 0, 0)) || (max != -1 && numRepeats >= max)) {
                logDirect("Done building");
                if (Baritone.settings().notificationOnBuildFinished.value) {
                    logNotification("Done building", false);
                }
                onLostControl();
                return null;
            }
            // build repeat time
            layer = 0;
            origin = new BlockPos(origin).offset(repeat);
            waitsForBelow = null;
            planTops = null;
            forgetUndone(); // it may want something else in the same place
            if (!Baritone.settings().buildRepeatSneaky.value) {
                schematic.reset();
            }
            logDirect("Repeating build in vector " + repeat + ", new origin is " + new BetterBlockPos(origin.getX(), origin.getY(), origin.getZ()));
            return onTick(calcFailed, isSafeToCancel, recursions + 1);
        }
        if (bcc.staysInside != staysInside()) {
            bcc = new BuilderCalculationContext(); // it has only just looked at what there is
        }
        if (part && !leavesSteps) {
            if (!isOnlyFooting(bcc)) {
                footing.clear();
                takesFootingDown = false;
                footingInVain = false;
            } else if (!footingInVain) {
                if (footing.size() < footingBefore) { // counting those that can't go
                    ticksTakingDown = 0;
                    ticksNowhereNew = 0;
                    beenTakingDown.clear();
                    standsInVain.clear();
                }
                footingBefore = footing.size();
                notesFewest(footingBefore);
                PathingCommand toFooting = takeDownFooting(bcc, calcFailed, isSafeToCancel);
                if (toFooting != null) {
                    return toFooting;
                }
                footingInVain = true; // it takes something else to stand on, or a way through a wall
            }
        }
        if (climbsForTheLast) {
            PathingCommand toTheLast = climbsForTheLastSteps(bcc, calcFailed, isSafeToCancel);
            if (toTheLast != null) {
                return toTheLast;
            }
            climbsForTheLast = false;
            incorrectPositions = null;
            return onTick(false, isSafeToCancel, recursions + 1);
        }
        if (bcc.mayBreakKept != mayBreakKept) {
            bcc = new BuilderCalculationContext(); // one more is done, so the next search is to leave the others alone again
        }
        notesHowMuchIsLeft();
        if (noWayToAny) {
            onItsWay.clear();
        }
        if (noWayToAny && takesStepsNow(bcc)) {
            return onTick(false, isSafeToCancel, recursions + 1);
        }
        if (noWayToAny && !leftForLater.isEmpty()) {
            leftForLater.clear();
            noWayToAny = false;
        }
        if (noWayToAny && someStepsWait) {
            stepsWait = false;
            noWayToAny = false;
        }
        if (noWayToAny && !part) { // with a part, whoever gave it lets us put our footing further away first
            giveUpWhatDependsOnTheSpot(bcc);
            if ((!undoneTooOften.isEmpty() || ticksWithoutPath >= NO_WAY_YET_TICKS) && noWayInWith != built && opensAWayIn(bcc)) { // the next searches would take as long, and find no more
                noWayToAny = false;
                noWayRound = 0;
                ticksWithoutPath = 0;
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            if (looksOn) {
                noWayToAny = false;
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (!undoneTooOften.isEmpty() && ++noWayRound >= UNDONE_TOO_OFTEN || ticksWithoutPath >= NO_WAY_TICKS) {
                if (noWayToAllWith != built && opensAWayIn(bcc)) {
                    noWayToAny = false;
                    noWayRound = 0;
                    ticksWithoutPath = 0;
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                if (looksOn) {
                    noWayToAny = false;
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (!undoneTooOften.isEmpty() && hasGotOnSince()) {
                    // in a big build he goes through the same wall for many different ones, and got on each time
                    undoneTooOften = new LongOpenHashSet();
                    undone.clear();
                    noWayToAny = false;
                    noWayRound = 0;
                    ticksWithoutPath = 0;
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                givesUpWith = (!undoneTooOften.isEmpty() ? "The only way to the rest goes through what's already right, and I'd break and place that again and again. Pausing. resume to try once more, cancel to cancel"
                        : "Found no way to what's left" + (bcc.hasThrowaway || !Baritone.settings().allowPlace.value ? "" : ", and there's nothing on the hotbar to climb on or to fill in water with, like dirt or cobblestone") + ". Pausing. resume to try once more, cancel to cancel");
                noWayToAny = false;
                noWayRound = 0;
                stepsGone = 0;
                looksOnceMore = !lookedOnceMore;
                return onTick(false, isSafeToCancel, recursions + 1);
            }
        }
        closesGaps |= noWayToAny;
        noWayToAny = false;
        boolean goesRound = isGoingRound(bcc);
        boolean getsToNoMore = getsToNoMoreSteps(bcc);
        if (takesNewOnesAway(bcc)) {
            timesMoreAgain = Integer.MIN_VALUE; // once, unless there are fewer
            climbsForTheLast = true;
            return onTick(false, isSafeToCancel, recursions + 1);
        }
        if ((goesRound || ticksNothingNew > 2 * TOO_LONG + TICKS_ON_NEW_GROUND) && lacksFew(bcc) || getsToNoMore) {
            ticksFewestLeft = 0;
            ticksNothingNew = 0;
            climbsForTheLast = getsToNoMore && isOnlyStepsLeft(bcc) && isOneHighUp(); // unless there's a way in
            noWayToAny = true; // none that he'd get anywhere on, so it looks for all of them
            boolean opens = opensAWayIn(bcc);
            noWayToAny = false;
            if (opens) {
                getsOn();
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            if (looksOn) {
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (climbsForTheLast) {
                return onTick(false, isSafeToCancel, recursions + 1);
            }
        }
        boolean breaksTooMuch = brokenOther > MAX_BROKEN_OTHER || brokenGround > MAX_BROKEN_GROUND;
        if (goesRound || breaksTooMuch) {
            if (!breaksTooMuch && takesStepsNow(bcc)) {
                getsOn();
                return onTick(false, isSafeToCancel, recursions + 1);
            }
            boolean goesOn = leavesItForLater(bcc) && !(breaksTooMuch && leftForLater.isEmpty());
            if (whyClosesUp == null) { // not with holes in the walls
                whyClosesUp = breaksTooMuch ? BREAKS_TOO_MUCH : GOING_ROUND;
                goesOn |= leftForLater.removeIf(pos -> (undone.containsKey(pos) || everRight.contains(BetterBlockPos.longHash(pos))) && incorrectPositions.contains(pos));
            }
            if (!goesOn) {
                return pauseGoingRound(isSafeToCancel, recursions, breaksTooMuch ? BREAKS_TOO_MUCH : whyClosesUp != null ? whyClosesUp : GOING_ROUND);
            }
            logDebug("Got nothing done here for a while, so on with what's further away");
            brokenOther = 0;
            brokenGround = 0;
        }
        if (Baritone.settings().distanceTrim.value) {
            trim(bcc);
        }

        goesThrough = brokenOnOurWay();
        if (!goesThrough.isEmpty() && baritone.getPathingBehavior().getCurrent() != null) {
            wentThroughAt = turnedTicks;
        }
        Optional<Tuple<Placement, BlockState>> underDam = searchUnderDam(bcc);
        if (underDam.isPresent() && isSafeToCancel && standsStill()) {
            if (ticks <= 0) {
                place(underDam.get().getA(), underDam.get().getB());
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        onlyOnesToClickOn = findOnlyOnesToClickOn(bcc, turning, nothingToClickOn); // we may only just have put it there
        Optional<Tuple<BetterBlockPos, Rotation>> toBreak = toBreakNearPlayer(bcc);
        if (toBreak.isPresent() && isSafeToCancel && standsStill()) {
            // we'd like to pause to break this block
            // only change look direction if it's safe (don't want to fuck up an in progress parkour for example
            Rotation rot = toBreak.get().getB();
            BetterBlockPos pos = toBreak.get().getA();
            baritone.getLookBehavior().updateTarget(rot, true);
            MovementHelper.switchToBestToolFor(ctx, bcc.get(pos));
            if (breaksSneaking || isOnLadder() || ctx.player().isCrouching() || ctx.player().isShiftKeyDown()) {
                // really horrible bug where a block is visible for breaking while sneaking but not otherwise
                // so you can't see it, it goes to place something else, sneaks, then the next tick it tries to break
                // and is unable since it's unsneaked in the intermediary tick
                baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
            }
            if (ctx.isLookingAt(pos) || !breaksSneaking && ctx.playerRotations().isReallyCloseTo(rot)) {
                baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                double duration = MovementHelper.getMiningDurationTicks(bcc, pos.x, pos.y, pos.z, false);
                ticksToDig = duration < COST_INF ? duration : 0;
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (startsWithWhatHangs(bcc) || (goesThroughAgain(bcc) || closedInAStep(bcc)) && opensAWayIn(bcc)) {
            return onTick(false, isSafeToCancel, recursions + 1);
        }
        List<BlockState> desirableOnHotbar = new ArrayList<>();
        Optional<Placement> toPlace = searchForPlacables(bcc, desirableOnHotbar);
        if (toPlace.isPresent() && isSafeToCancel && standsStill() && ticks <= 0) {
            waitedToPlace = 0;
            place(toPlace.get(), desirableOnHotbar.get(desirableOnHotbar.size() - 1)); // the search ended with that one
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (toPlace.isPresent() && closesHoleAbove && !fillsWater && isSafeToCancel && standsStill()) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL); // if we set off to close it from above, we'd have to get back down for what we climb on
        }

        if (toPlace.isPresent() && isSafeToCancel && isLastOneAbove(ctx.playerFeet()) && waitedToPlace++ < MAX_WAIT_TO_PLACE) {
            // we've only just broken it, or are still falling. don't start to climb back up in the meantime: what we put
            // there for that would have to go again, and we'd have to get down through it once more
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }

        if (!toBreak.isPresent() && !toPlace.isPresent() && ticks <= 0 && isSafeToCancel && standsStill() && setsOneBehindUs(bcc)) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }

        if (Baritone.settings().allowInventory.value || part) {
            ArrayList<Integer> usefulSlots = new ArrayList<>();
            List<BlockState> noValidHotbarOption = new ArrayList<>();
            outer:
            for (BlockState desired : desirableOnHotbar) {
                for (int i = 0; i < 9; i++) {
                    if (mayBecome(i, desired) || part && makes(i, desired)) {
                        usefulSlots.add(i);
                        continue outer;
                    }
                }
                noValidHotbarOption.add(desired);
            }

            outer:
            for (int i = 9; i < 36; i++) {
                for (BlockState desired : noValidHotbarOption) {
                    if (mayBecome(i, desired) || part && makes(i, desired)) {
                        if (!baritone.getInventoryBehavior().attemptToPutOnHotbar(i, part ? keepingFireworks(usefulSlots) : usefulSlots::contains)) {
                            // awaiting inventory move, so pause
                            return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                        }
                        break outer;
                    }
                }
            }
        }

        boolean onlyHopeless = incorrectPositions.isEmpty();
        // with only the hotbar, what lies deeper in the bag isn't there to place, and all that's left to do is to take down
        // the pillar we've just come up on. then it's to be placed after all, and we put the pillar there again, for ever
        Goal goal = assemble(bcc, Baritone.settings().allowInventory.value || part ? approxPlaceable : approxPlaceable.subList(0, 9));
        if (goal == null) {
            if (incorrectPositions.isEmpty() && !onlyHopeless) {
                // nothing on the list turned out to be part of it, so look for more. that isn't being unable to do it
                return onTick(calcFailed, isSafeToCancel, recursions + 1);
            }
            goal = assemble(bcc, approxPlaceable); // we're far away, so assume that we have our whole inventory to recalculate placeable properly
            if (goal == null && toPlace.isPresent() && waitedToPlace++ < MAX_WAIT_TO_PLACE) {
                // that's one that depends on how it's placed, so it wasn't taken for one we have. we've found a way right
                // from here though, there's only the time after a break to wait for, or to land
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (goal == null && isDrying && waitedToDry > 0 && waitedToDry < MAX_WAIT_TO_DRY && waitedToDry % DRY_LOOK_TICKS != 0) {
                waitedToDry++; // looking at all of a big build every tick would freeze the game
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            if (goal == null) {
                if (!onlyHopeless) {
                    fullRecalc(bcc); // before giving up, see if there's more to do than what's on the list
                }
                isDrying = false;
                goal = assemble(bcc, approxPlaceable);
                if (goal == null && isDrying && waitedToDry++ < MAX_WAIT_TO_DRY) {
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (goal == null && isDrying && staysWet.addAll(wetNow)) {
                    goal = assemble(bcc, approxPlaceable);
                }
                if (goal == null && (turnedUnknown || lookForStandsAgain)) {
                    if (!turnedUnknown) { // or it would look at the same few again in the next tick, and never get to the others
                        lookForStandsAgain = false; // others have been built since we looked, and there may be a way now
                        turned.values().removeIf(stand -> !stand.isPresent());
                    }
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
                }
                if (goal == null && mayTakeBackWhatWeLack()) {
                    lackedBefore = lacks;
                    startsToTakeBack();
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                if (goal == null && opensAWayIn(bcc)) {
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                if (goal == null && looksOn) {
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (goal == null && takesStepsNow(bcc)) {
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                goal = assemble(bcc, approxPlaceable, !saidItsInTheBackpack && !(saidItLeavesOne && lacksOnlyAWay && !part && inLayers() && layer * layerHeight() < stopAtHeight));
            }
            if (goal == null) {
                if (!part && !Baritone.settings().allowInventory.value && ctx.player().getInventory().getNonEquipmentItems().stream().skip(9)
                        .anyMatch(stack -> stack.getItem() instanceof BlockItem && missing.keySet().stream().anyMatch(state -> state.getBlock() == ((BlockItem) stack.getItem()).getBlock()))) {
                    // the last of a stack is gone. whoever plays, or another mod, puts the next one there
                    if (!saidItsInTheBackpack) {
                        logDirect("Some of that is in your inventory, but only the hotbar is used. I go on once it's there, or set allowInventory to true");
                        saidItsInTheBackpack = true;
                    }
                    hotbarThatLacksIt = hotbar();
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                }
                if (lacksOnlyAWay && !part && inLayers() && layer * layerHeight() < stopAtHeight) { // one door in a hillside, and a whole house waited for it
                    if (!saidItLeavesOne) {
                        saidItLeavesOne = true;
                        logDirect("Leaves that one out for now, and goes on with the next layer");
                    }
                    layer++;
                    closesGaps = false;
                    onlyNewLayer = false;
                    return onTick(calcFailed, isSafeToCancel, recursions + 1);
                }
                if (Baritone.settings().skipFailedLayers.value && inLayers() && layer * layerHeight() < realSchematic.heightY()) {
                    logDirect("Skipping layer that I cannot construct! Layer #" + layer);
                    layer++;
                    closesGaps = false;
                    onlyNewLayer = incorrectPositions.isEmpty() && (waitsForBelow == null || waitsForBelow.isEmpty()); // or there's something on the list that we'd lose
                    return onTick(calcFailed, isSafeToCancel, recursions + 1);
                }
                if (turnedUnknown) {
                    return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE); // the next tick knows more
                }
                if (!leftForLater.isEmpty()) {
                    if (leftSome || whyClosesUp != null) {
                        return pauseGoingRound(isSafeToCancel, recursions, whyClosesUp != null ? whyClosesUp : GOING_ROUND);
                    }
                    leftForLater.clear(); // everything else is done
                    return onTick(false, isSafeToCancel, recursions + 1);
                }
                givesUpWith = "Unable to do it. Pausing. resume to resume, cancel to cancel";
                return onTick(false, isSafeToCancel, recursions + 1);
            }
        }
        waitedToDry = 0;
        saidItsInTheBackpack = false;
        lookForStandsAgain |= part && !turnedUnknown; // somebody else may put something there to place it against, too far away for us to notice
        BetterBlockPos feet = ctx.playerFeet();
        // leaning out over the edge he is there already, and nobody leads him there over a step. so back onto the block first
        BetterBlockPos standsOn = baritone.getPathingBehavior().pathStart();
        boolean hangsOver = ctx.player().onGround() && !standsOn.equals(feet) && !goal.isInGoal(standsOn.x, standsOn.y, standsOn.z);
        if (toBreak.isPresent() || toPlace.isPresent() || ticks > 0 || !standsStill() || !goal.isInGoal(feet.x, feet.y, feet.z)) {
            stoodInVain = 0;
            ticksToTheMiddle = 0;
        } else if (stoodInVain > 1 && ctx.player().onGround() && ticksToTheMiddle < MAX_WAY_TO_THE_MIDDLE && (hangsOver ? walkTo(VecUtils.getBlockPosCenter(standsOn), 0.15) : walkToTheMiddle(bcc, feet))) {
            ticksToTheMiddle++;
        } else if (++stoodInVain > MAX_STAND_IN_VAIN) {
            if (stoodInVain <= MAX_STAND_IN_VAIN + MAX_CUT_FREE && isBlindedByAPlant(bcc)) {
                baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true); // wherever we look, that's what we hit
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            stoodInVain = 0;
            ticksToTheMiddle = 0;
            notFrom(bcc, feet);
        }
        if (goal.isInGoal(feet.x, feet.y, feet.z) && isOnLadder()) {
            baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        }
        goal = seesItThrough(goal, feet);
        checkPretending(bcc, feet, toBreak.isPresent() || toPlace.isPresent() || goal.isInGoal(feet.x, feet.y, feet.z));
        if (!nowDown.isEmpty() && !digsToSteps) {
            LongOpenHashSet mayGo = new LongOpenHashSet();
            Stream.concat(nowDown.stream(), laterDown.stream()).forEach(pos -> mayGo.add(BetterBlockPos.longHash(pos)));
            return new PathingCommandContext(goal, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walkOnly(mayGo, bcc, false));
        }
        return new PathingCommandContext(goal, PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, bcc);
    }

    /**
     * With nothing below us we'd slide down before there's time to place anything, and climb up to the same place again,
     * for ever. Holding on takes sneaking, and at the very top there's only the ladder below
     */
    private boolean isOnLadder() {
        if (ctx.player().onGround()) {
            return false;
        }
        BetterBlockPos feet = ctx.playerFeet();
        return MovementHelper.isClimbable(ctx.world().getBlockState(feet).getBlock()) || MovementHelper.isClimbable(ctx.world().getBlockState(feet.below()).getBlock());
    }

    /**
     * Paths end anywhere in the last block, and at its edge we're in the way of what goes right beside us. Only to see the
     * bottom of a column in the water we have to get there
     *
     * @return Whether we're still on the way
     */
    private boolean walkToTheMiddle(BuilderCalculationContext bcc, BetterBlockPos feet) {
        Optional<BetterBlockPos> column = mayBreakKept ? Optional.empty() : columnBeside(bcc, feet);
        Vec3 middle = column.isPresent() ? VecUtils.getBlockPosCenter(feet).add((column.get().x - feet.x) * TO_THE_EDGE, 0, (column.get().z - feet.z) * TO_THE_EDGE) : turned.entrySet().stream()
                .filter(place -> (isAtTheEdge(feet, place.getKey()) || leanFrom(feet, place.getKey()) != null) && place.getValue().isPresent() && place.getValue().get().isInGoal(feet.x, feet.y, feet.z) && incorrectPositions.contains(place.getKey()))
                .map(place -> whereToStandIn(feet, place.getKey())).findFirst().orElseGet(() -> VecUtils.getBlockPosCenter(feet));
        return walkTo(middle, 0.15);
    }

    private boolean walkTo(Vec3 middle, double nearEnough) {
        double x = middle.x - ctx.player().getX();
        double z = middle.z - ctx.player().getZ();
        if (Math.max(Math.abs(x), Math.abs(z)) < nearEnough) {
            return false;
        }
        Rotation there = RotationUtils.calcRotationFromVec3d(ctx.playerHead(), new Vec3(middle.x, ctx.playerHead().y, middle.z), ctx.playerRotations());
        baritone.getLookBehavior().updateTarget(there.withPitch(ctx.playerRotations().getPitch()), false);
        baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
        baritone.getInputOverrideHandler().setInputForceState(Input.MOVE_FORWARD, true);
        return true;
    }

    private void place(Placement placement, BlockState what) {
        baritone.getLookBehavior().updateTarget(placement.rot, true);
        ctx.player().getInventory().setSelectedSlot(placement.hotbarSelection);
        baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, placement.sneaks || isOnLadder());
        if (mayClick(placement, what)) {
            lastPlaced = turnedTicks;
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
        }
    }

    /**
     * Blocks go to any other slot first, because whoever may have to fly later needs fireworks at hand
     */
    private Predicate<Integer> keepingFireworks(List<Integer> usefulSlots) {
        Predicate<Integer> keep = slot -> usefulSlots.contains(slot) || ElytraBehavior.isFireworks(ctx.player().getInventory().getNonEquipmentItems().get(slot));
        return baritone.getInventoryBehavior().getTempHotbarSlot(keep).isPresent() ? keep : usefulSlots::contains;
    }

    /**
     * Whether what is in that slot makes this block, in whatever way it's placed
     */
    private boolean makes(int slot, BlockState desired) {
        ItemStack stack = ctx.player().getInventory().getNonEquipmentItems().get(slot);
        return stack.getItem() instanceof BlockItem && stack.getItem() == desired.getBlock().asItem();
    }

    /**
     * Whether nothing of it is left when it's broken, or next to nothing. Four of them went through seven panes of a castle as if
     * those were any wall, and at the end it was five short
     */
    static boolean isGoneForGood(BlockState state) {
        return state.getSoundType() == SoundType.GLASS;
    }

    /**
     * Whether it takes more than having the item: stairs have to be placed from the right side, and a torch on a wall is
     * another block than the item says
     */
    private static boolean isTurned(BlockState desired) {
        return Block.byItem(desired.getBlock().asItem()) != desired.getBlock() || desired.getProperties().stream().anyMatch(property -> TURNED_PROPS.contains(property.getName()));
    }

    /**
     * For a part, where to stand so that a block gets its right way round. That's worked out for a few of them in every tick
     *
     * @return empty if there is no such place yet, and {@code null} if that isn't known
     */
    private Optional<Goal> whereToTurn(BetterBlockPos pos, BlockState desired) {
        Optional<Goal> known = turned.get(pos);
        // there may be more to place it against by now. until we've looked again it stays as it was, or we'd set off for somewhere else
        if (known == null ? turnedThisTick < TURNED_PER_TICK : turnedTicks - turnedAt.get(pos) >= TURNED_TICKS && turnedThisTick < (turnedWasUnknown ? 1 : TURNED_PER_TICK)) {
            turnedThisTick++;
            known = standsToPlace(pos, desired);
            turned.put(pos, known);
            turnedAt.put(pos, turnedTicks);
        }
        turnedUnknown |= known == null;
        return known;
    }

    private boolean hasSomethingBeside(BetterBlockPos pos) {
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        return Arrays.stream(Direction.values()).anyMatch(side -> canBeClicked(bsi, pos.relative(side)));
    }

    /**
     * Not only full blocks: in the middle of a roof there is nothing but slabs or stairs beside it. The same as what
     * possibleToPlace tries to click on, or we'd have no place to stand for a block that could be placed
     */
    private static boolean canBeClicked(BlockStateInterface bsi, BlockPos pos) {
        return !MovementHelper.isReplaceable(pos.getX(), pos.getY(), pos.getZ(), bsi.get0(pos), bsi);
    }

    private Optional<Goal> standsToPlace(BetterBlockPos pos, BlockState desired) {
        leans.remove(pos.asLong());
        List<Goal> stands = standsToPlace(pos, desired, true);
        if (stands.isEmpty() && part) {
            stands = leansToPlace(pos, desired);
        }
        if (stands.isEmpty() && (part || !(ctx.world().getBlockState(pos).getBlock() instanceof AirBlock))) {
            stands = standsToPlace(pos, desired, false); // it has to put something under its feet first
        }
        return stands.isEmpty() ? Optional.empty() : Optional.of(new GoalComposite(stands.toArray(new Goal[0])));
    }

    /**
     * Stairs that go up along a wall away from another one: where to stand for that is in the wall. With our back to it we
     * look the right way from beside them too, though not from the middle of a block
     */
    private List<Goal> leansToPlace(BetterBlockPos pos, BlockState desired) {
        List<Goal> stands = new ArrayList<>();
        double eyes = ctx.player().getEyeHeight(Pose.CROUCHING);
        double reach = ctx.playerController().getBlockReachDistance() - 0.2;
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        BlockPos below = pos.below();
        VoxelShape shape = bsi.get0(below).getShape(ctx.world(), below);
        if (shape.isEmpty() || !canBeClicked(bsi, below)) {
            return stands;
        }
        AABB aabb = shape.bounds();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos stand = pos.relative(side);
            if (standsInVain.contains(stand) || !MovementHelper.canWalkOn(bsi, stand.getX(), stand.getY() - 1, stand.getZ())
                    || !MovementHelper.canWalkThrough(bsi, stand.getX(), stand.getY(), stand.getZ()) || !MovementHelper.canWalkThrough(bsi, stand.getX(), stand.getY() + 1, stand.getZ())) {
                continue;
            }
            for (Direction wall : new Direction[]{side.getClockWise(), side.getCounterClockWise()}) {
                Vec3 lean = Vec3.atBottomCenterOf(stand).add(wall.getStepX() * LEAN_ON_THE_WALL - side.getStepX() * LEAN_FORWARD, 0, wall.getStepZ() * LEAN_ON_THE_WALL - side.getStepZ() * LEAN_FORWARD);
                Vec3 from = lean.subtract(wall.getStepX() * 0.1, 0, wall.getStepZ() * 0.1).add(0, eyes, 0); // no nearer to it than that
                for (Vec3 at : whereToClick(shape, Direction.DOWN)) {
                    Vec3 click = new Vec3(below.getX() + aabb.minX * at.x + aabb.maxX * (1 - at.x), below.getY() + aabb.maxY, below.getZ() + aabb.minZ * at.z + aabb.maxZ * (1 - at.z));
                    if (canPlaceFrom(ctx.world(), from, click, below, Direction.DOWN, reach, desired)) {
                        leans.computeIfAbsent(pos.asLong(), there -> new HashMap<>()).put(stand.asLong(), lean);
                        stands.add(new GoalStand(stand, pos.y));
                        break;
                    }
                }
            }
        }
        return stands;
    }

    private Vec3 leanFrom(BlockPos stand, BlockPos pos) {
        Map<Long, Vec3> there = leans.get(pos.asLong());
        return there == null ? null : there.get(stand.asLong());
    }

    private List<Goal> standsToPlace(BetterBlockPos pos, BlockState desired, boolean onGround) {
        List<Goal> stands = new ArrayList<>();
        double eyes = ctx.player().getEyeHeight(Pose.CROUCHING);
        double reach = ctx.playerController().getBlockReachDistance() - 0.2;
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        List<BlockPos> free = new ArrayList<>();
        boolean fromBelow = canBeClicked(bsi, pos.above()) && isRightSide(Direction.UP, desired) && isUpToTheClick(bsi, pos, desired) && !closesInAWall(bsi, pos) || onlyHangs(bsi, pos, desired);
        for (BlockPos stand : BlockPos.betweenClosed(pos.offset(-2, fromBelow ? -2 : -1, -2), pos.offset(2, part || !onGround ? 1 : MAX_LOOK_DOWN, 2))) {
            if (stand.getY() - pos.y > 1 && !isAtTheEdge(stand, pos)) {
                continue;
            }
            if (stand.getX() == pos.x && stand.getZ() == pos.z && stand.getY() <= pos.y && (stand.getY() > pos.y - 2 || !fromBelow) || standsInVain.contains(stand) || pos.y - stand.getY() == 1 && !isUpToTheClick(bsi, pos, desired) && bsi.get0(pos.x, pos.y + 1, pos.z).getBlock() instanceof AirBlock) {
                continue; // it would be in the way itself, or that wasn't any good, or we don't place anything that far up
            }
            if (bsi.get0(stand).getBlock() instanceof LiquidBlock && bsi.get0(stand.below()).getBlock() instanceof LiquidBlock) {
                continue; // there we'd swim, and we only place something with our feet on the ground
            }
            BlockState below = onGround ? null : placeAt(stand.getX(), stand.getY() - 1, stand.getZ(), bsi.get0(stand.below()));
            if (below != null && isUpToTheClick(bsi, stand.below(), dry(below))) {
                continue; // another one of them goes there. below our feet it would turn out the wrong way round
            }
            if (MovementHelper.canWalkThrough(bsi, stand.getX(), stand.getY(), stand.getZ()) && MovementHelper.canWalkThrough(bsi, stand.getX(), stand.getY() + 1, stand.getZ())
                    && MovementHelper.canWalkOn(bsi, stand.getX(), stand.getY() - 1, stand.getZ()) == onGround) {
                free.add(stand.immutable());
            }
        }
        if (!part) { // there may be more than we take. a part is done sooner without that, the nearest are more often in the way of the next one
            free.sort(Comparator.comparingDouble(stand -> stand.distSqr(pos)));
        }
        for (Direction against : Direction.values()) {
            BlockPos on = pos.relative(against);
            BlockState there = ctx.world().getBlockState(on);
            VoxelShape shape = there.getShape(ctx.world(), on);
            // also slabs and stairs, like possibleToPlace. whether we hit them is looked at below
            if (isPartOf(there, desired) || shape.isEmpty() || !bsi.worldBorder.canPlaceAt(on.getX(), on.getZ()) || MovementHelper.isReplaceable(on.getX(), on.getY(), on.getZ(), there, bsi)) {
                continue;
            }
            AABB aabb = shape.bounds();
            for (Vec3 side : whereToClick(shape, against)) {
                Vec3 click = new Vec3(on.getX() + aabb.minX * side.x + aabb.maxX * (1 - side.x), on.getY() + aabb.minY * side.y + aabb.maxY * (1 - side.y), on.getZ() + aabb.minZ * side.z + aabb.maxZ * (1 - side.z));
                for (BlockPos stand : free) {
                    Goal goal = new GoalStand(stand, pos.y);
                    if (stands.contains(goal)) {
                        continue;
                    }
                    if (canPlaceFrom(ctx.world(), whereToStandIn(stand, pos).add(0, eyes, 0), click, on, against, isAtTheEdge(stand, pos) ? reach + 0.15 : reach, desired)) {
                        stands.add(goal);
                        if (stands.size() >= TURNED_STANDS) {
                            return stands;
                        }
                    }
                }
            }
        }
        return stands;
    }

    /**
     * Whether a part of a wall is still missing beside it, like behind the stairs under the edge of a roof. With those there
     * first, from down on the ground, nobody sees where that goes any more, and several who build together never get done
     */
    private boolean closesInAWall(BlockStateInterface bsi, BlockPos pos) {
        return part && partOf != null && Direction.Plane.HORIZONTAL.stream().map(pos::relative).anyMatch(beside -> {
            BlockState wanted = canBeClicked(bsi, beside) ? null : partOf.planned(beside.getX(), beside.getY(), beside.getZ(), bsi.get0(beside));
            return wanted != null && MovementHelper.isBlockNormalCube(wanted);
        });
    }

    private boolean canPlaceFrom(BlockGetter world, Vec3 eyes, Vec3 click, BlockPos on, Direction against, double reach, BlockState desired) {
        Vec3 way = click.subtract(eyes);
        if (way.x * against.getStepX() + way.y * against.getStepY() + way.z * against.getStepZ() <= 0 || way.length() > reach) {
            return false; // that side can't be seen from there
        }
        BlockHitResult hit = world.clip(new ClipContext(eyes, click.add(way.scale(0.02)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, ctx.player()));
        AABB us = ctx.player().getDimensions(Pose.CROUCHING).makeBoundingBox(eyes.subtract(0, ctx.player().getEyeHeight(Pose.CROUCHING), 0)).deflate(0.01); // we lean right up to it
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(on) && hit.getDirection() == against.getOpposite()
                && hasAnyItemThatWouldPlace(desired, hit, RotationUtils.calcRotationFromVec3d(eyes, click, ctx.playerRotations()), 36, true, false, us).isPresent();
    }

    /**
     * Whether from there we'd look down into a hole that is too deep to be seen into from any further away
     */
    private static boolean isAtTheEdge(BlockPos stand, BlockPos pos) {
        int down = stand.getY() - pos.getY();
        return down > 1 && down <= MAX_LOOK_DOWN && Math.abs(stand.getX() - pos.getX()) + Math.abs(stand.getZ() - pos.getZ()) == 1;
    }

    /**
     * In the middle of that block, or nearer to such a hole
     */
    private Vec3 whereToStandIn(BlockPos stand, BlockPos pos) {
        Vec3 lean = leanFrom(stand, pos);
        if (lean != null) {
            return lean;
        }
        Vec3 middle = Vec3.atBottomCenterOf(stand);
        return isAtTheEdge(stand, pos) ? middle.add((pos.getX() - stand.getX()) * LEAN_OVER, 0, (pos.getZ() - stand.getZ()) * LEAN_OVER) : middle;
    }

    /**
     * Where to dig our way to when there's nowhere to stand to place that, like at the bottom of a deep hole. Only where it
     * would then turn out the right way round, or we'd dig one side of it after the other
     */
    private List<Goal> standsToDigFor(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
        List<Goal> stands = new ArrayList<>();
        boolean sparesGround = closedItOurselves(bcc, pos);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = pos.y - 1; y <= pos.y + 1; y++) {
                BetterBlockPos stand = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (sparesGround && Stream.of(stand, stand.above()).anyMatch(cell -> !isRoom(bcc, cell) && bcc.getSchematic(cell.x, cell.y, cell.z, bcc.bsi.get0(cell)) == null)) {
                    continue;
                }
                if (standsInVain.contains(stand) || !canMakeRoom(bcc, stand) || !canMakeRoom(bcc, stand.above()) || isDeep(bcc, stand) || !MovementHelper.canWalkOn(bcc.bsi, stand.x, stand.y - 1, stand.z)) {
                    continue;
                }
                if (wouldDoFrom(pos, desired, stand, at -> at.equals(stand) || at.equals(stand.above()) ? Blocks.AIR.defaultBlockState() : ctx.world().getBlockState(at))) {
                    stands.add(new GoalStand(stand, pos.y));
                }
            }
        }
        return stands;
    }

    /**
     * Working that out for each of a hundred of them in every tick would make the game jerk
     *
     * @return Those that there were any for
     */
    private List<BetterBlockPos> nearestWithGoals(List<BetterBlockPos> all, Function<BetterBlockPos, List<Goal>> goalsFor, List<Goal> to) {
        BetterBlockPos feet = ctx.playerFeet();
        List<BetterBlockPos> found = new ArrayList<>();
        for (BetterBlockPos pos : all.stream().sorted(Comparator.comparingDouble(feet::distSqr)).collect(Collectors.toList())) {
            List<Goal> goals = goalsFor.apply(pos);
            to.addAll(goals);
            if (!goals.isEmpty()) {
                found.add(pos);
                if (found.size() >= MAX_AT_ONCE) {
                    break;
                }
            }
        }
        return found;
    }

    private List<Goal> standsToGetTo(BuilderCalculationContext bcc, BetterBlockPos pos, boolean mayDig) {
        Optional<Goal> stand = whereToTurn(pos, bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)));
        return stand == null ? Collections.emptyList() : stand.map(Collections::singletonList).orElseGet(() -> mayDig ? standsToDigFor(bcc, pos) : Collections.emptyList());
    }

    /**
     * Whether it could be placed the right way round from there, in a world that isn't quite like that yet
     */
    private boolean wouldDoFrom(BetterBlockPos pos, BlockState desired, BetterBlockPos stand, Function<BlockPos, BlockState> then) {
        BlockGetter world = with(then);
        Vec3 eyes = whereToStandIn(stand, pos).add(0, ctx.player().getEyeHeight(Pose.CROUCHING), 0);
        double reach = ctx.playerController().getBlockReachDistance() - 0.2;
        for (Direction against : Direction.values()) {
            BlockPos on = pos.relative(against);
            BlockState there = world.getBlockState(on);
            VoxelShape shape = there.getShape(world, on);
            if (shape.isEmpty() || there.canBeReplaced()) {
                continue;
            }
            AABB aabb = shape.bounds();
            for (Vec3 side : whereToClick(shape, against)) {
                Vec3 click = new Vec3(on.getX() + aabb.minX * side.x + aabb.maxX * (1 - side.x), on.getY() + aabb.minY * side.y + aabb.maxY * (1 - side.y), on.getZ() + aabb.minZ * side.z + aabb.maxZ * (1 - side.z));
                if (canPlaceFrom(world, eyes, click, on, against, reach, desired)) {
                    return true;
                }
            }
        }
        return false;
    }

    private BlockGetter with(Function<BlockPos, BlockState> then) {
        return new BlockGetter() {
            @Override
            public BlockEntity getBlockEntity(BlockPos at) {
                return ctx.world().getBlockEntity(at);
            }

            @Override
            public BlockState getBlockState(BlockPos at) {
                return then.apply(at);
            }

            @Override
            public FluidState getFluidState(BlockPos at) {
                return getBlockState(at).getFluidState();
            }

            @Override
            public int getHeight() {
                return ctx.world().getHeight();
            }

            @Override
            public int getMinY() {
                return ctx.world().getMinY();
            }
        };
    }

    /**
     * Whether there would be room beside it without what we've built. Nobody wants the hill behind it dug up for that
     */
    private boolean closedItOurselves(BuilderCalculationContext bcc, BetterBlockPos pos) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = pos.y - 1; y <= pos.y + 1; y++) {
                BetterBlockPos stand = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (Stream.of(stand, stand.above()).allMatch(cell -> isRoom(bcc, cell) || ours.contains(BetterBlockPos.longHash(cell)))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean canMakeRoom(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        return isRoom(bcc, pos) || (GROUND.contains(there.getBlock()) || bcc.getSchematic(pos.x, pos.y, pos.z, there) != null) // somebody's chest or wall isn't ours to take out
                && MovementHelper.getMiningDurationTicks(bcc, pos.x, pos.y, pos.z, there, false) < COST_INF;
    }

    private boolean recalc(BuilderCalculationContext bcc) {
        if (incorrectPositions != null && (setsWhatOpens || takesFootingDown && !part && !climbsForTheLast)) { // looking at all of it every tick would freeze the game
            recalcNearby(bcc);
            opensToGetOut &= takesFootingDown && !bcc.isBeyondTheEdge(ctx.playerFeet().x, ctx.playerFeet().y, ctx.playerFeet().z);
            // closed as soon as it's open, a wall two thick would never let us out
            if (incorrectPositions.isEmpty() || opensToGetOut && undone.keySet().containsAll(incorrectPositions)) {
                return false;
            }
            setsWhatOpens = false;
            stopsTakingDown();
        }
        if (incorrectPositions == null) {
            fullRecalc(bcc);
            if (!isLackingAnything()) {
                return false;
            }
        }
        recalcNearby(bcc);
        if (incorrectPositions.isEmpty()) {
            fullRecalc(bcc);
        }
        return isLackingAnything();
    }

    // what nobody can place doesn't keep the next layer from being built, he says so once all of them are done
    private boolean isLackingAnything() {
        return !incorrectPositions.isEmpty() || !missing.isEmpty() || !inTheWay.isEmpty()
                || (!wouldNotStay.isEmpty() || outsideWorld > 0) && !(inLayers() && layer * layerHeight() < stopAtHeight);
    }

    // on the way through it, or as it was placed. far away we don't see it any more, so remember it
    private void noteWhetherOpen(BetterBlockPos pos, BlockState current, BlockState desired, boolean isRight) {
        if (desired == null || !opensByHand(desired) || desired.hasProperty(DoorBlock.HALF) && desired.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) {
            return;
        }
        if (isRight && isOpenOtherwise(current, desired) && (!part || desired.getValue(BlockStateProperties.OPEN) || partOf != null && partOf.isLastLook())) { // before that others still go in and out
            opened.putIfAbsent(pos, 0);
        } else if (!setsWhatOpens) {
            opened.remove(pos);
        }
    }

    // two that were there before the build. only breaking one of them would join them, and all that's in it would lie around
    private void noteSmallChests(BlockPos pos, BlockState current, BlockState desired, boolean isRight) {
        if (desired == null || !(desired.getBlock() instanceof ChestBlock) || Baritone.settings().buildIgnoreExisting.value) {
            return;
        }
        if (isRight && staysAnotherChest(current, desired, pos)) {
            smallChests.add(pos);
        } else {
            smallChests.remove(pos);
        }
    }

    /**
     * Doors are placed shut, and we open them to get through and leave them open. Once everything else is done, open or shut
     * them the way they should be, without breaking or placing anything for it. Going to the next one we may have to go
     * through one again, so not without an end
     *
     * @return null if there is nothing left to do
     */
    /**
     * To be called for every block that a movement has put down to go on
     */
    public void onFooting(BetterBlockPos pos) {
        if (isActive() && part) {
            onItsWay.add(pos);
        }
        if (isActive() && origin != null && (!part || tidies && takesFootingDown && climbsToFooting)) { // alone also those of a way that was on already when he began to take them down
            footing.put(pos, ctx.world().getBlockState(pos).getBlock());
            if (pos.y == ctx.playerFeet().y - 3) {
                stepsDown.add(pos);
            }
            if (takesFootingDown) {
                climbedOn.add(pos);
            }
        }
    }

    private boolean staysInside() {
        // what it's just climbing on doesn't count, or in a yard between the walls each new step would end the way up
        // and for the last of a flag it has to go up outside. with its first step there it turned round, took that away and began again
        return part && tidies && incorrectPositions != null && stepsInside().anyMatch(pos -> !climbedOn.contains(pos))
                && incorrectPositions.stream().noneMatch(pos -> !outOfReach.contains(pos) && partOf.isPlacedFromOutside(pos.x, pos.y, pos.z));
    }

    private Stream<BetterBlockPos> stepsInside() {
        return incorrectPositions.stream().filter(pos -> !outOfReach.contains(pos) && !partOf.isOutOfTheWalls(pos.x, pos.y, pos.z));
    }

    /**
     * For a part, whether all there's left to do is to take away what somebody has climbed on. If each of those went on its
     * own, the near ones first, he'd have to climb on new ones to get at those further out, for ever
     */
    private boolean isOnlyFooting(BuilderCalculationContext bcc) {
        footing.clear();
        for (BetterBlockPos pos : incorrectPositions) {
            BlockState there = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
            if (desired == null || there.getBlock() instanceof AirBlock && desired.getBlock() instanceof AirBlock) {
                continue;
            }
            if (!isFooting(there, desired)) {
                return false;
            }
            footing.put(pos, there.getBlock());
        }
        boolean isOnlyThat = !footing.isEmpty();
        footing.keySet().removeAll(outOfReach); // what is like any other block again can be got at in other ways
        return isOnlyThat;
    }

    /**
     * Each layer would wait until everything is gone that we've climbed on for the one before, and to get up there for that
     * takes more of them, for ever, or until the next layer needs the same ones again. Without layers it's the same up on a
     * roof. So what has nothing of the plan above it stays until the end, and goes with what stands beside the build. In
     * survival only in layers, and for as long as there are enough blocks for it. Out of sight
     * it's still there, or we'd forget it at the other end
     */
    private boolean staysForNow(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState current, BlockState desired) {
        return stepsStay && !part && footing.containsKey(pos) && desired != null && desired.getBlock() instanceof AirBlock && keepsStepsInPlan()
                && (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || isThrowawayInTheWay(current, desired) && isStill(current.getBlock(), footing.get(pos)))
                && (allStepsStay || isOpenAbove(pos.x, pos.y, pos.z));
    }

    /**
     * On the way up to what's missing he came past his last steps and took those out first, as they were nearer. So he had to
     * put up new ones, for ever. When he hasn't placed anything for that long all of them stay, and when that doesn't help
     * either it's the other way round again
     */
    private void turnsToHisSteps(BuilderCalculationContext bcc) {
        if (built != builtBefore) {
            builtBefore = built;
            ticksNothingBuilt = 0;
        } else if (!part && !takesBack && !takesFootingDown && !looksOn && wayIn == null && incorrectPositions != null && ++ticksNothingBuilt > TOO_LONG) { // goesIn needs those
            ticksNothingBuilt = 0;
            if (allStepsStay || incorrectPositions.stream().filter(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)).map(pos -> bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))).anyMatch(desired -> desired != null && !(desired.getBlock() instanceof AirBlock))) {
                allStepsStay = !allStepsStay;
                logDebug("Nothing placed for a long time. What he has climbed on " + (allStepsStay ? "stays" : "goes"));
                incorrectPositions = null;
            }
        }
    }

    private void countNothingNew() {
        if (everRight.size() != newBefore) {
            newBefore = everRight.size();
            ticksNothingNew = 0;
        } else if (!part && !takesBack && !takesFootingDown && !looksOn && wayIn == null) {
            ticksNothingNew++;
        }
    }

    /**
     * The last brick of a wall, with others all around it. There were ways to it, one over the wall and one through it, and up
     * on the first step to one of them the other was the shorter one. A whole keep waited for that brick
     */
    private boolean lacksFew(BuilderCalculationContext bcc) {
        if (part || noWayInWith == built) {
            return false;
        }
        long missing = incorrectPositions.stream().filter(pos -> bcc.bsi.get0(pos).getBlock() instanceof AirBlock).limit(MAX_LEFT_OVER + 1).count();
        return missing > 0 && missing <= MAX_LEFT_OVER;
    }

    /**
     * All of the plan stands, and what he has climbed on is still in a room that he has closed. Each search for a way in there
     * ran out of time and took him to wherever it had got to, for ever
     */
    private boolean getsToNoMoreSteps(BuilderCalculationContext bcc) {
        if (part || takesBack || takesFootingDown || looksOn || wayIn != null) {
            return false;
        }
        if (everRight.size() != fewestLeftWith) { // what he puts back into a hole in the wall isn't new
            fewestLeftWith = everRight.size();
            fewestLeft = Integer.MAX_VALUE;
        }
        if (incorrectPositions.size() < fewestLeft) {
            fewestLeft = incorrectPositions.size();
            ticksFewestLeft = 0;
        }
        return ++ticksFewestLeft > (hasShutStepsIn && noWayInWith != built ? TICKS_TO_THE_NEXT_STEP : MAX_TICKS_TO_A_STEP) && /* or he has just looked and found none */ !incorrectPositions.isEmpty() && incorrectPositions.size() <= MAX_LEFT_OVER
                && incorrectPositions.stream().filter(pos -> !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || !isThrowawayInTheWay(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))))
                .count() < (hasShutStepsIn ? incorrectPositions.size() : 1); // or what he has taken out for the one before
    }

    /**
     * Only steps are left, and when he puts one down to get to those it's wrong as well and nearer
     */
    private boolean takesNewOnesAway(BuilderCalculationContext bcc) {
        if (part || takesBack || takesFootingDown) {
            return false;
        }
        int left = incorrectPositions.size();
        if (left == 0 || !isOnlyStepsLeft(bcc)) {
            fewestSteps = Integer.MAX_VALUE;
            return false;
        }
        if (left < fewestSteps) {
            fewestSteps = left;
            timesMoreAgain = 0;
            newPlaces.clear();
        } else if (left > fewestSteps && stepsBefore.size() == fewestSteps) {
            timesMoreAgain++;
            incorrectPositions.stream().filter(pos -> !stepsBefore.contains(pos)).forEach(newPlaces::add);
        }
        stepsBefore.clear();
        stepsBefore.addAll(incorrectPositions);
        return timesMoreAgain >= (newPlaces.size() >= TAKES_NEW_ONES_AWAY ? TAKES_NEW_ONES_AWAY : TAKES_IT_AWAY_AGAIN) && isOneHighUp();
    }

    private boolean isOneHighUp() {
        return incorrectPositions.stream().anyMatch(pos -> pos.y > ctx.playerFeet().y + 3);
    }

    private boolean isOnlyStepsLeft(BuilderCalculationContext bcc) {
        return !part && incorrectPositions.stream().allMatch(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && isThrowawayInTheWay(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))));
    }

    /**
     * Two of them were left on the rim of a tower, thirteen high. He put down the first one to climb up there on, that was wrong as well
     * and nearer, so he took it away, and did the same a few blocks further on, for minutes. What is taken down at the end doesn't
     * count what it climbs on for that, so these go like those
     *
     * @return {@code null} once they're gone, or once that won't do either
     */
    private PathingCommand climbsForTheLastSteps(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        if (!isOnlyStepsLeft(bcc)) {
            stopsTakingDown();
            return null;
        }
        if (!takesFootingDown) { // or the one that it has just given up is back on the list, and it climbs for that again and again
            incorrectPositions.forEach(pos -> footing.putIfAbsent(pos, bcc.bsi.get0(pos).getBlock()));
        }
        return takeDownFooting(bcc, calcFailed, isSafeToCancel);
    }

    private void notesHowMuchIsLeft() {
        if (newOnes != leastLeftWith) {
            leastLeftWith = newOnes;
            leastLeft = Integer.MAX_VALUE;
        }
        leastLeft = Math.min(leastLeft, incorrectPositions.size());
    }

    /**
     * Whether something has come of going through the same block of a wall again and again. In a keep he went through a few of
     * them all the time, to the right ones and then to his own steps, and gave up on the last 65 of those
     */
    private boolean hasGotOnSince() {
        return newOnes > newOnesThen || leastLeftWith == newOnes && leastLeft < leastLeftThen;
    }

    private boolean keepsStepsInPlan() {
        return stepsStay && !part && !(inLayers() && Baritone.settings().layerOrder.value) && (ctx.playerController().getGameType().isCreative() || inLayers() && enoughToClimbOn);
    }

    private boolean isOpenAbove(int x, int y, int z) {
        return planTops().isOpenAbove(x, y, z);
    }

    private PlanTops planTops() {
        if (planTops == null) {
            planTops = new PlanTops(realSchematic == null ? schematic : realSchematic, origin); // the layers to come as well
        }
        return planTops;
    }

    /**
     * How high up there's something in each column. A search goes on with its own one when the build is over
     */
    private final class PlanTops {

        private final ISchematic plan;
        private final Vec3i origin;
        private final Map<Long, Integer> tops = new ConcurrentHashMap<>();

        private PlanTops(ISchematic plan, Vec3i origin) {
            this.plan = plan;
            this.origin = origin;
        }

        private boolean isOpenAbove(int x, int y, int z) {
            return y - origin.getY() > tops.computeIfAbsent(BlockPos.asLong(x, 0, z), column -> {
                int top = plan.heightY() - 1;
                while (top >= 0 && !(plan.inSchematic(x - origin.getX(), top, z - origin.getZ(), null) && !(plan.desiredState(x - origin.getX(), top, z - origin.getZ(), null, approxPlaceable).getBlock() instanceof AirBlock))) {
                    top--;
                }
                return top;
            });
        }
    }

    /**
     * One of them may be in the way after all, of where we'd stand or of what we'd click on
     *
     * @return whether there were any
     */
    private boolean takesStepsNow(BuilderCalculationContext bcc) {
        if (footing.keySet().stream().filter(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)).noneMatch(pos -> staysForNow(bcc, pos, bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))))) {
            return false;
        }
        logDebug("Takes down what it has climbed on before it goes on");
        stepsStay = false;
        noWayToAny = false;
        incorrectPositions = null;
        return true;
    }

    private static boolean isInPlan(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) != null;
    }

    /**
     * Something else is wrong now. It had just left all but the new ones, to take those down first, and then nobody knew of the
     * others any more: nine of them in a row stayed on the outside of a castle
     */
    private void stopsTakingDown() {
        if (takesFootingDown && !part && ++timesStopped <= MAX_TIMES_STOPPED) {
            leftFooting.forEach(footing::putIfAbsent);
            leftFooting.clear();
        }
        takesFootingDown = false;
    }

    // what is in the plan isn't left standing, that's then done like everything else that is wrong
    private void leavesFooting(BuilderCalculationContext bcc, Set<BetterBlockPos> left) {
        int inPlan = part ? 0 : (int) left.stream().filter(pos -> isInPlan(bcc, pos)).count();
        leftSteps |= inPlan > 0;
        left.stream().filter(pos -> !isInPlan(bcc, pos)).forEach(pos -> leftFooting.put(pos, footing.get(pos)));
        footingLeft += left.size() - inPlan;
    }

    /**
     * To be called on every tick, during a pause too. Once it's gone, what is there later is somebody else's, also when
     * that's the same kind of block
     */
    public void forgetLostFooting() {
        if (footing.isEmpty() || ctx.world() == null || dimension != null && ctx.world().dimension() != dimension) {
            return;
        }
        forgetFooting(footing.entrySet().stream().filter(there -> ctx.world().hasChunk(there.getKey().x >> 4, there.getKey().z >> 4) && !isStill(ctx.world().getBlockState(there.getKey()).getBlock(), there.getValue()))
                .map(Map.Entry::getKey).collect(Collectors.toSet()));
    }

    private void forgetFooting(Set<BetterBlockPos> gone) {
        boolean fewer = footing.keySet().removeAll(gone) && !climbedOn.containsAll(gone);
        climbedOn.retainAll(footing.keySet());
        if (takesFootingDown && fewer) {
            ticksTakingDown = 0;
            standsInVain.clear();
            climbedOnBefore = climbedOn.size();
            comesDownAgain = true;
            if (leftOnlyThose <= MAX_LEFT_ONLY_THOSE) {
                climbs = 0; // there may be more columns than that
            }
            stepsGone++;
        }
    }

    // grass grows on it
    private static boolean isStill(Block there, Block footing) {
        return there == footing || footing == Blocks.DIRT && there == Blocks.GRASS_BLOCK;
    }

    private void forgetFooting() {
        footing.clear();
        stepsDown.clear();
        staysUpOn.clear();
        climbedOn.clear();
        footingInVain = false;
        outOfReach.clear();
        onItsWay.clear();
        getsAway.clear();
        planTops = null;
        stepsStay = true;
        leftSteps = false;
        takesFootingDown = false;
        timesStopped = 0;
        footingLeft = 0;
        givesUpWith = null;
        takesBack = false;
        lackedBefore = Integer.MAX_VALUE;
    }

    /**
     * What we've climbed on beside the build isn't part of it, so it goes again in the end, the top first. Without putting
     * down anything new unless there's no other way, and not where that would let water in, take away what something hangs
     * on, or where we'd fall
     *
     * @return {@code null} once there's nothing left to do about it
     */
    private PathingCommand takeDownFooting(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        if (!takesFootingDown) {
            if (!part) {
                footing.keySet().removeIf(pos -> dams.contains(BlockPos.asLong(pos.x, pos.y, pos.z)) || isInPlan(bcc, pos) && !climbsForTheLast && !staysForNow(bcc, pos, bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))) || !isBeside(pos));
            }
            getsAway.clear();
            if (footing.isEmpty()) {
                return null;
            }
            takesFootingDown = true;
            ticksNowhereNew = 0;
            cameBackBefore.clear();
            cameBackBefore.putAll(cameBack);
            beenTakingDown.clear();
            opensToGetOut = false;
            ticksTakingDown = 0;
            footingLeft = 0;
            leftFooting.clear();
            climbsToFooting = false;
            keepsRows = !part || tidies;
            goesByRows = false;
            stepsBackTo.clear();
            climbedOn.clear();
            climbs = 0;
            leftOnlyThose = 0;
            climbedOnBefore = 0;
            comesDownAgain = false;
            standsInVain.clear();
            inVainFor = 0;
            calcFailed = false; // that was on the way to something else
        }
        forgetFooting(footing.entrySet().stream().filter(there -> bcc.bsi.worldContainsLoadedChunk(there.getKey().x, there.getKey().z) && !isStill(bcc.bsi.get0(there.getKey()).getBlock(), there.getValue()))
                .map(Map.Entry::getKey).collect(Collectors.toSet()));
        climbedOnBefore = Math.min(climbedOnBefore, climbedOn.size());
        if (climbedOn.size() == footing.size()) {
            leftOnlyThose += climbedOn.isEmpty() ? 0 : 1;
            climbedOn.clear();
            climbedOnBefore = 0;
            climbsToFooting = false;
        }
        if (calcFailed && (!part || tidies) && !climbsToFooting && !takesBack && ++climbs <= MAX_CLIMBS) {
            climbsToFooting = true;
            keepsRows = true;
            calcFailed = false;
        } else if (calcFailed && goesByRows) {
            keepsRows = false;
            stepsBackTo.clear();
            calcFailed = false;
        }
        Set<BetterBlockPos> tops = topsOfFooting();
        footingLeft = part ? 0 : footingLeft; // all of them are looked at again in every tick
        while (true) {
            Set<BetterBlockPos> stay = tops.stream().filter(pos -> !mayTakeDown(bcc, pos)).collect(Collectors.toSet());
            if (stay.isEmpty()) {
                break;
            }
            leavesFooting(bcc, stay);
            footing.keySet().removeAll(stay);
            tops = topsOfFooting();
        }
        if (bcc.staysInside) { // until those are gone it puts nothing down high up outside, so for one out there it climbed up behind the wall
            Set<BetterBlockPos> inside = tops.stream().filter(pos -> !partOf.isOutOfTheWalls(pos.x, pos.y, pos.z)).collect(Collectors.toSet());
            tops = inside.isEmpty() ? tops : inside;
        }
        boolean isSomewhereNew = part && tidies && beenTakingDown.add(new BlockPos(ctx.playerFeet()));
        ticksNowhereNew = isSomewhereNew ? 0 : ticksNowhereNew + 1;
        boolean givesUp = calcFailed || part && tidies && ticksNowhereNew > MAX_TICKS_NOWHERE_NEW || part && tidies && cameBack.entrySet().stream().anyMatch(step -> step.getValue() - cameBackBefore.getOrDefault(step.getKey(), 0) >= GOES_BACK_AND_FORTH) || climbedOn.size() > climbedOnBefore + MAX_CLIMBED_ON || !Baritone.settings().allowBreak.value || ++ticksTakingDown > (climbsToFooting ? 3 : 1) * MAX_TICKS_TAKING_DOWN;
        if (givesUp && !climbedOn.isEmpty() && climbedOn.size() < footing.size() && Baritone.settings().allowBreak.value) {
            // then at least the new ones go, or there'd be more left than before
            if (part) { // it's all looked at again in every tick. he went up the same tower for them again and again
                climbsFor.stream().filter(pos -> !climbedOn.contains(pos)).forEach(outOfReach::add);
            }
            leavesFooting(bcc, footing.keySet().stream().filter(pos -> !climbedOn.contains(pos)).collect(Collectors.toSet()));
            footing.keySet().retainAll(climbedOn);
            climbedOn.clear();
            climbedOnBefore = 0;
            climbsToFooting = false;
            climbs = MAX_CLIMBS;
            leftOnlyThose++;
            ticksTakingDown = 0;
            standsInVain.clear();
            tops = topsOfFooting();
            givesUp = false;
        }
        if (footing.isEmpty() || givesUp) {
            leavesFooting(bcc, footing.keySet());
            footing.clear();
            if (leftSteps && !takesBack && (givesUpWith == null || looksOnceMore)) {
                footing.putAll(leftFooting); // the ones in the build go now like all else that is wrong, and then we may get at these
            } else if (footingLeft > 0) {
                say(String.format("Left %s blocks standing that I climbed on, I can't take them down from here", footingLeft));
            }
            climbedOn.clear();
            takesFootingDown = false;
            return null;
        }
        BetterBlockPos feet = ctx.playerFeet();
        BetterBlockPos below = feet.below();
        int highest = part && !tidies ? tops.stream().mapToInt(pos -> pos.y).max().orElse(0) : Integer.MIN_VALUE;
        Set<BetterBlockPos> first = part && !tidies ? tops.stream().filter(pos -> pos.y > highest - STEPS_AT_ONCE).collect(Collectors.toSet()) : tops;
        List<BetterBlockPos> standsOn = new ArrayList<>();
        boolean stepsBack = keepsRows && !stepsBackTo.isEmpty() && !stepsBackTo.contains(below) && footing.keySet().containsAll(stepsBackTo) && below.y >= tops.stream().mapToInt(pos -> pos.y).max().orElse(0) - 1;
        boolean leadsOn = false;
        if (stepsBack) {
            standsOn.addAll(stepsBackTo); // or it would stop after each step for the one behind it
            first = Collections.emptySet();
        } else if (keepsRows) {
            stepsBackTo.clear();
            FootingRows rows = new FootingRows(tops, climbedOn);
            first = rows.first();
            leadsOn = rows.leadsToOne(below);
            if (first.contains(below)) {
                List<BetterBlockPos> back = rows.stepsBack(below);
                back.stream().filter(pos -> !standsInVain.contains(new BlockPos(pos.above()))).forEach(standsOn::add);
                stepsBack = !standsOn.isEmpty();
                if (stepsBack || !back.isEmpty() && first.size() > 1) { // round a corner it isn't seen from there, but from one that is closer
                    first.remove(below);
                }
            }
            if (climbsToFooting && !stepsBack) { // all the way up, once for the whole row
                rows.inLongRowsButNotAt(below).stream().filter(pos -> MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y + 1, pos.z) && MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y + 2, pos.z)).forEach(standsOn::add);
                first.removeAll(standsOn);
            }
        }
        if (tidies && first.stream().anyMatch(pos -> !holdsSomebody(pos))) {
            first = first.stream().filter(pos -> !holdsSomebody(pos)).collect(Collectors.toSet());
        }
        if (isSafeToCancel && standsStill()) {
            // what is furthest away first, and what we stand on last. a hair over its edge our feet are beside it, and it was the furthest
            BetterBlockPos holdsUs = baritone.getPathingBehavior().pathStart().below();
            Optional<BetterBlockPos> next = standsInVain.contains(new BlockPos(feet)) ? Optional.empty() : first.stream().filter(pos -> pos.y >= feet.y - (isSeenFromTheEdge(bcc, pos) ? 2 : 1) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && !((pos.equals(below) || pos.equals(holdsUs)) && hangsHigh(bcc, pos)) && !holdsSomebody(pos)).sorted(Comparator.comparingDouble(pos -> -pos.distSqr(below)))
                    .filter(pos -> seenFromHere(pos).isPresent()).findFirst();
            comesDownAgain &= climbedOn.contains(below) && mayTakeDown(bcc, below) && !hangsHigh(bcc, below); // or it would take away each new one that it puts on top of that
            // three hung above each other beside a tower. he dug the lowest away from below to get on, went down again with all that he had put up, and that three times
            boolean goesOnUp = first.stream().anyMatch(pos -> !climbedOn.contains(pos) && pos.y > feet.y && Math.abs(pos.x - feet.x) <= 1 && Math.abs(pos.z - feet.z) <= 1);
            if (!next.isPresent() && comesDownAgain && !goesOnUp && !leadsOn && !stepsBack && seenFromHere(below).isPresent()) {
                next = Optional.of(below); // or there'd be a new one standing for each that goes
            }
            if (next.isPresent()) {
                Tuple<Rotation, Boolean> look = seenFromHere(next.get()).get();
                baritone.getLookBehavior().updateTarget(look.getA(), true);
                baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, look.getB() || ctx.player().isShiftKeyDown()); // or it's out of sight again
                MovementHelper.switchToBestToolFor(ctx, bcc.get(next.get()));
                if (ctx.isLookingAt(next.get())) {
                    ticksLookingPast = 0;
                    baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                } else if (++ticksLookingPast > MAX_LOOKING_PAST) { // by a hair, past the edge of another one
                    logDebug("Can't see " + next.get() + " from " + feet + " after all, there is " + ctx.getSelectedBlock());
                    ticksLookingPast = 0;
                    standsInVain.add(new BlockPos(feet));
                }
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
        }
        // from in a room without a way out we'd have to climb out again, and what we climb on there stays lying in it
        List<Goal> stands = first.stream().map(pos -> {
            Goal goal = new GoalInReach(pos, new HashSet<>(standsInVain), isSeenFromTheEdge(bcc, pos) ? 2 : 1);
            boolean fromOutside = rooms != null && !rooms.isInRoom(pos.x, pos.y, pos.z);
            if (tidies && partOf != null) { // he tried it from everywhere along the wall that it hangs behind
                SwarmPlan plan = partOf;
                return new GoalOutside(goal, (x, y, z) -> fromOutside && plan.isShutIn(x, y, z) || plan.isBehindAWall(x, y, z, pos), plan);
            }
            return fromOutside ? new GoalOutside(goal, rooms::isShutIn, rooms) : goal;
        }).collect(Collectors.toList());
        if (isSafeToCancel && standsStill() && stands.stream().anyMatch(goal -> goal.isInGoal(feet.x, feet.y, feet.z))) {
            standsInVain.add(new BlockPos(feet)); // it can't be seen from there
        }
        goesByRows = (!part || tidies) && first.size() < tops.size() || stepsBack;
        if (stepsBack) {
            stands.clear();
            stepsBackTo.addAll(standsOn);
        }
        standsOn.forEach(pos -> stands.add(new GoalBlock(pos.above())));
        climbsFor = new HashSet<>(first);
        climbsFor.addAll(standsOn);
        LongOpenHashSet mayGo = new LongOpenHashSet();
        footing.keySet().forEach(pos -> mayGo.add(BetterBlockPos.longHash(pos)));
        opensToGetOut |= climbsToFooting && isShutIn(bcc, feet);
        return new PathingCommandContext(new GoalComposite(stands.toArray(new Goal[0])), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walkOnly(mayGo, climbsToFooting ? bcc : null, opensToGetOut));
    }

    /**
     * Up under the roof of a tower he had put in the last block of the floor. All was done, and he couldn't get to what he had
     * climbed on. So he opens it, and closes it again from outside
     */
    private boolean isShutIn(BuilderCalculationContext bcc, BetterBlockPos feet) {
        return (!part || tidies) && !takesBack && new LastHoles(bcc, Collections.emptySet(), Collections.emptyList()).shutsIn(feet);
    }

    /**
     * Whoever else is on one of its steps would fall down with it, and nobody knows how many hearts they have left
     */
    private List<Player> othersAbout() {
        return ctx.world().players().stream().filter(player -> player != ctx.player()).collect(Collectors.toList());
    }

    private CalculationContext walkOnly(LongOpenHashSet mayGo) {
        return walkOnly(mayGo, null, false);
    }

    private CalculationContext walkOnly(LongOpenHashSet mayGo, BuilderCalculationContext mayClimbBeside, boolean mayOpen) {
        LongOpenHashSet placed = mayOpen ? new LongOpenHashSet(ours) : null; // the search runs beside the game
        PlanTops above = keepsStepsInPlan() ? planTops() : null;
        boolean isPart = part;
        boolean mayDrop = part && tidies;
        SwarmPlan plan = partOf;
        List<Player> others = mayDrop ? othersAbout() : Collections.emptyList();
        // to a step that hangs high up on the outside of a tower there is no other way than right below it. and never along the wall, they took one
        // another's bridges for steps, and went on from those, all around a keep
        boolean keepsOff = mayClimbBeside != null && mayClimbBeside.keepsOffTheWalls;
        // but dear and not barred for whoever clears up: where the way on was one block along the wall, it went back in through the roof instead, and out again
        boolean rightBelow = keepsOff || plan != null && mayDrop && !mayBreakKept;
        int aside = keepsOff ? 0 : 1; // there may be a walk or a lower roof below it
        // on foot to one of the last steps it looked at all the land that there was, and then took the way for one that goes on beyond that
        AABB around = waysAround();
        List<BetterBlockPos> hangOutThere = plan == null ? Collections.emptyList() : climbsFor.stream().filter(pos -> plan.isHighOutside(pos.x, pos.y, pos.z)).collect(Collectors.toList());
        return new CalculationContext(baritone, true) {
            @Override
            public double costOfPlacingAt(int x, int y, int z, BlockState current) {
                boolean isAlongTheWall = rightBelow && plan.isHighOutside(x, y, z) && hangOutThere.stream().noneMatch(pos -> y < pos.y && Math.abs(pos.x - x) + Math.abs(pos.z - z) <= aside);
                if (mayClimbBeside == null || isAlongTheWall && keepsOff) { // it bridged all around below the eaves
                    return COST_INF;
                }
                BlockState desired = mayClimbBeside.getSchematic(x, y, z, current);
                // one of several went up a tower on the far side of a castle for a step that hung in its yard, and came down again
                boolean mayPlace = desired == null || desired.getBlock() instanceof AirBlock && (part || above != null && above.isOpenAbove(x, y, z));
                return mayPlace ? super.costOfPlacingAt(x, y, z, current) * (isAlongTheWall ? ALONG_THE_WALL : 1) : COST_INF;
            }

            @Override
            public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
                if (placed != null && placed.contains(BetterBlockPos.longHash(x, y, z)) && !current.hasBlockEntity()) {
                    return super.breakCostMultiplierAt(x, y, z, current) * Baritone.settings().breakCorrectBlockPenaltyMultiplier.value;
                }
                return mayGo.contains(BetterBlockPos.longHash(x, y, z)) ? super.breakCostMultiplierAt(x, y, z, current) : COST_INF;
            }

            @Override
            public boolean digsDown(int x, int y, int z, BlockState current) {
                return !isPart || current.getBlock() instanceof AirBlock || mayGo.contains(BetterBlockPos.longHash(x, y, z));
            }

            @Override
            public boolean isTooFarOff(int x, int y, int z) {
                return around != null && !around.contains(x + 0.5, y, z + 0.5);
            }

            @Override
            public boolean dropsThrough(int x, int y, int z, BlockState current) {
                return mayDrop && (current.getBlock() instanceof AirBlock || mayGo.contains(BetterBlockPos.longHash(x, y, z)) && others.stream().noneMatch(other -> SwarmGround.standsOn(other, new BlockPos(x, y, z))));
            }
        };
    }

    /**
     * Whether what's missing stands beside the build, as we've climbed on it, or lies there, or may just have come off
     * something we broke. Only while there's less missing each time, or we'd put the same one down again to get up there,
     * for ever
     */
    private boolean mayTakeBackWhatWeLack() {
        return !part && lacks > 0 && lacks < lackedBefore
                && (Baritone.settings().allowBreak.value && footing.values().stream().anyMatch(lacking::contains)
                || turnedTicks - lastBroke <= TICKS_TO_DROP || dropsThatWeLack().findAny().isPresent());
    }

    private void startsToTakeBack() {
        takesBack = true;
        ticksTakingBack = 0;
        goesToDrops = false;
        drops.clear();
    }

    private Stream<ItemEntity> dropsThatWeLack() {
        AABB near = new AABB(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + schematic.widthX(), origin.getY() + schematic.heightY(), origin.getZ() + schematic.lengthZ()).inflate(DROP_DISTANCE);
        return ctx.entitiesStream().filter(ItemEntity.class::isInstance).map(ItemEntity.class::cast)
                .filter(item -> item.getItem().getItem() instanceof BlockItem && lacking.contains(((BlockItem) item.getItem().getItem()).getBlock()))
                .filter(item -> near.contains(item.position()) && !drops.givenUp(item.getId()) && DroppedItems.hasRoomFor(ctx.player().getInventory(), item.getItem()));
    }

    /**
     * With exactly as much as the plan takes, what we've climbed on is part of that
     *
     * @return {@code null} once there's nothing more to get
     */
    private PathingCommand takeBackWhatWeLack(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        if (!footing.isEmpty() || takesFootingDown) { // with the last one gone that ends in there
            PathingCommand toFooting = takeDownFooting(bcc, calcFailed, isSafeToCancel);
            if (toFooting != null) {
                return toFooting;
            }
        }
        List<ItemEntity> there = dropsThatWeLack().collect(Collectors.toList());
        boolean falls = turnedTicks - lastBroke <= TICKS_TO_DROP; // and for a moment it may be where we can't get to
        if (++ticksTakingBack > MAX_TICKS_TAKING_BACK || !falls && (goesToDrops && calcFailed || there.isEmpty() && ticksTakingBack > TICKS_TO_DROP)) {
            return null;
        }
        if (there.isEmpty() || goesToDrops && calcFailed) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        goesToDrops = true;
        Goal[] goals = there.stream().flatMap(item -> {
            BlockPos lies = DroppedItems.whereItLies(ctx.world(), item.position());
            drops.standsOnFull(item.getId(), lies, ctx.playerFeet(), ctx.player().getInventory(), item.getItem());
            // below what was placed there there's no room for us, but we pick it up from beside it too
            return isRoomForUs(bcc, BetterBlockPos.from(lies)) ? Stream.of(new GoalBlock(lies)) : Direction.Plane.HORIZONTAL.stream().map(side -> new GoalBlock(lies.relative(side)));
        }).toArray(Goal[]::new);
        return new PathingCommandContext(new GoalComposite(goals), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walkOnly(new LongOpenHashSet()));
    }

    // under a low lintel only from lower down
    private Optional<Tuple<Rotation, Boolean>> seenFromHere(BetterBlockPos pos) {
        double reach = ctx.playerController().getBlockReachDistance();
        Optional<Rotation> standing = RotationUtils.reachable(ctx, pos, reach);
        return standing.isPresent() ? Optional.of(new Tuple<>(standing.get(), false)) : RotationUtils.reachable(ctx, pos, reach, true).map(rot -> new Tuple<>(rot, true));
    }

    /**
     * The highest ones of everything that hangs together. The rest of it is what we get up there on
     */
    private Set<BetterBlockPos> topsOfFooting() {
        Set<BetterBlockPos> tops = new HashSet<>();
        Set<BetterBlockPos> seen = new HashSet<>(climbedOn);
        for (BetterBlockPos start : footing.keySet()) {
            if (!seen.add(start)) {
                continue;
            }
            List<BetterBlockPos> together = new ArrayList<>();
            together.add(start);
            for (int i = 0; i < together.size(); i++) {
                BetterBlockPos pos = together.get(i);
                for (BlockPos beside : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                    BetterBlockPos next = BetterBlockPos.from(beside);
                    if (footing.containsKey(next) && seen.add(next)) {
                        together.add(next);
                    }
                }
            }
            int highest = together.stream().mapToInt(pos -> pos.y).max().getAsInt();
            together.stream().filter(pos -> pos.y == highest).forEach(tops::add);
        }
        return tops;
    }

    /**
     * One of several took a step away from under somebody else, high up on a keep, who fell to death. But one that had
     * nothing more to do stood on the last of a castle for good, and from there it's no more than a hop down
     */
    boolean holdsSomebody(BetterBlockPos pos) {
        return part && SwarmGround.standsOn(ctx, pos, true) && !(tidies && !nowDown.isEmpty() && laterDown.isEmpty()
                && IntStream.rangeClosed(1, MAX_DROP).anyMatch(down -> MovementHelper.canWalkOn(ctx, pos.below(down))));
    }

    private boolean mayTakeDown(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
            return true; // we'll see
        }
        if (holdsSomething(bcc, pos)) {
            return false;
        }
        if (isOthers(bcc, pos.north()) && isOthers(bcc, pos.south()) || isOthers(bcc, pos.east()) && isOthers(bcc, pos.west())) {
            return false; // somebody has built their wall around it by now
        }
        if (ctx.playerController().getGameType().isCreative()) { // no fall hurts, but in a world of nothing it doesn't end
            return IntStream.rangeClosed(1, pos.y - bcc.bsi.minY).anyMatch(down -> MovementHelper.canWalkOn(bcc.bsi, pos.x, pos.y - down, pos.z));
        }
        for (int down = 1; down <= MAX_DROP; down++) {
            BlockState there = bcc.bsi.get0(pos.x, pos.y - down, pos.z);
            if (MovementHelper.canWalkOn(bcc.bsi, pos.x, pos.y - down, pos.z, there)) {
                return part && !tidies || getsAway.computeIfAbsent(new BlockPos(pos.x, 0, pos.z), column -> getsAwayFrom(bcc, pos));
            }
            if (MovementHelper.isLava(there) || MovementHelper.avoidWalkingInto(there) && !MovementHelper.isWater(there)) {
                return false; // before we land
            }
        }
        return (!part || tidies) && hasGroundBelow(bcc, pos); // from beside it or from below, see hangsHigh
    }

    private static boolean hasGroundBelow(BuilderCalculationContext bcc, BetterBlockPos pos) {
        for (int y = pos.y - 1; y >= bcc.bsi.minY; y--) {
            BlockState there = bcc.bsi.get0(pos.x, y, pos.z);
            if (MovementHelper.canWalkOn(bcc.bsi, pos.x, y, pos.z, there)) {
                return true;
            }
            if (MovementHelper.isLava(there)) {
                return false; // the drop would be gone, and he may have to stand beside it
            }
        }
        return false;
    }

    /**
     * What's left of a row along a wall hangs there with nothing below it. With him on top of it he'd fall, but it can go
     * while he stands somewhere else. Those stayed until now, 17 of them on the outside of a keep
     */
    private boolean hangsHigh(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return (!part || tidies) && !ctx.playerController().getGameType().isCreative() && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)
                && IntStream.rangeClosed(1, MAX_DROP).noneMatch(down -> MovementHelper.canWalkOn(bcc.bsi, pos.x, pos.y - down, pos.z));
    }

    /**
     * High up on a wall where nobody gets down from without one more step, the last one of them only goes from two blocks above
     * it. It went to and fro between three of them over the tops of the towers, and each time it took one and left a new one
     */
    private boolean isSeenFromTheEdge(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return part && tidies && partOf.isOutOfTheWalls(pos.x, pos.y, pos.z) && hangsHigh(bcc, pos);
    }

    // or keeps water out
    private boolean holdsSomething(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState above = bcc.bsi.get0(pos.above());
        if (bcc.isPossiblyProtected(pos.x, pos.y, pos.z) || !mayBreak(bcc, bcc.bsi.get0(pos)) || above.getBlock() instanceof FallingBlock
                || !(above.getBlock() instanceof AirBlock) && (above.getPistonPushReaction() == PushReaction.DESTROY || above.getCollisionShape(ctx.world(), pos.above()).isEmpty())) { // somebody's torch, rail or bed
            return true;
        }
        for (Direction side : Direction.values()) {
            BetterBlockPos beside = pos.relative(side);
            BlockState there = bcc.bsi.get0(beside);
            if (!there.getFluidState().isEmpty()) {
                return true;
            }
            Direction holder = whatHolds(there);
            if (holder != null && holder != side.getOpposite()) {
                continue; // a lantern stands beside it, and he left his step there for that
            }
            if (!(there.getBlock() instanceof AirBlock) && (bcc.getSchematic(beside.x, beside.y, beside.z, there) != null || side.getAxis().isHorizontal() && !there.canBeReplaced() && !(there.getBlock() instanceof VegetationBlock))
                    && (there.getPistonPushReaction() == PushReaction.DESTROY || there.getCollisionShape(ctx.world(), beside).isEmpty())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Shuts the doors and takes down what we've climbed on
     *
     * @return {@code null} once that's done
     */
    private PathingCommand tidyUp(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        if (!part) {
            if (!takesFootingDown) { // up there we only get to a gate by what we've climbed on
                PathingCommand toOneThatIsOpen = setWhatOpens(bcc, calcFailed, isSafeToCancel);
                if (toOneThatIsOpen != null) {
                    return toOneThatIsOpen;
                }
            }
            PathingCommand toFooting = takeDownFooting(bcc, calcFailed, isSafeToCancel);
            if (toFooting != null) {
                return toFooting;
            }
        }
        return setWhatOpens(bcc, calcFailed, isSafeToCancel); // on the way to that we may have gone through a door
    }

    private boolean isOthers(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        return !footing.containsKey(pos) && !GROUND.contains(there.getBlock()) && !(there.getBlock() instanceof LeavesBlock)
                && !there.getCollisionShape(ctx.world(), pos).isEmpty() && bcc.getSchematic(pos.x, pos.y, pos.z, there) == null;
    }

    // or the message would be about the way there
    private boolean isBeside(BetterBlockPos pos) {
        return pos.x >= origin.getX() - FOOTING_BESIDE && pos.x < origin.getX() + schematic.widthX() + FOOTING_BESIDE
                && pos.z >= origin.getZ() - FOOTING_BESIDE && pos.z < origin.getZ() + schematic.lengthZ() + FOOTING_BESIDE;
    }

    /**
     * Whether we'd get on from where that stands without putting anything down. What we've climbed out of a hole on is the
     * only way out of it
     */
    private boolean getsAwayFrom(BuilderCalculationContext bcc, BetterBlockPos top) {
        int y = top.y;
        while (y > bcc.bsi.minY && (footing.containsKey(new BetterBlockPos(top.x, y, top.z)) || !MovementHelper.canWalkOn(bcc.bsi, top.x, y, top.z))) {
            y--;
        }
        List<BetterBlockPos> seen = new ArrayList<>();
        seen.add(new BetterBlockPos(top.x, y + 1, top.z));
        Set<BetterBlockPos> known = new HashSet<>(seen);
        boolean isIsland = true; // nothing around it but what is lower
        for (int i = 0; i < seen.size() && seen.size() < MAX_LOOK_ROUND; i++) {
            BetterBlockPos at = seen.get(i);
            if (Math.abs(at.x - top.x) + Math.abs(at.z - top.z) >= FAR_ENOUGH_AWAY || at.equals(ctx.playerFeet())) { // or we are down there already
                return true;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                for (int up = 1; up >= -MAX_DROP; up--) {
                    BetterBlockPos next = new BetterBlockPos(at.x + side.getStepX(), at.y + up, at.z + side.getStepZ());
                    if (isFree(bcc, next) && isFree(bcc, next.above()) && (up < 1 || isFree(bcc, at.above(2))) && !footing.containsKey(next.below()) && MovementHelper.canWalkOn(bcc.bsi, next.x, next.y - 1, next.z)) {
                        if (known.add(next)) {
                            seen.add(next);
                        }
                        break;
                    }
                }
                isIsland &= Stream.of(at.relative(side), at.relative(side).above()).allMatch(pos -> isFree(bcc, pos) || bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) != null);
            }
        }
        return seen.size() >= MAX_LOOK_ROUND || isIsland && known.contains(cameFrom);
    }

    private boolean isFree(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return footing.containsKey(pos) || MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y, pos.z);
    }

    private PathingCommand setWhatOpens(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        if (!setsWhatOpens) {
            if (opened.isEmpty()) {
                return null;
            }
            setsWhatOpens = true;
            ticksSetting = 0;
            ticksAtTheDoor = 0;
            ticksToClick = Math.max(10, Baritone.settings().rightClickSpeed.value + 1);
            if (part) { // several come for the same one, and two clicks at once would leave it as it was
                ticksToClick += Math.floorMod(ctx.player().getId(), 8) * TICKS_BETWEEN_TWO;
            }
            calcFailed = false; // that was on the way to something else
        }
        BetterBlockPos feet = ctx.playerFeet();
        List<BetterBlockPos> left = opened.keySet().stream().filter(pos -> {
            BlockState current = bcc.bsi.get0(pos);
            BlockState desired = schematic.desiredState(pos.x - origin.getX(), pos.y - origin.getY(), pos.z - origin.getZ(), current, approxPlaceable);
            return !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || isOpenOtherwise(current, desired);
        }).collect(Collectors.toList());
        List<BetterBlockPos> toClick = left.stream().filter(pos -> opened.get(pos) < MAX_CLICKS).collect(Collectors.toList());
        if (toClick.isEmpty() || calcFailed || ++ticksSetting > MAX_TICKS_SETTING) {
            if (!left.isEmpty()) {
                say(String.format("Left %s doors, gates or trapdoors open that should be shut, or the other way round. I found no way to them, or they didn't stay", left.size()));
                if (partOf != null) {
                    left.forEach(pos -> partOf.leaveAsItIs(pos.x, pos.y, pos.z));
                }
            }
            opened.clear();
            setsWhatOpens = false;
            return null;
        }
        if (ticksToClick > 0) {
            ticksToClick--;
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        if (isSafeToCancel && standsStill()) {
            AABB underFoot = ctx.player().getBoundingBox().inflate(0, 0.1, 0);
            for (BetterBlockPos pos : toClick) {
                if (pos.equals(feet) || pos.equals(feet.above()) || pos.equals(feet.below()) || pos.y < feet.y && underFoot.intersects(new AABB(pos))) { // a hair over the edge, and our feet are beside it
                    continue; // it would shut on us, or open below us
                }
                if (isSomebodyAt(pos) && (!(ctx.world().getBlockState(pos).getBlock() instanceof DoorBlock) || ticksAtTheDoor++ < MAX_TICKS_AT_THE_DOOR || isSomebodyIn(pos))) { // a trapdoor may be what they stand on
                    return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL); // they go on in a moment, and we don't wait for ever
                }
                if (!canTurnToClick(pos)) {
                    continue;
                }
                if (baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT)) {
                    opened.merge(pos, 1, Integer::sum);
                    ticksAtTheDoor = 0; // or whoever is on the way through the next one has it shut in front of them
                    ticksToClick = Math.max(10, Baritone.settings().rightClickSpeed.value + 1) + new Random().nextInt(20); // who builds with us may click on it too
                    ticksSetting = 0;
                }
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
        }
        Map<BetterBlockPos, List<Goal>> stands = new HashMap<>();
        toClick.forEach(pos -> stands.put(pos, standsToClick(pos)));
        if (isSafeToCancel && standsStill() && stands.values().stream().flatMap(List::stream).anyMatch(stand -> stand.isInGoal(feet.x, feet.y, feet.z))) {
            standsInVain.add(new BlockPos(feet)); // something is in the way of the click
        }
        stands.forEach((pos, there) -> {
            if (there.isEmpty()) {
                opened.put(pos, MAX_CLICKS);
            }
        });
        CalculationContext walk = new CalculationContext(baritone, true) {
            @Override
            public double costOfPlacingAt(int x, int y, int z, BlockState current) {
                return COST_INF;
            }

            @Override
            public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
                return COST_INF;
            }
        };
        return new PathingCommandContext(new GoalComposite(stands.values().stream().flatMap(List::stream).toArray(Goal[]::new)), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walk);
    }

    /**
     * Whether we can reach it from here, a door at either half. Then we look at it, and click once we do and the last click
     * is long enough ago for another one
     */
    private boolean canTurnToClick(BetterBlockPos pos) {
        BlockPos at = pos;
        Optional<Rotation> rot = RotationUtils.reachable(ctx, at, ctx.playerController().getBlockReachDistance());
        if (!rot.isPresent() && ctx.world().getBlockState(pos).getBlock() instanceof DoorBlock) {
            at = pos.above();
            rot = RotationUtils.reachable(ctx, at, ctx.playerController().getBlockReachDistance());
        }
        if (!rot.isPresent()) {
            return false;
        }
        baritone.getLookBehavior().updateTarget(rot.get(), true);
        if (ctx.isLookingAt(at) && !ctx.player().isShiftKeyDown() && turnedTicks - lastPlaced > Math.max(5, Baritone.settings().rightClickSpeed.value)) {
            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
        }
        return true;
    }

    /**
     * On the roof in the end there may be no way back to the door that we've left open. So do it on the way too, once our
     * way doesn't lead through it any more. We may have to come back all the same, so not every time
     */
    private boolean setsOneBehindUs(BuilderCalculationContext bcc) {
        if (behindUs != null) {
            BlockState there = bcc.bsi.get0(behindUs);
            BlockState desired = bcc.getSchematic(behindUs.x, behindUs.y, behindUs.z, there);
            if (turnedTicks - turnsSince < TICKS_TO_LOOK_BACK + Baritone.settings().rightClickSpeed.value && desired != null && isOpenOtherwise(there, desired) && canTurnToClick(behindUs)) {
                return true;
            }
            behindUs = null;
            return false;
        }
        IPathExecutor current = baritone.getPathingBehavior().getCurrent();
        if (part && (partOf == null || !partOf.isLastLook()) || opened.isEmpty() || current == null) {
            return false;
        }
        List<BetterBlockPos> way = current.getPath().positions();
        AABB body = ctx.player().getBoundingBox().inflate(0.05);
        for (BetterBlockPos pos : opened.keySet()) {
            if (isSomebodyAt(pos) || setBehindUs.getOrDefault(pos, 0) >= MAX_CLICKS || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || body.intersects(new AABB(pos.x, pos.y, pos.z, pos.x + 1, pos.y + 2, pos.z + 1))) {
                continue;
            }
            BlockState there = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
            if (desired != null && isOpenOtherwise(there, desired)
                    && way.subList(Math.min(current.getPosition(), way.size()), way.size()).stream().noneMatch(step -> step.x == pos.x && step.z == pos.z && Math.abs(step.y - pos.y) <= 2)
                    && canTurnToClick(pos)) {
                behindUs = pos;
                turnsSince = turnedTicks;
                setBehindUs.merge(pos, 1, Integer::sum);
                return true;
            }
        }
        return false;
    }

    // in the doorway, or on top of the trapdoor
    private boolean isSomebodyAt(BlockPos pos) {
        AABB there = new AABB(pos).inflate(0.1);
        return ctx.entitiesStream().anyMatch(entity -> entity instanceof Player && entity != ctx.player() && !entity.isSpectator() && entity.getBoundingBox().intersects(there));
    }

    private boolean isSomebodyIn(BlockPos pos) {
        return ctx.entitiesStream().anyMatch(entity -> entity instanceof Player && entity != ctx.player() && !entity.isSpectator() && (entity.blockPosition().equals(pos) || entity.blockPosition().above().equals(pos)));
    }

    // a door from the floor or the step in front of it, a trapdoor also from below and from above
    private List<Goal> standsToClick(BetterBlockPos pos) {
        boolean isTrapDoor = ctx.world().getBlockState(pos).getBlock() instanceof TrapDoorBlock;
        List<BlockPos> stands = new ArrayList<>();
        for (int dy = isTrapDoor ? -2 : -1; dy <= (isTrapDoor ? 1 : 0); dy++) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                stands.add(new BlockPos(pos).above(dy).relative(side));
            }
        }
        if (isTrapDoor) {
            stands.add(new BlockPos(pos).below(2));
            stands.add(new BlockPos(pos).below(3));
        }
        return stands.stream().filter(stand -> !standsInVain.contains(stand)).<Goal>map(GoalBlock::new).collect(Collectors.toList());
    }

    private void trim(BuilderCalculationContext bcc) {
        HashSet<BetterBlockPos> copy = new HashSet<>(incorrectPositions);
        copy.removeIf(pos -> pos.distSqr(ctx.player().blockPosition()) > NEAR_BY);
        // what we've broken to get through there doesn't count, or we'd turn round and close it before we're through. nor does
        // the first step up to one that is high above us, or we'd take it out and put it back for ever
        copy.removeIf(pos -> undone.containsKey(pos) || onItsWay.contains(pos) || isStep(pos, bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))));
        if (!copy.isEmpty() && !isOnlyTheWayUp(bcc, copy)) {
            // nor what's in the rooms, see staysInside: it was halfway up to a step outside when it came to mind again
            incorrectPositions.removeIf(pos -> pos.distSqr(ctx.player().blockPosition()) > NEAR_BY && !(part && tidies && !partOf.isOutOfTheWalls(pos.x, pos.y, pos.z)));
        }
    }

    /**
     * Whether those are only what we've put down to climb on, and there's something to place high above them, or for the one
     * that clears up another step. Each new one is put there twice before it's a step, so a column of twenty would go up and
     * down forty times. Once that is done they go before we leave for the next tower, or we'd have to come back up here
     */
    private boolean isOnlyTheWayUp(BuilderCalculationContext bcc, Set<BetterBlockPos> near) {
        if (part && !tidies || !near.stream().allMatch(pos -> (part || footing.containsKey(pos)) && isThrowawayInTheWay(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))))) {
            return false;
        }
        int lowest = near.stream().mapToInt(pos -> pos.y).min().getAsInt();
        BlockPos at = ctx.player().blockPosition();
        return incorrectPositions.stream().anyMatch(pos -> pos.y > lowest + HIGH_ABOVE && new BlockPos(pos.x, at.getY(), pos.z).distSqr(at) <= NEAR_BY
                && (part || bcc.bsi.get0(pos).getBlock() instanceof AirBlock));
    }

    private void recalcNearby(BuilderCalculationContext bcc) {
        recalcNearby(bcc, Baritone.settings().builderTickScanRadius.value);
    }

    private void recalcNearby(BuilderCalculationContext bcc, int radius) {
        BetterBlockPos center = ctx.playerFeet();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int x = center.x + dx;
                    int y = center.y + dy;
                    int z = center.z + dz;
                    BlockState current = bcc.bsi.get0(x, y, z);
                    BlockState desired = bcc.getSchematic(x, y, z, current);
                    if (desired == null && part && !wrong.isEmpty() && wrong.containsKey(new BetterBlockPos(x, y, z))) { // beside the build the plan only knows a step while it's there
                        noteGettingOn(new BetterBlockPos(x, y, z), current, true);
                    }
                    if (desired != null) {
                        // we care about this position
                        BetterBlockPos pos = new BetterBlockPos(x, y, z);
                        if (becomesDam(bcc, x, y, z, current, desired)) {
                            incorrectPositions.remove(pos);
                            continue;
                        }
                        boolean isRight = isRight(bcc, x, y, z, current, desired);
                        if (!isRight && staysForNow(bcc, pos, current, desired)) {
                            observedCompleted.remove(BetterBlockPos.longHash(pos)); // it goes in the end, also when we don't see it any more by then
                            noteGettingOn(pos, current, false);
                            incorrectPositions.remove(pos);
                            continue;
                        }
                        noteWhetherOpen(pos, current, desired, isRight);
                        noteSmallChests(new BlockPos(x, y, z), current, desired, isRight);
                        if (isRight || !isBent(current, desired)) {
                            bentNow.remove(BetterBlockPos.longHash(pos));
                        } else if (bentNow.add(BetterBlockPos.longHash(pos))) {
                            bent.addTo(BetterBlockPos.longHash(pos), 1);
                        }
                        noteGettingOn(pos, current, isRight);
                        if (desired.getBlock() instanceof AbstractFurnaceBlock) {
                            noteFurnace(pos, current);
                        }
                        if (isRight) {
                            if (incorrectPositions.remove(pos)) {
                                if (!part && everRight.add(BetterBlockPos.longHash(pos)) && !undone.containsKey(pos)) {
                                    newOnes += desired.getBlock() instanceof AirBlock ? 0 : 1;
                                    whyClosesUp = null;
                                    lookedOnceMore = false;
                                    brokenOther = 0;
                                    brokenGround = 0;
                                    stepsStay |= !(desired.getBlock() instanceof AirBlock);
                                    if (!(desired.getBlock() instanceof AirBlock) && !cameBack.isEmpty()) {
                                        cameBack.clear();
                                        stepsNoted = -1;
                                    }
                                }
                                doneWithOne();
                                attempts.remove(pos);
                                if (!(desired.getBlock() instanceof AirBlock)) {
                                    onItsWay.clear();
                                    built++;
                                    if (!part) {
                                        ours.add(BetterBlockPos.longHash(pos));
                                    }
                                    standsInVain.clear();
                                    if (part) { // there is more to click on now. until we've looked it stays as it was, see whereToTurn
                                        turned.forEach((block, stands) -> turnedAt.compute(block, (b, at) -> stands.isPresent() ? at : Integer.valueOf(turnedTicks - TURNED_TICKS)));
                                    }
                                    lookForStandsAgain = true;
                                }
                            }
                            observedCompleted.add(BetterBlockPos.longHash(pos));
                        } else {
                            if (!laidWrong.contains(BetterBlockPos.longHash(pos)) && !(desired.getBlock() instanceof AirBlock)
                                    && (current.getBlock() == desired.getBlock() ? (part || changed.containsKey(pos)) /* and not there before he came */ && hasToFace(bcc.bsi, pos, desired) : !(current.getBlock() instanceof AirBlock) && changed.getOrDefault(pos, 0) >= LAID_WRONG)) {
                                // walking over there we'd lay it like that again. from beside it we see which way it turns out
                                LongOpenHashSet more = new LongOpenHashSet(laidWrong);
                                more.add(BetterBlockPos.longHash(pos));
                                laidWrong = more;
                            }
                            if (isHopeless(bcc, x, y, z, current, desired)) {
                                incorrectPositions.remove(pos);
                            } else {
                                incorrectPositions.add(pos);
                            }
                            if (observedCompleted.remove(BetterBlockPos.longHash(pos)) && !(desired.getBlock() instanceof AirBlock)) {
                                if (undone.merge(pos, 1, Integer::sum) == (part ? PART_UNDONE_TOO_OFTEN : UNDONE_TOO_OFTEN)) {
                                    // the way to one block goes through another one, again and again. so look for one without it
                                    if (undoneTooOften.isEmpty()) {
                                        newOnesThen = newOnes;
                                        leastLeftThen = leastLeftWith == newOnes ? leastLeft : Integer.MAX_VALUE;
                                    }
                                    LongOpenHashSet more = new LongOpenHashSet(undoneTooOften);
                                    more.add(BetterBlockPos.longHash(pos));
                                    undoneTooOften = more;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * What we climb on goes up and comes down again, so each block only counts a few times. Putting that up isn't getting
     * on, but water that is filled in is
     */
    private void noteGettingOn(BetterBlockPos pos, BlockState current, boolean isRight) {
        BlockState before = isRight ? wrong.remove(pos) : wrong.put(pos, current);
        if (before != null && before != current) {
            if (isThrowawayInTheWay(before, current)) {
                stepsCameBack++;
                cameBack.merge(pos, 1, Integer::sum);
            }
            if (changed.merge(pos, 1, Integer::sum) <= CHANGED_TOO_OFTEN) {
                getsOn();
            }
        }
    }

    /**
     * With steps to take down in two places, the way from each to the other can lead up over new ones right there, and so on
     * for ever. The more often they come back the more a new one there costs, until another way is shorter. Out of a room
     * without a door that one is through the wall, which is closed again from outside
     */
    private void noteWhatComesBack(BuilderCalculationContext bcc) {
        if (part && !tidies || stepsNoted == stepsCameBack && notedToPlace == keepsSteps) {
            return;
        }
        if (part && baritone.getPathingBehavior().getCurrent() != null) {
            return; // each one that he put down on his way up made the rest of it dearer, and he stopped there
        }
        notedToPlace = keepsSteps;
        int often = keepsSteps ? COMES_BACK_WHEN_PLACING : part ? GOES_BACK_AND_FORTH : CHANGED_TOO_OFTEN; // whoever gave it that part doesn't wait for long
        stepsNoted = stepsCameBack;
        Long2IntOpenHashMap near = new Long2IntOpenHashMap();
        cameBack.forEach((pos, times) -> {
            BlockState desired = times < often ? null : bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
            if (desired == null ? !part || times < often : !(desired.getBlock() instanceof AirBlock)) { // a part's plan has nothing outside of it, unless a step is there just now
                return;
            }
            for (BlockPos beside : BlockPos.betweenClosed(pos.offset(-NEAR_A_STEP, -NEAR_A_STEP, -NEAR_A_STEP), pos.offset(NEAR_A_STEP, NEAR_A_STEP, NEAR_A_STEP))) {
                near.merge(BetterBlockPos.longHash(beside.getX(), beside.getY(), beside.getZ()), times - often + 1, Math::max);
            }
        });
        comesBack = near;
    }

    /**
     * What we've had to climb on more than once already. Taking it down as soon as we see it cancels our way over it, and the
     * next one leads there again. It goes once there's nothing left to place
     */
    private boolean isStep(BetterBlockPos pos, BlockState current, BlockState desired) {
        return changed.getOrDefault(pos, 0) >= (onlyCloses ? 2 * STEP_TAKEN_DOWN : STEP_TAKEN_DOWN) && isThrowawayInTheWay(current, desired);
    }

    /**
     * What we've put down again each time we took it away is on the way to something higher up, that is to go as well. So that
     * goes first. Of what we're up on just now we know it right away
     */
    private boolean waitsForOneAbove(BetterBlockPos pos, BlockState current, BlockState desired) {
        if (laterDown.contains(pos)) {
            return true;
        }
        if (part && (keepsSteps || !goFirst.isEmpty()) && onItsWay.contains(pos) && isThrowawayInTheWay(current, desired)) {
            return true; // a long way up takes a few searches. after each of them it came down again for the last step that it had put there
        }
        if (!stepsWait || !isThrowawayInTheWay(current, desired)) {
            return false;
        }
        if (changed.getOrDefault(pos, 0) >= CHANGED_TOO_OFTEN) {
            return part ? !goFirst.isEmpty() : goFirst.stream().anyMatch(other -> other.y > pos.y); // or behind a wall: a step up, down again, and so on for minutes
        }
        BetterBlockPos feet = ctx.playerFeet();
        if (part || !footing.containsKey(pos) || pos.y >= feet.y) {
            staysUpOn.remove(pos);
            return false;
        }
        // a step further on it's still the same one. if it was to go then, we'd turn round for it, and from there for the next one
        boolean waited = staysUpOn.contains(pos);
        int near = waited ? 2 * NEAR_BY_UP_THERE : NEAR_BY_UP_THERE;
        boolean waits = (waited || Math.abs(pos.x - feet.x) <= 1 && Math.abs(pos.z - feet.z) <= 1)
                && goFirst.stream().anyMatch(other -> other.y > (waited ? pos.y : feet.y) && Math.abs(other.x - feet.x) <= near && Math.abs(other.z - feet.z) <= near && !staysUpOn.contains(other));
        if (waits) {
            staysUpOn.add(pos);
        } else {
            staysUpOn.remove(pos);
        }
        return waits;
    }

    /**
     * One of several that built a keep was up on its roof and took away what was closest. So he came down with it, put up
     * a pillar all the way to what he had left up there, and fell off it. And four of them cut stairs into its walls to get
     * to the steps outside, so first he looks for a way around it, on new steps if need be
     */
    private void goesFromTheTop(BuilderCalculationContext bcc, Set<BetterBlockPos> steps) {
        laterDown = Collections.emptySet();
        nowDown = Collections.emptySet();
        if (!part || steps.isEmpty() || steps.stream().anyMatch(pos -> !isThrowawayInTheWay(bcc.bsi.get0(pos), Blocks.AIR.defaultBlockState()))) {
            return;
        }
        boolean goesBackAndForth = tidies && !comesBack.isEmpty(); // over new ones, each of them the highest as soon as it's there
        // his own new ones that he takes away again don't count, or he'd never have tried all of the ways
        boolean isOneLess = steps.size() < (tidies ? Math.min(stepsToGo, fewestToGo) : stepsToGo);
        if (isOneLess && !goesBackAndForth) {
            digsToSteps = false; // from here there may be a way
        }
        if (isOneLess) {
            endsShort.clear();
        }
        stepsToGo = steps.size();
        notesFewest(stepsToGo);
        boolean anyFree = tidies && steps.stream().anyMatch(pos -> !holdsSomebody(pos));
        Set<BetterBlockPos> free = anyFree ? steps.stream().filter(pos -> !holdsSomebody(pos)).collect(Collectors.toSet()) : steps;
        if (!digsToSteps && (goesBackAndForth || noWayDown.containsAll(free))) {
            digsToSteps = true;
            noWayDown.clear();
        }
        triedAll = tidies && digsToSteps && (triedAll || noWayDown.containsAll(free)) && free.stream().anyMatch(noWayDown::contains);
        List<BetterBlockPos> some = free.stream().filter(pos -> !noWayDown.contains(pos)).collect(Collectors.toList());
        if (triedAll) { // the first one that he climbs on now would be the only one he hasn't tried yet
            nowDown = free.stream().filter(noWayDown::contains).collect(Collectors.toSet());
        } else if (some.isEmpty()) {
            return;
        } else {
            if (bcc.staysInside) { // from one to the other over the top of a tower he left new ones behind him each time, outside and inside, for minutes
                List<BetterBlockPos> inside = some.stream().filter(pos -> !partOf.isOutOfTheWalls(pos.x, pos.y, pos.z)).collect(Collectors.toList());
                some = inside.isEmpty() ? some : inside;
            }
            int top = some.stream().mapToInt(pos -> pos.y).max().getAsInt();
            nowDown = some.stream().filter(pos -> pos.y > top - STEPS_AT_ONCE).collect(Collectors.toSet());
            if (tidies && partOf != null) {
                nowDown = farEndsOfRows(nowDown);
            }
        }
        laterDown = new HashSet<>(steps);
        laterDown.removeAll(nowDown);
        digsToSteps |= tidies && mayBreakKept && areShutIn(nowDown);
        if (tidies && digsToSteps && ticksOpenForSteps <= MAX_TICKS_OPEN_FOR_STEPS) {
            digsFor.addAll(nowDown); // or he'd turn round in the hole that he has just made, to close it from outside
        }
    }

    /**
     * Nine steps hung in a row on the outside of a keep. It came out through a hole in the middle, took the ones beside it, and had to open
     * the wall again at both ends for the rest. So it goes out to an end first, and back in over what's left
     */
    private Set<BetterBlockPos> farEndsOfRows(Set<BetterBlockPos> steps) {
        Set<BetterBlockPos> free = new HashSet<>(steps);
        Set<BetterBlockPos> first = new HashSet<>();
        List<BetterBlockPos> chosen = new ArrayList<>();
        for (BetterBlockPos start : steps) {
            if (!free.remove(start)) {
                continue;
            }
            List<BetterBlockPos> row = new ArrayList<>(List.of(start));
            List<BetterBlockPos> ends = new ArrayList<>();
            for (int i = 0; i < row.size(); i++) {
                int beside = 0;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BetterBlockPos next = new BetterBlockPos(row.get(i).relative(side));
                    beside += steps.contains(next) ? 1 : 0;
                    if (free.remove(next)) {
                        row.add(next);
                    }
                }
                if (beside < 2) {
                    ends.add(row.get(i));
                }
            }
            if (row.size() < A_ROW || ends.isEmpty() || !row.stream().allMatch(pos -> partOf.isOutOfTheWalls(pos.x, pos.y, pos.z))) {
                first.addAll(row);
                continue;
            }
            // the same one on the way there, and then the one that was beside it
            BetterBlockPos feet = ctx.playerFeet();
            BetterBlockPos end = ends.stream().filter(pos -> rowsFrom.stream().anyMatch(before -> before.distSqr(pos) <= 2)).findFirst()
                    .orElseGet(() -> ends.stream().max(Comparator.comparingDouble(pos -> pos.distSqr(feet))).get());
            first.add(end);
            chosen.add(end);
        }
        rowsFrom = chosen;
        return first;
    }

    /**
     * Up in the tip of a tower that was closed by then. He went up there outside, found no way in, tried the ones at the foot of it, came
     * down again with his new steps, and up once more, for ever
     */
    private boolean areShutIn(Set<BetterBlockPos> steps) {
        BetterBlockPos feet = ctx.playerFeet();
        return partOf != null && !steps.isEmpty() && !partOf.isInRoom(feet.x, feet.y, feet.z) && steps.stream().allMatch(pos -> partOf.isInRoom(pos.x, pos.y, pos.z));
    }

    /**
     * When there's no way to them, the search gives one to where it got nearest, and from there it may be a way to others
     * that ends where he came from. Between the two he went to and fro for minutes, so the second time at the same end
     * counts as none
     */
    private void noteWaysThatEndShort(boolean onlyWalked) {
        IPathExecutor current = baritone.getPathingBehavior().getCurrent();
        IPath way = current == null ? null : current.getPath();
        if (wayShort != null && way == null && ctx.playerFeet().distSqr(wayShort.getDest()) <= 2 && !endsShort.add(wayShort.getDest())) { // and not when something stopped him on it
            noWayDown.addAll(wayShortTo);
        }
        if (way != wayShort) {
            boolean endsThere = way == null || way.getGoal().isInGoal(way.getDest());
            boolean isShort = !endsThere && !onlyWalked && !nowDown.isEmpty();
            goesStraight |= !endsThere && tidies; // it's the nearest he gets by itself, like inside of a tower, when it's on the outside
            wayShort = isShort ? way : null;
            wayShortTo = isShort ? nowDown : Collections.emptySet();
        }
    }

    /**
     * To a room that was closed it looked for a way all over the land, for ten seconds and more, each time again. So once there is
     * none, the next ones stay near. But not where it has come round from further off
     */
    private void noteWhereWaysLead(boolean foundNone) {
        if (!part) {
            return;
        }
        foundNoWayRound |= foundNone;
        IPathExecutor current = baritone.getPathingBehavior().getCurrent();
        IPath way = current == null ? null : current.getPath();
        if (way == null || way == wayLookedAt) {
            return;
        }
        wayLookedAt = way;
        // the first one on a busy computer ran out of time at the wall, and from there it would have found the gate
        waysThatEndShort = way.getGoal().isInGoal(way.getDest()) ? 0 : waysThatEndShort + 1;
        foundNoWayRound |= waysThatEndShort >= ENOUGH_SHORT_WAYS;
        AABB around = nearby();
        List<BetterBlockPos> over = way.positions();
        waysLeadRound |= !over.isEmpty() && isIn(around, over.get(0)) && over.stream().anyMatch(pos -> !isIn(around, pos));
    }

    private static boolean isIn(AABB around, BetterBlockPos pos) {
        return around.contains(pos.x + 0.5, pos.y, pos.z + 0.5);
    }

    private AABB nearby() {
        int far = tidies ? FAR_OFF / 2 : FAR_OFF;
        return new AABB(origin.getX(), Integer.MIN_VALUE, origin.getZ(), origin.getX() + schematic.widthX(), origin.getY() + schematic.heightY() + ABOVE_ALL, origin.getZ() + schematic.lengthZ()).inflate(far, 0, far);
    }

    /**
     * @return Where the ways of one of several go, or {@code null} when that's anywhere
     */
    private AABB waysAround() {
        if (!part || !foundNoWayRound || waysLeadRound) {
            return null;
        }
        AABB all = nearby();
        return isIn(all, ctx.playerFeet()) ? all : null;
    }

    /**
     * What to do next depends on where it stands. Whenever that was something else in the middle of a jump it turned round, up
     * and down the same step for six minutes, until its time was up and somebody else did the same. So when it's at the same
     * spot for the third time and wants the same as then, with nothing done in between, it goes there, whatever it wants on the way
     */
    private Goal seesItThrough(Goal goal, BetterBlockPos feet) {
        if (!part || !tidies) {
            return goal;
        }
        if (!turnedRoundWith.equals(incorrectPositions)) {
            turnedRoundWith = new HashSet<>(incorrectPositions);
            turnedRoundTo.clear();
            seesThrough = null;
        }
        if (seesThrough != null) {
            if (++seesThroughFor <= TICKS_TO_GO_THROUGH && !seesThrough.isInGoal(feet.x, feet.y, feet.z)) {
                return seesThrough;
            }
            seesThrough = null;
            turnedRoundTo.clear();
        }
        if (!goal.equals(wantedLast)) {
            wantedLast = goal;
            if (turnedRoundTo.merge(Arrays.asList(feet, goal), 1, Integer::sum) == TURNS_ROUND_TOO_OFTEN) {
                logDebug("It was here before, and wanted the same. So it goes there now");
                seesThrough = goal;
                seesThroughFor = 0;
            }
        }
        return goal;
    }

    private void notesFewest(int steps) {
        if (tidies && steps < fewestToGo) { // he gets on, so the way that he goes up is as good as any
            fewestToGo = steps;
            ticksOpenForSteps = 0; // that's for each of them. else he closed every hole as soon as he had made it from then on, and made the next one
            cameBack.clear();
            cameBackBefore.clear();
            stepsNoted = -1;
        }
    }

    private boolean isThrowawayInTheWay(BlockState current, BlockState desired) {
        return desired != null && desired.getBlock() instanceof AirBlock && !(current.getBlock() instanceof FallingBlock) && isToClimbOn(current);
    }

    private boolean isFooting(BlockState current, BlockState desired) {
        return desired.getBlock() instanceof AirBlock && isToClimbOn(current);
    }

    /**
     * Whoever clears up may be out of dirt, and then climbs on whatever it has. It took those for somebody's wrong blocks: they came
     * out as soon as it saw them, also the ones of a bridge that it had just put there, and it began again at the other end of it
     */
    private boolean isToClimbOn(BlockState current) {
        return Baritone.settings().acceptableThrowawayItems.value.contains(current.getBlock().asItem()) || part && tidies && SwarmPlan.isPlain(current);
    }

    private void getsOn() {
        ticksGoingRound = 0;
        ticksDigging = 0;
        beenAt.clear();
        leftSome = false;
    }

    /**
     * Whether we've gone back and forth in the same place for long enough. A long way is always somewhere new, and mining
     * and looking for a way take their time. But what a server puts back at once could be mined for ever
     */
    private boolean isGoingRound(BuilderCalculationContext bcc) {
        boolean isSearching = baritone.getPathingBehavior().getCurrent() == null && baritone.getPathingBehavior().getInProgress().isPresent();
        boolean isDigging = ticks >= 5 && ticksDigging++ < GOING_ROUND_TICKS + 2 * ticksToDig;
        BetterBlockPos feet = ctx.playerFeet();
        if (beenAt.add(feet)) {
            ticksOnNewGround = 0;
            lastNew = feet;
        }
        if (!feet.equals(lastNew)) {
            ticksOnNewGround = TICKS_ON_NEW_GROUND;
        }
        if (part || ticksOnNewGround++ < TICKS_ON_NEW_GROUND || isDigging || isSearching || ++ticksGoingRound < GOING_ROUND_TICKS) {
            return false;
        }
        if (incorrectPositions.stream().anyMatch(pos -> pos.distSqr(feet) <= GOING_ROUND_DISTANCE * GOING_ROUND_DISTANCE && isSomebodyAt(pos))) {
            ticksGoingRound = 0; // they'll go on some time
            return false;
        }
        int left = incorrectPositions.size();
        if (Baritone.settings().builderTickScanRadius.value < REACH) { // then we haven't seen all that we've built
            recalcNearby(bcc, REACH);
        }
        if (incorrectPositions.size() < left) {
            getsOn();
            return false;
        }
        return true;
    }

    /**
     * Whether there is anything to do further away from here. Those around us wait until all of that is done: if we came back
     * after the first of them, it would be one block in each of these rounds
     */
    private boolean leavesItForLater(BuilderCalculationContext bcc) {
        if (leftSome) {
            return false;
        }
        BetterBlockPos feet = ctx.playerFeet();
        Set<BetterBlockPos> here = incorrectPositions.stream().filter(pos -> pos.distSqr(feet) <= GOING_ROUND_DISTANCE * GOING_ROUND_DISTANCE).collect(Collectors.toCollection(HashSet::new));
        changed.forEach((pos, times) -> {
            if (times > CHANGED_TOO_OFTEN) {
                here.add(pos);
            }
        });
        leftForLater.addAll(here);
        fullRecalc(bcc);
        if (leftForLater.containsAll(incorrectPositions)) {
            leftForLater.retainAll(here); // the others are as good a place to go on as any
        }
        ticksGoingRound = 0;
        ticksDigging = 0;
        beenAt.clear();
        leftSome = !leftForLater.isEmpty();
        return !leftForLater.containsAll(incorrectPositions);
    }

    /**
     * To be called for every block that we've broken. For one block of the plan it may take a few that are to stay: on the way
     * there, or for room to stand. But a wall that he put back and broke again cost him hundreds
     */
    public void onBroke(BetterBlockPos pos, BlockState was) {
        if (!onItsWay.remove(pos)) {
            onItsWay.clear(); // that was what it came for, or it's in the way of that and there's another way from here
        }
        if (!isActive() || part || origin == null || footing.containsKey(pos) || was.getDestroySpeed(ctx.world(), pos) == 0
                || !new AABB(origin.getX(), origin.getY(), origin.getZ(), origin.getX() + schematic.widthX(), origin.getY() + schematic.heightY(), origin.getZ() + schematic.lengthZ()).inflate(BESIDE_THE_BUILD).contains(VecUtils.getBlockPosCenter(pos))) {
            return;
        }
        ISchematic plan = realSchematic == null ? schematic : realSchematic; // what goes with a later layer isn't to stay either
        BlockState desired = plan.inSchematic(pos.x - origin.getX(), pos.y - origin.getY(), pos.z - origin.getZ(), was)
                ? plan.desiredState(pos.x - origin.getX(), pos.y - origin.getY(), pos.z - origin.getZ(), was, approxPlaceable) : null;
        if (desired != null && !valid(was, desired, false)) {
            return;
        }
        boolean isAsItWas = desired == null || Baritone.settings().buildIgnoreExisting.value && !ours.contains(BetterBlockPos.longHash(pos)); // with that, a hill in the plan is ground like any other
        if (isAsItWas && (GROUND.contains(was.getBlock()) || was.getBlock() instanceof LeavesBlock)) {
            brokenGround++;
        } else {
            brokenOther++;
        }
    }

    private PathingCommand pauseGoingRound(boolean isSafeToCancel, int recursions, String why) {
        givesUpWith = why;
        stepsGone = 0;
        looksOnceMore = !lookedOnceMore; // without the steps outside the rest may be within reach
        whyClosesUp = null;
        leftForLater.clear();
        getsOn();
        return onTick(false, isSafeToCancel, recursions + 1);
    }

    /**
     * The next block may have a way that leaves the others alone, so look for that first again. But finding out that it
     * hasn't is up to failureTimeoutMS of standing still, so when most of them are buried only do that now and then
     */
    private void doneWithOne() {
        finished++;
        mayShutIn = false; // that was for another one. or he'd close behind him what he came in through to take out a step
        noWayRound = 0;
        ticksWithoutPath = 0;
        mayPretend = true;
        if (noWayAround <= 3 + finished / 16) {
            againAfterThisPath = part && tidies && baritone.getPathingBehavior().getCurrent() != null; // or he'd stop halfway up, and go back for the step that he had just put there
            mayBreakKept &= againAfterThisPath;
        }
    }

    /**
     * A path over blocks that we don't have ends where the first of them should be. When none of what we came for is in
     * reach from there, the next one is the same again, and so on for ever. So do without them then, and if there is no
     * way we hear of it
     */
    private void checkPretending(BuilderCalculationContext bcc, BetterBlockPos feet, boolean hasWork) {
        if (!bcc.pretends || hasWork || ticksPretending == 0 || pretendingAt.distSqr(feet) > 4) {
            pretendingAt = feet;
            ticksPretending = bcc.pretends && !hasWork ? 1 : 0;
        } else if (!baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT) && ++ticksPretending > MAX_TICKS_PRETENDING) { // a tunnel takes its time
            ticksPretending = 0;
            mayPretend = false;
        }
    }

    /**
     * Where we've been to place a block that we have, but that has to be turned some way we can't get it to from there
     */
    private static final class Attempts {

        private final Set<BetterBlockPos> from = new HashSet<>();
        private final Set<Direction> sides = EnumSet.noneOf(Direction.class); // where there has been something outside the build to click on
        private int visits; // the others in there we haven't been to, as nothing could be placed from there
        private int gaveUp; // how often
        private int waitFor; // how many have to be built before it's worth another look
        private int lastTries; // from further away, once we had given up

        // there may be more to click on once others are there. every time it takes twice as many, as one that we break and
        // place again on every attempt would have us try for ever
        private void giveUp(int built) {
            from.clear();
            visits = 0;
            waitFor = built + (1 << Math.min(gaveUp++, 20));
        }

        // with something on another side of it, that we've put there only to stand on, it may do from where it didn't before.
        // only once for every side, or we'd go round and round. what is built beside it counts once we've given up
        private void lookAround(Set<Direction> now) {
            if (sides.addAll(now)) {
                from.clear();
                visits = 0;
                waitFor = 0;
            }
        }
    }

    /**
     * Whether it's one that we have, but that may turn out another way: a log that is to lie down needs something beside
     * it to click on, and stairs turn with us
     */
    private boolean isUpToTheClick(BlockStateInterface bsi, BlockPos pos, BlockState desired) {
        return carries(desired.getBlock()) && oneOfOursCanTurnOutAs(desired)
                && (hasToFace(bsi, pos, desired) || !containsBlockState(approxPlaceable, desired));
    }

    // the others turn out right wherever we come from, also where something else has been laid or water has run
    private static boolean facesSomewhere(BlockState state) {
        return state.hasProperty(HorizontalDirectionalBlock.FACING) || state.hasProperty(BlockStateProperties.FACING) || state.hasProperty(BlockStateProperties.ROTATION_16) || state.getBlock() instanceof BaseRailBlock;
    }

    /**
     * Whether it's better to look for the right side to place it from. #sel fill takes a furnace whichever way it faces,
     * so that is built from the top like any other cube. What won't hold us we can't get on top of. In a
     * chunk that isn't loaded we don't ask, as a mask would remember that furnace as what is there
     */
    private boolean hasToFace(BlockStateInterface bsi, BlockPos pos, BlockState desired) {
        for (Property<Direction> facing : ImmutableList.of(HorizontalDirectionalBlock.FACING, BlockStateProperties.FACING)) {
            if (desired.hasProperty(facing)) {
                return !holdsUs(desired) || !bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ()) || !isAlsoRight(desired.setValue(facing, desired.getValue(facing).getOpposite()), desired, pos);
            }
        }
        return desired.hasProperty(BlockStateProperties.ROTATION_16) || isFlatRail(desired); // they turn with us, too
    }

    // up a slope or round a corner it turns to the others beside it, whichever way it was laid
    private static boolean isFlatRail(BlockState state) {
        return state.getBlock() instanceof BaseRailBlock && (railShape(state) == RailShape.NORTH_SOUTH || railShape(state) == RailShape.EAST_WEST);
    }

    /**
     * Whether it's one that we have, but that we may have to try from more than one side. Only by standing there do we
     * find out. What won't hold us, like a carpet, can't be placed on the way up through there either
     */
    private boolean mayDependOnTheSpot(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        return isUpToTheClick(bcc.bsi, pos, desired) || containsBlockState(approxPlaceable, desired) && (!holdsUs(desired) || hangsWhereWeSeeIt(bcc, pos, desired));
    }

    /**
     * Whether what is above it is all there is to click on, like for an upright log under the edge of a roof. That can only
     * be seen from below, and there's no room to get on top of it. A wall under a roof is still built from the ground up,
     * and what can be clicked on from any side gets something beside it. Several who build together are faster without this
     */
    private boolean onlyHangs(BlockStateInterface bsi, BlockPos pos, BlockState desired) {
        return !part && canBeClicked(bsi, pos.above()) && bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ()) && isRightSide(Direction.UP, desired) && !Arrays.stream(Direction.values()).allMatch(side -> isRightSide(side, desired))
                && Arrays.stream(Direction.values()).noneMatch(side -> side != Direction.UP && isRightSide(side, desired) && canBeClicked(bsi, pos.relative(side)))
                && !(isRightSide(Direction.DOWN, desired) && getsAFooting(bsi, pos.below()));
    }

    /**
     * Not the lowest log of a post in the water. Nobody gets to where that could be seen from, so we go to it from above as before
     */
    private boolean hangsWhereWeSeeIt(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        if (!onlyHangs(bcc.bsi, pos, desired)) {
            return false;
        }
        for (int down = 1; down <= 2; down++) {
            for (Direction side : Direction.values()) {
                BetterBlockPos spot = new BetterBlockPos(pos.getX() + side.getStepX(), pos.getY() - down, pos.getZ() + side.getStepZ());
                if ((down == 2 || side.getAxis().isHorizontal()) && isBelowWhatHangs(bcc, spot, pos) && isRoomForUs(bcc, spot) && !isDeep(bcc, spot)) {
                    return true;
                }
            }
        }
        return false;
    }

    // with our eyes above it we don't see the block it hangs on from below. on the bottom of a pond we won't stand either
    private static boolean isBelowWhatHangs(BuilderCalculationContext bcc, BetterBlockPos spot, BlockPos pos) {
        return spot.y < pos.getY() && !(isOnlyWater(bcc.bsi.get0(spot)) && isOnlyWater(bcc.bsi.get0(spot.above())));
    }

    private boolean getsAFooting(BlockStateInterface bsi, BlockPos pos) {
        while (!canBeClicked(bsi, pos)) {
            BlockState wanted = placeAt(pos.getX(), pos.getY(), pos.getZ(), bsi.get0(pos));
            if (wanted != null ? !carries(wanted.getBlock()) : partOf == null || !partOf.isBuiltAt(pos.getX(), pos.getY(), pos.getZ())) {
                return false;
            }
            pos = pos.below();
        }
        return true;
    }

    private static boolean holdsUs(BlockState state) {
        return MovementHelper.canWalkOnBlockState(state) != Ternary.NO;
    }

    // once what it was put against is gone again
    private static boolean staysInTheAir(BlockState state) {
        return holdsUs(state) || state.getBlock() instanceof TrapDoorBlock;
    }

    /**
     * Whether it's worth going there with one of those
     */
    private boolean isWorthATry(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        return mayDependOnTheSpot(bcc, pos, desired) && !gaveUpOn(pos) && (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || canBeClickedOn(bcc, pos, desired) && (mayDigFor(bcc, pos, desired) || beside(bcc, pos, desired).isAnywhere()));
    }

    /**
     * What goes there whichever way we click on it is worth digging for when there's no room beside it. Most of the time we
     * see it from further off and are done before, like at the back of a niche. Not when there was room, and it was no use
     */
    private boolean mayDigFor(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        return !isUpToTheClick(bcc.bsi, pos, desired) && hasNotBeenTried(pos);
    }

    private boolean hasNotBeenTried(BetterBlockPos pos) {
        return !attempts.containsKey(pos) || attempts.get(pos).from.isEmpty();
    }

    /**
     * Whether it has to stand on something that we don't have, like a carpet on a slab. With any other block there instead,
     * we'd have to take that away again, and it would fall down
     */
    private boolean waitsForWhatWeLack(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        BetterBlockPos below = pos.below();
        if (desired.getBlock() instanceof AirBlock || holdsUs(desired) || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)
                || !(bcc.bsi.get0(below).getBlock() instanceof AirBlock)) {
            return false;
        }
        BlockState under = bcc.getSchematic(below.x, below.y, below.z, bcc.bsi.get0(below));
        return under != null && !(under.getBlock() instanceof AirBlock) && !containsBlockState(approxPlaceable, under) && !isUpToTheClick(bcc.bsi, below, under)
                && !desired.canSurvive(ctx.world(), pos);
    }

    private boolean gaveUpOn(BetterBlockPos pos) {
        Attempts tried = attempts.get(pos);
        return tried != null && built < tried.waitFor;
    }

    private List<BetterBlockPos> dependingOnTheSpot(BuilderCalculationContext bcc) {
        return incorrectPositions.stream().filter(pos -> {
            BlockState there = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
            return there.getBlock() instanceof AirBlock && desired != null && mayDependOnTheSpot(bcc, pos, desired) && !gaveUpOn(pos);
        }).collect(Collectors.toList());
    }

    /**
     * Whether our eyes are inside of something we can walk through but not click through, like tall grass or a rose bush.
     * From in there everything else is out of reach
     */
    private boolean isBlindedByAPlant(BuilderCalculationContext bcc) {
        for (Vec3 eyes : new Vec3[]{RayTraceUtils.inferSneakingEyePosition(ctx.player()), ctx.player().getEyePosition(1.0F)}) {
            BlockPos pos = BlockPos.containing(eyes);
            BlockState state = bcc.bsi.get0(pos);
            VoxelShape shape = state.getShape(ctx.world(), pos);
            if (!shape.isEmpty() && shape.bounds().move(pos).contains(eyes) && state.getCollisionShape(ctx.world(), pos).isEmpty()
                    && MovementHelper.getMiningDurationTicks(bcc, pos.getX(), pos.getY(), pos.getZ(), state, false) < COST_INF) {
                return true;
            }
        }
        return false;
    }

    /**
     * We've stood here for a moment and there was no way to place any of it, so try those from another side
     */
    private void notFrom(BuilderCalculationContext bcc, BetterBlockPos feet) {
        turned.forEach((pos, stands) -> {
            if (attempts.containsKey(pos) && stands.isPresent() && stands.get().isInGoal(feet.x, feet.y, feet.z)) {
                attempts.get(pos).lastTries++;
            }
        });
        if (turned.values().removeIf(stands -> stands.isPresent() && stands.get().isInGoal(feet.x, feet.y, feet.z))) {
            // from the middle of the block it looked as if it could be done, but only just
            standsInVain.add(new BlockPos(feet));
            inVainFor = 0;
        }
        if (standsAboveSteps.contains(new BlockPos(feet)) || standsBeforeGaps.contains(new BlockPos(feet)) || columnBeside(bcc, feet).isPresent()) {
            standsInVain.add(new BlockPos(feet));
            inVainFor = 0;
        }
        // a cow or somebody else in the way moves on. but two that build at the same ceiling wait for each other, and stood there
        // for minutes
        boolean isAlone = ctx.entitiesStream().noneMatch(entity -> entity != ctx.player() && entity.blocksBuilding && entity.distanceToSqr(Vec3.atBottomCenterOf(feet)) < 9) || ++waitedForOthers > MAX_WAITS_FOR_OTHERS;
        waitedForOthers = isAlone ? 0 : waitedForOthers;
        for (BetterBlockPos pos : isAlone ? goingToPlace : Collections.<BetterBlockPos>emptySet()) {
            Goal goal = goalToPlace(bcc, pos);
            if ((goal instanceof GoalAdjacent || goal instanceof GoalBesideOrBelow) && goal.isInGoal(feet.x, feet.y, feet.z)) { // behind a door that is open, for instance
                Attempts tried = attempts.computeIfAbsent(pos, p -> new Attempts());
                tried.from.add(feet);
                if (tried.from.size() >= MAX_SPOTS || !isAnywhere(bcc, pos, goalToPlace(bcc, pos))) {
                    tried.giveUp(built);
                }
            }
        }
        for (BetterBlockPos pos : dependingOnTheSpot(bcc)) {
            Goal goal = goalToPlace(bcc, pos);
            if (goal != null && goal.isInGoal(feet.x, feet.y, feet.z)) {
                Attempts tried = attempts.computeIfAbsent(pos, p -> new Attempts());
                tried.lookAround(sidesOutside(bcc, pos, bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))));
                tried.from.add(feet);
                tried.visits++;
                BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
                if (!part && goal instanceof GoalBeside && isUpToTheClick(bcc.bsi, pos, desired)) {
                    tried.from.addAll(spotsInVain(bcc, pos, desired));
                }
                if (tried.visits >= MAX_SPOTS || goal instanceof GoalBeside && !beside(bcc, pos, desired).isAnywhere()) {
                    tried.giveUp(built);
                }
            }
        }
    }

    /**
     * Beside it, but nothing to click on is in sight from there, or it would turn out another way. Going to each of them
     * only to find that out takes a second or more, and what we climb on for it has to go again
     */
    private List<BetterBlockPos> spotsInVain(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        Set<Direction> sides = sidesToClickOn(bcc, pos, desired);
        double reach = ctx.playerController().getBlockReachDistance();
        double eyes = ctx.player().getEyeHeight(Pose.CROUCHING);
        List<BetterBlockPos> inVain = new ArrayList<>();
        for (Direction beside : Direction.values()) {
            for (int y = pos.y - 2; y <= pos.y + 1; y++) {
                BetterBlockPos spot = new BetterBlockPos(pos.x + beside.getStepX(), y, pos.z + beside.getStepZ());
                Vec3 middle = whereToStandIn(spot, pos).add(0, eyes, 0);
                if (sides.stream().noneMatch(against -> {
                    BetterBlockPos on = pos.relative(against);
                    BlockGetter world = with(cell -> !on.equals(cell) && isToGo(bcc, cell) ? Blocks.AIR.defaultBlockState() : ctx.world().getBlockState(cell));
                    return clicksOn(on, bcc.bsi.get0(on).getShape(ctx.world(), on), against).stream().anyMatch(click -> Stream.of(Vec3.ZERO, new Vec3(ASIDE, 0, ASIDE), new Vec3(ASIDE, 0, -ASIDE), new Vec3(-ASIDE, 0, ASIDE), new Vec3(-ASIDE, 0, -ASIDE))
                            .anyMatch(off -> canPlaceFrom(world, middle.add(off), click, on, against, reach, desired)));
                })) {
                    inVain.add(spot);
                }
            }
        }
        return inVain;
    }

    private static boolean isAnywhere(BuilderCalculationContext bcc, BetterBlockPos pos, Goal goal) {
        for (Direction side : Direction.values()) {
            for (int y = pos.y - 1; y <= pos.y + 1; y++) {
                if (goal.isInGoal(pos.x + side.getStepX(), y, pos.z + side.getStepZ()) && isRoomForUs(bcc, new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void giveUpWhatDependsOnTheSpot(BuilderCalculationContext bcc) {
        attempts.values().stream().filter(tried -> built < tried.waitFor).forEach(tried -> tried.lastTries = MAX_SPOTS);
        for (BetterBlockPos pos : dependingOnTheSpot(bcc)) {
            attempts.computeIfAbsent(pos, p -> new Attempts()).giveUp(built);
        }
        attempts.values().stream().filter(tried -> !tried.from.isEmpty()).forEach(tried -> tried.giveUp(built));
    }

    /**
     * What a schematic is told is there. In a chunk that isn't loaded that's null, because what bsi says then is a
     * guess: air, or stone for everything solid if the chunk is cached
     */
    private static BlockState seen(BlockStateInterface bsi, int x, int z, BlockState current) {
        return bsi.worldContainsLoadedChunk(x, z) ? current : null;
    }

    private void fullRecalc(BuilderCalculationContext bcc) {
        incorrectPositions = new HashSet<>();
        int fromY = 0;
        int toY = schematic.heightY();
        if (onlyNewLayer) {
            int height = layerHeight();
            int start = Baritone.settings().layerOrder.value ? toY - layer * height : (layer - 1) * height;
            fromY = Math.max(start, 0);
            toY = Math.min(start + height, toY);
            onlyNewLayer = false;
        } else {
            missing.clear();
            inTheWay.clear();
            wouldNotStay.clear();
            outsideWorld = 0;
        }
        boolean hadLeftHoles = leftHoles;
        Map<BetterBlockPos, BlockState> onlyAHole = new LinkedHashMap<>(); // what we could break, but have nothing to put there
        // unless we're asked to go on without, don't look for work on the roof when we have nothing for the walls
        boolean goOnWithout = inLayers() && Baritone.settings().skipFailedLayers.value;
        int notHad = 0;
        int limit = Baritone.settings().incorrectSize.value + leftForLater.size();
        for (int y = fromY; y < toY && (goOnWithout || incorrectPositions.size() + notHad <= limit); y++) {
            for (int z = 0; z < schematic.lengthZ(); z++) {
                for (int x = schematic.nextX(0, y, z); x < schematic.widthX(); x = schematic.nextX(x + 1, y, z)) {
                    int blockX = x + origin.getX();
                    int blockY = y + origin.getY();
                    int blockZ = z + origin.getZ();
                    BlockState current = bcc.bsi.get0(blockX, blockY, blockZ);
                    if (isOutsideWorld(bcc, blockY)) { // that's air, whether the chunk is loaded or not
                        if (schematic.inSchematic(x, y, z, current) && !valid(current, schematic.desiredState(x, y, z, current, this.approxPlaceable), false)) {
                            outsideWorld++;
                        }
                        continue;
                    }
                    if (!schematic.inSchematic(x, y, z, seen(bcc.bsi, blockX, blockZ, current)) || isDam(dams, blockX, blockY, blockZ, current)
                            || dams.contains(BlockPos.asLong(blockX, blockY, blockZ)) && !bcc.bsi.worldContainsLoadedChunk(blockX, blockZ)) {
                        continue;
                    }
                    BlockState desired;
                    if (bcc.bsi.worldContainsLoadedChunk(blockX, blockZ)) { // check if its in render distance, not if its in cache
                        // we can directly observe this block, it is in render distance
                        desired = schematic.desiredState(x, y, z, current, this.approxPlaceable);
                        boolean isRight = isRight(bcc, blockX, blockY, blockZ, current, desired);
                        if (!isRight && staysForNow(bcc, new BetterBlockPos(blockX, blockY, blockZ), current, desired)) {
                            observedCompleted.remove(BetterBlockPos.longHash(blockX, blockY, blockZ));
                            continue;
                        }
                        noteWhetherOpen(new BetterBlockPos(blockX, blockY, blockZ), current, desired, isRight);
                        noteSmallChests(new BlockPos(blockX, blockY, blockZ), current, desired, isRight);
                        if (isRight) {
                            observedCompleted.add(BetterBlockPos.longHash(blockX, blockY, blockZ));
                            continue;
                        }
                        observedCompleted.remove(BetterBlockPos.longHash(blockX, blockY, blockZ));
                    } else {
                        // this is not in render distance
                        if (observedCompleted.contains(BetterBlockPos.longHash(blockX, blockY, blockZ))) {
                            continue;
                        }
                        // and we've never seen this position be correct
                        // therefore mark as incorrect
                        desired = schematic.desiredState(x, y, z, null, this.approxPlaceable);
                        if (staysForNow(bcc, new BetterBlockPos(blockX, blockY, blockZ), current, desired)) {
                            continue;
                        }
                    }
                    if (isHopeless(bcc, blockX, blockY, blockZ, current, desired)) {
                        BlockState there = hopeless.get(BetterBlockPos.longHash(blockX, blockY, blockZ));
                        if (there.getBlock() instanceof AirBlock && hasNothingToHoldIt(bcc, new BlockPos(blockX, blockY, blockZ), desired)) {
                            if (!hangsFromTheNextLayer(blockX, blockY, blockZ, desired)) {
                                wouldNotStay.merge(desired, 1, Integer::sum);
                            }
                        } else if (!(desired.getBlock() instanceof AirBlock) && !carries(desired.getBlock()) && (makesWay(bcc, blockX, blockY, blockZ, there) || isPartOf(there, desired))) {
                            missing.merge(desired, 1, Integer::sum);
                            notHad++;
                        } else {
                            // a hole is only in here when the server doesn't let us fill it
                            inTheWay.merge(there.getBlock() instanceof AirBlock ? desired : there, 1, Integer::sum);
                        }
                        continue;
                    }
                    if (!(current.getBlock() instanceof AirBlock) && !(current.getBlock() instanceof LiquidBlock) && !(desired.getBlock() instanceof AirBlock)
                            && !carries(desired.getBlock()) && bcc.bsi.worldContainsLoadedChunk(blockX, blockZ)) {
                        if (onlyAHole.size() <= Baritone.settings().incorrectSize.value) {
                            onlyAHole.put(new BetterBlockPos(blockX, blockY, blockZ), desired);
                        }
                        continue;
                    }
                    incorrectPositions.add(new BetterBlockPos(blockX, blockY, blockZ));
                    if (incorrectPositions.size() > limit) {
                        return;
                    }
                }
            }
        }
        if (!wouldNotStay.isEmpty() && !saidItWouldNotStay && !part) {
            saidItWouldNotStay = true;
            say(withoutAHold() + " I build the rest");
        }
        leftHoles = !missing.isEmpty();
        // a hole that needs another block, like a wall torch nobody can place, says nothing about these
        Set<Block> holes = missing.keySet().stream().map(BlockState::getBlock).collect(Collectors.toSet());
        onlyAHole.forEach((pos, desired) -> {
            if (hadLeftHoles && holes.contains(desired.getBlock())) {
                missing.merge(desired, 1, Integer::sum);
            } else {
                incorrectPositions.add(pos); // what we get from it may be what we need
            }
        });
    }

    private String withoutAHold() {
        return "Nobody can place these like that, as there's nothing in the build to hold them: "
                + wouldNotStay.entrySet().stream().map(e -> String.format("%sx %s", e.getValue(), e.getKey())).collect(Collectors.joining(", ")) + ".";
    }

    private Goal assemble(BuilderCalculationContext bcc, List<BlockState> approxPlaceable) {
        return assemble(bcc, approxPlaceable, false);
    }

    private Goal assemble(BuilderCalculationContext bcc, List<BlockState> approxPlaceable, boolean logMissing) {
        open.clear();
        closed.clear();
        onlyFromOutside = false;
        List<BetterBlockPos> placeable = new ArrayList<>();
        List<BetterBlockPos> breakable = new ArrayList<>();
        List<BetterBlockPos> sourceLiquids = new ArrayList<>();
        List<BetterBlockPos> flowingLiquids = new ArrayList<>();
        Map<BlockState, Integer> missing = new HashMap<>(this.missing);
        List<BetterBlockPos> outOfBounds = new ArrayList<>();
        List<Goal> toTurn = new ArrayList<>();
        Map<BlockState, Integer> wouldFall = new HashMap<>();
        Map<BlockState, Integer> noWayToPlace = new HashMap<>();
        List<BetterBlockPos> inTheAir = new ArrayList<>(); // nothing to click on
        List<BetterBlockPos> noRoom = new ArrayList<>(); // to click on it from
        List<BetterBlockPos> givenUp = new ArrayList<>();
        List<BetterBlockPos> stayOpen = new ArrayList<>();
        List<BetterBlockPos> besideGaps = new ArrayList<>();
        standsAboveSteps.clear();
        standsBeforeGaps.clear();
        turning.clear();
        incorrectPositions.forEach(pos -> {
            if (leftForLater.contains(pos)) {
                return;
            }
            BlockState state = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, state);
            if (desired == null || isHopeless(bcc, pos.x, pos.y, pos.z, state, desired) || staysForNow(bcc, pos, state, desired)) {
                // no longer part of it, like what turned out not to be a block to replace once we could see it
                outOfBounds.add(pos);
            } else if (part && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && isRight(bcc, pos.x, pos.y, pos.z, state, desired)) {
                outOfBounds.add(pos); // somebody else did it. without this it would walk there to see that
            } else if ((state.getBlock() instanceof AirBlock || state.getBlock() instanceof LiquidBlock) && bcc.wouldFallWrong(pos.x, pos.y, pos.z, desired)) {
                wouldFall.merge(desired, 1, Integer::sum);
            } else if (state.getBlock() instanceof AirBlock || isPartOf(state, desired)) {
                // air where we want air is a block we haven't seen, not one we are missing
                if (hangsOnWhatComesOut(bcc, pos, desired)) {
                    return;
                }
                if (gaveUpOn(pos) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                    Set<Direction> forNow = sidesToClickOn(bcc, pos, desired);
                    forNow.removeIf(side -> !isToStayFree(bcc, pos.relative(side)));
                    attempts.get(pos).lookAround(forNow);
                }
                boolean turns = part && !isPartOf(state, desired) && isTurned(desired) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z);
                Optional<Goal> stand = !turns ? null : IntStream.range(0, approxPlaceable.size()).anyMatch(slot -> makes(slot, desired)) ? whereToTurn(pos, desired) : Optional.empty();
                if (!(desired.getBlock() instanceof AirBlock) && waitsToClose(bcc, pos.x, pos.y, pos.z)) {
                    stayOpen.add(pos);
                    return;
                }
                if (turns && waitsForTheOneBelow(bcc.bsi, pos)) {
                    return; // wherever we stood, we wouldn't place it yet
                }
                if (turns && waitsForAGap(bcc, pos)) {
                    besideGaps.add(pos);
                    return;
                }
                if (turns) {
                    turning.add(pos);
                }
                boolean lacksSomethingBeside = stand != null && !stand.isPresent() && bcc.hasThrowaway && carries(desired.getBlock()) && staysInTheAir(desired) && sidesToClickOn(bcc, pos, desired).isEmpty();
                if (lacksSomethingBeside) {
                    inTheAir.add(pos);
                }
                if (stand != null && stand.isPresent()) {
                    toTurn.add(fromOutside(pos, stand.get()));
                } else if (stand != null && (lacksSomethingBeside || hasSomethingBeside(pos))) {
                    missing.put(desired, 1 + missing.getOrDefault(desired, 0)); // it would only stand there and not get to place it
                } else if (waitsForWhatWeLack(bcc, pos, desired)) {
                    missing.merge(desired, 1, Integer::sum);
                } else if (desired.getBlock() instanceof AirBlock || containsBlockState(approxPlaceable, desired) && (part || !wouldLieDown(bcc, pos, desired)) && (turns || holdsUs(desired) && !gaveUpOn(pos) && !turnsInTheAir(bcc, pos, desired) && (!isUpToTheClick(bcc.bsi, pos, desired) || !canBeClickedOnWhatStays(bcc, pos, desired) || beside(bcc, pos, desired).isAnywhere()))
                        || !turns && isWorthATry(bcc, pos, desired)) {
                    if (bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                        placeable.add(pos);
                    } else {
                        // we don't know what's there, so just get to it. placing comes before breaking, and a block to
                        // break at the edge of what we can see would be a reason to go there or not with every other step
                        breakable.add(pos);
                    }
                } else {
                    boolean liesDown = !part && containsBlockState(approxPlaceable, desired) && wouldLieDown(bcc, pos, desired);
                    (liesDown || mayDependOnTheSpot(bcc, pos, desired) || gaveUpOn(pos) && containsBlockState(approxPlaceable, desired) ? noWayToPlace : missing).merge(desired, 1, Integer::sum);
                    if (!part && (liesDown || isUpToTheClick(bcc.bsi, pos, desired)) && staysInTheAir(desired) && !gaveUpOn(pos)
                            && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && sidesToClickOn(bcc, pos, desired).isEmpty()) {
                        inTheAir.add(pos);
                    }
                    if (!part && gaveUpOn(pos) && isUpToTheClick(bcc.bsi, pos, desired) && staysInTheAir(desired) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                        givenUp.add(pos);
                    }
                    if (!part && isUpToTheClick(bcc.bsi, pos, desired) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && !waitsForTheOneBelow(bcc.bsi, pos)
                            && !gaveUpOn(pos) && hasNotBeenTried(pos) && canBeClickedOn(bcc, pos, desired)) {
                        noRoom.add(pos);
                    }
                }
            } else {
                if (state.getBlock() instanceof LiquidBlock) {
                    // if the block itself is JUST a liquid (i.e. not just a waterlogged block), we CANNOT break it
                    // TODO for 1.13 make sure that this only matches pure water, not waterlogged blocks
                    if (state.getFluidState().isSource() || !MovementHelper.possiblyFlowing(state) && carries(desired.getBlock())) {
                        // if it's a source block then we want to replace it with a throwaway
                        // falling water stays for as long as its source does, which can be outside of the build. what goes
                        // there can be placed right into it, but there's nothing to do about it where we want air
                        sourceLiquids.add(pos);
                    } else if (staysWet.contains(pos) && carries(desired.getBlock()) && containsBlockState(approxPlaceable, desired) && !gaveUpOn(pos)) {
                        placeable.add(pos); // that pushes the water away
                    } else {
                        flowingLiquids.add(pos);
                    }
                } else {
                    breakable.add(pos);
                }
            }
        });
        incorrectPositions.removeAll(outOfBounds);
        isDrying |= !flowingLiquids.isEmpty();
        wetNow = flowingLiquids;
        BetterBlockPos feet = ctx.playerFeet();
        fillsWater = sourceLiquids.stream().anyMatch(pos -> Math.abs(pos.x - feet.x) <= 3 && Math.abs(pos.y - feet.y) <= 3 && Math.abs(pos.z - feet.z) <= 3);
        nothingToClickOn = placeable.isEmpty() ? inTheAir : Collections.emptyList();
        turning.addAll(placeable);
        onlyOnesToClickOn = findOnlyOnesToClickOn(bcc, turning, nothingToClickOn);
        // for a part, what it climbs on to get up there stays for so long. else it would take that down first, and put it there again
        keepsFooting = part && toTurn.isEmpty() && placeable.isEmpty() && !turnedUnknown && bcc.hasThrowaway && inTheAir.stream().anyMatch(pos -> !goalsToPutSomethingBeside(bcc, pos, Collections.emptySet()).isEmpty());
        Map<BetterBlockPos, Goal> toBreakAt = new LinkedHashMap<>();
        // all of the top first. through a lid that is on there already we'd drop into a hole, and not get out of it any more
        int openTop = !bcc.hasThrowaway || mayBreakKept ? Integer.MIN_VALUE : sourceLiquids.stream().filter(pos -> isOpenOnTop(bcc, pos)).mapToInt(pos -> pos.y).max().orElse(Integer.MIN_VALUE);
        boolean anyOpen = openTop != Integer.MIN_VALUE;
        breakable.stream()
                .filter(pos -> pos.y >= openTop && !(anyOpen && isLid(bcc, pos)))
                .filter(pos -> sourceLiquids.isEmpty() || !waterFirst(bcc, pos.x, pos.y, pos.z))
                .filter(pos -> !onlyOnesToClickOn.contains(BetterBlockPos.longHash(pos)) && !((keepsFooting || leavesSteps) && isFooting(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)))))
                .forEach(pos -> toBreakAt.put(pos, breakGoal(pos, bcc)));
        Collection<Goal> toBreak = toBreakAt.values();
        seesHowLongTheyStayOpen(bcc, stayOpen);
        onlyCloses = !placeable.isEmpty() && toTurn.isEmpty() && sourceLiquids.isEmpty() && undone.keySet().containsAll(placeable);
        Set<BetterBlockPos> steps = changed.keySet().stream().filter(pos -> toBreakAt.containsKey(pos) && isStep(pos, bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)))).collect(Collectors.toSet());
        boolean onlySteps = steps.size() == toBreakAt.size(); // what we put there on the way is no reason to turn round
        List<Goal> toPlace = new ArrayList<>(toTurn);
        // List.contains for every position was quadratic, and placeable is in the thousands on a big build
        Set<BetterBlockPos> placeableSet = new HashSet<>(placeable);
        goingToPlace = placeableSet;
        lastOne = placeable.size() == 1 && toTurn.isEmpty() && toBreak.isEmpty() && sourceLiquids.isEmpty() ? placeable.get(0) : null;
        Set<BetterBlockPos> holes = new HashSet<>(noRoom);
        holes.addAll(placeable);
        lastHoles = part || mayShutIn || holes.isEmpty() || holes.size() + breakable.size() > MAX_LAST_HOLES || !sourceLiquids.isEmpty() || !flowingLiquids.isEmpty() ? null : new LastHoles(bcc, holes, breakable);
        LastHoles room = part || mayShutIn || holes.isEmpty() || holes.size() > MAX_LAST_HOLES || !sourceLiquids.isEmpty() || !flowingLiquids.isEmpty() ? null : new LastHoles(bcc, holes);
        bcc.leaves = lastHoles != null && breakable.isEmpty() ? lastHoles.roomAround(feet) : null;
        bcc.leavesAtTheBottom = room != null && room.shutsIn(feet) && room.isDoneIn(breakable) && room.opensAtTheBottom();
        if (bcc.leavesAtTheBottom) {
            bcc.leaves = room.roomAround(feet);
        }
        digsFor.removeIf(pos -> !incorrectPositions.contains(pos) || gaveUpOn(pos));
        ticksOpenForSteps = undone.isEmpty() ? 0 : part && !digsFor.isEmpty() ? ticksOpenForSteps + 1 : ticksOpenForSteps;
        if (ticksOpenForSteps > MAX_TICKS_OPEN_FOR_STEPS) {
            digsFor.clear();
            noWayDown.addAll(nowDown); // closes that, and sees to the others. he went on making holes for these that he closed right away
            ticksOpenForSteps = 0;
        }
        List<BetterBlockPos> waiting = new ArrayList<>();
        List<Goal> onceWeAreThrough = new ArrayList<>();
        placeable.forEach(pos -> {
            if (waitsForAGap(bcc, pos)) {
                besideGaps.add(pos);
                return;
            }
            if (waitsForWorkInside(pos) || lastHoles != null && lastHoles.waits(pos)) {
                waiting.add(pos);
                return;
            }
            if (!mayBreakKept && closesWater(bcc, pos.x, pos.y, pos.z)) {
                return;
            }
            if (digsFor.contains(pos)) { // the first bit of room on the way isn't where it can be placed from
                List<Goal> stands = standsToGetTo(bcc, pos, true);
                toPlace.addAll(stands);
                if (!stands.isEmpty() || turnedUnknown) {
                    return;
                }
                digsFor.remove(pos);
            }
            if (!placeableSet.contains(pos.below()) && !placeableSet.contains(pos.below(2))) {
                Goal goal = goalToPlace(bcc, pos);
                if (goal != null) {
                    Goal there = fromOutside(pos, goal);
                    (goesThrough.contains(pos) ? onceWeAreThrough : toPlace).add(there);
                }
            }
        });
        if (toPlace.isEmpty() && toBreak.isEmpty() && sourceLiquids.isEmpty()) {
            toPlace.addAll(onceWeAreThrough); // there's nothing else to go there for
        }
        // what is only filled in, from the top down. above one that has water on it we'd be swimming, with nothing to place
        Set<BetterBlockPos> surface = new HashSet<>();
        List<BetterBlockPos> noStand = new ArrayList<>();
        List<BetterBlockPos> inColumns = new ArrayList<>();
        sourceLiquids.forEach(pos -> {
            int y = pos.y;
            while (isToBeFilled(bcc, pos.x, y, pos.z) && isToBeFilled(bcc, pos.x, y + 1, pos.z)) {
                y++;
            }
            int bottom = pos.y;
            while (!dams.isEmpty() && isToBeFilled(bcc, pos.x, bottom, pos.z) && isToBeFilled(bcc, pos.x, bottom - 1, pos.z)) {
                bottom--;
            }
            if (isUnderDam(bcc, pos.x, bottom, pos.z)) {
                toPlace.addAll(goalsUnderDam(bcc, new BetterBlockPos(pos.x, bottom, pos.z)));
                return;
            }
            BetterBlockPos bottomOfColumn = mayBreakKept ? null : bottomOfColumn(bcc, pos.x, pos.y, pos.z);
            if (bottomOfColumn != null && topOfColumn(bcc, pos.x, pos.y, pos.z) > bottomOfColumn.y) {
                if (bottomOfColumn.equals(pos)) {
                    standsBesideColumn(bcc, pos).forEach(stand -> toPlace.add(new GoalBlock(stand)));
                }
                inColumns.add(new BetterBlockPos(pos.x, y + 1, pos.z));
                return;
            }
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
            boolean loaded = bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z);
            boolean turns = loaded && desired != null && isTurned(desired) && isUpToTheClick(bcc.bsi, pos, dry(desired));
            if (turns || loaded && desired != null && desired.hasProperty(BlockStateProperties.WATERLOGGED) && carries(desired.getBlock())) {
                // like slabs: others of them around it are under water too, and we don't walk over those to get right above it
                boolean nothingBeside = turns && sidesToClickOn(bcc, pos, desired).isEmpty();
                Optional<Goal> stand = nothingBeside ? Optional.empty() : whereToTurn(pos, desired);
                if (stand != null) {
                    stand.ifPresent(toPlace::add);
                }
                if (turns) { // to get right above it we'd put it below our feet, whichever way round that turns out
                    if (stand != null && !stand.isPresent()) {
                        noStand.add(pos);
                        noWayToPlace.merge(desired, 1, Integer::sum);
                    }
                    return;
                }
            }
            if (isPit(bcc, pos.x, y, pos.z)) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (bcc.bsi.get0(pos.x, y + 1, pos.z).getBlock() instanceof AirBlock) {
                        toPlace.add(new GoalBlock(pos.x + side.getStepX(), y + 2, pos.z + side.getStepZ()));
                    }
                }
                if (!mayBreakKept) {
                    return;
                }
            }
            surface.add(new BetterBlockPos(pos.x, y + 1, pos.z));
        });
        if (toPlace.isEmpty() && toBreak.isEmpty() && surface.isEmpty()) {
            surface.addAll(inColumns); // no way to stand beside any of them
        }
        surface.stream().filter(pos -> !anyOpen || !isLid(bcc, pos)).forEach(pos -> toPlace.add(new GoalBlock(pos)));
        if (toPlace.isEmpty() && onlySteps) {
            digsFor.addAll(nearestWithGoals(noRoom, pos -> standsToGetTo(bcc, pos, ours.isEmpty() || noWayInWith == built), toPlace)); // what we've built ourselves goes first, that gets back there
        }
        if (toPlace.isEmpty() && onlySteps && !turnedUnknown && !waiting.isEmpty() && (!part || toBreakAt.keySet().stream().noneMatch(digsFor::contains))) {
            digsFor.clear(); // it can't be done, so at least leave no hole
            lastHoles = null;
            waiting.forEach(pos -> toPlace.add(placementGoal(pos, bcc)));
        }
        if (toPlace.isEmpty() && onlySteps && !turnedUnknown && bcc.hasThrowaway) {
            noStand.forEach(pos -> toPlace.addAll(goalsToPutSomethingBeside(bcc, pos, Collections.emptySet())));
            // what is right above another one of them would close that in
            Set<BetterBlockPos> all = new HashSet<>(inTheAir);
            nearestWithGoals(inTheAir.stream().filter(pos -> !all.contains(pos.below())).collect(Collectors.toList()), pos -> goalsToPutSomethingBeside(bcc, pos, Collections.emptySet()), toPlace);
            if (toPlace.isEmpty()) {
                nearestWithGoals(inTheAir, pos -> goalsToPutSomethingBeside(bcc, pos, Collections.emptySet()), toPlace);
            }
        }
        if (toPlace.isEmpty() && onlySteps) {
            // from right beside it there was no way. it may take a step back, or something else to click on
            givenUp.forEach(pos -> {
                Optional<Goal> stand = attempts.get(pos).lastTries < MAX_SPOTS ? whereToTurn(pos, bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))) : Optional.<Goal>empty();
                if (stand != null) {
                    stand.ifPresent(toPlace::add);
                }
            });
            if (toPlace.isEmpty() && !turnedUnknown && bcc.hasThrowaway) {
                givenUp.forEach(pos -> toPlace.addAll(goalsToPutSomethingBeside(bcc, pos, attempts.get(pos).sides))); // every side once
            }
        }
        if (toPlace.isEmpty() && toBreak.isEmpty() && !turnedUnknown && !besideGaps.isEmpty()) {
            closesGaps = true; // nothing more can be done in there
            if (part) {
                return new GoalBlock(feet); // some of those have to be turned, the next tick looks where to stand for that
            }
            besideGaps.forEach(pos -> toPlace.add(placementGoal(pos, bcc)));
        }

        keepsSteps = !toPlace.isEmpty();
        stepsWait |= keepsSteps;
        noteWhatComesBack(bcc);
        goFirst = keepsSteps ? Collections.emptyList() : toBreakAt.keySet().stream().filter(pos -> changed.getOrDefault(pos, 0) < CHANGED_TOO_OFTEN && !onItsWay.contains(pos)).collect(Collectors.toList());
        goesFromTheTop(bcc, keepsSteps ? Collections.emptySet() : onItsWay.isEmpty() || onItsWay.containsAll(toBreakAt.keySet()) ? toBreakAt.keySet()
                : toBreakAt.keySet().stream().filter(pos -> !onItsWay.contains(pos)).collect(Collectors.toSet()));
        bcc.opensForSteps = part && tidies && digsToSteps && !comesBack.isEmpty() && !keepsSteps;
        bcc.closesUp = part && tidies && keepsSteps;
        someStepsWait = toBreakAt.keySet().removeIf(pos -> waitsForOneAbove(pos, bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))));
        onlyToBreak = keepsSteps ? Collections.emptyList() : new ArrayList<>(toBreakAt.values());
        if (keepsSteps) { // beside a step that stays we'd stand and do nothing
            toBreakAt.keySet().removeAll(steps);
            // nor go down for what we came up on, to put it there again for the next one. four steps below the tip of a tower the one on
            // its side was nearer, and from down there nobody found a way up any more
            // at a keep it came up outside for a hole that it had made, and took the steps away as soon as it was up there, three times.
            // once it has closed that one and opened it again, it's the way to them, and it did nothing else until time was up
            // and not by where it stands now. on its way there it comes past above the hole, went down for its steps from there, and up again
            placeable.stream().filter(pos -> pos.y >= feet.y).forEach(closesUpThere::add);
            boolean isStillUpThere = part && tidies && placeable.stream().anyMatch(pos -> closesUpThere.contains(pos) && undone.getOrDefault(pos, 0) <= 1);
            if ((!mayBreakKept || tidies && !noWayEvenSo) && (!onlyCloses || isStillUpThere)) {
                // and whoever clears up doesn't go up for one either, as that isn't further up any more when it's half way there. it turned round in every jump
                toBreakAt.keySet().removeIf(pos -> (part && tidies || pos.y < Math.min(feet.y, stoodAt)) && isThrowawayInTheWay(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))));
            }
            return new JankyGoalComposite(new GoalComposite(toPlace.toArray(new Goal[0])), new GoalComposite(toBreakAt.values().toArray(new Goal[0])));
        }
        if (toBreak.isEmpty() && !stayOpen.isEmpty()) {
            if (++stayedOpenFor < MAX_TICKS_STAYED_OPEN) {
                return new GoalBlock(feet); // it won't be long
            }
            rooms = null; // nobody can take it out
            closesOverSteps = true;
            closesFromOutside = false; // that is asked again in the same tick
        }
        stayedOpenFor = 0;
        lacking.clear();
        missing.keySet().forEach(state -> lacking.add(state.getBlock()));
        lacks = missing.values().stream().mapToInt(Integer::intValue).sum();
        lacksOnlyAWay = !noWayToPlace.isEmpty() && inTheWay.isEmpty() && missing.keySet().stream().allMatch(state -> isHalf(state, DoubleBlockHalf.UPPER)); // comes with the lower one
        if (toBreak.isEmpty()) {
            if (logMissing && !missing.isEmpty()) {
                say("Missing materials for at least:");
                say(missing.entrySet().stream()
                        .map(e -> String.format("%sx %s", e.getValue(), e.getKey()))
                        .collect(Collectors.joining("\n")));
            }
            if (logMissing && !noWayToPlace.isEmpty()) {
                say("Have these, but found no way to place them like this:");
                say(noWayToPlace.entrySet().stream()
                        .map(e -> String.format("%sx %s", e.getValue(), e.getKey()))
                        .collect(Collectors.joining("\n")));
            }
            if (logMissing && !inTheWay.isEmpty()) {
                say("Not allowed or unable to break at least:");
                say(inTheWay.entrySet().stream()
                        .map(e -> String.format("%sx %s", e.getValue(), e.getKey()))
                        .collect(Collectors.joining("\n")));
            }
            if (logMissing && !wouldNotStay.isEmpty()) {
                say(withoutAHold());
            }
            if (logMissing && outsideWorld > 0) {
                say(String.format("%s blocks are above or below what the world has room for", outsideWorld));
            }
            if (logMissing && !wouldFall.isEmpty()) {
                say("Would fall, as there is nothing below them yet:");
                say(wouldFall.entrySet().stream()
                        .map(e -> String.format("%sx %s", e.getValue(), e.getKey()))
                        .collect(Collectors.joining("\n")));
            }
            if (logMissing && !flowingLiquids.isEmpty()) {
                say("Unreplaceable liquids at at least:");
                say(flowingLiquids.stream()
                        .map(p -> String.format("%s %s %s", SettingsUtil.maybeCensor(p.x), SettingsUtil.maybeCensor(p.y), SettingsUtil.maybeCensor(p.z)))
                        .collect(Collectors.joining("\n")));
            }
            return null;
        }
        return new GoalComposite(toBreak.toArray(new Goal[0]));
    }

    @FunctionalInterface
    private interface Rooms {

        boolean has(int x, int y, int z);
    }

    /**
     * The last few blocks of a build, and where somebody would be shut in with all of them there. In a house without a door
     * they go in from outside: from below the last hole of the roof we'd end up in there, with no way out but to break it
     */
    private final class LastHoles {

        private final BuilderCalculationContext bcc;
        private final Set<BetterBlockPos> holes;
        private final Map<BetterBlockPos, Boolean> known = new HashMap<>();
        private final boolean hasWorkInside;

        private LastHoles(BuilderCalculationContext bcc, Set<BetterBlockPos> holes, List<BetterBlockPos> breakable) {
            this.bcc = bcc;
            this.holes = holes;
            // but not what we've climbed on. to get out again we'd put it there once more
            this.hasWorkInside = Stream.concat(holes.stream(), breakable.stream().filter(pos -> !footing.containsKey(pos))).anyMatch(pos -> hasRoomBeside(pos, true) && !hasRoomBeside(pos, false));
        }

        // only the one room that it's asked about
        private LastHoles(BuilderCalculationContext bcc, Set<BetterBlockPos> holes) {
            this.bcc = bcc;
            this.holes = holes;
            this.hasWorkInside = false;
        }

        private boolean isDoneIn(List<BetterBlockPos> breakable) {
            return breakable.stream().noneMatch(pos -> known.containsKey(pos) || known.containsKey(pos.below()))
                    && holes.stream().noneMatch(pos -> Arrays.stream(Direction.values()).map(pos::relative).anyMatch(beside -> known.containsKey(beside) || known.containsKey(beside.below())) && !hasRoomBeside(pos, false));
        }

        /**
         * In a tower without a door he took out what he had climbed on, and put it there again to get out through a window
         * high up, for ever. Down here it's through the wall, and that can be closed from outside
         */
        private boolean opensAtTheBottom() {
            return new ArrayList<>(known.entrySet()).stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).filter(feet -> MovementHelper.canWalkOn(bcc.bsi, feet.x, feet.y - 1, feet.z)).anyMatch(feet ->
                    Direction.Plane.HORIZONTAL.stream().anyMatch(side -> {
                        BetterBlockPos wall = feet.relative(side);
                        BetterBlockPos behind = wall.relative(side);
                        return !known.containsKey(wall) && canGoThrough(wall) && canGoThrough(wall.above()) && Stream.of(behind, behind.above()).allMatch(pos -> MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y, pos.z))
                                && IntStream.rangeClosed(1, MAX_DROP).anyMatch(down -> MovementHelper.canWalkOn(bcc.bsi, behind.x, behind.y - down, behind.z)) && !shutsIn(behind);
                    }));
        }

        private boolean canGoThrough(BetterBlockPos pos) {
            BlockState there = bcc.bsi.get0(pos);
            return MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y, pos.z, there)
                    || Baritone.settings().allowBreak.value && !there.hasBlockEntity() && !(there.getBlock() instanceof FallingBlock) && carries(there.getBlock()) && isInPlan(bcc, pos)
                    && valid(there, bcc.getSchematic(pos.x, pos.y, pos.z, there), false); // so it gets back there
        }

        /**
         * What we've broken to get in stays open until we're done in there, or we'd stand before a closed wall again
         */
        private boolean waits(BetterBlockPos pos) {
            return hasWorkInside && undone.containsKey(pos) && isOutside(pos);
        }

        private boolean isFree(BetterBlockPos pos) {
            if (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                return true;
            }
            BlockState there = bcc.bsi.get0(pos);
            if (holes.contains(pos)) {
                return !holdsUs(bcc.getSchematic(pos.x, pos.y, pos.z, there));
            }
            return there.getBlock() instanceof LiquidBlock || isToGo(bcc, pos) || there.getBlock() instanceof DoorBlock || there.getBlock() instanceof FenceGateBlock || there.getBlock() instanceof TrapDoorBlock
                    || MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y, pos.z, there);
        }

        private boolean isOutOfTheBuild(BetterBlockPos feet) {
            int x = feet.x - origin.getX();
            int y = feet.y - origin.getY();
            int z = feet.z - origin.getZ();
            return x < 0 || y < 0 || z < 0 || x >= schematic.widthX() || y >= schematic.heightY() || z >= schematic.lengthZ();
        }

        private boolean isRoomIn(BetterBlockPos feet) {
            return isFree(feet) && isFree(feet.above());
        }

        private boolean shutsIn(BetterBlockPos feet) {
            if (!isRoomIn(feet) || isOutOfTheBuild(feet)) {
                return false; // in the middle of one of them, or it's not us who close that
            }
            Boolean before = known.get(feet);
            if (before != null) {
                return before;
            }
            Set<BetterBlockPos> seen = new HashSet<>();
            Deque<BetterBlockPos> next = new ArrayDeque<>();
            seen.add(feet);
            next.add(feet);
            boolean isOut = false;
            while (!next.isEmpty() && !isOut) {
                BetterBlockPos pos = next.poll();
                for (Direction side : Direction.values()) {
                    BetterBlockPos beside = pos.relative(side);
                    if (!seen.contains(beside) && isRoomIn(beside)) {
                        seen.add(beside);
                        next.add(beside);
                        isOut |= isOutOfTheBuild(beside) || Boolean.FALSE.equals(known.get(beside));
                    }
                }
                isOut |= seen.size() > MAX_ROOM;
            }
            boolean shut = !isOut;
            seen.forEach(pos -> known.put(pos, shut));
            return shut;
        }

        /**
         * Whether it can be placed from where we wouldn't be shut in, and there's somewhere right beside it where we would
         */
        private boolean isOutside(BetterBlockPos pos) {
            return hasRoomBeside(pos, false) && hasRoomBeside(pos, true);
        }

        private boolean hasRoomBeside(BetterBlockPos pos, boolean shut) {
            for (Direction side : Direction.values()) {
                for (int down = 0; down < 2; down++) {
                    BetterBlockPos beside = pos.relative(side).below(down);
                    if (!beside.equals(pos) && !beside.equals(pos.below()) && isRoomIn(beside) && shutsIn(beside) == shut) {
                        return true;
                    }
                }
            }
            return false;
        }

        // for the search, which runs beside the game
        private Rooms shutIn(BetterBlockPos pos) {
            LongOpenHashSet there = new LongOpenHashSet();
            for (BlockPos beside : BlockPos.betweenClosed(pos.offset(-1, -2, -1), pos.offset(1, 1, 1))) {
                BetterBlockPos feet = BetterBlockPos.from(beside);
                if (isRoomIn(feet) && shutsIn(feet)) {
                    there.add(BetterBlockPos.longHash(feet));
                }
            }
            return (x, y, z) -> there.contains(BetterBlockPos.longHash(x, y, z));
        }

        private LongOpenHashSet roomAround(BetterBlockPos feet) {
            if (!shutsIn(feet)) {
                return null;
            }
            LongOpenHashSet room = new LongOpenHashSet();
            known.forEach((pos, shut) -> {
                if (shut) {
                    room.add(BetterBlockPos.longHash(pos));
                    room.add(BetterBlockPos.longHash(pos.above()));
                }
            });
            return room;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof LastHoles && holes.equals(((LastHoles) o).holes);
        }

        @Override
        public int hashCode() {
            return holes.hashCode();
        }
    }

    private static final class GoalOutside implements Goal {

        private final Goal goal;
        private final Rooms shutIn;
        private final Object rooms; // where those come from, or it would be another goal in every tick

        private GoalOutside(Goal goal, Rooms shutIn, Object rooms) {
            this.goal = goal;
            this.shutIn = shutIn;
            this.rooms = rooms;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return goal.isInGoal(x, y, z) && !shutIn.has(x, y, z);
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return goal.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof GoalOutside && goal.equals(((GoalOutside) o).goal) && rooms.equals(((GoalOutside) o).rooms);
        }

        @Override
        public int hashCode() {
            return goal.hashCode() * 31 + 7;
        }

        @Override
        public String toString() {
            return "Outside{" + goal + "}";
        }
    }

    /**
     * From the ground to the tip of a tower the search looked at half of the castle and a million places, and was out of time. What each
     * block up costs isn't known to a goal. Like this it's no longer the cheapest way, but it's found
     */
    private static final class GoalStraight implements Goal {

        private static final double WEIGHT = 3;
        private final Goal goal;

        private GoalStraight(Goal goal) {
            this.goal = goal;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return goal.isInGoal(x, y, z);
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return WEIGHT * goal.heuristic(x, y, z);
        }

        @Override
        public double heuristic() {
            return WEIGHT * goal.heuristic();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof GoalStraight && goal.equals(((GoalStraight) o).goal);
        }

        @Override
        public int hashCode() {
            return goal.hashCode() * 31 + 11;
        }

        @Override
        public String toString() {
            return "Straight{" + goal + "}";
        }
    }

    public static class JankyGoalComposite implements Goal {

        private final Goal primary;
        private final Goal fallback;

        public JankyGoalComposite(Goal primary, Goal fallback) {
            this.primary = primary;
            this.fallback = fallback;
        }


        @Override
        public boolean isInGoal(int x, int y, int z) {
            return primary.isInGoal(x, y, z) || fallback.isInGoal(x, y, z);
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return primary.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }

            JankyGoalComposite goal = (JankyGoalComposite) o;
            return Objects.equals(primary, goal.primary)
                    && Objects.equals(fallback, goal.fallback);
        }

        @Override
        public int hashCode() {
            int hash = -1701079641;
            hash = hash * 1196141026 + primary.hashCode();
            hash = hash * -80327868 + fallback.hashCode();
            return hash;
        }

        @Override
        public String toString() {
            return "JankyComposite Primary: " + primary + " Fallback: " + fallback;
        }
    }

    public static class GoalBreak extends GoalGetToBlock {

        public GoalBreak(BlockPos pos) {
            super(pos);
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            // can't stand right on top of a block, that might not work (what if it's unsupported, can't break then)
            if (y > this.y) {
                return false;
            }
            // but any other adjacent works for breaking, including inside or below
            return super.isInGoal(x, y, z);
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalBreak{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 1636324008;
        }
    }

    /**
     * Where to go to place that. Not where we've already found out that it can't be placed from
     *
     * @return {@code null} if that isn't known yet
     */
    private Goal goalToPlace(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        if (isPartOf(there, desired) || !mayDependOnTheSpot(bcc, pos, desired) || containsBlockState(approxPlaceable, desired) && !canBeClickedOnWhatStays(bcc, pos, desired)) {
            return placementGoal(pos, bcc);
        }
        GoalBeside beside = beside(bcc, pos, desired);
        if (shutsOut(bcc, pos, desired) && !beside.isAnywhere()) {
            return fromTheWallBehind(pos);
        }
        if (!mayDigFor(bcc, pos, desired) || beside.isAnywhere()) {
            return beside;
        }
        Optional<Goal> stand = part || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) ? Optional.<Goal>empty() : whereToTurn(pos, desired);
        return stand == null ? null : stand.orElseGet(() -> new GoalBeside(pos, pos.y, Collections.emptySet()));
    }

    /**
     * The fence of a balcony, which nobody climbs back over. One of them stood on the edge outside of it and put it there, took
     * it out again to get in, and put it there once more. One on top of another is no fence but a pole, and all of them stood
     * on the flags of a castle for good with the tip of each pole missing
     */
    private boolean shutsOut(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        boolean waits = part && leavesSteps && !fencesFromAnywhere && keepsPeopleOff(desired, bcc.bsi.get0(pos.below()))
                && partOf.isAtTheEdge(pos.x, pos.y, pos.z);
        fencesWait |= waits;
        return waits;
    }

    static boolean keepsPeopleOff(BlockState desired, BlockState below) {
        return isFence(desired) && !isFence(below);
    }

    private static boolean isFence(BlockState state) {
        return state.getBlock() instanceof FenceBlock || state.getBlock() instanceof WallBlock;
    }

    private Goal fromTheWallBehind(BetterBlockPos pos) {
        List<Goal> spots = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 1 && !partOf.isHighOutside(pos.x + dx, pos.y + 1, pos.z + dz)) {
                    spots.add(new GoalBlock(pos.x + dx, pos.y + 1, pos.z + dz));
                }
            }
        }
        return new GoalComposite(spots.toArray(new Goal[0]));
    }

    private GoalBeside beside(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        // the sides of the blocks beside it can also be seen from further down
        boolean hangs = hangsWhereWeSeeIt(bcc, pos, desired);
        int lowest = pos.y - (isUpToTheClick(bcc.bsi, pos, desired) || hangs ? onlyStands(desired) ? 1 : 2 : bcc.bsi.get0(pos.above()).getBlock() instanceof AirBlock ? 0 : 1);
        Set<BetterBlockPos> not = new HashSet<>();
        for (Direction side : Direction.values()) {
            for (int y = lowest; y <= pos.y + 1; y++) {
                BetterBlockPos spot = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (hangs && !isBelowWhatHangs(bcc, spot, pos) || !isRoomForUs(bcc, spot) || isDeep(bcc, spot) || !isOpen(bcc, spot)
                        || shutsOut(bcc, pos, desired) && partOf.isHighOutside(spot.x, spot.y, spot.z)) {
                    not.add(spot);
                }
            }
        }
        if (attempts.containsKey(pos)) {
            attempts.get(pos).lookAround(sidesOutside(bcc, pos, desired));
            not.addAll(attempts.get(pos).from);
        }
        return new GoalBeside(pos, lowest, not);
    }

    /**
     * Whether we can be there without digging up the ground, or what we've already built, only to stand there. What the
     * build has to be rid of anyway doesn't count
     */
    private static boolean isRoomForUs(BuilderCalculationContext bcc, BetterBlockPos feet) {
        return isRoom(bcc, feet) && isRoom(bcc, feet.above());
    }

    // there we'd swim, and we only place something with our feet on the ground
    private static boolean isDeep(BuilderCalculationContext bcc, BetterBlockPos feet) {
        return isOnlyWater(bcc.bsi.get0(feet)) && isOnlyWater(bcc.bsi.get0(feet.below()));
    }

    // kelp, seagrass or a coral in it don't hold us either
    private static boolean isOnlyWater(BlockState state) {
        return state.getBlock() instanceof LiquidBlock || !state.getFluidState().isEmpty() && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    /**
     * Whether that's more than a hole that is closed all around, unless we are in there
     */
    private boolean isOpen(BuilderCalculationContext bcc, BetterBlockPos spot) {
        if (closed.contains(spot)) {
            return false;
        }
        BetterBlockPos feet = ctx.playerFeet();
        Set<BetterBlockPos> seen = new HashSet<>();
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        seen.add(spot);
        next.add(spot);
        while (!next.isEmpty() && seen.size() < MAX_HOLE) {
            BetterBlockPos pos = next.poll();
            if (open.contains(pos) || pos.equals(feet)) {
                next.add(pos);
                break;
            }
            for (Direction side : Direction.values()) {
                BetterBlockPos beside = pos.relative(side);
                if (!seen.contains(beside) && isRoomForUs(bcc, beside)) {
                    seen.add(beside);
                    next.add(beside);
                }
            }
        }
        if (next.isEmpty()) {
            closed.addAll(seen); // we've been to all of it
            return false;
        }
        open.addAll(seen);
        return true;
    }

    private static boolean isRoom(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        if (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || there.getBlock() instanceof LiquidBlock || MovementHelper.canWalkThrough(bcc.bsi, pos.x, pos.y, pos.z, there)) {
            return true;
        }
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        return desired != null && !valid(there, desired, false);
    }

    /**
     * The same as below, but not on what we take away again. We may only have put it there to climb on, and if we got down
     * to click on it, it would be gone, and we'd have to climb up there again
     */
    private boolean canBeClickedOnWhatStays(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        return sidesToClickOn(bcc, pos, desired).stream().map(pos::relative).anyMatch(against -> !isToGo(bcc, against)
                || onlyOnesToClickOn.contains(BetterBlockPos.longHash(against.getX(), against.getY(), against.getZ()))); // that stays until this is placed
    }

    private static boolean isToGo(BuilderCalculationContext bcc, BlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.getX(), pos.getY(), pos.getZ(), there);
        return desired != null && desired.getBlock() instanceof AirBlock && !valid(there, desired, false);
    }

    /**
     * Whether there's a block next to it that we could click on to get it like this
     */
    private boolean canBeClickedOn(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        return !sidesToClickOn(bcc, pos, desired).isEmpty();
    }

    // the second half of a slab goes to the first one, not above or below it
    private static boolean wouldJoin(BlockState there, Direction side, BlockState desired) {
        return there.getBlock() instanceof SlabBlock && there.getBlock() == desired.getBlock()
                && (side == Direction.UP && there.getValue(SlabBlock.TYPE) == SlabType.TOP || side == Direction.DOWN && there.getValue(SlabBlock.TYPE) == SlabType.BOTTOM);
    }

    private Set<Direction> sidesToClickOn(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        Set<Direction> sides = EnumSet.noneOf(Direction.class);
        for (Direction side : Direction.values()) {
            BlockPos against = pos.relative(side);
            if (isRightSide(side, desired) && !MovementHelper.isReplaceable(against.getX(), against.getY(), against.getZ(), bcc.bsi.get0(against), bcc.bsi)
                    && !wouldJoin(bcc.bsi.get0(against), side, desired) && isHighEnough(bcc, against, side, desired) && !isBehindUs(bcc, pos, side, desired)) {
                sides.add(side);
            }
        }
        return sides;
    }

    /**
     * What isn't part of the build, but the only thing there is to click on for a block that has to be turned some way.
     * It has to stay until that is placed: what we'd put there to climb on, we'd dig out and put back for ever
     */
    private LongOpenHashSet findOnlyOnesToClickOn(BuilderCalculationContext bcc, Collection<BetterBlockPos> placeable, Collection<BetterBlockPos> inTheAir) {
        LongOpenHashSet found = new LongOpenHashSet();
        for (BetterBlockPos pos : placeable) {
            BlockState there = bcc.bsi.get0(pos);
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
            if (!(there.getBlock() instanceof AirBlock) || desired == null || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || !staysInTheAir(desired)
                    || !isUpToTheClick(bcc.bsi, pos, desired) && !(part && isTurned(desired) && carries(desired.getBlock())) && !desired.hasProperty(BlockStateProperties.AXIS)) { // an upright log is how the item says, but not from a side
                continue; // a torch would only fall off again with it
            }
            Set<Direction> sides = sidesToClickOn(bcc, pos, desired);
            if (sides.size() == 1) {
                BetterBlockPos against = pos.relative(sides.iterator().next());
                BlockState wanted = bcc.getSchematic(against.x, against.y, against.z, bcc.bsi.get0(against));
                if (wanted == null || wanted.getBlock() instanceof AirBlock) {
                    found.add(BetterBlockPos.longHash(against));
                }
            }
        }
        if (!bcc.hasThrowaway) {
            return found;
        }
        // and on the way up to put something beside one that has nothing, what he stands on already
        BetterBlockPos feet = ctx.playerFeet();
        for (BetterBlockPos pos : inTheAir) {
            if (Math.abs(pos.x - feet.x) > NEAR_ENOUGH_TO_CLIMB || Math.abs(pos.z - feet.z) > NEAR_ENOUGH_TO_CLIMB || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                continue;
            }
            for (Goal goal : goalsToPutSomethingBeside(bcc, pos, Collections.emptySet())) {
                BetterBlockPos step = BetterBlockPos.from(((GoalBlock) goal).getGoalPos()).below();
                do {
                    step = step.below();
                    if (!isToStayFree(bcc, step) || !Baritone.settings().acceptableThrowawayItems.value.contains(bcc.bsi.get0(step).getBlock().asItem())) {
                        break;
                    }
                    found.add(BetterBlockPos.longHash(step));
                } while (step.y > pos.y - MAX_STEPS_UP);
            }
        }
        return found;
    }

    /**
     * Whether we'd have to look the other way to click on what is on that side. Stairs and observers face where we look,
     * most others face us
     */
    private boolean isBehindUs(BuilderCalculationContext bcc, BlockPos pos, Direction side, BlockState desired) {
        Block block = desired.getBlock();
        Direction behind;
        if (block instanceof StairBlock) {
            behind = desired.getValue(StairBlock.FACING).getOpposite();
        } else if (block instanceof ObserverBlock) {
            behind = desired.getValue(BlockStateProperties.FACING).getOpposite();
        } else if (block instanceof PistonBaseBlock || block instanceof DispenserBlock || block instanceof BarrelBlock) {
            behind = desired.getValue(BlockStateProperties.FACING);
        } else if (block instanceof AbstractFurnaceBlock || block instanceof ChestBlock) {
            behind = desired.getValue(HorizontalDirectionalBlock.FACING);
        } else if (block instanceof TrapDoorBlock) {
            return side.getAxis().isHorizontal() && side != desired.getValue(TrapDoorBlock.FACING).getOpposite(); // it hangs on what we click on
        } else {
            return false;
        }
        return side == behind && hasToFace(bcc.bsi, pos, desired);
    }

    private Set<Direction> sidesOutside(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired) {
        Set<Direction> sides = sidesToClickOn(bcc, pos, desired);
        sides.removeIf(side -> bcc.getSchematic(pos.x + side.getStepX(), pos.y + side.getStepY(), pos.z + side.getStepZ(), bcc.bsi.get0(pos.relative(side))) != null);
        return sides;
    }

    /**
     * Upper slabs, stairs and trapdoors only turn out as such from a click on the upper half of a side, and a lower slab
     * has nothing there. The other way round it's the same
     */
    private static boolean isHighEnough(BuilderCalculationContext bcc, BlockPos against, Direction side, BlockState desired) {
        boolean top = desired.hasProperty(StairBlock.HALF) ? desired.getValue(StairBlock.HALF) == Half.TOP : desired.hasProperty(SlabBlock.TYPE) && desired.getValue(SlabBlock.TYPE) == SlabType.TOP;
        if (side.getAxis().isVertical() || !top && !desired.hasProperty(StairBlock.HALF) && !(desired.hasProperty(SlabBlock.TYPE) && desired.getValue(SlabBlock.TYPE) == SlabType.BOTTOM)) {
            return true;
        }
        VoxelShape shape = bcc.bsi.get0(against).getShape(bcc.bsi.access, against); // a fence isn't as wide as that side, but we can click on it
        return !shape.isEmpty() && (top ? shape.max(Direction.Axis.Y) > 0.5D : shape.min(Direction.Axis.Y) < 0.5D);
    }

    /**
     * Whether only the top of the block below it will do. That can be seen from one further down, but no more
     */
    private static boolean onlyStands(BlockState desired) {
        return Arrays.stream(Direction.values()).noneMatch(side -> side != Direction.DOWN && isRightSide(side, desired));
    }

    /**
     * Whether it can turn out like this by clicking on the block on that side of it
     */
    private static boolean isRightSide(Direction side, BlockState desired) {
        if (desired.hasProperty(RotatedPillarBlock.AXIS)) {
            return side.getAxis() == desired.getValue(RotatedPillarBlock.AXIS); // it lies the way we click
        }
        // on top of a block it's always the lower half, and below one always the upper half
        if (desired.hasProperty(StairBlock.HALF)) {
            return side != (desired.getValue(StairBlock.HALF) == Half.TOP ? Direction.DOWN : Direction.UP);
        }
        if (desired.hasProperty(SlabBlock.TYPE)) {
            return side != (desired.getValue(SlabBlock.TYPE) == SlabType.TOP ? Direction.DOWN : Direction.UP);
        }
        if (desired.getBlock() instanceof WallHangingSignBlock) {
            return side.getAxis() == desired.getValue(HorizontalDirectionalBlock.FACING).getClockWise().getAxis(); // it hangs between two of them
        }
        if (desired.getBlock() instanceof CeilingHangingSignBlock) {
            return side == Direction.UP;
        }
        if (desired.getBlock().asItem() instanceof StandingAndWallBlockItem) { // torches, signs, banners and heads
            return side == (desired.hasProperty(HorizontalDirectionalBlock.FACING) ? desired.getValue(HorizontalDirectionalBlock.FACING).getOpposite() : Direction.DOWN);
        }
        if (desired.getBlock() instanceof BaseRailBlock) {
            return side == Direction.DOWN;
        }
        if (desired.getBlock() instanceof LadderBlock) {
            return side == desired.getValue(LadderBlock.FACING).getOpposite();
        }
        if (desired.hasProperty(BlockStateProperties.HANGING)) {
            return side == (desired.getValue(BlockStateProperties.HANGING) ? Direction.UP : Direction.DOWN);
        }
        if (desired.hasProperty(BlockStateProperties.FACING_HOPPER)) {
            Direction into = desired.getValue(BlockStateProperties.FACING_HOPPER);
            return side.getAxis().isVertical() ? into == Direction.DOWN : into == side;
        }
        if (desired.hasProperty(BlockStateProperties.ATTACH_FACE)) {
            switch (desired.getValue(BlockStateProperties.ATTACH_FACE)) {
                case FLOOR:
                    return side == Direction.DOWN;
                case CEILING:
                    return side == Direction.UP;
                default:
                    return side == desired.getValue(HorizontalDirectionalBlock.FACING).getOpposite();
            }
        }
        return true;
    }

    /**
     * With nothing below or above an upright log to click on, we'd put it against the block that we come from, on the way to
     * the place right above it. It lies down then, and we'd dig it out and put it back like that for ever
     */
    private boolean wouldLieDown(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        if (!desired.hasProperty(RotatedPillarBlock.AXIS) || desired.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y
                || !bcc.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ()) || !sidesToClickOn(bcc, pos, desired).isEmpty()) {
            return false;
        }
        // in place of stone, or with buildIgnoreDirection, it may lie as well
        BlockState lying = desired.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        BlockState then = bcc.getSchematic(pos.getX(), pos.getY(), pos.getZ(), lying);
        return then == null || !valid(lying, then, false);
    }

    /**
     * The same with what has to face some way. We may be looking that way right now, but not any more once we're up there
     */
    private boolean turnsInTheAir(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        return !part && bcc.hasThrowaway && bcc.bsi.worldContainsLoadedChunk(pos.getX(), pos.getZ()) && canTurnOutAs(desired) && hasToFace(bcc.bsi, pos, desired) && sidesToClickOn(bcc, pos, desired).isEmpty();
    }

    /**
     * In the middle of a pond or up in the air there is nothing to click on for a block that has to be the right way
     * round, or nowhere to click on it from. To get on top of the place beside it we have to put something there, and that will do for both.
     * Only where the build wants nothing. As long as it's the only one to click on, it isn't taken out again
     */
    private List<Goal> goalsToPutSomethingBeside(BuilderCalculationContext bcc, BetterBlockPos pos, Set<Direction> not) {
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
        List<Goal> goals = new ArrayList<>();
        List<Goal> closedIn = new ArrayList<>(); // it would have to be got out of there again
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos beside = pos.relative(side);
            if (part && !isRoomForUs(bcc, beside.above())) {
                continue; // nobody gets on top of it past what is right, see opensAWayIn
            }
            if (!not.contains(side) && isRightSide(side, desired) && !isBehindUs(bcc, pos, side, desired)
                    && isToStayFree(bcc, beside) && bcc.mayPlaceAt(beside.x, beside.y, beside.z) && MovementHelper.isReplaceable(beside.x, beside.y, beside.z, bcc.bsi.get0(beside), bcc.bsi)
                    && (part || noWayInWith == built || isRoomForUs(bcc, beside.above())) // or a look for a way in comes first
                    && (bcc.bsi.get0(pos).getBlock() instanceof LiquidBlock || wouldDoWith(bcc, pos, desired, beside))) {
                (part || closedGap(bcc, beside) == null ? goals : closedIn).add(new GoalBlock(beside.above()));
            }
        }
        if (goals.isEmpty()) {
            goals.addAll(closedIn);
        }
        if (!not.contains(Direction.DOWN) && wouldLieDown(bcc, pos, desired)) {
            BetterBlockPos below = pos.below();
            if (isToStayFree(bcc, below) && bcc.mayPlaceAt(below.x, below.y, below.z)) {
                goals.add(new GoalBlock(pos)); // with something under our feet
            }
        }
        return goals;
    }

    /**
     * An observer that looks east has to be clicked onto what is east of it. With something on another side we'd go all
     * around it, put more there to stand on, and never get it to look that way
     */
    private boolean wouldDoWith(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired, BetterBlockPos beside) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = pos.y - 2; y <= pos.y + 1; y++) {
                BetterBlockPos stand = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (!stand.equals(beside) && !stand.above().equals(beside) && isRoomForUs(bcc, stand)
                        && wouldDoFrom(pos, desired, stand, at -> at.equals(beside) ? Blocks.STONE.defaultBlockState() : ctx.world().getBlockState(at))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * How to get a block in that was left over because others closed the way to it: where to stand, what to click on, what
     * has to go for that first and gets back afterwards, and what has to be put beside it if there's nothing to click on
     */
    private static final class WayIn {

        private final BetterBlockPos pos;
        private final BetterBlockPos stand;
        private final Vec3 spot;
        private final Direction against;
        private final boolean needsSupport;
        private final Direction supportOn; // null when we get on top of it to put it there
        private final Set<BetterBlockPos> takeOut;
        private final double cost;
        private final boolean countsThem;

        private WayIn(BetterBlockPos pos, BetterBlockPos stand, Vec3 spot, Direction against, boolean needsSupport, Direction supportOn, Set<BetterBlockPos> takeOut, double cost, boolean countsThem) {
            this.pos = pos;
            this.stand = stand;
            this.spot = spot;
            this.against = against;
            this.needsSupport = needsSupport;
            this.supportOn = supportOn;
            this.takeOut = takeOut;
            this.cost = cost;
            this.countsThem = countsThem;
        }
    }

    /**
     * There's nothing left to do but what has to be turned some way that we can't get it to any more. Somebody who plays
     * would take out what is in the way, and put it back. Only what we've placed ourselves, and each only so many times
     *
     * @return Whether there is a way like that
     */
    private boolean opensAWayIn(BuilderCalculationContext bcc) {
        noWayInWith = built;
        looksForAll = looksOn && !looksForHanging ? looksForAll : noWayToAny;
        if (looksForHanging || !looksOn && turnedTicks != lookedAt) { // or we've only just found out that there's none
            lookedFor.clear();
        }
        looksOn = false;
        looksForHanging = false;
        if (!Baritone.settings().allowPlace.value || !bcc.hasThrowaway && noStepsInWith == built) { // with nothing to climb on the others won't be easier to get to
            return false;
        }
        if (part && !bcc.mayBreakKept) {
            mayBreakKept = true; // what's right is off limits for a part until then
            return true;
        }
        lookedAt = turnedTicks;
        BetterBlockPos feet = ctx.playerFeet();
        List<BetterBlockPos> leftOver = incorrectPositions.stream().filter(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && (bcc.bsi.get0(pos).getBlock() instanceof AirBlock || isClosedInStep(bcc, pos))
                && waysIn.getOrDefault(pos, 0) < MAX_WAYS_IN).filter(pos -> {
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
            return desired != null && carries(desired.getBlock()) && (looksForAll || !(bcc.bsi.get0(pos).getBlock() instanceof AirBlock) || isClosedInHole(bcc, pos) || mayDependOnTheSpot(bcc, pos, desired)) && (staysInTheAir(desired) || !isHalf(desired, DoubleBlockHalf.UPPER) && desired.canSurvive(ctx.world(), pos)); // or a door, from the side that he hasn't tried
        }).sorted(Comparator.comparingDouble(pos -> pos.distSqr(feet))).limit(MAX_LEFT_OVER).collect(Collectors.toList());
        long started = System.nanoTime();
        if (opensAWayIn(bcc, leftOver, null, started)) {
            return true;
        }
        if (!part && !looksOn && Baritone.settings().allowBreak.value) {
            Optional<WayIn> way = incorrectPositions.stream().filter(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && waysIn.getOrDefault(pos, 0) < MAX_WAYS_IN)
                    .filter(pos -> isThrowawayInTheWay(bcc.bsi.get0(pos), bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))))
                    .sorted(Comparator.comparingDouble(pos -> pos.distSqr(feet))).limit(MAX_LEFT_OVER).map(pos -> lookForWayToAStep(bcc, pos, started)).filter(Optional::isPresent).map(Optional::get).findFirst();
            if (way.isPresent()) {
                setsOff(way.get());
                return true;
            }
        }
        if (looksForAll && !looksOn) {
            noWayToAllWith = built;
        }
        return false;
    }

    /**
     * What hangs in the air is placed against something that goes away again. With exactly as many blocks as the plan takes,
     * that is one of those, and with the last one in hand it's too late for it. Nor may that one be put down to climb on
     */
    private boolean startsWithWhatHangs(BuilderCalculationContext bcc) {
        boolean goesOn = looksOn && looksForHanging;
        looksOn &= !goesOn;
        if (part || !bcc.hasThrowaway || incorrectPositions.size() > MAX_HANGING || !Baritone.settings().allowBreak.value || ctx.playerController().getGameType().isCreative()) {
            return false;
        }
        Map<Item, Integer> spare = throwaways(Baritone.settings().allowInventory.value ? 36 : 9);
        int has = spare.values().stream().mapToInt(Integer::intValue).sum();
        if (has < 1 || has > MAX_HANGING || !goesOn && hangingLookedAt == built * (MAX_HANGING + 1) + has) { // it may have picked one up since
            return false;
        }
        hangingLookedAt = built * (MAX_HANGING + 1) + has;
        if (!goesOn) {
            lookedFor.clear();
        }
        looksOn = false;
        looksForHanging = true;
        List<BetterBlockPos> all = incorrectPositions.stream().filter(pos -> bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && bcc.bsi.get0(pos).getBlock() instanceof AirBlock
                && waysIn.getOrDefault(pos, 0) < MAX_WAYS_IN && bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)) != null).collect(Collectors.toList());
        all.forEach(pos -> spare.computeIfPresent(bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)).getBlock().asItem(), (item, count) -> count - 1));
        if (spare.values().stream().anyMatch(count -> count > 0)) {
            return false;
        }
        Set<BetterBlockPos> hanging = new HashSet<>(all);
        int apart = 0; // counting those that hang together as one
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        all.stream().filter(pos -> Arrays.stream(Direction.values()).map(pos::relative).anyMatch(beside -> !MovementHelper.isReplaceable(beside.x, beside.y, beside.z, bcc.bsi.get0(beside), bcc.bsi) && !isToGo(bcc, beside))).forEach(next::add);
        hanging.removeAll(next);
        removeWithNeighbours(next, hanging);
        Set<BetterBlockPos> left = new HashSet<>(hanging);
        while (!left.isEmpty()) {
            BetterBlockPos first = left.iterator().next();
            left.remove(first);
            apart++;
            next.add(first);
            removeWithNeighbours(next, left);
        }
        long others = all.stream().filter(pos -> !hanging.contains(pos) && spare.containsKey(bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)).getBlock().asItem())).count();
        if (has == 1 ? all.isEmpty() : hanging.isEmpty() || others > apart + 1) { // each may cost one, until we go to pick that up
            return false;
        }
        if (has == 1 && !hanging.isEmpty()) {
            lacking.clear();
            lacking.addAll(hanging.stream().map(pos -> bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos)).getBlock()).collect(Collectors.toSet()));
            if (dropsThatWeLack().findAny().isPresent()) {
                startsToTakeBack();
                return true;
            }
        }
        BetterBlockPos feet = ctx.playerFeet();
        Set<BetterBlockPos> onFoot = walksTo(bcc, feet, ctx.world(), MAX_ON_FOOT, pos -> false);
        return opensAWayIn(bcc, (has == 1 ? all : hanging).stream().filter(pos -> {
            BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
            return spare.containsKey(desired.getBlock().asItem()) && carries(desired.getBlock()) && staysInTheAir(desired);
        }).sorted(Comparator.comparingDouble(pos -> pos.distSqr(feet))).limit(MAX_LEFT_OVER).collect(Collectors.toList()), onFoot, System.nanoTime());
    }

    /**
     * Whether we've been through the same block twice to get to one of the last few, and it's back in its place
     */
    private boolean goesThroughAgain(BuilderCalculationContext bcc) {
        return !part && noWayInWith != built && incorrectPositions.size() <= MAX_LEFT_OVER && undone.entrySet().stream().anyMatch(there -> there.getValue() - wentThrough.getOrDefault(there.getKey(), 0) >= 2)
                && undone.keySet().stream().noneMatch(incorrectPositions::contains);
    }

    /**
     * Whether only such blocks are left. He'd dig up the ground to get at them from below
     */
    private boolean closedInAStep(BuilderCalculationContext bcc) {
        return !part && noWayInWith != built && !incorrectPositions.isEmpty() && incorrectPositions.size() <= MAX_LEFT_OVER && incorrectPositions.stream().anyMatch(pos -> isClosedInStep(bcc, pos) || isClosedInHole(bcc, pos))
                && incorrectPositions.stream().noneMatch(pos -> bcc.bsi.get0(pos).getBlock() instanceof AirBlock && !isClosedInHole(bcc, pos));
    }

    private static void removeWithNeighbours(Deque<BetterBlockPos> next, Set<BetterBlockPos> from) {
        while (!next.isEmpty()) {
            BetterBlockPos pos = next.poll();
            for (Direction side : Direction.values()) {
                if (from.remove(pos.relative(side))) {
                    next.add(pos.relative(side));
                }
            }
        }
    }

    private static boolean isStepInItsPlace(BlockState there, BlockState desired) {
        return !(desired.getBlock() instanceof AirBlock) && !(there.getBlock() instanceof FallingBlock) && Baritone.settings().acceptableThrowawayItems.value.contains(there.getBlock().asItem()) && !valid(there, desired, false);
    }

    // where another block goes, and with others all around it
    private boolean isClosedInStep(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        return desired != null && isStepInItsPlace(there, desired) && carries(desired.getBlock()) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) && bcc.breakCostMultiplierAt(pos.x, pos.y, pos.z, there) < COST_INF
                && Arrays.stream(Direction.values()).map(pos::relative).noneMatch(side -> MovementHelper.canWalkThrough(bcc.bsi, side.x, side.y, side.z, bcc.bsi.get0(side)));
    }

    // left out, and then there's something all around it. at the tower of a castle he walked back and forth for a minute between both
    // sides of the wall, and went at it from below in the end. what he digs out there stays open
    private boolean isClosedInHole(BuilderCalculationContext bcc, BetterBlockPos pos) {
        // two logs on top of each other were open only to each other, and nobody went for them
        Set<BetterBlockPos> holes = new LinkedHashSet<>();
        holes.add(pos);
        for (List<BetterBlockPos> next = List.of(pos); !next.isEmpty(); ) {
            if (!next.stream().allMatch(hole -> isHole(bcc, hole))) {
                return false;
            }
            next = next.stream().flatMap(hole -> Arrays.stream(Direction.values()).map(hole::relative))
                    .filter(side -> !holes.contains(side) && MovementHelper.canWalkThrough(bcc.bsi, side.x, side.y, side.z, bcc.bsi.get0(side))).distinct().collect(Collectors.toList());
            holes.addAll(next);
            if (holes.size() > MAX_HOLES_TOGETHER) {
                return false;
            }
        }
        return true;
    }

    private boolean isHole(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        return there.getBlock() instanceof AirBlock && desired != null && !(desired.getBlock() instanceof AirBlock) && carries(desired.getBlock()) && bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z);
    }

    private Map<Item, Integer> throwaways(int slots) {
        Map<Item, Integer> has = new HashMap<>();
        ctx.player().getInventory().getNonEquipmentItems().stream().limit(slots).filter(stack -> !stack.isEmpty() && Baritone.settings().acceptableThrowawayItems.value.contains(stack.getItem())).forEach(stack -> has.merge(stack.getItem(), stack.getCount(), Integer::sum));
        return has;
    }

    private boolean opensAWayIn(BuilderCalculationContext bcc, List<BetterBlockPos> leftOver, Set<BetterBlockPos> onFoot, long started) {
        standsInVain.clear();
        lookedOnce = false;
        Map<BetterBlockPos, WayIn> ways = new LinkedHashMap<>();
        for (BetterBlockPos pos : leftOver) {
            if (ways.size() < MAX_TO_CHOOSE) {
                lookForWayIn(bcc, pos, null, onFoot, started).ifPresent(way -> ways.put(pos, way));
            }
        }
        double least = Double.POSITIVE_INFINITY;
        WayIn best = null;
        for (WayIn way : ways.values()) {
            // the one that doesn't close the way to the others
            double all = way.cost + (onFoot != null ? 0 : ways.keySet().stream().filter(other -> other != way.pos).mapToDouble(other -> lookForWayIn(bcc, other, way.pos, onFoot, started).map(next -> next.cost).orElse(NO_WAY_IN)).sum());
            if (all < least) {
                least = all;
                best = way;
            }
        }
        if (looksOn) {
            return false;
        }
        wayIn = best;
        logDebug("Looked for a way in for " + (System.nanoTime() - started) / 1000000 + " ms, " + leftOver.size() + " left over");
        if (wayIn == null) {
            return false;
        }
        logDebug("Goes to " + wayIn.stand + " to place " + wayIn.pos + ", and takes out " + wayIn.takeOut + " for that");
        setsOff(wayIn);
        return true;
    }

    private void setsOff(WayIn way) {
        wayIn = way;
        noWayInWith = -1;
        climbsForTheLast = false;
        LongOpenHashSet out = new LongOpenHashSet();
        wayIn.takeOut.forEach(pos -> {
            out.add(BetterBlockPos.longHash(pos));
            wentThrough.merge(pos, 1, Integer::sum);
        });
        waysIn.merge(wayIn.pos, 1, Integer::sum);
        takenOut = out;
        ticksOnTheWayIn = 0;
        ticksAtTheWayIn = 0;
    }

    private Optional<WayIn> lookForWayToAStep(BuilderCalculationContext bcc, BetterBlockPos pos, long started) {
        List<BetterBlockPos> which = Arrays.asList(pos, null);
        Optional<WayIn> way = lookedFor.get(which);
        if (way == null) {
            if (looksOn || lookedOnce && System.nanoTime() - started > nanosToLook) {
                looksOn = true;
                return Optional.empty();
            }
            way = findWayToAStep(bcc, pos, started);
            if (!looksOn) {
                lookedFor.put(which, way);
            }
        }
        return way;
    }

    /**
     * Something that he has climbed on was still in there when he put the last block into the round roof of a tower. He went up
     * to it and down again for ever. Now he takes a block out of the wall where he sees it from outside, and puts that back
     */
    private Optional<WayIn> findWayToAStep(BuilderCalculationContext bcc, BetterBlockPos pos, long started) {
        Set<BetterBlockPos> room = closedRoom(bcc, pos);
        if (room.isEmpty() && !looksForAll || room.contains(ctx.playerFeet()) || room.contains(ctx.playerFeet().above())) {
            return Optional.empty();
        }
        double reach = ctx.playerController().getBlockReachDistance() - 0.3;
        List<WayIn> ways = new ArrayList<>();
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-4, -5, -4), pos.offset(4, 3, 4))) {
            BetterBlockPos stand = BetterBlockPos.from(at);
            if (stand.below().equals(pos) || room.contains(stand) || room.contains(stand.above()) || noWaysIn.contains(stand) || !bcc.bsi.worldContainsLoadedChunk(stand.x, stand.z)
                    || !Stream.of(stand, stand.above()).allMatch(part -> MovementHelper.canWalkThrough(bcc.bsi, part.x, part.y, part.z, bcc.bsi.get0(part)) && bcc.bsi.get0(part).getFluidState().isEmpty())) {
                continue;
            }
            BlockState floor = bcc.bsi.get0(stand.below());
            boolean hasFloor = MovementHelper.canWalkOn(bcc.bsi, stand.x, stand.y - 1, stand.z, floor);
            Vec3 eyes = new Vec3(stand.x + 0.5, stand.y + ctx.player().getEyeHeight(Pose.STANDING), stand.z + 0.5);
            Vec3 to = Vec3.atCenterOf(pos);
            if (eyes.distanceTo(to) > reach || !hasFloor && !canPutFooting(bcc, stand.below(), floor)) {
                continue;
            }
            Set<BetterBlockPos> between = new HashSet<>();
            BlockGetter world = with(cell -> between.contains(BetterBlockPos.from(cell)) ? Blocks.AIR.defaultBlockState() : bcc.bsi.get0(cell));
            BlockHitResult hit = clip(world, eyes, to);
            while (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos) && between.size() < MAX_TAKEN_OUT && mayTakeOut(bcc, BetterBlockPos.from(hit.getBlockPos()), bcc.bsi.get0(hit.getBlockPos()))) {
                between.add(BetterBlockPos.from(hit.getBlockPos()));
                hit = clip(world, eyes, to);
            }
            if (hit.getBlockPos().equals(pos) && !between.contains(stand.below()) && (!between.isEmpty() || seesThroughAHole(bcc, eyes, to))) {
                ways.add(new WayIn(pos, stand, new Vec3(eyes.x, stand.y, eyes.z), Direction.DOWN, false, null, between, between.size() * 10 + (hasFloor ? 0 : 3) + eyes.distanceTo(to), false));
            }
        }
        Set<BetterBlockPos> otherRooms = new HashSet<>(); // that he doesn't get into either
        return ways.stream().sorted(Comparator.comparingDouble(way -> way.cost)).filter(way -> {
            if (!otherRooms.contains(way.stand)) {
                Set<BetterBlockPos> about = closedRoom(bcc, way.stand);
                if (about.isEmpty() || about.contains(ctx.playerFeet())) {
                    return true;
                }
                otherRooms.addAll(about);
            }
            return false;
        }).limit(MAX_LOOKS).filter(way -> hasEnoughFor(bcc, way.takeOut)).filter(way -> {
            List<BetterBlockPos> which = new ArrayList<>(way.takeOut);
            which.sort(Comparator.comparingLong(BetterBlockPos::longHash));
            which.add(0, pos);
            if (looksOn || lookedFor.containsKey(which)) { // those can't be put back, from wherever he takes them out
                return false;
            }
            if (lookedOnce && System.nanoTime() - started > nanosToLook / 2) { // the game stands still for as long as this takes
                looksOn = true;
                return false;
            }
            lookedOnce = true;
            lookedFor.put(which, Optional.empty());
            Map<BetterBlockPos, BlockState> then = new HashMap<>();
            then.put(pos, Blocks.AIR.defaultBlockState());
            if (bcc.bsi.get0(way.stand.below()).getBlock() instanceof AirBlock) {
                then.put(way.stand.below(), Blocks.STONE.defaultBlockState());
            }
            way.takeOut.forEach(out -> then.put(out, Blocks.AIR.defaultBlockState()));
            return canPutBack(bcc, new ArrayList<>(way.takeOut), then);
        }).findFirst();
    }

    // like the one that he has made for another step in there
    private boolean seesThroughAHole(BuilderCalculationContext bcc, Vec3 eyes, Vec3 to) {
        return IntStream.range(0, 50).mapToObj(i -> BetterBlockPos.from(BlockPos.containing(eyes.lerp(to, i / 50.0)))).distinct().anyMatch(cell -> {
            BlockState there = bcc.bsi.get0(cell);
            return there.getBlock() instanceof AirBlock && staysFull(bcc, cell);
        });
    }

    /**
     * Everywhere that we'd get to from there in the air, or nothing if that isn't closed all around
     */
    private Set<BetterBlockPos> closedRoom(BuilderCalculationContext bcc, BetterBlockPos from) {
        Set<BetterBlockPos> room = new HashSet<>();
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        room.add(from);
        next.add(from);
        while (!next.isEmpty()) {
            BetterBlockPos pos = next.poll();
            if (room.size() > MAX_CLOSED_ROOM || !bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z)) {
                return Collections.emptySet();
            }
            for (Direction side : Direction.values()) {
                BetterBlockPos beside = pos.relative(side);
                if (!room.contains(beside) && MovementHelper.canWalkThrough(bcc.bsi, beside.x, beside.y, beside.z, bcc.bsi.get0(beside))) {
                    room.add(beside);
                    next.add(beside);
                }
            }
        }
        return room;
    }

    private int slotsToPlaceFrom() {
        return Baritone.settings().allowInventory.value || part ? 36 : 9;
    }

    private Optional<WayIn> lookForWayIn(BuilderCalculationContext bcc, BetterBlockPos pos, BetterBlockPos before, Set<BetterBlockPos> onFoot, long started) {
        List<BetterBlockPos> which = Arrays.asList(pos, before);
        Optional<WayIn> way = lookedFor.get(which);
        if (way == null) {
            if (looksOn || lookedOnce && System.nanoTime() - started > nanosToLook) { // the game stands still for as long as this takes
                looksOn = true;
                return Optional.empty();
            }
            lookedOnce = true;
            way = findWayIn(bcc, pos, before == null ? Collections.emptyMap() : Collections.singletonMap(before, bcc.getSchematic(before.x, before.y, before.z, bcc.bsi.get0(before))), onFoot);
            lookedFor.put(which, way);
        }
        return way;
    }

    private void closesWayIn() {
        looksOn = false;
        lookedFor.clear();
        if (wayIn != null) {
            standsInVain.clear();
        }
        wayIn = null;
        takenOut = null;
    }

    /**
     * @return {@code null} once that one is placed, or if it can't be done like that after all
     */
    private PathingCommand goesIn(BuilderCalculationContext bcc, boolean calcFailed, boolean isSafeToCancel) {
        BetterBlockPos pos = wayIn.pos;
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        boolean isStepThere = desired != null && (isStepInItsPlace(there, desired) || isThrowawayInTheWay(there, desired));
        if (desired != null && desired.getBlock() instanceof AirBlock && there.getBlock() instanceof AirBlock) {
            hasShutStepsIn = true; // that was what he had climbed on, see findWayToAStep
            WayIn from = wayIn;
            Optional<BetterBlockPos> next = incorrectPositions.stream().filter(step -> !step.equals(pos) && !step.equals(from.stand.below()) /* he stands on it, and went off it and back for ever */ && isThrowawayInTheWay(bcc.bsi.get0(step), bcc.getSchematic(step.x, step.y, step.z, bcc.bsi.get0(step)))
                    && waysIn.getOrDefault(step, 0) < MAX_WAYS_IN && seenFromHere(step).isPresent()).findFirst();
            if (!ctx.playerFeet().equals(from.stand) || !next.isPresent()) {
                return null;
            }
            setsOff(new WayIn(next.get(), from.stand, from.spot, Direction.DOWN, false, null, Collections.emptySet(), 0, false)); // through the same hole
            return goesIn(bcc, false, isSafeToCancel);
        }
        if (desired == null || !(there.getBlock() instanceof AirBlock) && !isStepThere || calcFailed && ticksOnTheWayIn > 0 || ++ticksOnTheWayIn > (desired.getBlock() instanceof AirBlock ? 6 : 1) * MAX_TICKS_ON_THE_WAY_IN || ticksAtTheWayIn > MAX_TICKS_AT_THE_WAY_IN) {
            if (there.getBlock() instanceof AirBlock || isStepThere) {
                noWaysIn.add(wayIn.stand);
                noStepsInWith = bcc.hasThrowaway ? -1 : built;
            } else if (wayIn.countsThem) {
                lackedBefore = Integer.MAX_VALUE; // one less for good, so what it was placed against may be fetched again
            }
            return null;
        }
        BetterBlockPos feet = ctx.playerFeet();
        boolean canStop = isSafeToCancel && standsStill();
        BetterBlockPos on = pos.relative(wayIn.against);
        boolean isInItsPlace = wayIn.needsSupport && wayIn.takeOut.contains(on); // what we click on, where something else belongs
        List<BetterBlockPos> inTheWay = wayIn.takeOut.stream().filter(out -> !MovementHelper.isReplaceable(out.x, out.y, out.z, bcc.bsi.get0(out), bcc.bsi)
                && !(isInItsPlace && out.equals(on) && isHighEnough(bcc, on, wayIn.against, desired))).collect(Collectors.toList());
        if (inTheWay.stream().anyMatch(out -> bcc.bsi.get0(out).hasBlockEntity() && !isNewFurnace(bcc, out, bcc.bsi.get0(out)))) {
            return null; // somebody has been at it since
        }
        LongOpenHashSet mayGo = new LongOpenHashSet(takenOut);
        if (isStepThere) {
            mayGo.add(BetterBlockPos.longHash(pos));
            if (inTheWay.isEmpty()) {
                inTheWay.add(pos);
            }
        }
        LongOpenHashSet staysFree = new LongOpenHashSet(takenOut);
        staysFree.add(BetterBlockPos.longHash(pos));
        footing.keySet().forEach(step -> mayGo.add(BetterBlockPos.longHash(step)));
        boolean countsThem = wayIn.countsThem;
        if (part) { // that isn't written down there, see isOnlyFooting
            incorrectPositions.stream().filter(step -> isThrowawayInTheWay(bcc.bsi.get0(step), bcc.getSchematic(step.x, step.y, step.z, bcc.bsi.get0(step)))).forEach(step -> mayGo.add(BetterBlockPos.longHash(step)));
        }
        if (wayIn.needsSupport) { // or he'd take it out on the way down from it, and put it there again, for ever
            mayGo.remove(BetterBlockPos.longHash(on));
            staysFree.remove(BetterBlockPos.longHash(on));
        }
        BuilderCalculationContext walk = new BuilderCalculationContext() {
            @Override
            public double costOfPlacingAt(int x, int y, int z, BlockState current) {
                return countsThem || staysFree.contains(BetterBlockPos.longHash(x, y, z)) ? COST_INF : super.costOfPlacingAt(x, y, z, current);
            }

            @Override
            public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
                return mayGo.contains(BetterBlockPos.longHash(x, y, z)) ? super.breakCostMultiplierAt(x, y, z, current) : COST_INF;
            }
        };
        walk.closesFromOutThere = part && tidies && !(desired.getBlock() instanceof AirBlock) && partOf.isOutOfTheWalls(wayIn.stand.x, wayIn.stand.y, wayIn.stand.z);
        if (desired.getBlock() instanceof AirBlock) { // all of it from that one place, he sees the step from there and hardly from any other
            if (!canStop || !feet.equals(wayIn.stand)) {
                return new PathingCommandContext(new GoalBlock(wayIn.stand), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walk);
            }
            inTheWay.add(pos);
            Optional<BetterBlockPos> next = inTheWay.stream().filter(out -> seenFromHere(out).isPresent()).findFirst();
            if (!next.isPresent()) {
                ticksAtTheWayIn++;
                walkTo(wayIn.spot, 0.05);
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            inTheWay = Collections.singletonList(next.get());
        }
        if (!inTheWay.isEmpty()) {
            if (canStop) {
                for (BetterBlockPos out : inTheWay) {
                    Optional<Tuple<Rotation, Boolean>> look = out.equals(feet.below()) || out.equals(baritone.getPathingBehavior().pathStart().below()) ? Optional.empty() : seenFromHere(out);
                    if (look.isPresent() && !standsInVain.contains(new BlockPos(feet))) {
                        baritone.getLookBehavior().updateTarget(look.get().getA(), true);
                        baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, look.get().getB() || ctx.player().isShiftKeyDown());
                        MovementHelper.switchToBestToolFor(ctx, bcc.get(out));
                        if (ctx.isLookingAt(out)) {
                            ticksLookingPast = 0;
                            baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
                        } else if (++ticksLookingPast > MAX_LOOKING_PAST) {
                            ticksLookingPast = 0;
                            standsInVain.add(new BlockPos(feet));
                        }
                        return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
                    }
                }
            }
            List<Goal> stands = inTheWay.stream().map(out -> new GoalInReach(out, new HashSet<>(standsInVain), 1)).collect(Collectors.toList());
            if (canStop && stands.stream().anyMatch(goal -> goal.isInGoal(feet.x, feet.y, feet.z))) {
                standsInVain.add(new BlockPos(feet)); // it can't be seen from there
            }
            return new PathingCommandContext(new GoalComposite(stands.toArray(new Goal[0])), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walk);
        }
        boolean lacksSupport = wayIn.needsSupport && MovementHelper.isReplaceable(on.x, on.y, on.z, bcc.bsi.get0(on), bcc.bsi);
        if (wayIn.supportOn != null && !lacksSupport && !isInItsPlace) {
            onFooting(on);
        }
        if (lacksSupport && wayIn.supportOn == null) {
            return new PathingCommandContext(new GoalBlock(on.above()), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walk); // with something under our feet
        }
        if (canStop && feet.equals(wayIn.stand)) {
            ticksAtTheWayIn++;
            if (lacksSupport) {
                Optional<Placement> support = supportOn(on, wayIn.supportOn, bcc.bsi);
                if (support.isPresent() && support.get().hotbarSelection >= 9) {
                    baritone.getInventoryBehavior().attemptToPutOnHotbar(support.get().hotbarSelection, slot -> false);
                } else if (!support.isPresent()) {
                    walkTo(wayIn.spot, 0.05);
                } else if (ticks <= 0) {
                    place(support.get(), Block.byItem(ctx.player().getInventory().getItem(support.get().hotbarSelection).getItem()).defaultBlockState());
                }
                return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
            }
            Optional<Placement> placement = placementPlausible(pos, desired) ? placementOn(pos, desired, wayIn.against, bcc.bsi) : Optional.empty();
            if (placement.isPresent()) {
                if (placement.get().hotbarSelection >= 9) {
                    baritone.getInventoryBehavior().attemptToPutOnHotbar(placement.get().hotbarSelection, slot -> false);
                } else if (ticks <= 0) {
                    place(placement.get(), desired);
                }
            } else {
                walkTo(wayIn.spot, 0.05);
            }
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
        return new PathingCommandContext(new GoalStand(wayIn.stand, pos.y), PathingCommandType.FORCE_REVALIDATE_GOAL_AND_PATH, walk);
    }

    private Optional<Placement> placementOn(BetterBlockPos pos, BlockState desired, Direction against, BlockStateInterface bsi) {
        BetterBlockPos on = pos.relative(against);
        Vec3 eyes = ctx.player().position().add(0, ctx.player().getEyeHeight(Pose.CROUCHING), 0);
        for (Vec3 click : clicksOn(on, bsi.get0(on).getShape(ctx.world(), on), against)) {
            BlockHitResult hit = clip(ctx.world(), eyes, click);
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(on) || hit.getDirection() != against.getOpposite() || click.distanceTo(eyes) > ctx.playerController().getBlockReachDistance()) {
                continue;
            }
            Rotation rot = RotationUtils.calcRotationFromVec3d(eyes, click, ctx.playerRotations());
            OptionalInt slot = hasAnyItemThatWouldPlace(desired, hit, rot, slotsToPlaceFrom(), true);
            if (slot.isPresent()) {
                return Optional.of(new Placement(slot.getAsInt(), on, against.getOpposite(), rot));
            }
        }
        return Optional.empty();
    }

    private Optional<Placement> supportOn(BetterBlockPos pos, Direction against, BlockStateInterface bsi) {
        OptionalInt slot = IntStream.range(0, slotsToPlaceFrom()).filter(i -> Baritone.settings().acceptableThrowawayItems.value.contains(ctx.player().getInventory().getItem(i).getItem())).findFirst();
        BetterBlockPos on = pos.relative(against);
        Vec3 eyes = ctx.player().position().add(0, ctx.player().getEyeHeight(Pose.CROUCHING), 0);
        return !slot.isPresent() ? Optional.empty() : clickInSight(ctx.world(), eyes, on, bsi.get0(on), against, ctx.playerController().getBlockReachDistance())
                .map(click -> new Placement(slot.getAsInt(), on, against.getOpposite(), RotationUtils.calcRotationFromVec3d(eyes, click, ctx.playerRotations())));
    }

    private Optional<Vec3> clickInSight(BlockGetter world, Vec3 eyes, BetterBlockPos on, BlockState there, Direction against, double reach) {
        return clicksOn(on, there.getShape(ctx.world(), on), against).stream().filter(click -> {
            BlockHitResult hit = clip(world, eyes, click);
            return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(on) && hit.getDirection() == against.getOpposite() && click.distanceTo(eyes) <= reach;
        }).findFirst();
    }

    private BlockHitResult clip(BlockGetter world, Vec3 eyes, Vec3 click) {
        return world.clip(new ClipContext(eyes, click.add(click.subtract(eyes).scale(0.02)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, ctx.player()));
    }

    private static List<Vec3> clicksOn(BlockPos on, VoxelShape shape, Direction against) {
        if (shape.isEmpty()) {
            return Collections.emptyList();
        }
        AABB aabb = shape.bounds();
        double x = against.getStepX() == 0 ? 0.25 : 0;
        double z = against.getStepZ() == 0 ? 0.25 : 0;
        // more of them than whereToClick has, from right beside it a little to one side makes the difference
        return Arrays.stream(aabbSideMultipliers(against)).flatMap(at -> against.getAxis().isVertical() ? Stream.of(at) : Stream.of(at, at.add(x, 0, z), at.subtract(x, 0, z)))
                .map(side -> new Vec3(on.getX() + aabb.minX * side.x + aabb.maxX * (1 - side.x), on.getY() + aabb.minY * side.y + aabb.maxY * (1 - side.y), on.getZ() + aabb.minZ * side.z + aabb.maxZ * (1 - side.z)))
                .collect(Collectors.toList());
    }

    /**
     * The cheapest way in from which everything that has to go for it can be put back again. With every block counted,
     * nothing is taken out, and it has to be one of the places that we get to without putting anything down
     */
    private Optional<WayIn> findWayIn(BuilderCalculationContext bcc, BetterBlockPos pos, Map<BetterBlockPos, BlockState> before, Set<BetterBlockPos> onFoot) {
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
        Function<BlockPos, BlockState> now = at -> before.getOrDefault(BetterBlockPos.from(at), bcc.bsi.get0(at));
        return waysIn(bcc, pos, desired, now, onFoot == null, false, onFoot).stream().sorted(Comparator.comparingDouble(way -> way.cost)).limit(MAX_LOOKS)
                .filter(way -> hasEnoughFor(bcc, way.takeOut)).filter(way -> {
                    Map<BetterBlockPos, BlockState> then = new HashMap<>(before);
                    then.put(pos, desired);
                    if (way.needsSupport) {
                        then.put(pos.relative(way.against), Blocks.STONE.defaultBlockState());
                    }
                    if (then.getOrDefault(way.stand.below(), bcc.bsi.get0(way.stand.below())).getBlock() instanceof AirBlock) {
                        then.put(way.stand.below(), Blocks.STONE.defaultBlockState()); // what we'll have put under our feet
                    }
                    way.takeOut.forEach(out -> then.put(out, Blocks.AIR.defaultBlockState()));
                    return canPutBack(bcc, new ArrayList<>(way.takeOut), then);
                }).findFirst();
    }

    private boolean canPutBack(BuilderCalculationContext bcc, List<BetterBlockPos> out, Map<BetterBlockPos, BlockState> then) {
        if (out.isEmpty()) {
            return true;
        }
        for (BetterBlockPos pos : out) {
            if (waysIn(bcc, pos, bcc.bsi.get0(pos), at -> then.getOrDefault(BetterBlockPos.from(at), ctx.world().getBlockState(at)), false, true, null).isEmpty()) {
                continue;
            }
            then.put(pos, bcc.bsi.get0(pos));
            if (canPutBack(bcc, out.stream().filter(other -> other != pos).collect(Collectors.toList()), then)) {
                return true;
            }
            then.put(pos, Blocks.AIR.defaultBlockState());
        }
        return false;
    }

    // what we get back when we break it may lie where we don't come by
    private boolean hasEnoughFor(BuilderCalculationContext bcc, Set<BetterBlockPos> out) {
        return ctx.playerController().getGameType().isCreative() || out.stream().map(pos -> bcc.bsi.get0(pos).getBlock().asItem()).distinct().allMatch(item -> {
            int has = ctx.player().getInventory().getNonEquipmentItems().stream().limit(slotsToPlaceFrom()).filter(stack -> stack.getItem() == item).mapToInt(ItemStack::getCount).sum();
            return has >= Stream.concat(out.stream().map(pos -> bcc.bsi.get0(pos)), incorrectPositions.stream().map(pos -> bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos))))
                    .filter(state -> state != null && state.getBlock().asItem() == item).count();
        });
    }

    private boolean mayTakeOut(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState there) {
        if (!part && !ours.contains(BetterBlockPos.longHash(pos)) || wentThrough.getOrDefault(pos, 0) >= MAX_THROUGH || there.hasBlockEntity() && !isNewFurnace(bcc, pos, there) || there.getBlock() instanceof FallingBlock
                || bcc.bsi.get0(pos.above()).getBlock() instanceof FallingBlock || !there.getFluidState().isEmpty() || MovementHelper.getMiningDurationTicks(bcc, pos.x, pos.y, pos.z, there, false) >= COST_INF) {
            return false;
        }
        BlockState desired = bcc.getSchematic(pos.x, pos.y, pos.z, there);
        if (desired == null || !valid(there, desired, false)) {
            return false; // nobody would put it back
        }
        for (Direction side : Direction.values()) {
            BetterBlockPos beside = pos.relative(side);
            BlockState next = bcc.bsi.get0(beside);
            if (!next.getFluidState().isEmpty() || !(next.getBlock() instanceof AirBlock) && (next.getPistonPushReaction() == PushReaction.DESTROY || next.getCollisionShape(ctx.world(), beside).isEmpty())) {
                return false; // it would run in, or fall off
            }
        }
        return true;
    }

    private void noteFurnace(BetterBlockPos pos, BlockState there) {
        if (!(there.getBlock() instanceof AbstractFurnaceBlock)) {
            newFurnaces.remove(pos.asLong());
            furnacesToCome.add(pos.asLong());
        } else if (furnacesToCome.remove(pos.asLong())) {
            newFurnaces.add(pos.asLong());
        }
    }

    // a chest is another matter, those are there to put something in
    private boolean isNewFurnace(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState there) {
        return there.getBlock() instanceof AbstractFurnaceBlock && !there.getValue(AbstractFurnaceBlock.LIT) && newFurnaces.contains(pos.asLong())
                && Arrays.stream(Direction.values()).map(side -> bcc.bsi.get0(pos.relative(side)).getBlock()).noneMatch(beside -> beside instanceof HopperBlock || beside instanceof DropperBlock || beside instanceof CrafterBlock);
    }

    /**
     * Where that could be placed from in a world like this one, for everything that has to go for it the cheapest way.
     */
    private Collection<WayIn> waysIn(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState desired, Function<BlockPos, BlockState> now, boolean mayTakeOut, boolean anyWillDo, Set<BetterBlockPos> onFoot) {
        Map<Set<BetterBlockPos>, WayIn> ways = new HashMap<>();
        double reach = ctx.playerController().getBlockReachDistance() - 0.2;
        double eyeHeight = ctx.player().getEyeHeight(Pose.CROUCHING);
        int slots = slotsToPlaceFrom();
        boolean mayPutBeside = onFoot == null || throwaways(slots).values().stream().mapToInt(Integer::intValue).sum() > 1;
        List<BetterBlockPos> stands = BlockPos.betweenClosedStream(pos.offset(-3, -2, -3), pos.offset(3, 3, 3)).map(BetterBlockPos::from).sorted(Comparator.comparingDouble(stand -> stand.distSqr(pos))).collect(Collectors.toList());
        for (BetterBlockPos stand : stands) {
            BetterBlockPos floor = stand.below();
            if (stand.equals(pos) || stand.above().equals(pos) || floor.equals(pos) || noWaysIn.contains(stand) || onFoot != null && !onFoot.contains(stand) || !bcc.bsi.worldContainsLoadedChunk(stand.x, stand.z)) {
                continue;
            }
            BlockState below = now.apply(floor);
            boolean hasFloor = MovementHelper.canWalkOn(bcc.bsi, floor.x, floor.y, floor.z, below);
            if (!hasFloor && !canPutFooting(bcc, floor, below)) {
                continue;
            }
            Set<BetterBlockPos> body = new HashSet<>();
            if (!Stream.of(stand, stand.above()).allMatch(part -> {
                BlockState there = now.apply(part);
                return MovementHelper.canWalkThrough(bcc.bsi, part.x, part.y, part.z, there) && there.getFluidState().isEmpty() || mayTakeOut && mayTakeOut(bcc, part, there) && body.add(part);
            })) {
                continue;
            }
            Map<Set<BetterBlockPos>, Double> stepOut = new HashMap<>(); // what getting out of there costs, with those taken out
            for (Direction against : Direction.values()) {
                BetterBlockPos on = pos.relative(against);
                BlockState there = body.contains(on) ? Blocks.AIR.defaultBlockState() : now.apply(on);
                // a carpet is too low to click on, so something else has to be there for a moment
                boolean isTooLow = mayTakeOut && bcc.hasThrowaway && !on.equals(floor) && !MovementHelper.isReplaceable(on.x, on.y, on.z, there, bcc.bsi) && !isHighEnough(bcc, on, against, desired) && mayTakeOut(bcc, on, there);
                boolean needsSupport = isTooLow || MovementHelper.isReplaceable(on.x, on.y, on.z, there, bcc.bsi);
                if (isPartOf(there, desired) || wouldJoin(there, against, desired) || needsSupport && (!mayPutBeside || body.contains(on) || on.equals(stand) || on.equals(stand.above()) || !isTooLow && !canPutFooting(bcc, on, there))) {
                    continue;
                }
                Set<BetterBlockPos> gone = isTooLow ? Stream.concat(body.stream(), Stream.of(on)).collect(Collectors.toSet()) : body;
                boolean fromOnTop = needsSupport && Arrays.stream(Direction.values()).map(on::relative).noneMatch(beside -> !beside.equals(pos)
                        && (!hasFloor && beside.equals(floor) || MovementHelper.canPlaceAgainst(bcc.bsi, beside.x, beside.y, beside.z, now.apply(beside))));
                double cost = (hasFloor ? 0 : 3) + (needsSupport ? 4 : 0) + (fromOnTop ? 1 : 0) + Math.sqrt(stand.distSqr(pos)) / 4; // from on top of it, or others would look cheaper until the very end
                WayIn withoutTakingOut = ways.get(Collections.<BetterBlockPos>emptySet());
                if (withoutTakingOut != null && withoutTakingOut.cost <= cost + gone.size() * 10 // it won't be that one
                        || needsSupport && onFoot != null && Arrays.stream(Direction.values()).map(on::relative).noneMatch(beside -> !beside.equals(pos) && MovementHelper.canPlaceAgainst(bcc.bsi, beside.x, beside.y, beside.z, now.apply(beside)))) {
                    continue;
                }
                BlockState wouldBe = needsSupport ? Blocks.STONE.defaultBlockState() : there;
                List<Vec3> clicks = clicksOn(on, wouldBe.getShape(ctx.world(), on), against);
                // the same goes for one with nothing in the way that he can't walk away from. from the middle he sees whether there's something
                int spots = withoutTakingOut != null && withoutTakingOut.cost <= cost + gone.size() * 10 + LEAVES_A_STEP
                        && withoutTakingOut.cost <= cost + gone.size() * 10 + stepOut.computeIfAbsent(gone, without -> stepOutOf(bcc, stand, pos, desired, without, now)) ? 1 : 9;
                for (int spot = 0; spot < spots; spot++) {
                    Vec3 feet = new Vec3(stand.x + 0.5 + (spot / 3 + 1) % 3 * ASIDE - ASIDE, stand.y, stand.z + 0.5 + (spot % 3 + 1) % 3 * ASIDE - ASIDE); // the middle first
                    Vec3 eyes = feet.add(0, eyeHeight, 0);
                    for (Vec3 click : clicks) {
                        Vec3 way = click.subtract(eyes);
                        if (way.x * against.getStepX() + way.y * against.getStepY() + way.z * against.getStepZ() <= 0 || way.length() > reach) {
                            continue;
                        }
                        Set<BetterBlockPos> out = new HashSet<>(gone);
                        BlockGetter world = with(cell -> cell.equals(on) ? wouldBe : cell.equals(pos) || out.contains(BetterBlockPos.from(cell)) ? Blocks.AIR.defaultBlockState() : !hasFloor && cell.equals(floor) ? Blocks.STONE.defaultBlockState() : now.apply(cell));
                        BlockHitResult hit = clip(world, eyes, click);
                        while (mayTakeOut && hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(on) && out.size() < MAX_TAKEN_OUT
                                && !hit.getBlockPos().equals(floor) && mayTakeOut(bcc, BetterBlockPos.from(hit.getBlockPos()), now.apply(hit.getBlockPos()))) {
                            out.add(BetterBlockPos.from(hit.getBlockPos()));
                            hit = clip(world, eyes, click);
                        }
                        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(on) || hit.getDirection() != against.getOpposite() || out.size() > MAX_TAKEN_OUT) {
                            continue;
                        }
                        double all = cost + out.size() * 10 + (spot == 0 ? 0 : 0.1);
                        if (ways.containsKey(out) && (ways.get(out).cost <= all || ways.get(out).cost <= all + stepOut.computeIfAbsent(out, without -> stepOutOf(bcc, stand, pos, desired, without, now)))
                                || !hasAnyItemThatWouldPlace(desired, new BlockHitResult(click, against.getOpposite(), on, false), RotationUtils.calcRotationFromVec3d(eyes, click, ctx.playerRotations()), slots, true, true, null).isPresent() || !Stream.of(new Vec3(ROUGHLY, 0, 0), new Vec3(-ROUGHLY, 0, 0), new Vec3(0, 0, ROUGHLY), new Vec3(0, 0, -ROUGHLY)).allMatch(off -> {
                            BlockHitResult about = clip(world, eyes.add(off), click);
                            return about.getType() == HitResult.Type.BLOCK && about.getBlockPos().equals(on) && about.getDirection() == against.getOpposite()
                                    && hasAnyItemThatWouldPlace(desired, about, RotationUtils.calcRotationFromVec3d(eyes.add(off), click, ctx.playerRotations()), slots, true, true, null).isPresent();
                        }) || !canGetTo(bcc, stand, world)) {
                            continue;
                        }
                        BlockGetter after = with(cell -> cell.equals(pos) ? desired : cell.equals(on) && needsSupport ? Blocks.AIR.defaultBlockState() : world.getBlockState(cell));
                        Direction supportOn = null;
                        if (needsSupport) {
                            // past the one that it's for, or it couldn't be taken out again from here
                            supportOn = Arrays.stream(Direction.values()).filter(side -> {
                                BetterBlockPos beside = on.relative(side);
                                return !beside.equals(pos) && MovementHelper.canPlaceAgainst(bcc.bsi, beside.x, beside.y, beside.z, world.getBlockState(beside))
                                        && clickInSight(after, eyes, beside, world.getBlockState(beside), side, reach).isPresent();
                            }).findFirst().orElse(null);
                            if (supportOn == null && !isRoomForUs(bcc, on.above())) {
                                continue;
                            }
                        }
                        all += (needsSupport && supportOn == null && !fromOnTop ? 1 : 0) + stepOut.computeIfAbsent(out, without -> stepOutOf(bcc, stand, pos, desired, without, now));
                        if (!ways.containsKey(out) || ways.get(out).cost > all) {
                            ways.put(out, new WayIn(pos, stand, feet, against, needsSupport, supportOn, out, all, onFoot != null));
                        }
                        if (anyWillDo) {
                            return ways.values();
                        }
                    }
                }
            }
        }
        return ways.values();
    }

    private boolean canPutFooting(BuilderCalculationContext bcc, BetterBlockPos pos, BlockState there) {
        return bcc.hasThrowaway && isToStayFree(bcc, pos) && there.getFluidState().isEmpty() && MovementHelper.isReplaceable(pos.x, pos.y, pos.z, there, bcc.bsi) && !bcc.isPossiblyProtected(pos.x, pos.y, pos.z);
    }

    /**
     * Whether that isn't closed all around, unless we're in there
     */
    private boolean canGetTo(BuilderCalculationContext bcc, BetterBlockPos stand, BlockGetter world) {
        BetterBlockPos feet = ctx.playerFeet();
        Set<BetterBlockPos> seen = new HashSet<>();
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        seen.add(stand);
        next.add(stand);
        while (!next.isEmpty() && seen.size() < MAX_HOLE) {
            BetterBlockPos pos = next.poll();
            if (pos.equals(feet) || bcc.isBeyondTheEdge(pos.x, pos.y, pos.z)) {
                return true;
            }
            for (Direction side : Direction.values()) {
                BetterBlockPos beside = pos.relative(side);
                if (!seen.contains(beside) && MovementHelper.canWalkThrough(bcc.bsi, beside.x, beside.y, beside.z, world.getBlockState(beside))
                        && MovementHelper.canWalkThrough(bcc.bsi, beside.x, beside.y + 1, beside.z, world.getBlockState(beside.above()))) {
                    seen.add(beside);
                    next.add(beside);
                }
            }
        }
        return !next.isEmpty();
    }

    private double stepOutOf(BuilderCalculationContext bcc, BetterBlockPos stand, BetterBlockPos pos, BlockState desired, Set<BetterBlockPos> out, Function<BlockPos, BlockState> now) {
        return canWalkOut(bcc, stand, with(cell -> cell.equals(pos) ? desired : out.contains(BetterBlockPos.from(cell)) ? Blocks.AIR.defaultBlockState()
                : cell.equals(stand.below()) && !MovementHelper.canWalkOn(bcc.bsi, stand.x, stand.y - 1, stand.z, now.apply(cell)) ? Blocks.STONE.defaultBlockState() : now.apply(cell))) ? 0 : LEAVES_A_STEP;
    }

    /**
     * Or he'd have to climb out over a step, and what goes back on top closes that in
     */
    private boolean canWalkOut(BuilderCalculationContext bcc, BetterBlockPos stand, BlockGetter world) {
        Predicate<BetterBlockPos> isOut = pos -> bcc.isBeyondTheEdge(pos.x, pos.y, pos.z);
        if (isOut.test(stand)) {
            return true;
        }
        Set<BetterBlockPos> onFoot = walksTo(bcc, stand, world, MAX_HOLE, isOut);
        return onFoot.size() >= MAX_HOLE || onFoot.stream().anyMatch(isOut);
    }

    private Set<BetterBlockPos> walksTo(BuilderCalculationContext bcc, BetterBlockPos from, BlockGetter world, int most, Predicate<BetterBlockPos> isThere) {
        Predicate<BetterBlockPos> isFree = pos -> Stream.of(pos, pos.above()).allMatch(part -> MovementHelper.canWalkThrough(bcc.bsi, part.x, part.y, part.z, world.getBlockState(part)));
        Set<BetterBlockPos> seen = new HashSet<>();
        Deque<BetterBlockPos> next = new ArrayDeque<>();
        seen.add(from);
        next.add(from);
        while (!next.isEmpty() && seen.size() < most) {
            BetterBlockPos pos = next.poll();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!bcc.bsi.worldContainsLoadedChunk(pos.x + side.getStepX(), pos.z + side.getStepZ())) {
                    continue;
                }
                for (int y = isFree.test(pos.above()) ? 1 : 0; y >= -MAX_DROP; y--) {
                    BetterBlockPos to = new BetterBlockPos(pos.x + side.getStepX(), pos.y + y, pos.z + side.getStepZ());
                    if (isFree.test(to)) {
                        if (MovementHelper.canWalkOn(bcc.bsi, to.x, to.y - 1, to.z, world.getBlockState(to.below()))) {
                            if (seen.add(to)) {
                                next.add(to);
                                if (isThere.test(to)) {
                                    return seen;
                                }
                            }
                            break;
                        }
                    } else if (y <= 0) {
                        break;
                    }
                }
            }
        }
        return seen;
    }

    private boolean isToStayFree(BuilderCalculationContext bcc, BetterBlockPos pos) {
        BlockState wanted = bcc.getSchematic(pos.x, pos.y, pos.z, bcc.bsi.get0(pos));
        return wanted == null ? partOf == null || !partOf.isBuiltAt(pos.x, pos.y, pos.z) : wanted.getBlock() instanceof AirBlock;
    }

    private Goal placementGoal(BlockPos pos, BuilderCalculationContext bcc) {
        BlockState there = bcc.bsi.get0(pos);
        BlockState desired = bcc.getSchematic(pos.getX(), pos.getY(), pos.getZ(), there);
        if (desired != null && isPartOf(there, desired)) {
            boolean fromAbove = MovementHelper.isReplaceable(pos.getX(), pos.getY() + 1, pos.getZ(), bcc.bsi.get0(pos.above()), bcc.bsi);
            Set<BetterBlockPos> not = new HashSet<>();
            Set<BetterBlockPos> room = new HashSet<>();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                for (int y = pos.getY(); y <= pos.getY() + (fromAbove ? 1 : 0); y++) {
                    BetterBlockPos spot = new BetterBlockPos(pos.getX() + side.getStepX(), y, pos.getZ() + side.getStepZ());
                    (isRoomForUs(bcc, spot) ? room : not).add(spot);
                }
            }
            // dig for it only when there's nowhere else
            return new GoalStack(pos, fromAbove, room.isEmpty() ? Collections.emptySet() : not);
        }
        if (!(ctx.world().getBlockState(pos).getBlock() instanceof AirBlock) && !staysWet.contains(BetterBlockPos.from(pos))) {  // TODO can this even happen?
            return new GoalPlace(pos);
        }
        boolean allowSameLevel = !(ctx.world().getBlockState(pos.above()).getBlock() instanceof AirBlock);
        BlockState current = ctx.world().getBlockState(pos);
        for (Direction facing : Movement.HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP) {
            //noinspection ConstantConditions
            if (isRightSide(facing, desired) && !isBehindUs(bcc, pos, facing, desired) && MovementHelper.canPlaceAgainst(ctx, pos.relative(facing)) && isFreeButForUs(pos, bcc.getSchematic(pos.getX(), pos.getY(), pos.getZ(), current))) {
                Set<BetterBlockPos> not = new HashSet<>(whereWeWouldSwim(bcc, new BetterBlockPos(pos)));
                Attempts tried = attempts.get(new BetterBlockPos(pos));
                if (tried != null) {
                    not.addAll(tried.from);
                }
                // a hole in a floor under a low roof. there is nowhere beside it, and no room to stand on top of it once it's filled
                boolean onlyFromAbove = MovementHelper.canWalkThrough(bcc.bsi, pos.getX(), pos.getY() + 1, pos.getZ())
                        && Direction.Plane.HORIZONTAL.stream().noneMatch(side -> isRoomForUs(bcc, BetterBlockPos.from(pos.relative(side))));
                GoalAdjacent beside = new GoalAdjacent(pos, pos.relative(facing), allowSameLevel, onlyFromAbove, not);
                return !allowSameLevel && isInCeiling(bcc, pos, desired) ? new GoalBesideOrBelow(beside, new GoalBelow(pos, not)) : beside;
            }
        }
        return new GoalPlace(pos);
    }

    /**
     * One of several closed the last hole in a keep's roof from on top of it, opened it again for its steps in the attic, and so
     * on. From in there it comes back down on them, where the plan has a way out
     */
    private boolean isInCeiling(BuilderCalculationContext bcc, BlockPos pos, BlockState desired) {
        return part && partOf != null && carries(desired.getBlock())
                && (!partOf.isShutIn(pos.getX(), pos.getY() - 2, pos.getZ()) || tidies && !partOf.isOutside(pos.getX(), pos.getY(), pos.getZ())) /* between two such rooms it is one or the other */ && !partOf.isOutOfTheWalls(pos.getX(), pos.getY() - 1, pos.getZ()) && !partOf.isOutOfTheWalls(pos.getX(), pos.getY() - 2, pos.getZ())
                && IntStream.rangeClosed(1, 2).allMatch(down -> {
                    BlockState below = bcc.bsi.get0(pos.getX(), pos.getY() - down, pos.getZ());
                    BlockState planned = bcc.getSchematic(pos.getX(), pos.getY() - down, pos.getZ(), below);
                    return (planned == null || planned.getBlock() instanceof AirBlock)
                            && (tidies && isThrowawayInTheWay(below, planned) /* once its steps reached up to it, it went on up into the hole, took the last one away, and put it there again */ || MovementHelper.canWalkThrough(bcc.bsi, pos.getX(), pos.getY() - down, pos.getZ(), below));
                });
    }

    /**
     * Beside it, where a floor ends over water for example. We'd go up and down there and never place anything
     */
    private static Set<BetterBlockPos> whereWeWouldSwim(BuilderCalculationContext bcc, BetterBlockPos pos) {
        Set<BetterBlockPos> deep = new HashSet<>();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = pos.y - 1; y <= pos.y; y++) {
                BetterBlockPos spot = new BetterBlockPos(pos.x + side.getStepX(), y, pos.z + side.getStepZ());
                if (isDeep(bcc, spot)) {
                    deep.add(spot);
                }
            }
        }
        return deep;
    }

    private Goal breakGoal(BlockPos pos, BuilderCalculationContext bcc) {
        List<Goal> above = standsAbove(bcc, BetterBlockPos.from(pos));
        if (!above.isEmpty()) {
            if (rooms == null && !isStep(BetterBlockPos.from(pos), bcc.bsi.get0(pos), bcc.getSchematic(pos.getX(), pos.getY(), pos.getZ(), bcc.bsi.get0(pos)))) {
                if (mayBreakKept || !holdsTheWayOut(bcc, BetterBlockPos.from(pos))) {
                    above.add(new GoalBreak(pos)); // there may be a way to it from below
                }
            }
            return new GoalComposite(above.toArray(new Goal[0]));
        }
        boolean isBottomOfPit = isBottomOfPit(bcc, BetterBlockPos.from(pos));
        if (isBottomOfPit || opensFromAbove(bcc, BetterBlockPos.from(pos))) {
            Stream<Goal> beside = Direction.Plane.HORIZONTAL.stream().map(side -> new GoalBlock(pos.relative(side).above(isBottomOfPit ? 2 : 1)));
            return new GoalComposite((mayBreakKept ? Stream.concat(beside, Stream.of(new GoalBreak(pos))) : beside).toArray(Goal[]::new));
        }
        if (Baritone.settings().goalBreakFromAbove.value && bcc.bsi.get0(pos.above()).getBlock() instanceof AirBlock && bcc.bsi.get0(pos.above(2)).getBlock() instanceof AirBlock) { // TODO maybe possible without the up(2) check?
            return new JankyGoalComposite(new GoalBreak(pos), new GoalGetToBlock(pos.above()) {
                @Override
                public boolean isInGoal(int x, int y, int z) {
                    if (y > this.y || (x == this.x && y == this.y && z == this.z)) {
                        return false;
                    }
                    return super.isInGoal(x, y, z);
                }
            });
        }
        Stream<Goal> fromFurtherAway = goalsThroughAGap(bcc, BetterBlockPos.from(pos));
        return fromFurtherAway == null ? new GoalBreak(pos) : new GoalComposite(Stream.concat(Stream.of(new GoalBreak(pos)), fromFurtherAway).toArray(Goal[]::new));
    }

    /**
     * A step that was left under what he built on it has no room beside it any more. A block or two further away he sees it
     * through the gap, and doesn't have to dig his way there
     */
    private Stream<Goal> goalsThroughAGap(BuilderCalculationContext bcc, BetterBlockPos pos) {
        if (!bcc.bsi.worldContainsLoadedChunk(pos.x, pos.z) || hasRoomBeside(bcc, pos)) {
            return null;
        }
        List<Goal> goals = new ArrayList<>();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BetterBlockPos at = pos.relative(side);
            for (int away = 2; away <= 3 && isRoom(bcc, at); away++) {
                at = at.relative(side);
                if (!standsInVain.contains(new BlockPos(at)) && isRoomForUs(bcc, at) && MovementHelper.canWalkOn(bcc.bsi, at.x, at.y - 1, at.z)) {
                    goals.add(new GoalBlock(at));
                    standsBeforeGaps.add(new BlockPos(at));
                }
            }
        }
        return goals.isEmpty() ? null : goals.stream();
    }

    private static boolean hasRoomBeside(BuilderCalculationContext bcc, BetterBlockPos pos) {
        return Direction.Plane.HORIZONTAL.stream().anyMatch(side -> isRoomForUs(bcc, pos.relative(side)) || isRoomForUs(bcc, pos.relative(side).below()));
    }

    private static final class GoalBesideOrBelow extends GoalComposite {

        private GoalBesideOrBelow(GoalAdjacent beside, GoalBelow below) {
            super(beside, below);
        }
    }

    private static final class GoalBelow extends GoalGetToBlock {

        private final Set<BetterBlockPos> not;

        private GoalBelow(BlockPos pos, Set<BetterBlockPos> not) {
            super(pos);
            this.not = not;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return Math.abs(x - this.x) + Math.abs(z - this.z) <= 1 && y >= this.y - 3 && y <= this.y - 2 && !not.contains(new BetterBlockPos(x, y, z));
        }

        @Override
        public double heuristic(int x, int y, int z) {
            return this.y * 100 + super.heuristic(x, y, z); // as from beside it
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && not.equals(((GoalBelow) o).not);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 31 + not.hashCode();
        }

        @Override
        public String toString() {
            return String.format("GoalBelow{x=%s,y=%s,z=%s}", SettingsUtil.maybeCensor(x), SettingsUtil.maybeCensor(y), SettingsUtil.maybeCensor(z));
        }
    }

    public static class GoalAdjacent extends GoalGetToBlock {

        private boolean allowSameLevel;
        private BlockPos no;
        private final boolean fromAbove; // also from on top of the blocks around it
        private final Set<BetterBlockPos> not; // deep water, and where we've stood and there was no way

        public GoalAdjacent(BlockPos pos, BlockPos no, boolean allowSameLevel) {
            this(pos, no, allowSameLevel, false, Collections.emptySet());
        }

        private GoalAdjacent(BlockPos pos, BlockPos no, boolean allowSameLevel, boolean fromAbove, Set<BetterBlockPos> not) {
            super(pos);
            this.no = no;
            this.allowSameLevel = allowSameLevel;
            this.fromAbove = fromAbove;
            this.not = not;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            if (x == this.x && y == this.y && z == this.z) {
                return false;
            }
            if (x == no.getX() && y == no.getY() && z == no.getZ()) {
                return false;
            }
            if (y == this.y - 1 && (!allowSameLevel || x == this.x && z == this.z)) {
                return false; // right below it our head would be in there
            }
            if (y < this.y - 1) {
                return false;
            }
            if (!not.isEmpty() && not.contains(new BetterBlockPos(x, y, z))) {
                return false;
            }
            if (fromAbove && y == this.y + 1 && Math.abs(x - this.x) + Math.abs(z - this.z) == 1) {
                return true;
            }
            return super.isInGoal(x, y, z);
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // prioritize lower y coordinates
            return this.y * 100 + super.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            if (!super.equals(o)) {
                return false;
            }

            GoalAdjacent goal = (GoalAdjacent) o;
            return allowSameLevel == goal.allowSameLevel
                    && fromAbove == goal.fromAbove
                    && Objects.equals(no, goal.no)
                    && not.equals(goal.not);
        }

        @Override
        public int hashCode() {
            int hash = 806368046;
            hash = hash * 1412661222 + super.hashCode();
            hash = hash * 1730799370 + (int) BetterBlockPos.longHash(no.getX(), no.getY(), no.getZ());
            hash = hash * 260592149 + (allowSameLevel ? -1314802005 : 1565710265);
            return hash;
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalAdjacent{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }
    }

    /**
     * A place to stand to put a block at some height the right way round
     */
    static class GoalStand extends GoalBlock {

        private final int height;

        GoalStand(BlockPos stand, int height) {
            super(stand);
            this.height = height;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // prioritize lower y coordinates
            return this.height * 100 + super.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && this.height == ((GoalStand) o).height;
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 31 + this.height;
        }
    }

    /**
     * Next to a slab or some layers of snow that another one goes on, where we see the top. Not on it, we'd be in the way
     */
    public static class GoalStack extends GoalGetToBlock {

        private final boolean fromAbove; // there's nothing on it yet that would hide the top
        private final Set<BetterBlockPos> not;

        public GoalStack(BlockPos pos, boolean fromAbove, Set<BetterBlockPos> not) {
            super(pos);
            this.fromAbove = fromAbove;
            this.not = not;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            return Math.abs(x - this.x) + Math.abs(z - this.z) == 1 && (y == this.y || fromAbove && y == this.y + 1) && !not.contains(new BetterBlockPos(x, y, z));
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // prioritize lower y coordinates
            return this.y * 100 + super.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && fromAbove == ((GoalStack) o).fromAbove && not.equals(((GoalStack) o).not);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 1244187961 + (fromAbove ? 1 : 0);
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalStack{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }
    }

    /**
     * Beside where a block goes that is up to where we place it from, also one up or further down. Not on top of it: to
     * get there we'd put something right here, which then is the wrong thing
     */
    public static class GoalBeside extends GoalGetToBlock {

        private final int lowest;
        private final Set<BetterBlockPos> not;

        public GoalBeside(BlockPos pos, int lowest, Set<BetterBlockPos> not) {
            super(pos);
            this.lowest = lowest;
            this.not = not;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            int distance = Math.abs(x - this.x) + Math.abs(z - this.z);
            // below it there has to be room for us
            return distance <= 1 && y >= lowest && y <= (distance == 0 ? this.y - 2 : this.y + 1) && !not.contains(new BetterBlockPos(x, y, z));
        }

        /**
         * Whether there's any such place left
         */
        boolean isAnywhere() {
            for (Direction side : Direction.values()) {
                for (int y = lowest; y <= this.y + 1; y++) {
                    if (isInGoal(this.x + side.getStepX(), y, this.z + side.getStepZ())) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // prioritize lower y coordinates
            return this.y * 100 + super.heuristic(x, y, z);
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && lowest == ((GoalBeside) o).lowest && not.equals(((GoalBeside) o).not);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 1467383461 + not.hashCode();
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalBeside{x=%s,y=%s,z=%s,notFrom=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z),
                    not.size()
            );
        }
    }

    /**
     * Where that can be broken from without climbing any further than it
     */
    private static final class GoalInReach extends GoalGetToBlock {

        private final Set<BlockPos> not;
        private final int above;

        private GoalInReach(BlockPos pos, Set<BlockPos> not, int above) {
            super(pos);
            this.not = not;
            this.above = above;
        }

        @Override
        public boolean isInGoal(int x, int y, int z) {
            int away = Math.abs(x - this.x) + Math.abs(z - this.z);
            // over an edge that is two blocks above it only from right at the edge. it tried a dozen places on the roof, one after the other
            // and for one five above the ground outside he climbed over the wall, put a new one there on his way back in, and did that for minutes
            return away <= (y > this.y + 1 ? 1 : 3) && y >= this.y - (away <= 2 ? 5 : 4) && y <= this.y + above && !not.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && above == ((GoalInReach) o).above && not.equals(((GoalInReach) o).not);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 31 + not.hashCode();
        }
    }

    public static class GoalPlace extends GoalBlock {

        public GoalPlace(BlockPos placeAt) {
            super(placeAt.above());
        }

        @Override
        public double heuristic(int x, int y, int z) {
            // prioritize lower y coordinates
            return this.y * 100 + super.heuristic(x, y, z);
        }

        @Override
        public int hashCode() {
            return super.hashCode() * 1910811835;
        }

        @Override
        public String toString() {
            return String.format(
                    "GoalPlace{x=%s,y=%s,z=%s}",
                    SettingsUtil.maybeCensor(x),
                    SettingsUtil.maybeCensor(y),
                    SettingsUtil.maybeCensor(z)
            );
        }
    }

    @Override
    public void onLostControl() {
        pushedAside |= part;
        part = false;
        incorrectPositions = null;
        name = null;
        schematic = null;
        realSchematic = null;
        layer = Baritone.settings().startAtLayer.value;
        numRepeats = 0;
        mayBreakKept = false;
        noWayAround = 0;
        finished = 0;
        hopeless = new Long2ObjectOpenHashMap<>();
        attempts.clear();
        ours.clear();
        waysIn.clear();
        wentThrough.clear();
        noWaysIn.clear();
        noWayInWith = -1;
        closesWayIn();
        goingToPlace = Collections.emptySet();
        turning.clear();
        keepsFooting = false;
        nothingToClickOn = Collections.emptyList();
        onlyOnesToClickOn = new LongOpenHashSet();
        lastOne = null;
        lastHoles = null;
        goesThrough = Collections.emptySet();
        onlyToBreak = Collections.emptyList();
        leftHoles = false;
        forgetWater();
        forgetStands();
        paused = false;
        observedCompleted = null;
        opened.clear();
        smallChests.clear();
        setsWhatOpens = false;
        forgetFooting();
    }

    @Override
    public String displayName0() {
        return paused ? "Builder Paused" : "Building " + name;
    }

    @Override
    public Optional<Integer> getMinLayer() {
        if (inLayers()) {
            return Optional.of(this.layer);
        }
        return Optional.empty();
    }

    @Override
    public Optional<Integer> getMaxLayer() {
        if (inLayers()) {
            return Optional.of(this.stopAtHeight);
        }
        return Optional.empty();
    }

    private List<BlockState> approxPlaceable(int size) {
        List<BlockState> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            ItemStack stack = ctx.player().getInventory().getNonEquipmentItems().get(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) {
                result.add(Blocks.AIR.defaultBlockState());
                continue;
            }
            // <toxic cloud>
            BlockState itemState = withWhatItKeeps(stack, ((BlockItem) stack.getItem())
                .getBlock()
                .getStateForPlacement(
                    new BlockPlaceContext(
                        new UseOnContext(ctx.world(), ctx.player(), InteractionHand.MAIN_HAND, stack, new BlockHitResult(new Vec3(ctx.player().position().x, ctx.player().position().y, ctx.player().position().z), Direction.UP, ctx.playerFeet(), false)) {}
                    )
                ));
            if (itemState != null) {
                // while we stand in some snow this is one layer more than there is, not what one of them gives elsewhere
                result.add(itemState.getBlock() instanceof SnowLayerBlock ? itemState.getBlock().defaultBlockState() : itemState);
            } else {
                result.add(Blocks.AIR.defaultBlockState());
            }
            // </toxic cloud>
        }
        return result;
    }

    // on other blocks, like vines, the same properties are up to who places them
    private static boolean connectsByItself(BlockState state) {
        return state.getBlock() instanceof CrossCollisionBlock // fences, glass panes and iron bars
                || state.getBlock() instanceof WallBlock
                || state.getBlock() instanceof FenceGateBlock
                || state.getBlock() instanceof StairBlock
                || state.getBlock() instanceof LeavesBlock
                || state.getBlock() instanceof RedStoneWireBlock
                || state.getBlock() instanceof NoteBlock // sounds of what is below it
                || state.getBlock() instanceof SnowyDirtBlock; // grass, podzol and mycelium
    }

    // we open those ourselves to get through. what's only opened by redstone, and trapdoors, we leave alone
    private static boolean opensForUs(BlockState state) {
        return state.getBlock() instanceof FenceGateBlock || DoorBlock.isWoodenDoor(state);
    }

    static boolean opensByHand(BlockState state) {
        return opensForUs(state) || state.getBlock() instanceof TrapDoorBlock && state.getBlock() != Blocks.IRON_TRAPDOOR;
    }

    // where an open one leaves us room, the shut one that comes out of the hand may not
    private static BlockState asPlaced(BlockState desired) {
        return opensByHand(desired) ? desired.setValue(BlockStateProperties.OPEN, false) : desired;
    }

    /**
     * Whether a click makes it what is wanted. What has power goes back by itself, and what is only open because of it can't
     * be left that way
     */
    static boolean isOpenOtherwise(BlockState current, BlockState desired) {
        return opensByHand(desired) && current.getBlock() == desired.getBlock()
                && !current.getValue(BlockStateProperties.OPEN).equals(desired.getValue(BlockStateProperties.OPEN))
                && !current.getValue(BlockStateProperties.POWERED) && !desired.getValue(BlockStateProperties.POWERED)
                && !Baritone.settings().buildIgnoreDirection.value && !Baritone.settings().buildIgnoreExisting.value
                && !Baritone.settings().buildIgnoreProperties.value.contains(BlockStateProperties.OPEN.getName());
    }

    // a gate also turns away from who opens it. it looks the same from both sides
    private static boolean isTurnedAround(BlockState first, BlockState second) {
        return first.getBlock() instanceof FenceGateBlock
                && first.getValue(FenceGateBlock.FACING) == second.getValue(FenceGateBlock.FACING).getOpposite();
    }

    // a dry block that was wanted where there is water. it could only get dry without the water, and that comes back when it's broken
    private static boolean gotWet(BlockState current, BlockState desired) {
        return current.hasProperty(BlockStateProperties.WATERLOGGED) && current.getValue(BlockStateProperties.WATERLOGGED)
                && !desired.getValue(BlockStateProperties.WATERLOGGED);
    }

    // what's to be under water gets wet by itself, it comes out of the hand like any other
    private static BlockState dry(BlockState desired) {
        return desired.hasProperty(BlockStateProperties.WATERLOGGED) ? desired.setValue(BlockStateProperties.WATERLOGGED, false) : desired;
    }

    // leaves that somebody has placed stay, unlike those of a tree. there's no other way to get them there
    private static boolean onlyGrowsLikeThat(BlockState current, BlockState desired) {
        return current.getBlock() instanceof LeavesBlock && current.getValue(LeavesBlock.PERSISTENT) && !desired.getValue(LeavesBlock.PERSISTENT);
    }

    // one half of a big chest is a small one until the other half is there, and then it changes by itself
    private static boolean isHalfOfAChest(BlockState current, BlockState desired) {
        return current.getBlock() instanceof ChestBlock && current.getValue(ChestBlock.TYPE) == ChestType.SINGLE && desired.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
    }

    /**
     * Whether a chest would stand on its own here, though the other half that it belongs to is there already
     */
    private boolean staysAnotherChest(BlockState placed, BlockState desired, BlockPos pos) {
        if (placed.getBlock() != desired.getBlock() || !isHalfOfAChest(placed, desired)) {
            return false;
        }
        BlockState other = ctx.world().getBlockState(pos.relative(ChestBlock.getConnectedDirection(desired)));
        return other.getBlock() == desired.getBlock() && other.getValue(ChestBlock.TYPE) == ChestType.SINGLE && other.getValue(ChestBlock.FACING) == desired.getValue(ChestBlock.FACING);
    }

    private static boolean sameBlockstate(BlockState first, BlockState second) {
        if (first.getBlock() != second.getBlock()) {
            return false;
        }
        boolean ignoreDirection = Baritone.settings().buildIgnoreDirection.value;
        List<String> ignoredProps = Baritone.settings().buildIgnoreProperties.value;
        boolean ignoreConnections = connectsByItself(first);
        boolean ignoreOpen = opensForUs(first) || opensByHand(first) && opensByHand(second) && second.getValue(BlockStateProperties.OPEN) // that's how it's placed, and one more click opens it
                || first.getBlock() instanceof BarrelBlock; // open for as long as somebody looks into it
        boolean ignoreWater = gotWet(first, second);
        boolean ignoreShape = second.getBlock() instanceof BaseRailBlock && !isFlatRail(second); // see isRight
        if (first.equals(second)) {
            return true;
        }
        Map<Property<?>, Comparable<?>> map1 = first.getValues();
        Map<Property<?>, Comparable<?>> map2 = second.getValues();
        for (Property<?> prop : map1.keySet()) {
            if (!Objects.equals(map1.get(prop), map2.get(prop))
                    && !(ignoreDirection && ORIENTATION_PROPS.contains(prop))
                    && !(ignoreConnections && CONNECTION_PROPS.contains(prop))
                    && !(ignoreOpen && prop == BlockStateProperties.OPEN)
                    && !IN_USE_PROPS.contains(prop)
                    && !IN_USE_NAMES.contains(prop.getName())
                    && !(ignoreWater && prop == BlockStateProperties.WATERLOGGED)
                    && !(ignoreShape && prop == ((BaseRailBlock) first.getBlock()).getShapeProperty())
                    && !(prop == FenceGateBlock.FACING && isTurnedAround(first, second))
                    && !(prop == LeavesBlock.PERSISTENT && onlyGrowsLikeThat(first, second))
                    && !(prop == BlockStateProperties.ATTACHED && first.getBlock() instanceof CeilingHangingSignBlock) // only how its chains hang
                    && !(prop == ChestBlock.TYPE && isHalfOfAChest(first, second))
                    && !ignoredProps.contains(prop.getName())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether it faces some other way than it should, so that it would have to come out again. What the blocks around it
     * change by themselves doesn't count
     */
    public static boolean isTurnedWrong(BlockState placed, BlockState desired) {
        if (placed == null || placed.getBlock() != desired.getBlock() || valid(placed, desired, true) || isPartOf(placed, desired)) {
            return false;
        }
        if (placed.getBlock() instanceof SlabBlock) {
            return true;
        }
        return !Baritone.settings().buildIgnoreDirection.value && placed.getProperties().stream()
                .filter(prop -> TURNS.contains(prop.getName()) && !Baritone.settings().buildIgnoreProperties.value.contains(prop.getName()))
                .anyMatch(prop -> !Objects.equals(placed.getValue(prop), desired.getValue(prop)))
                && !isTurnedAround(placed, desired);
    }

    /**
     * Whether it's the lower one of two slabs, some of the layers of snow, or one of several candles that go there. No item
     * places all of it at once, but another one on top gets it closer. An upper slab is just wrong, as we may not get to
     * the bottom of it
     */
    static boolean isPartOf(BlockState current, BlockState desired) {
        if (current.getBlock() != desired.getBlock()) {
            return false;
        }
        if (current.getBlock() instanceof SlabBlock) {
            return current.getValue(SlabBlock.TYPE) == SlabType.BOTTOM && desired.getValue(SlabBlock.TYPE) == SlabType.DOUBLE;
        }
        IntegerProperty count = countOf(current);
        if (count != null) {
            return current.getValue(count) < desired.getValue(count) && sameBlockstate(copyValue(count, desired, current), desired);
        }
        return current.getBlock() instanceof SnowLayerBlock && current.getValue(SnowLayerBlock.LAYERS) < desired.getValue(SnowLayerBlock.LAYERS);
    }

    private static IntegerProperty countOf(BlockState state) {
        for (IntegerProperty count : COUNT_PROPS) {
            if (state.hasProperty(count)) {
                return count;
            }
        }
        return null;
    }

    /**
     * Whether the item of this block becomes this, or the first one of it, if it's placed the right way
     */
    static boolean canTurnOutAs(BlockState desired) {
        return canTurnOutAs(desired, BlockItemStateProperties.EMPTY);
    }

    static boolean canTurnOutAs(BlockState desired, BlockItemStateProperties kept) {
        if (desired.hasProperty(SlabBlock.TYPE) && desired.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) {
            return false; // that takes two of them
        }
        BlockState placed = desired.getBlock().defaultBlockState();
        for (Property<?> prop : CLICK_PROPS) {
            if (desired.hasProperty(prop)) {
                placed = copyValue(prop, desired, placed);
            }
        }
        if (isFlatRail(desired)) {
            placed = copyValue(((BaseRailBlock) desired.getBlock()).getShapeProperty(), desired, placed);
        }
        IntegerProperty count = countOf(desired);
        if (count != null) {
            placed = copyValue(count, desired, placed);
        }
        return sameBlockstate(kept.apply(placed), desired);
    }

    private boolean oneOfOursCanTurnOutAs(BlockState desired) {
        Set<BlockItemStateProperties> ours = kept.isEmpty() ? null : kept.get(desired.getBlock().asItem());
        return ours == null ? canTurnOutAs(desired) : ours.stream().anyMatch(one -> canTurnOutAs(desired, one));
    }

    /**
     * An item can keep some of the state that its block had, like the pose of a statue. The game puts that into the block
     * after everything else
     */
    private static BlockItemStateProperties whatItKeeps(ItemStack stack) {
        return stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY);
    }

    static Map<Item, Set<BlockItemStateProperties>> whatItemsKeep(List<ItemStack> stacks) {
        Map<Item, Set<BlockItemStateProperties>> result = stacks.stream()
                .filter(stack -> stack.getItem() instanceof BlockItem)
                .collect(Collectors.groupingBy(ItemStack::getItem, Collectors.mapping(BuilderProcess::whatItKeeps, Collectors.toSet())));
        result.values().removeIf(ours -> ours.equals(Collections.singleton(BlockItemStateProperties.EMPTY)));
        return result;
    }

    private static BlockState withWhatItKeeps(ItemStack stack, BlockState placed) {
        return placed == null ? null : whatItKeeps(stack).apply(placed);
    }

    private static <T extends Comparable<T>> BlockState copyValue(Property<T> prop, BlockState from, BlockState to) {
        return to.setValue(prop, from.getValue(prop));
    }

    // whether what's in that slot could go there
    private boolean mayBecome(int slot, BlockState desired) {
        ItemStack stack = ctx.player().getInventory().getNonEquipmentItems().get(slot);
        return valid(approxPlaceable.get(slot), desired, true) || isPartOf(approxPlaceable.get(slot), desired)
                || stack.getItem() instanceof BlockItem && stack.getItem() == desired.getBlock().asItem() && canTurnOutAs(desired, whatItKeeps(stack));
    }

    private static boolean containsBlockState(Collection<BlockState> states, BlockState state) {
        for (BlockState testee : states) {
            if (sameBlockstate(testee, state) || isPartOf(testee, state)) {
                return true;
            }
        }
        return false;
    }

    static boolean valid(BlockState current, BlockState desired, boolean itemVerify) {
        if (desired == null) {
            return true;
        }
        if (current.getBlock() instanceof LiquidBlock && Baritone.settings().okIfWater.value) {
            return true;
        }
        if (current.getBlock() instanceof AirBlock && desired.getBlock() instanceof AirBlock) {
            return true;
        }
        if (current.getBlock() instanceof AirBlock && Baritone.settings().okIfAir.value.contains(desired.getBlock())) {
            return true;
        }
        if (desired.getBlock() instanceof AirBlock && Baritone.settings().buildIgnoreBlocks.value.contains(current.getBlock())) {
            return true;
        }
        if (!(current.getBlock() instanceof AirBlock) && Baritone.settings().buildIgnoreExisting.value && !itemVerify) {
            return true;
        }
        if (Baritone.settings().buildValidSubstitutes.value.getOrDefault(desired.getBlock(), Collections.emptyList()).contains(current.getBlock()) && !itemVerify) {
            return true;
        }
        if (current.equals(desired)) {
            return true;
        }
        return sameBlockstate(current, desired);
    }

    public class BuilderCalculationContext extends CalculationContext {

        private final List<BlockState> placeable;
        private final ISchematic schematic;
        private final int originX;
        private final int originY;
        private final int originZ;
        private final boolean mayBreakKept;
        private final boolean keepsAll; // not only what isKept, but everything that's right
        private final boolean pretends; // to have something to place
        private final boolean keepsGapsOpen;
        private final List<Player> others; // none unless it does
        private final boolean dropsThrough; // in a tower that it has closed above itself there may be no other way down
        private LongPredicate roomsToClear; // looked up when there's something to close
        private final boolean isPart = part;
        private final boolean leavesARoom; // with nothing left to do in there. what it climbed on to get out at the top would stay
        private final boolean keepsOffTheWalls; // not when it has to break into all of those rooms, up in a tower that's from outside
        private boolean closesUp; // whoever clears up, while there's a hole to close
        private boolean closesFromOutThere; // see goesIn
        private boolean opensForSteps; // over the wall he goes back and forth for what he has climbed it on, on both sides
        private final boolean staysInside; // the rooms come first, and then what stands outside from the ground
        private final double placeIncorrectCost;
        private final SwarmPlan buildsTogether = partOf; // a search may still be on when that one is over
        private final LongOpenHashSet takenOut = BuilderProcess.this.takenOut;
        private final boolean hasBuilt = !ours.isEmpty();
        private final boolean openedOften = undone.values().stream().mapToInt(Integer::intValue).sum() >= OPENED_OFTEN;
        private final LongOpenHashSet steps = new LongOpenHashSet(); // those of dirt go like any other
        private LongOpenHashSet leaves; // the room we're in, when it's about to be closed. what we'd climb on in there would stay
        private boolean leavesAtTheBottom; // not even when there's no other way than through the wall, as there's one that takes nothing to climb on
        private final AABB around; // where its ways go. to a room that was closed it looked for one all over the land, for ten seconds and more, and went up somewhere in the end
        private final List<AABB> standingAbout; // with a friend's shoulder in it nothing can be placed there. it hopped on that spot for minutes

        public BuilderCalculationContext() {
            super(BuilderProcess.this.baritone, true); // wew lad
            this.standingAbout = !part ? Collections.emptyList() : ctx.world().players().stream()
                    .filter(player -> player != ctx.player() && !player.isSpectator() && player.getX() == player.xo && player.getY() == player.yo && player.getZ() == player.zo)
                    .map(player -> player.getBoundingBox().deflate(1e-3)).collect(Collectors.toList());
            this.placeable = approxPlaceable(9);
            this.schematic = BuilderProcess.this.schematic;
            this.originX = origin.getX();
            this.originY = origin.getY();
            this.originZ = origin.getZ();
            this.around = waysAround();
            this.mayBreakKept = BuilderProcess.this.mayBreakKept;
            // up to the roof through the last hole and the ceiling, that would only be the next one
            this.keepsAll = closesFromOutside && !mayBreakKept;
            this.pretends = !hasThrowaway && mayBreakKept && mayPretend;
            this.keepsGapsOpen = hasThrowaway && !closesGaps;
            this.staysInside = BuilderProcess.this.staysInside();
            // and not only once it's in there. in the hole it was allowed to, and one further in it wasn't any more
            this.leavesARoom = staysInside && !noWayEvenSo && stepsInside().allMatch(pos -> isHoleFromOutside(pos) || onItsWay.contains(pos));
            this.keepsOffTheWalls = staysInside && stepsInside().anyMatch(pos -> !buildsTogether.isInRoom(pos.x, pos.y, pos.z));
            this.dropsThrough = part && tidies;
            this.others = dropsThrough ? othersAbout() : Collections.emptyList();
            boolean forGood = carried.stream()
                    .filter(block -> Baritone.settings().acceptableThrowawayItems.value.contains(block.asItem()))
                    .anyMatch(block -> !mayBreak(this, block.defaultBlockState()));
            // what we may not break again would spoil the build, so only when there's no other way at all
            this.placeIncorrectCost = placeBlockCost * Baritone.settings().placeIncorrectBlockPenaltyMultiplier.value * (forGood ? 10 : 1);

            if (!part) {
                footing.keySet().forEach(pos -> steps.add(pos.asLong()));
            }

            this.jumpPenalty += 10;
            this.backtrackCostFavoringCoefficient = 1;
            if (!part && !ctx.playerController().getGameType().isCreative()) {
                this.mayPutStepsBelow = hasThrowaway && allowBreak;
                this.breakBlockAdditionalCost += 8; // with a good tool it was quicker to go down through the wall and mend that
            }
        }

        private boolean isHoleFromOutside(BetterBlockPos pos) {
            BlockState desired = getSchematic(pos.x, pos.y, pos.z, bsi.get0(pos));
            return desired != null && !(desired.getBlock() instanceof AirBlock) && buildsTogether.isOutside(pos.x, pos.y, pos.z);
        }

        // with what was climbed on still in there he closed the wall from outside, and then opened it again for that
        private LongPredicate roomsToClear() {
            if (roomsToClear == null) {
                roomsToClear = buildsTogether.roomsWith(incorrectPositions.stream().filter(pos -> !outOfReach.contains(pos) && !onItsWay.contains(pos) && !buildsTogether.isOutOfTheWalls(pos.x, pos.y, pos.z) && isThrowawayInTheWay(bsi.get0(pos), getSchematic(pos.x, pos.y, pos.z, bsi.get0(pos)))));
            }
            return roomsToClear;
        }

        private BlockState getSchematic(int x, int y, int z, BlockState current) {
            if (isDam(dams, x, y, z, current)) {
                return null;
            }
            if (takenOut != null && takenOut.contains(BetterBlockPos.longHash(x, y, z))) {
                return Blocks.AIR.defaultBlockState();
            }
            BlockState seen = seen(bsi, x, z, current); // the same for both, a mask can tell the difference
            if (schematic.inSchematic(x - originX, y - originY, z - originZ, seen)) {
                return schematic.desiredState(x - originX, y - originY, z - originZ, seen, BuilderProcess.this.approxPlaceable);
            } else {
                return null;
            }
        }

        // not what the schematic only leaves out in its middle
        private boolean isBeyondTheEdge(int x, int y, int z) {
            return x < originX || y < originY || z < originZ || x >= originX + schematic.widthX() || y >= originY + schematic.heightY() || z >= originZ + schematic.lengthZ();
        }

        private boolean isRightBeside(int x, int y, int z) {
            return y >= originY && y <= originY + schematic.heightY() && x >= originX - 1 && z >= originZ - 1 && x <= originX + schematic.widthX() && z <= originZ + schematic.lengthZ()
                    && isBeyondTheEdge(x, y, z); // in there it's up to isKept
        }

        private boolean isRightBelow(int x, int y, int z) {
            return y < originY && y >= originY - 3 && x >= originX && z >= originZ && x < originX + schematic.widthX() && z < originZ + schematic.lengthZ();
        }

        private boolean isNear(int x, int y, int z) {
            return y >= originY - 3 && y < originY + schematic.heightY() + 3 && x >= originX - 3 && z >= originZ - 3 && x < originX + schematic.widthX() + 3 && z < originZ + schematic.lengthZ() + 3;
        }

        // a path, a lamp or the wall of another house, and not the ground, a tree or what we climb on
        private boolean isSomebodys(BlockState state) {
            return !GROUND.contains(state.getBlock()) && !(state.getBlock() instanceof LeavesBlock) && !state.canBeReplaced() && !Baritone.settings().acceptableThrowawayItems.value.contains(state.getBlock().asItem());
        }

        // where there's no other way, into a cellar or a house in a hill, the search for one ran out of time
        private double costOfTheirs() {
            return Baritone.settings().breakCorrectBlockPenaltyMultiplier.value * (mayBreakKept ? 1 : STAYS_OPEN);
        }

        // that is there for the next one too, while the wall is opened and closed for each, until there's no more glass
        private double costOfAHole() {
            return openedOften ? Baritone.settings().breakCorrectBlockPenaltyMultiplier.value : costOfTheirs();
        }

        private boolean wouldFallWrong(int x, int y, int z, BlockState state) {
            return state.getBlock() instanceof FallingBlock
                    && BuilderProcess.this.wouldFallWrong(bsi, schematic, new Vec3i(originX, originY, originZ), x, y, z, state);
        }

        // not to the letter: what a note block plays or how stairs go round a corner is up to the blocks around it
        private boolean canPlaceSame(BlockState sch) {
            for (BlockState state : placeable) {
                if (sameBlockstate(state, sch)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public double costOfPlacingAt(int x, int y, int z, BlockState current) {
            if (!mayPlaceAt(x, y, z) || !worldBorder.canPlaceAt(x, z) || leavesARoom && buildsTogether.isInRoom(x, y, z)) { // make calculation fail properly if we can't build
                return COST_INF;
            }
            if (!standingAbout.isEmpty() && standingAbout.stream().anyMatch(body -> body.intersects(x, y, z, x + 1, y + 1, z + 1))) {
                return COST_INF;
            }
            BlockState sch = getSchematic(x, y, z, current);
            if (sch != null) {
                // TODO this can return true even when allowPlace is off.... is that an issue?
                if (sch.getBlock() instanceof AirBlock) {
                    // we want this to be air, but they're asking if they can place here
                    // this won't be a schematic block, this will be a throwaway
                    // we're going to have to break it eventually. with nothing to place it can't be done either, but when there's
                    // no other way it still gets us near what we want to place, and we place that as soon as it's in reach
                    if ((!mayBreakKept || leavesAtTheBottom) && leaves != null && leaves.contains(BetterBlockPos.longHash(x, y, z))) {
                        return COST_INF;
                    }
                    return hasThrowaway || pretends ? Math.min(placeIncorrectCost + costOfOneMore(x, y, z), COST_INF) : COST_INF;
                }
                // everyone who asks wants to stand on it. a carpet or a torch won't hold us, so that takes a throwaway
                if (canPlaceSame(sch) && holdsUs(sch) && !MovementHelper.fallsAway(sch, bsi.get0(x, y - 1, z)) && !wouldFallWrong(x, y, z, sch)) {
                    if (wouldLieDown(this, new BlockPos(x, y, z), sch) || facesSomewhere(sch) && laidWrong.contains(BetterBlockPos.longHash(x, y, z)) || !mayBreakKept && closesWater(this, x, y, z) || waitsForAGap(this, new BetterBlockPos(x, y, z))) {
                        return COST_INF;
                    }
                    return 0; // thats right we gonna make it FREE to place a block where it should go in a structure
                    // no place block penalty at all 😎
                    // i'm such an idiot that i just tried to copy and paste the epic gamer moment emoji too
                    // get added to unicode when?
                }
                if (!hasThrowaway) {
                    return COST_INF;
                }
                if (part && !mayBreakKept) {
                    return COST_INF; // somebody else comes with the right one, and digs ours out. in a house without a door it then lies inside for good
                }
                // we want it to be something that we don't have
                // even more of a pain to place something wrong
                return placeIncorrectCost * (laidWrong.contains(BetterBlockPos.longHash(x, y, z)) ? 15 : 1.5); // we've taken it out again already
            } else {
                if (hasThrowaway) {
                    return Math.min(placeBlockCost + costOfOneMore(x, y, z), COST_INF);
                } else {
                    return COST_INF;
                }
            }
        }

        @Override
        public double costOfPlacingAhead(int x, int y, int z, BlockState current) {
            double cost = costOfPlacingAt(x, y, z, current);
            return y - 1 == originY && isLeftBelow(x, y - 1, z) ? Math.max(cost, placeIncorrectCost) : cost; // he walked over the foot of a tower, and dug his way to it from below
        }

        private boolean isLeftBelow(int x, int y, int z) {
            BlockState there = bsi.get0(x, y, z);
            BlockState wanted = there.getBlock() instanceof AirBlock ? getSchematic(x, y, z, there) : null;
            return wanted != null && !(wanted.getBlock() instanceof AirBlock) && canPlaceSame(wanted) && holdsUs(wanted);
        }

        private double costOfOneMore(int x, int y, int z) {
            int times = comesBack.get(BetterBlockPos.longHash(x, y, z));
            if (closesFromOutThere && times < COMES_BACK_FOR_EVER) {
                // up through the last hole in a roof, and then it closed that from above with its steps in there. so it opened the roof for those, and had
                // the next hole to close, five minutes long
                return times * COMES_BACK_COST + (buildsTogether.isOutOfTheWalls(x, y, z) ? 0 : SHUT_IN);
            }
            double again = (keepsOffTheWalls || part && (leavesSteps || tidies)) && buildsTogether.isHighOutside(x, y, z) ? keepsOffTheWalls ? HIGH_OUTSIDE_AT_THE_END : HIGH_OUTSIDE : 0;
            again += opensForSteps ? COMES_BACK_COST : 0; // also where there hasn't been one yet, or he goes on along the wall with it
            // in a tower it had climbed so often for the last hole that the way up through the wall was cheaper than one more step in the room, and that
            // left the next hole, for two minutes
            return times >= COMES_BACK_FOR_EVER && !mayBreakKept ? COST_INF : times * (closesUp ? COMES_BACK_TO_CLOSE : COMES_BACK_COST) + again;
        }

        /**
         * From the top of a keep's wall to a step that hung on the outside it dug right down through that wall, eight blocks of it, and the next
         * two fell into the hole and didn't get out
         */
        @Override
        public boolean digsDown(int x, int y, int z, BlockState current) {
            return !isPart || !schematic.isKept(x - originX, y - originY, z - originZ, seen(bsi, x, z, current));
        }

        @Override
        public boolean dropsThrough(int x, int y, int z, BlockState current) {
            return dropsThrough && (current.getBlock() instanceof AirBlock || isThrowawayInTheWay(current, getSchematic(x, y, z, current)) && others.stream().noneMatch(other -> SwarmGround.standsOn(other, new BlockPos(x, y, z))));
        }

        @Override
        public boolean isTooFarOff(int x, int y, int z) {
            return around != null && !around.contains(x + 0.5, y, z + 0.5);
        }

        @Override
        public double breakCostMultiplierAt(int x, int y, int z, BlockState current) {
            if ((!allowBreak && !allowBreakAnyway.contains(current.getBlock())) || isPossiblyProtected(x, y, z)) {
                return COST_INF;
            }
            if (!mayBreakKept && onlyOnesToClickOn.contains(BetterBlockPos.longHash(x, y, z))) {
                return COST_INF;
            }
            BlockState sch = getSchematic(x, y, z, current);
            if (sch != null) {
                if (sch.getBlock() instanceof AirBlock) {
                    // it should be air
                    // regardless of current contents, we can break it
                    return 1;
                }
                // it should be a real block
                // is it already that block?
                // or some of it, then the way through it would only undo what we've come for
                if (valid(bsi.get0(x, y, z), sch, false) || isPartOf(bsi.get0(x, y, z), sch)) {
                    if (!opensForSteps && (keepsAll || !mayBreakKept && schematic.isKept(x - originX, y - originY, z - originZ, seen(bsi, x, z, current))) || undoneTooOften.contains(BetterBlockPos.longHash(x, y, z))) {
                        return COST_INF;
                    }
                    return Baritone.settings().breakCorrectBlockPenaltyMultiplier.value * (part && tidies ? OPENS_AGAIN : part && leavesSteps ? OPENS_AT_A_BIG_ONE : 1) * (isGoneForGood(sch) && (part || !containsBlockState(placeable, sch)) ? NO_OTHER_ONE
                            : isGoneForGood(sch) || part && tidies && isTurned(sch) ? HARD_TO_PUT_BACK : 1);
                } else {
                    // can break if it's wrong
                    // would be great to return less than 1 here, but that would actually make the cost calculation messed up
                    // since we're breaking a block, if we underestimate the cost, then it'll fail when it really takes the correct amount of time
                    return 1;

                }
                // TODO do blocks in render distace only?
                // TODO allow breaking blocks that we have a tool to harvest and immediately place back?
            } else if (!mayBreakKept && (leaves != null || schematic.isKept(x - originX, y - originY, z - originZ, seen(bsi, x, z, current)))) {
                return COST_INF; // not under the wall either, there's nothing to put back in the ground
            } else if (buildsTogether != null && buildsTogether.isGround(x, y, z, current)) {
                return mayBreakKept ? SwarmLimits.SPARED * (part && tidies ? OPENS_AGAIN : 1) : COST_INF; // always more than a block of the building, nobody puts that back
            } else if (!part && GROUND.contains(current.getBlock()) && (isRightBelow(x, y, z) || isRightBeside(x, y, z)) && !steps.contains(BlockPos.asLong(x, y, z))) {
                // nobody fills in the hole under the wall again, or in the hill beside it. what we break of our own does get back
                // at the foot of a tower he dug in from below for the last one in there, as that was as good as the two above it, which he puts back
                return !isRightBelow(x, y, z) ? costOfAHole() : mayBreakKept ? costOfAHole() * (openedOften ? 1 : STAYS_OPEN) : hasBuilt ? COST_INF : costOfAHole();
            } else if ((!part || tidies) && isNear(x, y, z) && isSomebodys(current)) {
                return costOfTheirs() * (part && tidies ? OPENS_AGAIN : 1); // or he'd go through that instead
            } else {
                return 1; // why not lol
            }
        }
    }
}
