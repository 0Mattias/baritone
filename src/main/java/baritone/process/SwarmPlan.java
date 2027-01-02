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
import baritone.api.schematic.ISchematic;
import baritone.api.schematic.IStaticSchematic;
import baritone.api.utils.BetterBlockPos;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.precompute.Ternary;
import baritone.process.swarm.SwarmBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongPredicate;
import java.util.stream.Stream;

/**
 * One bot's part of a building: a box in the world, and what the plan wants there. As a schematic it's that box alone, for
 * {@link BuilderProcess#buildPart}, and what is right in the rest of the building is to be left as it is.
 * <p>
 * A little around that box it also wants gone what this bot itself has put there to stand on. Everything else that isn't in the
 * plan's own box is none of our business: dirt and stone out there are the ground, or somebody's garden.
 */
final class SwarmPlan implements ISchematic {

    /**
     * How far around its part a bot may put something to stand on
     */
    static final int AROUND = 3;
    static final int ABOVE = 2;
    private static final int GROUND_BELOW = 8;
    private static final int FROM_THE_GROUND = 4;

    private final IStaticSchematic plan;
    /**
     * Where the plan is
     */
    final SwarmBox building;
    final SwarmBox area;
    /**
     * Where this bot takes away again what it stood on, and so the box of the schematic
     */
    final SwarmBox site;
    final SwarmBox whole; // the same for the building
    /**
     * Where it put something to stand on, see {@link BlockPos#asLong}. Others look at it on their threads
     */
    private final Set<Long> scaffolding;
    private Set<Long> borrowed = Collections.emptySet(); // and those of them that are something it builds with, for want of dirt
    /**
     * Parts that others are at work on
     */
    private volatile List<SwarmBox> off = Collections.emptyList();
    private Set<Long> asTheyAre = new HashSet<>();
    private Integer top; // the highest layer with anything in it
    private final Map<BlockState, List<AABB>> shapes = new ConcurrentHashMap<>();
    private final Map<Integer, boolean[]> outside = new ConcurrentHashMap<>(); // by layer. searches ask for it
    private volatile boolean onlyDoors;

    SwarmPlan(final IStaticSchematic plan, final int[] corner, final SwarmBox area, final Set<Long> scaffolding) {
        this.plan = plan;
        this.building = new SwarmBox(corner[0], corner[1], corner[2], corner[0] + plan.widthX() - 1, corner[1] + plan.heightY() - 1, corner[2] + plan.lengthZ() - 1);
        this.area = area;
        this.whole = new SwarmBox(this.building.minX - AROUND, this.building.minY - AROUND, this.building.minZ - AROUND, this.building.maxX + AROUND, this.building.maxY + ABOVE, this.building.maxZ + AROUND);
        this.site = new SwarmBox(area.minX - AROUND, area.minY - AROUND, area.minZ - AROUND, area.maxX + AROUND, area.maxY + ABOVE, area.maxZ + AROUND);
        this.scaffolding = scaffolding;
    }

    // a building larger than this isn't looked at for rooms, which would hold up the game
    private static final int MAX_ROOMS = 200_000;
    /**
     * With this many blocks still out, somebody in there may be shut in by the next one
     */
    private static final int NEARLY_DONE = 8;
    private static final int NEARLY_WHOLE = 24;
    private static final double EYES = 1.62;
    private static final int LOOKS_ALONG = 40;
    private static final int TOWER = 12; // from here on there's more than one floor
    private final List<Set<Long>> oneByOne = new ArrayList<>(); // of those, as far as somebody has asked
    private volatile Set<Long> rooms; // searches read it. whole once it's there
    private Set<Long> walkable;
    private Set<String> materials;

    /**
     * Where somebody could stand once all of it is built, and wouldn't get out without breaking something
     */
    private Set<Long> rooms() {
        if (this.rooms != null) {
            return this.rooms;
        }
        final Set<Long> found = new HashSet<>();
        final SwarmBox box = this.building.withRim(1, 1);
        if (box.volume() > MAX_ROOMS) {
            this.rooms = found;
            return found;
        }
        final Deque<BlockPos> next = new ArrayDeque<>();
        for (int x = box.minX; x <= box.maxX; x++) {
            for (int z = box.minZ; z <= box.maxZ; z++) {
                for (int y = box.minY; y <= box.maxY; y++) {
                    if (!this.isRoom(x, y, z) || !this.isRoom(x, y + 1, z)) {
                        continue;
                    }
                    if (x == box.minX || x == box.maxX || z == box.minZ || z == box.maxZ || y == box.maxY) {
                        next.add(new BlockPos(x, y, z));
                    } else {
                        found.add(BlockPos.asLong(x, y, z));
                    }
                }
            }
        }
        while (!next.isEmpty()) {
            final BlockPos pos = next.poll();
            for (final Direction side : Direction.values()) {
                final BlockPos beside = pos.relative(side);
                if (found.remove(beside.asLong())) {
                    next.add(beside);
                }
            }
        }
        this.rooms = found;
        return found;
    }

