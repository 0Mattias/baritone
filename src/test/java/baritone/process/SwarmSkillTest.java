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

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.pathing.goals.Goal;
import baritone.api.process.PathingCommand;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.input.Input;
import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.process.swarm.SwarmWork;
import baritone.utils.InputOverrideHandler;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What a bot needs to get anywhere from an empty bag, with the windows and things of the real game and a server that does what a
 * test says.
 */
public class SwarmSkillTest {

    // also for what comes before and after a test, so that all of it is on one thread, which the game insists on
    @Rule
    public final Timeout timeout = Timeout.seconds(60);

    private static final int[] BENCH = {8, 64, 8};

    private final TestYard yard = new TestYard();
    private final SwarmGround ground = this.yard.ground();

    @Before
    public void isTheGamesThread() {
        this.yard.isHere();
    }

    @After
    public void close() {
        this.yard.close();
    }

    private void bag(final int slot, final Item item, final int count) {
        this.yard.inventory.getNonEquipmentItems().set(slot, new ItemStack(item, count));
    }

    private int carries(final Item item) {
        return this.yard.inventory.getNonEquipmentItems().stream().filter(stack -> stack.getItem() == item).mapToInt(ItemStack::getCount).sum();
    }

    private SwarmSkillProcess begin(final SwarmTask task) {
        this.ground.drop();
        assertNull(this.ground.begin(task));
        final SwarmSkillProcess process = (SwarmSkillProcess) baritone.TestBaritone.get(SwarmGround.class, this.ground, "skill");
        assertNotNull(process);
        assertTrue(process.isActive());
        return process;
    }

    /**
     * Until it's over, and then how it went
     */
    private SwarmWork.Progress finish(final SwarmTask task, final SwarmSkillProcess process) {
        for (int i = 0; i < 3000 && process.isActive(); i++) {
            process.onTick(false, true);
        }
        assertFalse("never ends", process.isActive());
        return this.ground.look(task);
    }

    private SwarmWork.Progress run(final SwarmTask task) {
        return this.finish(task, this.begin(task));
    }

    private SwarmWork.Progress runAt(final SwarmTask task, final AbstractContainerMenu window) {
        final SwarmSkillProcess process = this.begin(task);
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(BENCH[0], BENCH[1], BENCH[2]);
        process.onTick(false, true);
        process.onTick(false, true);
        this.yard.open(window);
        window.incrementStateId();
        return this.finish(task, process);
    }

    /**
     * The server puts out what a full grid makes, and does a shift click for as long as there is enough in it
     */
    private void recipe(final ItemStack makes, final Item... grid) {
        this.yard.server = (menu, slot) -> {
            while (true) {
                boolean right = true;
                for (int i = 0; i < grid.length; i++) {
                    final ItemStack there = menu.getSlot(i + 1).getItem();
                    right &= grid[i] == null ? there.isEmpty() : there.getItem() == grid[i];
                }
                menu.getSlot(0).set(right ? makes.copy() : ItemStack.EMPTY);
                if (!right || slot != 0) {
                    return;
                }
                if (menu.quickMoveStack(this.yard.me(), 0).isEmpty()) {
                    return; // no room
                }
            }
        };
    }

    private void assertTidy() {
        for (int i = 0; i <= 4; i++) {
            assertTrue("left in the grid", this.yard.bag().getSlot(i).getItem().isEmpty());
        }
        assertTrue("left on the pointer", this.yard.bag().getCarried().isEmpty());
        assertFalse("left open", this.yard.isOpen());
    }

    @Test
    public void craftsInItsHands() {
        this.bag(20, Items.OAK_PLANKS, 7);
        this.recipe(new ItemStack(Items.STICK, 4), Items.OAK_PLANKS, null, Items.OAK_PLANKS, null);
        final SwarmTask task = SwarmTask.craft("c", "stick", 9, List.of("oak_planks", "", "oak_planks", ""), null);
        assertTrue(this.run(task).done);
        assertEquals("only whole sets", 12, this.carries(Items.STICK));
        assertEquals(1, this.carries(Items.OAK_PLANKS));
        this.assertTidy();
        final int clicks = this.yard.windowClicks;
        assertTrue("it has that many already", this.run(task).done);
        assertEquals(clicks, this.yard.windowClicks);
    }

    @Test
    public void craftsAtATable() {
        this.yard.put(8, 64, 8, Blocks.CRAFTING_TABLE);
        this.bag(0, Items.COBBLESTONE, 2);
        this.bag(5, Items.COBBLESTONE, 40);
        this.bag(9, Items.STICK, 5);
        this.recipe(new ItemStack(Items.STONE_PICKAXE), Items.COBBLESTONE, Items.COBBLESTONE, Items.COBBLESTONE, null, Items.STICK, null, null, Items.STICK, null);
        final SwarmTask task = SwarmTask.craft("c", "stone_pickaxe", 2, List.of("cobblestone", "cobblestone", "cobblestone", "", "stick", "", "", "stick", ""), BENCH);
        assertTrue(this.runAt(task, new CraftingMenu(3, this.yard.inventory)).done);
        assertEquals(2, this.carries(Items.STONE_PICKAXE));
        assertEquals(36, this.carries(Items.COBBLESTONE));
        assertEquals(1, this.carries(Items.STICK));
        this.assertTidy();
    }

    @Test
    public void saysWhatItIsShortOfAndTidiesUp() {
        this.bag(0, Items.OAK_PLANKS, 6);
        this.recipe(new ItemStack(Items.CRAFTING_TABLE), Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS);
        final List<String> grid = List.of("oak_planks", "oak_planks", "oak_planks", "oak_planks");
        final SwarmWork.Progress progress = this.run(SwarmTask.craft("c", "crafting_table", 2, grid, null));
        assertTrue(progress.out);
        assertEquals("what it can make it makes", 1, this.carries(Items.CRAFTING_TABLE));
        assertEquals(2, this.carries(Items.OAK_PLANKS));
        this.assertTidy();
        // the planner is wrong about what that makes
        this.yard.inventory.clearContent();
        this.bag(0, Items.OAK_PLANKS, 6);
        assertTrue(this.run(SwarmTask.craft("d", "chest", 1, grid, null)).nothing);
        assertEquals(6, this.carries(Items.OAK_PLANKS));
        this.assertTidy();
    }

    /**
     * Three of one kind and one of the other are enough for two sets, but not side by side
     */
    @Test
    public void craftsFromTwoKindsOfWood() {
        for (final Item item : new Item[]{Items.OAK_PLANKS, Items.BIRCH_PLANKS}) { // no server has said what the tags are
            baritone.TestBaritone.set(Holder.Reference.class, item.builtInRegistryHolder(), "tags", Set.of(ItemTags.PLANKS));
        }
        this.bag(20, Items.OAK_PLANKS, 3);
        this.bag(21, Items.BIRCH_PLANKS, 1);
        this.yard.server = (menu, slot) -> {
            while (true) {
                final boolean right = menu.getSlot(1).getItem().is(ItemTags.PLANKS) && menu.getSlot(3).getItem().is(ItemTags.PLANKS) && menu.getSlot(2).getItem().isEmpty() && menu.getSlot(4).getItem().isEmpty();
                menu.getSlot(0).set(right ? new ItemStack(Items.STICK, 4) : ItemStack.EMPTY);
                if (!right || slot != 0) {
                    return;
                }
                if (menu.quickMoveStack(this.yard.me(), 0).isEmpty()) {
                    return; // no room
                }
            }
        };
        assertTrue(this.run(SwarmTask.craft("c", "stick", 8, List.of("#planks", "", "#planks", ""), null)).done);
        assertEquals(8, this.carries(Items.STICK));
        assertEquals(0, this.carries(Items.OAK_PLANKS) + this.carries(Items.BIRCH_PLANKS));
        this.assertTidy();
    }

    @Test
    public void putsEverythingBackWhenItIsCalledOff() {
        this.bag(0, Items.OAK_PLANKS, 6);
        final SwarmSkillProcess process = this.begin(SwarmTask.craft("c", "crafting_table", 1, List.of("oak_planks", "oak_planks", "oak_planks", "oak_planks"), null));
        for (int i = 0; i < 100 && this.yard.windowClicks < 3; i++) {
            process.onTick(false, true);
        }
        this.ground.drop();
        for (int i = 0; i < 100 && !this.ground.quiet(); i++) {
            assertTrue(i < 50);
        }
        assertEquals(6, this.carries(Items.OAK_PLANKS));
        this.assertTidy();
    }

