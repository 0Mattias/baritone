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

package baritone.utils;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Pair;
import baritone.api.utils.input.Input;
import baritone.pathing.movement.CalculationContext;
import baritone.pathing.movement.MadeUpWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Blocks that the server puts back are left alone, and those that come back by themselves are not.
 */
public class RefusedTest {

    static {
        TestSettings.get(); // before anything of the game is touched
    }

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockPos POS = new BlockPos(5, 64, 5);

    private final Map<BlockPos, BlockState> world = new HashMap<>();
    private final Refused refused = new Refused();
    private boolean drops;
    private int said;
    private Consumer<Component> logger;

    @Before
    public void setUp() {
        logger = TestSettings.get().logger.value;
        TestSettings.get().logger.value = message -> {};
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
    }

    @After
    public void restore() {
        TestSettings.get().logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    private void ticks(int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (refused.tick(pos -> world.getOrDefault(pos, AIR), (pos, since) -> drops)) {
                said++;
            }
        }
    }

    private void weBreak(BlockPos pos) {
        BlockState before = world.getOrDefault(pos, STONE);
        world.put(pos, AIR);
        refused.changed(pos, before);
    }

    // it only tells the client which of its clicks it has seen
    private void isPutBack(BlockPos pos, BlockState state) {
        world.put(pos, state);
    }

    private void serverSays(BlockPos pos, BlockState state) {
        world.put(pos, state);
        refused.serverSays(pos, state);
    }

    private void isRefused(BlockPos pos, int ping) {
        weBreak(pos);
        ticks(ping);
        isPutBack(pos, STONE);
        ticks(Refused.TICKS_TO_EXPLAIN + 1);
    }

    /**
     * As often as it takes until we don't try it again
     */
    private void isRefusedForGood(BlockPos pos, int ping) {
        for (int i = 0; i < Refused.IN_A_ROW; i++) {
            isRefused(pos, ping);
        }
    }

    private boolean isKnown(BlockPos pos) {
        return refused.known() != null && refused.known().contains(pos.getX(), pos.getY(), pos.getZ());
    }

    @Test
    public void whatIsPutBackEveryTimeIsLeftAlone() {
        for (int ping : new int[]{1, 6, 100}) {
            refused.clear();
            for (int i = 0; i < Refused.IN_A_ROW; i++) {
                assertFalse("a slow server does that too", isKnown(POS));
                isRefused(POS, ping);
            }
            assertTrue("after " + ping, isKnown(POS));
            assertFalse(isKnown(POS.above()));
            isRefused(POS.above(), ping);
            assertFalse(isKnown(POS.above()));
            isRefused(POS.above(), ping);
            assertTrue("the ones after that don't take as long", isKnown(POS.above()));
        }
        assertEquals("said once each time", 3, said);
    }

    /**
     * Plugins against cheats do that, and servers that have too much to do
     */
    @Test
    public void aServerThatTakesBackAClickNowAndThenIsForgiven() {
        for (int i = 0; i < 50; i++) {
            isRefused(POS, 3);
            isRefused(POS, 3);
            isRefused(POS.above(), 3);
            isRefused(POS.above(), 3);
            weBreak(POS.below(i));
            ticks(3);
            serverSays(POS.below(i), AIR);
            assertNull(refused.known());
        }
        assertEquals(0, said);
    }

    @Test
    public void isSaidOnceInFiveMinutes() {
        isRefusedForGood(POS, 3);
        for (int i = 0; i < 10; i++) {
            serverSays(POS, AIR);
            assertNull(refused.known());
            isRefusedForGood(POS, 3);
            assertTrue(isKnown(POS));
        }
        assertEquals(1, said);
        ticks(Refused.TICKS_REMEMBERED + 200);
        assertNull(refused.known());
        isRefusedForGood(POS, 3);
        assertEquals(2, said);
    }

    @Test
    public void alsoWhenItIsBrokenAgainRightAway() {
        for (int i = 0; i < 2 * Refused.IN_A_ROW; i++) {
            weBreak(POS);
            ticks(2);
            isPutBack(POS, STONE);
            ticks(1);
        }
        ticks(Refused.TICKS_TO_EXPLAIN);
        assertTrue(isKnown(POS));
    }

    @Test
    public void whatWeMayNotPlaceIsLeftAloneToo() {
        for (int i = 0; i < Refused.IN_A_ROW; i++) {
            world.put(POS, STONE);
            refused.changed(POS, AIR);
            ticks(3);
            isPutBack(POS, AIR);
            ticks(Refused.TICKS_TO_EXPLAIN + 1);
        }
        assertTrue(isKnown(POS));
    }

