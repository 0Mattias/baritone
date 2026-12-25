package baritone.cache;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.event.GameEventHandler;
import baritone.selection.SelectionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * FAILS on 11d196ba. On a server the world event of the login comes before there is a player, so before the game says which
 * server it is: "World seems to be a replay" and then "Retrying to load Baritone cache" in every log
 */
public class SelectionAfterLoginSecondLookTest {

    private ClientLevel level;

    @Test
    public void aSelectionIsStillThereAfterATripToTheNether() {
        Minecraft minecraft = TestBaritone.allocate(Minecraft.class);
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", Thread.currentThread());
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
        Baritone baritone = TestBaritone.with(ctx);
        WorldProvider provider = new WorldProvider(baritone);
        TestBaritone.set(Baritone.class, baritone, "worldProvider", provider);
        GameEventHandler events = new GameEventHandler(baritone);
        TestBaritone.set(Baritone.class, baritone, "gameEventHandler", events);
        SelectionManager selections = new SelectionManager(baritone);
        WorldData overworld = TestBaritone.allocate(WorldData.class);
        WorldData nether = TestBaritone.allocate(WorldData.class);

        level = TestBaritone.allocate(ClientLevel.class);
        events.onWorldEvent(new WorldEvent(level, EventState.POST));
        assertNull("the game doesn't say yet where it is", provider.getCurrentWorld());
        // the first tick with a player loads it, without another event
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", overworld);
        selections.addSelection(new BetterBlockPos(100, 64, 100), new BetterBlockPos(120, 80, 120));

        enter(events, provider, nether);
        assertEquals(0, selections.getSelections().length);
        enter(events, provider, overworld);
        assertEquals("the one from before the trip", 1, selections.getSelections().length);
    }

    // with a player the event loads the world at once. WorldProvider needs a server for that, so do what its listener sees
    private void enter(GameEventHandler events, WorldProvider provider, WorldData data) {
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", null);
        level = TestBaritone.allocate(ClientLevel.class);
        provider.closeWorld();
        TestBaritone.set(WorldProvider.class, provider, "mcWorld", level);
        TestBaritone.set(WorldProvider.class, provider, "currentWorld", data);
        // only the listeners, as onWorldEvent would close the world that was just put there
        ((java.util.List<?>) TestBaritone.get(GameEventHandler.class, events, "listeners"))
                .forEach(listener -> ((baritone.api.event.listener.IGameEventListener) listener).onWorldEvent(new WorldEvent(level, EventState.POST)));
    }
}
