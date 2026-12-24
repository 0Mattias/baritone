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
package baritone.pathing.movement.movements;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.BetterBlockPos;
import baritone.behavior.Behavior;
import baritone.pathing.movement.MovementState;
import baritone.utils.BlockStateInterface;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * We can lean out over the edge of a stair or a chest and place a block against it. It has to be in our hand for that,
 * and not the pickaxe from the last movement.
 */
public class BridgeOffStairsTest {

    private static final int FLOOR = 60;
    private static final Block[] EDGES = {Blocks.OAK_STAIRS, Blocks.CHEST, Blocks.AZALEA};

    private TestWorld world;

    @Before
    public void setUp() {
        world = new TestWorld();
        world.joinGame();
        world.player().getInventory().setItem(0, new ItemStack(Items.IRON_PICKAXE));
    }

    @After
    public void leave() {
        TestWorld.leaveGame();
    }

    private MovementStatus leanOut(Block edge) {
        world.set(5, FLOOR, 5, edge.defaultBlockState());
        world.standAt(6.25, FLOOR + 1, 5.5);
        world.player().getInventory().setSelectedSlot(0);
        Baritone baritone = TestBaritone.with(world);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", world);
        baritone.bsi = new BlockStateInterface(world);
        BetterBlockPos src = new BetterBlockPos(5, FLOOR + 1, 5);
        return new MovementTraverse(baritone, src, src.east()).updateState(new MovementState().setStatus(MovementStatus.WAITING)).getStatus();
    }

    @Test
    public void takesABlockInTheHand() {
        world.player().getInventory().setItem(3, new ItemStack(Items.COBBLESTONE, 64));
        for (Block edge : EDGES) {
            assertEquals(edge.toString(), MovementStatus.RUNNING, leanOut(edge));
            assertEquals(edge.toString(), 3, world.player().getInventory().getSelectedSlot());
        }
    }

    @Test
    public void stopsWhenThereIsNone() {
        for (Block edge : EDGES) {
            assertEquals(edge.toString(), MovementStatus.UNREACHABLE, leanOut(edge));
        }
    }
}
