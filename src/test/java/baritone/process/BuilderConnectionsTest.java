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

import baritone.TestSettings;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What a block is like without anybody having placed it that way: fences, walls and stairs take their shape from the
 * blocks next to them, which may not have been built yet, and a furnace burns.
 */
public class BuilderConnectionsTest {

    private Method valid;

    @Before
    public void setUp() throws Exception {
        TestSettings.get();
        valid = BuilderProcess.class.getDeclaredMethod("valid", BlockState.class, BlockState.class, boolean.class);
        valid.setAccessible(true);
    }

    // both as a block that stands there and as one that we would place
    private boolean isRight(BlockState current, BlockState desired) throws Exception {
        boolean right = (boolean) valid.invoke(null, current, desired, false);
        assertEquals(right, valid.invoke(null, current, desired, true));
        return right;
    }

    /**
     * That it makes no difference what these properties are, and that it does what all the others are. Except that what
     * should be dry may be wet
     */
    private void onlyIgnores(Block block, String... names) throws Exception {
        List<String> ignored = Arrays.asList(names);
        for (String name : names) {
            assertTrue(block + " has no " + name, block.getStateDefinition().getProperty(name) != null);
        }
        for (BlockState current : block.getStateDefinition().getPossibleStates()) {
            for (BlockState desired : block.getStateDefinition().getPossibleStates()) {
                boolean right = true;
                for (Property<?> property : current.getProperties()) {
                    right &= ignored.contains(property.getName()) || current.getValue(property).equals(desired.getValue(property))
                            || property == BlockStateProperties.WATERLOGGED && current.getValue(BlockStateProperties.WATERLOGGED);
                }
                if (isRight(current, desired) != right) {
                    throw new AssertionError(current + " where we want " + desired + " should be " + (right ? "right" : "wrong"));
                }
            }
        }
    }

    @Test
    public void theFirstFenceOfARowIsRight() throws Exception {
        BlockState alone = Blocks.OAK_FENCE.defaultBlockState();
        BlockState inARow = alone.setValue(PipeBlock.EAST, true).setValue(PipeBlock.WEST, true);
        assertTrue(isRight(alone, inARow));
        assertTrue(isRight(inARow, alone));
        assertFalse(isRight(Blocks.NETHER_BRICK_FENCE.defaultBlockState(), alone));
        assertFalse(isRight(Blocks.AIR.defaultBlockState(), alone));
    }

    @Test
    public void fencesAndPanes() throws Exception {
        for (Block block : new Block[]{Blocks.OAK_FENCE, Blocks.NETHER_BRICK_FENCE, Blocks.GLASS_PANE, Blocks.STAINED_GLASS_PANE.red(), Blocks.IRON_BARS}) {
            onlyIgnores(block, "north", "east", "south", "west");
        }
    }

    @Test
    public void walls() throws Exception {
        onlyIgnores(Blocks.COBBLESTONE_WALL, "north", "east", "south", "west", "up");
    }