    @Test
    public void aFullBagStopsNothingButTheCrafting() {
        for (int i = 0; i < 36; i++) {
            this.bag(i, Items.DIRT, 64);
        }
        this.bag(3, Items.OAK_LOG, 64);
        this.recipe(new ItemStack(Items.OAK_PLANKS, 4), Items.OAK_LOG, null, null, null);
        assertTrue(this.run(SwarmTask.craft("c", "oak_planks", 4, List.of("oak_log", "", "", ""), null)).full);
        assertEquals(64, this.carries(Items.OAK_LOG));
        this.assertTidy();
    }

    @Test
    public void smelts() {
        this.yard.put(8, 64, 8, Blocks.FURNACE);
        this.bag(0, Items.RAW_IRON, 9);
        this.bag(1, Items.COAL, 3);
        final FurnaceMenu furnace = new FurnaceMenu(4, this.yard.inventory);
        final int[] burns = {0};
        final SwarmTask task = SwarmTask.smelt("s", "iron_ingot", 5, "raw_iron", "coal", BENCH);
        final SwarmSkillProcess process = this.begin(task);
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        process.onTick(false, true);
        process.onTick(false, true);
        this.yard.open(furnace);
        furnace.incrementStateId();
        for (int i = 0; i < 4000 && process.isActive(); i++) {
            process.onTick(false, true);
            final ItemStack input = furnace.getSlot(0).getItem();
            final ItemStack fuel = furnace.getSlot(1).getItem();
            if (burns[0] == 0 && !fuel.isEmpty() && !input.isEmpty()) {
                fuel.shrink(1);
                burns[0] = 800;
            }
            burns[0] = Math.max(0, burns[0] - 1);
            furnace.setData(0, burns[0]);
            if (i % 100 == 99 && burns[0] > 0 && !input.isEmpty()) {
                input.shrink(1);
                final ItemStack made = furnace.getSlot(2).getItem();
                furnace.getSlot(2).set(new ItemStack(Items.IRON_INGOT, made.getCount() + 1));
            }
        }
        assertTrue(this.ground.look(task).done);
        assertEquals(5, this.carries(Items.IRON_INGOT));
        assertEquals("no more than it was asked for", 4, this.carries(Items.RAW_IRON));
        assertEquals("one piece of coal is enough for eight", 2, this.carries(Items.COAL));
        this.assertTidy();
        final SwarmWork.Progress cold = this.runAt(SwarmTask.smelt("u", "iron_ingot", 9, "raw_iron", "coal", BENCH), new FurnaceMenu(6, this.yard.inventory));
        assertTrue("nothing ever comes out of this one", cold.nothing);
        this.yard.inventory.clearContent();
        this.bag(0, Items.RAW_IRON, 4);
        this.bag(1, Items.STICK, 1);
        assertTrue("nothing to burn", this.runAt(SwarmTask.smelt("t", "iron_ingot", 9, "raw_iron", "coal", BENCH), new FurnaceMenu(5, this.yard.inventory)).out);
        assertEquals("it takes them out again", 4, this.carries(Items.RAW_IRON));
    }

