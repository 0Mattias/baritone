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
package baritone.utils;

import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A server that doesn't allow a block takes it back a ping after we've placed it. We mustn't be on top of it by then.
 */
public class PlacedBlocksTest {

    private static final int FLOOR = 60;

    private TestWorld world;
    private PlacedBlocks blocks;
    private int clicks;

    @Before
    public void setUp() {
        world = new TestWorld();
        blocks = new PlacedBlocks(world);
    }

    private static BetterBlockPos at(int x) {
        return new BetterBlockPos(x, FLOOR, 5);
    }

    private void set(int x, int y, Block block) {
        world.set(x, y, 5, block.defaultBlockState());
    }

    private void place(int x) {
        blocks.aboutToPlace(at(x));
        set(x, FLOOR, Blocks.DIRT);
        blocks.onClick(++clicks);
    }

    private void accept() {
        blocks.onAnswer(clicks);
    }

    private void refuse(int x) {
        set(x, FLOOR, Blocks.AIR);
        blocks.onAnswer(clicks);
    }

    @Test
    public void theFirstBlockOfABridgeWaitsForTheServer() {
        place(3);
        assertTrue(blocks.mustWaitFor(at(3)));
        blocks.onAnswer(clicks - 1);
        assertTrue("that was the answer to something else", blocks.mustWaitFor(at(3)));
        blocks.onAnswer(clicks);
        assertFalse(blocks.mustWaitFor(at(3)));
    }

    /**
     * That the server has agreed to the last one says nothing about this one. A claim can begin anywhere in a chunk
     */
    @Test
    public void soDoTheOnesAfterThat() {
        for (int x = 3; x <= 14; x++) {
            place(x);
            assertTrue("block " + x, blocks.mustWaitFor(at(x)));
            accept();
            assertFalse("block " + x, blocks.mustWaitFor(at(x)));
        }
    }

    /**
     * On solid ground, but maybe right beside an edge
     */
    @Test
    public void afterOneWasTakenBackAStepUpWaitsToo() {
        for (int x = 3; x < 6; x++) {
            set(x, FLOOR - 1, Blocks.STONE);
        }
        place(3);
        assertFalse(blocks.mustWaitFor(at(3)));
        refuse(3);
        place(4);
        assertTrue(blocks.mustWaitFor(at(4)));
        blocks.onAnswer(clicks);
        assertFalse(blocks.mustWaitFor(at(4)));
    }

    /**
     * Two blocks down doesn't hurt, but where one was taken back the next one can be too
     */
    @Test
    public void afterOneWasTakenBackAllOfThemWait() {
        for (int x = 3; x < 6; x++) {
            set(x, FLOOR - 2, Blocks.STONE);
        }
        place(3);
        assertFalse(blocks.mustWaitFor(at(3)));
        accept();
        place(4);
        refuse(4);
        for (int i = 0; i < PlacedBlocks.BLOCKS_IN_DOUBT; i++) {
            place(4);
            assertTrue("block " + i, blocks.mustWaitFor(at(4)));
            accept();
            assertFalse(blocks.mustWaitFor(at(4)));
            set(4, FLOOR, Blocks.AIR);
        }
        place(4);
        assertFalse("it has behaved for long enough", blocks.mustWaitFor(at(4)));
    }

    /**
     * If the top of a pillar is taken back we land on the one under it, but not when we already lean out for the next block
     */
    @Test
    public void theTopOfAPillarWaitsBeforeABridgeFromThere() {
        set(3, FLOOR - 1, Blocks.STONE);
        place(3);
        assertFalse("we'd only fall one down", blocks.mustWaitFor(at(3)));
        assertTrue(blocks.mustWaitOn(at(3), at(4)));
        assertFalse("we don't stand on that one", blocks.mustWaitOn(at(2), at(3)));
        accept();
        assertFalse(blocks.mustWaitOn(at(3), at(4)));
        place(3);
        set(4, FLOOR - 1, Blocks.STONE);
        assertFalse("no drop there", blocks.mustWaitOn(at(3), at(4)));
        set(4, FLOOR - 1, Blocks.AIR);
        for (int i = 0; i < PlacedBlocks.LONGEST_WAIT; i++) {
            assertTrue("tick " + i, blocks.mustWaitOn(at(3), at(4)));
        }
        assertFalse("the server doesn't answer", blocks.mustWaitOn(at(3), at(4)));
    }

    @Test
    public void onlyOverADropThatHurts() {
        set(3, FLOOR - 3, Blocks.STONE);
        place(3);
        assertFalse("three blocks down don't", blocks.mustWaitFor(at(3)));
        set(3, FLOOR - 3, Blocks.AIR);
        assertTrue(blocks.mustWaitFor(at(3)));
        set(3, FLOOR - 1, Blocks.WATER);
        assertFalse("water doesn't", blocks.mustWaitFor(at(3)));
        set(3, FLOOR - 1, Blocks.LAVA);
        assertTrue("lava does", blocks.mustWaitFor(at(3)));
    }

    @Test
    public void notInCreative() {
        world.player().getAbilities().invulnerable = true;
        place(3);
        assertFalse(blocks.mustWaitFor(at(3)));
    }

    @Test
    public void onlyForWhatWePlaced() {
        set(3, FLOOR, Blocks.STONE);
        assertFalse(blocks.mustWaitFor(at(3)));
        // a click that places nothing
        blocks.aboutToPlace(at(4));
        blocks.onClick(++clicks);
        assertFalse(blocks.mustWaitFor(at(4)));
        // nor does the answer to that mean that the server refuses blocks
        accept();
        set(5, FLOOR - 1, Blocks.STONE);
        place(5);
        assertFalse(blocks.mustWaitFor(at(5)));
    }

    @Test
    public void goesOnWhenTheServerDoesNotAnswer() {
        place(3);
        for (int i = 0; i < PlacedBlocks.LONGEST_WAIT; i++) {
            assertTrue("tick " + i, blocks.mustWaitFor(at(3)));
        }
        assertFalse(blocks.mustWaitFor(at(3)));
    }

    @Test
    public void theNumbersStartOverInAnotherWorld() {
        clicks = 500;
        place(3);
        blocks.onAnswer(clicks);
        clicks = 0;
        place(12);
        assertTrue(blocks.mustWaitFor(at(12)));
        blocks.onAnswer(clicks);
        assertFalse(blocks.mustWaitFor(at(12)));
    }

    /**
     * At the end of a castle two of his steps came back after he had said that he was done. The server had stood still
     */
    @Test
    public void saysThatItIsDoneOnlyOnceTheServerHasAnswered() {
        assertFalse("nothing asked", blocks.waitsForAnswer());
        blocks.onAsking(7);
        blocks.onAsking(8);
        blocks.onAnswer(7);
        assertTrue(blocks.waitsForAnswer());
        blocks.onAnswer(8);
        assertFalse(blocks.waitsForAnswer());
        blocks.onAsking(1); // in another world
        assertTrue(blocks.waitsForAnswer());
        blocks.onAnswer(1);
        assertFalse(blocks.waitsForAnswer());
        blocks.onAsking(2);
        for (int i = 0; i < PlacedBlocks.LONGEST_WAIT_AT_THE_END; i++) {
            assertTrue("tick " + i, blocks.waitsForAnswer());
        }
        assertFalse("not for ever", blocks.waitsForAnswer());
    }
}
