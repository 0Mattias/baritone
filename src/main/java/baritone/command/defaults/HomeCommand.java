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

package baritone.command.defaults;

import baritone.api.IBaritone;
import baritone.api.cache.IWaypoint;
import baritone.api.command.argument.IArgConsumer;
import baritone.api.command.datatypes.ForWaypoints;

/**
 * Home is what #sethome saved last. The older ones are kept, and "waypoints goto home" has a list of them.
 */
public class HomeCommand extends CommandAlias {

    public HomeCommand(IBaritone baritone) {
        super(baritone, "home", "Path to your home waypoint", "waypoints goto home");
    }

    @Override
    public void execute(String label, IArgConsumer args) {
        IWaypoint home = args.hasAny() ? null : ForWaypoints.waypoints(this.baritone).getMostRecentByTag(IWaypoint.Tag.HOME);
        if (home == null) {
            super.execute(label, args);
        } else {
            this.baritone.getCommandManager().execute(String.format("%s @ %d", target, home.getCreationTimestamp()));
        }
    }
}
