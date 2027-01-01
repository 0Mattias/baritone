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

package baritone;

import baritone.api.cache.IWorldData;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

/**
 * One chunk of air at 0, 0, to put blocks in, and a player to stand in it, for asking a movement what it does there.
 * <p>
 * Nothing moves by itself. The player is where the test puts them, and looks at what the test says.
 */
public final class TestWorld implements IPlayerContext {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    private final Minecraft minecraft;
    private final Body player;
    private final ClientLevel level;
    private final LevelChunkSection[] sections = new LevelChunkSection[HEIGHT / 16];
    private final List<Entity> entities = new ArrayList<>();
    private BlockPos lookingAt;

    /**
     * Never made with this constructor
     */
    private static final class Chunks extends ClientChunkCache {

        private LevelChunk chunk;
        private LevelChunk empty;

        private Chunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return x == 0 && z == 0 ? chunk : load ? empty : null; // the game too has an empty one for what isn't there
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Body extends LocalPlayer {

        private boolean levitating;
        private float digSpeed;

        private Body() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public boolean isShiftKeyDown() {
            return input != null && super.isShiftKeyDown(); // no keys at all unless the test gives it some
        }

        // the rest would look at more of the player than there is
        @Override
        public float getSpeed() {
            return 0.1F;
        }

        @Override
        public float getDestroySpeed(BlockState state) {
            return digSpeed;
        }

        @Override
        public boolean hasCorrectToolForDrops(BlockState state) {
            return !state.requiresCorrectToolForDrops();
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean hasEffect(Holder<MobEffect> effect) {
            return levitating && effect == MobEffects.LEVITATION;
        }

        @Override
        public boolean isInLava() {
            return false;
        }

        @Override
        public boolean isDeadOrDying() {
            return false;
        }

        @Override
        public boolean onClimbable() { // which blocks those are is in the data packs, and there are none
            BlockPos in = blockPosition();
            return in != null && (level().getBlockState(in).is(Blocks.LADDER) || level().getBlockState(in).is(Blocks.VINE));
        }

        @Override
        public boolean isSwimming() {
            return false;
        }
    }

    public TestWorld() {
        TestSettings.get(); // before anything of the game is touched
        minecraft = TestBaritone.allocate(Minecraft.class);
        player = TestBaritone.allocate(Body.class);
        level = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Minecraft.class, minecraft, "gameThread", Thread.currentThread());

        BlockState air = Blocks.AIR.defaultBlockState();
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, air, PalettedContainer.Strategy.SECTION_STATES), null);
        }
        Chunks chunks = TestBaritone.allocate(Chunks.class);
        chunks.chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunks.chunk, "chunkPos", new ChunkPos(0, 0));
        TestBaritone.set(ChunkAccess.class, chunks.chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunks.chunk, "levelHeightAccessor", LevelHeightAccessor.create(MIN_Y, HEIGHT));
        TestBaritone.set(LevelChunk.class, chunks.chunk, "level", level);

        DimensionType dimension = new DimensionType(OptionalLong.empty(), true, false, false, true, 1, true,
                false, MIN_Y, HEIGHT, HEIGHT, BlockTags.INFINIBURN_OVERWORLD, BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0,
                new DimensionType.MonsterSettings(false, true, ConstantInt.of(0), 0));
        TestBaritone.set(Level.class, level, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, level, "dimensionTypeRegistration", Holder.direct(dimension));
        LevelChunkSection[] none = new LevelChunkSection[sections.length];
        for (int i = 0; i < none.length; i++) {
            none[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, air, PalettedContainer.Strategy.SECTION_STATES), null);
        }
        chunks.empty = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunks.empty, "sections", none);
        TestBaritone.set(ChunkAccess.class, chunks.empty, "levelHeightAccessor", LevelHeightAccessor.create(MIN_Y, HEIGHT));
        TestBaritone.set(LevelChunk.class, chunks.empty, "level", level);
        TestBaritone.set(ClientLevel.class, level, "chunkSource", chunks);

        TestBaritone.set(Entity.class, player, "level", level);
        TestBaritone.set(Entity.class, player, "eyeHeight", 1.62F);
        TestBaritone.set(Entity.class, player, "deltaMovement", Vec3.ZERO);
        TestBaritone.set(Player.class, player, "inventory", new Inventory(player));
        TestBaritone.set(Player.class, player, "abilities", new Abilities());
    }

    public void set(int x, int y, int z, BlockState state) {
        sections[(y - MIN_Y) >> 4].setBlockState(x, y & 15, z, state, false);
    }

    /**
     * With this speed and nothing in the hand. 1 is the usual one, and 0.2 the one while floating
     */
    public void digAt(float speed) {
        player.digSpeed = speed;
    }

    public void levitate(boolean levitating) {
        player.levitating = levitating;
    }

    public void add(Entity entity) {
        entities.add(entity);
    }

    public void standAt(double x, double y, double z) {
        TestBaritone.set(Entity.class, player, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, player, "bb", new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3));
        player.xo = x;
        player.yo = y;
        player.zo = z;
    }

    /**
     * What can be reached is asked of the Baritone that has this player, which is the one of {@link Baritone#settings()}
     * once this player is in its game. Everyone who does this has to {@link #leaveGame()} afterwards
     */
    public void joinGame() {
        joinGame(player);
    }

    public static void joinGame(LocalPlayer player) {
        OptionInstance<?> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "options", options);
        Minecraft.getInstance().player = player;
    }

    public static void leaveGame() {
        Minecraft.getInstance().player = null;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "options", null);
    }

    /**
     * What is under the crosshair, or null when nothing is
     */
    public void lookAt(BlockPos pos) {
        lookingAt = pos;
    }

    @Override
    public Minecraft minecraft() {
        return minecraft;
    }

    @Override
    public LocalPlayer player() {
        return player;
    }

    @Override
    public IPlayerController playerController() {
        return TestBaritone.controller(GameType.SURVIVAL);
    }

    @Override
    public Level world() {
        return level;
    }

    @Override
    public Iterable<Entity> entities() {
        return entities;
    }

    @Override
    public IWorldData worldData() {
        return null;
    }

    @Override
    public HitResult objectMouseOver() {
        return lookingAt == null ? null : new BlockHitResult(Vec3.atCenterOf(lookingAt), Direction.NORTH, lookingAt, false);
    }

    @Override
    public BetterBlockPos viewerPos() {
        return playerFeet();
    }
}
