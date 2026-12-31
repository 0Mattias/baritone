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

package baritone.process.elytra;

import baritone.api.utils.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The server's copy of the player makes the player's last move once more, and deals fly into wall damage if that
 * stops it sideways.
 */
public class ElytraServerCopyTest {

    private static ElytraBehavior.BlockTest solid(final int[]... blocks) {
        final Set<String> set = new HashSet<>();
        for (final int[] block : blocks) {
            set.add(Arrays.toString(block));
        }
        return (x, y, z) -> !set.contains(Arrays.toString(new int[]{x, y, z}));
    }

    // the hitbox of a player in flight, 0.6 wide and 0.6 tall, standing at x y z
    private static AABB at(final double x, final double y, final double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 0.6, z + 0.3);
    }

    private static boolean stopped(final AABB hitbox, final Vec3 motion, final ElytraBehavior.BlockTest blocks) {
        return ElytraBehavior.stoppedSideways(hitbox, motion, 0, blocks);
    }

    @Test
    public void openAir() {
        assertFalse(stopped(at(0.5, 64, 0.5), new Vec3(1.5, -0.4, 0.7), solid()));
    }

    @Test
    public void headOn() {
        final ElytraBehavior.BlockTest wall = solid(new int[]{3, 64, 0});
        assertTrue(stopped(at(1.5, 64.2, 0.5), new Vec3(1.5, 0, 0), wall));
        // and stopping short of it is fine
        assertFalse(stopped(at(1.5, 64.2, 0.5), new Vec3(1.1, 0, 0), wall));
        assertTrue(stopped(at(1.5, 64.2, 0.5), new Vec3(1.21, 0, 0), wall));
    }

    @Test
    public void everyDirection() {
        assertTrue(stopped(at(0.5, 64.2, 0.5), new Vec3(-1.5, 0, 0), solid(new int[]{-2, 64, 0})));
        assertTrue(stopped(at(0.5, 64.2, 0.5), new Vec3(0, 0, 1.5), solid(new int[]{0, 64, 2})));
        assertTrue(stopped(at(0.5, 64.2, 0.5), new Vec3(0, 0, -1.5), solid(new int[]{0, 64, -2})));
        assertTrue(stopped(at(-10.5, 64.2, -10.5), new Vec3(-1.5, 0, -0.2), solid(new int[]{-13, 64, -11})));
    }

    @Test
    public void floorAndCeilingDoNoDamage() {
        // down onto a floor and along it
        final ElytraBehavior.BlockTest floor = solid(new int[]{0, 63, 0}, new int[]{1, 63, 0}, new int[]{2, 63, 0});
        assertFalse(stopped(at(0.5, 64.3, 0.5), new Vec3(1.5, -1, 0), floor));
        // up into a ceiling and along under it
        final ElytraBehavior.BlockTest ceiling = solid(new int[]{0, 65, 0}, new int[]{1, 65, 0}, new int[]{2, 65, 0});
        assertFalse(stopped(at(0.5, 64.2, 0.5), new Vec3(1.5, 1, 0), ceiling));
    }

    @Test
    public void stoppedOnTheFloorThenByAWall() {
        // the fall ends on the floor, and at that height there is a block in the way. higher up there was none
        final ElytraBehavior.BlockTest blocks = solid(new int[]{0, 63, 0}, new int[]{1, 63, 0}, new int[]{2, 64, 0});
        assertTrue(stopped(at(0.5, 65.5, 0.5), new Vec3(1.5, -3, 0), blocks));
        assertFalse(stopped(at(0.5, 65.5, 0.5), new Vec3(1.5, -0.2, 0), blocks));
    }

    @Test
    public void theLongerAxisGoesFirst() {
        // a pillar ahead and to the side. going mostly along z, the box is past it before it moves along x
        final ElytraBehavior.BlockTest pillar = solid(new int[]{1, 64, 0});
        assertFalse(stopped(at(0.5, 64.2, 0.5), new Vec3(0.5, 0, 1.5), pillar));
        // going mostly along x it runs into it first, though the same two moves end in the same place
        assertTrue(stopped(at(0.5, 64.2, 0.5), new Vec3(1.5, 0, 1.4), pillar));
    }

    @Test
    public void aRecordedHit() {
        // a flight that passed a one block pillar with 0.01 blocks to spare, and took 6.33 damage: the player's own
        // move ended at x 642.69, clear of the pillar at x 643, and the move before it, made once more from where
        // that one ended, does not
        final ElytraBehavior.BlockTest pillar = solid(new int[]{643, 71, -16}, new int[]{643, 72, -16}, new int[]{643, 73, -16});
        assertTrue(stopped(at(641.59, 71.34, -16.06), new Vec3(1.15, 0.33, -0.28), pillar));
        // half a block further from it there is nothing to hit
        assertFalse(stopped(at(641.59, 71.34, -16.86), new Vec3(1.15, 0.33, -0.28), pillar));
    }

    @Test
    public void margin() {
        // passing a wall 0.05 blocks to the side is clear for the box itself, and not once it is 0.1 wider
        final ElytraBehavior.BlockTest wall = solid(new int[]{2, 64, 1});
        assertFalse(ElytraBehavior.stoppedSideways(at(0.5, 64.2, 0.65), new Vec3(1.5, 0, 0), 0, wall));
        assertTrue(ElytraBehavior.stoppedSideways(at(0.5, 64.2, 0.65), new Vec3(1.5, 0, 0), 0.1, wall));
    }

    @Test
    public void aWallCloserThanTheMargin() {
        // the front of a box widened by 0.1 is past the face of a wall 0.05 away, which used to hide the wall
        for (final double speed : new double[]{0.4, 0.8, 1.3}) {
            assertTrue(ElytraBehavior.stoppedSideways(at(2.65, 64.2, 0.5), new Vec3(speed, 0, 0), 0.1, solid(new int[]{3, 64, 0})));
            assertTrue(ElytraBehavior.stoppedSideways(at(0.35, 64.2, 0.5), new Vec3(-speed, 0, 0), 0.1, solid(new int[]{-1, 64, 0})));
            assertTrue(ElytraBehavior.stoppedSideways(at(0.5, 64.2, 2.65), new Vec3(0, 0, speed), 0.1, solid(new int[]{0, 64, 3})));
            assertTrue(ElytraBehavior.stoppedSideways(at(0.5, 64.2, 0.35), new Vec3(0, 0, -speed), 0.1, solid(new int[]{0, 64, -1})));
        }
        // moving away from it is fine
        assertFalse(ElytraBehavior.stoppedSideways(at(2.65, 64.2, 0.5), new Vec3(-0.8, 0, 0), 0.1, solid(new int[]{3, 64, 0})));
    }

    @Test
    public void sinkingBesideAWall() {
        // the box sinks past the wall 0.05 to its side and into the block ahead. a wider one stood on the wall instead
        final ElytraBehavior.BlockTest blocks = solid(new int[]{0, 63, 1}, new int[]{2, 63, 0});
        assertTrue(stopped(at(0.5, 64.2, 0.65), new Vec3(1.5, -1, 0), blocks));
        assertTrue(ElytraBehavior.stoppedSideways(at(0.5, 64.2, 0.65), new Vec3(1.5, -1, 0), 0.1, blocks));
    }

    @Test
    public void aRecordedHitCloserThanTheMargin() {
        // climbing 0.02 blocks from a ledge, 2.58 damage
        final ElytraBehavior.BlockTest ledge = solid(new int[]{-844, 102, 659});
        assertTrue(ElytraBehavior.stoppedSideways(at(-844.32, 100.76, 659.67), new Vec3(0.49, 1.07, -0.03), 0.1, ledge));
    }

    // yaw -90 is towards positive x
    private static boolean fireworkHits(final double x, final double y, final ElytraBehavior.BlockTest blocks) {
        return ElytraBehavior.fireworkHitsWall(at(x, y, 0.5), new Vec3(1, 0, 0), new Vec3(1, 0, 0), new Rotation(-90, 0), 0, blocks);
    }

    @Test
    public void aFireworkFliesTheCopyFurther() {
        // the glide ends this tick at about x 1.5, and the copy goes on from there at 1.3 instead of 1. the wall is
        // 1.2 past the front of the hitbox, which only the faster one reaches
        final ElytraBehavior.BlockTest wall = solid(new int[]{3, 64, 0});
        assertFalse(stopped(at(1.5, 64.2, 0.5), new Vec3(1, 0, 0), wall));
        assertTrue(fireworkHits(0.5, 64.3, wall));
        assertFalse(fireworkHits(0.5, 64.3, solid()));
    }

    @Test
    public void aFireworkIsCheckedForTwoTicks() {
        // out of reach on the tick it is lit, and not on the one after
        assertTrue(fireworkHits(0.5, 64.3, solid(new int[]{4, 64, 0})));
        assertFalse(fireworkHits(0.5, 64.3, solid(new int[]{6, 64, 0})));
        // behind is no problem
        assertFalse(fireworkHits(0.5, 64.3, solid(new int[]{-1, 64, 0})));
    }

    @Test
    public void aFireworkPushesTheCopyWhereThePacketLooks() {
        // recorded with the camera at yaw -90: the flight went past this wall and away from it, and the server's copy was
        // pushed into it, for 3.56 damage. facing the way it flew there was nothing to hit
        final ElytraBehavior.BlockTest wall = solid(new int[]{-324, 74, -179}, new int[]{-324, 74, -178}, new int[]{-324, 74, -177}, new int[]{-324, 74, -176});
        final AABB hitbox = at(-324.46, 74.37, -179.57);
        final Vec3 motion = new Vec3(-0.18, -0.04, 1.18);
        assertTrue(ElytraBehavior.fireworkHitsWall(hitbox, motion, motion, new Rotation(-90, 0), 0.1, wall));
        assertFalse(ElytraBehavior.fireworkHitsWall(hitbox, motion, motion, new Rotation(9.4f, -8.9f), 0.1, wall));
    }

    @Test
    public void theCopyGoesOnAsBeforeTheTurn() {
        // recorded: past the corner of a pillar with room to spare, for 4.4 damage
        final ElytraBehavior.BlockTest pillar = (x, y, z) -> x < 213 || x > 215 || z < 928 || z > 931;
        final AABB hitbox = at(215.234, 59.887, 934.339);
        final Vec3 motion = new Vec3(0.516, -0.458, -0.995);
        assertFalse(ElytraBehavior.serverCopyHitsWall(hitbox, motion, 0.1, 1, pillar));
        assertTrue(ElytraBehavior.serverCopyHitsWall(hitbox, motion, 0.1, 2, pillar));
    }

    @Test
    public void theCopyGoesOnAsBeforeTheTurnInADive() {
        // recorded: down past the edge of a ledge, for 4.2 damage
        final ElytraBehavior.BlockTest ledge = (x, y, z) -> x < 273 || x > 276 || y < 65 || y > 67 || z > 905;
        final AABB hitbox = at(276.2, 66.7, 908.3);
        final Vec3 motion = new Vec3(0.65, -1.13, -1.05);
        assertFalse(ElytraBehavior.serverCopyHitsWall(hitbox, motion, 0.1, 1, ledge));
        assertTrue(ElytraBehavior.serverCopyHitsWall(hitbox, motion, 0.1, 2, ledge));
    }

    @Test
    public void theCopyStaysOnTheFloor() {
        // it doesn't sink into the floor on its first tick, and hit the inside of it on the second
        final ElytraBehavior.BlockTest floor = (x, y, z) -> y >= 64;
        assertFalse(ElytraBehavior.serverCopyHitsWall(at(0.5, 64.2, 0.5), new Vec3(1, -0.5, 0), 0.1, 2, floor));
    }
}
