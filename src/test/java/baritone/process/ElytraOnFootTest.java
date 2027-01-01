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
import baritone.api.pathing.goals.Goal;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.input.Input;
import baritone.process.elytra.ElytraBehavior;
import baritone.process.elytra.NetherPathfinderContext;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import net.minecraft.world.entity.player.Player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What #elytra does while the player stands on the ground, one tick after the other.
 */
public class ElytraOnFootTest {

    private TestYard yard;
    private ElytraProcess process;
    private NetherPathfinderContext terrain;
    private ElytraBehavior flight;

    @Before
    public void setUp() {
        yard = new TestYard();
        yard.set(yard.settings.notificationOnPathComplete, false);
        yard.set(yard.settings.elytraUseCache, false);
        yard.set(yard.settings.elytraAutoJump, true);
        yard.inventory.setItem(Inventory.INVENTORY_SIZE + 2, new ItemStack(Items.ELYTRA));
        yard.inventory.setItem(0, new ItemStack(Items.FIREWORK_ROCKET, 64));
        TestBaritone.set(Entity.class, yard.me(), "deltaMovement", Vec3.ZERO);
        TestBaritone.set(Entity.class, yard.me(), "chunkPosition", new ChunkPos(0, 0));
        TestBaritone.set(LivingEntity.class, yard.me(), "attributes", new AttributeMap(DefaultAttributes.getSupplier(EntityTypes.PLAYER)));
        process = (ElytraProcess) ElytraProcess.create(yard.baritone);
        terrain = new NetherPathfinderContext(yard.settings.elytraNetherSeed.value, null, yard.world());
        TestBaritone.set(ElytraProcess.class, process, "npfContext", terrain);
        TestBaritone.set(ElytraProcess.class, process, "allowTight", yard.settings.elytraAllowTightSpaces.value);
        TestBaritone.set(ElytraProcess.class, process, "allowAboveBuildLimit", yard.settings.elytraAllowAboveBuildLimit.value);
        TestBaritone.set(ElytraProcess.class, process, "allowAboveRoof", yard.settings.elytraAllowAboveRoof.value);
        process.state = ElytraProcess.State.START_FLYING;
        flight = new ElytraBehavior(yard.baritone, process, terrain, new BlockPos(1000, 80, 8), false);
        TestBaritone.set(ElytraProcess.class, process, "behavior", flight);
        yard.stand(8, 64, 8);
    }

    @After
    public void tearDown() {
        TestBaritone.set(Gui.class, Minecraft.getInstance().gui, "screen", null);
        process.onLostControl();
        yard.close();
    }

    private PathingCommand tick() {
        return process.onTick(false, true);
    }

    private void move(boolean onGround, Vec3 motion) {
        TestBaritone.set(Entity.class, yard.me(), "onGround", onGround);
        TestBaritone.set(Entity.class, yard.me(), "deltaMovement", motion);
    }

    private boolean says(String what) {
        return yard.chat.stream().anyMatch(line -> line.contains(what));
    }

    // on the way, with a path that goes on, and in a world where all of it is loaded
    private void touchDown() {
        yard.surround();
        yard.set(yard.settings.elytraAutoJump, false);
        TestBaritone.set(ElytraProcess.class, process, "hasFlown", true);
        flight.pathManager.setLastPath(Arrays.asList(new BetterBlockPos(8, 70, 8), new BetterBlockPos(12, 70, 8)));
    }

    private boolean hops(int ticks) {
        for (int i = 0; i < ticks; i++) {
            tick();
            if (process.isTakingOff()) {
                return true;
            }
        }
        return false;
    }

    private void fillWithSnow() {
        yard.me().isInPowderSnow = true;
        for (int x = 7; x <= 9; x++) {
            for (int z = 7; z <= 9; z++) {
                for (int y = 64; y <= 66; y++) {
                    yard.put(x, y, z, Blocks.POWDER_SNOW);
                }
            }
        }
    }

    @Test
    public void getsOutOfPowderSnowFirst() {
        fillWithSnow();
        PathingCommand command = tick();
        assertEquals(PathingCommandType.SET_GOAL_AND_PATH, command.commandType);
        Goal out = command.goal;
        assertFalse(out.isInGoal(8, 64, 8));
        assertFalse("still in it, one further", out.isInGoal(9, 64, 8));
        assertFalse("under it", out.isInGoal(8, 63, 9));
        assertFalse("no floor, only the snow", out.isInGoal(8, 67, 8));
        assertTrue(out.isInGoal(10, 64, 8));
        yard.put(8, 64, 8, Blocks.AIR);
        yard.put(8, 65, 8, Blocks.AIR);
        assertSame("a new one every tick would never get a path", out, tick().goal);
        assertEquals("said once: " + yard.chat, 1, yard.chat.stream().filter(line -> line.contains("powder snow")).count());

        yard.stand(10, 64, 8);
        yard.me().isInPowderSnow = false;
        command = tick();
        assertEquals(ElytraProcess.State.LOCATE_JUMP, process.state);
        assertEquals(PathingCommandType.SET_GOAL_AND_PAUSE, command.commandType);
    }

