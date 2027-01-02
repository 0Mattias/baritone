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

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.ChestBlock;
import baritone.utils.BlockStateInterface;
import baritone.utils.schematic.StaticSchematic;
import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.input.Input;
import baritone.behavior.InventoryBehavior;
import baritone.behavior.LookBehavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.Moves;
import baritone.pathing.movement.movements.MovementPillar;
import baritone.pathing.path.PathExecutor;
import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.process.swarm.SwarmWork;
import baritone.utils.PathingCommandContext;
import baritone.utils.pathing.Favoring;
import baritone.utils.pathing.MutableMoveResult;
import baritone.utils.schematic.StaticSchematic;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static baritone.api.pathing.movement.ActionCosts.COST_INF;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Work for a swarm's planner, with Baritone's own processes and a building of 4 by 4 planks, 3 high, at 0, 64, 0.
 */
public class SwarmGroundTest {

    private static final int[] CORNER = {0, 64, 0};
    private static final SwarmBox LEFT = new SwarmBox(0, 64, 0, 1, 66, 3);
    private static final SwarmBox WHOLE = new SwarmBox(0, 64, 0, 3, 66, 3);
    private static final SwarmBox AROUND = new SwarmBox(0, 64, 0, 6, 70, 6);
    private static final SwarmBox RIGHT = new SwarmBox(2, 64, 0, 3, 66, 3);

    private final TestYard yard = new TestYard();
    private final SwarmGround ground = this.yard.ground();
    private final BuilderProcess builder = this.yard.baritone.getBuilderProcess();
    private final SwarmWalkProcess walk = this.yard.baritone.getSwarmWalkProcess();

    public SwarmGroundTest() {
        this.yard.file("house.schem", planks());
    }

    @After
    public void close() {
        this.yard.close();
    }

    private static BlockState[][][] planks() {
        final BlockState[][][] planks = new BlockState[4][4][3];
        for (final BlockState[][] slice : planks) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        return planks;
    }

    private void fill(final SwarmBox box) {
        for (int x = box.minX; x <= box.maxX; x++) {
            for (int y = box.minY; y <= box.maxY; y++) {
                for (int z = box.minZ; z <= box.maxZ; z++) {
                    this.yard.put(x, y, z, Blocks.OAK_PLANKS);
                }
            }
        }
    }

    private static SwarmTask build(final SwarmBox area, final SwarmBox... off) {
        return SwarmTask.build("w", "house.schem", CORNER, area, null, List.of(off));
    }

    /**
     * The plan is read on another thread
     */
    private static void await(final BooleanSupplier what) {
        final long until = System.nanoTime() + 20_000_000_000L;
        while (!what.getAsBoolean()) {
            assertTrue("takes too long", System.nanoTime() < until);
            try {
                Thread.sleep(1);
            } catch (final InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private SwarmWork.Progress start(final SwarmTask task) {
        assertNull(this.ground.begin(task));
        final SwarmWork.Progress[] progress = new SwarmWork.Progress[1];
        await(() -> {
            this.ground.tick();
            progress[0] = this.ground.look(task);
            return progress[0].counted;
        });
        return progress[0];
    }

    private void wait(final int ticks) {
        for (int i = 0; i < ticks; i++) {
            this.ground.tick();
        }
    }

    private PathingCommand builderTick(final boolean calcFailed) {
        return this.builder.onTick(calcFailed, true);
    }

    @Test
    public void buildsOnlyItsPart() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 64));
        final SwarmTask task = build(LEFT, RIGHT);
        SwarmWork.Progress progress = this.start(task);
        assertEquals(Map.of("oak_planks", 24), progress.need);
        assertEquals(24, progress.left);
        assertFalse(progress.done || progress.noWay || progress.gaveUp);
        assertTrue(this.ground.isWorking());
        assertTrue(this.builder.isActive());
        final PathingCommand command = this.builderTick(false);
        assertNotNull(command.goal);
        for (int x = -2; x < 8; x++) {
            for (int z = -2; z < 6; z++) {
                assertFalse("nothing to do at " + x + " " + z, x > 3 && command.goal.isInGoal(x, 64, z));
            }
        }
        this.fill(LEFT);
        assertNull("done, though the rest of the house isn't there", this.builderTick(false));
        assertFalse(this.builder.isActive());
        this.ground.look(task);
        progress = this.ground.look(task);
        assertTrue(progress.done);
        assertEquals(Map.of(), progress.need);
        assertFalse("nobody pushed it aside", this.ground.wasPushedAside());
        this.ground.drop();
        assertTrue(this.ground.quiet());
        assertFalse(this.ground.isWorking());
        assertNull(this.ground.limits());
        assertEquals("nobody asked it to chat", List.of(), this.yard.chat);
    }

    @Test
    public void goesAboutAPartInItsOwnWay() {
        this.yard.set(this.yard.settings.buildInLayers, true);
        this.yard.set(this.yard.settings.buildRepeat, new Vec3i(4, 0, 0));
        this.yard.set(this.yard.settings.buildRepeatCount, 2);
        this.fill(LEFT);
        this.yard.put(0, 66, 0, Blocks.AIR);
        this.yard.put(1, 66, 3, Blocks.DIRT);
        this.start(build(LEFT));
        assertEquals(Optional.empty(), this.builder.getMinLayer());
        assertNotNull(this.builderTick(false));
        this.fill(LEFT);
        assertNull("once", this.builderTick(false));
        assertEquals(List.of(), this.yard.chat);
        // and a player's build is what it was
        this.builder.build("house", new StaticSchematic(planks()), new Vec3i(0, 64, 0));
        assertTrue(this.builder.getMinLayer().isPresent());
        assertNotNull(this.builderTick(false));
        assertTrue(this.yard.chat.size() > 0);
    }

