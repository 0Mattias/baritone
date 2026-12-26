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

import baritone.api.utils.input.Input;
import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.process.swarm.SwarmWork;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.junit.After;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What the planner hears of a part of a building, when not all of it is the way it will be yet.
 */
public class SwarmShareTest {

    private final TestYard yard = new TestYard();
    private final SwarmGround ground = yard.ground();
    private final BuilderProcess builder = yard.baritone.getBuilderProcess();

    @After
    public void tearDown() {
        yard.close();
    }

    private static BlockState rail(RailShape shape) {
        return Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, shape);
    }

    // the corner is at 11, 64, 11
    private static BlockState[][][] track() {
        return new BlockState[][][]{
                {{rail(RailShape.EAST_WEST)}, {Blocks.AIR.defaultBlockState()}},
                {{rail(RailShape.SOUTH_WEST)}, {rail(RailShape.NORTH_SOUTH)}}};
    }

    // counting takes a moment, on another thread
    private SwarmWork.Progress look(SwarmTask task) throws InterruptedException {
        for (int i = 0; i < 10000 && !ground.look(task).counted; i++) {
            ground.tick();
            Thread.sleep(1);
        }
        return ground.look(task);
    }

    private int ticksPressed(Input key) {
        int pressed = 0;
        for (int i = 0; i < 100 && builder.isActive(); i++) {
            builder.onTick(false, true);
            if (yard.baritone.getInputOverrideHandler().isInputForcedDown(key)) {
                pressed++;
            }
        }
        return pressed;
    }

    @Test
    public void opensWhatIsToStandOpen() throws Exception {
        BlockState shut = Blocks.OAK_TRAPDOOR.defaultBlockState();
        yard.file("a.schem", new BlockState[][][]{{{shut.setValue(BlockStateProperties.OPEN, true)}}});
        yard.put(11, 64, 9, shut);
        yard.stand(12, 64, 9);
        yard.lookingAt = new BlockPos(11, 64, 9);
        SwarmTask task = SwarmTask.build("w", "a.schem", new int[]{11, 64, 9}, new SwarmBox(11, 64, 9, 11, 64, 9), null, List.of());
        assertNull(ground.begin(task));
        assertFalse(look(task).done);
        assertTrue(ticksPressed(Input.CLICK_RIGHT) > 0);
    }

    @Test
    public void aCornerThatTurnedAwayIsNotDone() throws Exception {
        yard.file("c.schem", track());
        yard.put(10, 64, 11, rail(RailShape.EAST_WEST));
        yard.put(11, 64, 12, rail(RailShape.NORTH_SOUTH));
        yard.put(11, 64, 11, rail(RailShape.NORTH_WEST));
        yard.stand(13, 64, 10);
        SwarmTask task = SwarmTask.build("w", "c.schem", new int[]{10, 64, 11}, new SwarmBox(10, 64, 11, 11, 64, 12), null, List.of());
        assertNull(ground.begin(task));
        assertFalse(look(task).done);
    }

    /**
     * The other end is in somebody else's part, who has laid it the wrong way round and will lay it once more
     */
    @Test
    public void aCornerWaitsForTheOneNextToUs() throws Exception {
        yard.file("c.schem", track());
        yard.put(10, 64, 11, rail(RailShape.EAST_WEST));
        yard.put(11, 64, 12, rail(RailShape.EAST_WEST));
        yard.put(11, 64, 11, rail(RailShape.EAST_WEST));
        yard.put(0, 70, 0, Blocks.STONE); // or there's nothing left to do
        yard.stand(13, 64, 10);
        yard.lookingAt = new BlockPos(11, 64, 11);
        yard.inventory.items.set(0, new ItemStack(Items.RAIL, 64));
        SwarmTask task = SwarmTask.build("w", "c.schem", new int[]{10, 64, 11}, new SwarmBox(10, 64, 11, 11, 64, 11), null, List.of(new SwarmBox(10, 64, 12, 11, 64, 12)));
        assertNull(ground.begin(task));
        look(task);
        assertEquals(0, ticksPressed(Input.CLICK_LEFT));
    }
}
