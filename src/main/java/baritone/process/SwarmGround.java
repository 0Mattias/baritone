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
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.path.IPathExecutor;
import baritone.api.process.IBaritoneProcess;
import baritone.api.schematic.IStaticSchematic;
import baritone.api.schematic.format.ISchematicFormat;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.BlockOptionalMetaLookup;
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.RotationUtils;
import baritone.behavior.PathingBehavior;
import baritone.pathing.movement.MovementHelper;
import baritone.pathing.movement.movements.MovementPillar;
import baritone.pathing.path.PathExecutor;
import baritone.process.swarm.SwarmBox;
import baritone.process.swarm.SwarmTask;
import baritone.process.swarm.SwarmWork;
import baritone.utils.schematic.SchematicSystem;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The game for {@link SwarmWork}: has Baritone's own processes do the work, and looks at how far it is.
 */
final class SwarmGround implements SwarmWork.Ground {

    // looking at a block takes well under a microsecond. a part has a few hundred
    private static final int COUNT_PER_TICK = 4096;
    // the builder says that it's done, and the count says that it isn't: a server that was slow, or somebody broke something
    private static final int TICKS_BEFORE_AGAIN = 10;
    // about as far as it could place something
    private static final double REACH = 5.5;
    private static final int TICKS_ON_THE_SPOT = 60;
    // a line has room for so many places
    private static final int MAX_SPOTS = 1500;
    private static final int MAX_POND = 1 << 16;
    private static final double NEAR_FIELD = 8;
    /**
     * That costs two hearts of its ten, and with less than seven left it doesn't. From a roof that's higher it jumps too when
     * one jump gets it all the way down, and it has five hearts left then
     */
    private static final int JUMP_DOWN = 7;
    private static final int NO_DAMAGE = 3;
    private static final int HEALTH_TO_JUMP_DOWN = 14;
    private static final int HEALTH_LEFT_AT_LEAST = 6; // after a jump from where it would stand for good
    // digging has got nowhere for so long
    private static final int STILL_TICKS = 100;
    // questions about blocks that it looks into at a time
    private static final int MAX_SEARCHES = 8;
    private static final SwarmBox NOWHERE = new SwarmBox(0, Integer.MIN_VALUE, 0, 0, Integer.MIN_VALUE, 0);
    // where it stood on something. nobody goes back for what is older than this many blocks
    private static final int MAX_SCAFFOLDING = 10_000;

    private static final SwarmLimits ONLY_WALK = new SwarmLimits(Collections.emptyList(), NOWHERE, (x, y, z, current) -> true);

    private final Baritone baritone;
    private final IPlayerContext ctx;
    private final Map<String, Loaded> files = new HashMap<>();
    private final Deque<Look> looks = new ArrayDeque<>();
    private final Deque<JsonObject> answers = new ArrayDeque<>();
    private final Deque<CompletableFuture<JsonObject>> searches = new ArrayDeque<>();
    private volatile SwarmLimits limits;
    private boolean working;
    private boolean aside;
    private CompletableFuture<Read> file;
    private final Set<Long> scaffolding = ConcurrentHashMap.newKeySet();
    private final Set<Long> borrowed = ConcurrentHashMap.newKeySet(); // those of them that are something it builds with
    private final Set<Long> climbedOnNow = new HashSet<>(); // what it has put there since this part began
    private final Set<Long> doorsAsTheyAre = new HashSet<>(); // see SwarmPlan.leave
    private int doorsOpen;
    private SwarmWork.Progress beforeDoors; // how the last look ends, once it has shut the doors
    private boolean sawToDoors; // so it doesn't do that again, whatever is still to do by then
    private static final double NEAR_DROP = 6;
    private static final int UP_THE_STAIRS = 5;
    private static final int ONE_FLOOR = 4; // through a hatch, and half a heart
    private static final float HEALTH_FOR_A_FLOOR = 10;
    private static final int MAX_TICKS_TO_PICK_UP = 200;
    private static final int TICKS_BETWEEN_SEARCHES = 10; // until then
    private static final int TICKS_FOR_A_SEARCH = 40;
    private long ticks;
    private long allowedAt; // to dig, or to jump down
    private final Set<Long> stays = new HashSet<>(); // of what it could have taken away from where it stands
    private BlockPos takes;
    private static final int NEAR_A_STEP = 4;
    private static final int MAX_TICKS_STEPPING_OFF = 60;
    private boolean stepsOff;
    private int ticksSteppingOff;
    private boolean hasSteppedOff; // or there's nowhere to
    private BlockPos standsAt;
    private int standsSince;
    private final Set<Integer> leaveLying = new HashSet<>(); // drops that it didn't get to, or that aren't from building
    private String building; // that it came to last
    private int picksUp; // the drop that it's on its way to
    private int ticksToPickUp;
    private SwarmPlan plan;
    private SwarmPlan.Count count;
    private SwarmWork.Progress counted;
    private int again;
    // it found no way with what it may do as a rule, and now may do a little more
    private boolean anyWay;
    private List<SwarmBox> around = Collections.emptyList(); // where others are at work and it's shut in itself, see isHopeless
    // and with no dirt left to climb on, of what it builds with. it stood on a single step outside a keep for ten minutes, fifteen up
    private volatile boolean climbsOnAnything;
    // before that it may jump down from higher up, off a roof for instance. digging itself out would leave a hole there
    private boolean jumpsDown;
    private boolean jumpsAnyway; // there is no other way down at all
    private int jump = JUMP_DOWN;
    private int fewest;
    private boolean isNearlyWhole;
    // the building it was last at work on, and in which dimension: on its way somewhere it doesn't dig through that
    private SwarmPlan known;
    private String knownIn;
    private Map<String, Integer> bag;
    private SwarmSkillProcess skill;
    private boolean mining;
    private BlockPos lastFeet;
    private int lastCount;
    private int still;
    private boolean respawned;

    /**
     * A plan as it was in a file
     */
    private static final class Loaded {
        private final long modified;
        private final CompletableFuture<Read> plan;

        private Loaded(final long modified, final CompletableFuture<Read> plan) {
            this.modified = modified;
            this.plan = plan;
        }
    }

    private static final class Read {
        private final IStaticSchematic plan;
        private final String sum;
        private final String problem;

        private Read(final IStaticSchematic plan, final String sum, final String problem) {
            this.plan = plan;
            this.sum = sum;
            this.problem = problem;
        }

        /**
         * Why this can't be used where somebody wants the plan with that sum, or {@code null}
         */
        private String problem(final String name, final String sum) {
            return this.problem != null || sum == null || sum.equals(this.sum) ? this.problem : "has another " + name + " than the planner";
        }
    }

    private static final class Look {
        private final long id;
        private final SwarmTask part;
        private final CompletableFuture<Read> file;
        private SwarmPlan plan;
        private SwarmPlan.Count count;

        private Look(final long id, final SwarmTask part, final CompletableFuture<Read> file) {
            this.id = id;
            this.part = part;
            this.file = file;
        }
    }

    SwarmGround(final Baritone baritone) {
        this.baritone = baritone;
        this.ctx = baritone.getPlayerContext();
    }

    /**
     * What paths have to leave alone right now, or {@code null}
     */
    SwarmLimits limits() {
        final SwarmLimits limits = this.limits;
        if (limits == null || this.wasPushedAside()) {
            return null;
        }
        // there may be more than one drop on the way, and each of them hurts
        final int most = mostToJump(ctx.player().getHealth(), this.jumpsAnyway);
        return limits.fall() > most ? limits.falling(most < JUMP_DOWN ? 0 : JUMP_DOWN) : limits;
    }

    private static int mostToJump(final float health, final boolean anyway) {
        return (int) health - (anyway ? HEALTH_LEFT_AT_LEAST - NO_DAMAGE : HEALTH_TO_JUMP_DOWN - JUMP_DOWN);
    }

    /**
     * @param drop from here to where it wants to be
     */
    static int jump(final int drop, final float health, final boolean anyway) {
        return drop > JUMP_DOWN && drop <= mostToJump(health, anyway) ? drop : JUMP_DOWN;
    }

