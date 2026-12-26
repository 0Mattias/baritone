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
import baritone.TestWorld;
import baritone.api.schematic.FillSchematic;
import baritone.api.schematic.ISchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMeta;
import baritone.api.utils.BlockUtils;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import baritone.utils.schematic.StaticSchematic;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperGolemStatueBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.OptionalInt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What the builder takes from the hotbar for one place of a build, and when it clicks. The place is on a stone floor.
 */
public class BuilderPlacementTest {

    private static final BlockPos PLACE = new BlockPos(5, 61, 5);

    private TestWorld world;
    private IPlayerContext ctx;
    private BuilderProcess builder;
    private Rotation turnedTo; // so far, that is
    private BlockHitResult crosshair;

    @Before
    public void setUp() {
        world = new TestWorld();
        for (int x = 3; x <= 8; x++) {
            for (int z = 3; z <= 8; z++) {
                world.set(x, 60, z, Blocks.STONE.defaultBlockState());
            }
        }
        world.standAt(3.5, 61, 5.5);
        ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return world.player();
                case "world":
                    return world.world();
                case "playerFeet":
                    return new BetterBlockPos(world.player().blockPosition());
                case "playerRotations":
                    return turnedTo;
                case "objectMouseOver":
                    return crosshair;
                case "isLookingAt":
                    return crosshair.getBlockPos().equals(args[0]);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        builder = new BuilderProcess(TestBaritone.with(ctx));
        sneak(true);
    }

    // the player sneaks once its own tick has read the keys
    private void sneak(boolean sneaking) {
        world.player().input = new ClientInput() {{
            keyPresses = new Input(false, false, false, false, false, sneaking, false);
        }};
    }

    // placeable is what we carry, the way it would be placed with the camera as it is
    private void start(ISchematic schematic, Item item, BlockState placeable) {
        world.player().getInventory().setItem(0, new ItemStack(item, 64));
        TestBaritone.set(BuilderProcess.class, builder, "schematic", schematic);
        TestBaritone.set(BuilderProcess.class, builder, "origin", new Vec3i(PLACE.getX(), PLACE.getY(), PLACE.getZ()));
        TestBaritone.set(BuilderProcess.class, builder, "approxPlaceable", Collections.singletonList(placeable));
    }

    private static ISchematic fill(Block block) {
        return new FillSchematic(1, 1, 1, new BlockOptionalMeta(block));
    }

    private static ISchematic file(BlockState state) {
        return new StaticSchematic(new BlockState[][][]{{{state}}});
    }

    // on top of the floor
    private static BlockHitResult floor() {
        return new BlockHitResult(new Vec3(5.5, 61, 5.5), Direction.UP, PLACE.below(), false);
    }

    private boolean places(BlockState desired, BlockHitResult click, float yaw) throws Exception {
        Method method = BuilderProcess.class.getDeclaredMethod("hasAnyItemThatWouldPlace", BlockState.class, HitResult.class, Rotation.class, int.class, boolean.class);
        method.setAccessible(true);
        return ((OptionalInt) method.invoke(builder, desired, click, new Rotation(yaw, 30), 9, true)).isPresent();
    }

    /**
     * A furnace faces who places it. The camera looks south, the head turns to where it's placed
     */
    @Test
    public void aFillTakesAFurnaceWhicheverWayItFaces() throws Exception {
        BlockState seen = Blocks.FURNACE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
        start(fill(Blocks.FURNACE), Items.FURNACE, seen);
        for (float yaw : new float[]{0, 90, 180, -90}) {
            assertTrue("looking to " + yaw, places(seen, floor(), yaw));
        }
        assertFalse("another block", places(Blocks.STONE.defaultBlockState(), floor(), 0));
    }

