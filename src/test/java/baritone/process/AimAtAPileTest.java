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
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Another candle goes on the ones that are there only when we don't sneak. So that's how we have to look at them, or we'd
 * stand up, not see them anymore, and sneak again for the next block, for ever
 */
public class AimAtAPileTest {

    private final BetterBlockPos place = new BetterBlockPos(5, 61, 5);
    private final BlockState one = Blocks.CANDLE.defaultBlockState();
    private final BlockState two = one.setValue(BlockStateProperties.CANDLES, 2);
    private TestWorld world;
    private BuilderProcess builder;

    @After
    public void leaveGame() {
        TestWorld.leaveGame();
    }

    @SuppressWarnings("unchecked")
    private float pitch(boolean sneaking) throws Exception {
        world.player().input = new ClientInput() {{
            keyPresses = new Input(false, false, false, false, false, sneaking, false);
        }};
        TestBaritone.set(Entity.class, world.player(), "eyeHeight", sneaking ? 1.27F : 1.62F);
        Method method = BuilderProcess.class.getDeclaredMethod("possibleToClick", BlockState.class, BetterBlockPos.class, BlockState.class, Direction.class, boolean.class);
        method.setAccessible(true);
        Optional<BuilderProcess.Placement> placement = (Optional<BuilderProcess.Placement>) method.invoke(builder, two, place, one, Direction.UP, false);
        assertTrue(sneaking ? "sneaking" : "standing", placement.isPresent());
        return ((Rotation) TestBaritone.get(BuilderProcess.Placement.class, placement.get(), "rot")).getPitch();
    }

    @Test
    public void theWayWeWillStandWhenWeClick() throws Exception {
        world = new TestWorld();
        world.joinGame();
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) ->
                method.getName().equals("minecraft") ? Minecraft.getInstance() : method.invoke(world, args)); // which has the options
        builder = new BuilderProcess(TestBaritone.with(ctx));
        world.set(5, 60, 5, Blocks.STONE.defaultBlockState());
        world.set(5, 61, 5, one);
        world.standAt(3.5, 61, 5.5);
        world.player().getInventory().setItem(0, new ItemStack(Items.CANDLE, 64));
        assertEquals(pitch(false), pitch(true), 0.01F);
    }
}