    /**
     * Gravel from above, a cobblestone generator, another player
     */
    @Test
    public void whatComesBackAfterTheServerHasSeenTheHoleIsNotRefused() {
        for (int after : new int[]{0, 1, 5, 40}) {
            for (int i = 0; i < 2 * Refused.IN_A_ROW; i++) {
                weBreak(POS);
                ticks(3);
                serverSays(POS, AIR);
                ticks(after);
                serverSays(POS, STONE);
                ticks(20);
            }
            assertFalse("after " + after, isKnown(POS));
        }
    }

    @Test
    public void whatTheServerExplainsATickLaterIsNotRefused() {
        for (int i = 0; i < 2 * Refused.IN_A_ROW; i++) {
            world.put(POS, STONE);
            weBreak(POS);
            ticks(3);
            isPutBack(POS, STONE);
            ticks(1);
            serverSays(POS, AIR);
            ticks(20);
        }
        assertFalse(isKnown(POS));
    }

    /**
     * It puts the block back because we were too fast for it, and breaks it itself when it gets there
     */
    @Test
    public void aServerThatCannotKeepUpIsForgiven() {
        isRefusedForGood(POS, 3);
        assertTrue(isKnown(POS));
        serverSays(POS, AIR);
        assertFalse(isKnown(POS));
        assertNull(refused.known());
        for (int i = 1; i < Refused.IN_A_ROW; i++) {
            isRefused(POS, 3);
            assertFalse("starts from the beginning", isKnown(POS));
        }
    }

