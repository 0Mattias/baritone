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

package baritone.process.elytra;

import baritone.Baritone;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.cache.IWorldData;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.process.elytra.pathfinder.Chunk;
import baritone.utils.accessor.IFireworkRocketEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * As much of a game as the elytra needs to look for a path: a world that only knows which dimension it is, a player, and
 * the queue of what other threads want the game's thread to do. The thread that makes this is the game's.
 */
public final class ElytraTestGame implements IPlayerContext {

    public static final class TestPlayer extends LocalPlayer {

        public boolean gliding;

        private TestPlayer() {
            super(null, null, null, null, null, net.minecraft.world.entity.player.Input.EMPTY, false, null);
        }

        /** Entity asks something of its own for that here, which isn't there without a constructor */
        @Override
        public boolean isInLava() {
            return false;
        }

        @Override
        public boolean isFallFlying() {
            return gliding;
        }

        @Override
        public ChunkPos chunkPosition() {
            return new ChunkPos(0, 0);
        }
    }

    /** Never made with this constructor */
    public static final class TestFirework extends FireworkRocketEntity implements IFireworkRocketEntity {

        public LivingEntity player;

        private TestFirework() {
            super(null, null);
        }

        @Override
        public LivingEntity getBoostedEntity() {
            return player;
        }
    }

    /** Never made with this constructor */
    private static final class TestMinecraft extends Minecraft {

        private Thread thread;
        private Queue<Runnable> queue;

        private TestMinecraft() {
            super(null);
        }

        // as the game does it: at once on its own thread, and later from any other
        @Override
        public void execute(Runnable task) {
            if (Thread.currentThread() == thread) {
                task.run();
            } else {
                queue.add(task);
            }
        }
    }

    public final Baritone baritone;
    public final TestPlayer player;
    public TestFirework firework; // the one that is burning, if any
    private final TestMinecraft minecraft;
    private final ClientLevel world;
    private final Consumer<Component> logger;

    public ElytraTestGame(ResourceKey<Level> dimension, ResourceKey<DimensionType> type) {
        logger = TestSettings.get().logger.value;
        TestSettings.get().logger.value = message -> {};
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());

        minecraft = TestBaritone.allocate(TestMinecraft.class);
        minecraft.thread = Thread.currentThread();
        minecraft.queue = new ConcurrentLinkedQueue<>();
        player = TestBaritone.allocate(TestPlayer.class);
        world = TestBaritone.allocate(ClientLevel.class);
        TestBaritone.set(Level.class, world, "dimension", dimension);
        TestBaritone.set(ClientLevel.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(type));
        TestBaritone.set(Entity.class, player, "level", world);
        baritone = TestBaritone.with(this);
    }

    public void close() {
        TestSettings.get().logger.value = logger;
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    public void lightFirework() {
        firework = TestBaritone.allocate(TestFirework.class);
        firework.player = player;
    }

    public void standAt(Vec3 pos) {
        TestBaritone.set(Entity.class, player, "position", pos);
    }

    /** Whether another thread wants something done on the game's */
    public boolean hasQueued() {
        return !minecraft.queue.isEmpty();
    }

    public void runQueue() {
        for (Runnable task = minecraft.queue.poll(); task != null; task = minecraft.queue.poll()) {
            task.run();
        }
    }

    /** Goes on with the game until this is done, and throws what it ended with */
    public <T> T await(CompletableFuture<T> future) throws InterruptedException {
        for (long end = System.nanoTime() + 30_000_000_000L; !future.isDone(); Thread.sleep(1)) {
            if (System.nanoTime() > end) {
                throw new AssertionError("still not done");
            }
            runQueue();
        }
        return future.join();
    }

    /** A chunk of rock from the bottom of the world up to a height, and air above it */
    static Chunk ground(int height) {
        Chunk chunk = new Chunk();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    chunk.setBlock(x, y, z, true);
                }
            }
        }
        return chunk;
    }

    /** Fills the chunk of a block and those around it with rock, except for the cube of 4 blocks that the block is in */
    public static void closeIn(NetherPathfinderContext terrain, BlockPos pos) {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                terrain.context.insertChunk((pos.getX() >> 4) + x, (pos.getZ() >> 4) + z, ground(Chunk.HEIGHT));
            }
        }
        Chunk chunk = terrain.context.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        for (int i = 0; i < 64; i++) {
            chunk.setBlock((pos.getX() & 12) + (i & 3), (pos.getY() - terrain.minY & ~3) + (i >> 2 & 3), (pos.getZ() & 12) + (i >> 4), false);
        }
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
        return null;
    }

    @Override
    public Level world() {
        return world;
    }

    @Override
    public Stream<Entity> entitiesStream() {
        return firework == null ? Stream.empty() : Stream.of(firework);
    }

    @Override
    public IWorldData worldData() {
        return null;
    }

    @Override
    public HitResult objectMouseOver() {
        return null;
    }

    @Override
    public BetterBlockPos playerFeet() {
        return new BetterBlockPos(player.position().x, player.position().y + 0.1251, player.position().z);
    }

    @Override
    public BetterBlockPos viewerPos() {
        return playerFeet();
    }
}
