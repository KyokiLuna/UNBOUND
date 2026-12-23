package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.frame.AtomicFiles;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;

/** A dimension's routing identity is chosen before any native region, entity, or POI store opens. */
public final class CoordinateIdentityStorage {
    static final String MARKER = "unbound-coordinate-identity";

    private CoordinateIdentityStorage() { }

    public static CoordinateIdentity open(Path dimensionDirectory) throws IOException {
        return readMarker(dimensionDirectory.resolve(MARKER)).orElse(CoordinateIdentity.LEGACY);
    }

    /** Called while the native save session owns the directory and before opening storage. */
    static void enroll(Path dimensionDirectory, CoordinateIdentity requested) throws IOException {
        enroll(dimensionDirectory, requested, false);
    }

    static void enroll(Path dimensionDirectory, CoordinateIdentity requested, boolean validatedIntent) throws IOException {
        Path marker = dimensionDirectory.resolve(MARKER);
        var stored = readMarker(marker);
        if (stored.isPresent()) {
            if (stored.get() != requested) {
                throw new IOException("Coordinate identity for " + dimensionDirectory + " is "
                        + stored.get().version() + ", but its generator requests " + requested.version());
            }
            return;
        }
        if (requested == CoordinateIdentity.LEGACY) return;

        try (var entries = Files.list(dimensionDirectory)) {
            // AtomicFiles can leave this temporary marker if initial enrollment is interrupted.
            if (entries.anyMatch(path -> !path.getFileName().toString().equals(MARKER + ".tmp")
                    && !(validatedIntent && path.getFileName().toString().equals(UnboundDimensions.OWNER)))) {
                throw new IOException("Cannot change the coordinate identity of an existing dimension " + dimensionDirectory);
            }
        } catch (NoSuchFileException absentDirectory) {
            // A new dimension directory will be created with its marker.
        }
        AtomicFiles.write(marker, requested.version() + "\n");
    }

    private static Optional<CoordinateIdentity> readMarker(Path marker) throws IOException {
        try {
            String version = AtomicFiles.read(marker).strip();
            return Optional.of(CoordinateIdentity.fromVersion(Integer.parseInt(version)));
        } catch (NoSuchFileException absentMarker) {
            return Optional.empty();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid coordinate identity marker at " + marker, invalid);
        }
    }
}
