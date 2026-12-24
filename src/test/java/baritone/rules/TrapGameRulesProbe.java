package baritone.rules;

import baritone.process.swarm.SwarmAir;
import baritone.rules.GameWorld.Client;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static baritone.rules.GameWorld.*;

public class TrapGameRulesProbe {

    interface Try {
        void run() throws Exception;
    }

    static void part(final String name, final Try t) {
        System.out.println("PART " + name);
        try {
            t.run();
        } catch (Throwable e) {
            System.out.println("FAILED " + name + ": " + e);
            for (int i = 0; i < Math.min(8, e.getStackTrace().length); i++) {
                System.out.println("  at " + e.getStackTrace()[i]);
            }
        }
    }

    static void say(final String s) {
        System.out.println("RULE " + s);
    }

    static ItemStack prot(final Item i) {
        return item(i, Enchantments.PROTECTION, 4);
    }

    static void flying(final Client c) {
        c.wear(prot(Items.NETHERITE_HELMET), item(Items.ELYTRA, Enchantments.UNBREAKING, 3), prot(Items.NETHERITE_LEGGINGS), prot(Items.NETHERITE_BOOTS));
    }

    static ItemStack mace(final int density, final int wind) {
        final ItemStack s = new ItemStack(Items.MACE);
        if (density > 0) s.enchant(enchantment(Enchantments.DENSITY), density);
        if (wind > 0) s.enchant(enchantment(Enchantments.WIND_BURST), wind);
        return s;
    }

    static void step(final Client c, final Vec3 look, final boolean boosted) {
        c.look(look);
        if (c.p.isFallFlying()) {
            c.vel = SwarmAir.glide(c.vel, look.normalize(), boosted);
        } else {
            c.vel = new Vec3(c.vel.x * 0.91, (c.vel.y - 0.08) * 0.98, c.vel.z * 0.91);
        }
        c.pos = c.pos.add(c.vel);
        c.move(false);
    }

    static String state(final Client c) {
        final StringBuilder s = new StringBuilder("at " + f(c.p.position()) + " look " + f(c.p.getYRot()) + "/" + f(c.p.getXRot()) + " moves " + f(c.p.getDeltaMovement()) + " gliding " + c.p.isFallFlying()
                + " fallen " + f(c.p.fallDistance) + " ground " + c.p.onGround() + " hp " + c.p.getHealth() + "+" + c.p.getAbsorptionAmount() + " safe " + c.p.invulnerableTime + " loaded " + c.p.hasClientLoaded() + " effects");
        for (final MobEffectInstance e : c.p.getActiveEffects()) s.append(" ").append(e.getDescriptionId()).append(" ").append(e.getAmplifier() + 1).append(" for ").append(e.getDuration());
        return s.toString();
    }

    static String packets(final Client c, final int id) {
        final Map<String, Integer> n = new TreeMap<>();
        for (final Packet<?> g : c.got) {
            String s = g.getClass().getSimpleName();
            if (g instanceof ClientboundEntityEventPacket e) s += "(" + e.getEventId() + ")";
            if (g instanceof ClientboundRemoveEntitiesPacket e) s += e.getEntityIds().contains(id) ? "(it)" : "(others)";
            if (g instanceof ClientboundPlayerInfoRemovePacket e) s += "(" + e.profileIds().size() + ")";
            if (g instanceof ClientboundPlayerInfoUpdatePacket e) s += e.actions();
            if (g instanceof ClientboundSystemChatPacket e) s += "[" + e.content().getString() + "]";
            if (s.startsWith("ClientboundMoveEntity") || s.startsWith("ClientboundLevelChunk") || s.startsWith("ClientboundLightUpdate") || s.startsWith("ClientboundRotateHead") || s.contains("Chunk") || s.contains("Sound")) continue;
            n.merge(s, 1, Integer::sum);
        }
        c.got.clear();
        return n.toString();
    }

    static void hang(final int n, final Client... cs) {
        for (int i = 0; i < n; i++) {
            for (final Client c : cs) { c.p.setDeltaMovement(Vec3.ZERO); c.p.fallDistance = 0; }
            tick();
        }
    }

    static void set(final BlockPos at, final Block b) {
        level.setBlock(at, b.defaultBlockState(), 3);
    }

