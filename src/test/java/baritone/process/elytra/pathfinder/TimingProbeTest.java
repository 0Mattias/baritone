package baritone.process.elytra.pathfinder;

import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Not to be merged. Which way does aSearchThatCannotFinishReturnsWhatItHasAfterHalfASecond fail? The names of the tests that fail say it. */
public class TimingProbeTest {

    private static int is499, under499, over1000, over5000;

    @BeforeClass
    public static void measure() {
        for (int i = 0; i < 200; i++) {
            final NetherPathfinder ctx = new NetherPathfinder(Oracle.SEED, null, NetherPathfinder.Dimension.NETHER, 128);
            final long t0 = System.nanoTime();
            ctx.pathFind(0, 50, 0, 100000, 50, 0, true, false, 0, false, 1.0);
            final long ms = (System.nanoTime() - t0) / 1_000_000;
            if (ms == 499) is499++;
            if (ms < 499) under499++;
            if (ms >= 1000) over1000++;
            if (ms >= 5000) over5000++;
        }
    }

    @Test public void some_are_499() { assertEquals(0, is499); }
    @Test public void some_are_under_499() { assertEquals(0, under499); }
    @Test public void some_are_over_1000() { assertEquals(0, over1000); }
    @Test public void some_are_over_5000() { assertEquals(0, over5000); }
}
