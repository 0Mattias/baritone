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

        part("attributes", () -> {
            for (final Item i : new Item[]{Items.AIR, Items.NETHERITE_SWORD, Items.NETHERITE_AXE, Items.MACE, Items.TRIDENT, Items.NETHERITE_CHESTPLATE, Items.ELYTRA}) {
                hold(a, new ItemStack(i));
                hang(2, a, b);
                final StringBuilder s = new StringBuilder();
                a.p.resetAttackStrengthTicker();
                for (int t = 0; t < 40; t++) {
                    s.append(t % 2 == 0 ? " " + String.format("%.2f", a.p.getAttackStrengthScale(0.5f)) : "");
                    hang(1, a, b);
                }
                say("item " + i + " damage " + f(a.p.getAttributeValue(Attributes.ATTACK_DAMAGE)) + " speed " + f(a.p.getAttributeValue(Attributes.ATTACK_SPEED)) + " charge every 2 ticks" + s);
            }
            say("reach " + f(a.p.entityInteractionRange()));
            flying(b);
            hang(2, a, b);
            say("elytra+3 armor " + b.p.getArmorValue() + " tough " + f(b.p.getAttributeValue(Attributes.ARMOR_TOUGHNESS)) + " kbres " + f(b.p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)));
            walking(b);
            hang(2, a, b);
            say("full armor " + b.p.getArmorValue() + " tough " + f(b.p.getAttributeValue(Attributes.ARMOR_TOUGHNESS)) + " kbres " + f(b.p.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)));
        });

        part("smash", () -> {
            b.hugeHealth();
            for (final String armor : new String[]{"none", "flying", "full"}) for (final int d : new int[]{0, 5}) for (final boolean ready : new boolean[]{true, false}) {
                final StringBuilder s = new StringBuilder();
                for (final double fall : new double[]{0, 1, 1.4, 1.6, 2, 3, 5, 8, 9, 12, 20, 40, 80, 150}) {
                    if (armor.equals("none")) b.wear(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY); else if (armor.equals("flying")) flying(b); else walking(b);
                    hold(a, mace(d, 0));
                    a.put(A); b.put(A.add(2, 0, 0));
                    b.heal(); b.p.setHealth(1024);
                    hang(ready ? 36 : 3, a, b);
                    b.p.setHealth(1024); b.p.invulnerableTime = 0;
                    a.p.fallDistance = (float) fall;
                    if (!ready) a.p.resetAttackStrengthTicker();
                    a.attack(b.p);
                    s.append(" ").append(fall).append(":").append(f(1024 - b.p.getHealth()));
                }
                say("mace density " + d + " vs " + armor + (ready ? " ready" : " not ready") + s);
            }
        });

        part("sword", () -> {
            for (final String armor : new String[]{"flying", "full"}) for (final Item i : new Item[]{Items.NETHERITE_SWORD, Items.NETHERITE_AXE}) for (final float fall : new float[]{0, 5}) {
                if (armor.equals("flying")) flying(b); else walking(b);
                hold(a, item(i, Enchantments.SHARPNESS, 5));
                a.put(A); b.put(A.add(2, 0, 0));
                hang(36, a, b);
                b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.p.fallDistance = fall;
                a.attack(b.p);
                say(i + " sharpness 5 vs " + armor + " fall " + fall + ": " + f(1024 - b.p.getHealth()));
            }
        });

        part("smash while gliding, and crit", () -> {
            for (final Item i : new Item[]{Items.MACE, Items.NETHERITE_SWORD}) {
                flying(a); flying(b);
                hold(a, new ItemStack(i));
                a.put(A); b.put(A.add(2, 0, 0));
                hang(36, a, b);
                a.p.startFallFlying();
                b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.p.fallDistance = 30;
                a.attack(b.p);
                say(i + " gliding, fallen 30, vs flying armor: " + f(1024 - b.p.getHealth()) + " fall after " + a.p.fallDistance);
                a.p.stopFallFlying();
            }
        });

        part("one hit after another", () -> {
            flying(b);
            for (final int gap : new int[]{1, 5, 9, 10, 11, 12}) {
                hold(a, mace(5, 0));
                a.put(A); b.put(A.add(2, 0, 0));
                hang(36, a, b);
                b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.p.fallDistance = 10; a.attack(b.p);
                final double first = 1024 - b.p.getHealth();
                hang(gap, a, b);
                a.put(A); b.p.setHealth(1024);
                a.p.fallDistance = 30; a.attack(b.p);
                say("second, bigger hit after " + gap + " ticks: first " + f(first) + " second " + f(1024 - b.p.getHealth()));
            }
        });

        part("who gets pushed where", () -> {
            for (final Item i : new Item[]{Items.MACE, Items.NETHERITE_SWORD}) for (final int wind : new int[]{0, 1, 2, 3}) {
                if (i != Items.MACE && wind > 0) continue;
                flying(a); flying(b);
                hold(a, i == Items.MACE ? mace(5, wind) : new ItemStack(i));
                a.put(A.add(0, 1, 0)); b.put(A.add(2, 0, 0));
                hang(36, a, b);
                a.p.setHealth(20); b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.p.setDeltaMovement(1.5, -1.5, 0); b.p.setDeltaMovement(1.6, 0.1, 0.4); b.p.startFallFlying();
                a.got.clear(); b.got.clear();
                a.p.fallDistance = i == Items.MACE ? 20 : 0;
                a.look(new Vec3(1, -0.5, 0));
                a.attack(b.p);
                final StringBuilder s = new StringBuilder();
                for (final Packet<?> g : a.got) if (g instanceof ClientboundSetEntityMotionPacket m) s.append(m.getId() == a.p.getId() ? " me " : " it ").append(f(new Vec3(m.getXa(), m.getYa(), m.getZa())));
                else if (g instanceof ClientboundExplodePacket m) s.append(" explode ").append(m.playerKnockback());
                say(i + " wind " + wind + " attacker is told:" + s + " | target is told: " + f(b.pushed()) + " | server has attacker " + f(a.p.getDeltaMovement()) + " target " + f(b.p.getDeltaMovement()) + " fall " + a.p.fallDistance + " ignores fall " + a.p.isIgnoringFallDamageFromCurrentImpulse());
                a.got.clear();
                tick();
                final StringBuilder n = new StringBuilder();
                for (final Packet<?> g : a.got) if (g instanceof ClientboundSetEntityMotionPacket m) n.append(m.getId() == a.p.getId() ? " me " : " it ").append(f(new Vec3(m.getXa(), m.getYa(), m.getZa())));
                else if (g instanceof ClientboundExplodePacket m) n.append(" explode ").append(m.playerKnockback());
                say("   one tick later:" + n);
                a.p.stopFallFlying(); b.p.stopFallFlying();
            }
        });

        part("fall counted in a glide", () -> {
            for (final double deg : new double[]{-20, -30, -38, -50, -70, -90}) for (final boolean fire : new boolean[]{false, true}) {
                if (fire && deg < -40) continue;
                flying(a); a.p.setHealth(20);
                a.put(new Vec3(0.5, 300, 0.5)); a.vel = new Vec3(1.6, 0, 0);
                tick(); a.glide();
                final StringBuilder s = new StringBuilder();
                double mine = 0;
                for (int t = 1; t <= 50 && a.pos.y > -40; t++) {
                    fly(a, at(deg), fire);
                    if (a.vel.y < 0) mine -= a.vel.y;
                    if (a.vel.y > -0.5) mine = Math.min(mine, 1);
                    tick();
                    if (t % 5 == 0) s.append(" ").append(t).append(":").append(f(a.p.fallDistance)).append("/").append(f(mine)).append("(").append(f(a.vel.y)).append("|").append(f(a.p.getDeltaMovement().y)).append(")");
                }
                say("dive " + deg + (fire ? " with fire" : "") + " gliding " + a.p.isFallFlying() + " server/mine (my speed|its):" + s);
            }
        });

        part("chestplate in a dive, then smash", () -> {
            for (final int wait : new int[]{0, 1, 2, 3}) for (final boolean offhand : new boolean[]{false, true}) {
                flying(a); flying(b);
                a.p.setHealth(20);
                a.p.getInventory().setItem(0, mace(5, 0));
                a.p.getInventory().setItem(1, offhand ? ItemStack.EMPTY : prot(Items.NETHERITE_CHESTPLATE));
                a.p.setItemSlot(EquipmentSlot.OFFHAND, offhand ? prot(Items.NETHERITE_CHESTPLATE) : ItemStack.EMPTY);
                a.slot(0);
                a.put(new Vec3(0.5, 250, 0.5)); a.vel = new Vec3(1.6, 0, 0);
                tick(); a.glide();
                for (int t = 0; t < 40; t++) { fly(a, at(-45), false); tick(); }
                b.put(a.pos.add(a.vel.scale(wait + 1)).add(1.5, -0.5, 0)); b.p.setHealth(1024); b.p.invulnerableTime = 0; b.p.setDeltaMovement(Vec3.ZERO);
                final float before = a.p.fallDistance;
                if (!offhand) a.slot(1);
                a.use(offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
                a.slot(0);
                final boolean now = a.p.isFallFlying();
                for (int t = 0; t < wait; t++) { fly(a, at(-45), false); tick(); }
                final boolean then = a.p.isFallFlying();
                final float charge = a.p.getAttackStrengthScale(0.5f);
                final double dist = Math.sqrt(b.p.getBoundingBox().distanceToSqr(a.p.getEyePosition()));
                a.got.clear();
                a.attack(b.p);
                say("plate " + (offhand ? "from off hand" : "from hotbar") + ", hit " + wait + " ticks later: worn " + a.p.getItemBySlot(EquipmentSlot.CHEST) + " gliding " + now + "->" + then + " fall " + before + " charge " + f(charge) + " dist " + f(dist) + " damage " + f(1024 - b.p.getHealth()) + " told " + f(a.pushed()) + " my vel " + f(a.vel));
                // and back into the air
                if (!offhand) a.slot(1);
                a.use(offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
                a.glide();
                final boolean same = a.p.isFallFlying();
                fly(a, at(20), false); tick();
                a.glide();
                say("   elytra back " + a.p.getItemBySlot(EquipmentSlot.CHEST) + " glides in the same tick " + same + ", a tick later " + a.p.isFallFlying());
                a.p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
        });

        part("reach", () -> {
            for (final double d : new double[]{3, 4, 5, 5.5, 6, 6.5, 7}) {
                hold(a, new ItemStack(Items.NETHERITE_SWORD));
                a.slot(0); a.p.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
                a.put(A); b.put(A.add(d + 0.3, 0, 0));
                hang(20, a, b);
                b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.attack(b.p);
                say("hit from " + d + " to the side of the box: " + f(1024 - b.p.getHealth()));
            }
        });

        part("totem", () -> {
            b.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
            flying(b);
            for (final int gap : new int[]{0, 5, 9, 10, 11, 20}) {
                a.p.getInventory().setItem(0, mace(5, 0)); a.slot(0);
                a.put(A); b.put(A.add(2, 0, 0)); b.heal(); b.p.setHealth(20);
                hang(36, a, b);
                b.p.invulnerableTime = 0;
                b.p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                a.p.fallDistance = 40; a.attack(b.p);
                final StringBuilder s = new StringBuilder("hp " + b.p.getHealth() + " absorbs " + b.p.getAbsorptionAmount() + " safe " + b.p.invulnerableTime + " effects");
                for (final MobEffectInstance e : b.p.getActiveEffects()) s.append(" ").append(e.getDescriptionId()).append(" ").append(e.getAmplifier() + 1).append(" for ").append(e.getDuration());
                hang(gap, a, b);
                b.p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                a.put(A); a.p.fallDistance = 40; a.attack(b.p);
                s.append(" | same hit again ").append(gap).append(" ticks later: totem left ").append(!b.p.getOffhandItem().isEmpty()).append(" hp ").append(b.p.getHealth()).append("+").append(b.p.getAbsorptionAmount());
                say("totem: " + s);
            }
        });

        part("eating", () -> {
            for (final Item i : new Item[]{Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE}) {
                flying(b); b.heal(); b.p.setHealth(4);
                b.p.getInventory().setItem(0, new ItemStack(i, 5)); b.slot(0);
                b.put(new Vec3(0.5, 300, 0.5)); b.vel = new Vec3(1.6, 0, 0); tick(); b.glide();
                b.use(InteractionHand.MAIN_HAND);
                int t = 0;
                while (b.p.getInventory().getItem(0).getCount() == 5 && t < 60) { fly(b, at(0), false); tick(); t++; }
                final StringBuilder s = new StringBuilder(i + " eaten in a glide after " + t + " ticks, hp " + b.p.getHealth() + "+" + b.p.getAbsorptionAmount() + " effects");
                for (final MobEffectInstance e : b.p.getActiveEffects()) s.append(" ").append(e.getDescriptionId()).append(" ").append(e.getAmplifier() + 1).append(" for ").append(e.getDuration());
                for (int k = 1; k <= 100; k++) { b.put(A.add(20, 0, 0)); tick(); if (k % 20 == 0) s.append(" | +").append(k).append(" hp ").append(b.p.getHealth()); }
                say(s.toString());
            }
            b.heal();
        });

        part("shield", () -> {
            walking(b);
            for (final String from : new String[]{"front", "behind", "above", "above in front"}) for (final Item w : new Item[]{Items.MACE, Items.NETHERITE_AXE}) {
                a.p.getInventory().setItem(0, w == Items.MACE ? mace(5, 0) : new ItemStack(w)); a.slot(0);
                b.put(A.add(2, 0, 0)); b.heal(); b.hugeHealth();
                a.put(b.pos.add(from.equals("front") ? 2 : from.equals("behind") ? -2 : from.equals("above") ? 0 : 1, from.startsWith("above") ? 2.5 : 0, 0));
                b.yaw = -90; b.pitch = 0; b.move(false);
                b.p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                hang(30, a, b);
                b.use(InteractionHand.OFF_HAND);
                hang(7, a, b);
                b.p.setHealth(1024); b.p.invulnerableTime = 0;
                a.p.fallDistance = w == Items.MACE ? 20 : 0;
                final boolean up = b.p.isBlocking();
                a.attack(b.p);
                say("shield up " + up + ", " + w + " from " + from + ": damage " + f(1024 - b.p.getHealth()) + " shield worn " + b.p.getOffhandItem().getDamageValue() + " still up " + b.p.isBlocking() + " cooling " + b.p.getCooldowns().isOnCooldown(new ItemStack(Items.SHIELD)));
                b.p.stopUsingItem(); b.p.getCooldowns().removeCooldown(b.p.getCooldowns().getCooldownGroup(new ItemStack(Items.SHIELD)));
                b.p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
        });

        part("wear", () -> {
            for (final double fall : new double[]{0, 5, 20, 80}) {
                b.wear(new ItemStack(Items.NETHERITE_HELMET), new ItemStack(Items.ELYTRA), new ItemStack(Items.NETHERITE_LEGGINGS), new ItemStack(Items.NETHERITE_BOOTS));
                a.p.getInventory().setItem(0, mace(5, 0)); a.slot(0);
                a.put(A); b.put(A.add(2, 0, 0)); b.hugeHealth();
                hang(36, a, b);
                b.p.setHealth(1024); b.p.invulnerableTime = 0; a.p.fallDistance = (float) fall; a.attack(b.p);
                say("one mace hit from " + fall + " wears helmet " + b.p.getItemBySlot(EquipmentSlot.HEAD).getDamageValue() + "/" + new ItemStack(Items.NETHERITE_HELMET).getMaxDamage() + " elytra " + b.p.getItemBySlot(EquipmentSlot.CHEST).getDamageValue() + "/432 legs " + b.p.getItemBySlot(EquipmentSlot.LEGS).getDamageValue() + "/" + new ItemStack(Items.NETHERITE_LEGGINGS).getMaxDamage() + " mace " + a.p.getMainHandItem().getDamageValue() + "/" + a.p.getMainHandItem().getMaxDamage() + " damage " + f(1024 - b.p.getHealth()));
            }
        });

        part("arrows from a flight", () -> {
            for (final double speed : new double[]{0, 1.68, 2.5}) for (final int draw : new int[]{10, 20}) {
                flying(a); flying(b); b.hugeHealth();
                a.p.getInventory().setItem(0, item(Items.BOW, Enchantments.POWER, 5, Enchantments.PUNCH, 2)); a.slot(0);
                a.p.getInventory().setItem(9, new ItemStack(Items.ARROW, 64));
                double sum = 0; int hits = 0; final StringBuilder all = new StringBuilder(); Vec3 told = null; double fast = 0;
                for (int k = 0; k < 6; k++) {
                    a.put(new Vec3(-40.5, 200, 0.5)); a.yaw = -90; a.pitch = 0;
                    a.use(InteractionHand.MAIN_HAND);
                    for (int t = 0; t < draw; t++) { a.pos = a.pos.add(speed, 0, 0); a.move(false); a.p.fallDistance = 0; tick(); }
                    b.put(a.pos.add(12, 0.8, 0)); b.p.setHealth(1024); b.p.invulnerableTime = 0; b.p.setDeltaMovement(1.6, 0, 0); b.got.clear();
                    a.net.handlePlayerAction(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN, a.sequence++));
                    for (final Entity e : level.getAllEntities()) if (e instanceof AbstractArrow && e.tickCount == 0) fast = e.getDeltaMovement().length();
                    for (int t = 0; t < 8 && b.p.getHealth() == 1024; t++) { b.p.setDeltaMovement(1.6, 0, 0); tick(); }
                    final double d = 1024 - b.p.getHealth();
                    if (d > 0) { hits++; sum += d; told = b.pushed(); }
                    all.append(" ").append(f(d));
                    final List<Entity> gone = new ArrayList<>(); for (final Entity e : level.getAllEntities()) if (e instanceof Projectile) gone.add(e); gone.forEach(Entity::discard);
                }
                say("bow power 5 drawn " + draw + " at " + speed + " blocks a tick: arrow " + f(fast) + " a tick, hits " + hits + " of 6, damage" + all + " target told " + f(told));
            }
        });

        part("crossbow and trident", () -> {
            say("crossbow quick charge 3 takes " + net.minecraft.world.item.CrossbowItem.getChargeDuration(item(Items.CROSSBOW, Enchantments.QUICK_CHARGE, 3), a.p) + " ticks, without " + net.minecraft.world.item.CrossbowItem.getChargeDuration(new ItemStack(Items.CROSSBOW), a.p));
        });

        part("fireworks", () -> {
            for (final int flight : new int[]{1, 2, 3}) {
                final StringBuilder s = new StringBuilder();
                for (int k = 0; k < 12; k++) {
                    flying(a); a.p.getInventory().setItem(0, rocket(flight)); a.slot(0);
                    a.put(new Vec3(0.5, 250, 0.5)); a.vel = new Vec3(1.6, 0, 0); tick(); a.glide();
                    a.use(InteractionHand.MAIN_HAND);
                    int t = 0;
                    boolean there = true;
                    while (there && t < 80) { a.pos = a.pos.add(0.3, 0, 0); a.move(false); tick(); t++; there = false; for (final Entity e : level.getAllEntities()) there |= e instanceof FireworkRocketEntity; }
                    s.append(" ").append(t);
                    a.p.stopFallFlying();
                }
                say("firework " + flight + " burns ticks" + s);
            }
        });

        part("glide against the game's own", () -> {
            double worst = 0, worstFire = 0, slow = 0;
            for (int k = 0; k < 400; k++) {
                final java.util.Random r = new java.util.Random(k);
                final Vec3 look = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
                final Vec3 v = new Vec3(r.nextDouble() * 4 - 2, r.nextDouble() * 4 - 2, r.nextDouble() * 4 - 2);
                a.look(look); a.p.setXRot(a.pitch); a.p.setYRot(a.yaw);
                a.p.setDeltaMovement(v); a.p.startFallFlying();
                a.p.travel(Vec3.ZERO);
                worst = Math.max(worst, a.p.getDeltaMovement().distanceTo(SwarmAir.glide(v, look, false)));
                a.p.stopFallFlying();
                a.p.setPos(A.x, 250, A.z);
            }
            say("one tick of our glide is off by at most " + f(worst));
            for (final boolean fall : new boolean[]{true, false}) for (final double deg : new double[]{-38, 0}) {
                a.p.removeAllEffects();
                if (fall) a.p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 2000));
                a.look(at(deg)); a.p.setXRot(a.pitch); a.p.setYRot(a.yaw); a.p.setDeltaMovement(1.6, 0, 0);
                final StringBuilder s = new StringBuilder();
                for (int t = 1; t <= 80; t++) { a.p.startFallFlying(); a.p.travel(Vec3.ZERO); a.p.setPos(A.x, 250, A.z); if (t % 10 == 0) s.append(" ").append(f(a.p.getDeltaMovement())); }
                say((fall ? "slow falling" : "nothing") + ", look " + deg + ":" + s);
            }
            // out of a glide: how a player moves in the air
            a.p.removeAllEffects(); a.p.stopFallFlying(); a.p.setDeltaMovement(2, -1.5, 0);
            final StringBuilder s = new StringBuilder();
            for (int t = 1; t <= 6; t++) { a.p.travel(Vec3.ZERO); a.p.setPos(A.x, 250, A.z); s.append(" ").append(f(a.p.getDeltaMovement())); }
            say("falling without elytra from 2,-1.5:" + s);
        });

        part("potions", () -> {
            for (final double d : new double[]{0.5, 1.5, 2.5, 3.5, 4.5}) {
                b.put(A.add(20, 0, 0)); b.heal(); a.put(A);
                final net.minecraft.world.entity.projectile.ThrownPotion t = new net.minecraft.world.entity.projectile.ThrownPotion(level, a.p, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.LONG_SLOW_FALLING));
                final Method splash = null;
                t.setPos(b.pos.x + d, b.pos.y, b.pos.z);
                for (final java.lang.reflect.Method m : net.minecraft.world.entity.projectile.ThrownPotion.class.getDeclaredMethods()) if (m.getName().equals("onHit")) { m.setAccessible(true); m.invoke(t, new net.minecraft.world.phys.BlockHitResult(t.position(), net.minecraft.core.Direction.UP, net.minecraft.core.BlockPos.containing(t.position()), false)); }
                final MobEffectInstance e = b.p.getEffect(MobEffects.SLOW_FALLING);
                say("splash of slow falling " + d + " blocks off: " + (e == null ? "nothing" : e.getDuration() + " ticks"));
            }
            b.heal();
        });
        System.out.println("PART end");
    }

    private interface Method {}
}