    static void box(final BlockPos feet, final Block wall, final Block inFeet, final Block inHead, final boolean roof) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = -1; y <= 2; y++) {
            final boolean in = x == 0 && z == 0;
            set(feet.offset(x, y, z), in && y == 0 ? inFeet : in && y == 1 ? inHead : y == 2 ? roof ? wall : Blocks.AIR : wall);
        }
    }

    static void clear(final BlockPos feet) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = -2; y <= 4; y++) set(feet.offset(x, y, z), Blocks.AIR);
    }

    static final Vec3 A = new Vec3(8.5, 150, 8.5);

    @Test
    public void rules() throws Exception {
        GameWorld.open();
        final Client a = new Client("watcher", A);
        a.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024); a.p.setHealth(1024);
        final Client[] b = {new Client("target", A.add(4, 0, 0))};
        final com.mojang.authlib.GameProfile who = b[0].p.getGameProfile();

        part("leaving in mid glide and coming back", () -> {
            flying(b[0]); b[0].p.setHealth(9);
            b[0].put(A.add(4, 60, 0)); b[0].vel = new Vec3(1.6, 0, 0); b[0].p.setDeltaMovement(b[0].vel); tick(); b[0].glide();
            for (int t = 0; t < 25; t++) { step(b[0], new Vec3(Math.cos(0.9), -Math.sin(0.9), 0.1), false); tick(); }
            b[0].p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 900, 1)); b[0].p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 1)); b[0].p.invulnerableTime = 15;
            a.put(b[0].pos.add(-6, 0, 0)); run(3); a.got.clear();
            say("before: " + state(b[0]) + " client moves " + f(b[0].vel));
            final int id = b[0].p.getId();
            b[0].leave(); run(3);
            say("others get, for a logout: " + packets(a, id));
            hang(200, a);
            a.got.clear();
            b[0] = new Client(who);
            say("back: " + state(b[0]));
            for (final Packet<?> g : b[0].got) if (g instanceof ClientboundPlayerPositionPacket t) say("its client is told: " + t.change() + " relative " + t.relatives());
            for (final Packet<?> g : b[0].got) if (g instanceof ClientboundSetEntityMotionPacket m) say("and movement " + m.getXa() + "," + m.getYa() + "," + m.getZa());
            run(3);
            say("others get, for a return: " + packets(a, b[0].p.getId()));
            run(20);
            say("23 ticks later, nothing answered: " + state(b[0]));
            b[0].accept(); b[0].loaded(); run(1);
            say("answered: " + state(b[0]));
            b[0].vel = Vec3.ZERO;
            for (int t = 0; t < 10; t++) { step(b[0], new Vec3(1, 0, 0), false); tick(); }
            say("10 ticks on, still nothing pressed: " + state(b[0]));
            final ItemStack r = new ItemStack(Items.FIREWORK_ROCKET, 64); r.set(DataComponents.FIREWORKS, new Fireworks(1, List.of()));
            b[0].p.getInventory().setItem(0, r); b[0].slot(0); b[0].use(InteractionHand.MAIN_HAND);
            for (int t = 0; t < 10; t++) { step(b[0], new Vec3(1, 0, 0), true); tick(); }
            say("a firework and 10 ticks: " + state(b[0]) + " rockets " + b[0].p.getInventory().getItem(0).getCount());
            b[0].leave(); run(1);
            b[0] = new Client(who);
            say("back at once: " + state(b[0]));
        });

        part("since when it can be hurt", () -> {
            for (final int says : new int[]{0, 5, 20, 1000}) {
                b[0].leave(); run(5); b[0] = new Client(who);
                b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024); b[0].p.setHealth(1024);
                a.put(b[0].p.position().add(-2, 0, 0)); a.p.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD)); a.slot(0);
                int hurt = -1, moved = -1, hits = -1;
                final Vec3 from = b[0].p.position();
                for (int t = 0; t < 90 && hurt < 0; t++) {
                    if (t == says) { b[0].loaded(); }
                    if (t == 1) b[0].accept();
                    if (t >= 1 && moved < 0) { b[0].pos = from.add(0.05 * t, 0, 0); b[0].move(false); if (b[0].p.position().distanceTo(from) > 0.01) moved = t; }
                    if (hits < 0) { final float was = a.p.getHealth(); a.p.invulnerableTime = 0; b[0].attack(a.p); if (a.p.getHealth() < was) hits = t; a.p.setHealth(1024); }
                    a.p.setPos(b[0].p.getX() - 2, b[0].p.getY(), b[0].p.getZ());
                    b[0].p.invulnerableTime = 0;
                    a.attack(b[0].p);
                    if (b[0].p.getHealth() < 1024) hurt = t;
                    tick();
                }
                say("says it has loaded at tick " + (says > 900 ? "never" : says) + ": can be hurt from tick " + hurt + ", its own movement counts from " + moved + ", its own hit from " + hits);
            }
        });

        part("coming back inside of blocks", () -> {
            for (final Block w : new Block[]{Blocks.OBSIDIAN, Blocks.COBWEB, Blocks.SAND}) {
                a.p.setPos(A.x + 8, 150, A.z);
                b[0].put(new Vec3(8.5, 180, 8.5)); b[0].heal(); b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20); b[0].p.setHealth(20); b[0].p.getFoodData().setFoodLevel(10);
                run(2); b[0].leave(); run(2);
                final BlockPos at = new BlockPos(8, 180, 8);
                set(at.below(), Blocks.OBSIDIAN); set(at, w); set(at.above(), w);
                b[0] = new Client(who);
                final Vec3 p = b[0].p.position(); final StringBuilder s = new StringBuilder();
                b[0].accept(); b[0].loaded();
                for (int t = 1; t <= 80; t++) { tick(); if (t % 10 == 0) s.append(" ").append(b[0].p.getHealth()); }
                say("inside of " + w + ": put to " + f(p) + ", in wall " + b[0].p.isInWall() + ", health every 10 ticks" + s + ", then at " + f(b[0].p.position()));
                clear(at);
            }
        });

        part("how fast it digs", () -> {
            b[0].put(new Vec3(8.5, 180, 8.5)); final BlockPos at = new BlockPos(9, 180, 8);
            for (final Block w : new Block[]{Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.RESPAWN_ANCHOR, Blocks.ENDER_CHEST, Blocks.COBWEB, Blocks.NETHERRACK, Blocks.COBBLESTONE, Blocks.STONE, Blocks.NETHERITE_BLOCK}) for (final Item i : new Item[]{Items.NETHERITE_PICKAXE, Items.NETHERITE_SWORD, Items.SHEARS}) {
                if (i != Items.NETHERITE_PICKAXE && w != Blocks.COBWEB) continue;
                set(at, w); b[0].p.getInventory().setItem(0, item(i, Enchantments.EFFICIENCY, 5)); b[0].slot(0); run(1);
                final StringBuilder s = new StringBuilder();
                for (final boolean ground : new boolean[]{true, false}) for (final int haste : new int[]{0, 2}) {
                    b[0].p.removeAllEffects(); if (haste > 0) b[0].p.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 100, haste - 1));
                    b[0].p.setOnGround(ground);
                    final float d = level.getBlockState(at).getDestroyProgress(b[0].p, level, at);
                    s.append(ground ? " standing" : " in the air").append(haste > 0 ? " with haste 2 " : " ").append((int) Math.ceil(1 / d));
                }
                say(w + " with " + i + " efficiency 5, ticks:" + s);
            }
            set(at, Blocks.AIR); b[0].p.removeAllEffects();
        });

        part("in a cage, and struck from above", () -> {
            for (final Block in : new Block[]{Blocks.AIR, Blocks.COBWEB}) for (final int wind : new int[]{0, 1, 2, 3}) {
                final BlockPos at = new BlockPos(8, 180, 8);
                flying(b[0]); b[0].heal(); b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
                b[0].put(new Vec3(8.6, 180.4, 8.4)); b[0].vel = new Vec3(1, 0, 0); b[0].p.setDeltaMovement(1, 0, 0); run(1); b[0].glide();
                b[0].leave(); run(2);
                box(at, Blocks.OBSIDIAN, in, Blocks.AIR, false);
                b[0] = new Client(who); b[0].accept(); b[0].loaded();
                final String first = "gliding " + b[0].p.isFallFlying();
                b[0].pos = new Vec3(8.6, 180, 8.4); b[0].move(true); run(2); b[0].move(true); run(2);
                b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024); b[0].p.setHealth(1024);
                // one falls on it from six blocks above, and again and again if it is thrown back up
                a.wear(ItemStack.EMPTY, new ItemStack(Items.NETHERITE_CHESTPLATE), ItemStack.EMPTY, ItemStack.EMPTY);
                a.p.getInventory().setItem(0, mace(5, wind)); a.slot(0);
                a.put(new Vec3(8.5, 188, 8.5)); hang(40, a); a.put(new Vec3(8.5, 188, 8.5)); a.vel = Vec3.ZERO; a.got.clear();
                final StringBuilder s = new StringBuilder(); int last = 0; double top = 188;
                for (int t = 1; t < 260; t++) {
                    a.vel = new Vec3(0, (a.vel.y - 0.08) * 0.98, 0); a.pos = a.pos.add(a.vel); 
                    final double floor = 183;
                    if (a.pos.y < floor) { s.append(" landed after ").append(t); break; }
                    a.move(false); top = Math.max(top, a.pos.y);
                    final double d = Math.sqrt(b[0].p.getBoundingBox().distanceToSqr(a.p.getEyePosition()));
                    if (a.vel.y < 0 && d < 3 && b[0].p.invulnerableTime <= 10) {
                        final float was = b[0].p.getHealth(), fell = a.p.fallDistance;
                        a.got.clear(); a.attack(b[0].p);
                        s.append(" | tick ").append(t).append(" fell ").append(f(fell)).append(" from ").append(f(top)).append(" damage ").append(f(was - b[0].p.getHealth()));
                        a.vel = new Vec3(0, 0.01, 0); top = a.pos.y;
                        for (final Packet<?> g : a.got) if (g instanceof ClientboundExplodePacket m && m.playerKnockback().isPresent()) a.vel = a.vel.add(m.playerKnockback().get());
                        a.got.clear(); b[0].got.clear();
                    }
                    tick();
                }
                say("cage with " + in + " at the feet, back " + first + ", then " + b[0].p.isFallFlying() + " pose " + b[0].p.getPose() + " at " + f(b[0].p.position()) + ", wind " + wind + ":" + s + " hp of the striker " + a.p.getHealth());
                a.p.setHealth(1024); clear(at);
            }
        });

        part("getting out of web", () -> {
            final BlockPos at = new BlockPos(8, 180, 8);
            for (final Block in : new Block[]{Blocks.AIR, Blocks.COBWEB}) for (final boolean glide : new boolean[]{false, true}) {
                clear(at); flying(b[0]); b[0].put(new Vec3(8.5, 180.2, 8.5)); set(at, in); set(at.below(), Blocks.OBSIDIAN);
                final StringBuilder s = new StringBuilder();
                b[0].p.setPos(8.5, 180.2, 8.5);
                for (int t = 0; t < 12; t++) {
                    if (glide) b[0].p.startFallFlying(); else b[0].p.stopFallFlying();
                    if (in == Blocks.COBWEB && b[0].p.getBoundingBox().minY < 181) b[0].p.makeStuckInBlock(in.defaultBlockState(), new Vec3(0.25, 0.05F, 0.25));
                    b[0].p.setDeltaMovement(0, glide ? 1.68 : 0.42, 0);
                    b[0].p.move(net.minecraft.world.entity.MoverType.SELF, b[0].p.getDeltaMovement());
                    s.append(" ").append(f(b[0].p.getY()));
                }
                say((glide ? "straight up on a firework" : "jumping again and again") + " out of " + in + ", height every tick:" + s);
            }
            clear(at); b[0].p.stopFallFlying();
        });

        part("what others get", () -> {
            b[0].heal(); b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20); b[0].p.setHealth(20);
            a.put(A); b[0].put(A.add(4, 0, 0)); run(5); a.got.clear();
            int id = b[0].p.getId();
            b[0].put(A.add(400, 0, 0)); run(5);
            say("out of sight or teleported far away: " + packets(a, id) + " still in the list " + (server.getPlayerList().getPlayer(who.getId()) != null));
            b[0].put(A.add(4, 0, 0)); run(5);
            say("and back: " + packets(a, id));
            final net.minecraft.server.level.ServerLevel nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
            say("there is a nether: " + (nether != null));
            b[0].p.kill(level); run(1);
            say("died: " + packets(a, id));
            run(25);
            say("and 25 ticks later: " + packets(a, id));
            b[0].leave(); run(2);
            say("left while dead: " + packets(a, id));
            b[0] = new Client(who); run(1);
            say("who died, left and came back: " + state(b[0]));
        });
        System.out.println("PART end");
    }
}
