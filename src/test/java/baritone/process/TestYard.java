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
import baritone.BaritoneProvider;
import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.IPlayerController;
import baritone.api.utils.Rotation;
import baritone.behavior.Behavior;
import baritone.utils.accessor.IChunkArray;
import baritone.utils.accessor.IClientChunkProvider;
import baritone.utils.accessor.ILoadedChunks;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.TickThrottler;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeAccess;
import net.minecraft.world.item.crafting.RecipePropertySet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FuelValues;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * One chunk with a floor of stone at y 63, somebody who stands in a corner of it, and Baritone's own processes for work on
 * foot. Nobody moves by themselves.
 */
final class TestYard implements AutoCloseable {

    /**
     * Never made with this constructor
     */
    private static final class Me extends LocalPlayer {

        private float tired;

        private float health;
        private int hunger;
        private boolean using;
        private boolean asleep;
        private List<ItemStack> thrown;

        private Me() {
            super(null, null, null, null, null, false, false);
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            if (getInventory() == null) {
                return ItemStack.EMPTY;
            }
            return slot == EquipmentSlot.MAINHAND ? getInventory().getSelected() : slot == EquipmentSlot.OFFHAND ? getInventory().offhand.get(0)
                    : slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR ? getInventory().armor.get(slot.getIndex()) : ItemStack.EMPTY;
        }

        @Override
        public void onEquipItem(EquipmentSlot slot, ItemStack before, ItemStack now) {}

        @Override
        public ItemEntity drop(ItemStack stack, boolean byHand) {
            thrown.add(stack.copy());
            return null;
        }

        @Override
        public void handleCreativeModeItemDrop(ItemStack stack) {}

        @Override
        public boolean isCreative() {
            return false;
        }

        @Override
        public boolean canEat(boolean always) {
            return always || hunger > 0;
        }

        @Override
        public boolean isUsingItem() {
            return using;
        }

        @Override
        public boolean isSleeping() {
            return asleep;
        }

        @Override
        public double blockInteractionRange() {
            return 4.5;
        }

        @Override
        public double entityInteractionRange() {
            return 3;
        }

        @Override
        public float getAttackStrengthScale(float ticks) {
            return 1 - tired;
        }

        @Override
        public boolean isSpectator() {
            return false; // else it asks the server's list of players
        }

        @Override
        public float getCurrentItemAttackStrengthDelay() {
            return 12.5F;
        }

        @Override
        public void setSprinting(boolean sprints) {}

        @Override
        public boolean isOnFire() {
            return false;
        }

        @Override
        public boolean isInLava() {
            return level().getBlockState(blockPosition()).is(Blocks.LAVA);
        }

        @Override
        public int getAirSupply() {
            return 300;
        }

        @Override
        public void updateTutorialInventoryAction(ItemStack carried, ItemStack clicked, ClickAction action) {}

        @Override
        public float getHealth() {
            return health;
        }

        @Override
        public boolean isFallFlying() {
            return false;
        }

        @Override
        public boolean isShiftKeyDown() {
            return false;
        }

        @Override
        public boolean isSwimming() {
            return false;
        }

        @Override
        public void closeContainer() {
            containerMenu = inventoryMenu;
        }

        @Override
        public void swing(InteractionHand hand) {}
    }

    /**
     * Never made with this constructor
     */
    private static final class Line extends FishingHook {

        private Line() {
            super(null, null);
        }

        @Override
        public Entity getHookedIn() {
            return null;
        }