    /**
     * It carries more than fits in the hotbar. With allowInventory off, it would never get to it
     */
    @Test
    public void takesBlocksOutOfItsInventory() {
        final BlockState[][][] one = new BlockState[1][1][1];
        one[0][0][0] = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.file("one.schem", one);
        this.yard.put(6, 64, 6, Blocks.STONE);
        this.yard.stand(6, 65, 6); // the block is next to that, with nothing around it to place it against yet
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_PLANKS, 1));
        for (int slot = 0; slot < 9; slot++) {
            this.yard.inventory.getNonEquipmentItems().set(slot, new ItemStack(slot == 3 ? Items.FIREWORK_ROCKET : Items.STICK, 1));
        }
        for (int time = 0; time < 50; time++) { // it takes any slot
            this.builder.dropPart();
            this.start(SwarmTask.build("w", "one.schem", new int[]{7, 65, 7}, new SwarmBox(7, 65, 7, 7, 65, 7), null, List.of()));
            assertEquals(PathingCommandType.REQUEST_PAUSE, this.builderTick(false).commandType);
            final int[] move = (int[]) TestBaritone.get(InventoryBehavior.class, this.yard.baritone.getInventoryBehavior(), "lastTickRequestedMove");
            assertEquals(20, move[0]);
            assertTrue("a slot with nothing it needs, not " + move[1], move[1] != 3);
        }
        assertFalse(this.builder.isPaused());
    }

    /**
     * In a corner of what somebody else built there was no way up, and it dug one through the walls
     */
    @Test
    public void mayClimbInWhatStaysFreeInAPartOfSomebodyElse() {
        this.fill(LEFT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        final SwarmTask all = build(LEFT);
        final BlockState air = Blocks.AIR.defaultBlockState();
        for (final boolean leave : new boolean[]{false, true}) {
            this.builder.dropPart();
            this.start(SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(new SwarmBox(2, 64, 0, 3, 65, 3), new SwarmBox(4, 64, 0, 5, 66, 3)), leave, List.of()));
            final CalculationContext context = new CalculationContext(this.yard.baritone);
            assertEquals(!leave, context.costOfPlacingAt(4, 64, 0, air) == COST_INF);
            assertEquals("there it puts a wall", COST_INF, context.costOfPlacingAt(2, 64, 0, air), 0);
            assertEquals("and there somebody will", leave, context.costOfPlacingAt(2, 66, 0, air) == COST_INF);
            assertEquals("nobody else gets up there on a pillar", leave, context.pillarPenalty > 0);
        }
    }

    /**
     * Each knew only its own steps, and alone those are no stairs
     */
    @Test
    public void takesAwayWhatOthersHaveClimbedOnWhenItIsToldWhere() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.put(4, 65, 1, Blocks.OAK_PLANKS);
        this.yard.stand(12, 64, 12);
        final SwarmTask all = build(LEFT);
        for (final boolean told : new boolean[]{false, true}) {
            final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), false, told ? List.of(new int[]{4, 64, 1}, new int[]{4, 65, 1}, new int[]{0, 64, 0}) : List.of());
            this.start(task);
            for (int i = 0; i < 3; i++) {
                this.ground.look(task);
            }
            assertEquals("the dirt and the planks of somebody who had no dirt left, not the wall", told ? 2 : 0, this.ground.look(task).extra);
            assertEquals("down through a hatch", told ? 4 : 3, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        }
    }

    /**
     * It was sent for everybody's steps, put up new ones to get there, and was sent again. The new ones stood there in the end
     */
    @Test
    public void knowsItsNewStepsWhenItIsToldAgain() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.stand(12, 64, 12);
        final SwarmTask all = build(LEFT);
        int extra = 1;
        for (int z = 2; z < 4; z++) {
            final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), false, List.of(new int[]{4, 64, 1}));
            this.start(task);
            for (int i = 0; i < 3; i++) {
                this.ground.look(task);
            }
            assertEquals(extra++, this.ground.look(task).extra);
            this.ground.isPlacing(new BlockPos(4, 64, z), new ItemStack(Items.DIRT));
            this.yard.put(4, 64, z, Blocks.DIRT);
        }
    }

    @Test
    public void leavesOthersAlone() {
        this.fill(new SwarmBox(0, 64, 0, 3, 66, 3));
        this.yard.put(0, 64, 0, Blocks.AIR);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.start(build(LEFT, new SwarmBox(8, 64, 0, 9, 66, 9)));
        final BlockState air = Blocks.AIR.defaultBlockState();
        final BlockState stone = Blocks.STONE.defaultBlockState();
        CalculationContext context = new CalculationContext(this.yard.baritone);
        assertEquals("somebody works there", COST_INF, context.costOfPlacingAt(8, 64, 0, air), 0);
        assertEquals(COST_INF, context.breakCostMultiplierAt(8, 64, 0, stone), 0);
        assertTrue(context.isPossiblyProtected(8, 64, 0));
        assertTrue("near its part", context.costOfPlacingAt(4, 64, 0, air) < COST_INF);
        assertEquals("nobody would take that away again", COST_INF, context.costOfPlacingAt(6, 64, 0, air), 0);
        assertTrue(context.breakCostMultiplierAt(6, 64, 0, stone) < COST_INF);

        // no way. and then no way that leaves the house alone either
        final SwarmTask task = build(LEFT, new SwarmBox(8, 64, 0, 9, 66, 9));
        this.builderTick(true);
        assertFalse(this.ground.look(task).noWay);
        this.builderTick(true);
        assertFalse(this.ground.look(task).noWay);
        context = new CalculationContext(this.yard.baritone);
        assertTrue("so it may go further away", context.costOfPlacingAt(6, 64, 0, air) < COST_INF);
        assertEquals("others are others", COST_INF, context.costOfPlacingAt(8, 64, 0, air), 0);
        this.builderTick(true);
        assertTrue(this.ground.look(task).noWay);
        // it got on, so the next one starts the careful way again
        this.yard.put(0, 64, 0, Blocks.OAK_PLANKS);
        this.yard.put(0, 66, 0, Blocks.AIR);
        this.yard.put(0, 66, 1, Blocks.AIR);
        this.ground.look(task);
        this.ground.look(task);
        this.yard.put(0, 66, 1, Blocks.OAK_PLANKS);
        this.yard.put(0, 66, 0, Blocks.OAK_PLANKS);
        this.ground.look(task);
        this.ground.look(task);
        assertEquals(COST_INF, new CalculationContext(this.yard.baritone).costOfPlacingAt(6, 64, 0, air), 0);

        // for a walk past it, the house is nothing to dig through
        this.ground.drop();
        this.ground.quiet();
        assertFalse(new CalculationContext(this.yard.baritone).isPossiblyProtected(8, 64, 0));
        final SwarmTask go = SwarmTask.go("g", new int[]{0, 64, 12}, 2);
        assertNull(this.ground.begin(go));
        context = new CalculationContext(this.yard.baritone);
        assertEquals(COST_INF, context.breakCostMultiplierAt(1, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        assertTrue("that's no part of it", context.breakCostMultiplierAt(1, 64, 1, Blocks.DIRT.defaultBlockState()) < COST_INF);
        assertTrue(context.breakCostMultiplierAt(9, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()) < COST_INF);
        // unless it has walled itself in
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        assertTrue(this.walk.isActive());
        context = new CalculationContext(this.yard.baritone);
        assertTrue(context.breakCostMultiplierAt(1, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()) < COST_INF);
        this.walk.onTick(true, true);
        assertFalse("that search may have begun before it was allowed to", this.ground.look(go).noWay);
        this.wait(40);
        this.walk.onTick(true, true);
        assertTrue(this.ground.look(go).noWay);
    }

    /**
     * It went down through the hole in the roof, as from in there too it was near enough to what it had climbed on outside. It
     * had to climb out again, and what it climbed on there was left lying in a house without a door
     */
    @Test
    public void takesDownWhatStandsOutsideFromOutside() {
        final BlockState[][][] box = new BlockState[4][4][4];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                for (int y = 0; y < 4; y++) {
                    final boolean inside = x % 3 != 0 && z % 3 != 0 && y % 3 != 0;
                    box[x][z][y] = (inside ? Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    if (!inside && !(x == 1 && z == 1 && y == 3)) {
                        this.yard.put(4 + x, 64 + y, 4 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("box.schem", box);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(12, 64, 12);
        final SwarmTask floor = SwarmTask.build("w", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 64, 4, 7, 64, 7), null, List.of());
        this.start(floor);
        this.ground.isPlacing(new BlockPos(5, 65, 3), new ItemStack(Items.DIRT));
        this.yard.put(5, 65, 3, Blocks.DIRT);
        this.ground.drop();
        this.ground.quiet();
        this.start(floor);
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertNotNull(command.goal);
        assertTrue(command.goal.isInGoal(5, 64, 2));
        assertFalse("not from in there", command.goal.isInGoal(5, 65, 5));
    }

    /**
     * One step that can't go hid from them that they got on with the others, so they put up new ones after 20 seconds
     */
    @Test
    public void getsOnWithTheOtherStepsWhenOneCanNotGo() {
        this.fill(new SwarmBox(0, 64, 0, 1, 66, 3));
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.yard.stand(12, 64, 12);
        final SwarmTask part = build(LEFT);
        this.start(part);
        for (final BlockPos step : new BlockPos[]{new BlockPos(1, 66, 4), new BlockPos(1, 66, 5), new BlockPos(1, 66, 6), new BlockPos(4, 67, 0)}) {
            this.ground.isPlacing(step, new ItemStack(Items.DIRT));
            this.yard.put(step.getX(), step.getY(), step.getZ(), Blocks.DIRT);
        }
        this.ground.drop();
        this.ground.quiet();
        this.start(part);
        for (int tick = 1; tick <= 650; tick++) {
            this.builderTick(false);
            if (tick % 300 == 0) {
                this.yard.put(1, 66, 7 - tick / 300, Blocks.AIR);
            }
            assertFalse("after " + tick, (Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "footingInVain"));
        }
    }

    /**
     * On a roof with a bridge that goes out from it. If he took what is next to him first, he couldn't get at the rest
     */
    @Test
    public void takesAwayABridgeFromTheFarEnd() {
        this.fill(new SwarmBox(0, 64, 0, 1, 66, 3));
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        final SwarmTask part = build(LEFT);
        this.start(part);
        for (int z = 4; z <= 6; z++) {
            this.ground.isPlacing(new BlockPos(1, 66, z), new ItemStack(Items.DIRT));
            this.yard.put(1, 66, z, Blocks.DIRT);
        }
        this.yard.stand(12, 64, 12);
        this.ground.drop();
        this.ground.quiet();
        assertEquals(3, this.start(part).left);
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertEquals("nothing new to climb on", COST_INF, ((PathingCommandContext) command).desiredCalcContext.costOfPlacingAt(2, 66, 5, Blocks.AIR.defaultBlockState()), 0);
        assertTrue("" + command.goal, command.goal.isInGoal(1, 67, 5));
    }

    /**
     * It dug a way in from below to a step in the middle of a heap, through the ground
     */
    @Test
    public void digsTheGroundBesideTheHouseLastOfAll() {
        final BlockState stone = Blocks.STONE.defaultBlockState();
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        this.fill(new SwarmBox(0, 64, 0, 3, 66, 3));
        this.yard.put(0, 64, 0, Blocks.AIR);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 64));
        this.yard.stand(12, 64, 12);
        final SwarmTask task = build(LEFT);
        this.start(task);
        final CalculationContext before = (CalculationContext) ((PathingCommandContext) this.builderTick(false)).desiredCalcContext;
        assertEquals(COST_INF, before.breakCostMultiplierAt(1, 62, 1, stone), 0);
        assertEquals(1, before.breakCostMultiplierAt(1, 62, 15, stone), 0);
        this.builderTick(true);
        final CalculationContext then = (CalculationContext) ((PathingCommandContext) this.builderTick(false)).desiredCalcContext;
        assertTrue(then.breakCostMultiplierAt(1, 62, 1, stone) < COST_INF);
        assertTrue("a block of the house is put back", then.breakCostMultiplierAt(1, 64, 1, planks) < then.breakCostMultiplierAt(1, 62, 1, stone));

        this.ground.drop();
        this.ground.quiet();
        final SwarmTask go = SwarmTask.go("g", new int[]{0, 64, 12}, 2);
        assertNull(this.ground.begin(go));
        assertEquals(COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(1, 62, 1, stone), 0);
        this.walk.onTick(true, true);
        this.ground.look(go);
        final CalculationContext out = new CalculationContext(this.yard.baritone);
        assertTrue(out.breakCostMultiplierAt(1, 62, 1, stone) < COST_INF);
        assertTrue(out.breakCostMultiplierAt(1, 64, 1, planks) < out.breakCostMultiplierAt(1, 62, 1, stone));
    }

    @Test
    public void aBotInNoSwarmHasNoLimits() {
        assertNull(this.yard.baritone.getSwarmProcess().limits());
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        final CalculationContext context = new CalculationContext(this.yard.baritone);
        assertTrue(context.costOfPlacingAt(6, 64, 0, Blocks.AIR.defaultBlockState()) < COST_INF);
        assertEquals(1, context.breakCostMultiplierAt(1, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);
    }

    @Test
    public void walks() {
        final SwarmTask go = SwarmTask.go("g", new int[]{5, 64, 15}, 3);
        assertNull(this.ground.begin(go));
        assertEquals(7, this.ground.look(go).away, 1e-9);
        assertFalse(this.ground.look(go).done);
        final PathingCommand command = this.walk.onTick(false, true);
        assertTrue(command.goal.isInGoal(8, 64, 15));
        assertTrue("on a hill", command.goal.isInGoal(5, 69, 15));
        assertFalse(command.goal.isInGoal(5, 71, 15));
        assertFalse(command.goal.isInGoal(9, 64, 15));
        this.yard.stand(7, 64, 14);
        this.walk.onTick(false, true);
        assertFalse(this.walk.isActive());
        assertTrue(this.ground.look(go).done);
        assertFalse(this.ground.wasPushedAside());
    }

    /**
     * Whoever had nothing left to build went to stand in the house next door, through its wall
     */
    @Test
    public void makesRoomWithoutBreakingAnything() {
        this.yard.stand(1, 64, 1);
        final SwarmTask go = SwarmTask.go("g", new int[]{9, 64, 1}, 1, SwarmTask.HILL, true, new SwarmBox(-3, 60, -2, 6, 70, 9));
        assertNull(this.ground.begin(go));
        assertEquals(COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(5, 63, 1, Blocks.DIRT.defaultBlockState()), 0);
        this.ground.isPlacing(new BlockPos(5, 63, 2), new ItemStack(Items.DIRT));
        final CalculationContext context = new CalculationContext(this.yard.baritone);
        assertEquals(COST_INF, context.costOfPlacingAt(5, 65, 1, Blocks.AIR.defaultBlockState()), 0);
        assertEquals(COST_INF, context.breakCostMultiplierAt(5, 63, 1, Blocks.DIRT.defaultBlockState()), 0);
        assertEquals("what it stood on itself", 1, context.breakCostMultiplierAt(5, 63, 2, Blocks.DIRT.defaultBlockState()), 0);
        final Goal out = this.walk.onTick(false, true).goal;
        assertFalse(out.isInGoal(6, 64, 1));
        assertTrue("whichever side", out.isInGoal(7, 64, 1) && out.isInGoal(1, 64, -3) && out.isInGoal(-4, 66, 1));
        assertTrue("north is nearest", out.heuristic(1, 64, 0) < out.heuristic(1, 64, 1) && out.heuristic(2, 64, 1) == out.heuristic(1, 64, 1));
        this.wait(40);
        this.walk.onTick(true, true);
        assertTrue(this.ground.look(go).noWay);

        // out of what it has built itself it may climb, and nobody's house is in there
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.start(build(LEFT));
        assertNull(this.ground.begin(SwarmTask.go("i", new int[]{9, 64, 1}, 1, SwarmTask.HILL, true, new SwarmBox(-3, 60, -2, 6, 70, 9))));
        final CalculationContext inside = new CalculationContext(this.yard.baritone);
        assertTrue(inside.costOfPlacingAt(1, 65, 1, Blocks.AIR.defaultBlockState()) < COST_INF);
        assertEquals(COST_INF, inside.costOfPlacingAt(20, 65, 1, Blocks.AIR.defaultBlockState()), 0);
        assertEquals(COST_INF, inside.breakCostMultiplierAt(1, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);

        final SwarmTask hard = SwarmTask.go("h", new int[]{9, 64, 1}, 1);
        assertNull(this.ground.begin(hard));
        this.walk.onTick(true, true);
        assertFalse("there it may dig", this.ground.look(hard).noWay);
    }

    /**
     * With nothing to put under its feet it dug itself out of the roof it had just helped to finish, and nobody looked there again
     */
    @Test
    public void jumpsOffARoofBeforeItDigsAHoleInIt() {
        this.fill(LEFT);
        this.start(build(LEFT));
        this.yard.stand(1, 67, 1);
        final SwarmTask near = SwarmTask.go("n", new int[]{9, 64, 1}, 1);
        assertNull(this.ground.begin(near));
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(near).noWay);
        assertEquals("three down is what it does anyway", 3, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);

        this.yard.put(1, 67, 1, Blocks.OAK_PLANKS);
        this.yard.stand(1, 68, 1);
        final SwarmTask go = SwarmTask.go("g", new int[]{9, 64, 1}, 1);
        assertNull(this.ground.begin(go));
        CalculationContext context = new CalculationContext(this.yard.baritone);
        assertEquals(3, context.maxFallHeightNoWater);
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        context = new CalculationContext(this.yard.baritone);
        assertEquals(7, context.maxFallHeightNoWater);
        assertEquals(COST_INF, context.breakCostMultiplierAt(1, 66, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        this.yard.health(13);
        assertEquals("one more like that and one more", 3, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.health(20);
        this.wait(40);
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        context = new CalculationContext(this.yard.baritone);
        assertEquals("unless there's no other way", 1, context.breakCostMultiplierAt(1, 66, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        this.walk.onTick(true, true);
        assertFalse("that search may have begun before it was allowed to", this.ground.look(go).noWay);
        this.wait(40);
        this.walk.onTick(true, true);
        assertTrue(this.ground.look(go).noWay);
    }

    /**
     * On the last of a pile of steps high up, with nothing left to climb down on. It only looked as far down as that pile went
     */
    @Test
    public void jumpsOffTheLastOfAPile() {
        this.fill(LEFT);
        this.yard.put(1, 67, 5, Blocks.DIRT);
        this.yard.stand(1, 68, 5);
        this.start(build(new SwarmBox(0, 67, 4, 2, 67, 6)));
        assertEquals(3, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        assertTrue(this.ground.jumpsDownFirst());
        assertEquals(7, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
    }

    /**
     * Without any dirt it stood on a single step outside a keep, fifteen up, until the time was over. It had 350 bricks with it
     */
    @Test
    public void climbsOnWhatItBuildsWithWhenItHasNothingElse() {
        this.fill(LEFT);
        this.start(build(LEFT));
        this.yard.put(5, 78, 1, Blocks.DIRT);
        this.yard.stand(5, 79, 1);
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_PLANKS, 9));
        final SwarmTask go = SwarmTask.go("g", new int[]{9, 64, 1}, 1);
        assertNull(this.ground.begin(go));
        for (int i = 0; i < 2; i++) {
            this.walk.onTick(true, true);
            assertFalse(this.ground.look(go).noWay);
            assertFalse("it jumps or digs first", new CalculationContext(this.yard.baritone).hasThrowaway);
            this.wait(40);
        }
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        assertTrue(new CalculationContext(this.yard.baritone).hasThrowaway);
        this.ground.isPlacing(new BlockPos(4, 78, 1), new ItemStack(Items.OAK_PLANKS));
        this.yard.put(4, 78, 1, Blocks.OAK_PLANKS);
        this.wait(40);
        this.walk.onTick(true, true);
        assertTrue(this.ground.look(go).noWay);

        assertNull(this.ground.begin(build(LEFT)));
        assertFalse("only then", new CalculationContext(this.yard.baritone).hasThrowaway);
        final SwarmPlan plan = new SwarmPlan(new StaticSchematic(planks()), CORNER, LEFT, Set.of(BlockPos.asLong(4, 68, 1), BlockPos.asLong(4, 67, 1)));
        plan.borrows(Set.of(BlockPos.asLong(4, 68, 1)));
        assertTrue("and whoever clears up takes it away", plan.isInTheWay(4, 68, 1, Blocks.OAK_PLANKS.defaultBlockState()));
        assertFalse("but not what somebody else has put there since", plan.isInTheWay(4, 67, 1, Blocks.OAK_PLANKS.defaultBlockState()));
    }

    /**
     * From eleven up it found no way down for forty seconds, and then dug one through the roof
     */
    @Test
    public void jumpsOffAHighRoofWhenItIsWellEnoughForThat() {
        this.fill(LEFT);
        this.start(build(LEFT));
        this.yard.put(1, 74, 1, Blocks.OAK_PLANKS);
        this.yard.stand(1, 75, 1);
        final SwarmTask go = SwarmTask.go("g", new int[]{9, 64, 1}, 1, SwarmTask.HILL, true, null);
        assertNull(this.ground.begin(go));
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        assertEquals(11, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.health(17);
        assertEquals("less than five hearts would be left", 7, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.health(13);
        assertEquals(3, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        assertEquals(13, SwarmGround.jump(13, 20, false));
        assertEquals("there may be two jumps on the way down from there", 7, SwarmGround.jump(14, 20, false));
        assertEquals(7, SwarmGround.jump(5, 20, false));
        assertEquals(7, SwarmGround.jump(8, 14, false));
    }

    /**
     * It stood on a log fourteen up on the outside of a keep, with nothing left to climb on, until the others gave up too
     */
    @Test
    public void jumpsFromWhereItWouldStandForGood() throws Exception {
        this.fill(LEFT);
        this.yard.put(1, 77, 1, Blocks.OAK_LOG);
        this.yard.stand(1, 78, 1);
        final SwarmTask task = build(LEFT);
        this.start(task);
        final Method hopeless = SwarmGround.class.getDeclaredMethod("isHopeless", SwarmTask.class);
        hopeless.setAccessible(true);
        int asked = 0;
        while (!(Boolean) hopeless.invoke(this.ground, task)) {
            assertTrue("never says so", ++asked < 9);
        }
        assertEquals(14, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.health(16);
        assertEquals("less than three hearts would be left", 7, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.health(20);
        this.yard.put(1, 75, 1, Blocks.OAK_LOG); // it gets down there by itself
        this.start(task);
        asked = 0;
        while (!(Boolean) hopeless.invoke(this.ground, task)) {
            assertTrue("never says so", ++asked < 9);
        }
        assertEquals(7, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
    }

    /**
     * It had been higher up when it was allowed to jump, and further down it wasn't asked again
     */
    @Test
    public void jumpsAllTheWayOnceItIsLowEnough() {
        this.fill(LEFT);
        this.start(build(LEFT));
        this.yard.put(1, 77, 1, Blocks.OAK_PLANKS);
        this.yard.stand(1, 78, 1);
        final SwarmTask go = SwarmTask.go("g", new int[]{9, 64, 1}, 1, SwarmTask.HILL, true, null);
        assertNull(this.ground.begin(go));
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        assertEquals("fourteen is too much", 7, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
        this.yard.put(1, 74, 1, Blocks.OAK_PLANKS);
        this.yard.stand(1, 75, 1);
        this.wait(40);
        this.walk.onTick(true, true);
        assertFalse(this.ground.look(go).noWay);
        assertEquals(11, new CalculationContext(this.yard.baritone).maxFallHeightNoWater);
    }

    @Test
    public void itsPlayerComesFirst() {
        this.start(build(LEFT));
        this.builder.build("mine", new StaticSchematic(planks()), new Vec3i(8, 64, 8));
        assertTrue(this.ground.wasPushedAside());
        this.ground.forget();
        assertTrue("the player's build goes on", this.builder.isActive());
        assertFalse(this.ground.isWorking());
        // back in the swarm
        this.builder.onLostControl();
        assertNull(this.ground.begin(SwarmTask.go("g", new int[]{0, 64, 12}, 2)));
        assertFalse("that was another time", this.ground.wasPushedAside());
        this.walk.onLostControl();
        assertTrue(this.ground.wasPushedAside());
        this.ground.forget();
        this.start(build(LEFT));
        assertFalse(this.ground.wasPushedAside());
        this.builder.onLostControl();
        assertTrue(this.ground.wasPushedAside());
    }

    @Test
    public void goesOnWhenTheBuilderThoughtItWasDone() {
        this.fill(LEFT);
        final SwarmTask task = build(LEFT);
        this.start(task);
        assertNull(this.builderTick(false));
        this.yard.put(0, 65, 0, Blocks.AIR); // the server says that this one never was
        for (int tick = 0; tick < 30; tick++) {
            this.ground.look(task);
        }
        assertTrue(this.builder.isActive());
        assertFalse(this.ground.look(task).done);
    }

    @Test
    public void seesWhoIsInTheWay() {
        this.fill(LEFT);
        this.yard.put(1, 64, 2, Blocks.AIR);
        this.yard.put(1, 65, 2, Blocks.AIR);
        this.yard.stand(4, 64, 2);
        this.yard.someoneAt("Alpha", 6.5, 64, 2.5);
        SwarmWork.Progress progress = this.start(build(LEFT));
        assertNull(progress.inTheWay);
        this.yard.someoneAt("Bravo", 1.5, 64, 2.5);
        assertNull("it has nothing to put there anyway", this.ground.look(build(LEFT)).inTheWay);
        this.yard.inventory.getNonEquipmentItems().set(12, new ItemStack(Items.OAK_PLANKS, 1));
        this.ground.tick();
        progress = this.ground.look(build(LEFT));
        assertEquals("Bravo", progress.inTheWay);
        assertArrayEquals(new int[]{1, 64, 2}, progress.inTheWayAt);
    }

    @Test
    public void seesWhoSitsOnAStep() {
        final BlockState[][][] yard = new BlockState[10][10][4];
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                for (int y = 0; y < 4; y++) {
                    yard[x][z][y] = (y == 0 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                }
                this.yard.put(5 + x, 64, 5 + z, Blocks.OAK_PLANKS);
            }
        }
        this.yard.file("yard.schem", yard);
        this.yard.put(7, 65, 5, Blocks.DIRT);
        this.yard.stand(5, 65, 5);
        this.yard.someoneAt("Alpha", 7.5, 66, 5.5);
        final SwarmTask task = SwarmTask.build("a", "yard.schem", new int[]{5, 64, 5}, new SwarmBox(4, 64, 4, 15, 68, 15), null, List.of());
        assertNull("it has only just come", this.start(task).inTheWay);
        TestBaritone.set(BuilderProcess.class, this.builder, "ticksWithoutPath", 100);
        this.ground.tick();
        final SwarmWork.Progress progress = this.ground.look(task);
        assertEquals("Alpha", progress.inTheWay);
        assertArrayEquals(new int[]{7, 65, 5}, progress.inTheWayAt);
    }

    /**
     * It went up in the loft to the last hole in a roof, and out through that, and closed it from above with its steps still in there. Then it had
     * the roof open again for those
     */
    @Test
    public void goesUpOnTheOutsideForAHoleThatItClosesFromThere() throws ReflectiveOperationException {
        this.castle(12);
        this.yard.put(8, 66, 5, Blocks.AIR);
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8})));
        this.builderTick(false);
        final BlockState air = Blocks.AIR.defaultBlockState();
        for (final boolean out : new boolean[]{true, false}) {
            final Class<?> type = Class.forName("baritone.process.BuilderProcess$WayIn");
            final Object way = TestBaritone.allocate(type);
            TestBaritone.set(type, way, "pos", new BetterBlockPos(8, 66, 5));
            TestBaritone.set(type, way, "stand", new BetterBlockPos(8, 66, out ? 4 : 6));
            TestBaritone.set(type, way, "against", Direction.DOWN);
            TestBaritone.set(type, way, "takeOut", Set.of());
            TestBaritone.set(BuilderProcess.class, this.builder, "wayIn", way);
            TestBaritone.set(BuilderProcess.class, this.builder, "takenOut", new LongOpenHashSet());
            final Method goes = BuilderProcess.class.getDeclaredMethod("goesIn", BuilderProcess.BuilderCalculationContext.class, boolean.class, boolean.class);
            goes.setAccessible(true);
            final CalculationContext walk = ((PathingCommandContext) goes.invoke(this.builder, this.builder.new BuilderCalculationContext(), false, true)).desiredCalcContext;
            final double outside = walk.costOfPlacingAt(8, 65, 3, air);
            final double inside = walk.costOfPlacingAt(8, 65, 7, air);
            assertTrue(out + " " + outside + " " + inside, out == outside + 100 < inside);
        }
    }

    /**
     * The lawn around the house counted as steps, since grass may have grown on those. Whoever stood on it was sent away, and the one on the step stayed
     */
    @Test
    public void seesNobodyOnTheGroundBesideTheBuild() {
        final BlockState[][][] tile = new BlockState[][][]{{{Blocks.OAK_PLANKS.defaultBlockState()}}};
        this.yard.file("tile.schem", tile);
        for (int x = 2; x < 8; x++) {
            for (int z = 2; z < 8; z++) {
                this.yard.put(x, 64, z, Blocks.GRASS_BLOCK);
            }
        }
        this.yard.put(5, 64, 5, Blocks.OAK_PLANKS);
        this.yard.put(7, 65, 5, Blocks.DIRT);
        this.yard.stand(5, 65, 5);
        this.yard.someoneAt("Alpha", 4.5, 65, 4.5);
        final SwarmTask task = SwarmTask.build("a", "tile.schem", new int[]{5, 64, 5}, new SwarmBox(3, 64, 3, 7, 68, 7), null, List.of(), false, List.of(new int[]{7, 65, 5}));
        this.start(task);
        TestBaritone.set(BuilderProcess.class, this.builder, "ticksWithoutPath", 100);
        this.ground.tick();
        assertNull(this.ground.look(task).inTheWay);
        this.yard.someoneAt("Bravo", 7.5, 66, 5.5);
        this.ground.tick();
        assertEquals("Bravo", this.ground.look(task).inTheWay);
    }

    /**
     * One couldn't get on from its last step, and the next one came up to the same place
     */
    @Test
    public void seesWhoStandsWhereItPutsItsStep() {
        this.fill(LEFT);
        this.yard.put(1, 65, 2, Blocks.AIR);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(4, 64, 2);
        this.yard.someoneAt("Alpha", 4.7, 64, 2.5);
        final SwarmTask task = build(LEFT);
        assertNull(this.start(task).inTheWay);
        final List<IMovement> up = List.of(TestBaritone.allocate(MovementPillar.class));
        final PathExecutor path = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathExecutor.class, path, "path", Proxy.newProxyInstance(IPath.class.getClassLoader(), new Class<?>[]{IPath.class}, (proxy, method, args) -> method.getName().equals("movements") ? up : List.of()));
        TestBaritone.set(PathExecutor.class, path, "toPlace", new HashSet<>());
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", path);
        assertNull("it may just be passing", this.ground.look(task).inTheWay);
        TestBaritone.set(SwarmGround.class, this.ground, "standsSince", -100);
        final SwarmWork.Progress progress = this.ground.look(task);
        assertEquals("Alpha", progress.inTheWay);
        assertArrayEquals(new int[]{4, 64, 2}, progress.inTheWayAt);
    }

    private int builds;

    private PathingCommand buildOne(final BlockState state) {
        final BlockState[][][] one = new BlockState[1][1][1];
        one[0][0][0] = state;
        final String file = "one-" + this.builds++ + ".schem"; // written over within a millisecond, it would look like the same file
        this.yard.file(file, one);
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("w", file, new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 64, 8), null, List.of()));
        return this.builderTick(false);
    }

    /**
     * Stairs go up away from whoever places them, whichever way somebody looks right now
     */
    @Test
    public void standsWhereABlockGetsItsRightWayRound() {
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_STAIRS, 1));
        for (final Direction facing : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            final PathingCommand command = this.buildOne(Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, facing));
            assertNotNull(facing + ": it gives up", command.goal);
            assertFalse(this.builder.isPaused());
            final BlockPos before = new BlockPos(8, 64, 8).relative(facing.getOpposite(), 2);
            final BlockPos behind = new BlockPos(8, 64, 8).relative(facing, 2);
            assertTrue("" + facing, command.goal.isInGoal(before.getX(), 64, before.getZ()));
            assertFalse("" + facing, command.goal.isInGoal(behind.getX(), 64, behind.getZ()));
            this.ground.drop();
            this.ground.quiet();
        }
    }

    /**
     * Every two seconds it forgot where to stand, and until it had worked that out again it set off for somewhere else. And
     * where there was no way after all it stood for ever, or went to and fro between two such places
     */
    @Test
    public void staysWithAPlaceToStandUntilThatIsNoGood() throws ReflectiveOperationException {
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_STAIRS, 1));
        PathingCommand command = this.buildOne(Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        final BetterBlockPos stand = new BetterBlockPos(8, 64, 10);
        for (int tick = 0; tick < 100; tick++) {
            assertTrue("tick " + tick, command.goal.isInGoal(stand.x, stand.y, stand.z));
            command = this.builderTick(false);
        }
        final Method notFrom = Arrays.stream(BuilderProcess.class.getDeclaredMethods()).filter(method -> method.getName().equals("notFrom")).findFirst().get();
        notFrom.setAccessible(true);
        notFrom.invoke(this.builder, ((PathingCommandContext) command).desiredCalcContext, stand);
        for (int tick = 0; tick < 100; tick++) {
            command = this.builderTick(false);
            assertNotNull("there are others", command.goal);
            assertFalse("tick " + tick, command.goal.isInGoal(stand.x, stand.y, stand.z));
        }
    }

    /**
     * Two of them stood below the same hole in a ceiling, each where it can't be filled from, and each waited for the other to get out
     * of the way. In a keep that took more than a minute
     */
    @Test
    public void waitsForSomebodyBesideItOnlyForAWhile() throws ReflectiveOperationException {
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.STONE, 1));
        PathingCommand command = this.buildOne(Blocks.STONE.defaultBlockState());
        final BetterBlockPos stand = new BetterBlockPos(7, 64, 8);
        this.yard.someoneInTheWayAt("Alpha", 8.5, 64, 6.5);
        final Method notFrom = Arrays.stream(BuilderProcess.class.getDeclaredMethods()).filter(method -> method.getName().equals("notFrom")).findFirst().get();
        notFrom.setAccessible(true);
        for (int wait = 0; wait < 5; wait++) {
            assertTrue("who is there may go on: " + command.goal, command.goal.isInGoal(stand.x, stand.y, stand.z));
            notFrom.invoke(this.builder, ((PathingCommandContext) command).desiredCalcContext, stand);
            command = this.builderTick(false);
        }
        assertFalse("nobody goes: " + command.goal, command.goal.isInGoal(stand.x, stand.y, stand.z));
        assertTrue("from another side: " + command.goal, command.goal.isInGoal(9, 64, 8));
    }

    private static BlockState slab(final SlabType type) {
        return Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, type);
    }

    /**
     * In the middle of a roof there is nothing beside a slab but other slabs. They can be clicked on as well as a full block
     */
    @Test
    public void aSlabBetweenSlabsHasAPlaceToStand() {
        this.yard.put(8, 63, 8, Blocks.AIR);
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            this.yard.put(8 + side.getStepX(), 64, 8 + side.getStepZ(), slab(SlabType.TOP));
        }
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_SLAB, 1));
        final Goal goal = this.buildOne(slab(SlabType.TOP)).goal;
        assertNotNull(goal);
        assertTrue("from on top of them", goal.isInGoal(8, 65, 9) || goal.isInGoal(9, 65, 8) || goal.isInGoal(7, 65, 8) || goal.isInGoal(8, 65, 7));
    }

    /**
     * An upper slab on a wall that ends there has nothing at its side to click on, and on top of the wall it would be a lower
     * one. It stood there until its planner sent somebody else, who did the same
     */
    @Test
    public void putsSomethingBesideAnUpperSlabThatHasNothing() {
        this.yard.put(8, 63, 8, Blocks.STONE);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_SLAB, 1));
        PathingCommand command = this.buildOne(slab(SlabType.TOP));
        for (int tick = 0; tick < 5; tick++) {
            command = this.builderTick(false);
        }
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(8, 65, 9) && command.goal.isInGoal(7, 65, 8));
        assertFalse("" + command.goal, command.goal.isInGoal(8, 64, 9));
        this.yard.put(8, 64, 9, Blocks.DIRT);
        this.ground.isPlacing(new BlockPos(8, 64, 9), new ItemStack(Items.DIRT));
        this.yard.stand(8, 65, 9);
        for (int tick = 0; tick < 100; tick++) {
            this.yard.baritone.getInputOverrideHandler().clearAllKeys();
            command = this.builderTick(false);
            assertFalse("takes it out again", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT));
        }
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(8, 64, 7) || command.goal.isInGoal(7, 64, 7) || command.goal.isInGoal(8, 64, 6));
        this.yard.inventory.getNonEquipmentItems().set(1, ItemStack.EMPTY);
        command = this.builderTick(false);
        assertNull("" + command.goal, command.goal);
        this.yard.lookingAt = new BlockPos(8, 64, 9);
        this.builderTick(false);
        assertTrue("with none left it takes that away", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT));
    }

    /**
     * Once it had got out of a tower through its wall it took down what stood beside that, and not the few steps up to the tip, which was
     * all that was missing. From down there nobody found a way up any more
     */
    @Test
    public void keepsItsStepsAsLongAsThereIsAWayToWhatIsMissing() {
        final BlockState[][][] high = new BlockState[1][1][7];
        Arrays.fill(high[0][0], Blocks.STONE_BRICKS.defaultBlockState());
        this.yard.file("high.schem", high);
        for (int y = 64; y < 70; y++) {
            this.yard.put(8, y, 8, Blocks.STONE_BRICKS);
        }
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.STONE_BRICKS, 1));
        for (int y = 64; y < 67; y++) {
            this.yard.put(10, y, 8, Blocks.DIRT);
        }
        this.yard.stand(10, 67, 8);
        final SwarmBox all = new SwarmBox(6, 64, 6, 10, 72, 10);
        this.start(SwarmTask.build("w", "high.schem", new int[]{8, 64, 8}, all, null, List.of(), false, List.of(new int[]{10, 64, 8}, new int[]{10, 65, 8}, new int[]{10, 66, 8})));
        final Goal first = this.builderTick(false).goal;
        final Goal second = this.builderTick(true).goal;
        assertEquals("the same, but straight for it", 3 * first.heuristic(0, 64, 0), second.heuristic(0, 64, 0), 1e-6);
        String goal = this.builderTick(true).goal + "";
        assertFalse(goal, goal.contains("GoalBreak"));
        assertTrue(goal, goal.contains("GoalAdjacent"));
        goal = this.builderTick(true).goal + "";
        assertTrue("not even through a wall: " + goal, goal.contains("GoalBreak"));
    }

    /**
     * To a step on the outside of a round tower the search looked at all the land around, and then gave the way to what was nearest, inside
     * and up. From there it was no nearer, so it took its steps down again, for ten minutes
     */
    @Test
    public void looksStraightForTheLastOneWhenAWayEndsShortOfIt() {
        this.yard.put(8, 70, 8, Blocks.DIRT);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(4, 64, 8);
        this.yard.file("air.schem", new BlockState[][][]{{{Blocks.AIR.defaultBlockState()}}});
        this.start(SwarmTask.build("w", "air.schem", new int[]{8, 70, 8}, new SwarmBox(4, 64, 4, 12, 72, 12), null, List.of()));
        final Goal first = this.builderTick(false).goal;
        this.goes(first, new BetterBlockPos(7, 64, 8));
        final Goal second = this.builderTick(false).goal;
        assertEquals("straight for it", 3 * first.heuristic(0, 64, 0), second.heuristic(0, 64, 0), 1e-6);
        assertEquals("the old way says nothing about that", second, this.builderTick(false).goal);
        this.goes(second, new BetterBlockPos(8, 69, 7));
        assertEquals("that one gets there", second, this.builderTick(false).goal);
        this.yard.stand(7, 69, 8);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", null);
        PathingCommand command = this.builderTick(false);
        for (int i = 0; i < 5 && command.goal != null; i++) {
            command = this.builderTick(false);
        }
        assertNull("it digs: " + command.goal, command.goal);
        this.yard.stand(4, 64, 8);
        assertEquals("and doesn't look everywhere again after that", second, this.builderTick(false).goal);
    }

    /**
     * As long as there was another one in the rooms nothing was put on the outside of the walls, so there was no way to one that hung there
     */
    @Test
    public void goesUpOnTheOutsideForAStepThatHangsThere() {
        this.castle(12);
        final BetterBlockPos out = new BetterBlockPos(3, 72, 8);
        this.yard.put(out.x, out.y, out.z, Blocks.DIRT);
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{3, 72, 8}, new int[]{8, 66, 8})));
        final BlockState air = Blocks.AIR.defaultBlockState();
        PathingCommand command = this.builderTick(false);
        for (int i = 0; i < 10 && !this.mayClimbTo(command, 64); i++) {
            command = this.builderTick(true);
        }
        assertTrue("" + command.goal, (command.goal + "").contains("x=3,y=72"));
        final CalculationContext walk = ((PathingCommandContext) command).desiredCalcContext;
        for (int y = 64; y < 72; y++) {
            assertTrue("no way up at " + y, walk.costOfPlacingAt(3, y, 8, air) < COST_INF);
        }
        assertEquals("but not along the wall", COST_INF, walk.costOfPlacingAt(3, 72, 9, air), 0);
        assertEquals("nor further off", COST_INF, walk.costOfPlacingAt(3, 71, 11, air), 0);
        this.yard.put(8, 66, 8, air.getBlock());
        for (int i = 0; i < 10; i++) {
            command = this.builderTick(i == 5);
        }
        final CalculationContext last = ((PathingCommandContext) command).desiredCalcContext;
        // it went back in through the roof and out again for the one beside it, and each hole had to be closed
        assertEquals("only when it's the last one", 4 * last.costOfPlacingAt(3, 71, 8, air), last.costOfPlacingAt(3, 72, 9, air), 0);
        assertTrue("there may be something below it", last.costOfPlacingAt(3, 71, 9, air) < COST_INF);
        final CalculationContext builds = this.builder.new BuilderCalculationContext();
        assertEquals("for a hole it goes up in there", builds.costOfPlacingAt(3, 66, 11, air) + 40, builds.costOfPlacingAt(3, 71, 11, air), 0);
        assertTrue("" + builds.costOfPlacingAt(8, 65, 9, air), builds.costOfPlacingAt(8, 65, 9, air) < builds.costOfPlacingAt(3, 71, 11, air));
    }

    /**
     * From one of the last steps to the next four of them opened twenty places in the floors and walls of a keep within a minute, and somebody had to close each
     */
    @Test
    public void opensNoWallForAShortCutBetweenTheLastSteps() {
        this.castle(12);
        this.yard.stand(1, 64, 1);
        final BlockState wall = this.yard.world().getBlockState(new BlockPos(5, 66, 8));
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8})));
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", true); // there was no way without
        final List<Double> costs = new ArrayList<>();
        for (final boolean tidies : new boolean[]{false, true}) {
            TestBaritone.set(BuilderProcess.class, this.builder, "tidies", tidies);
            costs.add(this.builder.new BuilderCalculationContext().breakCostMultiplierAt(5, 66, 8, wall));
        }
        assertEquals("" + costs, 4 * costs.get(0), costs.get(1), 0);
    }

    /**
     * On its way out to a last step it went through the logs in the corner of a keep, and then nobody found a spot to put those back upright from
     */
    @Test
    public void goesThroughStoneRatherThanThroughALog() {
        final BlockState log = Blocks.OAK_LOG.defaultBlockState();
        final BlockState[][][] tower = new BlockState[4][4][3];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                final boolean corner = x % 3 == 0 && z % 3 == 0;
                Arrays.fill(tower[x][z], corner ? log : x % 3 == 0 || z % 3 == 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                for (int y = 0; y < 3; y++) {
                    this.yard.put(5 + x, 64 + y, 5 + z, tower[x][z][y].getBlock());
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.put(6, 64, 6, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("x", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 11, 67, 11), null, List.of(), false, List.of(new int[]{6, 64, 6})));
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", true); // there was no way without
        TestBaritone.set(BuilderProcess.class, this.builder, "tidies", true);
        final CalculationContext context = this.builder.new BuilderCalculationContext();
        final double through = context.breakCostMultiplierAt(5, 65, 5, log);
        assertEquals(2.5 * context.breakCostMultiplierAt(5, 65, 6, Blocks.STONE.defaultBlockState()), through, 0);
        assertTrue("but not below it", through < context.breakCostMultiplierAt(6, 62, 6, Blocks.STONE.defaultBlockState()));
    }

    /**
     * A block of the wall had become dearer than the ground below it, which nobody puts back. So it dug its way through under the towers
     */
    @Test
    public void ratherOpensTheWallThanTheGroundBetweenTheLastSteps() {
        this.castle(12);
        this.yard.stand(1, 64, 1);
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8})));
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", true);
        final CalculationContext any = this.builder.new BuilderCalculationContext();
        final double wall = any.breakCostMultiplierAt(5, 66, 8, this.yard.world().getBlockState(new BlockPos(5, 66, 8)));
        final double below = any.breakCostMultiplierAt(6, 62, 8, Blocks.STONE.defaultBlockState());
        assertTrue(wall + " and " + below, wall < below);
    }

    /**
     * Of nine steps in a row on the outside of a keep it took those in the middle first, and dug through the wall again at both ends for the rest
     */
    @Test
    public void takesARowOnTheOutsideAwayFromItsFarEnd() {
        this.castle(12);
        final List<int[]> row = new ArrayList<>();
        for (int z = 4; z <= 11; z++) {
            this.yard.put(3, 70, z, Blocks.DIRT);
            row.add(new int[]{3, 70, z});
        }
        this.yard.stand(1, 64, 3);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, row));
        for (int i = 0; i < 20 && ((Set<?>) TestBaritone.get(BuilderProcess.class, this.builder, "nowDown")).isEmpty(); i++) {
            this.builderTick(i > 0); // it finds no way to them that leaves the walls alone
        }
        assertEquals(Set.of(new BetterBlockPos(3, 70, 11)), TestBaritone.get(BuilderProcess.class, this.builder, "nowDown"));
        this.yard.stand(3, 71, 9);
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        assertEquals("on its way there too", Set.of(new BetterBlockPos(3, 70, 11)), TestBaritone.get(BuilderProcess.class, this.builder, "nowDown"));
        this.yard.put(3, 70, 11, Blocks.AIR);
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        assertEquals("then the one before it", Set.of(new BetterBlockPos(3, 70, 10)), TestBaritone.get(BuilderProcess.class, this.builder, "nowDown"));
    }

    /**
     * It stood on a step outside a tower, with nothing around it any more. So it tried all the others in turn, and went all the way down for the
     * first that it found a way to, though ten more hung up there
     */
    @Test
    public void putsAStepDownWhereItGetsNowhere() {
        for (final boolean nowhere : new boolean[]{false, true}) {
            this.castle(12);
            this.yard.put(3, 74, 6, Blocks.DIRT);
            this.yard.put(3, 73, 12, Blocks.DIRT);
            this.yard.put(3, 65, 8, Blocks.DIRT);
            this.yard.stand(3, 75, 6);
            this.ground.drop();
            this.ground.quiet();
            this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{3, 74, 6}, new int[]{3, 73, 12}, new int[]{3, 65, 8})));
            for (int i = 0; i < 20 && ((Set<?>) TestBaritone.get(BuilderProcess.class, this.builder, "nowDown")).isEmpty(); i++) {
                this.builderTick(i > 0); // first on foot only
            }
            final PathingBehavior pathing = this.yard.baritone.getPathingBehavior();
            assertEquals(false, TestBaritone.get(BuilderProcess.class, this.builder, "digsToSteps"));
            TestBaritone.set(PathingBehavior.class, pathing, "calcFailedLastTick", true);
            TestBaritone.set(PathingBehavior.class, pathing, "calcGotNowhere", nowhere);
            this.builderTick(true);
            TestBaritone.set(PathingBehavior.class, pathing, "calcFailedLastTick", false);
            assertEquals(nowhere, TestBaritone.get(BuilderProcess.class, this.builder, "digsToSteps"));
            final Set<?> now = (Set<?>) TestBaritone.get(BuilderProcess.class, this.builder, "nowDown");
            assertEquals("" + now, nowhere, now.contains(new BetterBlockPos(3, 73, 12)));
        }
    }

    /**
     * To a room that was closed it looked for a way all over the land, for ten seconds each time, and then went up somewhere on the outside
     */
    @Test
    public void looksForAWayToItsWorkOnlyAroundThere() throws ReflectiveOperationException {
        this.castle(12);
        final SwarmTask task = SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8}));
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        this.ground.drop();
        this.ground.quiet();
        this.start(task);
        this.builderTick(false);
        assertFalse("there may be a way round", this.builder.new BuilderCalculationContext().isTooFarOff(-10, 64, 8));
        this.builderTick(true);
        final Method onFoot = BuilderProcess.class.getDeclaredMethod("walkOnly", LongOpenHashSet.class);
        onFoot.setAccessible(true);
        for (final CalculationContext near : List.of(this.builder.new BuilderCalculationContext(), (CalculationContext) onFoot.invoke(this.builder, new LongOpenHashSet()))) { // it came down for a last step and looked at everything
            assertFalse(near.isTooFarOff(-9, 64, 24));
            assertTrue(near.isTooFarOff(-10, 64, 8));
            assertTrue(near.isTooFarOff(8, 64, 25));
            assertTrue("nor up in the air", near.isTooFarOff(8, 90, 8));
        }
        this.yard.stand(40, 64, 8);
        assertFalse("it has to get there first", this.builder.new BuilderCalculationContext().isTooFarOff(41, 64, 8));
    }

    /**
     * The gate of a walled garden was 25 blocks away. It opened the finished wall instead and left that open, and dug 87 blocks below one that it couldn't break
     */
    @Test
    public void alsoGoesRoundWhereTheOnlyGateIsFarAway() {
        this.castle(12);
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8})));
        this.builderTick(false);
        final GoalBlock to = new GoalBlock(8, 64, 8);
        this.goes(to, new BetterBlockPos(4, 64, 8), new BetterBlockPos(4, 64, 10)); // on a busy computer the first one ran out of time there
        this.builderTick(false);
        assertFalse("it may find the gate from there", this.builder.new BuilderCalculationContext().isTooFarOff(60, 64, 8));
        this.goes(to, new BetterBlockPos(4, 64, 8), new BetterBlockPos(60, 64, 8), new BetterBlockPos(8, 64, 8));
        this.builderTick(false);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", null);
        this.builderTick(true);
        assertFalse("it came over there", this.builder.new BuilderCalculationContext().isTooFarOff(60, 64, 8));
    }

    private void goes(final Goal goal, final BetterBlockPos to) {
        this.goes(goal, new BetterBlockPos(4, 64, 8), to);
    }

    private void goes(final Goal goal, final BetterBlockPos... over) {
        final PathExecutor path = TestBaritone.allocate(PathExecutor.class);
        final IPath way = (IPath) Proxy.newProxyInstance(IPath.class.getClassLoader(), new Class<?>[]{IPath.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getGoal" -> goal;
            case "getDest" -> over[over.length - 1];
            case "positions" -> List.of(over);
            case "movements" -> List.of();
            case "equals" -> proxy == args[0];
            case "hashCode" -> 1;
            default -> null;
        });
        TestBaritone.set(PathExecutor.class, path, "path", way);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", path);
    }

    /**
     * It took down what it had climbed on as soon as it saw that, and climbed up there again, for ever
     */
    @Test
    public void keepsWhatItClimbsOnUntilThatIsThere() {
        final BlockState[][][] high = new BlockState[1][1][4];
        Arrays.fill(high[0][0], Blocks.STONE_BRICKS.defaultBlockState());
        high[0][0][3] = slab(SlabType.TOP);
        this.yard.file("high.schem", high);
        for (int y = 64; y < 67; y++) {
            this.yard.put(8, y, 8, Blocks.STONE_BRICKS);
        }
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_SLAB, 1));
        this.yard.stand(9, 64, 10);
        this.start(SwarmTask.build("w", "high.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 67, 8), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 5; tick++) {
            command = this.builderTick(false);
        }
        this.yard.put(9, 64, 9, Blocks.DIRT);
        this.yard.put(9, 65, 9, Blocks.DIRT);
        this.ground.isPlacing(new BlockPos(9, 64, 9), new ItemStack(Items.DIRT));
        this.ground.isPlacing(new BlockPos(9, 65, 9), new ItemStack(Items.DIRT));
        for (int tick = 0; tick < 60; tick++) {
            this.yard.baritone.getInputOverrideHandler().clearAllKeys();
            command = this.builderTick(false);
            assertFalse("digs", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT));
        }
        assertNotNull(command.goal);
        assertFalse("" + command.goal, command.goal.toString().contains("GoalBreak"));
        assertTrue("" + command.goal, command.goal.isInGoal(8, 68, 9));
    }

    /**
     * There was a chest above the place, and it looked for a way to get up into that until its time was over
     */
    @Test
    public void putsNothingBelowWhatIsRight() {
        final BlockState[][][] log = new BlockState[1][2][2];
        log[0][0][0] = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        log[0][0][1] = log[0][1][0] = Blocks.AIR.defaultBlockState();
        log[0][1][1] = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.file("below.schem", log);
        this.yard.put(8, 65, 9, Blocks.OAK_PLANKS);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_LOG, 1));
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("w", "below.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 9), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 5; tick++) {
            command = this.builderTick(false);
        }
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(8, 65, 7));
        assertFalse("" + command.goal, command.goal.isInGoal(8, 65, 9));
    }

    /**
     * What hangs under the edge of a roof was seen from below, but it never looked for a place to stand down there
     */
    @Test
    public void placesWhatHangsUnderARoof() {
        final BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP);
        final Map<BlockState, Item> hanging = new LinkedHashMap<>();
        for (final Direction facing : Direction.Plane.HORIZONTAL) {
            hanging.put(stairs.setValue(StairBlock.FACING, facing), Items.OAK_STAIRS);
        }
        hanging.put(slab(SlabType.TOP), Items.OAK_SLAB);
        for (int y = 64; y < 67; y++) {
            for (int z = 6; z < 11; z++) {
                this.yard.put(9, y, z, Blocks.STONE_BRICKS); // the wall
            }
        }
        for (int z = 6; z < 11; z++) {
            this.yard.put(8, 67, z, Blocks.STONE_BRICKS); // the roof
            this.yard.put(9, 67, z, Blocks.STONE_BRICKS);
        }
        hanging.forEach((state, item) -> {
            this.yard.file("hangs.schem", new BlockState[][][]{{{state}}});
            this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
            this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(item, 1));
            this.yard.stand(1, 64, 1);
            this.start(SwarmTask.build("w", "hangs.schem", new int[]{8, 66, 8}, new SwarmBox(8, 66, 8, 8, 66, 8), null, List.of()));
            PathingCommand command = null;
            for (int tick = 0; tick < 10 && (command == null || command.goal == null); tick++) {
                command = this.builderTick(false);
            }
            assertNotNull("no way to " + state, command.goal);
            assertTrue(state + ": " + command.goal, command.goal.isInGoal(8, 64, 8));
        });
    }

    /**
     * It had no planks left and climbed on cobblestone that it put into the wall. Whoever came with the planks dug that out
     * again, and it fell into the house, which had no door
     */
    @Test
    public void climbsOnNothingWrongInAWall() {
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.file("wall.schem", new BlockState[][][]{{{planks, planks, slab(SlabType.BOTTOM)}, {planks, planks, slab(SlabType.BOTTOM)}}});
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.COBBLESTONE, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_SLAB, 2));
        this.yard.put(8, 64, 8, Blocks.OAK_PLANKS);
        this.yard.put(8, 65, 8, Blocks.OAK_PLANKS);
        this.yard.stand(8, 64, 6);
        this.start(SwarmTask.build("w", "wall.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 66, 9), null, List.of()));
        final BlockState air = Blocks.AIR.defaultBlockState();
        CalculationContext walk = this.walkTo();
        assertEquals("in the wall", COST_INF, walk.costOfPlacingAt(8, 64, 9, air), 0);
        assertTrue("beside it", walk.costOfPlacingAt(7, 64, 8, air) < COST_INF);
        this.builderTick(true);
        walk = this.walkTo();
        assertTrue("when there's no other way", walk.costOfPlacingAt(8, 64, 9, air) < COST_INF);
    }

    /**
     * At the last flag of a castle it jumped up and down for three minutes to put a block under its feet. Its friend beside it
     * had a shoulder in there, and nothing more to do
     */
    @Test
    public void climbsWhereNobodyElseStands() {
        this.yard.file("beside.schem", new BlockState[][][]{{{Blocks.OAK_PLANKS.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState()}}});
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.COBBLESTONE, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 2));
        this.yard.stand(8, 64, 2);
        this.yard.someoneAt("Alpha", 6.9, 64, 7.5);
        this.start(SwarmTask.build("w", "beside.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of()));
        final BlockState air = Blocks.AIR.defaultBlockState();
        final CalculationContext walk = this.walkTo();
        assertEquals("where its shoulder is", COST_INF, walk.costOfPlacingAt(7, 65, 7, air), 0);
        assertTrue("above its head", walk.costOfPlacingAt(7, 66, 7, air) < COST_INF);
        assertTrue("one further on", walk.costOfPlacingAt(7, 64, 6, air) < COST_INF);
        this.yard.baritone.getPlayerContext().world().players().stream().filter(player -> player.getX() == 6.9).forEach(player -> player.xo = 6.8);
        assertTrue("it goes away anyway", this.walkTo().costOfPlacingAt(7, 65, 7, air) < COST_INF);
    }

    /**
     * All of a castle stood but the last of a flag, and whoever brought that climbed up outside, took its steps away and began
     * again. The first one that it put there counted as one that has to be got at from in the rooms
     */
    @Test
    public void climbsOutsideForWhatIsPlacedFromThere() {
        final BlockState[][][] tower = new BlockState[3][3][6];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                Arrays.fill(tower[x][z], x == 1 && z == 1 ? Blocks.AIR.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState());
                tower[x][z][5] = Blocks.AIR.defaultBlockState();
                this.yard.put(x, 64, z, x == 1 && z == 1 ? Blocks.COBBLESTONE : Blocks.OAK_PLANKS);
                for (int y = 65; y < 69; y++) {
                    this.yard.put(x, y, z, x == 1 && z == 1 ? Blocks.AIR : Blocks.OAK_PLANKS);
                }
            }
        }
        tower[0][0][5] = Blocks.ORANGE_WOOL.defaultBlockState();
        this.yard.file("flag.schem", tower);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.COBBLESTONE, 64));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.ORANGE_WOOL, 1));
        this.yard.inventory.getNonEquipmentItems().set(2, new ItemStack(Items.OAK_PLANKS, 1));
        this.yard.stand(8, 64, 8);
        for (final boolean wall : new boolean[]{false, true}) {
            this.yard.put(0, 69, 0, wall ? Blocks.ORANGE_WOOL : Blocks.AIR);
            this.yard.put(1, 66, 0, wall ? Blocks.AIR : Blocks.OAK_PLANKS);
            this.start(SwarmTask.build("w" + wall, "flag.schem", CORNER, new SwarmBox(0, 64, 0, 6, 72, 6), null, List.of(), false, List.of(new int[]{1, 64, 1})));
            CalculationContext walk = null;
            for (int i = 0; i < 3 || !(walk instanceof BuilderProcess.BuilderCalculationContext); i++) { // the first one doesn't know yet what is there
                assertTrue(i < 400);
                walk = this.walkTo();
            }
            final double high = walk.costOfPlacingAt(4, 69, 1, Blocks.AIR.defaultBlockState());
            assertEquals("" + high, wall, high > 200);
            this.ground.drop();
        }
    }

    private CalculationContext walkTo() {
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && !(command instanceof PathingCommandContext); tick++) {
            command = this.builderTick(false);
        }
        return ((PathingCommandContext) command).desiredCalcContext;
    }

    /**
     * Stairs under the edge of a roof, and somebody else has yet to build the wall behind them. Done from the ground right
     * away they closed that in, and nobody got to it any more
     */
    @Test
    public void doesNotHangItBeforeAWallThatIsStillMissing() {
        for (int z = 6; z < 11; z++) {
            for (int y = 64; y < 67; y++) {
                if (y != 66 || z != 8) {
                    this.yard.put(9, y, z, Blocks.STONE_BRICKS);
                }
            }
            this.yard.put(8, 67, z, Blocks.STONE_BRICKS); // the roof
            this.yard.put(9, 67, z, Blocks.STONE_BRICKS);
        }
        this.yard.file("before.schem", new BlockState[][][]{{{Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP).setValue(StairBlock.FACING, Direction.NORTH)}}, {{Blocks.STONE_BRICKS.defaultBlockState()}}});
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_STAIRS, 1));
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("w", "before.schem", new int[]{8, 66, 8}, new SwarmBox(8, 66, 8, 8, 66, 8), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 10 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertNotNull("still from a step", command.goal);
        assertFalse("" + command.goal, command.goal.isInGoal(8, 64, 8));
    }

    /**
     * What it puts there would be in the way of whoever builds the next part
     */
    @Test
    public void putsNothingWhereTheNextPartGoes() {
        final BlockState[][][] three = new BlockState[1][3][1];
        three[0][0][0] = Blocks.STONE_BRICKS.defaultBlockState();
        three[0][1][0] = slab(SlabType.TOP);
        three[0][2][0] = Blocks.AIR.defaultBlockState();
        this.yard.file("three.schem", three);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_SLAB, 1));
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("w", "three.schem", new int[]{8, 64, 7}, new SwarmBox(8, 64, 8, 8, 64, 8), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 5; tick++) {
            command = this.builderTick(false);
        }
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(8, 65, 9));
        assertFalse("" + command.goal, command.goal.isInGoal(8, 65, 7));
    }

    /**
     * What somebody had stood on lies under a block of the house, with walls around it but for a gap one high
     */
    @Test
    public void takesOutAStepThroughTheGapOfItsPart() {
        final BlockState[][][] hole = {{{Blocks.AIR.defaultBlockState()}}};
        this.yard.file("hole.schem", hole);
        for (final int[] at : new int[][]{{9, 64, 5}, {10, 64, 4}, {10, 64, 6}, {10, 65, 5}, {11, 65, 5}}) {
            this.yard.put(at[0], at[1], at[2], Blocks.STONE);
        }
        this.yard.put(10, 64, 5, Blocks.COBBLESTONE);
        this.yard.stand(14, 64, 9);
        this.start(SwarmTask.build("w", "hole.schem", new int[]{10, 64, 5}, new SwarmBox(10, 64, 5, 10, 64, 5), null, List.of()));
        assertNotNull(this.builderTick(false).goal);
        final PathingCommand command = this.builderTick(true); // nor can he just walk there
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(12, 64, 5));
        assertFalse("" + command.goal, command.goal.isInGoal(8, 64, 5));
    }

    /**
     * The last hole in the ceiling waits until nothing that somebody has stood on is left below it. Where an upright log
     * goes it's clicked onto just that, so it was put there and taken away again for ever
     */
    @Test
    public void putsSomethingInARoomForTheLogAboveIt() {
        final BlockState[][][] room = new BlockState[3][3][3];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    final boolean middle = x == 1 && z == 1;
                    room[x][z][y] = (middle ? y == 2 ? Blocks.OAK_LOG : Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    this.yard.put(8 + x, 64 + y, 8 + z, middle ? Blocks.AIR : Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("room.schem", room);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_LOG, 1));
        this.yard.stand(9, 64, 9);
        this.start(SwarmTask.build("w", "room.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 10, 66, 10), null, List.of()));
        for (int y = 64; y < 66; y++) {
            this.yard.stand(9, y, 9);
            for (int tick = 0; tick < 50; tick++) {
                final PathingCommand command = this.builderTick(false);
                assertFalse(y + ": digs after " + tick, this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT));
                if (tick > 5) { // it takes a few to look for places to stand
                    assertNotNull(y + " after " + tick, command.goal);
                    assertTrue(y + ": " + command.goal, command.goal.isInGoal(9, 66, 9));
                }
            }
            this.yard.put(9, y, 9, Blocks.DIRT);
        }
    }

    /**
     * Four of them stood round the towers of a castle and waited: in each was a step, and the hole in the roof above it had to
     * stay open until somebody had taken it. But they had been told to leave them all until the end
     */
    @Test
    public void closesTheRoofOverAStepThatIsToStay() {
        final BlockState[][][] room = new BlockState[3][3][3];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    final boolean middle = x == 1 && z == 1;
                    room[x][z][y] = (middle && y < 2 ? Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    this.yard.put(8 + x, 64 + y, 8 + z, middle ? Blocks.AIR : Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("room.schem", room);
        this.yard.put(9, 64, 9, Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(1, 64, 9);
        final SwarmTask task = SwarmTask.build("w", "room.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 10, 66, 10), null, List.of(), true, List.of());
        this.start(task);
        this.ground.isPlacing(new BlockPos(9, 64, 9), new ItemStack(Items.DIRT));
        this.ground.look(task);
        for (int tick = 0; tick < 20; tick++) {
            final PathingCommand command = this.builderTick(false);
            if (tick > 5) {
                assertNotNull("" + tick, command.goal);
                assertFalse("waits after " + tick, command.goal.isInGoal(1, 64, 9));
                assertTrue("" + command.goal, command.goal.isInGoal(8, 67, 9));
            }
        }
    }

    /**
     * The others had built all around the one that was left. A build of its own opened a way in, a part said that it can't be done
     */
    @Test
    public void opensAWayToWhatOthersHaveClosedIn() {
        final BlockState[][][] cube = new BlockState[3][3][3];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    cube[x][z][y] = Blocks.OAK_PLANKS.defaultBlockState();
                    this.yard.put(8 + x, 64 + y, 8 + z, x == 1 && y == 1 && z == 1 ? Blocks.AIR : Blocks.OAK_PLANKS);
                }
            }
        }
        cube[1][1][1] = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST).setValue(StairBlock.HALF, Half.TOP);
        this.yard.file("cube.schem", cube);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_STAIRS, 1));
        this.yard.stand(1, 64, 9);
        this.start(SwarmTask.build("w", "cube.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 10, 66, 10), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertFalse("gives up", this.builder.isPaused());
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.isInGoal(6, 64, 9) || command.goal.isInGoal(7, 65, 9) || command.goal.isInGoal(9, 67, 9));
    }

    /**
     * Out in the sun dirt turns into grass after a while, and it stayed there
     */
    @Test
    public void takesDownAStepThatGrassHasGrownOn() {
        final BlockState[][][] cube = new BlockState[3][3][3];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    cube[x][z][y] = Blocks.OAK_PLANKS.defaultBlockState();
                    this.yard.put(8 + x, 64 + y, 8 + z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("cube.schem", cube);
        this.yard.put(7, 65, 9, Blocks.DIRT);
        this.yard.put(6, 65, 9, Blocks.GRASS_BLOCK); // nobody has put that there
        this.yard.stand(1, 64, 9);
        this.start(SwarmTask.build("x", "cube.schem", new int[]{8, 64, 8}, new SwarmBox(5, 64, 5, 13, 69, 13), null, List.of(), false, List.of(new int[]{7, 65, 9})));
        PathingCommand command = this.builderTick(false);
        this.yard.put(7, 65, 9, Blocks.GRASS_BLOCK);
        for (int tick = 0; tick < 5; tick++) {
            command = this.builderTick(false);
            assertTrue("it says that it's done", this.builder.isActive());
        }
        assertNotNull(command.goal);
        assertTrue("" + command.goal, command.goal.toString().contains("x=7,y=65,z=9") && !command.goal.toString().contains("x=6,y=65,z=9"));
    }

    /**
     * Two logs on top of each other in the corner of a keep, and all around both the walls stood. Each was open only to the other one, so neither
     * counted as closed in, and four said one after the other that it can't be done
     */
    @Test
    public void opensAWayToTwoThatAreClosedInTogether() {
        final BlockState[][][] cube = new BlockState[3][3][4];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 3; z++) {
                    final boolean log = x == 1 && z == 1 && (y == 1 || y == 2);
                    cube[x][z][y] = (log ? Blocks.SPRUCE_LOG : Blocks.OAK_PLANKS).defaultBlockState();
                    this.yard.put(8 + x, 64 + y, 8 + z, log ? Blocks.AIR : Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("cube.schem", cube);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.getNonEquipmentItems().set(2, new ItemStack(Items.SPRUCE_LOG, 2));
        this.yard.stand(1, 64, 9);
        this.start(SwarmTask.build("w", "cube.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 10, 67, 10), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertFalse("gives up", this.builder.isPaused());
        assertNotNull(command.goal);
    }

    /**
     * What it takes to click on has a block above it, so nobody gets on top of that to put it there
     */
    @Test
    public void putsSomethingUnderACeilingToClickOn() {
        final BlockState[][][] heap = new BlockState[3][3][4];
        for (final BlockState[][] slice : heap) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        heap[0][1][1] = heap[2][1][1] = heap[2][1][0] = heap[1][1][2] = Blocks.AIR.defaultBlockState();
        heap[1][0][1] = heap[1][1][0] = slab(SlabType.BOTTOM);
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 3; z++) {
                    this.yard.put(8 + x, 64 + y, 8 + z, heap[x][z][y]);
                }
            }
        }
        heap[1][1][1] = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP);
        this.yard.put(9, 65, 9, Blocks.AIR);
        this.yard.file("heap.schem", heap);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_STAIRS, 1));
        this.yard.stand(1, 64, 9);
        this.start(SwarmTask.build("w", "heap.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 10, 67, 10), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 20 && (command == null || command.goal == null); tick++) {
            command = this.builderTick(false);
        }
        assertFalse("gives up", this.builder.isPaused());
        assertNotNull(command.goal);
    }

    /**
     * He looks south, so a chest he puts under himself looks north. One that has to look south came out again, chest and
     * all, and that took longer than some dirt
     */
    @Test
    public void standsOnNothingThatWouldBeTurnedWrong() {
        this.yard.stand(8, 64, 8);
        assertEquals("the chest itself", 0, this.standsOn(Blocks.CHEST.defaultBlockState(), 8, 64, 8)); // north
        assertEquals("dirt", 1, this.standsOn(Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 8, 64, 8));
        assertEquals("an upright one goes under him", 0, this.standsOn(Blocks.OAK_LOG.defaultBlockState(), 8, 64, 8));
        assertEquals("in front of him it would lie", 1, this.standsOn(Blocks.OAK_LOG.defaultBlockState(), 9, 63, 8));
        assertEquals("one that lies like that", 0, this.standsOn(Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), 9, 63, 8));
        assertEquals("the one beside it makes the corner", 0, this.standsOn(Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH).setValue(StairBlock.SHAPE, StairsShape.INNER_LEFT), 8, 64, 8));
        this.yard.settings.buildIgnoreDirection.value = true;
        try {
            assertEquals(0, this.standsOn(Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 8, 64, 8));
        } finally {
            this.yard.settings.buildIgnoreDirection.value = false;
        }
        this.yard.inventory.setItem(1, ItemStack.EMPTY);
        assertTrue("better than falling", this.yard.baritone.getInventoryBehavior().selectThrowawayForLocation(true, 8, 64, 8));
        assertEquals(0, this.yard.inventory.getSelectedSlot());
    }

    private int standsOn(BlockState wanted, int x, int y, int z) {
        this.yard.inventory.setItem(0, new ItemStack(wanted.getBlock(), 4));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 4));
        this.yard.baritone.getBuilderProcess().build("one", new StaticSchematic(new BlockState[][][]{{{wanted}}}), new Vec3i(x, y, z));
        this.yard.baritone.bsi = new BlockStateInterface(this.yard.baritone.getPlayerContext());
        assertTrue(this.yard.baritone.getInventoryBehavior().selectThrowawayForLocation(true, x, y, z));
        return this.yard.inventory.getSelectedSlot();
    }

    /**
     * Everybody had gone in and out through the door, and nobody shut it when the house was done
     */
    @Test
    public void shutsTheDoorWhenAllOfItIsDone() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        final BlockState[][][] two = new BlockState[1][1][2];
        two[0][0][0] = door;
        two[0][0][1] = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        this.yard.file("door.schem", two);
        this.yard.put(8, 64, 8, two[0][0][0].setValue(DoorBlock.OPEN, true));
        this.yard.put(8, 65, 8, two[0][0][1].setValue(DoorBlock.OPEN, true));
        this.yard.stand(8, 64, 15);
        final SwarmTask part = SwarmTask.build("w", "door.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of());
        assertTrue("others still go through there", this.start(part).done);
        this.ground.drop();
        this.ground.quiet();
        final SwarmTask all = SwarmTask.build("w", "door.schem", new int[]{8, 64, 8}, new SwarmBox(6, 64, 6, 10, 65, 10), null, List.of());
        final SwarmWork.Progress progress = this.start(all);
        assertFalse(progress.done);
        assertEquals(1, progress.extra);
        boolean goes = false;
        for (int tick = 0; tick < 100 && !goes; tick++) {
            final PathingCommand command = this.builderTick(false);
            assertNotNull("it's done already", command);
            goes = command.goal != null && command.goal.isInGoal(8, 64, 9);
        }
        assertTrue(goes);
        this.yard.put(8, 64, 8, two[0][0][0]);
        this.yard.put(8, 65, 8, two[0][0][1]);
        this.ground.look(all);
        assertTrue(this.ground.look(all).done);
    }

    /**
     * Two of them stood in front of it side by side, a hair over its edge, and each waited for the other to go on, until their time was up
     */
    @Test
    public void shutsTheDoorBesideSomebodyWhoStandsInFrontOfItToo() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        final BlockState[][][] two = new BlockState[1][1][2];
        two[0][0][0] = door;
        two[0][0][1] = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        this.yard.file("door.schem", two);
        this.yard.put(8, 64, 8, two[0][0][0].setValue(DoorBlock.OPEN, true));
        this.yard.put(8, 65, 8, two[0][0][1].setValue(DoorBlock.OPEN, true));
        this.yard.stand(8, 64, 9);
        this.yard.someoneInTheWayAt("other", 8.5, 64, 7.65);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("w", "door.schem", new int[]{8, 64, 8}, new SwarmBox(6, 64, 6, 10, 65, 10), null, List.of()));
        int turns = 0;
        for (int tick = 0; tick < 200 && turns == 0; tick++) {
            this.builderTick(false);
            turns = TestBaritone.get(LookBehavior.class, this.yard.baritone.getLookBehavior(), "target") == null ? 0 : tick;
        }
        assertTrue("" + turns, turns > 40 && turns < 120);
    }

    /**
     * Whoever was on the way through the next one had it shut in front of them at once
     */
    @Test
    @SuppressWarnings("unchecked")
    public void waitsAgainAtTheNextDoor() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        final BlockState[][][] two = new BlockState[2][1][2];
        for (int x = 0; x < 2; x++) {
            two[x][0][0] = door;
            two[x][0][1] = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
            this.yard.put(8 + x, 64, 8, two[x][0][0].setValue(DoorBlock.OPEN, true));
            this.yard.put(8 + x, 65, 8, two[x][0][1].setValue(DoorBlock.OPEN, true));
        }
        this.yard.file("door.schem", two);
        this.yard.stand(8, 64, 9);
        this.yard.someoneInTheWayAt("other", 9, 64, 7.65);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("w", "door.schem", new int[]{8, 64, 8}, new SwarmBox(6, 64, 6, 11, 65, 10), null, List.of()));
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        final Map<BetterBlockPos, Integer> opened = (Map<BetterBlockPos, Integer>) TestBaritone.get(BuilderProcess.class, this.builder, "opened");
        int first = 0;
        int second = 0;
        for (int tick = 1; tick < 300 && second == 0; tick++) {
            TestBaritone.set(LookBehavior.class, this.yard.baritone.getLookBehavior(), "target", null);
            this.builderTick(false);
            this.yard.baritone.getInputOverrideHandler().clearAllKeys();
            if (first == 0 && opened.getOrDefault(new BetterBlockPos(8, 64, 8), 0) > 0) {
                first = tick;
                this.yard.put(8, 64, 8, two[0][0][0]);
                this.yard.put(8, 65, 8, two[0][0][1]);
            } else if (first > 0 && TestBaritone.get(LookBehavior.class, this.yard.baritone.getLookBehavior(), "target") != null) {
                second = tick;
            }
        }
        assertTrue(first + " and " + second, first > 0 && second > first + 40);
    }

    /**
     * The first step up along a wall, in a corner of the room. One would have to stand in the other wall to look that way
     */
    /**
     * A door at 2, 64, 8 with a wall 11 long beside it, of which the far end is missing
     */
    private void leaveADoorOpen() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        final BlockState[][][] wall = new BlockState[12][1][2];
        for (int x = 0; x < 12; x++) {
            wall[x][0][0] = x == 0 ? door : Blocks.STONE_BRICKS.defaultBlockState();
            wall[x][0][1] = x == 0 ? door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER) : Blocks.STONE_BRICKS.defaultBlockState();
            if (x < 11) {
                this.yard.put(2 + x, 64, 8, x == 0 ? door.setValue(DoorBlock.OPEN, true) : wall[x][0][0]);
                this.yard.put(2 + x, 65, 8, x == 0 ? wall[x][0][1].setValue(DoorBlock.OPEN, true) : wall[x][0][1]);
            }
        }
        this.yard.file("wall.schem", wall);
        this.yard.stand(2, 64, 15);
    }

    private boolean goesToTheDoor(final SwarmTask task) {
        for (int tick = 0; tick < 100; tick++) {
            this.ground.look(task);
            final PathingCommand command = this.builder.isActive() ? this.builderTick(false) : null;
            if (command != null && command.goal != null && command.goal.isInGoal(2, 64, 9)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What comes last is cut in pieces no wider than ten
     */
    @Test
    public void shutsTheDoorOfALargeBuilding() {
        this.leaveADoorOpen();
        final SwarmTask part = SwarmTask.build("w", "wall.schem", new int[]{2, 64, 8}, new SwarmBox(2, 64, 8, 8, 65, 8), null, List.of());
        assertTrue("others still go through there", this.start(part).done);
        this.ground.drop();
        this.ground.quiet();
        final SwarmTask side = SwarmTask.build("w", "wall.schem", new int[]{2, 64, 8}, new SwarmBox(0, 64, 6, 8, 67, 10), null, List.of());
        assertEquals(1, this.start(side).extra);
        assertTrue(this.goesToTheDoor(side));
    }

    @Test
    public void shutsTheDoorBeforeItSaysThatItIsOutOfBlocks() {
        this.leaveADoorOpen();
        final SwarmTask all = SwarmTask.build("w", "wall.schem", new int[]{2, 64, 8}, new SwarmBox(0, 64, 6, 15, 67, 10), null, List.of());
        this.start(all);
        assertTrue(this.goesToTheDoor(all));
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        this.yard.put(2, 64, 8, door);
        this.yard.put(2, 65, 8, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        for (int tick = 0; tick < 100 && this.builder.isActive(); tick++) {
            this.builderTick(false);
        }
        final SwarmWork.Progress end = this.ground.look(all);
        assertFalse(end.done);
        assertFalse(end.busy);
        assertEquals(0, end.extra);
        assertEquals("{stone_bricks=2}", end.need.toString());
    }

    /**
     * It placed its last one while a door still stood open. Then it shut the door, and said that it was out of one more
     */
    @Test
    public void countsAgainOnceTheDoorIsShut() {
        this.leaveADoorOpen();
        this.yard.put(13, 64, 8, Blocks.STONE_BRICKS);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.STONE_BRICKS));
        final SwarmTask all = SwarmTask.build("w", "wall.schem", new int[]{2, 64, 8}, new SwarmBox(0, 64, 0, 15, 67, 15), null, List.of());
        assertEquals("{stone_bricks=1}", this.start(all).need.toString());
        this.yard.put(13, 65, 8, Blocks.STONE_BRICKS);
        this.yard.inventory.getNonEquipmentItems().set(0, ItemStack.EMPTY);
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        SwarmWork.Progress end = null;
        for (int tick = 0; tick < 400 && (end == null || !end.done); tick++) {
            this.ground.tick();
            end = this.ground.look(all);
            if (this.builder.isActive()) {
                this.builderTick(false);
            }
            if (tick == 100) {
                this.yard.put(2, 64, 8, door);
                this.yard.put(2, 65, 8, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            }
        }
        assertTrue("lacks " + end.need, end.done);
    }

    /**
     * The last hole in a ceiling waits for the step below it, but nobody may break anything
     */
    @Test
    public void closesARoomInTheEndThoughAStepIsLeftInThere() {
        final BlockState[][][] box = new BlockState[3][3][4];
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 3; z++) {
                    final boolean isWall = x != 1 || z != 1 || y == 0 || y == 3;
                    box[x][z][y] = (isWall ? Blocks.STONE_BRICKS : Blocks.AIR).defaultBlockState();
                    if (isWall && !(x == 1 && y == 3 && z == 1)) {
                        this.yard.put(6 + x, 64 + y, 6 + z, Blocks.STONE_BRICKS);
                    }
                }
            }
        }
        this.yard.put(7, 65, 7, Blocks.DIRT);
        this.yard.file("box.schem", box);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.STONE_BRICKS, 8));
        this.yard.stand(12, 64, 12);
        this.yard.set(this.yard.settings.allowBreak, false);
        this.start(SwarmTask.build("w", "box.schem", new int[]{6, 64, 6}, new SwarmBox(6, 64, 6, 8, 67, 8), null, List.of()));
        boolean goes = false;
        for (int tick = 0; tick < 700 && !goes; tick++) {
            final PathingCommand command = this.builderTick(false);
            goes = command != null && command.goal != null && !command.goal.isInGoal(12, 64, 12);
        }
        assertTrue(goes);
    }

    @Test
    public void placesTheFirstStepInACorner() {
        for (int i = 6; i <= 9; i++) {
            for (int y = 64; y < 67; y++) {
                this.yard.put(7, y, i, Blocks.OAK_PLANKS);
                this.yard.put(i, y, 9, Blocks.OAK_PLANKS);
            }
        }
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_STAIRS, 1));
        final BlockState east = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        final Goal goal = this.buildOne(east).goal;
        assertNotNull(goal);
        assertTrue("" + goal, goal.isInGoal(8, 64, 7));
        this.yard.standAt(8.5, 64, 7.5);
        boolean walks = false;
        boolean places = false;
        double x = 8.5;
        double z = 7.5;
        for (int tick = 0; tick < 60 && !places; tick++) {
            this.yard.baritone.getInputOverrideHandler().clearAllKeys();
            this.builderTick(false);
            if (this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD)) {
                walks = true;
                x = Math.max(8.3, x - 0.05);
                z = Math.min(7.7, z + 0.03);
                this.yard.standAt(x, 64, z);
            }
            places = this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK) && !this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD);
        }
        assertTrue("leans on the wall", walks);
        assertTrue("and looks where to click", places);
    }

    /**
     * A path ends at the edge of its last block, where somebody may still have a leg in the place of what he came to put there
     */
    @Test
    public void stepsToTheMiddleBeforeItLooksForAnotherPlace() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_STAIRS, 1));
        this.buildOne(Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        this.yard.someoneAt("Alpha", 8.5, 64, 8.5); // as good as a leg of its own
        this.yard.standAt(8.2, 64, 10.5);
        boolean walked = false;
        for (int tick = 0; tick < 5 && !walked; tick++) {
            this.yard.baritone.getInputOverrideHandler().clearAllKeys();
            this.builderTick(false);
            walked = this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD);
        }
        assertTrue(walked);
        assertTrue("it doesn't fall off", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.SNEAK));
        this.yard.standAt(8.5, 64, 10.5);
        this.yard.baritone.getInputOverrideHandler().clearAllKeys();
        assertNotNull(this.builderTick(false).goal);
        assertFalse("there it is", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.MOVE_FORWARD));
    }

    /**
     * An open door between somebody and the place of a block, and he stood there for ever
     */
    @Test
    public void triesAPlainBlockFromSomewhereElseToo() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 1));
        assertTrue(this.buildOne(Blocks.OAK_PLANKS.defaultBlockState()).goal.isInGoal(8, 64, 9));
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        this.yard.put(8, 64, 9, door);
        this.yard.put(8, 65, 9, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        this.yard.stand(8, 64, 9);
        PathingCommand command = null;
        for (int tick = 0; tick < 40; tick++) {
            command = this.builderTick(false);
        }
        assertNotNull(command.goal);
        assertFalse("from there it didn't work", command.goal.isInGoal(8, 64, 9));
        assertTrue(command.goal.isInGoal(9, 64, 8));
    }

    /**
     * With the hotbar alone there was nothing to place, only its own footing to take away, and up again it went
     */
    @Test
    public void looksIntoItsWholeBagBeforeItTakesAwayItsFooting() {
        this.fill(LEFT);
        this.yard.put(1, 64, 3, Blocks.AIR);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(12, 64, 12);
        final SwarmTask task = build(LEFT);
        this.start(task);
        this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
        this.ground.look(task);
        this.ground.look(task);
        assertEquals(1, this.ground.look(task).extra);
        final Goal goal = this.builderTick(false).goal;
        assertNotNull(goal);
        assertTrue("where the hole in the wall is", goal.isInGoal(2, 64, 3) || goal.isInGoal(1, 64, 4));
    }

    /**
     * At a keep it took away what was close to the ground first, and then couldn't get up again to what it had left on top
     */
    @Test
    public void takesAwayTheHighestOfItsFootingFirst() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.put(4, 67, 1, Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(12, 64, 12);
        final SwarmTask task = build(LEFT);
        this.start(task);
        this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
        this.ground.isPlacing(new BlockPos(4, 67, 1), new ItemStack(Items.DIRT));
        for (int i = 0; i < 3; i++) {
            this.ground.look(task);
        }
        final SwarmWork.Progress two = this.ground.look(task);
        assertEquals(2, two.extra);
        assertEquals("its own", 0, two.climbedOn);
        Goal goal = this.builderTick(false).goal;
        assertTrue(goal + "", goal.toString().contains("y=67") && !goal.toString().contains("y=64"));
        boolean low = false;
        for (int i = 0; i < 6 && !low; i++) {
            final PathingCommand command = this.builderTick(true);
            low = command != null && command.goal != null && command.goal.toString().contains("y=64");
            assertFalse("around the wall", goesThroughTheWall(command));
        }
        assertTrue("no way to that, so the low one", low);
        boolean digs = false;
        for (int i = 0; i < 6 && !digs; i++) {
            digs = goesThroughTheWall(this.builderTick(true));
        }
        assertTrue("no way around it to any of them, so through it", digs);
    }

    /**
     * Up in the tip of a tower that was closed by then, so there was no way around the wall to look for
     */
    @Test
    public void goesThroughTheWallToWhatIsShutIn() {
        final BlockState[][][] tower = new BlockState[5][5][8];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 8; y++) {
                    final boolean isWall = x == 0 || x == 4 || z == 0 || z == 4 || y == 0 || y == 4 || y == 7;
                    tower[x][z][y] = (isWall ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    this.yard.put(5 + x, 64 + y, 5 + z, tower[x][z][y].getBlock());
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.put(7, 69, 7, Blocks.DIRT);
        this.yard.put(7, 65, 7, Blocks.DIRT);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(2, 64, 2);
        final SwarmTask task = SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 12, 76, 12), null, List.of(), false, List.of(new int[]{7, 69, 7}, new int[]{7, 65, 7}));
        this.start(task);
        PathingCommand command = this.builderTick(false);
        for (int i = 0; i < 4 && (command.goal == null || !command.goal.toString().contains("y=69")); i++) {
            command = this.builderTick(false);
        }
        assertTrue(command.goal + "", command.goal.toString().contains("y=69"));
        assertEquals("first around it", COST_INF, ((PathingCommandContext) command).desiredCalcContext.breakCostMultiplierAt(5, 69, 7, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        command = this.builderTick(true);
        assertTrue("not to the low one: " + command.goal, command.goal.toString().contains("y=69"));
        assertTrue("through it", ((PathingCommandContext) command).desiredCalcContext.breakCostMultiplierAt(5, 69, 7, Blocks.OAK_PLANKS.defaultBlockState()) < COST_INF);
    }

    /**
     * One step lay open under the tip of a tower. Close by he saw that and left the wall below it open for it, went to the
     * other tower for a step in there, forgot about the first one on the way, came back to close the wall, and so on
     */
    @Test
    public void closesTheWallBelowAStepThatLiesOpen() {
        final BlockState[][][] tower = new BlockState[5][5][10];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 10; y++) {
                    final boolean isMiddle = x == 2 && z == 2;
                    final boolean isWall = y < 8 && (x == 0 || x == 4 || z == 0 || z == 4 || y == 0 || y == 4) || y == 7 && !isMiddle || y == 9 && isMiddle;
                    tower[x][z][y] = (isWall ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    this.yard.put(5 + x, 64 + y, 5 + z, tower[x][z][y].getBlock());
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.put(7, 72, 7, Blocks.DIRT); // under the tip
        this.yard.put(7, 65, 7, Blocks.DIRT); // down in there
        this.yard.put(9, 70, 7, Blocks.AIR);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(13, 64, 7);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 76, 12), null, List.of()));
        PathingCommand command = null;
        for (int i = 0; i < 4; i++) {
            command = this.builderTick(false);
        }
        assertTrue(command.goal + "", command.goal.toString().contains("x=9,y=70,z=7"));
    }

    /**
     * Somebody who had nothing more to do stood on the highest of them. So it stood below that for good, with thirty more
     * to take away
     */
    @Test
    public void leavesTheStepUnderSomebodyElseForLast() {
        this.fill(WHOLE);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(12, 64, 12);
        final SwarmTask all = build(AROUND);
        final int[][] steps = {{5, 64, 1}, {5, 67, 1}};
        for (final boolean stands : new boolean[]{false, true}) {
            for (final int[] step : steps) {
                this.yard.put(step[0], step[1], step[2], Blocks.DIRT);
            }
            if (stands) {
                this.yard.someoneAt("Alpha", 5.5, 68, 1.5);
            }
            final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, AROUND, null, List.of(), false, List.of(steps));
            this.start(task);
            for (int i = 0; i < 3; i++) {
                this.ground.look(task);
            }
            assertEquals(2, this.ground.look(task).extra);
            String goal = "Outside";
            for (int tick = 0; tick < 40 && goal.contains("Outside"); tick++) { // first it only walks to them
                final PathingCommand command = this.builderTick(tick > 0);
                goal = command == null || command.goal == null ? goal : command.goal.toString();
                assertFalse(goal, stands && goal.contains("y=67"));
            }
            assertEquals(goal, !stands, goal.contains("y=67"));
            assertEquals(goal, stands, goal.contains("y=64"));
            this.ground.drop();
        }
        this.yard.put(5, 64, 1, Blocks.AIR);
        this.yard.put(5, 67, 1, Blocks.AIR);
        for (final int y : new int[]{67, 66}) {
            final BetterBlockPos last = new BetterBlockPos(5, y, 1);
            this.yard.put(5, y, 1, Blocks.DIRT);
            this.yard.someoneAt("Alpha", 5.5, y + 1, 1.5);
            this.start(SwarmTask.build(all.job, all.file, all.corner, AROUND, null, List.of(), false, List.of(new int[]{5, y, 1})));
            for (int i = 0; i < 40; i++) {
                this.ground.look(all);
                this.builderTick(i > 0);
            }
            assertEquals("from the lower one it's only a hop", y == 67, this.builder.holdsSomebody(last));
            this.ground.drop();
            this.yard.put(5, y, 1, Blocks.AIR);
        }
    }

    /**
     * Four of them at a keep went down after each part for what they had left standing there, and dug their way up again through
     * its walls
     */
    @Test
    public void leavesItsFootingWhileTheRestIsBuilt() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        this.yard.stand(12, 64, 12);
        final SwarmTask all = build(LEFT);
        for (final boolean leave : new boolean[]{false, true}) {
            final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), leave, List.of());
            this.start(task);
            this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
            SwarmWork.Progress progress = null;
            for (int i = 0; i < 4; i++) {
                progress = this.ground.look(task);
            }
            assertEquals(1, progress.extra);
            assertEquals(leave, progress.noWay);
            final Goal goal = this.builderTick(false).goal;
            assertEquals(!leave, goal != null && goal.toString().contains("x=4,y=64,z=1"));
        }
    }

    /**
     * It had just stepped off it, one foot was still on it, and so it stayed there. The last of them built its way up the whole
     * keep for that
     */
    @Test
    public void takesAlongAStepThatOneFootIsStillOn() {
        this.fill(LEFT);
        this.yard.put(4, 63, 1, Blocks.DIRT);
        this.yard.put(5, 63, 1, Blocks.STONE);
        for (final boolean firm : new boolean[]{true, false}) {
            this.yard.put(5, 63, 1, firm ? Blocks.STONE : Blocks.AIR);
            this.yard.standAt(5.2, 64, 1.5);
            final SwarmTask all = build(LEFT);
            final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), true, List.of());
            this.yard.baritone.getSwarmWalkProcess().drop();
            this.start(task);
            this.ground.isPlacing(new BlockPos(4, 63, 1), new ItemStack(Items.DIRT));
            for (int i = 0; i < 4; i++) {
                this.ground.look(task);
            }
            assertEquals(firm ? SwarmWalkProcess.State.GOING : SwarmWalkProcess.State.NONE, this.yard.baritone.getSwarmWalkProcess().state());
        }
        final SwarmWalkProcess walk = this.yard.baritone.getSwarmWalkProcess();
        this.yard.put(5, 63, 1, Blocks.STONE);
        walk.take(new BlockPos(4, 63, 1));
        walk.onTick(false, true);
        assertEquals(SwarmWalkProcess.State.GOING, walk.state());
        this.yard.standAt(4.5, 64, 1.5);
        walk.onTick(false, true);
        assertEquals("it stands on it by now", SwarmWalkProcess.State.NO_WAY, walk.state());
    }

    /**
     * By the end they stood all around, and each took a climb of its own
     */
    @Test
    public void takesAlongTheStepsThatItReaches() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.put(6, 63, 1, Blocks.STONE);
        this.yard.stand(6, 64, 1);
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), true, List.of());
        this.start(task);
        this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
        SwarmWork.Progress progress = null;
        for (int i = 0; i < 4; i++) {
            progress = this.ground.look(task);
        }
        assertFalse("it isn't done here yet", progress.noWay);
        assertTrue(progress.busy);
        assertEquals(SwarmWalkProcess.State.GOING, this.yard.baritone.getSwarmWalkProcess().state());
        this.yard.put(0, 64, 0, Blocks.AIR);
        for (int i = 0; i < 4; i++) {
            progress = this.ground.look(task);
        }
        assertEquals("the builder would push it aside, and that counts as somebody else", SwarmWalkProcess.State.NONE, this.yard.baritone.getSwarmWalkProcess().state());
        this.fill(new SwarmBox(0, 64, 0, 0, 64, 0));
        for (int i = 0; i < 4; i++) {
            progress = this.ground.look(task);
        }
        assertEquals(SwarmWalkProcess.State.GOING, this.yard.baritone.getSwarmWalkProcess().state());
        this.yard.put(4, 64, 1, Blocks.AIR);
        this.yard.baritone.getSwarmWalkProcess().onTick(false, true);
        for (int i = 0; i < 4; i++) {
            progress = this.ground.look(task);
        }
        assertTrue("and then the next part", progress.done);
    }

    /**
     * On the edge of a roof it went to step into the attic, right through the roof. That made one missing, it closed the roof again,
     * and the others waited for that until nobody looked any more
     */
    @Test
    public void stepsOffItsStepOnlyOnceAndThroughNoWall() {
        this.fill(LEFT);
        this.yard.put(4, LEFT.maxY, 1, Blocks.DIRT);
        this.yard.stand(4, LEFT.maxY + 1, 1);
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), true, List.of());
        this.start(task);
        this.ground.isPlacing(new BlockPos(4, LEFT.maxY, 1), new ItemStack(Items.DIRT));
        final SwarmWalkProcess walk = this.yard.baritone.getSwarmWalkProcess();
        final BlockState plank = Blocks.OAK_PLANKS.defaultBlockState();
        for (int i = 0; i < 4; i++) {
            this.ground.look(task);
        }
        assertEquals(SwarmWalkProcess.State.GOING, walk.state());
        assertFalse(this.ground.limits().mayBreak(0, 64, 0, plank));
        this.yard.put(0, 64, 0, Blocks.AIR);
        for (int i = 0; i < 4; i++) {
            this.ground.look(task);
        }
        assertEquals(SwarmWalkProcess.State.NONE, walk.state());
        assertTrue("the builder itself knows what it has to keep", this.ground.limits().mayBreak(0, 64, 0, plank));
        this.fill(new SwarmBox(0, 64, 0, 0, 64, 0));
        for (int i = 0; i < 4; i++) {
            this.ground.look(task);
        }
        assertEquals("not again", SwarmWalkProcess.State.NONE, walk.state());
    }

    private SwarmWork.Progress looks(final SwarmTask task, final int times) {
        SwarmWork.Progress progress = null;
        for (int i = 0; i < times; i++) {
            this.ground.tick();
            progress = this.ground.look(task);
        }
        return progress;
    }

    /**
     * On its way off the step that it had built from it dug through its own wall, mended that, and was up there again
     */
    @Test
    public void stepsOffWithoutDiggingThroughTheWall() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.put(4, 65, 1, Blocks.DIRT);
        this.yard.stand(4, 66, 1);
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), true, List.of());
        this.start(task);
        this.ground.isPlacing(new BlockPos(4, 65, 1), new ItemStack(Items.DIRT));
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        assertTrue("until then it builds", new CalculationContext(this.yard.baritone).breakCostMultiplierAt(1, 66, 1, planks) < COST_INF);
        this.looks(task, 4);
        assertEquals("off it goes", SwarmWalkProcess.State.GOING, this.walk.state());
        assertEquals(COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(1, 66, 1, planks), 0);
        this.yard.put(0, 64, 0, Blocks.AIR);
        this.looks(task, 4);
        assertEquals(SwarmWalkProcess.State.NONE, this.walk.state());
        assertTrue("and builds again", new CalculationContext(this.yard.baritone).breakCostMultiplierAt(1, 66, 1, planks) < COST_INF);
        this.fill(LEFT);
        this.looks(task, 4);
        assertEquals("once is enough", SwarmWalkProcess.State.NONE, this.walk.state());
    }

    /**
     * It was told where everybody's steps are while it was on its way back from a chest, and said that it was done
     */
    @Test
    public void remembersStepsThatItCantSeeYet() {
        this.fill(LEFT);
        final SwarmTask all = build(LEFT);
        this.start(SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), false, List.of(new int[]{-2, 64, 1}, new int[]{3, 64, 1}, new int[]{-40, 64, 1})));
        assertEquals("not where there's nothing, or far away", Set.of(BlockPos.asLong(-2, 64, 1)), TestBaritone.get(SwarmGround.class, this.ground, "scaffolding"));
    }

    /**
     * It had built at a pond, and what it had put there kept the water out
     */
    @Test
    public void leavesAStepThatHoldsBackWater() {
        this.fill(LEFT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.put(6, 63, 1, Blocks.STONE);
        this.yard.stand(6, 64, 1);
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(), true, List.of());
        for (final boolean wet : new boolean[]{false, true}) {
            for (final boolean may : new boolean[]{true, false}) {
                this.yard.set(this.yard.settings.allowBreak, may);
                this.yard.put(4, 64, 2, wet ? Blocks.WATER : Blocks.AIR);
                this.walk.drop();
                this.ground.drop();
                this.start(task);
                this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
                this.looks(task, 4);
                assertEquals(wet + " " + may, wet || !may ? SwarmWalkProcess.State.NONE : SwarmWalkProcess.State.GOING, this.walk.state());
            }
        }
    }

    /**
     * Two of them in a pit, each beside the block that the other one wanted. Both waited for half a minute
     */
    @Test
    public void whoIsBesideItDoesntStandOnIt() {
        this.yard.someoneAt("Alpha", 6.5, 64, 6.5);
        final IPlayerContext ctx = this.yard.baritone.getPlayerContext();
        assertTrue(SwarmGround.standsOn(ctx, new BlockPos(6, 63, 6), true));
        assertFalse(SwarmGround.standsOn(ctx, new BlockPos(7, 64, 6), true));
    }

    /**
     * To the last step high up it put down one to climb on, took that for the nearest one to take away, and so on. At a castle
     * three of four went on like that until time was up
     */
    @Test
    public void leavesTheStepToAnotherOneForNow() {
        this.yard.set(this.yard.settings.distanceTrim, true);
        this.fill(LEFT);
        final BlockPos last = new BlockPos(1, 80, 1);
        final BlockPos first = new BlockPos(1, 64, 5);
        final BlockState[][][] high = new BlockState[4][4][20];
        for (final BlockState[][] slice : high) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
                Arrays.fill(column, 0, 3, Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        high[3][3][19] = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.file("high.schem", high);
        this.yard.put(last.getX(), last.getY(), last.getZ(), Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.yard.stand(1, 64, 10);
        final SwarmTask part = SwarmTask.build("w", "high.schem", CORNER, new SwarmBox(0, 64, 0, 1, 86, 6), null, List.of(new SwarmBox(2, 64, 0, 3, 86, 6)));
        this.start(part);
        this.ground.isPlacing(last, new ItemStack(Items.DIRT));
        PathingCommand command = null;
        for (int time = 0; time < 3; time++) {
            for (final Block block : new Block[]{Blocks.AIR, Blocks.DIRT}) {
                this.yard.put(first.getX(), first.getY(), first.getZ(), block);
                this.ground.isPlacing(first, new ItemStack(Items.DIRT));
                for (int tick = 0; tick < 3; tick++) {
                    command = this.builderTick(false);
                }
            }
        }
        assertTrue("only to the one that it has just put there: " + command.goal, command.goal.toString().contains("y=80"));
    }

    /**
     * There was no way to either of two steps, but each search gave one to where it got nearest: for the upper one to one end
     * of the balcony, and for the lower one to the other end. Whoever cleared up went to and fro between them for minutes
     */
    @Test
    public void goesToTheSamePlaceInVainOnlyOnce() {
        this.fill(LEFT);
        for (final int y : new int[]{64, 80}) {
            this.yard.put(1, y, 1 + (80 - y) / 4, Blocks.DIRT);
        }
        final BlockState[][][] high = new BlockState[4][4][20];
        for (final BlockState[][] slice : high) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
                Arrays.fill(column, 0, 3, Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        this.yard.file("high.schem", high);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        this.yard.stand(1, 64, 10);
        this.start(SwarmTask.build("w", "high.schem", CORNER, new SwarmBox(0, 64, 0, 1, 86, 6), null, List.of(new SwarmBox(2, 64, 0, 3, 86, 6))));
        for (final int y : new int[]{64, 80}) {
            this.ground.isPlacing(new BlockPos(1, y, 1 + (80 - y) / 4), new ItemStack(Items.DIRT));
        }
        for (int time = 0; time < 2; time++) {
            Goal goal = this.builderTick(false).goal;
            for (int tick = 0; tick < 20 && (goal == null || goal.toString().contains("Outside")); tick++) {
                goal = this.builderTick(goal != null).goal; // from the ground there's no way either
            }
            assertTrue("first the upper one: " + goal, goal.toString().contains("y=80"));
            this.stopsOnTheWay(goal, new BetterBlockPos(9, 64, 9));
            assertTrue("something stopped it on the way", this.builderTick(false).goal.toString().contains("y=80"));
            this.yard.stand(9, 64, 9);
            this.stopsOnTheWay(goal, new BetterBlockPos(9, 64, 9));
            this.builderTick(false);
            this.yard.stand(1, 64, 10);
        }
        final Goal goal = this.builderTick(false).goal;
        assertTrue("then the other: " + goal, goal.toString().contains("y=64") && !goal.toString().contains("y=80"));
    }

    /**
     * At a castle it climbed up in the yard for what was left between the towers. The first step that it put down there was
     * one inside the walls, and until those are gone it puts up none higher outside. So it turned round after four of them, went
     * down again, and so on for half an hour
     */
    @Test
    public void goesOnUpFromAYard() {
        this.castle(12, 75);
        PathingCommand command = this.builderTick(false);
        for (int tick = 0; tick < 20 && !this.mayClimbTo(command, 70); tick++) {
            command = this.builderTick(true);
        }
        assertTrue("up there it goes", this.mayClimbTo(command, 70));
        for (int y = 64; y < 68; y++) {
            this.climbsOnto(y);
            command = this.builderTick(false);
            assertTrue("and on from " + y, this.mayClimbTo(command, 70));
        }
    }

    /**
     * What was left on top of the tower was too far away to count as near, and the step that it had just climbed on did. So that
     * went first, and up it went again, one higher each time
     */
    @Test
    public void goesOnUpToWhatIsFarAboveIt() {
        this.yard.set(this.yard.settings.distanceTrim, true);
        this.castle(24, 87);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown")); // that way there was none
        for (int y = 64; y < 67; y++) {
            this.climbsOnto(y);
            for (int tick = 0; tick < 3; tick++) {
                final Goal goal = this.builderTick(false).goal;
                assertTrue("on from " + y + ": " + goal, goal.toString().contains("y=87") && !goal.toString().contains("y=6"));
            }
        }
    }

    /**
     * Three hung above each other beside a tower. It dug the lowest away from below to get on, went down again with its whole pillar, and
     * climbed up anew for the next one
     */
    @Test
    public void goesOnUpWhenItHasTakenTheLowestOfThemFromBelow() {
        this.castle(24, 87, 86, 85);
        PathingCommand command = this.builderTick(false);
        for (int tick = 0; tick < 20 && !this.mayClimbTo(command, 70); tick++) {
            command = this.builderTick(true);
        }
        for (int y = 64; y < 82; y++) {
            this.ground.isPlacing(new BlockPos(6, y, 6), new ItemStack(Items.DIRT));
            this.yard.put(6, y, 6, Blocks.DIRT);
            this.builder.onFooting(new BetterBlockPos(6, y, 6));
            this.yard.stand(6, y + 1, 6);
            this.builderTick(false);
        }
        this.yard.put(6, 85, 6, Blocks.AIR);
        this.builder.forgetLostFooting(); // as in every tick
        for (int tick = 0; tick < 5; tick++) {
            final Goal goal = this.builderTick(false).goal;
            assertTrue("on from there: " + goal, ("" + goal).contains("y=87"));
        }
    }

    /**
     * There had been no way to what was left on top of the tower, and then there was one. The first step that it climbed on
     * was the only one that it hadn't tried yet, so that went, and so on all around the castle
     */
    @Test
    public void goesOnUpToTheOneThatThereWasNoWayTo() {
        this.castle(24, 87);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        TestBaritone.set(BuilderProcess.class, this.builder, "noWayDown", new HashSet<>(Set.of(new BetterBlockPos(6, 87, 6))));
        this.builderTick(false);
        this.climbsOnto(64);
        for (int tick = 0; tick < 3; tick++) {
            final Goal goal = this.builderTick(false).goal;
            assertTrue("" + goal, goal.toString().contains("y=87") && !goal.toString().contains("y=64"));
        }
    }

    /**
     * It broke a window to get at a step under the roof. As soon as it was through it turned round to put the window back
     */
    @Test
    public void leavesTheWindowOpenUntilItHasTheStep() {
        this.castle(24, 87);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 64));
        this.builderTick(false);
        this.yard.put(5, 66, 8, Blocks.AIR);
        for (int tick = 0; tick < 3; tick++) {
            final Goal goal = this.builderTick(false).goal;
            assertTrue("" + goal, ("" + goal).contains("y=87") && !("" + goal).contains("y=66"));
        }
        this.yard.put(6, 87, 6, Blocks.AIR);
        for (int tick = 0; tick < 3; tick++) {
            this.builderTick(false);
        }
        final Goal goal = this.builderTick(false).goal;
        assertTrue("then it closes it: " + goal, goal == null || goal.toString().contains("y=66"));
    }

    /**
     * Half a minute for all of them together was too short in a hall. From then on it closed each hole in the roof as soon as it had
     * made it, and made the next one, until its two minutes were up
     */
    @Test
    public void leavesTheWindowOpenAsLongForTheNextStep() {
        this.castle(24, 87, 86);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        this.yard.inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        this.builderTick(false);
        this.yard.put(5, 66, 8, Blocks.AIR);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "ticksOpenForSteps", 598); // that one took so long
        this.yard.put(6, 86, 6, Blocks.AIR);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        for (int tick = 0; tick < 5; tick++) {
            final Goal goal = this.builderTick(false).goal;
            assertTrue("" + goal, ("" + goal).contains("y=87") && !("" + goal).contains("y=66"));
        }
    }

    /**
     * For two minutes it made one hole after another for the same three steps under a roof, as there was no time left to leave any of them open
     */
    @Test
    public void goesOnToOthersWhenTheWindowWasOpenForTooLong() {
        this.castle(24, 87, 80);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        this.yard.inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
        this.builderTick(false);
        this.yard.put(5, 66, 8, Blocks.AIR);
        Goal goal = this.builderTick(false).goal;
        assertTrue("" + goal, ("" + goal).contains("y=87") && !("" + goal).contains("y=80"));
        TestBaritone.set(BuilderProcess.class, this.builder, "ticksOpenForSteps", 600);
        this.builderTick(false);
        this.yard.put(5, 66, 8, Blocks.OAK_PLANKS);
        this.builderTick(false);
        while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown")) {
            this.builderTick(true);
        }
        goal = this.builderTick(false).goal;
        assertTrue("" + goal, ("" + goal).contains("y=80") && !("" + goal).contains("y=87"));
    }

    /**
     * A step had come back twice, so it gave up on those outside. As long as there weren't any fewer it then did so right away
     */
    @Test
    public void triesAgainToTakeDownWhatCameBack() {
        this.castle(24, 87);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "takesFootingDown", false);
        TestBaritone.set(BuilderProcess.class, this.builder, "cameBack", new HashMap<>(Map.of(new BetterBlockPos(8, 64, 8), 2)));
        this.builderTick(false);
        assertEquals(true, TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        TestBaritone.set(BuilderProcess.class, this.builder, "cameBack", new HashMap<>(Map.of(new BetterBlockPos(8, 64, 8), 4)));
        this.builderTick(false);
        assertEquals("twice more", false, TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
    }

    /**
     * A yard with a wall around it and a tower in the corner, all built, with one step left beside the tower. It stands in the yard
     */
    private SwarmTask castle(final int high, final int... left) {
        final BlockState[][][] castle = new BlockState[6][6][high];
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                Arrays.fill(castle[x][z], Blocks.AIR.defaultBlockState());
                for (int y = 0; y < (x == 0 && z == 0 ? high : x % 5 == 0 || z % 5 == 0 ? 3 : 0); y++) {
                    castle[x][z][y] = Blocks.OAK_PLANKS.defaultBlockState();
                    this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("castle.schem", castle);
        final List<int[]> steps = new ArrayList<>();
        for (final int y : left) {
            this.yard.put(6, y, 6, Blocks.DIRT);
            steps.add(new int[]{6, y, 6});
        }
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 64));
        this.yard.stand(8, 64, 8);
        final SwarmTask task = SwarmTask.build("w", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 64 + high, 13), null, List.of(), false, steps);
        this.start(task);
        return task;
    }

    private void climbsOnto(final int y) {
        this.ground.isPlacing(new BlockPos(8, y, 8), new ItemStack(Items.DIRT));
        this.yard.put(8, y, 8, Blocks.DIRT);
        this.builder.onFooting(new BetterBlockPos(8, y, 8));
        this.yard.stand(8, y + 1, 8);
    }

    private boolean mayClimbTo(final PathingCommand command, final int y) {
        return command instanceof final PathingCommandContext there && (Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown") && List.of(new BlockPos(3, y, 8), new BlockPos(6, y, 6)).stream().anyMatch(pos -> there.desiredCalcContext.costOfPlacingAt(pos.getX(), y, pos.getZ(), Blocks.AIR.defaultBlockState()) < COST_INF);
    }

    private void stopsOnTheWay(final Goal goal, final BetterBlockPos end) {
        final PathingBehavior pathing = this.yard.baritone.getPathingBehavior();
        final IPath way = new IPath() {
            @Override
            public List<IMovement> movements() {
                return List.of();
            }

            @Override
            public List<BetterBlockPos> positions() {
                return List.of(end);
            }

            @Override
            public Goal getGoal() {
                return goal;
            }

            @Override
            public int getNumNodesConsidered() {
                return 0;
            }
        };
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing, way));
        this.builderTick(false);
        TestBaritone.set(PathingBehavior.class, pathing, "current", null);
    }

    /**
     * The first one gets the whole building before the others have any of it. It went on like one that is alone
     */
    @Test
    public void hearsWhoElseIsAtWork() {
        final SwarmBox whole = new SwarmBox(0, 64, 0, 3, 68, 3);
        final SwarmTask alone = build(whole);
        final SwarmTask two = SwarmTask.build(alone.job, alone.file, alone.corner, whole, null, List.of(RIGHT), true, List.of());
        this.start(alone);
        assertEquals(true, TestBaritone.get(BuilderProcess.class, this.builder, "tidies"));
        assertTrue(alone.goesOnWith(two));
        this.ground.update(two);
        assertEquals(false, TestBaritone.get(BuilderProcess.class, this.builder, "tidies"));
        assertEquals("its steps are to stay now", true, TestBaritone.get(BuilderProcess.class, this.builder, "leavesSteps"));
        this.builder.build("house", new StaticSchematic(planks()), new Vec3i(0, 64, 0));
        assertEquals("but not those of the player's own build", false, TestBaritone.get(BuilderProcess.class, this.builder, "leavesSteps"));
    }

    /**
     * A courtyard without a gate, with steps on both sides of its wall. Over the wall it put up new ones each time, 902 times
     * the same one. After the second time it goes through, and closes that again
     */
    @Test
    public void goesThroughTheWallOnceItHasGoneBackAndForth() {
        this.fill(LEFT);
        this.fill(RIGHT);
        this.yard.stand(9, 64, 5);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 64));
        final SwarmTask all = build(new SwarmBox(0, 64, 0, 3, 68, 3));
        this.start(SwarmTask.build(all.job, all.file, all.corner, all.area, null, List.of(), false, List.of(new int[]{4, 64, 1})));
        PathingCommand command = null;
        for (int tick = 0; tick < 3; tick++) {
            command = this.builderTick(false);
        }
        assertFalse("there's another way", goesThroughTheWall(command));
        final BetterBlockPos beside = new BetterBlockPos(5, 64, 1);
        for (int time = 0; time < 3; time++) { // it comes and goes
            for (final Block block : new Block[]{Blocks.DIRT, Blocks.AIR}) {
                this.yard.put(beside.x, beside.y, beside.z, block);
                this.ground.isPlacing(beside, new ItemStack(Items.DIRT));
                for (int tick = 0; tick < 3; tick++) {
                    command = this.builderTick(false);
                }
            }
        }
        assertTrue("it goes round for ever", goesThroughTheWall(command));
    }

    /**
     * Its way went up in a part where somebody else was at work, and there the click was never let through
     */
    @Test
    public void mayClickWhereItMayClimb() {
        this.fill(LEFT);
        this.yard.put(4, 64, 0, Blocks.STONE);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        final IPlayerContext old = this.yard.baritone.getPlayerContext();
        final IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> method.getName().equals("objectMouseOver")
                ? new BlockHitResult(new Vec3(4.5, 65, 0.5), Direction.UP, new BlockPos(4, 64, 0), false) : method.invoke(old, args));
        TestBaritone.set(Baritone.class, this.yard.baritone, "playerContext", ctx);
        final SwarmProcess swarm = new SwarmProcess(this.yard.baritone);
        TestBaritone.set(Baritone.class, this.yard.baritone, "swarmProcess", swarm);
        final SwarmGround its = (SwarmGround) TestBaritone.get(SwarmProcess.class, swarm, "ground");
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(new SwarmBox(2, 64, 0, 5, 66, 3)), true, List.of());
        assertNull(its.begin(task));
        await(() -> {
            its.tick();
            return its.look(task).counted;
        });
        assertTrue("its way goes up there", new CalculationContext(this.yard.baritone).costOfPlacingAt(4, 65, 0, Blocks.AIR.defaultBlockState()) < COST_INF);
        this.yard.baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
        swarm.guardClicks();
        assertTrue("and then it never clicks", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * The place beside the door was somebody else's, and with a block in its hand it took the click on the door for one that
     * puts a block there. So it never opened it
     */
    @Test
    public void opensTheDoorWithABlockInItsHand() {
        this.fill(LEFT);
        this.yard.put(4, 64, 0, Blocks.OAK_DOOR);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIRT, 5));
        final IPlayerContext old = this.yard.baritone.getPlayerContext();
        final IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> method.getName().equals("objectMouseOver")
                ? new BlockHitResult(new Vec3(4.5, 64.5, 0), Direction.NORTH, new BlockPos(4, 64, 0), false) : method.invoke(old, args));
        TestBaritone.set(Baritone.class, this.yard.baritone, "playerContext", ctx);
        final SwarmProcess swarm = new SwarmProcess(this.yard.baritone);
        TestBaritone.set(Baritone.class, this.yard.baritone, "swarmProcess", swarm);
        final SwarmGround its = (SwarmGround) TestBaritone.get(SwarmProcess.class, swarm, "ground");
        final SwarmTask all = build(LEFT);
        final SwarmTask task = SwarmTask.build(all.job, all.file, all.corner, LEFT, null, List.of(new SwarmBox(4, 64, -1, 4, 66, -1)), false, List.of());
        assertNull(its.begin(task));
        await(() -> {
            its.tick();
            return its.look(task).counted;
        });
        this.yard.baritone.getInputOverrideHandler().setInputForceState(Input.CLICK_RIGHT, true);
        swarm.guardClicks();
        assertTrue("stands in front of it", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        this.yard.baritone.getInputOverrideHandler().setInputForceState(Input.SNEAK, true); // then it does put one there
        swarm.guardClicks();
        assertFalse(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
    }

    /**
     * The last fence of a bridge, that nobody gets to from inside because there is no inside. After two seconds it found a way,
     * forgot it as soon as it was on it, and so on, until somebody took the part away from it
     */
    @Test
    public void getsToTheLastFenceOfABridge() {
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        final BlockState[][][] bridge = new BlockState[10][3][5];
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < 5; y++) {
                    bridge[x][z][y] = y == 3 || (x == 0 || x == 9) && y < 3 ? planks : y == 4 && z != 1 ? Blocks.OAK_FENCE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    this.yard.put(3 + x, 64 + y, 4 + z, bridge[x][z][y]);
                }
            }
        }
        this.yard.file("bridge.schem", bridge);
        this.yard.put(11, 68, 4, Blocks.AIR);
        this.yard.stand(3, 68, 5);
        this.yard.set(this.yard.settings.pathingMaxChunkBorderFetch, 1_000_000);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_FENCE, 5));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.DIRT, 5));
        this.start(SwarmTask.build("w", "bridge.schem", new int[]{3, 64, 4}, new SwarmBox(3, 64, 4, 12, 68, 6), null, List.of(), true, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 100 && (command == null || command.goal == null || !command.goal.isInGoal(11, 68, 5)); tick++) {
            command = this.builderTick(false);
        }
        assertTrue(command.goal.isInGoal(11, 68, 5));
        final PathingBehavior pathing = this.yard.baritone.getPathingBehavior();
        final CalculationContext context = ((PathingCommandContext) command).desiredCalcContext;
        TestBaritone.set(PathingBehavior.class, pathing, "current", new PathExecutor(pathing,
                new AStarPathFinder(this.yard.feet, 3, 68, 5, command.goal, new Favoring(null, context), context).calculate(5000, 5000).getPath().get()));
        for (int tick = 0; tick < 3; tick++) {
            assertTrue("turns round", this.builder.onTick(false, false).goal.isInGoal(11, 68, 5));
        }
    }

    private static boolean goesThroughTheWall(final PathingCommand command) {
        return command instanceof PathingCommandContext && ((PathingCommandContext) command).desiredCalcContext.breakCostMultiplierAt(LEFT.minX, LEFT.minY, LEFT.minZ, Blocks.OAK_PLANKS.defaultBlockState()) < COST_INF;
    }

    /**
     * What could be clicked on is there now, and for two seconds it still thought that there was nowhere to stand
     */
    @Test
    public void looksAgainAfterEachBlock() {
        final BlockState[][][] two = new BlockState[1][1][2];
        two[0][0][0] = Blocks.OAK_PLANKS.defaultBlockState();
        two[0][0][1] = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        this.yard.file("two.schem", two);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_STAIRS, 1));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.OAK_PLANKS, 1));
        this.yard.someoneAt("Alpha", 8.5, 65, 8.5); // so that it goes on looking for somewhere to stand
        this.yard.stand(8, 64, 14);
        this.start(SwarmTask.build("w", "two.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of()));
        for (int tick = 0; tick < 3; tick++) {
            this.builderTick(false);
        }
        this.yard.put(8, 64, 8, Blocks.OAK_PLANKS);
        Goal goal = null;
        for (int tick = 0; tick < 3; tick++) {
            goal = this.builderTick(false).goal;
        }
        assertNotNull(goal);
        assertTrue(goal.isInGoal(8, 64, 10) || goal.isInGoal(8, 64, 9));
        assertFalse("from behind they'd be the wrong way round", goal.isInGoal(8, 64, 6));
    }

    /**
     * Four by four and four high, hollow, without a door. It closed the last hole from inside, had to break out again to get to
     * its chest, and that went on until nobody looked any more
     */
    @Test
    public void closesTheLastHoleFromOutside() {
        final BlockState[][][] box = new BlockState[4][4][4];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                for (int y = 0; y < 4; y++) {
                    final boolean inside = x % 3 != 0 && z % 3 != 0 && y % 3 != 0;
                    box[x][z][y] = (inside ? Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    if (!inside && !(x == 0 && z == 1 && (y == 1 || y == 2))) {
                        this.yard.put(4 + x, 64 + y, 4 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("box.schem", box);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(5, 65, 5);
        this.start(SwarmTask.build("w", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 64, 4, 7, 67, 7), null, List.of()));
        Goal goal = this.builderTick(false).goal;
        assertNotNull("it doesn't place it from in there", goal);
        assertFalse(goal.isInGoal(5, 65, 5));
        assertTrue(goal.isInGoal(3, 65, 5) || goal.isInGoal(3, 64, 5));
        final BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        assertEquals("not up through the ceiling, that would be the next hole", COST_INF, this.builder.new BuilderCalculationContext().breakCostMultiplierAt(5, 67, 5, planks), 0);
        this.builderTick(true);
        assertTrue("unless there's no other way", this.builder.new BuilderCalculationContext().breakCostMultiplierAt(5, 67, 5, planks) < COST_INF);
        this.builderTick(true);
        assertNull("unless there's no other way", this.builderTick(false).goal);
    }

    /**
     * It went back in through the last hole for what somebody had stood on, had to put something there again to get out, and in
     * one house of fifty was shut in and dug its way out below the floor
     */
    @Test
    public void takesStepsOutThroughTheHoleAboveThem() {
        final BlockState[][][] box = new BlockState[4][4][4];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                for (int y = 0; y < 4; y++) {
                    final boolean inside = x % 3 != 0 && z % 3 != 0 && y % 3 != 0;
                    box[x][z][y] = (inside ? Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    if (!inside && !(x == 1 && z == 1 && y == 3)) {
                        this.yard.put(4 + x, 64 + y, 4 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.put(5, 65, 5, Blocks.DIRT);
        this.yard.file("box.schem", box);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(1, 64, 1);
        final SwarmTask ceiling = SwarmTask.build("w", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 67, 4, 7, 67, 7), null, List.of());
        this.start(ceiling);
        Goal goal = this.builderTick(false).goal;
        assertNotNull(goal);
        assertTrue("from the edge of the hole", goal.isInGoal(6, 68, 5) && goal.isInGoal(5, 68, 6));
        assertFalse("not in there", goal.isInGoal(5, 66, 5) || goal.isInGoal(6, 65, 5) || goal.isInGoal(5, 68, 5));
        this.ground.look(ceiling);
        assertEquals("somebody else's, but it's in the way", 1, this.ground.look(ceiling).extra);
        this.builderTick(true); // not around it
        this.builderTick(true);
        this.builderTick(true);
        goal = this.builderTick(false).goal;
        assertTrue("unless there's no other way", goal.isInGoal(5, 66, 5) || goal.isInGoal(6, 65, 5) || goal.isInGoal(5, 68, 5));

        this.yard.put(5, 65, 5, Blocks.AIR);
        this.start(SwarmTask.build("x", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 67, 4, 7, 67, 7), null, List.of()));
        goal = this.builderTick(false).goal;
        assertTrue("then it's closed", goal.isInGoal(5, 68, 5) || goal.isInGoal(6, 68, 5));

        // at a big build the steps stay until all of it stands, and the last block of a keep's roof waited for that for good
        this.yard.put(5, 65, 5, Blocks.DIRT);
        this.yard.stand(1, 64, 1);
        for (final boolean leave : new boolean[]{false, true}) {
            this.start(SwarmTask.build(leave ? "y" : "z", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 67, 4, 7, 67, 7), null, List.of(), leave, List.of()));
            goal = this.builderTick(false).goal;
            assertEquals(leave, goal.isInGoal(5, 68, 5));
        }
    }

    /**
     * Outside of a castle's tower one of them stepped up on its way to what was inside, took that step away again, and so on for
     * more than a minute
     */
    @Test
    public void leavesTheStepThatItKeepsPuttingThere() {
        final BlockState[][][] yard = new BlockState[10][10][4];
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                for (int y = 0; y < 4; y++) {
                    yard[x][z][y] = (y == 0 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                }
                this.yard.put(5 + x, 64, 5 + z, Blocks.OAK_PLANKS);
            }
        }
        this.yard.file("yard.schem", yard);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(13, 65, 13, Blocks.DIRT);
        this.yard.stand(5, 65, 6);
        this.start(SwarmTask.build("a", "yard.schem", new int[]{5, 64, 5}, new SwarmBox(4, 64, 4, 15, 68, 15), null, List.of()));
        for (int i = 0; i < 4; i++) { // what it climbed on itself is left then, and goes like all the rest
            this.builderTick(true);
        }
        for (int times = 0; times <= 3; times++) {
            this.yard.put(10, 66, 6, Blocks.DIRT);
            this.builderTick(false);
            this.builderTick(false);
            final Goal goal = this.builderTick(false).goal;
            assertTrue(goal + "", goal.isInGoal(12, 65, 13));
            assertEquals("after " + times + " times " + goal, times < 3, goal.isInGoal(10, 65, 6) || goal.isInGoal(9, 66, 6));
            this.yard.put(10, 66, 6, Blocks.AIR);
            this.builderTick(false);
            this.builderTick(false);
        }
        final PathExecutor up = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathExecutor.class, up, "path", Proxy.newProxyInstance(IPath.class.getClassLoader(), new Class<?>[]{IPath.class}, (proxy, method, args) -> method.getName().equals("getGoal") ? new GoalBlock(10, 69, 6)
                : method.getName().equals("getDest") ? new BetterBlockPos(10, 69, 6) : List.of()));
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", up);
        ((Map<?, ?>) TestBaritone.get(BuilderProcess.class, this.builder, "cameBack")).clear();
        TestBaritone.set(BuilderProcess.class, this.builder, "comesBack", new Long2IntOpenHashMap());
        for (int times = 0; times < 12; times++) { // all that while he goes up there
            this.yard.put(10, 66, 6, times % 2 == 0 ? Blocks.DIRT : Blocks.AIR);
            this.builderTick(false);
            this.builderTick(false);
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", false);
        assertTrue("stops halfway", this.builder.new BuilderCalculationContext().costOfPlacingAt(10, 67, 6, Blocks.AIR.defaultBlockState()) < COST_INF);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", null);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", false);
        assertEquals("the same again", COST_INF, this.builder.new BuilderCalculationContext().costOfPlacingAt(10, 67, 6, Blocks.AIR.defaultBlockState()), 0);
    }

    /**
     * At a castle's wall two steps hung high up. One of them climbed up the tower beside it, couldn't get at them from there, came
     * down again, and did so for minutes
     */
    @Test
    public void climbsUpOnceForAStepThatItCantGetAt() {
        final BlockState[][][] yard = new BlockState[10][10][10];
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                for (int y = 0; y < 10; y++) {
                    yard[x][z][y] = (y == 0 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                }
                this.yard.put(5 + x, 64, 5 + z, Blocks.OAK_PLANKS);
            }
        }
        this.yard.file("yard.schem", yard);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        final BetterBlockPos high = new BetterBlockPos(13, 72, 13);
        final BetterBlockPos own = new BetterBlockPos(6, 65, 6);
        this.yard.put(high.x, high.y, high.z, Blocks.DIRT);
        this.yard.stand(5, 65, 5);
        this.start(SwarmTask.build("a", "yard.schem", new int[]{5, 64, 5}, new SwarmBox(4, 64, 4, 15, 74, 15), null, List.of()));
        String goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("GoalGetToBlock" + high.toString().replace("BetterBlockPos", "")));
        assertTrue("goes up beside it", ((PathingCommandContext) this.builderTick(true)).desiredCalcContext.costOfPlacingAt(high.x, 66, high.z - 1, Blocks.AIR.defaultBlockState()) < COST_INF);
        this.yard.put(own.x, own.y, own.z, Blocks.DIRT);
        this.builder.onFooting(own);
        this.builderTick(false);
        PathingCommand command = this.builderTick(true); // from up there it can't get at it either
        for (int i = 0; i < 5; i++) {
            assertFalse(command.goal + "", command.goal != null && command.goal.toString().contains("x=" + high.x)); // it takes its own one back first
            command = this.builderTick(false);
        }
        this.yard.put(own.x, own.y, own.z, Blocks.AIR);
        for (int i = 0; i < 5; i++) {
            goal = this.builderTick(false).goal.toString(); // like any other block now
            assertTrue(goal, goal.contains("GoalBreak" + high.toString().replace("BetterBlockPos", "")));
        }
    }

    /**
     * With the last hole in a keep's roof closed from on top of it, one of them opened it again for what it had climbed on in the
     * attic, and so on. And on its long way up there it came down after each search, for the last step that it had put there
     */
    @Test
    public void closesTheRoofFromInsideAndKeepsItsStepsUntilThen() {
        final BlockState[][][] hut = new BlockState[7][7][6];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 6; y++) {
                    final boolean isWall = (x == 0 || x == 6 || z == 0 || z == 6) && !(x == 0 && z == 3 && y < 3);
                    hut[x][z][y] = (isWall || y == 5 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if ((isWall || y == 5) && !(x == 3 && z == 3)) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("hut.schem", hut);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.stand(6, 64, 6);
        this.start(SwarmTask.build("a", "hut.schem", new int[]{5, 64, 5}, new SwarmBox(5, 64, 5, 11, 69, 11), null, List.of()));
        Goal goal = this.builderTick(false).goal;
        assertTrue(goal + "", goal.isInGoal(8, 67, 8) && goal.isInGoal(8, 66, 9));
        assertFalse(goal + "", goal.isInGoal(8, 68, 8) || goal.isInGoal(8, 65, 8));
        this.yard.put(8, 65, 8, Blocks.DIRT);
        this.yard.stand(8, 66, 8);
        final PathingCommand command = this.builderTick(false);
        assertEquals(command.goal + "", PathingCommandType.CANCEL_AND_SET_GOAL, command.commandType);
        assertNull("looks up at it", command.goal);
        this.yard.put(8, 65, 8, Blocks.AIR);
        this.yard.stand(6, 64, 6);
        final BetterBlockPos step = new BetterBlockPos(8, 64, 8);
        for (final boolean own : new boolean[]{false, true}) {
            this.yard.put(step.x, step.y, step.z, Blocks.DIRT);
            if (own) {
                this.builder.onFooting(step);
            }
            goal = this.builderTick(false).goal;
            assertEquals(goal + "", own, goal != null && !goal.toString().contains("GoalBreak"));
            this.yard.put(step.x, step.y, step.z, Blocks.AIR);
            this.builderTick(false);
        }
    }

    /**
     * While there are steps in the rooms it puts nothing down high up outside. So for one that hung on the far side of a keep's wall it
     * climbed up in there, and never got to it
     */
    @Test
    public void takesTheStepsInsideFirst() {
        final BlockState[][][] hut = new BlockState[7][7][12];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 12; y++) {
                    final boolean isWall = Math.max(Math.abs(x - 3), Math.abs(z - 3)) == 2 && !(x == 1 && z == 3 && y < 3);
                    hut[x][z][y] = (isWall ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isWall) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("hut.schem", hut);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 73, 11, Blocks.DIRT);
        this.yard.put(7, 71, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 8);
        this.start(SwarmTask.build("a", "hut.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        String goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("x=7,y=71,z=8") && !goal.contains("x=8,y=73,z=11"));
        this.yard.put(7, 71, 8, Blocks.AIR);
        this.builderTick(false);
        goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("x=8,y=73,z=11"));
    }

    /**
     * With something nearer by it forgot what was far away in there, went up to the one outside, and was halfway up when it came to mind
     */
    @Test
    public void remembersTheStepsInsideFarAway() {
        final BlockState[][][] hut = new BlockState[7][7][12];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 12; y++) {
                    final boolean isWall = Math.max(Math.abs(x - 3), Math.abs(z - 3)) == 2 && !(x == 1 && z == 3 && y < 3);
                    hut[x][z][y] = (isWall ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isWall) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("hut.schem", hut);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 73, 11, Blocks.DIRT);
        this.yard.put(7, 75, 8, Blocks.DIRT);
        this.yard.put(4, 64, 12, Blocks.DIRT);
        this.yard.stand(3, 64, 13);
        this.start(SwarmTask.build("a", "hut.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        final String goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("x=7,y=75,z=8") && !goal.contains("x=8,y=73,z=11"));
    }

    /**
     * From below it would have been shut in, and it was the same above. It went out through the wall and came back in, for ever
     */
    @Test
    public void closesTheFloorBetweenTwoClosedRooms() {
        final BlockState[][][] tower = new BlockState[7][7][9];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < 9; y++) {
                    final boolean isThere = x == 0 || x == 6 || z == 0 || z == 6 || y % 4 == 0;
                    tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isThere && !(x == 3 && y == 4 && z == 3)) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 65, 8, Blocks.DIRT);
        this.yard.stand(8, 66, 8);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 75, 14), null, List.of()));
        final PathingCommand command = this.builderTick(false);
        assertEquals(command.goal + "", PathingCommandType.CANCEL_AND_SET_GOAL, command.commandType);
        assertNull("looks up at it", command.goal);
    }

    /**
     * From the top of a keep's wall to a step on the outside it dug down through eight blocks of that wall, and two more fell into it
     */
    @Test
    public void doesNotDigDownThroughAWall() {
        final BlockState[][][] wall = new BlockState[7][1][12];
        for (int x = 0; x < 7; x++) {
            for (int y = 0; y < 12; y++) {
                wall[x][0][y] = Blocks.OAK_PLANKS.defaultBlockState();
                this.yard.put(5 + x, 64 + y, 5, Blocks.OAK_PLANKS);
            }
        }
        this.yard.file("wall.schem", wall);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 70, 6, Blocks.DIRT);
        this.yard.stand(3, 64, 8);
        this.start(SwarmTask.build("a", "wall.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", true);
        final CalculationContext context = this.builder.new BuilderCalculationContext();
        assertTrue("through it, if need be", context.breakCostMultiplierAt(8, 74, 5, Blocks.OAK_PLANKS.defaultBlockState()) < COST_INF);
        final MutableMoveResult down = new MutableMoveResult();
        Moves.DOWNWARD.apply(context, 8, 76, 5, down);
        assertTrue("dug down", down.cost >= COST_INF);
    }

    /**
     * High up in a tower without a door lay some steps, and as they were inside it put nothing down outside to get up there
     */
    @Test
    public void climbsOutsideToAClosedRoom() {
        for (final boolean hasDoor : new boolean[]{false, true}) {
            final BlockState[][][] tower = new BlockState[7][7][12];
            for (int x = 0; x < 7; x++) {
                for (int z = 0; z < 7; z++) {
                    final int off = Math.max(Math.abs(x - 3), Math.abs(z - 3));
                    for (int y = 0; y < 12; y++) {
                        final boolean isThere = (off == 2 && !(hasDoor && x == 1 && z == 3 && y > 0 && y < 3)) || off < 2 && (y == 0 || y == 11);
                        tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                        this.yard.put(5 + x, 64 + y, 5 + z, isThere ? Blocks.OAK_PLANKS : Blocks.AIR);
                    }
                }
            }
            this.yard.file("tower" + hasDoor + ".schem", tower);
            this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 32));
            this.yard.put(8, 74, 8, Blocks.DIRT);
            this.yard.stand(3, 64, 4);
            this.start(SwarmTask.build("a", "tower" + hasDoor + ".schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
            this.builderTick(false);
            final BuilderProcess.BuilderCalculationContext context = this.builder.new BuilderCalculationContext();
            assertEquals("door " + hasDoor, hasDoor, context.costOfPlacingAt(5, 71, 8, Blocks.AIR.defaultBlockState()) > 150);
        }
    }

    /**
     * It had climbed up in a closed tower, came out through the wall and closed that behind it, with its steps still in there
     */
    @Test
    public void leavesTheWallOpenUntilItsStepsAreOut() {
        final BlockState[][][] tower = new BlockState[7][7][12];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                final int off = Math.max(Math.abs(x - 3), Math.abs(z - 3));
                for (int y = 0; y < 12; y++) {
                    final boolean isThere = off == 2 || off < 2 && (y == 0 || y == 11);
                    tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isThere && !(x == 1 && y == 2 && z == 3)) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 70, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 4);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        this.builderTick(false);
        String goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("x=8,y=70,z=8") && !goal.contains("x=6,y=66,z=8"));
        this.yard.put(8, 70, 8, Blocks.AIR);
        this.builderTick(false);
        goal = this.builderTick(false).goal.toString();
        assertTrue(goal, goal.contains("x=6,y=66,z=8"));
        this.yard.stand(8, 65, 8);
        this.builderTick(false);
        assertEquals("climbs out, and leaves that in there", COST_INF, this.builder.new BuilderCalculationContext().costOfPlacingAt(8, 65, 8, Blocks.AIR.defaultBlockState()), 0);
        final BetterBlockPos own = new BetterBlockPos(8, 65, 8);
        this.yard.put(own.x, own.y, own.z, Blocks.DIRT);
        this.yard.stand(8, 66, 8);
        TestBaritone.set(BuilderProcess.class, this.builder, "onItsWay", new HashSet<>(List.of(own)));
        goal = this.builderTick(false).goal.toString();
        assertTrue("with a step that it has just put there it forgot the hole, " + goal, goal.contains("x=6,y=66,z=8"));
    }

    /**
     * From far off it found no way to the step in the tip of a tower. Up there it opened the wall, went in and closed it at once,
     * then the next side of it, and so on round and round
     */
    @Test
    public void leavesTheWallOpenThoughItFoundNoWayBefore() throws ReflectiveOperationException {
        final BlockState[][][] tower = new BlockState[7][7][12];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                final int off = Math.max(Math.abs(x - 3), Math.abs(z - 3));
                for (int y = 0; y < 12; y++) {
                    final boolean isThere = off == 2 || off < 2 && (y == 0 || y == 11);
                    tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isThere) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 73, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 4);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "rooms", null); // as after a search that found no way at all
        this.yard.put(6, 73, 8, Blocks.AIR);
        this.builderTick(false);
        final Method waits = BuilderProcess.class.getDeclaredMethod("waitsToClose", BuilderProcess.BuilderCalculationContext.class, int.class, int.class, int.class);
        waits.setAccessible(true);
        assertTrue((boolean) waits.invoke(this.builder, this.builder.new BuilderCalculationContext(), 6, 73, 8));
    }

    /**
     * It had come up outside to close a hole that it had made itself. As that was all there was left to place, it took its steps away first
     */
    @Test
    @SuppressWarnings("unchecked")
    public void keepsItsStepsForAHoleFurtherUpThatItHasMade() {
        final BlockState[][][] tower = new BlockState[3][3][12];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < 12; y++) {
                    tower[x][z][y] = Blocks.OAK_PLANKS.defaultBlockState();
                    this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.OAK_PLANKS, 5));
        final BetterBlockPos hole = new BetterBlockPos(6, 75, 6);
        this.yard.put(hole.x, hole.y, hole.z, Blocks.AIR);
        final List<int[]> steps = new ArrayList<>();
        for (int y = 64; y < 70; y++) {
            this.yard.put(8, y, 6, Blocks.DIRT);
            steps.add(new int[]{8, y, 6});
        }
        this.yard.put(5, 72, 9, Blocks.DIRT); // this one is further up, until it's half way there
        steps.add(new int[]{5, 72, 9});
        this.yard.stand(8, 70, 6);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 12, 78, 12), null, List.of(), false, steps));
        PathingCommand command = this.builderTick(false);
        ((Map<BetterBlockPos, Integer>) TestBaritone.get(BuilderProcess.class, this.builder, "undone")).put(hole, 1);
        for (int i = 0; i < 3; i++) {
            command = this.builderTick(false);
        }
        assertTrue(command.goal + "", command.goal != null && !command.goal.toString().contains("GoalBreak"));
        // its way there leads over the roof beside it, and from up there it went down for them again
        this.yard.put(13, 75, 13, Blocks.STONE);
        this.yard.stand(13, 76, 13);
        command = this.builderTick(false);
        assertTrue(command.goal + "", command.goal != null && !command.goal.toString().contains("GoalBreak"));
        this.yard.stand(8, 70, 6);
        // it had closed it, and opened it once more to get to them
        ((Map<BetterBlockPos, Integer>) TestBaritone.get(BuilderProcess.class, this.builder, "undone")).put(hole, 2);
        command = this.builderTick(false);
        assertTrue(command.goal + "", command.goal != null && command.goal.toString().contains("GoalBreak"));
    }

    /**
     * At a keep it ran to where the way to one of its last steps ended, from there to where the way to another one did, and back,
     * for two minutes. On each round it put a few new ones under itself and took them away again, and then began to count anew
     */
    @Test
    @SuppressWarnings("unchecked")
    public void doesNotForgetWhereWaysEndForNewStepsThatItTakesAwayAgain() throws ReflectiveOperationException {
        final SwarmTask task = this.castle(24, 87);
        this.start(task);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "tidies", true);
        final Method goes = BuilderProcess.class.getDeclaredMethod("goesFromTheTop", BuilderProcess.BuilderCalculationContext.class, Set.class);
        goes.setAccessible(true);
        final Set<BlockPos> ends = (Set<BlockPos>) TestBaritone.get(BuilderProcess.class, this.builder, "endsShort");
        final Set<BetterBlockPos> steps = new HashSet<>();
        for (int x = 0; x < 4; x++) {
            this.yard.put(x, 64, 1, Blocks.DIRT);
            steps.add(new BetterBlockPos(x, 64, 1));
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "stepsToGo", 0);
        TestBaritone.set(BuilderProcess.class, this.builder, "fewestToGo", Integer.MAX_VALUE);
        final BetterBlockPos added = new BetterBlockPos(3, 64, 1);
        steps.remove(added);
        goes.invoke(this.builder, this.builder.new BuilderCalculationContext(), steps);
        ends.add(new BlockPos(9, 70, 9));
        steps.add(added);
        goes.invoke(this.builder, this.builder.new BuilderCalculationContext(), steps);
        steps.remove(added);
        goes.invoke(this.builder, this.builder.new BuilderCalculationContext(), steps);
        assertEquals("that was only a new one", 1, ends.size());
        steps.remove(new BetterBlockPos(2, 64, 1));
        goes.invoke(this.builder, this.builder.new BuilderCalculationContext(), steps);
        assertTrue("one less, so there may be a way now", ends.isEmpty());
    }

    /**
     * At a castle two of them stood in a tower room without a door for four minutes. Their own steps were somewhere else, and all
     * around them was for the others to clear up, so they couldn't dig there
     */
    @Test
    public void digsItselfOutWhereOthersAreAtWorkOnlyWhenItIsShutInThere() {
        this.closedTower();
        final SwarmTask task = SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null,
                List.of(new SwarmBox(5, 64, 5, 9, 69, 9), new SwarmBox(2, 64, 12, 14, 78, 14)), false, List.<int[]>of(new int[]{12, 64, 7}));
        this.start(task);
        this.builderTick(false);
        assertTrue("that's for the others", new CalculationContext(this.yard.baritone).isPossiblyProtected(9, 65, 7));
        TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
        assertFalse("it looks once more", this.ground.look(task).noWay);
        final CalculationContext shutIn = new CalculationContext(this.yard.baritone);
        assertFalse(shutIn.isPossiblyProtected(9, 65, 7));
        assertTrue("not where it isn't", shutIn.isPossiblyProtected(7, 65, 13));
        this.yard.stand(11, 64, 7);
        this.ground.look(task);
        assertTrue("outside it leaves that alone again", new CalculationContext(this.yard.baritone).isPossiblyProtected(9, 65, 7));
    }

    private static final SwarmBox HALF_A_TOWER = new SwarmBox(5, 64, 5, 7, 69, 9);

    /**
     * The planner says all of it again a few times a second. With that it was forbidden again at once, for good
     */
    @Test
    public void goesOnDiggingItselfOutWhenItIsToldTheSameAgain() {
        this.closedTower();
        final SwarmTask task = this.besideTheTower(HALF_A_TOWER, new SwarmBox(8, 64, 5, 9, 69, 9));
        this.start(task);
        this.builderTick(false);
        TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
        assertFalse(this.ground.look(task).noWay);
        assertFalse(new CalculationContext(this.yard.baritone).isPossiblyProtected(5, 65, 7));
        final SwarmTask again = this.besideTheTower(new SwarmBox(5, 64, 5, 7, 69, 9), new SwarmBox(8, 64, 5, 9, 69, 9));
        assertTrue(task.goesOnWith(again));
        this.ground.update(again);
        assertFalse("said again", new CalculationContext(this.yard.baritone).isPossiblyProtected(5, 65, 7));
        assertTrue(new CalculationContext(this.yard.baritone).isPossiblyProtected(9, 65, 7));
        this.yard.stand(8, 65, 7);
        TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
        assertFalse(this.ground.look(again).noWay);
        assertFalse("in the other half of it", new CalculationContext(this.yard.baritone).isPossiblyProtected(9, 65, 7));
    }

    private void closedTower() {
        final BlockState[][][] tower = new BlockState[5][5][6];
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                for (int y = 0; y < 6; y++) {
                    final boolean isThere = x == 0 || z == 0 || x == 4 || z == 4 || y == 0 || y == 5;
                    tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isThere) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.put(12, 64, 7, Blocks.DIRT);
        this.yard.stand(7, 65, 7);
    }

    private SwarmTask besideTheTower(final SwarmBox... others) {
        return SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of(others), false, List.<int[]>of(new int[]{12, 64, 7}));
    }

    /**
     * The same for one that clears up: it had taken its last step away somewhere else, and stood on one that hung there
     */
    @Test
    public void climbsOnWhatItBuildsWithWhenItClearsUpAndHasNothingElse() {
        final SwarmTask task = this.castle(24, 87);
        this.yard.inventory.setItem(0, ItemStack.EMPTY);
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_PLANKS, 64));
        this.yard.put(11, 80, 11, Blocks.DIRT);
        this.yard.stand(11, 81, 11);
        TestBaritone.set(SwarmGround.class, this.ground, "anyWay", true);
        for (int i = 0; i < 2; i++) { // a jump first
            assertFalse(new CalculationContext(this.yard.baritone).hasThrowaway);
            TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
            assertFalse(this.ground.look(task).noWay);
        }
        assertTrue(new CalculationContext(this.yard.baritone).hasThrowaway);
        TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
        assertTrue("and no more than that", this.ground.look(task).noWay);
    }

    /**
     * With no way down from the tower of a castle two of them built a bridge to the next one, in the air above all of it. Nobody looks for steps
     * up there, so seven of them stayed
     */
    @Test
    public void putsNothingAboveTheBuildHoweverHardItIsToGetOn() {
        final SwarmTask task = this.castle(24, 87);
        for (int i = 0; i < 4 && !(Boolean) TestBaritone.get(SwarmGround.class, this.ground, "anyWay"); i++) {
            TestBaritone.set(BuilderProcess.class, this.builder, "noWayForPart", true);
            this.ground.look(task);
        }
        final CalculationContext anyWay = new CalculationContext(this.yard.baritone);
        assertTrue("on its top", anyWay.mayPlaceAt(8, 89, 8));
        assertFalse("not where nobody looks for it", anyWay.mayPlaceAt(8, 90, 8) || anyWay.mayPlaceAt(12, 95, 12));
        assertTrue("out of a hole further away", anyWay.mayPlaceAt(20, 60, 8) && anyWay.mayPlaceAt(20, 90, 8));
    }

    /**
     * In a closed tower each climb for the last hole made the steps in there dearer, until it climbed up through the wall, and that left
     * the next hole
     */
    @Test
    public void climbsInTheRoomForAHoleHoweverOftenItHasBeenThere() {
        this.castle(24);
        this.yard.put(5, 80, 5, Blocks.AIR);
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_PLANKS, 64));
        PathingCommand command;
        do {
            command = this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        for (int i = 0; i < 20 && !(command instanceof PathingCommandContext); i++) {
            command = this.builderTick(false);
        }
        assertTrue(command.commandType + " " + command.goal, command instanceof PathingCommandContext);
        final CalculationContext before = ((PathingCommandContext) command).desiredCalcContext;
        final double once = before.costOfPlacingAt(7, 76, 7, Blocks.AIR.defaultBlockState());
        TestBaritone.set(BuilderProcess.class, this.builder, "digsToSteps", true);
        ((Map<BetterBlockPos, Integer>) TestBaritone.get(BuilderProcess.class, this.builder, "cameBack")).put(new BetterBlockPos(7, 76, 7), 5);
        TestBaritone.set(BuilderProcess.class, this.builder, "stepsCameBack", 9);
        command = this.builderTick(false);
        final CalculationContext then = ((PathingCommandContext) command).desiredCalcContext;
        final double again = then.costOfPlacingAt(7, 76, 7, Blocks.AIR.defaultBlockState());
        assertTrue(once + " " + again, again > once && again < once + 50);
    }

    /**
     * Four of them broke two hundred blocks of a castle while they built it, and a tenth of those was never found again
     */
    @Test
    public void ratherGoesRoundThanThroughABigBuildWhileItGoesUp() {
        this.castle(12);
        this.yard.stand(1, 64, 1);
        final BlockState wall = this.yard.world().getBlockState(new BlockPos(5, 66, 8));
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "castle.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 13, 76, 13), null, List.of(), false, List.of(new int[]{8, 66, 8})));
        for (int i = 0; i < 5; i++) {
            this.builderTick(false);
        }
        TestBaritone.set(BuilderProcess.class, this.builder, "mayBreakKept", true); // there was no way without
        TestBaritone.set(BuilderProcess.class, this.builder, "tidies", false);
        final List<Double> costs = new ArrayList<>();
        for (final boolean goesUp : new boolean[]{false, true}) {
            this.builder.leavesSteps(goesUp);
            costs.add(this.builder.new BuilderCalculationContext().breakCostMultiplierAt(5, 66, 8, wall));
        }
        assertEquals("" + costs, 2.5 * costs.get(0), costs.get(1), 0);
    }

    /**
     * With a single dirt left it put that under itself, got no further, took it out again and began anew, for five minutes
     */
    @Test
    public void climbsOnWhatItBuildsWithWhenItsDirtWontDo() {
        final SwarmTask task = this.castle(24, 87);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 2));
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_PLANKS, 64));
        final PathExecutor up = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", up);
        final Set<BlockPos> places = new HashSet<>(Set.of(new BlockPos(5, 80, 5), new BlockPos(8, 64, 8), new BlockPos(8, 65, 8))); // the first of them belongs there
        TestBaritone.set(PathExecutor.class, up, "toPlace", places);
        this.ground.look(task);
        assertFalse("has enough", (Boolean) TestBaritone.get(SwarmGround.class, this.ground, "climbsOnAnything"));
        places.add(new BlockPos(8, 66, 8));
        this.ground.look(task);
        assertTrue((Boolean) TestBaritone.get(SwarmGround.class, this.ground, "climbsOnAnything"));
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", null);
    }

    /**
     * At a castle it wanted to close a hole when it stood on a step, and to get another step when it stood below it. So it jumped up
     * and down there for six minutes
     */
    @Test
    public void goesThereAfterItHasTurnedRoundTooOften() throws ReflectiveOperationException {
        this.castle(24, 87, 80);
        do {
            this.builderTick(true);
        } while ((Boolean) TestBaritone.get(BuilderProcess.class, this.builder, "takesFootingDown"));
        final Method sees = BuilderProcess.class.getDeclaredMethod("seesItThrough", Goal.class, BetterBlockPos.class);
        sees.setAccessible(true);
        final BetterBlockPos below = new BetterBlockPos(9, 64, 9);
        final BetterBlockPos onIt = new BetterBlockPos(9, 65, 10);
        for (int i = 0; i < 2; i++) {
            assertEquals(new GoalBlock(2, 64, 2), sees.invoke(this.builder, new GoalBlock(2, 64, 2), below));
            assertEquals(new GoalBlock(20, 64, 20), sees.invoke(this.builder, new GoalBlock(20, 64, 20), onIt));
        }
        assertEquals(new GoalBlock(2, 64, 2), sees.invoke(this.builder, new GoalBlock(2, 64, 2), below));
        for (int i = 0; i < 30; i++) {
            assertEquals("turns round again", new GoalBlock(2, 64, 2), sees.invoke(this.builder, new GoalBlock(20, 64, 20), onIt));
        }
        assertEquals("is there", new GoalBlock(20, 64, 20), sees.invoke(this.builder, new GoalBlock(20, 64, 20), new BetterBlockPos(2, 64, 2)));
        for (int i = 0; i < 3; i++) {
            sees.invoke(this.builder, new GoalBlock(2, 64, 2), below);
            sees.invoke(this.builder, new GoalBlock(20, 64, 20), onIt);
        }
        this.yard.put(6, 80, 6, Blocks.AIR);
        this.builderTick(false);
        assertEquals("got on", new GoalBlock(20, 64, 20), sees.invoke(this.builder, new GoalBlock(20, 64, 20), onIt));
    }

    /**
     * A step that hangs on a tower, two blocks below the top. From beside it there's no way down without the next one
     */
    @Test
    public void takesAStepThatHangsOnAWallFromTheEdgeAboveIt() {
        final BlockState[][][] tower = new BlockState[3][3][12];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                for (int y = 0; y < 12; y++) {
                    tower[x][z][y] = Blocks.OAK_PLANKS.defaultBlockState();
                    this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 74, 6, Blocks.DIRT);
        this.yard.stand(5, 76, 6);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 12, 78, 12), null, List.of(), false, List.of(new int[]{8, 74, 6})));
        PathingCommand command = null;
        for (int i = 0; i < 4; i++) {
            command = this.builderTick(false);
        }
        assertTrue(command.goal + "", command.goal != null && command.goal.isInGoal(7, 76, 6));
        assertFalse("it can't see it from there", command.goal.isInGoal(6, 76, 6));
        this.yard.stand(7, 76, 6);
        for (int i = 0; i < 4 && !this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT); i++) {
            command = this.builderTick(false);
        }
        assertNull(command.goal + "", command.goal);
    }

    /**
     * Up in a tower it had closed the floor above its last steps. To stand beside the top one of those it dug into that floor again,
     * one block after the other
     */
    @Test
    public void dropsThroughItsOwnStep() {
        final BlockState[][][] hut = new BlockState[7][7][12];
        for (final BlockState[][] row : hut) {
            for (final BlockState[] column : row) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
            }
        }
        hut[0][0][0] = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.put(5, 64, 5, Blocks.OAK_PLANKS);
        this.yard.file("hut.schem", hut);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 72, 8, Blocks.DIRT);
        this.yard.put(8, 70, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 3);
        this.start(SwarmTask.build("a", "hut.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        final CalculationContext context = this.walkTo();
        final MutableMoveResult down = new MutableMoveResult();
        Moves.DOWNWARD.apply(context, 8, 73, 8, down);
        assertEquals(71, down.y);
        assertTrue(down.cost < ActionCosts.COST_INF);
        assertEquals(new BlockPos(8, 72, 8), ((BetterBlockPos[]) TestBaritone.get(Movement.class, Moves.DOWNWARD.apply0(context, new BetterBlockPos(8, 73, 8)), "positionsToBreak"))[0]);
        down.reset();
        Moves.DOWNWARD.apply(context, 8, 71, 8, down);
        assertTrue("too far down", down.cost >= ActionCosts.COST_INF);
        this.yard.put(10, 72, 10, Blocks.DIRT);
        this.yard.put(10, 70, 10, Blocks.DIRT);
        down.reset();
        Moves.DOWNWARD.apply(context, 10, 73, 10, down);
        assertTrue("not one of its steps", down.cost >= ActionCosts.COST_INF);
    }

    /**
     * The same on the way to a step high up
     */
    @Test
    public void keepsItsNewStepsUntilItIsUpAtTheOldOne() {
        final BlockState[][][] yard = new BlockState[10][10][10];
        for (int x = 0; x < 10; x++) {
            for (int z = 0; z < 10; z++) {
                for (int y = 0; y < 10; y++) {
                    yard[x][z][y] = (y == 0 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                }
                this.yard.put(5 + x, 64, 5 + z, Blocks.OAK_PLANKS);
            }
        }
        this.yard.file("yard.schem", yard);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        final BetterBlockPos old = new BetterBlockPos(13, 72, 13);
        final BetterBlockPos own = new BetterBlockPos(6, 65, 6);
        this.yard.put(old.x, old.y, old.z, Blocks.DIRT);
        this.yard.stand(5, 65, 5);
        this.start(SwarmTask.build("a", "yard.schem", new int[]{5, 64, 5}, new SwarmBox(4, 64, 4, 15, 74, 15), null, List.of()));
        for (int i = 0; i < 4; i++) { // it's left then, and goes like any other block
            this.builderTick(true);
        }
        this.yard.put(own.x, own.y, own.z, Blocks.DIRT);
        this.builder.onFooting(own);
        for (int i = 0; i < 5; i++) {
            final Goal goal = this.builderTick(false).goal;
            assertTrue(goal + "", goal != null && goal.toString().contains("x=" + old.x) && !goal.toString().contains("x=" + own.x));
        }
        this.builder.onBroke(old, Blocks.DIRT.defaultBlockState());
        this.yard.put(old.x, old.y, old.z, Blocks.AIR);
        final Goal goal = this.builderTick(false).goal;
        assertTrue(goal + "", goal == null || goal.toString().contains("x=" + own.x));
    }

    /**
     * The ball on a castle's spire hangs free. One of them put a step below it, took that out again, and that went on for minutes
     */
    @Test
    public void keepsTheStepUnderWhatHangsFree() {
        final BlockState[][][] spire = new BlockState[3][3][5];
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                final int beside = Math.abs(x - 1) + Math.abs(z - 1);
                for (int y = 0; y < 5; y++) {
                    final boolean stands = y == 0 || y == 1 && beside > 0 || y == 2 && beside == 1;
                    spire[x][z][y] = (stands || y == 4 && beside == 0 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (stands) {
                        this.yard.put(4 + x, 64 + y, 4 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("spire.schem", spire);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        for (final boolean step : new boolean[]{false, true}) {
            this.yard.stand(step ? 5 : 4, 67, 5);
            this.yard.put(5, 66, 5, step ? Blocks.DIRT : Blocks.AIR);
            this.start(SwarmTask.build(step ? "a" : "b", "spire.schem", new int[]{4, 64, 4}, new SwarmBox(4, 64, 4, 6, 68, 6), null, List.of()));
            final PathingCommand command = this.builderTick(false);
            assertNotNull(step + "", command.goal);
            assertTrue(command.goal + "", command.goal.isInGoal(5, 69, 5));
        }
    }

    /**
     * Whoever was in there while somebody else closed the ceiling dug their way out
     */
    @Test
    public void leavesAHoleOpenForWhoeverIsInThere() {
        final BlockState[][][] box = new BlockState[4][4][4];
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                for (int y = 0; y < 4; y++) {
                    final boolean inside = x % 3 != 0 && z % 3 != 0 && y % 3 != 0;
                    box[x][z][y] = (inside ? Blocks.AIR : Blocks.OAK_PLANKS).defaultBlockState();
                    if (!inside && !(x == 1 && z == 1 && y == 3)) {
                        this.yard.put(4 + x, 64 + y, 4 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("box.schem", box);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.stand(1, 64, 1);
        this.yard.someoneAt("Bravo", 6.5, 65, 6.5);
        this.start(SwarmTask.build("w", "box.schem", new int[]{4, 64, 4}, new SwarmBox(4, 67, 4, 7, 67, 7), null, List.of()));
        Goal goal = this.builderTick(false).goal;
        assertTrue("it waits where it is", goal.isInGoal(1, 64, 1));
        for (int tick = 0; tick < 200; tick++) {
            goal = this.builderTick(false).goal;
        }
        assertFalse("but not for ever", goal.isInGoal(1, 64, 1));
    }

    /**
     * What it stood on falls down when it's taken away, and some of that stayed on the ground beside the house
     */
    @Test
    public void picksUpWhatHasFallenDown() {
        final int[] corner = {6, 64, 6};
        for (int x = 6; x < 10; x++) {
            for (int y = 64; y < 67; y++) {
                for (int z = 6; z < 10; z++) {
                    this.yard.put(x, y, z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.yard.stand(3, 64, 3);
        this.yard.drop(new ItemStack(Items.DIRT), 4.5, 64, 11.5);
        final SwarmTask part = SwarmTask.build("w", "house.schem", corner, new SwarmBox(6, 64, 6, 9, 66, 9), null, List.of());
        this.start(part);
        this.ground.look(part);
        assertTrue("its part is done", this.ground.look(part).done);
        this.yard.drop(new ItemStack(Items.DIRT), 11.5, 64, 11.5);
        this.yard.drop(new ItemStack(Items.DIRT), 5.5, 67, 5.5); // nearer, but that's upstairs
        final SwarmTask all = SwarmTask.build("x", "house.schem", corner, new SwarmBox(4, 64, 4, 11, 67, 11), null, List.of());
        this.start(all);
        this.ground.look(all);
        SwarmWork.Progress progress = this.ground.look(all);
        assertFalse(progress.done);
        assertEquals(1, progress.extra);
        assertTrue(this.walk.isActive());
        assertTrue(this.walk.onTick(false, true).goal.isInGoal(11, 64, 11));
        assertEquals("not through the house", COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(7, 65, 7, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        this.ground.update(all); // somebody else is done
        assertEquals("not even then", COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(7, 65, 7, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        this.yard.put(9, 66, 9, Blocks.AIR);
        this.ground.look(all);
        progress = this.ground.look(all);
        assertFalse("a hole in the house comes first", this.walk.isActive());
        assertFalse(this.ground.wasPushedAside());
        assertFalse(progress.done);
        this.yard.put(9, 66, 9, Blocks.OAK_PLANKS);
        for (int tick = 0; tick < 450; tick++) {
            progress = this.ground.look(all);
        }
        assertTrue("it can't get there, and that's no reason to stand here for ever", progress.done);
        assertFalse(this.walk.isActive());
    }

    /**
     * Each of them has a storey to clear up, and all of them went down to the ground for the same piece of dirt
     */
    @Test
    public void leavesWhatLiesWhereSomebodyElseClearsUp() {
        final int[] corner = {6, 64, 6};
        this.fill(new SwarmBox(6, 64, 6, 9, 66, 9));
        this.yard.stand(3, 64, 3);
        for (final boolean low : new boolean[]{true, false}) {
            this.walk.drop();
            final SwarmTask part = SwarmTask.build(low ? "a" : "b", "house.schem", corner, new SwarmBox(6, 64, 6, 9, 66, 9), null, List.of());
            this.start(part);
            this.ground.look(part);
            assertTrue(this.ground.look(part).done);
            if (low) {
                this.yard.drop(new ItemStack(Items.DIRT), 11.5, 64, 11.5);
            }
            final SwarmTask all = SwarmTask.build(low ? "c" : "d", "house.schem", corner, new SwarmBox(4, 64, 4, 11, 67, 11), null, low ? List.of() : List.of(new SwarmBox(4, 64, 4, 11, 65, 11)));
            this.start(all);
            this.ground.look(all);
            assertEquals(!low, this.ground.look(all).done);
            assertEquals(low, this.walk.isActive());
        }
    }

    /**
     * That is another block than a torch on the ground, though there is only one item
     */
    @Test
    public void putsATorchOnAWall() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.TORCH, 1));
        final BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.WEST);
        assertNull("there is no wall yet", this.buildOne(torch).goal);
        this.ground.drop();
        this.ground.quiet();
        this.yard.put(9, 64, 8, Blocks.STONE);
        final PathingCommand command = this.buildOne(torch);
        assertNotNull(command.goal);
        assertTrue(command.goal.isInGoal(6, 64, 8));
        assertFalse(command.goal.isInGoal(10, 64, 8));
    }

    /**
     * What it can't stand on it tries from one side after another, and gives up when there is no way. But what is in the way
     * can be that it may not put its footing where it would have to
     */
    @Test
    public void looksFurtherAwayBeforeItGivesUp() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.WHITE_CARPET, 1));
        assertNotNull(this.buildOne(Blocks.WHITE_CARPET.defaultBlockState()).goal);
        final SwarmTask task = SwarmTask.build("w", "one.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 64, 8), null, List.of());
        this.builderTick(true);
        this.builderTick(true);
        SwarmWork.Progress progress = this.ground.look(task);
        assertFalse("it hasn't looked with more allowed yet", progress.noWay || progress.gaveUp);
        assertNotNull(this.builderTick(false).goal);
        this.builderTick(true);
        progress = this.ground.look(task);
        assertTrue(progress.noWay);
    }

    /**
     * Cobblestone is something to stand on as well, so a bot took the first house down again when it built the next one close by
     */
    @Test
    public void leavesItsLastHouseAlone() {
        final BlockState[][][] floor = new BlockState[3][3][1];
        for (final BlockState[][] row : floor) {
            for (final BlockState[] column : row) {
                column[0] = Blocks.COBBLESTONE.defaultBlockState();
            }
        }
        this.yard.file("floor.schem", floor);
        this.yard.stand(4, 64, 4);
        final SwarmTask first = SwarmTask.build("w", "floor.schem", new int[]{6, 64, 6}, new SwarmBox(4, 64, 4, 10, 66, 10), null, List.of());
        this.start(first);
        for (int x = 6; x < 9; x++) {
            for (int z = 6; z < 9; z++) {
                this.ground.isPlacing(new BlockPos(x, 64, z), new ItemStack(Items.COBBLESTONE));
                this.yard.put(x, 64, z, Blocks.COBBLESTONE);
            }
        }
        this.ground.isPlacing(new BlockPos(9, 64, 9), new ItemStack(Items.COBBLESTONE));
        this.yard.put(9, 64, 9, Blocks.COBBLESTONE);
        this.ground.look(first);
        assertEquals("only what it stood on", 1, this.ground.look(first).extra);
        this.yard.put(9, 64, 9, Blocks.AIR);
        this.ground.look(first);
        assertTrue(this.ground.look(first).done);
        for (final int[] corner : new int[][]{{9, 64, 6}, {10, 64, 6}, {11, 64, 6}, {6, 65, 6}}) {
            final SwarmTask next = SwarmTask.build("x", "floor.schem", corner, new SwarmBox(corner[0] - 2, corner[1], corner[2] - 2, corner[0] + 4, corner[1] + 2, corner[2] + 4), null, List.of());
            this.start(next);
            this.ground.look(next);
            final SwarmWork.Progress progress = this.ground.look(next);
            assertEquals("the one at " + corner[0] + " " + corner[1], 0, progress.extra);
            assertEquals(9, progress.left);
        }
    }

    /**
     * One stone in forty houses stayed behind in there, for good
     */
    @Test
    public void picksUpWhatLiesInARoomBeforeThatIsClosed() {
        final BlockState[][][] house = new BlockState[5][5][4];
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 5; z++) {
                    final boolean inside = x > 0 && x < 4 && z > 0 && z < 4 && y < 3;
                    house[x][z][y] = inside ? Blocks.AIR.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState();
                    if (!inside && y < 3 && !(x == 0 && z < 3)) {
                        this.yard.put(6 + x, 64 + y, 6 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("closed.schem", house);
        this.yard.stand(9, 64, 9);
        final SwarmTask part = SwarmTask.build("w", "closed.schem", new int[]{6, 64, 6}, new SwarmBox(8, 64, 6, 10, 66, 10), null, List.of());
        this.start(part);
        this.ground.look(part);
        assertTrue(this.ground.look(part).done);
        this.yard.drop(new ItemStack(Items.DIRT), 7.5, 64, 8.5);
        SwarmWork.Progress progress = this.ground.look(part);
        assertFalse("not yet", progress.done);
        assertTrue(this.walk.isActive());
        assertTrue(this.walk.onTick(false, true).goal.isInGoal(7, 64, 8));
        for (int z = 6; z < 9; z++) {
            for (int y = 64; y < 67; y++) {
                this.yard.put(6, y, z, Blocks.OAK_PLANKS);
            }
        }
        for (int x = 6; x < 11; x++) {
            for (int z = 6; z < 11; z++) {
                if (x < 10 || z < 10) {
                    this.yard.put(x, 67, z, Blocks.OAK_PLANKS);
                }
            }
        }
        this.ground.look(part);
        assertTrue("somebody closes it, so out of there", this.ground.look(part).done);
        assertFalse(this.walk.isActive());
    }

    /**
     * It put dirt where the slab goes, and took it away again, for as long as it was let
     */
    @Test
    public void aCarpetWaitsForTheSlabThatNobodyHas() {
        final BlockState[][][] floor = new BlockState[1][1][2];
        floor[0][0][0] = Blocks.OAK_SLAB.defaultBlockState();
        floor[0][0][1] = Blocks.WHITE_CARPET.defaultBlockState();
        this.yard.file("floor.schem", floor);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.WHITE_CARPET, 1));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.DIRT, 64));
        this.yard.put(9, 64, 8, Blocks.STONE);
        this.yard.put(9, 65, 8, Blocks.STONE); // one to click on
        this.yard.stand(1, 64, 1);
        this.start(SwarmTask.build("w", "floor.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of()));
        this.builderTick(false);
        assertTrue("there is nothing to do with that", this.builder.isPaused());
        this.yard.put(8, 64, 8, Blocks.OAK_SLAB);
        this.ground.drop();
        this.ground.quiet();
        this.start(SwarmTask.build("x", "floor.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of()));
        assertNotNull(this.builderTick(false).goal);
        assertFalse(this.builder.isPaused());
    }

    @Test
    public void takesAwayWhatItStoodOn() {
        this.fill(LEFT);
        this.yard.put(0, 66, 0, Blocks.AIR);
        this.yard.put(4, 64, 0, Blocks.DIRT);
        this.yard.put(4, 64, 1, Blocks.DIRT);
        final SwarmTask task = build(LEFT);
        assertEquals("the ground is as it is", 1, this.start(task).left);
        this.ground.isPlacing(new BlockPos(4, 64, 1), new ItemStack(Items.DIRT));
        this.ground.isPlacing(new BlockPos(1, 66, 1), new ItemStack(Items.OAK_PLANKS));
        this.yard.put(0, 66, 0, Blocks.OAK_PLANKS);
        this.ground.look(task);
        this.ground.look(task);
        final SwarmWork.Progress progress = this.ground.look(task);
        assertEquals(1, progress.extra);
        assertFalse(progress.done);
        assertTrue(this.builderTick(false).goal.isInGoal(5, 64, 1));
        this.yard.put(4, 64, 1, Blocks.AIR);
        this.ground.look(task);
        assertTrue(this.ground.look(task).done);
    }

    @Test
    public void wantsTheSamePlanAsEverybody() {
        final SwarmTask task = SwarmTask.build("w", "house.schem", CORNER, LEFT, "00000000", List.of());
        assertNull(this.ground.begin(task));
        await(() -> this.ground.look(task).problem != null);
        assertEquals("has another house.schem than the planner", this.ground.look(task).problem);
        assertFalse(this.builder.isActive());
    }

    @Test
    public void takesNothingFromItsPlayer() {
        this.builder.build("mine", new StaticSchematic(planks()), new Vec3i(8, 64, 8));
        assertNull(this.ground.begin(build(LEFT)));
        assertTrue("so it leaves the swarm", this.ground.wasPushedAside());
        this.ground.look(build(LEFT));
        this.ground.forget();
        assertTrue(this.builder.isActive());
        assertFalse(this.builder.isBuildingPart());
    }

    @Test
    public void saysWhatItCarries() {
        assertEquals(36, this.ground.room());
        assertEquals(Map.of(), this.ground.bag());
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.OAK_PLANKS, 3));
        this.yard.inventory.getNonEquipmentItems().set(30, new ItemStack(Items.OAK_PLANKS, 64));
        this.yard.inventory.getNonEquipmentItems().set(31, new ItemStack(Items.TORCH, 1));
        this.ground.tick();
        assertEquals(Map.of("oak_planks", 67, "torch", 1), this.ground.bag());
        assertEquals(33, this.ground.room());
    }

    @Test
    public void onlyTheLivingWork() {
        assertTrue(this.ground.canWork());
        this.yard.health(0);
        assertFalse(this.ground.canWork());
    }

    /**
     * Two plots of 4 by 4, side by side. Everything on them is ripe, but for a row that is bare and one that still grows
     */
    private void field() {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 4; z++) {
                this.yard.put(x, 63, z, Blocks.FARMLAND);
                if (z > 0) {
                    this.yard.put(x, 64, z, ((CropBlock) Blocks.WHEAT).getStateForAge(z == 1 ? 3 : 7));
                }
            }
        }
    }

    private static final SwarmBox PLOT = new SwarmBox(0, 63, 0, 3, 64, 3);
    private static final SwarmTask FARM = SwarmTask.farm("f", PLOT, "wheat_seeds");

    private PathingCommand farm() {
        return this.yard.baritone.getFarmProcess().onTick(false, true);
    }

    @Test
    public void farmsOnlyItsPlot() {
        this.field();
        assertNull(this.ground.begin(FARM));
        SwarmWork.Progress progress = this.ground.look(FARM);
        assertTrue(progress.counted);
        assertEquals("it has no seeds", 8, progress.left);
        assertFalse(progress.done);
        Goal goal = this.farm().goal;
        assertTrue(goal.isInGoal(2, 64, 2));
        assertFalse("that's somebody else's", goal.isInGoal(6, 64, 2));
        assertFalse("nobody jumps about on what grows", goal.isInGoal(2, 64, 0));

        this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.CARROT, 9));
        assertEquals("not those", 8, this.ground.look(FARM).left);
        this.yard.inventory.getNonEquipmentItems().set(21, new ItemStack(Items.WHEAT_SEEDS, 9));
        assertEquals(12, this.ground.look(FARM).left);
        goal = this.farm().goal;
        assertTrue(goal.isInGoal(3, 64, 0));
        assertFalse(goal.isInGoal(4, 64, 0));

        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                this.yard.put(x, 64, z, Blocks.WHEAT);
            }
        }
        this.yard.drop(new ItemStack(Items.WHEAT, 1), 4.5, 64, 1.5);
        this.yard.drop(new ItemStack(Items.WHEAT, 1), 6.5, 64, 1.5);
        this.yard.drop(new ItemStack(Items.DIRT, 1), 2.5, 64, 1.5);
        assertEquals("one that fell over the edge", 1, this.ground.look(FARM).left);
        goal = this.farm().goal;
        assertTrue(goal.isInGoal(4, 64, 1));
        assertFalse(goal.isInGoal(6, 64, 1));
        assertFalse(goal.isInGoal(2, 64, 1));
        this.yard.pickUp();
        assertTrue(this.ground.look(FARM).done);
        this.yard.stand(8, 64, 8);
        assertNull(this.farm().goal);
        assertTrue("nobody told it to stop", this.yard.baritone.getFarmProcess().isActive());
        assertTrue(this.yard.chat.isEmpty());

        this.ground.drop();
        assertFalse(this.yard.baritone.getFarmProcess().isActive());
        assertFalse(this.ground.wasPushedAside());
    }

    @Test
    public void stopsWithAFullBag() {
        this.field();
        this.yard.inventory.getNonEquipmentItems().replaceAll(before -> new ItemStack(Items.DIRT, 64));
        assertNull(this.ground.begin(FARM));
        assertFalse(this.ground.look(FARM).full);
        this.yard.drop(new ItemStack(Items.WHEAT, 1), 2.5, 64, 0.5);
        assertTrue(this.ground.look(FARM).full);
        assertFalse(this.farm().goal.isInGoal(2, 64, 0));
        this.yard.inventory.getNonEquipmentItems().set(30, new ItemStack(Items.WHEAT, 63));
        assertFalse(this.ground.look(FARM).full);
        assertTrue(this.farm().goal.isInGoal(2, 64, 0));
    }

    @Test
    public void digsNothingToGetToAField() {
        this.field();
        assertNull(this.ground.begin(FARM));
        CalculationContext context = new CalculationContext(this.yard.baritone);
        assertEquals(COST_INF, context.breakCostMultiplierAt(9, 63, 9, Blocks.STONE.defaultBlockState()), 0);
        this.yard.baritone.getFarmProcess().onTick(true, true);
        assertFalse(this.ground.look(FARM).noWay);
        context = new CalculationContext(this.yard.baritone);
        assertEquals("unless there's no other way", 1, context.breakCostMultiplierAt(9, 63, 9, Blocks.STONE.defaultBlockState()), 0);
        this.yard.baritone.getFarmProcess().onTick(true, true);
        assertTrue(this.ground.look(FARM).noWay);
    }

    @Test
    public void itsPlayerFarmsAsBefore() {
        this.field();
        assertNull(this.ground.begin(FARM));
        this.yard.baritone.getFarmProcess().farm(5);
        assertTrue(this.ground.wasPushedAside());
        assertFalse(this.yard.baritone.getFarmProcess().isFarmingPart());
        this.ground.forget();
        assertTrue(this.yard.baritone.getFarmProcess().isActive());
    }

    @Test
    public void saysWhatGrows() {
        this.field();
        assertNull(this.ground.ask(7, JsonParser.parseString("{\"at\":\"crops\",\"area\":[[0,63,0],[7,64,3]]}").getAsJsonObject()));
        assertEquals("{\"id\":7,\"what\":{\"of\":\"crops\",\"ripe\":16,\"growing\":8,\"bare\":8,\"most\":\"wheat\"}}", this.ground.answer().toString());
        assertNull(this.ground.ask(8, JsonParser.parseString("{\"at\":\"crops\",\"area\":[[10,63,0],[17,64,3]]}").getAsJsonObject()));
        assertNull("some of that isn't loaded", this.ground.answer());
        assertNotNull(this.ground.ask(9, JsonParser.parseString("{\"at\":\"crops\",\"area\":[[0,0,0],[99,64,99]]}").getAsJsonObject()));
    }

    private static JsonObject json(final String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private SwarmWork.Progress atChest(final SwarmTask task, final ChestMenu chest) {
        final SwarmChestProcess process = this.yard.baritone.getSwarmChestProcess();
        assertNull(this.ground.begin(task));
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        process.onTick(false, true);
        assertTrue(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        process.onTick(false, true);
        assertFalse("one click opens it", this.yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT));
        this.yard.open(chest);
        for (int i = 0; i < 5; i++) {
            process.onTick(false, true);
        }
        assertEquals("what is in there isn't known yet", 0, this.yard.windowClicks);
        chest.initializeContents(1, new ArrayList<>(chest.getItems()), ItemStack.EMPTY);
        for (int i = 0; i < 2000 && process.isActive(); i++) {
            process.onTick(false, true);
        }
        assertFalse(process.isActive());
        assertFalse("it closes it", this.yard.isOpen());
        return this.ground.look(task);
    }

    private ChestMenu chest(final ItemStack... holds) {
        this.yard.put(8, 64, 8, Blocks.CHEST);
        final ChestMenu chest = ChestMenu.threeRows(5, this.yard.inventory);
        for (int i = 0; i < holds.length; i++) {
            chest.getContainer().setItem(i, holds[i]);
        }
        return chest;
    }

    @Test
    public void takesExactlyWhatItWasSentFor() {
        this.yard.inventory.getNonEquipmentItems().set(3, new ItemStack(Items.OAK_PLANKS, 60));
        final ChestMenu chest = this.chest(new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.TORCH, 40), new ItemStack(Items.DIRT, 64), new ItemStack(Items.OAK_PLANKS, 50));
        final SwarmWork.Progress progress = this.atChest(SwarmTask.chest("c", false, new int[]{8, 64, 8}, Map.of("oak_planks", 71, "torch", 3, "glass", 9)), chest);
        assertTrue("as many as there are", progress.done);
        this.ground.tick();
        assertEquals(Map.of("oak_planks", 131, "torch", 3), this.ground.bag());
        assertEquals(json("{\"k\":\"chest\",\"at\":[8,64,8],\"holds\":{\"dirt\":64,\"oak_planks\":43,\"torch\":37},\"room\":24}"), this.ground.answer());
        assertTrue(this.yard.windowClicks < 60);
    }

    /**
     * Without allowInventory a flight doesn't get at any others
     */
    @Test
    public void takesFireworksToWhereItCanUseThem() {
        final boolean before = Baritone.settings().allowInventory.value;
        try {
            Baritone.settings().allowInventory.value = false;
            for (int i = 0; i < 9; i++) {
                this.yard.inventory.getNonEquipmentItems().set(i, new ItemStack(i == 0 ? Items.DIAMOND_PICKAXE : i == 1 ? Items.FIREWORK_ROCKET : Items.DIRT, i == 0 ? 1 : 50));
            }
            this.yard.inventory.getNonEquipmentItems().set(20, new ItemStack(Items.FIREWORK_ROCKET, 10));
            final ChestMenu chest = this.chest(new ItemStack(Items.FIREWORK_ROCKET, 64), new ItemStack(Items.FIREWORK_ROCKET, 64), new ItemStack(Items.TORCH, 5));
            assertTrue(this.atChest(SwarmTask.chest("c", false, new int[]{8, 64, 8}, Map.of("firework_rocket", 128, "torch", 5)), chest).done);
            int inHotbar = 0;
            int dirt = 0;
            for (int i = 0; i < 36; i++) {
                final ItemStack stack = this.yard.inventory.getNonEquipmentItems().get(i);
                inHotbar += i < 9 && stack.getItem() == Items.FIREWORK_ROCKET ? stack.getCount() : 0;
                dirt += stack.getItem() == Items.DIRT ? stack.getCount() : 0;
            }
            assertEquals(178, inHotbar);
            assertEquals("nothing got lost", 350, dirt);
            assertEquals(Items.DIAMOND_PICKAXE, this.yard.inventory.getNonEquipmentItems().get(0).getItem());
        } finally {
            Baritone.settings().allowInventory.value = before;
        }
    }

    @Test
    public void putsAwayEverythingButItsGear() {
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.DIAMOND_PICKAXE));
        this.yard.inventory.getNonEquipmentItems().set(1, new ItemStack(Items.FIREWORK_ROCKET, 64));
        this.yard.inventory.getNonEquipmentItems().set(2, new ItemStack(Items.COOKED_BEEF, 20));
        this.yard.inventory.getNonEquipmentItems().set(3, new ItemStack(Items.WHEAT_SEEDS, 50));
        this.yard.inventory.getNonEquipmentItems().set(10, new ItemStack(Items.WHEAT_SEEDS, 64));
        this.yard.inventory.getNonEquipmentItems().set(11, new ItemStack(Items.WHEAT, 64));
        this.yard.inventory.getNonEquipmentItems().set(12, new ItemStack(Items.CARROT, 7));
        this.yard.inventory.getNonEquipmentItems().set(13, new ItemStack(Items.ARROW, 64));
        this.yard.inventory.getNonEquipmentItems().set(14, new ItemStack(Items.FISHING_ROD));
        this.yard.inventory.getNonEquipmentItems().get(14).setDamageValue(60);
        assertEquals("what it needs itself is nobody's business", Map.of("wheat_seeds", 114, "wheat", 64, "carrot", 7), this.ground.bag());
        final ChestMenu chest = this.chest(new ItemStack(Items.WHEAT, 60));
        assertTrue(this.atChest(SwarmTask.chest("c", true, new int[]{8, 64, 8}, Map.of("wheat_seeds", 64)), chest).done);
        this.ground.tick();
        assertEquals(Map.of("wheat_seeds", 64), this.ground.bag());
        assertEquals(json("{\"carrot\":7,\"wheat\":124,\"wheat_seeds\":50}"), this.ground.answer().get("holds"));
        assertEquals(64, this.yard.inventory.getNonEquipmentItems().get(1).getCount());
        assertEquals(20, this.yard.inventory.getNonEquipmentItems().get(2).getCount());
        assertFalse(this.yard.inventory.getNonEquipmentItems().get(0).isEmpty());
    }

    @Test
    public void aFullChest() {
        final ItemStack[] dirt = new ItemStack[27];
        Arrays.setAll(dirt, i -> new ItemStack(Items.DIRT, i == 5 ? 60 : 64));
        this.yard.inventory.getNonEquipmentItems().set(9, new ItemStack(Items.WHEAT, 5));
        this.yard.inventory.getNonEquipmentItems().set(10, new ItemStack(Items.DIRT, 5));
        final SwarmWork.Progress progress = this.atChest(SwarmTask.chest("c", true, new int[]{8, 64, 8}, Map.of()), this.chest(dirt));
        assertTrue(progress.full);
        assertFalse(progress.done);
        this.ground.tick();
        assertEquals(Map.of("wheat", 5, "dirt", 1), this.ground.bag());
    }

    /**
     * It has built itself in. The search that goes on when it's allowed to dig fails as well, and that isn't the last word
     */
    @Test
    public void digsItsWayOutToAChest() {
        this.chest();
        final SwarmTask task = SwarmTask.chest("c", true, new int[]{8, 64, 8}, Map.of());
        final SwarmChestProcess process = this.yard.baritone.getSwarmChestProcess();
        assertNull(this.ground.begin(task));
        process.onTick(true, true);
        assertFalse(this.ground.look(task).noWay);
        assertEquals(1, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(1, 66, 1, Blocks.OAK_PLANKS.defaultBlockState()), 0);
        this.wait(1);
        process.onTick(true, true);
        assertFalse(this.ground.look(task).noWay);
        this.wait(40);
        assertFalse(this.ground.look(task).noWay);
        process.onTick(true, true);
        assertTrue(this.ground.look(task).noWay);
    }

    @Test
    public void aChestThatStaysShut() {
        this.chest();
        final SwarmTask task = SwarmTask.chest("c", true, new int[]{8, 64, 8}, Map.of());
        final SwarmChestProcess process = this.yard.baritone.getSwarmChestProcess();
        assertNull(this.ground.begin(task));
        assertTrue(process.onTick(false, true).goal.isInGoal(8, 64, 9));
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        for (int i = 0; i < 300; i++) {
            assertFalse(i < 60 && this.ground.look(task).noWay);
            if (process.isActive()) {
                process.onTick(false, true);
            }
        }
        assertTrue(this.ground.look(task).noWay);
        // and no chest at all
        this.ground.drop();
        this.yard.put(8, 64, 8, Blocks.STONE);
        assertNull(this.ground.begin(task));
        process.onTick(false, true);
        assertTrue(this.ground.look(task).noWay);
    }

    private static final SwarmTask FISH = SwarmTask.fish("p", new int[]{2, 64, 8}, new int[]{7, 63, 8});

    private void ticks(final int ticks) {
        for (int i = 0; i < ticks; i++) {
            this.yard.baritone.getSwarmFishProcess().onTick(false, true);
        }
    }

    private void nextUse() {
        final int before = this.yard.uses;
        for (int i = 0; i < 100 && this.yard.uses == before; i++) {
            this.ticks(1);
        }
        assertEquals(before + 1, this.yard.uses);
    }

    /**
     * The window of a chest and a line in the water both come a moment after the click
     */
    @Test
    public void whatComesLate() {
        this.chest();
        final SwarmTask task = SwarmTask.chest("c", true, new int[]{8, 64, 8}, Map.of());
        assertNull(this.ground.begin(task));
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        this.yard.baritone.getSwarmChestProcess().onTick(false, true);
        this.ground.drop();
        assertFalse(this.ground.quiet());
        this.yard.open(ChestMenu.threeRows(5, this.yard.inventory));
        assertTrue(this.ground.quiet());
        assertFalse(this.yard.isOpen());
        this.yard.open(ChestMenu.threeRows(6, this.yard.inventory));
        this.ground.tidy();
        assertTrue("its player opened that one", this.yard.isOpen());
        this.yard.closeChest();

        this.yard.stand(2, 64, 8);
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.FISHING_ROD));
        assertNull(this.ground.begin(FISH));
        this.nextUse();
        this.ground.forget(); // its player had something else to do
        this.yard.throwLine(true);
        for (int i = 0; i < 40 && this.yard.uses < 2; i++) {
            assertFalse(this.ground.tidy());
        }
        assertEquals(2, this.yard.uses);
        this.yard.reelIn();
        for (int i = 0; i < 40; i++) {
            this.ground.tidy();
        }
        this.yard.throwLine(true);
        assertTrue("and that line isn't one of its own", this.ground.tidy());
        assertEquals(2, this.yard.uses);
    }

    @Test
    public void oneSeedBehindTheFence() {
        this.field();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                this.yard.put(x, 64, z, Blocks.WHEAT);
            }
        }
        this.yard.stand(8, 64, 3);
        this.yard.drop(new ItemStack(Items.WHEAT_SEEDS, 1), 4.5, 64, 1.5);
        assertNull(this.ground.begin(FARM));
        assertEquals(1, this.ground.look(FARM).left);
        this.yard.baritone.getFarmProcess().onTick(true, true);
        final SwarmWork.Progress progress = this.ground.look(FARM);
        assertFalse(progress.noWay);
        assertTrue("nobody digs for that", progress.done);
        assertEquals(COST_INF, new CalculationContext(this.yard.baritone).breakCostMultiplierAt(9, 63, 9, Blocks.STONE.defaultBlockState()), 0);
    }

    @Test
    public void fishes() {
        assertNull(this.ground.begin(FISH));
        final PathingCommand command = this.yard.baritone.getSwarmFishProcess().onTick(false, true);
        assertTrue(command.goal.isInGoal(2, 64, 8));
        assertEquals("not before it's there", 0, this.yard.uses);
        this.yard.stand(2, 64, 8);
        this.yard.inventory.getNonEquipmentItems().set(4, new ItemStack(Items.FISHING_ROD));
        assertEquals(64, this.ground.rod());
        this.ticks(3);
        assertEquals("thrown out once", 1, this.yard.uses);
        assertEquals(4, this.yard.inventory.getSelectedSlot());
        this.yard.throwLine(true);
        this.ticks(500);
        assertEquals("it waits", 1, this.yard.uses);
        this.yard.bite(false);
        this.ticks(1);
        assertEquals(1, this.yard.uses);
        this.yard.bite(true);
        this.ticks(1);
        assertEquals(2, this.yard.uses);
        this.yard.reelIn();
        this.ticks(10);
        assertEquals("what it caught is on its way", 2, this.yard.uses);
        this.ticks(20);
        assertEquals(3, this.yard.uses);
        this.yard.throwLine(true);
        assertEquals(0, this.ground.look(FISH).away, 0);

        // told to stop, it takes the line with it
        this.ground.drop();
        for (int i = 0; i < 30 && this.yard.uses < 4; i++) {
            assertFalse(this.ground.quiet());
        }
        assertEquals(4, this.yard.uses);
        this.yard.reelIn();
        for (int i = 0; i < 25; i++) {
            this.ground.quiet();
        }
        assertTrue(this.ground.quiet());
        assertEquals(4, this.yard.uses);
    }

    @Test
    public void whatEndsFishing() {
        this.yard.stand(2, 64, 8);
        assertNull(this.ground.begin(FISH));
        this.ticks(1);
        assertTrue("no rod", this.ground.look(FISH).out);
        this.ground.drop();
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.FISHING_ROD));
        this.yard.inventory.getNonEquipmentItems().get(0).setDamageValue(63);
        assertEquals("one that breaks next time", 0, this.ground.rod());
        assertNull(this.ground.begin(FISH));
        this.ticks(1);
        assertTrue(this.ground.look(FISH).out);
        this.ground.drop();
        this.yard.inventory.getNonEquipmentItems().set(0, new ItemStack(Items.FISHING_ROD));
        assertNull(this.ground.begin(FISH));
        // a line that never gets wet
        for (int i = 0; i < 5; i++) {
            this.nextUse();
            assertFalse("" + i, this.ground.look(FISH).noWay);
            this.yard.throwLine(false);
            this.nextUse();
            this.yard.reelIn();
        }
        this.ticks(60);
        assertTrue(this.ground.look(FISH).noWay);
        this.ground.drop();
        this.yard.inventory.getNonEquipmentItems().replaceAll(before -> before.isEmpty() ? new ItemStack(Items.DIRT, 1) : before);
        assertNull(this.ground.begin(FISH));
        this.ticks(40);
        assertTrue(this.ground.look(FISH).full);
    }

    @Test
    public void looksForPlacesToFish() {
        for (int x = 4; x < 7; x++) {
            this.yard.put(x, 63, 4, Blocks.WATER);
        }
        this.yard.put(5, 64, 4, Blocks.LILY_PAD);
        this.yard.put(3, 64, 4, Blocks.STONE);
        assertNull(this.ground.ask(3, json("{\"at\":\"water\",\"area\":[[0,63,0],[15,63,15]]}")));
        assertEquals(json("{\"id\":3,\"what\":{\"of\":\"water\",\"water\":[[4,63,4],[6,63,4]],\"stands\":[[4,64,3],[4,64,5],[6,64,3],[7,64,4],[6,64,5]]}}"), this.ground.answer());
        assertNull(this.ground.ask(4, json("{\"at\":\"water\",\"area\":[[0,63,0],[20,63,15]]}")));
        assertNull(this.ground.answer());
        assertNotNull(this.ground.ask(5, json("{\"at\":\"water\",\"area\":[[0,0,0],[99,63,99]]}")));
    }

    private static JsonObject what(final String file, final String corner, final String area) {
        return JsonParser.parseString("{\"at\":\"build\",\"file\":\"" + file + "\",\"corner\":" + corner + ",\"area\":" + area + "}").getAsJsonObject();
    }

    /**
     * It was on its way down a pillar three blocks beside a keep as all the steps that were left were shared out anew. It didn't say
     * that it had some there, so nobody took those away
     */
    @Test
    @SuppressWarnings("unchecked")
    public void alsoSaysWhereItsStepsAreBesideTheArea() {
        final Set<Long> steps = (Set<Long>) TestBaritone.get(SwarmGround.class, this.ground, "scaffolding");
        for (int y = 64; y < 66; y++) {
            this.yard.put(1, y, 5, Blocks.COBBLESTONE);
            steps.add(BlockPos.asLong(1, y, 5));
        }
        assertNull(this.ground.ask(3, what("house.schem", "[4,64,4]", "[[2,64,2],[9,66,9]]")));
        final List<String> answers = new ArrayList<>();
        await(() -> {
            this.ground.tick();
            final JsonObject answer = this.ground.answer();
            if (answer != null) {
                answers.add(answer.getAsJsonObject("what").get("steps") + "");
            }
            return answers.size() == 1;
        });
        assertTrue(answers + "", answers.get(0).contains("[1,64,5]") && answers.get(0).contains("[1,65,5]"));
    }

    /**
     * The last look takes in two blocks around the building, and it climbs up to three beside that. A column four beside a tower stayed
     */
    @Test
    @SuppressWarnings("unchecked")
    public void saysWhereAllItsStepsAreBesideTheBuilding() {
        final Set<Long> steps = (Set<Long>) TestBaritone.get(SwarmGround.class, this.ground, "scaffolding");
        this.start(SwarmTask.build("w", "house.schem", new int[]{4, 64, 4}, new SwarmBox(2, 64, 2, 9, 68, 9), null, List.of()));
        for (int x = 8; x < 13; x++) {
            this.yard.put(x, 64, 5, Blocks.COBBLESTONE);
            steps.add(BlockPos.asLong(x, 64, 5));
        }
        assertNull(this.ground.ask(3, what("house.schem", "[4,64,4]", "[[2,64,2],[9,68,9]]")));
        final List<String> answers = new ArrayList<>();
        await(() -> {
            this.ground.tick();
            final JsonObject answer = this.ground.answer();
            if (answer != null) {
                answers.add(answer.getAsJsonObject("what").get("steps") + "");
            }
            return answers.size() == 1;
        });
        for (int x = 8; x < 13; x++) {
            assertTrue(x + " " + answers, answers.get(0).contains("[" + x + ",64,5]"));
        }
    }

    @Test
    public void answersWhatIsLeftSomewhereElse() {
        this.fill(LEFT);
        this.yard.put(3, 64, 0, Blocks.DIRT);
        assertNull(this.ground.ask(1, what("house.schem", "[40,64,0]", "[[40,64,0],[43,66,3]]"))); // it doesn't see that far
        assertEquals("has no plan called nothing.schem", this.ground.ask(2, what("nothing.schem", "[0,64,0]", "[[0,64,0],[3,66,3]]")));
        assertNull(this.ground.ask(3, what("house.schem", "[0,64,0]", "[[0,64,0],[3,66,3]]")));
        assertNotNull(this.ground.ask(4, JsonParser.parseString("{\"at\":\"farm\"}").getAsJsonObject()));
        final JsonObject other = what("house.schem", "[0,64,0]", "[[0,64,0],[3,66,3]]");
        other.addProperty("sum", "00000000");
        this.ground.ask(5, other);
        final List<String> answers = new ArrayList<>();
        await(() -> {
            this.ground.tick();
            final JsonObject answer = this.ground.answer();
            if (answer != null) {
                answers.add(answer.get("id") + " " + answer.get("what"));
            }
            return answers.size() == 2;
        });
        this.ground.tick();
        assertNull(this.ground.answer());
        assertEquals(List.of("3 {\"of\":\"build\",\"need\":{\"oak_planks\":24},\"extra\":1}", "5 {\"of\":\"nothing\",\"why\":\"has another house.schem than the planner\"}"), answers);
        assertFalse("looking is no work", this.ground.isWorking());
    }

    /**
     * What has fallen down everybody can pick up, so it says how many of those there are beside what has to be dug out
     */
    @Test
    public void saysHowManyOnlyLieAround() {
        this.fill(new SwarmBox(6, 64, 6, 9, 66, 9));
        this.yard.put(5, 64, 5, Blocks.DIRT);
        this.yard.stand(3, 64, 3);
        final JsonObject all = what("house.schem", "[6,64,6]", "[[4,64,4],[11,67,11]]");
        this.ground.ask(1, all); // what lies there when it first comes is somebody's
        final List<JsonObject> answers = new ArrayList<>();
        for (int i = 1; i <= 2; i++) {
            final int asked = i;
            await(() -> {
                this.ground.tick();
                final JsonObject answer = this.ground.answer();
                if (answer != null) {
                    answers.add(answer.getAsJsonObject("what"));
                }
                return answers.size() == asked;
            });
            if (i == 1) {
                this.yard.drop(new ItemStack(Items.DIRT), 11.5, 64, 11.5);
                this.yard.drop(new ItemStack(Items.DIRT), 4.5, 64, 11.5);
                this.ground.ask(2, all);
            }
        }
        assertFalse(answers.get(0).has("lying"));
        assertEquals(2, answers.get(1).get("lying").getAsInt());
        assertEquals(answers.get(0).get("extra").getAsInt() + 2, answers.get(1).get("extra").getAsInt());
    }

    @Test
    public void noPlan() {
        assertEquals("has no plan called castle.schem", this.ground.begin(SwarmTask.build("w", "castle.schem", CORNER, LEFT, null, List.of())));
        assertEquals("has no plan called house.txt", this.ground.begin(SwarmTask.build("w", "house.txt", CORNER, LEFT, null, List.of())));
        assertFalse(this.ground.isWorking());
    }

    // a door in the north west corner of a building that is so wide
    private static BlockState[][][] withADoor(final int wide, final BlockState door) {
        final BlockState[][][] plan = new BlockState[wide][1][2];
        for (final BlockState[][] x : plan) {
            Arrays.fill(x[0], Blocks.AIR.defaultBlockState());
        }
        plan[0][0][0] = door;
        plan[0][0][1] = door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER);
        return plan;
    }

    private void putDoor(final BlockState door, final boolean open) {
        this.yard.put(8, 64, 8, door.setValue(DoorBlock.OPEN, open));
        this.yard.put(8, 65, 8, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER).setValue(DoorBlock.OPEN, open));
    }

    /**
     * From 7 blocks on a building is looked over in several tiles, and none of them is all of it
     */
    @Test
    public void shutsTheDoorOfAWideHouseToo() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        this.yard.file("wide.schem", withADoor(7, door));
        this.putDoor(door, true);
        this.yard.stand(8, 64, 13);
        final SwarmTask tile = SwarmTask.build("w", "wide.schem", new int[]{8, 64, 8}, new SwarmBox(6, 64, 6, 10, 67, 10), null, List.of());
        assertFalse("nobody shuts the door", this.start(tile).done);
        boolean goes = false;
        for (int tick = 0; tick < 100 && !goes; tick++) {
            final PathingCommand command = this.builderTick(false);
            assertNotNull("it's done already", command);
            goes = command.goal != null && command.goal.isInGoal(8, 64, 9);
        }
        assertTrue(goes);
        this.putDoor(door, false);
        this.ground.look(tile);
        assertTrue(this.ground.look(tile).done);
    }

    /**
     * Its lower half was left as it is, and the upper one counted for ever
     */
    @Test
    public void aDoorThatIsToStandOpenAndThatNobodyGetsToIsLeft() {
        final BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.OPEN, true);
        this.yard.file("open.schem", withADoor(1, door));
        this.putDoor(door, false);
        this.yard.stand(8, 64, 15);
        final SwarmTask part = SwarmTask.build("w", "open.schem", new int[]{8, 64, 8}, new SwarmBox(8, 64, 8, 8, 65, 8), null, List.of());
        assertFalse(this.start(part).done);
        boolean done = false;
        for (int tick = 0; tick < 3000 && !done; tick++) {
            if (this.builder.isActive()) {
                this.builderTick(tick % 30 == 29); // no way
            }
            this.ground.tick();
            done = this.ground.look(part).done;
        }
        assertTrue("goes on for ever", done);
    }

    /**
     * With no dirt left, and the way up that it has found asks for some
     */
    private void climbsOnAnything(final SwarmTask task, final int x) {
        final PathExecutor up = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", up);
        TestBaritone.set(PathExecutor.class, up, "toPlace", new HashSet<>(Set.of(new BlockPos(x, 64, 1), new BlockPos(x, 65, 1))));
        this.ground.look(task);
        TestBaritone.set(PathingBehavior.class, this.yard.baritone.getPathingBehavior(), "current", null);
    }

    /**
     * Its player would climb on his diamond blocks from then on, in everything he does himself
     */
    @Test
    public void climbsOnAnythingOnlyForThatOrder() {
        this.fill(WHOLE);
        this.yard.put(0, 66, 0, Blocks.AIR);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 1));
        this.yard.inventory.setItem(3, new ItemStack(Items.DIAMOND_BLOCK, 9));
        final SwarmTask task = build(AROUND);
        this.start(task);
        this.climbsOnAnything(task, 5);
        this.yard.inventory.setItem(0, ItemStack.EMPTY);
        assertTrue(this.ground.mayClimbOn(new ItemStack(Items.DIAMOND_BLOCK)));
        this.ground.drop();
        assertTrue(this.ground.quiet());
        assertFalse(this.ground.mayClimbOn(new ItemStack(Items.DIAMOND_BLOCK)));
        this.yard.baritone.bsi = new BlockStateInterface(this.yard.baritone.getPlayerContext());
        assertFalse(new CalculationContext(this.yard.baritone).hasThrowaway);
    }

    /**
     * It had climbed on planks there, and they were gone again
     */
    @Test
    public void leavesWhatSomebodyPutWhereItsStepWas() {
        this.fill(WHOLE);
        this.yard.put(0, 66, 0, Blocks.AIR);
        this.yard.stand(12, 64, 12);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 1));
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_PLANKS, 9));
        final SwarmTask task = build(AROUND);
        this.start(task);
        this.climbsOnAnything(task, 5);
        final BlockPos step = new BlockPos(5, 64, 1);
        this.ground.isPlacing(step, new ItemStack(Items.OAK_PLANKS));
        this.yard.put(5, 64, 1, Blocks.OAK_PLANKS);
        this.ground.look(task);
        assertEquals("its step", 1, this.ground.look(task).extra);
        this.yard.put(5, 64, 1, Blocks.AIR);
        this.yard.put(0, 66, 0, Blocks.OAK_PLANKS);
        this.ground.look(task);
        this.ground.look(task);
        this.ground.drop();
        this.ground.quiet();
        this.ground.forget();
        this.yard.put(5, 64, 1, Blocks.STONE_BRICKS);
        assertEquals(0, this.start(build(AROUND)).extra);
    }

    /**
     * A log that lies isn't what a log looks like when nobody has turned it, so it took those for its steps
     */
    @Test
    public void leavesTheBeamsOfTheHouseNextDoor() {
        final BlockState beam = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        this.yard.file("beam.schem", new BlockState[][][]{{{beam}}, {{beam}}});
        this.yard.stand(12, 64, 12);
        this.yard.inventory.setItem(0, new ItemStack(Items.DIRT, 1));
        this.yard.inventory.setItem(3, new ItemStack(Items.OAK_LOG, 9));
        final SwarmTask task = SwarmTask.build("b", "beam.schem", new int[]{5, 64, 1}, new SwarmBox(5, 64, 1, 6, 64, 1), null, List.of());
        this.start(task);
        this.climbsOnAnything(task, 9);
        for (int x = 5; x < 7; x++) {
            this.ground.isPlacing(new BlockPos(x, 64, 1), new ItemStack(Items.OAK_LOG));
            this.yard.put(x, 64, 1, beam);
        }
        this.ground.look(task);
        this.ground.look(task);
        this.ground.drop();
        this.ground.forget();
        this.fill(WHOLE);
        assertEquals(0, this.start(SwarmTask.build("w", "house.schem", CORNER, AROUND, null, List.of(), false, List.of())).extra);
    }

    @Test
    public void takesPlanksAwayThatItWasToldOfFromFarAway() {
        this.fill(WHOLE);
        this.yard.stand(12, 64, 12);
        this.start(SwarmTask.build("w", "house.schem", CORNER, AROUND, null, List.of(), false, List.of(new int[]{-1, 64, 1}))); // nobody has seen that yet
        final SwarmPlan plan = (SwarmPlan) TestBaritone.get(SwarmGround.class, this.ground, "plan");
        assertNotNull(plan.wanted(-1, 64, 1, Blocks.DIRT.defaultBlockState()));
        assertNotNull(plan.wanted(-1, 64, 1, Blocks.OAK_PLANKS.defaultBlockState()));
    }

    /**
     * They are at work there, and nobody else has to wait for them
     */
    @Test
    public void blamesNobodyInTheSliceNextToIts() {
        this.fill(WHOLE);
        this.yard.stand(8, 64, 3);
        for (int y = 64; y < 67; y++) {
            this.yard.put(6, y, 1, Blocks.DIRT);
        }
        this.yard.put(6, 64, 6, Blocks.DIRT);
        this.yard.someoneAt("Other", 6.5, 67, 1.5);
        final SwarmTask task = SwarmTask.build("w", "house.schem", CORNER, new SwarmBox(0, 64, 0, 9, 69, 9), null, List.of(new SwarmBox(0, 64, 0, 9, 69, 3)), false, List.of(new int[]{6, 64, 6}));
        this.start(task);
        TestBaritone.set(BuilderProcess.class, this.builder, "ticksWithoutPath", 61);
        assertNull(this.ground.look(task).inTheWay);
        this.yard.someoneAt("Third", 6.5, 65, 6.5);
        assertEquals("Third", this.ground.look(task).inTheWay);
    }

    private BlockState[][][] tower(final int high, final int everySo) {
        final BlockState[][][] tower = new BlockState[7][7][high];
        for (int x = 0; x < 7; x++) {
            for (int z = 0; z < 7; z++) {
                for (int y = 0; y < high; y++) {
                    final boolean isThere = x == 0 || x == 6 || z == 0 || z == 6 || y % everySo == 0;
                    tower[x][z][y] = (isThere ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState();
                    if (isThere) {
                        this.yard.put(5 + x, 64 + y, 5 + z, Blocks.OAK_PLANKS);
                    }
                }
            }
        }
        this.yard.file("tower.schem", tower);
        this.yard.inventory.setItem(0, new ItemStack(Items.OAK_PLANKS, 5));
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        return tower;
    }

    /**
     * In the hole it wanted its steps, and below it wanted to close the hole, sixty times at a castle
     */
    @Test
    public void staysBelowTheHoleThatItClosesFromThere() {
        this.tower(9, 4);
        this.yard.put(8, 68, 8, Blocks.AIR);
        this.yard.put(8, 65, 8, Blocks.DIRT);
        this.yard.put(8, 66, 8, Blocks.DIRT);
        this.yard.stand(8, 67, 8);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 75, 14), null, List.of()));
        PathingCommand command = null;
        for (int tick = 0; tick < 3; tick++) {
            command = this.builderTick(false);
        }
        assertFalse("into the hole", command.goal.isInGoal(8, 68, 8));
        assertTrue(command.goal + "", command.goal.isInGoal(8, 66, 8));
    }

    /**
     * In the hole of a wall it put a step into the room, and in there it may not. So it turned round and took that out again
     */
    @Test
    public void mayPutNoStepInTheRoomThatItLeavesWhereverItStands() {
        this.tower(13, 12);
        this.yard.put(5, 66, 8, Blocks.AIR);
        this.yard.put(8, 74, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 4);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        this.builderTick(false);
        this.yard.put(8, 74, 8, Blocks.AIR);
        for (final int x : new int[]{5, 6}) {
            this.yard.put(6, 65, 8, x == 6 ? Blocks.DIRT : Blocks.AIR);
            if (x == 6) {
                this.builder.onFooting(new BetterBlockPos(6, 65, 8));
            }
            this.yard.stand(x, 66, 8);
            for (int tick = 0; tick < 3; tick++) {
                this.builderTick(false);
            }
            assertEquals("at " + x, COST_INF, this.builder.new BuilderCalculationContext().costOfPlacingAt(8, 66, 8, Blocks.AIR.defaultBlockState()), 0);
        }
    }

    /**
     * The last step in a tower, and no search finds a way to it
     */
    @Test
    public void closesTheWallOverAStepThatItNeverGetsTo() {
        this.tower(13, 12);
        this.yard.put(5, 66, 8, Blocks.AIR);
        this.yard.put(8, 65, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 4);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        boolean closes = false;
        int tick = 0;
        for (; tick < 3000 && !closes; tick++) {
            final PathingCommand command = this.builderTick(tick % 40 == 39);
            closes = command != null && command.goal != null && (command.goal + "").contains("x=5,y=66,z=8");
            assertFalse("at once", closes && tick < 600);
        }
        assertTrue("it stays open for good", closes);
    }

    /**
     * It may drop with its last step, but not with somebody else on there as well
     */
    @Test
    public void dropsNobodyElse() {
        final BlockState[][][] hut = new BlockState[7][7][12];
        for (final BlockState[][] slice : hut) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
            }
        }
        hut[0][0][0] = Blocks.OAK_PLANKS.defaultBlockState();
        this.yard.put(5, 64, 5, Blocks.OAK_PLANKS);
        this.yard.file("hut.schem", hut);
        this.yard.inventory.setItem(1, new ItemStack(Items.DIRT, 5));
        this.yard.put(8, 72, 8, Blocks.DIRT);
        this.yard.put(8, 69, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 3);
        this.start(SwarmTask.build("a", "hut.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        final MutableMoveResult down = new MutableMoveResult();
        Moves.DOWNWARD.apply(this.walkTo(), 8, 73, 8, down);
        assertEquals(70, down.y);
        this.yard.someoneAt("Alpha", 8.6, 73, 8.5);
        down.reset();
        Moves.DOWNWARD.apply(this.walkTo(), 8, 73, 8, down);
        assertEquals(COST_INF, down.cost, 0);
    }

    /**
     * Out of dirt it bridges with what it builds with, high up between two towers. It took those for wrong blocks, had them out again as
     * soon as it saw them, and was at it for twenty minutes
     */
    @Test
    public void knowsWhatItClimbsOnWithoutDirt() {
        this.fill(WHOLE);
        this.yard.put(5, 64, 1, Blocks.STONE_BRICKS);
        this.yard.stand(12, 64, 12);
        this.start(SwarmTask.build("w", "house.schem", CORNER, AROUND, null, List.of(), false, List.of(new int[]{5, 64, 1})));
        this.builderTick(false);
        final BuilderProcess.BuilderCalculationContext context = this.builder.new BuilderCalculationContext();
        assertTrue(context.dropsThrough(5, 64, 1, Blocks.STONE_BRICKS.defaultBlockState()));
        assertFalse("its house", context.dropsThrough(2, 65, 2, Blocks.OAK_PLANKS.defaultBlockState()));
    }

    /**
     * A search for the last order goes on while the next one begins
     */
    @Test
    public void aSearchOutlivesItsOrder() {
        this.tower(13, 12);
        this.yard.put(5, 66, 8, Blocks.AIR);
        this.yard.put(8, 74, 8, Blocks.DIRT);
        this.yard.stand(3, 64, 4);
        this.start(SwarmTask.build("a", "tower.schem", new int[]{5, 64, 5}, new SwarmBox(2, 64, 2, 14, 78, 14), null, List.of()));
        this.builderTick(false);
        this.yard.put(8, 74, 8, Blocks.AIR);
        this.yard.stand(6, 65, 8);
        this.builderTick(false);
        final BuilderProcess.BuilderCalculationContext context = this.builder.new BuilderCalculationContext();
        this.builder.clearArea(new BlockPos(30, 64, 30), new BlockPos(32, 66, 32));
        assertEquals(COST_INF, context.costOfPlacingAt(8, 66, 8, Blocks.AIR.defaultBlockState()), 0);
    }
}