    @Test
    public void aCropThatIsPlantedAgainIsNotRefused() {
        BlockState ripe = Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7);
        for (int i = 0; i < 2 * Refused.IN_A_ROW; i++) {
            world.put(POS, ripe);
            weBreak(POS);
            ticks(3);
            serverSays(POS, Blocks.WHEAT.defaultBlockState());
            ticks(20);
        }
        assertFalse(isKnown(POS));
    }

    @Test
    public void aBlockThatDroppedSomethingIsNotRefused() {
        drops = true;
        isRefusedForGood(POS, 3);
        assertFalse(isKnown(POS));
    }

    private void refuseFour() {
        for (int i = Refused.TIMES; i < Refused.IN_A_ROW; i++) {
            isRefused(POS, 2);
        }
        for (int i = 0; i < Refused.BLOCKS_IN_CHUNK; i++) {
            assertFalse(isKnown(POS.above(20)));
            isRefused(POS.above(i), 2);
            isRefused(POS.above(i), 2);
        }
    }

    @Test
    public void aClaimIsNotTriedBlockByBlock() {
        refuseFour();
        assertTrue(isKnown(POS.above(20)));
        assertTrue(isKnown(new BlockPos(0, -60, 15)));
        assertFalse("the next chunk", isKnown(new BlockPos(16, 64, 5)));
        assertFalse(isKnown(new BlockPos(-1, 64, 5)));
    }

    @Test
    public void theEdgeOfAClaimIsNotTheWholeChunk() {
        weBreak(new BlockPos(9, 64, 9));
        ticks(2);
        serverSays(new BlockPos(9, 64, 9), AIR);
        refuseFour();
        assertFalse(isKnown(POS.above(20)));
        assertTrue(isKnown(POS.above(3)));
    }

    @Test
    public void itIsForgottenAgain() {
        refuseFour();
        ticks(Refused.TICKS_REMEMBERED - 200);
        assertTrue(isKnown(POS));
        ticks(400);
        assertNull(refused.known());
    }

    // and the whole way from the click to the search

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        @Override
        public void swing(InteractionHand hand) {
            // there is no server to tell
        }
    }

    /**
     * A search made up from nothing, for a Baritone that knows what was refused
     */
    private static boolean isProtected(Baritone baritone, BlockPos pos) {
        return new CalculationContext(baritone, true, null, null, new MadeUpWorld(), null, true, false, true, 0, 0) {}
                .isPossiblyProtected(pos.getX(), pos.getY(), pos.getZ());
    }

    @Test
    public void aSearchKnowsWhatWasPutBack() {
        TestWorld real = new TestWorld();
        real.set(5, 64, 5, STONE);
        real.lookAt(POS);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "hasBrokenBlock": // creative mode breaks it with one click
                    return true;
                case "clickBlock":
                    BlockPos clicked = (BlockPos) args[0];
                    real.set(clicked.getX(), clicked.getY(), clicked.getZ(), AIR);
                    return true;
                case "setHittingBlock":
                case "syncHeldItem":
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "world":
                    return real.world();
                case "objectMouseOver":
                    return real.objectMouseOver();
                case "entitiesStream":
                    return Stream.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        Baritone baritone = TestBaritone.with(ctx);
        InputOverrideHandler input = new InputOverrideHandler(baritone);
        TestBaritone.set(Baritone.class, baritone, "inputOverrideHandler", input);
        player.input = new PlayerMovementInput(input);
        input.setInputForceState(Input.SNEAK, true); // so that Baritone is the one who controls the player
        TickEvent tick = new TickEvent(EventState.PRE, TickEvent.Type.IN, 0);
        for (int i = 0; i < Refused.IN_A_ROW; i++) {
            assertFalse(isProtected(baritone, POS));
            input.setInputForceState(Input.CLICK_LEFT, true);
            input.onTick(tick);
            assertEquals(AIR, real.world().getBlockState(POS));
            input.setInputForceState(Input.CLICK_LEFT, false);
            input.onTick(tick);
            real.set(5, 64, 5, STONE);
            for (int j = 0; j <= Refused.TICKS_TO_EXPLAIN; j++) {
                input.onTick(tick);
            }
        }
        assertTrue(isProtected(baritone, POS));
        input.onBlockChange(new BlockChangeEvent(new ChunkPos(0, 0), Collections.singletonList(new Pair<>(POS, AIR))));
        assertFalse(isProtected(baritone, POS));

        isRefusedBy(input);
        assertTrue(isProtected(baritone, POS));
        input.onWorldEvent(new WorldEvent(null, EventState.POST));
        assertFalse("in another world", isProtected(baritone, POS));
    }

    @Test
    public void nothingIsPlacedIntoSomebodyElse() {
        TestWorld real = new TestWorld();
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestPlayer other = TestBaritone.allocate(TestPlayer.class);
        for (TestPlayer body : Arrays.asList(player, other)) {
            body.blocksBuilding = true;
        }
        List<Entity> bodies = new ArrayList<>(Collections.singletonList(player));
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "world":
                    return real.world();
                case "entitiesStream":
                    return bodies.stream();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        InputOverrideHandler input = new InputOverrideHandler(TestBaritone.with(ctx));
        player.setBoundingBox(new AABB(5.2, 64, 5.2, 5.8, 65.8, 5.8));
        assertFalse("we know where we are ourselves", input.hasOtherReason(POS, 10));
        bodies.add(other);
        other.setBoundingBox(new AABB(6.5, 64, 5.2, 7.1, 65.8, 5.8));
        assertTrue("it was in there a moment ago", input.hasOtherReason(POS, 10));
        real.set(5, 64, 5, STONE);
        assertFalse("nobody keeps us from breaking one", input.hasOtherReason(POS, 10));
        real.set(5, 64, 5, AIR);
        other.setBoundingBox(new AABB(9.2, 64, 5.2, 9.8, 65.8, 5.8));
        assertFalse(input.hasOtherReason(POS, 10));
    }

    /**
     * A generator or a mine that puts the block back before anybody has seen a hole, and what it drops into the bag
     */
    @Test
    public void whatGoesRightIntoTheBagWasNotRefused() {
        TestWorld real = new TestWorld();
        TestPlayer player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "player":
                    return player;
                case "world":
                    return real.world();
                case "entitiesStream":
                    return Stream.empty();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        for (boolean gives : new boolean[]{true, false}) {
            for (boolean places : new boolean[]{false, true}) {
                InputOverrideHandler input = new InputOverrideHandler(TestBaritone.with(ctx));
                player.getInventory().getNonEquipmentItems().set(3, new ItemStack(Items.COBBLESTONE, 1));
                for (int i = 0; i < Refused.IN_A_ROW; i++) {
                    // in a claim what we may not place comes back
                    if (places) {
                        real.set(6, 64, 5, STONE);
                        input.noteChange(real.world(), new BlockPos(6, 64, 5), AIR);
                        real.set(6, 64, 5, AIR);
                    }
                    real.set(5, 64, 5, AIR);
                    input.noteChange(real.world(), POS, STONE);
                    real.set(5, 64, 5, STONE);
                    if (gives || places) {
                        player.getInventory().getNonEquipmentItems().get(3).grow(1);
                    }
                    for (int tick = 0; tick < 6; tick++) {
                        input.lookIntoTheBag();
                        input.getRefused().tick(real.world()::getBlockState, input::hasOtherReason);
                    }
                }
                Refused.Known known = input.getRefused().known();
                assertEquals("gives " + gives + " places " + places, !gives || places, known != null && known.contains(5, 64, 5));
            }
        }
    }

    private static void isRefusedBy(InputOverrideHandler input) {
        for (int i = 0; i < Refused.IN_A_ROW; i++) {
            input.getRefused().changed(POS, STONE);
            for (int j = 0; j < 10; j++) {
                input.getRefused().tick(pos -> STONE, (pos, since) -> false);
            }
        }
    }
}
