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
 * A server can also make the number up, another one each time. There every visit would start with an empty map, so when
 * we have joined a few times and never came to a world that we knew, they all stay in the first folder.
 */
final class ServerWorlds {

    static final String FILE = "worlds.txt";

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
                    } else if (!line.isEmpty()) {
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
            return wasRandom ? shared : beside(shared, "other");
        }
        if (joined || last == null || last != seed) { // and not only back from another dimension
            worlds.merge(seed, joined ? Seen.JOINED : Seen.ONCE, (before, now) -> Seen.AGAIN);
            if (isRandom(worlds) && !wasRandom) {
                // the homes that were set in the ones between have to come along
                for (long other : worlds.keySet()) {
                    copyInto(own(shared, other), shared, false);
                }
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
        if (mixed && Files.notExists(own)) {
            copyInto(shared, own, true);
        }
        return own;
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
        Files.createDirectories(shared);
        Path tmp = Files.createTempFile(shared, FILE, ".tmp"); // another game can use the same folder
        Files.write(tmp, lines, StandardCharsets.US_ASCII);
        CacheFiles.moveIntoPlace(tmp, file);
    }

    /**
     * What's already there stays
     */
    private static void copyInto(Path from, Path to, boolean withMap) {
        long[] left = {MOST_TO_COPY};
        for (Path file : files(from.resolve("waypoints"))) {
            copy(file, to.resolve("waypoints"), false, left);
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
            if (Files.exists(target)) {
                return;
            }
            if (link) {
                try {
                    // it takes no time and no space, however big the map is. a region is never written to, only replaced
                    Files.createLink(target, file);
                    return;
                } catch (IOException | UnsupportedOperationException e) {
                    left[0] -= Files.size(file);
                    if (left[0] < 0) {
                        return; // that part comes back by itself when we're there
                    }
                }
            }
            Files.copy(file, target);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
