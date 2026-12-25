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

package baritone.behavior;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.PathingCommandType;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.PathingCommandContext;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Hovering in creative, as one does while building. From more than a few blocks up there's no path to anywhere, and a
 * job that is started there has to land first.
 */
public class HoveringTest {

    private static final int GROUND = 60;

    private final CountDownLatch hold = new CountDownLatch(1);
    private TestWorld world;
    private Abilities abilities;
    private GameType gameType;
    private Baritone baritone;
    private PathingBehavior pathing;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.set(5, GROUND, 5, Blocks.STONE.defaultBlockState());
        abilities = new Abilities();
        TestBaritone.set(Player.class, world.player(), "abilities", abilities);
        gameType = GameType.CREATIVE;
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            if (method.getName().equals("getGameType")) {
                return gameType;
            }
            throw new UnsupportedOperationException(method.getName());
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            if (method.getName().equals("playerController")) {
                return controller;
            }
            try {
                return method.invoke(world, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        baritone = TestBaritone.with(ctx);
        pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", ctx);
    }

    @After
    public void restore() {
        hold.countDown();
    }

    private void hover(int blocksAboveTheGround) {
        abilities.flying = true;
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        world.standAt(5.5, GROUND + 1 + blocksAboveTheGround, 5.5);
    }

    // what every process does in every tick until there is a path
    private boolean searches() {
        return searches(new GoalXZ(300, 5));
    }

    private boolean searches(Goal goal) {
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                try {
                    hold.await(); // it never gets anywhere
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return Blocks.AIR.defaultBlockState();
            }
        };
        CalculationContext context = new CalculationContext(baritone, true, null, null, bsi, null, false, false, true, 0, 0) {};
        TestBaritone.set(PathingBehavior.class, pathing, "expectedSegmentStart", world.playerFeet());
        pathing.secretInternalSetGoalAndPath(new PathingCommandContext(goal, PathingCommandType.SET_GOAL_AND_PATH, context));
        return pathing.getInProgress().isPresent();
    }

    private void fallsAt(double speed) {
        TestBaritone.set(Entity.class, world.player(), "deltaMovement", new Vec3(0, -speed, 0));
    }

    @Test
    public void landsAndSearchesFromThere() {
        hover(10);
        assertFalse(searches());
        assertFalse(abilities.flying);
        for (int i = 1; i < 19; i++) {
            fallsAt(0.08 * i);
            world.standAt(5.5, GROUND + 11 - i * 0.5, 5.5);
            assertFalse("gives up in the air", searches());
        }
        world.standAt(5.5, GROUND + 1, 5.5);
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertTrue(searches());
    }

    @Test
    public void doesNotWaitForeverWhenSomethingHoldsItUp() {
        hover(10);
        assertFalse(searches());
        // a cobweb right above the ground
        world.standAt(5.5, GROUND + 2, 5.5);
        fallsAt(0.001);
        for (int i = 1; i < 19; i++) {
            assertFalse(searches());
        }
        assertTrue(searches());
    }

    private void goesOnFlying(int height) {
        hover(height);
        assertTrue(searches());
        assertTrue(abilities.flying);
    }

    @Test
    public void aLowOneFindsItsWay() {
        goesOnFlying(TestSettings.get().maxFallHeightNoWater.value);
    }

    @Test
    public void doesNotDropIntoTheVoid() {
        world.set(5, GROUND, 5, Blocks.AIR.defaultBlockState());
        goesOnFlying(10);
    }

    @Test
    public void norIntoLava() {
        world.set(5, GROUND + 1, 5, Blocks.LAVA.defaultBlockState());
        goesOnFlying(10);
    }

    @Test
    public void norWhoFliesInSurvival() {
        gameType = GameType.SURVIVAL; // the server allows it, or it's /fly. that fall would hurt
        goesOnFlying(10);
        assertEquals(GameType.SURVIVAL, gameType);
    }

    // a roof right beside us, that many blocks below our feet
    private Goal onTheRoofBeside(int down) {
        hover(20);
        world.set(6, GROUND + 20 - down, 5, Blocks.STONE.defaultBlockState());
        return new GoalComposite(new GoalBlock(6, GROUND + 21 - down, 5));
    }

    @Test
    public void stepsDownOntoTheRoofBeside() {
        assertTrue(searches(onTheRoofBeside(1)));
        assertTrue(abilities.flying);
    }

    @Test
    public void alsoAsFarAsItLetsItselfFall() {
        assertTrue(searches(onTheRoofBeside(TestSettings.get().maxFallHeightNoWater.value)));
        assertTrue(abilities.flying);
    }

    @Test
    public void landsWhenTheRoofBesideIsTooFarDown() {
        Goal goal = onTheRoofBeside(TestSettings.get().maxFallHeightNoWater.value + 1);
        assertFalse(searches(goal));
        assertFalse(abilities.flying);
    }

    @Test
    public void landsWhenThereIsNoRoomOnTheRoof() {
        Goal goal = onTheRoofBeside(1);
        world.set(6, GROUND + 21, 5, Blocks.STONE.defaultBlockState());
        assertFalse(searches(goal));
        assertFalse(abilities.flying);
    }

    @Test
    public void landsWhenItIsOnlyTheRoofThatIsNear() {
        onTheRoofBeside(2);
        assertFalse(searches(new GoalComposite(new GoalBlock(5, GROUND + 1, 30))));
        assertFalse(abilities.flying);
    }
}
