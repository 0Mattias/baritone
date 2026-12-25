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

package baritone.selection;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.selection.ISelection;
import baritone.api.utils.BetterBlockPos;
import baritone.cache.WorldData;
import baritone.cache.WorldProvider;
import baritone.event.GameEventHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * A selection is a place in one world. #sel cleararea in another one has to leave the same coordinates there alone.
 */
public class SelectionManagerTest {

    @Test
    public void selectionsStayInTheirWorld() {
        WorldData overworld = TestBaritone.allocate(WorldData.class);
        WorldData nether = TestBaritone.allocate(WorldData.class);
        SelectionManager manager = new SelectionManager(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })));

        manager.enterWorld(nether);
        ISelection inTheNether = manager.addSelection(new BetterBlockPos(0, 64, 0), new BetterBlockPos(4, 66, 4));

        manager.enterWorld(overworld);
        assertEquals("there are none here yet", 0, manager.getSelections().length);
        ISelection here = manager.addSelection(new BetterBlockPos(100, 64, 0), new BetterBlockPos(104, 66, 4));
        assertArrayEquals(new ISelection[]{here}, manager.getSelections());

        manager.enterWorld(nether);
        assertArrayEquals("they come back", new ISelection[]{inTheNether}, manager.getSelections());
        manager.removeAllSelections();
        manager.enterWorld(overworld);
        assertArrayEquals("only the ones of the nether were cleared", new ISelection[]{here}, manager.getSelections());
    }

    /**
     * The player comes after the event for the first world, and who doesn't have one yet is on no server
     */
    @Test
    public void whatIsSelectedFirstAfterJoiningStaysToo() {
        ClientLevel level = TestBaritone.allocate(ClientLevel.class);
        Minecraft minecraft = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", Thread.currentThread());
        Baritone baritone = TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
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
        }));
        WorldProvider provider = new WorldProvider(baritone);
        TestBaritone.set(Baritone.class, baritone, "worldProvider", provider);
        GameEventHandler events = new GameEventHandler(baritone);
        TestBaritone.set(Baritone.class, baritone, "gameEventHandler", events);
        SelectionManager manager = new SelectionManager(baritone);
        WorldData overworld = TestBaritone.allocate(WorldData.class);

        events.onWorldEvent(new WorldEvent(level, EventState.POST));
        assertNull("known already?", provider.getCurrentWorld());
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", overworld); // in the next tick it is
        tick(events);
        ISelection first = manager.addSelection(new BetterBlockPos(0, 64, 0), new BetterBlockPos(4, 66, 4));
        tick(events);
        assertArrayEquals(new ISelection[]{first}, manager.getSelections());

        manager.enterWorld(TestBaritone.allocate(WorldData.class));
        assertEquals(0, manager.getSelections().length);
        manager.enterWorld(overworld);
        assertArrayEquals("gone after a trip to the nether", new ISelection[]{first}, manager.getSelections());

        // and on to another server
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", null);
        events.onWorldEvent(new WorldEvent(level, EventState.POST));
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", TestBaritone.allocate(WorldData.class));
        tick(events);
        assertEquals("on every server", 0, manager.getSelections().length);
    }

    // out of a game it doesn't copy the chunks that this one hasn't got
    private static void tick(GameEventHandler events) {
        events.onTick(TickEvent.createNextProvider().apply(EventState.PRE, TickEvent.Type.OUT));
    }
}
