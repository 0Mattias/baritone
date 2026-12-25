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
import baritone.api.utils.BlockOptionalMeta;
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
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * What a bot of a swarm knows about itself and about what is around it. It only says so when the planner asks.
 */
final class SwarmSenses {

    private static final double MAX_FAR = 64;
    private static final int MAX_ENTITIES = 64;
    // looking further than this for walls in between is of no use to anybody
    private static final double SIGHT = 32;
    private static final int MAX_NAMES = 8;
    private static final int MAX_PLACES = 64;
    // with one place for each chunk. a line has room for about 2500 places
    private static final int MAX_CHUNKS = 256;
    // whoever wants to know where to go doesn't have to know how many of them there are beyond that
    private static final int MAX_COUNTED = 64;
    private static final int CHUNKS = 32;
    // the blocks of one section, which are looked at from the height of the player on
    private static final int SECTION = 16 * 16 * 16;
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND};

    private SwarmSenses() {}

    /**
     * The blocks that go by these names, or {@code null} if none does. One with a {@code #} in front is a tag, and one can have
     * a state behind it, like {@code end_portal_frame[eye=false]}
     *
     * @throws RuntimeException if no such block has a state like that
     */
    static BlockOptionalMetaLookup blocks(final List<String> names) {
        final List<BlockOptionalMeta> blocks = new ArrayList<>();
        for (final String name : names) {
            final int state = name.indexOf('[');
            final Identifier id = Identifier.tryParse(name.startsWith("#") ? name.substring(1) : state < 0 ? name : name.substring(0, state));
            if (id == null) {
                continue;
            }
            if (!name.startsWith("#")) {
                BuiltInRegistries.BLOCK.getOptional(id).ifPresent(block -> blocks.add(state < 0 ? new BlockOptionalMeta(block) : new BlockOptionalMeta(name)));
                continue;
            }
            final TagKey<Block> tag = TagKey.create(Registries.BLOCK, id);
            for (final Block block : BuiltInRegistries.BLOCK) {
                if (block.defaultBlockState().is(tag)) {
                    blocks.add(new BlockOptionalMeta(block));
                }
            }
        }
        return blocks.isEmpty() ? null : new BlockOptionalMetaLookup(blocks.toArray(new BlockOptionalMeta[0]));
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
        seen.addProperty("day", Math.floorMod(ctx.world().getOverworldClockTime(), 24_000L));
        // how many blocks there are between here and the sky, and how many ways into where it stands
        seen.addProperty("deep", deep(ctx, feet));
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
        for (final ItemStack stack : me.getInventory().getNonEquipmentItems()) {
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

    /**
     * How far it is up to the ground. A tree isn't ground, and who stands under one isn't in a mine
     */
    private static int deep(final IPlayerContext ctx, final BlockPos feet) {
        final BlockPos.MutableBlockPos pos = feet.mutable();
        for (int y = ctx.world().getHeight(Heightmap.Types.MOTION_BLOCKING, feet.getX(), feet.getZ()) - 1; y >= feet.getY(); y--) {
            final BlockState state = ctx.world().getBlockState(pos.setY(y));
            if ((!state.getFluidState().isEmpty() || !state.getCollisionShape(ctx.world(), pos).isEmpty()) && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS)) {
                return y + 1 - feet.getY();
            }
        }
        return 0;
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
     * @param what how far to look for what moves and lies about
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
                // a creeper that is about to go off doesn't count as aggressive for the game
                one.addProperty("angry", entity instanceof EnderMan ? ((EnderMan) entity).isCreepy() : entity instanceof Creeper && ((Creeper) entity).getSwellDir() > 0 || entity instanceof Mob && ((Mob) entity).isAggressive());
                if (entity.distanceTo(ctx.player()) < SIGHT && ctx.player().hasLineOfSight(entity)) {
                    one.addProperty("sees", true); // and so it sees the player too
                }
                if (SwarmHitProcess.isSomebodys(entity)) {
                    one.addProperty("owned", true);
                }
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
        return seen;
    }

    /**
     * Where the blocks are that it was asked for. Reads the chunks and nothing else, so that it needn't be on the game's thread
     */
    static JsonObject search(final IPlayerContext ctx, final JsonObject what) {
        final boolean chunks = what.has("chunks") && what.get("chunks").getAsBoolean();
        final int most = Math.max(1, Math.min(chunks ? MAX_CHUNKS : MAX_PLACES, what.has("most") ? what.get("most").getAsInt() : 16));
        final JsonObject places = new JsonObject();
        for (final JsonElement name : what.getAsJsonArray("blocks")) {
            if (places.size() < MAX_NAMES) {
                places.add(name.getAsString(), chunks ? chunks(ctx, name.getAsString(), most) : places(ctx, name.getAsString(), most));
            }
        }
        return places;
    }

    private static JsonArray places(final IPlayerContext ctx, final String name, final int most) {
        final JsonArray places = new JsonArray();
        final BlockOptionalMetaLookup blocks = blocks(List.of(name));
        if (blocks == null) {
            return places;
        }
        final BlockPos feet = ctx.playerFeet();
        final List<BlockPos> found = new ArrayList<>();
        int enough = Integer.MAX_VALUE;
        for (final ChunkPos chunk : loaded(ctx)) {
            final int ring = chunk.getChessboardDistance(ChunkPos.containing(feet));
            if (ring > enough) {
                break;
            }
            found.addAll(BaritoneAPI.getProvider().getWorldScanner().scanChunk(ctx, blocks, chunk, SECTION, -1));
            if (found.size() >= most && enough == Integer.MAX_VALUE) {
                enough = ring + 1; // one behind a corner of the next one can be nearer than those
            }
        }
        found.stream().sorted(Comparator.comparingDouble(feet::distSqr)).limit(most).forEach(pos -> places.add(place(pos)));
        return places;
    }

    /**
     * From the nearest on
     */
    private static List<ChunkPos> loaded(final IPlayerContext ctx) {
        final ChunkPos here = ChunkPos.containing(ctx.playerFeet());
        return ChunkPos.rangeClosed(here, CHUNKS)
                .filter(chunk -> ctx.world().getChunkSource().hasChunk(chunk.x(), chunk.z()))
                .sorted(Comparator.comparingInt(here::getChessboardDistance))
                .collect(Collectors.toList());
    }

    /**
     * In each chunk that has some, the nearest that it found to the player, and how many there are, as far as it counts. All
     * trees of a wood are of no use to whoever wants to know where the next wood is
     */
    private static JsonArray chunks(final IPlayerContext ctx, final String name, final int most) {
        final JsonArray places = new JsonArray();
        final BlockOptionalMetaLookup blocks = blocks(List.of(name));
        if (blocks == null) {
            return places;
        }
        final BlockPos feet = ctx.playerFeet();
        loaded(ctx).stream()
                .map(chunk -> BaritoneAPI.getProvider().getWorldScanner().scanChunk(ctx, blocks, chunk, MAX_COUNTED, -1))
                .filter(found -> !found.isEmpty())
                .limit(most)
                .forEach(found -> {
                    final JsonArray place = place(found.stream().min(Comparator.comparingDouble(feet::distSqr)).get());
                    place.add(Math.min(MAX_COUNTED, found.size()));
                    places.add(place);
                });
        return places;
    }

    private static JsonArray place(final BlockPos pos) {
        final JsonArray place = new JsonArray();
        place.add(pos.getX());
        place.add(pos.getY());
        place.add(pos.getZ());
        return place;
    }

    private static JsonArray spot(final Vec3 at) {
        final JsonArray spot = new JsonArray();
        spot.add(Math.round(at.x * 10) / 10.0);
        spot.add(Math.round(at.y * 10) / 10.0);
        spot.add(Math.round(at.z * 10) / 10.0);
        return spot;
    }
}
