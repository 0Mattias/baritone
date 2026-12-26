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

package baritone.cache;

import baritone.api.cache.IWaypoint;
import baritone.api.cache.IWaypointCollection;
import baritone.api.cache.Waypoint;
import baritone.api.utils.BetterBlockPos;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Waypoints for a world
 *
 * @author leijurv
 */
public class WaypointCollection implements IWaypointCollection {

    /**
     * Magic value to detect invalid waypoint files
     */
    private static final long WAYPOINT_MAGIC_VALUE = 121977993584L; // good value

    private final Path directory;
    private final Map<IWaypoint.Tag, Set<IWaypoint>> waypoints;

    /**
     * The {@link CacheFiles#version} of each file that was last loaded or saved here. None if it couldn't be loaded
     */
    private final Map<IWaypoint.Tag, Optional<Object>> fileVersions = new HashMap<>();

    WaypointCollection(Path directory) {
        this.directory = directory;
        if (!Files.exists(directory)) {
            try {
                Files.createDirectories(directory);
            } catch (IOException ignored) {}
        }
        System.out.println("Would save waypoints to " + directory);
        this.waypoints = new HashMap<>();
        load();
    }

    private void load() {
        for (Waypoint.Tag tag : Waypoint.Tag.values()) {
            load(tag);
        }
    }

    private synchronized void load(Waypoint.Tag tag) {
        Set<IWaypoint> loaded = new HashSet<>();
        this.waypoints.put(tag, loaded);
        try {
            this.fileVersions.put(tag, read(tag, loaded));
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    /**
     * @return The version of the file that was read
     */
    private Optional<Object> read(IWaypoint.Tag tag, Set<IWaypoint> into) throws IOException {
        Path fileName = getFile(tag);
        Optional<Object> version = CacheFiles.version(fileName);
        if (!version.isPresent()) {
            return version;
        }

        try (
                FileInputStream fileIn = new FileInputStream(fileName.toFile());
                BufferedInputStream bufIn = new BufferedInputStream(fileIn);
                DataInputStream in = new DataInputStream(bufIn)
        ) {
            long magic = in.readLong();
            if (magic != WAYPOINT_MAGIC_VALUE) {
                throw new IOException("Bad magic value " + magic);
            }

            long length = in.readLong(); // Yes I want 9,223,372,036,854,775,807 waypoints, do you not?
            while (length-- > 0) {
                String name = in.readUTF();
                long creationTimestamp = in.readLong();
                int x = in.readInt();
                int y = in.readInt();
                int z = in.readInt();
                addNewest(into, new Waypoint(name, tag, new BetterBlockPos(x, y, z), creationTimestamp));
            }
        }
        return version;
    }

    private Path getFile(IWaypoint.Tag tag) {
        return this.directory.resolve(tag.name().toLowerCase() + ".mp4");
    }

    /**
     * Saving replaces the whole file. So before a change, get what another game that uses the same folder has saved there
     * since, or what couldn't be loaded before.
     *
     * @return Whether the file can be replaced
     */
    private boolean refresh(IWaypoint.Tag tag) {
        Path fileName = getFile(tag);
        try {
            Optional<Object> known = this.fileVersions.get(tag);
            Optional<Object> version = CacheFiles.version(fileName);
            if (!version.isPresent() || version.equals(known)) {
                return true;
            }
            Set<IWaypoint> saved = new HashSet<>();
            try {
                version = read(tag, saved);
            } catch (IOException ex) {
                ex.printStackTrace();
                CacheFiles.keepCopy(fileName);
                return true;
            }
            if (known == null) {
                this.waypoints.get(tag).forEach(waypoint -> addNewest(saved, waypoint));
            }
            this.waypoints.put(tag, saved);
            this.fileVersions.put(tag, version);
            return true;
        } catch (IOException ex) {
            ex.printStackTrace();
            this.fileVersions.remove(tag);
            return false;
        }
    }

    final synchronized boolean isReplaced() {
        for (IWaypoint.Tag tag : IWaypoint.Tag.values()) {
            Optional<Object> known = this.fileVersions.get(tag);
            try {
                if (known != null && !known.equals(CacheFiles.version(getFile(tag)))) {
                    return true;
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return false;
    }

    private synchronized void save(Waypoint.Tag tag) {
        Path fileName = getFile(tag);
        Path tempFile = CacheFiles.ownTempFile(fileName);
        try (
                FileOutputStream fileOut = new FileOutputStream(tempFile.toFile());
                BufferedOutputStream bufOut = new BufferedOutputStream(fileOut);
                DataOutputStream out = new DataOutputStream(bufOut)
        ) {
            out.writeLong(WAYPOINT_MAGIC_VALUE);
            out.writeLong(this.waypoints.get(tag).size());
            for (IWaypoint waypoint : this.waypoints.get(tag)) {
                out.writeUTF(waypoint.getName());
                out.writeLong(waypoint.getCreationTimestamp());
                out.writeInt(waypoint.getLocation().getX());
                out.writeInt(waypoint.getLocation().getY());
                out.writeInt(waypoint.getLocation().getZ());
            }
        } catch (IOException ex) {
            ex.printStackTrace();
            this.fileVersions.remove(tag); // what is in memory isn't in the file
            return;
        }
        try {
            Optional<Object> version = CacheFiles.version(tempFile);
            CacheFiles.moveIntoPlace(tempFile, fileName);
            this.fileVersions.put(tag, version);
        } catch (IOException ex) {
            ex.printStackTrace();
            this.fileVersions.remove(tag);
        }
    }

    @Override
    public synchronized void addWaypoint(IWaypoint waypoint) {
        boolean canSave = refresh(waypoint.getTag());
        if (addNewest(waypoints.get(waypoint.getTag()), waypoint) && canSave) {
            save(waypoint.getTag());
        }
    }

    // two waypoints with the same name and place are equal whenever they were made, so the set keeps one of them. that has
    // to be the newest, because its time is what the links in chat find it by, and what the lists are sorted by
    private static boolean addNewest(Set<IWaypoint> waypoints, IWaypoint waypoint) {
        if (waypoints.stream().anyMatch(old -> old.equals(waypoint) && old.getCreationTimestamp() >= waypoint.getCreationTimestamp())) {
            return false;
        }
        waypoints.remove(waypoint);
        return waypoints.add(waypoint);
    }

    @Override
    public synchronized void removeWaypoint(IWaypoint waypoint) {
        boolean canSave = refresh(waypoint.getTag());
        if (waypoints.get(waypoint.getTag()).remove(waypoint) && canSave) {
            save(waypoint.getTag());
        }
    }

    @Override
    public IWaypoint getMostRecentByTag(IWaypoint.Tag tag) {
        // Find a waypoint of the given tag which has the greatest timestamp value, indicating the most recent
        return this.waypoints.get(tag).stream().min(Comparator.comparingLong(w -> -w.getCreationTimestamp())).orElse(null);
    }

    @Override
    public Set<IWaypoint> getByTag(IWaypoint.Tag tag) {
        return Collections.unmodifiableSet(this.waypoints.get(tag));
    }

    @Override
    public Set<IWaypoint> getAllWaypoints() {
        return this.waypoints.values().stream().flatMap(Collection::stream).collect(Collectors.toSet());
    }
}
