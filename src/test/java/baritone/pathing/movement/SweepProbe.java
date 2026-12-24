package baritone.pathing.movement;

import baritone.TestSettings;
import baritone.pathing.precompute.Ternary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.Test;

import java.util.*;

/** What Baritone thinks of each block, next to the block's own shape. Only the ones where the two don't agree. */
public class SweepProbe {

    static String chain(Class<?> type) {
        TreeSet<String> names = new TreeSet<>();
        Deque<Class<?>> todo = new ArrayDeque<>(List.of(type));
        while (!todo.isEmpty()) {
            Class<?> next = todo.pop();
            if (next == Object.class) continue;
            names.add(next.getSimpleName());
            if (next.getSuperclass() != null) todo.push(next.getSuperclass());
            for (Class<?> i : next.getInterfaces()) todo.push(i);
        }
        return String.join(",", names);
    }

    @Test
    public void items() {
        TestSettings.get();
        BuiltInRegistries.ITEM.forEach(item -> System.out.println("@X item " + BuiltInRegistries.ITEM.getKey(item).getPath() + " " + chain(item.getClass())));
    }

    @Test
    public void sweep() {
        TestSettings.get();
        for (Block block : BuiltInRegistries.BLOCK) {
            Map<String, Integer> odd = new TreeMap<>();
            int states = 0;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                states++;
                VoxelShape shape;
                boolean full;
                try {
                    shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                    full = Block.isFaceFull(shape, net.minecraft.core.Direction.UP);
                } catch (RuntimeException e) {
                    odd.merge("noshape", 1, Integer::sum);
                    continue;
                }
                double top = shape.isEmpty() ? 0 : shape.max(net.minecraft.core.Direction.Axis.Y);
                Ternary through = MovementHelper.canWalkThroughBlockState(state);
                Ternary jump = MovementHelper.fullyPassableBlockState(state);
                Ternary on = MovementHelper.canWalkOnBlockState(state);
                if (through == Ternary.YES && !shape.isEmpty()) odd.merge("through-solid", 1, Integer::sum);
                if (jump == Ternary.YES && !shape.isEmpty()) odd.merge("jump-solid", 1, Integer::sum);
                if (through == Ternary.NO && shape.isEmpty() && state.getFluidState().isEmpty()) odd.merge("blocked-empty", 1, Integer::sum);
                if (on == Ternary.YES && !full) odd.merge(String.format(Locale.ROOT, "on-top-%.2f", top), 1, Integer::sum);
                if (on == Ternary.NO && full) odd.merge("full-not-on", 1, Integer::sum);
            }
            String more = "";
            if (block.getFriction() != 0.6F) more += " friction " + block.getFriction();
            if (block.getSpeedFactor() != 1) more += " speed " + block.getSpeedFactor();
            if (block.getJumpFactor() != 1) more += " jump " + block.getJumpFactor();
            System.out.println("@X block " + BuiltInRegistries.BLOCK.getKey(block).getPath() + " " + chain(block.getClass()));
            System.out.println("@S " + BuiltInRegistries.BLOCK.getKey(block).getPath() + " " + states + " " + odd + more + (block instanceof EntityBlock ? " entity" : "") + (block.defaultBlockState().requiresCorrectToolForDrops() ? " tool" : "") + " " + block.defaultDestroyTime());
        }
    }
}