    /**
     * It's about to click there with a block in its hand
     */
    void isPlacing(final BlockPos pos, final ItemStack stack) {
        if (this.working && this.limits != ONLY_WALK && (Baritone.settings().acceptableThrowawayItems.value.contains(stack.getItem()) || this.mayClimbOn(stack))) {
            if (this.plan != null && stack.getItem() instanceof BlockItem && this.plan.comesThere(pos.getX(), pos.getY(), pos.getZ(), ((BlockItem) stack.getItem()).getBlock().defaultBlockState())) {
                this.scaffolding.remove(pos.asLong());
                this.borrowed.remove(pos.asLong());
                return; // that's a block of the building, and stays when it builds the next one beside it
            }
            if (this.scaffolding.size() >= MAX_SCAFFOLDING) {
                this.scaffolding.clear();
                this.borrowed.clear();
            }
            this.scaffolding.add(pos.asLong());
            this.climbedOnNow.add(pos.asLong());
            if (Baritone.settings().acceptableThrowawayItems.value.contains(stack.getItem())) {
                this.borrowed.remove(pos.asLong());
            } else {
                this.borrowed.add(pos.asLong());
            }
        }
    }

    /**
     * Whether it's on something, so that it may take what it needs out of the inventory
     */
    boolean isWorking() {
        return this.working;
    }

    /**
     * Whether something else has taken over what this had Baritone do, like a command of the player
     */
    boolean wasPushedAside() {
        return this.working && (this.aside || this.skill != null && this.skill.state() == SwarmSkillProcess.State.PUSHED_ASIDE || baritone.getSwarmWalkProcess().state() == SwarmWalkProcess.State.PUSHED_ASIDE || this.builder().wasPushedAside() || this.farmer().wasPushedAside()
                || baritone.getSwarmChestProcess().state() == SwarmChestProcess.State.PUSHED_ASIDE || baritone.getSwarmFishProcess().state() == SwarmFishProcess.State.PUSHED_ASIDE);
    }

    private BuilderProcess builder() {
        return baritone.getBuilderProcess();
    }

    private FarmProcess farmer() {
        return baritone.getFarmProcess();
    }

    private MineProcess miner() {
        return (MineProcess) baritone.getMineProcess();
    }

    /**
     * Who does this kind of work, or {@code null} if that's none of the skills
     */
    private SwarmSkillProcess skillFor(final SwarmTask.Kind kind) {
        switch (kind) {
            case CRAFT:
            case SMELT:
            case WEAR:
            case TOSS:
                return baritone.getSwarmBenchProcess();
            case EAT:
            case THROW:
            case USE:
            case SLEEP:
            case STEP:
            case SHUT:
            case OUT:
                return baritone.getSwarmUseProcess();
            case HIT:
                return baritone.getSwarmHitProcess();
            default:
                return null;
        }
    }

    void tick() {
        this.ticks++;
        this.bag = null;
        this.look();
    }

    @Override
    public boolean canWork() {
        return !this.isDead() && !ctx.player().isFallFlying();
    }

    @Override
    public boolean isDead() {
        // the credits after the End come before its body does anything again, and wait for the same word
        return ctx.player().getHealth() <= 0 || ctx.minecraft().screen instanceof WinScreen;
    }

    /**
     * Whether its player has it do something, or Baritone does something of its own
     */
    private boolean isUsedOtherwise() {
        final IBaritoneProcess process = baritone.getPathingControlManager().mostRecentInControl().orElse(null);
        return process != null && process.isActive() && !process.isTemporary() && process != this.builder() && process != this.farmer() && process != baritone.getSwarmWalkProcess() && process != baritone.getSwarmChestProcess() && process != baritone.getSwarmFishProcess() && process != baritone.getSwarmProcess()
                && !(process instanceof SwarmSkillProcess) && !(process == this.miner() && this.mining)
                || this.miner().isActive() && !this.mining
                || this.builder().isActive() && !this.builder().isBuildingPart()
                || this.farmer().isActive() && !this.farmer().isFarmingPart();
    }

    @Override
    public String begin(final SwarmTask task) {
        this.aside = this.isUsedOtherwise();
        if (this.aside) {
            this.working = true;
            return null;
        }
        this.fewest = Integer.MAX_VALUE;
        this.anyWay = false;
        this.around = Collections.emptyList();
        this.climbsOnAnything = false;
        this.jumpsDown = false;
        this.jumpsAnyway = false;
        this.allowedAt = this.ticks - TICKS_FOR_A_SEARCH;
        this.plan = null;
        this.climbedOnNow.clear();
        this.picksUp = 0;
        this.stepsOff = false;
        this.count = null;
        this.counted = null;
        this.beforeDoors = null;
        this.sawToDoors = false;
        this.file = null;
        if (task.kind == SwarmTask.Kind.BUILD) {
            this.file = this.load(task.file);
            if (this.file == null) {
                return "has no plan called " + task.file;
            }
        }
        if (task.kind == SwarmTask.Kind.HIT) {
            final String no = baritone.getSwarmHitProcess().refuses(task.id);
            if (no != null) {
                return no;
            }
        }
        BlockOptionalMetaLookup blocks = null;
        if (task.kind == SwarmTask.Kind.MINE) {
            try {
                blocks = SwarmSenses.blocks(task.names);
            } catch (RuntimeException e) { // a state that no such block has
                return "can't read the names of those blocks";
            }
        }
        if (task.kind == SwarmTask.Kind.MINE && blocks == null) {
            return "knows none of those blocks";
        }
        this.working = true;
        this.update(task);
        if (task.kind == SwarmTask.Kind.GO) {
            this.walk(task);
        } else if (task.kind == SwarmTask.Kind.FARM) {
            this.farmer().farmPart(task.area, item(task.seeds));
        } else if (task.kind == SwarmTask.Kind.TAKE || task.kind == SwarmTask.Kind.PUT) {
            baritone.getSwarmChestProcess().go(new BlockPos(task.to[0], task.to[1], task.to[2]), task.kind == SwarmTask.Kind.PUT, task.goods);
        } else if (task.kind == SwarmTask.Kind.FISH) {
            baritone.getSwarmFishProcess().fish(new BlockPos(task.to[0], task.to[1], task.to[2]), new BlockPos(task.water[0], task.water[1], task.water[2]));
        } else if (task.kind == SwarmTask.Kind.MINE) {
            this.mining = true;
            this.still = 0;
            this.lastFeet = null;
            this.miner().mineKnown(task.what == null ? task.count : 0, blocks, this::isOff);
        } else if (task.kind == SwarmTask.Kind.RESPAWN) {
            this.respawned = false;
        } else {
            this.skill = this.skillFor(task.kind);
            if (this.skill != null) {
                this.skill.begin(task);
            }
        }
        return null;
    }

    private static Item item(final String name) {
        final ResourceLocation id = name == null ? null : ResourceLocation.tryParse(name);
        return id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
    }

    @Override
    public void update(final SwarmTask task) {
        this.limits = this.limitsFor(task);
        if (task.kind == SwarmTask.Kind.BUILD && this.plan != null && this.builder().isBuildingPart()) {
            this.tellsAboutSteps(task); // by now somebody else may have come to work on it, or be gone
        }
        if (this.jumpsDown) {
            this.limits = (this.limits == null ? new SwarmLimits(task.off, null, null) : this.limits).falling(this.jump);
        } else if (task.kind == SwarmTask.Kind.BUILD && (task.leave || !task.steps.isEmpty() || this.isNearlyWhole) && this.limits != null && ctx.player().getHealth() >= HEALTH_FOR_A_FLOOR) {
            this.limits = this.limits.falling(ONE_FLOOR); // nobody puts stairs into a hatch for it, and everybody's steps stand in all the rooms
        }
    }

    /**
     * Where the others are at work
     */
    private List<SwarmBox> offFor(final SwarmTask task) {
        return this.around.isEmpty() ? task.off : task.off.stream().filter(box -> !this.digsIn(box)).collect(Collectors.toList());
    }

    // the planner says the same again every now and then, and that's another box with the same corners
    private boolean digsIn(final SwarmBox box) {
        return this.around.stream().anyMatch(other -> other.toString().equals(box.toString()));
    }

    private List<SwarmBox> around(final SwarmTask task) {
        final BlockPos feet = ctx.playerFeet();
        return task.off.stream().filter(box -> box.has(feet.getX(), feet.getY(), feet.getZ())).collect(Collectors.toList());
    }