    /**
     * A second #elytra while the first one's path takes the last step over the edge
     */
    @Test
    public void opensTheElytraWhenItFallsWhileLookingForAJump() {
        tick();
        for (ElytraProcess.State state : new ElytraProcess.State[]{ElytraProcess.State.LOCATE_JUMP, ElytraProcess.State.PAUSE}) {
            process.state = state;
            yard.baritone.getInputOverrideHandler().clearAllKeys(); // as whenever he stands still
            move(true, new Vec3(0, -0.0784, 0));
            tick();
            assertEquals("still on the ground", state, process.state);
            move(false, new Vec3(0.1, -0.2, 0));
            tick();
            assertEquals("only a step down", state, process.state);
            move(false, new Vec3(0.1, -0.5, 0));
            tick();
            assertEquals(ElytraProcess.State.START_FLYING, process.state);
            assertTrue(yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
        }
    }

    /**
     * A mob or a player can push him, and then the path that he was on ends in mid-air
     */
    @Test
    public void opensTheElytraWhenItFallsOffTheWayToTheJump() {
        process.state = ElytraProcess.State.GET_TO_JUMP;
        move(false, new Vec3(0.1, -0.5, 0));
        tick();
        assertEquals("a jump over a gap ends like that", ElytraProcess.State.GET_TO_JUMP, process.state);
        move(false, new Vec3(0.1, -0.7, 0));
        tick();
        assertEquals(ElytraProcess.State.START_FLYING, process.state);
        assertTrue(yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
    }

    @Test
    public void looksForAnotherJumpWhenThePathToItIsGone() {
        move(true, new Vec3(0, -0.0784, 0));
        assertFalse(tick().goal.isInGoal(8, 64, 8));
        process.state = ElytraProcess.State.GET_TO_JUMP;
        yard.stand(8, 31, 8);
        tick();
        PathingCommand command = tick();
        assertEquals(ElytraProcess.State.LOCATE_JUMP, process.state);
        assertFalse("it's down there already", command.goal.isInGoal(8, 31, 8));
    }

    /**
     * Whoever fell from high up after the server had refused once held the key down all the way to the ground
     */
    @Test
    public void pressesTheKeyAgainWhenTheElytraDoesNotOpen() {
        yard.stand(8, 100, 8);
        for (boolean autoJump : new boolean[]{true, false}) {
            yard.set(yard.settings.elytraAutoJump, autoJump);
            move(false, new Vec3(0, -0.2, 0));
            tick();
            move(false, new Vec3(0, -0.5, 0));
            for (int i = 0; i < 6; i++) {
                tick();
                assertEquals("tick " + i, i % 2 == 0, yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP));
            }
        }
    }

    @Test
    public void looksForAWayDownFromAnyHeight() {
        for (int y : new int[]{100, 40, 32, 31, 30, 0, -50}) {
            Goal goal = new ElytraProcess.GoalWayDown(y);
            assertFalse("there already, so it would never look for a way: " + y, goal.isInGoal(8, y, 8));
            assertTrue(goal.isInGoal(8, y > 31 ? 31 : y - 8, 8)); // the surface of the lava in the nether
            assertTrue("further down is just as good", goal.isInGoal(8, -60, 8));
            assertEquals(0, goal.heuristic(8, -60, 8), 0);
            assertTrue(goal.heuristic(8, y, 8) > 0);
        }
    }

    /**
     * With its top level with the ground. From a tunnel in the side of the pit there's no taking off either
     */
    @Test
    public void getsOutOfAPitOntoItsEdge() {
        yard.me().isInPowderSnow = true;
        for (int x = 4; x <= 12; x++) {
            for (int z = 4; z <= 12; z++) {
                for (int y = 64; y <= 66; y++) {
                    yard.put(x, y, z, x > 6 && x < 10 && z > 6 && z < 10 ? Blocks.POWDER_SNOW : Blocks.STONE);
                }
                yard.put(x, 67, z, Blocks.SNOW);
            }
        }
        for (int x = 7; x <= 9; x++) {
            for (int z = 7; z <= 9; z++) {
                yard.put(x, 67, z, Blocks.AIR);
            }
        }
        Goal out = tick().goal;
        assertFalse("into the wall", out.isInGoal(6, 64, 8));
        assertTrue("on the edge, with a layer of snow on it", out.isInGoal(6, 67, 8));
    }

    @Test
    public void getsOutOfTheSnowBeforeItStops() {
        touchDown();
        TestBaritone.set(ElytraProcess.class, process, "landingSearchAnnounced", true); // it has given up
        fillWithSnow();
        assertNotNull(tick().goal);
        yard.put(8, 64, 8, Blocks.AIR);
        yard.put(8, 65, 8, Blocks.AIR);
        yard.me().isInPowderSnow = false;
        for (int i = 0; i < 100; i++) {
            assertNotNull("stopped in the middle of the pit: " + yard.chat, tick().goal);
        }
        yard.stand(10, 64, 8);
        for (int i = 0; i < 100 && process.isActive(); i++) {
            tick();
        }
        assertTrue(yard.chat.toString(), says("Stuck: found no way on"));
    }

    @Test
    public void saysThatThereIsNoWayOutOfPowderSnow() {
        fillWithSnow();
        tick();
        process.onTick(true, true);
        assertFalse(process.isActive());
        assertTrue(yard.chat.toString(), yard.chat.get(yard.chat.size() - 1).contains("no way out of the powder snow"));
    }

    @Test
    public void whoStandsInPowderSnowWithoutHavingFlownJumpsByHand() {
        yard.set(yard.settings.elytraAutoJump, false);
        fillWithSnow();
        tick();
        assertEquals(ElytraProcess.State.START_FLYING, process.state);
        TestBaritone.set(ElytraProcess.class, process, "hasFlown", true);
        assertNotNull(tick().goal);
    }

    @Test
    public void takesOffAgainWhereItTouchedDown() {
        touchDown();
        assertTrue(yard.chat.toString(), hops(60));
        assertTrue(says("Touched down on the way"));
    }

    @Test
    public void healsBeforeItTakesOffAgain() {
        touchDown();
        yard.health(3);
        assertFalse(hops(200));
        assertEquals(yard.chat.toString(), 1, yard.chat.stream().filter(line -> line.contains("3 health left")).count());
        yard.health(8);
        assertTrue(hops(60));
    }

    @Test
    public void takesOffHurtWhereSomethingGoesOnHurtingIt() {
        touchDown();
        yard.health(6);
        assertFalse(hops(100));
        yard.health(4);
        assertTrue(hops(60));
    }

    @Test
    public void doesNotHopWhileSomebodyTypes() {
        touchDown();
        TestBaritone.set(Gui.class, Minecraft.getInstance().gui, "screen", TestBaritone.allocate(ChatScreen.class));
        assertFalse(hops(200));
        TestBaritone.set(Gui.class, Minecraft.getInstance().gui, "screen", TestBaritone.allocate(InventoryScreen.class));
        assertFalse(hops(200));
        TestBaritone.set(Gui.class, Minecraft.getInstance().gui, "screen", TestBaritone.allocate(PauseScreen.class));
        assertTrue("it comes up by itself when the window loses focus", hops(60));
    }

    @Test
    public void walksOutFromUnderALowCeiling() {
        touchDown();
        for (int x = 5; x <= 11; x++) {
            for (int z = 5; z <= 11; z++) {
                yard.put(x, 66, z, Blocks.STONE);
            }
        }
        assertTrue(hopsOrWalks(60));
        assertTrue(yard.chat.toString(), says("too low to take off"));
        Goal open = tick().goal;
        assertFalse(open.isInGoal(8, 64, 8));
        assertFalse("still beside it", open.isInGoal(8, 64, 12));
        assertTrue(open.isInGoal(8, 64, 13));
        assertTrue("or up onto it", open.isInGoal(8, 67, 8));
        yard.stand(8, 64, 13);
        assertTrue(hops(60));
    }

    @Test
    public void triesFromUnderTheCeilingWhenThereIsNoWay() {
        touchDown();
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 15; z++) {
                yard.put(x, 66, z, Blocks.STONE);
            }
        }
        yard.put(3, 66, 3, Blocks.AIR);
        assertTrue(hopsOrWalks(60));
        process.onTick(true, true);
        assertTrue(process.isActive());
        assertTrue(hops(60));
    }

    private boolean hopsOrWalks(int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (tick().goal != null || process.isTakingOff()) {
                return !process.isTakingOff();
            }
        }
        return false;
    }

    private void giveUp() {
        TestBaritone.set(ElytraProcess.class, process, "comingDown", true);
        TestBaritone.set(ElytraProcess.class, process, "onTheWayDownAt", yard.me().position());
        flight.pathManager.setLastPath(Arrays.asList(new BetterBlockPos(8, 70, 8), new BetterBlockPos(8, 65, 8)));
    }

    @Test
    public void takesOffAgainAfterGivingUpOnlySoOften() {
        yard.surround();
        for (int i = 1; i < 3; i++) {
            giveUp();
            tick();
            assertEquals(ElytraProcess.State.LOCATE_JUMP, process.state);
            assertTrue(process.isActive());
        }
        giveUp();
        tick();
        assertFalse(process.isActive());
        assertTrue(yard.chat.toString(), says("Stuck: found no way on"));
    }

    @Test
    public void aHomeOnTheWayDownIsNoticedAtOnce() {
        touchDown();
        giveUp();
        move(false, new Vec3(0.2, -0.3, 0));
        yard.stand(4, 80, 8);
        TestBaritone.set(ElytraProcess.class, process, "onTheWayDownAt", new Vec3(8, 81, 8));
        tick();
        assertEquals("only gliding", true, TestBaritone.get(ElytraProcess.class, process, "comingDown"));
        yard.stand(4, 64, 8);
        TestBaritone.set(ElytraProcess.class, process, "onTheWayDownAt", new Vec3(500, 80, 8));
        tick();
        assertEquals(false, TestBaritone.get(ElytraProcess.class, process, "comingDown"));
    }

    /**
     * fallDistance stays 0 on 1.21.4, so it isn't what it goes by
     */
    @Test
    public void opensTheElytraWhenItIsKnockedOffTheWayOut() {
        touchDown();
        for (int x = 5; x <= 11; x++) {
            for (int z = 5; z <= 11; z++) {
                yard.put(x, 66, z, Blocks.STONE);
            }
        }
        for (int i = 0; i < 60 && !says("too low to take off"); i++) {
            tick();
        }
        assertTrue(says("too low to take off"));
        yard.stand(8, 200, 8);
        move(false, new Vec3(0.3, -1.5, 0));
        boolean pressed = false;
        for (int i = 0; i < 40; i++) {
            tick();
            pressed |= yard.baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP);
        }
        assertTrue(pressed);
    }

    @Test
    public void looksForAWayFromWhereItIsNow() {
        yard.surround();
        tick();
        assertFalse(tick().goal.isInGoal(8, 64, 8));
        yard.stand(8, 20, 8);
        Goal goal = null;
        for (int i = 0; i < 40; i++) {
            goal = tick().goal;
        }
        assertFalse(goal.isInGoal(8, 20, 8));
    }

    /**
     * It would slide over an edge, with nothing left that opens the elytra
     */
    @Test
    public void doesNotStopWhileItSlides() {
        yard.surround();
        TestBaritone.set(ElytraBehavior.class, flight, "destination", new BetterBlockPos(50, 64, 8));
        giveUp();
        move(true, new Vec3(0.8, -0.08, 0));
        tick();
        assertTrue(process.isActive());
        move(true, Vec3.ZERO);
        tick();
        assertFalse(process.isActive());
        assertTrue(says("Down near the goal"));
    }

    @Test
    public void doesNotStopUnderWater() {
        yard.surround();
        TestBaritone.set(Entity.class, yard.me(), "wasEyeInWater", true);
        TestBaritone.set(Player.class, yard.me(), "wasUnderwater", true);
        TestBaritone.set(Entity.class, yard.me(), "wasTouchingWater", true);
        for (int i = 0; i < 4; i++) {
            giveUp();
            move(true, Vec3.ZERO);
            tick();
            assertTrue(process.isActive());
        }
    }

    /**
     * No food, or a server where nothing heals by itself
     */
    @Test
    public void doesNotWaitForeverToHeal() {
        touchDown();
        yard.health(7);
        assertTrue(hops(1000));
    }

    @Test
    public void healsAndTakesOffAfterTheSameCommandOnceMore() throws ReflectiveOperationException {
        touchDown();
        yard.health(7);
        assertFalse(hops(100));
        Method again = ElytraProcess.class.getDeclaredMethod("newBehavior", BlockPos.class, boolean.class);
        again.setAccessible(true);
        again.invoke(process, new BlockPos(1000, 80, 8), false);
        TestBaritone.set(ElytraProcess.class, process, "behavior", flight);
        yard.health(20);
        assertTrue(hops(2000));
    }
}
