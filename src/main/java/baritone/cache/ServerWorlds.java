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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Tells the servers behind one address apart, which are all an overworld of the same height. A network has its hub, its
 * survival and its creative server there, and they'd write over each other's map and share one home.
 * <p>
 * What tells them apart is the hash of the world's seed that the client gets for its biomes. The first world that is seen
 * keeps the folder that all of them used to share, and each other one gets a folder beside it. Nobody knows whose map it is
 * that is in there from before. So all of them start with that one, and nobody loses anything.
 * <p>
 * A server can also make the number up, another one each time, so that nobody finds out its seed. That's for sure when we
 * come back through a portal, and the same dimension has another number than before. From then on nothing on that server is
 * told apart, and what was saved until then is put back together. It's as good as sure when we have joined a few times and
 * never came to a world that we knew. Until one of them has come back, each one that we join has all that the last one had.
 * And where a lobby comes back but what is behind it never does, the third one there has what the two before it had.
 */
final class ServerWorlds {

    static final String FILE = "worlds.txt";
    static final String RANDOM = "random-seeds.txt"; // there is one in the folder for the whole server if it makes them up
    private static final String TOGETHER = "together"; // all that is in the folders beside it is in the shared one as well

    /**
     * After joining so many different ones the first should have come back, if there is a first
     */
    private static final int NONE_CAME_BACK = 4;

    /**
     * A network with a new world for every round of a game doesn't need a map of each of them
     */
    private static final int MOST_FOLDERS = 64;

    /**
     * Where the file system can't link, that many bytes of the map are copied while the game waits, and the rest after that
     */
    private static final long MOST_TO_COPY = 100_000_000;

    private static final int A_MINUTE = 60_000; // that much the clock of a disk in the network can be off

    private static final Pattern REST = Pattern.compile("rest\\.(\\d{1,18})\\.(.+)");

    private static final String OTHER = "other"; // all that came after so many
    private static final String MIXED = "mixed"; // the shared folder has things from other worlds in it as well
    private static final String LAST = "last ";

    /**
     * How we came to a world so far
     */
    private enum Seen {
        ONCE(""), // from another one behind the same address
        JOINED(" joined"), // and it was the first one there
        AGAIN(" again");

        private final String mark;

        Seen(String mark) {
            this.mark = mark;
        }
    }

    /**
     * The map that is in another folder and belongs into this one as well, but takes too long while the game waits. There's an
     * empty file for it in this folder, so that nothing is forgotten when the game ends before it's done
     */
    static final class Rest {

        private final Path file;
        final Path from;
        final long until; // what was seen later than that is from another world

        private Rest(Path file, Path from, long until) {
            this.file = file;
            this.from = from;
            this.until = until;
        }

        void isDone() throws IOException {
            Files.deleteIfExists(file);
        }
    }

    private ServerWorlds() {}

    /**
     * @param shared The folder for this address and dimension
     * @param seed   The hash of the seed of the world that we're in now
     * @param joined Whether it's the first one since we connected
     * @return The folder for this world
     */
    static Path directory(Path shared, long seed, boolean joined) {
        return directory(shared, seed, joined, joined);
    }

    /**
     * Nobody makes up the number of a realm. So one that we haven't seen is another one, and starts without the home of the last
     */
    static Path realm(Path shared, long seed) {
        return directory(shared, seed, false, false, false);
    }

    /**
     * @param portal Whether it's not the first one, but we came there from the last one, and not from another server
     */
    static Path directory(Path shared, long seed, boolean joined, boolean portal) {
        return directory(shared, seed, joined, portal, true);
    }