    private SwarmLimits limitsFor(final SwarmTask task) {
        if (this.plan != null) {
            this.plan.leaveAlone(task.off);
        }
        if (this.picksUp != 0 || this.stepsOff) {
            return ONLY_WALK; // all of it is built, and has to stay that way
        }
        if (task.kind == SwarmTask.Kind.MINE && !task.off.isEmpty()) {
            return new SwarmLimits(task.off, null, null);
        }
        if (task.kind == SwarmTask.Kind.MINE || this.skillFor(task.kind) != null) {
            return null; // in the wild there is nobody's barn, and a mob isn't always out in the open
        }
        if (task.kind != SwarmTask.Kind.BUILD && task.kind != SwarmTask.Kind.GO && !this.anyWay) {
            return ONLY_WALK; // nobody digs through somebody's barn for some wheat
        }
        final SwarmPlan building = this.known != null && this.dimension().equals(this.knownIn) ? this.known : null;
        final List<SwarmBox> off = this.offFor(task);
        if (this.anyWay) {
            return new SwarmLimits(off, null, null).sparing(building == null ? null : building::isGround).under(building == null ? null : building.whole);
        }
        if (task.kind == SwarmTask.Kind.BUILD) {
            // the builder itself leaves alone what is right in the rest of the building, see isKept
            final SwarmPlan plan = this.plan;
            return task.leave && plan != null ? new SwarmLimits(off, plan.whole, (x, y, z, current) -> this.stepsOff && plan.isRightThere(x, y, z, current)).climbing(plan::staysFree) // all of that goes at the end
                    : new SwarmLimits(off, plan == null ? null : plan.site, null);
        }
        if (task.gently) {
            // it only makes room, and there may be somebody's house next door. but out of its own building it may have to climb
            return new SwarmLimits(task.off, building == null ? NOWHERE : building.site, (x, y, z, current) -> !this.scaffolding.contains(BlockPos.asLong(x, y, z))
                    || !SwarmPlan.isToClimbOn(current) && !(this.borrowed.contains(BlockPos.asLong(x, y, z)) && SwarmPlan.isPlain(current)) || building != null && building.isRightThere(x, y, z, current));
        }
        return building == null ? null : new SwarmLimits(task.off, building.site, (x, y, z, current) -> building.isRightThere(x, y, z, current) || building.isGround(x, y, z, current));
    }

    private boolean isOff(final BlockPos pos) {
        final SwarmLimits limits = this.limits;
        return limits != null && limits.isOff(pos.getX(), pos.getY(), pos.getZ());
    }

    private String dimension() {
        return ctx.world().dimension().location().toString();
    }

    private void walk(final SwarmTask task) {
        baritone.getSwarmWalkProcess().walk(task.out != null ? new SwarmWalkProcess.Outside(task.out, task.to[1], task.high)
                : new SwarmWalkProcess.About(task.to[0], task.to[1], task.to[2], task.near, task.high));
    }

    @Override
    public SwarmWork.Progress look(final SwarmTask task) {
        if (this.aside) {
            return new SwarmWork.Progress();
        }
        switch (task.kind) {
            case BUILD:
                return this.lookAtBuild(task);
            case FARM:
                return this.lookAtFarm(task);
            case TAKE:
            case PUT:
                return this.lookAtChest(task);
            case FISH:
                return this.lookAtFishing(task);
            case GO:
                return this.lookAtWalk(task);
            case MINE:
                return this.lookAtMine(task);
            case RESPAWN:
                return this.lookAtRespawn();
            default:
                return this.lookAtSkill(task);
        }
    }

    private SwarmWork.Progress lookAtSkill(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        final SwarmSkillProcess.State state = this.skill.state();
        progress.done = state == SwarmSkillProcess.State.DONE;
        progress.out = state == SwarmSkillProcess.State.OUT;
        progress.full = state == SwarmSkillProcess.State.FULL;
        progress.nothing = state == SwarmSkillProcess.State.NOTHING;
        progress.noWay = state == SwarmSkillProcess.State.NO_WAY || this.skill.pollNoWay();
        progress.counted = this.skill.remaining() >= 0;
        progress.left = Math.max(0, this.skill.remaining());
        progress.busy = task.kind == SwarmTask.Kind.HIT && this.isMoving() || this.skill.isGettingOn() || task.kind == SwarmTask.Kind.SLEEP && ctx.player().isSleeping();
        if (task.to != null) {
            progress.away = Math.sqrt(ctx.playerFeet().distToCenterSqr(task.to[0] + 0.5, task.to[1] + 0.5, task.to[2] + 0.5));
        }
        final JsonObject news = baritone.getSwarmUseProcess().pollNews();
        if (news != null) {
            this.answers.add(news);
        }
        return progress;
    }

    /**
     * Whether it has been to another block lately
     */
    private boolean isMoving() {
        final BlockPos feet = new BlockPos(ctx.playerFeet());
        this.still = feet.equals(this.lastFeet) ? this.still + 1 : 0;
        this.lastFeet = feet;
        return this.still < STILL_TICKS;
    }

    private SwarmWork.Progress lookAtMine(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        final int count = task.what == null ? this.miner().carries() : this.carries(task.what);
        if (count != this.lastCount) {
            this.still = 0;
        }
        this.lastCount = count;
        progress.busy = this.isMoving();
        progress.counted = true;
        progress.left = Math.max(0, task.count - count);
        progress.done = progress.left == 0;
        progress.full = !progress.busy && this.room() == 0;
        if (!progress.done && !this.miner().isActive()) {
            // it says so only in the chat. its player can't have done that, or something else would have the controls
            this.aside = this.isUsedOtherwise();
            progress.noWay = !this.aside;
        }
        return progress;
    }

    private int carries(final String what) {
        return ctx.player().getInventory().getNonEquipmentItems().stream().filter(stack -> !stack.isEmpty() && SwarmPlan.name(stack.getItem()).equals(what)).mapToInt(ItemStack::getCount).sum();
    }

    private SwarmWork.Progress lookAtRespawn() {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        progress.done = !this.isDead();
        if (!progress.done && !this.respawned) {
            this.respawned = true;
            ctx.player().respawn();
            if (ctx.minecraft().screen instanceof WinScreen) {
                ctx.minecraft().setScreen(null);
            }
        }
        return progress;
    }

    /**
     * No way with what it's allowed: allows it more, or if that's how it is already says so
     */
    private boolean isHopeless(final SwarmTask task) {
        // in a tower room without a door two of them stood for four minutes, as all around them was for the others to clear up
        final List<SwarmBox> shutsIn = task.kind == SwarmTask.Kind.BUILD && !task.leave ? this.around(task) : Collections.emptyList();
        if (!shutsIn.stream().allMatch(this::digsIn)) { // on its way out it may have come to where yet another one is at work
            this.around = Stream.concat(this.around.stream(), shutsIn.stream()).collect(Collectors.toList());
            this.allowedAt = this.ticks;
            this.update(task);
            baritone.getPathingBehavior().softCancelIfSafe();
            return false;
        }
        if (this.anyWay && !(task.kind == SwarmTask.Kind.BUILD && this.climbsOnAnythingHelps(task) && this.hangsHigh())) {
            if (this.jumpsAnyway || !this.hangsHigh() || baritone.getInventoryBehavior().hasGenericThrowaway()) {
                return true;
            }
            // fourteen up on a log on the outside of a keep, with nothing to climb on left. there it stood until the others gave up
            this.jumpsAnyway = true;
            if (!this.jumpHelps(downTo(task))) {
                this.jumpsAnyway = false;
                return true;
            }
        }
        this.allowMore(task);
        baritone.getPathingBehavior().softCancelIfSafe(); // the next search has begun already, with what was allowed before
        return false;
    }

    private static int downTo(final SwarmTask task) {
        return task.to != null ? task.to[1] : task.area != null ? task.area.minY : Integer.MAX_VALUE;
    }

    private void allowMore(final SwarmTask task) {
        if (this.jumpHelps(downTo(task))) {
            this.jumpDown(downTo(task));
        } else if (!this.anyWay) {
            this.anyWay = true;
        } else {
            this.climbsOnAnything = true;
        }
        this.allowedAt = this.ticks;
        this.update(task);
    }

