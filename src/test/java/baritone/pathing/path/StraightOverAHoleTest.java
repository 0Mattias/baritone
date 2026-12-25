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

package baritone.pathing.path;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.Behavior;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.MadeUpWorld;
import baritone.pathing.movement.Movement;
import baritone.pathing.movement.movements.MovementAscend;
import baritone.pathing.movement.movements.MovementDescend;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * One step down and one up again to the north. We go straight over that, but not while there's still a block in between
 * that only the step down digs away. We'd walk against it for ever.
 */
public class StraightOverAHoleTest {

    private static final BetterBlockPos START = new BetterBlockPos(5, 63, 5);
    private static final BetterBlockPos HOLE = new BetterBlockPos(5, 62, 4);
    private static final BetterBlockPos END = new BetterBlockPos(5, 63, 3);

    private TestWorld world;
    private MadeUpWorld costs; // the same blocks, to ask what a step costs
    private PathExecutor executor;

    /**
     * Beside a river: we stand in a notch in the bank, there's water under the grass in front of us, and more grass behind that
     */
    @Before
    public void setUp() {
        TestSettings.get(); // starts the game's registries
        world = new TestWorld();
        costs = new MadeUpWorld();
        TestBaritone.set(Player.class, world.player(), "foodData", new FoodData());
        for (int z = 3; z <= 5; z++) {
            set(5, 61, z, Blocks.DIRT);
        }
        set(5, 62, 5, Blocks.DIRT);
        set(5, 62, 4, Blocks.WATER);
        set(5, 62, 3, Blocks.GRASS_BLOCK);
        world.standAt(5.5, 63, 5.5);
        Baritone baritone = TestBaritone.with(world);
        PathingBehavior pathing = baritone.getPathingBehavior();
        TestBaritone.set(Behavior.class, pathing, "ctx", world);
        TestBaritone.set(PathingBehavior.class, pathing, "context", costs.context());
        baritone.bsi = costs;
        // these don't move anybody, it's only about which one of them has its turn
        List<Movement> movements = Arrays.asList(new MovementDescend(baritone, START, HOLE) {
            @Override
            public MovementStatus update() {
                return MovementStatus.PREPPING;
            }
        }, new MovementAscend(baritone, HOLE, END) {
            @Override
            public MovementStatus update() {
                return MovementStatus.RUNNING;
            }
        });
        for (Movement movement : movements) {
            movement.override(10);
            movement.checkLoadedChunk(costs.context());
        }
        executor = new PathExecutor(pathing, (IPath) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPath.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "movements":
                    return movements;
                case "length":
                    return movements.size() + 1;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        }));
    }

    private void set(int x, int y, int z, Block block) {
        world.set(x, y, z, block.defaultBlockState());
        costs.with(x, y, z, block);
    }

    /**
     * @return The step we're at afterwards
     */
    private int tick() throws Exception {
        Method method = PathExecutor.class.getDeclaredMethod("shouldSprintNextTick");
        method.setAccessible(true);
        method.invoke(executor);
        return executor.getPosition();
    }

    @Test
    public void digsTheBlockInBetweenFirst() throws Exception {
        set(5, 63, 4, Blocks.GRASS_BLOCK);
        assertEquals("the step up doesn't dig it", 0, tick());
        set(5, 63, 4, Blocks.AIR);
        assertEquals("nothing in the way any more", 1, tick());
    }
}
