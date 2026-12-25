package labtool;

import net.minecraft.client.Minecraft;

/**
 * Where the whole test runs on a clock of its own (clock/clock.c), this slows it down for everybody when this game or the server can't keep up,
 * and lets it get faster again when they can. So the test is as fast as the computer allows, and its ticks still come in time.
 */
public final class Clock {

    private static final boolean ON = System.getProperty("lab.clock") != null;
    private static long begun;
    private static long gameTime;
    private static double factor = 1;

    static {
        if (ON) {
            System.load(System.getProperty("lab.clock"));
        }
    }

    private Clock() {}

    private static native void pace(double factor);

    static void begin() {
        begun = System.nanoTime();
    }

    /** gap: ms since the last tick times the timer, 50 when all is well. All in the test's own time, as everything else here */
    static void tick(Minecraft mc, float gap, float timer) {
        if (!ON || mc.level == null) {
            return;
        }
        double busy = (System.nanoTime() - begun) / 1e6 * timer;
        long time = mc.level.getGameTime();
        // the server says every second what time it is. a game that is ahead of it by some ticks has a server that's behind
        boolean serverIsBehind = timer == 1 && time < gameTime - 1 && time > gameTime - 200;
        gameTime = time;
        double now = gap > 90 || serverIsBehind ? .6 : gap > 70 || busy > 25 ? .85 : busy > 15 ? 1 : 1.004;
        // the clock is everybody's, so not on every tick for next to nothing
        factor *= now;
        if (now < 1 || factor > 1.02) {
            pace(factor);
            factor = 1;
        }
    }
}