    /**
     * Whether it may place that to get out of where it's stuck, and it's taken away again like any other step
     */
    boolean mayClimbOn(final ItemStack stack) {
        return this.climbsOnAnything && this.working && !this.wasPushedAside() && isPlainBlock(stack);
    }

    private static boolean isPlainBlock(final ItemStack stack) {
        return stack.getItem() instanceof BlockItem && SwarmPlan.isPlain(((BlockItem) stack.getItem()).getBlock().defaultBlockState());
    }

    private boolean climbsOnAnythingHelps(final SwarmTask task) {
        return this.anyWay && !this.climbsOnAnything && !task.gently && !baritone.getInventoryBehavior().hasGenericThrowaway()
                && ctx.player().getInventory().getNonEquipmentItems().stream().anyMatch(SwarmGround::isPlainBlock);
    }

    /**
     * A search takes it that whoever has one block to climb on has as many as it needs. On a castle's tower one had a single dirt left,
     * put that under itself, got no further, took it out again and began anew, for five minutes
     */
    private boolean runsShort(final SwarmTask task) {
        final PathExecutor path = baritone.getPathingBehavior().getCurrent();
        if (path == null || task.leave || task.gently || this.climbsOnAnything) {
            return false;
        }
        final long needs = path.toPlace().stream().filter(pos -> !this.plan.isPlannedAt(pos.getX(), pos.getY(), pos.getZ())).count();
        final List<ItemStack> items = ctx.player().getInventory().getNonEquipmentItems();
        return needs > items.stream().filter(stack -> Baritone.settings().acceptableThrowawayItems.value.contains(stack.getItem())).mapToInt(ItemStack::getCount).sum()
                && items.stream().anyMatch(SwarmGround::isPlainBlock);
    }

