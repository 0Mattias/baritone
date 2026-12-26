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

import baritone.TestSettings;
import baritone.api.IBaritone;
import baritone.utils.BlockStateInterface;
import baritone.utils.ToolSet;
import baritone.utils.pathing.BetterWorldBorder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;

import java.util.HashMap;
import java.util.Map;

/**
 * A floor of stone with air above it, and whatever a test puts there, to ask a movement what it costs.
 */
public final class MadeUpWorld extends BlockStateInterface {

    static {
        TestSettings.get(); // before anything of the game is touched
    }

    public static final int FLOOR = 60;

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();

    private final Map<BlockPos, BlockState> blocks = new HashMap<>();

    public MadeUpWorld() {
        super(new BetterWorldBorder(new WorldBorder()), -64, 384);
    }

    public MadeUpWorld with(int x, int y, int z, BlockState state) {
        blocks.put(new BlockPos(x, y, z), state);
        return this;
    }

    public MadeUpWorld with(int x, int y, int z, Block block) {
        return with(x, y, z, block.defaultBlockState());
    }

    @Override
    protected BlockState getUncached(int x, int y, int z) {
        return blocks.getOrDefault(new BlockPos(x, y + minY, z), y + minY > FLOOR ? AIR : STONE);
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return true;
    }

    @Override
    public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
        return true;
    }

    /**
     * For a player with blocks to place, who sprints and digs everything at the same speed
     */
    public CalculationContext context() {
        return context(null);
    }

    public CalculationContext context(IBaritone baritone) {
        // a ToolSet would look at the potions of a player that isn't there
        boolean potions = TestSettings.get().considerPotionEffects.value;
        TestSettings.get().considerPotionEffects.value = false;
        ToolSet tools;
        try {
            tools = new ToolSet(null) {
                @Override
                public double getStrVsBlock(BlockState state) {
                    return 0.1;
                }
            };
        } finally {
            TestSettings.get().considerPotionEffects.value = potions;
        }
        return new CalculationContext(baritone, true, null, null, this, tools, true, false, true, 0, 0) {};
    }
}
