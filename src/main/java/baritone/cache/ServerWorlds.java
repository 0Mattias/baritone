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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
     * Where the file system can't link, that many bytes of the map are copied while the game waits
     */
    private static final long MOST_TO_COPY = 100_000_000;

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
        Long last = null;
        boolean mixed = false;
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.US_ASCII)) {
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
                return shared;
            }
            Path other = beside(shared, OTHER);
            if (mayBeMadeUp && Files.notExists(other)) {
                neverBack(worlds).stream().limit(1).forEach(before -> copyInto(folder(shared, worlds, before), other, true));
            }
            return other;
        }
        List<Long> neverBack = neverBack(worlds);
        boolean knowsNone = !worlds.isEmpty() && !worlds.containsValue(Seen.AGAIN);
        if (joined || portal || last == null || last != seed) { // and not only back from another dimension
            worlds.merge(seed, joined ? Seen.JOINED : Seen.ONCE, (before, now) -> Seen.AGAIN);
            if (isRandom(worlds) && !wasRandom) {
                putTogether(shared, worlds.keySet());
                mixed = true;
            }
            try {
                save(shared, file, mixed, worlds, seed);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        if (isRandom(worlds) || worlds.keySet().iterator().next() == seed) {
            return shared;
        }
        Path own = own(shared, seed);
        if (Files.notExists(own)) {
            if ((joined || portal) && knowsNone && last != null) {
                // for all we know it's the same world as last time
                copyInto(folder(shared, worlds, last), own, true);
            } else if (mayBeMadeUp && neverBack.size() >= 2) {
                // the same behind a lobby, or on a server that has only begun with it. the first time that could as well be one
                // more server, so nothing was taken along then
                copyInto(folder(shared, worlds, neverBack.get(0)), own, true);
                copyInto(folder(shared, worlds, neverBack.get(1)), own, true);
            }
            if (mixed) {
                copyInto(shared, own, true);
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
            if (Files.notExists(file)) {
                return shared;
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
            if (!lines.contains(TOGETHER)) {
                putTogether(shared, lines.stream().filter(line -> line.matches("[0-9a-f]{16}( .*)?")).map(line -> Long.parseUnsignedLong(line.substring(0, 16), 16)).collect(Collectors.toList()));
                lines.add(TOGETHER);
                replace(shared, file, lines);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return shared;
    }

    private static void putTogether(Path shared, Collection<Long> seeds) {
        List<Long> newestFirst = new ArrayList<>(seeds);
        Collections.reverse(newestFirst);
        copyInto(beside(shared, OTHER), shared, true);
        for (long seed : newestFirst) {
            copyInto(own(shared, seed), shared, true);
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

    private static void save(Path shared, Path file, boolean mixed, Map<Long, Seen> worlds, long last) throws IOException {
        List<String> lines = worlds.entrySet().stream()
                .map(entry -> String.format("%016x", entry.getKey()) + entry.getValue().mark)
                .collect(Collectors.toList());
        if (mixed) {
            lines.add(MIXED);
        }
        lines.add(LAST + String.format("%016x", last));
        replace(shared, file, lines);
    }

    private static void replace(Path shared, Path file, List<String> lines) throws IOException {
        Files.createDirectories(shared);
        Path tmp = Files.createTempFile(shared, FILE, ".tmp"); // another game can use the same folder
        Files.write(tmp, lines, StandardCharsets.US_ASCII);
        CacheFiles.moveIntoPlace(tmp, file);
    }

    /**
     * What's already there stays, but for parts of the map that are older. And where there are waypoints in both, they're
     * all there afterwards
     */
    private static void copyInto(Path from, Path to, boolean withMap) {
        long[] left = {MOST_TO_COPY};
        WaypointCollection open = WorldProvider.openWaypoints(to);
        boolean inBoth = open != null;
        for (Path file : files(from.resolve("waypoints"))) {
            if (open == null && Files.notExists(to.resolve("waypoints").resolve(file.getFileName()))) {
                copy(file, to.resolve("waypoints"), false, left);
            } else {
                inBoth = true;
            }
        }
        if (inBoth && Files.isDirectory(from.resolve("waypoints"))) {
            WaypointCollection target = open != null ? open : new WaypointCollection(to.resolve("waypoints"));
            new WaypointCollection(from.resolve("waypoints")).getAllWaypoints().forEach(target::addWaypoint);
        }
        if (withMap) {
            for (Path file : files(from.resolve("cache"))) {
                if (file.getFileName().toString().endsWith(".bcr")) {
                    copy(file, to.resolve("cache"), true, left);
                }
            }
        }
    }

    private static List<Path> files(Path directory) {
        if (!Files.isDirectory(directory)) {
            return Collections.emptyList();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile).collect(Collectors.toList());
        } catch (IOException e) {
            e.printStackTrace();
            return Collections.emptyList();
        }
    }

    private static void copy(Path file, Path directory, boolean link, long[] left) {
        Path target = directory.resolve(file.getFileName());
        try {
            Files.createDirectories(directory);
            if (Files.exists(target) && !(link && Files.getLastModifiedTime(target).compareTo(Files.getLastModifiedTime(file)) < 0)) {
                return;
            }
            Path tmp = CacheFiles.ownTempFile(target);
            Files.deleteIfExists(tmp);
            if (!link || !link(file, tmp)) {
                left[0] -= link ? Files.size(file) : 0;
                if (left[0] < 0) {
                    return; // that part comes back by itself when we're there
                }
                Files.copy(file, tmp);
            }
            CacheFiles.moveIntoPlace(tmp, target);
        } catch (IOException e) {
            e.printStackTrace();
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
