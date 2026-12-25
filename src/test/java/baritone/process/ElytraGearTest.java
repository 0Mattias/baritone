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
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.Settings;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.process.elytra.ElytraBehavior;
import baritone.process.elytra.NetherPathfinderContext;
import baritone.utils.PathingControlManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What the player has on them for an elytra flight, and what becomes of it when that isn't enough to get there.
 */
public class ElytraGearTest {

    private static final class Disconnected extends RuntimeException {}

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private ItemStack chest;
        private boolean gliding;
        private boolean onGround;
        private boolean inWater;
        private int air;
        private Vec3 motion;

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return slot == EquipmentSlot.CHEST ? chest : super.getItemBySlot(slot);
        }

        @Override
        public boolean isFallFlying() {
            return gliding;
        }

        @Override
        public boolean onGround() {
            return onGround;
        }

        @Override
        public boolean isInWater() {
            return inWater;
        }

        @Override
        public boolean isUnderWater() {
            return inWater;
        }

        @Override
        public int getAirSupply() {
            return air;
        }

        @Override
        public Vec3 getDeltaMovement() {
            return motion;
        }
    }

    private Settings settings;
    private Consumer<Component> logger;
    private boolean allowInventory;
    private boolean autoJump;
    private boolean useCache;
    private boolean disconnectOnArrival;
    private ClientLevel world; // without one, whoever asks for it is there to disconnect
    private Baritone baritone;
    private TestPlayer player;
    private ElytraProcess process;
    private ElytraBehavior behavior;

    @Before
    public void setUp() {
        settings = TestSettings.get();
        logger = settings.logger.value;
        settings.logger.value = message -> {};
        allowInventory = settings.allowInventory.value;
        settings.allowInventory.value = false;
        autoJump = settings.elytraAutoJump.value;
        settings.elytraAutoJump.value = false;
        disconnectOnArrival = settings.disconnectOnArrival.value;
        useCache = settings.elytraUseCache.value;
        settings.elytraUseCache.value = false; // there is no directory for a world here
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());

        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.giveInventory(player);
        TestBaritone.set(Player.class, player, "inventoryMenu", TestBaritone.allocate(InventoryMenu.class));
        player.chest = new ItemStack(Items.ELYTRA);
        player.air = 300;
        player.motion = Vec3.ZERO;
        // with nothing in it, it only knows which dimension it is
        world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, world, "dimension", Level.OVERWORLD);
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerMotion":
                    return player.motion;
                case "world":
                    if (world == null) {
                        throw new Disconnected();
                    }
                    return world;
                case "entitiesStream":
                    return Stream.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", ctx);
        process = (ElytraProcess) ElytraProcess.create(baritone);
        behavior = TestBaritone.allocate(ElytraBehavior.class);
        TestBaritone.set(ElytraBehavior.class, behavior, "baritone", baritone);
        TestBaritone.set(ElytraBehavior.class, behavior, "ctx", ctx);
    }

    @After
    public void restore() {
        settings.logger.value = logger;
        settings.allowInventory.value = allowInventory;
        settings.elytraAutoJump.value = autoJump;
        settings.elytraUseCache.value = useCache;
        settings.disconnectOnArrival.value = disconnectOnArrival;
        process.onLostControl();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private static Object call(Class<?> declaring, Object object, String name) throws Exception {
        Method method = declaring.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(object);
    }

    // a flight that isn't in the air, and has no path yet
    private void startFlight() throws Exception {
        NetherPathfinderContext terrain = (NetherPathfinderContext) call(ElytraProcess.class, process, "getNpfContext");
        behavior = new ElytraBehavior(baritone, process, terrain, new BlockPos(1000, 64, 0), false);
        TestBaritone.set(ElytraBehavior.class, behavior, "timeLastCacheCull", System.currentTimeMillis());
        TestBaritone.set(ElytraProcess.class, process, "behavior", behavior);
        TestBaritone.set(ElytraProcess.class, process, "allowTight", settings.elytraAllowTightSpaces.value);
        TestBaritone.set(ElytraProcess.class, process, "allowAboveBuildLimit", settings.elytraAllowAboveBuildLimit.value);
        process.state = ElytraProcess.State.START_FLYING;
    }

    private boolean swimsUp() {
        process.onTick(false, true);
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.JUMP);
    }

    private boolean landsForSafety() throws Exception {
        return (Boolean) call(ElytraProcess.class, process, "shouldLandForSafety");
    }

    private InteractionHand fireworkIn() throws Exception {
        return (InteractionHand) call(ElytraBehavior.class, behavior, "selectFirework");
    }

    private static ItemStack fireworks(int count) {
        return new ItemStack(Items.FIREWORK_ROCKET, count);
    }

    @Test
    public void fireworksThatCannotBeTakenOutDoNotCount() throws Exception {
        player.getInventory().getNonEquipmentItems().set(0, fireworks(6));
        player.getInventory().getNonEquipmentItems().set(20, fireworks(64));
        assertFalse(landsForSafety());
        player.getInventory().getNonEquipmentItems().set(0, fireworks(5));
        assertTrue("flies on until there are none on the hotbar", landsForSafety());
        settings.allowInventory.value = true;
        assertFalse("the ones in the inventory get to the hotbar", landsForSafety());
    }

    @Test
    public void fireworksInTheOffHandAreUsed() throws Exception {
        player.getInventory().getNonEquipmentItems().set(1, new ItemStack(Items.DIAMOND_PICKAXE));
        player.getInventory().setItem(Inventory.SLOT_OFFHAND, fireworks(64));
        assertFalse(landsForSafety());
        assertEquals(InteractionHand.OFF_HAND, fireworkIn());
        player.getInventory().getNonEquipmentItems().set(3, fireworks(4));
        assertEquals("the hotbar goes first", InteractionHand.MAIN_HAND, fireworkIn());
        assertEquals(3, player.getInventory().getSelectedSlot());
    }

    @Test
    public void whatIsInTheWayOfTheFireworksIsNotUsed() throws Exception {
        settings.allowInventory.value = true;
        player.getInventory().getNonEquipmentItems().set(7, new ItemStack(Items.ENDER_PEARL, 16));
        player.getInventory().getNonEquipmentItems().set(20, fireworks(64));
        // the inventory was only just touched, so the swap has to wait
        assertNull(fireworkIn());
        // used until then, if there are any
        player.getInventory().setItem(Inventory.SLOT_OFFHAND, fireworks(1));
        player.getInventory().getNonEquipmentItems().set(0, new ItemStack(Items.BREAD));
        for (int i = 1; i < 7; i++) {
            player.getInventory().getNonEquipmentItems().set(i, new ItemStack(Items.BREAD));
        }
        player.getInventory().getNonEquipmentItems().set(8, new ItemStack(Items.BREAD));
        assertEquals(InteractionHand.OFF_HAND, fireworkIn());
    }

    @Test
    public void inTheWaterItComesUpForAir() throws Exception {
        for (boolean autoJump : new boolean[]{false, true}) {
            settings.elytraAutoJump.value = autoJump;
            startFlight();
            player.inWater = true;
            player.air = 300;
            assertFalse(swimsUp());
            player.air = 100;
            assertTrue("sinks and drowns", swimsUp());
            player.inWater = false;
            assertFalse(swimsUp());
        }
    }

    @Test
    public void doesNotDrownWhereThereIsNothingToJumpOff() throws Exception {
        settings.elytraAutoJump.value = true;
        player.getInventory().getNonEquipmentItems().set(0, fireworks(64));
        startFlight();
        player.inWater = true;
        player.onGround = true;
        player.air = 300;
        process.state = ElytraProcess.State.LOCATE_JUMP;
        process.onTick(true, true); // no path
        player.air = 100;
        assertTrue("drowns at the bottom", swimsUp());
        assertTrue("and goes on doing so", swimsUp());
        assertEquals(ElytraProcess.State.START_FLYING, process.state);
        player.inWater = false;
        assertFalse(swimsUp());
        assertFalse("flies off once the player has walked out", process.isActive());
    }

    @Test
    public void aWornElytraIsSwappedWhileItStillFlies() throws Exception {
        startFlight();
        player.getInventory().getNonEquipmentItems().set(20, new ItemStack(Items.ELYTRA));
        int before = settings.elytraMinimumDurability.value;
        try {
            settings.elytraMinimumDurability.value = 0;
            player.chest.setDamageValue(player.chest.getMaxDamage() - 3);
            call(ElytraBehavior.class, behavior, "trySwapElytra");
            assertFalse("too early", behavior.isMovingItems());
            player.chest.setDamageValue(player.chest.getMaxDamage() - 2);
            call(ElytraBehavior.class, behavior, "trySwapElytra");
            assertTrue("falls with a new one in the inventory", behavior.isMovingItems());
        } finally {
            settings.elytraMinimumDurability.value = before;
        }
    }

    @Test
    public void anElytraThatOpensOnTheWayToTheJump() throws Exception {
        settings.elytraAutoJump.value = true;
        player.getInventory().getNonEquipmentItems().set(0, fireworks(64));
        for (ElytraProcess.State state : new ElytraProcess.State[]{ElytraProcess.State.PAUSE, ElytraProcess.State.GET_TO_JUMP}) {
            startFlight();
            process.state = state;
            player.gliding = true;
            process.onTick(false, true);
            // and shuts again, still in the air
            player.gliding = false;
            PathingCommand command = process.onTick(false, true);
            assertEquals("waits for a walk that nobody goes on with", PathingCommandType.CANCEL_AND_SET_GOAL, command.commandType);
            assertEquals(ElytraProcess.State.START_FLYING, process.state); // looks for another place to jump off once it's down
        }
    }

    private boolean disconnectsOnceDown(boolean landingShort) throws Exception {
        return disconnectsOnceDown(landingShort, false);
    }

    private boolean disconnectsOnceDown(boolean landingShort, boolean told) throws Exception {
        startFlight();
        if (told) {
            process.landHere();
        }
        process.state = ElytraProcess.State.LANDING;
        TestBaritone.set(ElytraProcess.class, process, "landingShort", landingShort);
        ClientLevel before = world;
        world = null;
        try {
            player.onGround = false;
            process.onTick(false, true);
            assertEquals("the last bit down is still to come", settings.disconnectOnArrival.value, process.isActive());
            if (!process.isActive()) {
                return false;
            }
            player.onGround = true;
            process.onTick(false, true);
            return false;
        } catch (Disconnected e) {
            return true;
        } finally {
            world = before;
            assertFalse("still active for when the player is back", process.isActive());
        }
    }

    @Test
    public void anEmergencyLandingDisconnectsOnTheGround() throws Exception {
        assertFalse(disconnectsOnceDown(true));
        settings.disconnectOnArrival.value = true;
        assertTrue(disconnectsOnceDown(true));
        assertFalse("a bot that its swarm told to land has more to do", disconnectsOnceDown(true, true));
    }

    /**
     * Whoever logged off in the air above the landing spot was still up there when they came back, and nobody was flying
     */
    @Test
    public void arrivingDisconnectsOnTheGroundToo() throws Exception {
        assertFalse(disconnectsOnceDown(false));
        settings.disconnectOnArrival.value = true;
        assertTrue(disconnectsOnceDown(false));
    }

    /**
     * Above the spot it has arrived. If it then misses that, it's still there
     */
    @Test
    public void besideTheLandingSpotIsArrivedAsWell() throws Exception {
        settings.disconnectOnArrival.value = true;
        for (boolean reachedGoal : new boolean[]{false, true}) {
            startFlight();
            process.state = ElytraProcess.State.FLYING;
            TestBaritone.set(ElytraProcess.class, process, "reachedGoal", reachedGoal);
            player.onGround = true;
            ClientLevel before = world;
            world = null;
            try {
                process.onTick(false, true);
                assertFalse("still online", reachedGoal);
            } catch (Disconnected e) {
                assertTrue("logs off wherever it touches the ground", reachedGoal);
            } finally {
                world = before;
            }
            process.onLostControl();
        }
    }

    /**
     * Any other thing that the player can ask for
     */
    private static final class OtherProcess implements IBaritoneProcess {

        private boolean active;

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }

        @Override
        public boolean isTemporary() {
            return false;
        }

        @Override
        public void onLostControl() {
            active = false;
        }

        @Override
        public String displayName0() {
            return "Test";
        }
    }

    private void tick(PathingControlManager manager) {
        manager.preTick();
        process.onPostTick(new TickEvent(EventState.POST, TickEvent.Type.IN, 0));
    }

    @Test
    public void onTheGroundOtherCommandsGoFirst() throws Exception {
        PathingControlManager manager = new PathingControlManager(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        TestBaritone.set(Baritone.class, baritone, "elytraProcess", process);
        OtherProcess other = new OtherProcess();
        manager.registerProcess(process);
        manager.registerProcess(other);

        // #elytra while the other one is running
        other.active = true;
        startFlight();
        player.onGround = true;
        tick(manager);
        assertFalse("elytra goes over what was running before", other.active);
        for (int i = 0; i < 5; i++) {
            tick(manager);
            assertTrue("still there for when the player jumps", process.isActive());
        }

        // in the air it isn't given up for anything
        player.onGround = false;
        other.active = true;
        tick(manager);
        assertFalse(other.active);
        assertTrue(process.isActive());

        // back on the ground, a crash or a respawn
        player.onGround = true;
        for (int i = 0; i < 5; i++) {
            tick(manager);
        }
        other.active = true;
        tick(manager);
        assertTrue("does nothing, without a word", other.active);
        assertSame(other, manager.mostRecentInControl().orElse(null));
        assertFalse("would fly off at the first drop", process.isActive());
    }

    @Test
    public void onTheGroundWalkingGoesFirst() throws Exception {
        TestBaritone.set(Baritone.class, baritone, "elytraProcess", process);
        startFlight();
        player.gliding = true;
        new CustomGoalProcess(baritone).path();
        assertTrue("#goto in flight is for the flight", process.isActive());
        player.gliding = false;
        player.onGround = true;
        new CustomGoalProcess(baritone).path();
        assertFalse(process.isActive());
    }

    @Test
    public void inShallowWaterThePlayerKeepsTheControls() throws Exception {
        startFlight();
        // waiting for the player to walk to somewhere high and jump off, with the feet in a stream
        player.inWater = true;
        player.onGround = true;
        for (int i = 0; i < 50; i++) {
            assertFalse("a key held down takes the keyboard from the player", swimsUp());
        }
    }

    @Test
    public void inTheWaterWalkingGoesFirst() throws Exception {
        TestBaritone.set(Baritone.class, baritone, "elytraProcess", process);
        startFlight();
        player.inWater = true;
        player.gliding = true; // that doesn't end in water
        new CustomGoalProcess(baritone).path();
        assertFalse("afloat until #stop, whatever is asked for", process.isActive());
    }

    @Test
    public void aGoalThatCannotBeFlownToLeavesTheFlightAlone() throws Exception {
        PathingControlManager manager = new PathingControlManager(baritone);
        CustomGoalProcess walking = new CustomGoalProcess(baritone);
        TestBaritone.set(Baritone.class, baritone, "pathingControlManager", manager);
        TestBaritone.set(Baritone.class, baritone, "elytraProcess", process);
        manager.registerProcess(process);
        manager.registerProcess(walking);
        startFlight();
        player.onGround = true;
        for (int i = 0; i < 5; i++) {
            tick(manager);
        }
        walking.setGoal(new baritone.api.pathing.goals.GoalYLevel(64));
        for (int i = 0; i < 5; i++) {
            tick(manager);
        }
        assertTrue("gone without a word, and the player jumps off the cliff", process.isActive());
    }

    @Test
    public void takesOffWithLittleWhenItMayNotLandForThat() throws Exception {
        try {
            player.chest.setDamageValue(player.chest.getMaxDamage() - 20);
            player.getInventory().getNonEquipmentItems().set(0, fireworks(64));
            assertTrue((Boolean) call(ElytraProcess.class, process, "hasTooLittleToTakeOff"));
            settings.elytraAllowEmergencyLand.value = false;
            assertFalse((Boolean) call(ElytraProcess.class, process, "hasTooLittleToTakeOff"));
            player.getInventory().getNonEquipmentItems().set(0, ItemStack.EMPTY);
            assertTrue("without a single firework", (Boolean) call(ElytraProcess.class, process, "hasTooLittleToTakeOff"));
        } finally {
            settings.elytraAllowEmergencyLand.reset();
        }
    }

    /**
     * From a data pack. The pathfinder only knows 384 blocks
     */
    @Test
    public void aWorldThatIsHigherThanTheUsualOneIsNoError() throws Exception {
        assertTrue(settings.elytraAllowAboveBuildLimit.value);
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", Holder.direct(new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, -64, 1024, 1024, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0, Optional.empty(),
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0))));
        startFlight();
        assertTrue(process.isActive());
    }
}
