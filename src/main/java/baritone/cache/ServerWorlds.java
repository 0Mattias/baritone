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
import java.nio.file.StandardCopyOption;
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
 * keeps the folder that all of them used to share, so nobody loses a map. Each other one gets a folder beside it.
 * <p>
 * A server can also make the number up, another one each time. There every visit would start with an empty map, so when
 * a few have come and none of them ever came back, they all stay in the first folder.
 */
final class ServerWorlds {

    static final String FILE = "worlds.txt";

    /**
     * After so many different ones the first should have come back, if there is a first
     */
    private static final int NONE_CAME_BACK = 4;

    /**
     * A network with a new world for every round of a game doesn't need a map of each of them
     */
    private static final int MOST_FOLDERS = 64;

    private static final String BEFORE = "before"; // there was a map before we told them apart, and nobody knows whose it is
    private static final String LAST = "last ";
    private static final String CAME_BACK = " again";

    private ServerWorlds() {}

    /**
     * @param shared The folder for this address and dimension
     * @param seed   The hash of the seed of the world that we're in now
     * @return The folder for this world
     */
    static Path directory(Path shared, long seed) {
        Path file = shared.resolve(FILE);
        Map<Long, Boolean> cameBack = new LinkedHashMap<>(); // in the order that they were first seen in
        Long last = null;
        boolean before;
        try {
            if (Files.exists(file)) {
                before = false;
                for (String line : Files.readAllLines(file, StandardCharsets.US_ASCII)) {
                    if (line.equals(BEFORE)) {
                        before = true;
                    } else if (line.startsWith(LAST)) {
                        last = Long.parseUnsignedLong(line.substring(LAST.length()), 16);
                    } else if (!line.isEmpty()) {
                        boolean again = line.endsWith(CAME_BACK);
                        cameBack.put(Long.parseUnsignedLong(again ? line.substring(0, line.length() - CAME_BACK.length()) : line, 16), again);
                    }
                }
            } else {
                before = Files.exists(shared.resolve("cache"));
            }
        } catch (IOException | NumberFormatException e) {
            e.printStackTrace();
            return shared; // as it always was. and leave the file alone, it may only be busy
        }

        boolean random = cameBack.size() >= NONE_CAME_BACK && !cameBack.containsValue(true);
        if (!cameBack.containsKey(seed) && (random || cameBack.size() >= MOST_FOLDERS)) {
            return random ? shared : beside(shared, "other");
        }
        if (last == null || last != seed) {
            cameBack.put(seed, cameBack.containsKey(seed));
            random = cameBack.size() >= NONE_CAME_BACK && !cameBack.containsValue(true);
            try {
                save(shared, file, before, cameBack, seed);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        if (random || cameBack.keySet().iterator().next() == seed) {
            return shared;
        }
        Path own = beside(shared, String.format("%016x", seed));
        if (before && Files.notExists(own)) {
            copyWaypoints(shared, own);
        }
        return own;
    }

    private static Path beside(Path shared, String name) {
        return shared.resolveSibling(shared.getFileName() + "_" + name);
    }

    private static void save(Path shared, Path file, boolean before, Map<Long, Boolean> cameBack, long last) throws IOException {
        List<String> lines = cameBack.entrySet().stream()
                .map(entry -> String.format("%016x", entry.getKey()) + (entry.getValue() ? CAME_BACK : ""))
                .collect(Collectors.toList());
        if (before) {
            lines.add(BEFORE);
        }
        lines.add(LAST + String.format("%016x", last));
        Files.createDirectories(shared);
        Path tmp = Files.createTempFile(shared, FILE, ".tmp"); // another game can use the same folder
        Files.write(tmp, lines, StandardCharsets.US_ASCII);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * The homes in the shared folder can be from any of these worlds. The map comes back by itself, they don't
     */
    private static void copyWaypoints(Path from, Path to) {
        Path waypoints = from.resolve("waypoints");
        if (Files.notExists(waypoints)) {
            return;
        }
        try (Stream<Path> files = Files.list(waypoints)) {
            Files.createDirectories(to.resolve("waypoints"));
            for (Path file : files.collect(Collectors.toList())) {
                Files.copy(file, to.resolve("waypoints").resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