    /**
     * On a single step with nothing below it, seventeen up at a castle. It had been clearing up there and had no dirt left, so it stood
     * there for ten minutes, and the others took turns in vain
     */
    private boolean hangsHigh() {
        final BlockPos below = ctx.playerFeet().below();
        for (int down = 1; down <= Baritone.settings().maxFallHeightNoWater.value + 1; down++) {
            final BlockPos pos = below.below(down);
            if (!ctx.world().getBlockState(pos).getCollisionShape(ctx.world(), pos).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a search that failed just now may be one that began with what was allowed before
     */
    private boolean isTooEarly() {
        return this.ticks - this.allowedAt < TICKS_FOR_A_SEARCH;
    }

    private boolean jumpHelps(final int down) {
        final int drop = ctx.playerFeet().getY() - down;
        // from further up it was allowed a smaller one only, and then it stood on its last step at a castle for minutes
        return (!this.jumpsDown || jump(drop, ctx.player().getHealth(), this.jumpsAnyway) > this.jump) && drop > Baritone.settings().maxFallHeightNoWater.value && ctx.player().getHealth() >= HEALTH_TO_JUMP_DOWN;
    }

    boolean jumpsDownFirst() {
        final SwarmPlan plan = this.plan;
        if (plan == null || this.limits == null || !this.jumpHelps(plan.bottom())) {
            return false;
        }
        this.jumpDown(plan.bottom());
        this.limits = this.limits.falling(this.jump);
        return true;
    }

    private void jumpDown(final int down) {
        this.jumpsDown = true;
        this.jump = jump(ctx.playerFeet().getY() - down, ctx.player().getHealth(), this.jumpsAnyway);
    }

    private SwarmWork.Progress lookAtFarm(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        progress.away = task.area.away(ctx.player().getX(), ctx.player().getY(), ctx.player().getZ());
        if (this.anyWay && progress.away <= NEAR_FIELD) {
            this.anyWay = false; // that was to get out of where it was. here are fences, and the plots of others
            this.update(task);
        }
        final boolean noWay = this.farmer().pollNoWayForPart();
        final FarmProcess.Crops crops = this.farmer().look(task.area);
        if (crops != null) {
            final int work = crops.ripe + (this.farmer().canPlantPart() ? crops.plantable : 0);
            if (noWay && work == 0) {
                this.farmer().giveUpItems(); // one is behind the fence
            }
            progress.counted = true;
            progress.left = work + this.farmer().itemsAtPart(true);
            progress.done = progress.left == 0;
            progress.full = this.farmer().itemsAtPart(false) > 0;
        }
        progress.noWay = noWay && !progress.done && (progress.away <= NEAR_FIELD || this.isHopeless(task));
        return progress;
    }

    private SwarmWork.Progress lookAtWalk(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        final SwarmWalkProcess.State state = baritone.getSwarmWalkProcess().state();
        final boolean mayMore = !this.anyWay && (!task.gently || this.jumpHelps(task.to[1])) || this.climbsOnAnythingHelps(task);
        if (state == SwarmWalkProcess.State.NO_WAY && (mayMore || this.isTooEarly())) {
            if (this.isTooEarly() && (this.ticks - this.allowedAt) % TICKS_BETWEEN_SEARCHES != 0) {
                return progress; // it looked twenty times a second, from the top of a keep
            }
            if (!this.isTooEarly()) {
                this.allowMore(task); // in the end through a finished wall, if it has built itself in. somebody mends that when it's all looked over
            }
            this.walk(task);
            return progress;
        }
        progress.done = state == SwarmWalkProcess.State.ARRIVED;
        progress.noWay = state == SwarmWalkProcess.State.NO_WAY;
        final BlockPos feet = ctx.playerFeet();
        progress.away = task.out != null ? SwarmWalkProcess.Outside.stepsOut(task.out, feet.getX(), feet.getZ())
                : Math.max(0, Math.hypot(feet.getX() - task.to[0], feet.getZ() - task.to[2]) - task.near);
        return progress;
    }

    private SwarmWork.Progress lookAtChest(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        final SwarmChestProcess process = baritone.getSwarmChestProcess();
        final SwarmChestProcess.State state = process.state();
        progress.away = Math.sqrt(ctx.playerFeet().distToCenterSqr(task.to[0] + 0.5, task.to[1] + 0.5, task.to[2] + 0.5));
        progress.done = state == SwarmChestProcess.State.DONE;
        progress.full = state == SwarmChestProcess.State.FULL;
        progress.noWay = state == SwarmChestProcess.State.NO_WAY || process.pollNoWay() && !this.isTooEarly() && this.isHopeless(task);
        if (progress.done || progress.full) {
            final JsonObject chest = new JsonObject();
            chest.addProperty("k", "chest");
            chest.add("at", spot(task.to));
            chest.add("holds", SwarmWork.goods(process.holds()));
            chest.addProperty("room", process.room());
            this.answers.add(chest);
        }
        return progress;
    }

    private SwarmWork.Progress lookAtFishing(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        final SwarmFishProcess process = baritone.getSwarmFishProcess();
        final BlockPos feet = ctx.playerFeet();
        progress.away = Math.sqrt(feet.distSqr(new BlockPos(task.to[0], task.to[1], task.to[2])));
        progress.out = process.state() == SwarmFishProcess.State.OUT;
        progress.full = process.state() == SwarmFishProcess.State.FULL;
        progress.noWay = process.state() == SwarmFishProcess.State.NO_WAY || process.pollNoWay() && !this.isTooEarly() && this.isHopeless(task);
        return progress;
    }

    private SwarmWork.Progress lookAtBuild(final SwarmTask task) {
        final SwarmWork.Progress progress = new SwarmWork.Progress();
        progress.away = task.area.away(ctx.player().getX(), ctx.player().getY(), ctx.player().getZ());
        if (this.plan == null) {
            if (!this.file.isDone()) {
                return progress;
            }
            final Read read = this.file.getNow(null);
            progress.problem = read.problem(task.file, task.sum);
            if (progress.problem != null) {
                return progress;
            }
            if (!this.dimension().equals(this.knownIn)) {
                this.leaveLying.clear();
                this.building = null;
                this.scaffolding.clear();
                this.borrowed.clear();
                this.doorsAsTheyAre.clear();
            }
            this.plan = new SwarmPlan(read.plan, task.corner, task.area, this.scaffolding);
            this.plan.borrows(this.borrowed);
            this.plan.leave(this.doorsAsTheyAre);
            this.doorsOpen = 0;
            this.known = this.plan;
            this.comeTo(task, this.plan);
            this.takes = null;
            this.stays.clear();
            this.stepsOff = false;
            this.hasSteppedOff = false;
            this.isNearlyWhole = false;
            for (final int[] step : task.steps) { // and what it has put there itself since they all said where theirs are
                final BlockState there = this.seen(step[0], step[1], step[2]); // not there yet when it's on its way back from a chest
                if (there == null && this.plan.mayClimbAt(step[0], step[1], step[2]) || this.plan.isInTheWay(step[0], step[1], step[2], there, true)) {
                    this.scaffolding.add(BlockPos.asLong(step[0], step[1], step[2]));
                    if (there == null || !this.plan.isInTheWay(step[0], step[1], step[2], there)) {
                        this.borrowed.add(BlockPos.asLong(step[0], step[1], step[2])); // whoever said so had no dirt left
                    }
                }
            }
            this.knownIn = this.dimension();
            this.update(task);
            this.build(task);
        }
        if (!this.around.isEmpty() && this.around(task).isEmpty() && ctx.player().onGround()) { // out of there
            this.around = Collections.emptyList();
            this.update(task);
        }
        if (this.beforeDoors != null) {
            if (this.builder().isBuildingPart()) {
                progress.counted = true;
                progress.extra = this.doorsOpen;
                progress.left = this.doorsOpen;
                progress.busy = true; // the builder tries it only for so long
                return progress;
            }
            if (this.beforeDoors.noWay) {
                return this.beforeDoors;
            }
            // it may have placed its last block just then, or picked up by now what it had run out of
            this.beforeDoors = null;
            this.plan.onlyDoors(false);
            this.count = null;
            this.counted = null;
        }
        if (this.counted != null && this.counted.done && baritone.getPathingBehavior().getPlacedBlocks().waitsForAnswer()) { // or its last step comes back when it has said that it's done
            this.counted = null;
            this.count = null;
        }
        if (this.count == null) {
            this.count = new SwarmPlan.Count(this.plan, this::seen);
        }
        this.count.go(COUNT_PER_TICK);
        if (this.count.isOver()) {
            if (this.count.isWhole()) {
                this.borrowed.removeIf(step -> { // it's gone, and what comes there next is somebody's
                    final BlockState there = this.seen(BlockPos.getX(step), BlockPos.getY(step), BlockPos.getZ(step));
                    return there != null && there.isAir();
                });
                this.counted = new SwarmWork.Progress();
                this.counted.counted = true;
                this.counted.need = this.count.need();
                this.counted.extra = this.count.extra();
                this.counted.climbedOn = this.counted.extra - (int) this.climbedOnNow.stream().map(BlockPos::of).filter(pos -> this.plan.isInTheWay(pos.getX(), pos.getY(), pos.getZ(), this.seen(pos.getX(), pos.getY(), pos.getZ()))).count();
                this.counted.left = this.count.left();
                this.counted.done = this.counted.left == 0;
                this.doorsOpen = this.count.open();
                final boolean nearlyWhole = this.plan.isNearlyWholeTower(this.counted.need.values().stream().mapToInt(Integer::intValue).sum());
                if (nearlyWhole != this.isNearlyWhole) { // somebody up there has no other way down to a hole in a wall further below
                    this.isNearlyWhole = nearlyWhole;
                    this.update(task);
                }
                if (this.counted.left < this.fewest) {
                    this.fewest = this.counted.left;
                    if (this.anyWay) { // that was for one place, and the next may be easier to get to
                        this.anyWay = false;
                        this.update(task);
                    }
                }
            }
            this.count = null;
        }
        if (this.counted != null && this.isPickingUp(task)) {
            progress.counted = true;
            progress.extra = 1;
            progress.left = 1;
            progress.busy = true; // each of them has its own time
            return progress;
        }
        if (this.counted != null) {
            progress.counted = true;
            progress.need = this.counted.need;
            progress.extra = this.counted.extra;
            progress.left = this.counted.left;
            progress.tidies = this.plan.isLastLook();
            progress.climbedOn = this.counted.climbedOn;
            progress.done = this.counted.done;
            if (progress.done && this.doorsOpen > 0) { // the last thing of all, it may have gone in there for a drop
                progress.done = false;
                progress.extra = this.doorsOpen;
                progress.left = this.doorsOpen;
            }
        }
        final boolean stands = task.leave && progress.counted && progress.need.isEmpty() && this.doorsOpen == 0;
        if (!stands && (this.takes != null || this.stepsOff)) { // somebody has broken a block of it, and the builder comes back for that
            baritone.getSwarmWalkProcess().drop();
            this.takes = null;
            this.hasSteppedOff |= this.stepsOff; // on the edge of a roof it opened that up to step into the attic, closed it again, and so on for ever
            this.stepsOff = false;
            this.update(task);
        }
        if (stands) {
            if (this.isTakingStepsFromHere(task) || this.isSteppingOff(task)) {
                progress.done = false;
                progress.extra = Math.max(1, progress.extra);
                progress.left = Math.max(1, progress.left);
                progress.busy = true; // each of them has its own time
                return progress;
            }
            if (!progress.done) {
                progress.noWay = true; // it would go down for one, and dig its way up again through the walls
                return progress;
            }
        }
        this.climbsOnAnything |= this.runsShort(task);
        // something to stand on may have to go further away, on a slope for instance
        progress.noWay = this.builder().pollNoWayForPart() && this.isHopeless(task);
        progress.gaveUp = this.builder().isBuildingPart() && this.builder().isPaused();
        if (this.doorsOpen > 0 && !this.sawToDoors && !this.builder().wasPushedAside() && (progress.noWay || progress.gaveUp || this.isOutOf(progress))) {
            this.beforeDoors = progress;
            this.sawToDoors = true;
            this.plan.onlyDoors(true);
            this.build(task);
            return this.lookAtBuild(task);
        }
        if (!progress.done && !this.builder().isBuildingPart() && !this.builder().wasPushedAside() && --this.again <= 0) {
            this.build(task);
        }
        if (progress.counted && !progress.done) {
            this.findWhoIsInTheWay(progress);
        }
        return progress;
    }

    /**
     * At a big build what it has climbed on stays until the end, and by then it stands all around. What it reaches from where it
     * has placed its last block takes a moment now, and a climb of its own later on. Not where somebody else is at work
     */
    private boolean isTakingStepsFromHere(final SwarmTask task) {
        final SwarmWalkProcess walk = baritone.getSwarmWalkProcess();
        if (this.takes != null) {
            if (walk.state() == SwarmWalkProcess.State.GOING) {
                return true;
            }
            this.stays.add(this.takes.asLong()); // gone by now, or there's no getting at it
            this.takes = null;
        }
        if (this.stepsOff || !Baritone.settings().allowBreak.value || !ctx.player().onGround() || walk.state() == SwarmWalkProcess.State.PUSHED_ASIDE) {
            return false;
        }
        final BlockPos eyes = BlockPos.containing(ctx.player().getEyePosition());
        final double reach = ctx.playerController().getBlockReachDistance();
        this.takes = this.scaffolding.stream().filter(pos -> !this.stays.contains(pos)).map(BlockPos::of)
                .filter(pos -> pos.distSqr(eyes) <= (reach + 1) * (reach + 1) && task.off.stream().noneMatch(box -> box.has(pos.getX(), pos.getY(), pos.getZ()))
                        && this.plan.isInTheWay(pos.getX(), pos.getY(), pos.getZ(), this.seen(pos.getX(), pos.getY(), pos.getZ()))
                        // the stairs in the rooms stay: whoever clears up at the end is on the roof by then, and comes down on them
                        && this.plan.isOutOfTheWalls(pos.getX(), pos.getY(), pos.getZ()) && !(ctx.world().getBlockState(pos.above()).getBlock() instanceof FallingBlock) && !this.holdsBackWater(pos) && !standsOn(ctx, pos, true) && !needsItUnderFoot(ctx, pos)
                        && RotationUtils.reachable(ctx, pos, reach).isPresent())
                .max(Comparator.comparingInt(BlockPos::getY)).orElse(null);
        if (this.takes == null) {
            return false;
        }
        this.builder().dropPart();
        walk.take(this.takes);
        return true;
    }

    private boolean holdsBackWater(final BlockPos pos) { // or lava
        return Stream.of(Direction.values()).anyMatch(side -> side != Direction.DOWN && !ctx.world().getFluidState(pos.relative(side)).isEmpty());
    }

    // one foot may still be on it, as long as the other block holds us too
    static boolean needsItUnderFoot(final IPlayerContext ctx, final BlockPos step) {
        final BetterBlockPos below = ctx.playerFeet().below();
        return step.equals(below) || standsOn(ctx, step, false) && !MovementHelper.canWalkOn(ctx, below);
    }

    /**
     * Whether somebody stands there, or is just jumping up there
     */
    static boolean standsOn(final IPlayerContext ctx, final BlockPos pos, final boolean onlyOthers) {
        return ctx.world().players().stream().anyMatch(player -> !(onlyOthers && player == ctx.player()) && standsOn(player, pos));
    }

    static boolean standsOn(final Player player, final BlockPos pos) {
        return !player.isSpectator() && player.getBoundingBox().intersects(new AABB(pos).inflate(0.3, 0, 0.3).expandTowards(0, 2, 0))
                && player.getY() > pos.getY() + 0.4; // beside it he stands on something else. two that each wanted what was beside the other did nothing for half a minute
    }

    /**
     * Up there on a step it's in the way of whoever takes that away at the end
     */
    private boolean isSteppingOff(final SwarmTask task) {
        final SwarmWalkProcess walk = baritone.getSwarmWalkProcess();
        if (this.stepsOff) {
            if (walk.state() == SwarmWalkProcess.State.GOING && ++this.ticksSteppingOff <= MAX_TICKS_STEPPING_OFF) {
                return true;
            }
            walk.drop(); // it ran against the fence of a balcony, again and again
            this.stepsOff = false;
            this.hasSteppedOff = true;
            this.update(task);
        }
        final BlockPos feet = ctx.playerFeet();
        if (this.hasSteppedOff || !ctx.player().onGround() || walk.state() == SwarmWalkProcess.State.PUSHED_ASIDE || !this.scaffolding.contains(feet.below().asLong())) {
            return false;
        }
        final Goal[] stands = BlockPos.betweenClosedStream(feet.offset(-NEAR_A_STEP, -1, -NEAR_A_STEP), feet.offset(NEAR_A_STEP, 1, NEAR_A_STEP)).filter(pos -> {
            final BlockPos below = pos.below();
            return this.plan.isRightThere(below.getX(), below.getY(), below.getZ(), this.seen(below.getX(), below.getY(), below.getZ()))
                    && MovementHelper.canWalkOn(ctx, new BetterBlockPos(below)) && MovementHelper.canWalkThrough(ctx, new BetterBlockPos(pos)) && MovementHelper.canWalkThrough(ctx, new BetterBlockPos(pos.above()));
        }).map(pos -> new GoalBlock(pos.immutable())).toArray(Goal[]::new);
        if (stands.length == 0) {
            this.hasSteppedOff = true;
            return false;
        }
        this.builder().dropPart();
        this.stepsOff = true;
        this.ticksSteppingOff = 0;
        this.update(task); // or it goes through the wall that it has just built
        walk.walk(new GoalComposite(stands));
        return true;
    }

    private boolean isOutOf(final SwarmWork.Progress progress) {
        return progress.counted && !progress.done && progress.extra == 0 && progress.need.keySet().stream().noneMatch(this.bag()::containsKey);
    }

    /**
     * When all of it is built, what has fallen down while it took away what it stood on goes back into its bag. Not for ever:
     * some of it nobody gets to
     */
    private boolean isPickingUp(final SwarmTask task) {
        final ItemEntity drop = this.counted.left == 0 && this.room() > 0 ? this.plan.isLastLook() ? this.nearestDrop(task) : this.nearestInside() : null;
        final SwarmWalkProcess walk = baritone.getSwarmWalkProcess();
        if (drop == null) {
            if (this.picksUp != 0) {
                this.picksUp = 0;
                walk.drop();
                this.update(task);
            }
            return false;
        }
        if (this.picksUp != drop.getId()) {
            this.picksUp = drop.getId();
            this.ticksToPickUp = 0;
            this.builder().dropPart();
            this.update(task);
        }
        if (walk.state() == SwarmWalkProcess.State.NO_WAY && this.jumpHelps(drop.blockPosition().getY())) {
            this.jumpDown(drop.blockPosition().getY());
            this.update(task);
            walk.drop();
        }
        if (++this.ticksToPickUp > MAX_TICKS_TO_PICK_UP || walk.state() == SwarmWalkProcess.State.NO_WAY) {
            this.leaveLying.add(this.picksUp);
            walk.drop();
        } else if (walk.state() != SwarmWalkProcess.State.GOING && walk.state() != SwarmWalkProcess.State.PUSHED_ASIDE) {
            final BlockPos at = drop.blockPosition();
            walk.walk(new SwarmWalkProcess.About(at.getX(), at.getY(), at.getZ(), 0, 1));
        }
        return true;
    }

    /**
     * What lies there already when it first comes to a building has fallen down for some other reason, and is somebody's
     */
    private void comeTo(final SwarmTask task, final SwarmPlan plan) {
        final String building = task.file + Arrays.toString(task.corner);
        if (!building.equals(this.building)) {
            this.building = building;
            ctx.entitiesStream().filter(ItemEntity.class::isInstance).map(ItemEntity.class::cast).filter(plan::isNear).forEach(drop -> this.leaveLying.add(drop.getId()));
        }
    }

    private ItemEntity nearestDrop(final SwarmTask task) {
        // what lies where somebody else clears up is for that one, each of them went down through the whole keep for the same
        return this.drops(this.plan).filter(drop -> Math.abs(drop.getY() - ctx.player().getY()) < 1.5 && drop.distanceToSqr(ctx.player()) < NEAR_DROP * NEAR_DROP || !this.plan.isOutOfReach(drop, this::seen)).filter(drop -> task.off.stream().noneMatch(box -> box.has(drop.getBlockX(), drop.getBlockY(), drop.getBlockZ()))).min(Comparator.comparingDouble(drop -> drop.getId() == this.picksUp ? 0 : this.walkTo(drop))).orElse(null);
    }

    // as the crow flies the next one was on another floor again and again, and it ran up and down the stairs of a hall for two minutes
    private double walkTo(final ItemEntity drop) {
        final Vec3 way = drop.position().subtract(ctx.player().position());
        return way.multiply(1, UP_THE_STAIRS, 1).lengthSqr();
    }

    /**
     * In a room without a door it has to happen before that is closed, so whoever is done with a part there looks around
     */
    private ItemEntity nearestInside() {
        final ItemEntity drop = ctx.entitiesStream().filter(ItemEntity.class::isInstance).map(ItemEntity.class::cast)
                .filter(item -> !this.leaveLying.contains(item.getId()) && item.distanceToSqr(ctx.player()) < NEAR_DROP * NEAR_DROP && this.plan.isLeftInside(item))
                .min(Comparator.comparingDouble(item -> item.getId() == this.picksUp ? 0 : item.distanceToSqr(ctx.player()))).orElse(null);
        return drop == null || this.plan.isClosing(this::seen) ? null : drop;
    }

    private Stream<ItemEntity> drops(final SwarmPlan plan) {
        return ctx.entitiesStream().filter(ItemEntity.class::isInstance).map(ItemEntity.class::cast).filter(drop -> !this.leaveLying.contains(drop.getId()) && plan.isLeftOver(drop));
    }

    private void build(final SwarmTask task) {
        this.again = TICKS_BEFORE_AGAIN;
        this.builder().buildPart(task.file, this.plan, new BlockPos(this.plan.site.minX, this.plan.site.minY, this.plan.site.minZ));
        this.tellsAboutSteps(task);
    }

    private void tellsAboutSteps(final SwarmTask task) {
        this.builder().leavesSteps(task.leave);
        this.builder().tidiesUp((task.off.isEmpty() || !task.steps.isEmpty()) && this.plan.isLastLook()); // in its own slice it's alone too
    }

    /**
     * Somebody whose body is where a block has to go that it has and could place from about here
     */
    private void findWhoIsInTheWay(final SwarmWork.Progress progress) {
        final double x = ctx.player().getX();
        final double y = ctx.player().getY();
        final double z = ctx.player().getZ();
        for (final Player other : ctx.world().players()) {
            if (other == ctx.player() || other.isSpectator() || other.distanceToSqr(x, y, z) > (REACH + 2) * (REACH + 2)) {
                continue;
            }
            final AABB body = other.getBoundingBox().deflate(1e-3);
            for (final BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ), BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
                if (!this.plan.area.has(pos.getX(), pos.getY(), pos.getZ())) {
                    continue;
                }
                final BlockState current = this.seen(pos.getX(), pos.getY(), pos.getZ());
                final BlockState wanted = current == null ? null : this.plan.wanted(pos.getX(), pos.getY(), pos.getZ(), current);
                if (wanted == null || wanted.isAir() || SwarmPlan.isRight(current, wanted) || !this.bag().containsKey(SwarmPlan.name(wanted))) {
                    continue;
                }
                progress.inTheWay = other.getGameProfile().getName();
                progress.inTheWayAt = new int[]{pos.getX(), pos.getY(), pos.getZ()};
                return;
            }
        }
        if (this.plan.isLastLook() && this.builder().waitsInFront()) {
            this.findWhoStandsOnAStep(progress);
        }
        if (progress.inTheWay == null) {
            this.findWhoStandsWhereWeStand(progress);
        }
    }

    /**
     * To get up on top of a pillar takes a block where our feet are, and there's no room for it with somebody else in there. One
     * that couldn't get on stood on its last step, the next one came up to the same place, and both stood there for good
     */
    private void findWhoStandsWhereWeStand(final SwarmWork.Progress progress) {
        final BlockPos feet = ctx.playerFeet();
        if (!feet.equals(this.standsAt)) {
            this.standsAt = feet;
            this.standsSince = ctx.player().tickCount;
        }
        final IPathExecutor path = baritone.getPathingBehavior().getCurrent();
        if (path == null || ctx.player().tickCount - this.standsSince < TICKS_ON_THE_SPOT || path.getPosition() >= path.getPath().movements().size()
                || !(path.getPath().movements().get(path.getPosition()) instanceof MovementPillar)) {
            return;
        }
        final AABB here = new AABB(feet).deflate(1e-3);
        ctx.world().players().stream().filter(other -> other != ctx.player() && !other.isSpectator() && other.getBoundingBox().intersects(here)).findFirst().ifPresent(other -> {
            progress.inTheWay = other.getGameProfile().getName();
            progress.inTheWayAt = new int[]{feet.getX(), feet.getY(), feet.getZ()};
        });
    }

    /**
     * Nobody takes a step away from under somebody else. One that had nothing to do sat on one, and the one that came for it
     * stood in front of it for minutes
     */
    private void findWhoStandsOnAStep(final SwarmWork.Progress progress) {
        final BlockPos eyes = BlockPos.containing(ctx.player().getEyePosition());
        for (final BlockPos pos : BlockPos.betweenClosed(eyes.offset(-5, -5, -5), eyes.offset(5, 5, 5))) {
            if (!this.plan.building.has(pos.getX(), pos.getY(), pos.getZ()) && !this.scaffolding.contains(pos.asLong())) {
                continue; // the ground beside it, and whoever stands on that is in nobody's way
            }
            if (!this.plan.area.has(pos.getX(), pos.getY(), pos.getZ()) || this.limits != null && this.limits.isOff(pos.getX(), pos.getY(), pos.getZ()) || !this.plan.isInTheWay(pos.getX(), pos.getY(), pos.getZ(), this.seen(pos.getX(), pos.getY(), pos.getZ()))) {
                continue;
            }
            final Player other = ctx.world().players().stream().filter(player -> player != ctx.player() && standsOn(player, pos)).findFirst().orElse(null);
            if (other != null) {
                progress.inTheWay = other.getGameProfile().getName();
                progress.inTheWayAt = new int[]{pos.getX(), pos.getY(), pos.getZ()};
                return;
            }
        }
    }

    @Override
    public void drop() {
        this.builder().dropPart();
        this.farmer().dropPart();
        baritone.getSwarmChestProcess().drop();
        baritone.getSwarmFishProcess().drop();
        baritone.getSwarmWalkProcess().drop();
        if (this.skill != null) {
            this.skill.drop();
            this.skill = null;
        }
        if (this.mining) {
            this.mining = false;
            this.miner().onLostControl(); // that is how it's cancelled, and says nothing
        }
    }

    /**
     * With no process that wants anything, the path is cancelled on the first tick on which that's safe. The keys are let go
     * with it, but a builder that places or digs has no path, so nobody lets go of its keys
     */
    @Override
    public boolean quiet() {
        final PathingBehavior pathing = baritone.getPathingBehavior();
        final boolean tidy = this.tidy();
        if (!tidy || pathing.getCurrent() != null || pathing.getInProgress().isPresent()) {
            return false;
        }
        this.letGoOfKeys();
        return true;
    }

    /**
     * What is left of the last work and may take a moment: a line in the water, or a chest that opens only now. Once a tick
     * also when nothing goes on any more
     */
    boolean tidy() {
        final boolean shut = baritone.getSwarmChestProcess().isShut();
        final boolean up = baritone.getSwarmUseProcess().isTidy();
        return baritone.getSwarmFishProcess().isLineIn() && shut & up & baritone.getSwarmBenchProcess().isTidy();
    }

    /**
     * It's in no world any more
     */
    void left() {
        baritone.getSwarmChestProcess().left();
        baritone.getSwarmFishProcess().left();
        baritone.getSwarmBenchProcess().left();
        baritone.getSwarmUseProcess().left();
        baritone.getSwarmHitProcess().left();
    }

    @Override
    public void force() {
        baritone.getPathingBehavior().secretInternalSegmentCancel();
        this.letGoOfKeys();
    }

    private void letGoOfKeys() {
        baritone.getInputOverrideHandler().clearAllKeys();
        baritone.getInputOverrideHandler().getBlockBreakHelper().stopBreakingBlock();
        this.forget();
    }

    /**
     * It isn't on anything any more, and leaves the controls as they are
     */
    void forget() {
        this.drop(); // or what pushed this aside would also end whatever comes next
        this.working = false;
        this.aside = false;
        this.limits = null;
        this.plan = null;
        this.picksUp = 0;
        this.stepsOff = false;
        this.count = null;
        this.counted = null;
    }

    @Override
    public Map<String, Integer> bag() {
        if (this.bag == null) {
            final Map<String, Integer> bag = new TreeMap<>();
            for (final ItemStack stack : ctx.player().getInventory().getNonEquipmentItems()) {
                if (!stack.isEmpty() && !SwarmGear.isGear(stack)) {
                    bag.merge(SwarmPlan.name(stack.getItem()), stack.getCount(), Integer::sum);
                }
            }
            this.bag = bag;
        }
        return this.bag;
    }

    @Override
    public int room() {
        int room = 0;
        for (final ItemStack stack : ctx.player().getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()) {
                room++;
            }
        }
        return room;
    }

    @Override
    public int rod() {
        int uses = 0;
        for (final ItemStack stack : ctx.player().getInventory().getNonEquipmentItems()) {
            if (SwarmFishProcess.isRod(stack)) {
                uses = Math.max(uses, SwarmFishProcess.usesLeft(stack));
            }
        }
        return uses;
    }

    /**
     * Water on top of a pond, and dry places beside it
     *
     * @return {@code null} if some of it isn't loaded
     */
    private JsonObject lookForWater(final SwarmBox area) {
        final Set<BlockPos> wet = new LinkedHashSet<>();
        for (final BlockPos pos : BlockPos.betweenClosed(area.minX, area.minY, area.minZ, area.maxX, area.maxY, area.maxZ)) {
            if (this.seen(pos.getX(), pos.getY(), pos.getZ()) == null) {
                return null;
            }
            if (ctx.world().getFluidState(pos).isSource() && ctx.world().getBlockState(pos).getBlock() == Blocks.WATER
                    && ctx.world().getBlockState(pos.above()).isAir() && ctx.world().getBlockState(pos.above(2)).isAir()) {
                wet.add(pos.immutable());
            }
        }
        final Set<BlockPos> stands = new LinkedHashSet<>();
        for (final BlockPos water : wet) {
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                final BlockPos beside = water.relative(side);
                final BlockState ground = this.seen(beside.getX(), beside.getY(), beside.getZ());
                if (ground != null && !wet.contains(beside) && MovementHelper.isBlockNormalCube(ground)
                        && ctx.world().getBlockState(beside.above()).isAir() && ctx.world().getBlockState(beside.above(2)).isAir()) {
                    stands.add(beside.above());
                }
            }
        }
        final JsonObject seen = new JsonObject();
        seen.addProperty("of", "water");
        seen.add("water", spots(wet));
        seen.add("stands", spots(stands));
        return seen;
    }