        @Override
        public boolean onGround() {
            return false;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Other extends RemotePlayer {

        private GameProfile profile;

        private Other() {
            super(null, null);
        }

        @Override
        public GameProfile getGameProfile() {
            return profile;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public boolean isSpectator() {
            return false;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private ItemStack stack;

        private Drop() {
            super(null, null);
        }

        @Override
        public ItemStack getItem() {
            return stack;
        }

        @Override
        public boolean onGround() {
            return true;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Enderman extends net.minecraft.world.entity.monster.EnderMan {

        private boolean creepy;

        private Enderman() {
            super(null, null);
        }

        @Override
        public boolean isCreepy() {
            return creepy;
        }

        @Override
        public boolean isAggressive() {
            return creepy;
        }

        @Override
        public float getHealth() {
            return 40;
        }

        @Override
        public boolean isDeadOrDying() {
            return false;
        }

        @Override
        public boolean hasCustomName() {
            return false;
        }

        @Override
        public EntityType<?> getType() {
            return EntityType.ENDERMAN;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Undead extends net.minecraft.world.entity.monster.Zombie {

        private float health;

        private Undead() {
            super((net.minecraft.world.level.Level) null);
        }

        @Override
        public float getHealth() {
            return health;
        }

        @Override
        public boolean isDeadOrDying() {
            return false;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public boolean hasCustomName() {
            return false;
        }

        @Override
        public EntityType<? extends net.minecraft.world.entity.monster.Zombie> getType() {
            return EntityType.ZOMBIE;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Fuse extends net.minecraft.world.entity.monster.Creeper {

        private boolean burns;

        private Fuse() {
            super(null, null);
        }

        @Override
        public int getSwellDir() {
            return burns ? 1 : -1;
        }

        @Override
        public float getSwelling(float ticks) {
            return burns ? 0.1F : 0;
        }

        @Override
        public float getHealth() {
            return 20;
        }

        @Override
        public boolean isDeadOrDying() {
            return false;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public boolean hasCustomName() {
            return false;
        }

        @Override
        public boolean isAggressive() {
            return true;
        }

        @Override
        public EntityType<?> getType() {
            return EntityType.CREEPER;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Archer extends net.minecraft.world.entity.monster.Skeleton {

        private int draws;

        private Archer() {
            super(null, null);
        }

        @Override
        public boolean isUsingItem() {
            return draws > 0;
        }

        @Override
        public int getTicksUsingItem() {
            return draws;
        }

        @Override
        public float getHealth() {
            return 20;
        }

        @Override
        public boolean isDeadOrDying() {
            return false;
        }

        @Override
        public boolean isAlive() {
            return true;
        }

        @Override
        public boolean hasCustomName() {
            return false;
        }

        @Override
        public boolean isAggressive() {
            return true;
        }

        @Override
        public EntityType<?> getType() {
            return EntityType.SKELETON;
        }
    }

    /**
     * Never made with this constructor
     */
    private static final class Cow extends net.minecraft.world.entity.animal.Cow {

        private float health;
        private boolean named;

        private Cow() {
            super(null, null);
        }

        @Override
        public float getHealth() {
            return health;
        }

        @Override
        public boolean isDeadOrDying() {
            return health <= 0;
        }

        @Override
        public boolean hasCustomName() {
            return named;
        }

        @Override
        public EntityType<?> getType() {
            return EntityType.COW;
        }

        @Override
        public ItemStack getItemBySlot(EquipmentSlot slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean isAggressive() {
            return false;
        }
    }

    /**
     * Never made with this constructor. Every hit takes 4 points
     */
    private static final class Hits extends MultiPlayerGameMode {

        private int count;
        private int last;

        private Hits() {
            super(null, null);
        }

        @Override
        public void attack(Player player, Entity target) {
            count++;
            last = target.getId();
            if (target instanceof Cow) {
                ((Cow) target).health -= 4;
            }
        }

        @Override
        public InteractionResult useItem(Player player, InteractionHand hand) {
            ((Me) player).using = true;
            return InteractionResult.SUCCESS;
        }

        @Override
        public void releaseUsingItem(Player player) {
            ((Me) player).using = false;
        }
    }

    /**
     * Never made with this constructor. There are players, and no other entities
     */
    private static final class World extends ClientLevel {

        private World() {
            super(null, null, null, null, 0, 0, null, false, 0, 0);
        }

        private List<Entity> all;

        @Override
        public FeatureFlagSet enabledFeatures() {
            return FeatureFlags.VANILLA_SET;
        }

        @Override
        public Entity getEntity(int id) {
            return all.stream().filter(e -> e.getId() == id).findFirst().orElse(null);
        }

        @Override
        public Iterable<Entity> entitiesForRendering() {
            return all;
        }

        @Override
        public long getDayTime() {
            return 30_000;
        }

        @Override
        public int getHeight(Heightmap.Types type, int x, int z) {
            return 64;
        }

        /**
         * A furnace asks what it takes, and only a server knows
         */
        @Override
        public RecipeAccess recipeAccess() {
            return (RecipeAccess) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{RecipeAccess.class}, (proxy, method, args) -> RecipePropertySet.EMPTY);
        }

        @Override
        public FuelValues fuelValues() {
            return new FuelValues.Builder(VanillaRegistries.createLookup(), FeatureFlags.VANILLA_SET).add(Items.COAL, 1600).build(); // the rest goes by tags
        }

        @Override
        public boolean isUnobstructed(Entity except, VoxelShape shape) {
            return players().stream().noneMatch(player -> player instanceof Other && shape.bounds().intersects(player.getBoundingBox()));
        }
    }

    /**
     * Never made with this constructor. One chunk is loaded
     */
    private static final class Chunks extends ClientChunkCache implements IClientChunkProvider {

        private LevelChunk chunk;
        private LevelChunk around; // with nothing in it, once they're loaded too
        private LevelChunk missing; // what the game gives out for one that isn't there

        private Chunks() {
            super(null, 0);
        }

        @Override
        public LevelChunk getChunk(int x, int z, ChunkStatus status, boolean load) {
            return x == 0 && z == 0 ? chunk : around == null && load ? missing : around;
        }

        @Override
        public boolean hasChunk(int x, int z) {
            return x == 0 && z == 0 || around != null;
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

    final List<String> chat = new ArrayList<>();
    final Settings settings;
    final Baritone baritone;
    final Inventory inventory;
    BetterBlockPos feet;
    BlockPos lookingAt;
    int windowClicks;
    int uses;
    /**
     * What the server does after a click in a window, or with something in the hand
     */
    BiConsumer<AbstractContainerMenu, Integer> server = (menu, slot) -> {};
    Function<InteractionHand, InteractionResult> use = hand -> InteractionResult.SUCCESS;
    BiFunction<InteractionHand, BlockHitResult, InteractionResult> useOn = (hand, hit) -> InteractionResult.PASS;
    final List<ItemStack> thrown = new ArrayList<>();
    private final Me me;
    private final LevelChunk chunk;
    private final List<AbstractClientPlayer> players = new ArrayList<>();
    private final List<Runnable> restore = new ArrayList<>();
    private final Minecraft mc;
    private final List<Entity> drops = new ArrayList<>();

    TestYard() {
        settings = TestSettings.get();
        // what isn't there: food, effects, other programs
        set(settings.allowWaterBucketFall, false);
        set(settings.allowSprint, false);
        set(settings.considerPotionEffects, false);
        set(settings.distanceTrim, false);
        set(settings.notificationOnBuildFinished, false);
        set(settings.logger, message -> chat.add(message.getString()));
        // chat goes through Minecraft.execute, which does it right away on the thread of the game
        mc = Minecraft.getInstance();
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameThread", null));

        OptionInstance<Double> sensitivity = TestBaritone.allocate(OptionInstance.class);
        TestBaritone.set(OptionInstance.class, sensitivity, "value", 0.5);
        Options options = TestBaritone.allocate(Options.class);
        TestBaritone.set(Options.class, options, "sensitivity", sensitivity);
        TestBaritone.set(Options.class, options, "keyUse", new KeyMapping("test.use", 0, "test"));
        TestBaritone.set(Minecraft.class, mc, "options", options);
        TestBaritone.set(Minecraft.class, mc, "gameMode", TestBaritone.allocate(Hits.class));
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "gameMode", null));
        restore.add(() -> TestBaritone.set(Minecraft.class, mc, "options", null));

        Chunks chunks = TestBaritone.allocate(Chunks.class);
        ClientLevel world = TestBaritone.allocate(World.class);
        chunk = emptyChunk(new ChunkPos(0, 0), world);
        chunks.chunk = chunk;
        chunks.missing = emptyChunk(new ChunkPos(1, 1), world);
        TestBaritone.set(ClientLevel.class, world, "chunkSource", chunks);
        TestBaritone.set(ClientLevel.class, world, "players", players);
        TestBaritone.set(Level.class, world, "worldBorder", new WorldBorder());
        TestBaritone.set(Level.class, world, "dimension", Level.OVERWORLD);
        TestBaritone.set(Level.class, world, "dimensionTypeRegistration", VanillaRegistries.createLookup().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                put(x, 63, z, Blocks.STONE);
            }
        }

        me = TestBaritone.allocate(Me.class);
        me.health = 20;
        me.hunger = 8;
        me.thrown = thrown;
        ((World) world).all = drops;
        inventory = new Inventory(me);
        TestBaritone.set(Player.class, me, "inventory", inventory);
        TestBaritone.set(LocalPlayer.class, me, "dropSpamThrottler", new TickThrottler(20, 1480));
        TestBaritone.set(Player.class, me, "abilities", new Abilities());
        TestBaritone.set(Player.class, me, "foodData", new FoodData());
        TestBaritone.set(Player.class, me, "cooldowns", new ItemCooldowns());
        TestBaritone.set(Player.class, me, "inventoryMenu", new InventoryMenu(inventory, true, me));
        TestBaritone.set(Player.class, me, "containerMenu", me.inventoryMenu);
        TestBaritone.set(Entity.class, me, "level", world);
        TestBaritone.set(Entity.class, me, "onGround", true);
        TestBaritone.set(Entity.class, me, "eyeHeight", 1.62F);
        players.add(me);
        stand(15, 64, 15);
        IPlayerController controller = (IPlayerController) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{IPlayerController.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getGameType":
                    return GameType.SURVIVAL;
                case "getBlockReachDistance":
                    return 4.5;
                case "setHittingBlock":
                case "resetBlockRemoving":
                case "syncHeldItem":
                    return null;
                case "windowClick":
                    windowClicks++;
                    me.containerMenu.clicked((Integer) args[1], (Integer) args[2], (ClickType) args[3], me);
                    server.accept(me.containerMenu, (Integer) args[1]);
                    return null;
                case "processRightClick":
                    uses++;
                    return use.apply((InteractionHand) args[2]);
                case "processRightClickBlock":
                    uses++;
                    return useOn.apply((InteractionHand) args[2], (BlockHitResult) args[3]);
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        IPlayerContext ctx = TestBaritone.context((proxy, method, args) -> {
            switch (method.getName()) {
                case "minecraft":
                    return mc;
                case "player":
                    return me;
                case "playerController":
                    return controller;
                case "world":
                    return world;
                case "worldData": // there is no cache
                    return null;
                case "playerRotations":
                    return new Rotation(0, 0);
                case "isLookingAt":
                    return args[0].equals(lookingAt);
                case "entities":
                    return drops;
                case "entitiesStream":
                    return drops.stream();
                case "playerHead":
                    return me.getEyePosition(1);
                case "playerFeetAsVec":
                    return me.position();
                case "playerFeet":
                    return feet;
                case "playerMotion":
                    return me.getDeltaMovement();
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
        baritone = TestBaritone.with(ctx);
        TestBaritone.set(Behavior.class, baritone.getPathingBehavior(), "ctx", ctx);
        TestBaritone.set(Behavior.class, baritone.getInventoryBehavior(), "ctx", ctx);
        TestBaritone.set(Behavior.class, baritone.getLookBehavior(), "ctx", ctx);
        TestBaritone.set(baritone.getLookBehavior().getAimProcessor().getClass().getSuperclass(), baritone.getLookBehavior().getAimProcessor(), "ctx", ctx);
        TestBaritone.set(Baritone.class, baritone, "builderProcess", new BuilderProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "farmProcess", new FarmProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmWalkProcess", new SwarmWalkProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmChestProcess", new SwarmChestProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmFishProcess", new SwarmFishProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "mineProcess", new MineProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmBenchProcess", new SwarmBenchProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmUseProcess", new SwarmUseProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmHitProcess", new SwarmHitProcess(baritone));
        TestBaritone.set(Baritone.class, baritone, "swarmProcess", new SwarmProcess(baritone));
        // whoever wants to know what a player looks at asks for the Baritone of that player
        @SuppressWarnings("unchecked")
        List<IBaritone> all = (List<IBaritone>) TestBaritone.get(BaritoneProvider.class, BaritoneAPI.getProvider(), "all");
        all.add(baritone);
        restore.add(() -> all.remove(baritone));
    }

    private static LevelChunk emptyChunk(ChunkPos pos, Level world) {
        LevelChunkSection[] sections = new LevelChunkSection[24];
        for (int i = 0; i < sections.length; i++) {
            sections[i] = new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES), null);
        }
        LevelChunk chunk = TestBaritone.allocate(LevelChunk.class);
        TestBaritone.set(ChunkAccess.class, chunk, "sections", sections);
        TestBaritone.set(ChunkAccess.class, chunk, "chunkPos", pos);
        TestBaritone.set(ChunkAccess.class, chunk, "levelHeightAccessor", LevelHeightAccessor.create(-64, 384));
        TestBaritone.set(LevelChunk.class, chunk, "level", world);
        return chunk;
    }

    /**
     * The chunks around this one are loaded too. There's nothing in them
     */
    void surround() {
        ((Chunks) world().getChunkSource()).around = emptyChunk(new ChunkPos(1, 1), me.level());
    }

    /**
     * For a test that isn't run by whoever made this
     */
    void isHere() {
        TestBaritone.set(Minecraft.class, mc, "gameThread", Thread.currentThread());
    }

    SwarmGround ground() {
        return (SwarmGround) TestBaritone.get(SwarmProcess.class, baritone.getSwarmProcess(), "ground");
    }

    <T> void set(Settings.Setting<T> setting, T value) {
        T before = setting.value;
        restore.add(0, () -> setting.value = before);
        setting.value = value;
    }

    void put(int x, int y, int z, Block block) {
        put(x, y, z, block.defaultBlockState());
    }

    void put(int x, int y, int z, BlockState state) {
        chunk.getSections()[(y + 64) >> 4].setBlockState(x, y & 15, z, state, false);
    }

    void stand(int x, int y, int z) {
        feet = new BetterBlockPos(x, y, z);
        TestBaritone.set(Entity.class, me, "position", new Vec3(x + 0.5, y, z + 0.5));
        TestBaritone.set(Entity.class, me, "blockPosition", new BlockPos(x, y, z));
        TestBaritone.set(Entity.class, me, "bb", body(x + 0.5, y, z + 0.5));
    }

    /**
     * Nothing can be put where it stands
     */
    void takeRoom() {
        TestBaritone.set(Entity.class, me, "bb", body(me.position().x, me.position().y, me.position().z));
    }

    /**
     * Anywhere, also between two blocks and on top of half a one
     */
    void standAt(double x, double y, double z) {
        feet = new BetterBlockPos(x, y + 0.1251, z);
        TestBaritone.set(Entity.class, me, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, me, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, me, "bb", body(x, y, z));
    }

    Vec3 position() {
        return me.position();
    }

    /**
     * One tick of walking to where something wants it to look, up steps and against walls as in the game, and onto what is there
     */
    void walk(boolean jump) {
        Vec3 from = me.position();
        Vec3 way = Vec3.directionFromRotation(0, yaw()).scale(0.2);
        double floor = Math.max(floor(from.x + way.x, from.y + (jump ? 1.25 : 0.6), from.z + way.z), 60);
        me.horizontalCollision = !isFree(from.x + way.x, floor, from.z + way.z);
        if (me.horizontalCollision) {
            standAt(from.x, floor(from.x, from.y, from.z), from.z);
        } else {
            standAt(from.x + way.x, floor, from.z + way.z);
        }
    }

    /**
     * Straight to the nearest place where it can stand and that this goal takes. A path would end there
     */
    void go(Goal goal) {
        BlockPos.betweenClosedStream(1, 62, 1, 14, 67, 14).map(BlockPos::immutable)
                .filter(pos -> goal.isInGoal(pos.getX(), pos.getY(), pos.getZ()) && floor(pos.getX() + 0.45, pos.getY(), pos.getZ() + 0.5) == pos.getY()
                        && isFree(pos.getX() + 0.45, pos.getY(), pos.getZ() + 0.5))
                .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(me.position())))
                .ifPresent(pos -> standAt(pos.getX() + 0.45, pos.getY(), pos.getZ() + 0.5)); // nobody stops right in the middle
    }

    private AABB body(double x, double y, double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3).deflate(1e-6);
    }

    private boolean isFree(double x, double y, double z) {
        return BlockPos.betweenClosedStream(body(x, y, z)).allMatch(pos -> world().getBlockState(pos).getCollisionShape(world(), pos).toAabbs().stream()
                .noneMatch(box -> box.move(pos).intersects(body(x, y, z))));
    }

    /**
     * The top of the highest thing below its feet that starts no higher than this
     */
    private double floor(double x, double y, double z) {
        double top = -64;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(x - 0.3, y - 4, z - 0.3), BlockPos.containing(x + 0.3, y, z + 0.3))) {
            for (AABB box : world().getBlockState(pos).getCollisionShape(world(), pos).toAabbs()) {
                AABB at = box.move(pos);
                if (at.maxY <= y && at.minX < x + 0.3 && at.maxX > x - 0.3 && at.minZ < z + 0.3 && at.maxZ > z - 0.3) {
                    top = Math.max(top, at.maxY);
                }
            }
        }
        return top;
    }

    Level world() {
        return me.level();
    }

    void hurt(int ticks) {
        me.hurtTime = ticks;
    }

    void health(float health) {
        me.health = health;
    }

    void someoneAt(String name, double x, double y, double z) {
        Other other = TestBaritone.allocate(Other.class);
        other.profile = new GameProfile(new UUID(0, name.hashCode()), name);
        TestBaritone.set(Entity.class, other, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, other, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, other, "bb", new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3));
        other.xo = x;
        other.yo = y;
        other.zo = z;
        players.add(other);
    }

    void someoneInTheWayAt(String name, double x, double y, double z) {
        someoneAt(name, x, y, z);
        Entity other = players.get(players.size() - 1);
        other.blocksBuilding = true;
        drops.add(other);
    }

    /**
     * The same, and among everything that moves here
     */
    int player(double x, double y, double z) {
        someoneAt("somebody", x, y, z);
        Entity other = players.get(players.size() - 1);
        TestBaritone.set(Entity.class, other, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, other, "level", me.level());
        drops.add(other);
        return other.getId();
    }

    /**
     * Something that lies there
     */
    void name(int cow) {
        drops.stream().filter(e -> e.getId() == cow).forEach(e -> ((Cow) e).named = true);
    }

    int drop(ItemStack stack, double x, double y, double z) {
        Drop drop = TestBaritone.allocate(Drop.class);
        drop.stack = stack;
        TestBaritone.set(Entity.class, drop, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, drop, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, drop, "blockPosition", BlockPos.containing(x, y, z));
        drops.add(drop);
        return drop.getId();
    }

    void open(AbstractContainerMenu window) {
        me.containerMenu = window;
    }

    AbstractContainerMenu bag() {
        return me.inventoryMenu;
    }

    /**
     * As if it had just hit something
     */
    void tire(float by) {
        me.tired = by;
    }

    Player me() {
        return me;
    }

    /**
     * A cow with 10 points of health, and the number that the game has for it
     */
    int cow(double x, double y, double z) {
        Cow cow = TestBaritone.allocate(Cow.class);
        cow.health = 10;
        TestBaritone.set(Entity.class, cow, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, cow, "level", me.level());
        TestBaritone.set(Entity.class, cow, "eyeHeight", 1.3F);
        TestBaritone.set(Entity.class, cow, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, cow, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, cow, "bb", new AABB(x - 0.45, y, z - 0.45, x + 0.45, y + 1.4, z + 0.45));
        drops.add(cow);
        return cow.getId();
    }

    /**
     * Not angry yet
     */
    int enderman(double x, double y, double z) {
        Enderman enderman = TestBaritone.allocate(Enderman.class);
        TestBaritone.set(Entity.class, enderman, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, enderman, "level", me.level());
        TestBaritone.set(Entity.class, enderman, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, enderman, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, enderman, "eyeHeight", 2.55F);
        TestBaritone.set(Entity.class, enderman, "bb", new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 2.9, z + 0.3));
        drops.add(enderman);
        return enderman.getId();
    }

    int zombie(double x, double y, double z) {
        Undead zombie = TestBaritone.allocate(Undead.class);
        zombie.health = 20;
        TestBaritone.set(Entity.class, zombie, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, zombie, "level", me.level());
        TestBaritone.set(Entity.class, zombie, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, zombie, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, zombie, "eyeHeight", 1.74F);
        TestBaritone.set(Entity.class, zombie, "bb", new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.95, z + 0.3));
        drops.add(zombie);
        return zombie.getId();
    }

    void wound(int zombie, float health) {
        drops.stream().filter(e -> e.getId() == zombie).forEach(e -> ((Undead) e).health = health);
    }

    int creeper(double x, double y, double z) {
        return foe(TestBaritone.allocate(Fuse.class), 1.45F, 1.7, x, y, z);
    }

    void light(int creeper) {
        drops.stream().filter(e -> e.getId() == creeper).forEach(e -> ((Fuse) e).burns = true);
    }

    int skeleton(double x, double y, double z) {
        return foe(TestBaritone.allocate(Archer.class), 1.74F, 1.99, x, y, z);
    }

    /**
     * For how long it has drawn its bow, 0 if it doesn't
     */
    void draw(int skeleton, int ticks) {
        drops.stream().filter(e -> e.getId() == skeleton).forEach(e -> ((Archer) e).draws = ticks);
    }

    private int foe(Entity foe, float eyes, double height, double x, double y, double z) {
        TestBaritone.set(Entity.class, foe, "id", 1000 + drops.size());
        TestBaritone.set(Entity.class, foe, "level", me.level());
        TestBaritone.set(Entity.class, foe, "position", new Vec3(x, y, z));
        TestBaritone.set(Entity.class, foe, "blockPosition", BlockPos.containing(x, y, z));
        TestBaritone.set(Entity.class, foe, "eyeHeight", eyes);
        TestBaritone.set(Entity.class, foe, "bb", new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + height, z + 0.3));
        drops.add(foe);
        return foe.getId();
    }

    void annoy(int enderman) {
        drops.stream().filter(e -> e.getId() == enderman).forEach(e -> ((Enderman) e).creepy = true);
    }

    float yaw() {
        Object target = TestBaritone.get(baritone.getLookBehavior().getClass(), baritone.getLookBehavior(), "target");
        return ((Rotation) TestBaritone.get(target.getClass(), target, "rotation")).getYaw();
    }

    /**
     * How far down something wants it to look
     */
    float pitch() {
        Object target = TestBaritone.get(baritone.getLookBehavior().getClass(), baritone.getLookBehavior(), "target");
        return ((Rotation) TestBaritone.get(target.getClass(), target, "rotation")).getPitch();
    }

    int hits() {
        return ((Hits) mc.gameMode).count;
    }

    /**
     * Whom it hit last
     */
    int lastHit() {
        return ((Hits) mc.gameMode).last;
    }

    void hunger(int hunger) {
        me.hunger = hunger;
    }

    void using(boolean using) {
        me.using = using;
    }

    void asleep(boolean asleep) {
        me.asleep = asleep;
    }

    boolean holdsUseKey() {
        return mc.options.keyUse.isDown();
    }

    void closeChest() {
        me.containerMenu = me.inventoryMenu;
    }

    boolean isOpen() {
        return me.containerMenu != me.inventoryMenu;
    }

    /**
     * It comes down at 7, 64, 8, right on top of the water if there is any
     */
    void throwLine(boolean wet) {
        put(7, 63, 8, wet ? Blocks.WATER : Blocks.STONE);
        Line line = TestBaritone.allocate(Line.class);
        TestBaritone.set(Entity.class, line, "blockPosition", new BlockPos(7, 64, 8));
        TestBaritone.set(Entity.class, line, "id", 77);
        me.fishing = line;
    }

    void reelIn() {
        me.fishing = null;
    }

    /**
     * The word of the server on that
     */
    void bite(boolean bites) {
        baritone.getSwarmFishProcess().heard(new ClientboundSetEntityDataPacket(77, List.of(
                new SynchedEntityData.DataValue<>(5, EntityDataSerializers.BOOLEAN, !bites),
                new SynchedEntityData.DataValue<>(8, EntityDataSerializers.INT, 0),
                new SynchedEntityData.DataValue<>(9, EntityDataSerializers.BOOLEAN, bites))));
    }

    void pickUp() {
        drops.clear();
    }

    /**
     * A file in the schematics folder, in the format of Sponge's second version
     */
    void file(String name, BlockState[][][] xzy) {
        int width = xzy.length;
        int length = xzy[0].length;
        int height = xzy[0][0].length;
        CompoundTag palette = new CompoundTag();
        List<BlockState> known = new ArrayList<>();
        byte[] data = new byte[width * length * height];
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    BlockState state = xzy[x][z][y];
                    if (!known.contains(state)) {
                        palette.putInt(BlockStateParser.serialize(state), known.size());
                        known.add(state);
                    }
                    data[(y * length + z) * width + x] = (byte) known.indexOf(state);
                }
            }
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 2);
        tag.putInt("DataVersion", 4189);
        tag.putShort("Width", (short) width);
        tag.putShort("Height", (short) height);
        tag.putShort("Length", (short) length);
        tag.put("Palette", palette);
        tag.putByteArray("BlockData", data);
        try {
            File folder = new File(mc.gameDirectory, "schematics");
            Files.createDirectories(folder.toPath());
            File file = new File(folder, name);
            long before = file.lastModified();
            NbtIo.writeCompressed(tag, file.toPath());
            if (file.lastModified() <= before && !file.setLastModified(before + 1000)) { // twice within a millisecond
                throw new IOException("can't tell when it changed");
            }
            restore.add(() -> {
                file.delete();
                folder.delete();
            });
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        restore.forEach(Runnable::run);
    }
}
