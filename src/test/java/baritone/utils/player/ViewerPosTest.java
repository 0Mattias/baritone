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

package baritone.utils.player;

import baritone.TestBaritone;
import baritone.TestWorld;
import baritone.api.utils.BetterBlockPos;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Where #sel takes "your current position" from. On a block that's a little lower than others that has to be the space
 * above it, like for every other command.
 */
public class ViewerPosTest {

    private final TestWorld world = new TestWorld();
    private final Minecraft game = TestBaritone.allocate(Minecraft.class);
    private final BaritonePlayerContext ctx = new BaritonePlayerContext(null, game);

    private void standOn(BlockState state, double height) {
        world.set(5, 63, 5, state);
        world.standAt(5.5, 63 + height, 5.5);
        TestBaritone.set(Entity.class, world.player(), "blockPosition", BlockPos.containing(world.player().position()));
        game.player = world.player();
        game.level = (ClientLevel) world.world();
        lookThrough(world.player());
    }

    private void lookThrough(Entity eyes) {
        Camera camera = TestBaritone.allocate(Camera.class);
        TestBaritone.set(Camera.class, camera, "entity", eyes);
        GameRenderer renderer = TestBaritone.allocate(GameRenderer.class);
        TestBaritone.set(GameRenderer.class, renderer, "mainCamera", camera);
        TestBaritone.set(Minecraft.class, game, "gameRenderer", renderer);
    }

    @Test
    public void isTheSpaceAboveTheGround() {
        BetterBlockPos above = new BetterBlockPos(5, 64, 5);
        standOn(Blocks.STONE.defaultBlockState(), 1);
        assertEquals(above, ctx.viewerPos());
        standOn(Blocks.FARMLAND.defaultBlockState(), 0.9375);
        assertEquals(above, ctx.viewerPos());
        standOn(Blocks.SOUL_SAND.defaultBlockState(), 0.875);
        assertEquals(above, ctx.viewerPos());
        standOn(Blocks.STONE_SLAB.defaultBlockState(), 0.5);
        assertEquals(above, ctx.viewerPos());
    }

    @Test
    public void aFreeCameraIsWhereItIs() {
        standOn(Blocks.STONE.defaultBlockState(), 1);
        TestWorld elsewhere = new TestWorld();
        TestBaritone.set(Entity.class, elsewhere.player(), "blockPosition", new BlockPos(9, 100, 9));
        elsewhere.standAt(9.5, 100.95, 9.5);
        elsewhere.player().setId(1001);
        lookThrough(elsewhere.player());
        assertEquals(new BetterBlockPos(9, 100, 9), ctx.viewerPos());
    }
}
