package baritone.rules;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** The game's own server, in this process, with players that are moved by packets like any other. Nobody connects to it. */
public final class GameWorld {

    static MinecraftServer server;
    static ServerLevel level;
    static final List<Client> clients = new ArrayList<>();
    static long ticks;

    static void open() throws Exception {
        if (server != null) {
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        final LevelStorageSource.LevelStorageAccess access = LevelStorageSource.createDefault(Files.createTempDirectory("rules")).createAccess("rules");
        final PackRepository packs = ServerPacksSource.createVanillaTrustedRepository();
        final Class<?> type = Class.forName("net.minecraft.gametest.framework.GameTestServer");
        Method create = null;
        for (final Method m : type.getDeclaredMethods()) {
            if (m.getName().equals("create") && Modifier.isStatic(m.getModifiers())) {
                create = m;
            }
        }
        System.out.println("SIGN " + create);
        final Class<?>[] wants = create.getParameterTypes();
        final Object[] args = new Object[wants.length];
        for (int i = 0; i < wants.length; i++) {
            if (wants[i] == Thread.class) {
                args[i] = Thread.currentThread();
            } else if (wants[i].isInstance(access)) {
                args[i] = access;
            } else if (wants[i].isInstance(packs)) {
                args[i] = packs;
            } else if (Collection.class.isAssignableFrom(wants[i])) {
                args[i] = List.of(test());
            } else if (wants[i] == BlockPos.class) {
                args[i] = new BlockPos(0, -60, 0);
            }
        }
        create.setAccessible(true);
        server = (MinecraftServer) create.invoke(null, args);
        final Method init = type.getDeclaredMethod("initServer");
        init.setAccessible(true);
        System.out.println("SIGN init " + init.invoke(server));
        level = server.overworld();
        System.out.println("SIGN pvp " + server.isPvpAllowed());
        server.setPvpAllowed(true);
        for (int x = -6; x <= 40; x++) {
            for (int z = -3; z <= 3; z++) {
                level.setChunkForced(x, z, true);
                level.getChunk(x, z);
            }
        }
        run(40);
    }

    private static Object test() throws Exception {
        final Class<?> f = Class.forName("net.minecraft.gametest.framework.TestFunction");
        for (final var c : f.getDeclaredConstructors()) {
            System.out.println("SIGN " + c);
        }
        final var c = f.getDeclaredConstructors()[0];
        c.setAccessible(true);
        final Class<?>[] p = c.getParameterTypes();
        final Object[] a = new Object[p.length];
        for (int i = 0; i < p.length; i++) {
            a[i] = p[i] == String.class ? "x" : p[i] == int.class ? (Object) 1 : p[i] == long.class ? (Object) 1L : p[i] == boolean.class ? (Object) false
                    : p[i] == Consumer.class ? (Consumer<Object>) x -> {} : p[i].isEnum() ? p[i].getEnumConstants()[0] : null;
        }
        return c.newInstance(a);
    }

    static void tasks() {
        try {
            final Method all = net.minecraft.util.thread.BlockableEventLoop.class.getDeclaredMethod("runAllTasks");
            all.setAccessible(true);
            all.invoke(server);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One tick of the server in the game's order: what players sent, then the world, then the players themselves. */
    static void tick() {
        ticks++;
        tasks();
        level.tick(() -> true);
        for (final Client c : clients) {
            c.net.tick();
        }
        for (final Client c : clients) { // or nobody is told about anybody else
            c.net.chunkSender.sendNextChunks(c.p);
            c.net.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64));
        }
    }

    static void run(final int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    static Holder<Enchantment> enchantment(final ResourceKey<Enchantment> key) {
        return server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    static ItemStack item(final Item item, final Object... enchantments) {
        final ItemStack s = new ItemStack(item);
        for (int i = 0; i < enchantments.length; i += 2) {
            @SuppressWarnings("unchecked") final ResourceKey<Enchantment> k = (ResourceKey<Enchantment>) enchantments[i];
            s.enchant(enchantment(k), (Integer) enchantments[i + 1]);
        }
        return s;
    }

    /** A player and what its client would know and send. */
    static final class Client {
        final ServerPlayer p;
        final Connection wire;
        final ServerGamePacketListenerImpl net;
        final List<Packet<?>> got = new ArrayList<>();
        Vec3 pos;
        Vec3 vel = Vec3.ZERO;
        float yaw;
        float pitch;
        int sequence;

        /** Somebody who comes back, with nothing answered yet: no teleport taken, and not said to have loaded. */
        Client(final GameProfile who) {
            final CommonListenerCookie cookie = CommonListenerCookie.createInitial(who, false);
            this.p = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
            this.wire = new Connection(PacketFlow.SERVERBOUND) {
                @Override
                public void send(final Packet<?> packet, final PacketSendListener listener, final boolean flush) {
                    got.add(packet);
                }
            };
            new EmbeddedChannel(this.wire);
            server.getPlayerList().placeNewPlayer(this.wire, this.p, cookie);
            this.net = this.p.connection;
            this.pos = this.p.position();
            this.yaw = this.p.getYRot();
            this.pitch = this.p.getXRot();
            clients.add(this);
        }

        void loaded() {
            this.net.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        }

        /** As when the connection closes. */
        void leave() {
            this.net.onDisconnect(new DisconnectionDetails(Component.literal("Quitting")));
            clients.remove(this);
        }

        Client(final String name, final Vec3 at) {
            final CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
            this.p = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
            this.wire = new Connection(PacketFlow.SERVERBOUND) {
                @Override
                public void send(final Packet<?> packet, final PacketSendListener listener, final boolean flush) {
                    got.add(packet);
                }
            };
            new EmbeddedChannel(this.wire);
            server.getPlayerList().placeNewPlayer(this.wire, this.p, cookie);
            this.net = this.p.connection;
            this.p.setGameMode(GameType.SURVIVAL);
            this.accept();
            this.net.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
            clients.add(this);
            this.put(at);
            run(65); // whoever has just joined can't be hurt
            this.put(at);
        }

        void accept() {
            for (final Packet<?> g : new ArrayList<>(this.got)) {
                if (g instanceof ClientboundPlayerPositionPacket t) {
                    this.net.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(t.id()));
                }
            }
            this.got.clear();
        }

        void put(final Vec3 at) {
            this.p.teleportTo(at.x, at.y, at.z);
            this.accept();
            this.pos = at;
            this.vel = Vec3.ZERO;
            this.p.setDeltaMovement(Vec3.ZERO);
            this.p.resetFallDistance();
            this.p.stopFallFlying();
        }

        void heal() {
            this.p.removeAllEffects();
            this.p.setHealth(this.p.getMaxHealth());
            this.p.setAbsorptionAmount(0);
            this.p.invulnerableTime = 0;
            this.p.getFoodData().setFoodLevel(20);
        }

        void hugeHealth() {
            this.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
            this.p.setHealth(1024);
        }

        void wear(final ItemStack head, final ItemStack chest, final ItemStack legs, final ItemStack feet) {
            this.p.setItemSlot(EquipmentSlot.HEAD, head);
            this.p.setItemSlot(EquipmentSlot.CHEST, chest);
            this.p.setItemSlot(EquipmentSlot.LEGS, legs);
            this.p.setItemSlot(EquipmentSlot.FEET, feet);
        }

        void move(final boolean ground) {
            this.net.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(this.pos.x, this.pos.y, this.pos.z, this.yaw, this.pitch, ground, false));
        }

        void look(final Vec3 l) {
            this.pitch = (float) Math.toDegrees(-Math.asin(l.y / l.length()));
            this.yaw = (float) Math.toDegrees(Math.atan2(-l.x, l.z));
        }

        void slot(final int i) {
            this.net.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(i));
        }

        void use(final InteractionHand hand) {
            this.net.handleUseItem(new ServerboundUseItemPacket(hand, this.sequence++, this.yaw, this.pitch));
        }

        void attack(final Entity e) {
            this.net.handleInteract(ServerboundInteractPacket.createAttackPacket(e, false));
        }

        void glide() {
            this.net.handlePlayerCommand(new ServerboundPlayerCommandPacket(this.p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }

        /** What the server told this client about its own movement since the last call, or null. */
        Vec3 pushed() {
            Vec3 v = null;
            for (final Packet<?> g : this.got) {
                if (g instanceof ClientboundSetEntityMotionPacket m && m.getId() == this.p.getId()) {
                    v = new Vec3(m.getXa(), m.getYa(), m.getZa());
                }
            }
            this.got.clear();
            return v;
        }
    }

    static String f(final double d) {
        return String.format(java.util.Locale.ROOT, "%.4f", d);
    }

    static String f(final Vec3 v) {
        return v == null ? "none" : f(v.x) + "," + f(v.y) + "," + f(v.z);
    }
}
