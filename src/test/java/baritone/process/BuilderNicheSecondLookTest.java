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

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.process.PathingCommand;
import baritone.api.schematic.FillSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.api.utils.input.Input;
import baritone.behavior.Behavior;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.accessor.ILoadedChunks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Second look: these FAIL on 11d196ba. 87d00b39 went there and placed each of them (seen in the simulator). What doesn't
 * hold us (carpets, torches, rails, redstone, lanterns, plants) is only gone for when there are two blocks of room right
 * beside it, though the arm is 4.5 blocks long. The scaffolding is that of BuilderTickTest
 */
public class BuilderNicheSecondLookTest {

    // stone from 0, 64, 0 up
    private static final int SIZE = 8;

    /**
     * Never made with this constructor
     */
    private static final class TestPlayer extends LocalPlayer {

        private TestPlayer() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean onGround() {
            return true;
        }

        @Override
        public boolean isCrouching() {
            return false;
        }

        @Override
        public boolean isShiftKeyDown() {
            return false;
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean isSwimming() {
            return false;
        }
    }

    /**
     * Never made with this constructor. One chunk is loaded
     */
    private static final class TestChunks extends ClientChunkCache implements IClientChunkProvider {

        private LevelChunk chunk;

        private TestChunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return x == 0 && z == 0 ? chunk : null;
        }

        @Override
        public boolean hasChunk(int x, int z) {
            return x == 0 && z == 0;
        }

        @Override
        public ILoadedChunks createThreadSafeCopy() {
            return (x, z) -> getChunk(x, z, ChunkStatus.FULL, false);
        }

        @Override
        public IChunkArray extractReferenceArray() {
            throw new UnsupportedOperationException();
        }
    }

    private final List<Runnable> restore = new ArrayList<>();
    private final List<String> chat = new ArrayList<>();
    private Settings settings;
    private LevelChunk chunk;
    private TestPlayer player;
    private BetterBlockPos feet;
    private BlockPos lookingAt;
    private Baritone baritone;
    private BuilderProcess builder;

    private <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(() -> setting.value = before);
        setting.value = value;
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        // what these are about isn't there: food, effects, other programs
        set(settings.allowPlace, false);
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        set(settings.autoTool, false);
        set(settings.distanceTrim, false);
        set(settings.notificationOnBuildFinished, false);
        set(settings.logger, message -> chat.add(message.getString()));
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        Minecraft mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));
        // how far a rotation is off goes by how the mouse is set
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        Object optionsBefore = TestBaritone.get(Minecraft.class, mc, "options");
        TestBaritone.set(Minecraft.class, mc, "options", options);
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "options", optionsBefore));

        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES), null);
        }
        ClientLevel world = TestBaritone.allocate(ClientLevel.class);
        chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", new ChunkPos(0, 0));
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        TestBaritone.set(LevelChunk.class, chunk, "level", world);
        TestChunks chunks = TestBaritone.allocate(TestChunks.class);
        chunks.chunk = chunk;
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(Level.class, world, "worldBorder", new WorldBorder());
        // nobody stands in the way of a block
        TestBaritone.set(ClientLevel.class, world, "entityStorage", new TransientEntitySectionManager<>(Entity.class, null));
        TestBaritone.set(ClientLevel.class, world, "dragonParts", new ArrayList<>());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        player = TestBaritone.allocate(TestPlayer.class);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Entity.class, player, "level", world);
        TestBaritone.set(Entity.class, player, "eyeHeight", 1.62F);
        standAt(15, 64, 15); // too far away to reach any of it
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getGameType":
                    return GameType.SURVIVAL;
                case "getBlockReachDistance":
                    return 4.5;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }
        for (int x = 0; x < SIZE; x++) {
            for (int y = 64; y < 64 + SIZE; y++) {
                for (int z = 0; z < SIZE; z++) {
                    put(x, y, z, Blocks.STONE);
                }
            }
        }
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "minecraft":
                    return mc;
                case "player":
                    return player;
                case "playerController":
                    return controller;
                case "world":
                    return world;
                case "worldData": // there is no cache
                    return null;
                case "playerFeet":
                    return feet;
                case "playerRotations":
                    return new Rotation(0, 0);
                case "isLookingAt":
                    return args[0].equals(lookingAt);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", ctx);
        TestBaritone.set(baritone.getLookBehavior().getAimProcessor().getClass().getSuperclass(), baritone.getLookBehavior().getAimProcessor(), "ctx", ctx);
        builder = new BuilderProcess(baritone);
        TestWorld.joinGame(player); // what can be reached is asked of the one in the game
        restore.add(TestWorld::leaveGame);
    }

    @After
    public void restore() {
        restore.forEach(Runnable::run);
    }

    private void put(int x, int y, int z, Block block) {
        chunk.getSections()[(y + 64) >> 4].setBlockState(x, y & 15, z, block.defaultBlockState(), false);
    }

    private void standAt(int x, int y, int z) {
        feet = new BetterBlockPos(x, y, z);
        TestBaritone.set(Entity.class, player, "position", new Vec3(x + 0.5, y, z + 0.5));
        player.xo = x + 0.5;
        player.yo = y;
        player.zo = z + 0.5;
    }

    private PathingCommand start() {
        builder.build("cube", new FillSchematic(SIZE, SIZE, SIZE, Blocks.STONE.defaultBlockState()), new Vec3i(0, 64, 0));
        return builder.onTick(false, true);
    }

    private boolean clicks() {
        return baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_LEFT);
    }

    private void assertSays(String start) {
        assertTrue("says " + chat, chat.stream().anyMatch(line -> line.contains(start)));
    }

    private void goesTo(int x, int y, int z) {
        player.getInventory().setItem(0, new ItemStack(Items.RED_CARPET, 64));
        builder.build("carpet", new FillSchematic(1, 1, 1, Blocks.RED_CARPET.defaultBlockState()), new Vec3i(x, y, z));
        PathingCommand command = builder.onTick(false, true);
        assertFalse("paused, says " + chat, builder.isPaused());
        assertNotNull("goes nowhere", command.goal);
    }

    @Test
    public void besideAWall() { // passes, so the rest of this is set up right
        goesTo(3, 64, 9);
    }

    @Test
    public void atTheBackOfANicheTwoDeep() {
        put(3, 65, 7, Blocks.AIR);
        put(3, 65, 6, Blocks.AIR);
        goesTo(3, 65, 6);
    }

    @Test
    public void atTheBottomOfAHoleTwoDeep() {
        put(3, 71, 3, Blocks.AIR);
        put(3, 70, 3, Blocks.AIR);
        goesTo(3, 70, 3);
    }

    @Test
    public void inARoomWithoutAWayIn() {
        for (int x = 2; x < 6; x++) {
            for (int z = 2; z < 6; z++) {
                put(x, 65, z, Blocks.AIR);
                put(x, 66, z, Blocks.AIR);
            }
        }
        goesTo(3, 65, 3);
    }
}
