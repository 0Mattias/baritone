package baritone.rules;

import baritone.process.swarm.SwarmAir;
import baritone.rules.GameWorld.Client;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static baritone.rules.GameWorld.*;

public class GameRulesProbe {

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

    static final Vec3 A = new Vec3(0.5, 150, 0.5);

    static ItemStack prot(final Item i) {
        return item(i, Enchantments.PROTECTION, 4);
    }

    static ItemStack elytra() {
        return item(Items.ELYTRA, Enchantments.UNBREAKING, 3);
    }

    static ItemStack mace(final int density, final int wind) {
        final ItemStack s = new ItemStack(Items.MACE);
        if (density > 0) s.enchant(enchantment(Enchantments.DENSITY), density);
        if (wind > 0) s.enchant(enchantment(Enchantments.WIND_BURST), wind);
        return s;
    }

    static void flying(final Client c) {
        c.wear(prot(Items.NETHERITE_HELMET), elytra(), prot(Items.NETHERITE_LEGGINGS), prot(Items.NETHERITE_BOOTS));
    }

    static void walking(final Client c) {
        c.wear(prot(Items.NETHERITE_HELMET), prot(Items.NETHERITE_CHESTPLATE), prot(Items.NETHERITE_LEGGINGS), prot(Items.NETHERITE_BOOTS));
    }

    static ItemStack rocket(final int flight) {
        final ItemStack s = new ItemStack(Items.FIREWORK_ROCKET, 64);
        s.set(DataComponents.FIREWORKS, new Fireworks(flight, List.of()));
        return s;
    }

    /** One tick of a client that glides (or falls), sent to the server, and then the server's tick. */
    static void fly(final Client c, final Vec3 look, final boolean boosted) {
        final Vec3 push = c.pushed();
        if (push != null) c.vel = push;
        c.look(look);
        if (c.p.isFallFlying()) {
            c.vel = SwarmAir.glide(c.vel, look.normalize(), boosted);
        } else {
            c.vel = new Vec3(c.vel.x * 0.91, (c.vel.y - 0.08) * 0.98, c.vel.z * 0.91);
        }
        c.pos = c.pos.add(c.vel);
        c.move(false);
    }

    static Vec3 at(final double deg) {
        return new Vec3(Math.cos(Math.toRadians(deg)), Math.sin(Math.toRadians(deg)), 0);
    }

    static void hold(final Client c, final ItemStack s) {
        c.p.getInventory().setItem(c.p.getInventory().selected, s);
    }

    /** Lets both hang where they are for some ticks, so that a weapon gets ready. */
    static void hang(final int n, final Client... cs) {
        for (int i = 0; i < n; i++) {
            for (final Client c : cs) { c.p.setDeltaMovement(Vec3.ZERO); c.p.fallDistance = 0; }
            tick();
        }
    }