    private static JsonArray spots(final Set<BlockPos> places) {
        final JsonArray spots = new JsonArray();
        places.stream().limit(MAX_SPOTS).forEach(pos -> spots.add(spot(pos.getX(), pos.getY(), pos.getZ())));
        return spots;
    }

    private static JsonArray spot(final int... place) {
        final JsonArray spot = new JsonArray();
        for (final int v : place) {
            spot.add(v);
        }
        return spot;
    }

    @Override
    public String ask(final long id, final JsonObject what) {
        if ("me".equals(what.get("at").getAsString())) {
            this.answers.add(answer(id, SwarmSenses.me(ctx)));
            return null;
        }
        if ("near".equals(what.get("at").getAsString())) {
            final JsonObject seen = SwarmSenses.near(ctx, what);
            if (!what.has("blocks")) {
                this.answers.add(answer(id, seen));
                return null;
            }
            if (this.searches.size() >= MAX_SEARCHES) {
                return "is still looking";
            }
            // that goes through every chunk, and takes longer than a tick has
            this.searches.add(CompletableFuture.supplyAsync(() -> {
                try {
                    seen.add("blocks", SwarmSenses.search(ctx, what));
                    return answer(id, seen);
                } catch (RuntimeException e) { // it has left that world, or can't read that
                    return SwarmWork.nothing(id, "couldn't look for those blocks");
                }
            }, Baritone.getExecutor()));
            return null;
        }
        if ("crops".equals(what.get("at").getAsString())) {
            final SwarmTask field = SwarmTask.farm("", SwarmBox.read(what.getAsJsonArray("area")), null);
            if (field.problem != null) {
                return field.problem;
            }
            final FarmProcess.Crops crops = this.farmer().look(field.area);
            if (crops != null) {
                final JsonObject seen = new JsonObject();
                seen.addProperty("of", "crops");
                seen.addProperty("ripe", crops.ripe);
                seen.addProperty("growing", crops.growing);
                seen.addProperty("bare", crops.bare);
                if (crops.most != null) {
                    seen.addProperty("most", BuiltInRegistries.BLOCK.getKey(crops.most).getPath());
                }
                this.answers.add(answer(id, seen));
            }
            return null;
        }
        if ("water".equals(what.get("at").getAsString())) {
            final SwarmBox pond = SwarmBox.read(what.getAsJsonArray("area"));
            if (pond.volume() > MAX_POND) {
                return "that pond is too large";
            }
            final JsonObject seen = this.lookForWater(pond);
            if (seen != null) {
                this.answers.add(answer(id, seen));
            }
            return null;
        }
        if (!"build".equals(what.get("at").getAsString())) {
            return "doesn't know how to look at that";
        }
        final SwarmTask part = SwarmTask.build("", what.get("file").getAsString(), SwarmBox.readSpot(what.getAsJsonArray("corner")), SwarmBox.read(what.getAsJsonArray("area")), what.has("sum") ? what.get("sum").getAsString() : null, Collections.emptyList());
        if (part.problem != null) {
            return part.problem;
        }
        final CompletableFuture<Read> file = this.load(part.file);
        if (file == null) {
            return "has no plan called " + part.file;
        }
        this.looks.removeIf(look -> look.id == id);
        this.looks.add(new Look(id, part, file));
        return null;
    }

