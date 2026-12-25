package baritone.process;

import baritone.TestBaritone;
import baritone.TestSettings;
import baritone.TestWorld;
import baritone.api.Settings;
import baritone.api.pathing.calc.IPath;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.PathCalculationResult;
import baritone.pathing.calc.AStarPathFinder;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.BlockStateInterface;
import baritone.utils.pathing.BetterWorldBorder;
import baritone.utils.pathing.Favoring;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #pickup, and an item that there's no way to for a moment, or that the search wasn't about
 */
public class PickupSecondLookTest {

    private Settings settings;
    private boolean allowBreak;
    private TestWorld world;
    private FollowProcess process;

    /**
     * Never made with this constructor
     */
    private static final class Drop extends ItemEntity {

        private ItemStack stack;

        private Drop() {
            super(null, null);
        }

        private static Drop at(int id, double x, double y, double z) {
            Drop drop = TestBaritone.allocate(Drop.class);
            drop.setId(id);
            drop.stack = new ItemStack(Items.DIAMOND);
            drop.to(x, y, z);
            return drop;
        }

        private void to(double x, double y, double z) {
            TestBaritone.set(Entity.class, this, "position", new Vec3(x, y, z));
            TestBaritone.set(Entity.class, this, "blockPosition", net.minecraft.core.BlockPos.containing(x, y, z));
        }

        @Override
        public ItemStack getItem() {
            return stack;
        }

        @Override
        public boolean isAlive() {
            return true;
        }
    }

    @Before
    public void setUp() {
        settings = TestSettings.get();
        allowBreak = settings.allowBreak.value;
        settings.allowBreak.value = false; // no hotbar to look for a tool in
        settings.logger.value = component -> {};
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", Thread.currentThread());
        world = new TestWorld();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                world.set(x, 63, z, Blocks.STONE.defaultBlockState());
            }
        }
        world.standAt(8.5, 64, 8.5);
        process = new FollowProcess(TestBaritone.with(world));
        process.pickup(stack -> true);
    }

    @After
    public void restore() {
        settings.allowBreak.value = allowBreak;
        settings.logger.reset();
        TestBaritone.set(Minecraft.class, Minecraft.getInstance(), "gameThread", null);
    }

    // nothing to pillar with, like at the start of a game
    private static PathCalculationResult.Type search(Goal goal) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState ground = Blocks.STONE.defaultBlockState();
        BlockStateInterface bsi = new BlockStateInterface(new BetterWorldBorder(new WorldBorder()), -64, 384) {
            @Override
            protected BlockState getUncached(int x, int y, int z) {
                return y + this.minY <= 63 ? ground : air;
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return Math.abs(x) <= 32 && Math.abs(z) <= 32;
            }

            @Override
            public boolean worldContainsLoadedChunk(int blockX, int blockZ) {
                return isLoaded(blockX, blockZ);
            }
        };
        CalculationContext context = new CalculationContext(TestBaritone.with(TestBaritone.context((proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        })), true, null, null, bsi, null, false, false, true, 0, 0) {};
        BetterBlockPos from = new BetterBlockPos(8, 64, 8);
        return new AStarPathFinder(from, 8, 64, 8, goal, new Favoring((IPath) null, context), context).calculate(500, 2000).getType();
    }

    /**
     * Someone throws us something. It comes out of their hand 1.3 above the ground, and the search starts in the first
     * tick that we know of it. By the time that has failed, it lies there
     */
    @Test
    public void whatWasStillInTheAirIsPickedUp() {
        Drop thrown = Drop.at(7, 11.5, 65.32, 8.5);
        world.add(thrown);
        assertTrue(process.isActive());
        Goal first = process.onTick(false, true).goal;
        assertEquals("the test is about a search that fails", PathCalculationResult.Type.FAILURE, search(first));
        thrown.to(12.5, 64, 8.5);
        assertTrue(process.isActive());
        process.onTick(true, true); // hears of the search that failed
        assertTrue("the only item, on the ground 4 blocks away, is left there", process.isActive());
        Goal second = process.onTick(false, true).goal;
        assertTrue(second.isInGoal(12, 64, 8));
        assertEquals(PathCalculationResult.Type.SUCCESS_TO_GOAL, search(second));
    }

    /**
     * The search was for one that there's no way to. In the two seconds that it took, another one fell next to us
     */
    @Test
    public void whatTheSearchWasNotAboutIsPickedUp() {
        world.add(Drop.at(7, 14.5, 80, 8.5));
        assertTrue(process.isActive());
        assertTrue(process.onTick(false, true).goal.isInGoal(14, 80, 8));
        world.add(Drop.at(8, 10.5, 64, 8.5));
        assertTrue(process.isActive());
        assertTrue("the one that lies next to us is left there, and not the other one", process.onTick(true, true).goal.isInGoal(10, 64, 8));
    }

    /**
     * It goes on with what drops later, also after it has picked up all there was. So it should after one out of reach
     */
    @Test
    public void whatDropsLaterIsPickedUp() {
        world.add(Drop.at(7, 14.5, 80, 8.5));
        assertTrue(process.isActive());
        process.onTick(false, true);
        process.onTick(true, true);
        world.add(Drop.at(8, 10.5, 64, 8.5));
        assertTrue("#pickup is over without a word about that", process.isActive());
        assertTrue(process.onTick(false, true).goal.isInGoal(10, 64, 8));
    }
}