    @Test
    public void aFileStillSaysWhichWay() throws Exception {
        BlockState wanted = Blocks.FURNACE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH);
        start(file(wanted), Items.FURNACE, wanted);
        assertTrue(places(wanted, floor(), 0));
        assertFalse(places(wanted, floor(), 90));
        assertFalse(places(wanted, floor(), 180));
    }

    /**
     * On top of a lower slab, a click makes that one a double slab, and nothing is where it was wanted
     */
    @Test
    public void aFillDoesNotDoubleTheSlabBelow() throws Exception {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState();
        start(fill(Blocks.OAK_SLAB), Items.OAK_SLAB, slab);
        world.set(5, 60, 5, slab);
        assertFalse(places(slab, new BlockHitResult(new Vec3(5.5, 60.5, 5.5), Direction.UP, PLACE.below(), false), 0));
        world.set(5, 60, 5, slab.setValue(SlabBlock.TYPE, SlabType.DOUBLE));
        assertTrue(places(slab, floor(), 0));
    }

    // a click on the wall south of it, that high up on it
    private void lookAtTheWall(double y) {
        crosshair = new BlockHitResult(new Vec3(5.5, 61 + y, 6), Direction.NORTH, PLACE.south(), false);
    }

    /**
     * An upper slab against a wall. On the way there the crosshair is on the lower half of the wall
     */
    @Test
    public void doesNotPlaceTheOtherHalfOfASlab() {
        BlockState wanted = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        start(file(wanted), Items.OAK_SLAB, Blocks.OAK_SLAB.defaultBlockState());
        world.set(5, 61, 6, Blocks.STONE.defaultBlockState());
        BuilderProcess.Placement placement = new BuilderProcess.Placement(0, PLACE.south(), Direction.NORTH, new Rotation(-60, 20));
        turnedTo = new Rotation(-50, 40);
        lookAtTheWall(0.3);
        assertFalse("the lower half", builder.mayClick(placement, wanted));
        lookAtTheWall(0.7);
        assertTrue("the upper half, no need to turn all the way", builder.mayClick(placement, wanted));
        crosshair = floor();
        assertFalse("the floor", builder.mayClick(placement, wanted));
    }

    /**
     * The game says we're not on the ground while we sneak in a vine or on a ladder, with a floor under our feet or not
     */
    @Test
    public void placesFromAVineToo() {
        TestBaritone.set(Entity.class, world.player(), "blockPosition", new BlockPos(3, 61, 5));
        TestBaritone.set(Player.class, world.player(), "abilities", new Abilities());
        TestBaritone.set(Entity.class, world.player(), "onGround", true);
        assertTrue(builder.standsStill());
        TestBaritone.set(Entity.class, world.player(), "onGround", false);
        assertFalse("in the air", builder.standsStill());
        for (Block block : new Block[]{Blocks.VINE, Blocks.LADDER}) {
            world.set(3, 61, 5, block.defaultBlockState());
            sneak(true);
            assertTrue(block + ", holding on", builder.standsStill());
            sneak(false);
            assertFalse(block + ", sliding down", builder.standsStill());
        }
    }

    @Test
    public void doesNotOpenAChest() {
        BlockState wanted = Blocks.STONE.defaultBlockState();
        start(file(wanted), Items.STONE, wanted);
        world.set(5, 61, 6, Blocks.CHEST.defaultBlockState());
        turnedTo = new Rotation(-60, 20);
        lookAtTheWall(0.5);
        for (Rotation rot : new Rotation[]{turnedTo, new Rotation(-50, 20)}) {
            BuilderProcess.Placement placement = new BuilderProcess.Placement(0, PLACE.south(), Direction.NORTH, rot);
            sneak(false);
            assertFalse("that opens it", builder.mayClick(placement, wanted));
            sneak(true);
            assertTrue(builder.mayClick(placement, wanted));
        }
    }

    @Test
    public void doesNotPlaceAFurnaceTheWrongWay() {
        BlockState wanted = Blocks.FURNACE.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.WEST);
        start(file(wanted), Items.FURNACE, wanted);
        BuilderProcess.Placement placement = new BuilderProcess.Placement(0, PLACE.below(), Direction.UP, new Rotation(-90, 40));
        crosshair = floor();
        turnedTo = new Rotation(-30, 40);
        assertFalse("it would face north", builder.mayClick(placement, wanted));
        turnedTo = new Rotation(-60, 40);
        assertTrue("west", builder.mayClick(placement, wanted));
    }

    /**
     * The game puts the pose that the item has into the block, whatever the block itself says it would be
     */
    @Test
    public void aStatueKeepsThePoseItWasFoundIn() throws Exception {
        Block statue = BlockUtils.stringToBlockRequired("copper_golem_statue");
        BlockState standing = statue.defaultBlockState();
        BlockState star = standing.setValue(CopperGolemStatueBlock.POSE, CopperGolemStatueBlock.Pose.STAR);
        for (CopperGolemStatueBlock.Pose pose : CopperGolemStatueBlock.Pose.values()) {
            for (BlockState wanted : new BlockState[]{star, standing}) {
                start(file(wanted), statue.asItem(), wanted);
                ItemStack stack = new ItemStack(statue.asItem());
                stack.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(CopperGolemStatueBlock.POSE, pose));
                world.player().getInventory().setItem(0, stack);
                assertEquals(pose.toString(), pose == wanted.getValue(CopperGolemStatueBlock.POSE), places(wanted, floor(), 0));
            }
        }
        assertTrue("worth going there with a star", BuilderProcess.canTurnOutAs(star.setValue(CopperGolemStatueBlock.FACING, Direction.EAST), BlockItemStateProperties.EMPTY.with(CopperGolemStatueBlock.POSE, CopperGolemStatueBlock.Pose.STAR)));
        assertFalse("not with a standing one", BuilderProcess.canTurnOutAs(star, BlockItemStateProperties.EMPTY));
        assertFalse("nor the other way round", BuilderProcess.canTurnOutAs(standing, BlockItemStateProperties.EMPTY.with(CopperGolemStatueBlock.POSE, CopperGolemStatueBlock.Pose.STAR)));
    }
}