    private static Path directory(Path shared, long seed, boolean joined, boolean portal, boolean mayBeMadeUp) {
        Path file = shared.resolve(FILE);
        Map<Long, Seen> worlds = new LinkedHashMap<>(); // in the order that they were first seen in
        List<String> lines = Collections.emptyList();
        Long last = null;
        boolean mixed = false;
        try {
            if (Files.exists(file)) {
                lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
                for (String line : lines) {
                    if (line.equals(MIXED)) {
                        mixed = true;
                    } else if (line.startsWith(LAST)) {
                        last = Long.parseUnsignedLong(line.substring(LAST.length()), 16);
                    } else if (!line.isEmpty() && !line.equals(TOGETHER)) {
                        Seen seen = line.endsWith(Seen.AGAIN.mark) ? Seen.AGAIN : line.endsWith(Seen.JOINED.mark) ? Seen.JOINED : Seen.ONCE;
                        worlds.put(Long.parseUnsignedLong(line.substring(0, line.length() - seen.mark.length()), 16), seen);
                    }
                }
            } else {
                mixed = Files.exists(shared.resolve("cache"));
            }
        } catch (IOException | IllegalArgumentException e) {
            e.printStackTrace();
            return shared; // as it always was. and leave the file alone, it may only be busy
        }

        boolean wasRandom = isRandom(worlds);
        if (!worlds.containsKey(seed) && (wasRandom || worlds.size() >= MOST_FOLDERS)) {
            if (wasRandom) {
                putTogether(shared, file, lines, true);
                return shared;
            }
            Path other = beside(shared, OTHER);
            if (mayBeMadeUp && Files.notExists(other)) {
                neverBack(worlds).stream().limit(1).forEach(before -> copyInto(folder(shared, worlds, before), other, false, Long.MIN_VALUE));
            }
            return other;
        }
        List<Long> neverBack = neverBack(worlds);
        boolean knowsNone = !worlds.isEmpty() && !worlds.containsValue(Seen.AGAIN);
        // and not only back from another dimension. that says nothing, a server can also make up a number just for each login
        if (joined || last == null || last != seed) {
            worlds.merge(seed, joined ? Seen.JOINED : Seen.ONCE, (before, now) -> Seen.AGAIN);
            boolean random = isRandom(worlds) && !wasRandom;
            mixed |= random;
            lines = lines(mixed, worlds, seed);
            if (random) {
                lines.add(TOGETHER);
                putTogether(shared, file, lines, false);
            } else {
                replace(shared, file, lines, () -> {});
            }
        }
        if (isRandom(worlds) || worlds.keySet().iterator().next() == seed) {
            return shared;
        }
        Path own = own(shared, seed);
        if (Files.notExists(own)) {
            if ((joined || portal) && knowsNone && last != null) {
                // for all we know it's the same world as last time
                copyInto(folder(shared, worlds, last), own, false, Long.MIN_VALUE);
            } else if (mayBeMadeUp && !knowsNone && neverBack.size() >= 2) {
                // the same behind a lobby, or on a server that has only begun with it. the first time that could as well be one
                // more server, so nothing was taken along then
                copyInto(folder(shared, worlds, neverBack.get(0)), own, false, Long.MIN_VALUE);
                copyInto(folder(shared, worlds, neverBack.get(1)), own, false, Long.MIN_VALUE);
            }
            if (mixed) {
                copyInto(shared, own, false, Long.MIN_VALUE);
            }
        }
        return own;
    }

    private static List<Long> neverBack(Map<Long, Seen> worlds) {
        List<Long> newestFirst = worlds.entrySet().stream().filter(entry -> entry.getValue() != Seen.AGAIN).map(Map.Entry::getKey).collect(Collectors.toList());
        Collections.reverse(newestFirst);
        return newestFirst;
    }

    private static Path folder(Path shared, Map<Long, Seen> worlds, long seed) {
        return worlds.keySet().iterator().next() == seed ? shared : own(shared, seed);
    }

    static boolean isRandom(Path server) {
        return Files.exists(server.resolve(RANDOM));
    }