    /**
     * Goes on with what was asked. One that can't be seen from here isn't answered
     */
    private void look() {
        while (!this.searches.isEmpty() && this.searches.peek().isDone()) {
            this.answers.add(this.searches.poll().join());
        }
        int blocks = COUNT_PER_TICK;
        while (blocks > 0 && !this.looks.isEmpty()) {
            final Look look = this.looks.peek();
            if (look.count == null) {
                if (!look.file.isDone()) {
                    return;
                }
                final Read read = look.file.getNow(null);
                final String problem = read.problem(look.part.file, look.part.sum);
                if (problem != null) {
                    this.looks.remove();
                    this.answers.add(SwarmWork.nothing(look.id, problem));
                    continue;
                }
                look.plan = new SwarmPlan(read.plan, look.part.corner, look.part.area, this.scaffolding);
                look.plan.borrows(this.borrowed);
                look.plan.leave(this.doorsAsTheyAre);
                this.comeTo(look.part, look.plan);
                look.count = new SwarmPlan.Count(look.plan, this::seen);
            }
            blocks = look.count.go(blocks);
            if (look.count.isOver()) {
                this.looks.remove();
                if (look.count.isWhole()) {
                    final JsonObject what = new JsonObject();
                    what.addProperty("of", "build");
                    what.add("need", SwarmWork.goods(look.count.need()));
                    final int lying = look.plan.isLastLook() && this.room() > 0 ? (int) this.drops(look.plan).filter(drop -> !look.plan.isOutOfReach(drop, this::seen)).count() : 0;
                    what.addProperty("extra", look.count.extra() + look.count.open() + lying);
                    if (lying > 0) {
                        what.addProperty("lying", lying); // everybody sees those, so they can share them
                    }
                    if (look.plan.isLastLook()) {
                        what.add("steps", this.steps(look.plan));
                    }
                    this.answers.add(answer(look.id, what));
                }
            }
        }
    }