    @Test
    public void putsOnTheLeastWornElytra() {
        this.bag(3, Items.ELYTRA, 1);
        this.bag(4, Items.ELYTRA, 1);
        this.yard.inventory.getNonEquipmentItems().get(3).setDamageValue(300);
        this.yard.inventory.getNonEquipmentItems().get(4).setDamageValue(10);
        this.yard.inventory.setItem(Inventory.INVENTORY_SIZE + 2, new ItemStack(Items.ELYTRA));
        this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 2).setDamageValue(400);
        assertTrue("it has one on", this.run(SwarmTask.wear("a", "elytra", "chest")).done);
        assertEquals(400, this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 2).getDamageValue());
        assertTrue(this.run(SwarmTask.wearFresh("b", "elytra", "chest")).done);
        assertEquals(10, this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 2).getDamageValue());
        assertEquals(2, this.carries(Items.ELYTRA));
        assertTrue("and keeps that on", this.run(SwarmTask.wearFresh("c", "elytra", "chest")).done);
        assertEquals(10, this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 2).getDamageValue());
        this.yard.inventory.clearContent();
        assertTrue("it has none", this.run(SwarmTask.wearFresh("d", "elytra", "chest")).out);
        this.assertTidy();
    }

    @Test
    public void getsDressed() {
        this.bag(12, Items.IRON_HELMET, 1);
        this.bag(13, Items.IRON_HELMET, 1);
        this.yard.inventory.getNonEquipmentItems().get(12).setDamageValue(100);
        this.yard.inventory.setItem(Inventory.INVENTORY_SIZE + 3, new ItemStack(Items.LEATHER_HELMET));
        assertTrue(this.run(SwarmTask.wear("w", "iron_helmet", null)).done);
        assertEquals(Items.IRON_HELMET, this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 3).getItem());
        assertEquals("the better one of the two", 0, this.yard.inventory.getItem(Inventory.INVENTORY_SIZE + 3).getDamageValue());
        assertEquals(1, this.carries(Items.LEATHER_HELMET));
        this.bag(0, Items.SHIELD, 1);
        assertTrue(this.run(SwarmTask.wear("x", "shield", null)).done);
        assertEquals(Items.SHIELD, this.yard.inventory.getItem(Inventory.SLOT_OFFHAND).getItem());
        assertTrue("it has none", this.run(SwarmTask.wear("y", "iron_boots", null)).out);
        this.bag(0, Items.DIRT, 5);
        assertTrue("nobody wears that", this.run(SwarmTask.wear("z", "dirt", null)).nothing);
        assertEquals(5, this.carries(Items.DIRT));
        this.assertTidy();
    }

    @Test
    public void throwsAwayExactlyThat() {
        this.bag(0, Items.DIRT, 64);
        this.bag(9, Items.DIRT, 10);
        this.bag(10, Items.STONE_PICKAXE, 1);
        this.bag(11, Items.STONE_PICKAXE, 1);
        this.yard.inventory.getNonEquipmentItems().get(11).setDamageValue(90);
        this.yard.stand(8, 64, 8);
        assertTrue(this.run(SwarmTask.toss("t", Map.of("dirt", 66, "stone_pickaxe", 1, "gravel", 3))).done);
        assertEquals(8, this.carries(Items.DIRT));
        assertEquals("the worse one goes", 0, this.yard.inventory.getNonEquipmentItems().get(10).getDamageValue());
        assertTrue(this.yard.inventory.getNonEquipmentItems().get(11).isEmpty());
        assertEquals(67, this.yard.thrown.stream().mapToInt(ItemStack::getCount).sum());
        this.assertTidy();
    }

    @Test
    public void eats() {
        this.bag(4, Items.BREAD, 2);
        this.yard.use = hand -> {
            this.yard.using(true);
            return InteractionResult.CONSUME;
        };
        final SwarmTask task = SwarmTask.eat("e", "bread");
        final SwarmSkillProcess process = this.begin(task);
        for (int i = 0; i < 32; i++) {
            process.onTick(false, true);
        }
        assertEquals("one bite, not one after the other", 1, this.yard.uses);
        assertEquals("bread", SwarmPlan.name(this.yard.inventory.getSelectedItem().getItem()));
        assertTrue("or the game stops at once", this.yard.holdsUseKey());
        this.yard.using(false);
        this.bag(4, Items.BREAD, 1);
        assertTrue(this.finish(task, process).done);
        assertFalse(this.yard.holdsUseKey());
        this.yard.hunger(0);
        assertTrue("it's full", this.run(task).done);
        assertEquals(1, this.yard.uses);
        this.yard.hunger(5);
        this.bag(4, Items.STICK, 1);
        assertTrue(this.run(task).out);
        // called off in the middle
        this.bag(4, Items.BREAD, 1);
        final SwarmSkillProcess again = this.begin(task);
        for (int i = 0; i < 9; i++) {
            again.onTick(false, true);
        }
        assertTrue(this.yard.holdsUseKey());
        this.ground.drop();
        assertFalse(this.yard.holdsUseKey());
        assertFalse(this.yard.me().isUsingItem());
    }

    @Test
    public void putsATableDown() {
        this.bag(2, Items.CRAFTING_TABLE, 1);
        final SwarmTask task = SwarmTask.use("u", "crafting_table", new int[]{8, 63, 8}, "up");
        final SwarmSkillProcess process = this.begin(task);
        final PathingCommand command = process.onTick(false, true);
        assertTrue(command.goal.isInGoal(8, 64, 10));
        assertFalse("too far", command.goal.isInGoal(8, 64, 13));
        assertFalse("in the way of it", command.goal.isInGoal(8, 64, 8));
        assertFalse("from below there's no seeing the top", command.goal.isInGoal(8, 61, 10));
        this.yard.stand(8, 64, 10);
        this.yard.useOn = (hand, hit) -> {
            assertEquals(new BlockPos(8, 63, 8), hit.getBlockPos());
            assertEquals(Direction.UP, hit.getDirection());
            this.yard.put(8, 64, 8, Blocks.CRAFTING_TABLE);
            this.yard.inventory.getSelectedItem().shrink(1);
            return InteractionResult.SUCCESS;
        };
        assertTrue(this.finish(task, process).done);
        assertEquals(1, this.yard.uses);
    }

    @Test
    public void saysThatNothingCameOfIt() {
        this.bag(2, Items.FLINT_AND_STEEL, 1);
        this.yard.stand(8, 64, 10);
        this.yard.use = hand -> InteractionResult.PASS;
        assertTrue(this.run(SwarmTask.use("u", "flint_and_steel", new int[]{8, 63, 8}, "up")).nothing);
        assertEquals("four times, with the block and with what's in the hand", 8, this.yard.uses);
        assertTrue("nothing to click on", this.run(SwarmTask.use("v", "flint_and_steel", new int[]{8, 66, 8}, null)).noWay);
        assertTrue("it has none", this.run(SwarmTask.use("w", "bucket", new int[]{8, 63, 8}, null)).out);
    }

    @Test
    public void fillsABucket() {
        this.bag(2, Items.BUCKET, 1);
        this.yard.put(8, 63, 8, Blocks.WATER);
        this.yard.stand(8, 64, 10);
        this.yard.useOn = (hand, hit) -> {
            throw new AssertionError("that would click through the water");
        };
        this.yard.use = hand -> {
            this.yard.inventory.setItem(this.yard.inventory.getSelectedSlot(), new ItemStack(Items.WATER_BUCKET));
            this.yard.put(8, 63, 8, Blocks.AIR);
            return InteractionResult.SUCCESS;
        };
        assertTrue(this.run(SwarmTask.use("u", "bucket", new int[]{8, 63, 8}, null)).done);
        assertEquals(1, this.carries(Items.WATER_BUCKET));
    }

    @Test
    public void sleepsUntilMorning() {
        this.yard.put(8, 64, 8, Blocks.BED.white());
        this.yard.stand(8, 64, 10);
        final int[] slept = {0};
        this.yard.useOn = (hand, hit) -> {
            this.yard.asleep(true);
            return InteractionResult.SUCCESS;
        };
        final SwarmTask task = SwarmTask.at(SwarmTask.Kind.SLEEP, "s", BENCH);
        final SwarmSkillProcess process = this.begin(task);
        for (int i = 0; i < 100; i++) {
            process.onTick(false, true);
            assertTrue(process.isActive());
        }
        assertEquals(1, this.yard.uses);
        this.yard.asleep(false);
        assertTrue("the clock says that it's day", this.finish(task, process).done);
        // by day it can only make this its home, and the server doesn't say so when it is already
        this.yard.useOn = (hand, hit) -> InteractionResult.SUCCESS;
        final int uses = this.yard.uses;
        assertTrue(this.run(task).done);
        assertEquals(uses + 1, this.yard.uses);
        this.yard.stand(8, 64, 12);
        final SwarmSkillProcess far = this.begin(task);
        assertFalse("nobody gets into a bed from there", far.onTick(false, true).goal.isInGoal(8, 64, 12));
        this.yard.useOn = (hand, hit) -> {
            this.yard.baritone.getSwarmUseProcess().bedIsHome();
            return InteractionResult.SUCCESS;
        };
        assertTrue(this.run(SwarmTask.use("b", null, BENCH, null)).done);
        this.yard.put(8, 64, 8, Blocks.STONE);
        assertTrue(this.run(task).noWay);
    }

    @Test
    public void stepsIntoAPortalAndIntoNothingElse() {
        final SwarmTask task = SwarmTask.at(SwarmTask.Kind.STEP, "p", new int[]{8, 63, 8});
        this.yard.stand(8, 64, 9);
        this.yard.put(8, 63, 8, Blocks.LAVA);
        assertTrue(this.run(task).noWay);
        this.yard.put(8, 63, 8, Blocks.END_PORTAL);
        this.yard.stand(8, 64, 12);
        final SwarmSkillProcess process = this.begin(task);
        final PathingCommand command = process.onTick(false, true);
        assertTrue(command.goal.isInGoal(8, 64, 9));
        assertFalse(command.goal.isInGoal(8, 64, 8));
        this.yard.stand(8, 64, 9);
        process.onTick(false, true);
        assertTrue(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(baritone.api.utils.input.Input.MOVE_FORWARD));
        assertTrue("and if that's no use it says so", this.finish(task, process).noWay);
    }

    /**
     * One of a hundred portals had no way to it, because the land around it wasn't there yet
     */
    @Test
    public void looksForAWayToAPortalMoreThanOnce() {
        this.yard.stand(8, 64, 12);
        this.yard.put(8, 63, 8, Blocks.END_PORTAL);
        final SwarmSkillProcess process = this.begin(SwarmTask.at(SwarmTask.Kind.STEP, "p", new int[]{8, 63, 8}));
        for (int tick = 0; tick < 100; tick++) {
            process.onTick(true, true); // with nothing around it that's over right away
            assertFalse("after " + tick, process.pollNoWay());
        }
        process.onTick(true, true);
        assertTrue(process.pollNoWay());
        assertFalse(process.pollNoWay());
    }

    /**
     * In the one to the Nether it has to stand for 80 ticks, however long it took to be lit
     */
    @Test
    public void standsInAPortalThatWasLitLateForAsLong() {
        this.yard.stand(8, 64, 9);
        final SwarmSkillProcess process = this.begin(SwarmTask.at(SwarmTask.Kind.STEP, "p", new int[]{8, 63, 8}));
        for (int tick = 0; tick < 95; tick++) {
            process.onTick(false, true);
        }
        this.yard.put(8, 63, 8, Blocks.END_PORTAL);
        for (int tick = 0; tick < 190; tick++) {
            process.onTick(false, true);
            assertTrue("after " + tick, process.isActive());
        }
    }

    /**
     * Another bot lit it, and the order was there before the game had heard of that
     */
    @Test
    public void waitsAMomentForAPortalThatIsJustLit() {
        this.yard.stand(8, 64, 12);
        final SwarmTask task = SwarmTask.at(SwarmTask.Kind.STEP, "p", new int[]{8, 63, 8});
        final SwarmSkillProcess process = this.begin(task);
        for (int tick = 0; tick < 60; tick++) {
            assertNull(process.onTick(false, true).goal);
            assertTrue(process.isActive());
        }
        this.yard.put(8, 63, 8, Blocks.END_PORTAL);
        assertNotNull(process.onTick(false, true).goal);
    }

    /**
     * Nobody can stand on the frames, and all that is around the portal is frames
     */
    @Test
    public void getsIntoThePortalOfAStronghold() {
        for (int i = 7; i <= 9; i++) {
            for (int j = 7; j <= 9; j++) {
                this.yard.put(i, 63, j, Blocks.END_PORTAL);
            }
            this.yard.put(i, 63, 6, Blocks.END_PORTAL_FRAME);
            this.yard.put(i, 63, 10, Blocks.END_PORTAL_FRAME);
            this.yard.put(6, 63, i, Blocks.END_PORTAL_FRAME);
            this.yard.put(10, 63, i, Blocks.END_PORTAL_FRAME);
        }
        this.yard.stand(8, 64, 14);
        final SwarmSkillProcess process = this.begin(SwarmTask.at(SwarmTask.Kind.STEP, "p", new int[]{8, 63, 8}));
        final Goal goal = process.onTick(false, true).goal;
        assertTrue("behind a frame", goal.isInGoal(8, 64, 11));
        assertFalse("on a frame", goal.isInGoal(8, 64, 10));
        assertFalse("over the portal", goal.isInGoal(8, 64, 9));
        this.yard.stand(8, 64, 11);
        assertNull(process.onTick(false, true).goal);
        assertTrue(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(baritone.api.utils.input.Input.MOVE_FORWARD));
        this.yard.stand(8, 64, 10);
        assertNull("over the frame, and not down on it yet", process.onTick(false, true).goal);
        assertTrue(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(baritone.api.utils.input.Input.MOVE_FORWARD));
        this.yard.stand(8, 64, 9);
        assertNull("and over the portal", process.onTick(false, true).goal);
        this.yard.stand(3, 64, 14); // something has hit it
        assertNotNull("not blindly on from there", process.onTick(false, true).goal);
        assertFalse(this.yard.baritone.getInputOverrideHandler().isInputForcedDown(baritone.api.utils.input.Input.MOVE_FORWARD));
    }

    /**
     * Goes where it wants to go and walks where it wants to walk, until it's in there
     */
    private boolean getsIn(final int[] to, final BooleanSupplier in) {
        final SwarmSkillProcess process = this.begin(SwarmTask.at(SwarmTask.Kind.STEP, "p", to));
        for (int i = 0; i < 700 && process.isActive() && !in.getAsBoolean(); i++) {
            final PathingCommand command = process.onTick(false, true);
            final InputOverrideHandler keys = this.yard.baritone.getInputOverrideHandler();
            if (command.goal != null) {
                this.yard.go(command.goal);
            } else if (keys.isInputForcedDown(Input.MOVE_FORWARD)) {
                this.yard.walk(keys.isInputForcedDown(Input.JUMP));
            }
        }
        return in.getAsBoolean();
    }

    /**
     * The eye in a frame is higher than the frame, and on top of it its feet are in the block above
     */
    @Test
    public void stepsOverTheEyesIntoThePortal() {
        for (final int ground : new int[]{63, 64}) { // level with the ground, and on top of it
            for (int i = 7; i <= 9; i++) {
                for (int j = 7; j <= 9; j++) {
                    this.yard.put(i, 63, j, Blocks.AIR);
                    this.yard.put(i, ground, j, Blocks.END_PORTAL);
                }
                for (final int[] frame : new int[][]{{i, 6}, {i, 10}, {6, i}, {10, i}}) {
                    this.yard.put(frame[0], ground, frame[1], Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true));
                }
            }
            for (final int[] from : new int[][]{{8, 14}, {13, 8}, {2, 7}, {9, 2}}) {
                this.yard.stand(from[0], 64, from[1]);
                assertTrue("from " + Arrays.toString(from) + ", ground " + ground + ", got to " + this.yard.position(),
                        this.getsIn(new int[]{8, ground, 8}, () -> this.yard.position().y < ground + 0.7 && this.yard.position().distanceTo(new Vec3(8.5, ground, 8.5)) < 5
                                && Math.abs(this.yard.position().x - 8.5) < 1.5 && Math.abs(this.yard.position().z - 8.5) < 1.5));
            }
        }
    }

    private void frame(final int bottom) {
        for (int x = 7; x <= 10; x++) {
            for (int y = 0; y <= 4; y++) {
                if ((x == 7 || x == 10) != (y == 0 || y == 4)) {
                    this.yard.put(x, bottom + y, 8, Blocks.OBSIDIAN);
                }
            }
        }
    }

    /**
     * Whoever builds a frame puts it on the ground more often than into it
     */
    @Test
    public void getsIntoAPortalThatStandsOnTheGround() {
        this.frame(64);
        for (int y = 65; y <= 67; y++) {
            this.yard.put(8, y, 8, Blocks.NETHER_PORTAL);
            this.yard.put(9, y, 8, Blocks.NETHER_PORTAL);
        }
        for (final int[] from : new int[][]{{8, 12}, {3, 8}, {12, 4}}) {
            this.yard.stand(from[0], 64, from[1]);
            assertTrue("from " + Arrays.toString(from) + ", got to " + this.yard.position(),
                    this.getsIn(new int[]{9, 66, 8}, () -> SwarmUseProcess.isPortal(this.yard.me().level().getBlockState(BlockPos.containing(this.yard.position())).getBlock())));
        }
    }

    /**
     * A server that makes that world only now says nothing for so long, and it gave up in there
     */
    @Test
    public void waitsInAPortalUntilTheServerHasMadeTheNether() {
        this.frame(63);
        for (int y = 64; y <= 66; y++) {
            this.yard.put(8, y, 8, Blocks.NETHER_PORTAL);
            this.yard.put(9, y, 8, Blocks.NETHER_PORTAL);
        }
        this.yard.stand(8, 64, 12);
        final int[] ticks = {0};
        assertTrue(this.getsIn(new int[]{8, 64, 8}, () -> SwarmUseProcess.isPortal(this.yard.me().level().getBlockState(BlockPos.containing(this.yard.position())).getBlock()) && ++ticks[0] > 400));
    }

    // walks where it wants to and clicks, until it's over. how often it clicked on the top of that block
    private int lights(final int x, final int y, final int z) {
        this.bag(2, Items.FLINT_AND_STEEL, 1);
        final int[] clicks = {0};
        this.yard.useOn = (hand, hit) -> {
            assertEquals(new BlockPos(x, y, z), hit.getBlockPos());
            assertEquals(Direction.UP, hit.getDirection());
            assertFalse("in its own fire", this.yard.feet.z == z && Math.abs(this.yard.feet.x - x) <= 1 && this.yard.feet.y > y);
            clicks[0]++;
            this.yard.inventory.getSelectedItem().setDamageValue(1);
            return InteractionResult.SUCCESS;
        };
        final SwarmTask task = SwarmTask.use("u", "flint_and_steel", new int[]{x, y, z}, "up");
        final SwarmSkillProcess process = this.begin(task);
        for (int i = 0; i < 600 && process.isActive(); i++) {
            final PathingCommand command = process.onTick(false, true);
            if (command.goal != null && !command.goal.isInGoal(this.yard.feet.x, this.yard.feet.y, this.yard.feet.z)) {
                this.yard.go(command.goal);
            }
        }
        assertFalse("never ends", process.isActive());
        assertEquals(clicks[0] > 0, this.ground.look(task).done);
        return clicks[0];
    }

    /**
     * From the side one of the posts is in the way of most of what there is to click on
     */
    @Test
    public void lightsAPortalFromTheSide() {
        for (final int bottom : new int[]{63, 64}) {
            this.frame(bottom);
            for (final int[] from : new int[][]{{2, 5}, {2, 11}, {13, 5}, {13, 11}, {5, 7}, {12, 9}, {2, 8}, {8, 8}, {9, 8}}) {
                this.yard.stand(from[0], 64, from[1]);
                assertEquals("from " + Arrays.toString(from), 1, this.lights(8, bottom, 8));
            }
        }
    }

    /**
     * There's only one side from where it can be seen, and that isn't the nearest
     */
    @Test
    public void goesWhereItCanSeeWhatToClickOn() {
        for (int y = 64; y <= 66; y++) {
            for (final int[] wall : new int[][]{{7, 8}, {9, 8}, {8, 7}}) {
                this.yard.put(wall[0], y, wall[1], Blocks.STONE);
            }
        }
        this.yard.stand(8, 64, 3);
        assertEquals(1, this.lights(8, 63, 8));
        for (int y = 64; y <= 66; y++) {
            this.yard.put(8, y, 9, Blocks.STONE);
        }
        this.yard.stand(8, 64, 3);
        assertEquals("walled in", 0, this.lights(8, 63, 8));
    }

    /**
     * The frame of a portal of the Nether, whose sides hide the ground in it from most places beside it
     */
    @Test
    public void looksPastTheSideOfAFrame() {
        for (int y = 63; y <= 67; y++) {
            this.yard.put(6, y, 8, Blocks.OBSIDIAN);
            this.yard.put(9, y, 8, Blocks.OBSIDIAN);
        }
        this.bag(2, Items.FLINT_AND_STEEL, 1);
        final SwarmTask task = SwarmTask.use("u", "flint_and_steel", new int[]{7, 63, 8}, "up");
        this.yard.useOn = (hand, hit) -> {
            assertEquals(new BlockPos(7, 63, 8), hit.getBlockPos());
            assertEquals(Direction.UP, hit.getDirection());
            this.yard.put(7, 63, 8, Blocks.OBSIDIAN); // so that something has changed
            return InteractionResult.SUCCESS;
        };
        this.yard.stand(4, 64, 8);
        final SwarmSkillProcess process = this.begin(task);
        assertTrue("near enough", process.onTick(false, true).goal.isInGoal(4, 64, 8));
        PathingCommand command = null;
        for (int i = 0; i < 30; i++) {
            command = process.onTick(false, true);
        }
        assertEquals(0, this.yard.uses);
        assertFalse("behind the side of it", command.goal.isInGoal(4, 64, 8));
        assertFalse("and nearer that's no better", command.goal.isInGoal(5, 64, 8));
        assertTrue("in front of it", command.goal.isInGoal(7, 64, 6));
        assertTrue("and past the corner", command.goal.isInGoal(6, 64, 7));
        assertFalse("not in the fire", command.goal.isInGoal(7, 64, 8));
        this.yard.stand(6, 64, 7);
        assertTrue(this.finish(task, process).done);
        assertEquals(1, this.yard.uses);
    }

    /**
     * Its eyes are higher than the roof that keeps it out, and nobody under there sees them
     */
    @Test
    public void hitsAnEndermanUnderARoofAndNotThroughAWall() {
        for (int x = 7; x <= 9; x++) {
            for (int z = 9; z <= 11; z++) {
                this.yard.put(x, 66, z, Blocks.STONE);
            }
        }
        final int enderman = this.yard.enderman(8.5, 64, 8.5);
        this.yard.annoy(enderman);
        this.yard.stand(8, 64, 10);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", enderman, null, true));
        process.onTick(false, true);
        assertEquals(1, this.yard.hits());
        for (int y = 64; y <= 65; y++) {
            this.yard.put(8, y, 9, Blocks.STONE);
            this.yard.put(7, y, 9, Blocks.STONE);
            this.yard.put(9, y, 9, Blocks.STONE);
        }
        process.onTick(false, true);
        assertEquals("not through a wall", 1, this.yard.hits());
    }

    @Test
    public void digsUpNobodysBed() { // nothing can look through the chunks here
        final SwarmTask task = SwarmTask.mine("m", List.of("gold_block"), 1, null, List.of(new SwarmBox(8, 64, 8, 10, 64, 10)));
        this.ground.update(task);
        assertFalse("nor on its way", this.ground.limits().mayBreak(9, 64, 9, Blocks.GOLD_BLOCK.defaultBlockState()));
        assertTrue(this.ground.limits().mayBreak(4, 64, 4, Blocks.GOLD_BLOCK.defaultBlockState()));
        final MineProcess miner = this.yard.baritone.getMineProcess();
        final Predicate<BlockPos> off = pos -> !this.ground.limits().mayBreak(pos.getX(), pos.getY(), pos.getZ(), Blocks.GOLD_BLOCK.defaultBlockState());
        baritone.TestBaritone.set(MineProcess.class, miner, "off", off);
        final List<BlockPos> known = new ArrayList<>(List.of(new BlockPos(9, 64, 9), new BlockPos(4, 64, 4), new BlockPos(8, 64, 8)));
        miner.leaveOut(known, List.of(new BlockPos(8, 64, 8)));
        assertEquals("what fell there it takes", List.of(new BlockPos(4, 64, 4), new BlockPos(8, 64, 8)), known);
        this.ground.update(SwarmTask.mine("n", List.of("gold_block"), 1, null, List.of()));
        assertNull(this.ground.limits());
    }

    @Test
    public void hitsNothingThatItShouldNot() {
        final int cow = this.yard.cow(8.5, 64, 8.5);
        this.yard.name(cow);
        assertNotNull("somebody's", this.ground.begin(SwarmTask.hit("h", cow, null, false)));
        final int bread = this.yard.drop(new ItemStack(Items.BREAD), 8.5, 64, 9.5);
        assertNotNull("a server throws out whoever does that", this.ground.begin(SwarmTask.hit("i", bread, null, false)));
        assertEquals(0, this.yard.hits());
        assertNotNull("no such state", this.ground.begin(SwarmTask.mine("m", List.of("end_portal_frame[eyes=false]"), 1, null, List.of())));
        assertNotNull(this.ground.begin(SwarmTask.mine("n", List.of("no_such_block"), 1, null, List.of())));
    }

    @Test
    public void hitsUntilItIsGone() {
        final int cow = this.yard.cow(8.5, 64, 8.5);
        this.bag(3, Items.IRON_SWORD, 1);
        final SwarmTask task = SwarmTask.hit("h", cow, "iron_sword", false);
        final SwarmSkillProcess process = this.begin(task);
        final PathingCommand command = process.onTick(false, true);
        assertTrue(command.goal.isInGoal(8, 64, 9));
        assertEquals(0, this.yard.hits());
        this.yard.stand(8, 64, 10);
        assertTrue(this.finish(task, process).done);
        assertEquals(3, this.yard.hits());
        assertEquals(Items.IRON_SWORD, this.yard.inventory.getSelectedItem().getItem());
        assertTrue("never heard of it", this.run(SwarmTask.hit("i", 5, null, false)).noWay);
    }

    @Test
    public void letsItCome() {
        final SwarmTask task = SwarmTask.hit("h", this.yard.cow(8.5, 64, 4.5), null, true);
        this.yard.stand(8, 64, 10);
        final SwarmSkillProcess process = this.begin(task);
        for (int i = 0; i < 50; i++) {
            assertNull("it stays under its roof", process.onTick(false, true).goal);
        }
        assertEquals(0, this.yard.hits());
        this.yard.stand(8, 64, 6);
        assertTrue(this.finish(task, process).done);
    }

    /**
     * It stands still for as long as somebody looks at it
     */
    @Test
    public void staresAtAnEndermanOnlyUntilItIsAngry() {
        final int enderman = this.yard.enderman(8.5, 64, 2.5);
        this.yard.stand(8, 64, 10);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", enderman, null, true));
        process.onTick(false, true);
        assertTrue("up to its eyes", this.yard.pitch() < 0);
        this.yard.annoy(enderman);
        process.onTick(false, true);
        assertTrue("at the ground", this.yard.pitch() > 45);
        this.yard.stand(8, 64, 5);
        process.onTick(false, true);
        assertTrue("straight at it", this.yard.pitch() > -5 && this.yard.pitch() < 45);
    }

    /**
     * Under a roof two high it can't get in, and its eyes are above the roof
     */
    @Test
    public void hitsAnEndermanFromUnderARoof() {
        for (int x = 7; x <= 9; x++) {
            for (int z = 7; z <= 9; z++) {
                this.yard.put(x, 66, z, Blocks.STONE);
            }
        }
        for (final double[] at : new double[][]{{10.5, 8.5}, {8.5, 6.5}, {10.5, 10.5}, {10.4, 9.3}}) {
            final int enderman = this.yard.enderman(at[0], 64, at[1]);
            this.yard.annoy(enderman);
            this.yard.stand(8, 64, 8);
            final int hits = this.yard.hits();
            final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", enderman, null, true));
            process.onTick(false, true);
            assertEquals("at " + Arrays.toString(at), hits + 1, this.yard.hits());
            assertTrue("not at its eyes", this.yard.pitch() > -5);
        }
    }

    /**
     * It may take longer than anything else it does without moving
     */
    @Test
    public void waitsForAsLongAsSomethingComesOfIt() {
        final SwarmTask task = SwarmTask.hit("h", this.yard.enderman(8.5, 64, 2.5), null, true);
        this.yard.stand(8, 64, 12);
        final SwarmSkillProcess process = this.begin(task);
        process.onTick(false, true);
        assertTrue(this.ground.look(task).busy);
        for (int i = 0; i < 300; i++) {
            process.onTick(false, true);
            this.ground.look(task);
        }
        assertFalse("nothing happens", this.ground.look(task).busy);
        this.yard.stand(8, 64, 8);
        process.onTick(false, true);
        assertTrue("it's closer", process.isGettingOn());
    }

    /**
     * Beside a chest, and there's no way to click on it
     */
    @Test
    public void saysSoWhenSomethingIsInFrontOfATable() {
        this.yard.put(8, 64, 8, Blocks.CRAFTING_TABLE);
        this.yard.put(8, 65, 8, Blocks.STONE);
        this.yard.put(8, 64, 9, Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING, Direction.SOUTH));
        this.bag(0, Items.COBBLESTONE, 3);
        this.bag(1, Items.STICK, 2);
        this.yard.stand(8, 64, 9);
        final SwarmTask task = SwarmTask.craft("c", "stone_pickaxe", 1, List.of("cobblestone", "cobblestone", "cobblestone", "", "stick", "", "", "stick", ""), BENCH);
        assertTrue(this.run(task).noWay);
    }

    @Test
    public void hitsNothingThroughAWall() {
        for (int x = 1; x < 15; x++) {
            for (int y = 64; y < 68; y++) {
                this.yard.put(x, y, 7, Blocks.STONE);
            }
        }
        this.yard.stand(8, 64, 8);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", this.yard.cow(8.5, 64, 6.5), null, true));
        process.onTick(false, true);
        assertEquals(0, this.yard.hits());
        this.yard.put(8, 64, 7, Blocks.AIR); // over its back it can't see, but there
        this.yard.put(8, 65, 7, Blocks.AIR);
        process.onTick(false, true);
        assertEquals(1, this.yard.hits());
    }

    @Test
    public void closesItselfIn() {
        this.bag(2, Items.COBBLESTONE, 20);
        for (int x = 6; x <= 10; x++) {
            for (int z = 6; z <= 10; z++) {
                for (int y = 60; y < 64; y++) {
                    this.yard.put(x, y, z, Blocks.STONE);
                }
            }
        }
        // three deep in a hole, with a tunnel to one side
        for (int y = 61; y < 64; y++) {
            this.yard.put(8, y, 8, Blocks.AIR);
        }
        this.yard.put(9, 61, 8, Blocks.AIR);
        this.yard.put(9, 62, 8, Blocks.AIR);
        this.yard.stand(8, 61, 8);
        this.yard.useOn = (hand, hit) -> {
            final BlockPos at = hit.getBlockPos().relative(hit.getDirection());
            this.yard.put(at.getX(), at.getY(), at.getZ(), Blocks.COBBLESTONE);
            this.yard.inventory.getSelectedItem().shrink(1);
            return InteractionResult.SUCCESS;
        };
        assertTrue(this.run(SwarmTask.shut("s", "cobblestone")).done);
        assertEquals(17, this.carries(Items.COBBLESTONE));
        assertTrue("nothing left to do", this.run(SwarmTask.shut("t", "cobblestone")).done);
        assertEquals(17, this.carries(Items.COBBLESTONE));
        this.yard.stand(3, 64, 3);
        assertTrue("there is nothing to put a roof against", this.run(SwarmTask.shut("u", "cobblestone")).noWay);
        assertEquals("but walls are", 9, this.carries(Items.COBBLESTONE));
    }

    private boolean presses(final Input key) {
        return this.yard.baritone.getInputOverrideHandler().isInputForcedDown(key);
    }

    /**
     * Whoever dies in the open wakes up between the same zombies. So the bed goes into the wall of the hole
     */
    @Test
    public void digsRoomForItsBed() {
        for (int x = 2; x < 14; x++) {
            for (int z = 2; z < 14; z++) {
                for (int y = 58; y < 64; y++) {
                    this.yard.put(x, y, z, Blocks.STONE);
                }
            }
        }
        this.yard.put(8, 60, 8, Blocks.AIR);
        this.yard.put(8, 61, 8, Blocks.AIR);
        this.yard.stand(8, 60, 8);
        this.yard.takeRoom();
        this.bag(2, Items.BED.white(), 1);
        final BlockPos[] put = {null};
        this.yard.useOn = (hand, hit) -> {
            put[0] = hit.getBlockPos().above();
            this.yard.put(put[0].getX(), put[0].getY(), put[0].getZ(), Blocks.BED.white());
            this.yard.inventory.getSelectedItem().shrink(1);
            return InteractionResult.SUCCESS;
        };
        final SwarmTask task = SwarmTask.use("b", "white_bed", null, null);
        final SwarmSkillProcess process = this.begin(task);
        int dug = 0;
        final boolean tools = TestSettings.get().autoTool.value;
        TestSettings.get().autoTool.value = false; // which one is best is for the game's registries to say
        try {
            for (int i = 0; i < 3000 && process.isActive(); i++) {
                process.onTick(false, true);
                final BlockPos at = (BlockPos) baritone.TestBaritone.get(SwarmUseProcess.class, process, "digs");
                if (at != null && !this.yard.world().getBlockState(at).isAir()) {
                    this.yard.put(at.getX(), at.getY(), at.getZ(), Blocks.AIR);
                    dug++;
                }
            }
        } finally {
            TestSettings.get().autoTool.value = tools;
        }
        assertTrue(this.ground.look(task).done);
        assertEquals("two long and two high", 4, dug);
        assertEquals(60, put[0].getY());
        assertEquals("right beside it", 1, put[0].distManhattan(new BlockPos(8, 60, 8)));
    }

    @Test
    public void swimsOutOfLava() {
        for (int x = 5; x <= 9; x++) {
            for (int z = 5; z <= 9; z++) {
                this.yard.put(x, 62, z, Blocks.LAVA);
                this.yard.put(x, 63, z, Blocks.LAVA);
            }
        }
        this.yard.stand(8, 62, 8);
        final List<BlockPos> way = SwarmUseProcess.wayOut(this.yard.world(), new BlockPos(8, 62, 8), false);
        final BlockPos shore = way.get(way.size() - 1);
        assertEquals("the ground around it", 64, shore.getY());
        assertEquals("the nearest side", 2, Math.max(Math.abs(shore.getX() - 8), Math.abs(shore.getZ() - 8)));
        for (int i = 1; i < way.size(); i++) {
            assertEquals("one step after the other", 1, way.get(i).distManhattan(way.get(i - 1)));
        }
        final SwarmTask task = SwarmTask.at(SwarmTask.Kind.OUT, "o", null);
        final SwarmSkillProcess process = this.begin(task);
        process.onTick(false, true);
        assertTrue(this.presses(Input.JUMP));
        this.yard.stand(shore.getX(), shore.getY(), shore.getZ());
        assertTrue(this.finish(task, process).done);
    }

    @Test
    public void digsItsWayOutThroughABankThatIsTooHigh() {
        for (int x = 2; x < 14; x++) {
            for (int z = 2; z < 14; z++) {
                this.yard.put(x, 60, z, Blocks.NETHERRACK);
                for (int y = 61; y < 64; y++) {
                    this.yard.put(x, y, z, x == 8 && z == 8 ? y == 61 ? Blocks.LAVA : Blocks.AIR : Blocks.NETHERRACK);
                }
            }
        }
        final BlockPos feet = new BlockPos(8, 61, 8);
        final BlockPos first = SwarmUseProcess.bankToCut(this.yard.world(), feet, Set.of());
        assertEquals("down to a floor just above the lava, from the top on", 63, first.getY());
        this.yard.put(first.getX(), first.getY(), first.getZ(), Blocks.AIR);
        final BlockPos second = SwarmUseProcess.bankToCut(this.yard.world(), feet, Set.of());
        assertEquals(first.below(), second);
        this.yard.put(second.getX(), second.getY(), second.getZ(), Blocks.AIR);
        assertEquals(second, SwarmUseProcess.wayOut(this.yard.world(), feet, false).getLast());
    }

    @Test
    public void swimsToTheBankThatItCanDigItsWayThrough() {
        for (int x = 2; x < 14; x++) {
            for (int z = 2; z < 14; z++) {
                this.yard.put(x, 60, z, Blocks.NETHERRACK);
                for (int y = 61; y < 64; y++) {
                    this.yard.put(x, y, z, Math.abs(x - 8) <= 1 && Math.abs(z - 8) <= 1 ? y == 61 ? Blocks.LAVA : Blocks.AIR : Blocks.NETHERRACK);
                }
            }
        }
        final BlockPos feet = new BlockPos(8, 61, 8);
        assertNull("nothing beside it", SwarmUseProcess.bankToCut(this.yard.world(), feet, Set.of()));
        final List<BlockPos> way = SwarmUseProcess.wayToBank(this.yard.world(), feet, Set.of());
        assertEquals(2, way.size());
        assertNotNull(SwarmUseProcess.bankToCut(this.yard.world(), way.get(1), Set.of()));
        this.yard.stand(8, 61, 8);
        this.begin(SwarmTask.at(SwarmTask.Kind.OUT, "o", null)).onTick(false, true);
        assertTrue(this.presses(Input.MOVE_FORWARD));
        // one deeper, the bank down there is no way out
        this.yard.put(7, 59, 8, Blocks.NETHERRACK);
        this.yard.put(7, 60, 8, Blocks.LAVA);
        final BlockPos below = new BlockPos(7, 60, 8);
        final BlockPos cut = SwarmUseProcess.bankToCut(this.yard.world(), below.above(), Set.of());
        assertEquals("above the lava, or it would run in", 63, cut.getY());
        assertEquals("the same one when it sinks", cut, SwarmUseProcess.bankToCut(this.yard.world(), below, Set.of()));
        assertEquals("and when it comes up", cut, SwarmUseProcess.bankToCut(this.yard.world(), below.above(2), Set.of()));
        this.yard.stand(7, 62, 8);
        TestBaritone.set(Entity.class, this.yard.me(), "onGround", false);
        final SwarmSkillProcess process = this.begin(SwarmTask.at(SwarmTask.Kind.OUT, "o", null));
        this.yard.lookingAt = cut;
        process.onTick(false, true);
        assertTrue("digs on in the air above it", this.presses(Input.CLICK_LEFT));
    }

    /**
     * A sword that is all ready hits whoever stands beside the zombie too
     */
    @Test
    public void hitsSoftlyWithSomebodysAnimalBesideIt() {
        final Item sword = Items.IRON_SWORD;
        final Object tags = TestBaritone.get(Holder.Reference.class, sword.builtInRegistryHolder(), "tags");
        TestBaritone.set(Holder.Reference.class, sword.builtInRegistryHolder(), "tags", Set.of(ItemTags.SWORDS));
        try {
            this.yard.stand(8, 64, 8);
            this.bag(0, sword, 1);
            final int cow = this.yard.cow(9.5, 64, 6.5);
            this.yard.name(cow);
            final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", this.yard.zombie(8.5, 64, 6.5), "iron_sword", false));
            for (int i = 0; i < 5; i++) {
                process.onTick(false, true);
            }
            assertEquals("not with all its strength", 0, this.yard.hits());
            this.yard.tire(0.28F);
            process.onTick(false, true);
            assertEquals(1, this.yard.hits());
        } finally {
            TestBaritone.set(Holder.Reference.class, sword.builtInRegistryHolder(), "tags", tags);
        }
    }

    /**
     * Its arm is longer than theirs
     */
    @Test
    public void stepsBackFromAZombieBetweenTwoBlows() {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                this.yard.put(x, 63, z, Blocks.STONE);
            }
        }
        this.yard.stand(8, 64, 8);
        this.bag(0, Items.IRON_SWORD, 1);
        final int zombie = this.yard.zombie(8.5, 64, 6.5);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", zombie, "iron_sword", false));
        this.yard.tire(0.5F);
        process.onTick(false, true);
        assertTrue(this.presses(Input.MOVE_BACK));
        assertEquals(0, this.yard.hits());
        for (int x = 7; x <= 9; x++) {
            this.yard.put(x, 63, 9, Blocks.AIR);
        }
        process.onTick(false, true);
        assertFalse("not over the edge", this.presses(Input.MOVE_BACK));
        assertTrue("there is room beside it", this.presses(Input.MOVE_LEFT) || this.presses(Input.MOVE_RIGHT));
        for (final int[] at : new int[][]{{7, 7}, {9, 7}, {7, 8}, {9, 8}, {7, 9}, {8, 9}, {9, 9}}) {
            this.yard.put(at[0], 64, at[1], Blocks.STONE);
            this.yard.put(at[0], 65, at[1], Blocks.STONE);
        }
        process.onTick(false, true);
        assertFalse("nowhere to go", this.presses(Input.MOVE_BACK) || this.presses(Input.MOVE_LEFT) || this.presses(Input.MOVE_RIGHT));
        this.yard.tire(0);
        for (int i = 0; i < 5; i++) {
            process.onTick(false, true);
        }
        assertTrue(this.yard.hits() > 0);
    }

    @Test
    public void finishesTheWoundedOneFirst() {
        this.yard.stand(8, 64, 8);
        final int fresh = this.yard.zombie(8.5, 64, 6.5);
        final int wounded = this.yard.zombie(10.5, 64, 8.5);
        this.yard.wound(wounded, 4);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", fresh, null, false));
        process.onTick(false, true);
        assertEquals(1, this.yard.hits());
        assertEquals(wounded, this.yard.lastHit());
        this.yard.wound(wounded, 20);
        process.onTick(false, true);
        assertEquals("the one it was told", fresh, this.yard.lastHit());
    }

    /**
     * That's how it died with a sword in its hand: it waited for one of them while two others stood at its side
     */
    @Test
    public void hitsWhoeverIsThereWhileTheOtherIsNot() {
        this.yard.stand(8, 64, 8);
        final int told = this.yard.zombie(8.5, 64, 4.5);
        final int here = this.yard.zombie(9.5, 64, 8.5);
        this.begin(SwarmTask.hit("h", told, null, false)).onTick(false, true);
        assertEquals(1, this.yard.hits());
        assertEquals(here, this.yard.lastHit());
    }

    @Test
    public void neverHitsAPlayer() {
        this.yard.stand(8, 64, 8);
        final int somebody = this.yard.player(9.5, 64, 8.5);
        assertNotNull("not even when it's told to", this.yard.baritone.getSwarmHitProcess().refuses(somebody));
        final int told = this.yard.zombie(8.5, 64, 4.5);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", told, null, false));
        for (int i = 0; i < 20; i++) {
            process.onTick(false, true);
        }
        assertEquals("whoever stands beside it", 0, this.yard.hits());
    }

    /**
     * Both at once held the shield up for good, and hit nothing but air
     */
    @Test
    public void hitsSoftlyFromBehindAShieldToo() {
        final Item sword = Items.IRON_SWORD;
        final Object tags = TestBaritone.get(Holder.Reference.class, sword.builtInRegistryHolder(), "tags");
        TestBaritone.set(Holder.Reference.class, sword.builtInRegistryHolder(), "tags", Set.of(ItemTags.SWORDS));
        try {
            this.yard.stand(8, 64, 8);
            this.bag(0, sword, 1);
            this.yard.inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.SHIELD));
            this.yard.player(9.5, 64, 8.5); // another bot at its side
            final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", this.yard.zombie(8.5, 64, 6.5), "iron_sword", false));
            for (float tired = 1; tired > 0; tired -= 0.08F) {
                this.yard.tire(tired);
                process.onTick(false, true);
            }
            assertTrue("never hits", this.yard.hits() > 0);
        } finally {
            TestBaritone.set(Holder.Reference.class, sword.builtInRegistryHolder(), "tags", tags);
        }
    }

    @Test
    public void leavesACreeperNoTimeToGoOff() {
        final int creeper = this.yard.creeper(8.5, 64, 4.5);
        this.yard.stand(8, 64, 8);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", creeper, null, false));
        assertNull("it comes by itself", process.onTick(false, true).goal);
        assertFalse(this.presses(Input.MOVE_FORWARD) || this.presses(Input.MOVE_BACK));
        assertEquals(0, this.yard.hits());
        this.yard.standAt(8.5, 64, 7.8);
        process.onTick(false, true);
        assertEquals(0, this.yard.hits());
        this.yard.standAt(8.5, 64, 7.7);
        process.onTick(false, true);
        assertEquals("before it is within three blocks", 1, this.yard.hits());
        this.yard.tire(1);
        process.onTick(false, true);
        assertTrue(this.presses(Input.MOVE_BACK));
        assertFalse("nor up in the air when it goes off", this.presses(Input.JUMP));
    }

    @Test
    public void runsFromAFuseAtOnce() {
        final int creeper = this.yard.creeper(8.5, 64, 6.5);
        this.yard.light(creeper);
        this.yard.stand(8, 64, 8);
        final int zombie = this.yard.zombie(8.5, 64, 2.5);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", zombie, null, false));
        assertNull("no path is that quick", process.onTick(false, true).goal);
        assertEquals("one for the way", creeper, this.yard.lastHit());
        assertTrue(this.presses(Input.MOVE_FORWARD));
        assertEquals("away from it", 0, this.yard.yaw(), 1);
        for (final int[] at : new int[][]{{7, 7}, {8, 7}, {9, 7}, {7, 8}, {9, 8}, {7, 9}, {8, 9}, {9, 9}}) {
            this.yard.put(at[0], 64, at[1], Blocks.STONE);
            this.yard.put(at[0], 65, at[1], Blocks.STONE);
        }
        assertNotNull("somebody has to find a way out of there", process.onTick(false, true).goal);
    }

    /**
     * On the way down it hits harder
     */
    @Test
    public void jumpsBeforeItHits() {
        this.yard.stand(8, 64, 8);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", this.yard.zombie(8.5, 64, 5.2), null, false));
        this.yard.tire(0.9F);
        process.onTick(false, true);
        assertFalse("it would be down again too early", this.presses(Input.JUMP));
        this.yard.tire(0.5F);
        process.onTick(false, true);
        assertTrue(this.presses(Input.JUMP));
        this.yard.put(8, 66, 8, Blocks.STONE);
        process.onTick(false, true);
        assertFalse("not against the ceiling", this.presses(Input.JUMP));
        this.yard.put(8, 66, 8, Blocks.AIR);
        this.yard.zombie(11.5, 64, 8.5);
        process.onTick(false, true);
        assertFalse("not between several", this.presses(Input.JUMP));
    }

    @Test
    public void runsAtWhoeverShoots() {
        this.yard.stand(8, 64, 8);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", this.yard.skeleton(8.5, 64, 3.5), null, false));
        assertNull(process.onTick(false, true).goal);
        assertTrue(this.presses(Input.MOVE_FORWARD));
        this.yard.put(8, 63, 7, Blocks.AIR);
        assertNotNull("not into a hole", process.onTick(false, true).goal);
        assertFalse(this.presses(Input.MOVE_FORWARD));
    }

    @Test
    public void holdsUpItsShieldWhenABowIsDrawn() {
        this.yard.stand(8, 64, 12);
        this.yard.inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.SHIELD));
        final int skeleton = this.yard.skeleton(8.5, 64, 2.5);
        final SwarmSkillProcess process = this.begin(SwarmTask.hit("h", skeleton, null, false));
        assertNotNull(process.onTick(false, true).goal);
        assertFalse("it would only be slower", this.yard.holdsUseKey());
        this.yard.draw(skeleton, 15);
        assertNull(process.onTick(false, true).goal);
        assertTrue(this.yard.holdsUseKey());
        this.yard.draw(skeleton, 0);
        process.onTick(false, true);
        assertTrue("the arrow is still on its way", this.yard.holdsUseKey());
        for (int i = 0; i < 10; i++) {
            process.onTick(false, true);
        }
        assertFalse(this.yard.holdsUseKey());
    }

    @Test
    public void saysHowItIsAndWhatIsAround() {
        this.bag(0, Items.IRON_PICKAXE, 1);
        this.yard.inventory.getNonEquipmentItems().get(0).setDamageValue(50);
        this.bag(7, Items.BREAD, 3);
        this.yard.inventory.setItem(Inventory.INVENTORY_SIZE + 2, new ItemStack(Items.IRON_CHESTPLATE));
        this.yard.stand(8, 64, 8);
        assertNull(this.ground.ask(1, JsonParser.parseString("{\"at\":\"me\"}").getAsJsonObject()));
        final JsonObject me = this.ground.answer().getAsJsonObject("what");
        assertEquals(20, me.get("hp").getAsInt());
        assertEquals(20, me.get("food").getAsInt());
        assertEquals(6000, me.get("day").getAsInt());
        assertEquals("the floor is the only one that isn't open", 9, me.get("open").getAsInt());
        assertEquals("{\"bread\":3,\"iron_pickaxe\":1}", me.get("bag").toString());
        assertEquals("[{\"what\":\"iron_pickaxe\",\"left\":200}]", me.get("tools").toString());
        assertEquals("iron_chestplate", me.getAsJsonObject("worn").getAsJsonObject("chest").get("what").getAsString());

        this.yard.cow(8.5, 64, 12.5);
        this.yard.drop(new ItemStack(Items.WHEAT, 3), 4.5, 64, 1.5);
        assertNull(this.ground.ask(2, JsonParser.parseString("{\"at\":\"near\",\"far\":32}").getAsJsonObject()));
        final JsonObject near = this.ground.answer().getAsJsonObject("what");
        final JsonArray alive = near.getAsJsonArray("alive");
        assertEquals("cow", alive.get(0).getAsJsonObject().get("what").getAsString());
        assertEquals("[8.5,64.0,12.5]", alive.get(0).getAsJsonObject().get("p").toString());
        assertEquals(3, near.getAsJsonArray("lies").get(0).getAsJsonObject().get("n").getAsInt());
        assertNull(this.ground.ask(3, JsonParser.parseString("{\"at\":\"near\",\"far\":2}").getAsJsonObject()));
        assertEquals(0, this.ground.answer().getAsJsonObject("what").getAsJsonArray("alive").size());
    }

    @Test
    public void findsBlocksByTheirStateToo() {
        final BlockOptionalMetaLookup empty = SwarmSenses.blocks(List.of("end_portal_frame[eye=false]"));
        assertTrue(empty.has(Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, false)));
        assertFalse(empty.has(Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true)));
        final BlockOptionalMetaLookup all = SwarmSenses.blocks(List.of("end_portal_frame", "minecraft:stone", "no_such_thing"));
        assertTrue(all.has(Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true)));
        assertTrue(all.has(Blocks.STONE.defaultBlockState()));
        assertFalse(all.has(Blocks.DIRT.defaultBlockState()));
        assertNull(SwarmSenses.blocks(List.of("no_such_thing", "not a name", "#no_such_tag")));
    }

    @Test
    public void nothingOfThisGoesOnByItself() {
        assertEquals(List.of(), Arrays.asList(this.yard.baritone.getSwarmBenchProcess(), this.yard.baritone.getSwarmUseProcess(), this.yard.baritone.getSwarmHitProcess())
                .stream().filter(SwarmSkillProcess::isActive).collect(Collectors.toList()));
        this.ground.tidy();
        assertEquals(0, this.yard.windowClicks);
        assertEquals("its player comes first", 0, this.yard.uses);
        this.begin(SwarmTask.eat("e", "bread")).onLostControl();
        assertTrue(this.ground.wasPushedAside());
        this.ground.forget();
        assertFalse(this.ground.wasPushedAside());
    }

    /**
     * @return Where it poured
     */
    private BlockPos poursWhileItIsHit(final int[] on) {
        for (int x = 0; x < 16; x++) {
            this.yard.put(x, 63, 8, Blocks.STONE);
        }
        this.bag(2, Items.WATER_BUCKET, 1);
        this.yard.stand(8, 64, 8);
        final BlockPos[] at = {null};
        this.yard.useOn = (hand, hit) -> {
            at[0] = hit.getBlockPos();
            return InteractionResult.PASS;
        };
        this.yard.use = hand -> InteractionResult.SUCCESS;
        final SwarmSkillProcess process = this.begin(SwarmTask.use("w", "water_bucket", on, "up"));
        this.yard.stand(5, 64, 8); // that's how far the blow threw it
        this.yard.hurt(10);
        for (int i = 0; i < 5 && at[0] == null; i++) {
            process.onTick(false, true);
        }
        return at[0];
    }

    @Test
    public void poursWaterWhereItStandsOnlyWhenThatWasTheOrder() {
        assertEquals(new BlockPos(5, 63, 8), this.poursWhileItIsHit(new int[]{8, 63, 8}));
    }

    @Test
    public void waterForAFieldGoesToTheField() {
        final BlockPos at = this.poursWhileItIsHit(new int[]{11, 63, 8});
        assertTrue("poured at " + at, at == null || at.getX() == 11);
    }

    @Test
    public void putsDownNothingButBlocksAnywhere() {
        this.bag(2, Items.FLINT_AND_STEEL, 1);
        this.yard.stand(8, 64, 10);
        assertTrue("sets fire to everything around it", this.run(SwarmTask.use("u", "flint_and_steel", null, null)).noWay);
        assertEquals(0, this.yard.uses);
    }
}
