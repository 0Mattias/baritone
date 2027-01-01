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

package baritone.pathing.movement;

import baritone.Baritone;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.pathing.movement.MovementStatus;
import baritone.api.utils.*;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.MovementState.MovementTarget;
import baritone.pathing.precompute.Ternary;
import baritone.utils.BlockStateInterface;
import baritone.utils.ToolSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.PotentSulfurState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static baritone.api.utils.RotationUtils.DEG_TO_RAD_F;
import static baritone.pathing.movement.Movement.HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP;
import static baritone.pathing.precompute.Ternary.*;

/**
 * Static helpers for cost calculation
 *
 * @author leijurv
 */
public interface MovementHelper extends ActionCosts, Helper {

    double STEP_ON_EGGS_COST = 200; // or on a sculk shrieker. a detour of about forty blocks is better

    /**
     * Whether a water bucket does nothing in this dimension, as in the Nether
     */
    static boolean waterEvaporates(Level world) {
        return world.dimensionType().attributes().applyModifier(EnvironmentAttributes.WATER_EVAPORATES, false);
    }

    /**
     * Whether lava flows as far and as fast in this dimension as it does in the Nether
     */
    static boolean lavaIsFast(Level world) {
        return world.dimensionType().attributes().applyModifier(EnvironmentAttributes.FAST_LAVA, false);
    }

    /**
     * Whether a bed blows up in this dimension, as in the Nether and the End
     */
    static boolean bedsExplode(Level world) {
        // the game keeps this rule on the server. the dimension type that a client has never has it in it, so it says that
        // beds are safe everywhere. it does know which type that is, and a server can have more than one nether
        Holder<DimensionType> type = world.dimensionTypeRegistration();
        if (type.is(BuiltinDimensionTypes.NETHER) || type.is(BuiltinDimensionTypes.END)) {
            return true;
        }
        return world.dimensionType().attributes().applyModifier(EnvironmentAttributes.BED_RULE, BedRule.CAN_SLEEP_WHEN_DARK).explodes();
    }

    static boolean avoidBreaking(CalculationContext context, int x, int y, int z, BlockState state) {
        // same as the one below except the "is this block ever ok to break" bit is precomputed instead of a list scan every time
        return !context.bsi.worldBorder.canPlaceAt(x, z)
                || context.precomputedData.neverBreak(context.bsi, state)
                || isTrap(context.bsi, x, y, z, state)
                || avoidAdjacentBreaking(context.bsi, x, y + 1, z, true)
                || avoidAdjacentBreaking(context.bsi, x + 1, y, z, false)
                || avoidAdjacentBreaking(context.bsi, x - 1, y, z, false)
                || avoidAdjacentBreaking(context.bsi, x, y, z + 1, false)
                || avoidAdjacentBreaking(context.bsi, x, y, z - 1, false);
    }

    static boolean avoidBreaking(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        if (!bsi.worldBorder.canPlaceAt(x, z)) {
            return true;
        }
        Block b = state.getBlock();
        return Baritone.settings().blocksToDisallowBreaking.value.contains(b)
                || b == Blocks.ICE // ice becomes water, and water can mess up the path
                || b instanceof InfestedBlock // obvious reasons
                || isArmedTripwire(state)
                || isTrap(bsi, x, y, z, state)
                // call context.get directly with x,y,z. no need to make 5 new BlockPos for no reason
                || avoidAdjacentBreaking(bsi, x, y + 1, z, true)
                || avoidAdjacentBreaking(bsi, x + 1, y, z, false)
                || avoidAdjacentBreaking(bsi, x - 1, y, z, false)
                || avoidAdjacentBreaking(bsi, x, y, z + 1, false)
                || avoidAdjacentBreaking(bsi, x, y, z - 1, false);
    }

    static boolean avoidAdjacentBreaking(BlockStateInterface bsi, int x, int y, int z, boolean directlyAbove) {
        // returns true if you should avoid breaking a block that's adjacent to this one (e.g. lava that will start flowing if you give it a path)
        // this is only called for north, south, east, west, and up. this is NOT called for down.
        // we assume that it's ALWAYS okay to break the block thats ABOVE liquid
        BlockState state = bsi.get0(x, y, z);
        Block block = state.getBlock();
        if (!directlyAbove && isArmedHookOrWire(state)) {
            return true; // what drops out of it lands on the wire
        }
        if (!directlyAbove // it is fine to mine a block that has a falling block directly above, this (the cost of breaking the stacked fallings) is included in cost calculations
                // therefore if directlyAbove is true, we will actually ignore if this is falling
                && block instanceof FallingBlock // obviously, this check is only valid for falling blocks
                && Baritone.settings().avoidUpdatingFallingBlocks.value // and if the setting is enabled
                && FallingBlock.isFree(bsi.get0(x, y - 1, z))) { // and if it would fall (i.e. it's unsupported)
            return true; // dont break a block that is adjacent to unsupported gravel because it can cause really weird stuff
        }
        // only pure liquids for now
        // waterlogged blocks can have closed bottom sides and such
        if (block instanceof LiquidBlock) {
            if (directlyAbove || Baritone.settings().strictLiquidCheck.value) {
                return true;
            }
            int level = state.getValue(LiquidBlock.LEVEL);
            if (level == 0) {
                return true; // source blocks like to flow horizontally
            }
            // everything else will prefer flowing down
            return !(bsi.get0(x, y - 1, z).getBlock() instanceof LiquidBlock); // assume everything is in a static state
        }
        return !state.getFluidState().isEmpty();
    }

    static boolean canWalkThrough(IPlayerContext ctx, BetterBlockPos pos) {
        return canWalkThrough(new BlockStateInterface(ctx), pos.x, pos.y, pos.z);
    }

    static boolean canWalkThrough(BlockStateInterface bsi, int x, int y, int z) {
        return canWalkThrough(bsi, x, y, z, bsi.get0(x, y, z));
    }

    static boolean canWalkThrough(CalculationContext context, int x, int y, int z, BlockState state) {
        return context.precomputedData.canWalkThrough(context.bsi, x, y, z, state);
    }

    static boolean canWalkThrough(CalculationContext context, int x, int y, int z) {
        return context.precomputedData.canWalkThrough(context.bsi, x, y, z, context.get(x, y, z));
    }

    static boolean canWalkThrough(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        Ternary canWalkThrough = canWalkThroughBlockState(state);
        if (canWalkThrough == YES) {
            return true;
        }
        if (canWalkThrough == NO) {
            return false;
        }
        return canWalkThroughPosition(bsi, x, y, z, state);
    }