    static void foundRandom(Path server) {
        System.out.println("This server makes up another seed each time, so its worlds can't be told apart by that");
        try {
            Files.createDirectories(server);
            Files.write(server.resolve(RANDOM), Collections.emptyList());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * For a server that makes the numbers up
     *
     * @return The shared folder, with what's been saved beside it so far
     */
    static Path together(Path shared) {
        Path file = shared.resolve(FILE);
        try {
            if (Files.exists(file)) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
                boolean again = lines.contains(TOGETHER);
                if (!again) {
                    lines.add(TOGETHER);
                }
                putTogether(shared, file, lines, again);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return shared;
    }

    /**
     * @param lines What the file will say when it's done
     * @param again Whether that was done before, when the file was written. A second game that was in a folder of its own then
     *              stays there until its next trip, and what it saves there in the meantime has to come along as well
     */
    private static void putTogether(Path shared, Path file, List<String> lines, boolean again) {
        List<Path> newestFirst = lines.stream()
                .filter(line -> line.matches("[0-9a-f]{16}( .*)?"))
                .map(line -> beside(shared, line.substring(0, 16)))
                .collect(Collectors.toList());
        newestFirst.add(beside(shared, OTHER));
        Collections.reverse(newestFirst);
        FileTime last = again ? changed(file) : null;
        if (again) {
            newestFirst.removeIf(folder -> changed(folder.resolve("waypoints")).compareTo(last) < 0 && changed(folder.resolve("cache")).compareTo(last) < 0);
            if (newestFirst.isEmpty()) {
                return;
            }
        }
        replace(shared, file, lines, () -> newestFirst.forEach(folder -> copyInto(folder, shared, true, again ? last.toMillis() - A_MINUTE : Long.MIN_VALUE)));
    }

    // each save puts a new file in place of the old one, and that changes the folder that it's in
    private static FileTime changed(Path path) {
        try {
            return Files.getLastModifiedTime(path);
        } catch (IOException e) {
            return FileTime.fromMillis(0); // there is none
        }
    }

    private static boolean isRandom(Map<Long, Seen> worlds) {
        return !worlds.containsValue(Seen.AGAIN) && Collections.frequency(worlds.values(), Seen.JOINED) >= NONE_CAME_BACK;
    }

    private static Path own(Path shared, long seed) {
        return beside(shared, String.format("%016x", seed));
    }

    private static Path beside(Path shared, String name) {
        return shared.resolveSibling(shared.getFileName() + "_" + name);
    }

    private static List<String> lines(boolean mixed, Map<Long, Seen> worlds, long last) {
        List<String> lines = worlds.entrySet().stream()
                .map(entry -> String.format("%016x", entry.getKey()) + entry.getValue().mark)
                .collect(Collectors.toList());
        if (mixed) {
            lines.add(MIXED);
        }
        lines.add(LAST + String.format("%016x", last));
        return lines;
    }

    /**
     * @param before Done before the file is there, but after the time that will be on it
     */
    private static void replace(Path shared, Path file, List<String> lines, Runnable before) {
        Path tmp = null;
        try {
            Files.createDirectories(shared);
            tmp = Files.createTempFile(shared, FILE, ".tmp"); // another game can use the same folder
            Files.write(tmp, lines, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            e.printStackTrace();
        }
        before.run();
        try {
            if (tmp != null) {
                CacheFiles.moveIntoPlace(tmp, file);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * What's already there stays, but for parts of the map that are older. And where there are waypoints in both, they're
     * all there afterwards
     *
     * @param same  Whether it's the same world for sure. Then parts of the map that are in both are put together as well, and
     *              not only the newer one is kept
     * @param since Leaves out the waypoints that are older. They were there before, and somebody has deleted those that aren't
     */
    private static void copyInto(Path from, Path to, boolean same, long since) {
        if (!Files.isDirectory(from)) {
            return;
        }
        // in case that the game ends in the middle of it
        Path rest = later(to, from.getFileName().toString(), System.currentTimeMillis());
        long[] left = {MOST_TO_COPY};
        WaypointCollection open = WorldProvider.openWaypoints(to);
        boolean inBoth = open != null;
        for (Path file : CacheFiles.files(from.resolve("waypoints"))) {
            if (open == null && since == Long.MIN_VALUE && Files.notExists(to.resolve("waypoints").resolve(file.getFileName()))) {
                copy(file, to.resolve("waypoints"), false, left);
            } else {
                inBoth = true;
            }
        }
        if (inBoth && Files.isDirectory(from.resolve("waypoints"))) {
            WaypointCollection target = open != null ? open : new WaypointCollection(to.resolve("waypoints"));
            new WaypointCollection(from.resolve("waypoints")).getAllWaypoints().stream().filter(waypoint -> waypoint.getCreationTimestamp() >= since).forEach(target::addWaypoint);
        }
        boolean all = true;
        for (Path file : newestFirst(CacheFiles.files(from.resolve("cache")))) { // where we were last is where we are now
            if (file.getFileName().toString().endsWith(".bcr")) {
                if (same && isAnotherFile(file, to.resolve("cache").resolve(file.getFileName()))) {
                    all = false;
                } else {
                    all &= copy(file, to.resolve("cache"), true, left);
                }
            }
        }
        for (Rest missing : rest(from)) { // it isn't in there yet
            if (!missing.from.equals(to)) {
                later(to, missing.from.getFileName().toString(), missing.until);
            }
        }
        if (all) {
            try {
                Files.deleteIfExists(rest);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private static boolean isAnotherFile(Path file, Path target) {
        try {
            return Files.exists(target) && !Files.isSameFile(file, target);
        } catch (IOException e) {
            return true;
        }
    }

    private static Path later(Path to, String from, long until) {
        Path file = to.resolve("rest." + until + "." + from);
        try {
            Files.createDirectories(to);
            Files.write(file, Collections.emptyList());
        } catch (IOException e) {
            e.printStackTrace();
        }
        return file;
    }

    /**
     * @param to The folder of a world
     * @return What {@link CachedWorld#bringTheRest} still has to bring there
     */
    static List<Rest> rest(Path to) {
        List<Rest> rest = new ArrayList<>();
        for (Path file : CacheFiles.files(to)) {
            Matcher name = REST.matcher(file.getFileName().toString());
            if (name.matches()) {
                rest.add(new Rest(file, to.resolveSibling(name.group(2)), Long.parseLong(name.group(1))));
            }
        }
        return rest;
    }

    private static List<Path> newestFirst(List<Path> files) {
        Map<Path, Long> changed = new HashMap<>();
        files.forEach(file -> changed.put(file, file.toFile().lastModified()));
        return files.stream().sorted(Comparator.comparing(changed::get, Comparator.reverseOrder())).collect(Collectors.toList());
    }

    /**
     * @return Whether it's no longer needed, and not only too much for now
     */
    private static boolean copy(Path file, Path directory, boolean link, long[] left) {
        Path target = directory.resolve(file.getFileName());
        try {
            Files.createDirectories(directory);
            if (Files.exists(target) && !(link && Files.getLastModifiedTime(target).compareTo(Files.getLastModifiedTime(file)) < 0)) {
                return true;
            }
            Path tmp = CacheFiles.ownTempFile(target);
            Files.deleteIfExists(tmp);
            if (!link || !link(file, tmp)) {
                left[0] -= link ? Files.size(file) : 0;
                if (left[0] < 0) {
                    return false;
                }
                Files.copy(file, tmp);
            }
            CacheFiles.moveIntoPlace(tmp, target);
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return !link;
        }
    }

    // it takes no time and no space, however big the map is. a region is never written to, only replaced
    private static boolean link(Path file, Path to) {
        try {
            Files.createLink(to, file);
            return true;
        } catch (IOException | UnsupportedOperationException e) {
            return false;
        }
    }
}