    /**
     * Where it has put something to climb on that is still there, for whoever takes all of that away
     */
    private JsonArray steps(final SwarmPlan plan) {
        final JsonArray steps = new JsonArray();
        for (final long step : this.scaffolding) {
            final int x = BlockPos.getX(step);
            final int y = BlockPos.getY(step);
            final int z = BlockPos.getZ(step);
            if (steps.size() < SwarmTask.MAX_STEPS && plan.site.has(x, y, z) && plan.isInTheWay(x, y, z, this.seen(x, y, z))) { // also a little beside it, as it takes those away too. at a keep five of them stayed there for good
                steps.add(spot(new int[]{x, y, z}));
            }
        }
        return steps;
    }

    private static JsonObject answer(final long id, final JsonObject what) {
        final JsonObject seen = new JsonObject();
        seen.addProperty("id", id);
        seen.add("what", what);
        return seen;
    }

    @Override
    public JsonObject answer() {
        return this.answers.poll();
    }

    private BlockState seen(final int x, final int y, final int z) {
        return ctx.world().getChunkSource().hasChunk(x >> 4, z >> 4) ? ctx.world().getBlockState(new BlockPos(x, y, z)) : null;
    }

    /**
     * Reads a plan in the background, once for as long as the file stays the same
     *
     * @return {@code null} if there is no such file
     */
    private CompletableFuture<Read> load(final String name) {
        final File file = new File(new File(ctx.minecraft().gameDirectory, "schematics"), name);
        final Optional<ISchematicFormat> format = SchematicSystem.INSTANCE.getByFile(file);
        if (!format.isPresent() || !file.isFile()) {
            return null;
        }
        final Loaded before = this.files.get(name);
        if (before != null && before.modified == file.lastModified()) {
            return before.plan;
        }
        final CompletableFuture<Read> plan = CompletableFuture.supplyAsync(() -> {
            try {
                final byte[] bytes = Files.readAllBytes(file.toPath());
                return new Read(format.get().parse(new ByteArrayInputStream(bytes)), SwarmTask.sum(bytes), null);
            } catch (IOException | RuntimeException e) {
                return new Read(null, null, "can't read " + name + ": " + (e.getMessage() == null ? e : e.getMessage()));
            }
        }, Baritone.getExecutor());
        this.files.put(name, new Loaded(file.lastModified(), plan));
        return plan;
    }
}