    /**
     * if a block gets excluded here, it almost certainly needs excluding from fullyPassableBlockState too
     */
    static Ternary canWalkThroughBlockState(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof AirBlock) {
            return YES;
        }
        if (block instanceof BaseFireBlock || block == Blocks.COBWEB || block == Blocks.END_PORTAL || block == Blocks.COCOA || block instanceof AbstractSkullBlock || block == Blocks.BUBBLE_COLUMN || block instanceof ShulkerBoxBlock || block instanceof SlabBlock || block instanceof TrapDoorBlock || block == Blocks.HONEY_BLOCK || block == Blocks.END_ROD || block == Blocks.SWEET_BERRY_BUSH || block == Blocks.POINTED_DRIPSTONE || block instanceof AmethystClusterBlock || block instanceof AzaleaBlock) {
            return NO;
        }
        if (block == Blocks.BIG_DRIPLEAF) {
            return NO;
        }
        if (block == Blocks.POWDER_SNOW) {
            return NO;
        }
        if (Baritone.settings().blocksToAvoid.value.contains(block)) {
            return NO;
        }
        if (block instanceof DoorBlock) {
            return DoorBlock.isWoodenDoor(state) ? YES : NO;
        }
        if (block instanceof FenceGateBlock) {
            return YES;
        }
        if (block instanceof CarpetBlock) {
            return MAYBE;
        }
        if (block instanceof SnowLayerBlock) {
            // snow layers cached as the top layer of a packed chunk have no metadata, we can't make a decision based on their depth here
            // it would otherwise make long distance pathing through snowy biomes impossible
            return MAYBE;
        }
        FluidState fluidState = state.getFluidState();
        if (!fluidState.isEmpty()) {
            if (fluidState.getType().getAmount(fluidState) != 8 || isWaterloggedObstacle(state)) {
                return NO;
            } else {
                return MAYBE;
            }
        }
        if (block instanceof CauldronBlock) {
            return NO;
        }
        if (isLowObstacle(block) || block instanceof BasePressurePlateBlock) {
            return MAYBE;
        }
        if (state.isPathfindable(PathComputationType.LAND)) {
            return YES;
        } else {
            return NO;
        }
    }

    /**
     * Higher than a carpet, so we step onto it instead of walking through it
     */
    static boolean isLowObstacle(Block block) {
        return block instanceof CandleBlock || block == Blocks.DAYLIGHT_DETECTOR || isBetterNotSteppedOn(block);
    }

    /**
     * Low enough to step on, but that calls the warden, or breaks the eggs. So we go around, or dig it up. Where we may
     * not break it we do step on it when there's no other way, or a single one would close a passage
     */
    static boolean isBetterNotSteppedOn(Block block) {
        return block == Blocks.SCULK_SHRIEKER || block == Blocks.TURTLE_EGG;
    }

    private static boolean mayBreak(Block block) {
        return (Baritone.settings().allowBreak.value || Baritone.settings().allowBreakAnyway.value.contains(block))
                && !Baritone.settings().blocksToDisallowBreaking.value.contains(block);
    }

    /**
     * Standing on a low obstacle takes a ceiling three high, also at the place next to it where we come from or go to
     */
    static boolean isTooLowToStepUp(BlockStateInterface bsi, int x, int y, int z) {
        return canWalkThroughBlockState(bsi.get0(x, y + 1, z)) != NO && canWalkThroughBlockState(bsi.get0(x, y + 2, z)) == NO;
    }

    /**
     * Whether there's a low obstacle here that we could stand on, but not on the way to or from a place next to it, like
     * a doorway. That is only known when we know the way, so canWalkThrough says yes to it
     */
    private static boolean isInTheWay(BlockStateInterface bsi, int x, int y, int z, BlockState state, int nextX, int nextZ) {
        return isLowObstacle(state.getBlock()) && isTooLowToStepUp(bsi, nextX, y, nextZ) && canWalkThrough(bsi, x, y, z, state);
    }

    /**
     * What it takes to break the low obstacles that are in the way of a step to a neighbouring block, one up or down at
     * most. Those that we can't stand on at all aren't in here
     */
    static double costOfLowObstacles(CalculationContext context, int x, int y, int z, int destX, int destY, int destZ) {
        double cost = 0;
        if (y >= destY) {
            BlockState src = context.get(x, y, z);
            if (isInTheWay(context.bsi, x, y, z, src, destX, destZ)) {
                cost += costOfBreaking(context, x, y, z, src, false);
            }
        }
        if (destY >= y) {
            BlockState dest = context.get(destX, destY, destZ);
            if (isInTheWay(context.bsi, destX, destY, destZ, dest, x, z)) {
                cost += costOfBreaking(context, destX, destY, destZ, dest, false);
            }
        }
        return cost;
    }

    /**
     * The low obstacles that costOfLowObstacles is about
     */
    static List<BetterBlockPos> lowObstaclesInTheWay(BlockStateInterface bsi, BetterBlockPos src, BetterBlockPos dest) {
        if (Math.abs(src.x - dest.x) + Math.abs(src.z - dest.z) != 1 || Math.abs(src.y - dest.y) > 1) {
            return Collections.emptyList();
        }
        List<BetterBlockPos> result = new ArrayList<>(2);
        if (src.y >= dest.y && isInTheWay(bsi, src.x, src.y, src.z, bsi.get0(src.x, src.y, src.z), dest.x, dest.z)) {
            result.add(src);
        }
        if (dest.y >= src.y && isInTheWay(bsi, dest.x, dest.y, dest.z, bsi.get0(dest.x, dest.y, dest.z), src.x, src.z)) {
            result.add(dest);
        }
        return result;
    }

    /**
     * What we stand in and can't jump out of, the one at our head first since we don't see past that. A jump in powder snow
     * goes 0.6 blocks up and in a cobweb nowhere, so without this we hop on the spot until we've frozen to death
     */
    static List<BetterBlockPos> whatHoldsUsDown(BlockStateInterface bsi, BetterBlockPos src, BetterBlockPos dest) {
        if (dest.y <= src.y && Math.max(Math.abs(src.x - dest.x), Math.abs(src.z - dest.z)) <= 1 || !Baritone.settings().allowBreak.value) {
            return Collections.emptyList(); // no jump
        }
        List<BetterBlockPos> result = new ArrayList<>(2);
        for (BetterBlockPos pos : new BetterBlockPos[]{src.above(), src}) {
            BlockState state = bsi.get0(pos.x, pos.y, pos.z);
            if ((state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB) || state.is(Blocks.SWEET_BERRY_BUSH)) && !avoidBreaking(bsi, pos.x, pos.y, pos.z, state)) {
                result.add(pos);
            }
        }
        return result;
    }

    /**
     * What it takes to break that
     */
    static double costOfGettingLoose(CalculationContext context, BlockStateInterface bsi, BetterBlockPos src, BetterBlockPos dest) {
        double cost = 0;
        for (BetterBlockPos pos : whatHoldsUsDown(bsi, src, dest)) {
            cost += getMiningDurationTicks(context, pos.x, pos.y, pos.z, false);
        }
        return cost < COST_INF ? cost : 0;
    }

    /**
     * Whether it lies on water, where canWalkThrough says yes to it. We walk over it, but from below it's in the way
     */
    static boolean isLidOnWater(Block block) {
        return block == Blocks.LILY_PAD || block instanceof CarpetBlock;
    }

    /**
     * What it takes to get such a lid off the water that we swim up in
     */
    static double costOfLid(CalculationContext context, int x, int y, int z, BlockState lid) {
        return costOfBreaking(context, x, y, z, lid, false);
    }

    /**
     * The lid that costOfLid is about, on a way that leads up from src
     */
    static List<BetterBlockPos> lidAbove(BlockStateInterface bsi, BetterBlockPos src, BetterBlockPos dest) {
        BetterBlockPos lid = src.above(2);
        if (dest.y <= src.y || !isLidOnWater(bsi.get0(lid.x, lid.y, lid.z).getBlock())
                || !isWater(bsi.get0(src.x, src.y, src.z)) || !isWater(bsi.get0(src.x, src.y + 1, src.z))) {
            return Collections.emptyList();
        }
        return Collections.singletonList(lid);
    }

    /**
     * Whether this is a pressure plate with TNT at it, as in the chest room of a desert pyramid. It gives power to whatever
     * is beside it and to whatever touches the block that it stands on. Breaking it wouldn't set it off, but whoever comes running to do that ends up on it
     */
    static boolean isTrap(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        if (!(state.getBlock() instanceof BasePressurePlateBlock)) {
            return false;
        }
        for (Direction side : Direction.values()) {
            if (bsi.get0(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ()).getBlock() == Blocks.TNT
                    || bsi.get0(x + side.getStepX(), y - 1 + side.getStepY(), z + side.getStepZ()).getBlock() == Blocks.TNT) {
                return true;
            }
        }
        return false;
    }

    static boolean canWalkThroughPosition(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        Block block = state.getBlock();

        if (block instanceof CarpetBlock) {
            return canWalkOn(bsi, x, y - 1, z);
        }

        if (block instanceof SnowLayerBlock) {
            // if they're cached as a top block, we don't know their metadata
            // default to true (mostly because it would otherwise make long distance pathing through snowy biomes impossible)
            if (!bsi.worldContainsLoadedChunk(x, z)) {
                return true;
            }
            // the check in BlockSnow.isPassable is layers < 5
            // while actually, we want < 3 because 3 or greater makes it impassable in a 2 high ceiling
            if (state.getValue(SnowLayerBlock.LAYERS) >= 3) {
                return false;
            }
            // ok, it's low enough we could walk through it, but is it supported?
            return canWalkOn(bsi, x, y - 1, z);
        }

        FluidState fluidState = state.getFluidState();
        if (!fluidState.isEmpty()) {
            if (isFlowing(x, y, z, state, bsi)) {
                return false;
            }
            // Everything after this point has to be a special case as it relies on the water not being flowing, which means a special case is needed.
            if (Baritone.settings().assumeWalkOnWater.value) {
                return false;
            }

            BlockState up = bsi.get0(x, y + 1, z);
            if (!up.getFluidState().isEmpty() || up.getBlock() instanceof LilyPadBlock) {
                return false;
            }
            return fluidState.getType() instanceof WaterFluid && !isOverGeyser(bsi, x, y, z);
        }

        if (isLowObstacle(block)) {
            return !(isBetterNotSteppedOn(block) && mayBreak(block))
                    && canWalkOn(bsi, x, y - 1, z)
                    && canWalkThroughBlockState(bsi.get0(x, y + 2, z)) != NO;
        }

        if (isTrap(bsi, x, y, z, state)) {
            return false;
        }

        return state.isPathfindable(PathComputationType.LAND);
    }

    /**
     * Whether the water here is part of a geyser, which now and then throws whoever is in it up to twenty blocks into the
     * air. That's potent sulfur with magma or lava below it, and up to four blocks of water on top
     */
    private static boolean isOverGeyser(BlockStateInterface bsi, int x, int y, int z) {
        for (int below = 1; below <= 4; below++) {
            BlockState state = bsi.get0(x, y - below, z);
            if (state.getBlock() == Blocks.POTENT_SULFUR) {
                PotentSulfurState sulfur = state.getValue(BlockStateProperties.POTENT_SULFUR_STATE);
                return sulfur != PotentSulfurState.DRY && sulfur != PotentSulfurState.WET;
            }
            if (state.getFluidState().isEmpty()) {
                return false;
            }
        }
        return false;
    }

    /**
     * stricter than canWalkThroughBlockState, so check there before adding or removing anything here
     */
    static Ternary fullyPassableBlockState(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof AirBlock) { // early return for most common case
            return YES;
        }
        // exceptions - blocks that are isPassable true, but we can't actually jump through
        if (block instanceof BaseFireBlock
                || block == Blocks.TRIPWIRE
                || block == Blocks.COBWEB
                || isClimbable(block)
                || block == Blocks.CAVE_VINES
                || block == Blocks.CAVE_VINES_PLANT
                || block == Blocks.COCOA
                || block == Blocks.SCAFFOLDING
                || block instanceof AzaleaBlock
                || block instanceof DoorBlock
                || block instanceof FenceGateBlock
                || block instanceof SnowLayerBlock
                || !state.getFluidState().isEmpty()
                || block instanceof TrapDoorBlock
                || block instanceof EndPortalBlock
                || block instanceof SkullBlock
                || block == Blocks.HONEY_BLOCK
                || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.BIG_DRIPLEAF
                || block == Blocks.POWDER_SNOW
                || block instanceof AmethystClusterBlock
                || block instanceof ShulkerBoxBlock) {
            return NO;
        }
        // door, fence gate, liquid, trapdoor have been accounted for, nothing else uses the world or pos parameters
        // at least in 1.12.2 vanilla, that is.....
        // and what we don't walk through, or only in some places, we don't jump through either. except carpets, those are no obstacle
        Ternary canWalkThrough = canWalkThroughBlockState(state);
        if (canWalkThrough == MAYBE && block instanceof BasePressurePlateBlock) {
            return MAYBE; // not when it's a trap
        }
        return canWalkThrough == YES || canWalkThrough == MAYBE && block instanceof CarpetBlock ? YES : NO;
    }

    /**
     * canWalkThrough but also won't impede movement at all. so not including doors or fence gates (we'd have to right click),
     * not including water, and not including ladders or vines or cobwebs (they slow us down)
     */
    static boolean fullyPassable(CalculationContext context, int x, int y, int z) {
        return fullyPassable(context, x, y, z, context.get(x, y, z));
    }

    static boolean fullyPassable(CalculationContext context, int x, int y, int z, BlockState state) {
        return context.precomputedData.fullyPassable(context.bsi, x, y, z, state);
    }

    static boolean fullyPassable(IPlayerContext ctx, BlockPos pos) {
        BlockState state = ctx.world().getBlockState(pos);
        Ternary fullyPassable = fullyPassableBlockState(state);
        if (fullyPassable == YES) {
            return true;
        }
        if (fullyPassable == NO) {
            return false;
        }
        return state.isPathfindable(PathComputationType.LAND);
    }

    /**
     * params retained for backwards compatibility
     */
    static boolean fullyPassablePosition(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        return state.isPathfindable(PathComputationType.LAND) && !isTrap(bsi, x, y, z, state);
    }

    static boolean isReplaceable(int x, int y, int z, BlockState state, BlockStateInterface bsi) {
        // for MovementTraverse and MovementAscend
        // block double plant defaults to true when the block doesn't match, so don't need to check that case
        // all other overrides just return true or false
        // the only case to deal with is snow
        /*
         *  public boolean isReplaceable(IBlockAccess worldIn, BlockPos pos)
         *     {
         *         return ((Integer)worldIn.getBlockState(pos).getValue(LAYERS)).intValue() == 1;
         *     }
         */
        Block block = state.getBlock();
        if (block instanceof AirBlock) {
            // early return for common cases hehe
            return true;
        }
        if (block instanceof SnowLayerBlock) {
            // as before, default to true (mostly because it would otherwise make long distance pathing through snowy biomes impossible)
            if (!bsi.worldContainsLoadedChunk(x, z)) {
                return true;
            }
            return state.getValue(SnowLayerBlock.LAYERS) == 1;
        }
        if (block == Blocks.LARGE_FERN || block == Blocks.TALL_GRASS) {
            return true;
        }
        return state.canBeReplaced();
    }

    static boolean isDoorPassable(BlockState state, Direction side) {
        boolean open = state.getValue(DoorBlock.OPEN);
        Direction closedFacing = state.getValue(HorizontalDirectionalBlock.FACING);
        Direction openFacing = state.getValue(DoorBlock.HINGE) == DoorHingeSide.LEFT
                ? closedFacing.getClockWise()
                : closedFacing.getCounterClockWise();

        return side != (open ? openFacing : closedFacing);
    }

    static boolean isGatePassable(IPlayerContext ctx, BlockPos gatePos, BlockPos playerPos) {
        if (playerPos.equals(gatePos)) {
            return false;
        }

        BlockState state = BlockStateInterface.get(ctx, gatePos);
        if (!(state.getBlock() instanceof FenceGateBlock)) {
            return true;
        }

        return state.getValue(FenceGateBlock.OPEN);
    }

    /**
     * Part of a trap: walking into it sets that off, and so does breaking it
     */
    static boolean isArmedTripwire(BlockState state) {
        return state.getBlock() == Blocks.TRIPWIRE && state.getValue(TripWireBlock.ATTACHED);
    }

    static boolean isArmedHookOrWire(BlockState state) {
        return isArmedTripwire(state) || state.getBlock() == Blocks.TRIPWIRE_HOOK && state.getValue(TripWireHookBlock.ATTACHED);
    }

    /**
     * Whether it's sand or the like with nothing to lie on, so nobody can stand on it there
     */
    static boolean fallsAway(BlockState state, BlockState below) {
        return state.getBlock() instanceof FallingBlock && FallingBlock.isFree(below);
    }

    static boolean avoidWalkingInto(BlockState state) {
        Block block = state.getBlock();
        return !state.getFluidState().isEmpty()
                || (block == Blocks.MAGMA_BLOCK && !Baritone.settings().allowWalkOnMagmaBlocks.value)
                || block == Blocks.CACTUS
                || block == Blocks.SWEET_BERRY_BUSH
                || block instanceof BaseFireBlock
                || block == Blocks.END_PORTAL
                || block == Blocks.COBWEB
                || block == Blocks.SCULK_SHRIEKER
                || isArmedTripwire(state)
                || block == Blocks.BUBBLE_COLUMN;
    }

    /**
     * Can I walk on this block without anything weird happening like me falling
     * through? Includes water because we know that we automatically jump on
     * water
     * <p>
     * If changing something in this function remember to also change it in precomputed data
     *
     * @param bsi   Block state provider
     * @param x     The block's x position
     * @param y     The block's y position
     * @param z     The block's z position
     * @param state The state of the block at the specified location
     * @return Whether or not the specified block can be walked on
     */
    static boolean canWalkOn(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        Ternary canWalkOn = canWalkOnBlockState(state);
        if (canWalkOn == YES) {
            return true;
        }
        if (canWalkOn == NO) {
            return false;
        }
        return canWalkOnPosition(bsi, x, y, z, state);
    }

    static Ternary canWalkOnBlockState(BlockState state) {
        Block block = state.getBlock();
        if (isBlockNormalCube(state) && (block != Blocks.MAGMA_BLOCK || Baritone.settings().allowWalkOnMagmaBlocks.value) && block != Blocks.BUBBLE_COLUMN && block != Blocks.HONEY_BLOCK) {
            return YES;
        }
        if (block instanceof AzaleaBlock) {
            return YES;
        }
        if (block == Blocks.SCAFFOLDING) {
            return YES; // we can walk through it too, but only go down through it by sneaking
        }
        if (block == Blocks.LADDER || (isClimbable(block) && Baritone.settings().allowVines.value)) { // TODO reconsider this
            return YES;
        }
        if (block == Blocks.FARMLAND || block == Blocks.DIRT_PATH || block == Blocks.SOUL_SAND || block == Blocks.MUD) {
            return YES;
        }
        if (block == Blocks.ENDER_CHEST || block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block instanceof CopperChestBlock) {
            return YES;
        }
        if (block == Blocks.GLASS || block instanceof StainedGlassBlock) {
            return YES;
        }
        if (block instanceof StairBlock) {
            return YES;
        }
        if (isWater(state) && !isWaterloggedSolidTop(state)) {
            return MAYBE;
        }
        if (MovementHelper.isLava(state) && Baritone.settings().assumeWalkOnLava.value) {
            return MAYBE;
        }
        if (block instanceof SlabBlock) {
            if (!Baritone.settings().allowWalkOnBottomSlab.value) {
                if (state.getValue(SlabBlock.TYPE) != SlabType.BOTTOM) {
                    return YES;
                }
                return NO;
            }
            return YES;
        }
        return NO;
    }

    static boolean canWalkOnPosition(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        Block block = state.getBlock();
        if (isWater(state)) {
            // since this is called literally millions of times per second, the benefit of not allocating millions of useless "pos.up()"
            // BlockPos s that we'd just garbage collect immediately is actually noticeable. I don't even think its a decrease in readability
            BlockState upState = bsi.get0(x, y + 1, z);
            Block up = upState.getBlock();
            if (up == Blocks.LILY_PAD || up instanceof CarpetBlock) {
                return true;
            }
            if (MovementHelper.isFlowing(x, y, z, state, bsi) || upState.getFluidState().getType() == Fluids.FLOWING_WATER) {
                // the only scenario in which we can walk on flowing water is if it's under still water with jesus off
                return isWater(upState) && !Baritone.settings().assumeWalkOnWater.value;
            }
            // if assumeWalkOnWater is on, we can only walk on water if there isn't water above it
            // if assumeWalkOnWater is off, we can only walk on water if there is water above it
            return isWater(upState) ^ Baritone.settings().assumeWalkOnWater.value;
        }

        if (MovementHelper.isLava(state) && !MovementHelper.isFlowing(x, y, z, state, bsi) && Baritone.settings().assumeWalkOnLava.value) { // if we get here it means that assumeWalkOnLava must be true, so put it last
            return true;
        }

        return false; // If we don't recognise it then we want to just return false to be safe.
    }

    static boolean canWalkOn(CalculationContext context, int x, int y, int z, BlockState state) {
        return context.precomputedData.canWalkOn(context.bsi, x, y, z, state);
    }

    static boolean canWalkOn(CalculationContext context, int x, int y, int z) {
        return canWalkOn(context, x, y, z, context.get(x, y, z));
    }

    static boolean canWalkOn(IPlayerContext ctx, BetterBlockPos pos, BlockState state) {
        return canWalkOn(new BlockStateInterface(ctx), pos.x, pos.y, pos.z, state);
    }

    static boolean canWalkOn(IPlayerContext ctx, BlockPos pos) {
        return canWalkOn(new BlockStateInterface(ctx), pos.getX(), pos.getY(), pos.getZ());
    }

    static boolean canWalkOn(IPlayerContext ctx, BetterBlockPos pos) {
        return canWalkOn(new BlockStateInterface(ctx), pos.x, pos.y, pos.z);
    }

    static boolean canWalkOn(BlockStateInterface bsi, int x, int y, int z) {
        return canWalkOn(bsi, x, y, z, bsi.get0(x, y, z));
    }

    static boolean hasFrostWalker(IPlayerContext ctx) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemEnchantments itemEnchantments = ctx
                .player()
                .getItemBySlot(slot)
                .getEnchantments();
            for (Holder<Enchantment> enchant : itemEnchantments.keySet()) {
                if (enchant.is(Enchantments.FROST_WALKER) && enchant.value().matchingSlot(slot)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean canUseFrostWalker(CalculationContext context, BlockState state) {
        return context.frostWalker != 0
                && state == FrostedIceBlock.meltsInto()
                && state.getValue(LiquidBlock.LEVEL) == 0;
    }

    static boolean canUseFrostWalker(IPlayerContext ctx, BlockPos pos) {
        boolean hasFrostWalker = hasFrostWalker(ctx);
        BlockState state = BlockStateInterface.get(ctx, pos);
        return hasFrostWalker
                && state == FrostedIceBlock.meltsInto()
                && state.getValue(LiquidBlock.LEVEL) == 0;
    }

    /**
     * If movements make us stand/walk on this block, will it have a top to walk on?
     */
    static boolean mustBeSolidToWalkOn(CalculationContext context, int x, int y, int z, BlockState state) {
        Block block = state.getBlock();
        if (isClimbable(block)) {
            return false;
        }
        if (!state.getFluidState().isEmpty()) {
            // used for frostwalker so only includes blocks where we are still on ground when leaving them to any side
            if (block instanceof SlabBlock) {
                if (state.getValue(SlabBlock.TYPE) != SlabType.BOTTOM) {
                    return true;
                }
            } else if (block instanceof StairBlock) {
                if (state.getValue(StairBlock.HALF) == Half.TOP) {
                    return true;
                }
                StairsShape shape = state.getValue(StairBlock.SHAPE);
                if (shape == StairsShape.INNER_LEFT || shape == StairsShape.INNER_RIGHT) {
                    return true;
                }
            } else if (block instanceof TrapDoorBlock) {
                if (!state.getValue(TrapDoorBlock.OPEN) && state.getValue(TrapDoorBlock.HALF) == Half.TOP) {
                    return true;
                }
            } else if (block == Blocks.SCAFFOLDING) {
                return true;
            } else if (block instanceof LeavesBlock) {
                return true;
            }
            if (context.assumeWalkOnWater) {
                return false;
            }
            Block blockAbove = context.getBlock(x, y + 1, z);
            if (blockAbove instanceof LiquidBlock) {
                return false;
            }
        }
        return true;
    }

    static boolean canPlaceAgainst(BlockStateInterface bsi, int x, int y, int z) {
        return canPlaceAgainst(bsi, x, y, z, bsi.get0(x, y, z));
    }

    static boolean canPlaceAgainst(CalculationContext context, int x, int y, int z) {
        return canPlaceAgainst(context, x, y, z, context.get(x, y, z));
    }

    static boolean canPlaceAgainst(CalculationContext context, int x, int y, int z, BlockState state) {
        // precomputed version of the one below. ascend asks this five times per direction, mostly about air
        return context.bsi.worldBorder.canPlaceAt(x, z) && context.precomputedData.canPlaceAgainst(context.bsi, state);
    }

    static boolean canPlaceAgainst(BlockStateInterface bsi, BlockPos pos) {
        return canPlaceAgainst(bsi, pos.getX(), pos.getY(), pos.getZ());
    }

    static boolean canPlaceAgainst(IPlayerContext ctx, BlockPos pos) {
        return canPlaceAgainst(new BlockStateInterface(ctx), pos);
    }

    static boolean canPlaceAgainst(BlockStateInterface bsi, int x, int y, int z, BlockState state) {
        if (!bsi.worldBorder.canPlaceAt(x, z)) {
            return false;
        }
        // can we look at the center of a side face of this block and likely be able to place?
        // (thats how this check is used)
        // therefore dont include weird things that we technically could place against (like carpet) but practically can't
        return isBlockNormalCube(state) || state.getBlock() == Blocks.GLASS || state.getBlock() instanceof StainedGlassBlock;
    }

    /**
     * Can we climb up this block by pressing space while inside it?
     * Also doubles as "If I start a movement on this, can weird things happen?"
     * because movements can end/start on these blocks despite them not being canWalkOn.
     */
    static boolean isClimbable(Block block) {
        return block == Blocks.LADDER
            || block == Blocks.VINE
            || block == Blocks.WEEPING_VINES
            || block == Blocks.WEEPING_VINES_PLANT
            || block == Blocks.TWISTING_VINES
            || block == Blocks.TWISTING_VINES_PLANT;
    }

    static double getMiningDurationTicks(CalculationContext context, int x, int y, int z, boolean includeFalling) {
        return getMiningDurationTicks(context, x, y, z, context.get(x, y, z), includeFalling);
    }

    static double getMiningDurationTicks(CalculationContext context, int x, int y, int z, BlockState state, boolean includeFalling) {
        if (context.precomputedData.alwaysWalkThrough(state)) {
            // a third of what gets asked about is air. there is nothing to mine, so nothing to look up or to remember,
            // and the table keeps its room for the blocks that take some working out
            return 0;
        }
        long[] keys = includeFalling ? context.miningKeysFalling : context.miningKeys;
        if (keys == null || context.miningOwner != Thread.currentThread()) {
            return getMiningDurationTicks0(context, x, y, z, state, includeFalling);
        }
        // y is shifted so it's never negative, which means the all ones key would need y=4095. no
        long key = ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | ((y - context.minY) & 0xFFF);
        // same layout as the block cache: what gets mined is a tower too
        int slot = BlockStateInterface.columnSlot(key, CalculationContext.MINING_CACHE_BITS);
        double[] vals = includeFalling ? context.miningValsFalling : context.miningVals;
        if (keys[slot] == key) {
            return vals[slot];
        }
        double result = getMiningDurationTicks0(context, x, y, z, state, includeFalling);
        keys[slot] = key;
        vals[slot] = result;
        return result;
    }

    static double getMiningDurationTicks0(CalculationContext context, int x, int y, int z, BlockState state, boolean includeFalling) {
        if (!canWalkThrough(context, x, y, z, state)) {
            return costOfBreaking(context, x, y, z, state, includeFalling);
        }
        if (isBetterNotSteppedOn(state.getBlock())) {
            return STEP_ON_EGGS_COST;
        }
        return 0; // we won't actually mine it, so don't check fallings above
    }

    private static double costOfBreaking(CalculationContext context, int x, int y, int z, BlockState state, boolean includeFalling) {
        if (!state.getFluidState().isEmpty()) {
            return COST_INF;
        }
        double mult = context.breakCostMultiplierAt(x, y, z, state);
        if (mult >= COST_INF) {
            return COST_INF;
        }
        if (avoidBreaking(context, x, y, z, state)) {
            return COST_INF;
        }
        double strVsBlock = context.toolSet.getStrVsBlock(state);
        if (strVsBlock <= 0) {
            return COST_INF;
        }
        double result = context.ticksPerDig / strVsBlock;
        result += context.breakBlockAdditionalCost;
        result *= mult;
        if (includeFalling) {
            BlockState above = context.get(x, y + 1, z);
            if (above.getBlock() instanceof FallingBlock) {
                result += getMiningDurationTicks(context, x, y + 1, z, above, true);
            }
        }
        return result;
    }

    static boolean isBottomSlab(BlockState state) {
        return state.getBlock() instanceof SlabBlock
                && state.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
    }

    /**
     * Whether there's a bit too much to step up onto between us and what lies there, like from a slab onto two layers of
     * snow or a repeater. We're at the same block all the while, so no movement thinks of a jump
     */
    static boolean mustJumpOnto(IPlayerContext ctx, BlockPos pos) {
        if (!ctx.player().onGround() || Baritone.settings().assumeStep.value) {
            return false;
        }
        Vec3 at = ctx.player().position();
        if (Math.max(Math.abs(pos.getX() + 0.5D - at.x), Math.abs(pos.getZ() + 0.5D - at.z)) > 1.2D) {
            return false; // we'd be down again before we're there
        }
        VoxelShape shape = ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos);
        // an open door is as high as the block, but we walk past it
        return at.y < pos.getY() && !shape.isEmpty() && shape.max(Direction.Axis.Y) < 1 && pos.getY() + shape.max(Direction.Axis.Y) - at.y > 0.6D;
    }

    /**
     * AutoTool for a specific block
     *
     * @param ctx The player context
     * @param b   the blockstate to mine
     */
    static void switchToBestToolFor(IPlayerContext ctx, BlockState b) {
        switchToBestToolFor(ctx, b, new ToolSet(ctx.player()), BaritoneAPI.getSettings().preferSilkTouch.value);
    }

    /**
     * AutoTool for a specific block with precomputed ToolSet data
     *
     * @param ctx The player context
     * @param b   the blockstate to mine
     * @param ts  previously calculated ToolSet
     */
    static void switchToBestToolFor(IPlayerContext ctx, BlockState b, ToolSet ts, boolean preferSilkTouch) {
        if (Baritone.settings().autoTool.value && !Baritone.settings().assumeExternalAutoTool.value) {
            ctx.player().getInventory().setSelectedSlot(ts.getBestSlot(b.getBlock(), preferSilkTouch));
        }
    }

    /**
     * In the End it looks at the ground when it walks, because an enderman that it looks in the eye comes after it
     */
    private static float pitchToWalk(final IPlayerContext ctx) {
        final float pitch = ctx.playerRotations().getPitch();
        return ctx.world().dimension() == net.minecraft.world.level.Level.END ? Math.max(pitch, 50) : pitch;
    }

    static void moveTowards(IPlayerContext ctx, MovementState state, BlockPos pos) {
        state.setTarget(new MovementTarget(
                RotationUtils.calcRotationFromVec3d(ctx.playerHead(),
                        VecUtils.getBlockPosCenter(pos),
                        ctx.playerRotations()).withPitch(pitchToWalk(ctx)),
                false
        )).setInput(Input.MOVE_FORWARD, true);
    }

    static void moveTowardsWithoutRotation(IPlayerContext ctx, MovementState state, float idealYaw) {
        moveTowardsWithoutRotation(state, ctx.playerRotations().getYaw(), idealYaw);
    }

    static void moveTowardsWithoutRotation(MovementState state, float yaw, float idealYaw) {
        MovementOption.getOptions(
                Mth.sin(yaw * DEG_TO_RAD_F),
                Mth.cos(yaw * DEG_TO_RAD_F),
                Baritone.settings().allowSprint.value
        ).min(Comparator.comparing(option -> option.distanceToSq(
                Mth.sin(idealYaw * DEG_TO_RAD_F),
                Mth.cos(idealYaw * DEG_TO_RAD_F)
        ))).ifPresent(selection -> selection.setInputs(state));
    }

    static void moveTowardsWithoutRotation(IPlayerContext ctx, MovementState state, BlockPos dest) {
        float idealYaw = RotationUtils.calcRotationFromVec3d(
                ctx.playerHead(),
                VecUtils.getBlockPosCenter(dest),
                ctx.playerRotations()
        ).getYaw();
        moveTowardsWithoutRotation(ctx, state, idealYaw);
    }

    static void moveTowardsWithSlightRotation(IPlayerContext ctx, MovementState state, BlockPos dest) {
        float idealYaw = RotationUtils.calcRotationFromVec3d(
                ctx.playerHead(),
                VecUtils.getBlockPosCenter(dest),
                ctx.playerRotations()
        ).getYaw();
        float distance = Rotation.yawDistanceFromOffset(ctx.playerRotations().getYaw(), idealYaw) % 45f;
        float newYaw = distance > 0f ?
                distance > 22.5f ? distance - 45f : distance :
                distance < -22.5f ? distance + 45f : distance;
        state.setTarget(new MovementTarget(new Rotation(
                ctx.playerRotations().getYaw() - newYaw,
                ctx.playerRotations().getPitch()
        ), true));
        moveTowardsWithoutRotation(ctx, state, idealYaw);
    }

    /**
     * Returns whether or not the specified block is
     * water, regardless of whether or not it is flowing.
     *
     * @param state The block state
     * @return Whether or not the block is water
     */
    static boolean isWater(BlockState state) {
        Fluid f = state.getFluidState().getType();
        return f == Fluids.WATER || f == Fluids.FLOWING_WATER;
    }

    /**
     * Afloat we go up and down by a tenth of a block and more a tick, and a look that only just hits the block is on the one
     * above or below it on the next one. That starts the breaking over, and a slow one never gets done. So look at the middle
     * of a side of it, from where the eyes are going to be
     */
    static Optional<Rotation> aimAfloat(IPlayerContext ctx, BlockPos pos) {
        if (ctx.player().onGround() || !isWater(ctx, ctx.playerFeet()) && !isWater(ctx, ctx.playerFeet().below())) {
            return Optional.empty();
        }
        VoxelShape shape = BlockStateInterface.get(ctx, pos).getShape(ctx.world(), pos);
        if (shape.isEmpty()) {
            return Optional.empty();
        }
        Vec3 eyes = ctx.playerHead();
        double west = pos.getX() + shape.min(Direction.Axis.X), east = pos.getX() + shape.max(Direction.Axis.X);
        double north = pos.getZ() + shape.min(Direction.Axis.Z), south = pos.getZ() + shape.max(Direction.Axis.Z);
        double middle = pos.getY() + (shape.min(Direction.Axis.Y) + shape.max(Direction.Axis.Y)) / 2;
        double fromX = Math.max(0, Math.max(west - eyes.x, eyes.x - east));
        double fromZ = Math.max(0, Math.max(north - eyes.z, eyes.z - south));
        Vec3 onX = new Vec3(eyes.x < west ? west : east, middle, (north + south) / 2);
        Vec3 onZ = new Vec3((west + east) / 2, middle, eyes.z < north ? north : south);
        for (boolean x : new boolean[]{fromX >= fromZ, fromX < fromZ}) {
            if ((x ? fromX : fromZ) == 0) {
                continue; // we're above or below it, there's no such side to be seen
            }
            Vec3 side = x ? onX : onZ;
            if (RotationUtils.reachableOffset(ctx, pos, side, ctx.playerController().getBlockReachDistance(), false).isPresent()) {
                return Optional.of(RotationUtils.calcRotationFromVec3d(eyes.add(0, ctx.player().getDeltaMovement().y, 0), side, ctx.playerRotations()));
            }
        }
        return Optional.empty(); // only the top or the bottom of it to be seen, those don't get away from us
    }

    /**
     * Returns whether or not the block at the specified pos is
     * water, regardless of whether or not it is flowing.
     *
     * @param ctx The player context
     * @param bp  The block pos
     * @return Whether or not the block is water
     */
    static boolean isWater(IPlayerContext ctx, BlockPos bp) {
        return isWater(BlockStateInterface.get(ctx, bp));
    }

    /**
     * Returns whether or not the block has water in it but no room for us, such as a waterlogged fence, leaves or
     * stairs. Those are as much in the way as dry ones, and no water to swim in or to break a fall.
     *
     * @param state The block state
     * @return Whether or not the block is a waterlogged block that is in the way
     */
    static boolean isWaterloggedObstacle(BlockState state) {
        return !state.getFluidState().isEmpty() && !(state.getBlock() instanceof LiquidBlock) && !state.isPathfindable(PathComputationType.LAND)
                && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).max(Direction.Axis.Y) > 0.6; // the step height
    }

    /**
     * Returns whether or not the block is waterlogged with a full, sturdy top face, such as a top slab. Its water
     * stays below the feet of anything standing on it, so it is a floor like its dry form, not water to swim in
     * or to break a fall.
     *
     * @param state The block state
     * @return Whether or not the block is a waterlogged block with a solid top
     */
    static boolean isWaterloggedSolidTop(BlockState state) {
        return state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)
                && state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
    }

    /**
     * Returns whether a water bucket used on the top of a block puts the water above it, which is what breaks a fall
     *
     * @param state The state of the block to land on
     * @return Whether or not the water ends up above the block
     */
    static boolean canPourWaterOnto(BlockState state) {
        Block block = state.getBlock();
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && !(block instanceof SlabBlock && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE)) {
            return false; // leaves, stairs, chests: the water goes into the block, and we land on top of it all the same
        }
        // these get used themselves, which opens a screen, plays a note or lights them up, and the bucket stays full
        return !state.hasBlockEntity()
                && !(block instanceof CraftingTableBlock) // and smithing tables
                && !(block instanceof AnvilBlock)
                && block != Blocks.REDSTONE_ORE
                && block != Blocks.DEEPSLATE_REDSTONE_ORE
                && block != Blocks.RESPAWN_ANCHOR
                && block != Blocks.CARTOGRAPHY_TABLE
                && block != Blocks.LOOM
                && block != Blocks.GRINDSTONE
                && block != Blocks.STONECUTTER
                && block != Blocks.NOTE_BLOCK
                && block != Blocks.SPONGE; // soaks it up
    }

    static boolean isLava(BlockState state) {
        Fluid f = state.getFluidState().getType();
        return f == Fluids.LAVA || f == Fluids.FLOWING_LAVA;
    }

    static boolean hurtsToTouch(IPlayerContext ctx, BlockPos pos) {
        BlockState state = BlockStateInterface.get(ctx, pos);
        return isLava(state) || state.getBlock() instanceof BaseFireBlock || state.is(Blocks.CACTUS) || isArmedTripwire(state);
    }

    /**
     * Whether lava or the like is beside dest, and we'd come to a stop so far over on that side that we'd touch it on the way
     * in. Around a corner we get here in our stride: going on to the middle first took us right past it, into the other side
     *
     * @param height how many blocks we pass through there, up from dest
     */
    static boolean wouldBrush(IPlayerContext ctx, BetterBlockPos src, BetterBlockPos dest, int height) {
        Vec3 offset = ctx.player().position().add(ctx.player().getDeltaMovement().scale(1.2)).subtract(VecUtils.getBlockPosCenter(src));
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (side.getStepX() != 0 != (dest.x == src.x) || offset.x * side.getStepX() + offset.z * side.getStepZ() <= 0.17) {
                continue;
            }
            for (int up = 0; up < height; up++) {
                if (hurtsToTouch(ctx, dest.relative(side).above(up))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns whether or not the specified pos has a liquid
     *
     * @param ctx The player context
     * @param p   The pos
     * @return Whether or not the block is a liquid
     */
    static boolean isLiquid(IPlayerContext ctx, BlockPos p) {
        return isLiquid(BlockStateInterface.get(ctx, p));
    }

    static boolean isLiquid(BlockState blockState) {
        return !blockState.getFluidState().isEmpty();
    }

    static boolean possiblyFlowing(BlockState state) {
        FluidState fluidState = state.getFluidState();
        return fluidState.getType() instanceof FlowingFluid
                && fluidState.getType().getAmount(fluidState) != 8;
    }

    static boolean isFlowing(int x, int y, int z, BlockState state, BlockStateInterface bsi) {
        FluidState fluidState = state.getFluidState();
        if (!(fluidState.getType() instanceof FlowingFluid)) {
            return false;
        }
        if (fluidState.getType().getAmount(fluidState) != 8) {
            return true;
        }
        return possiblyFlowing(bsi.get0(x + 1, y, z))
                || possiblyFlowing(bsi.get0(x - 1, y, z))
                || possiblyFlowing(bsi.get0(x, y, z + 1))
                || possiblyFlowing(bsi.get0(x, y, z - 1));
    }

    static boolean isBlockNormalCube(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof BambooStalkBlock
                || block instanceof MovingPistonBlock
                || block instanceof ScaffoldingBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof PointedDripstoneBlock
                || block instanceof AmethystClusterBlock) {
            return false;
        }
        try {
            return Block.isShapeFullBlock(state.getCollisionShape(null, null));
        } catch (Exception ignored) {
            // if we can't get the collision shape, assume it's bad and add to blocksToAvoid
        }
        return false;
    }

    /**
     * Whether a player who leans over the edge of this block, that way, still stands as high as a full block. Any lower, as on
     * a chest or on the low side of stairs, it's in the way of the block that would go next to it, or steps down there
     */
    static boolean isFullAtTheEdge(BlockState state, int dx, int dz) {
        if (isBlockNormalCube(state)) {
            return true;
        }
        try {
            // what is below its feet there
            double minX = dx > 0 ? 0.7 : 0.2;
            double maxX = dx < 0 ? 0.3 : 0.8;
            double minZ = dz > 0 ? 0.7 : 0.2;
            double maxZ = dz < 0 ? 0.3 : 0.8;
            List<AABB> boxes = state.getCollisionShape(null, null).toAabbs();
            if (boxes.isEmpty()) {
                return true; // nothing yet, as in the middle of a bridge or on top of a pillar: what we place there will be full
            }
            for (AABB box : boxes) {
                if (box.maxY >= 1 && box.minX < maxX && box.maxX > minX && box.minZ < maxZ && box.maxZ > minZ) {
                    return true;
                }
            }
            return false;
        } catch (Exception ignored) {
            return true; // depends on where it is, as for moving pistons
        }
    }

    static boolean openDoors(IPlayerContext ctx, MovementState state, BetterBlockPos from, BetterBlockPos to) {
        Direction direction = Stream.of(Direction.values())
                .filter(d -> from.relative(d).equals(to))
                .findFirst()
                .get();

        for (BetterBlockPos pos : new BetterBlockPos[]{from, to, from.above(), to.above()}) {
            Direction side = pos.equals(to) || pos.equals(to.above()) ? direction : direction.getOpposite();
            BlockState door = BlockStateInterface.get(ctx, pos);
            if (DoorBlock.isWoodenDoor(door) && !isDoorPassable(door, side)) {
                state.setTarget(new MovementState.MovementTarget(RotationUtils.calcRotationFromVec3d(ctx.playerHead(), VecUtils.calculateBlockCenter(ctx.world(), pos), ctx.playerRotations()), true));
                // the click goes to whatever we're looking at this tick, and we don't turn to the door until the next one
                // it doesn't have to be this door, with a few of them together another one can be in front of it
                if (ctx.getSelectedBlock().filter(selected -> DoorBlock.isWoodenDoor(BlockStateInterface.get(ctx, selected))).isPresent()) {
                    state.setInput(Input.CLICK_RIGHT, true);
                }
                return false;
            }
        }
        return true;
    }

    /**
     * Open the closed fence gates in the way from src to dest, which are next to each other, at any height
     *
     * @return Whether or not there is nothing left to open
     */
    static boolean openGates(IPlayerContext ctx, MovementState state, BetterBlockPos src, BetterBlockPos dest) {
        BlockStateInterface bsi = new BlockStateInterface(ctx);
        for (int y = Math.max(src.y, dest.y) + 1; y >= Math.min(src.y, dest.y); y--) {
            for (BlockPos pos : new BlockPos[]{new BlockPos(src.x, y, src.z), new BlockPos(dest.x, y, dest.z)}) {
                BlockState gate = bsi.get0(pos);
                if (!(gate.getBlock() instanceof FenceGateBlock) || gate.getValue(FenceGateBlock.OPEN)) {
                    continue;
                }
                if (pos.getX() == src.x && pos.getZ() == src.z) {
                    // pressed up against a gate we are in its block already. it's only in the way if we go to the other side
                    boolean alongX = gate.getValue(HorizontalDirectionalBlock.FACING).getAxis() == Direction.Axis.X;
                    double ahead = alongX ? src.x + 0.5 - ctx.player().position().x : src.z + 0.5 - ctx.player().position().z;
                    if (ahead * (alongX ? dest.x - src.x : dest.z - src.z) <= 0) {
                        continue;
                    }
                }
                Optional<Rotation> rotation = RotationUtils.reachable(ctx, pos);
                if (rotation.isPresent()) {
                    state.setTarget(new MovementTarget(rotation.get(), true));
                    // the click goes to whatever we're looking at this tick, and we don't turn to the gate until the next one
                    if (ctx.isLookingAt(pos)) {
                        state.setInput(Input.CLICK_RIGHT, true);
                    }
                    return false;
                }
            }
        }
        return true;
    }

    static PlaceResult attemptToPlaceABlock(MovementState state, IBaritone baritone, BlockPos placeAt, boolean preferDown, boolean wouldSneak) {
        IPlayerContext ctx = baritone.getPlayerContext();
        Optional<Rotation> direct = RotationUtils.reachable(ctx, placeAt, wouldSneak); // we assume that if there is a block there, it must be replacable
        boolean found = false;
        if (direct.isPresent()) {
            state.setTarget(new MovementTarget(direct.get(), true));
            found = true;
        }
        for (int i = 0; i < 5; i++) {
            BlockPos against1 = placeAt.relative(HORIZONTALS_BUT_ALSO_DOWN_____SO_EVERY_DIRECTION_EXCEPT_UP[i]);
            if (MovementHelper.canPlaceAgainst(ctx, against1)) {
                if (!((Baritone) baritone).getInventoryBehavior().selectThrowawayForLocation(false, placeAt.getX(), placeAt.getY(), placeAt.getZ())) { // get ready to place a throwaway block
                    Helper.HELPER.logDebug("bb pls get me some blocks. dirt, netherrack, cobble");
                    state.setStatus(MovementStatus.UNREACHABLE);
                    return PlaceResult.NO_OPTION;
                }
                Optional<Rotation> place = aimToPlace(ctx, baritone, placeAt, against1, wouldSneak);
                if (place.isPresent()) {
                    state.setTarget(new MovementTarget(place.get(), true));
                    found = true;

                    if (!preferDown) {
                        // if preferDown is true, we want the last option
                        // if preferDown is false, we want the first
                        break;
                    }
                }
            }
        }
        if (ctx.getSelectedBlock().isPresent()) {
            BlockPos selectedBlock = ctx.getSelectedBlock().get();
            Direction side = ((BlockHitResult) ctx.objectMouseOver()).getDirection();
            // only way for selectedBlock.equals(placeAt) to be true is if it's replaceable
            if (selectedBlock.equals(placeAt) || (MovementHelper.canPlaceAgainst(ctx, selectedBlock) && selectedBlock.relative(side).equals(placeAt))) {
                if (wouldSneak) {
                    state.setInput(Input.SNEAK, true);
                }
                ((Baritone) baritone).getInventoryBehavior().selectThrowawayForLocation(true, placeAt.getX(), placeAt.getY(), placeAt.getZ());
                return PlaceResult.READY_TO_PLACE;
            }
        }
        if (found) {
            if (wouldSneak) {
                state.setInput(Input.SNEAK, true);
            }
            ((Baritone) baritone).getInventoryBehavior().selectThrowawayForLocation(true, placeAt.getX(), placeAt.getY(), placeAt.getZ());
            return PlaceResult.ATTEMPTING;
        }
        return PlaceResult.NO_OPTION;
    }

    private static Optional<Rotation> aimToPlace(IPlayerContext ctx, IBaritone baritone, BlockPos placeAt, BlockPos against, boolean wouldSneak) {
        // when we've only just got over the edge we look down so steeply that one more bit of a step makes us miss a low
        // point on the side. but on the upper half a slab or stairs would turn out the wrong way
        BlockState held = Block.byItem(ctx.player().getInventory().getItem(ctx.player().getInventory().getSelectedSlot()).getItem()).defaultBlockState();
        boolean low = against.getY() != placeAt.getY() || held.hasProperty(SlabBlock.TYPE) || held.hasProperty(StairBlock.HALF);
        double reach = ctx.playerController().getBlockReachDistance();
        Vec3 eye = wouldSneak ? RayTraceUtils.inferSneakingEyePosition(ctx.player()) : ctx.playerHead();
        // we click in the next tick, from where we've got to by then
        Vec3 motion = ctx.player().getDeltaMovement();
        Vec3 next = eye.add(motion.x, ctx.player().onGround() ? 0 : motion.y, motion.z);
        for (Vec3 from : new Vec3[]{next, eye}) {
            for (double height : low ? new double[]{0.25D} : new double[]{0.75D, 0.25D}) { // what we place against can be a slab too
                double faceX = (placeAt.getX() + against.getX() + 1.0D) * 0.5D;
                double faceY = (placeAt.getY() + against.getY()) * 0.5D + height;
                double faceZ = (placeAt.getZ() + against.getZ() + 1.0D) * 0.5D;
                Rotation place = RotationUtils.calcRotationFromVec3d(from, new Vec3(faceX, faceY, faceZ), ctx.playerRotations());
                Vec3 look = RotationUtils.calcLookDirectionFromRotation(baritone.getLookBehavior().getAimProcessor().peekRotation(place));
                Vec3 to = from.add(look.x * reach, look.y * reach, look.z * reach);
                HitResult res = ctx.world().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, ctx.player()));
                if (res != null && res.getType() == HitResult.Type.BLOCK && ((BlockHitResult) res).getBlockPos().equals(against) && against.relative(((BlockHitResult) res).getDirection()).equals(placeAt)) {
                    return Optional.of(place);
                }
            }
        }
        return Optional.empty();
    }

    enum PlaceResult {
        READY_TO_PLACE, ATTEMPTING, NO_OPTION;
    }

    static boolean isTransparent(Block b) {

        return b instanceof AirBlock ||
                b == Blocks.LAVA ||
                b == Blocks.WATER;
    }

    static List<BetterBlockPos> steppingOnBlocks(IPlayerContext ctx) {
        List<BetterBlockPos> blocks = new ArrayList<>();
        for (byte x = -1; x <= 1; x++) {
            for (byte z = -1; z <= 1; z++) {
                if (ctx.player().getBoundingBox().intersects(Vec3.atLowerCornerOf(ctx.player().blockPosition()).add(x, 0, z), Vec3.atLowerCornerOf(ctx.player().blockPosition()).add(x + 1, 1, z + 1))) {
                    blocks.add(new BetterBlockPos(ctx.player().getBlockX() + x, ctx.player().getBlockY() - 1, ctx.player().getBlockZ() + z));
                }
            }
        }
        return blocks;
    }

    static boolean isSteppingOnMagma(IPlayerContext ctx) {
        return steppingOnBlocks(ctx).stream().anyMatch(block -> ctx.world().getBlockState(block).is(Blocks.MAGMA_BLOCK));
    }
}