    private boolean isRoom(final int x, final int y, final int z) {
        if (!this.building.has(x, y, z)) {
            return true;
        }
        final BlockState wanted = this.planned(x, y, z, Blocks.AIR.defaultBlockState());
        return wanted == null || wanted.isAir() || wanted.getBlock() instanceof DoorBlock || wanted.getBlock() instanceof FenceGateBlock || wanted.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    /**
     * Whether this isn't one of its parts but the look at it that comes last. That takes in what is around it or above it too:
     * a large building is looked over by several, each at one side of it
     */
    boolean isLastLook() {
        if (this.area.minX < this.building.minX && this.area.minZ < this.building.minZ && this.area.maxX > this.building.maxX && this.area.maxZ > this.building.maxZ) {
            return true;
        }
        if (this.top == null) {
            int y = this.plan.heightY() - 1;
            while (y > 0 && this.isEmptyLayer(y)) {
                y--;
            }
            this.top = this.building.minY + y;
        }
        return this.area.maxY > this.top;
    }

    boolean isNearlyWholeTower(final int missing) {
        return missing <= NEARLY_WHOLE && this.plan.heightY() >= TOWER && this.isLastLook();
    }

    private boolean isEmptyLayer(final int y) {
        for (int x = 0; x < this.plan.widthX(); x++) {
            for (int z = 0; z < this.plan.lengthZ(); z++) {
                final BlockState there = this.plan.getDirect(x, y, z);
                if (there != null && !there.isAir()) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether it's outside the walls and higher up than anybody reaches from the ground. In the rooms whoever clears up at the
     * end comes through anyway, and out there each step takes another one to get to it
     */
    boolean isHighOutside(final int x, final int y, final int z) {
        return y >= this.building.minY + FROM_THE_GROUND && this.isOutOfTheWalls(x, y, z);
    }

    boolean isOutOfTheWalls(final int x, final int y, final int z) {
        return !this.building.has(x, y, z) || this.outside.computeIfAbsent(y - this.building.minY, this::outsideAt)[(z - this.building.minZ) * this.plan.widthX() + x - this.building.minX];
    }

    /**
     * What belongs there and can't be got at from in the rooms, the last of a flag on top of a tower for instance
     */
    boolean isPlacedFromOutside(final int x, final int y, final int z) {
        return this.isPlannedAt(x, y, z) && Stream.of(Direction.values()).map(side -> new BlockPos(x, y, z).relative(side))
                .allMatch(pos -> this.isOutOfTheWalls(pos.getX(), pos.getY(), pos.getZ()) || this.isPlannedAt(pos.getX(), pos.getY(), pos.getZ()));
    }

    boolean isPlannedAt(final int x, final int y, final int z) {
        final BlockState wanted = this.building.has(x, y, z) ? this.plan.getDirect(x - this.building.minX, y - this.building.minY, z - this.building.minZ) : null;
        return wanted != null && !wanted.isAir();
    }

    /**
     * Whether something of the building is between there and that block, wherever on it he would look. The one that cleared up at a
     * hall walked from spot to spot in there, all along the wall that the last steps hung behind
     */
    boolean isBehindAWall(final int x, final int y, final int z, final BlockPos pos) {
        final Vec3 eyes = new Vec3(x + 0.5, y + EYES, z + 0.5);
        final Vec3 middle = Vec3.atCenterOf(pos);
        return Stream.concat(Stream.of(middle), Arrays.stream(Direction.values()).map(side -> middle.add(0.45 * side.getStepX(), 0.45 * side.getStepY(), 0.45 * side.getStepZ()))).allMatch(to -> {
            for (int i = 1; i < LOOKS_ALONG; i++) {
                final Vec3 at = eyes.lerp(to, (double) i / LOOKS_ALONG);
                final BlockPos cell = BlockPos.containing(at);
                if (!cell.equals(pos) && this.building.has(cell.getX(), cell.getY(), cell.getZ()) && this.isIn(this.planned(cell.getX(), cell.getY(), cell.getZ(), null), at.subtract(cell.getX(), cell.getY(), cell.getZ()))) {
                    return true;
                }
            }
            return false;
        });
    }

    // a roof is stairs, and one looked for steps below it from all along its edge
    private boolean isIn(final BlockState state, final Vec3 spot) {
        return state != null && !state.isAir() && this.shapes.computeIfAbsent(state, there -> there.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()).stream().anyMatch(box -> box.contains(spot));
    }

    /**
     * Whether it's the outermost block of that layer
     */
    boolean isAtTheEdge(final int x, final int y, final int z) {
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            if (this.isHighOutside(x + side.getStepX(), y, z + side.getStepZ())) {
                return true;
            }
        }
        return false;
    }

    /**
     * What one gets to from beside it in this one layer, without going through a wall
     */
    private boolean[] outsideAt(final int y) {
        final int wide = this.plan.widthX();
        final int deep = this.plan.lengthZ();
        final boolean[] found = new boolean[wide * deep];
        final Deque<int[]> next = new ArrayDeque<>();
        for (int x = 0; x < wide; x++) {
            next.add(new int[]{x, 0});
            next.add(new int[]{x, deep - 1});
        }
        for (int z = 0; z < deep; z++) {
            next.add(new int[]{0, z});
            next.add(new int[]{wide - 1, z});
        }
        while (!next.isEmpty()) {
            final int[] at = next.remove();
            if (at[0] < 0 || at[1] < 0 || at[0] >= wide || at[1] >= deep || found[at[1] * wide + at[0]]) {
                continue;
            }
            final BlockState there = this.plan.getDirect(at[0], y, at[1]);
            if (there != null && !there.isAir()) {
                continue;
            }
            found[at[1] * wide + at[0]] = true;
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                next.add(new int[]{at[0] + side.getStepX(), at[1] + side.getStepZ()});
            }
        }
        return found;
    }

    /**
     * Whether from now on it only wants its doors, gates and trapdoors the way they should be, and leaves all else as it is
     */
    void onlyDoors(final boolean only) {
        this.onlyDoors = only;
    }

    private static boolean isUpperHalf(final BlockState wanted) {
        return wanted.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && wanted.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    boolean isNear(final ItemEntity drop) {
        final BlockPos at = drop.blockPosition();
        return at.getX() >= this.building.minX - AROUND && at.getX() <= this.building.maxX + AROUND && at.getZ() >= this.building.minZ - AROUND && at.getZ() <= this.building.maxZ + AROUND;
    }

    /**
     * Whether this came out of building it: something to build with or to stand on, and near enough
     */
    boolean isLeftOver(final ItemEntity drop) {
        final BlockPos at = drop.blockPosition();
        return drop.onGround() && this.site.has(at.getX(), at.getY(), at.getZ()) && !this.isShutIn(at.getX(), at.getY(), at.getZ()) && this.isMaterial(drop);
    }

    /**
     * The same in a room that nobody gets into any more once all of it is built
     */
    boolean isLeftInside(final ItemEntity drop) {
        final BlockPos at = drop.blockPosition();
        return drop.onGround() && this.isShutIn(at.getX(), at.getY(), at.getZ()) && this.isMaterial(drop);
    }

    /**
     * Whether nobody gets up there from the ground any more without something to climb on, like on the roof of a tower. What
     * had fallen down on five of them each of four bots walked to in vain, one after the other, once a castle was whole
     */
    boolean isOutOfReach(final ItemEntity drop) {
        return this.isOutOfReach(drop, (x, y, z) -> null);
    }

    boolean isOutOfReach(final ItemEntity drop, final Count.BlockGetter world) {
        final BlockPos at = drop.blockPosition();
        if (at.getY() < this.building.minY + FROM_THE_GROUND || at.getX() < this.building.minX || at.getX() > this.building.maxX || at.getZ() < this.building.minZ || at.getZ() > this.building.maxZ
                || this.building.volume() > MAX_ROOMS) {
            return false; // there may be a hill beside it
        }
        final Set<Long> walkable = this.walkable(world);
        return !walkable.contains(at.asLong()) && !walkable.contains(at.above().asLong()); // on half a slab it lies in that
    }

    /**
     * Where feet get to from beside it once all of it is built
     */
    private Set<Long> walkable(final Count.BlockGetter world) {
        if (this.walkable != null) {
            return this.walkable;
        }
        final Set<Long> found = new HashSet<>();
        final SwarmBox box = this.building.withRim(1, 1);
        final Deque<BlockPos> next = new ArrayDeque<>();
        for (int x = box.minX; x <= box.maxX; x++) {
            for (int z = box.minZ; z <= box.maxZ; z++) {
                for (int y = this.building.minY; y <= box.maxY && (x == box.minX || x == box.maxX || z == box.minZ || z == box.maxZ); y++) { // with a cellar the ground is further up
                    final BlockState below = y < this.building.minY + FROM_THE_GROUND ? null : world.get(x, y - 1, z);
                    if ((y < this.building.minY + FROM_THE_GROUND || below != null && !below.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) && found.add(BlockPos.asLong(x, y, z))) {
                        next.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        while (!next.isEmpty()) {
            final BlockPos pos = next.poll();
            final boolean jumps = this.isFree(pos.above());
            this.walksTo(pos.above(), found, next); // up a ladder
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos to = pos.relative(side);
                if (jumps) {
                    this.walksTo(to.above(), found, next);
                }
                for (int down = 0; down <= 3 && this.isFree(to); down++, to = to.below()) {
                    this.walksTo(to, found, next);
                }
            }
        }
        this.walkable = found;
        return found;
    }

    private void walksTo(final BlockPos to, final Set<Long> found, final Deque<BlockPos> next) {
        if (this.building.withRim(1, 1).has(to.getX(), to.getY(), to.getZ()) && this.isFree(to) && this.holds(to) && found.add(to.asLong())) {
            next.add(to);
        }
    }

    private boolean isFree(final BlockPos feet) {
        return (this.isRoom(feet.getX(), feet.getY(), feet.getZ()) || this.climbs(feet)) && (this.isRoom(feet.getX(), feet.getY() + 1, feet.getZ()) || this.climbs(feet.above()));
    }

    private boolean holds(final BlockPos feet) {
        return !this.isRoom(feet.getX(), feet.getY() - 1, feet.getZ()) || this.climbs(feet) || feet.getY() <= this.building.minY;
    }

    private boolean climbs(final BlockPos pos) {
        final BlockState wanted = this.building.has(pos.getX(), pos.getY(), pos.getZ()) ? this.planned(pos.getX(), pos.getY(), pos.getZ(), Blocks.AIR.defaultBlockState()) : null;
        return wanted != null && wanted.getBlock() instanceof LadderBlock;
    }

    private boolean isMaterial(final ItemEntity drop) {
        final Item item = drop.getItem().getItem();
        return Baritone.settings().acceptableThrowawayItems.value.contains(item) || this.isInThePlan(item);
    }

    /**
     * Whether the building has that in it somewhere, whoever builds that bit
     */
    boolean isInThePlan(final Item item) {
        if (this.materials == null) {
            this.materials = new HashSet<>();
            for (int x = this.building.minX; x <= this.building.maxX; x++) {
                for (int y = this.building.minY; y <= this.building.maxY; y++) {
                    for (int z = this.building.minZ; z <= this.building.maxZ; z++) {
                        final BlockState wanted = this.planned(x, y, z, Blocks.AIR.defaultBlockState());
                        if (wanted != null && !wanted.isAir()) {
                            this.materials.add(name(wanted));
                        }
                    }
                }
            }
        }
        return this.materials.contains(name(item));
    }

    /**
     * Whether whoever stands there is shut in when the last blocks go in
     */
    boolean isShutIn(final int x, final int y, final int z) {
        return this.rooms().contains(BlockPos.asLong(x, y, z));
    }

    /**
     * Whether it's part of such a room, also up at the head of whoever stands there
     */
    boolean isInRoom(final int x, final int y, final int z) {
        return this.isShutIn(x, y, z) || this.isShutIn(x, y - 1, z);
    }

    /**
     * Whether somebody has put that into such a room to stand on, and nobody else takes it away
     */
    private boolean isStep(final int x, final int y, final int z, final BlockState current) {
        return current != null && !current.isAir() && Baritone.settings().acceptableThrowawayItems.value.contains(current.getBlock().asItem())
                && this.isInRoom(x, y, z) && !this.isRightThere(x, y, z, current) && this.off.stream().noneMatch(box -> box.has(x, y, z));
    }

    /**
     * Whether there's a step like that below a block of the ceiling that still has to be placed. From up here it's in reach,
     * and with the ceiling closed somebody would have to go in there for it
     */
    boolean isAboveAStep(final int x, final int y, final int z, final Count.BlockGetter world) {
        for (int below = y - 1; below >= y - AROUND && this.isInRoom(x, below, z); below--) {
            if (this.isStep(x, below, z, world.get(x, below, z))) {
                return true;
            }
        }
        return false;
    }

    /**
     * How far down it is from up there. What one of several clears up may be a few steps high up, and the way down from those is longer
     */
    int bottom() {
        return Math.min(this.area.minY, this.building.minY);
    }

    /**
     * All of the rooms without a way out that something to climb on is left in
     */
    LongPredicate roomsWith(final Stream<BetterBlockPos> steps) {
        final Set<Long> all = this.rooms();
        final Set<Set<Long>> found = Collections.newSetFromMap(new IdentityHashMap<>());
        steps.forEach(pos -> Stream.of(pos, pos.below()).filter(at -> all.contains(at.asLong())).forEach(at -> found.add(this.roomAt(at, all))));
        return at -> found.stream().anyMatch(room -> room.contains(at));
    }

    // it's asked for with every search, and a hall of thirty by thirty took as long as a whole tick
    private Set<Long> roomAt(final BlockPos at, final Set<Long> all) {
        for (final Set<Long> room : this.oneByOne) {
            if (room.contains(at.asLong())) {
                return room;
            }
        }
        final Set<Long> room = new HashSet<>();
        final Deque<BlockPos> next = new ArrayDeque<>();
        room.add(at.asLong());
        next.add(at);
        while (!next.isEmpty()) {
            final BlockPos pos = next.poll();
            for (final Direction side : Direction.values()) {
                final BlockPos beside = pos.relative(side);
                if (all.contains(beside.asLong()) && room.add(beside.asLong())) {
                    next.add(beside);
                }
            }
        }
        this.oneByOne.add(room);
        return room;
    }

    /**
     * Whether a block of the building can be got at from outside of all its rooms once the rest is there
     */
    boolean isOutside(final int x, final int y, final int z) {
        for (final Direction side : Direction.values()) {
            final int bx = x + side.getStepX();
            final int by = y + side.getStepY();
            final int bz = z + side.getStepZ();
            // the ground below it is no way to get there
            if (by >= this.building.minY && this.isRoom(bx, by, bz) && !this.isShutIn(bx, by, bz) && !this.isShutIn(bx, by - 1, bz)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether it has rooms without a way out, and hardly anything of it is missing any more
     */
    boolean isClosing(final Count.BlockGetter world) {
        if (this.rooms().isEmpty()) {
            return false;
        }
        int out = 0;
        final SwarmBox box = this.building;
        for (int x = box.minX; x <= box.maxX; x++) {
            for (int y = box.minY; y <= box.maxY; y++) {
                for (int z = box.minZ; z <= box.maxZ; z++) {
                    if (!this.isRoom(x, y, z)) {
                        final BlockState current = world.get(x, y, z);
                        if ((current == null || current.canBeReplaced()) && ++out > NEARLY_DONE) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    /**
     * Whether such a block belongs there, whichever way it will look
     */
    boolean comesThere(final int x, final int y, final int z, final BlockState block) {
        final BlockState wanted = this.building.has(x, y, z) ? this.planned(x, y, z, block) : null;
        return wanted != null && wanted.getBlock() == block.getBlock() || this.isRightThere(x, y, z, block);
    }

    void borrows(final Set<Long> borrowed) {
        this.borrowed = borrowed;
    }

    /**
     * Whether that's just a block, and as good to climb on as dirt for somebody who has run out of that
     */
    static boolean isPlain(final BlockState state) {
        return !state.hasBlockEntity() && !(state.getBlock() instanceof FallingBlock) && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) && MovementHelper.canWalkOnBlockState(state) == Ternary.YES;
    }

    /**
     * Dirt with grass on it is still dirt. Beside a castle on a hill two steps had turned green, and nobody took those for steps any more
     */
    static boolean isToClimbOn(final BlockState state) {
        final List<Item> items = Baritone.settings().acceptableThrowawayItems.value;
        return items.contains(state.getBlock().asItem()) || state.is(Blocks.GRASS_BLOCK) && items.contains(Items.DIRT);
    }

    void leaveAlone(final List<SwarmBox> off) {
        this.off = off;
    }

    /**
     * Whether something to climb on stands there, where the plan has nothing or something else
     */
    boolean isInTheWay(final int x, final int y, final int z, final BlockState current) {
        return this.isInTheWay(x, y, z, current, false);
    }

    /**
     * The last look takes in two blocks around the building, and it climbs up to three beside that
     */
    boolean mayClimbAt(final int x, final int y, final int z) {
        return this.whole.has(x, y, z) || this.site.has(x, y, z);
    }

    /**
     * @param told whether somebody has just said that it has put that there to climb on
     */
    boolean isInTheWay(final int x, final int y, final int z, final BlockState current, final boolean told) {
        return current != null && !current.isAir() && (isToClimbOn(current) || (told || this.borrowed.contains(BlockPos.asLong(x, y, z))) && isPlain(current))
                && this.mayClimbAt(x, y, z) && !this.isRightThere(x, y, z, current);
    }

    /**
     * Whether nothing ever comes there, in any part of it, or it's this bot's own part, where it knows what comes
     */
    boolean staysFree(final int x, final int y, final int z, final BlockState current) {
        final BlockState wanted = this.building.has(x, y, z) && !this.area.has(x, y, z) ? this.planned(x, y, z, current) : null;
        return wanted == null || wanted.isAir();
    }

    /**
     * What should be somewhere in the site, or {@code null} where that doesn't matter
     *
     * @param current what is there, or {@code null} if it isn't loaded
     */
    BlockState wanted(final int x, final int y, final int z, final BlockState current) {
        if (this.onlyDoors) {
            final BlockState door = current != null && current.hasProperty(BlockStateProperties.OPEN) && this.area.has(x, y, z) && this.building.has(x, y, z) ? this.planned(x, y, z, current) : null;
            return door != null && isRight(current, door) ? door : null;
        }
        if (this.area.has(x, y, z) && this.building.has(x, y, z)) {
            return this.planned(x, y, z, current);
        }
        final boolean goes = current != null && !current.isAir() && this.scaffolding.contains(BlockPos.asLong(x, y, z))
                && (isToClimbOn(current) || this.borrowed.contains(BlockPos.asLong(x, y, z)) && isPlain(current))
                && this.off.stream().noneMatch(box -> box.has(x, y, z)) && !this.isRightThere(x, y, z, current)
                // whoever closes the ceiling takes out what stands below it, no matter whose it is. not before the rooms are known, that takes a while
                || this.rooms != null && y < this.area.minY && this.area.has(x, this.area.minY, z) && this.isStep(x, y, z, current);
        return goes ? Blocks.AIR.defaultBlockState() : null;
    }

    BlockState planned(final int x, final int y, final int z, final BlockState current) {
        final int px = x - this.building.minX;
        final int py = y - this.building.minY;
        final int pz = z - this.building.minZ;
        if (!this.plan.inSchematic(px, py, pz, current)) {
            return null;
        }
        final BlockState wanted = this.plan.desiredState(px, py, pz, current, Collections.emptyList());
        return wanted == null || Baritone.settings().buildSkipBlocks.value.contains(wanted.getBlock()) ? null : wanted;
    }

    /**
     * Whether that's what the builder would leave as it is
     */
    static boolean isRight(final BlockState current, final BlockState wanted) {
        if (current.getBlock() instanceof LiquidBlock && wanted.isAir() && !current.getFluidState().isSource()) {
            return true; // it's gone once its source is, and nobody can take it away before
        }
        final List<Block> instead = Baritone.settings().buildSubstitutes.value.get(wanted.getBlock());
        return instead != null && instead.contains(current.getBlock()) || BuilderProcess.valid(current, wanted, false);
    }

    /**
     * Whether a block of the building is there already. Not for air, that is no block to be careful with
     */
    boolean isRightThere(final int x, final int y, final int z, final BlockState current) {
        if (current == null || current.isAir() || !this.building.has(x, y, z)) {
            return false;
        }
        final BlockState wanted = this.planned(x, y, z, current);
        return wanted != null && !wanted.isAir() && isRight(current, wanted);
    }

    /**
     * Doors, gates and trapdoors that nobody can get to or that don't stay as they are clicked
     */
    void leave(final Set<Long> asTheyAre) {
        this.asTheyAre = asTheyAre;
    }

    void leaveAsItIs(final int x, final int y, final int z) {
        this.asTheyAre.add(BlockPos.asLong(x, y, z));
    }

    /**
     * Whether a door is right but for being open or shut. Whoever goes through it leaves it open, so only the last look at
     * all of it is about that
     */
    boolean isLeftOpen(final int x, final int y, final int z, final BlockState current) {
        if (!current.hasProperty(BlockStateProperties.OPEN) || !this.isLastLook() || !this.area.has(x, y, z) || !this.building.has(x, y, z) || this.asTheyAre.contains(BlockPos.asLong(x, y, z))) {
            return false;
        }
        final BlockState wanted = this.planned(x, y, z, current);
        return wanted != null && !isUpperHalf(wanted) && isRight(current, wanted) && BuilderProcess.isOpenOtherwise(current, wanted);
    }

    /**
     * Whether that's the ground below the building or beside its lowest layer. Further up beside a cellar he has to be able to
     * dig, or he doesn't get at its walls and corners. Also what somebody else has put there to stand on, from here
     * nobody can tell that from the ground
     */
    boolean isGround(final int x, final int y, final int z, final BlockState current) {
        return current != null && !current.isAir() && !this.building.has(x, y, z) && y <= this.building.minY && y >= this.building.minY - GROUND_BELOW
                && x >= this.building.minX - AROUND && x <= this.building.maxX + AROUND && z >= this.building.minZ - AROUND && z <= this.building.maxZ + AROUND
                && !this.scaffolding.contains(BlockPos.asLong(x, y, z));
    }

    /**
     * Whether the building has a block there, no matter whose part that is
     */
    boolean isBuiltAt(final int x, final int y, final int z) {
        final BlockState wanted = this.building.has(x, y, z) ? this.planned(x, y, z, Blocks.AIR.defaultBlockState()) : null;
        return wanted != null && !wanted.isAir();
    }

    /**
     * The name of the item that makes this block, without {@code minecraft:}. A block that no item makes has its own name, so
     * that the planner says what is missing
     */
    static String name(final BlockState wanted) {
        final List<Block> instead = Baritone.settings().buildSubstitutes.value.get(wanted.getBlock());
        final Block block = instead == null || instead.isEmpty() ? wanted.getBlock() : instead.get(0);
        final Item item = block.asItem();
        return brief(item == Items.AIR ? BuiltInRegistries.BLOCK.getKey(block).toString() : BuiltInRegistries.ITEM.getKey(item).toString());
    }

    static String name(final Item item) {
        return brief(BuiltInRegistries.ITEM.getKey(item).toString());
    }

    private static String brief(final String name) {
        return name.startsWith("minecraft:") ? name.substring("minecraft:".length()) : name;
    }

    /**
     * How many items it takes
     */
    static int items(final BlockState wanted) {
        if (wanted.hasProperty(SlabBlock.TYPE)) {
            return wanted.getValue(SlabBlock.TYPE) == SlabType.DOUBLE ? 2 : 1;
        }
        for (final IntegerProperty many : new IntegerProperty[]{
                BlockStateProperties.CANDLES, BlockStateProperties.PICKLES, BlockStateProperties.LAYERS, BlockStateProperties.EGGS, BlockStateProperties.FLOWER_AMOUNT}) {
            if (wanted.hasProperty(many)) {
                return wanted.getValue(many);
            }
        }
        return 1;
    }

    /**
     * Where the other half of it is, if it comes with that one, or {@code null}
     */
    static BlockPos comesWith(final BlockState wanted, final int x, final int y, final int z) {
        if (wanted.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return wanted.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER ? new BlockPos(x, y - 1, z) : null;
        }
        if (wanted.hasProperty(BlockStateProperties.BED_PART)) {
            final Direction facing = wanted.getValue(BedBlock.FACING);
            return wanted.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD ? new BlockPos(x, y, z).relative(facing.getOpposite()) : null;
        }
        return null;
    }

    /**
     * What there is to do, counted a few blocks at a time
     */
    static final class Count {

        private final SwarmPlan plan;
        private final BlockGetter world;
        private long next;
        private final Map<String, Integer> need = new TreeMap<>();
        private int extra;
        private int left;
        private int open;
        private boolean unseen;

        interface BlockGetter {
            /**
             * What is there, or {@code null} if it isn't loaded
             */
            BlockState get(int x, int y, int z);
        }

        Count(final SwarmPlan plan, final BlockGetter world) {
            this.plan = plan;
            this.world = world;
        }

        /**
         * @return how many blocks it didn't use up, 0 when it isn't through yet
         */
        int go(int blocks) {
            final SwarmBox box = this.plan.site;
            while (blocks > 0 && this.next < box.volume() && !this.unseen) {
                blocks--;
                final int x = box.minX + (int) (this.next % box.widthX());
                final int z = box.minZ + (int) (this.next / box.widthX() % box.lengthZ());
                final int y = box.minY + (int) (this.next / box.widthX() / box.lengthZ());
                this.next++;
                final BlockState current = this.world.get(x, y, z);
                if (current == null) {
                    if (!this.plan.area.has(x, y, z)) {
                        continue; // only what it stood on would be out there
                    }
                    this.unseen = true;
                    break;
                }
                this.one(x, y, z, current);
            }
            return this.isOver() ? blocks : 0;
        }

        private void one(final int x, final int y, final int z, final BlockState current) {
            final BlockState wanted = this.plan.wanted(x, y, z, current);
            if (wanted == null || isRight(current, wanted) && !this.liesWrong(x, y, z, current, wanted)) {
                if (wanted != null && !wanted.isAir() && !isUpperHalf(wanted) && BuilderProcess.isOpenOtherwise(current, wanted) && wanted.getValue(BlockStateProperties.OPEN) && !this.plan.asTheyAre.contains(BlockPos.asLong(x, y, z))) {
                    this.left++; // it's placed shut, and one more click opens it
                    this.extra++;
                } else if (wanted != null && this.plan.isLeftOpen(x, y, z, current)) {
                    this.open++;
                }
                return;
            }
            this.left++;
            final boolean isPart = BuilderProcess.isPartOf(current, wanted); // the rest goes on top of it
            if (!isPart && !current.isAir() && !(current.canBeReplaced() && !wanted.isAir())) {
                this.extra++;
            }
            if (wanted.isAir()) {
                return;
            }
            final BlockPos half = comesWith(wanted, x, y, z);
            if (half != null) {
                final BlockState there = this.world.get(half.getX(), half.getY(), half.getZ());
                final BlockState other = there == null || !this.plan.building.has(half.getX(), half.getY(), half.getZ()) ? null : this.plan.planned(half.getX(), half.getY(), half.getZ(), there);
                if (other != null && other.getBlock() == wanted.getBlock() && !isRight(there, other)) {
                    return; // counted there
                }
            }
            this.need.merge(name(wanted), items(wanted) - (isPart ? items(current) : 0), Integer::sum);
        }

        /**
         * A rail round a corner or up a slope with others at both of its ends, that would have turned to them by now
         */
        private boolean liesWrong(final int x, final int y, final int z, final BlockState current, final BlockState wanted) {
            if (!(wanted.getBlock() instanceof BaseRailBlock) || current.getBlock() != wanted.getBlock() || BuilderProcess.railShape(current) == BuilderProcess.railShape(wanted)
                    || Baritone.settings().buildIgnoreExisting.value || Baritone.settings().buildIgnoreProperties.value.contains("shape")) {
                return false;
            }
            for (final BlockPos end : BuilderProcess.endsOf(BuilderProcess.railShape(wanted), new BlockPos(x, y, z))) {
                if (!this.isRailThere(end) && !this.isRailThere(end.below())) {
                    return false;
                }
            }
            return true;
        }

        private boolean isRailThere(final BlockPos pos) {
            final BlockState there = this.world.get(pos.getX(), pos.getY(), pos.getZ());
            if (there == null || !(there.getBlock() instanceof BaseRailBlock)) {
                return false;
            }
            final BlockState wanted = this.plan.planned(pos.getX(), pos.getY(), pos.getZ(), there);
            return wanted == null || isRight(there, wanted);
        }

        /**
         * Through with all of it, or some of it can't be seen
         */
        boolean isOver() {
            return this.unseen || this.next >= this.plan.site.volume();
        }

        /**
         * Whether all of it could be seen
         */
        boolean isWhole() {
            return this.isOver() && !this.unseen;
        }

        Map<String, Integer> need() {
            return this.need;
        }

        int extra() {
            return this.extra;
        }

        int left() {
            return this.left;
        }

        /**
         * Doors that are right but for being open or shut
         */
        int open() {
            return this.open;
        }
    }

    // as a schematic, from the lowest corner of the site

    @Override
    public boolean inSchematic(final int x, final int y, final int z, final BlockState current) {
        return ISchematic.super.inSchematic(x, y, z, current) && this.wanted(x + this.site.minX, y + this.site.minY, z + this.site.minZ, current) != null;
    }

    @Override
    public BlockState desiredState(final int x, final int y, final int z, final BlockState current, final List<BlockState> approxPlaceable) {
        final BlockState wanted = this.wanted(x + this.site.minX, y + this.site.minY, z + this.site.minZ, current);
        return wanted == null ? Blocks.AIR.defaultBlockState() : wanted;
    }

    /**
     * Also asked outside of the box
     */
    @Override
    public boolean isKept(final int x, final int y, final int z, final BlockState current) {
        return this.isRightThere(x + this.site.minX, y + this.site.minY, z + this.site.minZ, current);
    }

    @Override
    public int widthX() {
        return this.site.widthX();
    }

    @Override
    public int heightY() {
        return this.site.heightY();
    }

    @Override
    public int lengthZ() {
        return this.site.lengthZ();
    }
}
