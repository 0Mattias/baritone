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
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.process.PathingCommand;
import baritone.api.utils.IPlayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FollowProcessTest {

    private Settings settings;
    private TestPlayer me;
    private TestPlayer bob;
    private FollowProcess process;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        private static TestPlayer at(int id, double x) {
            TestPlayer player = TestBaritone.allocate(TestPlayer.class);
            player.setId(id);
            TestBaritone.set(Entity.class, player, "position", new Vec3(x, 64, 0));
            return player;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public Component getName() {
            return Component.literal("Bob");
        }
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        me = TestPlayer.at(1, 0);
        bob = TestPlayer.at(2, 1234);
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return me;
                case "entitiesStream":
                    return Stream.of(me, bob);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        process = new FollowProcess(TestBaritone.with(ctx));
    }

    @After
    public void restore() {
        settings.censorCoordinates.reset();
        settings.followTargetMaxDistance.reset();
        settings.logger.reset();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    @Test
    public void whereTheyAreIsCensored() {
        process.follow(entity -> true);
        settings.censorCoordinates.value = true;
        assertEquals("Following [Bob]", process.displayName());
    }

    @Test
    public void aBigDistanceIsNotNone() {
        process.follow(entity -> true);
        settings.followTargetMaxDistance.value = 1000;
        assertFalse(process.isActive());
        settings.followTargetMaxDistance.value = 50_000; // times itself is more than an int holds
        assertTrue(process.isActive());
    }

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private ItemStack stack;

        private Drop() {
            super(null, null);
        }

        private static Drop at(int id, double x, double y) {
            Drop drop = TestBaritone.allocate(Drop.class);
            drop.setId(id);
            drop.stack = new ItemStack(Items.DIAMOND);
            drop.moveTo(x, y);
            return drop;
        }

        private void moveTo(double x, double y) {
            TestBaritone.set(Entity.class, this, "position", new Vec3(x, y, 8.5));
        }

        @Override
        public ItemStack getItem() {
            return stack;
        }

        @Override
        public boolean isAlive() {
            return true;
        }
    }

    // nobody can pick it up, like the ones that a shop has on display
    private FollowProcess pickingUpFromUnderUs(List<Component> said, boolean full) {
        settings.logger.value = said::add;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        TestWorld world = new TestWorld();
        world.set(8, 63, 8, Blocks.STONE.defaultBlockState());
        world.standAt(8.5, 64, 8.5);
        if (full) {
            Collections.fill(world.player().getInventory().getNonEquipmentItems(), new ItemStack(Items.DIRT, 64));
        }
        world.add(Drop.at(7, 8.5, 64));
        FollowProcess picking = new FollowProcess(TestBaritone.with(world));
        picking.pickup(stack -> true);
        return picking;
    }

    @Test
    public void whatCannotBePickedUpIsLeftThere() {
        List<Component> said = new ArrayList<>();
        FollowProcess picking = pickingUpFromUnderUs(said, false);
        int ticks = 0;
        while (picking.isActive() && ticks < 1000) {
            picking.onTick(false, true);
            ticks++;
        }
        assertTrue("stands there for ever", ticks < 1000);
        assertEquals(said.toString(), 1, said.size());
    }

    @Test
    public void whatThereIsNoWayToIsLeftThere() {
        List<Component> said = new ArrayList<>();
        FollowProcess picking = pickingUpFromUnderUs(said, false);
        picking.onTick(false, true);
        assertTrue(picking.isActive());
        picking.onTick(true, true);
        assertFalse("looks for a way for ever", picking.isActive());
        assertEquals(said.toString(), 1, said.size());
    }

    @Test
    public void saysThatThereIsNoRoom() {
        List<Component> said = new ArrayList<>();
        FollowProcess picking = pickingUpFromUnderUs(said, true);
        for (int i = 0; i < 1000; i++) {
            picking.onTick(false, true);
        }
        assertTrue("somebody can still make room", picking.isActive());
        assertEquals(said.toString(), 1, said.size());
    }

    // told to pick up everything, on a floor of stone
    private FollowProcess pickingUp(TestWorld world, List<Component> said) {
        settings.logger.value = said::add;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        for (int x = 0; x < 16; x++) {
            world.set(x, 63, 8, Blocks.STONE.defaultBlockState());
        }
        world.standAt(8.5, 64, 8.5);
        FollowProcess picking = new FollowProcess(TestBaritone.with(world));
        picking.pickup(stack -> true);
        return picking;
    }

    private static Goal tick(FollowProcess picking, boolean calcFailed) {
        assertTrue(picking.isActive());
        PathingCommand command = picking.onTick(calcFailed, true);
        return command == null ? null : command.goal;
    }

    @Test
    public void whatDropsAfterOneOutOfReachIsPickedUp() {
        TestWorld world = new TestWorld();
        FollowProcess picking = pickingUp(world, new ArrayList<>());
        world.add(Drop.at(7, 14.5, 80));
        tick(picking, false);
        assertNull(tick(picking, true));
        assertFalse(picking.isActive());
        world.add(Drop.at(8, 10.5, 64));
        assertTrue(tick(picking, false).isInGoal(10, 64, 8));
    }

    /**
     * Thrown to us, it comes out of a hand 1.3 above the ground. That's where the first search has to get to
     */
    @Test
    public void whatWasStillInTheAirIsLookedForAgain() {
        List<Component> said = new ArrayList<>();
        TestWorld world = new TestWorld();
        FollowProcess picking = pickingUp(world, said);
        Drop thrown = Drop.at(7, 11.5, 65.32);
        world.add(thrown);
        tick(picking, false);
        thrown.moveTo(12.5, 64);
        tick(picking, false);
        assertTrue(tick(picking, true).isInGoal(12, 64, 8));
        assertEquals(said.toString(), 0, said.size());
        assertNull("it lies there now, and there's still no way", tick(picking, true));
    }

    @Test
    public void whatFellDuringTheSearchIsNotToBlame() {
        TestWorld world = new TestWorld();
        FollowProcess picking = pickingUp(world, new ArrayList<>());
        world.add(Drop.at(7, 14.5, 80));
        tick(picking, false);
        world.add(Drop.at(8, 10.5, 64));
        tick(picking, false);
        Goal goal = tick(picking, true);
        assertTrue(goal.isInGoal(10, 64, 8));
        assertFalse("that is the one that there's no way to", goal.isInGoal(14, 80, 8));
    }
}
