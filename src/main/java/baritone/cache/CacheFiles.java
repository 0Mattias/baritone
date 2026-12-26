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
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class CacheFiles {

    private CacheFiles() {}

    /**
     * Replaces {@code target} with a fully written {@code source} in one step where the file system allows it, so a
     * save that gets cut off (a crash, or the JVM exiting while a worker thread is still writing) leaves the previous
     * file intact instead of a truncated one.
     */
    static void moveIntoPlace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Copies a file that can't be read, before it is replaced: {@code r.0.0.bcr} to {@code r.0.0.bcr.<time of its last
     * change>.bad}. If this fails it's better not to replace the file, there may be nothing wrong with it.
     */
    static void keepCopy(Path file) throws IOException {
        Path copy = file.resolveSibling(file.getFileName() + "." + Files.getLastModifiedTime(file).toMillis() + ".bad");
        System.out.println("Could not read " + file + ", keeping a copy of it: " + copy);
        Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
    }

    static List<Path> files(Path directory) {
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

    /**
     * Something that is different once any game has replaced the file, and that stays when the file is moved. Empty if
     * there is no file.
     */
    static Optional<Object> version(Path file) throws IOException {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            return Optional.of(Arrays.asList(attributes.lastModifiedTime(), attributes.size(), attributes.fileKey()));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    /**
     * Where to write a file before it is moved into place, if another game could be writing the same one right now.
     */
    static Path ownTempFile(Path file) {
        return file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
    }

    /**
     * Waits until nobody else is saving to this directory, another game above all. The lock goes away when the channel is
     * closed, or with this process.
     *
     * @return null if that takes too long or the file system can't do it. Then it's better to save without than not at all
     */
    static FileChannel lock(Path directory) {
        FileChannel channel = null;
        try {
            Files.createDirectories(directory);
            channel = FileChannel.open(directory.resolve("save.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            for (int i = 0; i < 100; i++) {
                if (tryLock(channel)) {
                    return channel;
                }
                Thread.sleep(50);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | UnsupportedOperationException e) {
            e.printStackTrace();
        }
        unlock(channel);
        return null;
    }

    private static boolean tryLock(FileChannel channel) throws IOException {
        try {
            return channel.tryLock() != null;
        } catch (OverlappingFileLockException e) {
            return false; // this game has it, a map that was left can still be saving when the same one is opened again
        }
    }

    static void unlock(FileChannel lock) {
        if (lock == null) {
            return;
        }
        try {
            lock.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
