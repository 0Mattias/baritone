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

import baritone.api.BaritoneAPI;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.process.swarm.SwarmWork;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a bot of a swarm knows about itself and about what is around it. It only says so when the planner asks.
 */
final class SwarmSenses {

    private static final double MAX_FAR = 64;
    private static final int MAX_ENTITIES = 64;
    private static final int MAX_NAMES = 8;
    private static final int MAX_PLACES = 64;
    private static final int CHUNKS = 32;
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND};

    private SwarmSenses() {}

    /**
     * The blocks that go by these names, or {@code null} if none does. One with a {@code #} in front is a tag
     */
    static BlockOptionalMetaLookup blocks(final List<String> names) {
        final List<Block> blocks = new ArrayList<>();
        for (final String name : names) {
            final ResourceLocation id = ResourceLocation.tryParse(name.startsWith("#") ? name.substring(1) : name);
            if (id == null) {
                continue;
            }
            if (!name.startsWith("#")) {
                BuiltInRegistries.BLOCK.getOptional(id).ifPresent(blocks::add);
                continue;
            }
            final TagKey<Block> tag = TagKey.create(Registries.BLOCK, id);
            for (final Block block : BuiltInRegistries.BLOCK) {
                if (block.defaultBlockState().is(tag)) {
                    blocks.add(block);
                }
            }
        }
        return blocks.isEmpty() ? null : new BlockOptionalMetaLookup(blocks);
    }

    static JsonObject me(final IPlayerContext ctx) {
        final Player me = ctx.player();
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        final JsonObject seen = new JsonObject();
        seen.addProperty("of", "me");
        seen.addProperty("hp", me.getHealth());
        seen.addProperty("food", me.getFoodData().getFoodLevel());
        seen.addProperty("air", me.getAirSupply());
        seen.addProperty("level", me.experienceLevel);
        seen.addProperty("burns", me.isOnFire());
        seen.addProperty("lava", me.isInLava());
        seen.addProperty("wet", me.isInWater());
        seen.addProperty("ground", me.onGround());
        seen.addProperty("sleeps", me.isSleeping());
        seen.addProperty("day", Math.floorMod(ctx.world().getDayTime(), 24_000L));
        // how many blocks there are between here and the sky, and how many ways into where it stands
        seen.addProperty("deep", Math.max(0, ctx.world().getHeight(Heightmap.Types.MOTION_BLOCKING, feet.getX(), feet.getZ()) - feet.getY()));
        seen.addProperty("open", open(ctx, feet));
        final JsonObject worn = new JsonObject();
        for (final EquipmentSlot slot : WORN) {
            final ItemStack stack = me.getItemBySlot(slot);
            if (!stack.isEmpty()) {
                worn.add(slot.getName(), thing(stack));
            }
        }
        seen.add("worn", worn);
        final Map<String, Integer> bag = new TreeMap<>();
        final JsonArray tools = new JsonArray();
        for (final ItemStack stack : me.getInventory().items) {
            if (stack.isEmpty()) {
                continue;
            }
            bag.merge(SwarmPlan.name(stack.getItem()), stack.getCount(), Integer::sum);
            if (stack.isDamageableItem()) {
                tools.add(thing(stack));
            }
        }
        seen.add("bag", SwarmWork.goods(bag));
        seen.add("tools", tools);
        return seen;
    }

    private static int open(final IPlayerContext ctx, final BlockPos feet) {
        int open = isOpen(ctx, feet.below()) ? 1 : 0;
        open += isOpen(ctx, feet.above(2)) ? 1 : 0;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            open += isOpen(ctx, feet.relative(side)) ? 1 : 0;
            open += isOpen(ctx, feet.above().relative(side)) ? 1 : 0;
        }
        return open;
    }

    private static boolean isOpen(final IPlayerContext ctx, final BlockPos pos) {
        return ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos).isEmpty();
    }

    private static JsonObject thing(final ItemStack stack) {
        final JsonObject thing = new JsonObject();
        thing.addProperty("what", SwarmPlan.name(stack.getItem()));
        if (stack.isDamageableItem()) {
            thing.addProperty("left", stack.getMaxDamage() - stack.getDamageValue());
        }
        return thing;
    }

    /**
     * @param what how far to look for what moves and lies about, and which blocks to look for in everything that's loaded
     */
    static JsonObject near(final IPlayerContext ctx, final JsonObject what) {
        final double far = what.has("far") ? Math.min(MAX_FAR, what.get("far").getAsDouble()) : MAX_FAR;
        final List<Entity> entities = new ArrayList<>();
        ctx.entitiesStream().filter(e -> !(e instanceof Player) && !e.isRemoved() && e.distanceTo(ctx.player()) <= far).forEach(entities::add);
        entities.sort(Comparator.comparingDouble(e -> e.distanceToSqr(ctx.player())));
        final JsonArray alive = new JsonArray();
        final JsonArray lies = new JsonArray();
        final JsonArray frames = new JsonArray();
        for (final Entity entity : entities) {
            final JsonObject one = new JsonObject();
            one.addProperty("id", entity.getId());
            one.add("p", spot(entity.position()));
            if (entity instanceof ItemEntity && lies.size() < MAX_ENTITIES) {
                one.addProperty("what", SwarmPlan.name(((ItemEntity) entity).getItem().getItem()));
                one.addProperty("n", ((ItemEntity) entity).getItem().getCount());
                lies.add(one);
            } else if (entity instanceof ItemFrame && frames.size() < MAX_ENTITIES) {
                if (!((ItemFrame) entity).getItem().isEmpty()) {
                    one.addProperty("what", SwarmPlan.name(((ItemFrame) entity).getItem().getItem()));
                    frames.add(one);
                }
            } else if (entity instanceof LivingEntity && alive.size() < MAX_ENTITIES && !((LivingEntity) entity).isDeadOrDying()) {
                one.addProperty("what", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath());
                one.addProperty("hp", ((LivingEntity) entity).getHealth());
                one.addProperty("angry", entity instanceof EnderMan ? ((EnderMan) entity).isCreepy() : entity instanceof Mob && ((Mob) entity).isAggressive());
                final ItemStack held = ((LivingEntity) entity).getMainHandItem();
                if (!held.isEmpty()) {
                    one.addProperty("holds", SwarmPlan.name(held.getItem()));
                }
                alive.add(one);
            }
        }
        final JsonObject seen = new JsonObject();
        seen.addProperty("of", "near");
        seen.add("alive", alive);
        seen.add("lies", lies);
        seen.add("frames", frames);
        if (what.has("blocks")) {
            final int most = what.has("most") ? Math.max(1, Math.min(MAX_PLACES, what.get("most").getAsInt())) : 16;
            final JsonObject places = new JsonObject();
            for (final JsonElement name : what.getAsJsonArray("blocks")) {
                if (places.size() < MAX_NAMES) {
                    places.add(name.getAsString(), places(ctx, name.getAsString(), most));
                }
            }
            seen.add("blocks", places);
        }
        return seen;
    }

    private static JsonArray places(final IPlayerContext ctx, final String name, final int most) {
        final JsonArray places = new JsonArray();
        final BlockOptionalMetaLookup blocks = blocks(List.of(name));
        if (blocks == null) {
            return places;
        }
        // it looks through one ring of chunks after the other, so a few more than asked for have the nearest among them
        final BlockPos feet = ctx.playerFeet();
        BaritoneAPI.getProvider().getWorldScanner().scanChunkRadius(ctx, blocks, most * 4, -1, CHUNKS).stream()
                .sorted(Comparator.comparingDouble(feet::distSqr))
                .limit(most)
                .forEach(pos -> {
                    final JsonArray place = new JsonArray();
                    place.add(pos.getX());
                    place.add(pos.getY());
                    place.add(pos.getZ());
                    places.add(place);
                });
        return places;
    }

    private static JsonArray spot(final Vec3 at) {
        final JsonArray spot = new JsonArray();
        spot.add(Math.round(at.x * 10) / 10.0);
        spot.add(Math.round(at.y * 10) / 10.0);
        spot.add(Math.round(at.z * 10) / 10.0);
        return spot;
    }
}
