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


        part("three step off 12, 22 and 34 blocks up and arrive one after another", () -> {
            final Client c = new Client("second", A.add(0, 30, 0)), d = new Client("third", A.add(0, 35, 0));
            final Client[] all = {a, c, d}; final double[] up = {12, 22, 34};
            final BlockPos at = new BlockPos(8, 180, 8);
            for (final int refill : new int[]{1, 2, 3, 5, 100}) for (final boolean full : new boolean[]{false, true}) {
                box(at, Blocks.OBSIDIAN, Blocks.AIR, Blocks.AIR, false);
                if (b[0].p.isDeadOrDying()) { b[0].leave(); final Client n = new Client("target" + refill + full, new Vec3(8.5, 180, 8.5)); b[0] = n; }
                flying(b[0]); if (full) b[0].p.setItemSlot(EquipmentSlot.CHEST, prot(Items.NETHERITE_CHESTPLATE));
                b[0].heal(); b[0].p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20); b[0].put(new Vec3(8.5, 180, 8.5)); b[0].move(true); b[0].p.setHealth(20);
                b[0].p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                for (int i = 0; i < 3; i++) { final Client x = all[i]; x.p.getInventory().setItem(0, mace(5, 0)); x.slot(0); x.put(new Vec3(8.5, 180 + up[i], 8.5)); x.wear(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY); }
                hang(40, all); for (int i = 0; i < 3; i++) { all[i].put(new Vec3(8.5, 180 + up[i], 8.5)); all[i].vel = Vec3.ZERO; }
                final boolean[] done = new boolean[3]; int popped = -1, used = 1; final StringBuilder s = new StringBuilder();
                final int[] start = {0, 0, 0}; for (int i = 0; i < 3; i++) { double y = up[i], v = 0; int n = 0; while (y + 1.62 - 1.8 > 3) { v = (v - 0.08) * 0.98; y += v; n++; } start[i] = 40 + new int[]{0, 1, 3}[i] - n; }
                for (int t = 1; t < 60 && !b[0].p.isDeadOrDying(); t++) {
                    for (int i = 0; i < 3; i++) {
                        final Client x = all[i]; if (done[i] || t <= start[i]) { x.p.setDeltaMovement(Vec3.ZERO); x.p.fallDistance = 0; continue; }
                        x.vel = new Vec3(0, (x.vel.y - 0.08) * 0.98, 0); x.pos = x.pos.add(x.vel); x.move(false);
                        if (Math.sqrt(b[0].p.getBoundingBox().distanceToSqr(x.p.getEyePosition())) < 3) {
                            final float fell = x.p.fallDistance; x.attack(b[0].p); done[i] = true; x.put(A.add(0, 50, 0));
                            s.append(" | tick ").append(t).append(" fell ").append(f(fell)).append(" leaves ").append(b[0].p.getHealth()).append("+").append(b[0].p.getAbsorptionAmount());
                            if (popped < 0 && b[0].p.getOffhandItem().isEmpty()) popped = t;
                        }
                    }
                    if (popped >= 0 && t - popped >= refill) { b[0].p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING)); popped = -1; used++; }
                    tick();
                }
                say("next totem in hand after " + refill + " ticks, " + (full ? "chestplate" : "elytra") + ":" + s + " | " + (b[0].p.isDeadOrDying() ? "dead" : "lives") + ", totems shown " + used);
                clear(at);
            }
            c.leave(); d.leave();
        });

        System.out.println("PART end");
    }
}
