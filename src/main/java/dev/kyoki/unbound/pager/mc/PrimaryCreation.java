package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.Unbound;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import net.minecraft.world.SaveProperties;
import net.minecraft.world.World;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Evidence of the first level.dat publication, kept only on the session that performed it. */
public final class PrimaryCreation {
    public interface Session {
        PrimaryCreation unbound$takeCreation();
        void unbound$setLogicalPrimary(SaveProperties properties);
        boolean unbound$hasLogicalPrimary(SaveProperties properties);
    }

    private record Stamp(Object key, long size, FileTime modified) {
        static Stamp read(Path file) throws IOException {
            var info = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
            if (!info.isRegularFile() || info.fileKey() == null || info.size() == 0)
                throw new IOException("Missing regular save metadata or file identity at " + file);
            return new Stamp(info.fileKey(), info.size(), info.lastModifiedTime());
        }
    }

    private final Path root;
    private final SaveProperties properties;
    private final Stamp lock;
    private Stamp metadata;

    private PrimaryCreation(Path root, SaveProperties properties) throws IOException {
        this.root = root;
        this.properties = properties;
        lock = Stamp.read(root.resolve("session.lock"));
    }

    public static PrimaryCreation before(Path directory, SaveProperties properties) {
        if (properties.getMainWorldProperties().isInitialized()) return null;
        var root = directory.toAbsolutePath().normalize();
        try {
            if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return null;
            try (var entries = Files.newDirectoryStream(root)) {
                for (Path entry : entries)
                    if (!setupEntry(entry, false, false)) return null;
            }
            return new PrimaryCreation(root, properties);
        } catch (IOException failure) {
            Unbound.LOGGER.warn("Cannot verify initial save directory {}", root, failure);
            return null;
        }
    }

    // Vanilla catches metadata I/O failures internally. A normal return is insufficient.
    public PrimaryCreation published() {
        try {
            metadata = Stamp.read(root.resolve("level.dat"));
            return this;
        } catch (IOException failure) {
            Unbound.LOGGER.warn("Cannot verify first level.dat at {}", root, failure);
            return null;
        }
    }

    boolean matches(SaveProperties current) {
        return current == properties && !current.getMainWorldProperties().isInitialized();
    }

    boolean fresh(Path directory, String id) throws IOException {
        if (!World.OVERWORLD.getValue().toString().equals(id) || !root.equals(directory.toAbsolutePath().normalize())
                || !Files.isDirectory(root, NOFOLLOW_LINKS) || metadata == null
                || !lock.equals(Stamp.read(root.resolve("session.lock")))
                || !metadata.equals(Stamp.read(root.resolve("level.dat")))) return false;
        try (var entries = Files.newDirectoryStream(root)) {
            for (Path entry : entries)
                if (!setupEntry(entry, true, false)) return false;
        }
        return true;
    }

    static boolean setupEntry(Path entry, boolean published, boolean owned) throws IOException {
        return switch (entry.getFileName().toString()) {
            case "session.lock" -> Files.isRegularFile(entry, NOFOLLOW_LINKS);
            case "datapacks" -> Files.isDirectory(entry, NOFOLLOW_LINKS);
            case "level.dat" -> published && Files.isRegularFile(entry, NOFOLLOW_LINKS);
            case "level.dat_old" -> owned && Files.isRegularFile(entry, NOFOLLOW_LINKS);
            case "playerdata" -> {
                if (!published || !Files.isDirectory(entry, NOFOLLOW_LINKS)) yield false;
                try (var players = Files.newDirectoryStream(entry)) {
                    yield !players.iterator().hasNext();
                }
            }
            default -> false;
        };
    }
}
