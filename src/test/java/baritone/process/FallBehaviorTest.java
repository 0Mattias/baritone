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
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.IMovement;
import baritone.api.process.IBaritoneProcess;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.FallBehavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.movements.MovementFall;
import baritone.pathing.path.PathExecutor;
import baritone.utils.PathingControlManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Water right before it lands from a fall that nobody has planned
 */
public class FallBehaviorTest {

    private TestYard yard;
    private FallBehavior falls;

    @Before
    public void setUp() {
        yard = new TestYard();
        yard.set(yard.settings.allowWaterBucketFall, true);
        yard.inventory.setItem(4, new ItemStack(Items.WATER_BUCKET));
        falls = new FallBehavior(yard.baritone);
        TestBaritone.set(Entity.class, yard.me(), "onGround", false);
        TestBaritone.set(Entity.class, yard.me(), "deltaMovement", new Vec3(0, -1, 0));
        TestBaritone.set(LivingEntity.class, yard.me(), "activeEffects", new HashMap<>());
        work(yard.baritone.getMineProcess());
    }

    @After
    public void tearDown() {
        yard.close();
    }

    private void work(IBaritoneProcess process) {
        TestBaritone.set(PathingControlManager.class, yard.baritone.getPathingControlManager(), "inControlThisTick", process);
    }

    /**
     * Ten blocks down, and two above the ground at the end
     */
    private void fall() {
        for (int y = 76; y >= 66; y -= 2) {
            yard.standAt(5.5, y, 5.5);
            tick();
        }
    }

    private void tick() {
        falls.onTick(new TickEvent(EventState.PRE, TickEvent.Type.IN, 0));
    }

    @Test
    public void poursWaterBelowIt() {
        fall();
        assertEquals(1, yard.uses);
        assertEquals(4, yard.inventory.getSelectedSlot());
    }

    @Test
    public void leavesTheBucketOfSomebodyWhoPlaysByHand() {
        work(null);
        fall();
        assertEquals(0, yard.uses);
        assertEquals(0, yard.inventory.getSelectedSlot());
    }

    @Test
    public void leavesAPlannedFallToThePath() {
        plan(5, 5);
        fall();
        assertEquals(0, yard.uses);
        assertEquals(0, yard.inventory.getSelectedSlot());
    }

    @Test
    public void poursWhenItWasKnockedOutOfThePlannedFall() {
        plan(8, 5);
        fall();
        assertEquals(1, yard.uses);
    }

    @Test
    public void poursNothingIntoWater() {
        yard.put(5, 64, 5, Blocks.WATER);
        fall();
        assertEquals(0, yard.uses);
    }

    @Test
    public void aStepDownIsNoFall() {
        yard.standAt(5.5, 67, 5.5);
        tick();
        yard.standAt(5.5, 66, 5.5);
        tick();
        assertEquals(0, yard.uses);
    }

    @Test
    public void whoeverIsPutFurtherDownHasNotFallen() {
        yard.standAt(5.5, 90, 5.5);
        tick();
        yard.standAt(5.5, 66, 5.5);
        tick();
        assertEquals(0, yard.uses);
    }

    @Test
    public void takesItOutOfTheBagOnlyWhenItMay() {
        yard.inventory.setItem(4, ItemStack.EMPTY);
        yard.inventory.setItem(20, new ItemStack(Items.WATER_BUCKET));
        yard.set(yard.settings.allowInventory, false);
        fall();
        assertEquals(0, yard.windowClicks);
        yard.set(yard.settings.allowInventory, true);
        fall();
        assertEquals(1, yard.windowClicks);
        assertEquals(1, yard.uses);
    }

    private void plan(int x, int z) {
        IMovement fall = new MovementFall(yard.baritone, new BetterBlockPos(x, 77, z - 1), new BetterBlockPos(x, 64, z));
        IPath path = (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            if (method.getName().equals("movements")) {
                return List.of(fall);
            }
            throw new UnsupportedOperationException(method.getName());
        });
        PathExecutor executor = TestBaritone.allocate(PathExecutor.class);
        TestBaritone.set(PathExecutor.class, executor, "path", path);
        TestBaritone.set(PathingBehavior.class, yard.baritone.getPathingBehavior(), "current", executor);
    }
}
