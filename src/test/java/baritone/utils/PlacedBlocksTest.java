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

import baritone.TestBaritone;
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

    private void slowAnswer() {
        for (int i = 0; i < 5; i++) {
            blocks.onTick();
        }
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

    @Test
    public void theOnesAfterThatDoNot() {
        place(3);
        slowAnswer();
        for (int x = 4; x <= 10; x++) {
            place(x);
            assertFalse("block " + x, blocks.mustWaitFor(at(x)));
            slowAnswer();
        }
    }

    /**
     * That's where the land of a town begins, and it would be the end of the bridge and of us
     */
    @Test
    public void theFirstOneInAnotherChunkDoes() {
        TestBaritone.set(PlacedBlocks.class, blocks, "accepted", at(-1));
        place(0);
        assertTrue(blocks.mustWaitFor(at(0)));
        slowAnswer();
        place(1);
        assertFalse(blocks.mustWaitFor(at(1)));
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

    @Test
    public void anotherBridgeWaitsAgain() {
        place(3);
        blocks.onAnswer(clicks);
        place(12);
        assertTrue(blocks.mustWaitFor(at(12)));
    }

    @Test
    public void afterOneWasTakenBackAllOfThemWait() {
        place(3);
        slowAnswer();
        place(4);
        refuse(4);
        for (int i = 0; i < PlacedBlocks.BLOCKS_IN_DOUBT; i++) {
            place(4);
            assertTrue("block " + i, blocks.mustWaitFor(at(4)));
            slowAnswer();
            assertFalse(blocks.mustWaitFor(at(4)));
            set(4, FLOOR, Blocks.AIR);
        }
        place(4);
        assertFalse("it has behaved for long enough", blocks.mustWaitFor(at(4)));
    }

    /**
     * Hardly any time is lost there, and the first one that's refused in the middle doesn't kill us
     */
    @Test
    public void allOfThemWaitForAServerThatAnswersAtOnce() {
        for (int ticks = 0; ticks < 5; ticks++) {
            setUp();
            place(3);
            for (int i = 0; i < ticks; i++) {
                blocks.onTick();
            }
            blocks.onAnswer(clicks);
            place(4);
            assertEquals(ticks + " ticks", ticks <= PlacedBlocks.QUICK_ANSWER, blocks.mustWaitFor(at(4)));
            blocks.onAnswer(clicks);
            set(5, FLOOR - 2, Blocks.STONE);
            place(5);
            assertFalse("no drop", blocks.mustWaitFor(at(5)));
        }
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
        slowAnswer();
        place(5);
        slowAnswer();
        place(6);
        assertFalse(blocks.mustWaitFor(at(6)));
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
}