    @Test
    public void rules() throws Exception {
        GameWorld.open();
        final Client a = new Client("attacker", A);
        final Client b = new Client("target", A.add(2, 0, 0));
        say("players at " + f(a.p.position()) + " and " + f(b.p.position()) + " box " + b.p.getBoundingBox() + " eye " + a.p.getEyeHeight());


        part("arrow in the air", () -> {
            for (final double speed : new double[]{0, 2}) for (final double pitch : new double[]{0, -20}) {
                a.p.getInventory().setItem(0, new ItemStack(Items.BOW)); a.slot(0); a.p.getInventory().setItem(9, new ItemStack(Items.ARROW, 64));
                b.put(A.add(0, 0, 40));
                a.put(new Vec3(-40.5, 200, 0.5)); a.yaw = -90; a.pitch = (float) pitch;
                a.use(InteractionHand.MAIN_HAND);
                for (int t = 0; t < 21; t++) { a.pos = a.pos.add(speed, 0, 0); a.move(false); a.p.fallDistance = 0; tick(); }
                a.net.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN, a.sequence++));
                AbstractArrow it = null;
                for (final Entity e : level.getAllEntities()) if (e instanceof AbstractArrow x) it = x;
                final StringBuilder s = new StringBuilder(" start " + f(it.position().subtract(a.p.position())) + " v " + f(it.getDeltaMovement()));
                for (int t = 0; t < 6; t++) { tick(); s.append(" | ").append(f(it.position().subtract(a.p.position()))).append(" v ").append(f(it.getDeltaMovement())); }
                it.discard();
                say("arrow at speed " + speed + " pitch " + pitch + s);
            }
        });

        part("arrow hits", () -> {
            for (final double speed : new double[]{0, 1.68, 2.2, 2.6}) for (final int punch : new int[]{0, 2}) {
                double sum = 0, square = 0; int hits = 0; Vec3 told = null;
                for (int k = 0; k < 20; k++) {
                    flying(b); b.hugeHealth(); a.p.getInventory().setItem(0, punch == 0 ? item(Items.BOW, Enchantments.POWER, 5) : item(Items.BOW, Enchantments.POWER, 5, Enchantments.PUNCH, punch)); a.slot(0); a.p.getInventory().setItem(9, new ItemStack(Items.ARROW, 64));
                    a.put(new Vec3(-40.5, 200, 0.5)); a.yaw = -90; a.pitch = 0; b.put(new Vec3(0, 220, 0));
                    a.use(InteractionHand.MAIN_HAND);
                    for (int t = 0; t < 21; t++) { a.pos = a.pos.add(speed, 0, 0); a.move(false); a.p.fallDistance = 0; tick(); }
                    b.put(a.pos.add(10, 0.9, 0)); b.p.setHealth(1024); b.p.invulnerableTime = 0; b.p.startFallFlying();
                    a.net.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN, a.sequence++));
                    for (int t = 0; t < 8; t++) { b.p.setDeltaMovement(1.6, 0, 0); final float was = b.p.getHealth(); tick(); if (b.p.getHealth() < was) { b.got.clear(); final double d = was - b.p.getHealth(); hits++; sum += d; square += d * d; tick(); told = b.pushed(); break; } }
                    b.p.stopFallFlying();
                    final List<Entity> gone = new ArrayList<>(); for (final Entity e : level.getAllEntities()) if (e instanceof Projectile) gone.add(e); gone.forEach(Entity::discard);
                    a.p.stopUsingItem(); hang(2, a);
                }
                say("bow power 5 punch " + punch + " at " + speed + ": " + hits + " of 20 hit, mean " + f(sum / hits) + " deviation " + f(Math.sqrt(square / hits - sum / hits * sum / hits)) + ", target flying 1.6,0,0 is told " + f(told));
            }
        });

        part("fall with real fireworks", () -> {
            for (final double deg : new double[]{-25, -30, -35, -45, -60, -80}) {
                flying(a); a.p.setHealth(20); a.p.getInventory().setItem(0, rocket(3)); a.slot(0);
                a.put(new Vec3(0.5, 300, 0.5)); a.vel = new Vec3(1.6, 0, 0); a.p.setDeltaMovement(a.vel);
                tick(); a.glide(); a.look(at(deg)); a.use(InteractionHand.MAIN_HAND);
                final StringBuilder s = new StringBuilder(); double mine = 0;
                for (int t = 1; t <= 40; t++) {
                    boolean burns = false; for (final Entity e : level.getAllEntities()) burns |= e instanceof FireworkRocketEntity;
                    fly(a, at(deg), burns);
                    if (a.vel.y < 0) mine -= a.vel.y; if (a.vel.y > -0.5) mine = Math.min(mine, 1);
                    tick();
                    if (t % 8 == 0) s.append(" ").append(t).append(":").append(f(a.p.fallDistance)).append("/").append(f(mine)).append(" (").append(f(a.vel)).append(" | ").append(f(a.p.getDeltaMovement())).append(")");
                }
                say("dive " + deg + " on fireworks, fall server/mine (my speed | its):" + s);
                a.p.stopFallFlying(); hang(60, a);
            }
        });

        part("a whole pass as a client's keys allow it", () -> {
            for (final double deg : new double[]{-50, -65, -80}) for (final int wind : new int[]{0, 3}) {
                flying(a); flying(b); a.p.setHealth(20); b.hugeHealth();
                a.p.getInventory().setItem(0, mace(5, wind)); a.p.getInventory().setItem(1, prot(Items.NETHERITE_CHESTPLATE)); a.p.getInventory().setItem(2, rocket(1)); a.p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                a.slot(0); a.put(new Vec3(0.5, 300, 0.5)); a.vel = new Vec3(1.6, 0, 0); a.p.setDeltaMovement(a.vel); tick(); a.glide();
                for (int t = 0; t < 26; t++) { fly(a, at(deg), false); tick(); }
                final StringBuilder s = new StringBuilder("dive " + deg + " wind " + wind + " fall " + f(a.p.fallDistance) + " vel " + f(a.vel));
                b.put(a.pos.add(a.vel.scale(2)).add(0.8, -1.8, 0)); b.p.setHealth(1024); b.p.invulnerableTime = 0; b.p.startFallFlying(); b.p.setDeltaMovement(1.6, 0, 0); b.got.clear();
                // 1: the plate
                a.slot(1); a.use(InteractionHand.MAIN_HAND); fly(a, at(deg), false); b.p.startFallFlying(); tick();
                // 2: the mace
                a.slot(0); a.p.getAttackStrengthScale(0.5f); b.p.invulnerableTime = 0; a.got.clear(); b.got.clear();
                final double dist = Math.sqrt(b.p.getBoundingBox().distanceToSqr(a.p.getEyePosition()));
                a.attack(b.p); s.append(" dist ").append(f(dist)).append(" damage ").append(f(1024 - b.p.getHealth()));
                for (final Packet<?> g : b.got) if (g instanceof ClientboundSetEntityMotionPacket m && m.getId() == b.p.getId()) s.append(" target told ").append(f(new Vec3(m.getXa(), m.getYa(), m.getZa()))); else if (g instanceof ClientboundExplodePacket m) s.append(" target blown ").append(m.playerKnockback());
                Vec3 up = Vec3.ZERO; for (final Packet<?> g : a.got) if (g instanceof ClientboundExplodePacket m && m.playerKnockback().isPresent()) up = m.playerKnockback().get();
                fly(a, at(40), false); a.vel = a.vel.add(up); s.append(" then ").append(f(a.vel)); tick();
                // 3: the elytra
                a.slot(1); a.use(InteractionHand.MAIN_HAND); fly(a, at(40), false); tick();
                // 4: jump
                a.glide(); s.append(" glides ").append(a.p.isFallFlying()); fly(a, at(40), false); tick(); s.append("/").append(a.p.isFallFlying()).append(" vel ").append(f(a.vel));
                // 5: a firework
                a.slot(2); a.look(at(40)); a.use(InteractionHand.MAIN_HAND);
                for (int t = 0; t < 12; t++) { boolean burns = false; for (final Entity e : level.getAllEntities()) burns |= e instanceof FireworkRocketEntity; fly(a, at(40), burns); tick(); if (t % 4 == 3) s.append(" ").append(f(a.vel)); }
                s.append(" hp ").append(a.p.getHealth()).append(" fall ").append(a.p.fallDistance);
                say(s.toString()); a.p.stopFallFlying(); hang(50, a);
            }
        });

        part("rising blows through totems", () -> {
            b.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
            for (final double[] falls : new double[][]{{10, 10}, {10, 14}, {10, 20}, {10, 30}, {20, 40}, {30, 40}}) for (final int gap : new int[]{1, 4, 8}) {
                flying(b); b.heal(); a.p.getInventory().setItem(0, mace(5, 0)); a.slot(0); a.put(A); b.put(A.add(2, 0, 0)); hang(5, a, b);
                b.p.setHealth(20); b.p.invulnerableTime = 0; b.p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                a.p.resetAttackStrengthTicker(); a.p.fallDistance = (float) falls[0]; a.attack(b.p);
                final String one = b.p.getHealth() + "+" + b.p.getAbsorptionAmount();
                hang(gap, a, b); a.put(A); a.p.resetAttackStrengthTicker(); a.p.fallDistance = (float) falls[1]; a.attack(b.p);
                say("falls " + falls[0] + " then " + falls[1] + ", " + gap + " ticks later, no second totem in hand: after one " + one + ", after two " + b.p.getHealth() + "+" + b.p.getAbsorptionAmount() + (b.p.isDeadOrDying() ? " dead" : ""));
                if (b.p.isDeadOrDying()) { b.p.setHealth(20); b.p.deathTime = 0; try { final java.lang.reflect.Field d = net.minecraft.world.entity.LivingEntity.class.getDeclaredField("dead"); d.setAccessible(true); d.set(b.p, false); } catch (Exception e) { say("can't revive " + e); } b.p.setPose(net.minecraft.world.entity.Pose.STANDING); }
            }
        });

        part("arrows on a shield and in the back", () -> {
            say("max health back to " + b.p.getMaxHealth());
        });

        part("healing by food", () -> {
            b.heal(); b.p.setHealth(6); b.p.getFoodData().setFoodLevel(20); b.p.getFoodData().setSaturation(20); b.put(A.add(20, 0, 0));
            final StringBuilder s = new StringBuilder();
            for (int k = 1; k <= 200; k++) { b.put(A.add(20, 0, 0)); tick(); if (k % 20 == 0) s.append(" ").append(f(b.p.getHealth())).append("(").append(f(b.p.getFoodData().getSaturationLevel())).append(")"); }
            say("full and 20 saturation, from 6, every second:" + s);
        });

        part("splash thrown from a flight", () -> {
            final StringBuilder s = new StringBuilder();
            flying(a); a.p.getInventory().setItem(0, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.LONG_SLOW_FALLING)); a.slot(0); a.put(new Vec3(-40.5, 200, 0.5)); a.yaw = -90; a.pitch = 0; b.put(A.add(0, 0, 40));
            for (int t = 0; t < 5; t++) { a.pos = a.pos.add(1.68, 0, 0); a.move(false); tick(); }
            a.use(InteractionHand.MAIN_HAND);
            Projectile it = null; for (final Entity e : level.getAllEntities()) if (e instanceof Projectile x) it = x;
            final Vec3 from = a.p.position();
            for (int t = 0; t < 8 && it != null; t++) { s.append(" ").append(f(it.position().subtract(from))); tick(); }
            say("potion thrown at 1.68, seen from where it was thrown:" + s);
        });
        System.out.println("PART end");
    }

    private interface Method {}
}
