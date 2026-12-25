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

import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.process.swarm.SwarmWork;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * All three fail on 11d196ba. The first is about a bot's own finished houses, the others about a slow server
 */
public class SwarmGroundSecondLookTest {

    private static final int[] CHEST = {8, 64, 8};

    private final TestYard yard = new TestYard();
    private final SwarmGround ground = this.yard.ground();

    @After
    public void close() {
        this.yard.close();
    }

    private SwarmWork.Progress look(final SwarmTask task) {
        final long until = System.nanoTime() + 20_000_000_000L;
        while (true) { // the plan is read on another thread
            this.ground.tick();
            final SwarmWork.Progress progress = this.ground.look(task);
            if (progress.counted) {
                return progress;
            }
            assertTrue("takes too long", System.nanoTime() < until);
            Thread.yield();
        }
    }

    private static SwarmTask hut(final String job, final int x) {
        return SwarmTask.build(job, "hut.schem", new int[]{x, 64, 0}, new SwarmBox(x, 64, 0, x + 1, 65, 1), null, List.of());
    }

    @Test
    public void leavesTheHutThatItBuiltBeforeAlone() {
        final BlockState[][][] hut = new BlockState[2][2][2];
        for (final BlockState[][] slice : hut) {
            for (final BlockState[] column : slice) {
                Arrays.fill(column, Blocks.COBBLESTONE.defaultBlockState());
            }
        }
        this.yard.file("hut.schem", hut);
        final SwarmTask first = hut("a", 0);
        assertNull(this.ground.begin(first));
        assertEquals(8, this.look(first).left);
        for (final BlockPos pos : BlockPos.betweenClosed(0, 64, 0, 1, 65, 1)) {
            this.ground.isPlacing(pos.immutable(), new ItemStack(Items.COBBLESTONE)); // what SwarmProcess.guardClicks says for each click
            this.yard.put(pos.getX(), pos.getY(), pos.getZ(), Blocks.COBBLESTONE);
        }
        for (int i = 0; i < 3; i++) {
            this.look(first);
        }
        assertTrue(this.look(first).done);
        this.ground.drop();
        this.ground.forget();

        final SwarmTask second = hut("b", 3);
        assertNull(this.ground.begin(second));
        final SwarmWork.Progress progress = this.look(second);
        assertEquals("the first hut is none of its business now", 0, progress.extra);
        assertEquals(8, progress.left);
    }

    private ChestMenu chest(final int id) {
        final ChestMenu chest = ChestMenu.threeRows(id, this.yard.inventory);
        chest.getContainer().setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
        chest.initializeContents(1, new ArrayList<>(chest.getItems()), ItemStack.EMPTY);
        return chest;
    }

    /**
     * It clicks again when no window has come after a second. A server that is that far behind answers both clicks, and closes
     * the first window when it opens the second. What was clicked in the first by then never happened
     */
    @Test
    public void takesItOutOfTheSecondWindowToo() {
        this.yard.put(8, 64, 8, Blocks.CHEST);
        final SwarmTask task = SwarmTask.chest("c", false, CHEST, Map.of("oak_planks", 64));
        final SwarmChestProcess process = this.yard.baritone.getSwarmChestProcess();
        assertNull(this.ground.begin(task));
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        for (int i = 0; i < 24; i++) { // round trip of 24 ticks, and it has clicked twice
            process.onTick(false, true);
        }
        this.yard.open(this.chest(5));
        for (int i = 0; i < 21; i++) {
            process.onTick(false, true);
        }
        assertTrue("it has begun", this.yard.windowClicks > 0);
        for (int i = 0; i < 36; i++) { // the server says how it really is
            this.yard.inventory.items.set(i, ItemStack.EMPTY);
        }
        this.yard.open(this.chest(6));
        for (int i = 0; i < 500 && process.isActive(); i++) {
            process.onTick(false, true);
        }
        assertFalse(process.isActive());
        final boolean done = this.ground.look(task).done;
        this.ground.tick();
        assertTrue("says that it's done and has nothing, with 64 of them in the chest", !done || this.ground.bag().getOrDefault("oak_planks", 0) == 64);
    }

    /**
     * Called off right after the click, and the server's window comes more than a second later
     */
    @Test
    public void aWindowThatComesVeryLate() {
        this.yard.put(8, 64, 8, Blocks.CHEST);
        final SwarmTask task = SwarmTask.chest("c", false, CHEST, Map.of("oak_planks", 64));
        final SwarmChestProcess process = this.yard.baritone.getSwarmChestProcess();
        assertNull(this.ground.begin(task));
        this.yard.stand(8, 64, 10);
        this.yard.lookingAt = new BlockPos(8, 64, 8);
        process.onTick(false, true);
        this.ground.drop();
        for (int i = 0; i < 24; i++) {
            this.ground.quiet();
        }
        this.yard.open(this.chest(5));
        for (int i = 0; i < 40; i++) {
            this.ground.tidy();
        }
        assertNull(this.ground.begin(task));
        for (int i = 0; i < 600 && process.isActive(); i++) {
            process.onTick(false, true);
        }
        assertFalse("it takes that for its player's window and waits, until the work counts as stuck", process.isActive());
    }
}
