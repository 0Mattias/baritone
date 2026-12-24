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

package baritone.cache;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.event.GameEventHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.OptionalLong;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class WorldProviderTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private ClientLevel level; // the one that the game is in
    private Minecraft minecraft;
    private WorldProvider provider;
    private Baritone baritone;

    @Before
    public void setUp() {
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "world":
                    return level;
                case "minecraft":
                    return minecraft;
                case "player":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        minecraft = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", Thread.currentThread());
        provider = new WorldProvider(baritone);
        TestBaritone.set(Baritone.class, baritone, "worldProvider", provider);
    }

    static DimensionType dimension() {
        return new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, -64, 384, 384, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0,
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
    }

    // what initWorld does, which wants a server
    private WorldData join() {
        level = TestBaritone.allocate(ClientLevel.class);
        WorldData data = new WorldData(folder.getRoot().toPath(), dimension());
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", data);
        TestBaritone.set(WorldProvider.class, provider, "mcWorld", level);
        return data;
    }

    @Test
    public void leavingForTheTitleScreenClosesTheWorld() {
        assertNotNull(join());
        level = null; // Minecraft.disconnect sets the field, there is no world event

        new GameEventHandler(baritone).onTick(TickEvent.createNextProvider().apply(EventState.PRE, TickEvent.Type.OUT));

        // closing it is what saves it
        assertNull(TestBaritone.get(WorldProvider.class, provider, "currentWorld"));
    }

    @Test
    public void onlyTheGamesThreadChangesTheWorld() throws InterruptedException {
        WorldData data = join();
        ClientLevel before = level;
        level = TestBaritone.allocate(ClientLevel.class); // the game is on its way to the next one

        WorldData[] seen = new WorldData[1];
        Thread saver = new Thread(() -> seen[0] = provider.getCurrentWorld());
        saver.start();
        saver.join();

        assertSame(data, seen[0]);
        assertSame(before, TestBaritone.get(WorldProvider.class, provider, "mcWorld"));
    }
}
