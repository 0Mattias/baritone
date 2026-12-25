package baritone.process.elytra.pathfinder;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * FAILS on 11d196ba: ServerWorlds gives the second world of an address a folder with its seed at the end of the name, and
 * the elytra pathfinder doesn't know that name, so elytraUseCache reads nothing there
 */
public class BaritoneRegionSecondLookTest {

    @Test
    public void theFolderOfASecondWorldIsKnownToo() {
        assertEquals(NetherPathfinder.Dimension.NETHER, BaritoneRegion.dimensionOf("/baritone/example.com/minecraft/the_nether_128/cache"));
        assertEquals(NetherPathfinder.Dimension.NETHER, BaritoneRegion.dimensionOf("/baritone/example.com/minecraft/the_nether_128_00000000000008ae/cache"));
        assertEquals(NetherPathfinder.Dimension.OVERWORLD, BaritoneRegion.dimensionOf("/baritone/example.com/minecraft/overworld_384_fedcba9876543210/cache"));
        assertEquals(NetherPathfinder.Dimension.END, BaritoneRegion.dimensionOf("/baritone/example.com/minecraft/the_end_256_other/cache"));
    }
}