    /**
     * The bot opens it to get through, and it turns away from the bot
     */
    @Test
    public void anOpenedGateIsRight() throws Exception {
        BlockState shut = Blocks.OAK_FENCE_GATE.defaultBlockState();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockState gate = shut.setValue(FenceGateBlock.FACING, direction);
            BlockState open = gate.setValue(FenceGateBlock.OPEN, true);
            assertTrue(isRight(open, gate));
            assertTrue(isRight(open.setValue(FenceGateBlock.FACING, direction.getOpposite()), gate));
            assertTrue(isRight(gate, open)); // or it could never be built, as we place it shut
            assertFalse(isRight(gate.setValue(FenceGateBlock.FACING, direction.getClockWise()), gate));
            assertFalse(isRight(open.setValue(FenceGateBlock.FACING, direction.getClockWise()), gate));
            assertTrue(isRight(gate.setValue(FenceGateBlock.IN_WALL, true), gate));
            assertTrue(isRight(gate.setValue(FenceGateBlock.POWERED, true), gate));
        }
        assertFalse(isRight(Blocks.BIRCH_FENCE_GATE.defaultBlockState(), shut));
    }

    @Test
    public void anOpenedDoorIsRight() throws Exception {
        onlyIgnores(Blocks.OAK_DOOR, "open", "powered");
        // those we can't open, or never do
        onlyIgnores(Blocks.IRON_DOOR, "powered");
        onlyIgnores(Blocks.IRON_TRAPDOOR, "powered");
    }

    /**
     * It's placed shut. One that stands open is not left to the click at the end, we may not get to it without breaking anything
     */
    @Test
    public void aShutTrapdoorIsOnTheWayToAnOpenOne() throws Exception {
        BlockState shut = Blocks.OAK_TRAPDOOR.defaultBlockState();
        BlockState open = shut.setValue(BlockStateProperties.OPEN, true);
        assertTrue(isRight(shut, open));
        assertFalse(isRight(open, shut));
        assertFalse(isRight(shut.cycle(BlockStateProperties.HALF), open));
        assertFalse(isRight(shut.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), open));
        assertTrue(BuilderProcess.canTurnOutAs(open));
        assertFalse(BuilderProcess.canTurnOutAs(Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, true)));
    }

    @Test
    public void stairs() throws Exception {
        onlyIgnores(Blocks.OAK_STAIRS, "shape");
    }

    @Test
    public void leaves() throws Exception {
        BlockState placed = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        BlockState grown = placed.setValue(LeavesBlock.PERSISTENT, false);
        assertTrue(isRight(placed.cycle(LeavesBlock.DISTANCE), placed));
        assertTrue("nobody can place them any other way", isRight(placed, grown));
        assertFalse("these would be gone soon", isRight(grown, placed));
        assertFalse(isRight(Blocks.BIRCH_LEAVES.defaultBlockState(), grown));
    }

    @Test
    public void grassUnderSnow() throws Exception {
        for (Block block : new Block[]{Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM}) {
            onlyIgnores(block, "snowy");
        }
        assertFalse(isRight(Blocks.DIRT.defaultBlockState(), Blocks.GRASS_BLOCK.defaultBlockState()));
    }

    /**
     * Where there is water it can't be dry. Breaking it leaves the water, and it only gets wet again
     */
    @Test
    public void whatShouldBeDryMayBeWet() throws Exception {
        for (Block block : new Block[]{Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.IRON_BARS, Blocks.CHEST, Blocks.OAK_STAIRS}) {
            BlockState dry = block.defaultBlockState();
            BlockState wet = dry.setValue(BlockStateProperties.WATERLOGGED, true);
            assertTrue(isRight(wet, dry));
            assertFalse("water that is wanted is still missing", isRight(dry, wet));
        }
        assertFalse(isRight(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), Blocks.BIRCH_SLAB.defaultBlockState()));
    }

    /**
     * It burns, somebody looks into it or sleeps in it. That's no reason to tear it down
     */
    @Test
    public void whatIsInUseIsRight() throws Exception {
        onlyIgnores(Blocks.FURNACE, "lit");
        onlyIgnores(Blocks.BARREL, "open");
        onlyIgnores(Blocks.BED.red(), "occupied");
        onlyIgnores(Blocks.FARMLAND, "moisture");
        onlyIgnores(Blocks.HOPPER, "enabled");
        onlyIgnores(Blocks.DISPENSER, "triggered");
        onlyIgnores(Blocks.LEVER, "powered");
        onlyIgnores(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE, "power");
        onlyIgnores(Blocks.REDSTONE_LAMP, "lit");
        onlyIgnores(Blocks.OAK_SHELF, "powered", "side_chain");
        onlyIgnores(Blocks.DRIED_GHAST, "hydration");
        onlyIgnores(Blocks.CREAKING_HEART, "creaking_heart_state", "natural");
        onlyIgnores(Blocks.POTENT_SULFUR, "potent_sulfur_state");
    }

    @Test
    public void whatIsUpToThePlayerCounts() throws Exception {
        for (Block block : new Block[]{Blocks.VINE, Blocks.OAK_LOG, Blocks.OAK_SLAB, Blocks.ENDER_CHEST, Blocks.BROWN_MUSHROOM_BLOCK}) {
            onlyIgnores(block);
        }
    }

    @Test
    public void ignoredPropertiesAreStillIgnored() throws Exception {
        List<String> before = TestSettings.get().buildIgnoreProperties.value;
        TestSettings.get().buildIgnoreProperties.value = Collections.singletonList("half");
        try {
            onlyIgnores(Blocks.OAK_STAIRS, "shape", "half");
        } finally {
            TestSettings.get().buildIgnoreProperties.value = before;
        }
        boolean ignoreDirection = TestSettings.get().buildIgnoreDirection.value;
        TestSettings.get().buildIgnoreDirection.value = true;
        try {
            BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
            assertTrue(isRight(stairs, stairs.cycle(StairBlock.FACING)));
            BlockState wall = Blocks.COBBLESTONE_WALL.defaultBlockState();
            assertTrue(isRight(wall, wall.cycle(PipeBlock.UP)));
        } finally {
            TestSettings.get().buildIgnoreDirection.value = ignoreDirection;
        }
    }

    /**
     * The first half stands there as a small chest until the second one comes. Not if it was meant to be a small one
     */
    @Test
    public void halfOfABigChestIsRight() throws Exception {
        BlockState small = Blocks.CHEST.defaultBlockState();
        for (ChestType half : new ChestType[]{ChestType.LEFT, ChestType.RIGHT}) {
            BlockState big = small.setValue(ChestBlock.TYPE, half);
            assertTrue(isRight(small, big));
            assertFalse(isRight(big, small));
            assertFalse(isRight(big, big.cycle(ChestBlock.TYPE)));
            assertFalse(isRight(small.cycle(ChestBlock.FACING), big));
        }
    }

    @Test
    public void redstoneConnectsByItself() throws Exception {
        onlyIgnores(Blocks.REDSTONE_WIRE, "north", "east", "south", "west", "power");
    }

    /**
     * Those that take more than one item get there one by one
     */
    @Test
    public void anotherCandleGoesOnTheOnesThatAreThere() {
        for (Block block : new Block[]{Blocks.CANDLE, Blocks.SEA_PICKLE, Blocks.TURTLE_EGG, Blocks.PINK_PETALS, Blocks.WILDFLOWERS, Blocks.LEAF_LITTER}) {
            IntegerProperty count = (IntegerProperty) block.getStateDefinition().getProperties().stream()
                    .filter(property -> property.getPossibleValues().size() == 4 && property.getPossibleValues().contains(4)).findFirst().get();
            BlockState one = block.defaultBlockState().setValue(count, 1);
            BlockState three = one.setValue(count, 3);
            assertTrue(block.toString(), BuilderProcess.isPartOf(one, three));
            assertTrue(block.toString(), BuilderProcess.isPartOf(one.setValue(count, 2), three));
            assertFalse(block.toString(), BuilderProcess.isPartOf(three, three));
            assertFalse("one too many", BuilderProcess.isPartOf(one.setValue(count, 4), three));
            assertTrue(block.toString(), BuilderProcess.canTurnOutAs(three));
        }
        BlockState petals = Blocks.PINK_PETALS.defaultBlockState();
        assertFalse("grows on in the direction it has", BuilderProcess.isPartOf(petals.cycle(HorizontalDirectionalBlock.FACING), petals.setValue(BlockStateProperties.FLOWER_AMOUNT, 3)));
        assertFalse(BuilderProcess.isPartOf(Blocks.CANDLE.defaultBlockState(), Blocks.DYED_CANDLE.red().defaultBlockState().setValue(BlockStateProperties.CANDLES, 3)));
    }

    @Test
    public void whatIsUpToTheClickIsNotMissing() {
        for (BlockState state : new BlockState[]{
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT).setValue(HorizontalDirectionalBlock.FACING, Direction.EAST),
                Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR).setValue(HorizontalDirectionalBlock.FACING, Direction.WEST),
                Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.CEILING),
                Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true),
                Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.FACING_HOPPER, Direction.SOUTH),
                Blocks.WALL_TORCH.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH),
                Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT)}) {
            assertTrue(state.toString(), BuilderProcess.canTurnOutAs(state));
        }
        assertFalse("the lower half brings it along", BuilderProcess.canTurnOutAs(Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)));
    }

    @Test
    public void whatItHangsOnIsOnTheRightSide() throws Exception {
        Method rightSide = BuilderProcess.class.getDeclaredMethod("isRightSide", Direction.class, BlockState.class);
        rightSide.setAccessible(true);
        for (Direction side : Direction.values()) {
            assertEquals(side == Direction.UP, rightSide.invoke(null, side, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true)));
            assertEquals(side == Direction.DOWN, rightSide.invoke(null, side, Blocks.LANTERN.defaultBlockState()));
            assertEquals(side == Direction.DOWN, rightSide.invoke(null, side, Blocks.TORCH.defaultBlockState()));
            // it faces away from what it's on
            assertEquals(side == Direction.NORTH, rightSide.invoke(null, side, Blocks.WALL_TORCH.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH)));
            assertEquals(side == Direction.NORTH, rightSide.invoke(null, side, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH)));
            assertEquals(side == Direction.NORTH, rightSide.invoke(null, side, Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL).setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH)));
            assertEquals(side == Direction.DOWN, rightSide.invoke(null, side, Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR)));
            // but a hanging sign hangs below it, or beside it with its edge to it
            assertEquals(side == Direction.UP, rightSide.invoke(null, side, Blocks.OAK_HANGING_SIGN.defaultBlockState()));
            assertEquals(side.getAxis() == Direction.Axis.X, rightSide.invoke(null, side, Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH)));
            // and a hopper leads into it
            assertEquals(side == Direction.SOUTH, rightSide.invoke(null, side, Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.FACING_HOPPER, Direction.SOUTH)));
        }
    }
}
